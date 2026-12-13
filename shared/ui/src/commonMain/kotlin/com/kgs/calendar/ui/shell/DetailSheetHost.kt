@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package com.kgs.calendar.ui

import com.kgs.calendar.time.*
import kotlinx.datetime.*
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import com.kgs.calendar.domain.task.isRecurring
import com.kgs.calendar.ui.model.occurrenceStartForEdit
import com.kgs.calendar.ui.model.taskDate
import com.kgs.calendar.ui.layout.FoldPosture
import com.kgs.calendar.ui.layout.LocalFoldPosture
import com.kgs.calendar.ui.shell.CalendarShellUiState
import com.kgs.calendar.ui.shell.editorSchedule
import com.kgs.calendar.ui.shell.newSubtaskSchedule
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import androidx.compose.ui.zIndex

/** The event/task detail sheet, morphing between a task and its subtasks or parent. */
@Composable
fun DetailSheetHost(
    viewModel: CalendarViewModel,
    state: CalendarUiState,
    renderState: CalendarUiState,
    shell: CalendarShellUiState,
    today: LocalDate,
) {
    shell.detailSheet?.let { detail ->
        if (detail is DetailSheet.Task && detail.task.isChristmasSupport &&
            (!ChristmasSupport.visible(today) || state.scheduledOpenTasks.none { it.isChristmasSupport })
        ) {
            androidx.compose.runtime.LaunchedEffect(detail) { shell.closeDetail() }
            return
        }
        val currentDetail = when {
            // A "Recently deleted" item shows its snapshot; it has no live copy to follow.
            detail.trashedItem != null -> detail
            detail is DetailSheet.Event -> {
                val sameResource = renderState.events.filter { it.resourceHref == detail.event.resourceHref }
                val occurrenceStart = detail.event.occurrenceStartForEdit()
                val refreshed = sameResource.firstOrNull { it.occurrenceStartForEdit() == occurrenceStart }
                    ?: sameResource.firstOrNull()
                refreshed?.let { DetailSheet.Event(it) } ?: detail
            }
            detail is DetailSheet.Task -> {
                val occurrenceStart = detail.task.occurrenceStartForEdit()
                val refreshed = renderState.datedTasks.firstOrNull {
                    it.resourceHref == detail.task.resourceHref && it.occurrenceStartForEdit() == occurrenceStart
                } ?: (renderState.allTasks + renderState.missedTaskOccurrences).firstOrNull {
                    it.resourceHref == detail.task.resourceHref &&
                        (!detail.task.isRecurring || it.occurrenceStartForEdit() == occurrenceStart)
                }
                refreshed?.let { DetailSheet.Task(it) } ?: detail
            }
            else -> detail
        }
        // In a fold panel (the tabletop top panel or a book pane), back on a top-level detail slides the panel
        // away like the other closes.
        val foldPanel = LocalFoldPosture.current != FoldPosture.Normal
        val backReturnsToParentTask = currentDetail is DetailSheet.Task && shell.detailTaskBackStack.isNotEmpty()
        KgsModalBottomSheet(
            // Over the settings, which show "Recently deleted" in their right column in two columns.
            modifier = if (shell.settingsOpen) Modifier.zIndex(45f) else Modifier,
            onDismissRequest = shell::closeDetail,
            initialSnap = currentDetail.preferredInitialSnap(),
            initialContentHeight = currentDetail.estimatedPopoverHeight(),
            onBackRequest = if (foldPanel && !backReturnsToParentTask) null else shell::navigateDetailBack,
            followFoldPosture = true,
            bookPane = shell.detailBookPane,
        ) {
            val closeAnimated = LocalSheetCloseAnimator.current
            SharedTransitionLayout(modifier = Modifier.fillMaxSize()) {
                CompositionLocalProvider(LocalSharedTransitionScope provides this) {
                    AnimatedContent(
                        targetState = currentDetail,
                        contentKey = { it.transitionKey() },
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.surface)
                            .graphicsLayer { clip = false },
                        transitionSpec = {
                            (EnterTransition.None togetherWith ExitTransition.None)
                                .using(
                                    SizeTransform(clip = false) { _, _ ->
                                        tween(TaskDetailMorphDurationMs, easing = MotionEmphasized)
                                    },
                                )
                        },
                        label = "taskDetailMorph",
                    ) { animatedDetail ->
                        val detailMorphScope = this
                        CompositionLocalProvider(LocalMorphAnimatedVisibilityScope provides detailMorphScope) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(MaterialTheme.colorScheme.surface),
                            ) {
                                DetailSheetContent(
                                    sponsorLinks = viewModel.sponsorLinks,
                                    detail = animatedDetail,
                                    collections = state.collections,
                                    collectionVisibility = state.collectionVisibility,
                                    accounts = state.accounts,
                                    calendarGroups = state.calendarGroups,
                                    problemResources = state.problemResources,
                                    taskColorMode = state.taskColorMode,
                                    eventFieldOrder = state.eventFieldOrder,
                                    taskFieldOrder = state.taskFieldOrder,
                                    autoLoadMapPreviews = state.autoLoadMapPreviews,
                                    accountEmails = (state.accounts.map { it.username } + listOfNotNull(state.account?.username)).distinct(),
                                    allTasks = renderState.allTasks,
                                    showCompletedTasks = state.showCompletedTasksInCalendar,
                                    taskMorphGeneration = shell.detailTaskMorphGeneration,
                                    taskMorphSourceHref = shell.detailTaskMorphSourceHref,
                                    onTaskStatusChanged = viewModel.edits::setTaskStatus,
                                    onTaskPriorityChanged = viewModel.edits::setTaskPriority,
                                    onTaskProgressChanged = viewModel.edits::setTaskProgress,
                                    onEventParticipationChanged = viewModel.edits::setEventParticipation,
                                    onEditEvent = { shell.editEvent(it, it.editorSchedule()) },
                                    onDuplicateEvent = { shell.duplicateEvent(it, it.editorSchedule()) },
                                    onCopyEventTo = { event, collectionHref ->
                                        viewModel.edits.copyEventTo(event.resourceHref, collectionHref)
                                        closeAnimated(shell::closeDetail)
                                    },
                                    onDeleteEvent = { uid, scope, occurrenceStartMillis ->
                                        when (scope) {
                                            EventDeleteScope.This -> viewModel.edits.deleteEventOccurrence(uid, occurrenceStartMillis)
                                            EventDeleteScope.ThisAndFollowing -> viewModel.edits.deleteEventFollowing(uid, occurrenceStartMillis)
                                            EventDeleteScope.All -> viewModel.edits.deleteEvent(uid)
                                        }
                                        closeAnimated(shell::closeDetail)
                                    },
                                    onEditTask = { shell.editTask(it, it.editorSchedule(today)) },
                                    onDuplicateTask = { shell.duplicateTask(it, it.editorSchedule(today)) },
                                    onCopyTaskTo = { task, collectionHref ->
                                        viewModel.edits.copyTaskTo(task.resourceHref, collectionHref)
                                        closeAnimated(shell::closeDetail)
                                    },
                                    onDeleteTask = {
                                        viewModel.edits.deleteTask(it)
                                        closeAnimated(shell::closeDetail)
                                    },
                                    onOpenSubtask = shell::openSubtask,
                                    onOpenParentTask = shell::openParentTask,
                                    onAddSubtask = { parent ->
                                        shell.addSubtask(parent, newSubtaskSchedule(parent.taskDate() ?: state.selectedDate, LocalTime.now()))
                                    },
                                    onClose = { closeAnimated(shell::closeDetail) },
                                    onRestoreTrashed = {
                                        viewModel.trash.restore(it)
                                        closeAnimated(shell::closeDetail)
                                    },
                                    onDeleteTrashedPermanently = {
                                        viewModel.trash.deletePermanently(it)
                                        closeAnimated(shell::closeDetail)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
