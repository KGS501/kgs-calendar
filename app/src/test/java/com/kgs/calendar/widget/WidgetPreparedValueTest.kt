package com.kgs.calendar.widget

import com.kgs.calendar.widget.data.ReadCache
import com.kgs.calendar.widget.model.preparedWidgetValue
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class WidgetPreparedValueTest {
    @Test
    fun preparedValueAvoidsFallbackLoad() = runTest {
        var loads = 0

        val value = preparedWidgetValue("prepared") {
            loads += 1
            "loaded"
        }

        assertEquals("prepared", value)
        assertEquals(0, loads)
    }

    @Test
    fun absentPreparedValueLoadsExactlyOnce() = runTest {
        var loads = 0

        val value = preparedWidgetValue<String>(null) {
            loads += 1
            "loaded"
        }

        assertEquals("loaded", value)
        assertEquals(1, loads)
    }

    @Test
    fun identicalReadsAreSharedOnlyWithinTheCurrentBatch() = runTest {
        var loads = 0
        val batch = ReadCache<String, Int>()
        assertEquals(1, batch.get("agenda") { ++loads })
        assertEquals(1, batch.get("agenda") { ++loads })
        assertEquals(2, ReadCache<String, Int>().get("agenda") { ++loads })
    }
}
