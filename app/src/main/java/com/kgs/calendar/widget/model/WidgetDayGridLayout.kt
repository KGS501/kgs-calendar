package com.kgs.calendar.widget.model

import com.kgs.calendar.time.*
import kotlinx.datetime.*
import com.kgs.calendar.ui.time.weekdayDayFormatter
import com.kgs.calendar.widget.WIDGET_DAY_END_HOUR
import com.kgs.calendar.widget.WIDGET_DAY_START_HOUR
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import com.kgs.calendar.time.ZoneId
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

internal fun widgetDayGridRows(
    timeline: WidgetDayTimeline,
    settings: WidgetRenderSettings,
    nextTimeline: WidgetDayTimeline?,
    zoneId: ZoneId,
    today: LocalDate,
): List<WidgetDayGridRow> {
    val now = LocalTime.now(zoneId)
    val hourRowHeightDp = settings.dayWidgetHourRowHeightDp()
    val useCurrentHourStart = settings.dayWidgetStartAtCurrentHour && timeline.day == today
    val firstVisibleHour = settings.firstVisibleDayHour(timeline.day, today, now)
    val primaryRows = dayGridRowsForTimeline(
        timeline = timeline,
        settings = settings,
        now = now,
        today = today,
        hourRowHeightDp = hourRowHeightDp,
        firstVisibleHour = firstVisibleHour,
        lastVisibleHour = WIDGET_DAY_END_HOUR,
    )
    if (!useCurrentHourStart || firstVisibleHour == WIDGET_DAY_START_HOUR || nextTimeline == null) {
        return primaryRows
    }
    val nextRows = dayGridRowsForTimeline(
        timeline = nextTimeline,
        settings = settings,
        now = now,
        today = today,
        hourRowHeightDp = hourRowHeightDp,
        firstVisibleHour = WIDGET_DAY_START_HOUR,
        lastVisibleHour = firstVisibleHour - 1,
    )
    val boundaryRow = WidgetDayGridRow(
        day = nextTimeline.day,
        hour = null,
        hourRowHeightDp = hourRowHeightDp,
        daySwitchLabel = nextTimeline.day.format(weekdayDayFormatter(settings.locale)),
        priorityAnimationsEnabled = false,
    )
    return primaryRows + boundaryRow + nextRows
}

internal fun WidgetRenderSettings.firstVisibleDayHour(day: LocalDate, today: LocalDate, now: LocalTime): Int = when {
    !dayWidgetStartAtCurrentHour -> dayWidgetStartHour
    day == today -> now.hour
    else -> WIDGET_DAY_START_HOUR
}.coerceIn(WIDGET_DAY_START_HOUR, WIDGET_DAY_END_HOUR)

internal data class BitmapDayHours(val first: Int, val count: Int, val rowHeightDp: Float)

/**
 * The hours the pre-Android 12 bitmap shows. It cannot scroll, so it holds the whole day as long as
 * the rows stay legible. Otherwise it starts at [firstVisibleHour] and holds more hours than should
 * fit in [availableDp], because the widget can be taller than the launcher says.
 */
internal fun bitmapDayHours(availableDp: Float, firstVisibleHour: Int): BitmapDayHours {
    val allHours = WIDGET_DAY_END_HOUR - WIDGET_DAY_START_HOUR + 1
    val wholeDayRow = (availableDp - BITMAP_DAY_FADE_DP) / allHours
    if (wholeDayRow >= BITMAP_DAY_MIN_ROW_DP) return BitmapDayHours(WIDGET_DAY_START_HOUR, allHours, wholeDayRow)
    val fitting = ceil(availableDp / BITMAP_DAY_WINDOW_ROW_DP).toInt().coerceIn(1, allHours)
    val first = firstVisibleHour.coerceIn(WIDGET_DAY_START_HOUR, WIDGET_DAY_END_HOUR + 1 - fitting)
    val drawn = (fitting * 2).coerceAtMost(WIDGET_DAY_END_HOUR + 1 - first)
    return BitmapDayHours(first, drawn, BITMAP_DAY_WINDOW_ROW_DP)
}

private const val BITMAP_DAY_FADE_DP = 14f
private const val BITMAP_DAY_MIN_ROW_DP = 4f
private const val BITMAP_DAY_WINDOW_ROW_DP = 14f

private fun dayGridRowsForTimeline(
    timeline: WidgetDayTimeline,
    settings: WidgetRenderSettings,
    now: LocalTime,
    today: LocalDate,
    hourRowHeightDp: Float,
    firstVisibleHour: Int,
    lastVisibleHour: Int,
): List<WidgetDayGridRow> {
    if (firstVisibleHour > lastVisibleHour) return emptyList()
    val allTimedItems = timeline.timedItems
    val spanningRanges = allTimedItems.asSequence()
        .mapNotNull { layout ->
            val firstHour = (layout.startMinute / 60).coerceIn(WIDGET_DAY_START_HOUR, WIDGET_DAY_END_HOUR)
            val occupiedLastHour = ((layout.endMinute - 1).coerceAtLeast(layout.startMinute) / 60)
                .coerceIn(WIDGET_DAY_START_HOUR, WIDGET_DAY_END_HOUR)
            val clippedFirst = max(firstHour, firstVisibleHour)
            val clippedLast = min(occupiedLastHour, lastVisibleHour)
            if (clippedLast > clippedFirst) clippedFirst..clippedLast else null
        }
        .toList()
    val groupedRanges = spanningRanges
        .sortedBy { it.first }
        .fold(mutableListOf<IntRange>()) { merged, range ->
            val clipped = max(range.first, firstVisibleHour)..min(range.last, lastVisibleHour)
            if (clipped.first > clipped.last) return@fold merged
            val previous = merged.lastOrNull()
            if (previous != null && clipped.first <= previous.last) {
                merged[merged.lastIndex] = previous.first..max(previous.last, clipped.last)
            } else {
                merged += clipped
            }
            merged
        }

    fun row(
        startHour: Int,
        hourCount: Int,
    ): WidgetDayGridRow {
        val startMinute = startHour * 60
        val endMinute = (startHour + hourCount) * 60
        return WidgetDayGridRow(
            day = timeline.day,
            hour = startHour,
            hourCount = hourCount,
            hourRowHeightDp = hourRowHeightDp,
            timedItems = layoutWidgetDayTimedItems(allTimedItems, hourRowHeightDp, startMinute, endMinute, timeline.fontScale),
            nowMinute = if (
                timeline.day == today &&
                now.hour in startHour until (startHour + hourCount)
            ) {
                now.hour * 60 + now.minute
            } else {
                null
            },
            priorityAnimationsEnabled = settings.priorityAnimationsEnabled,
        )
    }

    return buildList {
        var hour = firstVisibleHour
        var groupedIndex = 0
        while (hour <= lastVisibleHour) {
            val grouped = groupedRanges.getOrNull(groupedIndex)
            if (grouped != null && hour in grouped) {
                val groupedStart = max(hour, grouped.first)
                val groupedLast = min(grouped.last, lastVisibleHour)
                add(row(groupedStart, groupedLast - groupedStart + 1))
                hour = groupedLast + 1
                groupedIndex++
            } else {
                add(row(startHour = hour, hourCount = 1))
                hour++
            }
        }
    }
}
