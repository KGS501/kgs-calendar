package com.kgs.calendar.ui.shell

import com.kgs.calendar.ui.CreationSheet
import com.kgs.calendar.ui.EditorTransferDraft
import com.kgs.calendar.ui.editor.DraftCodec
import com.kgs.calendar.ui.editor.EditorDraftFields
import com.kgs.calendar.ui.editor.EditorDraftStore
import com.kgs.calendar.ui.editor.EditorSchedulePreview
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime

/** What the keyboard may replace without asking, and what back closes first. */
class EditorInputTest {
    private val day = LocalDate(2026, 12, 26)
    private val schedule = newEventSchedule(day, LocalTime(9, 10), 60)
    private val drafts = EditorDraftStore()
    private val shell = CalendarShellUiState(schedule, 0, drafts)

    private fun title() = EditorDraftFields(drafts, shell.editorDraftId).newState("title", DraftCodec.Text) { "" }
    private fun slot(hour: Int) = EditorSchedulePreview(day, LocalTime(hour, 0), LocalTime(hour + 1, 0))

    @Test
    fun onlyWhatTheUserEnteredCounts() {
        assertFalse(shell.editorHasInput)
        shell.openEventCreation(schedule, 0)
        val title = title()
        assertFalse(shell.editorHasInput)
        title.value = "Dentist"
        assertTrue(shell.editorHasInput)
        title.value = ""
        assertFalse(shell.editorHasInput)
        shell.moveDraft(slot(15))
        assertTrue(shell.editorHasInput)
        shell.closeCreationSheet()
        assertFalse(shell.editorHasInput)
    }

    @Test
    fun choosingAnotherSlotIsNotInputYet() {
        shell.selectDraftSlot(slot(10), 0)
        title()
        shell.selectDraftSlot(slot(12), 0)
        assertFalse(shell.editorHasInput)
    }

    @Test
    fun switchingTheEditorsTypeKeepsTrackOfInput() {
        shell.openEventCreation(schedule, 0)
        title()
        shell.switchEditor(EditorTransferDraft(), CreationSheet.Task, null, day)
        title()
        assertFalse(shell.editorHasInput)
        shell.switchEditor(EditorTransferDraft(), CreationSheet.EventFull, null, day)
        title().value = "Dentist"
        shell.switchEditor(EditorTransferDraft(title = "Dentist"), CreationSheet.Task, null, day)
        EditorDraftFields(drafts, shell.editorDraftId).newState("title", DraftCodec.Text) { "Dentist" }
        assertTrue(shell.editorHasInput)
    }

    @Test
    fun aSearchOpenedOverTheEditorClosesFirst() {
        shell.openEventCreation(schedule, 0)
        shell.openSearch()
        assertTrue(shell.pageOpenedOverEditor)
        shell.closeSearch()
        assertFalse(shell.pageOpenedOverEditor)
        // An editor opened from the search is what goes first.
        shell.closeCreationSheet()
        shell.openSearch()
        shell.selectDraftSlot(slot(10), 0)
        assertFalse(shell.pageOpenedOverEditor)
    }

    @Test
    fun floatingWindowsLeaveTheCalendarUncovered() {
        shell.openEventCreation(schedule, 0)
        assertFalse(shell.calendarCovered)
        shell.openTaskDrawer()
        assertTrue(shell.calendarCovered)
    }
}
