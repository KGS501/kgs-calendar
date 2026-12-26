package com.kgs.calendar.widget.data

import com.kgs.calendar.data.local.entity.EventEntity
import com.kgs.calendar.data.local.entity.TaskEntity
import com.kgs.calendar.data.query.CalendarQueries
import com.kgs.calendar.data.settings.SettingsStore
import com.kgs.calendar.domain.task.isRecurring
import com.kgs.calendar.time.ZoneId
import com.kgs.calendar.time.appLocaleOf
import com.kgs.calendar.time.defaultAppLocale
import com.kgs.calendar.time.now
import com.kgs.calendar.ui.ChristmasSupport
import com.kgs.calendar.ui.withChristmasSupport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDate

/** Owned by one render batch. Identical ranges share recurrence expansion, never the next refresh. */
internal class WidgetReads(
    private val queries: CalendarQueries,
    private val settings: SettingsStore,
    private val zone: ZoneId,
    val today: LocalDate = LocalDate.now(zone),
) {
    private val support = ReadCache<Unit, TaskEntity?>()

    private suspend fun supportTask(): TaskEntity? {
        if (!ChristmasSupport.visible(today)) return null
        return support.get(Unit) {
            val language = settings.languageMode.first()
            ChristmasSupport.task(
                today, settings.christmasSupportDismissedYears.first(), zone,
                language.localeTag?.let(::appLocaleOf) ?: defaultAppLocale(),
            )
        }
    }

    private val events = ReadCache<Pair<Long, Long>, List<EventEntity>>()
    private val dated = ReadCache<Pair<Long, Long>, List<TaskEntity>>()
    private val tasks = ReadCache<Long, List<TaskEntity>>()
    private val singles = ReadCache<Unit, List<TaskEntity>>()
    private val missed = ReadCache<Long, List<TaskEntity>>()

    suspend fun range(start: Long, end: Long) = coroutineScope {
        val events = async { eventsSnapshot(start, end) }
        val tasks = datedTasksSnapshot(start, end)
        events.await() to tasks
    }

    private suspend fun eventsSnapshot(start: Long, end: Long) =
        events.get(start to end) { queries.eventsSnapshot(start, end) }

    private suspend fun datedTasksSnapshot(start: Long, end: Long) =
        dated.get(start to end) { queries.datedTasksSnapshot(start, end).withChristmasSupport(supportTask(), start, end) }

    suspend fun taskListSnapshot(start: Long) = tasks.get(start) { queries.taskListSnapshot(start).withChristmasSupport(supportTask()) }

    // Recurring tasks arrive as missed occurrences. Do not fetch the entire task
    // history or expand every series to its next occurrence just to find old singles.
    suspend fun scheduledSinglesSnapshot() = singles.get(Unit) {
        queries.scheduledOpenTasksSnapshot().filterNot { it.isRecurring }
    }

    suspend fun missedTaskOccurrencesSnapshot(start: Long) =
        missed.get(start) { queries.missedTaskOccurrencesSnapshot(start) }
}

internal class ReadCache<K, V> {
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
