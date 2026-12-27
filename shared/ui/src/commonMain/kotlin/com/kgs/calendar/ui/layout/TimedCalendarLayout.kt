package com.kgs.calendar.ui.layout

import com.kgs.calendar.time.*
import kotlinx.datetime.*
import com.kgs.calendar.data.local.entity.EventEntity
import com.kgs.calendar.data.local.entity.TaskEntity
import com.kgs.calendar.domain.event.isTimedMultiDayMiddleOn
import com.kgs.calendar.domain.task.isTimedMultiDayMiddleOn
import com.kgs.calendar.domain.time.clockMinutesOn
import com.kgs.calendar.ui.calendar.DayEndHour
import com.kgs.calendar.ui.calendar.DayStartHour
import com.kgs.calendar.ui.calendar.DefaultTaskDurationMillis
import kotlinx.datetime.LocalDate
import com.kgs.calendar.time.ZoneId
import kotlin.math.max
import kotlin.math.min

data class TimedPlacement(
    val topDp: Float,
    val heightDp: Float,
    val startMinute: Int,
    val endMinute: Int,
)

sealed interface TimedCalendarItem {
    val placement: TimedPlacement

    data class EventItem(val event: EventEntity, override val placement: TimedPlacement) : TimedCalendarItem
    data class TaskItem(val task: TaskEntity, override val placement: TimedPlacement) : TimedCalendarItem
}

data class TimedCalendarLayout(
    val item: TimedCalendarItem,
    val placement: TimedPlacement,
    val column: TimelineLane,
) {
    val lane: Int get() = column.index
    val laneCount: Int get() = column.count
}

fun layoutTimedItemsForDay(
    day: LocalDate,
    hourHeightDp: Float,
    events: List<EventEntity>,
    tasks: List<TaskEntity>,
    fontScale: Float = 1f,
    priorityLabels: Boolean = false,
    sideBySideColumns: Int = 1,
): List<TimedCalendarLayout> {
    val pending = buildList {
        events.forEach { event ->
            event.timedPlacementOn(day, hourHeightDp)?.let { add(TimedCalendarItem.EventItem(event, it)) }
        }
        tasks.forEach { task ->
            task.timedPlacementOn(day, hourHeightDp)?.let { add(TimedCalendarItem.TaskItem(task, it)) }
        }
    }
    val cards = pending.map { item ->
        val p = item.placement
        val task = (item as? TimedCalendarItem.TaskItem)?.task
        val event = (item as? TimedCalendarItem.EventItem)?.event
        val key = event?.let { "event:${it.resourceHref}:${it.startsAtMillis}" }
            ?: "task:${task?.resourceHref}:${task?.startAtMillis ?: task?.dueAtMillis}"
        val titleLines = if (p.heightDp >= 43f) 2 else 1
        val locationLines = when {
            (task?.location ?: event?.location).isNullOrBlank() -> 0
            p.heightDp >= 86f -> 4
            p.heightDp >= 68f -> 3
            p.heightDp >= 52f -> 2
            p.heightDp >= 40f -> 1
            else -> 0
        }
        val hasPriority = priorityLabels && task?.priority in 1..9 && p.heightDp >= 35f
        val lines = maxOf(locationLines, if (hasPriority) 1 else 0)
        // Participant avatars can occupy the bottom edge. Leave that whole card unobstructed.
        val headerHeight = if (!event?.attendeesJson.isNullOrBlank() && event.attendeesJson != "[]") p.heightDp
            else maxOf(24f, 8f + fontScale * (titleLines * 13 + lines * 12))
        // Use the same minute-to-dp calculation on both sides of a touching boundary.
        val bottom = maxOf(p.topDp + 4f, p.endMinute / 60f * hourHeightDp)
        TimelineCard(item, key, p.topDp, bottom, headerHeight)
    }
    return placeTimelineCards(cards, sideBySideColumns).map { (card, column) ->
        TimedCalendarLayout(card.item, card.item.placement, column)
    }
}

/**
 * The day's timeline from [DayStartHour] to the end of [DayEndHour], in epoch millis. Runs for every item
 * on every visible day, also on each frame of a pinch zoom, so it converts each end only once.
 */
private fun LocalDate.visibleTimelineMillis(zone: ZoneId): Pair<Long, Long> {
    val start = LocalDateTime(this, LocalTime(DayStartHour, 0)).toEpochMillis(zone)
    val endLocal = if (DayEndHour == 23) LocalDateTime(plusDays(1), LocalTime(0, 0)) else LocalDateTime(this, LocalTime(DayEndHour + 1, 0))
    return start to endLocal.toEpochMillis(zone)
}

fun EventEntity.timedPlacementOn(day: LocalDate, hourHeightDp: Float, zone: ZoneId = ZoneId.systemDefault()): TimedPlacement? {
    if (allDay || isTimedMultiDayMiddleOn(day, zone)) return null
    val (visibleStart, visibleEnd) = day.visibleTimelineMillis(zone)
    val overlapStart = max(startsAtMillis, visibleStart)
    val effectiveEnd = if (endsAtMillis - startsAtMillis <= NearZeroTimedEventThresholdMillis) {
        startsAtMillis + MinimumTimedEventVisualDurationMillis
    } else {
        endsAtMillis
    }
    val overlapEnd = min(effectiveEnd, visibleEnd)
    if (overlapEnd <= overlapStart) return null

    return clockPlacementOn(day, overlapStart, overlapEnd, hourHeightDp, zone)
}

/** Clock time, so that items line up with the hour labels on the days the clocks change. */
private fun clockPlacementOn(
    day: LocalDate, overlapStart: Long, overlapEnd: Long, hourHeightDp: Float, zone: ZoneId,
): TimedPlacement {
    val (startMinute, endMinute) = clockMinutesOn(day, overlapStart, overlapEnd, zone)
    val topMinutes = startMinute - DayStartHour * 60
    val durationMinutes = max(1, endMinute - startMinute)
    return TimedPlacement(
        topDp = topMinutes / 60f * hourHeightDp,
        heightDp = max(4f, durationMinutes / 60f * hourHeightDp),
        startMinute = topMinutes,
        endMinute = topMinutes + durationMinutes,
    )
}

private const val NearZeroTimedEventThresholdMillis = 1_000L
private const val MinimumTimedEventVisualDurationMillis = 15L * 60L * 1_000L

fun TaskEntity.timedPlacementOn(day: LocalDate, hourHeightDp: Float, zone: ZoneId = ZoneId.systemDefault()): TimedPlacement? {
    if (isTimedMultiDayMiddleOn(day, zone)) return null
    val startTimed = startAtMillis?.takeIf { startHasTime }
    val dueTimed = dueAtMillis?.takeIf { dueHasTime }
    if (startTimed == null && dueTimed == null) return null

    val start = startTimed ?: (dueTimed!! - DefaultTaskDurationMillis)
    val end = when {
        startTimed != null && dueTimed != null && dueTimed > startTimed -> dueTimed
        startTimed != null -> startTimed + DefaultTaskDurationMillis
        else -> dueTimed!!
    }
    val (visibleStart, visibleEnd) = day.visibleTimelineMillis(zone)
    val overlapStart = max(start, visibleStart)
    val overlapEnd = min(max(end, start + DefaultTaskDurationMillis), visibleEnd)
    if (overlapEnd <= overlapStart) return null

    return clockPlacementOn(day, overlapStart, overlapEnd, hourHeightDp, zone)
}
