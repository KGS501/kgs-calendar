package com.kgs.calendar.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.IntOffset
import com.kgs.calendar.data.local.entity.CollectionEntity
import com.kgs.calendar.data.local.entity.EventEntity
import com.kgs.calendar.data.local.entity.TaskEntity
import com.kgs.calendar.domain.event.selectionKey
import com.kgs.calendar.domain.model.CalendarViewMode
import com.kgs.calendar.domain.model.CalendarRange
import com.kgs.calendar.domain.source.CalendarSourceGroup
import com.kgs.calendar.domain.source.CalendarSourceGroupKind
import com.kgs.calendar.domain.source.CollectionVisibility
import kotlinx.datetime.LocalDate
import kotlin.test.*

class CalendarInteractionTest {
    @Test
    fun openingAgendaPinsTheRequestedDayAndKeepsLaterDatesAligned() {
        val today = LocalDate(2026, 12, 15)
        val days = listOf(13, 15, 20).mapIndexed { index, day ->
            AgendaHeaderSignal(index * 2, "day-$day", LocalDate(2026, 12, day))
        }
        fun viewport(offset: Int) = agendaStickyHeaderViewport(
            signals = AgendaHeaderSignals(days, emptyList(), emptyList(), emptyList()),
            visibleItems = listOf(
                AgendaVisibleHeaderItem("divider", offset - 75, 1),
                AgendaVisibleHeaderItem("day-15", offset, 2),
                AgendaVisibleHeaderItem("day-20", offset + 150, 4),
            ),
            firstVisibleItemIndex = 1, viewportStartOffset = -34, dayPinInset = 34,
            informationContentTopInset = 5, dayElementHeight = 50, informationElementHeight = 22,
        ).day.elements
        val landed = viewport(0)
        assertEquals(listOf(today, LocalDate(2026, 12, 20)), landed.map { it.date })
        assertEquals(listOf(0, 184), landed.map { it.offset })
        val motion = (0..60).map { offset -> viewport(offset).single { it.date == today }.offset }
        assertTrue(motion.zipWithNext().all { (a, b) -> b - a in 1..2 })
    }

    @Test
    fun tooltipCentersAndFlipsAboveControlsAtTheBottom() {
        val window = IntSize(900, 600)
        val tip = IntSize(100, 40)
        assertEquals(IntOffset(370, 54), tooltipPosition(IntRect(400, 10, 440, 50), window, tip, 4))
        assertEquals(IntOffset(370, 56), tooltipPosition(IntRect(400, 100, 440, 118), window, tip, 4, preferAbove = true))
        assertEquals(IntOffset(370, 32), tooltipPosition(IntRect(400, 10, 440, 28), window, tip, 4, preferAbove = true))
        assertEquals(IntOffset(800, 506), tooltipPosition(IntRect(852, 550, 892, 590), window, tip, 4))
    }

    @Test
    fun draggedPopupKeepsPointerOffsetAndFitsResizedWindows() {
        val window = Size(1700f, 950f)
        val popup = Size(480f, 820f)
        for (x in 100..900 step 3) {
            val request = Offset(x.toFloat(), 76f)
            assertEquals(request, popupDragPosition(window, popup, 14f, request))
        }
        assertEquals(Offset(14f, 116f), popupDragPosition(window, popup, 14f, Offset(-12f, 200f)))
        assertEquals(Offset.Zero, popupDragPosition(popup, popup, 14f, Offset(50f, 40f)))
    }

    @Test
    fun selectionKeepsTextAtNearlyFullSize() {
        for (size in listOf(Size(800f, 45f), Size(120f, 16f), Size(42f, 440f))) {
            val scale = selectionContentScale(size, 1f, 1f)
            assertTrue(scale in 0.98f..1f)
            assertTrue((1f - scale) * size.maxDimension <= 2.001f)
            assertEquals(1f, selectionContentScale(size, 0f, 1f))
        }
    }

    @Test
    fun openingDayFromAGridNeverStartsWithTheLastWeek() {
        val week = CalendarUiState(selectedView = CalendarViewMode.ThreeDay, weekViewEnabled = true)
        val grid = week.copy(selectedView = CalendarViewMode.Month)
        assertSame(week, grid.timelineForTransition(week))
        val date = kotlinx.datetime.LocalDate(2026, 12, 24)
        val opening = grid.copy(selectedDate = date, selectedView = CalendarViewMode.Day)
        val firstFrame = opening.timelineForTransition(week)
        assertEquals(CalendarViewMode.Day, firstFrame.selectedView)
        assertEquals(date, firstFrame.selectedDate)
        assertNull(firstFrame.loadedDataRange)
        assertSame(opening, opening.timelineForTransition(opening))
    }

    @Test
    fun tappingANonLeadingDateKeepsCardsThroughBothRangeChanges() {
        val window = CalendarRange(LocalDate(2026, 12, 14), LocalDate(2026, 12, 21))
        val week = CalendarUiState(
            selectedView = CalendarViewMode.ThreeDay, selectedDate = window.startDate,
            loadedDataRange = window, requestedDataRange = window, datedTasks = listOf(task),
        )
        val switching = week.copy(selectedView = CalendarViewMode.Day, loadedDataRange = null, datedTasks = emptyList())
        for (day in 14..20) {
            val opening = switching.copy(selectedDate = LocalDate(2026, 12, day))
            val frame = opening.timelineForTransition(week)
            assertEquals(opening.selectedDate, frame.selectedDate)
            assertEquals(CalendarViewMode.Day, frame.selectedView)
            assertSame(week.datedTasks, frame.datedTasks)
            assertEquals(window, frame.loadedDataRange)
        }
        assertNull(switching.copy(selectedDate = window.endExclusiveDate).timelineForTransition(week).loadedDataRange)
        val hidden = switching.copy(collectionVisibility = CollectionVisibility(focus = setOf("work")))
        assertTrue(hidden.timelineForTransition(week).datedTasks.isEmpty())
    }

    @Test
    fun shrinkingGroupsKeepTheHeldHeaderAtItsStartingPosition() {
        val anchor = GroupFoldAnchor(index = 2, top = 476, height = 720)
        for ((top, height) in listOf(476 to 720, 345 to 541, 240 to 361, 152 to 228)) {
            val padding = anchor.offset(top, height, anchor.index)
            assertEquals(476, padding + top)
            assertTrue(padding + height <= anchor.height)
        }
    }

    @Test
    fun upwardDropSettlesDirectlyFromThePointerToTheFirstSlot() {
        val held = GroupFoldAnchor(index = 2, top = 476, height = 720)
        val released = held.released(0, -489f, listOf(76, 76, 76))
        val offsets = listOf(228, 350, 474, 598, 720).map { released.offset(0, it, 0) }
        assertEquals(-13, offsets.first())
        assertEquals(0, offsets.last())
        assertEquals(offsets.sorted(), offsets)
    }

    @Test
    fun downwardDropDoesNotPullEarlierGroupsToThePointer() {
        val held = GroupFoldAnchor(index = 0, top = 0, height = 720)
        val released = held.released(2, 382f, listOf(76, 76, 76))
        assertEquals(230, released.offset(152, 228, 2))
        for (height in listOf(228, 350, 474, 598, 720)) {
            assertEquals(0, released.offset(152, height, 0))
            assertEquals(0, released.offset(152, height, 1))
        }
        assertEquals(0, released.offset(476, 720, 2))
    }

    @Test
    fun upwardMenuRevealHasContinuousEdgesAndAStableBottomRightCorner() {
        val origin = Rect(145f, 230f, 210f, 270f)
        for (frame in 0..20) {
            val progress = frame / 20f
            val outline = MenuRevealShape(origin, progress).createOutline(
                Size(210f, 270f), androidx.compose.ui.unit.LayoutDirection.Ltr, androidx.compose.ui.unit.Density(1f),
            ) as androidx.compose.ui.graphics.Outline.Rounded
            assertEquals(145f * (1f - progress), outline.roundRect.left, 0.001f)
            assertEquals(230f * (1f - progress), outline.roundRect.top, 0.001f)
            assertEquals(210f, outline.roundRect.right)
            assertEquals(270f, outline.roundRect.bottom)
        }
    }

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
    fun focusKeepsOnlySelectedCardsAndNeverOnesHiddenForAnotherReason() {
        val monday = event("other/weekly", 100, repeats = true).event.copy(collectionHref = "other")
        val tuesday = monday.copy(startsAtMillis = 200, endsAtMillis = 201)
        val focus = CollectionVisibility(focus = setOf("mine"), keptInFocus = setOf(tuesday.selectionKey, other.selectionKey))
        assertEquals(listOf(tuesday), focus.visibleEvents(listOf(monday, tuesday)))
        assertEquals(listOf(task, other), focus.visibleTasks(listOf(task, other)))
        assertFalse(focus.showsEventsOf("other"))
        assertTrue(focus.copy(hiddenCollectionHrefs = setOf("other")).visibleEvents(listOf(monday, tuesday)).isEmpty())
        assertTrue(focus.copy(eventsHiddenIn = setOf("other")).visibleEvents(listOf(tuesday)).isEmpty())
        assertEquals(listOf(task), focus.copy(tasksHiddenIn = setOf("other")).visibleTasks(listOf(task, other)))
        assertNotEquals(focus.signature(), focus.copy(keptInFocus = emptySet()).signature())
    }

    @Test
    fun enteringFocusFadesTheOtherDatesOfASeriesButNotTheSelectedOne() {
        val monday = event("other/weekly", 100, repeats = true).event.copy(collectionHref = "other")
        val tuesday = monday.copy(startsAtMillis = 200, endsAtMillis = 201)
        val old = CalendarUiState(events = listOf(monday, tuesday))
        val focus = CollectionVisibility(focus = setOf("mine"), keptInFocus = setOf(tuesday.selectionKey))
        val entered = withVisibilityExit(old, old.copy(events = listOf(tuesday), collectionVisibility = focus))
        assertEquals(setOf(monday.selectionKey), entered.hidden)
        assertEquals(setOf(monday, tuesday), entered.state.events.toSet())
        // Deselecting it lets it go the same way.
        val deselected = withVisibilityExit(
            old.copy(events = listOf(tuesday), collectionVisibility = focus),
            old.copy(events = emptyList(), collectionVisibility = focus.copy(keptInFocus = emptySet())),
        )
        assertEquals(setOf(tuesday.selectionKey), deselected.hidden)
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

    private fun event(href: String, start: Long, repeats: Boolean) = DetailSheet.Event(
        EventEntity(
            uid = href, collectionHref = "mine", resourceHref = href, title = href, description = null, location = null,
            startsAtMillis = start, endsAtMillis = start + 1, allDay = false,
            recurrenceRule = if (repeats) "FREQ=WEEKLY" else null, isRecurring = repeats, color = 0,
        ),
    )

    @Test
    fun occurrencesOfASeriesAreSelectedOnTheirOwn() {
        val selection = CalendarSelection()
        selection.toggle(event("weekly", 100, repeats = true))
        selection.toggle(event("weekly", 200, repeats = true))
        selection.toggle(event("single", 100, repeats = false))
        assertEquals(3, selection.items.size)
        selection.toggle(event("weekly", 100, repeats = true))
        assertEquals(setOf("weekly@200", "single"), selection.items.keys.toSet())
    }

    @Test
    fun deletingASelectionOnlyTakesWhatWasChosen() {
        val items = listOf(
            event("weekly", 300, repeats = true), event("weekly", 100, repeats = true), event("daily", 200, repeats = true),
            event("single", 50, repeats = false), DetailSheet.Task(task),
        )
        fun writes(scope: EventDeleteScope) = selectionDeletes(items, scope).filter { it.resourceHref in setOf("weekly", "daily") }
            .map { Triple(it.resourceHref, it.scope, it.occurrenceStartMillis) }

        assertEquals(
            listOf(
                Triple("weekly", EventDeleteScope.This, 100L), Triple("weekly", EventDeleteScope.This, 300L),
                Triple("daily", EventDeleteScope.This, 200L),
            ),
            writes(EventDeleteScope.This),
        )
        assertEquals(
            listOf(
                Triple("weekly", EventDeleteScope.ThisAndFollowing, 100L),
                Triple("daily", EventDeleteScope.ThisAndFollowing, 200L),
            ),
            writes(EventDeleteScope.ThisAndFollowing),
        )
        assertEquals(
            listOf<Triple<String, EventDeleteScope, Long?>>(
                Triple("weekly", EventDeleteScope.All, null), Triple("daily", EventDeleteScope.All, null),
            ),
            writes(EventDeleteScope.All),
        )
        for (scope in EventDeleteScope.entries) {
            val deletes = selectionDeletes(items, scope)
            assertEquals(items.map { it.selectionKey }.toSet(), deletes.flatMap { it.keys }.toSet())
            assertEquals(1, deletes.count { it.resourceHref == "single" })
            assertEquals(1, deletes.count { it.isTask })
        }
    }

    @Test
    fun aDraggedEditorNeverCoversTheDraft() {
        val window = Size(1440f, 900f)
        val popup = Size(480f, 820f)
        val draft = Rect(600f, 300f, 780f, 600f)
        for (x in -100..1500 step 20) for (y in -100..900 step 100) {
            val bounds = popupPlacement(window, popup, draft, 14f, preferred = Offset(x.toFloat(), y.toFloat()))
            assertFalse(bounds.overlaps(draft), "$bounds covers the draft")
            assertEquals(Size(480f, 820f), bounds.size)
            assertTrue(bounds.left >= 14f && bounds.right <= 1426f && bounds.top >= 14f && bounds.bottom <= 886f)
        }
        // On either side it goes exactly where it is put.
        assertEquals(Offset(40f, 50f), popupPlacement(window, popup, draft, 14f, preferred = Offset(40f, 50f)).topLeft)
        assertEquals(Offset(900f, 20f), popupPlacement(window, popup, draft, 14f, preferred = Offset(900f, 20f)).topLeft)
        // A little over the draft, it stays on the side it is nearer to.
        assertEquals(106f, popupPlacement(window, popup, draft, 14f, preferred = Offset(200f, 50f)).left)
        assertEquals(794f, popupPlacement(window, popup, draft, 14f, preferred = Offset(700f, 50f)).left)
    }

    @Test
    fun aDraftThatFillsTheWindowLeavesTheEditorUsable() {
        val bounds = popupPlacement(Size(1440f, 900f), Size(480f, 820f), Rect(330f, 90f, 1430f, 900f), 14f, preferred = Offset(700f, 50f))
        assertEquals(Size(480f, 820f), bounds.size)
        assertEquals(14f, bounds.left)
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
    fun longDetailsUseAvailableHeightWithoutSqueezingTextBesideTheSource() {
        val window = Size(940f, 1100f)
        val card = Rect(240f, 400f, 700f, 480f)
        for (height in listOf(980f, 1400f)) {
            val rect = popupPlacement(window, Size(480f, height), card, 14f, preserveSize = true)
            assertEquals(480f, rect.width)
            assertEquals(minOf(height, 1072f), rect.height)
            assertTrue(rect.top >= 14f && rect.bottom <= 1086f)
        }
    }

    /** Where a card has fractions of a pixel, no rounding may take the window over it. */
    @Test
    fun aWindowGoesBesideItsCardWhereverThatIs() {
        for (step in 0..400) {
            val card = Rect(354f, 498f + step * 0.013f, 530f + step * 0.037f, 519f + step * 0.013f)
            val rect = popupPlacement(Size(1280f, 800f), Size(480f, 665f), card, 14f, preserveSize = true)
            assertTrue(!rect.overlaps(card), "$rect covers $card")
        }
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
