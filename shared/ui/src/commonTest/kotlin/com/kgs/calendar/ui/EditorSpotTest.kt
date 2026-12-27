package com.kgs.calendar.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class EditorSpotTest {
    private val gap = 14f

    private fun area(width: Float) = EditorArea(gap, width - gap, 480f, gap)

    /** [count] days between a sidebar and the task pane, after 50 dp of hours. */
    private fun days(width: Float, count: Int, sidebar: Float = 0f, tasks: Float = 0f): EditorDays {
        val step = (width - sidebar - tasks - 50f) / count
        return EditorDays(sidebar + 50f, step - 2f, step, count)
    }

    private fun spot(
        width: Float, count: Int, slot: Int, sidebar: Float = 0f, tasks: Float = 0f,
        side: PopupSide? = null, flip: Boolean = false, heading: Int = 0,
    ) = editorSpot(area(width), days(width, count, sidebar, tasks), slot, 112f, count > 1, side, flip, heading)

    @Test
    fun everyDayOfEveryScreenHasRoomBesideIt() {
        for (width in 600..1600 step 10) for (count in 1..7) for ((sidebar, tasks) in listOf(0f to 0f, 280f to 0f, 0f to 300f)) {
            // Pinned columns leave the calendar 320 dp.
            if (width - sidebar - tasks < 320f) continue
            val days = days(width.toFloat(), count, sidebar, tasks)
            for (slot in 0 until count) for (side in listOf(null, PopupSide.Left, PopupSide.Right)) {
                val what = "$width wide, day $slot of $count, columns $sidebar and $tasks"
                val stand = assertNotNull(spot(width.toFloat(), count, slot, sidebar, tasks, side), what).stand
                val target = slot - stand.shift
                assertTrue(target in 0 until count, what)
                // The wireframe is on its day, and wide enough for its handles unless the day isn't.
                assertTrue(stand.left >= days.left + target * days.dayStep - 0.01f && stand.right <= days.left + target * days.dayStep + days.dayWidth + 0.01f, what)
                assertTrue(stand.right - stand.left >= minOf(112f, days.dayWidth) - 0.01f, what)
                // The window stands clear of it and is comfortable, however tall the wireframe is.
                val draft = Rect(stand.left, 0f, stand.right, 800f)
                val window = popupPlacement(Size(width.toFloat(), 800f), Size(480f, 820f), draft, gap, side = stand.side)
                assertFalse(window.overlaps(draft), what)
                assertTrue(window.width >= 383f && window.height == 772f, "$what: $window")
                assertTrue(window.left >= gap && window.right <= width - gap, what)
            }
        }
    }

    @Test
    fun theTimelineMovesNoFurtherThanNeeded() {
        // Three days at 740 dp: only the middle one has no room beside it. The hours stay in sight.
        assertEquals(listOf(0, 1, 0), (0..2).map { spot(740f, 3, it)!!.stand.shift })
        assertEquals(listOf(PopupSide.Right, PopupSide.Right, PopupSide.Left), (0..2).map { spot(740f, 3, it)!!.stand.side })
        // A week: the middle day needs to go one column further.
        assertTrue((0..6).all { abs(spot(740f, 7, it)!!.stand.shift) <= 1 })
        // Wide enough: nothing moves.
        for (slot in 0..6) assertEquals(0, spot(1600f, 7, slot)!!.stand.shift)
    }

    @Test
    fun aSwipeGoesOnAndAMovedWireframeKeepsTheWindowsSide() {
        assertEquals(-1, spot(740f, 3, 1, side = PopupSide.Right, heading = -1)!!.stand.shift)
        assertEquals(1, spot(740f, 3, 1, side = PopupSide.Left, heading = 1)!!.stand.shift)
        // Four days: the two in the middle have no room, and a swipe past them doesn't turn back halfway.
        assertEquals(listOf(-2, -1), listOf(1, 2).map { spot(730f, 4, it, side = PopupSide.Right, heading = -1)!!.stand.shift })
        assertEquals(listOf(1, 2), listOf(1, 2).map { spot(730f, 4, it, side = PopupSide.Left, heading = 1)!!.stand.shift })
        // Where there is room already, it stays.
        assertEquals(listOf(0, 0), listOf(0, 3).map { spot(730f, 4, it, heading = -1)!!.stand.shift })
        assertEquals(PopupSide.Left, spot(740f, 3, 1, side = PopupSide.Left)!!.stand.side)
        assertEquals(PopupSide.Right, spot(740f, 3, 1, side = PopupSide.Right)!!.stand.side)
    }

    @Test
    fun aDayThatATurnedScreenHasNoColumnForComesBack() {
        val days = days(1280f, 3)
        assertEquals(null, editorSpot(area(1280f), days, 4, 112f, canShift = true))
        assertEquals(2, editorSpot(area(1280f), days, 4, 112f, canShift = true, follow = true)!!.stand.shift)
    }

    @Test
    fun aPushedWindowGetsTheOtherSide() {
        val spot = spot(740f, 3, 0, side = PopupSide.Right)!!
        assertEquals(PopupSide.Right, spot.stand.side)
        val flipped = spot(740f, 3, 0, side = PopupSide.Left, flip = true)!!
        assertEquals(-2, flipped.stand.shift)
        assertEquals(spot.mirrored, flipped.stand)
        // In the day view the wireframe goes to the other end of the day.
        val day = spot(740f, 1, 0)!!
        assertEquals(0f, day.stand.lane.start)
        assertEquals(1f, day.mirrored!!.lane.endInclusive)
        assertEquals(0, day.mirrored!!.shift)
    }

    @Test
    fun whereNothingFitsAStripOfTheWireframeStaysFree() {
        // The smallest window on Windows, with a wireframe as tall as the day view.
        val draft = Rect(50f, 60f, 406f, 560f)
        val window = popupPlacement(Size(420f, 560f), Size(480f, 820f), draft, gap)
        assertTrue(window.left - draft.left >= 70f && window.width >= 240f, "$window")
    }

    @Test
    fun aWireframeOnItsWayDoesntThrowTheWindowAbout() {
        val window = Size(740f, 840f)
        val popup = Size(480f, 820f)
        var here = Rect(294f, 14f, 726f, 826f)
        val places = mutableListOf(here)
        for (x in 50..508) {
            val next = popupBesideMoving(window, popup, Rect(x.toFloat(), 300f, x + 228f, 400f), gap, here)
            if (next != here) places += next
            here = next
        }
        // It gives way while there is room, stays when there is none, and goes to the other side once.
        val lefts = places.map { it.left }
        assertEquals(1, lefts.zipWithNext().count { (a, b) -> abs(b - a) > 2f }, "$lefts")
        assertTrue(places.all { it.width >= 384f && it.height == 812f }, "$places")
        assertEquals(gap, here.left)
        assertEquals(812f, here.height)
    }

    @Test
    fun aPushWithoutRoomBeyondAsksForIt() {
        val draft = Rect(50f, 300f, 278f, 400f)
        fun drag(canMirror: Boolean) = PopupDrag(
            Size(740f, 840f), Size(480f, 820f), draft, gap, 96f, Rect(292f, 14f, 726f, 826f), PopupSide.Right, canMirror,
        )
        val stuck = drag(canMirror = false)
        stuck.moveTo(Offset(100f, 14f))
        assertFalse(stuck.crossed || stuck.wantsOtherSide)
        assertEquals(292f, stuck.rest().left)
        val drag = drag(canMirror = true)
        drag.moveTo(Offset(290f, 14f))
        assertFalse(drag.wantsOtherSide)
        drag.moveTo(Offset(100f, 14f))
        assertTrue(drag.wantsOtherSide)
    }
}
