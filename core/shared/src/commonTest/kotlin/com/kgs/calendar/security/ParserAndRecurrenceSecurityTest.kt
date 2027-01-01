package com.kgs.calendar.security

import com.kgs.calendar.data.export.CalendarExport
import com.kgs.calendar.data.ical.EventRecurrenceOverride
import com.kgs.calendar.data.ical.IcalCodec
import com.kgs.calendar.data.ical.IcsEventReader
import com.kgs.calendar.data.ical.RecurrenceOverrideCodec
import com.kgs.calendar.data.local.entity.EventEntity
import com.kgs.calendar.data.local.entity.TaskEntity
import com.kgs.calendar.data.recurrence.RRule
import com.kgs.calendar.data.recurrence.RecurrenceBudgetExceededException
import com.kgs.calendar.data.recurrence.RecurrenceExpander
import com.kgs.calendar.domain.model.Attendee
import com.kgs.calendar.domain.model.Organizer
import com.kgs.calendar.domain.model.ParticipantJson
import com.kgs.calendar.domain.task.TaskParentLookup
import com.kgs.calendar.domain.task.treeParents
import com.kgs.calendar.domain.task.withoutHiddenClosedSubtasks
import com.kgs.calendar.json.JSONArray
import com.kgs.calendar.json.JSONException
import com.kgs.calendar.json.JSONObject
import com.kgs.calendar.platform.XmlElement
import com.kgs.calendar.platform.XmlParseException
import com.kgs.calendar.platform.parseXmlDocument
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

class ParserAndRecurrenceSecurityTest {
    private val utc = TimeZone.UTC

    // --- XML parser hardening -------------------------------------------------------------------

    @Test
    fun xmlDeepNestingThrowsXmlParseException() {
        val valid = "<a>".repeat(64) + "ok" + "</a>".repeat(64)
        assertEquals("ok", parseXmlDocument(valid).documentElement.textContent)

        val tooDeep = "<a>".repeat(65) + "no" + "</a>".repeat(65)
        assertFailsWith<XmlParseException> { parseXmlDocument(tooDeep) }
    }

    @Test
    fun xmlTruncatedAttributeThrowsXmlParseException() {
        assertFailsWith<XmlParseException> { parseXmlDocument("<root attr=") }
        assertFailsWith<XmlParseException> { parseXmlDocument("<root attr=   ") }
    }

    @Test
    fun xmlInvalidNumericEntitiesAreRejectedSafely() {
        val doc = parseXmlDocument("<root>&#0;&#-1;&#xD800;&#xDFFF;&#x110000;&#x1F600;&#65;</root>")
        val text = doc.documentElement.textContent
        assertFalse('\u0000' in text, "NUL entity must not decode")
        assertTrue(text.contains("&#0;"))
        assertTrue(text.contains("&#-1;"))
        assertTrue(text.contains("&#xD800;"))
        assertTrue(text.contains("&#xDFFF;"))
        assertTrue(text.contains("&#x110000;"))
        assertTrue(text.endsWith("\uD83D\uDE00A"), "Valid supplementary and BMP entities still decode: $text")
    }

    @Test
    fun xmlIterativeTraversalHandlesDeepProgrammaticTrees() {
        val root = XmlElement("root", null, emptyMap())
        var cursor = root
        repeat(2_000) { index ->
            val child = XmlElement(if (index == 1_999) "leaf" else "node", null, emptyMap())
            cursor.children += child
            cursor = child
        }
        cursor.children += "deep-text"

        assertEquals("deep-text", root.textContent)
        val leaves = root.getElementsByTagNameNS("*", "leaf")
        assertEquals(1, leaves.size)
        assertEquals("deep-text", leaves.single().textContent)
    }

    // --- JSON parser hardening ------------------------------------------------------------------

    @Test
    fun jsonDeepNestingAndInvalidUnicodeThrowJsonException() {
        assertFailsWith<JSONException> { JSONArray("[".repeat(65) + "]".repeat(65)) }
        assertFailsWith<JSONException> { JSONObject("{\"k\":".repeat(65) + "0" + "}".repeat(65)) }
        assertFailsWith<JSONException> { JSONObject("""{"v":"\uZZZZ"}""") }
    }

    // --- RRule OOM & CPU DoS hardening ----------------------------------------------------------

    @Test
    fun rruleDuplicateByMinuteAndBySecondDoNotOom() {
        val dupZeros = List(20_000) { "0" }.joinToString(",")
        val rule = RRule.parse("FREQ=DAILY;BYMINUTE=$dupZeros;BYSECOND=$dupZeros;COUNT=5")
        assertEquals(listOf(0), rule.byMinute)
        assertEquals(listOf(0), rule.bySecond)

        val occurrences = rule.occurrences(
            start = LocalDateTime(2026, 1, 1, 9, 0, 0),
            endExclusive = LocalDateTime(2026, 2, 1, 0, 0, 0),
            zone = utc,
        ).toList()
        assertEquals(5, occurrences.size)
    }

    @Test
    fun rruleWeeklyIntervalOverflowDoesNotHang() {
        // 613566756 * 7 overflows signed 32-bit Int to -4.
        val rule = RRule.parse("FREQ=WEEKLY;INTERVAL=613566756")
        val start = LocalDateTime(2026, 1, 1, 9, 0, 0)
        val occurrences = rule.occurrences(
            start = start,
            endExclusive = LocalDateTime(2027, 1, 1, 0, 0, 0),
            zone = utc,
        ).toList()
        assertEquals(listOf(start), occurrences)
    }

    @Test
    fun rruleImpossibleByPartYieldsNoOccurrences() {
        val rule = RRule.parse("FREQ=MONTHLY;BYMONTHDAY=99;COUNT=1")
        val occurrences = rule.occurrences(
            start = LocalDateTime(2026, 1, 1, 9, 0, 0),
            endExclusive = LocalDateTime(2027, 1, 1, 0, 0, 0),
            zone = utc,
        ).toList()
        assertTrue(occurrences.isEmpty())
    }

    @Test
    fun rruleHourlySpendsBudgetBeforeAllocatingCombos() {
        val allMinutes = (0..59).joinToString(",")
        val allSeconds = (0..59).joinToString(",")
        val rule = RRule.parse("FREQ=HOURLY;BYMINUTE=$allMinutes;BYSECOND=$allSeconds")
        assertFailsWith<RecurrenceBudgetExceededException> {
            rule.occurrences(
                start = LocalDateTime(2026, 1, 1, 9, 0, 0),
                endExclusive = LocalDateTime(2026, 1, 1, 12, 0, 0),
                zone = utc,
                workBudget = 500L,
            ).toList()
        }
    }

    @Test
    fun rruleLargeCartesianProductDoesNotOomAndBySetPosIndexesDirectly() {
        val allDays = (1..31).joinToString(",")
        val allHours = (0..23).joinToString(",")
        val allMinutes = (0..59).joinToString(",")
        val allSeconds = (0..59).joinToString(",")
        val start = LocalDateTime(2026, 1, 1, 0, 0, 0)
        val end = LocalDateTime(2026, 2, 1, 0, 0, 0)

        // Without BYSETPOS: 31 * 86,400 = 2.68M candidates must fail fast instead of allocating ~200 MB.
        val hugeRule = RRule.parse("FREQ=MONTHLY;BYMONTHDAY=$allDays;BYHOUR=$allHours;BYMINUTE=$allMinutes;BYSECOND=$allSeconds")
        assertFailsWith<RecurrenceBudgetExceededException> {
            hugeRule.occurrences(start, end, utc).toList()
        }

        // With BYSETPOS=1,-1: direct indexing picks the first and last instant without materializing 2.68M items.
        val setPosRule = RRule.parse(
            "FREQ=MONTHLY;BYMONTHDAY=$allDays;BYHOUR=$allHours;BYMINUTE=$allMinutes;BYSECOND=$allSeconds;BYSETPOS=1,-1",
        )
        val picked = setPosRule.occurrences(start, end, utc).toList()
        assertEquals(
            listOf(LocalDateTime(2026, 1, 1, 0, 0, 0), LocalDateTime(2026, 1, 31, 23, 59, 59)),
            picked,
        )
    }

    @Test
    fun xmlRepeatedAmpersandsDecodeInLinearTime() {
        val payload = "&".repeat(100_000) + "&amp;"
        val doc = parseXmlDocument("<root>$payload</root>")
        assertEquals("&".repeat(100_001), doc.documentElement.textContent)
    }

    @Test
    fun icalCodecSanitizesAttendeeTokenParametersAndControlChars() {
        val codec = IcalCodec(utc)
        val start = Instant.parse("2026-06-01T09:00:00Z").toEpochMilliseconds()
        val attendeesJson = ParticipantJson.encodeAttendees(
            listOf(
                Attendee(
                    email = "guest@example.com",
                    partstat = "ACCEPTED;X-EVIL=1:mailto:bad",
                    role = "REQ-PARTICIPANT;CN=\"Evil\"",
                    rsvp = "TRUE;X-INJ=1",
                    calendarUserType = "INDIVIDUAL:bad",
                    scheduleAgent = "CLIENT;X=1",
                    scheduleForceSend = "REQUEST;Y=2",
                ),
            ),
        )
        val event = sampleEvent(start, null).copy(
            title = "Clean\u0000Title\u0007",
            attendeesJson = attendeesJson,
        )
        val ics = codec.serializeEvent(event)
        assertFalse('\u0000' in ics)
        assertFalse('\u0007' in ics)
        val attendeeLine = unfold(ics).single { it.startsWith("ATTENDEE") }
        assertFalse("X-EVIL=" in attendeeLine, "Injected param found: $attendeeLine")
        assertFalse("X-INJ=" in attendeeLine, "Injected param found: $attendeeLine")
        assertFalse(";CN=\"Evil\"" in attendeeLine, "Injected CN found: $attendeeLine")
        assertTrue(attendeeLine.endsWith(":mailto:guest@example.com"), "Malformed attendee line: $attendeeLine")
    }

    // --- RecurrenceExpander DoS hardening -------------------------------------------------------

    @Test
    fun recurrenceExpanderHandlesImpossibleRulesAndOverflowIntervalsQuickly() {
        val expander = RecurrenceExpander(utc)
        val start = Instant.parse("2026-01-01T09:00:00Z").toEpochMilliseconds()
        val end = Instant.parse("2027-01-01T00:00:00Z").toEpochMilliseconds()

        val impossibleMonthDay = sampleEvent(start, "FREQ=MONTHLY;BYMONTHDAY=99;COUNT=1")
        assertTrue(expander.expand(impossibleMonthDay, start, end).isEmpty())

        val impossibleByDay = sampleEvent(start, "FREQ=MONTHLY;BYDAY=6MO;COUNT=1")
        assertTrue(expander.expand(impossibleByDay, start, end).isEmpty())

        val overflowWeekly = sampleEvent(start, "FREQ=WEEKLY;INTERVAL=613566756")
        assertEquals(listOf(start), expander.expand(overflowWeekly, start, end).map { it.startsAtMillis })
    }

    @Test
    fun recurrenceExpanderHandlesManyDetachedOverridesAndHugeThisAndFutureShift() {
        val expander = RecurrenceExpander(utc)
        val dayMillis = 24L * 60L * 60L * 1000L
        val seriesStart = Instant.parse("2020-01-01T09:00:00Z").toEpochMilliseconds()
        val targetDay = Instant.parse("2026-06-01T12:00:00Z").toEpochMilliseconds()
        val base = sampleEvent(seriesStart, "FREQ=DAILY;COUNT=2000")

        val detachedOverrides = (0 until 500).map { i ->
            val origStart = seriesStart + i * dayMillis
            EventRecurrenceOverride.fromEvent(
                recurrenceIdMillis = origStart,
                event = base.copy(
                    startsAtMillis = targetDay + i * 60_000L,
                    endsAtMillis = targetDay + i * 60_000L + 30 * 60_000L,
                    title = "Moved $i",
                ),
            )
        }
        val withDetached = base.copy(recurrenceOverridesJson = RecurrenceOverrideCodec.encodeEvents(detachedOverrides))
        val expanded = expander.expand(withDetached, targetDay - dayMillis, targetDay + 2 * dayMillis)
        assertEquals(500, expanded.size)

        // Hostile THISANDFUTURE shift of +500 years must be clamped instead of expanding centuries.
        val futureStart = seriesStart + 500L * 365L * dayMillis
        val hugeRangeOverride = EventRecurrenceOverride.fromEvent(
            recurrenceIdMillis = seriesStart,
            event = base.copy(startsAtMillis = futureStart, endsAtMillis = futureStart + 3_600_000L),
            thisAndFuture = true,
        )
        val withHugeShift = base.copy(
            recurrenceRule = "FREQ=DAILY",
            recurrenceOverridesJson = RecurrenceOverrideCodec.encodeEvents(listOf(hugeRangeOverride)),
        )
        val windowStart = Instant.parse("2026-06-01T00:00:00Z").toEpochMilliseconds()
        assertTrue(expander.expand(withHugeShift, windowStart, windowStart + 7 * dayMillis).isEmpty())
    }

    // --- iCalendar CR/LF injection hardening ----------------------------------------------------

    @Test
    fun icalCodecPreventsCrAndCrLfPropertyInjectionForEventsAndTasks() {
        val codec = IcalCodec(utc)
        val start = Instant.parse("2026-06-01T09:00:00Z").toEpochMilliseconds()
        val organizerJson = ParticipantJson.encodeOrganizer(
            Organizer(
                email = "host@example.com\rX-INJECTED-ORG:1",
                name = "Host\r\nX-INJECTED-CN:1\u0007",
                sentBy = "mailto:sec@example.com\rX-INJECTED-SB:1",
            ),
        )
        val attendeesJson = ParticipantJson.encodeAttendees(
            listOf(
                Attendee(
                    email = "guest@example.com\rX-INJECTED-ATT:1",
                    name = "Guest\rX-INJECTED-ACN:1",
                    partstat = "ACCEPTED\rX-INJECTED-PS:1",
                    role = "REQ-PARTICIPANT\rX-INJECTED-ROLE:1",
                    rsvp = "TRUE\rX-INJECTED-RSVP:1",
                    calendarUserType = "INDIVIDUAL\rX-INJECTED-CU:1",
                    scheduleAgent = "CLIENT\rX-INJECTED-SA:1",
                    scheduleForceSend = "REQUEST\rX-INJECTED-SFS:1",
                    scheduleStatus = "2.0\r\nX-INJECTED-SS:1",
                ),
            ),
        )
        val event = sampleEvent(start, "FREQ=DAILY;COUNT=2\rX-INJECTED-RRULE:1").copy(
            uid = "uid-1\rX-INJECTED-UID:1",
            title = "Meeting\rX-INJECTED-SUM:1\r\nX-INJECTED-SUM2:2",
            description = "Line1\rX-INJECTED-DESC:1\r\nLine2",
            location = "Room\rX-INJECTED-LOC:1",
            categories = "Work\rX-INJECTED-CAT:1,Team",
            status = "CONFIRMED\rX-INJECTED-ST:1",
            classification = "PRIVATE\rX-INJECTED-CL:1",
            transparency = "OPAQUE\rX-INJECTED-TR:1",
            organizerJson = organizerJson,
            attendeesJson = attendeesJson,
        )

        val serializedEvent = codec.serializeEvent(event)
        val eventLines = unfold(serializedEvent)
        assertTrue(eventLines.none { it.startsWith("X-INJECTED") }, "Injected line found in:\n${eventLines.joinToString("\n")}")
        assertFalse(serializedEvent.contains('\u0007'))

        val task = TaskEntity(
            uid = "task-1\rX-INJECTED-TUID:1",
            collectionHref = "/t/",
            resourceHref = "/t/task-1.ics",
            title = "Task\rX-INJECTED-TSUM:1",
            notes = "Note\r\nX-INJECTED-TDESC:1",
            location = "Desk\rX-INJECTED-TLOC:1",
            url = "https://example.com\rX-INJECTED-TURL:1",
            categories = "Home\rX-INJECTED-TCAT:1",
            dueAtMillis = start + 3_600_000L,
            startAtMillis = start,
            completedAtMillis = null,
            isCompleted = false,
            status = "NEEDS-ACTION\rX-INJECTED-TST:1",
            priority = 1,
            parentUid = "parent-1\rX-INJECTED-TPAR:1",
            recurrenceRule = "FREQ=WEEKLY\rX-INJECTED-TRRULE:1",
            timezoneId = "UTC",
            color = 0,
        )

        val serializedTask = codec.serializeTask(task)
        val taskLines = unfold(serializedTask)
        assertTrue(taskLines.none { it.startsWith("X-INJECTED") }, "Injected line found in:\n${taskLines.joinToString("\n")}")
    }

    @Test
    fun calendarExportEscapesCrAndLfInCalendarName() {
        val escaped = CalendarExport.escapeCalendarName("Work\r\nBEGIN:VEVENT\rSUMMARY:Evil\nEnd,1;2\\3")
        assertFalse('\r' in escaped)
        assertFalse('\n' in escaped)
        assertEquals("""Work\nBEGIN:VEVENT\nSUMMARY:Evil\nEnd\,1\;2\\3""", escaped)
    }

    // --- IcsEventReader linear timezone handling ------------------------------------------------

    @Test
    fun icsEventReaderAvoidsUnreferencedTimezoneAmplification() {
        val usedTz = listOf(
            "BEGIN:VTIMEZONE",
            "TZID:Europe/Berlin",
            "BEGIN:STANDARD",
            "DTSTART:19701025T030000",
            "TZOFFSETFROM:+0200",
            "TZOFFSETTO:+0100",
            "END:STANDARD",
            "END:VTIMEZONE",
        ).joinToString("\r\n")
        val unusedTz = listOf(
            "BEGIN:VTIMEZONE",
            "TZID:Unused/Zone",
            "BEGIN:STANDARD",
            "DTSTART:19700101T000000",
            "TZOFFSETFROM:+0000",
            "TZOFFSETTO:+0000",
            "END:STANDARD",
            "END:VTIMEZONE",
        ).joinToString("\r\n")
        val eventsText = (1..100).joinToString("\r\n") { i ->
            listOf(
                "BEGIN:VEVENT",
                "UID:ev-$i",
                "DTSTAMP:20260101T000000Z",
                "DTSTART;TZID=Europe/Berlin:20261102T090000",
                "DTEND;TZID=Europe/Berlin:20261102T100000",
                "SUMMARY:Event $i",
                "END:VEVENT",
            ).joinToString("\r\n")
        }
        val raw = "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:-//Test//EN\r\n$usedTz\r\n$unusedTz\r\n$eventsText\r\nEND:VCALENDAR\r\n"

        val items = IcsEventReader(IcalCodec(utc)).read(raw)
        assertEquals(100, items.size)
        assertTrue(items.first().rawIcs.contains("TZID:Europe/Berlin"))
        assertFalse(items.first().rawIcs.contains("TZID:Unused/Zone"))
    }

    // --- TaskHierarchy O(N) performance & correctness -------------------------------------------

    @Test
    fun taskHierarchyHandlesDeepChainLinearly() {
        val count = 5_000
        val chain = (0 until count).map { i ->
            sampleTask(
                uid = "t-$i",
                parentUid = if (i == 0) null else "t-${i - 1}",
                isCompleted = i in 1 until count - 1, // closed ancestors of an open leaf must stay
            )
        }
        val closedLeaf = sampleTask(uid = "closed-leaf", parentUid = "t-${count - 1}", isCompleted = true)
        val cycleA = sampleTask(uid = "cycle-a", parentUid = "cycle-b")
        val cycleB = sampleTask(uid = "cycle-b", parentUid = "cycle-a")
        val cycleTail = sampleTask(uid = "cycle-tail", parentUid = "cycle-a")
        val all = chain + closedLeaf + cycleA + cycleB + cycleTail

        val parents = all.treeParents { it.resourceHref }
        assertNull(parents.getValue(chain[0].resourceHref))
        assertEquals(chain[count - 2], parents.getValue(chain[count - 1].resourceHref))
        assertNull(parents.getValue(cycleA.resourceHref))
        assertNull(parents.getValue(cycleB.resourceHref))
        assertNull(parents.getValue(cycleTail.resourceHref))

        val visible = (chain + closedLeaf).withoutHiddenClosedSubtasks(showCompleted = false)
        assertEquals(count, visible.size)
        assertFalse(visible.any { it.uid == "closed-leaf" })

        val lookup = TaskParentLookup(all)
        for (i in 0 until count) {
            assertEquals(chain[0], lookup.rootOf(chain[i]))
        }
        assertEquals(cycleB, lookup.rootOf(cycleA))
        assertEquals(cycleA, lookup.rootOf(cycleB))
    }

    private fun sampleEvent(startMillis: Long, rule: String?): EventEntity = EventEntity(
        uid = "event-sec",
        collectionHref = "/c/",
        resourceHref = "/c/event-sec.ics",
        title = "Event",
        description = null,
        location = null,
        startsAtMillis = startMillis,
        endsAtMillis = startMillis + 3_600_000L,
        allDay = false,
        recurrenceRule = rule,
        isRecurring = rule != null,
        timezoneId = "UTC",
        color = 0,
    )

    private fun sampleTask(uid: String, parentUid: String? = null, isCompleted: Boolean = false): TaskEntity = TaskEntity(
        uid = uid,
        collectionHref = "/t/",
        resourceHref = "/t/$uid.ics",
        title = uid,
        notes = null,
        dueAtMillis = null,
        startAtMillis = null,
        completedAtMillis = null,
        isCompleted = isCompleted,
        priority = null,
        parentUid = parentUid,
        color = 0,
    )

    private fun unfold(raw: String): List<String> =
        IcsEventReader.unfoldedLines(raw)
}
