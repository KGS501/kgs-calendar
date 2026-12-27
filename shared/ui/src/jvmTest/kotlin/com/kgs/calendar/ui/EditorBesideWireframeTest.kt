package com.kgs.calendar.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import com.kgs.calendar.domain.model.CalendarViewMode
import com.kgs.calendar.ui.desktop.CalendarChrome
import com.kgs.calendar.ui.res.*
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** A new event's wireframe and its editor stand side by side, however small the screen is. */
class EditorBesideWireframeTest {
    @Test
    fun onAnUnfoldedPhone() = multiDay(700, 840)

    @Test
    fun onALargerUnfoldedPhone() = multiDay(740, 840)

    @Test
    fun onAnUprightTablet() = multiDay(800, 1280)

    @Test
    fun onATabletOnItsSide() = multiDay(1280, 800)

    @Test
    fun inASmallWindowOnWindows() = multiDay(900, 640, CalendarChrome.Desktop)

    /** Every column in turn: opens, moves and resizes the wireframe, takes it to the next day, and closes. */
    private fun multiDay(width: Int, height: Int, chrome: CalendarChrome = CalendarChrome.Mobile) =
        Tablet(width, height, chrome, demo = false).use { it.run {
            select(CalendarViewMode.ThreeDay)
            ui { viewModel.settings.setMultiDayCount(3) }
            settle()
            for (slot in 0..2) {
                val name = "beside-${width}x$height-$slot"
                open(column(slot, 3))
                // Where it opens is where it stays.
                frames(4)
                val opened = List(24) { frames(1); assertNotNull(window()) }
                assertTrue(opened.all { abs(it.left - opened.last().left) < 1f && it.width == opened.last().width }, "$name: $opened")
                shot("$name-opened")
                besideEachOther(name)
                // Up and down, longer and shorter.
                val body = wireframe()
                drag(body.center, Offset(0f, 150f - body.center.y)); settle(); besideEachOther("$name moved up")
                drag(handle("start"), Offset(0f, -120f)); settle(); besideEachOther("$name taller")
                drag(handle("end"), Offset(0f, height * 0.6f)); settle(); shot("$name-tall"); besideEachOther("$name much taller")
                // To the day before or after.
                val days = if (wireframe().center.x > timeline().center.x) -1 else 1
                val date = draftDate(3)
                drag(Offset(wireframe().center.x, wireframe().center.y), Offset(days * column(1, 3).left - days * column(0, 3).left, 0f))
                settle(); shot("$name-other-day")
                assertEquals(date + days, draftDate(3), "$name: not on the other day")
                besideEachOther("$name on the other day")
                val shown = viewModel.uiState.value.selectedDate
                closeEditor()
                assertEquals(shown, viewModel.uiState.value.selectedDate, "the timeline jumped")
            }
        } }

    @Test
    fun theDayViewGivesTheWireframePartOfItsColumn() {
        for ((width, height) in listOf(700 to 840, 730 to 757, 740 to 840, 800 to 1280, 1280 to 800)) Tablet(width, height, demo = false).use { it.run {
            select(CalendarViewMode.Day)
            settle()
            open(column(0, 1))
            if (width == 730) repeat(14) { shot("day-opening-$it") }
            settle(); shot("day-${width}x$height")
            besideEachOther("day $width")
            assertTrue(wireframe().left < timeline().left + 80f, "away from the hours")
            drag(handle("end"), Offset(0f, height * 0.7f)); settle()
            drag(handle("start"), Offset(0f, -height * 0.7f)); settle(); shot("day-${width}x$height-tall")
            besideEachOther("tall day $width")
            // Pushed over, the window gets the other side and the wireframe goes across.
            val before = assertNotNull(window())
            drag(Offset(before.center.x, before.top + 10f), Offset(-minOf(420f, width * 0.45f), 0f))
            settle(); shot("day-${width}x$height-pushed")
            besideEachOther("pushed day $width")
            assertTrue(assertNotNull(window()).center.x < wireframe().left, "the window is not on the left")
            closeEditor()
        } }
    }

    @Test
    fun aFixedWeekMovesAsideAndComesBack() {
        for ((width, height) in listOf(700 to 840, 740 to 840, 800 to 1280, 1280 to 800)) Tablet(width, height, demo = false).use { it.run {
            select(CalendarViewMode.ThreeDay)
            ui { viewModel.settings.setWeekViewEnabled(true); viewModel.settings.setFullWeekSwipeEnabled(true) }
            settle()
            val monday = viewModel.uiState.value.selectedDate
            // EditorSpotTest goes through every day at every width.
            for (slot in listOf(1, 3, 5)) {
                open(column(slot, 7))
                settle(); shot("week-${width}x$height-$slot")
                besideEachOther("week $width, day $slot")
                closeEditor()
                assertEquals(monday, viewModel.uiState.value.selectedDate)
                assertEquals(0, offsetOfSelectedDay(), "the week did not come back")
            }
        } }
    }

    /** Pushed to one side the window makes the week move. Pushed back it stays there, and the week comes back. */
    @Test
    fun theWindowStaysOnTheSideItWasPushedBackTo() = Tablet(937, 633, CalendarChrome.Desktop, demo = false).use { it.run {
        select(CalendarViewMode.ThreeDay)
        ui { viewModel.settings.setWeekViewEnabled(true); viewModel.settings.setFullWeekSwipeEnabled(true) }
        settle()
        open(column(2, 7))
        settle()
        besideEachOther("opened")
        fun push(by: Float) {
            val from = assertNotNull(window())
            drag(Offset(from.center.x, from.top + 10f), Offset(by, 0f))
            repeat(2) { settle() }
        }
        push(500f); shot("pushed-right")
        besideEachOther("pushed to the right")
        assertTrue(assertNotNull(window()).left > wireframe().right, "the window is not on the right")
        assertTrue(offsetOfSelectedDay() != 0, "the week had no need to move")
        push(-600f); shot("pushed-back")
        besideEachOther("pushed back")
        for (by in listOf(-60f, 60f)) {
            drag(wireframe().center, Offset(0f, by)); settle(); shot("pushed-back-moved$by")
            besideEachOther("moved by $by")
            assertTrue(assertNotNull(window()).right < wireframe().left, "the window went back to the right")
        }
        assertEquals(0, offsetOfSelectedDay(), "the week did not come back")
    } }

    @Test
    fun allDayWireframesToo() {
        for ((width, height) in listOf(700 to 840, 1280 to 800)) for (view in listOf(CalendarViewMode.Day, CalendarViewMode.ThreeDay)) {
            Tablet(width, height, demo = false).use { it.run {
                select(view)
                val count = if (view == CalendarViewMode.Day) 1 else 3
                ui { viewModel.settings.setMultiDayCount(3) }
                settle()
                val day = column(count / 2, count)
                tap(day.center.x, assertNotNull(tagged("timeline-all-day-overlay")).center.y)
                settle(); shot("all-day-$width-$view")
                val chip = assertNotNull(tagged("editor-wireframe-all-day"), "no all-day wireframe")
                val window = assertNotNull(window())
                assertTrue(!window.overlaps(chip), "$window covers $chip")
                assertTrue(window.width >= 384f && window.height > 500f, "$window")
            } }
        }
    }

    @Test
    fun besidePinnedColumnsAndAfterTurning() = Tablet(1280, 800, demo = false).use { it.run {
        select(CalendarViewMode.ThreeDay)
        ui { viewModel.settings.setMultiDayCount(3) }
        tap(Res.string.tasks)
        settle()
        tap(Res.string.desktop_pin_tasks)
        settle()
        for (slot in 0..2) {
            open(column(slot, 3))
            settle(); shot("pinned-$slot")
            besideEachOther("pinned $slot")
            closeEditor()
        }
        open(column(1, 3))
        settle()
        for ((width, height) in listOf(800 to 1280, 700 to 840, 1280 to 800, 740 to 840)) {
            resize(width, height)
            repeat(2) { settle() }
            shot("turned-${width}x$height")
            besideEachOther("turned to $width")
        }
    } }

    /** Upright the day view, sideways several days: both show the wireframe's day, wherever it is taken. */
    @Test
    fun turningBetweenTheDayViewAndSeveralDays() = Tablet(740, 840, demo = false).use { it.run {
        select(CalendarViewMode.Day)
        settle()
        resize(840, 740)
        repeat(2) { settle() }
        val count = viewModel.uiState.value.multiDayCount
        assertEquals(CalendarViewMode.ThreeDay, viewModel.uiState.value.selectedView)
        val first = viewModel.uiState.value.selectedDate
        open(column(count - 1, count))
        repeat(2) { settle() }
        shot("turning-sideways")
        besideEachOther("sideways")
        for (turn in 1..2) {
            resize(740, 840)
            repeat(2) { settle() }
            shot("turning-upright-$turn")
            assertEquals(CalendarViewMode.Day, viewModel.uiState.value.selectedView)
            assertEquals(count - 1, (viewModel.uiState.value.selectedDate.toEpochDays() - first.toEpochDays()).toInt(), "another day than the wireframe's")
            besideEachOther("upright")
            resize(840, 740)
            repeat(2) { settle() }
            besideEachOther("sideways again")
        }
    } }

    /** Pinned columns leave the calendar less than 400 dp. */
    @Test
    fun besideANarrowCalendar() {
        for (width in listOf(1000, 970)) for (view in listOf(CalendarViewMode.Day, CalendarViewMode.ThreeDay)) {
            Tablet(width, 757, CalendarChrome.Desktop, demo = false).use { it.run {
                select(CalendarViewMode.Day)
                ui { viewModel.settings.setMultiDayCount(3) }
                settle()
                tap(Res.string.tasks)
                settle()
                tap(Res.string.desktop_pin_tasks)
                settle()
                select(view)
                settle()
                val room = timeline().width
                assertTrue(room in 290f..400f, "the calendar is $room wide")
                val count = if (view == CalendarViewMode.Day) 1 else 3
                for (slot in 0 until count) {
                    open(column(slot, count))
                    settle(); shot("narrow-$width-$view-$slot")
                    besideEachOther("a calendar of $room, $view, day $slot")
                    closeEditor()
                }
            } }
        }
    }

    /** As small as the window on Windows gets, it can't have both side by side: the wireframe can still be moved. */
    @Test
    fun inTheSmallestWindowPartOfTheWireframeStaysFree() = Tablet(420, 560, CalendarChrome.Desktop, demo = false).use { it.run {
        for (view in listOf(CalendarViewMode.Day, CalendarViewMode.ThreeDay)) {
            select(view)
            settle()
            open(column(0, if (view == CalendarViewMode.Day) 1 else 3))
            settle(); shot("smallest-$view")
            for (tall in listOf(false, true)) {
                if (tall) {
                    drag(handle("end"), Offset(0f, 300f)); settle()
                    drag(wireframe().let { Offset(it.left + 30f, it.top.coerceAtLeast(150f) + 40f) }, Offset(0f, -200f)); settle()
                    shot("smallest-$view-tall")
                }
                val window = assertNotNull(window())
                val wireframe = wireframe()
                val covered = window.intersect(wireframe)
                assertTrue(covered.isEmpty || window.left - wireframe.left >= 60f || covered.height < wireframe.height - 60f, "$view, tall $tall: $window over $wireframe")
                assertTrue(window.width >= 240f && window.height >= 180f, "$window")
            }
            closeEditor()
        }
    } }

    /** The user swipes the wireframe's day into the middle, where there is no room for the window. */
    @Test
    fun aSwipeGoesOnWhereThereIsNoRoom() = Tablet(740, 840, demo = false).use { it.run {
        select(CalendarViewMode.ThreeDay)
        ui { viewModel.settings.setMultiDayCount(3) }
        settle()
        open(column(0, 3))
        settle()
        besideEachOther("before the swipe")
        val y = wireframe().bottom + 60f
        swipe(Offset(column(0, 3).left + 20f, y), Offset(column(0, 3).left + 20f + column(0, 3).width * 0.9f, y))
        repeat(2) { settle() }
        shot("swiped")
        besideEachOther("after the swipe")
        assertTrue(wireframe().left > assertNotNull(window()).right, "it went back instead")
    } }

    /** Of four days only the outer ones have room: a swipe by one day goes on to the other end, also back again. */
    @Test
    fun aSwipeByOneOfFourDaysDoesNotTurnBack() = Tablet(730, 757, demo = false).use { it.run {
        select(CalendarViewMode.ThreeDay)
        ui { viewModel.settings.setMultiDayCount(4) }
        settle()
        open(column(0, 4))
        settle()
        val day = draftDate(4)
        for ((from, to) in listOf(0 to 3, 3 to 0)) {
            val start = Offset(if (from == 0) column(0, 4).left + 10f else column(3, 4).right - 10f, wireframe().bottom + 60f)
            swipe(start, Offset(start.x + column(0, 4).width * if (from == 0) 0.9f else -0.9f, start.y))
            repeat(2) { settle() }
            shot("swiped-from-$from")
            besideEachOther("from column $from")
            assertTrue(wireframe().center.x in column(to, 4).let { c -> c.left..c.right }, "not in column $to")
            assertEquals(day, draftDate(4), "the event was moved")
        }
    } }

    private fun Tablet.timeline() = assertNotNull(tagged("timeline-gesture-surface"))

    private fun Tablet.column(slot: Int, count: Int): Rect = timeline().let { all ->
        val left = all.left + TimeSidebarWidth.value
        val step = (all.right - left) / count
        Rect(left + slot * step, all.top, left + (slot + 1) * step, all.bottom)
    }

    private fun Tablet.open(day: Rect) {
        tap(day.center.x, day.top + day.height * 0.55f)
        frames(1)
    }

    private fun Tablet.wireframe() = assertNotNull(tagged(Body) ?: run { shot("missing"); null }, "no wireframe")

    private fun Tablet.handle(which: String) = assertNotNull(tagged("editor-wireframe-$which-handle")).center

    private fun Tablet.draftDate(count: Int): Int =
        viewModel.uiState.value.selectedDate.toEpochDays().toInt() + (0 until count).first { wireframe().center.x in column(it, count).let { c -> c.left..c.right } }

    private fun Tablet.drag(from: Offset, by: Offset) {
        press(from)
        for (step in 1..16) {
            moveTo(from + by * (step / 16f))
            frames(1)
        }
        frames(4)
        release(from + by)
    }

    private fun Tablet.closeEditor() {
        tap(Res.string.close)
        repeat(2) { settle() }
        assertEquals(null, window(), "still open")
    }

    private fun Tablet.besideEachOther(what: String) {
        val window = assertNotNull(window(), "$what: no window")
        val wireframe = wireframe()
        val parts = listOfNotNull(wireframe, tagged("editor-wireframe-start-handle"), tagged("editor-wireframe-end-handle"))
        val timeline = timeline()
        assertTrue(parts.none { it.overlaps(window) }, "$what: $window covers $parts")
        assertTrue(wireframe.left >= timeline.left && wireframe.right <= timeline.right && wireframe.width >= 40f, "$what: $wireframe is off the screen")
        assertTrue(window.width >= 384f - 1f && window.height >= minOf(timeline.height * 0.8f, 800f), "$what: $window is too small")
        assertTrue(window.left >= 13f && window.top >= 13f, "$what: $window")
    }

    private companion object {
        const val Body = "editor-wireframe-body"
    }
}
