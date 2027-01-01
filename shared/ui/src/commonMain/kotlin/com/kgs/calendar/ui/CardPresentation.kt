package com.kgs.calendar.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LongState
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.time.TimeSource
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kgs.calendar.data.local.entity.TaskEntity

@Composable
internal fun showsPriorityLabel(task: TaskEntity): Boolean =
    LocalViewOptions.current.priorityLabels && task.priority in 1..9

@Composable
internal fun PriorityLabel(task: TaskEntity, ink: Color, modifier: Modifier = Modifier, endGap: Dp = 3.dp) {
    if (!showsPriorityLabel(task)) return
    Text(
        "P${task.priority}",
        modifier.padding(end = endGap).background(ink.copy(alpha = 0.16f), CircleShape).padding(horizontal = 3.dp),
        color = ink, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false,
        style = TextStyle(
            fontSize = 9.sp,
            lineHeight = 12.sp,
            lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
        ),
    )
}

internal fun Modifier.fadingScroll(state: ScrollState) = scrollEdges(state).verticalScroll(state)

/** Fade only toward more content. Cache the masks and read scroll flags in the draw phase. */
internal fun Modifier.scrollEdges(state: ScrollableState, fadeBottom: Boolean = true) = graphicsLayer {
    compositingStrategy = if (state.canScrollBackward || (fadeBottom && state.canScrollForward)) CompositingStrategy.Offscreen
        else CompositingStrategy.Auto
}.drawWithCache {
    val depth = minOf(16.dp.toPx(), size.height / 3)
    val top = Brush.verticalGradient(listOf(Color.Transparent, Color.Black), endY = depth)
    val bottom = Brush.verticalGradient(listOf(Color.Black, Color.Transparent), startY = size.height - depth)
    onDrawWithContent {
        drawContent()
        if (state.canScrollBackward) drawRect(top, blendMode = BlendMode.DstIn)
        if (fadeBottom && state.canScrollForward) drawRect(bottom, blendMode = BlendMode.DstIn)
    }
}

/**
 * The time of all priority pulses, about 30 times a second. An infinite transition would redraw the
 * calendar with every frame of the screen, and as fast as possible on the desktop.
 */
internal class PriorityClock(private val scope: CoroutineScope, override val desktop: Boolean) : PriorityTime {
    override val millis = mutableLongStateOf(0L)
    private var users = 0
    private var ticker: Job? = null

    override fun subscribe() {
        if (++users != 1) return
        ticker = scope.launch { if (desktop) tickByTimer() else tickWithScreen() }
    }

    override fun unsubscribe() {
        if (--users == 0) ticker?.cancel()
    }

    /** The desktop has no steady frame rate to follow. */
    private suspend fun tickByTimer() {
        val start = TimeSource.Monotonic.markNow()
        val offset = millis.longValue
        while (true) {
            delay(32)
            millis.longValue = offset + start.elapsedNow().inWholeMilliseconds
        }
    }

    /** Every second frame at 60 Hz, every third at 90 Hz and every fourth at 120 Hz. In the background there are no frames, so the clock rests there. */
    private suspend fun tickWithScreen() {
        val motionScale = currentCoroutineContext()[MotionDurationScale]
        val offset = millis.longValue
        val start = withFrameNanos { it }
        var last = start
        while (true) {
            // The system's setting for removing animations.
            if (motionScale?.scaleFactor == 0f) snapshotFlow { motionScale.scaleFactor }.first { it > 0f }
            // The wait begins only once the last frame is done, so it is shorter than the gap; otherwise a slow phone would miss its frame.
            delay(WaitMillis)
            do {
                val due = withFrameNanos { frame ->
                    (frame - last >= MinFrameGapNanos).also { due ->
                        if (due) {
                            millis.longValue = offset + (frame - start) / 1_000_000
                            last = frame
                        }
                    }
                }
            } while (!due)
        }
    }

    private companion object {
        const val WaitMillis = 24L
        const val MinFrameGapNanos = 28_000_000L
    }
}

/** The time that the pulses of the cards follow. It runs only while there are cards that follow it. */
internal interface PriorityTime {
    val millis: LongState
    val desktop: Boolean
    fun subscribe()
    fun unsubscribe()
}

/** [source] for a place that is composed but not always in sight, such as a closed drawer: there its pulses rest. */
internal class HideablePriorityTime(private val source: PriorityTime) : PriorityTime by source {
    private var users = 0
    private var running = false
    var shown = false
        set(value) {
            field = value
            update()
        }

    override fun subscribe() {
        users++
        update()
    }

    override fun unsubscribe() {
        users--
        update()
    }

    private fun update() {
        val run = shown && users > 0
        if (run == running) return
        running = run
        if (run) source.subscribe() else source.unsubscribe()
    }
}

internal val LocalPriorityClock = staticCompositionLocalOf<PriorityTime?> { null }
