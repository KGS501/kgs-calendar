package com.kgs.calendar.ui

import com.kgs.calendar.time.*
import kotlinx.datetime.*
import kotlin.coroutines.cancellation.CancellationException
import com.kgs.calendar.data.remote.isOnlySyncConflicts
import com.kgs.calendar.data.remote.isConnectionFailure
import com.kgs.calendar.data.CalendarRepository
import com.kgs.calendar.data.local.entity.TaskEntity
import com.kgs.calendar.domain.model.CalendarOccurrenceId
import com.kgs.calendar.domain.model.EventEditPayload
import com.kgs.calendar.domain.model.TaskEditPayload
import com.kgs.calendar.domain.task.occurrenceIdOrNull
import com.kgs.calendar.reminder.TaskMutationCoordinator
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** Event and task edits: save, push pending changes, then refresh widgets and reminders. */
/** What the editor does once its save is stored on this device. */
data class EditorSaveOutcome(
    val collectionHref: String?,
    val kind: HiddenSaveKind,
    /** Forget the converted item as well, as after creating. */
    val finishCreation: Boolean,
    /** A slow save must never dismiss a different draft opened in the meantime. */
    val draftId: String? = null,
)

sealed interface EditorSaveState {
    data object Idle : EditorSaveState
    data object Saving : EditorSaveState
    data class Saved(val outcome: EditorSaveOutcome) : EditorSaveState

    /** Nothing was stored: the editor stays open with its draft, and the message says why. */
    data object Failed : EditorSaveState
}

class CalendarEditActions constructor(
    private val scope: CoroutineScope,
    private val repository: CalendarRepository,
    private val taskMutationCoordinator: TaskMutationCoordinator,
    private val dismissChristmasSupport: suspend (year: Int) -> Unit,
    private val widgetRefresher: WidgetRefresher,
    private val reminderRescheduler: ReminderRescheduler,
    private val message: MutableStateFlow<String?>,
    private val currentState: () -> CalendarUiState,
) {
    fun createEvent(payload: EventEditPayload) {
        runEdit(rescheduleReminders = true) {
            repository.createEvent(payload)
        }
    }

    fun updateEvent(uid: String, payload: EventEditPayload) {
        runEdit(rescheduleReminders = true) {
            repository.updateEvent(uid, payload)
        }
    }

    fun updateEventOccurrence(uid: String, occurrenceStartMillis: Long, payload: EventEditPayload) {
        runEdit(rescheduleReminders = true) {
            repository.updateEventOccurrence(uid, occurrenceStartMillis, payload)
        }
    }

    fun updateEventFollowing(uid: String, occurrenceStartMillis: Long, payload: EventEditPayload) {
        runEdit(rescheduleReminders = true) {
            repository.updateEventFollowing(uid, occurrenceStartMillis, payload)
        }
    }

    fun updateEventManualColor(uid: String, manualColor: Int?) {
        runEdit {
            repository.updateEventManualColor(uid, manualColor)
            message.value = null
        }
    }

    fun moveTimedEvent(uid: String, occurrenceStartMillis: Long, date: LocalDate, start: LocalTime, end: LocalTime) {
        runEdit(rescheduleReminders = true) {
            repository.moveTimedEvent(uid, occurrenceStartMillis, date, start, end)
        }
    }

    fun moveAllDayEvent(uid: String, occurrenceStartMillis: Long, date: LocalDate) {
        runEdit(rescheduleReminders = true) {
            repository.moveAllDayEvent(uid, occurrenceStartMillis, date)
        }
    }

    fun copyEventTo(uid: String, collectionHref: String) {
        runEdit(rescheduleReminders = true) {
            repository.copyEventTo(uid, collectionHref)
        }
    }

    fun setEventParticipation(uid: String, partstat: String) {
        val state = currentState()
        val attendeeEmails = state.accounts.map { it.username } + listOfNotNull(state.account?.username)
        runEdit(rescheduleReminders = true) {
            repository.setEventParticipation(uid, attendeeEmails, partstat)
        }
    }

    fun createTask(payload: TaskEditPayload) {
        runEdit(rescheduleReminders = true) {
            repository.createTask(payload)
        }
    }

    fun convertEventToTask(eventUid: String, payload: TaskEditPayload) {
        runEdit(rescheduleReminders = true) {
            repository.createTask(payload)
            repository.deleteEvent(eventUid, moveToTrash = false)
        }
    }

    fun convertTaskToEvent(taskUid: String, payload: EventEditPayload) {
        runEdit(rescheduleReminders = true) {
            repository.createEvent(payload)
            repository.deleteTask(taskUid, moveToTrash = false)
        }
    }

    fun updateTask(resourceHref: String, payload: TaskEditPayload) {
        saveTaskEdit(resourceHref, payload) { repository.updateTask(resourceHref, payload) }
    }

    fun updateTaskOccurrence(resourceHref: String, occurrenceStartMillis: Long, payload: TaskEditPayload) {
        saveTaskEdit(resourceHref, payload, CalendarOccurrenceId.Task(resourceHref, occurrenceStartMillis)) {
            repository.updateTaskOccurrence(resourceHref, occurrenceStartMillis, payload)
        }
    }

    fun updateTaskFollowing(resourceHref: String, occurrenceStartMillis: Long, payload: TaskEditPayload) {
        saveTaskEdit(resourceHref, payload) {
            repository.updateTaskFollowing(resourceHref, occurrenceStartMillis, payload)
        }
    }

    private fun saveTaskEdit(
        resourceHref: String,
        payload: TaskEditPayload,
        occurrence: CalendarOccurrenceId.Task? = null,
        write: suspend () -> Unit,
    ) {
        val tracked = takeTrackedSave()
        val status = effectiveTaskStatus(resourceHref, payload)
        scope.launch {
            val startedAt = nowMillis()
            if (commitLocally(tracked, write) != null) return@launch
            try {
                taskMutationCoordinator.reconcileStatus(resourceHref, status, occurrence, startedAt)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                if (!error.isConnectionFailure() && !error.isOnlySyncConflicts()) {
                    message.value = "$SavedUploadFailedPrefix ${error.message}"
                }
            }
        }
    }

    fun updateTaskManualColor(uid: String, manualColor: Int?) {
        runEdit {
            repository.updateTaskManualColor(uid, manualColor)
            message.value = null
        }
    }

    /** False for every real task. The support card has nothing stored to change: any edit dismisses it. */
    private fun dismissSupportCard(resourceHref: String): Boolean {
        val year = ChristmasSupport.yearOf(resourceHref) ?: return false
        scope.launch { commitLocally(null) { dismissChristmasSupport(year) } }
        return true
    }

    fun setTaskCompleted(resourceHref: String, completed: Boolean) {
        if (dismissSupportCard(resourceHref)) return
        runTaskStatusMutation {
            taskMutationCoordinator.setStatus(
                resourceHref,
                if (completed) "COMPLETED" else "NEEDS-ACTION",
            )
        }
    }

    fun setTaskStatus(task: TaskEntity, status: String) {
        if (dismissSupportCard(task.resourceHref)) return
        runTaskStatusMutation {
            taskMutationCoordinator.setStatus(task.resourceHref, status, task.occurrenceIdOrNull())
        }
    }

    fun setTaskPriority(uid: String, priority: Int) {
        runEdit(rescheduleReminders = true) {
            repository.setTaskPriority(uid, priority)
        }
    }

    fun setTaskProgress(uid: String, progress: Int) {
        runEdit(rescheduleReminders = true) {
            repository.setTaskProgress(uid, progress)
        }
    }

    fun moveTimedTask(uid: String, occurrenceStartMillis: Long, date: LocalDate, start: LocalTime, end: LocalTime) {
        runEdit(rescheduleReminders = true) {
            repository.moveTimedTask(uid, occurrenceStartMillis, date, start, end)
        }
    }

    fun moveAllDayTask(uid: String, occurrenceStartMillis: Long, date: LocalDate) {
        runEdit(rescheduleReminders = true) {
            repository.moveAllDayTask(uid, occurrenceStartMillis, date)
        }
    }

    fun copyTaskTo(uid: String, collectionHref: String) {
        runEdit(rescheduleReminders = true) {
            repository.copyTaskTo(uid, collectionHref)
        }
    }

    /** Deletes a selection as [selectionDeletes] planned it. */
    internal fun deleteSelection(deletes: List<SelectionDelete>, finished: (Set<String>) -> Unit) =
        runBatch(deletes, { it.keys }, finished) { delete ->
            val href = delete.resourceHref
            val occurrence = delete.occurrenceStartMillis
            when {
                delete.isTask -> repository.deleteTask(href)
                delete.scope == EventDeleteScope.This && occurrence != null -> repository.deleteEventOccurrence(href, occurrence)
                delete.scope == EventDeleteScope.ThisAndFollowing && occurrence != null ->
                    repository.deleteEventFollowing(href, occurrence)
                else -> repository.deleteEvent(href)
            }
        }

    /** Copies each selected item, and a series once however many of its occurrences are selected. */
    internal fun copySelection(items: List<DetailSheet>, copyTo: String, finished: (Set<String>) -> Unit) =
        runBatch(items.groupBy { it.resourceHref }.values.toList(), { copies -> copies.mapTo(mutableSetOf()) { it.selectionKey } }, finished) {
            when (val item = it.first()) {
                is DetailSheet.Task -> repository.copyTaskTo(item.task.resourceHref, copyTo)
                is DetailSheet.Event -> repository.copyEventTo(item.event.resourceHref, copyTo)
            }
        }

    /** One sync and reminder pass for the batch. Keep failed items selected for retry. */
    private fun <T> runBatch(batch: List<T>, keys: (T) -> Set<String>, finished: (Set<String>) -> Unit, write: suspend (T) -> Unit) {
        var failure: Exception? = null
        runEdit(rescheduleReminders = true, afterLocalSave = {
            failure?.let { message.value = it.message ?: "Could not save changes." }
        }) {
            val saved = mutableSetOf<String>()
            for (entry in batch) {
                try {
                    write(entry)
                    saved += keys(entry)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    failure = error
                }
            }
            finished(saved)
        }
    }

    fun deleteTask(uid: String) {
        if (dismissSupportCard(uid)) return
        runEdit(rescheduleReminders = true) {
            repository.deleteTask(uid)
        }
    }

    fun deleteEvent(uid: String) {
        runEdit(rescheduleReminders = true) {
            repository.deleteEvent(uid)
        }
    }

    fun deleteEventOccurrence(uid: String, occurrenceStartMillis: Long) {
        runEdit(rescheduleReminders = true) {
            repository.deleteEventOccurrence(uid, occurrenceStartMillis)
        }
    }

    fun deleteEventFollowing(uid: String, occurrenceStartMillis: Long) {
        runEdit(rescheduleReminders = true) {
            repository.deleteEventFollowing(uid, occurrenceStartMillis)
        }
    }

    /** Settles an upload conflict with this device's version ([keepLocal]) or the server's. */
    fun resolveConflict(resourceHref: String, keepLocal: Boolean) {
        // A second press while the first is still waiting for a running sync must not start another.
        if (!resolvingConflicts.add(resourceHref)) return
        scope.launch {
            try {
                runCatching {
                    if (keepLocal) repository.resolveConflictKeepingLocal(resourceHref) else repository.resolveConflictUsingServer(resourceHref)
                }.onSuccess {
                    message.value = null
                    widgetRefresher.updateAll()
                }.onFailure {
                    // A conflict that is still there shows on its own card; a banner would repeat it.
                    if (!it.isOnlySyncConflicts()) message.value = it.message ?: "Could not save changes."
                }
                runCatching { reminderRescheduler.reschedule() }
            } finally {
                resolvingConflicts.remove(resourceHref)
            }
        }
    }

    /** Conflicts being settled right now, so their card can show progress instead of its buttons. */
    val resolvingConflicts = androidx.compose.runtime.mutableStateSetOf<String>()

    private fun runEdit(
        rescheduleReminders: Boolean = false,
        afterLocalSave: () -> Unit = {},
        block: suspend () -> Unit,
    ) {
        val tracked = takeTrackedSave()
        scope.launch {
            val startedAt = nowMillis()
            val failure = commitLocally(tracked, block)
            if (failure == null) {
                afterLocalSave()
                // Saved on this device either way. Offline or in conflict, the change waits on its
                // item, which shows it among the problems; a notice would only repeat that.
                try {
                    repository.pushPendingChangesCreatedSince(startedAt)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Throwable) {
                    if (!error.isConnectionFailure() && !error.isOnlySyncConflicts()) {
                        message.value = "$SavedUploadFailedPrefix ${error.message}"
                    }
                }
                runCatching { widgetRefresher.updateAll() }
            }
            if (rescheduleReminders) {
                runCatching { reminderRescheduler.reschedule() }
            }
        }
    }

    private fun runTaskStatusMutation(mutation: suspend () -> Unit) {
        val tracked = takeTrackedSave()
        scope.launch { commitLocally(tracked, mutation) }
    }

    /** Runs the local part of an edit and settles its tracked save. Returns the failure, if any. */
    private suspend fun commitLocally(tracked: EditorSaveOutcome?, commit: suspend () -> Unit): Throwable? {
        val failure = try {
            commit()
            null
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            error
        }
        message.value = failure?.let { it.message ?: "Could not save changes." }
        if (tracked != null) editorSave.value = if (failure == null) EditorSaveState.Saved(tracked) else EditorSaveState.Failed
        return failure
    }

    /**
     * The editor's save in progress. The sheet closes, and its draft goes, only on [EditorSaveState.Saved].
     * This lives here because a save must outlive the composition: rotating while saving still ends it.
     */
    val editorSave = MutableStateFlow<EditorSaveState>(EditorSaveState.Idle)
    private var saveToTrack: EditorSaveOutcome? = null

    /** Runs [save], one edit of this class, for the editor. Ignored while an earlier save is running. */
    fun trackEditorSave(outcome: EditorSaveOutcome, save: () -> Unit) {
        if (!editorSave.compareAndSet(EditorSaveState.Idle, EditorSaveState.Saving)) return
        saveToTrack = outcome
        try {
            save()
        } finally {
            // A rejected action must not strand the editor in the busy state.
            if (saveToTrack != null) editorSave.value = EditorSaveState.Idle
            saveToTrack = null
        }
    }

    private fun takeTrackedSave(): EditorSaveOutcome? = saveToTrack.also { saveToTrack = null }

    fun editorSaveHandled() {
        editorSave.value = EditorSaveState.Idle
    }

    private fun effectiveTaskStatus(resourceHref: String, payload: TaskEditPayload): String {
        payload.status?.takeIf { it.isNotBlank() }?.let { return it }
        val existing = currentState().allTasks.firstOrNull { it.resourceHref == resourceHref }
        existing?.status?.takeIf { payload.isCompleted == existing.isCompleted }?.let { return it }
        return if (payload.isCompleted) "COMPLETED" else "NEEDS-ACTION"
    }
}
