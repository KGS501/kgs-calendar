package com.kgs.calendar.ui.timeline

import com.kgs.calendar.time.*
import kotlinx.datetime.*
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.assertContentDescriptionContains
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.kgs.calendar.data.local.entity.EventEntity
import com.kgs.calendar.data.settings.AppThemeMode
import com.kgs.calendar.data.settings.TaskColorMode
import com.kgs.calendar.ui.AllDayItems
import com.kgs.calendar.ui.AllDayViewportOverlay
import com.kgs.calendar.ui.calendar.toDayPage
import com.kgs.calendar.ui.theme.KgsCalendarTheme
import kotlinx.datetime.LocalDate
import com.kgs.calendar.time.ZoneId
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class AllDayCollisionInstrumentedTest {
    @get:Rule val rule = createComposeRule()
    private val october1 = LocalDate.of(2026, 10, 1)
    private val offset = mutableFloatStateOf(0f)
    private val expanded = mutableStateOf(false)
    private val events = listOf(event("1", -20, 20), event("2", -10, 10), event("3", -4, 0),
        event("4", 0, 8), event("5", 0, 0))
    private val collisionTag = "timeline-all-day-overflow:${october1.toDayPage()}:2"
    private fun tag(title: String): String = events.single { it.title == title }.let {
        "timeline-all-day-item-event:${it.resourceHref}:${it.startsAtMillis}"
    }

    @Test fun collisionCardSeparatesBothEventsAndOpensTheFullLayout() {
        show(initialDays = -1f)
        rule.onNodeWithTag(collisionTag).assertHasClickAction()
        val marker = rule.onNodeWithTag(collisionTag).fetchSemanticsNode().boundsInRoot
        val left = rule.onNodeWithTag(tag("3")).fetchSemanticsNode().boundsInRoot
        val right = rule.onNodeWithTag(tag("4")).fetchSemanticsNode().boundsInRoot
        assertTrue(left.right <= marker.left + 1f)
        assertTrue(marker.right <= right.left + 1f)
        assertTrue(abs(left.top - right.top) <= 1f)
        rule.onNodeWithTag("timeline-all-day-overflow:${october1.toDayPage()}:3").assertDoesNotExist()
        rule.onNodeWithTag(collisionTag).assertContentDescriptionContains("5", substring = true)
        capture("collapsed")
        rule.onNodeWithTag(collisionTag).performClick()
        rule.waitForIdle()
        rule.onNodeWithTag(collisionTag).assertDoesNotExist()
        rule.onNodeWithTag(tag("5")).assertExists()
        val expandedLeft = rule.onNodeWithTag(tag("3")).fetchSemanticsNode().boundsInRoot
        val expandedRight = rule.onNodeWithTag(tag("4")).fetchSemanticsNode().boundsInRoot
        assertTrue(abs(expandedLeft.top - expandedRight.top) > 10f)
        assertTrue(expandedLeft.right > left.right)
        assertTrue(expandedRight.left < right.left)
        capture("expanded")
    }

    @Test fun existingCardMovesUpAndEventRetractionFollowsScrollAndStopsWithTheFinger() {
        val day = show()
        rule.onNodeWithTag(collisionTag).assertDoesNotExist()
        val resting = rule.onNodeWithTag("timeline-all-day-overflow:${october1.toDayPage()}:3")
            .fetchSemanticsNode().boundsInRoot
        rule.mainClock.autoAdvance = false
        fun move(days: Float) {
            rule.runOnIdle { offset.floatValue = -day * days }
            rule.mainClock.advanceTimeByFrame()
        }
        fun width() = rule.onNodeWithTag(collisionTag).fetchSemanticsNode().boundsInRoot.width
        move(0.25f)
        val quarterWidth = width()
        val quarterEvent = rule.onNodeWithTag(tag("3")).fetchSemanticsNode().boundsInRoot
        assertEquals(day, quarterWidth, 2f)
        val quarterTop = rule.onNodeWithTag(collisionTag).fetchSemanticsNode().boundsInRoot.top
        assertEquals(resting.top - with(rule.density) { 29.dp.toPx() } * 0.25f, quarterTop, 2f)
        rule.mainClock.advanceTimeBy(600)
        assertEquals("Holding the finger must hold the card", quarterWidth, width(), 1f)
        assertEquals(quarterTop, rule.onNodeWithTag(collisionTag).fetchSemanticsNode().boundsInRoot.top, 1f)
        assertEquals(quarterEvent.right, rule.onNodeWithTag(tag("3")).fetchSemanticsNode().boundsInRoot.right, 1f)
        capture("quarter-entry")
        move(0.5f)
        assertEquals(day, width(), 2f)
        capture("half-entry")
        move(1f)
        assertEquals(day, width(), 2f)
        move(1.5f)
        assertEquals(day, width(), 2f)
        capture("half-exit")
        move(0.25f)
        assertEquals("Reversing the gesture must reverse the geometry", quarterWidth, width(), 1f)
        assertEquals(quarterTop, rule.onNodeWithTag(collisionTag).fetchSemanticsNode().boundsInRoot.top, 1f)
        move(0f)
        // Resume Android drawing before inspecting the new resting-row semantics.
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        rule.onNodeWithTag(collisionTag).assertDoesNotExist()
        assertEquals(resting.top, rule.onNodeWithTag("timeline-all-day-overflow:${october1.toDayPage()}:3")
            .fetchSemanticsNode().boundsInRoot.top, 1f)
    }

    @Test fun outgoingDayRetainsCollisionUntilItsLastVisiblePixel() {
        val day = show(initialDays = -1f, dark = true)
        rule.runOnIdle { offset.floatValue = -day * 1.75f }
        rule.waitForIdle()
        rule.onNodeWithTag(collisionTag).assertHasClickAction()
        capture("dark-partial-day")
        rule.runOnIdle { offset.floatValue = -day * 2f }
        rule.waitForIdle()
        rule.onNodeWithTag(collisionTag).assertDoesNotExist()
        rule.onNodeWithTag(tag("3")).assertDoesNotExist()
        assertTrue(rule.onNodeWithTag(tag("4")).fetchSemanticsNode().boundsInRoot.width > day * 2f)
    }

    private fun show(initialDays: Float = 0f, dark: Boolean = false): Float {
        val day = with(rule.density) { 100.dp.toPx() }
        offset.floatValue = day * initialDays
        val items = AllDayItems(events, emptyList())
        rule.setContent {
            KgsCalendarTheme(themeMode = AppThemeMode.KgsBlue, darkTheme = dark, priorityAnimationsEnabled = false) {
                Box(Modifier.width(300.dp).height(180.dp).background(MaterialTheme.colorScheme.background)) {
                    AllDayViewportOverlay(items = items, taskColorMode = TaskColorMode.Collection,
                        anchorPage = october1.minusDays(2).toDayPage(), anchorOffsetPx = offset.floatValue,
                        dayWidthPx = day, dayStepPx = day, viewportWidthPx = day * 3,
                        topOffset = 0.dp, height = 180.dp, timedGridTopPadding = 0.dp,
                        hourHeightDp = 60f, timeScrollPx = { 0 }, defaultEventDurationMinutes = 60,
                        draftEvent = null, onDraftTap = {}, onAllDaySlotSelected = {},
                        onEventMoved = { _, _, _, _, _ -> }, onTaskMoved = { _, _, _, _, _ -> },
                        onEventMovedAllDay = { _, _, _ -> }, onTaskMovedAllDay = { _, _, _ -> },
                        maxVisibleItems = 4, expanded = expanded.value, onExpandedChange = { expanded.value = it },
                        onTaskStatusChanged = { _, _ -> }, onDetail = {})
                }
            }
        }
        rule.waitForIdle()
        return day
    }

    /** Optional review artifacts; screenshot hardware is not part of the layout assertions. */
    private fun capture(name: String) {
        if (InstrumentationRegistry.getArguments().getString("captureAllDay") != "true") return
        var bitmap: Bitmap? = null
        for (attempt in 0..2) {
            try {
                bitmap = rule.onNodeWithTag("timeline-all-day-overlay").captureToImage().asAndroidBitmap()
                break
            } catch (error: androidx.compose.ui.test.ComposeTimeoutException) {
                if (attempt == 2) throw error
                rule.waitForIdle()
            }
        }
        val directory = InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null)!!
        File(directory, "all-day-$name.png").outputStream().use {
            requireNotNull(bitmap).compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private fun event(title: String, start: Int, end: Int): EventEntity {
        val zone = ZoneId.systemDefault()
        return EventEntity(uid = title, collectionHref = "test", resourceHref = "test/$title.ics",
            title = title, description = null, location = null,
            startsAtMillis = october1.plusDays(start.toLong()).atStartOfDay(zone).toInstant().toEpochMilli(),
            endsAtMillis = october1.plusDays(end.toLong() + 1).atStartOfDay(zone).toInstant().toEpochMilli(),
            allDay = true, recurrenceRule = null, isRecurring = false, color = 0xFF2088E5.toInt())
    }
}
