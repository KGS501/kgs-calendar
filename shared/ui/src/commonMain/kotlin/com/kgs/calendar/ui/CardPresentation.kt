package com.kgs.calendar.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.time.TimeSource
import androidx.compose.ui.Modifier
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

/** A single low-frequency tick for decorative pulses. Without vsync, an infinite
 * transition would redraw the calendar as fast as possible even between interactions. */
internal class DesktopPriorityClock(private val scope: CoroutineScope) {
    val millis = mutableLongStateOf(0L)
    private var users = 0
    private var ticker: Job? = null

    fun subscribe() {
        if (++users != 1) return
        ticker = scope.launch {
            val start = TimeSource.Monotonic.markNow()
            val offset = millis.longValue
            while (true) {
                delay(32)
                millis.longValue = offset + start.elapsedNow().inWholeMilliseconds
            }
        }
    }

    fun unsubscribe() {
        if (--users == 0) ticker?.cancel()
    }
}

internal val LocalPriorityClock = staticCompositionLocalOf<DesktopPriorityClock?> { null }
