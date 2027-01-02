package com.kgs.calendar.ui.timeline

import com.kgs.calendar.time.*
import kotlinx.datetime.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onParent
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.kgs.calendar.data.local.entity.EventEntity
import com.kgs.calendar.data.local.entity.TaskEntity
import com.kgs.calendar.data.settings.AppThemeMode
import com.kgs.calendar.domain.model.CalendarViewMode
import com.kgs.calendar.ui.CalendarUiState
import com.kgs.calendar.ui.DayHeaderHeight
import com.kgs.calendar.ui.TimelineView
import com.kgs.calendar.ui.theme.KgsCalendarTheme
import kotlinx.datetime.LocalDate
import com.kgs.calendar.time.ZoneId
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class TimelineAllDayDragInstrumentedTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val date = LocalDate.of(2026, 7, 10)
    private val zone = ZoneId.systemDefault()

    @Test
    fun eventHoverReservesEmptyAllDayLaneAndCommitsDisplayedTarget() {
        val event = event(
            resourceHref = "events/timed.ics",
            title = "Timed event",
            startHour = 9,
        )
        val dropped = AtomicReference<Pair<String, LocalDate>?>()
        setTimeline(
            events = listOf(event),
            tasks = emptyList(),
            onEventMovedAllDay = { href, targetDate -> dropped.set(href to targetDate) },
        )

        val card = composeRule.onNodeWithTag("timeline-timed-event-${event.resourceHref}")
        val targetRootY = with(composeRule.density) { (DayHeaderHeight + 8.dp).toPx() }
        val deltaY = targetRootY - card.fetchSemanticsNode().boundsInRoot.center.y
        card.pickUpTimedCard()
        composeRule.onRoot().performTouchInput { moveBy(Offset(0f, deltaY)) }

        composeRule.onNodeWithTag("timeline-all-day-reservation-$date-0").fetchSemanticsNode()
        card.performTouchInput { up() }
        composeRule.waitForIdle()

        assertEquals(event.resourceHref to date, dropped.get())
    }

    @Test
    fun taskHoverUsesNextLaneAndReservationCollapsesWhenPointerLeaves() {
        val occupied = event(
            resourceHref = "events/all-day.ics",
            title = "Occupied lane",
            startHour = 0,
            allDay = true,
        )
        val task = task(resourceHref = "tasks/timed.ics", title = "Timed task", startHour = 10)
        val dropped = AtomicReference<Pair<String, LocalDate>?>()
        setTimeline(
            events = listOf(occupied),
            tasks = listOf(task),
            onTaskMovedAllDay = { href, targetDate -> dropped.set(href to targetDate) },
        )

        val card = composeRule.onNodeWithTag("timeline-timed-task-${task.resourceHref}")
        val targetRootY = with(composeRule.density) { (DayHeaderHeight + 8.dp).toPx() }
        val deltaY = targetRootY - card.fetchSemanticsNode().boundsInRoot.center.y
        card.pickUpTimedCard()
        composeRule.onRoot().performTouchInput { moveBy(Offset(0f, deltaY)) }
        composeRule.onNodeWithTag("timeline-all-day-reservation-$date-1").fetchSemanticsNode()

        val leaveDistance = with(composeRule.density) { 80.dp.toPx() }
        card.performTouchInput { moveBy(Offset(0f, leaveDistance), delayMillis = 180) }
        composeRule.onAllNodesWithTag("timeline-all-day-reservation-$date-1").assertCountEquals(0)

        card.performTouchInput { moveBy(Offset(0f, -leaveDistance), delayMillis = 180) }
        composeRule.onNodeWithTag("timeline-all-day-reservation-$date-1").fetchSemanticsNode()
        card.performTouchInput { up() }
        composeRule.waitForIdle()

        assertEquals(task.resourceHref to date, dropped.get())
    }

    @Test
    fun timedEventDragOverlayKeepsTitleAndLocationInCardLayout() {
        val event = event(
            resourceHref = "events/located.ics",
            title = "Located event",
            startHour = 9,
            location = "Conference room",
        )
        setTimeline(events = listOf(event), tasks = emptyList())

        val card = composeRule.onNodeWithTag("timeline-timed-event-${event.resourceHref}")
        card.pickUpTimedCard()
        composeRule.onRoot().performTouchInput { moveBy(Offset(0f, 8.dp.toPx())) }

        composeRule.onNodeWithTag("timeline-drag-overlay-title").fetchSemanticsNode()
        composeRule.onNodeWithTag("timeline-drag-overlay-location").fetchSemanticsNode()
        val overlayBounds = composeRule.onNodeWithTag("timeline-drag-overlay").fetchSemanticsNode().boundsInRoot
        val titleBounds = composeRule.onNodeWithTag("timeline-drag-overlay-title").fetchSemanticsNode().boundsInRoot
        assertTrue(titleBounds.center.y < overlayBounds.center.y)

        card.performTouchInput { cancel() }
    }

    @Test
    fun droppedTimedEventStaysAtOptimisticTargetUntilStateCommits() {
        val event = event(
            resourceHref = "events/optimistic.ics",
            title = "Optimistic event",
            startHour = 9,
        )
        val events = mutableStateListOf(event)
        val dropped = AtomicReference<Triple<LocalDate, LocalTime, LocalTime>>()
        setTimeline(
            events = events,
            tasks = emptyList(),
            onEventMoved = { _, _, day, start, end -> dropped.set(Triple(day, start, end)) },
        )

        val card = composeRule.onNodeWithTag("timeline-timed-event-${event.resourceHref}")
        card.pickUpTimedCard()
        val overlay = composeRule.onNodeWithTag("timeline-drag-overlay")
        composeRule.onRoot().performTouchInput {
            moveBy(Offset(0f, 60.dp.toPx()))
            up()
        }
        composeRule.waitForIdle()

        assertEquals(Triple(date, LocalTime(10, 0), LocalTime(11, 0)), dropped.get())
        overlay.assertExists()
        composeRule.runOnIdle {
            events[0] = event.copy(startsAtMillis = event.endsAtMillis, endsAtMillis = event.endsAtMillis + 3_600_000L)
        }
        overlay.assertDoesNotExist()
    }

    @Test
    fun timedDragOverlayUsesASubtlePickupLift() {
        val event = event(
            resourceHref = "events/anchored.ics",
            title = "Anchored event",
            startHour = 9,
        )
        setTimeline(events = listOf(event), tasks = emptyList())

        val card = composeRule.onNodeWithTag("timeline-timed-event-${event.resourceHref}")
        val sourceBounds = card.fetchSemanticsNode().boundsInRoot
        card.pickUpTimedCard(nearBottom = true)

        val overlayTop = composeRule.onNodeWithTag("timeline-drag-overlay").fetchSemanticsNode().boundsInRoot.top
        val pickupLift = sourceBounds.top - overlayTop
        val minimumLift = with(composeRule.density) { 0.5.dp.toPx() }
        val maximumLift = with(composeRule.density) { 2.dp.toPx() }
        assertTrue(
            "Drag overlay pickup lift should stay subtle: source=${sourceBounds.top}, " +
                "overlay=$overlayTop, lift=$pickupLift",
            pickupLift in minimumLift..maximumLift,
        )

        card.performTouchInput { cancel() }
    }

    @Test
    fun allDayEventPreviewUsesDefaultTimedDurationAfterLeavingAllDayBand() {
        val event = event(
            resourceHref = "events/all-day-duration.ics",
            title = "Two hour preview",
            startHour = 0,
            allDay = true,
        )
        setTimeline(
            events = listOf(event),
            tasks = emptyList(),
            defaultEventDurationMinutes = 120,
        )

        val chip = composeRule.onNodeWithText(event.title).onParent()
        val preview = composeRule.onNodeWithTag("timeline-all-day-item-event:${event.resourceHref}:${event.startsAtMillis}")
        val dragDistance = with(composeRule.density) { 120.dp.toPx() }
        chip.performTouchInput {
            down(center)
            advanceEventTime(700)
            moveBy(Offset(0f, dragDistance), delayMillis = 220)
        }
        val expectedHeight = with(composeRule.density) { 120.dp.toPx() }
        val tolerance = with(composeRule.density) { 2.dp.toPx() }
        composeRule.waitUntil(timeoutMillis = 1_000) {
            abs(preview.fetchSemanticsNode().boundsInRoot.height - expectedHeight) <= tolerance
        }

        chip.performTouchInput { cancel() }
    }

    @Test
    fun allDayCardsKeepSingleAndMultiDayWidths() {
        val single = event(
            resourceHref = "events/single-day-width.ics",
            title = "Single day width",
            startHour = 0,
            allDay = true,
        )
        val multi = event(
            resourceHref = "events/multi-day-width.ics",
            title = "Multi day width",
            startHour = 0,
            allDay = true,
            allDayDayCount = 3,
        )
        setTimeline(
            events = listOf(single, multi),
            tasks = emptyList(),
            selectedView = CalendarViewMode.ThreeDay,
        )

        val singleWidth = composeRule
            .onNodeWithTag("timeline-all-day-item-event:${single.resourceHref}:${single.startsAtMillis}")
            .fetchSemanticsNode()
            .boundsInRoot
            .width
        val multiWidth = composeRule
            .onNodeWithTag("timeline-all-day-item-event:${multi.resourceHref}:${multi.startsAtMillis}")
            .fetchSemanticsNode()
            .boundsInRoot
            .width

        assertTrue("Single-day card should retain a full day-column width", singleWidth > 100f)
        assertTrue(
            "Multi-day card should span its three day columns: single=$singleWidth, multi=$multiWidth",
            multiWidth > singleWidth * 2.5f,
        )
    }

    private fun SemanticsNodeInteraction.pickUpTimedCard(nearBottom: Boolean = false) {
        assertIsDisplayed().performTouchInput {
            down(if (nearBottom) Offset(center.x, height - 8.dp.toPx()) else center)
        }
        // Wait for the long press to create the overlay before moving the pointer.
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("timeline-drag-overlay").fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun setTimeline(
        events: List<EventEntity>,
        tasks: List<TaskEntity>,
        defaultEventDurationMinutes: Int = 60,
        selectedView: CalendarViewMode = CalendarViewMode.Day,
        onEventMoved: (String, Long, LocalDate, LocalTime, LocalTime) -> Unit = { _, _, _, _, _ -> },
        onEventMovedAllDay: (String, LocalDate) -> Unit = { _, _ -> },
        onTaskMovedAllDay: (String, LocalDate) -> Unit = { _, _ -> },
    ) {
        composeRule.setContent {
            var hourHeightDp by remember { mutableFloatStateOf(60f) }
            // Start at 08:00 so the 09:00 and 10:00 cards fit even on small phones.
            val initialScrollPx = with(LocalDensity.current) { (8 * hourHeightDp).dp.roundToPx() }
            val scroll = rememberScrollState(initial = initialScrollPx)
            KgsCalendarTheme(
                themeMode = AppThemeMode.KgsBlue,
                darkTheme = false,
                priorityAnimationsEnabled = false,
            ) {
                TimelineView(
                    state = CalendarUiState(
                        selectedDate = date,
                        selectedView = selectedView,
                        events = events.toList(),
                        datedTasks = tasks,
                        defaultEventDurationMinutes = defaultEventDurationMinutes,
                        priorityAnimationsEnabled = false,
                    ),
                    selectedView = selectedView,
                    onDateSelected = {},
                    onViewSelected = {},
                    onMultiDayCountChanged = {},
                    onTaskStatusChanged = { _, _ -> },
                    onEventMoved = onEventMoved,
                    onTaskMoved = { _, _, _, _, _ -> },
                    onEventMovedAllDay = { href, _, targetDate -> onEventMovedAllDay(href, targetDate) },
                    onTaskMovedAllDay = { href, _, targetDate -> onTaskMovedAllDay(href, targetDate) },
                    onSlotSelected = { _, _ -> },
                    onAllDaySlotSelected = {},
                    draftEvent = null,
                    onDraftEventChanged = {},
                    onDraftInteraction = {},
                    onDraftTap = {},
                    timelineBottomInset = 0.dp,
                    onDetail = {},
                    timeScroll = scroll,
                    hourHeightDp = hourHeightDp,
                    onHourHeightChange = { hourHeightDp = it },
                    initialTimeScrollApplied = true,
                    onInitialTimeScrollApplied = {},
                    monthMorphDay = date,
                )
            }
        }
        composeRule.waitForIdle()
    }

    private fun event(
        resourceHref: String,
        title: String,
        startHour: Int,
        allDay: Boolean = false,
        location: String? = null,
        allDayDayCount: Int = 1,
    ): EventEntity {
        val start = date.atTime(startHour, 0).atZone(zone).toInstant().toEpochMilli()
        val end = if (allDay) {
            date.plusDays(allDayDayCount.toLong()).atStartOfDay(zone).toInstant().toEpochMilli()
        } else {
            date.atTime(startHour + 1, 0).atZone(zone).toInstant().toEpochMilli()
        }
        return EventEntity(
            uid = resourceHref,
            collectionHref = "local",
            resourceHref = resourceHref,
            title = title,
            description = null,
            location = location,
            startsAtMillis = start,
            endsAtMillis = end,
            allDay = allDay,
            recurrenceRule = null,
            isRecurring = false,
            color = 0xFF2563A8.toInt(),
        )
    }

    private fun task(resourceHref: String, title: String, startHour: Int): TaskEntity {
        val start = date.atTime(startHour, 0).atZone(zone).toInstant().toEpochMilli()
        val end = date.atTime(startHour + 1, 0).atZone(zone).toInstant().toEpochMilli()
        return TaskEntity(
            uid = resourceHref,
            collectionHref = "local",
            resourceHref = resourceHref,
            title = title,
            notes = null,
            dueAtMillis = end,
            startAtMillis = start,
            completedAtMillis = null,
            isCompleted = false,
            priority = 5,
            color = 0xFF0F766E.toInt(),
        )
    }
}
