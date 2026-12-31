package com.kgs.calendar.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Bundle
import com.kgs.calendar.KgsCalendarApplication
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
                pending?.finish()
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
                pending?.finish()
            }
        }
        super.onDeleted(context, appWidgetIds)
    }

    override fun onReceive(context: Context, intent: Intent) {
        // Internal widget actions (navigation, sort, all-day toggle, manual refresh) are handled
        // exclusively by the non-exported KgsWidgetActionReceiver; this exported AppWidgetProvider
        // only processes standard AppWidget and system configuration broadcasts.
        when (intent.action) {
            Intent.ACTION_CONFIGURATION_CHANGED -> {
                val widgets = widgetDependencies(context)
                updateAsync(
                    widgets = widgets,
                    forceFullDayUpdate = kind == KgsWidgetKind.Day,
                    cause = WidgetUpdateCause.Configuration,
                )
            }

            AppWidgetManager.ACTION_APPWIDGET_UPDATE -> {
                val widgets = widgetDependencies(context)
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
                    val widgets = widgetDependencies(context)
                    val pending = goAsync()
                    widgets.scheduler.update(
                        kind,
                        intArrayOf(appWidgetId),
                        debounceMillis = if (kind == KgsWidgetKind.Month) WIDGET_MONTH_RESIZE_DEBOUNCE_MS else 160,
                        cause = WidgetUpdateCause.Resize,
                        onCompletion = { pending?.finish() },
                    )
                } else {
                    super.onReceive(context, intent)
                }
            }

            else -> super.onReceive(context, intent)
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
            onCompletion = { pendingResult?.finish() },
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
