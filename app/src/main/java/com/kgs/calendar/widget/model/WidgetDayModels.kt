package com.kgs.calendar.widget.model

import com.kgs.calendar.time.*
import kotlinx.datetime.*
import com.kgs.calendar.domain.task.taskPriorityIntensity
import com.kgs.calendar.widget.theme.WidgetPalette
import kotlinx.datetime.LocalDate
import com.kgs.calendar.ui.layout.TimelineCard
import com.kgs.calendar.ui.layout.TimelineLane
import com.kgs.calendar.ui.layout.placeTimelineCards
import com.kgs.calendar.widget.WIDGET_DAY_CARD_MIN_TOUCH_HEIGHT_DP

internal data class WidgetDayTimeline(
    val day: LocalDate,
    val allDayItems: List<WidgetDayItem>,
    val timedItems: List<WidgetDayTimedItem>,
    val fontScale: Float = 1f,
)

internal data class WidgetDayItem(
    val title: String,
    val meta: String,
    val color: Int,
    val completed: Boolean,
    val isTask: Boolean,
    val stableKey: String,
    val location: String? = null,
    val eventStatus: String? = null,
    val eventResourceHref: String? = null,
    val taskResourceHref: String? = null,
    val statusGlyph: String = "",
    val priority: Int? = null,
    /** RECURRENCE-ID of the task occurrence this item shows; null for single tasks and events. */
    val taskOccurrenceMillis: Long? = null,
    /** Start of the recurring event occurrence this item shows; null for single events. */
    val eventOccurrenceMillis: Long? = null,
)

internal data class WidgetDayTimedItem(
    val item: WidgetDayItem,
    val startMinute: Int,
    val endMinute: Int,
)

internal data class WidgetDayTimedLayout(
    val item: WidgetDayItem,
    val topDp: Float,
    val heightDp: Float,
    val column: TimelineLane,
)

internal data class PreparedDayWidgetRender(
    val appWidgetId: Int,
    val settings: WidgetRenderSettings,
    val palette: WidgetPalette,
    val today: LocalDate,
    val day: LocalDate,
    val size: WidgetSize,
    val timeline: WidgetDayTimeline,
    val gridRows: List<WidgetDayGridRow>,
    val allDayExpanded: Boolean,
    val startsAtTop: Boolean = false,
)

internal fun WidgetDayItem.hasDayPriorityMotion(): Boolean =
    isTask && !completed && statusGlyph != "×" && taskPriorityIntensity(priority) > 0f

internal fun widgetStableId(value: String): Long =
    value.fold(1125899906842597L) { acc, char -> acc * 31 + char.code }

internal fun widgetRequestCode(value: String): Int =
    (widgetStableId(value) and 0x3FFFFFFF).toInt()

// Layout after clipping to the visible time window. A continued event gains a new
// title at the top, and a short item can move upwards to keep its touch area in bounds.
internal fun layoutWidgetDayTimedItems(
    items: List<WidgetDayTimedItem>,
    hourHeightDp: Float,
    firstMinute: Int,
    endMinute: Int,
    fontScale: Float,
    minimumHeight: Float = WIDGET_DAY_CARD_MIN_TOUCH_HEIGHT_DP,
): List<WidgetDayTimedLayout> {
    val rowHeight = (endMinute - firstMinute) / 60f * hourHeightDp
    val cards = items.mapNotNull { timed ->
        val start = maxOf(timed.startMinute, firstMinute)
        val end = minOf(timed.endMinute, endMinute)
        if (start >= end) return@mapNotNull null
        val height = ((end - start) / 60f * hourHeightDp - 2f).coerceAtLeast(minimumHeight).coerceAtMost(rowHeight)
        val top = ((start - firstMinute) / 60f * hourHeightDp + 1f).coerceAtMost(rowHeight - height)
        val lines = if (height >= 40f && !timed.item.location.isNullOrBlank()) 2 else 1
        val header = maxOf(21f, 7f + lines * 14f * fontScale)
        TimelineCard(timed.item, timed.item.stableKey, top, top + height, header)
    }
    return placeTimelineCards(cards).map { (card, column) ->
        WidgetDayTimedLayout(card.item, card.top, card.bottom - card.top, column)
    }
}
