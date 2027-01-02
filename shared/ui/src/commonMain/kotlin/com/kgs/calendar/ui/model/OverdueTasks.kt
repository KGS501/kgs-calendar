package com.kgs.calendar.ui.model

import com.kgs.calendar.time.*
import com.kgs.calendar.ui.isChristmasSupport
import kotlinx.datetime.*
import com.kgs.calendar.data.local.entity.TaskEntity
import com.kgs.calendar.domain.task.isOpen
import com.kgs.calendar.domain.task.occurrenceIdOrNull
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import com.kgs.calendar.time.ZoneId

/** The due date is authoritative; start is only a fallback for tasks without a due date. */
fun TaskEntity.effectiveOverdueAtMillis(): Long? = dueAtMillis ?: startAtMillis

fun TaskEntity.isOverdueTask(
    today: LocalDate,
    zoneId: ZoneId,
): Boolean {
    if (!isOpen() || isChristmasSupport) return false
    val effectiveAtMillis = effectiveOverdueAtMillis() ?: return false
    val effectiveDate = Instant.ofEpochMilli(effectiveAtMillis).atZone(zoneId).toLocalDate()
    return effectiveDate.isBefore(today)
}

/**
 * Returns active overdue tasks in deterministic popover order. [tasks] may hold the same missed
 * occurrence of a recurring task twice (an ended series is also listed as that occurrence); each
 * entry appears once.
 */
fun orderedOverdueTasks(
    tasks: Iterable<TaskEntity>,
    today: LocalDate,
    zoneId: ZoneId,
): List<TaskEntity> =
    tasks
        .filter { it.isOverdueTask(today, zoneId) }
        .distinctBy { it.overdueEntryKey() }
        .sortedWith(overdueTaskComparator)

/**
 * Identifies an entry of the overdue list: a single task by its resource, an occurrence of a
 * recurring task by its resource and RECURRENCE-ID, since several missed occurrences are listed.
 */
fun TaskEntity.overdueEntryKey(): String =
    occurrenceIdOrNull()?.let { "${it.resourceHref}@${it.recurrenceIdMillis}" } ?: resourceHref

private val overdueTaskComparator =
    compareBy<TaskEntity> { it.effectiveOverdueAtMillis() ?: Long.MAX_VALUE }
        .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }
        .thenBy { it.title }
        .thenBy { it.collectionHref }
        .thenBy { it.resourceHref }
        .thenBy { it.uid }

fun Iterable<TaskEntity>.highestOverduePriority(): Int? =
    mapNotNull { it.priority?.takeIf { priority -> priority in 1..9 } }
        .minOrNull()

/** Merge by occurrence, keeping the range's version (including any recent completion).
 * Only the presentation moves to today. Editors and toggles still receive the original task.
 */
fun agendaTasks(
    dated: List<TaskEntity>,
    scheduled: List<TaskEntity>,
    missed: List<TaskEntity>,
    today: LocalDate,
    zoneId: ZoneId,
): List<TaskEntity> = buildList {
    val seen = HashSet<String>()
    for (task in dated) if (seen.add(task.overdueEntryKey())) add(task)
    for (source in listOf(scheduled, missed)) {
        for (task in source) {
            if (task.isOverdueTask(today, zoneId) && seen.add(task.overdueEntryKey())) add(task)
        }
    }
}

fun TaskEntity.agendaDisplayMillis(today: LocalDate, zoneId: ZoneId): Long? =
    if (isOverdueTask(today, zoneId) || isOngoingOn(today, zoneId)) {
        today.atStartOfDay(zoneId).toInstant().toEpochMilli()
    } else agendaSortMillis()
