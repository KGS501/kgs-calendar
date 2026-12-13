package com.kgs.calendar.data.recurrence

import com.kgs.calendar.time.*
import kotlinx.datetime.*
import com.kgs.calendar.data.ical.EventRecurrenceOverride
import com.kgs.calendar.data.ical.RecurrenceOverrideCodec
import com.kgs.calendar.data.ical.TaskRecurrenceOverride
import com.kgs.calendar.data.local.entity.EventEntity
import com.kgs.calendar.data.local.entity.TaskEntity
import com.kgs.calendar.domain.model.CalendarOccurrenceId
import com.kgs.calendar.domain.model.CalendarOccurrenceEnvelope
import com.kgs.calendar.domain.task.isOpen
import com.kgs.calendar.domain.task.isRecurring
import com.kgs.calendar.domain.time.toDate
import kotlin.time.Instant
import kotlinx.datetime.LocalTime
import com.kgs.calendar.time.ZoneId
import com.kgs.calendar.time.ChronoUnit

/**
 * Reuses the RFC 5545 recurrence-set implementation for VTODO. DTSTART is the
 * recurrence anchor when present; otherwise DUE is used, matching common CalDAV
 * task-server behavior.
 */
class TaskRecurrenceExpander(
    private val eventExpander: RecurrenceExpander,
) {
    fun expand(master: TaskEntity, rangeStartMillis: Long, rangeEndMillis: Long): List<TaskEntity> =
        expandWithIdentity(master, rangeStartMillis, rangeEndMillis).map { it.item }

    /** Occurrences with their recurrence identity, which an exception's move doesn't change. */
    fun expandWithIdentity(
        master: TaskEntity,
        rangeStartMillis: Long,
        rangeEndMillis: Long,
    ): List<CalendarOccurrenceEnvelope<TaskEntity>> {
        val anchor = master.startAtMillis ?: master.dueAtMillis ?: return emptyList()
        val allDay = (master.startAtMillis == null || !master.startHasTime) &&
            (master.dueAtMillis == null || !master.dueHasTime)
        val end = exclusiveEnd(anchor, master.dueAtMillis, master.dueHasTime, allDay)
        val recurrenceEvent = EventEntity(
            uid = master.uid,
            collectionHref = master.collectionHref,
            resourceHref = master.resourceHref,
            title = master.title,
            description = master.notes,
            location = master.location,
            startsAtMillis = anchor,
            endsAtMillis = end,
            allDay = allDay,
            recurrenceRule = master.recurrenceRule,
            isRecurring = !master.recurrenceRule.isNullOrBlank() || !master.rDatesCsv.isNullOrBlank(),
            exDatesCsv = master.exDatesCsv,
            rDatesCsv = master.rDatesCsv,
            timezoneId = master.timezoneId,
            color = master.color,
        )
        val overrides = RecurrenceOverrideCodec.decodeTasks(master.recurrenceOverridesJson)
        val exact = overrides.associateBy { it.recurrenceIdMillis }
        val following = overrides.filter { it.thisAndFuture }.sortedBy { it.recurrenceIdMillis }
        val recurrenceSet = recurrenceEvent.copy(
            recurrenceOverridesJson = RecurrenceOverrideCodec.encodeEvents(
                overrides.map { it.asTimingOverride(master, recurrenceEvent) },
            ),
        )
        return eventExpander.expandEntries(recurrenceSet, rangeStartMillis, rangeEndMillis).map { entry ->
            val recurrenceId = entry.recurrenceIdMillis
            val expanded = master.shiftedToAnchor(recurrenceId, eventExpander.zoneId)
            val own = exact[recurrenceId]
            val inherited = following.lastOrNull { it.recurrenceIdMillis < recurrenceId }
            val occurrence = when {
                own != null -> own.applyTo(expanded)
                inherited != null -> inherited.applyToLater(expanded, entry.occurrence.startsAtMillis - recurrenceId)
                else -> expanded
            }
            CalendarOccurrenceEnvelope(CalendarOccurrenceId.Task(master.resourceHref, recurrenceId), occurrence)
        }
    }

    // A date-only DUE includes its entire day. Only the synthetic event uses an
    // exclusive end. The returned task retains the original date and time flags.
    private fun exclusiveEnd(start: Long, due: Long?, dueHasTime: Boolean, allDay: Boolean): Long = when {
        allDay || (due != null && !dueHasTime && due >= start) ->
            maxOf(start, due ?: start).toDate(eventExpander.zoneId).plusDays(1)
                .atStartOfDay(eventExpander.zoneId).toInstant().toEpochMilli()
        due != null && due > start -> due
        else -> start + DEFAULT_TASK_DURATION_MILLIS
    }

    /** Only where the task's exception puts it matters for the recurrence set; its status doesn't. */
    private fun TaskRecurrenceOverride.asTimingOverride(master: TaskEntity, series: EventEntity): EventRecurrenceOverride {
        val start = (if (master.startAtMillis != null) startAtMillis else dueAtMillis) ?: recurrenceIdMillis
        val allDay = (startAtMillis == null || !startHasTime) && (dueAtMillis == null || !dueHasTime)
        val end = exclusiveEnd(start, dueAtMillis, dueHasTime, allDay)
        return EventRecurrenceOverride.fromEvent(
            recurrenceIdMillis,
            series.copy(startsAtMillis = start, endsAtMillis = end, allDay = allDay, status = null),
            thisAndFuture,
        )
    }

    private fun TaskRecurrenceOverride.applyToLater(expanded: TaskEntity, shiftMillis: Long): TaskEntity = applyTo(expanded).copy(
        startAtMillis = expanded.startAtMillis?.plus(shiftMillis),
        dueAtMillis = expanded.dueAtMillis?.plus(shiftMillis),
    )

    /**
     * Materializes terminal per-occurrence overrides without expanding the whole series.
     * These exceptions are persisted inside their recurring master, so the task sidebar
     * cannot discover them through the normal completed-task database query.
     */
    fun inactiveOverrides(master: TaskEntity): List<TaskEntity> =
        RecurrenceOverrideCodec.decodeTasks(master.recurrenceOverridesJson)
            .filter { override ->
                override.isCompleted ||
                    override.status.equals("COMPLETED", ignoreCase = true) ||
                    override.status.equals("CANCELLED", ignoreCase = true)
            }
            .sortedBy { it.recurrenceIdMillis }
            .map { it.applyTo(master) }

    /**
     * The occurrence that stands for an open recurring series in task lists: the earliest open
     * occurrence that is due today or later, so completing it moves the list on to the next one,
     * the same occurrence the calendar shows on that day. A series without such an occurrence (it
     * has ended) falls back to its earliest open past occurrence. Null when no occurrence is open.
     */
    fun currentOpenOccurrence(master: TaskEntity, todayStartMillis: Long): TaskEntity? {
        CURRENT_OCCURRENCE_WINDOWS_MILLIS.forEach { window ->
            expand(master, todayStartMillis, todayStartMillis + window)
                .filter { it.isOpen() && (it.dueAtMillis ?: it.startAtMillis ?: Long.MIN_VALUE) >= todayStartMillis }
                .minByOrNull { it.startAtMillis ?: it.dueAtMillis ?: Long.MAX_VALUE }
                ?.let { return it }
        }
        val seriesStart = master.seriesStartMillis() ?: return null
        return expand(master, seriesStart, todayStartMillis)
            .filter { it.isOpen() }
            .minByOrNull { it.startAtMillis ?: it.dueAtMillis ?: Long.MAX_VALUE }
    }

    /**
     * Replaces every open recurring series in [tasks] by its [currentOpenOccurrence] and drops
     * series that have no open occurrence left. Single tasks, closed series and recurring tasks
     * without a date stay as they are.
     */
    fun withCurrentOccurrences(tasks: List<TaskEntity>, todayStartMillis: Long): List<TaskEntity> =
        tasks.mapNotNull { task ->
            if (!task.isRecurring || !task.isOpen() || (task.startAtMillis == null && task.dueAtMillis == null)) {
                task
            } else {
                currentOpenOccurrence(task, todayStartMillis)
            }
        }

    /**
     * The missed occurrences of the recurring [master]: open occurrences due (DUE, or DTSTART
     * without one) before [todayStartMillis]. The overdue list shows each of them until it is
     * completed or cancelled, next to the series' [currentOpenOccurrence] in the task list. Only
     * the most recent [limit] are returned, oldest first, so a series missed for years stays
     * bounded. Empty for a single task, a closed series and a recurring task without a date.
     */
    fun missedOpenOccurrences(
        master: TaskEntity,
        todayStartMillis: Long,
        limit: Int = MAX_MISSED_OCCURRENCES_PER_SERIES,
    ): List<TaskEntity> {
        if (!master.isRecurring || !master.isOpen() || limit <= 0) return emptyList()
        val seriesStart = master.seriesStartMillis()?.takeIf { it < todayStartMillis } ?: return emptyList()
        // Look back in growing windows: a series missed daily fills the limit from the first one,
        // and only a series with few missed occurrences is expanded from its start.
        for (window in MISSED_OCCURRENCE_WINDOWS_MILLIS) {
            val from = maxOf(seriesStart, todayStartMillis - window)
            val missed = missedOpenOccurrencesBetween(master, from, todayStartMillis)
            if (missed.size >= limit || from == seriesStart) return missed.takeLast(limit)
        }
        return missedOpenOccurrencesBetween(master, seriesStart, todayStartMillis).takeLast(limit)
    }

    /** The [missedOpenOccurrences] of every open recurring series in [tasks]. */
    fun missedOccurrences(tasks: List<TaskEntity>, todayStartMillis: Long): List<TaskEntity> =
        tasks.flatMap { missedOpenOccurrences(it, todayStartMillis) }

    private fun missedOpenOccurrencesBetween(master: TaskEntity, fromMillis: Long, todayStartMillis: Long): List<TaskEntity> =
        expand(master, fromMillis, todayStartMillis)
            .filter { it.isOpen() && (it.dueAtMillis ?: it.startAtMillis ?: Long.MAX_VALUE) < todayStartMillis }
            .sortedBy { it.dueAtMillis ?: it.startAtMillis }

    private fun TaskEntity.seriesStartMillis(): Long? =
        listOfNotNull(startAtMillis, dueAtMillis)
            .plus(rDatesCsv?.split(',')?.mapNotNull { it.trim().toLongOrNull() }.orEmpty())
            .minOrNull()

    companion object {
        /** How many missed occurrences of one series the overdue list shows at most: the most recent ones. */
        const val MAX_MISSED_OCCURRENCES_PER_SERIES = 30

        private const val DEFAULT_TASK_DURATION_MILLIS = 30L * 60L * 1000L
        private const val DAY_MILLIS = 24L * 60L * 60L * 1000L

        /** Growing look-ahead windows, so daily and weekly series stay cheap and yearly ones are found. */
        private val CURRENT_OCCURRENCE_WINDOWS_MILLIS = longArrayOf(62L * DAY_MILLIS, 800L * DAY_MILLIS, 7_400L * DAY_MILLIS)

        /** Growing look-back windows for [missedOpenOccurrences]; the last resort is the series start. */
        private val MISSED_OCCURRENCE_WINDOWS_MILLIS = CURRENT_OCCURRENCE_WINDOWS_MILLIS
    }
}

/**
 * The occurrence of this recurring [TaskEntity] master whose RECURRENCE-ID is [recurrenceIdMillis]:
 * the generated occurrence with its stored override, if any, applied. Masters without a date are
 * returned unchanged.
 */
fun TaskEntity.occurrenceAt(recurrenceIdMillis: Long, zoneId: ZoneId = ZoneId.systemDefault()): TaskEntity {
    if (startAtMillis == null && dueAtMillis == null) return this
    val generated = shiftedToAnchor(recurrenceIdMillis, zoneId)
    return RecurrenceOverrideCodec.decodeTasks(recurrenceOverridesJson)
        .firstOrNull { it.recurrenceIdMillis == recurrenceIdMillis }
        ?.applyTo(generated)
        ?: generated
}

/**
 * This master moved so that its anchor (DTSTART, else DUE) lands on [anchorMillis]. Timed values move
 * by the exact shift; date-only values move by whole days, so a DST switch between the anchor and
 * DUE cannot pull the due date onto the previous day.
 */
private fun TaskEntity.shiftedToAnchor(anchorMillis: Long, zoneId: ZoneId): TaskEntity {
    val anchor = startAtMillis ?: dueAtMillis ?: return this
    val shift = anchorMillis - anchor
    val dayShift = ChronoUnit.DAYS.between(anchor.toDate(zoneId), anchorMillis.toDate(zoneId))
    fun Long.isLocalMidnight(): Boolean = Instant.ofEpochMilli(this).atZone(zoneId).toLocalTime() == LocalTime.MIDNIGHT
    fun Long.shifted(hasTime: Boolean): Long =
        if (hasTime || !isLocalMidnight() || !anchorMillis.isLocalMidnight()) {
            this + shift
        } else {
            toDate(zoneId).plusDays(dayShift).atStartOfDay(zoneId).toInstant().toEpochMilli()
        }
    return copy(
        startAtMillis = startAtMillis?.shifted(startHasTime),
        dueAtMillis = dueAtMillis?.shifted(dueHasTime),
    )
}
