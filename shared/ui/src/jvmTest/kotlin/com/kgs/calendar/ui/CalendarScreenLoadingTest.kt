package com.kgs.calendar.ui

import kotlin.test.Test

class CalendarScreenLoadingTest {
    @Test
    fun desktopCanLoadCalendarScreens() {
        // The JVM validates method names when loading a class. A labelled return in
        // a nested Compose key once passed compilation but failed on the first frame.
        for (screen in listOf("TimelineView", "TimedItems", "CalendarShell", "MonthGrid", "DesktopCalendarPopup")) {
            Class.forName("com.kgs.calendar.ui." + screen + "Kt", false, javaClass.classLoader)
        }
    }
}
