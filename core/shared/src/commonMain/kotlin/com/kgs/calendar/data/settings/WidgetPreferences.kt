package com.kgs.calendar.data.settings

import com.kgs.calendar.domain.source.CollectionVisibility
import kotlinx.datetime.DayOfWeek

/** Decoded from a single DataStore emission, with the same defaults as the app. */
data class WidgetPreferences(
    val agendaWidgetColorMode: WidgetColorMode,
    val agendaWidgetThemeMode: WidgetThemeMode,
    val collectionVisibility: CollectionVisibility,
    val colorMode: AppColorMode,
    val dayWidgetColorMode: WidgetColorMode,
    val dayWidgetScalePercent: Int,
    val dayWidgetStartAtCurrentHour: Boolean,
    val dayWidgetStartHour: Int,
    val dayWidgetThemeMode: WidgetThemeMode,
    val firstDayOfWeek: DayOfWeek,
    val languageMode: AppLanguageMode,
    val maxVisibleAllDayItems: Int,
    val monthWidgetColorMode: WidgetColorMode,
    val monthWidgetThemeMode: WidgetThemeMode,
    val multiWidgetColorMode: WidgetColorMode,
    val multiWidgetMonthPercent: Int,
    val visibleWeeks: WidgetWeekSettings,
    val multiWidgetThemeMode: WidgetThemeMode,
    val priorityAnimationsEnabled: Boolean,
    val showCompletedTasksInCalendar: Boolean,
    val subtasksExpandedByDefault: Boolean,
    val taskColorMode: TaskColorMode,
    val tasksWidgetColorMode: WidgetColorMode,
    val tasksWidgetCreateMode: WidgetTaskCreateMode,
    val tasksWidgetDisplayMode: WidgetTaskDisplayMode,
    val tasksWidgetIncludeOverdue: Boolean,
    val tasksWidgetSortMode: WidgetTaskSortMode,
    val tasksWidgetSubtaskDefaultMode: WidgetTaskSubtaskDefaultMode,
    val tasksWidgetThemeMode: WidgetThemeMode,
    val themeMode: AppThemeMode,
    val showCalendarWeeks: Boolean = false,
)
