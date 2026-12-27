package com.kgs.calendar.ui.desktop

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.kgs.calendar.ui.MotionEmphasized
import com.kgs.calendar.ui.MotionLong
import com.kgs.calendar.ui.MotionStandard
import com.kgs.calendar.ui.MotionStandardAccelerate
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** The side whose drawer is turning into a column: it stays in place while the calendar makes room under it. */
internal enum class PaneSide { Sidebar, Tasks }

/**
 * A side column of a tablet while it isn't pinned: it slides in from its edge over the calendar. A tap
 * beside it or a swipe towards its edge puts it away. When it gets pinned ([docking]) it doesn't move:
 * only the backdrop goes, the column opens below it at the same place, and then the drawer is dropped.
 */
@Composable
internal fun PaneDrawer(
    visible: Boolean,
    docking: Boolean,
    end: Boolean,
    width: Dp,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val progress = remember { Animatable(if (visible) 1f else 0f) }
    val dock by animateFloatAsState(
        targetValue = if (docking) 1f else 0f,
        // Only docking is shown; afterwards the drawer is gone and starts over.
        animationSpec = if (docking) tween(MotionLong, easing = MotionEmphasized) else tween(0),
        label = "paneDrawerDock",
    )
    var docked by remember { mutableStateOf(false) }
    LaunchedEffect(visible, docking) {
        when {
            docking -> {
                docked = true
                progress.snapTo(1f)
            }
            visible -> progress.animateTo(1f, tween(240, easing = MotionStandard))
            docked -> progress.snapTo(0f)
            else -> progress.animateTo(0f, tween(200, easing = MotionStandardAccelerate))
        }
        if (!docking) docked = false
    }
    // Kept only while there is something to see: the pinned column has the same content.
    val away by remember { derivedStateOf { progress.value == 0f } }
    if (!visible && !docking && away) return
    val widthPx = with(LocalDensity.current) { width.toPx() }
    val scope = rememberCoroutineScope()
    val dismiss by rememberUpdatedState(onDismiss)
    val quiet = remember { MutableInteractionSource() }
    Box(modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = progress.value * (1f - dock) }
                .background(Color.Black.copy(alpha = 0.42f))
                .then(
                    if (docking) Modifier else Modifier.clickable(interactionSource = quiet, indication = null) { dismiss() },
                ),
        )
        val corner = 18.dp * (1f - dock)
        Surface(
            modifier = Modifier
                .align(if (end) Alignment.CenterEnd else Alignment.CenterStart)
                .offset { IntOffset((widthPx * (1f - progress.value) * if (end) 1f else -1f).roundToInt(), 0) }
                .fillMaxHeight()
                .width(width)
                .pointerInput(end, widthPx) {
                    fun settle() {
                        if (progress.value < 1f - DismissFraction) dismiss()
                        else scope.launch { progress.animateTo(1f, tween(200, easing = MotionStandard)) }
                    }
                    detectHorizontalDragGestures(onDragCancel = ::settle, onDragEnd = ::settle) { change, amount ->
                        change.consume()
                        val towardsEdge = if (end) amount else -amount
                        val next = (progress.value - towardsEdge / widthPx).coerceIn(0f, 1f)
                        scope.launch { progress.snapTo(next) }
                    }
                },
            shape = if (end) {
                RoundedCornerShape(topStart = corner, bottomStart = corner)
            } else {
                RoundedCornerShape(topEnd = corner, bottomEnd = corner)
            },
            color = MaterialTheme.colorScheme.background,
        ) { content() }
    }
}

/** Swiped this far of its width, the drawer closes. */
private const val DismissFraction = 0.28f
