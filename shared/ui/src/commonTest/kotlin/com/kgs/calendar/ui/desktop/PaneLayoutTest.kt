package com.kgs.calendar.ui.desktop

import com.kgs.calendar.ui.layout.FoldPosture
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PaneLayoutTest {
    private fun tablet(sidebar: Boolean = false, tasks: Boolean = false, onChanged: (PaneLayoutPreferences) -> Unit = {}) =
        PaneLayoutPreferences(sidebarPinned = sidebar, tasksPanePinned = tasks, columnsGiveWay = true, onChanged = onChanged)

    private fun calendarWidth(window: Float, panes: FittedPanes) =
        window - listOfNotNull(panes.sidebarWidthDp, panes.tasksWidthDp).sumOf { (it + PaneSeamWidth.value).toDouble() }.toFloat()

    @Test
    fun aWideTabletShowsBothColumnsAsSet() {
        assertEquals(FittedPanes(296f, 336f), tablet(sidebar = true, tasks = true).fitted(1280f))
    }

    @Test
    fun columnsGetNarrowerBeforeOneGivesWay() {
        val panes = tablet(sidebar = true, tasks = true)
        val narrower = panes.fitted(920f)
        assertTrue(narrower.sidebarWidthDp!! in 248f..295f && narrower.tasksWidthDp!! in 280f..335f, "$narrower")
        assertEquals(MinCalendarWidthDp, calendarWidth(920f, narrower), 0.01f)
        val one = panes.fitted(850f)
        assertNotNull(one.sidebarWidthDp)
        assertNull(one.tasksWidthDp)
        // What the user set is kept for when there is room again.
        assertEquals(FittedPanes(296f, 336f), panes.fitted(1280f))
    }

    @Test
    fun theCalendarAlwaysKeepsItsRoom() {
        for (window in 600..1600 step 7) for (sidebar in listOf(null, 248f, 296f, 420f)) for (tasks in listOf(null, 280f, 336f, 520f)) {
            val panes = fitPanes(window.toFloat(), sidebar, tasks)
            val anyOpen = panes.sidebarWidthDp != null || panes.tasksWidthDp != null
            if (anyOpen) assertTrue(calendarWidth(window.toFloat(), panes) >= MinCalendarWidthDp - 0.01f, "$window $sidebar $tasks $panes")
            panes.sidebarWidthDp?.let { assertTrue(it >= 247.99f, "$window $panes") }
            panes.tasksWidthDp?.let { assertTrue(it >= 279.99f, "$window $panes") }
        }
    }

    @Test
    fun uprightThePinnedColumnTakesTheOthersPlace() {
        val panes = tablet(tasks = true)
        panes.pinSidebar(true, 800f)
        assertTrue(panes.sidebarPinned)
        assertFalse(panes.tasksPanePinned)
        panes.pinTasksPane(true, 800f)
        assertFalse(panes.sidebarPinned)
        assertTrue(panes.tasksPanePinned)
    }

    @Test
    fun sidewaysBothStayPinned() {
        val panes = tablet(tasks = true)
        panes.pinSidebar(true, 1280f)
        assertTrue(panes.sidebarPinned && panes.tasksPanePinned)
    }

    @Test
    fun aWindowTooNarrowForAColumnOffersNoPin() {
        val panes = tablet()
        assertFalse(panes.canPinSidebar(550f))
        assertFalse(panes.canPinTasks(550f))
        // The smallest tablet layout is 600 dp wide.
        assertTrue(panes.canPinSidebar(600f) && panes.canPinTasks(600f))
    }

    @Test
    fun draggingStopsWhereTheCalendarNeedsItsRoom() {
        val panes = tablet(tasks = true)
        panes.dragTasksPane(-500f, 800f)
        assertEquals(800f - MinCalendarWidthDp - PaneSeamWidth.value, panes.tasksPaneWidthDp, 0.01f)
        panes.dragTasksPane(500f, 800f)
        assertEquals(280f, panes.tasksPaneWidthDp)
    }

    @Test
    fun aSmallFoldableHasRoomToMoveTheColumns() {
        val panes = tablet(sidebar = true)
        panes.dragSidebar(500f, 700f)
        assertEquals(384f, panes.sidebarWidthDp)
        panes.dragSidebar(-500f, 700f)
        assertEquals(248f, panes.sidebarWidthDp)
    }

    @Test
    fun draggingStartsFromTheShownWidth() {
        val panes = PaneLayoutPreferences(sidebarWidthDp = 420f, tasksPanePinned = false, columnsGiveWay = true)
        val shown = panes.fitted(700f).sidebarWidthDp!!
        assertTrue(shown < 420f)
        panes.dragSidebar(-10f, 700f)
        assertEquals(shown - 10f, panes.sidebarWidthDp, 0.01f)
    }

    @Test
    fun theDesktopKeepsItsColumnsInAnyWindow() {
        val panes = PaneLayoutPreferences(tasksPanePinned = true)
        assertEquals(FittedPanes(296f, 336f), panes.fitted(964f))
        val narrower = panes.fitted(900f)
        assertTrue(narrower.sidebarWidthDp!! in 249f..295f && narrower.tasksWidthDp!! in 281f..335f, "$narrower")
        assertEquals(MinCalendarWidthDp, calendarWidth(900f, narrower), 0.01f)
        // Neither goes away; the calendar takes what is left.
        assertEquals(FittedPanes(248f, 280f), panes.fitted(780f))
        assertEquals(FittedPanes(248f, 280f), panes.fitted(400f))
        // What the user set is kept for when there is room again.
        assertEquals(FittedPanes(296f, 336f), panes.fitted(1280f))
        panes.pinTasksPane(false)
        assertEquals(FittedPanes(296f, null), panes.fitted(780f))
        assertEquals(FittedPanes(248f, null), panes.fitted(400f))
    }

    @Test
    fun aDraggedColumnFollowsThePointerInANarrowWindow() {
        for (panes in listOf(PaneLayoutPreferences(tasksPanePinned = true), tablet(sidebar = true, tasks = true))) {
            val before = panes.fitted(900f)
            repeat(5) { panes.dragSidebar(-2f, 900f) }
            val after = panes.fitted(900f)
            assertEquals(before.sidebarWidthDp!! - 10f, after.sidebarWidthDp!!, 0.01f)
            assertEquals(before.tasksWidthDp!!, after.tasksWidthDp!!, 0.01f)
            // The calendar has 10 dp to give, and no more.
            repeat(5) { panes.dragTasksPane(-20f, 900f) }
            assertEquals(before.tasksWidthDp!! + 10f, panes.fitted(900f).tasksWidthDp!!, 0.01f)
            assertEquals(MinCalendarWidthDp, calendarWidth(900f, panes.fitted(900f)), 0.01f)
        }
    }

    @Test
    fun aDragWithNoRoomLeavesTheSetWidths() {
        val panes = PaneLayoutPreferences(tasksPanePinned = true)
        panes.dragSidebar(40f, 760f)
        panes.dragTasksPane(-40f, 760f)
        assertEquals(FittedPanes(296f, 336f), panes.fitted(1280f))
    }

    @Test
    fun everyChangeIsSaved() {
        var saves = 0
        val panes = tablet { saves++ }
        panes.pinSidebar(true, 1280f)
        panes.pinTasksPane(true, 1280f)
        assertEquals(2, saves)
    }

    @Test
    fun onlyLargeFlatTouchScreensGetTheTabletLayout() {
        assertEquals(CalendarChrome.Tablet, tabletChromeFor(CalendarChrome.Mobile, largeScreen = true, FoldPosture.Normal))
        assertEquals(CalendarChrome.Mobile, tabletChromeFor(CalendarChrome.Mobile, largeScreen = false, FoldPosture.Normal))
        assertEquals(CalendarChrome.Mobile, tabletChromeFor(CalendarChrome.Mobile, largeScreen = true, FoldPosture.Tabletop(500f, 520f)))
        assertEquals(CalendarChrome.Desktop, tabletChromeFor(CalendarChrome.Desktop, largeScreen = true, FoldPosture.Normal))
    }

    @Test
    fun aNarrowToolbarLeavesOutTheLeastUsefulFirst() {
        fun items(width: Int, tasksButton: Boolean = false, fontScale: Float = 1f) = narrowToolbarItems(width.dp, tasksButton, fontScale)
        assertEquals(null, items(460))
        assertEquals(null, items(510, tasksButton = true))
        // Closer together everything still fits the calendar's usual smallest width.
        assertEquals(ToolbarItem.entries - ToolbarItem.Tasks, items(299)?.toList())
        assertEquals(ToolbarItem.entries, items(459, tasksButton = true)?.toList())
        assertEquals(setOf(ToolbarItem.Create, ToolbarItem.Search, ToolbarItem.Focus), items(290))
        assertEquals(setOf(ToolbarItem.Create, ToolbarItem.Tasks), items(200, tasksButton = true))
        assertEquals(emptySet(), items(100))
        // Larger text makes the name of the view wider.
        assertTrue(items(480, fontScale = 1.5f) != null)
        for (tasksButton in listOf(false, true)) for (width in 100..500) items(width, tasksButton)?.let { shown ->
            assertTrue(shown.fold(100.dp) { sum, item -> sum + item.width } <= width.dp, "$shown in $width")
        }
    }

    @Test
    fun theMonthScrollsInALowSidebar() {
        assertFalse(sidebarMonthScrolls(640.dp, fontScale = 1f))
        assertTrue(sidebarMonthScrolls(480.dp, fontScale = 1f))
        // Larger text needs more room for the same calendars.
        assertTrue(sidebarMonthScrolls(640.dp, fontScale = 1.5f))
    }
}
