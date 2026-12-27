package com.kgs.calendar.ui


// The full-screen pages and dialogs of the shell. KgsCalendarApp composes them in a fixed order
// between the sheets, which decides what draws on top of what.

import androidx.compose.ui.layout.layout
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import com.kgs.calendar.ui.platform.LocalPlatformContext
import com.kgs.calendar.ui.platform.shareText
import com.kgs.calendar.ui.res.KgsDrawables
import com.kgs.calendar.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kgs.calendar.ui.res.Res
import com.kgs.calendar.domain.source.isLocalCollectionHref
import com.kgs.calendar.ui.model.occurrenceStartForEdit
import com.kgs.calendar.ui.shell.CalendarShellUiState
import com.kgs.calendar.domain.source.CalendarSourceGroupKind
import com.kgs.calendar.ui.sources.CalendarGroupPickerDialog
import com.kgs.calendar.ui.sources.avatarColorKey
import com.kgs.calendar.ui.sources.canRestoreImage
import com.kgs.calendar.ui.sources.CalendarGroupSettingsDialog
import com.kgs.calendar.ui.sources.displayName
import com.kgs.calendar.ui.sources.groupOf
import com.kgs.calendar.widget.KgsWidgetKind
import kotlinx.coroutines.delay
import com.kgs.calendar.ui.MotionStandardAccelerate
import com.kgs.calendar.ui.MotionEmphasized
import com.kgs.calendar.ui.MotionStandard
import com.kgs.calendar.ui.MotionShort
import com.kgs.calendar.ui.MotionMedium
import androidx.compose.animation.scaleOut
import androidx.compose.animation.scaleIn

@Composable
fun ProblemsOverlay(
    viewModel: CalendarViewModel,
    shell: CalendarShellUiState,
    problemItems: List<ProblemItem>,
) {
    if (shell.problemsOpen) {
        ProblemsPage(
            problems = problemItems,
            onEventClick = shell::openProblemEventDetail,
            onTaskClick = shell::openProblemTaskDetail,
            onClose = shell::closeProblems,
            onResolveConflict = viewModel.edits::resolveConflict,
            resolvingConflicts = viewModel.edits.resolvingConflicts,
        )
    }
}

@Composable
fun HiddenSaveNoticeDialog(
    viewModel: CalendarViewModel,
    state: CalendarUiState,
    shell: CalendarShellUiState,
) {
    val currentHiddenSaveNotice = shell.hiddenSaveNotice
    val currentHiddenSaveCollection = currentHiddenSaveNotice?.let { notice ->
        state.collections.firstOrNull { it.href == notice.collectionHref }
    }
    if (currentHiddenSaveNotice != null && currentHiddenSaveCollection == null) {
        LaunchedEffect(currentHiddenSaveNotice) {
            shell.dismissHiddenSaveNotice()
        }
    }
    if (currentHiddenSaveNotice != null && currentHiddenSaveCollection != null) {
        HiddenCalendarCreationDialog(
            collection = currentHiddenSaveCollection,
            itemLabel = stringResource(
                when (currentHiddenSaveNotice.kind) {
                    HiddenSaveKind.Event -> Res.string.event
                    HiddenSaveKind.Task -> Res.string.task
                },
            ),
            onDismiss = shell::dismissHiddenSaveNotice,
            onUnhide = {
                val href = currentHiddenSaveCollection.href
                viewModel.settings.setCollectionVisibleInViews(href, true)
                when (currentHiddenSaveNotice.kind) {
                    HiddenSaveKind.Event -> viewModel.settings.setCollectionEventsVisible(href, true)
                    HiddenSaveKind.Task -> viewModel.settings.setCollectionTasksVisible(href, true)
                }
                shell.dismissHiddenSaveNotice()
            },
        )
    }
}

// Composed before the detail sheet so that tapping a task here lets the detail
// sheet open *over* this full-screen list rather than behind it.
@Composable
fun CompletedTasksOverlay(
    viewModel: CalendarViewModel,
    renderState: CalendarUiState,
    shell: CalendarShellUiState,
) {
    if (shell.completedTasksOpen) {
        CompletedTasksView(
            tasks = remember(renderState.taskHierarchyTasks) {
                renderState.taskHierarchyTasks.partitionByRootActivity().inactiveRootTasks
            },
            taskColorMode = renderState.taskColorMode,
            subtasksExpandedByDefault = renderState.subtasksExpandedByDefault,
            onTaskStatusChanged = viewModel.edits::setTaskStatus,
            onTaskClick = { shell.openTaskDetail(it) },
            onClose = shell::closeCompletedTasks,
        )
    }
}

// Composed before the detail sheet as well: tapping an item opens its detail over the trash list.
@Composable
fun RecentlyDeletedOverlay(
    viewModel: CalendarViewModel,
    state: CalendarUiState,
    shell: CalendarShellUiState,
) {
    if (shell.trashOpen) {
        val trash by viewModel.trash.state.collectAsStateWithLifecycle()
        LaunchedEffect(trash.entries) {
            shell.resolvePendingTrashedDetail(trash.entries)
        }
        RecentlyDeletedPage(
            trash = trash,
            taskColorMode = state.taskColorMode,
            onItemClick = shell::openTrashedDetail,
            onEmptyTrash = viewModel.trash::emptyTrash,
            onDismissNotice = viewModel.trash::dismissNotice,
            onOpened = viewModel.trash::refresh,
            onClose = shell::closeTrash,
        )
    }
}

@Composable
fun SettingsOverlay(
    viewModel: CalendarViewModel,
    state: CalendarUiState,
    shell: CalendarShellUiState,
    problemCount: Int,
) {
    val originApproval by viewModel.sources.originApproval.collectAsStateWithLifecycle()
    originApproval?.let { request ->
        OriginApprovalDialog(
            request = request,
            onApprove = { viewModel.sources.approveOrigin(request) },
            onDecline = viewModel.sources::declineOrigin,
        )
    }
    // "Recently deleted" opens from the settings and covers them; closing it returns there.
    // The settings grow in over the calendar and fade away again, rather than appearing at once.
    AnimatedVisibility(
        visible = shell.settingsOpen && !shell.trashOpen,
        enter = fadeIn(tween(MotionMedium, easing = MotionStandard)) +
            scaleIn(tween(MotionMedium, easing = MotionEmphasized), initialScale = 0.96f),
        exit = fadeOut(tween(MotionShort, easing = MotionStandardAccelerate)) +
            scaleOut(tween(MotionShort, easing = MotionStandardAccelerate), targetScale = 0.97f),
        // Above the calendar's layers, as the page itself is.
        modifier = Modifier.zIndex(40f),
    ) {
        val settled = transition.currentState == EnterExitState.Visible && transition.targetState == EnterExitState.Visible
        DisposableEffect(settled) {
            shell.settingsSettled = settled
            onDispose { shell.settingsSettled = false }
        }
        val trash by viewModel.trash.state.collectAsStateWithLifecycle()
        // Problems opens from the settings too. They stay composed but are not placed underneath it,
        // so closing Problems returns to the same settings page.
        val covered = shell.problemsOpen
        SettingsPage(
            sponsorLinks = viewModel.sponsorLinks,
            modifier = Modifier.hiddenWhen(covered),
            state = state,
            initialDestination = shell.settingsStartDestination,
            onViewSelected = viewModel::selectView,
            onThemeSelected = viewModel.settings::setThemeMode,
            onColorModeSelected = viewModel.settings::setColorMode,
            onMonthWidgetThemeSelected = { viewModel.settings.setWidgetThemeMode(KgsWidgetKind.Month, it) },
            onMonthWidgetColorModeSelected = { viewModel.settings.setWidgetColorMode(KgsWidgetKind.Month, it) },
            onAgendaWidgetThemeSelected = { viewModel.settings.setWidgetThemeMode(KgsWidgetKind.Agenda, it) },
            onAgendaWidgetColorModeSelected = { viewModel.settings.setWidgetColorMode(KgsWidgetKind.Agenda, it) },
            onTasksWidgetThemeSelected = { viewModel.settings.setWidgetThemeMode(KgsWidgetKind.Tasks, it) },
            onTasksWidgetColorModeSelected = { viewModel.settings.setWidgetColorMode(KgsWidgetKind.Tasks, it) },
            onDayWidgetThemeSelected = { viewModel.settings.setWidgetThemeMode(KgsWidgetKind.Day, it) },
            onDayWidgetColorModeSelected = { viewModel.settings.setWidgetColorMode(KgsWidgetKind.Day, it) },
            onMultiWidgetThemeSelected = { viewModel.settings.setWidgetThemeMode(KgsWidgetKind.Multi, it) },
            onMultiWidgetColorModeSelected = { viewModel.settings.setWidgetColorMode(KgsWidgetKind.Multi, it) },
            onMonthWeekSpanSelected = viewModel.settings::setMonthWeekSpan,
            onMultiWeekSpanSelected = viewModel.settings::setMultiWeekSpan,
            onMultiWidgetMonthPercentChanged = viewModel.settings::setMultiWidgetMonthPercent,
            onTasksWidgetDisplayModeSelected = viewModel.settings::setTasksWidgetDisplayMode,
            onTasksWidgetIncludeOverdueChanged = viewModel.settings::setTasksWidgetIncludeOverdue,
            onTasksWidgetCreateModeSelected = viewModel.settings::setTasksWidgetCreateMode,
            onTasksWidgetSubtaskDefaultModeSelected = viewModel.settings::setTasksWidgetSubtaskDefaultMode,
            onDayWidgetScaleChanged = viewModel.settings::setDayWidgetScalePercent,
            onDayWidgetStartHourChanged = viewModel.settings::setDayWidgetStartHour,
            onDayWidgetStartAtCurrentHourChanged = viewModel.settings::setDayWidgetStartAtCurrentHour,
            onLanguageSelected = viewModel.settings::setLanguageMode,
            onTaskColorModeSelected = viewModel.settings::setTaskColorMode,
            onPriorityAnimationsChanged = viewModel.settings::setPriorityAnimationsEnabled,
            onOverdueSummaryPriorityAnimationChanged = viewModel.settings::setOverdueSummaryPriorityAnimationEnabled,
            onSubtasksExpandedByDefaultChanged = viewModel.settings::setSubtasksExpandedByDefault,
            onAutoLoadMapPreviewsChanged = viewModel.settings::setAutoLoadMapPreviews,
            onHapticFeedbackChanged = viewModel.settings::setHapticFeedbackEnabled,
            onProModeChanged = viewModel.settings::setProMode,
            onMaxVisibleAllDayItemsChanged = viewModel.settings::setMaxVisibleAllDayItems,
            onMultiDaySidebarControlsChanged = viewModel.settings::setMultiDaySidebarControlsEnabled,
            onMultiDayCountChanged = viewModel.settings::setMultiDayCount,
            onWeekViewEnabledChanged = viewModel.settings::setWeekViewEnabled,
            onFullWeekSwipeEnabledChanged = viewModel.settings::setFullWeekSwipeEnabled,
            onFocusTitleOnCreateChanged = viewModel.settings::setFocusTitleOnCreate,
            onFirstDayOfWeekSelected = viewModel.settings::setFirstDayOfWeek,
            onShowCompletedTasksChanged = viewModel.settings::setShowCompletedTasksInCalendar,
            onShowCalendarWeeksChanged = viewModel.settings::setShowCalendarWeeks,
            onDefaultEventDurationChanged = viewModel.settings::setDefaultEventDurationMinutes,
            onDefaultTaskDatesSelected = viewModel.settings::setDefaultTaskDates,
            onDefaultTaskHasTimeChanged = viewModel.settings::setDefaultTaskHasTime,
            onDefaultEventRemindersChanged = viewModel.settings::setDefaultEventReminderMinutes,
            onDefaultTaskRemindersChanged = viewModel.settings::setDefaultTaskReminderMinutes,
            onReminderPresetsChanged = viewModel.settings::setReminderPresets,
            onTaskStartNotificationsChanged = viewModel.settings::setTaskStartNotificationsEnabled,
            onTaskEndNotificationsChanged = viewModel.settings::setTaskEndNotificationsEnabled,
            onEventStartNotificationsChanged = viewModel.settings::setEventStartNotificationsEnabled,
            onEventEndNotificationsChanged = viewModel.settings::setEventEndNotificationsEnabled,
            onDefaultEventCollectionSelected = viewModel.settings::setDefaultEventCollectionHref,
            onDefaultTaskCollectionSelected = viewModel.settings::setDefaultTaskCollectionHref,
            onEventFieldOrderChanged = viewModel.settings::setEventFieldOrder,
            onTaskFieldOrderChanged = viewModel.settings::setTaskFieldOrder,
            onCollectionsReordered = viewModel.sources::applyCollectionOrder,
            onManualLogin = { serverUrl, username, password, onResult ->
                viewModel.sources.manualLogin(serverUrl, username, password, onResult)
            },
            onApproveAccountOrigin = viewModel.sources::approveAccountOrigin,
            credentialsReadable = viewModel.sources::credentialsReadable,
            onResetCredentials = viewModel.sources::resetCredentials,
            onBrowserLogin = viewModel.sources::startBrowserLogin,
            onAddReadOnlyCalendar = viewModel.sources::addReadOnlyCalendar,
            onAddAndroidCalendars = viewModel.sources::addAndroidDeviceCalendars,
            onDisabledAndroidProviderCalendarsVisibleChanged = viewModel.sources::setDisabledAndroidProviderCalendarsVisible,
            onUpdateAccount = viewModel.sources::updateAccount,
            onDeleteAccount = viewModel.sources::deleteAccount,
            onCreateCalDavCalendar = viewModel.sources::createCalDavCalendar,
            onSync = viewModel.sources::syncNow,
            onSyncIntervalChanged = viewModel.settings::setSyncIntervalMinutes,
            onCollectionSettings = shell::editCollection,
            onRenameCollection = { collection, name ->
                viewModel.sources.updateCollectionAppearance(collection.href, name, collection.customColor)
            },
            onGroupSettings = shell::editGroup,
            onCreateGroup = viewModel.sources::createGroup,
            onRestoreAccountImage = viewModel.sources::restoreAccountImage,
            trashCount = trash.entries.size,
            onRecentlyDeleted = shell::openTrash,
            recentlyDeletedPane = {
                RecentlyDeletedPage(
                    trash = trash,
                    taskColorMode = state.taskColorMode,
                    onItemClick = shell::openTrashedDetail,
                    onEmptyTrash = viewModel.trash::emptyTrash,
                    onDismissNotice = viewModel.trash::dismissNotice,
                    onOpened = viewModel.trash::refresh,
                    onClose = {},
                    embedded = true,
                )
            },
            problemCount = problemCount,
            onProblems = shell::openProblems,
            covered = covered,
            onDeleteLocalCalendar = viewModel.sources::deleteLocalCalendar,
            onExportAccount = viewModel.sources::exportAccount,
            onPickAccountImage = viewModel.sources::setAccountImage,
            onRemoveAccountImage = viewModel.sources::removeAccountImage,
            onAvatarColorSelected = viewModel.sources::setAvatarColor,
            onAddLocalCalendar = viewModel.sources::addLocalCalendar,
            onClose = shell::closeSettings,
        )
    }
}

@Composable
fun WelcomeOverlay(
    viewModel: CalendarViewModel,
    welcomeCompleted: Boolean,
    onConnectCalendars: () -> Unit,
) {
    if (!welcomeCompleted) {
        WelcomeScreen(
            onStartFresh = viewModel.settings::completeWelcome,
            onConnectCalendars = {
                viewModel.settings.completeWelcome()
                onConnectCalendars()
            },
        )
    }
}

@Composable
fun CollectionSettingsHost(
    viewModel: CalendarViewModel,
    state: CalendarUiState,
    shell: CalendarShellUiState,
) {
    val platformContext = LocalPlatformContext.current
    shell.editingCollection?.let { collection ->
        var pickingGroup by remember(collection.href) { mutableStateOf(false) }
        KgsModalBottomSheet(
            onDismissRequest = shell::closeCollectionEditor,
            modifier = Modifier.zIndex(80f),
            // The settings measure themselves: the sheet opens as far as they need, fully when they do not fit.
            initialSnap = SheetSnap.Expanded,
        ) {
            CollectionSettingsSheet(
                collection = collection,
                visibleInViews = collection.href !in state.hiddenCollectionHrefs,
                eventsVisible = collection.href !in state.collectionVisibility.eventsHiddenIn,
                tasksVisible = collection.href !in state.collectionVisibility.tasksHiddenIn,
                categoriesSynced = state.categorySync.usesCategoriesOf(collection),
                onCategoriesSyncedChanged = { synced ->
                    viewModel.settings.setCollectionCategorySync(collection, synced)
                },
                onSave = { name, color ->
                    viewModel.sources.updateCollectionAppearance(collection.href, name, color)
                    shell.closeCollectionEditor()
                },
                onEnabledChanged = { enabled ->
                    viewModel.sources.setCollectionEnabled(collection.href, enabled)
                    shell.setEditingCollectionEnabled(enabled)
                },
                onVisibleInViewsChanged = { visible ->
                    viewModel.settings.setCollectionVisibleInViews(collection.href, visible)
                },
                onEventsVisibleChanged = { visible ->
                    viewModel.settings.setCollectionEventsVisible(collection.href, visible)
                },
                onTasksVisibleChanged = { visible ->
                    viewModel.settings.setCollectionTasksVisible(collection.href, visible)
                },
                onDelete = if (collection.canDeleteFromServerForUi()) {
                    {
                        viewModel.sources.deleteCalDavCalendar(collection.href)
                        shell.closeCollectionEditor()
                    }
                } else {
                    null
                },
                groupName = state.calendarGroups.groupOf(collection)?.displayName(),
                onChooseGroup = { pickingGroup = true },
                onExport = { target -> viewModel.sources.exportCollection(collection.href, target) },
                onShareLink = { url -> if (platformContext.shareText(url)) viewModel.sources.linkCopied() },
                onClose = shell::closeCollectionEditor,
            )
        }
        if (pickingGroup) {
            CalendarGroupPickerDialog(
                collection = collection,
                groups = state.calendarGroups,
                accounts = state.accounts,
                images = state.sourceImages,
                settings = state.calendarGroupSettings,
                onSelect = { groupKey -> viewModel.sources.moveCollectionToGroup(collection.href, groupKey) },
                onCreate = { name -> viewModel.sources.moveCollectionToNewGroup(collection.href, name) },
                onDismiss = { pickingGroup = false },
            )
        }
    }
}

/** Renames a sidebar group and sets its picture (opened from the sidebar or the source list). */
@Composable
fun CalendarGroupDialogHost(
    viewModel: CalendarViewModel,
    state: CalendarUiState,
    shell: CalendarShellUiState,
) {
    val groupKey = shell.editingGroupKey ?: return
    val group = state.calendarGroups.firstOrNull { it.key == groupKey }
    if (group == null) {
        // A group just created is saved a moment later; any other group is gone.
        LaunchedEffect(groupKey) {
            delay(1_000)
            shell.closeGroupEditor()
        }
        return
    }
    val owner = group.owner
    val isCustom = group.kind == CalendarSourceGroupKind.Custom
    CalendarGroupSettingsDialog(
        group = group,
        images = state.sourceImages,
        settings = state.calendarGroupSettings,
        onRename = { name -> viewModel.sources.renameGroup(group.key, name) },
        onPickImage = { uri -> viewModel.sources.setGroupImage(group.key, uri) },
        onRemoveImage = { viewModel.sources.removeGroupImage(group.key) },
        onRestoreImage = owner?.takeIf { it.canRestoreImage(state.sourceImages, state.calendarGroupSettings) }
            ?.let { { viewModel.sources.restoreAccountImage(it.id) } },
        onColorSelected = { color -> viewModel.sources.setAvatarColor(group.avatarColorKey(), color) },
        calendars = if (isCustom) state.collections.filter { it.isVisibleInSettingsCalendarList() } else emptyList(),
        groups = state.calendarGroups,
        onCalendarsChanged = { added, removed ->
            added.forEach { viewModel.sources.moveCollectionToGroup(it, group.key) }
            removed.forEach { viewModel.sources.moveCollectionToGroup(it, null) }
        },
        onDelete = if (isCustom) ({ viewModel.sources.deleteGroup(group.key) }) else null,
        onDismiss = shell::closeGroupEditor,
    )
}

@Composable
fun RecurringSaveDialogHost(
    viewModel: CalendarViewModel,
    shell: CalendarShellUiState,
    showHiddenSaveNotice: (collectionHref: String?, kind: HiddenSaveKind) -> Unit,
) {
    shell.recurringSaveRequest?.let { request ->
        // The sheet behind the dialog closes, with its draft, once the save is stored.
        val saveFromDialog: (() -> Unit) -> Unit = { save ->
            shell.dismissRecurringSave()
            val outcome = when (request) {
                is RecurringSaveRequest.Event -> EditorSaveOutcome(request.payload.collectionHref, HiddenSaveKind.Event, finishCreation = false)
                is RecurringSaveRequest.Task -> EditorSaveOutcome(request.payload.collectionHref, HiddenSaveKind.Task, finishCreation = false)
            }
            viewModel.edits.trackEditorSave(outcome.copy(draftId = shell.editorDraftId), save)
        }
        RecurringSaveScopeDialog(
            itemLabel = when (request) {
                is RecurringSaveRequest.Event -> stringResource(Res.string.event)
                is RecurringSaveRequest.Task -> stringResource(Res.string.task)
            },
            onDismiss = shell::dismissRecurringSave,
            onSaveThis = {
                saveFromDialog {
                    when (request) {
                        is RecurringSaveRequest.Event -> viewModel.edits.updateEventOccurrence(
                            request.event.resourceHref,
                            request.event.occurrenceStartForEdit(),
                            request.payload,
                        )
                        is RecurringSaveRequest.Task -> viewModel.edits.updateTaskOccurrence(request.task.resourceHref, request.task.occurrenceStartForEdit(), request.payload)
                    }
                }
            },
            onSaveFollowing = {
                saveFromDialog {
                    when (request) {
                        is RecurringSaveRequest.Event -> viewModel.edits.updateEventFollowing(
                            request.event.resourceHref,
                            request.event.occurrenceStartForEdit(),
                            request.payload,
                        )
                        is RecurringSaveRequest.Task -> viewModel.edits.updateTaskFollowing(request.task.resourceHref, request.task.occurrenceStartForEdit(), request.payload)
                    }
                }
            },
            onSaveAll = {
                saveFromDialog {
                    when (request) {
                        is RecurringSaveRequest.Event -> viewModel.edits.updateEvent(request.event.resourceHref, request.payload)
                        is RecurringSaveRequest.Task -> viewModel.edits.updateTask(request.task.resourceHref, request.payload)
                    }
                }
            },
        )
    }
}

/** Keeps the content composed, with its state, but neither draws it nor lets it take touches. */
private fun Modifier.hiddenWhen(hidden: Boolean): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    layout(placeable.width, placeable.height) {
        if (!hidden) placeable.place(0, 0)
    }
}
