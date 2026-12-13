package com.kgs.calendar.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.dp

private val GoldRibbon = Color(0xFFFFD883)
private val HollyRed = Color(0xFFC5414B)
private val Snow = Color(0xFFFFF8E8)

@Composable
internal fun ChristmasPresents(modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        // Anchor the drawing to the bottom right so longer translations can grow above it.
        val unit = minOf(1.dp.toPx(), w / 280f, h / 132f)
        repeat(23) { i ->
            val x = ((i * 47 + 13) % 101) / 101f
            val y = ((i * 31 + 9) % 97) / 97f
            if (x > 0.7f || y < 0.14f || y > 0.86f) {
                drawCircle(Snow.copy(alpha = 0.6f), (0.75f + i % 3 * 0.35f) * unit, Offset(w * x, h * y))
            }
        }
        drawPath(Path().apply {
            moveTo(0f, h - 9 * unit)
            cubicTo(w * 0.4f, h + 18 * unit, w * 0.73f, h - 32 * unit, w, h - 12 * unit)
            lineTo(w, h)
            lineTo(0f, h)
            close()
        }, Snow.copy(alpha = 0.18f))
        withTransform({
            translate(w - 118 * unit, h - 132 * unit)
            scale(unit, unit, Offset.Zero)
        }) {
            fun sparkle(x: Float, y: Float, r: Float) {
                drawPath(Path().apply {
                    moveTo(x, y - r)
                    quadraticTo(x + r * 0.14f, y - r * 0.12f, x + r * 0.8f, y)
                    quadraticTo(x + r * 0.14f, y + r * 0.12f, x, y + r)
                    quadraticTo(x - r * 0.14f, y + r * 0.12f, x - r * 0.8f, y)
                    quadraticTo(x - r * 0.14f, y - r * 0.12f, x, y - r)
                }, GoldRibbon)
            }
            sparkle(28f, 42f, 7f)
            sparkle(54f, 20f, 4f)
            sparkle(98f, 30f, 8f)
            sparkle(104f, 60f, 3.5f)
            sparkle(12f, 63f, 3.5f)
            drawOval(Color(0x420D3128), Offset(5f, 106f), Size(105f, 13f))
            gift(45f, 53f, 47f, 55f, HollyRed, GoldRibbon)
            gift(12f, 80f, 42f, 34f, GoldRibbon, HollyRed)
            gift(66f, 87f, 39f, 29f, Snow, Color(0xFF53A68B))
        }
    }
}

@Composable
internal fun GiftIcon(modifier: Modifier) {
    Canvas(modifier) {
        val unit = size.minDimension / 32f
        withTransform({ scale(unit, unit, Offset.Zero) }) {
            gift(3f, 11f, 26f, 19f, Snow, GoldRibbon)
        }
    }
}

private fun DrawScope.gift(x: Float, y: Float, width: Float, height: Float, wrap: Color, ribbon: Color) {
    val cx = x + width / 2
    val band = width * 0.17f
    val lid = width * 0.21f
    val radius = CornerRadius(width * 0.06f)
    drawRoundRect(wrap, Offset(x + 2, y + 3), Size(width - 4, height - 3), radius)
    drawRect(ribbon, Offset(cx - band / 2, y), Size(band, height))
    drawRect(Color(0x2F401C25), Offset(x + 2, y + lid), Size(width - 4, 2.5f))
    drawRoundRect(wrap, Offset(x, y), Size(width, lid), radius)
    drawRect(Color.White.copy(alpha = 0.18f), Offset(x + 2, y), Size(width - 4, 1.6f))
    drawRect(ribbon, Offset(cx - band / 2, y), Size(band, lid))
    for (side in listOf(-1f, 1f)) {
        val d = width * side
        val bow = Path().apply {
            moveTo(cx, y)
            cubicTo(cx + 0.1f * d, y - width * 0.45f, cx + d * 0.53f, y - width * 0.14f, cx, y)
        }
        drawPath(bow, ribbon, style = Stroke(width = width * 0.078f))
    }
    drawCircle(ribbon, width * 0.077f, Offset(cx, y))
}
