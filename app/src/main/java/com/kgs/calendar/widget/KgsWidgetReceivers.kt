package com.kgs.calendar.widget

import com.kgs.calendar.data.settings.WidgetWeekSpan
import com.kgs.calendar.time.*
import kotlinx.datetime.*
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import com.kgs.calendar.sync.reparseForCurrentZoneIfNeeded
import com.kgs.calendar.KgsCalendarApplication
import com.kgs.calendar.MainActivity
import com.kgs.calendar.reminder.ReminderScheduler
import com.kgs.calendar.widget.model.MonthCommand
import com.kgs.calendar.widget.model.resolveSubtasksExpandedByDefault
import com.kgs.calendar.widget.state.WidgetStateStore
import com.kgs.calendar.widget.update.WidgetDayRollover
import com.kgs.calendar.widget.update.WidgetReturnToToday
import com.kgs.calendar.widget.update.WidgetTaskToggle
import com.kgs.calendar.widget.update.WidgetUpdateCause
import kotlinx.datetime.LocalDate
import com.kgs.calendar.time.ZoneId
import kotlinx.coroutines.flow.first
import com.kgs.calendar.widget.update.WidgetTarget
import com.kgs.calendar.widget.update.allWidgetKinds

class KgsWidgetActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action.startsWith("com.kgs.calendar.widget.")) {
            WidgetLog.d(context, "Received internal widget action $action")
        }
        when (action) {
            KgsWidgetProvider.ACTION_COLLECTION_CLICK -> handleCollectionClick(context, intent)

            KgsWidgetProvider.ACTION_MONTH_PREVIOUS,
            KgsWidgetProvider.ACTION_MONTH_NEXT,
            KgsWidgetProvider.ACTION_MONTH_TODAY,
            KgsWidgetProvider.ACTION_DAY_PREVIOUS,
            KgsWidgetProvider.ACTION_DAY_NEXT,
            KgsWidgetProvider.ACTION_DAY_TODAY,
            KgsWidgetProvider.ACTION_DAY_TOGGLE_ALL_DAY -> {
                val nav = resolveWidgetNavigationAction(intent) ?: return
                val widgets = KgsCalendarApplication.graph(context.applicationContext).widgets
                navigate(widgets, nav.kind, nav.appWidgetId) { nav.apply(widgets.state) }
            }

            KgsWidgetProvider.ACTION_TASKS_SORT_NEXT -> {
                val kind = intent.widgetKind() ?: KgsWidgetKind.Tasks
                if (kind != KgsWidgetKind.Tasks) return
                val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                val widgets = KgsCalendarApplication.graph(context.applicationContext).widgets
                val pending = goAsync()
                widgets.scheduler.navigation.submit { release ->
                    try {
                        widgets.cycleTasksSort()
                        release()
                        if (id > 0) widgets.scheduler.updateAndAwait(kind, intArrayOf(id), WidgetUpdateCause.Interaction)
                        // The shared settings observer updates the remaining instances.
                    } finally {
                        pending?.finish()
                    }
                }
            }

            KgsWidgetProvider.ACTION_REFRESH -> {
                val kind = intent.widgetKind() ?: return
                val appWidgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                val widgets = KgsCalendarApplication.graph(context.applicationContext).widgets
                val pending = goAsync()
                widgets.scheduler.update(
                    kind = kind,
                    appWidgetIds = appWidgetId
                        .takeIf { it != AppWidgetManager.INVALID_APPWIDGET_ID }
                        ?.let { intArrayOf(it) },
                    cause = WidgetUpdateCause.Manual,
                    onCompletion = { pending?.finish() },
                )
            }
        }
    }

    private fun handleCollectionClick(context: Context, intent: Intent) {
        when (intent.getStringExtra(EXTRA_COLLECTION_ACTION)) {
            COLLECTION_ACTION_OPEN -> context.startActivity(
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(EXTRA_WIDGET_KIND, intent.getStringExtra(EXTRA_WIDGET_KIND))
                    putExtra(EXTRA_WIDGET_DATE, intent.getStringExtra(EXTRA_WIDGET_DATE))
                    intent.getStringExtra(EXTRA_WIDGET_ACTION)?.let { putExtra(EXTRA_WIDGET_ACTION, it) }
                    intent.getStringExtra(EXTRA_WIDGET_TASK_UID)?.let { putExtra(EXTRA_WIDGET_TASK_UID, it) }
                    intent.getStringExtra(EXTRA_WIDGET_EVENT_UID)?.let { putExtra(EXTRA_WIDGET_EVENT_UID, it) }
                    if (intent.hasExtra(EXTRA_WIDGET_OCCURRENCE_MILLIS)) {
                        putExtra(EXTRA_WIDGET_OCCURRENCE_MILLIS, intent.getLongExtra(EXTRA_WIDGET_OCCURRENCE_MILLIS, 0L))
                    }
                    data = Uri.parse("kgs-calendar://widget-router/${SystemClock.elapsedRealtime()}")
                },
            )

            COLLECTION_ACTION_TOGGLE_TASK -> {
                val taskId = intent.getStringExtra(KgsWidgetProvider.EXTRA_TASK_RESOURCE_HREF) ?: return
                val occurrenceMillis = if (intent.hasExtra(KgsWidgetProvider.EXTRA_TASK_OCCURRENCE_MILLIS)) {
                    intent.getLongExtra(KgsWidgetProvider.EXTRA_TASK_OCCURRENCE_MILLIS, 0L)
                } else {
                    null
                }
                val pending = goAsync()
                val receivedAt = SystemClock.elapsedRealtime()
                val graph = KgsCalendarApplication.graph(context.applicationContext)
                val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                val source = intent.getStringExtra(EXTRA_WIDGET_SOURCE)
                val target = KgsWidgetKind.entries.firstOrNull { it.name == source && id > 0 }?.let { WidgetTarget(it, id) }
                graph.widgets.returnToToday.onTap()
                graph.widgets.scheduler.taskWrites.submit { release ->
                    try {
                        val supportYear = com.kgs.calendar.ui.ChristmasSupport.yearOf(taskId)
                        if (supportYear != null) {
                            graph.settingsStore.dismissChristmasSupport(supportYear)
                            release()
                            graph.widgets.scheduler.refresh.invalidate()
                            if (target != null) {
                                graph.widgets.scheduler.updateAndAwait(
                                    target.kind, intArrayOf(target.id), WidgetUpdateCause.Interaction,
                                )
                            }
                            return@submit
                        }
                        val toggle = WidgetTaskToggle(
                            taskByResource = graph.calendarQueries::taskByResource,
                            currentOccurrence = { master ->
                                val todayStart = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
                                graph.calendarQueries.currentOpenTaskOccurrence(master, todayStart)
                            },
                            coordinator = graph.widgetTaskCoordinator(target, receivedAt, release),
                        )
                        val checked = android.widget.RemoteViews.EXTRA_CHECKED
                        val requested = if (intent.hasExtra(checked)) intent.getBooleanExtra(checked, false) else null
                        toggle.toggle(taskId, occurrenceMillis, requested)
                    } catch (error: Exception) {
                        android.util.Log.e(TAG, "Task status change failed", error)
                        release()
                        if (target == null) graph.widgets.scheduler.refresh.invalidate()
                        else graph.widgets.scheduler.updateAndAwait(target.kind, intArrayOf(target.id), WidgetUpdateCause.Manual)
                    } finally {
                        pending?.finish()
                    }
                }
            }

            COLLECTION_ACTION_TOGGLE_SUBTASKS -> {
                val taskId = intent.getStringExtra(KgsWidgetProvider.EXTRA_TASK_RESOURCE_HREF) ?: return
                val appWidgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return
                val pending = goAsync()
                val widgets = KgsCalendarApplication.graph(context.applicationContext).widgets
                widgets.scheduler.navigation.submit { release ->
                    try {
                        widgets.returnToToday.onTap()
                        val settings = widgets.settingsStore.widgetPreferences.first()
                        val defaultExpanded = settings.tasksWidgetSubtaskDefaultMode
                            .resolveSubtasksExpandedByDefault(settings.subtasksExpandedByDefault)
                        widgets.state.taskExpansion.toggle(appWidgetId, taskId, defaultExpanded)
                        release()
                        widgets.scheduler.updateAndAwait(KgsWidgetKind.Tasks, intArrayOf(appWidgetId), WidgetUpdateCause.Interaction)
                    } finally {
                        pending?.finish()
                    }
                }
            }
        }
    }

    private fun navigate(widgets: WidgetDependencies, kind: KgsWidgetKind, id: Int, change: () -> Unit) {
        val pending = goAsync()
        widgets.scheduler.navigation.submit {
            try {
                change()
                widgets.returnToToday.onTap()
                widgets.scheduler.update(
                    kind,
                    intArrayOf(id),
                    cause = WidgetUpdateCause.Navigation,
                    onCompletion = { pending?.finish() },
                )
            } catch (error: Exception) {
                android.util.Log.e(TAG, "Widget navigation failed", error)
                pending?.finish()
                widgets.scheduler.refresh.retry()
            }
        }
    }

    private fun Intent.widgetKind(): KgsWidgetKind? = extractWidgetKind()
}

internal class WidgetNavigationAction(
    val kind: KgsWidgetKind,
    val appWidgetId: Int,
    val apply: (WidgetStateStore) -> Unit,
)

internal fun resolveWidgetNavigationAction(intent: Intent): WidgetNavigationAction? {
    val action = intent.action ?: return null
    val appWidgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
    if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return null
    return when (action) {
        KgsWidgetProvider.ACTION_MONTH_PREVIOUS,
        KgsWidgetProvider.ACTION_MONTH_NEXT,
        KgsWidgetProvider.ACTION_MONTH_TODAY -> {
            val kind = intent.extractWidgetKind() ?: return null
            if (kind != KgsWidgetKind.Month && kind != KgsWidgetKind.Multi) return null
            val command = when (action) {
                KgsWidgetProvider.ACTION_MONTH_PREVIOUS -> MonthCommand.Previous
                KgsWidgetProvider.ACTION_MONTH_NEXT -> MonthCommand.Next
                else -> MonthCommand.Today
            }
            val span = WidgetWeekSpan.fromWeeks(intent.getIntExtra(KgsWidgetProvider.EXTRA_WEEK_COUNT, 0))
            WidgetNavigationAction(kind, appWidgetId) { state ->
                state.month.apply(appWidgetId, command, span = span)
            }
        }

        KgsWidgetProvider.ACTION_DAY_PREVIOUS,
        KgsWidgetProvider.ACTION_DAY_NEXT,
        KgsWidgetProvider.ACTION_DAY_TODAY -> {
            val kind = intent.extractWidgetKind() ?: KgsWidgetKind.Day
            if (kind != KgsWidgetKind.Day) return null
            WidgetNavigationAction(KgsWidgetKind.Day, appWidgetId) { state ->
                if (action == KgsWidgetProvider.ACTION_DAY_TODAY) state.day.resetToToday(appWidgetId)
                else state.day.offset(appWidgetId, if (action == KgsWidgetProvider.ACTION_DAY_PREVIOUS) -1 else 1)
            }
        }

        KgsWidgetProvider.ACTION_DAY_TOGGLE_ALL_DAY -> {
            val kind = intent.extractWidgetKind() ?: KgsWidgetKind.Day
            if (kind != KgsWidgetKind.Day) return null
            WidgetNavigationAction(KgsWidgetKind.Day, appWidgetId) { state ->
                state.day.setAllDayExpanded(appWidgetId, !state.day.isAllDayExpanded(appWidgetId))
            }
        }

        else -> null
    }
}

private fun Intent.extractWidgetKind(): KgsWidgetKind? =
    getStringExtra(EXTRA_WIDGET_KIND)?.let { name ->
        KgsWidgetKind.entries.firstOrNull { it.name == name }
    }

/**
 * Refreshes every widget when the date changes: the day-rollover alarm at midnight, a new time zone
 * or a changed clock. A clock or zone change also moves the next rollover and the reminder alarms.
 * Also takes widgets back to today that were paged away and left alone.
 */
class KgsWidgetRefreshReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val appContext = context.applicationContext
        if (action == WidgetReturnToToday.ACTION_RETURN_TO_TODAY) {
            val widgets = KgsCalendarApplication.graph(appContext).widgets
            val pending = goAsync()
            widgets.scheduler.launch {
                try {
                    widgets.returnToToday.now()
                } finally {
                    pending.finish()
                }
            }
            return
        }
        if (action == Intent.ACTION_MY_PACKAGE_REPLACED || action == Intent.ACTION_BOOT_COMPLETED) {
            // Keep the process alive until every widget shows this build's views.
            val widgets = KgsCalendarApplication.graph(appContext).widgets
            val pending = goAsync()
            widgets.scheduler.launch {
                try {
                    // A restart ends every alarm, and nobody pages across one.
                    widgets.returnToToday.now(evenWhilePaging = true)
                    widgets.scheduler.upgrade.renderIfBuildChanged()
                } finally {
                    pending.finish()
                }
            }
            return
        }
        if (action !in REFRESH_ACTIONS) return
        val graph = KgsCalendarApplication.graph(appContext)
        val widgets = graph.widgets
        widgets.state.dataGeneration.increment()
        widgets.state.versions.invalidate(allWidgetKinds)
        val rollover = action == WidgetDayRollover.ACTION_DAY_ROLLOVER
        val pending = goAsync()
        widgets.scheduler.launch {
            try {
                if (KgsWidgetKind.entries.any(widgets.scheduler::installed)) WidgetDayRollover.schedule(appContext)
                // All-day items are stored in the zone they were read in; read them again in the new one.
                if (action == Intent.ACTION_TIMEZONE_CHANGED) runCatching { graph.reparseForCurrentZoneIfNeeded() }
                // All-day and floating reminders were planned in local time.
                if (!rollover) runCatching { ReminderScheduler.reschedule(appContext) }
                if (action != Intent.ACTION_LOCALE_CHANGED) widgets.returnToToday.reset()
                widgets.scheduler.updateAllAndAwait(if (rollover) WidgetUpdateCause.Periodic else WidgetUpdateCause.Configuration)
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        val REFRESH_ACTIONS = setOf(
            WidgetDayRollover.ACTION_DAY_ROLLOVER,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_LOCALE_CHANGED,
        )
    }
}
