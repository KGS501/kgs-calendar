package com.kgs.calendar.domain.model

import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class DayAfterWeekTest {
    private val monday = LocalDate(2026, 12, 28)
    private fun open(before: LocalDate?, today: LocalDate) = dayAfterWeek(monday, before, today)

    @Test
    fun theDayFromBeforeComesFirst() {
        assertEquals(LocalDate(2026, 12, 29), open(before = LocalDate(2026, 12, 29), today = LocalDate(2026, 12, 30)))
        assertEquals(LocalDate(2027, 1, 3), open(before = LocalDate(2027, 1, 3), today = LocalDate(2026, 12, 27)))
    }

    @Test
    fun todayComesNext() {
        assertEquals(LocalDate(2026, 12, 30), open(before = null, today = LocalDate(2026, 12, 30)))
        assertEquals(LocalDate(2026, 12, 30), open(before = LocalDate(2026, 12, 27), today = LocalDate(2026, 12, 30)))
    }

    @Test
    fun anotherWeekOpensItsFirstDay() {
        assertEquals(monday, open(before = LocalDate(2026, 12, 27), today = LocalDate(2027, 1, 4)))
        assertEquals(monday, open(before = null, today = LocalDate(2026, 12, 27)))
    }
}
