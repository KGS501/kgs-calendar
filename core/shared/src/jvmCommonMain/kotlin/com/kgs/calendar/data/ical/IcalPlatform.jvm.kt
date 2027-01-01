package com.kgs.calendar.data.ical

import com.kgs.calendar.time.ZoneId
import net.fortuna.ical4j.data.CalendarBuilder
import net.fortuna.ical4j.model.TimeZoneRegistryFactory
import java.io.StringReader

/** ical4j, as the Android app has always used it. */
internal actual object IcalPlatform {
    actual fun validateCalendar(text: String) {
        CalendarBuilder().build(StringReader(text))
    }

    /**
     * Uses [CommonIcal]'s budgeted [RRule] engine instead of ical4j's unbudgeted Recur walk, so
     * hostile VTIMEZONE rules (e.g. FREQ=SECONDLY) cannot hang the thread.
     */
    actual fun vtimezoneOffsetsSeconds(block: String, samplesMillis: List<Long>): List<Int>? =
        CommonIcal.vtimezoneOffsetsSeconds(block, samplesMillis)

    actual fun vtimezoneText(zoneId: String): String? = runCatching {
        TimeZoneRegistryFactory.getInstance()
            .createRegistry()
            .getTimeZone(zoneId)
            ?.vTimeZone
            ?.toString()
    }.getOrNull()

    /**
     * Not ical4j's Recur.getDates: that materializes the whole set up front, and its walk from DTSTART
     * has no limit. [CommonIcal]'s expander has one, and CommonIcalVsIcal4jTest keeps the two in step.
     */
    actual fun recurrenceStarts(
        rule: String,
        allDay: Boolean,
        seedMillis: Long,
        zone: ZoneId,
        searchStartMillis: Long,
        rangeEndMillis: Long,
    ): List<Long>? = CommonIcal.recurrenceStarts(rule, allDay, seedMillis, zone, searchStartMillis, rangeEndMillis)
}
