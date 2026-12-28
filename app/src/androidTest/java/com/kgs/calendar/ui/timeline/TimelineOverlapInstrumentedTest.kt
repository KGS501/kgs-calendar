package com.kgs.calendar.ui.timeline

import android.graphics.Bitmap
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.kgs.calendar.data.local.entity.EventEntity
import com.kgs.calendar.data.local.entity.TaskEntity
import com.kgs.calendar.data.settings.TaskColorMode
import com.kgs.calendar.domain.model.CalendarRange
import com.kgs.calendar.ui.DayTimedColumn
import com.kgs.calendar.ui.theme.KgsCalendarTheme
import java.io.File
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class TimelineOverlapInstrumentedTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun nestedCheckboxGetsTheTapAndSimultaneousTasksKeepTheirOwnColumns() {
        val day = LocalDate(2026, 12, 15)
        val midnight = CalendarRange(day, LocalDate(2026, 12, 16)).startMillis()
        fun at(minute: Int) = midnight + minute * 60_000L
        fun event(name: String, start: Int, end: Int) = EventEntity(
            uid = name, resourceHref = name, collectionHref = "demo", title = name,
            description = null, location = null, startsAtMillis = at(start), endsAtMillis = at(end),
            allDay = false, recurrenceRule = null, isRecurring = false, color = 0xff126653.toInt(),
        )
        fun task(name: String, start: Int, end: Int) = TaskEntity(
            uid = name, resourceHref = name, collectionHref = "demo", title = name, notes = null,
            startAtMillis = at(start), dueAtMillis = at(end), completedAtMillis = null, isCompleted = false,
            priority = null, color = 0xff255bbf.toInt(),
        )
        val events = listOf(event("Workshop", 0, 140), event("Meeting", 200, 300))
        var tasks by mutableStateOf(listOf(
            task("Call", 50, 80), task("Review", 90, 120), task("Follow-up", 130, 170),
            task("Same start", 200, 230), task("Notes", 310, 350), task("Email", 310, 350),
        ))
        var toggled: String? = null
        rule.setContent {
            KgsCalendarTheme(darkTheme = false) {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    DayTimedColumn(
                        day = day, hourHeightDp = 76f, dayWidthPx = { constraints.maxWidth.toFloat() },
                        taskColorMode = TaskColorMode.Collection, events = events, tasks = tasks,
                        draftEvent = null, onDraftEventChanged = {}, onDraftInteraction = {}, onDraftTap = {},
                        timeScroll = rememberScrollState(), gridViewportHeightPx = constraints.maxHeight,
                        onSlotSelected = { _, _ -> },
                        onTaskStatusChanged = { task, status ->
                            toggled = task.uid
                            tasks = tasks.map {
                                if (it.uid == task.uid) it.copy(status = status, isCompleted = status == "COMPLETED") else it
                            }
                        },
                        onEventMoved = { _, _, _, _, _ -> }, onTaskMoved = { _, _, _, _, _ -> },
                        onEventMovedAllDay = { _, _, _ -> }, onTaskMovedAllDay = { _, _, _ -> },
                        onDetail = {}, modifier = Modifier.fillMaxSize().testTag("overlap-grid"),
                    )
                }
            }
        }
        fun node(name: String) = rule.onNodeWithTag("timeline-timed-$name", useUnmergedTree = true)
        fun bounds(name: String) = node(name).fetchSemanticsNode().boundsInRoot
        val parent = bounds("event-Workshop")
        val nested = bounds("task-Call")
        assertTrue(nested.left > parent.left && nested.top > parent.top && nested.bottom < parent.bottom)
        assertEquals(parent.right, nested.right, 1f)
        assertTrue(bounds("event-Meeting").right <= bounds("task-Same start").left)
        assertTrue(bounds("task-Email").right <= bounds("task-Notes").left)
        node("task-Call").performTouchInput { click(Offset(14.dp.toPx(), 12.dp.toPx())) }
        rule.runOnIdle {
            assertEquals("Call", toggled)
            assertEquals(listOf("Call"), tasks.filter { it.isCompleted }.map { it.uid })
        }
        val bitmap = rule.onNodeWithTag("overlap-grid").captureToImage().asAndroidBitmap()
        val dir = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        File(dir, "timeline-overlap.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
