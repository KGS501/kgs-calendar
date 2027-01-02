package com.kgs.calendar.widget.model

import com.kgs.calendar.data.settings.WidgetWeekSpan
import com.kgs.calendar.time.*
import kotlinx.datetime.*
import java.time.Clock
import kotlinx.datetime.YearMonth
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

internal enum class MonthCommand {
    Previous,
    Next,
    Today,
}

/**
 * What a month widget was paged to. Without a [month] it follows the clock: the current month or week is never kept
 * as a date, because it would still be there when the next one begins.
 */
internal data class MonthNavSnapshot(
    val widgetId: Int,
    val month: YearMonth?,
    val page: Int,
    val direction: Int,
    val revision: Long,
    val weekAnchor: LocalDate? = null,
)

internal fun monthCacheWindow(center: YearMonth): List<YearMonth> =
    listOf(0L, 1L, -1L, 2L, -2L).map(center::plusMonths)

internal class MonthNavSynchronizationDomain {
    private val locks = ConcurrentHashMap<Int, Any>()

    fun <T> withWidgetLock(widgetId: Int, block: () -> T): T =
        synchronized(locks.computeIfAbsent(widgetId) { Any() }) {
            block()
        }
}

internal interface MonthNavStorage {
    fun update(
        widgetId: Int,
        transform: (MonthNavSnapshot?) -> MonthNavSnapshot,
    ): MonthNavSnapshot

    fun read(widgetId: Int): MonthNavSnapshot?

    fun applyIfCurrent(
        snapshot: MonthNavSnapshot,
        block: () -> Unit,
    ): Boolean

    fun applyIfRevisionCurrent(
        widgetId: Int,
        revision: Long,
        block: () -> Unit,
    ): Boolean
}

internal class WidgetMonthNavigation(
    private val storage: MonthNavStorage,
    private val clock: Clock,
) {
    fun navigate(
        widgetId: Int,
        command: MonthCommand,
        span: WidgetWeekSpan = WidgetWeekSpan.FullMonth,
    ): MonthNavSnapshot =
        storage.update(widgetId) { current ->
            val today = java.time.LocalDate.now(clock).toKotlinLocalDate()
            val thisMonth = YearMonth.from(today)
            val currentPage = current?.page?.coerceIn(0, 1) ?: 0
            val direction = when (command) {
                MonthCommand.Previous -> -1
                MonthCommand.Next -> 1
                MonthCommand.Today -> 0
            }
            // A date keeps paging continuous at month boundaries. Pages are at least two weeks apart,
            // so one less than a week from today is where the paging began, maybe a day ago.
            val target = span.weeks?.takeIf { direction != 0 }
                ?.let { weeks -> (current?.weekAnchor ?: today).plusWeeks(direction * weeks) }
                ?.takeUnless { abs(it.toEpochDay() - today.toEpochDay()) < 7 }
            val month = when {
                direction == 0 -> null
                span.weeks != null -> target?.let { YearMonth.from(it) }
                else -> (current?.month ?: thisMonth).plusMonths(direction.toLong()).takeUnless { it == thisMonth }
            }
            MonthNavSnapshot(
                widgetId = widgetId,
                month = month,
                page = if (command == MonthCommand.Today) currentPage else 1 - currentPage,
                direction = direction,
                revision = (current?.revision ?: 0L) + 1L,
                weekAnchor = target,
            )
        }

    fun isCurrent(snapshot: MonthNavSnapshot): Boolean =
        storage.read(snapshot.widgetId)?.revision == snapshot.revision

    fun applyIfCurrent(
        snapshot: MonthNavSnapshot,
        block: () -> Unit,
    ): Boolean = storage.applyIfCurrent(snapshot, block)

    fun applyIfRevisionCurrent(
        widgetId: Int,
        revision: Long,
        block: () -> Unit,
    ): Boolean = storage.applyIfRevisionCurrent(widgetId, revision, block)
}
