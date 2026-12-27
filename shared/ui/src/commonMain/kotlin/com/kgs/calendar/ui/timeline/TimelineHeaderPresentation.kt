package com.kgs.calendar.ui

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

enum class TimelineDayHeaderMode {
    Portrait,
    Landscape,
    LandscapeCompact,
}

data class TimelineHeaderPresentation(
    val mode: TimelineDayHeaderMode,
    val height: Dp,
    val weekLabelHeight: Dp,
    val weekLabelTopOffset: Dp,
    val allowTopOverflow: Boolean,
    val weekLabelFontSize: Float,
    val multiDayControlsHeight: Dp,
    val multiDayControlsTopOffset: Dp,
    val showAllDaySection: Boolean,
)

/** The date's circle in a portrait header, below the weekday. */
internal val PortraitDayCircleSize = 40.dp

/** [weekdayLineHeight] is the height of the portrait header's weekday, which grows with the font size. */
fun timelineHeaderPresentation(
    isLandscape: Boolean,
    landscapeCompactRequested: Boolean,
    showCalendarWeeks: Boolean = false,
    weekdayLineHeight: Dp = 16.dp,
): TimelineHeaderPresentation = when {
    !isLandscape -> TimelineHeaderPresentation(
        mode = TimelineDayHeaderMode.Portrait,
        height = maxOf(56.dp, PortraitDayCircleSize + weekdayLineHeight) + if (showCalendarWeeks) 28.dp else 0.dp,
        weekLabelHeight = if (showCalendarWeeks) 28.dp else 0.dp,
        weekLabelTopOffset = if (showCalendarWeeks) (-10).dp else 0.dp,
        allowTopOverflow = showCalendarWeeks,
        weekLabelFontSize = 16f,
        multiDayControlsHeight = 56.dp,
        multiDayControlsTopOffset = if (showCalendarWeeks) 28.dp else 0.dp,
        showAllDaySection = true,
    )
    landscapeCompactRequested -> TimelineHeaderPresentation(
        mode = TimelineDayHeaderMode.LandscapeCompact,
        height = 30.dp + if (showCalendarWeeks) 23.dp else 0.dp,
        weekLabelHeight = if (showCalendarWeeks) 23.dp else 0.dp,
        weekLabelTopOffset = if (showCalendarWeeks) (-10).dp else 0.dp,
        allowTopOverflow = showCalendarWeeks,
        weekLabelFontSize = 15f,
        multiDayControlsHeight = 56.dp,
        multiDayControlsTopOffset = if (showCalendarWeeks) (-6).dp else (-4).dp,
        showAllDaySection = false,
    )
    else -> TimelineHeaderPresentation(
        mode = TimelineDayHeaderMode.Landscape,
        height = 44.dp + if (showCalendarWeeks) 26.dp else 0.dp,
        weekLabelHeight = if (showCalendarWeeks) 26.dp else 0.dp,
        weekLabelTopOffset = if (showCalendarWeeks) (-10).dp else 0.dp,
        allowTopOverflow = showCalendarWeeks,
        weekLabelFontSize = 16f,
        multiDayControlsHeight = 56.dp,
        multiDayControlsTopOffset = if (showCalendarWeeks) 14.dp else (-4).dp,
        showAllDaySection = true,
    )
}
