package com.kgs.calendar.ui

import androidx.compose.runtime.*
import com.kgs.calendar.data.local.entity.EventEntity
import com.kgs.calendar.data.local.entity.TaskEntity
import com.kgs.calendar.domain.event.selectionKey
import kotlinx.coroutines.delay

/** [hidden] are the selection keys of the leaving cards: other dates of the same series may stay. */
internal data class VisibilityExit(val state: CalendarUiState, val hidden: Set<String> = emptySet())

private class PreviousFrame(var state: CalendarUiState)

/** Keep only newly hidden cards long enough to fade. Paging, searching and sync
 * updates still use the live lists, without retaining items from another date. */
@Composable
internal fun rememberVisibilityExit(state: CalendarUiState): VisibilityExit {
    val last = remember { PreviousFrame(state) }
    SideEffect { last.state = state }
    var before by remember(state.collectionVisibility) {
        mutableStateOf(last.state.takeIf { it.collectionVisibility != state.collectionVisibility })
    }
    val previous = before ?: return VisibilityExit(state)
    LaunchedEffect(state.collectionVisibility) {
        delay(MotionMedium.toLong())
        before = null
    }
    return remember(previous, state) { withVisibilityExit(previous, state) }
}

internal fun withVisibilityExit(old: CalendarUiState, live: CalendarUiState): VisibilityExit {
    if (old.selectedDate != live.selectedDate || old.selectedView != live.selectedView) return VisibilityExit(live)
    val hidden = mutableSetOf<String>()
    val filter = live.collectionVisibility
    fun events(current: List<EventEntity>, previous: List<EventEntity>): List<EventEntity> {
        val leaving = previous.filterNot(filter::shows)
        if (leaving.isEmpty()) return current
        leaving.mapTo(hidden) { it.selectionKey }
        return (current + leaving).distinctBy { it.resourceHref to it.startsAtMillis }
    }
    fun tasks(current: List<TaskEntity>, previous: List<TaskEntity>): List<TaskEntity> {
        val leaving = previous.filterNot(filter::shows)
        if (leaving.isEmpty()) return current
        leaving.mapTo(hidden) { it.selectionKey }
        return (current + leaving).distinctBy { it.resourceHref to (it.startAtMillis ?: it.dueAtMillis) }
    }
    val sameQuery = old.searchQuery == live.searchQuery
    return VisibilityExit(
        live.copy(
            events = events(live.events, old.events),
            datedTasks = tasks(live.datedTasks, old.datedTasks),
            inboxTasks = tasks(live.inboxTasks, old.inboxTasks),
            scheduledOpenTasks = tasks(live.scheduledOpenTasks, old.scheduledOpenTasks),
            missedTaskOccurrences = tasks(live.missedTaskOccurrences, old.missedTaskOccurrences),
            completedTasks = tasks(live.completedTasks, old.completedTasks),
            searchResults = if (sameQuery) events(live.searchResults, old.searchResults) else live.searchResults,
            searchTaskResults = if (sameQuery) tasks(live.searchTaskResults, old.searchTaskResults) else live.searchTaskResults,
        ),
        hidden,
    )
}
