package com.kgs.calendar.ui

import androidx.compose.ui.geometry.Offset
import com.kgs.calendar.domain.model.CalendarViewMode
import com.kgs.calendar.ui.desktop.CalendarChrome
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.Rule

class TimelineRenderingTest {
    @get:Rule
    val onMainThread = OnMainThread()

    private val monday = LocalDate(2026, 11, 2)
    private val thursday = LocalDate(2026, 11, 5)
    private val pink = 0xFFD81B60.toInt()
    private val teal = 0xFF00897B.toInt()
    private val todayColor = 0xFF2563A8.toInt()
    private val events = listOf(
        timedEvent("thursday", thursday, 2, 5, pink, title = ""),
        timedEvent("friday", LocalDate(2026, 11, 6), 6, 9, teal, title = ""),
    )

    @Test
    fun tappingADateMorphsWithoutFadingEvents() {
        for (chrome in CalendarChrome.entries) TimelineScene(events, monday, chrome = chrome).use { scene ->
            val week = assertNotNull(scene.settle().boundsOf(pink))
            scene.click(Offset(week.center.x.toFloat(), 20f))
            val day = scene.assertCardGrows(week.width)
            assertEquals(CalendarViewMode.Day, scene.state.selectedView)
            assertEquals(thursday, scene.state.selectedDate)

            scene.click(Offset(day.center.x.toFloat(), 20f))
            scene.assertCardShrinks(day.width)
            assertEquals(week, scene.settle().boundsOf(pink))
        }
    }

    @Test
    fun switchingTheViewIsTheSameMorph() {
        for (chrome in CalendarChrome.entries) TimelineScene(events, thursday, chrome = chrome).use { scene ->
            val week = assertNotNull(scene.settle().boundsOf(pink))
            scene.state = scene.state.copy(selectedView = CalendarViewMode.Day)
            val day = scene.assertCardGrows(week.width)
            assertEquals(thursday, scene.state.selectedDate)
            scene.state = scene.state.copy(selectedView = CalendarViewMode.ThreeDay)
            scene.assertCardShrinks(day.width)
            assertEquals(week, scene.settle().boundsOf(pink))
            assertEquals(thursday, scene.state.selectedDate)
        }
    }

    /** The later one lies over the earlier one in the week, and beside it in the day. They part and meet without a jump. */
    @Test
    fun overlappingEventsPartInTheDayView() {
        val overlapping = listOf(
            timedEvent("long", thursday, 1, 8, pink, title = ""),
            timedEvent("short", thursday, 3, 5, teal, title = ""),
        )
        for (chrome in CalendarChrome.entries) TimelineScene(overlapping, thursday, chrome = chrome).use { scene ->
            fun cards(bitmap: org.jetbrains.skia.Bitmap) = assertNotNull(bitmap.boundsOf(pink)) to assertNotNull(bitmap.boundsOf(teal))
            val (long, short) = cards(scene.settle())
            assertTrue(short.left < long.right, "not over each other in the week")
            fun play(view: CalendarViewMode, from: androidx.compose.ui.unit.IntRect): androidx.compose.ui.unit.IntRect {
                scene.state = scene.state.copy(selectedView = view)
                var card = from
                repeat(45) {
                    val next = cards(scene.frame()).second
                    assertTrue(abs(next.left - card.left) < 130 && abs(next.right - card.right) < 130, "$chrome, $view: from $card to $next")
                    card = next
                }
                return cards(scene.settle()).second
            }
            play(CalendarViewMode.Day, short)
            val (dayLong, dayShort) = cards(scene.settle())
            assertTrue(dayLong.right <= dayShort.left, "$chrome: $dayLong and $dayShort are not side by side")
            assertEquals(dayLong.width.toFloat(), dayShort.width.toFloat(), 4f)
            assertEquals(short, play(CalendarViewMode.ThreeDay, dayShort))
        }
    }

    @Test
    fun aMorphCanBeTurnedAround() = TimelineScene(events, thursday).use { scene ->
        val week = assertNotNull(scene.settle().boundsOf(pink))
        scene.state = scene.state.copy(selectedView = CalendarViewMode.Day)
        val half = assertNotNull(scene.settle(12).boundsOf(pink))
        assertTrue(half.width > week.width)
        scene.state = scene.state.copy(selectedView = CalendarViewMode.ThreeDay)
        var width = half.width
        repeat(40) {
            val next = assertNotNull(scene.frame().boundsOf(pink)).width
            assertTrue(abs(next - width) < 260, "The card jumps from $width to $next")
            width = next
        }
        assertEquals(week, scene.settle().boundsOf(pink))
        assertEquals(CalendarViewMode.ThreeDay, scene.state.selectedView)
    }

    /** On a phone the date is smaller in the week than in the day: it grows and shrinks with the columns. */
    @Test
    fun theDateChangesItsSizeSteadily() {
        val today = java.time.LocalDate.now().let { LocalDate(it.year, it.monthValue, it.dayOfMonth) }
        TimelineScene(emptyList(), today, chrome = CalendarChrome.Mobile, width = 360, landscape = false).use { scene ->
            // The weekday and the circle, both in this colour.
            fun date(bitmap: org.jetbrains.skia.Bitmap) = assertNotNull(bitmap.boundsOf(todayColor, untilY = 80, off = 24))
            fun assertSteady(view: CalendarViewMode, inOrder: (Int, Int) -> Boolean) {
                scene.state = scene.state.copy(selectedView = view)
                var before = date(scene.frame())
                repeat(45) { index ->
                    val now = date(scene.frame())
                    assertTrue(inOrder(before.height, now.height), "Frame $index goes from $before to $now")
                    // Each edge for itself: text is drawn in whole pixels, and both can move in one frame.
                    assertTrue(
                        abs(before.top - now.top) <= 2 && abs(before.bottom - now.bottom) <= 2,
                        "The date jumps in frame $index from $before to $now",
                    )
                    before = now
                }
            }
            val week = date(scene.settle())
            assertSteady(CalendarViewMode.Day) { before, now -> now >= before - 1 }
            assertTrue(date(scene.settle()).height >= week.height + 8, "The date is as small in the day as in the week")
            assertSteady(CalendarViewMode.ThreeDay) { before, now -> now <= before + 1 }
            assertEquals(week, date(scene.settle()))
        }
    }

    private fun TimelineScene.assertCardGrows(from: Int) = assertSteadyCard(from) { before, now -> now >= before - 1 }

    private fun TimelineScene.assertCardShrinks(from: Int) = assertSteadyCard(from) { before, now -> now <= before + 1 }

    /** The card is there in its exact colour in every frame, in one place, and its width only goes one way. */
    private fun TimelineScene.assertSteadyCard(from: Int, inOrder: (Int, Int) -> Boolean): androidx.compose.ui.unit.IntRect {
        var width = from
        var top: Int? = null
        val widths = mutableListOf<Int>()
        repeat(45) { index ->
            val card = assertNotNull(frame().boundsOf(pink), "The card fades in frame $index")
            assertTrue(inOrder(width, card.width), "Frame $index goes from $width to ${card.width}")
            assertEquals(top ?: card.top, card.top, "The card jumps in frame $index")
            top = card.top
            width = card.width
            widths += width
        }
        assertTrue(widths.distinct().size > 10, "No animation: $widths")
        return assertNotNull(settle().boundsOf(pink))
    }

    @Test
    fun aDraftCanBeTallerThanTheScreen() {
        val draft = DraftEventSelection(thursday, LocalTime(2, 0), LocalTime(3, 0), color = pink)
        TimelineScene(emptyList(), thursday, CalendarViewMode.Day, draft).use { scene ->
            val frame = assertNotNull(scene.settle().boundsOf(pink))
            // The handle in the bottom right corner, held at the lower edge of the grid.
            val handle = Offset(frame.right - 6f, frame.bottom - 8f)
            scene.press(handle)
            scene.move(handle + Offset(0f, 30f))
            scene.frame()
            scene.move(Offset(handle.x, 799f))
            scene.settle(20)
            assertTrue(scene.scroll.value > 0, "The grid does not scroll along")
            scene.settle(200)
            assertEquals(LocalTime(23, 59), scene.draft?.end)
            assertEquals(LocalTime(2, 0), scene.draft?.start)
            assertEquals(scene.scroll.maxValue, scene.scroll.value)
            scene.release(Offset(handle.x, 799f))
            // 22 hours are taller than the screen: its sides reach from the top of the grid to the bottom.
            val tall = assertNotNull(scene.settle().boundsOf(pink))
            assertTrue(tall.height > 600, "The frame ends at $tall")
        }
    }
}
