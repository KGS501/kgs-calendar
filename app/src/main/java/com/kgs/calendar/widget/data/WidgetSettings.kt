package com.kgs.calendar.widget.data

import android.content.Context
import com.kgs.calendar.time.now
import com.kgs.calendar.widget.model.WidgetWeekWindow
import kotlinx.datetime.LocalDate
import android.content.res.Configuration
import com.kgs.calendar.data.settings.AppColorMode
import com.kgs.calendar.data.settings.AppThemeMode
import com.kgs.calendar.data.settings.WidgetColorMode
import com.kgs.calendar.data.settings.WidgetPreferences
import com.kgs.calendar.data.settings.WidgetThemeMode
import com.kgs.calendar.widget.KgsWidgetKind
import com.kgs.calendar.widget.model.WidgetRenderSettings
import com.kgs.calendar.widget.toLocale

// The observer compares the exact inputs used by each renderer. A new setting consumed here
// automatically participates in invalidation, including effective FollowApp overrides.
internal fun WidgetPreferences.forWidget(
    context: Context,
    kind: KgsWidgetKind,
    anchor: LocalDate = LocalDate.now(),
): WidgetRenderSettings {
    val (theme, color) = when (kind) {
        KgsWidgetKind.Agenda -> agendaWidgetThemeMode to agendaWidgetColorMode
        KgsWidgetKind.Tasks -> tasksWidgetThemeMode to tasksWidgetColorMode
        KgsWidgetKind.Multi -> multiWidgetThemeMode to multiWidgetColorMode
        KgsWidgetKind.Month -> monthWidgetThemeMode to monthWidgetColorMode
        KgsWidgetKind.Day -> dayWidgetThemeMode to dayWidgetColorMode
    }
    val common = WidgetRenderSettings(
        locale = languageMode.toLocale(context),
        collectionVisibility = collectionVisibility,
        themeMode = theme.resolve(themeMode),
        colorMode = color.resolve(colorMode),
        systemNightMode = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK,
        taskColorMode = taskColorMode,
        priorityAnimationsEnabled = kind != KgsWidgetKind.Month && priorityAnimationsEnabled,
    )
    return when (kind) {
        KgsWidgetKind.Tasks -> common.copy(
            // The app's task list hides closed subtasks with the same setting.
            showCompletedTasks = showCompletedTasksInCalendar,
            subtasksExpandedByDefault = subtasksExpandedByDefault,
            tasksWidgetDisplayMode = tasksWidgetDisplayMode,
            tasksWidgetIncludeOverdue = tasksWidgetIncludeOverdue,
            tasksWidgetSortMode = tasksWidgetSortMode,
            tasksWidgetCreateMode = tasksWidgetCreateMode,
            tasksWidgetSubtaskDefaultMode = tasksWidgetSubtaskDefaultMode,
        )
        KgsWidgetKind.Month -> common.copy(
            firstDayOfWeek = firstDayOfWeek,
            weekWindow = WidgetWeekWindow.from(visibleWeeks.month, anchor, firstDayOfWeek),
        )
        KgsWidgetKind.Agenda -> common.copy(
            showCompletedTasks = showCompletedTasksInCalendar,
            firstDayOfWeek = if (showCalendarWeeks) firstDayOfWeek else common.firstDayOfWeek,
            showCalendarWeeks = showCalendarWeeks,
        )
        KgsWidgetKind.Multi -> common.copy(
            firstDayOfWeek = firstDayOfWeek,
            showCompletedTasks = showCompletedTasksInCalendar,
            showCalendarWeeks = showCalendarWeeks,
            multiWidgetMonthPercent = multiWidgetMonthPercent,
            weekWindow = WidgetWeekWindow.from(visibleWeeks.multi, anchor, firstDayOfWeek),
        )
        KgsWidgetKind.Day -> common.copy(
            showCompletedTasks = showCompletedTasksInCalendar,
            maxVisibleAllDayItems = maxVisibleAllDayItems,
            dayWidgetScalePercent = dayWidgetScalePercent,
            dayWidgetStartHour = dayWidgetStartHour,
            dayWidgetStartAtCurrentHour = dayWidgetStartAtCurrentHour,
        )
    }
}

private fun WidgetThemeMode.resolve(appThemeMode: AppThemeMode): AppThemeMode = when (this) {
    WidgetThemeMode.FollowApp -> appThemeMode
    WidgetThemeMode.KgsBlue -> AppThemeMode.KgsBlue
    WidgetThemeMode.KgsWarm -> AppThemeMode.KgsWarm
    WidgetThemeMode.KgsFresh -> AppThemeMode.KgsFresh
    WidgetThemeMode.SystemDynamic -> AppThemeMode.SystemDynamic
}

private fun WidgetColorMode.resolve(appColorMode: AppColorMode): AppColorMode = when (this) {
    WidgetColorMode.FollowApp -> appColorMode
    WidgetColorMode.FollowOs -> AppColorMode.Auto
    WidgetColorMode.Light -> AppColorMode.Light
    WidgetColorMode.Dark -> AppColorMode.Dark
}
