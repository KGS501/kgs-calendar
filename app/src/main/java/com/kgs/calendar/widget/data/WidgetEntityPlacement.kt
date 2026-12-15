package com.kgs.calendar.widget.data

import com.kgs.calendar.time.*
import kotlinx.datetime.*
import com.kgs.calendar.domain.task.isTimedMultiDayMiddleOn
import com.kgs.calendar.data.local.entity.EventEntity
import com.kgs.calendar.data.local.entity.TaskEntity
import com.kgs.calendar.ui.layout.timedPlacementOn
import com.kgs.calendar.domain.task.effectiveStatus
import com.kgs.calendar.domain.time.toDate
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import com.kgs.calendar.time.ZoneId
import com.kgs.calendar.time.ChronoUnit

internal fun TaskEntity.widgetTaskDate(zoneId: ZoneId = ZoneId.systemDefault()): LocalDate? =
    (startAtMillis ?: dueAtMillis)?.let { Instant.ofEpochMilli(it).atZone(zoneId).toLocalDate() }

internal fun TaskEntity.widgetStatusGlyph(): String = when (effectiveStatus()) {
    "COMPLETED" -> "\u2713"
    "IN-PROCESS" -> "\u25D0"
    "CANCELLED" -> "\u00D7"
    else -> "\u25CB"
}

internal fun TaskEntity.visibleDates(start: LocalDate, endExclusive: LocalDate, zoneId: ZoneId = ZoneId.systemDefault()): List<LocalDate> {
    val first = startAtMillis?.toDate(zoneId) ?: dueAtMillis?.toDate(zoneId) ?: return emptyList()
    val last = (dueAtMillis?.toDate(zoneId) ?: startAtMillis?.toDate(zoneId) ?: first).coerceAtLeast(first)
    val from = if (first.isBefore(start)) start else first
    val to = if (!last.isBefore(endExclusive)) endExclusive.minusDays(1) else last
    if (to.isBefore(from)) return emptyList()
    val days = ChronoUnit.DAYS.between(from, to).toInt()
    return (0..days).map { from.plusDays(it.toLong()) }
}

// Only the clock minutes are stored. The host chooses the height when it measures the grid.
internal fun EventEntity.widgetTimedPlacementOn(day: LocalDate, zoneId: ZoneId): Pair<Int, Int>? =
    timedPlacementOn(day, hourHeightDp = 60f, zone = zoneId)?.let { it.startMinute to it.endMinute }

internal fun TaskEntity.widgetTimedPlacementOn(day: LocalDate, zoneId: ZoneId): Pair<Int, Int>? =
    timedPlacementOn(day, hourHeightDp = 60f, zone = zoneId)?.let { it.startMinute to it.endMinute }

internal fun TaskEntity.isWidgetFullDayTaskOn(day: LocalDate, zoneId: ZoneId = ZoneId.systemDefault()): Boolean {
    if (isTimedMultiDayMiddleOn(day, zoneId)) return true
    if (startAtMillis == null && dueAtMillis == null) return false
    if ((startAtMillis != null && startHasTime) || (dueAtMillis != null && dueHasTime)) return false
    return day in visibleDates(day, day.plusDays(1), zoneId)
}

internal fun Pair<Int, Int>.timeRangeText(): String =
    "${first.minuteOfDayText()}-${second.minuteOfDayText()}"

internal fun Int.minuteOfDayText(): String {
    val bounded = coerceIn(0, 24 * 60)
    val hour = (bounded / 60).coerceAtMost(24)
    val minute = bounded % 60
    return "%02d:%02d".format(hour, minute)
}
