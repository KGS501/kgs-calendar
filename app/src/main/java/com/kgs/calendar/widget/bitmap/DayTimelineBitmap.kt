package com.kgs.calendar.widget.bitmap

import com.kgs.calendar.time.*
import kotlinx.datetime.*
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.kgs.calendar.widget.WIDGET_DAY_HEADER_HEIGHT_DP
import com.kgs.calendar.widget.WIDGET_DAY_BITMAP_BOTTOM_MARGIN_DP
import com.kgs.calendar.widget.WIDGET_DAY_BITMAP_RIGHT_INSET_DP
import com.kgs.calendar.widget.WIDGET_DAY_ROOT_PADDING_DP
import com.kgs.calendar.widget.WIDGET_DAY_TIMELINE_TOP_MARGIN_DP
import com.kgs.calendar.widget.model.WidgetDayItem
import com.kgs.calendar.widget.model.WidgetDayTimedLayout
import com.kgs.calendar.widget.model.bitmapDayHours
import com.kgs.calendar.widget.model.layoutWidgetDayTimedItems
import com.kgs.calendar.widget.model.WidgetDayTimeline
import com.kgs.calendar.widget.model.WidgetSize
import com.kgs.calendar.widget.theme.WIDGET_CANCELLED_GREY
import com.kgs.calendar.widget.theme.WIDGET_CANCELLED_IMAGE_ALPHA
import com.kgs.calendar.widget.theme.WIDGET_CANCELLED_TEXT_ALPHA
import com.kgs.calendar.widget.theme.WidgetEventLook
import com.kgs.calendar.widget.theme.WidgetPalette
import com.kgs.calendar.widget.theme.blendWith
import com.kgs.calendar.widget.theme.greyedOut
import com.kgs.calendar.widget.theme.isDarkColor
import com.kgs.calendar.widget.theme.withAlpha
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import com.kgs.calendar.time.ZoneId
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The day for launchers before Android 12. Launchers report a size that is some percent off, so the
 * layout scales this bitmap by its width only and cuts off what does not fit at the bottom.
 */
internal fun dayTimelineBitmap(
    context: Context,
    zoneId: ZoneId,
    size: WidgetSize,
    palette: WidgetPalette,
    timeline: WidgetDayTimeline,
    firstVisibleHour: Int,
): Bitmap {
    val density = context.resources.displayMetrics.density
    val widthDp = size.widthDp.coerceAtLeast(120)
    val heightDp = (
        size.heightDp -
            WIDGET_DAY_ROOT_PADDING_DP -
            WIDGET_DAY_HEADER_HEIGHT_DP -
            WIDGET_DAY_TIMELINE_TOP_MARGIN_DP -
            WIDGET_DAY_BITMAP_BOTTOM_MARGIN_DP
        ).coerceAtLeast(1)
    val allDayRows = when {
        timeline.allDayItems.isEmpty() -> 0
        heightDp < 170 -> 1
        else -> 2
    }
    val allDayRowHeight = if (heightDp < 170) 17f else 20f
    val allDayHeight = if (allDayRows > 0) allDayRows * allDayRowHeight + 3f else 0f
    val timelineTop = allDayHeight + if (allDayHeight > 0f) 5f else 0f
    val hours = bitmapDayHours(heightDp - timelineTop, firstVisibleHour)
    val hourCount = hours.count
    val rowHeight = hours.rowHeightDp
    val bitmap = Bitmap.createBitmap(
        (widthDp * density).roundToInt().coerceAtLeast(1),
        ((timelineTop + hourCount * rowHeight) * density).roundToInt().coerceAtLeast(1),
        Bitmap.Config.ARGB_8888,
    )
    val canvas = Canvas(bitmap)
    canvas.scale(density, density)

    val dark = palette.rootBackgroundColor.isDarkColor()
    val slotColor = if (dark) 0xFF182534.toInt() else 0xFFFAFCFF.toInt()
    val slotLine = if (dark) 0xFF35475B.toInt() else 0xFFD2E0EF.toInt()
    val timeColumnWidth = if (widthDp < 230) 28f else 30f
    val gridLeft = timeColumnWidth
    val gridRight = widthDp - WIDGET_DAY_BITMAP_RIGHT_INSET_DP
    val gridWidth = (gridRight - gridLeft).coerceAtLeast(1f)
    val slotRadius = min(10f, rowHeight / 2.7f).coerceAtLeast(3f)

    val timePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = palette.muted
        textSize = when {
            rowHeight < 10f -> 5.8f
            rowHeight < 14f -> 6.6f
            else -> 7.5f
        }
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
    }
    val slotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = slotColor
        style = Paint.Style.FILL
    }
    val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = slotLine
        strokeWidth = 0.65f
    }

    drawDayAllDayItems(
        canvas = canvas,
        palette = palette,
        items = timeline.allDayItems,
        rows = allDayRows,
        rowHeight = allDayRowHeight,
        timeColumnWidth = timeColumnWidth,
        gridLeft = gridLeft,
        gridWidth = gridWidth,
    )

    val labelEvery = when {
        rowHeight < 9f -> 4
        rowHeight < 13f -> 2
        else -> 1
    }
    repeat(hourCount) { index ->
        val top = timelineTop + index * rowHeight + 1f
        val bottom = timelineTop + (index + 1) * rowHeight - 1f
        canvas.drawRoundRect(
            RectF(gridLeft, top, gridRight, bottom.coerceAtLeast(top + 1f)),
            slotRadius,
            slotRadius,
            slotPaint,
        )
        val hour = hours.first + index
        if (hour % labelEvery == 0) {
            canvas.drawText("%02d:00".format(hour), timeColumnWidth / 2f, top + timePaint.textSize + 1f, timePaint)
        }
        if (index > 0) {
            canvas.drawLine(gridLeft, top - 1f, gridRight, top - 1f, linePaint)
        }
    }

    val timedItems = layoutWidgetDayTimedItems(
        timeline.timedItems, rowHeight, hours.first * 60, (hours.first + hourCount) * 60, timeline.fontScale,
        minimumHeight = if (rowHeight < 13f) 10f else 16f,
    )
    fun bounds(layout: WidgetDayTimedLayout): RectF {
        val top = timelineTop + layout.topDp
        return RectF(
            gridLeft + gridWidth * layout.column.left + 0.5f, top,
            gridLeft + gridWidth * layout.column.right - 0.5f, top + layout.heightDp,
        )
    }
    // The cards have a layer of their own: a card in front cuts the ones behind it away along its
    // edge, as in the app, and the hours show in the gap. Cards of one depth don't cut each other.
    canvas.saveLayer(null, null)
    timedItems.groupBy { it.column.depth }.toSortedMap().forEach { (depth, cards) ->
        if (depth > 0) cards.forEach { card ->
            val rect = bounds(card)
            if (!rect.isEmpty) canvas.cutOutBehind(rect, dayChipRadius(rect), WIDGET_CARD_CUTOUT_GAP_DP)
        }
        cards.forEach { drawDayTimedItem(canvas, palette, it.item, bounds(it), rowHeight) }
    }
    canvas.restore()

    if (timeline.day == LocalDate.now(zoneId)) {
        val now = LocalTime.now(zoneId)
        if (now.hour in hours.first until hours.first + hourCount) {
            val minute = now.hour * 60 + now.minute - hours.first * 60
            val y = timelineTop + minute / 60f * rowHeight
            val nowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (dark) 0x9EFFFFFF.toInt() else 0x851D1511.toInt()
                strokeWidth = 1f
                strokeCap = Paint.Cap.ROUND
            }
            canvas.drawLine(gridLeft, y, gridRight, y, nowPaint)
            canvas.drawCircle(gridLeft, y, 2.4f, nowPaint)
        }
    }
    return bitmap
}

private fun drawDayAllDayItems(
    canvas: Canvas,
    palette: WidgetPalette,
    items: List<WidgetDayItem>,
    rows: Int,
    rowHeight: Float,
    timeColumnWidth: Float,
    gridLeft: Float,
    gridWidth: Float,
) {
    if (rows <= 0 || items.isEmpty()) return
    val shown = items.take(rows)
    val hidden = (items.size - shown.size).coerceAtLeast(0)
    shown.forEachIndexed { index, item ->
        val top = index * rowHeight
        val rightInset = if (hidden > 0 && index == shown.lastIndex) 31f else 0f
        drawDayChip(
            canvas = canvas,
            palette = palette,
            item = item,
            rect = RectF(gridLeft, top, gridLeft + gridWidth - rightInset, top + rowHeight - 2f),
            titleSize = 9.5f,
            showMeta = false,
        )
        if (hidden > 0 && index == shown.lastIndex) {
            val overflowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = palette.muted
                textSize = 9f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            val centerY = top + (rowHeight - 2f) / 2f - (overflowPaint.fontMetrics.ascent + overflowPaint.fontMetrics.descent) / 2f
            canvas.drawText("+$hidden", gridLeft + gridWidth - 15f, centerY, overflowPaint)
        }
    }
}

private fun drawDayTimedItem(
    canvas: Canvas,
    palette: WidgetPalette,
    item: WidgetDayItem,
    rect: RectF,
    rowHeight: Float,
) {
    if (rect.isEmpty) return
    val titleSize = when {
        rowHeight < 10f -> 7.5f
        rowHeight < 15f -> 8.8f
        else -> 10.4f
    }
    drawDayChip(
        canvas = canvas,
        palette = palette,
        item = item,
        rect = rect,
        titleSize = titleSize,
        showMeta = rect.height() >= 23f,
    )
}

private fun dayChipRadius(rect: RectF) = min(9f, rect.height() / 2f).coerceAtLeast(4f)

private fun drawDayChip(
    canvas: Canvas,
    palette: WidgetPalette,
    item: WidgetDayItem,
    rect: RectF,
    titleSize: Float,
    showMeta: Boolean,
) {
    val look = if (item.isTask) WidgetEventLook.Normal else WidgetEventLook.of(item.eventStatus)
    val color = when {
        item.completed || (item.isTask && item.statusGlyph == "×") -> item.color.blendWith(palette.rootBackgroundColor, 0.45f)
        look == WidgetEventLook.Tentative -> 0
        look == WidgetEventLook.Cancelled ->
            item.color.greyedOut(WIDGET_CANCELLED_GREY).withAlpha(WIDGET_CANCELLED_IMAGE_ALPHA / 255f)
        else -> item.color
    }
    val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.FILL
    }
    val radius = dayChipRadius(rect)
    canvas.drawRoundRect(rect, radius, radius, fillPaint)
    if (look == WidgetEventLook.Tentative) {
        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = item.color.withAlpha(0.95f)
            style = Paint.Style.STROKE
            strokeWidth = 1.2f
            pathEffect = DashPathEffect(floatArrayOf(4f, 2.5f), 0f)
        }
        val inset = border.strokeWidth / 2f
        val outline = RectF(rect.left + inset, rect.top + inset, rect.right - inset, rect.bottom - inset)
        canvas.drawRoundRect(outline, radius - inset, radius - inset, border)
    }
    val contentColor = when {
        look == WidgetEventLook.Tentative -> palette.text
        look == WidgetEventLook.Cancelled -> palette.text.withAlpha(WIDGET_CANCELLED_TEXT_ALPHA)
        color.isDarkColor() -> 0xFFFFFFFF.toInt()
        else -> 0xFF1C1A18.toInt()
    }
    val contentAlpha = ((contentColor ushr 24) and 0xFF) / 255f
    val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = contentColor.withAlpha(contentAlpha * if (item.completed) 0.68f else 1f)
        textSize = titleSize
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        isStrikeThruText = look == WidgetEventLook.Cancelled || (item.isTask && item.statusGlyph == "×")
    }
    val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = contentColor.withAlpha(contentAlpha * if (item.completed) 0.55f else 0.84f)
        textSize = (titleSize - 1.5f).coerceAtLeast(6.5f)
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
    }
    val titleBaseline = rect.top + min(4f, (rect.height() - titleSize).coerceAtLeast(0f) / 2f) - titlePaint.ascent()
    val statusSpace = if (item.isTask) titleSize + 8f else 0f
    if (item.isTask) {
        val statusPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = titlePaint.color
            style = Paint.Style.STROKE
            strokeWidth = 1.25f
        }
        val titleCenter = titleBaseline + (titlePaint.ascent() + titlePaint.descent()) / 2f
        val cx = rect.left + 5f + titleSize * 0.6f
        val r = min(titleSize * 0.5f, rect.height() / 2f - 1f)
        canvas.save()
        canvas.clipRect(rect)
        canvas.drawCircle(cx, titleCenter, r, statusPaint)
        if (item.completed) {
            statusPaint.style = Paint.Style.FILL
            canvas.drawCircle(cx, titleCenter, r, statusPaint)
            statusPaint.style = Paint.Style.STROKE
            statusPaint.color = color
            canvas.drawLine(cx - r * 0.6f, titleCenter, cx - r * 0.15f, titleCenter + r * 0.4f, statusPaint)
            canvas.drawLine(cx - r * 0.15f, titleCenter + r * 0.4f, cx + r * 0.65f, titleCenter - r * 0.4f, statusPaint)
        } else if (item.statusGlyph == "◐") {
            statusPaint.style = Paint.Style.FILL
            canvas.drawCircle(cx, titleCenter, r * 0.4f, statusPaint)
        }
        canvas.restore()
    }
    val textStart = rect.left + 7f + statusSpace
    val textEnd = rect.right - 7f
    val textWidth = (textEnd - textStart).coerceAtLeast(0f)
    if (textWidth <= 0f) return
    fun drawLine(text: String, paint: Paint, baseline: Float) {
        if (paint.measureText(text) > textWidth) {
            paint.shader = LinearGradient(
                maxOf(textStart, textEnd - 10f), 0f, textEnd, 0f,
                paint.color, paint.color.withAlpha(0f), Shader.TileMode.CLAMP,
            )
        }
        canvas.drawText(text, textStart, baseline, paint)
    }
    canvas.save()
    canvas.clipRect(textStart, rect.top, textEnd, rect.bottom)
    drawLine(item.title, titlePaint, titleBaseline)
    if (showMeta && !item.location.isNullOrBlank()) {
        val metaBaseline = titleBaseline + titleSize + 1f
        if (metaBaseline < rect.bottom - 3f) {
            drawLine(item.location, metaPaint, metaBaseline)
        }
    }
    canvas.restore()
}
