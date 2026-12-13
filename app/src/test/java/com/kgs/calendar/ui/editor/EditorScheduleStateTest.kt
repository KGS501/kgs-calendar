package com.kgs.calendar.ui.editor

import com.kgs.calendar.time.*
import kotlinx.datetime.*
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import com.kgs.calendar.ui.shell.newEventSchedule
import com.kgs.calendar.ui.shell.newTaskSchedule
import com.kgs.calendar.data.settings.TaskDefaultDates

class EditorScheduleStateTest {
    private val date = LocalDate.of(2026, 7, 10)
    private val initialPreview = EditorSchedulePreview(
        date = date,
        start = LocalTime.of(9, 0),
        end = LocalTime.of(10, 0),
        allDay = false,
    )
    private val initial = EditorScheduleState(
        startDateText = date.toString(),
        endDateText = date.toString(),
        startTimeText = "09:00",
        endTimeText = "10:00",
        hasStartDate = true,
        hasEndDate = true,
        hasStartTime = true,
        hasEndTime = true,
        allDay = false,
        lastValidPreview = initialPreview,
    )

    @Test
    fun reschedulingKeepsTheLastChosenDurationAcrossMidnightAndYearEnd() {
        val moved = initial.copy(endTimeText = "10:45").moveEventStart(dateText = "2026-12-31")
        assertEquals("2026-12-31", moved.endDateText)
        val late = moved.moveEventStart(timeText = "23:30")
        assertEquals("2027-01-01", late.endDateText)
        assertEquals("01:15", late.endTimeText)
        assertEquals("10:45", late.moveEventStart(timeText = "09:00").endTimeText)
    }

    @Test
    fun movingAllDayEventsPreservesInclusiveLength() {
        val moved = initial.copy(allDay = true, endDateText = "2026-07-12")
            .moveEventStart(dateText = "2028-02-28")
        assertEquals("2028-03-01", moved.endDateText)
        assertEquals(true, moved.lastValidPreview?.allDay)
    }

    @Test
    fun zeroLengthEventsMoveAndInvalidEndsStayEditable() {
        val instant = initial.copy(endTimeText = "09:00").moveEventStart(timeText = "11:00")
        assertEquals("11:00", instant.endTimeText)
        assertEquals(LocalTime.of(11, 0), instant.lastValidPreview?.start)
        assertEquals("08:00", initial.copy(endTimeText = "08:00").moveEventStart(timeText = "07:00").endTimeText)
        assertEquals("10:", initial.copy(endTimeText = "10:").moveEventStart(timeText = "07:00").endTimeText)
    }

    @Test
    fun lateDraftsKeepConfiguredDurationAndDueOnlyTasksStayOnSelectedDay() {
        val now = LocalTime.of(22, 30)
        val event = newEventSchedule(date, now, 90)
        assertEquals("2026-07-11", event.endDateText)
        assertEquals("00:30", event.endTimeText)
        val task = newTaskSchedule(date, now, false, true, TaskDefaultDates.StartAndDue, true, 90)
        assertEquals(event.endDateText, task.endDateText)
        assertEquals(event.endTimeText, task.endTimeText)
        val dueOnly = newTaskSchedule(date, now, false, true, TaskDefaultDates.Due, true, 90)
        assertEquals(date.toString(), dueOnly.endDateText)
    }

    @Test
    fun timelineMoveUpdatesEditorFields() {
        val moved = initial.applyTimelineChange(
            EditorSchedulePreview(
                date = date.plusDays(1),
                start = LocalTime.of(10, 15),
                end = LocalTime.of(11, 15),
                allDay = false,
            ),
        )

        assertEquals("2026-07-11", moved.startDateText)
        assertEquals("2026-07-11", moved.endDateText)
        assertEquals("10:15", moved.startTimeText)
        assertEquals("11:15", moved.endTimeText)
        assertEquals(moved.lastValidPreview, moved.recalculatePreview().lastValidPreview)
    }

    @Test
    fun invalidFieldTextKeepsLastValidPreview() {
        val invalid = initial.copy(startTimeText = "10:").recalculatePreview()

        assertEquals(initial.lastValidPreview, invalid.lastValidPreview)
    }

    @Test
    fun invalidRangeKeepsLastValidPreview() {
        val invalid = initial.copy(startTimeText = "11:00", endTimeText = "10:00").recalculatePreview()

        assertEquals(initial.lastValidPreview, invalid.lastValidPreview)
    }

    @Test
    fun allDayTimelineChangeNormalizesFlagsAndTimes() {
        val moved = initial.applyTimelineChange(
            EditorSchedulePreview(
                date = date.plusDays(2),
                start = LocalTime.MIDNIGHT,
                end = LocalTime.of(23, 59),
                allDay = true,
            ),
        )

        assertEquals(true, moved.hasStartDate)
        assertEquals(true, moved.hasEndDate)
        assertEquals(false, moved.hasStartTime)
        assertEquals(false, moved.hasEndTime)
        assertEquals("00:00", moved.startTimeText)
        assertEquals("23:59", moved.endTimeText)
    }

    @Test
    fun validUnscheduledStateClearsPreview() {
        val unscheduled = initial.copy(
            hasStartDate = false,
            hasEndDate = false,
            hasStartTime = false,
            hasEndTime = false,
        ).recalculatePreview()

        assertNull(unscheduled.lastValidPreview)
    }
}
