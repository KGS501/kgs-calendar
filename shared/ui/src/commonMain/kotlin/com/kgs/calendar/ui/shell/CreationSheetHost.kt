package com.kgs.calendar.ui

import com.kgs.calendar.time.*
import kotlinx.datetime.*
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import com.kgs.calendar.ui.res.stringResource
import com.kgs.calendar.ui.res.Res
import com.kgs.calendar.domain.source.isReadOnlyCollection
import com.kgs.calendar.ui.shell.CalendarShellUiState
import kotlinx.datetime.LocalDate

/** The event and task editor sheets: the low timeline draft and the full editors. */
@Composable
fun CreationSheetHost(
    viewModel: CalendarViewModel,
    state: CalendarUiState,
    shell: CalendarShellUiState,
    today: LocalDate,
    showHiddenSaveNotice: (collectionHref: String?, kind: HiddenSaveKind) -> Unit,
    onCloseSearch: () -> Unit,
) {
    // What was opened last goes first, so that leaving the search doesn't cost what the editor holds.
    val closePageOverEditor: (() -> Unit)? = when {
        !shell.pageOpenedOverEditor -> null
        shell.searchOpen -> onCloseSearch
        shell.taskDrawerOpen -> shell::closeTaskDrawer
        else -> null
    }
    val saveState by viewModel.edits.editorSave.collectAsState()
    val saving = saveState is EditorSaveState.Saving || saveState is EditorSaveState.Saved
    val creationSheet = shell.creationSheet
    if (creationSheet == CreationSheet.EventLow || creationSheet == CreationSheet.TaskLow) {
        KgsModalBottomSheet(
            onDismissRequest = shell::closeCreationSheet,
            onBackRequest = closePageOverEditor,
            containerColor = MaterialTheme.colorScheme.surface,
            initialSnap = SheetSnap.EditorTiny,
            dimBackground = false,
            dismissOnOutsideTap = false,
            collapseRequest = shell.creationCollapseRequest,
            expandRequest = shell.creationExpandRequest,
            collapseSnap = SheetSnap.EditorTiny,
            anchorMode = SheetAnchorMode.Editor,
            onSnapChanged = shell::onEditorSnapChanged,
            separationShadow = true,
            followFoldPosture = true,
            bookPane = shell.creationBookPane,
        ) {
            val closeAnimated = LocalSheetCloseAnimator.current
            val trackSave = editorSaveTracker(viewModel, shell, closeAnimated, showHiddenSaveNotice)
            EditorTypeTransition(shell.creationSheet ?: creationSheet, shell, saving) { target, transferDraft, draftId ->
            when (target) {
                CreationSheet.EventLow -> EventEditorSheet(
                    state = state,
                    schedule = shell.editorSchedule,
                    onScheduleChange = { shell.editorSchedule = it },
                    expanded = false,
                    initialEvent = null,
                    draftStore = viewModel.editorDrafts,
                    draftId = draftId,
                    transferDraft = transferDraft,
                    onDraftCollectionColorChanged = { shell.draftWireframeColor = it },
                    requestTitleFocus = state.focusTitleOnCreate,
                    onSave = { payload ->
                        trackSave.track(payload.collectionHref, HiddenSaveKind.Event, finishCreation = true) {
                            viewModel.edits.createEvent(payload)
                        }
                    },
                    onSwitchToTask = { transfer ->
                        shell.switchEditor(
                            transfer = transfer.withDestinationReminderDefaults(state.defaultTaskReminderMinutes),
                            target = CreationSheet.TaskLow,
                            conversion = null,
                            today = today,
                        )
                    },
                    onOpenCalendarSources = shell::openAddCalendarSources,
                    onClose = { closeAnimated(shell::closeCreationSheet) },
                )
                CreationSheet.TaskLow -> TaskEditorSheet(
                    state = state,
                    schedule = shell.editorSchedule,
                    onScheduleChange = { shell.editorSchedule = it },
                    requestTitleFocus = state.focusTitleOnCreate,
                    initialTask = null,
                    draftStore = viewModel.editorDrafts,
                    draftId = draftId,
                    transferDraft = transferDraft,
                    onDraftCollectionColorChanged = { shell.draftWireframeColor = it },
                    onSave = { payload ->
                        trackSave.track(payload.collectionHref, HiddenSaveKind.Task, finishCreation = true) {
                            viewModel.edits.createTask(payload)
                        }
                    },
                    onSwitchToEvent = { transfer ->
                        shell.switchEditor(
                            transfer = transfer.withDestinationReminderDefaults(state.defaultEventReminderMinutes),
                            target = CreationSheet.EventLow,
                            conversion = null,
                            today = today,
                        )
                    },
                    onOpenCalendarSources = shell::openAddCalendarSources,
                    onClose = { closeAnimated(shell::closeCreationSheet) },
                )
                else -> Unit
            }
            }
        }
    } else creationSheet?.let { currentSheet ->
        KgsModalBottomSheet(
            onDismissRequest = shell::closeCreationSheet,
            onBackRequest = closePageOverEditor,
            containerColor = MaterialTheme.colorScheme.surface,
            dimBackground = false,
            dismissOnOutsideTap = false,
            collapseRequest = 0,
            anchorMode = SheetAnchorMode.Editor,
            separationShadow = currentSheet == CreationSheet.EventFull || currentSheet == CreationSheet.Task,
            followFoldPosture = true,
            bookPane = shell.creationBookPane,
            initialSnap = when (currentSheet) {
                CreationSheet.EventLow,
                CreationSheet.TaskLow,
                -> SheetSnap.Half
                CreationSheet.EventFull,
                is CreationSheet.EditEvent,
                is CreationSheet.DuplicateEvent,
                CreationSheet.Task,
                is CreationSheet.TaskForParent,
                is CreationSheet.EditTask,
                is CreationSheet.DuplicateTask,
                -> SheetSnap.Expanded
            },
        ) {
            val closeAnimated = LocalSheetCloseAnimator.current
            val trackSave = editorSaveTracker(viewModel, shell, closeAnimated, showHiddenSaveNotice)
            EditorTypeTransition(currentSheet, shell, saving) { sheet, transferDraft, draftId ->
            when (sheet) {
                CreationSheet.EventLow,
                CreationSheet.TaskLow,
                -> Unit
                CreationSheet.EventFull,
                -> EventEditorSheet(
                    state = state,
                    schedule = shell.editorSchedule,
                    onScheduleChange = { shell.editorSchedule = it },
                    expanded = sheet == CreationSheet.EventFull,
                    initialEvent = null,
                    draftStore = viewModel.editorDrafts,
                    draftId = draftId,
                    transferDraft = transferDraft,
                    onDraftCollectionColorChanged = { shell.draftWireframeColor = it },
                    requestTitleFocus = state.focusTitleOnCreate,
                    onSave = { payload ->
                        trackSave.track(payload.collectionHref, HiddenSaveKind.Event, finishCreation = true) {
    when (val source = shell.conversionSource) {
                                is ConversionSource.Task -> viewModel.edits.convertTaskToEvent(source.task.resourceHref, payload)
                                else -> viewModel.edits.createEvent(payload)
                            }
                        }
                    },
                    onSwitchToTask = { transfer ->
                        shell.switchEditor(
                            transfer = transfer.withDestinationReminderDefaults(state.defaultTaskReminderMinutes),
                            target = CreationSheet.Task,
                            conversion = null,
                            today = today,
                        )
                    },
                    onOpenCalendarSources = shell::openAddCalendarSources,
                    onClose = { closeAnimated(shell::closeCreationSheet) },
                )
                is CreationSheet.EditEvent -> EventEditorSheet(
                    state = state,
                    schedule = shell.editorSchedule,
                    onScheduleChange = { shell.editorSchedule = it },
                    expanded = true,
                    initialEvent = sheet.event,
                    draftStore = viewModel.editorDrafts,
                    draftId = draftId,
                    readOnlyRemote = state.collections.firstOrNull { it.href == sheet.event.collectionHref }?.isReadOnlyCollection() == true,
                    transferDraft = null,
                    requestTitleFocus = false,
                    onSave = { payload ->
                        if (state.collections.firstOrNull { it.href == sheet.event.collectionHref }?.isReadOnlyCollection() == true) {
                            trackSave.track(sheet.event.collectionHref, HiddenSaveKind.Event, finishCreation = false) {
                                viewModel.edits.updateEventManualColor(sheet.event.resourceHref, payload.manualColor)
                            }
                        } else if (!sheet.event.recurrenceRule.isNullOrBlank() || sheet.event.isRecurring) {
                            shell.requestRecurringSave(RecurringSaveRequest.Event(sheet.event, payload))
                        } else {
                            trackSave.track(payload.collectionHref, HiddenSaveKind.Event, finishCreation = false) {
                                viewModel.edits.updateEvent(sheet.event.resourceHref, payload)
                            }
                        }
                    },
                    onSwitchToTask = { transfer ->
                        shell.switchEditor(
                            transfer = transfer.withDestinationReminderDefaults(state.defaultTaskReminderMinutes),
                            target = CreationSheet.Task,
                            conversion = ConversionSource.Event(sheet.event),
                            today = today,
                        )
                    },
                    onOpenCalendarSources = shell::openAddCalendarSources,
                    onClose = { closeAnimated(shell::closeCreationSheet) },
                )
                is CreationSheet.DuplicateEvent -> EventEditorSheet(
                    state = state,
                    schedule = shell.editorSchedule,
                    onScheduleChange = { shell.editorSchedule = it },
                    expanded = true,
                    initialEvent = sheet.event,
                    draftStore = viewModel.editorDrafts,
                    draftId = draftId,
                    transferDraft = null,
                    requestTitleFocus = state.focusTitleOnCreate,
                    headerTitle = stringResource(Res.string.duplicate_event),
                    onSave = { payload ->
                        trackSave.track(payload.collectionHref, HiddenSaveKind.Event, finishCreation = true) {
                            viewModel.edits.createEvent(payload)
                        }
                    },
                    onSwitchToTask = { transfer ->
                        shell.switchEditor(
                            transfer = transfer.withDestinationReminderDefaults(state.defaultTaskReminderMinutes),
                            target = CreationSheet.Task,
                            conversion = null,
                            today = today,
                        )
                    },
                    onOpenCalendarSources = shell::openAddCalendarSources,
                    onClose = { closeAnimated(shell::closeCreationSheet) },
                )
                CreationSheet.Task -> TaskEditorSheet(
                    state = state,
                    schedule = shell.editorSchedule,
                    onScheduleChange = { shell.editorSchedule = it },
                    requestTitleFocus = state.focusTitleOnCreate,
                    initialTask = null,
                    draftStore = viewModel.editorDrafts,
                    draftId = draftId,
                    transferDraft = transferDraft,
                    onDraftCollectionColorChanged = { shell.draftWireframeColor = it },
                    onSave = { payload ->
                        trackSave.track(payload.collectionHref, HiddenSaveKind.Task, finishCreation = true) {
    when (val source = shell.conversionSource) {
                                is ConversionSource.Event -> viewModel.edits.convertEventToTask(source.event.resourceHref, payload)
                                else -> viewModel.edits.createTask(payload)
                            }
                        }
                    },
                    onSwitchToEvent = { transfer ->
                        shell.switchEditor(
                            transfer = transfer.withDestinationReminderDefaults(state.defaultEventReminderMinutes),
                            target = CreationSheet.EventFull,
                            conversion = null,
                            today = today,
                        )
                    },
                    onOpenCalendarSources = shell::openAddCalendarSources,
                    onClose = { closeAnimated(shell::closeCreationSheet) },
                )
                is CreationSheet.TaskForParent -> TaskEditorSheet(
                    state = state,
                    schedule = shell.editorSchedule,
                    onScheduleChange = { shell.editorSchedule = it },
                    requestTitleFocus = state.focusTitleOnCreate,
                    initialTask = null,
                    draftStore = viewModel.editorDrafts,
                    draftId = draftId,
                    forcedParentTask = sheet.parent,
                    headerTitle = stringResource(Res.string.add_subtask),
                    onSave = { payload ->
                        trackSave.track(payload.collectionHref, HiddenSaveKind.Task, finishCreation = false) {
                            viewModel.edits.createTask(payload)
                        }
                    },
                    onSwitchToEvent = {},
                    onOpenCalendarSources = shell::openAddCalendarSources,
                    onClose = { closeAnimated(shell::closeCreationSheet) },
                )
                is CreationSheet.EditTask -> TaskEditorSheet(
                    state = state,
                    schedule = shell.editorSchedule,
                    onScheduleChange = { shell.editorSchedule = it },
                    requestTitleFocus = false,
                    initialTask = sheet.task,
                    draftStore = viewModel.editorDrafts,
                    draftId = draftId,
                    readOnlyRemote = state.collections.firstOrNull { it.href == sheet.task.collectionHref }?.isReadOnlyCollection() == true,
                    transferDraft = null,
                    onSave = { payload ->
                        if (state.collections.firstOrNull { it.href == sheet.task.collectionHref }?.isReadOnlyCollection() == true) {
                            trackSave.track(sheet.task.collectionHref, HiddenSaveKind.Task, finishCreation = false) {
                                viewModel.edits.updateTaskManualColor(sheet.task.resourceHref, payload.manualColor)
                            }
                        } else if (!sheet.task.recurrenceRule.isNullOrBlank()) {
                            shell.requestRecurringSave(RecurringSaveRequest.Task(sheet.task, payload))
                        } else {
                            trackSave.track(payload.collectionHref, HiddenSaveKind.Task, finishCreation = false) {
                                viewModel.edits.updateTask(sheet.task.resourceHref, payload)
                            }
                        }
                    },
                    onSwitchToEvent = { transfer ->
                        shell.switchEditor(
                            transfer = transfer.withDestinationReminderDefaults(state.defaultEventReminderMinutes),
                            target = CreationSheet.EventFull,
                            conversion = ConversionSource.Task(sheet.task),
                            today = today,
                        )
                    },
                    onOpenCalendarSources = shell::openAddCalendarSources,
                    onClose = { closeAnimated(shell::closeCreationSheet) },
                )
                is CreationSheet.DuplicateTask -> TaskEditorSheet(
                    state = state,
                    schedule = shell.editorSchedule,
                    onScheduleChange = { shell.editorSchedule = it },
                    requestTitleFocus = state.focusTitleOnCreate,
                    initialTask = sheet.task,
                    draftStore = viewModel.editorDrafts,
                    draftId = draftId,
                    transferDraft = null,
                    headerTitle = stringResource(Res.string.duplicate_task),
                    onSave = { payload ->
                        trackSave.track(payload.collectionHref, HiddenSaveKind.Task, finishCreation = true) {
                            viewModel.edits.createTask(payload)
                        }
                    },
                    onSwitchToEvent = { transfer ->
                        shell.switchEditor(
                            transfer = transfer.withDestinationReminderDefaults(state.defaultEventReminderMinutes),
                            target = CreationSheet.EventFull,
                            conversion = null,
                            today = today,
                        )
                    },
                    onOpenCalendarSources = shell::openAddCalendarSources,
                    onClose = { closeAnimated(shell::closeCreationSheet) },
                )
            }
            }
        }
    }
}

private fun CreationSheet.isEventEditor(): Boolean = when (this) {
    CreationSheet.EventLow,
    CreationSheet.EventFull,
    is CreationSheet.EditEvent,
    is CreationSheet.DuplicateEvent,
    -> true
    else -> false
}

/**
 * Swipes between the event and the task editor: switching to the task slides its fields in from
 * the right, like the Task half of the switch, and back to the event slides from the left. The
 * sheet, its top bar and the switch stay in place ([EditorTypeSlide]). Each side keeps the
 * transfer draft it was opened with, so the editor sliding out does not reset its fields while
 * they are still visible.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditorTypeTransition(
    sheet: CreationSheet,
    shell: CalendarShellUiState,
    saving: Boolean,
    content: @Composable (CreationSheet, EditorTransferDraft?, draftId: String?) -> Unit,
) {
    // The editor type shown before this composition; null until the sheet has shown one.
    val previousIsEvent = remember { mutableStateOf<Boolean?>(null) }
    val imeVisible by rememberUpdatedState(WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0)
    SideEffect { previousIsEvent.value = sheet.isEventEditor() }
    AnimatedContent(
        targetState = sheet,
        contentKey = { it.isEventEditor() },
        // The editors move their parts themselves; this keeps the one sliding out until it is gone.
        transitionSpec = { EnterTransition.None togetherWith ExitTransition.None using SizeTransform(clip = true) },
        label = "editorType",
    ) { target ->
        val transferDraft = remember(target) { shell.editorTransferDraft }
        // The editor sliding out keeps its own draft; it must not write its calendar and fields
        // into the draft of the editor sliding in.
        val heldDraftId = remember { arrayOf(shell.editorDraftId) }
        if (transition.targetState != EnterExitState.PostExit) heldDraftId[0] = shell.editorDraftId
        val draftId = heldDraftId[0]
        // An editor that slides in starts its switch on the other half and moves the pill over.
        val slidIn = remember { previousIsEvent.value.let { it != null && it != target.isEventEditor() } }
        val slide = remember(this, target.isEventEditor()) { EditorTypeSlide(this, target.isEventEditor()) }
        // The editor that slides out still holds the focus here, so this is the keyboard the user left.
        val keyboardAtSwitch = remember { imeVisible.takeIf { slidIn } }
        CompositionLocalProvider(
            LocalEditorSaving provides saving,
            LocalEditorTypeSwitchAnimates provides slidIn,
            LocalEditorTypeSlide provides slide,
            LocalEditorKeyboardAtSwitch provides keyboardAtSwitch,
        ) {
            content(target, transferDraft, draftId)
        }
    }
}

/**
 * Starts editor saves and finishes them: the sheet closes, and takes its draft along, only once the
 * save is stored on this device. After a failure it stays open with everything still in it.
 */
@Composable
private fun editorSaveTracker(
    viewModel: CalendarViewModel,
    shell: CalendarShellUiState,
    closeAnimated: (() -> Unit) -> Unit,
    showHiddenSaveNotice: (collectionHref: String?, kind: HiddenSaveKind) -> Unit,
): EditorSaveTracker {
    val saveState by viewModel.edits.editorSave.collectAsState()
    LaunchedEffect(saveState) {
        when (val state = saveState) {
            is EditorSaveState.Saved -> {
                if (state.outcome.draftId != shell.editorDraftId) {
                    viewModel.edits.editorSaveHandled()
                    return@LaunchedEffect
                }
                showHiddenSaveNotice(state.outcome.collectionHref, state.outcome.kind)
                closeAnimated {
                    if (state.outcome.draftId == shell.editorDraftId) {
                        if (state.outcome.finishCreation) shell.finishCreation() else shell.closeCreationSheet()
                    }
                    viewModel.edits.editorSaveHandled()
                }
            }
            EditorSaveState.Failed -> viewModel.edits.editorSaveHandled()
            EditorSaveState.Idle, EditorSaveState.Saving -> Unit
        }
    }
    return EditorSaveTracker { collectionHref, kind, finishCreation, save ->
        viewModel.edits.trackEditorSave(EditorSaveOutcome(collectionHref, kind, finishCreation, shell.editorDraftId), save)
    }
}

private fun interface EditorSaveTracker {
    fun track(collectionHref: String?, kind: HiddenSaveKind, finishCreation: Boolean, save: () -> Unit)
}
