package com.kgs.calendar.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import com.kgs.calendar.ui.desktop.CalendarChrome
import com.kgs.calendar.ui.desktop.LocalCalendarChrome

/** Lets a text run out at the right edge instead of cutting it off there. */
@Composable
internal fun rememberRightEdgeFade(edgeWidth: Dp = 22.dp): Modifier = rememberEdgeFade(edgeWidth, atBottom = false)

/** The same for a column of texts at its bottom edge. */
@Composable
internal fun rememberBottomEdgeFade(edgeHeight: Dp = 8.dp): Modifier = rememberEdgeFade(edgeHeight, atBottom = true)

@Composable
private fun rememberEdgeFade(edge: Dp, atBottom: Boolean): Modifier {
    // On a computer a text of its own layer is smoothed in another way than one without. It would change
    // its look at the moment it reaches the fade.
    val always = LocalCalendarChrome.current == CalendarChrome.Desktop
    return remember(edge, atBottom, always) { EdgeFade(edge, atBottom, always).modifier }
}

/**
 * A fade needs a picture of its own for what it fades, and a few dozen of those are most of the work of
 * drawing a full day. So there is only one where something reaches the fade: elsewhere it changes nothing.
 */
private class EdgeFade(private val edge: Dp, private val atBottom: Boolean, private val always: Boolean) {
    // Written and read by the modifiers of one element, which are always measured and placed together.
    private var reached = true

    val modifier: Modifier = Modifier
        .layout { measurable, constraints ->
            val content = measurable.measure(constraints)
            layout(content.width, content.height) {
                if (reached) content.placeWithLayer(0, 0, layerBlock = OwnPicture) else content.place(0, 0)
            }
        }
        .drawWithContent {
            // The picture ends at the edges of the text, and so do shadows and letters without one.
            if (reached) drawContent() else clipRect { this@drawWithContent.drawContent() }
            if (reached) drawFade()
        }
        .layout { measurable, constraints ->
            val content = measurable.measure(if (atBottom) constraints.copy(minHeight = 0) else constraints.copy(minWidth = 0))
            val width = constraints.constrainWidth(content.width)
            val height = constraints.constrainHeight(content.height)
            val fadeStart = (if (atBottom) height else width) - (edge + Overhang).roundToPx()
            reached = always ||
                (if (atBottom) content.height else content.width) > fadeStart ||
                // A text that starts at the right is always in the fade.
                !atBottom && layoutDirection == LayoutDirection.Rtl
            layout(width, height) { content.placeRelative(0, 0) }
        }

    private fun ContentDrawScope.drawFade() {
        if (atBottom) {
            val height = edge.toPx().coerceAtMost(size.height)
            drawRect(
                brush = Brush.verticalGradient(
                    0f to Color.Black,
                    1f to Color.Transparent,
                    startY = size.height - height,
                    endY = size.height,
                ),
                topLeft = Offset(0f, size.height - height),
                size = Size(size.width, height),
                blendMode = BlendMode.DstIn,
            )
        } else {
            val width = edge.toPx().coerceAtMost(size.width)
            drawRect(
                brush = Brush.horizontalGradient(
                    0.00f to Color.Black,
                    0.55f to Color.Black.copy(alpha = 0.95f),
                    0.78f to Color.Black.copy(alpha = 0.65f),
                    0.92f to Color.Black.copy(alpha = 0.22f),
                    1.00f to Color.Transparent,
                    startX = size.width - width,
                    endX = size.width,
                ),
                topLeft = Offset(size.width - width, 0f),
                size = Size(width, size.height),
                blendMode = BlendMode.DstIn,
            )
        }
    }

    private companion object {
        /** How far a shadow or a slanted letter may reach out of its text. */
        val Overhang = 4.dp
        val OwnPicture: GraphicsLayerScope.() -> Unit = { compositingStrategy = CompositingStrategy.Offscreen }
    }
}
