package com.kgs.calendar.widget.model

import com.kgs.calendar.data.settings.WidgetWeekSpan
import com.kgs.calendar.time.*
import kotlinx.datetime.*
import java.time.Clock
import kotlinx.datetime.YearMonth
import java.util.concurrent.ConcurrentHashMap

internal enum class MonthCommand {
    Previous,
    Next,
    Today,
}

internal data class MonthNavSnapshot(
    val widgetId: Int,
    val month: YearMonth,
    val page: Int,
    val direction: Int,
    val revision: Long,
    val weekAnchor: LocalDate? = null,
)

internal fun selectMonthNavigationInitialPage(
    cached: WidgetMonthPage?,
): WidgetMonthPage? = cached

internal data class MonthAuthoritativePageDecision(
    val apply: Boolean,
    val cache: Boolean,
)

internal fun authoritativeMonthPageDecision(
    navigationCurrent: Boolean,
    loadedGeneration: Long,
    currentGeneration: Long,
): MonthAuthoritativePageDecision = MonthAuthoritativePageDecision(
    apply = navigationCurrent,
    cache = navigationCurrent && loadedGeneration == currentGeneration,
)

internal fun monthCacheWindow(center: YearMonth): List<YearMonth> =
    (-6L..6L).map(center::plusMonths)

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
            val currentMonth = current?.month ?: YearMonth.from(today)
            val currentPage = current?.page?.coerceIn(0, 1) ?: 0
            val direction = when (command) {
                MonthCommand.Previous -> -1
                MonthCommand.Next -> 1
                MonthCommand.Today -> 0
            }
            // A date keeps paging continuous at month boundaries. Returning to the live
            // page clears the anchor so future week rollovers follow today again.
            val target = span.weeks?.takeIf { direction != 0 }?.let { weeks ->
                (current?.weekAnchor ?: today).plusWeeks(direction * weeks)
            }
            MonthNavSnapshot(
                widgetId = widgetId,
                month = target?.let { YearMonth.from(it) } ?: when (command) {
                    MonthCommand.Previous -> currentMonth.minusMonths(1)
                    MonthCommand.Next -> currentMonth.plusMonths(1)
                    MonthCommand.Today -> YearMonth.from(today)
                },
                page = if (command == MonthCommand.Today) currentPage else 1 - currentPage,
                direction = direction,
                revision = (current?.revision ?: 0L) + 1L,
                weekAnchor = target?.takeUnless { it == today },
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
