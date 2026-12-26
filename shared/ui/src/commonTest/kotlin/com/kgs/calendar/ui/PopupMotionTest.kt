package com.kgs.calendar.ui

import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class PopupMotionTest {
    private val popup = Size(480f, 820f)
    private var time = 0L
    private val clock = BroadcastFrameClock()
    private val motion = started(PopupMotion(MaxTrail))

    private fun started(motion: PopupMotion) = motion.also {
        CoroutineScope(Dispatchers.Unconfined + clock).launch { it.run() }
    }

    private fun at(x: Float, y: Float = 40f) = Rect(Offset(x, y), popup)

    private val left get() = motion.bounds!!.left

    private fun frame(millis: Int = 16): Float {
        time += millis * 1_000_000L
        clock.sendFrame(time)
        return left
    }

    @Test
    fun everyFrameMakesProgressHoweverManyMovesArrive() {
        motion.place(at(0f))
        motion.grab()
        var pointer = 0f
        repeat(120) {
            // 1000 moves a second against 60 frames a second, slow enough to stay within the limit.
            repeat(16) {
                pointer += 0.6f
                motion.follow(at(pointer))
            }
            val before = left
            val now = frame()
            assertTrue(now > before, "stuck at $now in frame $it")
            assertTrue(pointer - now in 0f..MaxTrail, "$now is too far behind $pointer")
        }
        // As far behind as the weight makes it, not further with every move.
        assertTrue(pointer - left < 45f, "${pointer - left} behind")
    }

    @Test
    fun aFlickNeverLeavesTheWindowFarBehind() {
        motion.place(at(0f))
        for (step in 1..60) {
            repeat(16) { motion.follow(at(step * 160f + it * 10f, step * 80f)) }
            frame(if (step % 7 == 0) 90 else 16)
            val place = motion.resting!!
            val behind = hypot(place.left - left, place.top - motion.bounds!!.top)
            assertTrue(behind <= MaxTrail, "$behind behind")
        }
    }

    @Test
    fun aReleasedWindowSettlesSoonAndDoesNotReboundAtAnyFrameRate() {
        for (millis in listOf(4, 8, 16, 33, 100)) {
            motion.place(at(0f))
            motion.grab()
            repeat(20) {
                motion.follow(at((it + 1) * 40f))
                frame(millis)
            }
            motion.release()
            var before = left
            var elapsed = 0
            while (left != 800f) {
                val now = frame(millis)
                elapsed += millis
                assertTrue(now in before..800f, "$before to $now at $millis ms a frame")
                before = now
                if (elapsed >= 160) assertTrue(800f - now < 2f, "${800f - now} away after $elapsed ms")
                assertTrue(elapsed < 320, "still on its way after $elapsed ms")
            }
            // At rest it asks for no more frames.
            assertTrue(!clock.hasAwaiters)
        }
    }

    @Test
    fun grabbingAgainAndTurningRoundCarryOnFromWhereItIs() {
        motion.place(at(0f))
        var before = 0f
        var speed = 0f
        var moves = 0
        for (step in 0 until 200) {
            // The pointer goes to and fro, at up to 13 px a frame. Now and then it lets go for a few
            // frames and grabs the window again while that is still on its way.
            if (step % 20 == 0) motion.grab()
            if (step % 20 == 15) motion.release()
            if (step % 20 < 15) repeat(16) { motion.follow(at(300f * sin(++moves / 360f))) }
            assertEquals(before, left, "moved between two frames")
            val now = frame()
            assertTrue(abs(now - before - speed) < 6f, "a jerk from $speed to ${now - before} in step $step")
            speed = now - before
            before = now
        }
    }

    @Test
    fun withReducedMotionItFollowsAtOnce() {
        val motion = started(PopupMotion(MaxTrail, weighted = false))
        motion.place(at(100f))
        motion.grab()
        motion.follow(at(500f))
        assertEquals(at(500f), motion.bounds)
        assertTrue(!clock.hasAwaiters)
    }

    @Test
    fun aResizedWindowIsPlacedAtOnce() {
        motion.place(at(100f))
        motion.place(at(500f))
        assertEquals(at(500f), motion.bounds)
    }

    @Test
    fun crossingIsOneMotionAlsoWhenThePointerTurnsRound() {
        motion.place(at(150f))
        motion.glideTo(at(794f))
        assertEquals(150f, left)
        var before = 150f
        repeat(6) {
            val now = frame()
            assertTrue(now > before && now - before < 110f, "$before to $now")
            before = now
        }
        assertTrue(before in 250f..780f, "under way at $before")
        // The target keeps moving with the pointer while the window is on its way.
        motion.follow(at(790f))
        assertEquals(before, left)
        // Back again before it has arrived: no jump, and it slows down before it turns.
        motion.glideTo(at(106f))
        assertEquals(before, left)
        repeat(60) {
            val now = frame()
            assertTrue(now >= 106f && abs(now - before) < 110f, "$before to $now")
            before = now
        }
        assertEquals(106f, before)
    }

    @Test
    fun aGlideIsOverInHalfASecond() {
        motion.place(at(106f))
        motion.glideTo(at(794f))
        repeat(32) { frame() }
        assertEquals(at(794f), motion.bounds)
        // Then the window is held close to the pointer again.
        motion.follow(at(900f))
        frame()
        assertTrue(900f - left <= MaxTrail)
    }

    private companion object {
        const val MaxTrail = 48f
    }
}
