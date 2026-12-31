package com.kgs.calendar.navigation

import com.kgs.calendar.data.settings.epochMillisToSafeZonedDateTime
import com.kgs.calendar.time.*
import kotlinx.datetime.*
import com.kgs.calendar.data.ical.RecurrenceOverrideCodec
import com.kgs.calendar.data.local.entity.EventEntity
import com.kgs.calendar.data.local.entity.TaskEntity
import com.kgs.calendar.domain.model.CalendarOccurrenceEnvelope
import com.kgs.calendar.domain.model.CalendarOccurrenceId
import com.kgs.calendar.domain.model.CalendarViewMode
import kotlinx.datetime.LocalDate
import com.kgs.calendar.time.ZoneId

data class CalendarLaunchResolution(
    val date: LocalDate,
    val viewMode: CalendarViewMode,
    val event: EventEntity? = null,
    val task: TaskEntity? = null,
) {
    init {
        require((event == null) != (task == null))
    }
}

class CalendarLaunchResolver(
    private val eventByResource: suspend (String) -> EventEntity?,
    private val taskByResource: suspend (String) -> TaskEntity?,
    private val expandEvents: (EventEntity, Long, Long) -> List<CalendarOccurrenceEnvelope<EventEntity>>,
    private val expandTasks: (TaskEntity, Long, Long) -> List<CalendarOccurrenceEnvelope<TaskEntity>>,
    private val zoneId: ZoneId = ZoneId.systemDefault(),
) {
    suspend fun resolve(target: CalendarLaunchTarget): CalendarLaunchResolution? {
        if (target.action != CalendarLaunchAction.OpenOccurrence) return null
        val occurrenceId = target.occurrence ?: return null
        if (occurrenceId.recurrenceIdMillis.safeLocalDate() == null) return null
        val rangeStart = occurrenceId.recurrenceIdMillis.saturatingMinus(RANGE_PADDING_MILLIS)
        val rangeEnd = occurrenceId.recurrenceIdMillis.saturatingPlus(RANGE_PADDING_MILLIS)
        val viewMode = target.viewMode ?: CalendarViewMode.Day
        return when (occurrenceId) {
            is CalendarOccurrenceId.Event -> {
                val master = eventByResource(occurrenceId.resourceHref) ?: return null
                // An exception can have moved the occurrence far from its original date.
                val movedTo = RecurrenceOverrideCodec.decodeEvents(master.recurrenceOverridesJson)
                    .firstOrNull { it.recurrenceIdMillis == occurrenceId.recurrenceIdMillis }
                    ?.startsAtMillis
                    ?.takeIf { it.safeLocalDate() != null }
                    ?: occurrenceId.recurrenceIdMillis
                val found = expandEvents(
                    master,
                    minOf(rangeStart, movedTo.saturatingMinus(RANGE_PADDING_MILLIS)),
                    maxOf(rangeEnd, movedTo.saturatingPlus(RANGE_PADDING_MILLIS)),
                )
                val event = found.firstOrNull { it.occurrenceId == occurrenceId }?.item
                    // Widgets know an occurrence by where it is shown, which is its start.
                    ?: found.firstOrNull { it.item.startsAtMillis == occurrenceId.recurrenceIdMillis }?.item
                    ?: return null
                val date = event.startsAtMillis.safeLocalDate() ?: return null
                CalendarLaunchResolution(
                    date = date,
                    viewMode = viewMode,
                    event = event,
                )
            }
            is CalendarOccurrenceId.Task -> {
                val master = taskByResource(occurrenceId.resourceHref) ?: return null
                val override = RecurrenceOverrideCodec.decodeTasks(master.recurrenceOverridesJson)
                    .firstOrNull { it.recurrenceIdMillis == occurrenceId.recurrenceIdMillis }
                val movedTo = (override?.startAtMillis ?: override?.dueAtMillis)
                    ?.takeIf { it.safeLocalDate() != null }
                    ?: occurrenceId.recurrenceIdMillis
                val task = expandTasks(
                    master,
                    minOf(rangeStart, movedTo.saturatingMinus(RANGE_PADDING_MILLIS)),
                    maxOf(rangeEnd, movedTo.saturatingPlus(RANGE_PADDING_MILLIS)),
                )
                    .firstOrNull { it.occurrenceId == occurrenceId }
                    ?.item
                    ?: return null
                val date = (task.startAtMillis ?: task.dueAtMillis ?: occurrenceId.recurrenceIdMillis).safeLocalDate()
                    ?: return null
                CalendarLaunchResolution(
                    date = date,
                    viewMode = viewMode,
                    task = task,
                )
            }
        }
    }

    private fun Long.safeLocalDate(): LocalDate? = epochMillisToSafeZonedDateTime(this, zoneId)?.toLocalDate()

    private fun Long.saturatingMinus(delta: Long): Long =
        if (this < Long.MIN_VALUE + delta) Long.MIN_VALUE else this - delta

    private fun Long.saturatingPlus(delta: Long): Long =
        if (this > Long.MAX_VALUE - delta) Long.MAX_VALUE else this + delta

    private companion object {
        const val RANGE_PADDING_MILLIS = 2L * 24L * 60L * 60L * 1000L
    }
}
