package com.kgs.calendar.ui

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/** Where the day columns are: whole-pixel days, as the pager lays them out. */
internal data class DayColumnsGeometry(
    /** As wide as the days with their gaps; the spare pixels (fewer than one per day) stay empty. */
    val viewportWidthPx: Int,
    val dayWidthPx: Int,
    /** From one day's left edge to the next. */
    val dayStepPx: Int,
)

internal fun dayColumnsGeometry(availableWidthPx: Int, columns: Float, spacingPx: Int, minDayWidthPx: Int): DayColumnsGeometry {
    val day = floor(availableWidthPx / columns - spacingPx).toInt().coerceAtLeast(minDayWidthPx)
    val viewport = if (availableWidthPx <= 0) 0 else ceil(columns * (day + spacingPx)).toInt().coerceAtMost(availableWidthPx)
    return DayColumnsGeometry(viewport, day, day + spacingPx)
}

/**
 * The columns between the multi-day view and the 1-day view of the day in [expandSlot]: that column
 * grows from its own place to fill the view, and the others grow around it. Whole pixels throughout,
 * so the first and the last frame are exactly the views they start and end with.
 */
internal class DayMorphGeometry(
    private val multi: DayColumnsGeometry,
    private val single: DayColumnsGeometry,
    private val expandSlot: Int,
    private val spacingPx: Int,
) {
    /** The columns at [progress]: 0 is the multi-day view, 1 the 1-day view. */
    fun at(progress: Float): Frame {
        val day = between(multi.dayWidthPx, single.dayWidthPx, progress)
        return Frame(
            viewportWidthPx = between(multi.viewportWidthPx, single.viewportWidthPx, progress),
            dayWidthPx = day,
            dayStepPx = day + spacingPx,
            expandLeftPx = between(expandSlot * multi.dayStepPx, 0, progress),
            expandSlot = expandSlot,
        )
    }

    private fun between(start: Int, end: Int, progress: Float): Int = (start + (end - start) * progress).roundToInt()

    class Frame(
        val viewportWidthPx: Int,
        val dayWidthPx: Int,
        val dayStepPx: Int,
        private val expandLeftPx: Int,
        private val expandSlot: Int,
    ) {
        fun leftPx(slot: Int): Int = expandLeftPx + (slot - expandSlot) * dayStepPx
    }
}

/** The days on the screen in one frame: [anchorPage]'s left edge is at [anchorOffsetPx], the others follow by step. */
internal class DayColumnsFrame(
    val anchorPage: Int,
    val anchorOffsetPx: Float,
    val dayWidthPx: Float,
    val dayStepPx: Float,
    val viewportWidthPx: Float,
) {
    fun leftPx(page: Int): Float = anchorOffsetPx + (page - anchorPage) * dayStepPx
}
