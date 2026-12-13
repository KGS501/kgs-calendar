package com.kgs.calendar.ui

import com.kgs.calendar.time.*
import kotlinx.datetime.*
import com.kgs.calendar.domain.time.orDeviceZone
import com.kgs.calendar.data.CalendarRepository
import com.kgs.calendar.data.local.entity.EventEntity
import com.kgs.calendar.data.local.entity.TaskEntity
import com.kgs.calendar.data.search.CalendarSearchMode
import com.kgs.calendar.domain.model.CalendarRange
import com.kgs.calendar.domain.source.CollectionVisibility
import kotlinx.datetime.LocalDate
import com.kgs.calendar.time.ZoneId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update

data class SearchUiState(
    val query: String,
    val mode: CalendarSearchMode,
    val occurrenceRange: CalendarRange,
    val results: List<EventEntity>,
    val taskResults: List<TaskEntity>,
    /** The calendars to search, by href; null searches all of them. */
    val calendars: Set<String>? = null,
)

/** Search query, mode, calendars and occurrence window plus the results filtered by the hidden calendars and item types. */
@OptIn(ExperimentalCoroutinesApi::class)
class SearchStateHolder constructor(
    private val repository: CalendarRepository,
    private val collectionVisibility: Flow<CollectionVisibility>,
    private val fixedZoneId: ZoneId?,
) {
    private val zoneId: ZoneId get() = fixedZoneId.orDeviceZone()
    private val searchQuery = MutableStateFlow("")
    private val searchMode = MutableStateFlow(CalendarSearchMode.TextAndLabels)
    private val searchOccurrenceRange = MutableStateFlow(initialSearchOccurrenceRange(LocalDate.now(zoneId)))
    private val searchCalendars = MutableStateFlow<Set<String>?>(null)

    val occurrenceRange: CalendarRange
        get() = searchOccurrenceRange.value

    private val searchRequest = combine(searchQuery, searchMode, searchOccurrenceRange, ::SearchRequest)
        .distinctUntilChanged()
    // Keep the request and its two result lists together. Changing the query cancels
    // both searches before any rows can be presented under the new search text.
    val state: Flow<SearchUiState> = searchRequest.flatMapLatest { request ->
        val trimmed = request.query.trim()
        val empty = emptyList<EventEntity>() to emptyList<TaskEntity>()
        val rows = if (trimmed.isEmpty()) {
            flowOf(empty)
        } else {
            val start = request.range.startMillis(zoneId)
            val end = request.range.endMillis(zoneId)
            combine(
                repository.searchEvents(trimmed, request.mode, start, end),
                repository.searchTasks(trimmed, request.mode, start, end),
                collectionVisibility,
            ) { events, tasks, visibility ->
                visibility.visibleEvents(events) to visibility.visibleTasks(tasks)
            }.onStart { emit(empty) }
        }
        combine(rows, searchCalendars) { (events, tasks), calendars ->
            SearchUiState(
                query = request.query,
                mode = request.mode,
                occurrenceRange = request.range,
                results = if (calendars == null) events else events.filter { it.collectionHref in calendars },
                taskResults = if (calendars == null) tasks else tasks.filter { it.collectionHref in calendars },
                calendars = calendars,
            )
        }
    }

    fun setSearchQuery(query: String) {
        searchQuery.value = query
        if (query.isBlank()) {
            searchOccurrenceRange.value = initialSearchOccurrenceRange(LocalDate.now(zoneId))
        }
    }

    fun setSearchMode(mode: CalendarSearchMode) {
        searchMode.value = mode
    }

    /** Limits the search to [hrefs]; null or an empty set searches every calendar. */
    fun setSearchCalendars(hrefs: Set<String>?) {
        searchCalendars.value = hrefs?.takeIf { it.isNotEmpty() }
    }

    fun loadEarlierSearchOccurrences() {
        searchOccurrenceRange.update { SearchOccurrenceLoadingPolicy.extend(it, SearchOccurrenceEdge.Earlier) }
    }

    fun loadLaterSearchOccurrences() {
        searchOccurrenceRange.update { SearchOccurrenceLoadingPolicy.extend(it, SearchOccurrenceEdge.Later) }
    }
}

private data class SearchRequest(
    val query: String,
    val mode: CalendarSearchMode,
    val range: CalendarRange,
)

private fun initialSearchOccurrenceRange(today: LocalDate): CalendarRange =
    SearchOccurrenceLoadingPolicy.initialRange(today)
