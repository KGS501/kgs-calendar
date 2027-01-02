package com.kgs.calendar.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.layout
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.invalidateMeasurement
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastRoundToInt
import com.kgs.calendar.ui.platform.PlatformFeatures
import kotlin.math.floor

/** Lets a column run out at its bottom edge instead of cutting it off there. */
@Composable
internal fun rememberBottomEdgeFade(edgeHeight: Dp = BottomEdge): Modifier =
    remember(edgeHeight) { BottomEdgeFade(edgeHeight).modifier }

/**
 * A fade of anything needs a picture of its own for what it fades, and a few dozen of those are most of
 * the work of drawing a full day. So there is only one where something reaches the fade: elsewhere it
 * changes nothing. Texts do without, see [cardTexts].
 */
private class BottomEdgeFade(private val edge: Dp) {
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
            if (!reached) return@drawWithContent clipRect { this@drawWithContent.drawContent() }
            drawContent()
            val height = edge.toPx().coerceAtMost(size.height)
            drawRect(
                brush = bottomFade(Color.Black, size.height - height, size.height),
                topLeft = Offset(0f, size.height - height),
                size = Size(size.width, height),
                blendMode = BlendMode.DstIn,
            )
        }
        .layout { measurable, constraints ->
            val content = measurable.measure(constraints.copy(minHeight = 0))
            val width = constraints.constrainWidth(content.width)
            val height = constraints.constrainHeight(content.height)
            reached = content.height > height - (edge + Overhang).roundToPx()
            layout(width, height) { content.placeRelative(0, 0) }
        }

    private companion object {
        val OwnPicture: GraphicsLayerScope.() -> Unit = { compositingStrategy = CompositingStrategy.Offscreen }
    }
}

/** A text on a card. One of a single line does not wrap: it runs on and out at the right edge. */
@Immutable
internal data class CardText(val text: String, val color: Color, val style: TextStyle, val maxLines: Int) {
    constructor(
        text: String,
        color: Color,
        fontSize: TextUnit,
        lineHeight: TextUnit,
        fontFamily: FontFamily?,
        fontWeight: FontWeight = FontWeight.Normal,
        maxLines: Int = 1,
        textDecoration: TextDecoration? = null,
        shadow: Shadow? = null,
    ) : this(
        text,
        color,
        TextStyle(
            fontSize = fontSize,
            fontWeight = fontWeight,
            fontFamily = fontFamily,
            textDecoration = textDecoration,
            shadow = shadow,
            lineHeight = lineHeight,
        ),
        maxLines,
    )

    /**
     * Whether it can fade by its own colour. Emoji have colours of their own, and so do a shadow and the
     * line through a text, which is why texts with these fade as a picture.
     */
    val fadesItself: Boolean = style.textDecoration == null && style.shadow == null && PlatformFeatures.combinesShaders && text.none {
        it.isSurrogate() || it in '\u2190'..'\u2BFF' || it == '\uFE0F' || it in '\u3030'..'\u303D' || it == '\u3297' || it == '\u3299'
    }
}

/**
 * Lays out the texts of the cards and keeps the last ones. The same titles come back in every view and
 * whenever a page does, and laying them out is a good part of the work of showing a page.
 */
internal val LocalCardTextMeasurer = staticCompositionLocalOf<TextMeasurer?> { null }

@Composable
internal fun rememberCardTextMeasurer(): TextMeasurer =
    LocalCardTextMeasurer.current ?: rememberTextMeasurer(cacheSize = 4)

/**
 * Writes [texts] below each other on a card, without an element for each of them: a full week has hundreds
 * of cards, and every element of theirs is work in each frame of a zoom and whenever a page comes up.
 *
 * They start [start] and [top] from the edges. What is too long runs out at the right edge and, with
 * [fadeBottom], at the bottom, instead of being cut off there. Above what the card itself draws.
 */
internal fun Modifier.cardTexts(measurer: TextMeasurer, texts: List<CardText>, start: Dp, top: Dp, fadeBottom: Boolean): Modifier =
    this then CardTextsElement(measurer, texts, start, top, fadeBottom)

/** One such text as an element of its own, as high as it is. */
internal fun Modifier.fadingText(measurer: TextMeasurer, text: CardText): Modifier = this then FadingTextElement(measurer, text)

/**
 * Writes [title] on a pill of the month or year view, in the middle of its height and [padding] from its
 * edges. Of the pill's width, the part before [solidStart] and the one after [solidEnd] fade out: the
 * title begins after the first and has faded before the second. Below what is in the pill.
 */
internal fun Modifier.pillTitle(measurer: TextMeasurer, title: CardText, padding: Dp, solidStart: Float, solidEnd: Float): Modifier =
    this then PillTitleElement(measurer, title, padding, solidStart, solidEnd)

private data class PillTitleElement(
    val measurer: TextMeasurer,
    val title: CardText,
    val padding: Dp,
    val solidStart: Float,
    val solidEnd: Float,
) : ModifierNodeElement<PillTitleNode>() {
    override fun create() = PillTitleNode(measurer, title, padding, solidStart, solidEnd)
    override fun update(node: PillTitleNode) {
        node.measurer = measurer
        node.title = title
        node.padding = padding
        node.solidStart = solidStart
        node.solidEnd = solidEnd
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "pillTitle"
        value = title
    }
}

private class PillTitleNode(
    var measurer: TextMeasurer,
    var title: CardText,
    var padding: Dp,
    var solidStart: Float,
    var solidEnd: Float,
) : Modifier.Node(), DrawModifierNode {
    override fun ContentDrawScope.draw() {
        drawTitle()
        drawContent()
    }

    private fun ContentDrawScope.drawTitle() {
        if (title.text.isEmpty()) return
        val before = padding + size.width.toDp() * solidStart
        val available = size.width - before.roundToPx() - padding.roundToPx()
        if (available <= 0f) return
        val layout = measurer.layOut(title, available.toInt(), layoutDirection, requireDensity())
        val width = minOf(layout.size.width.toFloat(), available)
        val left = if (layoutDirection == LayoutDirection.Rtl) size.width - before.roundToPx() - width else before.roundToPx().toFloat()
        val place = Offset(left, ((size.height - layout.size.height) / 2f).fastRoundToInt().coerceAtLeast(0).toFloat())
        val bottom = minOf(size.height, place.y + layout.size.height)
        val fadeEnd = if (solidEnd < 0.995f) (size.width.toDp() * solidEnd - before).toPx().coerceAtLeast(0f) else Float.POSITIVE_INFINITY
        val fadeStart = (fadeEnd - TitleFade.toPx()).coerceAtLeast(0f)
        if (width <= fadeStart) {
            if (width >= layout.size.width) drawText(layout, title.color, place)
            else clipRect(left, place.y, left + width, bottom) { drawText(layout, title.color, place) }
            return
        }
        // In the coordinates of the text, like the fade's start and end.
        fun fade(color: Color, from: Float) = Brush.horizontalGradient(
            0f to color, 1f to color.copy(alpha = 0f), startX = from + fadeStart, endX = from + fadeEnd.coerceAtLeast(fadeStart + 1f),
        )
        clipRect(left, place.y, left + width, bottom) {
            if (title.fadesItself) {
                drawText(layout, fade(title.color, 0f), place)
            } else {
                val bounds = Rect(left, place.y, left + width, bottom)
                drawIntoCanvas { it.saveLayer(bounds, Paint()) }
                drawText(layout, title.color, place)
                drawRect(fade(Color.Black, left), bounds.topLeft, bounds.size, blendMode = BlendMode.DstIn)
                drawIntoCanvas { it.restore() }
            }
        }
    }
}

private data class CardTextsElement(
    val measurer: TextMeasurer,
    val texts: List<CardText>,
    val start: Dp,
    val top: Dp,
    val fadeBottom: Boolean,
) : ModifierNodeElement<CardTextsNode>() {
    override fun create() = CardTextsNode(measurer, texts, start, top, fadeBottom)
    override fun update(node: CardTextsNode) {
        node.measurer = measurer
        node.texts = texts
        node.start = start
        node.top = top
        node.fadeBottom = fadeBottom
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "cardTexts"
        value = texts
    }
}

private class CardTextsNode(
    var measurer: TextMeasurer,
    var texts: List<CardText>,
    var start: Dp,
    var top: Dp,
    var fadeBottom: Boolean,
) : Modifier.Node(), DrawModifierNode {
    override fun ContentDrawScope.draw() {
        drawContent()
        val rightToLeft = layoutDirection == LayoutDirection.Rtl
        val padding = start.roundToPx()
        val area = Rect(if (rightToLeft) 0f else padding.toFloat(), 0f, size.width - if (rightToLeft) padding else 0, size.height)
        if (area.width <= 0f || area.height <= 0f) return
        val density = requireDensity()
        val layouts = texts.map { measurer.layOut(it, area.width.toInt(), layoutDirection, density) }
        var y = top.roundToPx().toFloat()
        val end = y + layouts.sumOf { it.size.height }
        val fades = fadeBottom && end > area.bottom - (BottomEdge + Overhang).roundToPx()
        for ((index, layout) in layouts.withIndex()) {
            if (y >= area.bottom) break
            drawFading(texts[index], layout, y, area, if (fades) area.bottom - BottomEdge.toPx().coerceAtMost(area.height) else null)
            y += layout.size.height
        }
    }
}

private data class FadingTextElement(val measurer: TextMeasurer, val text: CardText) : ModifierNodeElement<FadingTextNode>() {
    override fun create() = FadingTextNode(measurer, text)
    override fun update(node: FadingTextNode) {
        val same = node.measurer == measurer && node.text.text == text.text && node.text.maxLines == text.maxLines &&
            node.text.style.hasSameLayoutAffectingAttributes(text.style)
        node.measurer = measurer
        node.text = text
        if (!same) node.invalidateMeasurement()
        node.invalidateDraw()
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "fadingText"
        value = text
    }
}

private class FadingTextNode(var measurer: TextMeasurer, var text: CardText) : Modifier.Node(), LayoutModifierNode, DrawModifierNode {
    override val shouldAutoInvalidate get() = false

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val layout = measurer.layOut(text, constraints.maxWidth, layoutDirection, requireDensity())
        val width = constraints.constrainWidth(layout.size.width)
        val height = constraints.constrainHeight(layout.size.height)
        val placeable = measurable.measure(Constraints.fixed(width, height))
        return layout(width, height) { placeable.place(0, 0) }
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        if (size.width > 0f && size.height > 0f) {
            drawFading(text, measurer.layOut(text, size.width.toInt(), layoutDirection, requireDensity()), 0f, Rect(Offset.Zero, size), null)
        }
    }
}

/** [density] is the one of the element: the scopes that draw and measure are densities too, but each of them another key. */
private fun TextMeasurer.layOut(text: CardText, width: Int, direction: LayoutDirection, density: Density): TextLayoutResult {
    fun within(constraints: Constraints) = measure(
        text = text.text,
        style = text.style,
        overflow = TextOverflow.Clip,
        softWrap = text.maxLines > 1,
        maxLines = text.maxLines,
        constraints = constraints,
        layoutDirection = direction,
        density = density,
    )
    // At any width where nothing wraps the text is the same one, which then needs to be laid out only once.
    val free = within(Constraints())
    return if (text.maxLines == 1 || free.size.width <= width) free else within(Constraints(maxWidth = width))
}

/**
 * Draws [text] at the height [top] of [area], faded at its right edge and, below [fadeTop], at the bottom.
 * The parts in the fades have a colour that fades, which looks the same as fading a picture of the text.
 */
private fun DrawScope.drawFading(text: CardText, layout: TextLayoutResult, top: Float, area: Rect, fadeTop: Float?) {
    val rightToLeft = layoutDirection == LayoutDirection.Rtl
    val left = if (rightToLeft) (area.right - layout.size.width).coerceAtLeast(area.left) else area.left
    val bottom = (top + layout.size.height).coerceAtMost(area.bottom)
    val fadeLeft = area.right - RightEdge.toPx().coerceAtMost(area.width)
    // Whole pixels, so that the parts meet without a seam. Above and left of a fade its colour is the full one.
    val low = if (fadeTop == null) bottom else floor(fadeTop).coerceIn(top, bottom)
    // A text that starts at the right is always in the fade.
    fun reaches(from: Float, to: Float) = rightToLeft || (0 until layout.lineCount).any { line ->
        left + layout.getLineRight(line) > fadeLeft - Overhang.toPx() &&
            top + layout.getLineTop(line) < to && top + layout.getLineBottom(line) > from
    }
    val right = if (reaches(top, bottom)) floor(fadeLeft) else area.right
    val place = Offset(left, top)
    val whole = right == area.right && low == bottom
    if (whole && !layout.hasVisualOverflow && top + layout.size.height <= area.bottom && text.style.shadow == null) {
        return drawText(layout, text.color, place)
    }
    if (low > top && right > area.left) clipRect(area.left, top, right, low) { drawText(layout, text.color, place) }
    if (whole) return

    // Brushes lie in the coordinates of the text.
    val rightFade = { color: Color -> rightFade(color, fadeLeft - left, area.right - left) }
    val bottomFade = { color: Color -> bottomFade(color, fadeTop!! - top, area.bottom - top) }
    fun part(x0: Float, y0: Float, x1: Float, y1: Float, atRight: Boolean, atBottom: Boolean) = clipRect(x0, y0, x1, y1) {
        if (text.fadesItself) {
            val brush = when {
                !atBottom -> rightFade(text.color)
                !atRight -> bottomFade(text.color)
                else -> Brush.composite(rightFade(text.color), bottomFade(Color.Black), BlendMode.DstIn)
            }
            drawText(layout, brush, place)
        } else {
            val bounds = Rect(x0, y0, x1, y1)
            drawIntoCanvas { it.saveLayer(bounds, Paint()) }
            drawText(layout, text.color, place)
            if (atRight) drawRect(rightFade(Color.Black, fadeLeft, area.right), bounds.topLeft, bounds.size, blendMode = BlendMode.DstIn)
            if (atBottom) drawRect(bottomFade(Color.Black, fadeTop!!, area.bottom), bounds.topLeft, bounds.size, blendMode = BlendMode.DstIn)
            drawIntoCanvas { it.restore() }
        }
    }
    if (right < area.right && low > top && reaches(top, low)) part(right, top, area.right, low, atRight = true, atBottom = false)
    if (low < bottom && right > area.left) part(area.left, low, right, bottom, atRight = false, atBottom = true)
    if (right < area.right && low < bottom && reaches(low, bottom)) part(right, low, area.right, bottom, atRight = true, atBottom = true)
}

private fun bottomFade(color: Color, start: Float, end: Float) = Brush.verticalGradient(
    0f to color,
    1f to color.copy(alpha = 0f),
    startY = start,
    endY = end,
)

private fun rightFade(color: Color, start: Float, end: Float) = Brush.horizontalGradient(
    0.00f to color,
    0.55f to color.copy(alpha = color.alpha * 0.95f),
    0.78f to color.copy(alpha = color.alpha * 0.65f),
    0.92f to color.copy(alpha = color.alpha * 0.22f),
    1.00f to color.copy(alpha = 0f),
    startX = start,
    endX = end,
)

private val TitleFade = 14.dp
private val BottomEdge = 8.dp
private val RightEdge = 22.dp

/** How far a shadow or a slanted letter may reach out of its text. */
private val Overhang = 4.dp
