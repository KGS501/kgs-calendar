package com.kgs.calendar.domain.model

import com.kgs.calendar.time.*
import kotlinx.datetime.*
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import com.kgs.calendar.time.TemporalAdjusters

const val WEEK_DAY_COUNT = 7

fun calendarViewModeForOrientation(
    selectedView: CalendarViewMode,
    isLandscape: Boolean,
): CalendarViewMode = if (isLandscape && selectedView == CalendarViewMode.Day) {
    CalendarViewMode.ThreeDay
} else {
    selectedView
}

fun LocalDate.startOfWeek(firstDayOfWeek: DayOfWeek): LocalDate =
    with(TemporalAdjusters.previousOrSame(firstDayOfWeek))

fun timelineDayCount(
    viewMode: CalendarViewMode,
    weekViewEnabled: Boolean,
    multiDayCount: Int,
): Int = when (viewMode) {
    CalendarViewMode.Day -> 1
    CalendarViewMode.ThreeDay -> if (weekViewEnabled) WEEK_DAY_COUNT else multiDayCount.coerceMultiDayCount()
    else -> 1
}

fun timelineAnchorDate(
    date: LocalDate,
    viewMode: CalendarViewMode,
    weekViewEnabled: Boolean,
    firstDayOfWeek: DayOfWeek,
): LocalDate = if (viewMode == CalendarViewMode.ThreeDay && weekViewEnabled) {
    date.startOfWeek(firstDayOfWeek)
} else {
    date
}

fun timelineEntryDate(
    date: LocalDate,
    viewMode: CalendarViewMode,
    weekViewEnabled: Boolean,
    firstDayOfWeek: DayOfWeek,
): LocalDate = timelineAnchorDate(date, viewMode, weekViewEnabled, firstDayOfWeek)

/**
 * The day that the 1-day view opens after the week from [weekStart] on: [dayBefore], from which the week was
 * opened, or else [today], as far as the week has them, or else its first day.
 */
fun dayAfterWeek(weekStart: LocalDate, dayBefore: LocalDate?, today: LocalDate): LocalDate {
    val week = weekStart..weekStart.plusDays(WEEK_DAY_COUNT - 1L)
    return listOfNotNull(dayBefore, today).firstOrNull { it in week } ?: weekStart
}

fun timelineRestoreDate(
    date: LocalDate,
    viewMode: CalendarViewMode,
    weekViewEnabled: Boolean,
    firstDayOfWeek: DayOfWeek,
): LocalDate = timelineAnchorDate(date, viewMode, weekViewEnabled, firstDayOfWeek)

fun timelineVisibleAnchor(
    date: LocalDate,
    viewMode: CalendarViewMode,
    weekViewEnabled: Boolean,
    fullWeekSwipeEnabled: Boolean,
    firstDayOfWeek: DayOfWeek,
): LocalDate = if (fullWeekSwipeEnabled) {
    timelineAnchorDate(date, viewMode, weekViewEnabled, firstDayOfWeek)
} else {
    date
}
