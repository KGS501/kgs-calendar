package com.kgs.calendar.widget.data

import com.kgs.calendar.time.*
import kotlinx.datetime.*
import android.content.Context
import com.kgs.calendar.R
import com.kgs.calendar.domain.event.displayColor
import com.kgs.calendar.domain.event.endDateInclusive
import com.kgs.calendar.domain.event.monthOccurrenceKey
import com.kgs.calendar.domain.model.isMonthSurfaceTaskVisible
import com.kgs.calendar.domain.task.displayColor
import com.kgs.calendar.domain.time.toDate
import com.kgs.calendar.widget.WidgetDependencies
import com.kgs.calendar.widget.WidgetLog
import com.kgs.calendar.widget.model.WidgetMonthCandidate
import com.kgs.calendar.widget.model.WidgetMonthLayout
import com.kgs.calendar.widget.model.WidgetMonthModel
import com.kgs.calendar.widget.model.WidgetMonthPage
import com.kgs.calendar.widget.model.WidgetRenderSettings
import com.kgs.calendar.widget.model.monthCacheWindow
import com.kgs.calendar.widget.state.widgetMonthPageModelNamespace
import com.kgs.calendar.widget.withWidgetLocale
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import com.kgs.calendar.time.ZoneId
import kotlinx.coroutines.CancellationException

internal class WidgetMonthPageSource(
    private val context: Context,
    private val queries: WidgetReads,
    private val zoneId: ZoneId = ZoneId.systemDefault(),
) {
    suspend fun load(month: YearMonth, settings: WidgetRenderSettings): WidgetMonthPage {
        val window = settings.weekWindow
        val start = window?.start ?: WidgetMonthModel.gridStart(month, settings.firstDayOfWeek)
        val rowCount = window?.rows ?: WidgetMonthModel.rowCount(month, settings.firstDayOfWeek)
        val endExclusive = start.plusDays((rowCount * 7).toLong())
        val monthLayout = loadLayout(month, start, rowCount, endExclusive, settings)
        return WidgetMonthModel.page(
            month = month,
            start = start,
            rowCount = rowCount,
            monthLayout = monthLayout,
        )
    }

    private suspend fun loadLayout(
        month: YearMonth,
        start: LocalDate,
        rowCount: Int,
        endExclusive: LocalDate,
        settings: WidgetRenderSettings,
    ): WidgetMonthLayout {
        val startMillis = start.atStartOfDay(zoneId).toInstant().toEpochMilli()
        val endMillis = endExclusive.atStartOfDay(zoneId).toInstant().toEpochMilli()
        val labels = context.withWidgetLocale(settings.locale)
        val candidates = mutableListOf<WidgetMonthCandidate>()
        val (events, tasks) = queries.range(startMillis, endMillis)
        events
            .let(settings.collectionVisibility::visibleEvents)
            // The app's month grid shows cancelled events greyed and struck through.
            .forEach { event ->
                val itemStart = event.startsAtMillis.toDate(zoneId)
                val itemEnd = event.endDateInclusive(zoneId).coerceAtLeast(itemStart)
                if (itemEnd < start || !itemStart.isBefore(endExclusive)) return@forEach
                candidates += WidgetMonthCandidate(
                    id = "event:${event.monthOccurrenceKey(uidFallbackForBlankHref = true)}",
                    title = event.title.ifBlank { labels.getString(R.string.no_title) }.truncateForWidget(),
                    color = event.displayColor(),
                    sortMillis = event.startsAtMillis,
                    start = itemStart,
                    end = itemEnd,
                    completed = false,
                    eventStatus = event.status,
                )
            }
        tasks
            .let(settings.collectionVisibility::visibleTasks)
            .filter { task -> isMonthSurfaceTaskVisible(task.isCompleted, task.status) }
            .forEach { task ->
                val itemStart = task.startAtMillis?.toDate(zoneId)
                    ?: task.dueAtMillis?.toDate(zoneId)
                    ?: return@forEach
                val itemEnd = (
                    task.dueAtMillis?.toDate(zoneId)
                        ?: task.startAtMillis?.toDate(zoneId)
                        ?: itemStart
                    ).coerceAtLeast(itemStart)
                if (itemEnd < start || !itemStart.isBefore(endExclusive)) return@forEach
                candidates += WidgetMonthCandidate(
                    id = "task:${task.resourceHref.ifBlank { task.uid }}",
                    title = task.title.ifBlank { labels.getString(R.string.no_title) }.truncateForWidget(),
                    color = task.displayColor(settings.taskColorMode),
                    sortMillis = task.startAtMillis ?: task.dueAtMillis ?: Long.MAX_VALUE,
                    start = itemStart,
                    end = itemEnd,
                    completed = task.isCompleted,
                )
            }
        return WidgetMonthModel.layout(month, start, rowCount, candidates, settings.locale)
    }
}

internal fun warmWidgetMonthPageCache(
    widgets: WidgetDependencies,
    zoneId: ZoneId,
    centerMonth: YearMonth,
    settings: WidgetRenderSettings,
) {
    // A compact window is already tied to exact dates. Warming other months would repeat the same query.
    if (settings.weekWindow != null) return
    val dataGeneration = widgets.state.dataGeneration
    val monthPages = widgets.state.monthPages
    val generation = dataGeneration.current()
    val months = monthCacheWindow(centerMonth)
    if (months.all { month -> monthPages.get(month, settings, zoneId.id, generation) != null }) return
    val appContext = widgets.appContext
    widgets.scheduler.launchLatest(
        key = "month-cache:${widgetMonthPageModelNamespace(settings, zoneId.id)}",
    ) {
        val power = appContext.getSystemService(android.os.PowerManager::class.java)
        val source = widgets.monthPageSource(zoneId)
        forEachUncachedWidgetMonth(
            months = months,
            isCached = { month -> monthPages.get(month, settings, zoneId.id, generation) != null },
            shouldContinue = {
                dataGeneration.current() == generation &&
                    power?.isPowerSaveMode != true && power?.isInteractive != false
            },
        ) { month ->
            try {
                widgets.scheduler.awaitQuiet()
                if (power?.isPowerSaveMode == true || power?.isInteractive == false ||
                    dataGeneration.current() != generation
                ) return@forEachUncachedWidgetMonth
                if (monthPages.get(month, settings, zoneId.id, generation) != null) return@forEachUncachedWidgetMonth
                val page = source.load(month, settings)
                if (dataGeneration.current() != generation) return@forEachUncachedWidgetMonth
                monthPages.put(month, settings, zoneId.id, page, generation)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                WidgetLog.d(appContext, "Failed to warm Month widget cache for $month", error)
            }
        }
    }
}

internal suspend fun forEachUncachedWidgetMonth(
    months: Iterable<YearMonth>,
    isCached: (YearMonth) -> Boolean,
    shouldContinue: () -> Boolean = { true },
    load: suspend (YearMonth) -> Unit,
) {
    for (month in months) {
        if (!shouldContinue()) return
        if (!isCached(month)) load(month)
    }
}
