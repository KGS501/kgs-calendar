package com.kgs.calendar.ui

import com.kgs.calendar.time.*
import kotlinx.datetime.*
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.rememberTextMeasurer
import com.kgs.calendar.ui.platform.LocalPlatformContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.kgs.calendar.ui.platform.openUrl
import com.kgs.calendar.data.local.entity.EventEntity
import com.kgs.calendar.data.local.entity.TaskEntity
import com.kgs.calendar.domain.model.CalendarViewMode
import com.kgs.calendar.domain.model.MutationAction
import com.kgs.calendar.navigation.SharedEventDraft
import com.kgs.calendar.ui.layout.SheetOrigin
import com.kgs.calendar.ui.model.occurrenceStartForEdit
import com.kgs.calendar.ui.res.Res
import com.kgs.calendar.ui.res.stringResource
import com.kgs.calendar.ui.shell.CalendarUnderPages
import com.kgs.calendar.ui.shell.calmWhileHidden
import com.kgs.calendar.ui.shell.eventDraftColor
import com.kgs.calendar.ui.shell.newEventSchedule
import com.kgs.calendar.ui.shell.newTaskSchedule
import com.kgs.calendar.ui.shell.rememberCalendarShellUiState
import com.kgs.calendar.ui.shell.taskDraftColor
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.kgs.calendar.ui.desktop.steppedDate
import com.kgs.calendar.ui.CalendarUiState
import com.kgs.calendar.ui.SettingsDestination
import com.kgs.calendar.domain.model.coerceMultiDayCount
import com.kgs.calendar.ui.platform.ProvideCalendarShortcuts
import com.kgs.calendar.ui.platform.CalendarShortcuts

/**
 * The themed app body: derives the render state, owns the shell navigation state and composes
 * the calendar scaffold, sheets and overlays in their drawing order.
 */
@Composable
fun CalendarAppContent(
    viewModel: CalendarViewModel,
    state: CalendarUiState,
    today: LocalDate,
) {
    // Cards anywhere below open their right-click menu here (see itemContextMenu). Phones have none:
    // there it would only add a position callback and a pointer handler to every card.
    val options by viewModel.viewOptions.collectAsState()
    val controls = remember(viewModel) { ViewControls(viewModel.settings) }
    val itemMenu = remember { ItemContextMenuState() }
    val desktop = com.kgs.calendar.ui.desktop.LocalCalendarChrome.current == com.kgs.calendar.ui.desktop.CalendarChrome.Desktop
    // Floating windows ask it which card was tapped, so tablets need it as well.
    val panes = com.kgs.calendar.ui.desktop.LocalCalendarChrome.current.hasPanes
    val scope = rememberCoroutineScope()
    val tooltips = remember(desktop) { if (desktop) DesktopTooltips() else null }
    val priorityClock = remember(desktop) { PriorityClock(scope, desktop) }
    val readOnlyHrefs = remember(state.collections) { state.collections.readOnlyHrefs() }
    var startScreenShown by remember { mutableStateOf(!state.initialDataLoaded || desktop) }
    val isStartScreenShown = remember { { startScreenShown } }
    CompositionLocalProvider(
        LocalDesktopTooltips provides tooltips,
        LocalPriorityClock provides priorityClock,
        LocalViewOptions provides options,
        LocalFirstDayOfWeek provides state.firstDayOfWeek,
        LocalViewControls provides controls,
        LocalItemContextMenu provides itemMenu.takeIf { panes },
        LocalReadOnlyCollectionHrefs provides readOnlyHrefs,
        LocalStartScreenShown provides isStartScreenShown,
        LocalCardTextMeasurer provides rememberTextMeasurer(KeptCardTexts),
    ) {
        if (desktop) SelectionEffects(itemMenu.selection, viewModel)
        CalendarAppBody(viewModel, state, today, itemMenu, onStartScreenGone = { startScreenShown = false })
        FocusPicker(state, controls, options)
        if (tooltips != null) DesktopTooltipHost(tooltips)
    }
}

/** As many texts of cards as a few full weeks have. */
private const val KeptCardTexts = 800

/** What the calendar under the pages shows. */
private data class CalendarContent(
    val state: CalendarUiState,
    val renderState: CalendarUiState,
)

@Composable
private fun CalendarAppBody(
    viewModel: CalendarViewModel,
    state: CalendarUiState,
    today: LocalDate,
    itemMenu: ItemContextMenuState,
    onStartScreenGone: () -> Unit,
) {
    val defaultWireframeColor = WarmBrown.toArgb()
    val context = LocalPlatformContext.current
    val shell = rememberCalendarShellUiState(
        state = state,
        today = today,
        defaultWireframeColor = defaultWireframeColor,
        editorDrafts = viewModel.editorDrafts,
    )
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        viewModel.editorDrafts.flush()
    }
    val searchScope = rememberCoroutineScope()
    var foregroundRecenterRequest by rememberSaveable { mutableStateOf(0) }
    val deleteFadeResourceHrefs = remember { mutableStateMapOf<String, Unit>() }
    val fadingState = rememberVisibilityExit(state)
    val pendingDeleteHrefs = remember(state.pendingMutationItems) {
        state.pendingMutationItems
            .filter { it.action == MutationAction.Delete }
            .map { it.resourceHref }
            .toSet()
    }
    LaunchedEffect(pendingDeleteHrefs) {
        pendingDeleteHrefs.forEach { href ->
            deleteFadeResourceHrefs[href] = Unit
            launch {
                delay(30 * 60 * 1000L)
                deleteFadeResourceHrefs.remove(href)
            }
        }
    }
    val retainedDeleteHrefs = deleteFadeResourceHrefs.keys.toSet() + pendingDeleteHrefs
    val smoothEvents = rememberSmoothRemoval(
        fadingState.state.events,
        EventEntity::smoothRemovalKey,
        EventEntity::resourceHref,
        retainedDeleteHrefs,
    )
    val smoothSearchEvents = rememberSmoothRemoval(
        fadingState.state.searchResults,
        { "${it.resourceHref}:${it.occurrenceStartForEdit()}" },
        EventEntity::resourceHref,
        retainedDeleteHrefs,
    )
    val smoothDatedTasks = rememberSmoothRemoval(
        fadingState.state.datedTasks,
        TaskEntity::smoothRemovalKey,
        TaskEntity::resourceHref,
        retainedDeleteHrefs,
    )
    val smoothInboxTasks = rememberSmoothRemoval(
        fadingState.state.inboxTasks,
        TaskEntity::smoothRemovalKey,
        TaskEntity::resourceHref,
        retainedDeleteHrefs,
    )
    val smoothScheduledOpenTasks = rememberSmoothRemoval(
        fadingState.state.scheduledOpenTasks,
        TaskEntity::smoothRemovalKey,
        TaskEntity::resourceHref,
        retainedDeleteHrefs,
    )
    val smoothMissedTaskOccurrences = rememberSmoothRemoval(
        fadingState.state.missedTaskOccurrences,
        TaskEntity::smoothRemovalKey,
        TaskEntity::resourceHref,
        retainedDeleteHrefs,
    )
    val smoothCompletedTasks = rememberSmoothRemoval(
        fadingState.state.completedTasks,
        TaskEntity::smoothRemovalKey,
        TaskEntity::resourceHref,
        retainedDeleteHrefs,
    )
    val smoothSearchTasks = rememberSmoothRemoval(
        fadingState.state.searchTaskResults,
        { "${it.resourceHref}:${it.occurrenceStartForEdit()}" },
        TaskEntity::resourceHref,
        retainedDeleteHrefs,
    )
    val renderState = state.copy(
        events = smoothEvents.items,
        searchResults = smoothSearchEvents.items,
        searchTaskResults = smoothSearchTasks.items,
        datedTasks = smoothDatedTasks.items,
        inboxTasks = smoothInboxTasks.items,
        scheduledOpenTasks = smoothScheduledOpenTasks.items,
        missedTaskOccurrences = smoothMissedTaskOccurrences.items,
        completedTasks = smoothCompletedTasks.items,
    )
    val exitingResourceHrefs = fadingState.hidden + smoothEvents.exitingResourceHrefs +
        smoothSearchEvents.exitingResourceHrefs +
        smoothDatedTasks.exitingResourceHrefs +
        smoothInboxTasks.exitingResourceHrefs +
        smoothScheduledOpenTasks.exitingResourceHrefs +
        smoothMissedTaskOccurrences.exitingResourceHrefs +
        smoothCompletedTasks.exitingResourceHrefs +
        smoothSearchTasks.exitingResourceHrefs
    val problemItems = state.problemItems()
    // Hand the local functions that read `state` to children as lambdas, never as `::` references:
    // a reference to a local function equals every earlier one, so Compose would keep the first
    // instance and its state from the first composition.
    fun showHiddenSaveNotice(collectionHref: String?, kind: HiddenSaveKind) {
        shell.showHiddenSaveNotice(collectionHref, kind, state)
    }

    // Android back navigation: close the topmost open overlay, otherwise step back
    // through the view history (e.g. Day -> Month -> Multiple days), and only let the system
    // close the app when there is nothing left to go back to.
    fun selectCalendarView(viewMode: CalendarViewMode) {
        if (viewMode != state.selectedView) {
            shell.recordViewChange(state.selectedView)
            viewModel.selectView(viewMode)
        }
    }
    fun closeSearch() {
        shell.closeSearch()
        searchScope.launch {
            delay(MotionMedium.toLong())
            if (!shell.searchOpen) viewModel.search.setSearchQuery("")
        }
    }
    BackHandler(enabled = shell.canNavigateBack) {
        shell.navigateBack(closeSearch = ::closeSearch, selectView = viewModel::selectView)
    }
    // With items selected, Escape gives up the selection before it goes back to another view.
    val selection = itemMenu.selection
    BackHandler(enabled = selection.items.isNotEmpty() && !shell.anyOverlayOpen) {
        if (!selection.saving) selection.items.clear()
    }

    LaunchedEffect(state.externalLoginUrl) {
        val url = state.externalLoginUrl ?: return@LaunchedEffect
        context.openUrl(url)
        viewModel.sources.externalLoginUrlConsumed()
    }
    LaunchedEffect(shell.creationSheet) {
        shell.onCreationSheetClosed()
    }
    LaunchedEffect(shell.detailSheet) {
        shell.onDetailSheetClosed()
    }

    fun openEventCreation(date: LocalDate) {
        shell.openEventCreation(
            schedule = newEventSchedule(date, LocalTime.now(), state.defaultEventDurationMinutes),
            wireframeColor = state.collections.eventDraftColor(state.defaultEventCollectionHref, defaultWireframeColor),
        )
    }

    /** Like "New event" from the create button, with the shared text as title and description. */
    fun openSharedEventCreation(shared: SharedEventDraft) {
        shell.openEventCreation(
            schedule = shared.editorSchedule(state.defaultFabCreationDate(), LocalTime.now(), state.defaultEventDurationMinutes),
            wireframeColor = state.collections.eventDraftColor(state.defaultEventCollectionHref, defaultWireframeColor),
            prefill = EditorTransferDraft(
                title = shared.title,
                notes = shared.notes,
                location = shared.location,
                reminderMinutes = state.defaultEventReminderMinutes,
                sourceDefaultReminderMinutes = state.defaultEventReminderMinutes,
            ),
        )
    }

    val currentOpenSharedEventCreation by rememberUpdatedState<(SharedEventDraft) -> Unit> { openSharedEventCreation(it) }
    val shareScope = rememberCoroutineScope()

    /**
     * After process death the shell reopens its saved sheets only once the data has loaded; a share
     * that arrives meanwhile waits for that, so the restore does not replace its editor.
     */
    fun openSharedEventCreationAfterRestore(shared: SharedEventDraft) {
        if (!shell.hasPendingRestore) {
            openSharedEventCreation(shared)
            return
        }
        shareScope.launch {
            snapshotFlow { shell.hasPendingRestore }.first { !it }
            currentOpenSharedEventCreation(shared)
        }
    }

    fun openTaskCreation(
        date: LocalDate,
        scheduledForDay: Boolean,
        useTaskDefaults: Boolean = false,
        origin: SheetOrigin = SheetOrigin.Calendar,
    ) {
        shell.openTaskCreation(
            schedule = newTaskSchedule(
                date = date,
                now = LocalTime.now(),
                scheduledForDay = scheduledForDay,
                useTaskDefaults = useTaskDefaults,
                defaultTaskDates = state.defaultTaskDates,
                defaultTaskHasTime = state.defaultTaskHasTime,
                defaultEventDurationMinutes = state.defaultEventDurationMinutes,
            ),
            wireframeColor = state.collections.taskDraftColor(state.defaultTaskCollectionHref, defaultWireframeColor),
            origin = origin,
        )
    }

    LaunchedEffect(shell.settingsOpen) {
        if (shell.settingsOpen) {
            viewModel.sources.refreshAndroidProviderDiagnostics()
        } else {
            viewModel.holdSharedEvent(false)
        }
    }
    CalendarLaunchEventsEffect(
        events = viewModel.uiEvents,
        onCreateEvent = { openEventCreation(it) },
        onCreateSharedEvent = { openSharedEventCreationAfterRestore(it) },
        onCreateTask = { date, scheduledForDay -> openTaskCreation(date, scheduledForDay) },
        onOpenDetail = shell::openLaunchedDetail,
        onOpenTaskList = shell::openTaskDrawer,
        onForegroundRecentered = { foregroundRecenterRequest += 1 },
    )
    val paneLayout = com.kgs.calendar.ui.desktop.LocalPaneLayout.current
    val windowWidth = com.kgs.calendar.ui.layout.currentCalendarWindowLayout().widthDp.toFloat()
    fun showDate(date: LocalDate) {
        viewModel.selectDate(date)
        shell.requestDate(date)
    }
    val controls = LocalViewControls.current
    val options = LocalViewOptions.current
    // Tablets have no year view: one that is still open when the window turns into a tablet's makes way
    // for the selected view, and stays closed when it turns back.
    val tablet = com.kgs.calendar.ui.desktop.LocalCalendarChrome.current == com.kgs.calendar.ui.desktop.CalendarChrome.Tablet
    LaunchedEffect(tablet) { if (tablet) shell.yearViewOpen = false }
    val editorSave by viewModel.edits.editorSave.collectAsState()
    var replacementOfEditor by remember { mutableStateOf<(() -> Unit)?>(null) }

    /** Opens another editor from the keyboard. One with unsaved input is only given up when the user says so. */
    fun replaceEditor(open: () -> Unit) {
        when {
            shell.creationSheet == null -> open()
            editorSave is EditorSaveState.Saving || editorSave is EditorSaveState.Saved -> Unit
            shell.editorHasInput -> replacementOfEditor = open
            else -> {
                shell.closeCreationSheet()
                open()
            }
        }
    }
    ProvideCalendarShortcuts(
        shortcuts = CalendarShortcuts(
            newEvent = { replaceEditor { openEventCreation(state.defaultFabCreationDate()) } },
            newTask = { replaceEditor { openTaskCreation(state.defaultFabCreationDate(), scheduledForDay = true) } },
            search = shell::openSearch,
            focus = { controls?.toggle(options) },
            tasks = { if (paneLayout.fitted(windowWidth).tasksWidthDp != null) paneLayout.pinTasksPane(false) else shell.openTaskDrawer() },
            menu = shell::openMenuDrawer,
            settings = { shell.openSettings(SettingsDestination.Main) },
            today = {
                viewModel.today()
                shell.requestDate(LocalDate.now())
            },
            step = { direction -> showDate(state.steppedDate(direction, shell.yearViewOpen)) },
            nudge = { direction ->
                // The multi-day view moves by a day; a week view keeps its weeks and other views their pages.
                if (!shell.yearViewOpen && state.selectedView == CalendarViewMode.ThreeDay && !state.weekViewEnabled) {
                    showDate(state.selectedDate.plusDays(direction.toLong()))
                } else {
                    showDate(state.steppedDate(direction, shell.yearViewOpen))
                }
            },
            nudgeVertical = { direction ->
                when {
                    shell.yearViewOpen -> shell.requestScrollStep(direction)
                    state.selectedView == CalendarViewMode.Month -> showDate(state.steppedDate(direction))
                }
            },
            selectView = { view ->
                shell.yearViewOpen = false
                viewModel.selectView(view)
            },
            yearView = { if (!tablet) shell.yearViewOpen = true },
            changeDayCount = { delta ->
                if (state.selectedView == CalendarViewMode.ThreeDay && !shell.yearViewOpen) {
                    viewModel.settings.setMultiDayCount((state.multiDayCount + delta).coerceMultiDayCount())
                }
            },
            refresh = viewModel.sources::syncNow,
        ),
        // Only while nothing covers the calendar; a view switch (which back can undo) keeps them on, and so
        // does a floating window. Dialogs and menus take the keys before they get here.
        enabled = !shell.calendarCovered && controls?.activateOnSave == null && state.welcomeCompleted,
    )
    replacementOfEditor?.takeIf { shell.creationSheet != null }?.let { open ->
        KgsAlertDialog(
            onDismissRequest = { replacementOfEditor = null },
            title = { Text(stringResource(Res.string.discard_input_title)) },
            text = { Text(stringResource(Res.string.discard_input_body)) },
            confirmButton = {
                DialogConfirmButton(stringResource(Res.string.discard_input), destructive = true, onClick = {
                    replacementOfEditor = null
                    shell.closeCreationSheet()
                    open()
                })
            },
            dismissButton = { DialogDismissButton(stringResource(Res.string.keep_editing), onClick = { replacementOfEditor = null }) },
        )
    }
    LaunchedEffect(shell.creationSheet == null) {
        if (shell.creationSheet == null) replacementOfEditor = null
    }

    // The calendar's own callbacks stay the same objects, so that it is left alone while its state is.
    val currentSelectView by rememberUpdatedState<(CalendarViewMode) -> Unit> { selectCalendarView(it) }
    val currentCreateEvent by rememberUpdatedState<(LocalDate) -> Unit> { openEventCreation(it) }
    val currentCreateTask by rememberUpdatedState<(LocalDate, Boolean, SheetOrigin) -> Unit> { date, useTaskDefaults, origin ->
        openTaskCreation(date, scheduledForDay = false, useTaskDefaults = useTaskDefaults, origin = origin)
    }
    val currentCloseSearch by rememberUpdatedState<() -> Unit> { closeSearch() }
    val calendar = calmWhileHidden(CalendarContent(state, renderState), shell.calendarHidden)

    CompositionLocalProvider(
        LocalPendingMutations provides state.pendingMutationItems,
        LocalExitingResourceHrefs provides exitingResourceHrefs,
    ) {
        CalendarUnderPages(shell) {
            CalendarAppScaffold(
                viewModel = viewModel,
                state = calendar.state,
                renderState = calendar.renderState,
                shell = shell,
                today = today,
                defaultWireframeColor = defaultWireframeColor,
                foregroundRecenterRequest = foregroundRecenterRequest,
                onViewSelected = { currentSelectView(it) },
                onCreateEvent = { currentCreateEvent(it) },
                onCreateTask = { date, useTaskDefaults, origin -> currentCreateTask(date, useTaskDefaults, origin) },
                onCloseSearch = { currentCloseSearch() },
            )
        }
    }

    ProblemsOverlay(viewModel = viewModel, shell = shell, problemItems = problemItems)
    CreationSheetHost(
        viewModel = viewModel,
        state = state,
        shell = shell,
        today = today,
        showHiddenSaveNotice = { href, kind -> showHiddenSaveNotice(href, kind) },
        onCloseSearch = ::closeSearch,
    )
    HiddenSaveNoticeDialog(viewModel = viewModel, state = state, shell = shell)
    CompletedTasksOverlay(viewModel = viewModel, renderState = renderState, shell = shell)
    RecentlyDeletedOverlay(viewModel = viewModel, state = state, shell = shell)
    DetailSheetHost(
        viewModel = viewModel,
        state = state,
        renderState = renderState,
        shell = shell,
        today = today,
    )
    if (LocalItemContextMenu.current != null && shell.creationSheet == null && shell.detailSheet == null) {
        SelectionBar(itemMenu.selection, state, viewModel.edits)
    }
    ItemContextMenuHost(menu = itemMenu, viewModel = viewModel, state = state, shell = shell, today = today)
    SettingsOverlay(viewModel = viewModel, state = state, shell = shell, problemCount = problemItems.size)
    WelcomeOverlay(
        viewModel = viewModel,
        welcomeCompleted = state.welcomeCompleted,
        onConnectCalendars = {
            // A share that waited for the welcome screen opens once the new calendars are set up.
            viewModel.holdSharedEvent(true)
            shell.openAddCalendarSources()
        },
    )
    CollectionSettingsHost(viewModel = viewModel, state = state, shell = shell)
    CalendarGroupDialogHost(viewModel = viewModel, state = state, shell = shell)
    RecurringSaveDialogHost(
        viewModel = viewModel,
        shell = shell,
        showHiddenSaveNotice = { href, kind -> showHiddenSaveNotice(href, kind) },
    )
    val desktop = com.kgs.calendar.ui.desktop.LocalCalendarChrome.current == com.kgs.calendar.ui.desktop.CalendarChrome.Desktop
    StartupOverlay(ready = state.initialDataLoaded, alwaysShow = desktop, onGone = onStartScreenGone)
    val whatsNewPending by viewModel.settings.whatsNewPending.collectAsState(false)
    if (state.initialDataLoaded && state.welcomeCompleted && whatsNewPending && !shell.anyOverlayOpen) {
        WhatsNewDialog(onDismiss = viewModel.settings::dismissWhatsNew)
    }
}
