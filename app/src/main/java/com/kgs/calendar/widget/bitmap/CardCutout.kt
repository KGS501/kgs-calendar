package com.kgs.calendar.widget.bitmap

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.drawable.Icon
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** The gap between a card and the cards it covers, like CardCutoutGap in the app's timeline. */
internal const val WIDGET_CARD_CUTOUT_GAP_DP = 1.5f

/** Matches the corners of widget_native_card and widget_native_card_tentative. */
private const val NATIVE_CARD_CORNER_DP = 11f

/** The launcher decodes one image per covered card, so a card that fills a tablet is drawn smaller. */
private const val MAX_CUTOUT_PIXELS = 1_000_000f

private val erase = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)

/** Takes away what is drawn so far under [card] and along its edge. */
internal fun Canvas.cutOutBehind(card: RectF, radius: Float, gap: Float) {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = erase }
    drawRoundRect(
        RectF(card.left - gap, card.top - gap, card.right + gap, card.bottom + gap), radius + gap, radius + gap, paint,
    )
}

/**
 * The background of a day card without the parts that the cards in front of it cover. It has the
 * shape and the white of widget_native_card, or of its dashed variant: the ImageView tints it.
 * RemoteViews cannot erase what a view behind has drawn, so the covered card brings its own shape.
 *
 * As PNG, which needs a few kilobytes. A larger bitmap would travel as a file descriptor, but on
 * Android 12 the rows of a collection are stored as bytes ([androidx.core.widget.RemoteViewsCompat]).
 *
 * @param front the covering cards in pixels, relative to the top left corner of this one.
 */
internal fun cardCutoutImage(width: Float, height: Float, front: List<RectF>, dashed: Boolean, density: Float): Icon {
    val scale = minOf(1f, sqrt(MAX_CUTOUT_PIXELS / (width * height).coerceAtLeast(1f)))
    val bitmap = Bitmap.createBitmap(
        (width * scale).roundToInt().coerceAtLeast(1), (height * scale).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888,
    )
    val canvas = Canvas(bitmap)
    canvas.scale(bitmap.width / width, bitmap.height / height)
    val card = RectF(0f, 0f, width, height)
    val radius = NATIVE_CARD_CORNER_DP * density
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    if (dashed) {
        val stroke = 1.5f * density
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = stroke
        paint.alpha = 0xF2
        paint.pathEffect = DashPathEffect(floatArrayOf(5f * density, 3f * density), 0f)
        card.inset(stroke / 2, stroke / 2)
    }
    canvas.drawRoundRect(card, radius, radius, paint)
    front.forEach { canvas.cutOutBehind(it, radius, WIDGET_CARD_CUTOUT_GAP_DP * density) }
    val png = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    bitmap.recycle()
    return Icon.createWithData(png, 0, png.size)
}
