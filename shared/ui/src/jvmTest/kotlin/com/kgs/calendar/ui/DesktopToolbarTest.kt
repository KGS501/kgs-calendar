package com.kgs.calendar.ui

import androidx.compose.ui.geometry.Rect
import com.kgs.calendar.domain.model.CalendarViewMode
import com.kgs.calendar.ui.desktop.CalendarChrome
import com.kgs.calendar.ui.desktop.DesktopToolbarTag
import com.kgs.calendar.ui.res.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The toolbar on Windows, above a calendar that pinned columns leave little room. */
class DesktopToolbarTest {
    @Test
    fun nothingOverlapsInANarrowToolbar() = Tablet(1400, 757, CalendarChrome.Desktop, demo = false).use { it.run {
        select(CalendarViewMode.ThreeDay)
        settle()
        for (pinned in listOf(false, true)) {
            if (pinned) {
                resize(1400, 757)
                settle()
                tap(Res.string.tasks)
                settle()
                tap(Res.string.desktop_pin_tasks)
                settle()
            }
            // From where the desktop's layout starts.
            for (width in listOf(760, 800, 830, 860, 900, 940, 970, 1000, 1050, 1090, 1100, 1150, 1250, 1400)) {
                resize(width, 757)
                settle(); shot("toolbar-${if (pinned) "pinned" else "unpinned"}-$width")
                val bar = assertNotNull(tagged(DesktopToolbarTag))
                val controls = clickable(DesktopToolbarTag).map { Rect(it.left + 0.5f, it.top, it.right - 0.5f, it.bottom) }
                val what = "$width wide, tasks pinned $pinned, a toolbar of ${bar.width}"
                assertTrue(controls.size >= 2, "$what: only $controls")
                assertTrue(controls.all { it.left >= bar.left && it.right <= bar.right }, "$what: $controls stick out of $bar")
                for ((index, one) in controls.withIndex()) for (other in controls.drop(index + 1)) {
                    assertTrue(!one.overlaps(other), "$what: $one covers $other")
                }
                // The columns get narrower first, so that the calendar has room for all of it.
                if (pinned && width in 860..1000) assertEquals(7, controls.size, "$what: something is missing")
            }
        }
    } }
}
