package com.kgs.calendar.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import kotlin.math.exp

/** A side of the draft that a floating window can stand on. */
internal enum class PopupSide {
    Left, Right, Above, Below;

    val isBeside get() = this == Left || this == Right
    val opposite get() = when (this) {
        Left -> Right
        Right -> Left
        Above -> Below
        Below -> Above
    }
}

/**
 * One drag of a floating window around the draft it edits ([avoid]). Away from the draft the window
 * goes where it is put. Against the draft it gives way less and less; pushed further than [push] it
 * goes over to the other side, and only as much of a push the other way brings it back. So it never
 * comes to rest over the draft and doesn't flicker between two sides either.
 *
 * Beside a draft that stands in a column of the timeline ([kept] is the window's side of it), a side
 * counts even if the window has to be a little narrower there. When the other side has no room, a push
 * that far asks for the draft to make some ([wantsOtherSide]).
 *
 * It says where the window belongs; [crossed] tells the caller to move it there in one motion.
 */
internal class PopupDrag(
    private val window: Size,
    private val desired: Size,
    private val avoid: Rect,
    private val gap: Float,
    private val push: Float,
    start: Rect,
    private val kept: PopupSide? = null,
    private val canMirror: Boolean = false,
) {
    private val area: Rect = minOf(gap, window.width / 4, window.height / 4).let { inset ->
        Rect(inset, inset, window.width - inset, window.height - inset)
    }
    private val full = Size(minOf(desired.width, area.width), minOf(desired.height, area.height))

    /** The sides with room for the window: all of it, or, if there is none such, enough to work in. */
    private val spaces: Map<PopupSide, Rect> = run {
        val all = mapOf(
            PopupSide.Left to area.copy(right = avoid.left - gap),
            PopupSide.Right to area.copy(left = avoid.right + gap),
            PopupSide.Above to area.copy(bottom = avoid.top - gap),
            PopupSide.Below to area.copy(top = avoid.bottom + gap),
        ).filterValues { !it.isEmpty }
        if (kept != null) {
            all.filter { (side, space) ->
                side == kept || space.fits(full) || (side.isBeside && space.width >= full.width * ComfortableShare)
            }
        } else {
            all.filterValues { it.fits(full) }.ifEmpty { all.filterValues { sizeIn(it).isUsableFor(full) } }
        }
    }

    var side: PopupSide? = freeSides(start.topLeft).firstOrNull() ?: nearestSide(start.topLeft)
        private set
    private var free: Set<PopupSide> = freeSides(start.topLeft)
    private var requested = start.topLeft

    /** How far past the side's edge the window has been put without that being a push back yet. */
    private var reach = side?.let { maxOf(0f, depth(it, start.topLeft)) } ?: 0f

    /** Whether the last [moveTo] took the window past the draft. */
    var crossed = false
        private set

    /** Whether the last [moveTo] pushed the window past the draft where there is no room for it yet. */
    var wantsOtherSide = false
        private set

    /** Where the window belongs while its top left corner is dragged to [pointed], or as near as the edges allow. */
    fun moveTo(pointed: Offset): Rect {
        val position = popupDragPosition(window, side?.let { sizeIn(spaces.getValue(it)) } ?: full, gap, pointed)
        requested = position
        crossed = false
        wantsOtherSide = false
        val current = side ?: return popupPlacement(window, desired, avoid, gap, preferred = position)
        val nowFree = freeSides(position)
        if (nowFree.isNotEmpty()) {
            if (current !in nowFree) {
                side = nowFree.first()
                // Around a corner of the draft nothing was in the way.
                crossed = free.none { it in nowFree }
            }
            free = nowFree
            reach = 0f
            return placeOn(side!!, position)
        }
        free = emptySet()
        val depth = maxOf(0f, depth(current, position))
        reach = minOf(reach, depth)
        val pushed = depth - reach
        if (pushed <= pushToCross(current)) return placeOn(current, position).translate(inward(current) * give(pushed))
        if (canMirror && current.isBeside && current.opposite !in spaces) {
            wantsOtherSide = true
            return placeOn(current, position).translate(inward(current) * give(pushed))
        }
        val other = nearestSide(position, except = current)
            ?: return placeOn(current, position).translate(inward(current) * give(pushed))
        side = other
        reach = maxOf(0f, depth(other, position))
        crossed = true
        return placeOn(other, position)
    }

    /** Where the window stays when it is let go: on its side, clear of the draft. */
    fun rest(): Rect = side?.let { placeOn(it, requested) }
        ?: popupPlacement(window, desired, avoid, gap, preferred = requested)

    private fun Rect.fits(size: Size) = width >= size.width && height >= size.height

    private fun sizeIn(space: Rect) = Size(minOf(full.width, space.width), minOf(full.height, space.height))

    private fun placeOn(side: PopupSide, position: Offset): Rect {
        val space = spaces.getValue(side)
        val size = sizeIn(space)
        return Rect(
            Offset(
                position.x.coerceIn(space.left, maxOf(space.left, space.right - size.width)),
                position.y.coerceIn(space.top, maxOf(space.top, space.bottom - size.height)),
            ),
            size,
        )
    }

    /** How far the window's corner at [position] is past the edge of [side], towards the draft; negative before it. */
    private fun depth(side: PopupSide, position: Offset): Float {
        val space = spaces.getValue(side)
        val size = sizeIn(space)
        return when (side) {
            PopupSide.Left -> position.x - (space.right - size.width)
            PopupSide.Right -> space.left - position.x
            PopupSide.Above -> position.y - (space.bottom - size.height)
            PopupSide.Below -> space.top - position.y
        }
    }

    private fun freeSides(position: Offset): Set<PopupSide> =
        spaces.keys.filterTo(LinkedHashSet()) { sizeIn(spaces.getValue(it)) == full && depth(it, position) <= 0f }

    private fun nearestSide(position: Offset, except: PopupSide? = null): PopupSide? = spaces.keys
        .filter { it != except }
        .minByOrNull { (placeOn(it, position).topLeft - position).getDistanceSquared() }

    private fun inward(side: PopupSide) = when (side) {
        PopupSide.Left -> Offset(1f, 0f)
        PopupSide.Right -> Offset(-1f, 0f)
        PopupSide.Above -> Offset(0f, 1f)
        PopupSide.Below -> Offset(0f, -1f)
    }

    /** In a small window the pointer can't travel far, so less of a push is enough there. */
    private fun pushToCross(side: PopupSide): Float {
        val travel = if (side.isBeside) area.width - full.width else area.height - full.height
        return minOf(push, travel * 0.4f)
    }

    /** With the pointer at first, then ever less, up to [GiveShare] of [push]. */
    private fun give(pushed: Float): Float {
        val most = push * GiveShare
        return most * (1f - exp(-pushed / most))
    }

    private companion object {
        const val GiveShare = 0.6f
    }
}

/** Large enough to edit in, when there is no room for the [full] size. */
internal fun Size.isUsableFor(full: Size): Boolean = width >= full.width * 0.7f && height >= full.height * 0.5f
