package com.kgs.calendar.ui

import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.ui.MotionDurationScale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The pulse of important tasks on phones and tablets, with frames sent by hand. */
class PriorityClockTest {
    private val frames = BroadcastFrameClock()

    private fun clock(context: CoroutineContext = EmptyCoroutineContext, test: suspend (PriorityClock) -> Unit) = runBlocking {
        val scope = CoroutineScope(coroutineContext + frames + context + kotlinx.coroutines.Job())
        try {
            test(PriorityClock(scope, desktop = false))
        } finally {
            scope.cancel()
        }
    }

    private suspend fun frame(millis: Long) {
        frames.sendFrame(millis * 1_000_000)
        yield()
    }

    @Test
    fun itSkipsFramesInBetween() = clock { clock ->
        clock.subscribe(); yield()
        frame(1000)
        assertFalse(frames.hasAwaiters, "The next frame is asked for at once")
        frame(1016)
        assertEquals(0, clock.millis.longValue)
        delay(60)
        assertTrue(frames.hasAwaiters)
        frame(1033)
        assertEquals(33, clock.millis.longValue)
    }

    /** At 120 Hz a frame comes after 25 ms already. */
    @Test
    fun itTicksAsOftenOnAFastScreen() = clock { clock ->
        clock.subscribe(); yield()
        frame(1000)
        for (tick in 1L..3L) {
            delay(60)
            frame(1025 + (tick - 1) * 100 / 3)
            assertEquals((tick - 1) * 100 / 3, clock.millis.longValue)
            frame(1000 + tick * 100 / 3)
            assertEquals(tick * 100 / 3, clock.millis.longValue)
        }
    }

    /** In the background no frames come. */
    @Test
    fun itRestsWithoutFrames() = clock { clock ->
        clock.subscribe(); yield()
        frame(1000)
        delay(200)
        assertEquals(0, clock.millis.longValue)
    }

    @Test
    fun itStopsWithItsLastCard() = clock { clock ->
        clock.subscribe(); clock.subscribe(); yield()
        frame(1000)
        clock.unsubscribe()
        delay(60)
        assertTrue(frames.hasAwaiters, "One card is still there")
        clock.unsubscribe()
        frame(1033)
        delay(60)
        assertFalse(frames.hasAwaiters)
        assertEquals(0, clock.millis.longValue)
    }

    @Test
    fun itRestsWhenTheSystemRemovesAnimations() = clock(object : MotionDurationScale { override val scaleFactor = 0f }) { clock ->
        clock.subscribe(); yield()
        frame(1000)
        delay(60)
        assertFalse(frames.hasAwaiters)
        assertEquals(0, clock.millis.longValue)
    }
}
