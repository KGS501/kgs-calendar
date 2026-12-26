package com.kgs.calendar.domain.event

import com.kgs.calendar.time.*
import kotlinx.datetime.*
import com.kgs.calendar.data.ical.RecurrenceOverrideCodec
import com.kgs.calendar.data.local.entity.EventEntity
import com.kgs.calendar.data.local.entity.TaskEntity
import com.kgs.calendar.domain.model.EventClassification
import com.kgs.calendar.domain.model.EventStatus
import com.kgs.calendar.domain.model.EventTransparency
import com.kgs.calendar.domain.time.toDate
import kotlinx.datetime.LocalDate
import com.kgs.calendar.time.ZoneId

val EventEntity.eventStatus: EventStatus?
    get() = EventStatus.from(status)

internal val EventEntity.eventClassification: EventClassification?
    get() = EventClassification.from(classification)

internal val EventEntity.eventTransparency: EventTransparency?
    get() = EventTransparency.from(transparency)

fun EventEntity.isTentative(): Boolean = eventStatus == EventStatus.Tentative

fun EventEntity.isCancelled(): Boolean = eventStatus == EventStatus.Cancelled

fun EventEntity.displayColor(): Int = manualColor ?: color

val EventEntity.repeats: Boolean get() = isRecurring || !recurrenceRule.isNullOrBlank()

/** Where this occurrence of a repeating event is in its series, also after it was moved on its own. */
fun EventEntity.occurrenceStartMillis(): Long =
    RecurrenceOverrideCodec.decodeEvents(recurrenceOverridesJson)
        .firstOrNull { it.matchesOccurrence(this) }
        ?.recurrenceIdMillis
        ?: startsAtMillis

/** Identifies a selected card: each occurrence of a repeating event is one of its own. */
val EventEntity.selectionKey: String get() = if (repeats) "$resourceHref@${occurrenceStartMillis()}" else resourceHref

/** Identifies a selected card: a task always stands for all its repeats. */
val TaskEntity.selectionKey: String get() = resourceHref

/**
 * Identity of one occurrence in a month layout. The app keys by resource href only; the widget
 * falls back to the UID when the href is blank ([uidFallbackForBlankHref]).
 */
fun EventEntity.monthOccurrenceKey(uidFallbackForBlankHref: Boolean = false): String {
    val resource = if (uidFallbackForBlankHref) resourceHref.ifBlank { uid } else resourceHref
    return "$resource:$startsAtMillis"
}

fun EventEntity.endDateInclusive(zoneId: ZoneId = ZoneId.systemDefault()): LocalDate =
    (endsAtMillis - 1).coerceAtLeast(startsAtMillis).toDate(zoneId)

fun EventEntity.occursOn(date: LocalDate, zoneId: ZoneId = ZoneId.systemDefault()): Boolean {
    val start = startsAtMillis.toDate(zoneId)
    val end = endDateInclusive(zoneId)
    return !date.isBefore(start) && !date.isAfter(end)
}

fun EventEntity.isTimedMultiDay(zoneId: ZoneId = ZoneId.systemDefault()): Boolean =
    !allDay && startsAtMillis.toDate(zoneId).isBefore(endDateInclusive(zoneId))

fun EventEntity.isTimedMultiDayMiddleOn(date: LocalDate, zoneId: ZoneId = ZoneId.systemDefault()): Boolean {
    if (!isTimedMultiDay(zoneId)) return false
    val start = startsAtMillis.toDate(zoneId)
    val end = endDateInclusive(zoneId)
    return date.isAfter(start) && date.isBefore(end)
}

/** All-day events on their dates, and the full middle days of timed multi-day events. */
fun EventEntity.isAllDayTopItemOn(date: LocalDate, zoneId: ZoneId = ZoneId.systemDefault()): Boolean =
    if (allDay) occursOn(date, zoneId) else isTimedMultiDayMiddleOn(date, zoneId)

/** Recurring by RRULE or by RDATE alone. */
fun EventEntity.hasRecurrence(): Boolean = !recurrenceRule.isNullOrBlank() || !rDatesCsv.isNullOrBlank()
