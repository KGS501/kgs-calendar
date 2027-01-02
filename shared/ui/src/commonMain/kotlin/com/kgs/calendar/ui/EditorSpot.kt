package com.kgs.calendar.ui

import kotlin.math.abs
import kotlin.math.sign

/** The timeline's days at rest, in the root's coordinates: the first one shown starts at [left]. */
internal data class EditorDays(val left: Float, val dayWidth: Float, val dayStep: Float, val count: Int)

/** Where across the root an editor's floating window can be, and how wide it is where it has the room. */
internal data class EditorArea(val left: Float, val right: Float, val width: Float, val gap: Float)

/** A place for the wireframe from [left] to [right] with the window on its [side]. */
internal data class EditorStand(
    /** How many days later the timeline has to start for it. */
    val shift: Int,
    val side: PopupSide,
    val left: Float,
    val right: Float,
    /** The part of its day the wireframe takes, from 0 to 1. */
    val lane: ClosedFloatingPointRange<Float> = FullLane,
)

/** Where the wireframe goes, and where it would go if the window were pushed to its other side. */
internal data class EditorSpot(val stand: EditorStand, val mirrored: EditorStand?)

internal val FullLane = 0f..1f

/** The least share of its width that the window needs beside the wireframe. */
internal const val ComfortableShare = 0.8f

/** In a day view the wireframe leaves the window some room to be moved in. */
private const val DayLaneShare = 0.4f

/**
 * Finds room for the window beside the wireframe of the day in column [slot]: on the left or right of
 * its day as it is, or else after the timeline has moved by as few days as possible ([canShift]).
 * Where no column has enough room beside it, as in the day view, the wireframe takes only a part of
 * its day, at least [minLane] wide. Null when even that isn't enough.
 *
 * A timeline that was just moved goes on that way ([heading], by its sign), if there is a place, however far.
 * Between two equal choices the window stays on its [side], and otherwise the hours stay in sight. With [flip] the window goes to
 * [side] whatever that takes. A day that isn't shown has no place, unless the timeline has to [follow] it.
 */
internal fun editorSpot(
    area: EditorArea,
    days: EditorDays,
    slot: Int,
    minLane: Float,
    canShift: Boolean,
    side: PopupSide? = null,
    flip: Boolean = false,
    heading: Int = 0,
    follow: Boolean = false,
): EditorSpot? {
    if (slot !in 0 until days.count && !(follow && canShift)) return null
    val enough = area.width * ComfortableShare
    fun room(target: Int, side: PopupSide): Float {
        val left = days.left + target * days.dayStep
        return if (side == PopupSide.Left) left - area.gap - area.left else area.right - area.gap - left - days.dayWidth
    }
    fun stand(target: Int, side: PopupSide, laneWidth: Float): EditorStand {
        val left = days.left + target * days.dayStep
        val share = laneWidth / days.dayWidth
        return if (side == PopupSide.Left) {
            EditorStand(slot - target, side, left + days.dayWidth - laneWidth, left + days.dayWidth, 1f - share..1f)
        } else {
            EditorStand(slot - target, side, left, left + laneWidth, 0f..share)
        }
    }
    val targets = if (canShift) (0 until days.count).toList() else listOf(slot)
    val places = targets.flatMap { listOf(it to PopupSide.Left, it to PopupSide.Right) }
    val whole = places.filter { (target, side) -> room(target, side) >= enough }
        .map { (target, side) -> stand(target, side, days.dayWidth) }
    val partial by lazy {
        places.mapNotNull { (target, side) ->
            val room = room(target, side)
            val most = if (days.count == 1) days.dayWidth * DayLaneShare else days.dayWidth
            val lane = maxOf(minLane, minOf(most, days.dayWidth - (area.width - room)))
            if (lane >= days.dayWidth || room + days.dayWidth - lane < enough) null else stand(target, side, lane)
        }
    }
    val order = compareBy<EditorStand>(
        { flip && it.side != side },
        { heading != 0 && it.shift != 0 && it.shift.sign != heading.sign },
        { abs(it.shift) },
        { side != null && it.side != side },
        // With room where it is, the window takes the larger side. Else it leaves the hours in sight.
        { if (it.shift == 0 && it.lane == FullLane) -minOf(area.width, room(slot, it.side)) else 0f },
        { if (it.shift == 0 && it.lane == FullLane) it.side == PopupSide.Right else it.side == PopupSide.Left },
    )
    fun best(on: (EditorStand) -> Boolean) =
        whole.filter(on).minWithOrNull(order) ?: partial.filter(on).minWithOrNull(order)
    val stand = (if (flip) best { it.side == side } else null) ?: best { true } ?: return null
    return EditorSpot(stand, mirrored = best { it.side != stand.side })
}
