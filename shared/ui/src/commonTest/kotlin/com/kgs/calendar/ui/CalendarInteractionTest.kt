package com.kgs.calendar.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import com.kgs.calendar.data.local.entity.CollectionEntity
import com.kgs.calendar.data.local.entity.TaskEntity
import com.kgs.calendar.domain.source.CalendarSourceGroup
import com.kgs.calendar.domain.source.CalendarSourceGroupKind
import com.kgs.calendar.domain.source.CollectionVisibility
import kotlin.test.*

class CalendarInteractionTest {
    private val task = TaskEntity(
        uid = "first", collectionHref = "mine", resourceHref = "mine/a", title = "A",
        notes = null, dueAtMillis = null, startAtMillis = null, completedAtMillis = null,
        isCompleted = false, priority = 9, color = 0,
    )
    private val other = task.copy(collectionHref = "other", resourceHref = "other/b", priority = 1)

    @Test
    fun focusComposesWithExistingVisibilityAndRestoresIt() {
        val original = CollectionVisibility(hiddenCollectionHrefs = setOf("work"), eventsHiddenIn = setOf("mine"))
        val focused = original.copy(focus = setOf("mine", "work"))
        assertFalse(focused.showsEventsOf("mine"))
        assertFalse(focused.showsTasksOf("work"))
        assertFalse(focused.showsEventsOf("other"))
        assertEquals(listOf(task), focused.visibleTasks(listOf(task, other)))
        assertEquals(listOf(task, other), original.visibleTasks(listOf(task, other)))
        assertNotEquals(original.signature(), focused.signature())
    }

    @Test
    fun focusExitRetainsOnlyNewlyHiddenItemsDuringFade() {
        val old = CalendarUiState(inboxTasks = listOf(task, other))
        val live = old.copy(inboxTasks = emptyList(), collectionVisibility = CollectionVisibility(focus = setOf("mine")))
        val frame = withVisibilityExit(old, live)
        assertEquals(setOf(other.resourceHref), frame.hidden)
        assertEquals(listOf(other), frame.state.inboxTasks)
        assertTrue(live.inboxTasks.isEmpty())
    }

    @Test
    fun selectionTogglesTheResourceAcrossOccurrences() {
        val selection = CalendarSelection()
        selection.toggle(DetailSheet.Task(task))
        selection.toggle(DetailSheet.Task(other))
        assertEquals(2, selection.items.size)
        selection.toggle(DetailSheet.Task(task.copy(dueAtMillis = 123L)))
        assertEquals(setOf(other.resourceHref), selection.items.keys.toSet())
        selection.saving = true
        selection.toggle(DetailSheet.Task(other))
        assertEquals(1, selection.items.size)
    }

    private fun calendar(href: String) = CollectionEntity(href, "source", href, 0, true, true, null, null)
    private fun group(id: String, vararg calendars: String) =
        CalendarSourceGroup(id, CalendarSourceGroupKind.Custom, id, null, emptyList(), calendars.map(::calendar))

    @Test
    fun orderNeverTransfersCalendarsAndKeepsNewSiblings() {
        val sorted = orderedSidebar(listOf(group("a", "1", "3", "2"), group("b", "4")),
            listOf("group:b", "calendar:3", "calendar:4", "group:a", "calendar:1"))
        assertEquals(listOf("b", "a"), sorted.map { it.first.key })
        assertEquals(listOf("4"), sorted.first().second.map { it.href })
        assertEquals(listOf("3", "1", "2"), sorted.last().second.map { it.href })
    }

    @Test
    fun groupDragUsesVariableHeightsAndClampsAtEnds() {
        val heights = listOf(96f, 240f, 144f)
        assertEquals(0, sidebarTarget(heights, 0, 119f))
        assertEquals(1, sidebarTarget(heights, 0, 121f))
        assertEquals(2, sidebarTarget(heights, 0, 5000f))
        assertEquals(0, sidebarTarget(heights, 2, -5000f))
        assertEquals(0, sidebarTarget(listOf(48f), 0, 5000f))
    }

    @Test
    fun popupAvoidsDraftAsItMovesBetweenColumns() {
        val window = Size(1440f, 900f)
        val popup = Size(480f, 820f)
        for (x in 0..1200 step 12) {
            val draft = Rect(x.toFloat(), 300f, x + 240f, 600f)
            val bounds = popupPlacement(window, popup, draft, 14f)
            assertFalse(bounds.overlaps(draft))
            assertTrue(bounds.left >= 14f && bounds.right <= 1426f)
            assertEquals(480f, bounds.width)
        }
    }

    @Test
    fun singleDayUsesSpaceAboveOrBelowAndManualDragStaysInsideWindow() {
        val window = Size(800f, 600f)
        val popup = Size(480f, 820f)
        val draft = Rect(0f, 100f, 800f, 210f)
        val bounds = popupPlacement(window, popup, draft, 12f)
        assertTrue(bounds.top >= 222f)
        val dragged = popupPlacement(window, popup, null, 12f, Offset(-400f, 800f))
        assertEquals(12f, dragged.left)
        assertEquals(588f, dragged.bottom)
    }

    @Test
    fun readOnlyItemsCanOnlyBeCopiedToCompatibleCalendars() {
        val state = CalendarUiState(collections = listOf(
            calendar("mine").copy(readOnly = true), calendar("other"), calendar("events").copy(supportsTasks = false),
        ))
        val actions = DetailSheet.Task(task).menuActions(state)
        assertFalse(actions.canDelete)
        assertEquals(listOf("other"), actions.copyTargets.map { it.href })
    }

    @Test
    fun statusSortingWorksWithoutDates() {
        val inProgress = other.copy(status = com.kgs.calendar.domain.model.TaskStatus.InProcess.value, title = "Z")
        assertEquals(listOf(inProgress, task), listOf(task, inProgress).sortedWith(PlannedTaskSort.Status.comparator()))
    }

    @Test
    fun prioritySortingWorksWithoutDates() {
        assertEquals(listOf(other, task), listOf(task, other).sortedWith(PlannedTaskSort.Priority.comparator()))
    }
}
