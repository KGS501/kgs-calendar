package com.kgs.calendar.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.channels.Channel
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Where a floating window is drawn. It belongs at [resting] and moves there with some weight: it trails
 * the pointer a little, by [maxTrail] at most, and glides past the draft instead of appearing beyond it.
 *
 * Pointer moves only write where the window belongs, however many of them come between two frames. One
 * loop ([run]) draws frames from the moment the window is grabbed until it has settled: each frame takes
 * the newest place and moves the window's position and speed on by the time that has really passed. It is
 * never started anew meanwhile, so no move can hold the window up, and letting go, grabbing again or
 * turning round all carry on from where it is.
 */
@Stable
internal class PopupMotion(
    private val maxTrail: Float,
    /** Whether a dragged window trails the pointer. With reduced motion it stays right under it. */
    private val weighted: Boolean = true,
) {
    var resting: Rect? = null
        private set

    /** Where the window is. Kept beside [bounds], so that reading it here never subscribes a composition. */
    private var at: Rect? = null
    private var speed = Rect.Zero

    /** How far off its place the window may be: more than [maxTrail] only while it glides past the draft. */
    private var limit = maxTrail
    private var settled = true
    private var held = false
    private val wake = Channel<Unit>(Channel.CONFLATED)

    /** Read while placing the window only, so that a drag neither recomposes nor measures it. */
    var bounds by mutableStateOf<Rect?>(null)
        private set

    /** Changes only where a side has less room than the window needs. */
    val size: IntSize by derivedStateOf {
        bounds?.let { IntSize(it.width.roundToInt(), it.height.roundToInt()) } ?: IntSize.Zero
    }

    /** The user takes hold of the window. */
    fun grab() {
        if (!weighted) return
        held = true
        wake.trySend(Unit)
    }

    fun release() {
        held = false
    }

    /** Puts the window at [next] at once, except for what it still has to glide. */
    fun place(next: Rect) {
        val from = resting
        val now = at
        resting = next
        draw(if (from != null && now != null) next + (now - from) else next)
    }

    /** Has the window follow a drag to [next]. */
    fun follow(next: Rect) {
        if (!weighted || at == null) return place(next)
        if (resting == next) return
        resting = next
        start()
    }

    /** Has the window glide all the way to [next], however far that is. */
    fun glideTo(next: Rect) {
        val now = at ?: return place(next)
        resting = next
        limit = maxOf(maxTrail, (now - next).distance())
        start()
    }

    private fun draw(place: Rect) {
        at = place
        bounds = place
    }

    private fun start() {
        settled = false
        wake.trySend(Unit)
    }

    /** Moves the window for as long as it is shown. */
    suspend fun run() {
        while (true) {
            wake.receive()
            var last = 0L
            while (held || !settled) withFrameNanos { now ->
                advance(if (last == 0L) FirstStep else (now - last) / 1e9f)
                last = now
            }
        }
    }

    /** One frame of a spring that never overshoots, exact however long the frame took. */
    private fun advance(seconds: Float) {
        if (settled) return
        val place = resting ?: return
        var off = (at ?: return) - place
        val distance = off.distance()
        // Pulled along once it is as far behind as it may be.
        if (distance > limit) {
            val dx = off.left * (limit / distance - 1f)
            val dy = off.top * (limit / distance - 1f)
            off = off + Rect(dx, dy, dx, dy)
        }
        val rate = if (limit > maxTrail) GlideRate else TrailRate
        val fade = exp(-rate * seconds)
        val push = speed.combine(off) { v, x -> v + rate * x }
        speed = speed.combine(push) { v, p -> (v - rate * p * seconds) * fade }
        off = off.combine(push) { x, p -> (x + p * seconds) * fade }
        limit = maxOf(maxTrail, minOf(limit, off.distance()))
        if (off.largest() < SettledDistance && speed.largest() < SettledSpeed) {
            speed = Rect.Zero
            settled = true
            draw(place)
        } else {
            draw(place + off)
        }
    }

    private companion object {
        /** Rates of a spring without overshoot: a drag settles in about 0.16 s, a crossing in about 0.3 s. */
        const val TrailRate = 36f
        const val GlideRate = 20f

        /** The first frame after a rest has none before it to measure from. */
        const val FirstStep = 1f / 60f

        /** In pixels, and pixels a second. */
        const val SettledDistance = 0.5f
        const val SettledSpeed = 30f
    }
}

private inline fun Rect.combine(other: Rect, with: (Float, Float) -> Float) =
    Rect(with(left, other.left), with(top, other.top), with(right, other.right), with(bottom, other.bottom))

private operator fun Rect.plus(other: Rect) = combine(other) { a, b -> a + b }

private operator fun Rect.minus(other: Rect) = combine(other) { a, b -> a - b }

private fun Rect.distance() = hypot(left, top)

private fun Rect.largest() = maxOf(maxOf(left, -left, right), maxOf(-right, top, -top), maxOf(bottom, -bottom))
