package com.kgs.calendar.ui

import com.kgs.calendar.time.*
import kotlinx.datetime.*
import com.kgs.calendar.domain.time.orDeviceZone
import com.kgs.calendar.data.CalendarRepository
import com.kgs.calendar.data.local.entity.EventEntity
import com.kgs.calendar.data.local.entity.TaskEntity
import com.kgs.calendar.data.search.CalendarSearchMode
import com.kgs.calendar.data.search.SearchableItems
import com.kgs.calendar.domain.model.CalendarRange
import com.kgs.calendar.domain.source.CollectionVisibility
import kotlinx.datetime.LocalDate
import com.kgs.calendar.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull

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
    private val searching = searchQuery.map { it.isNotBlank() }.distinctUntilChanged()

    /** Everything there is to search, kept from the first letter on until the search is emptied; null while it is read. */
    private val searched: Flow<Searched?> = combine(
        repository.searchableEvents(),
        repository.searchableTasks(),
        collectionVisibility,
        ::Searched,
    ).onStart<Searched?> { emit(null) }

    // A request and its two result lists stay together: rows are never shown under another search text.
    val state: Flow<SearchUiState> = searching.flatMapLatest { active ->
        val answers = if (active) answers() else searchRequest.map { Answer(it) }
        combine(answers, searchCalendars) { answer, calendars ->
            SearchUiState(
                query = answer.request.query,
                mode = answer.request.mode,
                occurrenceRange = answer.request.range,
                results = if (calendars == null) answer.events else answer.events.filter { it.collectionHref in calendars },
                taskResults = if (calendars == null) answer.tasks else answer.tasks.filter { it.collectionHref in calendars },
                calendars = calendars,
            )
        }
    }

    private fun answers(): Flow<Answer> = flow {
        var answered: SearchRequest? = null
        emitAll(
            combine(searchRequest, searched, ::Pair).transformLatest { (request, items) ->
                coroutineScope {
                    val rows = items?.let { async(Dispatchers.Default) { it.search(request) { ensureActive() } } }
                    // The rows of the last search make way for new ones at once. Only a search that takes longer empties
                    // the page first, unless it is the same one again because a calendar was hidden or an item saved.
                    val soon = rows?.let { withTimeoutOrNull(QUICK_ANSWER_MILLIS) { it.await() } }
                    if (soon == null && request != answered) emit(Answer(request))
                    if (rows != null) {
                        emit(soon ?: rows.await())
                        answered = request
                    }
                }
            },
        )
    }

    private fun Searched.search(request: SearchRequest, cancellationCheck: () -> Unit): Answer {
        val start = request.range.startMillis(zoneId)
        val end = request.range.endMillis(zoneId)
        return Answer(
            request = request,
            events = visibility.visibleEvents(events.search(request.query, request.mode, start, end, cancellationCheck)),
            tasks = visibility.visibleTasks(tasks.search(request.query, request.mode, start, end, cancellationCheck)),
        )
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

private class Searched(
    val events: SearchableItems<EventEntity>,
    val tasks: SearchableItems<TaskEntity>,
    val visibility: CollectionVisibility,
)

private class Answer(
    val request: SearchRequest,
    val events: List<EventEntity> = emptyList(),
    val tasks: List<TaskEntity> = emptyList(),
)

private const val QUICK_ANSWER_MILLIS = 120L

private fun initialSearchOccurrenceRange(today: LocalDate): CalendarRange =
    SearchOccurrenceLoadingPolicy.initialRange(today)
