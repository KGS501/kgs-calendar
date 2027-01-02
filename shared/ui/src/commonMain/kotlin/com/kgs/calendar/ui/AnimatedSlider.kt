package com.kgs.calendar.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Keep Material's hit testing, key handling, snapping and range semantics on the real value.
// A fixed thumb slot keeps the endpoints still. Only the paint follows the animation.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AnimatedSlider(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    steps: Int = 0,
    onFinished: (() -> Unit)? = null,
    inset: Dp = 12.dp,
    draw: DrawScope.(fraction: Float, held: Float) -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    var pressed by remember { mutableStateOf(false) }
    val dragging by source.collectIsDraggedAsState()
    val held = animateFloatAsState(if (pressed || dragging) 1f else 0f, tween(125), label = "sliderPress")
    val fraction = animateFloatAsState(
        ((value - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f),
        tween(if (dragging && steps == 0) 32 else 135),
        label = "sliderPosition",
    )
    Slider(
        value = value,
        valueRange = range,
        steps = steps,
        // The slider emits drag interactions only after crossing touch slop. Observe
        // down/up without consuming them so a stationary press animates as well.
        modifier = modifier.pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                pressed = true
                try {
                    waitForUpOrCancellation(pass = PointerEventPass.Initial)
                } finally {
                    pressed = false
                }
            }
        },
        interactionSource = source,
        onValueChange = onChange,
        onValueChangeFinished = onFinished,
        thumb = { Box(Modifier.size(inset * 2, 30.dp)) },
        track = {
            Canvas(Modifier.fillMaxWidth().height(30.dp)) {
                scale(if (layoutDirection == LayoutDirection.Rtl) -1f else 1f, 1f) {
                    draw(fraction.value, held.value)
                }
            }
        },
    )
}

@Composable
internal fun SliderValue(value: Int, label: String, color: Color) {
    // Capture the formatted label with its value so a moving label never changes in flight.
    AnimatedContent(
        targetState = value to label,
        contentAlignment = Alignment.CenterEnd,
        transitionSpec = {
            val direction = if (targetState.first > initialState.first) 1 else -1
            val enter = slideInVertically(tween(160)) { it * direction / 2 } + fadeIn(tween(100, 60))
            val exit = slideOutVertically(tween(160)) { -it * direction / 2 } + fadeOut(tween(95))
            (enter togetherWith exit) using SizeTransform(clip = false) { _, _ -> tween(160) }
        },
        label = "sliderLabel",
    ) { (_, text) ->
        Text(text, color = color, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, softWrap = false)
    }
}
