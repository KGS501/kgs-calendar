package com.kgs.calendar.data.search

import com.kgs.calendar.data.ical.RecurrenceOverrideCodec
import com.kgs.calendar.data.local.entity.EventEntity
import com.kgs.calendar.data.local.entity.TaskEntity
import com.kgs.calendar.data.recurrence.RecurrenceExpander
import com.kgs.calendar.data.recurrence.TaskRecurrenceExpander
import com.kgs.calendar.time.ZoneId

enum class CalendarSearchMode {
    Text,
    TextAndLabels,
    LabelsOnly,
}

/**
 * Searches calendar masters and materializes matching recurrence series into
 * the occurrences that belong to the caller's loaded recurrence window.
 *
 * Every letter typed is a search of its own through all items. What they all need is therefore only worked
 * out once, by [searchableEvents] and [searchableTasks]: the texts to compare with, and the occurrences of
 * a series that matched before.
 */
class CalendarOccurrenceSearch(
    zoneId: ZoneId? = null,
) {
    private val eventExpander = RecurrenceExpander(zoneId)
    private val taskExpander = TaskRecurrenceExpander(eventExpander)

    fun searchableEvents(masters: List<EventEntity>, cancellationCheck: () -> Unit = {}): SearchableItems<EventEntity> =
        SearchableItems(
            masters.map { master ->
                cancellationCheck()
                SearchableItem(
                    master = master,
                    text = master.searchText(),
                    variants = RecurrenceOverrideCodec.decodeEvents(master.recurrenceOverridesJson)
                        .filterNot { it.status.equals("CANCELLED", ignoreCase = true) }
                        .map { it.applyTo(master).searchText() },
                    occurrences = if (!master.hasRecurrence()) null else { start, end ->
                        // The expander resolves moved exceptions by recurrence ID, including
                        // moves into this window. Two IDs can legitimately occupy the same slot.
                        eventExpander.expand(master, start, end)
                    },
                )
            },
            textOf = EventEntity::searchText,
            order = compareBy(EventEntity::startsAtMillis),
        )

    fun searchableTasks(masters: List<TaskEntity>, cancellationCheck: () -> Unit = {}): SearchableItems<TaskEntity> =
        SearchableItems(
            masters.map { master ->
                cancellationCheck()
                SearchableItem(
                    master = master,
                    text = master.searchText(),
                    variants = RecurrenceOverrideCodec.decodeTasks(master.recurrenceOverridesJson).map { it.applyTo(master).searchText() },
                    occurrences = if (!master.hasRecurrence()) null else { start, end -> taskExpander.expand(master, start, end) },
                    keepsWithoutOccurrences = master.startAtMillis == null && master.dueAtMillis == null,
                )
            },
            textOf = TaskEntity::searchText,
            order = compareBy { it.startAtMillis ?: it.dueAtMillis ?: Long.MAX_VALUE },
        )

    fun events(
        masters: List<EventEntity>,
        query: String,
        mode: CalendarSearchMode,
        rangeStartMillis: Long,
        rangeEndMillis: Long,
        cancellationCheck: () -> Unit = {},
    ): List<EventEntity> = searchableEvents(masters, cancellationCheck).search(query, mode, rangeStartMillis, rangeEndMillis, cancellationCheck)

    fun tasks(
        masters: List<TaskEntity>,
        query: String,
        mode: CalendarSearchMode,
        rangeStartMillis: Long,
        rangeEndMillis: Long,
        cancellationCheck: () -> Unit = {},
    ): List<TaskEntity> = searchableTasks(masters, cancellationCheck).search(query, mode, rangeStartMillis, rangeEndMillis, cancellationCheck)
}

/** Items made ready for many searches after each other; see [CalendarOccurrenceSearch]. */
class SearchableItems<T : Any> internal constructor(
    private val items: List<SearchableItem<T>>,
    private val textOf: (T) -> SearchText,
    private val order: Comparator<T>,
) {
    fun search(
        query: String,
        mode: CalendarSearchMode,
        rangeStartMillis: Long,
        rangeEndMillis: Long,
        cancellationCheck: () -> Unit = {},
    ): List<T> {
        val wanted = query.trim().lowercase()
        if (wanted.isEmpty()) return emptyList()
        val found = mutableListOf<T>()
        for (item in items) {
            cancellationCheck()
            val masterMatches = item.text.matches(wanted, mode)
            if (!masterMatches && item.variants.none { it.matches(wanted, mode) }) continue
            val occurrences = item.occurrencesIn(rangeStartMillis, rangeEndMillis)
            when {
                occurrences == null -> found += item.master
                masterMatches && occurrences.isEmpty() && item.keepsWithoutOccurrences -> found += item.master
                masterMatches -> found += occurrences
                else -> occurrences.filterTo(found) { textOf(it).matches(wanted, mode) }
            }
        }
        return found.sortedWith(order)
    }
}

internal class SearchableItem<T : Any>(
    val master: T,
    val text: SearchText,
    /** The texts of a series' changed occurrences. */
    val variants: List<SearchText>,
    /** Null for an item that doesn't repeat. */
    private val occurrences: ((startMillis: Long, endMillis: Long) -> List<T>)?,
    val keepsWithoutOccurrences: Boolean = false,
) {
    private class Expanded<T>(val startMillis: Long, val endMillis: Long, val occurrences: List<T>)

    private var expanded: Expanded<T>? = null

    /** Searches after each other look at the same years. Should two run at once, the later one's years are kept. */
    fun occurrencesIn(startMillis: Long, endMillis: Long): List<T>? {
        val expand = occurrences ?: return null
        expanded?.takeIf { it.startMillis == startMillis && it.endMillis == endMillis }?.let { return it.occurrences }
        return expand(startMillis, endMillis).also { expanded = Expanded(startMillis, endMillis, it) }
    }
}

/** What a query is looked for in, in lower case. */
internal class SearchText(private val text: String, private val labels: String) {
    fun matches(query: String, mode: CalendarSearchMode): Boolean = when (mode) {
        CalendarSearchMode.Text -> query in text
        CalendarSearchMode.TextAndLabels -> query in text || query in labels
        CalendarSearchMode.LabelsOnly -> query in labels
    }
}

private fun EventEntity.hasRecurrence(): Boolean =
    !recurrenceRule.isNullOrBlank() || !rDatesCsv.isNullOrBlank()

private fun EventEntity.searchText() =
    SearchText(joined(title, description, location, organizerJson, attendeesJson), categories.orEmpty().lowercase())

private fun TaskEntity.hasRecurrence(): Boolean =
    !recurrenceRule.isNullOrBlank() || !rDatesCsv.isNullOrBlank()

private fun TaskEntity.searchText() =
    SearchText(joined(title, notes, location, url), categories.orEmpty().lowercase())

/** One text of several, with a character between them that nobody searches for. */
private fun joined(vararg texts: String?): String = buildString {
    for (text in texts) {
        if (text.isNullOrBlank()) continue
        if (isNotEmpty()) append('\u0000')
        append(text.lowercase())
    }
}
