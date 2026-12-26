package com.kgs.calendar.ui

import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers

class PopupMotionTest {
    private val popup = Size(480f, 820f)
    private var time = 0L
    private val clock = BroadcastFrameClock()
    private val motion = PopupMotion(CoroutineScope(Dispatchers.Unconfined + clock))

    private fun at(x: Float) = Rect(Offset(x, 40f), popup)

    private fun frame(): Float {
        time += 16_000_000
        clock.sendFrame(time)
        return motion.bounds!!.left
    }

    @Test
    fun aDraggedWindowIsWhereItBelongsAtOnce() {
        motion.moveTo(at(100f))
        motion.moveTo(at(500f))
        assertEquals(at(500f), motion.bounds)
    }

    @Test
    fun crossingIsOneMotionAlsoWhenThePointerTurnsRound() {
        motion.moveTo(at(150f))
        motion.glideTo(at(794f))
        assertEquals(150f, motion.bounds!!.left)
        var before = 150f
        repeat(6) {
            val now = frame()
            assertTrue(now >= before && now - before < 110f, "$before to $now")
            before = now
        }
        assertTrue(before in 250f..780f, "under way at $before")
        // The target keeps moving with the pointer: the window goes along with it.
        motion.moveTo(at(790f))
        assertEquals(before - 4f, motion.bounds!!.left, 0.01f)
        before = motion.bounds!!.left
        // Back again before it has arrived: no jump, and it slows down before it turns.
        motion.glideTo(at(106f))
        assertEquals(before, motion.bounds!!.left, 0.01f)
        repeat(60) {
            val now = frame()
            assertTrue(abs(now - before) < 110f, "$before to $now")
            before = now
        }
        assertEquals(106f, before)
    }

    @Test
    fun aGlideIsOverInHalfASecond() {
        motion.moveTo(at(106f))
        motion.glideTo(at(794f))
        repeat(32) { frame() }
        assertEquals(at(794f), motion.bounds)
        // Then the window follows directly again.
        motion.moveTo(at(850f))
        assertEquals(at(850f), motion.bounds)
    }
}
