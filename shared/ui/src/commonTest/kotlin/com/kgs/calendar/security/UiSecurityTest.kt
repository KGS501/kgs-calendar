package com.kgs.calendar.security

import com.kgs.calendar.data.settings.inSafeRange
import com.kgs.calendar.json.JSONObject
import com.kgs.calendar.navigation.CalendarLaunchAction
import com.kgs.calendar.navigation.CalendarLaunchTarget
import com.kgs.calendar.navigation.SharedEventDraft
import com.kgs.calendar.navigation.externalCalendarLaunchDate
import com.kgs.calendar.navigation.htmlToPlainText
import com.kgs.calendar.reminder.MAX_REMINDER_BODY_CHARS
import com.kgs.calendar.reminder.reminderPlainText
import com.kgs.calendar.time.monotonicNanos
import com.kgs.calendar.ui.LinkableTextPattern
import com.kgs.calendar.ui.cleanCalendarDisplayText
import com.kgs.calendar.ui.editorSchedule
import com.kgs.calendar.ui.shell.newEventSchedule
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

class UiSecurityTest {
    @Test
    fun calendarLaunchTargetRejectsOutOfRangeDates() {
        fun encodedWithDate(rawDate: String): String = JSONObject()
            .put("version", 1)
            .put("action", CalendarLaunchAction.OpenDate.wireName)
            .put("date", rawDate)
            .toString()

        assertNull(CalendarLaunchTarget.decode(encodedWithDate("+999999999-12-31")))
        assertNull(CalendarLaunchTarget.decode(encodedWithDate("-999999999-01-01")))
        assertNull(CalendarLaunchTarget.decode(encodedWithDate("0000-01-01")))
        assertNull(CalendarLaunchTarget.decode(encodedWithDate("9999-12-31")))

        assertEquals(
            LocalDate(1, 1, 1),
            CalendarLaunchTarget.decode(encodedWithDate("0001-01-01"))?.date,
        )
        assertEquals(
            LocalDate(9990, 12, 31),
            CalendarLaunchTarget.decode(encodedWithDate("9990-12-31"))?.date,
        )
        assertEquals(
            LocalDate(2026, 7, 9),
            CalendarLaunchTarget.decode(encodedWithDate("2026-07-09"))?.date,
        )
    }

    @Test
    fun externalCalendarLaunchAndScheduleRejectExtremeEpochMillis() {
        val validMillis = Instant.parse("2026-08-21T14:30:00Z").toEpochMilliseconds()
        assertEquals(
            LocalDate(2026, 8, 21),
            externalCalendarLaunchDate(
                action = "android.intent.action.VIEW",
                uriValue = "content://com.android.calendar/time/$validMillis",
                beginTimeMillis = null,
                zoneId = TimeZone.UTC,
            ),
        )
        assertNull(
            externalCalendarLaunchDate(
                action = "android.intent.action.VIEW",
                uriValue = "content://com.android.calendar/time/${Long.MAX_VALUE}",
                beginTimeMillis = null,
                zoneId = TimeZone.UTC,
            ),
        )
        assertNull(
            externalCalendarLaunchDate(
                action = "android.intent.action.VIEW",
                uriValue = "content://com.android.calendar/time/${Long.MIN_VALUE}",
                beginTimeMillis = null,
                zoneId = TimeZone.UTC,
            ),
        )
        assertNull(
            externalCalendarLaunchDate(
                action = "android.intent.action.VIEW",
                uriValue = "content://com.android.calendar/events/1",
                beginTimeMillis = Long.MAX_VALUE,
                zoneId = TimeZone.UTC,
            ),
        )

        val fallbackDate = LocalDate(2026, 8, 21)
        val fallbackTime = LocalTime(9, 0)
        val expectedFallback = newEventSchedule(fallbackDate, fallbackTime, 60)
        val maxBeginSchedule = SharedEventDraft("T", "N", beginTimeMillis = Long.MAX_VALUE)
            .editorSchedule(fallbackDate, fallbackTime, 60, TimeZone.UTC)
        assertEquals(expectedFallback, maxBeginSchedule)

        val minBeginSchedule = SharedEventDraft("T", "N", beginTimeMillis = Long.MIN_VALUE)
            .editorSchedule(fallbackDate, fallbackTime, 60, TimeZone.UTC)
        assertEquals(expectedFallback, minBeginSchedule)

        val maxEndSchedule = SharedEventDraft("T", "N", beginTimeMillis = validMillis, endTimeMillis = Long.MAX_VALUE)
            .editorSchedule(fallbackDate, fallbackTime, 60, TimeZone.UTC)
        assertEquals("2026-08-21", maxEndSchedule.startDateText)
        assertEquals("14:30", maxEndSchedule.startTimeText)
        assertEquals("15:30", maxEndSchedule.endTimeText)

        assertNull(LocalDate(0, 12, 31).inSafeRange())
        assertNull(LocalDate(9991, 1, 1).inSafeRange())
        assertNotNull(LocalDate(2026, 8, 21).inSafeRange())
    }

    @Test
    fun htmlStrippingAndLinkPatternRunInLinearTimeOnPathologicalInputs() {
        assertEquals("Hello\nWorld & friends", "<b>Hello</b><br>World &amp; friends".cleanCalendarDisplayText())

        val startNanos = monotonicNanos()
        assertEquals("", ("<".repeat(40_000) + ">").cleanCalendarDisplayText())
        val unclosedDisplay = ("<".repeat(40_000) + "keep").cleanCalendarDisplayText()
        assertTrue(unclosedDisplay.endsWith("keep"))

        assertEquals("Agenda", htmlToPlainText("<head>".repeat(20_000) + "<p>Agenda</p>"))
        assertTrue(htmlToPlainText("<!--".repeat(20_000) + "Body").endsWith("Body"))
        assertEquals("After", htmlToPlainText("<a " + "<".repeat(40_000) + ">After"))
        assertEquals(59_999, htmlToPlainText("<a ".repeat(20_000)).length)

        val matched = LinkableTextPattern
            .findAll("Visit https://example.com/a or www.example.org or alice.smith+tag@example.co.uk now")
            .map { it.value }
            .toList()
        assertEquals(
            listOf("https://example.com/a", "www.example.org", "alice.smith+tag@example.co.uk"),
            matched,
        )
        assertEquals(emptyList(), LinkableTextPattern.findAll("a".repeat(50_000)).toList())
        assertEquals(emptyList(), LinkableTextPattern.findAll("a@" + "a.".repeat(10_000) + "!").toList())

        val elapsedMs = (monotonicNanos() - startNanos) / 1_000_000L
        assertTrue(elapsedMs < 2_000L, "Expected linear runtime (< 2000ms), took ${elapsedMs}ms")
    }

    @Test
    fun reminderPlainTextCapsHugeNotes() {
        val giantPlain = "X".repeat(120_000).reminderPlainText()
        assertNotNull(giantPlain)
        assertTrue(giantPlain.length <= MAX_REMINDER_BODY_CHARS)
        assertTrue(giantPlain.endsWith("…"))

        val giantHtml = ("data:text/html," + "<p>Row</p>".repeat(20_000)).reminderPlainText()
        assertNotNull(giantHtml)
        assertTrue(giantHtml.length <= MAX_REMINDER_BODY_CHARS)
    }
}
