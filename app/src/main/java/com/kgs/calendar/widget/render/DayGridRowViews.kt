package com.kgs.calendar.widget.render

import com.kgs.calendar.widget.dpToPx
import com.kgs.calendar.time.*
import kotlinx.datetime.*
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.annotation.RequiresApi
import com.kgs.calendar.R
import com.kgs.calendar.widget.COLLECTION_ACTION_OPEN
import com.kgs.calendar.widget.COLLECTION_ACTION_TOGGLE_TASK
import com.kgs.calendar.widget.EXTRA_COLLECTION_ACTION
import com.kgs.calendar.widget.EXTRA_WIDGET_ACTION
import com.kgs.calendar.widget.EXTRA_WIDGET_DATE
import com.kgs.calendar.widget.EXTRA_WIDGET_EVENT_UID
import com.kgs.calendar.widget.EXTRA_WIDGET_OCCURRENCE_MILLIS
import com.kgs.calendar.widget.EXTRA_WIDGET_KIND
import com.kgs.calendar.widget.EXTRA_WIDGET_TASK_UID
import com.kgs.calendar.widget.KgsWidgetActionReceiver
import com.kgs.calendar.widget.KgsWidgetKind
import com.kgs.calendar.widget.KgsWidgetProvider
import com.kgs.calendar.widget.WIDGET_ACTION_OPEN_EVENT
import com.kgs.calendar.widget.WIDGET_ACTION_OPEN_TASK
import com.kgs.calendar.widget.WIDGET_DAY_ALL_DAY_CARD_HEIGHT_DP
import com.kgs.calendar.widget.WIDGET_DAY_ALL_DAY_LANE_STRIDE_DP
import com.kgs.calendar.widget.WIDGET_DAY_ALL_DAY_TOP_PADDING_DP
import com.kgs.calendar.widget.WIDGET_DAY_GRID_GAP_DP
import com.kgs.calendar.widget.WIDGET_DAY_TIME_COLUMN_WIDTH_DP
import com.kgs.calendar.widget.WIDGET_TASK_MIN_CARD_WIDTH_DP
import com.kgs.calendar.widget.bitmap.cardCutoutImage
import com.kgs.calendar.widget.model.WidgetDayGridRow
import com.kgs.calendar.widget.model.WidgetDayTouchTarget
import com.kgs.calendar.widget.model.WidgetDayItem
import com.kgs.calendar.widget.model.hasDayPriorityMotion
import com.kgs.calendar.widget.model.widgetRequestCode
import com.kgs.calendar.widget.theme.WidgetEventLook
import com.kgs.calendar.widget.theme.WidgetPalette
import com.kgs.calendar.widget.theme.blendWith
import com.kgs.calendar.widget.theme.struckThrough
import com.kgs.calendar.widget.theme.isDarkColor
import kotlinx.datetime.LocalDate
import kotlin.math.roundToInt

@RequiresApi(Build.VERSION_CODES.S)
internal fun WidgetDayGridRow.toRemoteViews(
    context: Context,
    packageName: String,
    palette: WidgetPalette,
    widthDp: Float,
    appWidgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID,
): RemoteViews = RemoteViews(packageName, R.layout.widget_day_hour_row).also { views ->
    views.setViewLayoutHeight(R.id.widget_day_hour_root, rowHeightDp, TypedValue.COMPLEX_UNIT_DIP)
    views.setOnClickFillInIntent(R.id.widget_day_hour_root, openDayFillInIntent())
    views.removeAllViews(R.id.widget_day_slots)
    val first = hour
    // Keep the 18 dp marker inside this collection row, including at the hour boundary.
    val clockHeight = 18f
    val clockTop = if (first != null && nowMinute != null) {
        ((nowMinute - first * 60) * hourRowHeightDp / 60f - clockHeight / 2)
            .coerceIn(0f, (rowHeightDp - clockHeight).coerceAtLeast(0f))
    } else null
    views.setViewVisibility(R.id.widget_day_boundary, if (first == null) View.VISIBLE else View.GONE)
    if (first == null) {
        views.setTextViewText(R.id.widget_day_boundary, daySwitchLabel.orEmpty())
        views.widgetTextColor(R.id.widget_day_boundary, palette, palette.accent)
    } else {
        repeat(hourCount) { offset ->
            val slot = RemoteViews(packageName, R.layout.widget_day_slot)
            // The translucent pill must not show an hour underneath it. Match widget_day_slot.
            val labelTop = offset * hourRowHeightDp + 2f
            val covered = clockTop != null && clockTop < labelTop + 12f && clockTop + clockHeight > labelTop
            slot.setTextViewText(R.id.widget_day_hour_label, if (covered) "" else "%02d:00".format(first + offset))
            slot.widgetTextColor(R.id.widget_day_hour_label, palette, palette.muted)
            slot.widgetBackground(R.id.widget_day_slot_fill, palette, palette.itemBackgroundRes)
            views.addStableView(R.id.widget_day_slots, slot, first + offset)
        }
    }
    // TextClock ticks in the launcher. Only the marker's position needs a provider update.
    views.setViewVisibility(R.id.widget_day_now_overlay, if (clockTop != null) View.VISIBLE else View.GONE)
    if (clockTop != null) {
        views.setViewLayoutMargin(R.id.widget_day_now_overlay, RemoteViews.MARGIN_TOP, clockTop, TypedValue.COMPLEX_UNIT_DIP)
        views.bindCurrentTime(palette, R.id.widget_day_live_clock, R.id.widget_day_live_line)
    }
    bindTouchTargets(views, context, packageName, palette, widthDp, R.id.widget_day_hour_overlay, appWidgetId, true)
}

@RequiresApi(Build.VERSION_CODES.S)
internal fun WidgetDayGridRow.bindAllDay(
    target: RemoteViews,
    context: Context,
    packageName: String,
    palette: WidgetPalette,
    widthDp: Float,
    appWidgetId: Int,
) {
    target.setViewLayoutHeight(R.id.widget_day_all_day_section, rowHeightDp, TypedValue.COMPLEX_UNIT_DIP)
    target.setOnClickPendingIntent(R.id.widget_day_all_day_section, openDayBroadcastPendingIntent(context, appWidgetId))
    bindTouchTargets(target, context, packageName, palette, widthDp, R.id.widget_day_all_day_overlay, appWidgetId, false)
}

/** Where a day card and its visible [body] lie in the row. The gutters around it hold the pulse of a task. */
private class DayCardFrame(
    val layout: Int, val topDp: Float, val heightDp: Float,
    val side: Int, val above: Int, val below: Int, val bodyHeight: Int, val body: RectF,
)

private fun WidgetDayGridRow.dayCardFrame(target: WidgetDayTouchTarget, context: Context): DayCardFrame {
    val item = target.item
    val animated = priorityAnimationsEnabled && item.hasDayPriorityMotion() &&
        android.animation.ValueAnimator.areAnimatorsEnabled()
    // Events have no pulse. Use the full lane instead of reserving a percentage for a halo.
    val layout = nativeCardLayout(item.priority, animated, item.stableKey.hashCode().toLong())
        .let { if (it == R.layout.widget_native_static) R.layout.widget_day_native_static else it }
    val height = target.heightDp.coerceAtMost(rowHeightDp)
    val top = target.topDp.coerceAtMost(rowHeightDp - height)
    val density = context.resources.displayMetrics.density
    val motion = WidgetPriorityMotion.forLayout(layout)
    val heightPx = context.dpToPx(height).roundToInt()
    val (above, below) = motion?.dayGutters(heightPx, density) ?: (0 to 0)
    val side = if (motion != null) 2 else 0 // pixels for the highest-priority shake
    val bodyHeight = (heightPx - above - below).coerceAtLeast(1)
    val inner = target.widthDp * density - 2 * side
    val width = (if (motion != null) inner / WidgetPriorityMotion.WEIGHT_SUM else inner).coerceAtLeast(1f)
    val left = target.leftDp * density + side + (inner - width) / 2
    val bodyTop = top * density + above
    return DayCardFrame(
        layout, top, height, side, above, below, bodyHeight,
        body = RectF(left, bodyTop, left + width, bodyTop + bodyHeight),
    )
}

@RequiresApi(Build.VERSION_CODES.S)
private fun WidgetDayGridRow.bindTouchTargets(
    parent: RemoteViews,
    context: Context,
    packageName: String,
    palette: WidgetPalette,
    widthDp: Float,
    overlayId: Int,
    appWidgetId: Int,
    useFillInIntents: Boolean,
) {
    parent.removeAllViews(overlayId)
    val targets = when (hour) {
        null -> allDayTouchTargets(widthDp)
        else -> timedTouchTargets(widthDp)
    }
    val frames = targets.map { dayCardFrame(it, context) }
    targets.forEachIndexed { index, target ->
        val item = target.item
        val frame = frames[index]
        val layout = frame.layout
        val card = RemoteViews(packageName, layout)
        val height = frame.heightDp
        val top = frame.topDp
        val detail = if (height >= (if (item.isTask) 42f else 40f)) item.location.orEmpty() else ""
        val look = if (item.isTask) WidgetEventLook.Normal else WidgetEventLook.of(item.eventStatus)
        // The app's timeline fades closed tasks to 48 % and strikes cancelled ones through.
        val cancelledTask = item.isTask && item.statusGlyph == "×"
        val shade = if (item.completed || cancelledTask) item.color.blendWith(palette.rootBackgroundColor, 0.48f) else item.color
        // Stable views are reused when the same item is rebound, so reset what a status changes.
        card.setImageViewResource(R.id.widget_native_bg, R.drawable.widget_native_card)
        card.bindNativeCard(
            layout, shade, item.title.struckThrough(cancelledTask), detail, item.isTask, item.completed, item.statusGlyph,
            dayGrid = true, look = look, palette = palette,
        )
        // Cut this card away behind the ones in front of it, so that the hours show in the gap.
        val covering = targets.indices.filter { targets[it].depth > target.depth && RectF.intersects(frames[it].body, frame.body) }
        if (covering.isNotEmpty()) {
            val front = covering.map { RectF(frames[it].body).apply { offset(-frame.body.left, -frame.body.top) } }
            card.setImageViewIcon(
                R.id.widget_native_bg,
                cardCutoutImage(
                    frame.body.width(), frame.body.height(), front,
                    dashed = look == WidgetEventLook.Tentative, density = context.resources.displayMetrics.density,
                ),
            )
        }
        val dip = TypedValue.COMPLEX_UNIT_DIP
        card.setViewLayoutWidth(R.id.widget_native_row, target.widthDp, dip)
        card.setViewLayoutMargin(R.id.widget_native_row, RemoteViews.MARGIN_LEFT, target.leftDp, dip)
        card.setViewLayoutMargin(R.id.widget_native_row, RemoteViews.MARGIN_TOP, top, dip)
        card.setViewLayoutHeight(R.id.widget_native_row, height, dip)
        card.setViewPadding(R.id.widget_native_row, frame.side, frame.above, frame.side, frame.below)
        val body = frame.bodyHeight
        card.setViewLayoutHeight(R.id.widget_native_content, body.toFloat(), TypedValue.COMPLEX_UNIT_PX)
        // Match TimedTaskBlock's 18 dp slot, 15 dp icon and 3 dp label gap. A compact
        // priority pulse can leave less than a line, so center the first line in that body.
        val density = context.resources.displayMetrics.density
        val compactness = ((body / density - 18f) / 18f).coerceIn(0f, 1f)
        val titleSp = 12f * (0.9f + 0.1f * compactness)
        val lineHeight = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, titleSp, context.resources.displayMetrics) * 1.17f
        val labelPadding = minOf(context.dpToPx(1.5f + compactness * 1.5f), (body - lineHeight) / 2f)
            .roundToInt().coerceAtLeast(0)
        val iconTop = (labelPadding + (lineHeight - context.dpToPx(15)) / 2f)
            .coerceIn(0f, (body - context.dpToPx(15)).coerceAtLeast(0).toFloat())
        card.setViewLayoutMargin(R.id.widget_native_status, RemoteViews.MARGIN_TOP, iconTop, TypedValue.COMPLEX_UNIT_PX)
        card.setViewPadding(R.id.widget_native_labels, 0, labelPadding, 0, labelPadding)
        // Launchers reuse views across an app update. Up to 2.1.0-7 a card in front had an outline here.
        card.setInt(R.id.widget_native_content, "setBackgroundResource", 0)
        card.setViewPadding(R.id.widget_native_content, context.dpToPx(5), 0, context.dpToPx(4), 0)
        card.setTextViewTextSize(R.id.widget_day_card_title, TypedValue.COMPLEX_UNIT_SP, titleSp)
        card.setTextViewTextSize(R.id.widget_native_meta, TypedValue.COMPLEX_UNIT_SP, 11f)
        card.setInt(R.id.widget_native_content, "setGravity", android.view.Gravity.TOP)
        val statusLabel = when (look) {
            WidgetEventLook.Tentative -> context.getString(R.string.tentative)
            WidgetEventLook.Cancelled -> context.getString(R.string.cancelled)
            WidgetEventLook.Normal -> null
        }
        card.setContentDescription(
            R.id.widget_native_labels,
            listOfNotNull(item.title, item.meta, item.location, statusLabel).joinToString(", "),
        )
        val inList = useFillInIntents || appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID
        if (inList) {
            card.setOnClickFillInIntent(R.id.widget_native_row, item.openFillInIntent(day))
        } else {
            card.setOnClickPendingIntent(R.id.widget_native_row, item.openBroadcastPendingIntent(context, appWidgetId, day))
        }
        if (item.isTask && !item.taskResourceHref.isNullOrBlank()) {
            val response = if (inList) RemoteViews.RemoteResponse.fromFillInIntent(item.toggleFillInIntent())
                else RemoteViews.RemoteResponse.fromPendingIntent(item.toggleBroadcastPendingIntent(context, appWidgetId))
            card.setOnCheckedChangeResponse(R.id.widget_native_status, response)
        }
        parent.addStableView(overlayId, card, item.stableKey.hashCode())
    }
    if (hour == null && appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID && !useFillInIntents) {
        val showToggle = allDayHasOverflow || allDayExpanded
        if (showToggle) {
            parent.addAllDayToggleTarget(
                packageName = packageName,
                context = context,
                appWidgetId = appWidgetId,
                overlayId = overlayId,
                palette = palette,
                label = if (allDayExpanded) "▴" else "▾",
                leftDp = 0f,
                topDp = 0f,
                widthDp = WIDGET_DAY_TIME_COLUMN_WIDTH_DP,
                heightDp = rowHeightDp,
            )
        }
        if (allDayHasOverflow && !renderExpandedAllDayItems) {
            val gridLeft = WIDGET_DAY_TIME_COLUMN_WIDTH_DP + WIDGET_DAY_GRID_GAP_DP
            val gridWidth = (widthDp - gridLeft - 2f).coerceAtLeast(WIDGET_TASK_MIN_CARD_WIDTH_DP)
            parent.addAllDayToggleTarget(
                packageName = packageName,
                context = context,
                appWidgetId = appWidgetId,
                overlayId = overlayId,
                palette = palette,
                label = "+${allDayItems.size - collapsedVisibleAllDayLimit}",
                leftDp = gridLeft,
                topDp = WIDGET_DAY_ALL_DAY_TOP_PADDING_DP + allDayOverflowLane * WIDGET_DAY_ALL_DAY_LANE_STRIDE_DP,
                widthDp = gridWidth,
                heightDp = WIDGET_DAY_ALL_DAY_CARD_HEIGHT_DP.toFloat(),
            )
        }
    }
}

@RequiresApi(Build.VERSION_CODES.S)
private fun RemoteViews.addAllDayToggleTarget(
    packageName: String,
    context: Context,
    appWidgetId: Int,
    overlayId: Int,
    palette: WidgetPalette,
    label: String,
    leftDp: Float,
    topDp: Float,
    widthDp: Float,
    heightDp: Float,
) {
    val toggle = RemoteViews(packageName, R.layout.widget_day_all_day_toggle_touch)
    toggle.setTextViewText(R.id.widget_day_all_day_toggle_root, label)
    toggle.widgetTextColor(R.id.widget_day_all_day_toggle_root, palette, palette.text)
    if (leftDp > 0) toggle.widgetBackground(R.id.widget_day_all_day_toggle_root, palette, palette.itemBackgroundRes)
    toggle.setViewLayoutWidth(R.id.widget_day_all_day_toggle_root, widthDp, TypedValue.COMPLEX_UNIT_DIP)
    toggle.setViewLayoutHeight(R.id.widget_day_all_day_toggle_root, heightDp, TypedValue.COMPLEX_UNIT_DIP)
    toggle.setViewLayoutMargin(R.id.widget_day_all_day_toggle_root, RemoteViews.MARGIN_LEFT, leftDp, TypedValue.COMPLEX_UNIT_DIP)
    toggle.setViewLayoutMargin(R.id.widget_day_all_day_toggle_root, RemoteViews.MARGIN_TOP, topDp, TypedValue.COMPLEX_UNIT_DIP)
    toggle.setOnClickPendingIntent(R.id.widget_day_all_day_toggle_root, allDayTogglePendingIntent(context, appWidgetId))
    addStableView(overlayId, toggle, if (leftDp > 0) -2 else -3)
}

private fun WidgetDayItem.openFillInIntent(date: LocalDate): Intent {
    val intent = Intent()
    intent.putExtra(EXTRA_COLLECTION_ACTION, COLLECTION_ACTION_OPEN)
    intent.putExtra(EXTRA_WIDGET_KIND, if (isTask) KgsWidgetKind.Tasks.name else KgsWidgetKind.Day.name)
    intent.putExtra(EXTRA_WIDGET_DATE, date.toString())
    if (isTask && !taskResourceHref.isNullOrBlank()) {
        intent.putExtra(EXTRA_WIDGET_ACTION, WIDGET_ACTION_OPEN_TASK)
        intent.putExtra(EXTRA_WIDGET_TASK_UID, taskResourceHref)
        taskOccurrenceMillis?.let { intent.putExtra(EXTRA_WIDGET_OCCURRENCE_MILLIS, it) }
    } else if (!eventResourceHref.isNullOrBlank()) {
        intent.putExtra(EXTRA_WIDGET_ACTION, WIDGET_ACTION_OPEN_EVENT)
        intent.putExtra(EXTRA_WIDGET_EVENT_UID, eventResourceHref)
        eventOccurrenceMillis?.let { intent.putExtra(EXTRA_WIDGET_OCCURRENCE_MILLIS, it) }
    }
    intent.data = Uri.parse("kgs-calendar://widget-day-grid-open/$stableKey")
    return intent
}

private fun WidgetDayItem.toggleFillInIntent(): Intent {
    val intent = Intent()
    intent.putExtra(EXTRA_COLLECTION_ACTION, COLLECTION_ACTION_TOGGLE_TASK)
    intent.putExtra(KgsWidgetProvider.EXTRA_TASK_RESOURCE_HREF, taskResourceHref)
    taskOccurrenceMillis?.let { intent.putExtra(KgsWidgetProvider.EXTRA_TASK_OCCURRENCE_MILLIS, it) }
    intent.data = Uri.parse("kgs-calendar://widget-day-grid-toggle/$stableKey")
    return intent
}

private fun WidgetDayItem.openBroadcastPendingIntent(context: Context, appWidgetId: Int, date: LocalDate): PendingIntent =
    PendingIntent.getBroadcast(
        context,
        widgetRequestCode("day-grid-open:$appWidgetId:$stableKey"),
        openFillInIntent(date).apply {
            action = KgsWidgetProvider.ACTION_COLLECTION_CLICK
            setClass(context, KgsWidgetActionReceiver::class.java)
            data = Uri.parse("kgs-calendar://widget-day-grid-open/$appWidgetId/$stableKey")
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

private fun WidgetDayItem.toggleBroadcastPendingIntent(context: Context, appWidgetId: Int): PendingIntent =
    PendingIntent.getBroadcast(
        context,
        widgetRequestCode("day-grid-toggle:$appWidgetId:$stableKey"),
        toggleFillInIntent().apply {
            action = KgsWidgetProvider.ACTION_COLLECTION_CLICK
            putExtra(com.kgs.calendar.widget.EXTRA_WIDGET_SOURCE, KgsWidgetKind.Day.name)
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            setClass(context, KgsWidgetActionReceiver::class.java)
            data = Uri.parse("kgs-calendar://widget-day-grid-toggle/$appWidgetId/$stableKey")
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
    )

private fun WidgetDayGridRow.openDayFillInIntent(): Intent =
    Intent().apply {
        putExtra(EXTRA_COLLECTION_ACTION, COLLECTION_ACTION_OPEN)
        data = Uri.parse("kgs-calendar://widget-day-grid-day/${day.toEpochDay()}/${hour ?: "all-day"}")
    }

private fun WidgetDayGridRow.openDayBroadcastPendingIntent(context: Context, appWidgetId: Int): PendingIntent =
    PendingIntent.getBroadcast(
        context,
        widgetRequestCode("day-grid-day:$appWidgetId:${day.toEpochDay()}:${hour ?: "all-day"}"),
        openDayFillInIntent().apply {
            action = KgsWidgetProvider.ACTION_COLLECTION_CLICK
            setClass(context, KgsWidgetActionReceiver::class.java)
            data = Uri.parse("kgs-calendar://widget-day-grid-day/$appWidgetId/${day.toEpochDay()}/${hour ?: "all-day"}")
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

internal fun allDayTogglePendingIntent(context: Context, appWidgetId: Int): PendingIntent =
    PendingIntent.getBroadcast(
        context,
        widgetRequestCode("day-all-day-toggle:$appWidgetId"),
        Intent(context, KgsWidgetActionReceiver::class.java).apply {
            putExtra(EXTRA_WIDGET_KIND, KgsWidgetKind.Day.name)
            action = KgsWidgetProvider.ACTION_DAY_TOGGLE_ALL_DAY
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            data = Uri.parse("kgs-calendar://widget-day/all-day-toggle/$appWidgetId")
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
