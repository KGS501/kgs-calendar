package com.kgs.calendar

import android.content.Context
import androidx.room.Room
import com.kgs.calendar.data.CalendarDataComponents
import com.kgs.calendar.data.CalendarRepository
import com.kgs.calendar.data.account.CalendarSourceManager
import com.kgs.calendar.data.ical.IcalCodec
import com.kgs.calendar.data.local.KgsDatabase
import com.kgs.calendar.data.local.KgsDatabaseMigrations
import com.kgs.calendar.data.mutation.EventMutations
import com.kgs.calendar.data.mutation.TaskMutations
import com.kgs.calendar.data.provider.AndroidCalendarProviderClient
import com.kgs.calendar.data.query.CalendarQueries
import com.kgs.calendar.data.remote.CalDavHttpClient
import com.kgs.calendar.data.remote.NextcloudLoginFlowClient
import com.kgs.calendar.data.secure.CredentialsStore
import com.kgs.calendar.data.secure.EncryptedCredentialsStore
import com.kgs.calendar.data.settings.SettingsStore
import com.kgs.calendar.data.sync.SyncOrchestrator
import com.kgs.calendar.data.sync.SyncRepairs
import com.kgs.calendar.reminder.ReminderRegistry
import com.kgs.calendar.reminder.ReminderScheduler
import com.kgs.calendar.reminder.TaskMutationCoordinator
import com.kgs.calendar.navigation.CalendarLaunchResolver
import com.kgs.calendar.sync.SourceCalendarMutationCoordinator
import com.kgs.calendar.ui.AppLifecycleSignals
import com.kgs.calendar.ui.ReminderRescheduler
import com.kgs.calendar.ui.CalendarFileExporter
import com.kgs.calendar.ui.PickedContentReader
import com.kgs.calendar.ui.UiStrings
import com.kgs.calendar.ui.WidgetRefresher
import com.kgs.calendar.ui.timeline.TimelineOrientationViewportMemory
import com.kgs.calendar.widget.KgsWidgetKind
import com.kgs.calendar.widget.update.WidgetTarget
import com.kgs.calendar.widget.update.WidgetUpdateCause
import com.kgs.calendar.widget.WidgetDependencies
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

class AppGraph(context: Context) {
    val appContext: Context = context.applicationContext

    val database: KgsDatabase = Room.databaseBuilder(appContext, KgsDatabase::class.java, "kgs-calendar.db")
        .addMigrations(*KgsDatabaseMigrations.ALL)
        .build()

    private val okHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(40, TimeUnit.SECONDS)
            .writeTimeout(40, TimeUnit.SECONDS)
            .build()
    }

    val settingsStore = SettingsStore(appContext)
    internal val timelineViewportMemory = TimelineOrientationViewportMemory()
    private val credentialsStore: CredentialsStore by lazy {
        EncryptedCredentialsStore(appContext)
    }
    private val loginFlowClient by lazy {
        NextcloudLoginFlowClient(okHttpClient)
    }
    private val calDavHttpClient by lazy {
        CalDavHttpClient(okHttpClient)
    }
    private val androidCalendarProviderClient = AndroidCalendarProviderClient(appContext)
    private val icalCodec by lazy {
        IcalCodec()
    }

    private val calendarData by lazy {
        CalendarDataComponents(
            database = database,
            credentialsStore = credentialsStore,
            loginFlowClient = loginFlowClient,
            calDavClient = calDavHttpClient,
            androidCalendarProviderClient = androidCalendarProviderClient,
            icalCodec = icalCodec,
            readOnlyHttpClient = okHttpClient,
            sourceImageDirectory = File(appContext.filesDir, SOURCE_IMAGE_DIRECTORY),
        )
    }
    val calendarQueries = CalendarQueries(database, com.kgs.calendar.data.recurrence.RecurrenceExpander(), null)
    val eventMutations: EventMutations get() = calendarData.eventMutations
    val eventImports get() = calendarData.eventImports
    val taskMutations by lazy { TaskMutations(database, icalCodec) }
    val calendarSources: CalendarSourceManager get() = calendarData.sources
    val syncOrchestrator: SyncOrchestrator get() = calendarData.syncOrchestrator
    val syncRepairs: SyncRepairs get() = calendarData.repairs

    internal val widgets = WidgetDependencies(appContext, settingsStore, calendarQueries)

    fun hasAndroidCalendarPermissions() = androidCalendarProviderClient.hasCalendarPermissions()

    val repository by lazy {
        CalendarRepository(
            queries = calendarQueries,
            eventMutations = eventMutations,
            taskMutations = taskMutations,
            sources = calendarSources,
            syncOrchestrator = syncOrchestrator,
            repairs = syncRepairs,
            trash = calendarData.trash,
            conflicts = calendarData.conflicts,
        )
    }

    val sourceCalendarMutationCoordinator = SourceCalendarMutationCoordinator(
        includeDisabledProviderCalendars = { settingsStore.showDisabledAndroidProviderCalendars.first() },
        fullRefresh = { includeDisabledProviderCalendars ->
            repository.syncNow(
                includeDisabledProviderCalendars = includeDisabledProviderCalendars,
                forceFullCalDavRefresh = true,
            )
        },
        reconcileLocalState = {
            ReminderScheduler.reschedule(appContext)
            widgets.scheduler.updateAll()
        },
    )

    val reminderRegistry = ReminderRegistry.create(appContext)

    val calendarLaunchResolver by lazy {
        CalendarLaunchResolver(
            eventByResource = repository::eventByResource,
            taskByResource = repository::taskByResource,
            expandEvents = repository::expandEventReminderOccurrences,
            expandTasks = repository::expandTaskReminderOccurrences,
        )
    }

    val taskMutationCoordinator by lazy {
        taskCoordinator(repository::pushPendingChangesCreatedSince) { widgets.scheduler.updateAll() }
    }

    // A broadcast has a short lifetime. The outbox survives it and SyncWorker owns the upload.
    internal fun widgetTaskCoordinator(
        target: WidgetTarget?,
        receivedAt: Long,
        releaseWrite: () -> Unit,
    ) = taskCoordinator(
        push = { com.kgs.calendar.sync.SyncWorker.enqueueImmediate(appContext) },
        afterWrite = releaseWrite,
        refresh = {
            // The Room observer refreshes all affected kinds. Submit the tapped instance
            // directly, without waiting behind unrelated widgets.
            if (target == null) {
                widgets.scheduler.refresh.invalidate()
            } else {
                val success = widgets.scheduler.updateAndAwait(
                    target.kind, intArrayOf(target.id), WidgetUpdateCause.Interaction,
                )
                val elapsed = android.os.SystemClock.elapsedRealtime() - receivedAt
                com.kgs.calendar.widget.WidgetLog.d(appContext, "WidgetPerf task receivedToResultMs=$elapsed current=$success")
            }
        },
    )

    private fun taskCoordinator(
        push: suspend (Long) -> Unit,
        afterWrite: () -> Unit = {},
        refresh: suspend () -> Unit,
    ) =
        TaskMutationCoordinator(
            persistStatus = { resourceHref, status, occurrenceId ->
                if (occurrenceId == null) {
                    taskMutations.setTaskStatus(resourceHref, status)
                } else {
                    taskMutations.setTaskOccurrenceStatus(resourceHref, occurrenceId.recurrenceIdMillis, status)
                }
                afterWrite()
            },
            pushPendingChanges = push,
            notificationReconciler = reminderRegistry,
            rescheduleReminders = { ReminderScheduler.reschedule(appContext) },
            updateWidgets = refresh,
        )

    val widgetRefresher: WidgetRefresher = object : WidgetRefresher {
        override val observesSettings = true

        override fun updateAll() {
            widgets.scheduler.updateAll()
        }

        override fun update(kind: KgsWidgetKind, forceFullDayUpdate: Boolean) {
            widgets.scheduler.update(kind, forceFullDayUpdate = forceFullDayUpdate)
        }
    }

    val reminderRescheduler = ReminderRescheduler { ReminderScheduler.reschedule(appContext) }

    val appLifecycleSignals: AppLifecycleSignals = object : AppLifecycleSignals {
        override val processForegroundedAt: Flow<Long>
            get() = (appContext as? KgsCalendarApplication)?.processForegroundedAt ?: emptyFlow()

        override fun registerAndroidCalendarObserverIfPermitted() {
            (appContext as? KgsCalendarApplication)?.registerAndroidCalendarObserverIfPermitted()
        }
    }

    val uiStrings = UiStrings { id -> id.text(java.util.Locale.getDefault()) }

    val calendarFileExporter = CalendarFileExporter { collectionHrefs, target ->
        val result = calendarData.export.export(collectionHrefs)
        withContext(Dispatchers.IO) {
            val output = appContext.contentResolver.openOutputStream(android.net.Uri.parse(target.value), "wt") ?: error("The file can't be written.")
            output.use { it.write(result.rawIcs.toByteArray(Charsets.UTF_8)) }
        }
        result
    }

    val pickedContentReader = PickedContentReader { uri ->
        withContext(Dispatchers.IO) {
            runCatching {
                appContext.contentResolver.openInputStream(android.net.Uri.parse(uri.value))?.use { input ->
                    // Large photos are scaled down anyway; abort reading as soon as the cap is exceeded.
                    readBoundedBytes(input, MAX_PICKED_IMAGE_BYTES)
                }
            }.getOrNull()
        }
    }
}

internal fun readBoundedBytes(input: java.io.InputStream, maxBytes: Int): ByteArray? {
    val output = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8 * 1024)
    var total = 0
    while (true) {
        val count = input.read(buffer)
        if (count < 0) break
        if (count > maxBytes - total) return null
        total += count
        output.write(buffer, 0, count)
    }
    return output.toByteArray()
}

private const val SOURCE_IMAGE_DIRECTORY = "source-images"
private const val MAX_PICKED_IMAGE_BYTES = 25 * 1024 * 1024
