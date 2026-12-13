package com.kgs.calendar.widget.render

import com.kgs.calendar.time.*
import kotlinx.datetime.*
import android.os.Bundle
import android.os.SystemClock
import android.widget.RemoteViews
import com.kgs.calendar.widget.KgsWidgetKind
import com.kgs.calendar.widget.WidgetDependencies
import com.kgs.calendar.widget.WidgetLog
import com.kgs.calendar.widget.data.WidgetSnapshotLoader
import com.kgs.calendar.widget.model.MonthWidgetRenderResult
import com.kgs.calendar.widget.model.PreparedMonthWidgetRender
import com.kgs.calendar.widget.model.PreparedMultiWidgetRender
import com.kgs.calendar.widget.model.WidgetCollectionSnapshot
import com.kgs.calendar.widget.model.preparedWidgetValue
import com.kgs.calendar.time.ZoneId

internal class KgsWidgetRenderer(
    private val widgets: WidgetDependencies,
    batch: Boolean = false,
    private val zoneId: ZoneId = ZoneId.systemDefault(),
) {
    private val context = widgets.appContext
    val versions = widgets.state.versions.snapshot()
    private val batchSnapshots = if (batch) WidgetSnapshotLoader(widgets, zoneId) else null
    private val snapshots get() = batchSnapshots ?: WidgetSnapshotLoader(widgets, zoneId)
    private val monthPages = WidgetMonthPageBinder(context, zoneId)
    private val dayRenderer = DayWidgetRenderer(context, zoneId)
    private val monthRenderer = MonthWidgetRenderer(context, monthPages)
    private val multiRenderer = MultiWidgetRenderer(context, zoneId, monthPages)
    private val collectionRenderer get() = CollectionWidgetRenderer(context, zoneId, snapshots.dataSource)

    suspend fun render(
        kind: KgsWidgetKind,
        appWidgetId: Int,
        options: Bundle,
        collectionSnapshot: WidgetCollectionSnapshot? = null,
        preparedMulti: PreparedMultiWidgetRender? = null,
    ): RemoteViews {
        val start = SystemClock.elapsedRealtime()
        val result = when (kind) {
            KgsWidgetKind.Month -> renderMonthUpdate(appWidgetId, options).views
            KgsWidgetKind.Day -> renderDayWidget(appWidgetId, options)
            KgsWidgetKind.Multi -> renderMultiWidget(
                appWidgetId = appWidgetId,
                options = options,
                prepared = preparedMulti,
            )
            else -> collectionRenderer.renderCollectionWidget(
                kind = kind,
                appWidgetId = appWidgetId,
                options = options,
                collectionSnapshot = collectionSnapshot,
            )
        }
        WidgetLog.d(context, "Rendered ${kind.name} widget $appWidgetId in ${SystemClock.elapsedRealtime() - start}ms")
        return result
    }

    suspend fun prepareDayUpdate(appWidgetId: Int, options: Bundle) = snapshots.prepareDayWidget(appWidgetId, options)

    fun renderDayUpdate(prepared: com.kgs.calendar.widget.model.PreparedDayWidgetRender) =
        dayRenderer.renderDayWidget(prepared)

    fun renderMultiUpdate(prepared: PreparedMultiWidgetRender) =
        multiRenderer.renderMultiWidget(prepared.appWidgetId, prepared)

    suspend fun prepareMonthUpdate(appWidgetId: Int, options: Bundle): PreparedMonthWidgetRender =
        snapshots.prepareMonthWidget(appWidgetId, options)

    suspend fun prepareMultiUpdate(appWidgetId: Int, options: Bundle): PreparedMultiWidgetRender =
        snapshots.prepareMultiWidget(appWidgetId, options)

    fun renderMonthUpdate(prepared: PreparedMonthWidgetRender): MonthWidgetRenderResult =
        monthRenderer.renderPreparedMonthPage(prepared)

    suspend fun renderMonthUpdate(appWidgetId: Int, options: Bundle): MonthWidgetRenderResult =
        monthRenderer.renderPreparedMonthPage(snapshots.prepareMonthWidget(appWidgetId, options))

    suspend fun collectionSnapshot(kind: KgsWidgetKind, appWidgetId: Int): WidgetCollectionSnapshot? =
        snapshots.collectionSnapshot(kind, appWidgetId)

    fun error(kind: KgsWidgetKind, appWidgetId: Int, message: String): RemoteViews =
        collectionRenderer.error(kind, appWidgetId, message)

    private suspend fun renderDayWidget(
        appWidgetId: Int,
        options: Bundle,
    ): RemoteViews = dayRenderer.renderDayWidget(
        prepared = snapshots.prepareDayWidget(appWidgetId, options),
    )

    private suspend fun renderMultiWidget(
        appWidgetId: Int,
        options: Bundle,
        prepared: PreparedMultiWidgetRender? = null,
    ): RemoteViews {
        val renderData = preparedWidgetValue(prepared) {
            snapshots.prepareMultiWidget(appWidgetId, options)
        }
        return multiRenderer.renderMultiWidget(appWidgetId, renderData)
    }
}
