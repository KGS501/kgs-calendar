package com.kgs.calendar.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PopupDragTest {
    private val window = Size(1440f, 900f)
    private val popup = Size(480f, 820f)
    private val draft = Rect(600f, 300f, 780f, 600f)

    /** On the left the window ends 14 before the draft at x = 106, on the right it starts at x = 794. */
    private fun dragFrom(x: Float, y: Float = 40f, avoid: Rect = draft) = PopupDrag(window, popup, avoid, 14f, 96f, Rect(Offset(x, y), popup))

    @Test
    fun awayFromTheDraftTheWindowGoesWhereItIsPut() {
        val drag = dragFrom(20f)
        for (x in 20..106) assertEquals(Offset(x.toFloat(), 50f), drag.moveTo(Offset(x.toFloat(), 50f)).topLeft)
        assertFalse(drag.crossed)
    }

    @Test
    fun pushingIntoTheDraftMovesLessAndLessAndThenCrossesOnce() {
        val drag = dragFrom(100f)
        var x = 106f
        var before = drag.moveTo(Offset(x, 40f)).left
        var step = 1f
        while (true) {
            x += 1f
            val now = drag.moveTo(Offset(x, 40f)).left
            if (drag.crossed) {
                assertEquals(794f, now)
                break
            }
            assertTrue(now > before, "still moves at $x")
            assertTrue(now - before <= step + 0.001f, "resists more at $x")
            step = now - before
            before = now
        }
        assertTrue(x in 200f..206f, "crossed at $x")
        // Pushing on changes nothing until the pointer has caught up, then the window follows again.
        while (x < 1000f) {
            x += 1f
            val now = drag.moveTo(Offset(x, 40f)).left
            assertFalse(drag.crossed)
            assertEquals(minOf(maxOf(794f, x), 946f), now)
        }
    }

    @Test
    fun turningRoundAfterCrossingTakesAsMuchOfAPushBack() {
        val drag = dragFrom(100f)
        drag.moveTo(Offset(210f, 40f))
        assertTrue(drag.crossed)
        assertTrue(drag.moveTo(Offset(180f, 40f)).left in 760f..794f)
        assertFalse(drag.crossed)
        assertEquals(106f, drag.moveTo(Offset(110f, 40f)).left)
        assertTrue(drag.crossed)
    }

    @Test
    fun letGoItNeverStaysOverTheDraft() {
        for (from in listOf(20f, 900f)) for (to in 0..960 step 7) for (y in 0..80 step 20) {
            val drag = dragFrom(from)
            val steps = 20
            for (i in 1..steps) drag.moveTo(Offset(from + (to - from) * i / steps, y.toFloat()))
            val rest = drag.rest()
            assertFalse(rest.overlaps(draft), "$from to $to rests at $rest")
            assertEquals(popup, rest.size)
        }
    }

    @Test
    fun theWindowOnlyJumpsWhenItSaysSo() {
        val small = Size(300f, 200f)
        for (path in listOf(
            // Into the draft from above, around in it and out on the left; around its corner; straight through.
            listOf(Offset(650f, 40f), Offset(650f, 260f), Offset(400f, 420f), Offset(100f, 420f)),
            listOf(Offset(100f, 40f), Offset(260f, 60f), Offset(900f, 60f), Offset(900f, 640f), Offset(100f, 650f)),
            listOf(Offset(100f, 400f), Offset(1000f, 420f), Offset(100f, 380f)),
        )) {
            val drag = PopupDrag(window, small, draft, 14f, 96f, Rect(path.first(), small))
            var before = drag.moveTo(path.first())
            path.zipWithNext { a, b ->
                for (i in 1..200) {
                    val at = Offset(a.x + (b.x - a.x) * i / 200, a.y + (b.y - a.y) * i / 200)
                    val now = drag.moveTo(at)
                    if (!drag.crossed) {
                        assertTrue(abs(now.left - before.left) <= 6f && abs(now.top - before.top) <= 6f, "jumps from $before to $now at $at")
                    }
                    before = now
                }
            }
        }
    }

    @Test
    fun inANarrowWindowASideWithLessRoomStillWorks() {
        val narrow = Size(1000f, 900f)
        val drag = PopupDrag(narrow, popup, Rect(420f, 300f, 560f, 600f), 14f, 96f, Rect(14f, 40f, 406f, 860f))
        val left = drag.rest()
        assertTrue(left.right <= 406f)
        for (x in 14..500 step 10) drag.moveTo(Offset(x.toFloat(), 40f))
        val right = drag.rest()
        assertTrue(right.left >= 574f && right.right <= 986f, "$right")
    }

    @Test
    fun withoutRoomOnAnySideItBehavesAsBefore() {
        val wide = Rect(330f, 90f, 1430f, 900f)
        val drag = dragFrom(14f, 14f, wide)
        assertEquals(popupPlacement(window, popup, wide, 14f, preferred = Offset(700f, 50f)), drag.moveTo(Offset(700f, 50f)))
    }
}
