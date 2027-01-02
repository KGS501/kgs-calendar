package com.kgs.calendar.data.ical

import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlin.test.Test
import kotlin.test.assertEquals
import net.fortuna.ical4j.model.Date as IcalDate
import net.fortuna.ical4j.model.DateTime
import net.fortuna.ical4j.model.Recur
import net.fortuna.ical4j.model.TimeZoneRegistryFactory
import net.fortuna.ical4j.model.parameter.Value
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Compare the shared expander with independent implementations on trusted fixtures. */
class CommonIcalVsIcal4jTest {
    private val registry = TimeZoneRegistryFactory.getInstance().createRegistry()
    private val zones = listOf("Europe/Berlin", "America/New_York", "UTC", "Australia/Sydney")

    private val rules = listOf(
        "FREQ=DAILY", "FREQ=DAILY;INTERVAL=3", "FREQ=DAILY;COUNT=10", "FREQ=DAILY;UNTIL=20270115T000000Z",
        "FREQ=WEEKLY", "FREQ=WEEKLY;INTERVAL=2;BYDAY=MO,WE,FR", "FREQ=WEEKLY;BYDAY=TU,TH;COUNT=15",
        "FREQ=WEEKLY;WKST=SU;INTERVAL=2;BYDAY=SU,SA", "FREQ=MONTHLY", "FREQ=MONTHLY;BYMONTHDAY=31",
        "FREQ=MONTHLY;BYMONTHDAY=-1", "FREQ=MONTHLY;BYDAY=2TU", "FREQ=MONTHLY;BYDAY=-1FR",
        "FREQ=MONTHLY;BYDAY=MO,TU,WE,TH,FR;BYSETPOS=-1", "FREQ=MONTHLY;BYDAY=MO,TU,WE,TH,FR;BYSETPOS=1,2",
        "FREQ=MONTHLY;INTERVAL=2;BYMONTHDAY=1,15", "FREQ=MONTHLY;BYDAY=FR;BYMONTHDAY=13",
        "FREQ=YEARLY", "FREQ=YEARLY;BYMONTH=3;BYDAY=-1SU", "FREQ=YEARLY;BYMONTH=11;BYDAY=4TH",
        "FREQ=YEARLY;BYYEARDAY=1,100,-1", "FREQ=YEARLY;BYWEEKNO=20;BYDAY=MO", "FREQ=YEARLY;BYDAY=20MO",
        "FREQ=YEARLY;BYMONTH=1,7;BYMONTHDAY=1",
        "FREQ=DAILY;BYHOUR=9,17;BYMINUTE=0", "FREQ=HOURLY;INTERVAL=6;COUNT=20", "FREQ=WEEKLY;BYDAY=MO;BYHOUR=8,12",
        "FREQ=DAILY;BYMONTH=12", "FREQ=WEEKLY;UNTIL=20261231", "FREQ=MONTHLY;BYDAY=1MO,3MO",
    )

    private val seeds = listOf(
        LocalDateTime(2026, 1, 31, 10, 30), LocalDateTime(2024, 2, 29, 0, 0),
        LocalDateTime(2025, 10, 26, 9, 0), LocalDateTime(2026, 7, 1, 23, 45),
    )

    @Test
    fun recurrenceStartsMatchIcal4j() {
        for (zoneId in zones) for (seed in seeds) {
            val zone = TimeZone.of(zoneId)
            val seedMillis = seed.toInstant(zone).toEpochMilliseconds()
            val start = seedMillis - 5L * 86_400_000
            val end = seedMillis + 400L * 86_400_000
            for (allDay in listOf(false, true)) {
                val sourceZone = ZoneId.of(zoneId)
                val timeZone = requireNotNull(registry.getTimeZone(zoneId))
                val format = DateTimeFormatter.BASIC_ISO_DATE
                fun date(millis: Long, inclusiveEnd: Boolean = false): IcalDate {
                    if (!allDay) return DateTime(java.util.Date(millis), timeZone)
                    val day = Instant.ofEpochMilli(millis).atZone(sourceZone).toLocalDate()
                    return IcalDate((if (inclusiveEnd) day.plusDays(1) else day).format(format))
                }
                val first = date(seedMillis)
                val from = date(start)
                val to = date(end, inclusiveEnd = true)
                val type = if (allDay) Value.DATE else Value.DATE_TIME
                for (rule in rules) {
                    val expected = Recur(rule).getDates(first, from, to, type).map {
                        if (allDay) LocalDate.parse(it.toString(), format).atStartOfDay(sourceZone).toInstant().toEpochMilli()
                        else it.time
                    }
                    val actual = CommonIcal.recurrenceStarts(rule, allDay, seedMillis, zone, start, end)
                    assertEquals(expected, actual, "$zoneId $seed allDay=$allDay $rule")
                }
            }
        }
    }

    @Test
    fun leapDayEveryFourYearsRequiresALeapYearSeed() {
        // With a 2025 or 2026 seed this rule can never match. ical4j searches thousands of
        // years past the requested window for a candidate, so assert the dates directly.
        val rule = "FREQ=YEARLY;INTERVAL=4;BYMONTH=2;BYMONTHDAY=29"
        for (zoneId in zones) {
            val zone = TimeZone.of(zoneId)
            fun leapDay(year: Int) = LocalDateTime(year, 2, 29, 0, 0).toInstant(zone).toEpochMilliseconds()
            for (seed in seeds) for (allDay in listOf(false, true)) {
                val start = seed.toInstant(zone).toEpochMilliseconds()
                val expected = if (seed.year == 2024) listOf(leapDay(2024), leapDay(2028)) else emptyList()
                val actual = CommonIcal.recurrenceStarts(rule, allDay, start, zone, start, leapDay(2028))
                assertEquals(expected, actual, "$zoneId $seed allDay=$allDay")
            }
        }
    }

    @Test
    fun dailyRecurrenceAcrossSpringGapReturnsToTheOriginalWallTime() {
        val zone = TimeZone.of("Europe/Berlin")
        fun instant(day: Int, hour: Int) = LocalDateTime(2026, 3, day, hour, 30).toInstant(zone).toEpochMilliseconds()
        val start = instant(28, 2)
        assertEquals(
            listOf(start, instant(29, 3), instant(30, 2)),
            CommonIcal.recurrenceStarts("FREQ=DAILY;COUNT=3", false, start, zone, start, instant(31, 2)),
        )
    }

    @Test
    fun vtimezoneOffsetsMatchZoneRules() {
        val samples = (0 until 96).map { i -> LocalDateTime(2024 + i / 24, i / 2 % 12 + 1, if (i % 2 == 0) 1 else 15, 12, 0).toInstant(TimeZone.UTC).toEpochMilliseconds() }
        val outlookBerlin = """
            BEGIN:VTIMEZONE
            TZID:W. Europe Standard Time
            BEGIN:STANDARD
            DTSTART:16010101T030000
            TZOFFSETFROM:+0200
            TZOFFSETTO:+0100
            RRULE:FREQ=YEARLY;INTERVAL=1;BYDAY=-1SU;BYMONTH=10
            END:STANDARD
            BEGIN:DAYLIGHT
            DTSTART:16010101T020000
            TZOFFSETFROM:+0100
            TZOFFSETTO:+0200
            RRULE:FREQ=YEARLY;INTERVAL=1;BYDAY=-1SU;BYMONTH=3
            END:DAYLIGHT
            END:VTIMEZONE
        """.trimIndent()
        val googleNewYork = """
            BEGIN:VTIMEZONE
            TZID:America/New_York
            X-LIC-LOCATION:America/New_York
            BEGIN:DAYLIGHT
            TZOFFSETFROM:-0500
            TZOFFSETTO:-0400
            TZNAME:EDT
            DTSTART:19700308T020000
            RRULE:FREQ=YEARLY;BYMONTH=3;BYDAY=2SU
            END:DAYLIGHT
            BEGIN:STANDARD
            TZOFFSETFROM:-0400
            TZOFFSETTO:-0500
            TZNAME:EST
            DTSTART:19701101T020000
            RRULE:FREQ=YEARLY;BYMONTH=11;BYDAY=1SU
            END:STANDARD
            END:VTIMEZONE
        """.trimIndent()
        val fixedIndia = """
            BEGIN:VTIMEZONE
            TZID:India Standard Time
            BEGIN:STANDARD
            DTSTART:16010101T000000
            TZOFFSETFROM:+0530
            TZOFFSETTO:+0530
            END:STANDARD
            END:VTIMEZONE
        """.trimIndent()
        for ((block, id) in listOf(outlookBerlin to "Europe/Berlin", googleNewYork to "America/New_York", fixedIndia to "Asia/Kolkata")) {
            val rules = ZoneId.of(id).rules
            val expected = samples.map { rules.getOffset(Instant.ofEpochMilli(it)).totalSeconds }
            assertEquals(expected, CommonIcal.vtimezoneOffsetsSeconds(block, samples), id)
        }
    }
}
