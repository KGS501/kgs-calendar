package com.kgs.calendar.ui

import androidx.compose.ui.unit.IntRect
import com.kgs.calendar.data.local.entity.EventEntity
import com.kgs.calendar.domain.model.CalendarViewMode
import kotlinx.datetime.LocalDate
import org.jetbrains.skia.Bitmap
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** A card in front of others cuts them away along its edge, and the timeline shows in the gap. */
class TimelineCutoutTest {
    @get:Rule
    val onMainThread = OnMainThread()

    private val day = LocalDate(2026, 11, 5)
    private val pink = 0xFFD81B60.toInt()
    private val teal = 0xFF00897B.toInt()
    private val violet = 0xFF5E35B1.toInt()
    private val back = card("back", 1, 9, pink)

    private fun card(id: String, start: Int, end: Int, color: Int) = timedEvent(id, day, start, end, color, title = "")

    /** Several days, since a day alone has room for the cards side by side. */
    private fun draw(vararg events: EventEntity): Bitmap =
        TimelineScene(events.toList(), day, CalendarViewMode.ThreeDay).use { it.settle() }

    /** Beside each edge of [front] lies the timeline for the width of the gap, and then the card behind. */
    private fun assertGap(image: Bitmap, timeline: Bitmap, front: IntRect, behind: Int) {
        val x = front.center.x
        val y = front.center.y
        for ((beside, beyond) in listOf(
            (front.right to y) to (front.right + 2 to y),
            (x to front.top - 1) to (x to front.top - 3),
            (x to front.bottom) to (x to front.bottom + 2),
        )) {
            assertEquals(timeline.getColor(beside.first, beside.second), image.getColor(beside.first, beside.second), "At $beside")
            assertEquals(behind, image.getColor(beyond.first, beyond.second), "At $beyond")
        }
        // The gap follows the round corner: the card behind still reaches the corner of the front card's box.
        assertEquals(behind, image.getColor(front.right - 1, front.top))
        assertEquals(behind, image.getColor(front.right - 1, front.bottom - 1))
    }

    @Test
    fun theTimelineShowsBetweenACardAndTheOneBehindIt() {
        val timeline = draw()
        val both = draw(back, card("front", 4, 6, teal))
        val front = assertNotNull(both.boundsOf(teal))
        assertGap(both, timeline, front, pink)
        // The front card is as high as without another one behind it, and the one behind keeps its size.
        assertEquals(assertNotNull(draw(card("front", 4, 6, teal)).boundsOf(teal)).height, front.height)
        assertEquals(draw(back).boundsOf(pink), both.boundsOf(pink))
    }

    @Test
    fun eachCardOfAStackCutsAllBehindIt() {
        val timeline = draw()
        val stack = draw(back, card("middle", 3, 8, teal), card("front", 5, 7, violet))
        assertGap(stack, timeline, assertNotNull(stack.boundsOf(violet)), teal)
        val middle = assertNotNull(stack.boundsOf(teal))
        assertEquals(timeline.getColor(middle.center.x, middle.top - 1), stack.getColor(middle.center.x, middle.top - 1))
        assertEquals(pink, stack.getColor(middle.center.x, middle.top - 3))
    }

    @Test
    fun cardsThatOnlyMeetStayWhole() {
        fun assertSameAsAlone(image: Bitmap, color: Int, area: IntRect) {
            for (y in area.top + 12 until area.bottom - 12) for (x in area.left until area.right) {
                assertEquals(color, image.getColor(x, y), "At $x, $y")
            }
        }
        // Both start together over the long card, so they share its width, and neither cuts the other.
        val image = draw(back, card("a", 4, 6, teal), card("b", 4, 6, violet))
        val a = assertNotNull(image.boundsOf(teal))
        val b = assertNotNull(image.boundsOf(violet))
        assertSameAsAlone(image, teal, a)
        assertSameAsAlone(image, violet, b)
        assertTrue(minOf(kotlin.math.abs(a.right - b.left), kotlin.math.abs(b.right - a.left)) <= 1, "$a and $b")
    }

    @Test
    fun aSeeThroughCardShowsTheTimelineAndNotTheCardBehind() {
        val timeline = draw()
        val tentative = card("front", 4, 6, teal).copy(status = "TENTATIVE")
        val image = draw(back, tentative)
        val opaque = assertNotNull(draw(back, card("front", 4, 6, teal)).boundsOf(teal))
        for (y in opaque.top + 12 until opaque.bottom - 12) {
            assertEquals(timeline.getColor(opaque.center.x, y), image.getColor(opaque.center.x, y), "At $y")
        }
    }
}
