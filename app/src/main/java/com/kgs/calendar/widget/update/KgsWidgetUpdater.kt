package com.kgs.calendar.widget.update

import android.appwidget.AppWidgetManager
import android.os.Build
import android.os.SystemClock
import android.util.SizeF
import android.widget.RemoteViews
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import com.kgs.calendar.widget.render.KgsWidgetRenderer
import com.kgs.calendar.widget.KgsWidgetKind
import com.kgs.calendar.widget.WidgetDependencies
import com.kgs.calendar.widget.model.WidgetRenderKey
import com.kgs.calendar.widget.model.WidgetSize
import com.kgs.calendar.widget.model.shouldBuildWidgetRemoteViews
import com.kgs.calendar.widget.model.usesCollectionList

internal enum class PublishResult { Applied, Unchanged, Superseded }

internal class KgsWidgetUpdater(private val widgets: WidgetDependencies) {
    private val context = widgets.appContext
    private val state = widgets.state

    suspend fun update(
        kind: KgsWidgetKind,
        id: Int,
        force: Boolean,
        cause: WidgetUpdateCause,
        renderer: KgsWidgetRenderer,
        ticket: WidgetVersions.Ticket,
    ): PublishResult {
        if (!ticket.current()) return PublishResult.Superseded
        if (!force && cause == WidgetUpdateCause.DataChange && ticket.alreadyApplied()) return PublishResult.Unchanged
        return WidgetPerformanceMonitor.trace(context, kind, id, cause) { metrics ->
            val manager = AppWidgetManager.getInstance(context)
            val options = manager.getAppWidgetOptions(id)
            val revision = when (kind) {
                KgsWidgetKind.Month, KgsWidgetKind.Multi -> state.month.revision(id)
                else -> null
            }
            val started = SystemClock.elapsedRealtime()
            val month = if (kind == KgsWidgetKind.Month) renderer.prepareMonthUpdate(id, options) else null
            val multi = if (kind == KgsWidgetKind.Multi) renderer.prepareMultiUpdate(id, options) else null
            val day = if (kind == KgsWidgetKind.Day) renderer.prepareDayUpdate(id, options) else null
            val collection = multi?.collectionSnapshot ?: if (kind.usesCollectionList) renderer.collectionSnapshot(kind, id) else null
            metrics.recordDataLoad(
                SystemClock.elapsedRealtime() - started,
                month?.itemCount ?: multi?.itemCount ?: day?.gridRows?.size ?: collection?.rows?.size ?: 0,
            )
            val sizes = WidgetSize.variants(options, kind)
            // Day models are immutable. Structural equality includes recurring IDs, the time
            // marker and geometry without serializing every task and hour into a giant string.
            val signature = WidgetRenderKey(sizes, month?.signature ?: multi?.signature ?: collection?.signature, day)
            if (!ticket.current()) return@trace PublishResult.Superseded
            // The pre-12 bitmap paints the current time during drawing, outside the model.
            val legacyClock = day != null && day.day == day.today && Build.VERSION.SDK_INT < 31
            if (!force && !legacyClock && !shouldBuildWidgetRemoteViews(signature) { state.collectionSignatures.matches(kind, id, it) }) {
                ticket.markApplied()
                return@trace PublishResult.Unchanged
            }

            val renderStarted = SystemClock.elapsedRealtime()
            fun renderSize(size: WidgetSize): RemoteViews = when {
                month != null -> renderer.renderMonthUpdate(month.atSize(size)).views
                multi != null -> renderer.renderMultiUpdate(multi.atSize(size))
                else -> renderer.renderDayUpdate(requireNotNull(day).copy(size = size))
            }
            val views = when {
                // The day bitmap keeps its proportions, so each orientation needs its own.
                day != null && Build.VERSION.SDK_INT < 31 -> WidgetSize.landscape(options, kind)
                    ?.let { RemoteViews(renderSize(it), renderSize(sizes.single())) }
                    ?: renderSize(sizes.single())
                sizes.isEmpty() -> renderer.render(kind, id, options, collectionSnapshot = collection)
                sizes.size == 1 -> renderSize(sizes.single())
                Build.VERSION.SDK_INT >= 32 -> RemoteViews(sizes.associate {
                    SizeF(it.widthDp.toFloat(), it.heightDp.toFloat()) to renderSize(it)
                })
                else -> renderSize(sizes.first())
            }
            metrics.recordRemoteViewsBuild(SystemClock.elapsedRealtime() - renderStarted)
            currentCoroutineContext().ensureActive()
            var result = PublishResult.Superseded
            fun publish() {
                if (!ticket.current()) return
                val start = SystemClock.elapsedRealtime()
                manager.updateAppWidget(id, views)
                metrics.recordBinderApply(SystemClock.elapsedRealtime() - start)
                state.collectionSignatures.markApplied(kind, id, signature)
                ticket.markApplied()
                if (day?.startsAtTop == true) state.day.markAtTop(id)
                result = PublishResult.Applied
            }
            if (revision == null) publish() else {
                // A newer navigation command always queues its own render.
                state.month.applyIfRevisionCurrent(id, revision, ::publish)
            }
            result
        }
    }
}
