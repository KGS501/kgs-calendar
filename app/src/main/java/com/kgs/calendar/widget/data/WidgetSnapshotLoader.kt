package com.kgs.calendar.widget.data

import com.kgs.calendar.time.*
import kotlinx.datetime.*
import android.appwidget.AppWidgetManager
import android.os.Bundle
import android.os.SystemClock
import com.kgs.calendar.data.settings.SettingsStore
import com.kgs.calendar.widget.KgsWidgetKind
import com.kgs.calendar.widget.WidgetDependencies
import com.kgs.calendar.widget.WIDGET_MULTI_CONTENT_PADDING_DP
import com.kgs.calendar.widget.WidgetLog
import com.kgs.calendar.widget.model.PreparedDayWidgetRender
import com.kgs.calendar.widget.model.PreparedMonthWidgetRender
import com.kgs.calendar.widget.model.PreparedMultiWidgetRender
import com.kgs.calendar.widget.model.WidgetCollectionSnapshot
import com.kgs.calendar.widget.model.WidgetMonthPage
import com.kgs.calendar.widget.model.WidgetMonthRenderSpec
import com.kgs.calendar.widget.model.WidgetRenderSettings
import com.kgs.calendar.widget.model.WidgetSize
import com.kgs.calendar.widget.model.collectionRenderSignature
import com.kgs.calendar.widget.model.loadingSkeleton
import com.kgs.calendar.widget.model.monthRenderSignature
import com.kgs.calendar.widget.model.multiWidgetRenderSignature
import com.kgs.calendar.widget.model.preparedWidgetValue
import com.kgs.calendar.widget.model.usesCollectionList
import com.kgs.calendar.widget.model.widgetDayGridRows
import com.kgs.calendar.widget.theme.WidgetPalette
import kotlinx.datetime.YearMonth
import com.kgs.calendar.time.ZoneId
import kotlin.math.roundToInt
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

internal class WidgetSnapshotLoader(
    private val widgets: WidgetDependencies,
    private val zoneId: ZoneId = ZoneId.systemDefault(),
) {
    private val context = widgets.appContext
    private val state = widgets.state
    private val reads = WidgetReads(widgets.queries, widgets.settingsStore, zoneId)
    val dataSource = KgsWidgetDataSource(context, widgets.settingsStore, reads, state.taskExpansion, zoneId)
    private val monthPageSource = WidgetMonthPageSource(context, reads, zoneId)
    private val generation = state.dataGeneration.current()
    private val pages = ReadCache<Pair<YearMonth, String>, WidgetMonthPage>()

    private suspend fun monthPage(month: YearMonth, settings: WidgetRenderSettings) =
        pages.get(month to com.kgs.calendar.widget.state.widgetMonthPageModelNamespace(settings, zoneId.id)) {
            monthPageSource.load(month, settings)
        }

    suspend fun prepareDayWidget(appWidgetId: Int, options: Bundle): PreparedDayWidgetRender {
        val settings = dataSource.loadSettings(KgsWidgetKind.Day)
        val palette = WidgetPalette.from(context, settings.themeMode, settings.colorMode)
        val today = dataSource.snapshotDate
        val day = state.day.day(appWidgetId, today)
        val size = WidgetSize.from(options, KgsWidgetKind.Day)
        val useCurrentHourStart = settings.dayWidgetStartAtCurrentHour && day == today
        val (timeline, nextTimeline) = coroutineScope {
            val current = async { dataSource.dayTimeline(day, settings) }
            val next = if (useCurrentHourStart && android.os.Build.VERSION.SDK_INT >= 31) {
                dataSource.dayTimeline(day.plusDays(1), settings)
            } else null
            current.await() to next
        }
        return PreparedDayWidgetRender(
            appWidgetId = appWidgetId,
            settings = settings,
            palette = palette,
            today = today,
            day = day,
            size = size,
            timeline = timeline,
            gridRows = if (android.os.Build.VERSION.SDK_INT >= 31) {
                widgetDayGridRows(timeline, settings, nextTimeline, zoneId, today)
            } else emptyList(),
            allDayExpanded = state.day.isAllDayExpanded(appWidgetId),
        )
    }


    suspend fun collectionSnapshot(kind: KgsWidgetKind, appWidgetId: Int): WidgetCollectionSnapshot? {
        if (!kind.usesCollectionList) return null
        val settings = dataSource.loadSettings(kind)
        val palette = WidgetPalette.from(context, settings.themeMode, settings.colorMode)
        val renderSize = WidgetSize.from(
            AppWidgetManager.getInstance(context).getAppWidgetOptions(appWidgetId),
            kind,
        )
        val rows = dataSource.listRows(kind, settings, appWidgetId)
        val dataSignature = dataSource.collectionSignature(kind, settings, appWidgetId, rows)
        return WidgetCollectionSnapshot(
            kind = kind,
            appWidgetId = appWidgetId,
            settings = settings,
            palette = palette,
            renderSize = renderSize,
            rows = rows,
            signature = collectionRenderSignature(
                dataSignature = dataSignature,
                renderSize = renderSize,
            ),
        )
    }

    suspend fun prepareMonthWidget(
        appWidgetId: Int,
        options: Bundle,
    ): PreparedMonthWidgetRender {
        val settingsStarted = SystemClock.elapsedRealtime()
        val navigation = state.month.snapshot(appWidgetId)
        val settings = dataSource.loadSettings(KgsWidgetKind.Month, navigation?.weekAnchor)
        val settingsMillis = SystemClock.elapsedRealtime() - settingsStarted
        val month = navigation?.month ?: YearMonth.from(dataSource.snapshotDate)
        val cachedPage = state.monthPages.get(month, settings, zoneId.id, generation)
        val pageStarted = SystemClock.elapsedRealtime()
        val page = preparedWidgetValue(cachedPage) {
            monthPage(month, settings)
        }
        WidgetLog.d(
            context,
            "MonthPrepare widget=$appWidgetId settingsMs=$settingsMillis pageMs=${SystemClock.elapsedRealtime() - pageStarted} " +
                "pageCacheHit=${cachedPage != null} generation=$generation currentGeneration=${state.dataGeneration.current()}",
        )
        if (state.dataGeneration.current() == generation) {
            state.monthPages.put(month, settings, zoneId.id, page, generation)
            warmWidgetMonthPageCache(widgets, zoneId, month, settings)
        }
        return prepareMonthPage(appWidgetId, options, settings, page, hasCompleteData = true)
    }

    suspend fun prepareMultiWidget(
        appWidgetId: Int,
        options: Bundle,
    ): PreparedMultiWidgetRender {
        val navigation = state.month.snapshot(appWidgetId)
        val settings = dataSource.loadSettings(KgsWidgetKind.Multi, navigation?.weekAnchor)
        val palette = WidgetPalette.from(context, settings.themeMode, settings.colorMode)
        val today = dataSource.snapshotDate
        val size = WidgetSize.from(options, KgsWidgetKind.Multi)
        val contentHeightDp = (size.heightDp - WIDGET_MULTI_CONTENT_PADDING_DP).coerceAtLeast(2)
        val monthPercent = SettingsStore.normalizeMultiWidgetMonthPercent(settings.multiWidgetMonthPercent)
        val monthPanelHeightDp = ((contentHeightDp * monthPercent) / 100f)
            .roundToInt()
            .coerceIn(1, contentHeightDp - 1)
        val agendaPanelHeightDp = (contentHeightDp - monthPanelHeightDp).coerceAtLeast(1)
        val month = navigation?.month ?: YearMonth.from(today)
        val cachedPage = state.monthPages.get(month, settings, zoneId.id, generation)
        val page = coroutineScope {
            val pageDeferred = async {
                preparedWidgetValue(cachedPage) { monthPage(month, settings) }
            }
            val rowsDeferred = async {
                dataSource.listRows(KgsWidgetKind.Multi, settings, appWidgetId)
            }
            pageDeferred.await() to rowsDeferred.await()
        }
        val monthPage = page.first
        val rows = page.second
        if (state.dataGeneration.current() == generation) {
            state.monthPages.put(month, settings, zoneId.id, monthPage, generation)
            warmWidgetMonthPageCache(widgets, zoneId, month, settings)
        }
        val monthSpec = WidgetMonthRenderSpec.from(
            WidgetSize(widthDp = size.widthDp, heightDp = monthPanelHeightDp),
            monthPage.rowCount,
        )
        val dataSignature = dataSource.collectionSignature(KgsWidgetKind.Multi, settings, appWidgetId, rows)
        val collectionSnapshot = WidgetCollectionSnapshot(
            kind = KgsWidgetKind.Multi,
            appWidgetId = appWidgetId,
            settings = settings,
            palette = palette,
            renderSize = size,
            rows = rows,
            signature = collectionRenderSignature(
                dataSignature = dataSignature,
                renderSize = size,
            ),
        )
        val monthSignature = monthRenderSignature(
            today = today,
            settings = settings,
            palette = palette,
            currentSize = size,
            renderSpec = monthSpec,
            page = monthPage,
        )
        return PreparedMultiWidgetRender(
            appWidgetId = appWidgetId,
            settings = settings,
            palette = palette,
            today = today,
            page = monthPage,
            size = size,
            monthSpec = monthSpec,
            monthPanelHeightDp = monthPanelHeightDp,
            agendaPanelHeightDp = agendaPanelHeightDp,
            collectionSnapshot = collectionSnapshot,
            signature = multiWidgetRenderSignature(
                collectionSignature = collectionSnapshot.signature,
                monthSignature = monthSignature,
                monthPanelHeightDp = monthPanelHeightDp,
                agendaPanelHeightDp = agendaPanelHeightDp,
            ),
        )
    }

    fun prepareMonthPage(
        appWidgetId: Int,
        options: Bundle,
        settings: WidgetRenderSettings,
        page: WidgetMonthPage,
        hasCompleteData: Boolean,
    ): PreparedMonthWidgetRender {
        val today = dataSource.snapshotDate
        val palette = WidgetPalette.from(context, settings.themeMode, settings.colorMode)
        val renderedPage = if (hasCompleteData) page else page.loadingSkeleton(palette.muted)
        val currentSize = WidgetSize.from(options, KgsWidgetKind.Month)
        val renderSpec = WidgetMonthRenderSpec.from(currentSize, renderedPage.rowCount)

        return PreparedMonthWidgetRender(
            appWidgetId = appWidgetId,
            settings = settings,
            palette = palette,
            today = today,
            page = renderedPage,
            currentSize = currentSize,
            renderSpec = renderSpec,
            hasCompleteData = hasCompleteData,
            signature = if (hasCompleteData) {
                monthRenderSignature(
                    today = today,
                    settings = settings,
                    palette = palette,
                    currentSize = currentSize,
                    renderSpec = renderSpec,
                    page = page,
                )
            } else {
                null
            },
        )
    }
}
