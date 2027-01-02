package com.kgs.calendar

import com.kgs.calendar.time.*
import kotlinx.datetime.*
import android.app.Application
import android.database.ContentObserver
import android.content.Context
import android.content.res.Configuration
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import androidx.room.InvalidationTracker
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.kgs.calendar.reminder.ReminderScheduler
import com.kgs.calendar.sync.SyncWorker
import com.kgs.calendar.sync.reparseCachedIcalIfNeeded
import com.kgs.calendar.sync.reparseForCurrentZoneIfNeeded
import com.kgs.calendar.widget.update.WidgetDayRollover
import com.kgs.calendar.domain.source.isLocalAccount
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import com.kgs.calendar.widget.KgsWidgetKind
import com.kgs.calendar.widget.data.forWidget
import com.kgs.calendar.widget.model.WidgetRenderSettings
import com.kgs.calendar.widget.update.widgetsAffectedBy
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch

@OptIn(FlowPreview::class)
class KgsCalendarApplication : Application() {
    lateinit var appGraph: AppGraph
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _processForegroundedAt = MutableSharedFlow<Long>(replay = 1)
    val processForegroundedAt: SharedFlow<Long> = _processForegroundedAt.asSharedFlow()
    private val processLifecycleObserver = object : DefaultLifecycleObserver {
        override fun onStart(owner: LifecycleOwner) {
            _processForegroundedAt.tryEmit(nowMillis())
            appGraph.widgets.scheduler.launch { appGraph.widgets.returnToToday.now(evenWhilePaging = true) }
            foregroundSyncJob?.cancel()
            foregroundSyncJob = scope.launch {
                while (isActive) {
                    if (appGraph.database.accountDao().getAll().any { !it.isLocalAccount() }) {
                        SyncWorker.enqueueForegroundRefreshIfStale(this@KgsCalendarApplication)
                    }
                    delay(SyncWorker.FOREGROUND_SYNC_THROTTLE_MILLIS)
                }
            }
        }

        override fun onStop(owner: LifecycleOwner) {
            foregroundSyncJob?.cancel()
            foregroundSyncJob = null
            val backgroundedAt = nowMillis()
            scope.launch {
                appGraph.settingsStore.setLastBackgroundedAtMillis(backgroundedAt)
            }
        }
    }
    private var foregroundSyncJob: Job? = null
    private var androidCalendarRefreshJob: Job? = null
    private var androidCalendarObserver: ContentObserver? = null
    private lateinit var widgetConfig: Configuration
    private val widgetInvalidationObserver = object : InvalidationTracker.Observer(
        "events",
        "tasks",
        "collections",
        "accounts",
        "pending_mutations",
    ) {
        override fun onInvalidated(tables: Set<String>) {
            appGraph.widgets.scheduler.refresh.invalidate(widgetsAffectedBy(tables))
        }
    }

    override fun onCreate() {
        super.onCreate()
        // Enable with `adb shell setprop log.tag.KgsHaptics DEBUG` to verify haptic cues on an emulator.
        com.kgs.calendar.ui.haptics.KgsHaptics.debugLog = { tag, message ->
            if (runCatching { android.util.Log.isLoggable(tag, android.util.Log.DEBUG) }.getOrDefault(false)) {
                android.util.Log.d(tag, message)
            }
        }
        appGraph = AppGraph(this)
        ProcessLifecycleOwner.get().lifecycle.addObserver(processLifecycleObserver)
        ReminderScheduler.ensureChannel(this)
        widgetConfig = Configuration(resources.configuration)
        registerWidgetRefreshHooks()
        scope.launch {
            if (KgsWidgetKind.entries.any(appGraph.widgets.scheduler::installed)) WidgetDayRollover.schedule(this@KgsCalendarApplication)
            appGraph.widgets.returnToToday.onProcessStart()
            // Some launchers keep showing an empty widget after an update until the app pushes new views.
            appGraph.widgets.scheduler.upgrade.renderIfBuildChanged()
        }
        registerAndroidCalendarObserverIfPermitted()
        scope.launch {
            appGraph.settingsStore.syncIntervalMinutes.distinctUntilChanged().collect {
                SyncWorker.schedulePeriodic(this@KgsCalendarApplication, it)
            }
        }
        scope.launch {
            // Observe committed outbox rows, covering edits from UI, widgets, reminders and
            // imports. Initial emission also recovers work left behind by process death.
            appGraph.database.pendingMutationDao().observeAll()
                .map { rows -> rows.map { it.id } }
                .distinctUntilChanged()
                .debounce(500)
                .collect { ids ->
                    if (ids.isNotEmpty()) SyncWorker.enqueueImmediate(this@KgsCalendarApplication)
                }
        }
        scope.launch {
            runCatching { ReminderScheduler.reschedule(this@KgsCalendarApplication) }
        }
        scope.launch {
            // After parser fixes for nested VALARM blocks, recurrence, attendee and category metadata shipped,
            // any rows synced under the previous version may have truncated/incorrect data.
            reparseCachedIcalIfNeeded(
                storedVersion = appGraph.settingsStore.parserReparseVersion.first(),
                reparseTaskResources = { appGraph.repository.reparseLocalTaskResources() },
                reparseAllResources = { appGraph.repository.reparseLocalResources() },
                recordVersion = appGraph.settingsStore::setParserReparseVersion,
            )
            if (appGraph.reparseForCurrentZoneIfNeeded()) {
                runCatching { ReminderScheduler.reschedule(this@KgsCalendarApplication) }
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val previous = widgetConfig
        widgetConfig = Configuration(newConfig)
        if (previous.uiMode != newConfig.uiMode || previous.locales != newConfig.locales ||
            previous.densityDpi != newConfig.densityDpi || previous.fontScale != newConfig.fontScale
        ) {
            appGraph.widgets.scheduler.updateAll(com.kgs.calendar.widget.update.WidgetUpdateCause.Configuration)
        }
    }

    fun registerAndroidCalendarObserverIfPermitted() {
        if (androidCalendarObserver != null) return
        if (!appGraph.hasAndroidCalendarPermissions()) return
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                scheduleAndroidCalendarRefresh()
            }

            override fun onChange(selfChange: Boolean, uri: Uri?) {
                scheduleAndroidCalendarRefresh()
            }
        }
        runCatching {
            contentResolver.registerContentObserver(CalendarContract.Calendars.CONTENT_URI, true, observer)
            contentResolver.registerContentObserver(CalendarContract.Events.CONTENT_URI, true, observer)
            contentResolver.registerContentObserver(CalendarContract.Reminders.CONTENT_URI, true, observer)
            androidCalendarObserver = observer
        }
    }

    private fun registerWidgetRefreshHooks() {
        appGraph.database.invalidationTracker.addObserver(widgetInvalidationObserver)
        val refresh = appGraph.widgets.scheduler.refresh
        // This card never touches Room. Expire cached month pages on dismissal as well.
        scope.launch {
            appGraph.settingsStore.christmasSupportDismissedYears.drop(1).collect { refresh.invalidate() }
        }
        scope.launch {
            var previous: Map<KgsWidgetKind, WidgetRenderSettings>? = null
            appGraph.settingsStore.widgetPreferences.collect { prefs ->
                val current = KgsWidgetKind.entries.associateWith { prefs.forWidget(this@KgsCalendarApplication, it) }
                val affected = current.keys.filterTo(mutableSetOf()) { previous?.get(it) != current[it] }
                refresh.invalidate(affected, startup = previous == null, dataChanged = false)
                previous = current
            }
        }
    }

    @Synchronized
    private fun scheduleAndroidCalendarRefresh() {
        androidCalendarRefreshJob?.cancel()
        androidCalendarRefreshJob = scope.launch {
            delay(1500)
            if (appGraph.repository.isAndroidProviderEnabled()) {
                val includeDisabledProviderCalendars = appGraph.settingsStore.showDisabledAndroidProviderCalendars.first()
                runCatching {
                    appGraph.repository.refreshAndroidCalendarsIfEnabled(
                        includeDisabledProviderCalendars = includeDisabledProviderCalendars,
                    )
                }
                runCatching { ReminderScheduler.reschedule(this@KgsCalendarApplication) }
            }
        }
    }

    companion object {
        fun graph(context: Context): AppGraph =
            (context.applicationContext as KgsCalendarApplication).appGraph
    }
}
