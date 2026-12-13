package com.kgs.calendar.reminder

import com.kgs.calendar.domain.model.CalendarOccurrenceId
import com.kgs.calendar.domain.model.TaskStatus

interface TaskNotificationReconciler {
    suspend fun cancelOccurrence(occurrenceId: CalendarOccurrenceId.Task)
    suspend fun cancelResource(resourceHref: String)
}

fun String.clearsTaskNotifications(): Boolean = TaskStatus.from(this)?.closesTask == true

class TaskMutationCoordinator(
    private val persistStatus: suspend (
        resourceHref: String,
        status: String,
        occurrenceId: CalendarOccurrenceId.Task?,
    ) -> Unit,
    private val pushPendingChanges: suspend (startedAtMillis: Long) -> Unit,
    private val notificationReconciler: TaskNotificationReconciler,
    private val rescheduleReminders: suspend () -> Unit,
    private val updateWidgets: suspend () -> Unit,
    private val nowMillis: () -> Long = { com.kgs.calendar.time.nowMillis() },
) {
    suspend fun setStatus(
        resourceHref: String,
        status: String,
        occurrenceId: CalendarOccurrenceId.Task? = null,
    ) = mutateStatus(resourceHref, status, occurrenceId) {
        persistStatus(resourceHref, status, occurrenceId)
    }

    suspend fun mutateStatus(
        resourceHref: String,
        status: String,
        occurrenceId: CalendarOccurrenceId.Task? = null,
        mutation: suspend () -> Unit,
    ) {
        val startedAtMillis = nowMillis()
        mutation()
        reconcileStatus(resourceHref, status, occurrenceId, startedAtMillis)
    }

    /** Follow-up work for a task already committed locally. A failure here cannot undo that write. */
    suspend fun reconcileStatus(
        resourceHref: String,
        status: String,
        occurrenceId: CalendarOccurrenceId.Task?,
        startedAtMillis: Long,
    ) {
        val failures = mutableListOf<Throwable>()
        if (status.clearsTaskNotifications()) {
            runCatching {
                if (occurrenceId == null) {
                    notificationReconciler.cancelResource(resourceHref)
                } else {
                    notificationReconciler.cancelOccurrence(occurrenceId)
                }
            }.exceptionOrNull()?.let(failures::add)
        }
        runCatching { updateWidgets() }.exceptionOrNull()?.let(failures::add)
        runCatching { pushPendingChanges(startedAtMillis) }.exceptionOrNull()?.let(failures::add)
        runCatching { rescheduleReminders() }.exceptionOrNull()?.let(failures::add)
        failures.firstOrNull()?.let { throw it }
    }
}
