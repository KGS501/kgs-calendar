package com.kgs.calendar.widget

import com.kgs.calendar.data.settings.WidgetWeekSpan
import com.kgs.calendar.time.*
import com.kgs.calendar.widget.model.WidgetMonthCandidate
import com.kgs.calendar.widget.model.WidgetMonthModel
import com.kgs.calendar.widget.model.WidgetMonthRenderSpec
import com.kgs.calendar.widget.model.WidgetRenderSettings
import com.kgs.calendar.widget.model.WidgetSize
import com.kgs.calendar.widget.model.WidgetWeekWindow
import com.kgs.calendar.widget.state.widgetMonthPageModelNamespace
import java.util.Locale
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetWeekWindowTest {
    private val anchor = LocalDate(2026, 12, 31)

    @Test
    fun fullMonthAndUnsupportedWeekCountsPreserveTheDefault() {
        for (count in listOf(null, 0, 1, 5, Int.MAX_VALUE)) {
            val span = WidgetWeekSpan.fromWeeks(count)
            assertEquals(WidgetWeekSpan.FullMonth, span)
            assertNull(WidgetWeekWindow.from(span, anchor, DayOfWeek.MONDAY))
        }
    }

    @Test
    fun weekStartsAndPagingCoverEveryDateExactlyOnce() {
        for (count in 2..4) {
            val span = WidgetWeekSpan.fromWeeks(count)
            for (day in DayOfWeek.entries) {
                val window = requireNotNull(WidgetWeekWindow.from(span, anchor, day))
                val next = requireNotNull(WidgetWeekWindow.from(span, anchor.plusWeeks(count), day))
                assertEquals(day, window.start.dayOfWeek)
                assertTrue(anchor in window.start..window.start.plusDays(6))
                assertEquals(count, window.rows)
                assertEquals(next.start, window.start.plusDays(7L * window.rows))
            }
        }
        val sunday = WidgetWeekWindow.from(WidgetWeekSpan.Two, anchor, DayOfWeek.SUNDAY)
        assertEquals(LocalDate(2026, 12, 27), sunday?.start)
    }

    @Test
    fun newYearShowsEventsAndTheirContinuationOnBothSides() {
        val month = YearMonth(2026, 12)
        val start = LocalDate(2026, 12, 28)
        val events = listOf(
            WidgetMonthCandidate("trip", "Trip", 1, 0L, anchor, anchor.plusDays(2), false),
            WidgetMonthCandidate("task", "Task", 2, 1L, anchor.plusDays(1), anchor.plusDays(1), false),
        )
        val layout = WidgetMonthModel.layout(month, start, 2, events, Locale.US)
        val page = WidgetMonthModel.page(month, start, 2, layout)
        assertEquals(14, page.cells.size)
        assertEquals(14, page.cells.count { it.inCurrentMonth })
        assertTrue(page.cells[3].items.single().continuesToNext)
        assertTrue(page.cells[4].items.single { it.id == "trip" }.continuesFromPrevious)
        assertEquals(2, page.cells[4].totalItemCount)
        assertTrue(page.showsToday(LocalDate(2027, 1, 10)))
        assertFalse(page.showsToday(LocalDate(2027, 1, 11)))
        assertEquals(start, page.openDate)
        assertEquals("Dec 2026–Jan 2027", page.title(Locale.US))
    }

    @Test
    fun cacheKeysOnlyChangeWithTheVisibleWeekRange() {
        fun key(span: WidgetWeekSpan, date: LocalDate) = widgetMonthPageModelNamespace(
            WidgetRenderSettings(weekWindow = WidgetWeekWindow.from(span, date, DayOfWeek.MONDAY)),
            "Europe/Berlin",
        )
        val initial = key(WidgetWeekSpan.Two, anchor)
        assertEquals(initial, key(WidgetWeekSpan.Two, anchor.plusDays(1)))
        assertNotEquals(initial, key(WidgetWeekSpan.Two, anchor.plusWeeks(1)))
        assertNotEquals(initial, key(WidgetWeekSpan.Three, anchor))
        assertNotEquals(initial, key(WidgetWeekSpan.FullMonth, anchor))
    }

    @Test
    fun compactWeeksGiveRowsTheAvailableSpace() {
        val size = WidgetSize(320, 320)
        val full = WidgetMonthRenderSpec.from(size, 6)
        for (rows in 2..4) {
            val spec = WidgetMonthRenderSpec.from(size, rows)
            assertEquals((320 - 67) / rows, spec.weekCellHeightDp)
            assertTrue(spec.weekCellHeightDp > full.weekCellHeightDp)
        }
    }
}
