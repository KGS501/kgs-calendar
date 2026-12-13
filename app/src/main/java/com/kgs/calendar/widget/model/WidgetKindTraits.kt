package com.kgs.calendar.widget.model

import android.content.Context
import com.kgs.calendar.R
import com.kgs.calendar.data.settings.WidgetTaskDisplayMode
import com.kgs.calendar.data.settings.WidgetTaskSortMode
import com.kgs.calendar.data.settings.WidgetTaskSubtaskDefaultMode
import com.kgs.calendar.widget.KgsWidgetKind

internal val KgsWidgetKind.usesCollectionList: Boolean
    get() = this != KgsWidgetKind.Month && this != KgsWidgetKind.Day

internal fun KgsWidgetKind.emptyText(context: Context): String = when (this) {
    KgsWidgetKind.Tasks -> context.getString(R.string.no_scheduled_open_tasks)
    else -> context.getString(R.string.no_events_or_tasks)
}

internal fun WidgetTaskDisplayMode.widgetLabel(context: Context): String = when (this) {
    WidgetTaskDisplayMode.Planned -> context.getString(R.string.planned_tasks)
    WidgetTaskDisplayMode.Unplanned -> context.getString(R.string.unplanned_tasks)
    WidgetTaskDisplayMode.Today -> context.getString(R.string.tasks_for_today)
}

internal fun WidgetTaskSortMode.widgetLabel(context: Context): String = when (this) {
    WidgetTaskSortMode.Date -> context.getString(R.string.date)
    WidgetTaskSortMode.Priority -> context.getString(R.string.priority)
    WidgetTaskSortMode.Status -> context.getString(R.string.status)
}

internal fun WidgetTaskSortMode.next(): WidgetTaskSortMode =
    WidgetTaskSortMode.entries[(ordinal + 1) % WidgetTaskSortMode.entries.size]

internal fun WidgetTaskSubtaskDefaultMode.resolveSubtasksExpandedByDefault(appDefault: Boolean): Boolean = when (this) {
    WidgetTaskSubtaskDefaultMode.FollowApp -> appDefault
    WidgetTaskSubtaskDefaultMode.Open -> true
    WidgetTaskSubtaskDefaultMode.Closed -> false
}

internal fun KgsWidgetKind.usesAgendaCollectionStyle(): Boolean =
    this == KgsWidgetKind.Agenda || this == KgsWidgetKind.Day || this == KgsWidgetKind.Multi
