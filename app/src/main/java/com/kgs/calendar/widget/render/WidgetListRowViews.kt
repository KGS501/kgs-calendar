package com.kgs.calendar.widget.render

import com.kgs.calendar.time.*
import kotlinx.datetime.*
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import com.kgs.calendar.R
import com.kgs.calendar.widget.COLLECTION_ACTION_OPEN
import com.kgs.calendar.widget.COLLECTION_ACTION_TOGGLE_SUBTASKS
import com.kgs.calendar.widget.COLLECTION_ACTION_TOGGLE_TASK
import com.kgs.calendar.widget.EXTRA_COLLECTION_ACTION
import com.kgs.calendar.widget.EXTRA_WIDGET_ACTION
import com.kgs.calendar.widget.EXTRA_WIDGET_DATE
import com.kgs.calendar.widget.EXTRA_WIDGET_EVENT_UID
import com.kgs.calendar.widget.EXTRA_WIDGET_OCCURRENCE_MILLIS
import com.kgs.calendar.widget.EXTRA_WIDGET_KIND
import com.kgs.calendar.widget.EXTRA_WIDGET_TASK_UID
import com.kgs.calendar.widget.KgsWidgetKind
import com.kgs.calendar.widget.KgsWidgetProvider
import com.kgs.calendar.widget.WIDGET_ACTION_OPEN_EVENT
import com.kgs.calendar.widget.WIDGET_ACTION_OPEN_TASK
import com.kgs.calendar.widget.dpToPx
import com.kgs.calendar.widget.model.WidgetListRow
import com.kgs.calendar.widget.model.WidgetListRowType
import com.kgs.calendar.widget.model.usesAgendaCollectionStyle
import com.kgs.calendar.widget.theme.WIDGET_CANCELLED_GREY
import com.kgs.calendar.widget.theme.WIDGET_CANCELLED_IMAGE_ALPHA
import com.kgs.calendar.widget.theme.WIDGET_CANCELLED_TEXT_ALPHA
import com.kgs.calendar.widget.theme.WidgetEventLook
import com.kgs.calendar.widget.theme.WidgetPalette
import com.kgs.calendar.widget.theme.blendWith
import com.kgs.calendar.widget.theme.greyedOut
import com.kgs.calendar.widget.theme.isDarkColor
import com.kgs.calendar.widget.theme.struckThrough
import com.kgs.calendar.widget.theme.withAlpha
import com.kgs.calendar.time.DateTimeFormatter
import com.kgs.calendar.ui.time.dayMonthFormatter
import java.util.Locale

internal fun WidgetListRow.toRemoteViews(
    context: Context,
    packageName: String,
    palette: WidgetPalette,
    sourceKind: KgsWidgetKind,
    appWidgetId: Int,
    widthDp: Int = 320,
): RemoteViews {
    if (type == WidgetListRowType.Empty) {
        val views = RemoteViews(packageName, R.layout.widget_tasks_empty_row)
        views.setTextViewText(R.id.widget_tasks_empty_text, title)
        views.widgetTextColor(R.id.widget_tasks_empty_text, palette, palette.muted)
        return views
    }
    if (type == WidgetListRowType.Section) {
        val views = RemoteViews(packageName, R.layout.widget_section_title)
        views.setTextViewText(R.id.widget_section_title_text, title)
        views.widgetTextColor(R.id.widget_section_title_text, palette, if (title.startsWith("\u25CF")) palette.accent else palette.muted)
        if (sourceKind.usesAgendaCollectionStyle()) {
            views.setViewPadding(R.id.widget_section_title_text, context.dpToPx(if (widthDp < 160) 2 else 53), context.dpToPx(8), 0, context.dpToPx(4))
            views.setTextViewTextSize(R.id.widget_section_title_text, TypedValue.COMPLEX_UNIT_SP, if (sourceKind == KgsWidgetKind.Day) 12f else 13f)
        }
        return views
    }
    if (type == WidgetListRowType.Now) {
        val views = RemoteViews(packageName, R.layout.widget_day_now_row)
        views.setTextViewText(R.id.widget_day_now_time, title)
        views.bindCurrentTime(palette, R.id.widget_day_now_time, R.id.widget_day_now_line)
        return views
    }
    val locale = context.resources.configuration.locales[0]
    val agenda = sourceKind.usesAgendaCollectionStyle()
    val statusId = R.id.widget_task_status
    // Like the app, a cancelled task is inactive: faded, struck through and without priority pulse.
    val cancelledTask = taskResourceHref != null && statusGlyph == "×"
    val inactive = completed || cancelledTask
    val animated = priorityMotionEnabled && !inactive && android.animation.ValueAnimator.areAnimatorsEnabled()
    val layout = nativeCardLayout(priority, animated, stableId)
    val views = RemoteViews(packageName, layout)
    // At the minimum launcher width the date and status can otherwise consume the entire row.
    val narrow = widthDp < 160
    // Every card reserves the same horizontal fraction in XML, including static cards.
    val inset = 2
    val padding = context.dpToPx(if (narrow) 2 else 9)
    // All list hosts use the same label block. A recycled Agenda row can switch between
    // events and tasks, so apply the background and status visibility on every bind.
    views.setImageViewResource(R.id.widget_native_bg,
        if (taskResourceHref != null) R.drawable.widget_task_card else R.drawable.widget_native_card)
    val vertical = context.dpToPx(7)
    views.setViewPadding(R.id.widget_native_labels, 0, vertical, 0, vertical)
    views.setViewPadding(R.id.widget_native_meta, 0, context.dpToPx(1), 0, 0)
    views.setTextViewTextSize(R.id.widget_native_title, TypedValue.COMPLEX_UNIT_SP, 13f)
    views.setTextViewTextSize(R.id.widget_native_meta, TypedValue.COMPLEX_UNIT_SP, 11f)
    views.setViewPadding(R.id.widget_native_content, padding, 0, padding, 0)
    if (agenda) {
        views.setViewVisibility(R.id.widget_native_date, View.VISIBLE)
        views.setInt(R.id.widget_native_date, "setWidth", context.dpToPx(if (narrow) 22 else 46))
        views.setTextViewTextSize(R.id.widget_native_date, TypedValue.COMPLEX_UNIT_SP, if (narrow) 9f else 12f)
        val format = DateTimeFormatter.ofPattern(if (spanEndDate == null) "EEE\nd" else "MMM\nd", locale)
        val dates = listOfNotNull(date, spanEndDate).joinToString("\n–\n") { it.format(format) }
        views.setTextViewText(R.id.widget_native_date, if (showAgendaDate) dates else "")
        views.widgetTextColor(R.id.widget_native_date, palette, if (inactive) palette.muted else palette.text)
    }
    val detail = listOfNotNull(
        meta.takeIf { it.isNotBlank() }, location?.takeIf { it.isNotBlank() },
        context.getString(R.string.tentative).takeIf { eventStatus.equals("TENTATIVE", true) },
    ).distinct().joinToString(" · ")
    // The launcher clips each item. Overlap only the transparent margins in the list,
    // keeping full space for the first and last glow and a compact gap between cards.
    val (above, below) = WidgetPriorityMotion.Highest.listGutters(context)
    views.setViewPadding(
        R.id.widget_native_row,
        context.dpToPx(inset + depth.coerceIn(0, 5) * (if (narrow) 4 else 18)),
        above, context.dpToPx(inset), below,
    )
    val shade = if (inactive) color.blendWith(palette.rootBackgroundColor, 0.48f) else color
    val cardTitle = (if (taskResourceHref?.let(com.kgs.calendar.ui.ChristmasSupport::yearOf) != null) "❄  $title" else title)
        .struckThrough(cancelledTask)
    views.bindNativeCard(
        layout, shade, cardTitle, detail, taskResourceHref != null, completed, statusGlyph,
        look = WidgetEventLook.of(eventStatus), palette = palette,
    )
    views.setContentDescription(R.id.widget_native_labels, accessibilityLabel(context, locale))
    views.setOnClickFillInIntent(R.id.widget_native_card, openFillInIntent())
    if (taskResourceHref != null) {
        if (Build.VERSION.SDK_INT >= 31) {
            views.setOnCheckedChangeResponse(statusId, RemoteViews.RemoteResponse.fromFillInIntent(toggleFillInIntent()))
        } else {
            views.setOnClickFillInIntent(statusId, toggleFillInIntent())
        }
    }
    views.setViewVisibility(R.id.widget_native_children, if (childCount > 0) View.VISIBLE else View.GONE)
    if (childCount > 0) {
        views.setTextViewText(R.id.widget_native_children, if (subtasksExpanded) "▾ $childCount" else "▸ $childCount")
        views.setOnClickFillInIntent(R.id.widget_native_children, toggleSubtasksFillInIntent(appWidgetId))
    }
    return views
}

// Two cadences per intensity keep adjacent cards from pulsing in lockstep. Picking by
// occurrence identity rather than list position keeps the motion stable through sorting.
internal fun nativeCardLayout(priority: Int?, animated: Boolean, identity: Long = 0): Int {
    if (!animated || priority == null || priority !in 1..8) return R.layout.widget_native_static
    val alternate = (identity xor (identity ushr 32)) and 1L != 0L
    return when (priority) {
        1 -> if (alternate) R.layout.widget_native_p1_alt else R.layout.widget_native_p1
        in 2..4 -> if (alternate) R.layout.widget_native_p2_alt else R.layout.widget_native_p2
        else -> if (alternate) R.layout.widget_native_p3_alt else R.layout.widget_native_p3
    }
}

internal fun RemoteViews.bindNativeCard(
    layout: Int, shade: Int, title: CharSequence, detail: String, task: Boolean, completed: Boolean, glyph: String,
    dayGrid: Boolean = false,
    look: WidgetEventLook = WidgetEventLook.Normal,
    palette: WidgetPalette? = null,
) {
    // Tasks have no event STATUS. Without a palette there is no surface colour to read against.
    val effectiveLook = if (task || palette == null) WidgetEventLook.Normal else look
    val fill = if (effectiveLook == WidgetEventLook.Cancelled) shade.greyedOut(WIDGET_CANCELLED_GREY) else shade
    // A tentative card has no fill; the caller has already set the plain card for other rows.
    if (effectiveLook == WidgetEventLook.Tentative) {
        setImageViewResource(R.id.widget_native_bg, R.drawable.widget_native_card_tentative)
    }
    setInt(R.id.widget_native_bg, "setColorFilter", fill)
    // Recycled list rows keep the last alpha, so set it on every bind.
    setInt(R.id.widget_native_bg, "setImageAlpha",
        if (effectiveLook == WidgetEventLook.Cancelled) WIDGET_CANCELLED_IMAGE_ALPHA else 255)
    if (WidgetPriorityMotion.forLayout(layout) != null) {
        setInt(R.id.widget_native_glow, "setColorFilter", fill)
    }
    val titleId = if (dayGrid) R.id.widget_day_card_title else R.id.widget_native_title
    if (dayGrid) {
        setViewVisibility(R.id.widget_native_title, View.GONE)
        setViewVisibility(R.id.widget_day_card_title, View.VISIBLE)
    }
    setTextViewText(titleId, title.struckThrough(effectiveLook == WidgetEventLook.Cancelled))
    setTextViewText(R.id.widget_native_meta, detail)
    setViewVisibility(R.id.widget_native_meta, if (detail.isBlank()) View.GONE else View.VISIBLE)
    val metaAlpha = if (dayGrid) 0.82f else 0.74f
    // Tentative and cancelled cards are (partly) see-through, so their text follows the widget
    // surface like the app's, instead of the calendar colour.
    val ink = if (palette != null && effectiveLook != WidgetEventLook.Normal) {
        val textAlpha = if (effectiveLook == WidgetEventLook.Cancelled) WIDGET_CANCELLED_TEXT_ALPHA else 1f
        widgetDerivedColor(titleId, "setTextColor", palette) { it.text.withAlpha(textAlpha) }
        widgetDerivedColor(R.id.widget_native_meta, "setTextColor", palette) { it.text.withAlpha(textAlpha * metaAlpha) }
        widgetDerivedColor(R.id.widget_native_children, "setTextColor", palette) { it.text.withAlpha(textAlpha) }
        palette.text.withAlpha(textAlpha)
    } else {
        val onCard = if (shade.isDarkColor()) android.graphics.Color.WHITE else 0xFF1C1A18.toInt()
        setTextColor(titleId, onCard)
        setTextColor(R.id.widget_native_meta, onCard.withAlpha(metaAlpha))
        setTextColor(R.id.widget_native_children, onCard)
        onCard
    }
    val statusId = if (dayGrid) R.id.widget_native_status else R.id.widget_task_status
    setViewVisibility(if (dayGrid) R.id.widget_task_status else R.id.widget_native_status, View.GONE)
    setViewVisibility(statusId, if (task) View.VISIBLE else View.GONE)
    if (task) {
        setContentDescription(statusId, title.toString())
        if (Build.VERSION.SDK_INT >= 31) {
            val button = if (dayGrid) when (glyph) {
                "◐" -> R.drawable.widget_native_checkbox_progress
                "×" -> R.drawable.widget_native_checkbox_cancelled
                else -> R.drawable.widget_native_checkbox
            } else when (glyph) {
                "◐" -> R.drawable.widget_task_checkbox_progress
                "×" -> R.drawable.widget_task_checkbox_cancelled
                else -> R.drawable.widget_task_checkbox
            }
            setInt(statusId, "setButtonDrawable", button)
            setCompoundButtonChecked(statusId, completed)
            setColorStateList(statusId, "setButtonTintList", android.content.res.ColorStateList.valueOf(ink))
        } else {
            setImageViewResource(statusId, when {
                completed -> R.drawable.widget_task_done
                glyph == "◐" -> R.drawable.widget_task_progress
                glyph == "×" -> R.drawable.widget_task_cancelled
                else -> R.drawable.widget_task_open
            })
            setInt(statusId, "setColorFilter", ink)
        }
    }
}

/** The whole card in words: following cards of a day hide their date, so it is always named here. */
private fun WidgetListRow.accessibilityLabel(context: Context, locale: Locale): String {
    val dates = listOfNotNull(date, spanEndDate).map { it.format(dayMonthFormatter(locale, weekday = "EEE")) }
    return listOfNotNull(
        title.takeIf { it.isNotBlank() } ?: context.getString(R.string.no_title),
        dates.joinToString(" - "),
        meta.takeIf { it.isNotBlank() },
        location?.takeIf { it.isNotBlank() },
        eventStatus?.takeIf { it.equals("TENTATIVE", ignoreCase = true) }?.let { context.getString(R.string.tentative) },
        eventStatus?.takeIf { it.equals("CANCELLED", ignoreCase = true) }?.let { context.getString(R.string.cancelled) },
    ).joinToString(", ")
}

private fun WidgetListRow.openFillInIntent(openTask: Boolean = taskResourceHref != null): Intent {
    val intent = Intent()
    intent.putExtra(EXTRA_COLLECTION_ACTION, COLLECTION_ACTION_OPEN)
    intent.putExtra(EXTRA_WIDGET_KIND, if (openTask) KgsWidgetKind.Tasks.name else launchKind.name)
    intent.putExtra(EXTRA_WIDGET_DATE, date.toString())
    if (openTask && !taskResourceHref.isNullOrBlank()) {
        intent.putExtra(EXTRA_WIDGET_ACTION, WIDGET_ACTION_OPEN_TASK)
        intent.putExtra(EXTRA_WIDGET_TASK_UID, taskResourceHref)
        taskOccurrenceMillis?.let { intent.putExtra(EXTRA_WIDGET_OCCURRENCE_MILLIS, it) }
    } else if (!eventResourceHref.isNullOrBlank()) {
        intent.putExtra(EXTRA_WIDGET_ACTION, WIDGET_ACTION_OPEN_EVENT)
        intent.putExtra(EXTRA_WIDGET_EVENT_UID, eventResourceHref)
        eventOccurrenceMillis?.let { intent.putExtra(EXTRA_WIDGET_OCCURRENCE_MILLIS, it) }
    }
    intent.data = Uri.parse("kgs-calendar://widget-row-open/$stableId")
    return intent
}

private fun WidgetListRow.toggleFillInIntent(): Intent {
    val intent = Intent()
    intent.putExtra(EXTRA_COLLECTION_ACTION, COLLECTION_ACTION_TOGGLE_TASK)
    intent.putExtra(KgsWidgetProvider.EXTRA_TASK_RESOURCE_HREF, taskResourceHref)
    taskOccurrenceMillis?.let { intent.putExtra(KgsWidgetProvider.EXTRA_TASK_OCCURRENCE_MILLIS, it) }
    intent.data = Uri.parse("kgs-calendar://widget-row-toggle/$stableId")
    return intent
}

private fun WidgetListRow.toggleSubtasksFillInIntent(appWidgetId: Int): Intent {
    val intent = Intent()
    intent.putExtra(EXTRA_COLLECTION_ACTION, COLLECTION_ACTION_TOGGLE_SUBTASKS)
    intent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
    intent.putExtra(KgsWidgetProvider.EXTRA_TASK_RESOURCE_HREF, taskResourceHref)
    intent.data = Uri.parse("kgs-calendar://widget-row-toggle-subtasks/$stableId")
    return intent
}
