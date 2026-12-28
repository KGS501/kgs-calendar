package com.kgs.calendar.ui

import androidx.compose.ui.geometry.Offset
import com.kgs.calendar.domain.model.CalendarViewMode
import com.kgs.calendar.time.minusDays
import com.kgs.calendar.time.plusDays
import kotlinx.datetime.LocalDate
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals

/** The timeline moves by itself to a day that was chosen elsewhere, and to nothing else. */
class DayMoveTest {
    @get:Rule
    val onMainThread = OnMainThread()

    private val today = LocalDate(2026, 12, 28)

    /**
     * Another number of days makes the days wider or narrower while the timeline is on its way. A width that is a
     * multiple of both numbers is the special case: the days then fill it as before, and nothing else changes.
     */
    @Test
    fun anotherNumberOfDaysDoesNotLeadToAnotherDay() {
        val problems = mutableListOf<String>()
        for (width in listOf(1201, 1204)) for (millis in listOf(16L, 700L)) for (datesLead in -1..1) {
            TimelineScene(emptyList(), today, width = width).use { scene ->
                scene.state = scene.state.copy(weekViewEnabled = false, fullWeekSwipeEnabled = false, multiDayCount = 3)
                scene.settle(5).close()
                scene.frameMillis = millis
                val chosen = today.minusDays(4)
                if (datesLead < 0) {
                    scene.state = scene.state.copy(multiDayCount = 6)
                    scene.frame().close()
                }
                scene.state = scene.state.copy(selectedDate = chosen)
                if (datesLead > 0) scene.frame().close()
                scene.state = scene.state.copy(multiDayCount = 6)
                scene.settle(if (millis > 100) 6 else 50).close()
                val shown = scene.state.selectedDate
                if (shown != chosen) problems += "$width px, $millis ms a frame, the date $datesLead frames before the number of days: $shown and not $chosen"
            }
        }
        assertEquals(emptyList(), problems)
    }

    /** The saved view may be there before the saved day: the zoom to it must not choose the day it began on. */
    @Test
    fun theOneDayViewStartsOnTheSavedDay() {
        val problems = mutableListOf<String>()
        for (dayLater in 0..3) TimelineScene(emptyList(), today).use { scene ->
            scene.startScreenShown = true
            scene.settle(3).close()
            val saved = today.minusDays(4)
            scene.state = scene.state.copy(selectedView = CalendarViewMode.Day)
            repeat(dayLater) { scene.frame().close() }
            scene.state = scene.state.copy(selectedDate = saved)
            scene.settle(5).close()
            scene.startScreenShown = false
            scene.settle().close()
            val shown = scene.state.selectedDate
            if (shown != saved) problems += "$dayLater frames after the view: $shown and not $saved"
        }
        assertEquals(emptyList(), problems)
    }

    /** A day chosen while the days zoom counts, and not the one the zoom would have ended on. */
    @Test
    fun aDayChosenDuringAZoomIsKept() {
        val problems = mutableListOf<String>()
        for (week in listOf(false, true)) for (from in listOf(CalendarViewMode.Day, CalendarViewMode.ThreeDay)) for (days in listOf(2, -20)) {
            for (frame in listOf(1, 18, 26)) TimelineScene(emptyList(), today, view = from).use { scene ->
                scene.state = scene.state.copy(weekViewEnabled = week, fullWeekSwipeEnabled = week)
                scene.settle(5).close()
                val to = if (from == CalendarViewMode.Day) CalendarViewMode.ThreeDay else CalendarViewMode.Day
                scene.state = scene.state.copy(selectedView = to)
                repeat(frame) { scene.render() }
                val chosen = today.plusDays(days.toLong())
                scene.state = scene.state.copy(selectedDate = chosen)
                repeat(80) { scene.render() }
                val case = "week $week, to $to, $days days in frame $frame"
                if (scene.state.selectedDate != chosen) problems += "$case: ${scene.state.selectedDate} and not $chosen"
                if (scene.offsetOfSelectedDay() != 0) problems += "$case: it is at ${scene.offsetOfSelectedDay()}"
            }
        }
        assertEquals(emptyList(), problems)
    }

    /** The day a zoom has just opened wasn't chosen by anyone: turned around, it leads back to the days from before. */
    @Test
    fun aZoomTurnedAroundAtItsEndLeadsBack() {
        val problems = mutableListOf<String>()
        for (later in 0..3) TimelineScene(emptyList(), today).use { scene ->
            scene.state = scene.state.copy(weekViewEnabled = false, fullWeekSwipeEnabled = false)
            scene.settle(40).close()
            val header = Offset(620f, 24f)
            scene.click(header)
            var frames = 0
            while (scene.state.selectedDate == today && frames++ < 60) scene.render()
            assertEquals(today.plusDays(1), scene.state.selectedDate)
            repeat(later) { scene.render() }
            scene.click(header)
            val places = List(80) { scene.render(); scene.offsetOfSelectedDay() }.distinct()
            // A zoom that was over already begins anew and stays on the opened day.
            val stayed = later > 0 && places == listOf(0)
            if (!stayed && (scene.state.selectedDate != today || places.last() != 0)) {
                problems += "$later frames later: ${scene.state.selectedDate}, moved over $places"
            }
        }
        assertEquals(emptyList(), problems)
    }
}
