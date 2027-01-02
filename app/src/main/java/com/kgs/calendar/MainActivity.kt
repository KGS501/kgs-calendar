package com.kgs.calendar

import com.kgs.calendar.navigation.fromCalendarInsertIntent
import com.kgs.calendar.navigation.readFrom
import com.kgs.calendar.time.*
import kotlinx.datetime.*
import android.Manifest
import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.CalendarContract
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.kgs.calendar.data.settings.inSafeRange
import com.kgs.calendar.domain.model.CalendarViewMode
import com.kgs.calendar.reminder.ReminderScheduler
import com.kgs.calendar.navigation.CalendarLaunchTarget
import com.kgs.calendar.navigation.SharedEventDraft
import com.kgs.calendar.navigation.externalCalendarLaunchDate
import com.kgs.calendar.ui.CalendarWidgetLaunchTarget
import com.kgs.calendar.ui.CalendarViewModel
import com.kgs.calendar.ui.CalendarViewModelFactory
import com.kgs.calendar.ui.KgsCalendarApp
import com.kgs.calendar.ui.layout.ProvideFoldPosture
import com.kgs.calendar.ui.layout.rememberWindowFoldFeatures
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import com.kgs.calendar.ui.theme.withAppFontScaleCap

class MainActivity : ComponentActivity() {
    private val graph by lazy { KgsCalendarApplication.graph(this) }
    private var initialWidgetLaunchTarget: CalendarWidgetLaunchTarget? = null
    private var initialCalendarLaunchTarget: CalendarLaunchTarget? = null
    private var initialSharedEvent: SharedEventDraft? = null
    private var restoredFromSavedState = false
    private val calendarViewModel: CalendarViewModel by viewModels {
        CalendarViewModelFactory(
            graph,
            initialWidgetLaunchTarget = initialWidgetLaunchTarget,
            initialCalendarLaunchTarget = initialCalendarLaunchTarget,
            initialSharedEvent = initialSharedEvent,
            deliverInitialLaunchEvents = !restoredFromSavedState,
        )
    }
    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* result ignored */ }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase.withAppFontScaleCap())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        restoredFromSavedState = savedInstanceState != null
        initialCalendarLaunchTarget = CalendarLaunchTarget.readFrom(intent)
        initialWidgetLaunchTarget = if (initialCalendarLaunchTarget == null) {
            intent.toExternalCalendarLaunchTarget() ?: intent.toWidgetLaunchTarget()
        } else {
            null
        }
        initialSharedEvent = intent.toSharedEvent()
        maybeRequestNotificationPermission()
        if (savedInstanceState == null) {
            maybeRequestExactAlarmPermission()
        }
        lifecycleScope.launch {
            graph.settingsStore.colorMode.distinctUntilChanged().collect(::followInStartWindow)
        }
        setContent {
            // Jetpack WindowManager reports the fold; the tabletop and book layouts read it as LocalFoldPosture.
            val foldFeatures by rememberWindowFoldFeatures()
            ProvideFoldPosture(foldFeatures) {
                AndroidTapSounds { KgsCalendarApp(viewModel = calendarViewModel) }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.toSharedEvent()?.let(calendarViewModel::openFromShare)
            ?: CalendarLaunchTarget.readFrom(intent)?.let(calendarViewModel::openFromCalendarLaunch)
            ?: applyExternalCalendarLaunch(intent)
            ?: applyWidgetLaunch(intent)
    }

    override fun onResume() {
        super.onResume()
        lifecycleScope.launch(Dispatchers.IO) {
            val includeDisabledProviderCalendars = graph.settingsStore.showDisabledAndroidProviderCalendars.first()
            runCatching {
                graph.repository.refreshAndroidCalendarsIfEnabled(
                    removeStale = false,
                    includeDisabledProviderCalendars = includeDisabledProviderCalendars,
                )
            }
            runCatching { ReminderScheduler.reschedule(this@MainActivity) }
        }
    }

    private fun maybeRequestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    private fun maybeRequestExactAlarmPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val alarmManager = getSystemService(Context.ALARM_SERVICE) as AlarmManager
            if (alarmManager.canScheduleExactAlarms()) return
            // Offer the settings screen only once per install; reminders fall back to inexact
            // alarms when the user declines (see ReminderScheduler.scheduleExactCompat).
            lifecycleScope.launch {
                if (graph.settingsStore.markExactAlarmPromptShown()) {
                    runCatching {
                        startActivity(
                            Intent(
                                Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                Uri.parse("package:$packageName"),
                            ),
                        )
                    }
                }
            }
        }
    }

    private fun applyWidgetLaunch(intent: Intent?) {
        val target = intent.toWidgetLaunchTarget() ?: return
        calendarViewModel.openFromWidget(
            date = target.date,
            viewMode = target.viewMode,
            createEvent = target.createEvent,
            createTaskScheduled = target.createTaskScheduled,
            openEventUid = target.openEventUid,
            openTaskUid = target.openTaskUid,
            openOccurrenceMillis = target.openOccurrenceMillis,
            openTaskList = target.openTaskList,
        )
    }

    private fun applyExternalCalendarLaunch(intent: Intent?): Unit? {
        val target = intent.toExternalCalendarLaunchTarget() ?: return null
        calendarViewModel.openFromWidget(date = target.date, viewMode = target.viewMode)
        return Unit
    }

    /** A share, unless the task is relaunched from Recents with the share as its old base intent. */
    private fun Intent.toSharedEvent(): SharedEventDraft? =
        (SharedEventDraft.readFrom(this) ?: SharedEventDraft.fromCalendarInsertIntent(this))
            ?.takeIf { flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0 }

    private fun Intent?.toExternalCalendarLaunchTarget(): CalendarWidgetLaunchTarget? {
        val source = this ?: return null
        val beginTime = source.getLongExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, Long.MIN_VALUE)
            .takeUnless { it == Long.MIN_VALUE }
        val date = externalCalendarLaunchDate(
            action = source.action,
            uriValue = source.dataString,
            beginTimeMillis = beginTime,
        ) ?: return null
        return CalendarWidgetLaunchTarget(date = date, viewMode = CalendarViewMode.Day)
    }

    private fun Intent?.toWidgetLaunchTarget(): CalendarWidgetLaunchTarget? {
        val date = this
            ?.getStringExtra(EXTRA_WIDGET_DATE)
            ?.let { raw -> runCatching { LocalDate.parse(raw).inSafeRange() }.getOrNull() }
            ?: return null
        val action = getStringExtra(EXTRA_WIDGET_ACTION)
        val viewMode = when (getStringExtra(EXTRA_WIDGET_KIND)) {
            "Month" -> CalendarViewMode.Month
            // Tasks open above the current view. The Tasks view mode is not selectable in the app.
            "Tasks" -> null
            "Agenda", "Multi" -> CalendarViewMode.Agenda
            else -> CalendarViewMode.Day
        }
        return CalendarWidgetLaunchTarget(
            date = date,
            viewMode = viewMode,
            openTaskList = viewMode == null && action == null,
            createEvent = getStringExtra(EXTRA_WIDGET_ACTION) == WIDGET_ACTION_CREATE_EVENT,
            createTaskScheduled = when {
                getStringExtra(EXTRA_WIDGET_ACTION) != WIDGET_ACTION_CREATE_TASK -> null
                getStringExtra(EXTRA_WIDGET_TASK_CREATE_MODE) == WIDGET_TASK_CREATE_UNPLANNED -> false
                else -> true
            },
            openTaskUid = getStringExtra(EXTRA_WIDGET_TASK_UID)
                ?.takeIf { getStringExtra(EXTRA_WIDGET_ACTION) == WIDGET_ACTION_OPEN_TASK },
            openEventUid = getStringExtra(EXTRA_WIDGET_EVENT_UID)
                ?.takeIf { getStringExtra(EXTRA_WIDGET_ACTION) == WIDGET_ACTION_OPEN_EVENT },
            openOccurrenceMillis = EXTRA_WIDGET_OCCURRENCE_MILLIS.takeIf(::hasExtra)?.let { getLongExtra(it, 0L) },
        )
    }

    private companion object {
        const val EXTRA_WIDGET_KIND = "kgs_widget_kind"
        const val EXTRA_WIDGET_DATE = "kgs_widget_date"
        const val EXTRA_WIDGET_ACTION = "kgs_widget_action"
        const val EXTRA_WIDGET_TASK_CREATE_MODE = "kgs_widget_task_create_mode"
        const val EXTRA_WIDGET_TASK_UID = "kgs_widget_task_uid"
        const val EXTRA_WIDGET_EVENT_UID = "kgs_widget_event_uid"
        const val EXTRA_WIDGET_OCCURRENCE_MILLIS = "kgs_widget_occurrence_millis"
        const val WIDGET_ACTION_CREATE_EVENT = "create_event"
        const val WIDGET_ACTION_CREATE_TASK = "create_task"
        const val WIDGET_ACTION_OPEN_TASK = "open_task"
        const val WIDGET_ACTION_OPEN_EVENT = "open_event"
        const val WIDGET_TASK_CREATE_UNPLANNED = "Unplanned"
    }
}
