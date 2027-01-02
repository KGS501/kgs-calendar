package com.kgs.calendar.ui

import androidx.compose.ui.graphics.Color
import com.kgs.calendar.data.local.entity.EventEntity
import kotlin.test.Test
import kotlin.test.assertEquals

class EventCardVisualsTest {
    private fun event(status: String?, color: Long = 0xFF186A5B) = EventEntity(
        uid = "e", collectionHref = "c", resourceHref = "r", title = "Event", description = null, location = null,
        startsAtMillis = 0, endsAtMillis = 1, allDay = false, recurrenceRule = null, isRecurring = false,
        status = status, color = color.toInt(),
    )

    private fun text(event: EventEntity, dark: Boolean, muted: Boolean = false) =
        event.cardVisuals(muted, darkPalette = dark).contentColor.copy(alpha = 1f)

    @Test
    fun seeThroughCardsUseLightTextInDarkMode() {
        val darkText = Color(0xFF1C1A18)
        assertEquals(Color.White, text(event("CANCELLED"), dark = true))
        assertEquals(Color.White, text(event(null), dark = true, muted = true))
        assertEquals(darkText, text(event("CANCELLED"), dark = false))
        // A pale colour stays light enough for dark text, even on the dark background.
        assertEquals(darkText, text(event(null, color = 0xFFF6E58D), dark = true, muted = true))
        assertEquals(darkText, text(event(null, color = 0xFFF6E58D), dark = true))
    }
}
