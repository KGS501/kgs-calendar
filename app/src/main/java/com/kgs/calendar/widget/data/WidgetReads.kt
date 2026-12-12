package com.kgs.calendar.widget.data

import com.kgs.calendar.data.local.entity.EventEntity
import com.kgs.calendar.data.local.entity.TaskEntity
import com.kgs.calendar.data.query.CalendarQueries
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/** Owned by one render batch. Identical ranges share recurrence expansion, never the next refresh. */
internal class WidgetReads(private val queries: CalendarQueries) {
    private val events = ReadCache<Pair<Long, Long>, List<EventEntity>>()
    private val dated = ReadCache<Pair<Long, Long>, List<TaskEntity>>()
    private val tasks = ReadCache<Long, List<TaskEntity>>()
    private val missed = ReadCache<Long, List<TaskEntity>>()

    suspend fun range(start: Long, end: Long) = coroutineScope {
        val events = async { eventsSnapshot(start, end) }
        val tasks = datedTasksSnapshot(start, end)
        events.await() to tasks
    }

    private suspend fun eventsSnapshot(start: Long, end: Long) =
        events.get(start to end) { queries.eventsSnapshot(start, end) }

    private suspend fun datedTasksSnapshot(start: Long, end: Long) =
        dated.get(start to end) { queries.datedTasksSnapshot(start, end) }

    suspend fun taskListSnapshot(start: Long) = tasks.get(start) { queries.taskListSnapshot(start) }

    suspend fun missedTaskOccurrencesSnapshot(start: Long) =
        missed.get(start) { queries.missedTaskOccurrencesSnapshot(start) }
}

internal class ReadCache<K, V : Any> {
    private val values = mutableMapOf<K, CompletableDeferred<V>>()

    suspend fun get(key: K, load: suspend () -> V): V {
        while (true) {
            var owner = false
            val shared = synchronized(values) {
                values.getOrPut(key) {
                    owner = true
                    CompletableDeferred()
                }
            }
            if (!owner) {
                try {
                    return shared.await()
                } catch (cancelled: CancellationException) {
                    // A deleted widget may have owned this read. Surviving peers can reload.
                    currentCoroutineContext().ensureActive()
                    continue
                }
            }
            try {
                return load().also { shared.complete(it) }
            } catch (failure: Throwable) {
                synchronized(values) { values.remove(key) }
                shared.completeExceptionally(failure)
                throw failure
            }
        }
    }
}
