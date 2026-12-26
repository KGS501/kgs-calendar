package com.kgs.calendar.domain.source

import com.kgs.calendar.data.local.entity.EventEntity
import com.kgs.calendar.data.local.entity.TaskEntity
import com.kgs.calendar.domain.event.selectionKey

/**
 * Which calendars, and which item types of a calendar, the user has hidden from the views.
 *
 * [hiddenCollectionHrefs] hides a whole calendar (the sidebar checkbox). [eventsHiddenIn] and
 * [tasksHiddenIn] hide only the events or only the tasks of a calendar that keeps its other type
 * visible. Hidden items are left out of every view, the widgets and the reminders.
 */
data class CollectionVisibility(
    val hiddenCollectionHrefs: Set<String> = emptySet(),
    val eventsHiddenIn: Set<String> = emptySet(),
    val tasksHiddenIn: Set<String> = emptySet(),
    /** A temporary view filter. The reminder and widget settings never include it. */
    val focus: Set<String>? = null,
    /**
     * Cards that [focus] alone would hide but that stay for now, by their selection key: the user had them
     * selected when it turned on. A hidden calendar still hides them.
     */
    val keptInFocus: Set<String> = emptySet(),
) {
    /** Calendars whose events are not shown, whether the whole calendar or only its events is hidden. */
    val hrefsHidingEvents: Set<String> = hiddenCollectionHrefs + eventsHiddenIn

    /** Calendars whose tasks are not shown, whether the whole calendar or only its tasks is hidden. */
    val hrefsHidingTasks: Set<String> = hiddenCollectionHrefs + tasksHiddenIn

    fun showsEventsOf(collectionHref: String?): Boolean = collectionHref !in hrefsHidingEvents && (focus == null || collectionHref in focus)

    fun showsTasksOf(collectionHref: String?): Boolean = collectionHref !in hrefsHidingTasks && (focus == null || collectionHref in focus)

    fun shows(event: EventEntity): Boolean = showsEventsOf(event.collectionHref) ||
        (keptInFocus.isNotEmpty() && event.collectionHref !in hrefsHidingEvents && event.selectionKey in keptInFocus)

    fun shows(task: TaskEntity): Boolean = showsTasksOf(task.collectionHref) ||
        (keptInFocus.isNotEmpty() && task.collectionHref !in hrefsHidingTasks && task.selectionKey in keptInFocus)

    fun visibleEvents(events: List<EventEntity>): List<EventEntity> =
        if (focus == null && hrefsHidingEvents.isEmpty()) events else events.filter(::shows)

    fun visibleTasks(tasks: List<TaskEntity>): List<TaskEntity> =
        if (focus == null && hrefsHidingTasks.isEmpty()) tasks else tasks.filter(::shows)

    /** A stable text form for render and cache signatures. */
    fun signature(): String = buildString {
        focus?.let { append("focus=").append(it.sorted().joinToString(",")).append(';') }
        if (keptInFocus.isNotEmpty()) append("kept=").append(keptInFocus.sorted().joinToString(",")).append(';')
        append(hiddenCollectionHrefs.sorted().joinToString(","))
        append(';').append(eventsHiddenIn.sorted().joinToString(","))
        append(';').append(tasksHiddenIn.sorted().joinToString(","))
    }
}
