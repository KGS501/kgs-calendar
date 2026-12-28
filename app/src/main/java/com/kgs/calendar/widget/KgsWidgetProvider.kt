package com.kgs.calendar.widget

import com.kgs.calendar.data.settings.WidgetWeekSpan
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Bundle
import com.kgs.calendar.KgsCalendarApplication
import com.kgs.calendar.widget.model.MonthCommand
import com.kgs.calendar.widget.update.WidgetUpdateCause
import com.kgs.calendar.widget.update.WidgetTarget
import com.kgs.calendar.widget.update.WidgetDayRollover

class KgsAgendaWidgetProvider : KgsWidgetProvider(KgsWidgetKind.Agenda)

class KgsMonthWidgetProvider : KgsWidgetProvider(KgsWidgetKind.Month)

class KgsTasksWidgetProvider : KgsWidgetProvider(KgsWidgetKind.Tasks)

class KgsMultiWidgetProvider : KgsWidgetProvider(KgsWidgetKind.Multi)

class KgsDayWidgetProvider : KgsWidgetProvider(KgsWidgetKind.Day)

abstract class KgsWidgetProvider(
    private val kind: KgsWidgetKind,
) : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        widgetDependencies(context).scheduler.update(kind, appWidgetIds, cause = WidgetUpdateCause.Periodic)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        widgetDependencies(context).scheduler.update(
            kind,
            intArrayOf(appWidgetId),
            debounceMillis = if (kind == KgsWidgetKind.Month) WIDGET_MONTH_RESIZE_DEBOUNCE_MS else 160,
            cause = WidgetUpdateCause.Resize,
        )
    }

    override fun onEnabled(context: Context) {
        widgetDependencies(context).scheduler.presenceChanged(kind)
        WidgetDayRollover.schedule(context)
    }

    override fun onDisabled(context: Context) {
        val scheduler = widgetDependencies(context).scheduler
        scheduler.presenceChanged(kind)
        val pending = goAsync()
        scheduler.launch {
            try {
                if (KgsWidgetKind.entries.none(scheduler::installed)) WidgetDayRollover.cancel(context)
            } finally {
                pending.finish()
            }
        }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        val widgets = widgetDependencies(context)
        val state = widgets.state
        widgets.scheduler.presenceChanged(kind)
        val pending = goAsync()
        widgets.scheduler.navigation.submit {
            try {
                appWidgetIds.forEach { id ->
                    widgets.scheduler.forget(WidgetTarget(kind, id))
                    if (kind == KgsWidgetKind.Month || kind == KgsWidgetKind.Multi) state.month.clear(id)
                    if (kind == KgsWidgetKind.Day) state.day.clear(id)
                    state.collectionSignatures.clear(kind, id)
                    if (kind == KgsWidgetKind.Tasks) state.taskExpansion.clear(id)
                    state.bitmapUris.clear(id)
                }
            } finally {
                pending.finish()
            }
        }
        super.onDeleted(context, appWidgetIds)
    }

    override fun onReceive(context: Context, intent: Intent) {
        val widgets = widgetDependencies(context)
        if (intent.action?.startsWith("com.kgs.calendar.widget.") == true) {
            WidgetLog.d(context, "Received widget action ${intent.action}")
        }
        when (intent.action) {
            ACTION_MONTH_PREVIOUS,
            ACTION_MONTH_NEXT,
            ACTION_MONTH_TODAY -> {
                val appWidgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                if ((kind == KgsWidgetKind.Month || kind == KgsWidgetKind.Multi) && appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                    val command = when (intent.action) {
                        ACTION_MONTH_PREVIOUS -> MonthCommand.Previous
                        ACTION_MONTH_NEXT -> MonthCommand.Next
                        else -> MonthCommand.Today
                    }
                    val span = WidgetWeekSpan.fromWeeks(intent.getIntExtra(EXTRA_WEEK_COUNT, 0))
                    navigate(widgets, appWidgetId) { widgets.state.month.apply(appWidgetId, command, span = span) }
                } else {
                    super.onReceive(context, intent)
                }
            }

            ACTION_DAY_PREVIOUS,
            ACTION_DAY_NEXT,
            ACTION_DAY_TODAY -> {
                val appWidgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                if (kind == KgsWidgetKind.Day && appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                    navigate(widgets, appWidgetId) {
                        if (intent.action == ACTION_DAY_TODAY) widgets.state.day.resetToToday(appWidgetId)
                        else widgets.state.day.offset(appWidgetId, if (intent.action == ACTION_DAY_PREVIOUS) -1 else 1)
                    }
                } else {
                    super.onReceive(context, intent)
                }
            }

            ACTION_DAY_TOGGLE_ALL_DAY -> {
                val appWidgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                if (kind == KgsWidgetKind.Day && appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                    navigate(widgets, appWidgetId) {
                        val day = widgets.state.day
                        day.setAllDayExpanded(appWidgetId, !day.isAllDayExpanded(appWidgetId))
                    }
                } else {
                    super.onReceive(context, intent)
                }
            }

            ACTION_TASKS_SORT_NEXT -> {
                if (kind == KgsWidgetKind.Tasks) {
                    val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                    val pending = goAsync()
                    widgets.scheduler.navigation.submit { release ->
                        try {
                            widgets.cycleTasksSort()
                            release()
                            if (id > 0) widgets.scheduler.updateAndAwait(kind, intArrayOf(id), WidgetUpdateCause.Interaction)
                            // The shared settings observer updates the remaining instances.
                        } finally {
                            pending.finish()
                        }
                    }
                } else {
                    super.onReceive(context, intent)
                }
            }

            ACTION_REFRESH -> {
                val appWidgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                updateAsync(
                    widgets = widgets,
                    appWidgetIds = appWidgetId
                        .takeIf { it != AppWidgetManager.INVALID_APPWIDGET_ID }
                        ?.let { intArrayOf(it) },
                    cause = WidgetUpdateCause.Manual,
                )
            }

            Intent.ACTION_CONFIGURATION_CHANGED -> {
                updateAsync(
                    widgets = widgets,
                    forceFullDayUpdate = kind == KgsWidgetKind.Day,
                    cause = WidgetUpdateCause.Configuration,
                )
            }

            AppWidgetManager.ACTION_APPWIDGET_UPDATE -> {
                widgets.scheduler.presenceChanged(kind)
                updateAsync(
                    widgets = widgets,
                    appWidgetIds = intent.getIntArrayExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS),
                    cause = WidgetUpdateCause.Periodic,
                )
            }

            AppWidgetManager.ACTION_APPWIDGET_OPTIONS_CHANGED -> {
                val appWidgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                if (appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                    val pending = goAsync()
                    widgets.scheduler.update(
                        kind,
                        intArrayOf(appWidgetId),
                        debounceMillis = if (kind == KgsWidgetKind.Month) WIDGET_MONTH_RESIZE_DEBOUNCE_MS else 160,
                        cause = WidgetUpdateCause.Resize,
                        onCompletion = pending::finish,
                    )
                } else {
                    super.onReceive(context, intent)
                }
            }

            else -> super.onReceive(context, intent)
        }
    }

    private fun navigate(widgets: WidgetDependencies, id: Int, change: () -> Unit) {
        val pending = goAsync()
        widgets.scheduler.navigation.submit {
            try {
                change()
                widgets.returnToToday.onTap()
                widgets.scheduler.update(kind, intArrayOf(id), cause = WidgetUpdateCause.Navigation, onCompletion = pending::finish)
            } catch (error: Exception) {
                android.util.Log.e(TAG, "Widget navigation failed", error)
                pending.finish()
                widgets.scheduler.refresh.retry()
            }
        }
    }

    private fun updateAsync(
        widgets: WidgetDependencies,
        appWidgetIds: IntArray? = null,
        forceFullDayUpdate: Boolean = false,
        cause: WidgetUpdateCause = WidgetUpdateCause.Unknown,
    ) {
        val pendingResult = goAsync()
        widgets.scheduler.update(
            kind = kind,
            appWidgetIds = appWidgetIds,
            forceFullDayUpdate = forceFullDayUpdate,
            cause = cause,
            onCompletion = pendingResult::finish,
        )
    }

    private fun widgetDependencies(context: Context): WidgetDependencies =
        KgsCalendarApplication.graph(context).widgets

    companion object {
        const val ACTION_REFRESH = "com.kgs.calendar.widget.REFRESH"
        const val ACTION_MONTH_PREVIOUS = "com.kgs.calendar.widget.MONTH_PREVIOUS"
        const val ACTION_MONTH_NEXT = "com.kgs.calendar.widget.MONTH_NEXT"
        const val ACTION_MONTH_TODAY = "com.kgs.calendar.widget.MONTH_TODAY"
        const val ACTION_DAY_PREVIOUS = "com.kgs.calendar.widget.DAY_PREVIOUS"
        const val ACTION_DAY_NEXT = "com.kgs.calendar.widget.DAY_NEXT"
        const val ACTION_DAY_TODAY = "com.kgs.calendar.widget.DAY_TODAY"
        const val ACTION_DAY_TOGGLE_ALL_DAY = "com.kgs.calendar.widget.DAY_TOGGLE_ALL_DAY"
        const val ACTION_TASKS_SORT_NEXT = "com.kgs.calendar.widget.TASKS_SORT_NEXT"
        const val ACTION_COLLECTION_CLICK = "com.kgs.calendar.widget.COLLECTION_CLICK"
        const val EXTRA_WEEK_COUNT = "com.kgs.calendar.widget.WEEK_COUNT"
        const val EXTRA_TASK_RESOURCE_HREF = "com.kgs.calendar.widget.TASK_RESOURCE_HREF"

        /** RECURRENCE-ID of the tapped occurrence of a recurring task; absent for single tasks. */
        const val EXTRA_TASK_OCCURRENCE_MILLIS = "com.kgs.calendar.widget.TASK_OCCURRENCE_MILLIS"
    }
}
