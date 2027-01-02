package com.kgs.calendar.ui

import androidx.compose.ui.geometry.Offset
import com.kgs.calendar.domain.model.CalendarViewMode
import com.kgs.calendar.time.atDay
import com.kgs.calendar.time.from
import com.kgs.calendar.time.now
import com.kgs.calendar.time.plusMonths
import com.kgs.calendar.ui.desktop.CalendarChrome
import com.kgs.calendar.ui.res.*
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The day that the other views and the small calendar show follows the month view, wherever it is scrolled. */
class MonthScrollTest {
    private val today = LocalDate.now()

    private fun monthView(test: Tablet.() -> Unit) = Tablet(1280, 800, CalendarChrome.Desktop, demo = false, prepare = {
        setSelectedView(CalendarViewMode.Month)
        setSelectedDate(today)
    }).use { it.test() }

    private fun Tablet.selected() = ui { viewModel.uiState.value.selectedDate }

    /** Scrolls by this many pixels, without a throw at the end. */
    private fun Tablet.scroll(pixels: Float) {
        swipe(Offset(800f, 440f + pixels / 2), Offset(800f, 440f - pixels / 2), rest = 8)
        settle()
    }

    private fun month(later: Int) = YearMonth.from(today).plusMonths(later.toLong())

    /** Whether this month is the first one in the view, seen from its name above the days. */
    private fun Tablet.assertAtTop(month: YearMonth) {
        val name = java.time.LocalDate.of(month.year, month.month.ordinal + 1, 1).format(java.time.format.DateTimeFormatter.ofPattern("MMMM", locale))
        assertTrue(where(name).top < 160f, "$name is at ${where(name)}")
    }

    /** Going back to the month that it was opened in left the month after it selected. */
    @Test
    fun scrollingBackSelectsTheMonthThatIsShown() = monthView {
        // A little into the month, so that the way back ends in it and not just above.
        scroll(160f)
        assertEquals(today, selected())
        val selected = mutableListOf(selected())
        repeat(5) { scroll(440f); selected += selected() }
        val furthest = YearMonth.from(selected.last())
        assertTrue(furthest >= month(2), "didn't scroll: $selected")
        assertEquals(furthest.atDay(1), selected.last())
        repeat(5) { scroll(-440f); selected += selected() }
        assertEquals(today, selected(), "$selected")
    }

    /** The months on the way selected their first day, and the last one of them stayed. */
    @Test
    fun aChosenDayStaysSelectedWhenTheMonthIsReached() = monthView {
        tap(Res.string.desktop_next)
        repeat(2) { settle() }
        val later = selected()
        assertEquals(today.plusMonths(1), later)
        assertAtTop(month(1))
        repeat(5) { tap(Res.string.desktop_next); repeat(2) { settle() } }
        assertEquals(month(6), YearMonth.from(selected()))
        tap(Res.string.today)
        repeat(2) { settle() }
        assertEquals(today, selected())
        assertAtTop(month(0))
    }

    @Test
    fun scrollingEndsAJump() = monthView {
        repeat(3) { tap(Res.string.desktop_next); repeat(2) { settle() } }
        tap(Res.string.today)
        frames(6)
        scroll(120f)
        val stopped = selected()
        assertTrue(YearMonth.from(stopped) > month(0), "the jump went on to $stopped")
        // The same jump again.
        tap(Res.string.today)
        repeat(2) { settle() }
        assertEquals(today, selected())
        assertAtTop(month(0))
    }
}
