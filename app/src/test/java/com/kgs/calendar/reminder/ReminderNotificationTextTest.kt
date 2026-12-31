package com.kgs.calendar.reminder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ReminderNotificationTextTest {
    @Test
    fun plainNotesKeepPlusAndPercentCharacters() {
        assertEquals("C++ review, 50% done", "C++ review, 50% done".reminderNotificationText())
        assertEquals("a+b=c", "  a+b=c \n".reminderNotificationText())
    }

    @Test
    fun htmlDataUrlIsDecodedAndFlattened() {
        assertEquals("Hello world", "data:text/html,%3Cb%3EHello%3C%2Fb%3E%20world".reminderNotificationText())
    }

    @Test
    fun blankNotesHaveNoText() {
        assertNull(" \n ".reminderNotificationText())
        assertNull(null.reminderNotificationText())
    }

    @Test
    fun oversizedPlainAndHtmlNotesAreTruncatedToSafeBinderLimit() {
        val giantPlain = "A".repeat(120_000).reminderNotificationText()
        assertNotNull(giantPlain)
        assertTrue(giantPlain!!.length <= MAX_REMINDER_BODY_CHARS)
        assertTrue(giantPlain.endsWith("…"))

        val giantHtml = ("data:text/html," + "<b>Note</b>%20".repeat(20_000)).reminderNotificationText()
        assertNotNull(giantHtml)
        assertTrue(giantHtml!!.length <= MAX_REMINDER_BODY_CHARS)
        assertTrue(giantHtml.startsWith("Note Note"))
    }
}
