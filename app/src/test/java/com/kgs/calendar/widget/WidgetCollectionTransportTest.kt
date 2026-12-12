package com.kgs.calendar.widget

import com.kgs.calendar.widget.model.usesCollectionList
import org.junit.Assert.assertEquals
import org.junit.Test

class WidgetCollectionTransportTest {
    @Test
    fun onlyListWidgetsRequestACollectionSnapshot() {
        assertEquals(
            setOf(KgsWidgetKind.Agenda, KgsWidgetKind.Tasks, KgsWidgetKind.Multi),
            KgsWidgetKind.entries.filter { it.usesCollectionList }.toSet(),
        )
    }
}
