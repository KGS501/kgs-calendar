package com.kgs.calendar.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PeekLimitTest {
    // Ten rows of 40 px, one after the other, starting below 8 px of padding.
    private val rows = (0 until 10).map { (it * 40f) to (it * 40f + 40f) }

    @Test
    fun aListThatFitsKeepsItsHeight() {
        assertEquals(500, peekLimit(rows.take(5), 500, 8f))
    }

    @Test
    fun aCutThroughTheMiddleOfARowStays() {
        // 8 + 3 * 40 = 128 is row 3's top; 148 shows half of it.
        assertEquals(148, peekLimit(rows, 148, 8f))
    }

    @Test
    fun aCutOnARowEdgeMovesIntoTheRowAbove() {
        // 168 ends exactly after row 3: the list would look finished.
        val limit = peekLimit(rows, 168, 8f)
        assertTrue(limit < 168)
        val row = rows[3]
        val shown = (limit - 8f - row.first) / (row.second - row.first)
        assertTrue(shown in 0.35f..0.75f, "cut at $shown of the last visible row")
    }

    @Test
    fun aCutJustIntoARowMovesUp() {
        // 172 shows only 4 px of row 4.
        val limit = peekLimit(rows, 172, 8f)
        assertTrue(limit < 168)
    }

    @Test
    fun noRowsKeepsTheLimit() {
        assertEquals(300, peekLimit(emptyList(), 300, 8f))
    }
}
