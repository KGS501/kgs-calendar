package com.kgs.calendar.domain.time

import com.kgs.calendar.time.ZoneId
import com.kgs.calendar.time.appLocaleOf
import kotlin.test.Test
import kotlin.test.assertEquals

class EpochMillisDatesTest {
    private val berlin = ZoneId.of("Europe/Berlin")

    /** Also in languages that count hours to twelve themselves. */
    @Test
    fun dateAndTimeUseTheTwentyFourHourClock() {
        assertEquals("Dec 27, 2026, 00:30", MIDNIGHT_THIRTY.toDateTimeText(appLocaleOf("en-US"), berlin))
        assertEquals("Dec 27, 2026, 14:35", AFTERNOON.toDateTimeText(appLocaleOf("en-US"), berlin))
        assertEquals("27.12.2026, 14:35", AFTERNOON.toDateTimeText(appLocaleOf("de-DE"), berlin))
    }

    private companion object {
        /** 2026-12-27 00:30 and 14:35 in Berlin. */
        const val MIDNIGHT_THIRTY = 1_798_327_800_000L
        const val AFTERNOON = 1_798_378_500_000L
    }
}
