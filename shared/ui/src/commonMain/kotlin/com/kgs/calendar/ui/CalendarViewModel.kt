package com.kgs.calendar.ui

import com.kgs.calendar.time.*
import kotlinx.datetime.*
import com.kgs.calendar.domain.time.orDeviceZone
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kgs.calendar.data.CalendarRepository
import com.kgs.calendar.data.local.entity.TaskEntity
import com.kgs.calendar.data.settings.SettingsStore
import com.kgs.calendar.domain.event.occurrenceStartMillis
import com.kgs.calendar.domain.event.repeats
import com.kgs.calendar.domain.model.CalendarRange
import com.kgs.calendar.domain.model.CalendarViewMode
import com.kgs.calendar.domain.model.AgendaWindowPolicy
import com.kgs.calendar.domain.model.CalendarWindowLayout
import com.kgs.calendar.domain.model.MultiDayCounts
import com.kgs.calendar.domain.model.calendarViewModeForOrientation
import com.kgs.calendar.domain.model.DEFAULT_MULTI_DAY_COUNT
import com.kgs.calendar.domain.model.coerceMultiDayCount
import com.kgs.calendar.domain.model.startOfWeek
import com.kgs.calendar.domain.model.timelineDayCount
import com.kgs.calendar.domain.model.timelineEntryDate
import com.kgs.calendar.domain.model.timelineRestoreDate
import com.kgs.calendar.domain.model.timelineVisibleAnchor
import com.kgs.calendar.domain.model.visibleRangeFor
import com.kgs.calendar.domain.source.CollectionVisibility
import com.kgs.calendar.lifecycle.ForegroundRecenterPolicy
import com.kgs.calendar.ui.timeline.TimelineOrientationViewportMemory
import com.kgs.calendar.reminder.TaskMutationCoordinator
import com.kgs.calendar.domain.model.CalendarOccurrenceId
import com.kgs.calendar.navigation.CalendarLaunchAction
import com.kgs.calendar.navigation.CalendarLaunchResolver
import com.kgs.calendar.navigation.CalendarLaunchTarget
import com.kgs.calendar.navigation.SharedEventDraft
import com.kgs.calendar.sync.SourceCalendarMutationCoordinator
import com.kgs.calendar.ui.editor.EditorDraftStore
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import com.kgs.calendar.time.ZoneId
import com.kgs.calendar.data.local.entity.EventEntity
import com.kgs.calendar.data.settings.AppColorMode
import com.kgs.calendar.data.settings.AppThemeMode

data class CalendarWidgetLaunchTarget(
    val date: LocalDate,
    /** Null keeps the current view and date, as for task taps: tasks open above any view. */
    val viewMode: CalendarViewMode?,
    val createEvent: Boolean = false,
    val createTaskScheduled: Boolean? = null,
    val openEventUid: String? = null,
    val openTaskUid: String? = null,
    /** Which occurrence of the item to open; null for single items and older widgets. */
    val openOccurrenceMillis: Long? = null,
    val openTaskList: Boolean = false,
)

private data class TimelinePolicySettings(
    val multiDayCount: Int,
    val weekViewEnabled: Boolean,
    val fullWeekSwipeEnabled: Boolean,
    val firstDayOfWeek: DayOfWeek,
)

private data class LoadedCalendarItems<T>(
    val range: CalendarRange,
    val items: List<T>,
)

/** Dated open tasks for the task list ([open]) and the missed recurring occurrences for the overdue list. */
private data class ScheduledOpenTasks(
    val open: List<TaskEntity>,
    val missed: List<TaskEntity>,
)

/**
 * Calendar navigation (date, view, visible/data ranges), the combined [uiState] and launch
 * handling. Settings, search, item edits and source management live in [settings], [search],
 * [edits] and [sources].
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CalendarViewModel(
    private val repository: CalendarRepository,
    private val settingsStore: SettingsStore,
    sourceCalendarMutationCoordinator: SourceCalendarMutationCoordinator,
    taskMutationCoordinator: TaskMutationCoordinator,
    private val calendarLaunchResolver: CalendarLaunchResolver,
    val timelineViewportMemory: TimelineOrientationViewportMemory,
    widgetRefresher: WidgetRefresher,
    reminderRescheduler: ReminderRescheduler,
    appLifecycleSignals: AppLifecycleSignals,
    uiStrings: UiStrings,
    pickedContentReader: PickedContentReader = PickedContentReader { null },
    calendarFileExporter: CalendarFileExporter = CalendarFileExporter { _, _ -> error("Export is not available.") },
    /** Null follows the device's zone, so a zone change applies while the app runs. */
    private val fixedZoneId: ZoneId? = null,
    initialWidgetLaunchTarget: CalendarWidgetLaunchTarget? = null,
    initialCalendarLaunchTarget: CalendarLaunchTarget? = null,
    initialSharedEvent: SharedEventDraft? = null,
    // False when the activity is restored from saved state: the launch was already handled then,
    // so only its date/view selection is reapplied.
    deliverInitialLaunchEvents: Boolean = true,
    /** The open editor's draft; kept here so that it survives rotation without the saved-state Bundle. */
    val editorDrafts: EditorDraftStore = EditorDraftStore(),
    /**
     * The saved look, when the platform could read it before the window opened: the startup screen then
     * shows in it right away instead of in the defaults until the settings are loaded.
     */
    initialThemeMode: AppThemeMode = AppThemeMode.KgsBlue,
    initialColorMode: AppColorMode = AppColorMode.Auto,
) : ViewModel() {
    private val zoneId: ZoneId get() = fixedZoneId.orDeviceZone()

    private val initialViewWidgetLaunch = initialWidgetLaunchTarget?.takeIf { it.viewMode != null }
    private val initialSelectedDate = initialCalendarLaunchTarget?.date ?: initialViewWidgetLaunch?.date ?: LocalDate.now()
    private val initialSelectedView = initialCalendarLaunchTarget?.viewMode ?: initialWidgetLaunchTarget?.viewMode ?: CalendarViewMode.ThreeDay
    private val initialDateNavigationSerial = if (initialViewWidgetLaunch != null || initialCalendarLaunchTarget != null) 1 else 0
    private val transient = CalendarTransientState()
    private val message = transient.message
    private val uiEventChannel = Channel<CalendarUiEvent>(Channel.BUFFERED)

    /** One-off launch commands; collect exactly once (see [CalendarUiEvent]). */
    val uiEvents: Flow<CalendarUiEvent> = uiEventChannel.receiveAsFlow()
    private var pendingOpenEventJob: Job? = null
    private var pendingOpenTaskJob: Job? = null
    private var pendingSharedEventJob: Job? = null

    /** True while the user connects calendars right after the welcome screen; a share waits for that. */
    private val sharedEventHeld = MutableStateFlow(false)
    private val windowLayout = MutableStateFlow(CalendarWindowLayout.PhonePortrait)
    private val useLandscapeEntryView = MutableStateFlow(false)
    private val selectedViewOverride = MutableStateFlow<CalendarViewMode?>(
        initialCalendarLaunchTarget?.viewMode ?: initialWidgetLaunchTarget?.viewMode,
    )
    private val selectedDateOverride = MutableStateFlow<LocalDate?>(
        initialCalendarLaunchTarget?.date ?: initialViewWidgetLaunch?.date,
    )

    /**
     * Stays a counter in [CalendarUiState]: the timeline pager treats any serial above the one it
     * last handled as "jump without animation", including when it is freshly composed.
     */
    private val dateNavigationSerial = MutableStateFlow(initialDateNavigationSerial)
    private val initialDataReady = MutableStateFlow(false)
    private var selectedDatePersistJob: Job? = null
    private val foregroundRecenterPolicy = ForegroundRecenterPolicy()
    private var explicitLaunchSuppressionUntilMillis = if (
        initialWidgetLaunchTarget != null || initialCalendarLaunchTarget != null
    ) {
        nowMillis() + EXPLICIT_LAUNCH_SUPPRESSION_MILLIS
    } else {
        Long.MIN_VALUE
    }

    val sources = CalendarSourceActions(
        scope = viewModelScope,
        repository = repository,
        settingsStore = settingsStore,
        sourceCalendarMutationCoordinator = sourceCalendarMutationCoordinator,
        reminderRescheduler = reminderRescheduler,
        appLifecycleSignals = appLifecycleSignals,
        strings = uiStrings,
        transient = transient,
        pickedContentReader = pickedContentReader,
        calendarFileExporter = calendarFileExporter,
    )

    val sponsorLinks = SponsorLinks(viewModelScope, settingsStore)

    val edits = CalendarEditActions(
        scope = viewModelScope,
        repository = repository,
        taskMutationCoordinator = taskMutationCoordinator,
        dismissChristmasSupport = settingsStore::dismissChristmasSupport,
        widgetRefresher = widgetRefresher,
        reminderRescheduler = reminderRescheduler,
        message = message,
        currentState = { uiState.value },
    )

    val trash = CalendarTrashActions(
        scope = viewModelScope,
        repository = repository,
        widgetRefresher = widgetRefresher,
        reminderRescheduler = reminderRescheduler,
        message = message,
    )

    init {
        viewModelScope.launch {
            // A deleted local calendar stays deleted until the user adds it again.
            runCatching { if (!settingsStore.localCalendarRemoved.first()) repository.ensureLocalCalendar() }
                .onSuccess { message.value = null }
                .onFailure { message.value = it.message ?: "Could not prepare local calendar." }
        }
        sources.adoptOwnedGroups()
        initialCalendarLaunchTarget?.let { target ->
            launchFromCalendarTarget(target, openDetail = deliverInitialLaunchEvents)
        }
        viewModelScope.launch {
            val blockInitialUi = runCatching {
                repository.shouldBlockInitialAndroidProviderRefresh()
            }.getOrDefault(false)
            if (!blockInitialUi) {
                initialDataReady.value = true
            }
            try {
                runCatching {
                    repository.refreshAndroidCalendarsIfEnabled(
                        includeDisabledProviderCalendars = sources.includeDisabledAndroidProviderCalendars(),
                    )
                    sources.refreshAndroidProviderDiagnosticsInternal()
                }
                    .onFailure { /* Missing permission should not show a startup error. */ }
            } finally {
                if (blockInitialUi) {
                    initialDataReady.value = true
                }
            }
        }
        if (initialWidgetLaunchTarget?.viewMode != null) {
            persistWidgetSelection(initialWidgetLaunchTarget.date, initialWidgetLaunchTarget.viewMode)
        }
        viewModelScope.launch {
            appLifecycleSignals.processForegroundedAt.collect { foregroundedAt ->
                val backgroundedAt = settingsStore.lastBackgroundedAtMillis.first()
                settingsStore.setLastBackgroundedAtMillis(null)
                if (
                    foregroundRecenterPolicy.shouldRecenter(
                        backgroundedAt = backgroundedAt,
                        foregroundedAt = foregroundedAt,
                        explicitLaunchPending = foregroundedAt <= explicitLaunchSuppressionUntilMillis,
                    )
                ) {
                    recenterToToday(LocalDate.now(zoneId))
                }
            }
        }
    }

    private val requestedSelectedView = combine(settingsStore.selectedView, selectedViewOverride) { stored, override -> override ?: stored }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, initialSelectedView)
    private val selectedView = combine(
        requestedSelectedView,
        windowLayout.map { it.isLandscape }.distinctUntilChanged(),
        useLandscapeEntryView,
    ) { requestedView, landscape, applyLandscapeEntry ->
        if (applyLandscapeEntry) {
            calendarViewModeForOrientation(requestedView, landscape)
        } else {
            requestedView
        }
    }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, initialSelectedView)
    private val restoredSelectedDate = restorePersistedSelectedDate(
        storedDate = settingsStore.selectedDate,
        storedView = settingsStore.selectedView,
        weekViewEnabled = settingsStore.weekViewEnabled,
        firstDayOfWeek = settingsStore.firstDayOfWeek,
    )
        .stateIn(viewModelScope, SharingStarted.Eagerly, initialSelectedDate)
    private val selectedDate = combine(restoredSelectedDate, selectedDateOverride) { restored, override ->
        override ?: restored
    }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, initialSelectedDate)
    private val agendaDataRange = MutableStateFlow(AgendaWindowPolicy.around(initialSelectedDate))
    val viewOptions = settingsStore.viewOptions
        .stateIn(viewModelScope, SharingStarted.Eagerly, com.kgs.calendar.data.settings.ViewOptions())
    /** Null until the saved columns are read, so the tablet layout doesn't open with the wrong ones. */
    val tabletPanes = settingsStore.tabletPanes
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    private val selection = MutableStateFlow<List<DetailSheet>>(emptyList())

    /** The keys of selected items that were deleted in the meantime, here or on another device. */
    val goneFromSelection: Flow<Set<String>> = selection.flatMapLatest { items ->
        if (items.isEmpty()) emptyFlow()
        else repository.observeItemChanges().mapLatest {
            val missing = items.filterNot { it.stillExists() }
            // A refresh can write an item anew; it is only gone if it stays away.
            if (missing.isNotEmpty()) delay(GONE_ITEM_RECHECK_MILLIS)
            missing.filterNot { it.stillExists() }.mapTo(mutableSetOf()) { it.selectionKey }
        }.filter { it.isNotEmpty() }
    }
    private val collectionVisibility = combine(settingsStore.collectionVisibility, viewOptions, selection) { visibility, options, selected ->
        val focus = options.focusCalendars.takeIf { options.focused } ?: return@combine visibility
        visibility.copy(
            focus = focus,
            keptInFocus = selected.filter { it.collectionHref !in focus }.mapTo(mutableSetOf()) { it.selectionKey },
        )
    }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, CollectionVisibility())
    private val multiDayCounts = combine(
        settingsStore.portraitMultiDayCount,
        settingsStore.landscapeMultiDayCount,
        settingsStore.largePortraitMultiDayCount,
        settingsStore.largeLandscapeMultiDayCount,
        ::MultiDayCounts,
    )
        .stateIn(viewModelScope, SharingStarted.Eagerly, MultiDayCounts())
    private val multiDayCount = combine(multiDayCounts, windowLayout) { counts, layout ->
        counts.countFor(layout.multiDayCountBucket)
    }
        .stateIn(viewModelScope, SharingStarted.Eagerly, DEFAULT_MULTI_DAY_COUNT)
    private val firstDayOfWeek = settingsStore.firstDayOfWeek
        .stateIn(viewModelScope, SharingStarted.Eagerly, DayOfWeek.MONDAY)
    private val weekViewEnabled = settingsStore.weekViewEnabled
        .stateIn(viewModelScope, SharingStarted.Eagerly, SettingsStore.DEFAULT_WEEK_VIEW_ENABLED)
    private val fullWeekSwipeEnabled = settingsStore.fullWeekSwipeEnabled
        .stateIn(viewModelScope, SharingStarted.Eagerly, SettingsStore.DEFAULT_FULL_WEEK_SWIPE_ENABLED)
    private val timelinePolicySettings = combine(
        multiDayCount,
        weekViewEnabled,
        fullWeekSwipeEnabled,
        firstDayOfWeek,
    ) { dayCount, weekEnabled, fullWeekSwipe, weekStart ->
        TimelinePolicySettings(dayCount, weekEnabled, fullWeekSwipe, weekStart)
    }.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        TimelinePolicySettings(
            DEFAULT_MULTI_DAY_COUNT,
            SettingsStore.DEFAULT_WEEK_VIEW_ENABLED,
            SettingsStore.DEFAULT_FULL_WEEK_SWIPE_ENABLED,
            DayOfWeek.MONDAY,
        ),
    )
    private val visibleRange = combine(
        selectedDate,
        selectedView,
        timelinePolicySettings,
        agendaDataRange,
    ) { date, view, policy, agendaRange ->
        if (view == CalendarViewMode.Agenda) {
            agendaRange
        } else {
            val anchor = timelineVisibleAnchor(
                date,
                view,
                policy.weekViewEnabled,
                policy.fullWeekSwipeEnabled,
                policy.firstDayOfWeek,
            )
            visibleRangeFor(anchor, view, policy.multiDayCount, policy.weekViewEnabled)
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, visibleRangeFor(initialSelectedDate, initialSelectedView))
    private val dataRange = combine(
        selectedDate,
        selectedView,
        timelinePolicySettings,
        agendaDataRange,
    ) { date, view, policy, agendaRange ->
        when (view) {
            CalendarViewMode.Agenda -> agendaRange
            CalendarViewMode.ThreeDay -> timelineVisibleAnchor(
                date,
                view,
                policy.weekViewEnabled,
                policy.fullWeekSwipeEnabled,
                policy.firstDayOfWeek,
            ).multiDayDataRange(
                timelineDayCount(view, policy.weekViewEnabled, policy.multiDayCount),
            )
            else -> visibleRangeFor(date, view)
        }
    }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, visibleRangeFor(initialSelectedDate, initialSelectedView))
    private val loadedEvents = dataRange.flatMapLatest { range ->
        combine(
            repository.observeEvents(range.startMillis(zoneId), range.endMillis(zoneId)),
            collectionVisibility,
        ) { events, visibility ->
            LoadedCalendarItems(
                range = range,
                items = visibility.visibleEvents(events),
            )
        }
    }.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        LoadedCalendarItems(dataRange.value, emptyList()),
    )
    private val currentDay = MutableStateFlow(LocalDate.now(zoneId))
    private val currentZone = MutableStateFlow(zoneId)
    private val supportTask = combine(currentDay, currentZone, ::Pair).flatMapLatest { (day, zone) ->
        if (!ChristmasSupport.visible(day)) flowOf(null)
        else combine(settingsStore.christmasSupportDismissedYears, settingsStore.languageMode) { dismissedYears, language ->
            ChristmasSupport.task(day, dismissedYears, zone, language.localeTag?.let(::appLocaleOf) ?: defaultAppLocale())
        }
    }.distinctUntilChanged()

    private val loadedDatedTasks = dataRange.flatMapLatest { range ->
        combine(
            repository.observeDatedTasks(range.startMillis(zoneId), range.endMillis(zoneId)),
            collectionVisibility,
            supportTask,
        ) { tasks, visibility, support ->
            LoadedCalendarItems(
                range = range,
                items = visibility.visibleTasks(tasks).withChristmasSupport(support, range.startMillis(zoneId), range.endMillis(zoneId)),
            )
        }
    }.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        LoadedCalendarItems(dataRange.value, emptyList()),
    )
    private val events = loadedEvents.map { it.items }
    private val datedTasks = loadedDatedTasks.map { it.items }
    private val loadedDataRange = combine(loadedEvents, loadedDatedTasks) { eventWindow, taskWindow ->
        eventWindow.range.takeIf { it == taskWindow.range }
    }
    private val inboxTasks = combine(repository.observeInboxTasks(), collectionVisibility) { tasks, visibility ->
        visibility.visibleTasks(tasks)
    }
    /** The local day task lists are relative to; recurring tasks appear as their occurrence due on or after it. */
    private val currentDayStartMillis = currentDay.map { it.atStartOfDay(zoneId).toInstant().toEpochMilli() }
    private val scheduledOpenTasks = combine(
        repository.observeScheduledOpenTasks(currentDayStartMillis),
        repository.observeMissedTaskOccurrences(currentDayStartMillis),
        collectionVisibility,
        supportTask,
    ) { tasks, missed, visibility, support ->
        ScheduledOpenTasks(open = visibility.visibleTasks(tasks).withChristmasSupport(support), missed = visibility.visibleTasks(missed))
    }
    private val completedTasks = combine(repository.observeCompletedTasks(), collectionVisibility) { tasks, visibility ->
        visibility.visibleTasks(tasks)
    }

    val search = SearchStateHolder(repository, collectionVisibility, fixedZoneId)

    val settings = SettingsActions(
        scope = viewModelScope,
        settingsStore = settingsStore,
        widgetRefresher = widgetRefresher,
        reminderRescheduler = reminderRescheduler,
        message = message,
        currentState = { uiState.value },
        windowLayout = { windowLayout.value },
        publishedFirstDayOfWeek = firstDayOfWeek,
        selectDate = ::selectDate,
    )

    private val dataState = calendarDataState(
        repository = repository,
        items = combine(events, datedTasks, inboxTasks, scheduledOpenTasks, completedTasks) { events, dated, inbox, scheduled, completed ->
            CalendarItemData(
                events = events,
                datedTasks = dated,
                inboxTasks = inbox,
                scheduledOpenTasks = scheduled.open,
                completedTasks = completed,
                missedTaskOccurrences = scheduled.missed,
            )
        },
        loadedDataRange = loadedDataRange,
        requestedDataRange = dataRange,
        groupSettings = settingsStore.calendarGroupSettings,
    )
    private val navigationState = combine(
        selectedDate,
        selectedView,
        visibleRange,
        dateNavigationSerial,
        multiDayCount,
        ::NavigationUiState,
    )
    private val settingsState = combine(
        generalSettings(
            settingsStore = settingsStore,
            collectionVisibility = collectionVisibility,
            firstDayOfWeek = firstDayOfWeek,
            weekViewEnabled = weekViewEnabled,
            fullWeekSwipeEnabled = fullWeekSwipeEnabled,
            multiDayCounts = multiDayCounts,
        ),
        settingsStore.editorDefaults(),
        settingsStore.widgetSettings(),
        ::CalendarSettingsState,
    )

    private val initialUiState = CalendarUiState(
        selectedDate = initialSelectedDate,
        dateNavigationSerial = initialDateNavigationSerial,
        selectedView = initialSelectedView,
        visibleRange = visibleRangeFor(initialSelectedDate, initialSelectedView),
        loadedDataRange = dataRange.value,
        requestedDataRange = dataRange.value,
        searchOccurrenceRange = search.occurrenceRange,
        themeMode = initialThemeMode,
        colorMode = initialColorMode,
    )

    val uiState: StateFlow<CalendarUiState> = combine(
        dataState,
        navigationState,
        search.state,
        settingsState,
        transient.state,
    ) { data, navigation, searchUi, settingsUi, transientUi ->
        calendarUiState(
            initialDataLoaded = true,
            data = data,
            navigation = navigation,
            search = searchUi,
            settings = settingsUi,
            transient = transientUi,
        )
    }
        .combine(initialDataReady) { uiState, ready ->
            uiState.copy(initialDataLoaded = ready)
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, initialUiState)

    init {
        if (initialWidgetLaunchTarget != null && deliverInitialLaunchEvents) {
            sendWidgetLaunchEvents(
                date = initialWidgetLaunchTarget.date,
                createEvent = initialWidgetLaunchTarget.createEvent,
                createTaskScheduled = initialWidgetLaunchTarget.createTaskScheduled,
                openEventUid = initialWidgetLaunchTarget.openEventUid,
                openTaskUid = initialWidgetLaunchTarget.openTaskUid,
                openOccurrenceMillis = initialWidgetLaunchTarget.openOccurrenceMillis,
            )
            if (initialWidgetLaunchTarget.openTaskList) uiEventChannel.trySend(CalendarUiEvent.OpenTaskList)
        }
        if (initialSharedEvent != null && deliverInitialLaunchEvents) {
            openFromShare(initialSharedEvent)
        }
    }

    fun selectView(viewMode: CalendarViewMode) {
        // Once the user deliberately chooses a view in landscape, respect that choice. The
        // automatic Day -> multi-day handoff only applies when entering landscape.
        useLandscapeEntryView.value = false
        val state = uiState.value
        val entryDate = timelineEntryDate(
            date = state.selectedDate,
            viewMode = viewMode,
            weekViewEnabled = state.weekViewEnabled,
            firstDayOfWeek = state.firstDayOfWeek,
        )
        if (entryDate != state.selectedDate) {
            selectDate(entryDate)
        }
        if (viewMode == CalendarViewMode.Agenda) {
            agendaDataRange.update { AgendaWindowPolicy.recenterIfNeeded(it, entryDate) }
        }
        selectedViewOverride.value = viewMode
        viewModelScope.launch { settingsStore.setSelectedView(viewMode) }
    }

    fun openFromWidget(
        date: LocalDate,
        viewMode: CalendarViewMode?,
        createEvent: Boolean = false,
        createTaskScheduled: Boolean? = null,
        openEventUid: String? = null,
        openTaskUid: String? = null,
        openOccurrenceMillis: Long? = null,
        openTaskList: Boolean = false,
    ) {
        suppressAutomaticRecenterForExplicitLaunch()
        if (viewMode == null) {
            // Tasks have no calendar view of their own. Keep the user's view and day.
            sendWidgetLaunchEvents(date, createEvent, createTaskScheduled, openEventUid, openTaskUid, openOccurrenceMillis)
            if (openTaskList) uiEventChannel.trySend(CalendarUiEvent.OpenTaskList)
            return
        }
        selectedViewOverride.value = viewMode
        if (viewMode == CalendarViewMode.Agenda) {
            agendaDataRange.update { AgendaWindowPolicy.recenterIfNeeded(it, date) }
        }
        selectedDateOverride.value = date
        dateNavigationSerial.update { it + 1 }
        sendWidgetLaunchEvents(date, createEvent, createTaskScheduled, openEventUid, openTaskUid, openOccurrenceMillis)
        persistWidgetSelection(date, viewMode)
    }

    /**
     * Text shared to the app opens a prefilled new event. It waits until the calendar data is
     * loaded, the welcome screen is done and a calendar connection started from it has finished
     * (see [holdSharedEvent]); a newer share replaces one that still waits. The draft stays in
     * memory only, never in saved state.
     */
    fun openFromShare(draft: SharedEventDraft) {
        pendingSharedEventJob?.cancel()
        pendingSharedEventJob = viewModelScope.launch {
            combine(uiState, sharedEventHeld) { state, held ->
                state.initialDataLoaded && state.welcomeCompleted && !held
            }.first { it }
            uiEventChannel.send(CalendarUiEvent.CreateSharedEvent(draft))
        }
    }

    /** Held while calendars are being connected from the welcome screen, released when settings close. */
    fun holdSharedEvent(held: Boolean) {
        sharedEventHeld.value = held
    }

    fun openFromCalendarLaunch(target: CalendarLaunchTarget) {
        launchFromCalendarTarget(target, openDetail = true)
    }

    private fun launchFromCalendarTarget(target: CalendarLaunchTarget, openDetail: Boolean) {
        suppressAutomaticRecenterForExplicitLaunch()
        viewModelScope.launch {
            val resolution = calendarLaunchResolver.resolve(target) ?: return@launch
            selectedViewOverride.value = resolution.viewMode
            if (resolution.viewMode == CalendarViewMode.Agenda) {
                agendaDataRange.update { AgendaWindowPolicy.recenterIfNeeded(it, resolution.date) }
            }
            selectedDateOverride.value = resolution.date
            dateNavigationSerial.update { it + 1 }
            val openEvent = resolution.event?.let(CalendarUiEvent::OpenEvent)
                ?: resolution.task?.let(CalendarUiEvent::OpenTask)
            if (openDetail) openEvent?.let { uiEventChannel.send(it) }
            persistWidgetSelection(resolution.date, resolution.viewMode)
        }
    }

    /**
     * Create commands are delivered right away. Open commands wait until the item is part of the
     * loaded state; a newer open request of the same kind replaces a still pending one.
     */
    private fun sendWidgetLaunchEvents(
        date: LocalDate,
        createEvent: Boolean,
        createTaskScheduled: Boolean?,
        openEventUid: String?,
        openTaskUid: String?,
        openOccurrenceMillis: Long?,
    ) {
        if (openOccurrenceMillis != null) {
            openOccurrence(openEventUid, openTaskUid, openOccurrenceMillis)
            return
        }
        if (createEvent) {
            uiEventChannel.trySend(CalendarUiEvent.CreateEvent(date))
        }
        if (createTaskScheduled != null) {
            uiEventChannel.trySend(CalendarUiEvent.CreateTask(date, createTaskScheduled))
        }
        if (!openEventUid.isNullOrBlank()) {
            pendingOpenEventJob?.cancel()
            pendingOpenEventJob = viewModelScope.launch {
                val event = uiState
                    .mapNotNull { state -> state.events.firstOrNull { it.resourceHref == openEventUid || it.uid == openEventUid } }
                    .first()
                uiEventChannel.send(CalendarUiEvent.OpenEvent(event))
            }
        }
        if (!openTaskUid.isNullOrBlank()) {
            pendingOpenTaskJob?.cancel()
            pendingOpenTaskJob = viewModelScope.launch {
                // A stale widget tap after midnight or dismissal cannot resolve to a stored task. An app that
                // was in the background overnight first has to notice the new day, so give it a moment.
                val task = if (ChristmasSupport.yearOf(openTaskUid) != null) {
                    withTimeoutOrNull(SUPPORT_CARD_WAIT_MILLIS) {
                        uiState.mapNotNull { state ->
                            state.takeIf { it.initialDataLoaded }?.scheduledOpenTasks?.firstOrNull { it.isChristmasSupport }
                        }.first()
                    } ?: return@launch
                } else {
                    uiState.mapNotNull { state ->
                        state.allTasks.firstOrNull { it.resourceHref == openTaskUid || it.uid == openTaskUid }
                    }.first()
                }
                uiEventChannel.send(CalendarUiEvent.OpenTask(task))
            }
        }
    }

    /** Opens exactly the tapped occurrence; a row that outlived its occurrence opens nothing else. */
    private fun openOccurrence(eventHref: String?, taskHref: String?, occurrenceMillis: Long) {
        val occurrence = when {
            !taskHref.isNullOrBlank() -> CalendarOccurrenceId.Task(taskHref, occurrenceMillis)
            !eventHref.isNullOrBlank() -> CalendarOccurrenceId.Event(eventHref, occurrenceMillis)
            else -> return
        }
        pendingOpenEventJob?.cancel()
        pendingOpenTaskJob?.cancel()
        pendingOpenEventJob = viewModelScope.launch {
            val resolved = calendarLaunchResolver.resolve(
                CalendarLaunchTarget(action = CalendarLaunchAction.OpenOccurrence, occurrence = occurrence),
            ) ?: return@launch
            val open = resolved.event?.let(CalendarUiEvent::OpenEvent) ?: resolved.task?.let(CalendarUiEvent::OpenTask)
            open?.let { uiEventChannel.send(it) }
        }
    }

    private fun persistWidgetSelection(date: LocalDate, viewMode: CalendarViewMode) {
        selectedDatePersistJob?.cancel()
        selectedDatePersistJob = viewModelScope.launch {
            settingsStore.setSelectedView(viewMode)
            settingsStore.setSelectedDate(date)
        }
    }

    fun selectDate(date: LocalDate) {
        if (selectedView.value == CalendarViewMode.Agenda) {
            agendaDataRange.update { AgendaWindowPolicy.recenterIfNeeded(it, date) }
        }
        if (selectedDate.value == date) return
        selectedDateOverride.value = date
        selectedDatePersistJob?.cancel()
        selectedDatePersistJob = viewModelScope.launch {
            delay(700)
            settingsStore.setSelectedDate(date)
        }
    }

    fun recenterToToday(today: LocalDate = LocalDate.now(zoneId)) {
        if (selectedView.value == CalendarViewMode.Agenda) {
            agendaDataRange.update { AgendaWindowPolicy.recenterIfNeeded(it, today) }
        }
        selectedDateOverride.value = today
        dateNavigationSerial.update { it + 1 }
        uiEventChannel.trySend(CalendarUiEvent.ForegroundRecentered)
        selectedDatePersistJob?.cancel()
        selectedDatePersistJob = viewModelScope.launch {
            settingsStore.setSelectedDate(today)
        }
    }

    fun loadEarlierAgenda() {
        agendaDataRange.update(AgendaWindowPolicy::extendEarlier)
    }

    fun loadLaterAgenda() {
        agendaDataRange.update(AgendaWindowPolicy::extendLater)
    }

    private fun suppressAutomaticRecenterForExplicitLaunch() {
        explicitLaunchSuppressionUntilMillis = nowMillis() + EXPLICIT_LAUNCH_SUPPRESSION_MILLIS
    }

    /** Called when the local date or zone may have changed while the app is open, so task lists move on to the new day. */
    fun setCurrentDay(date: LocalDate) {
        currentZone.value = zoneId
        currentDay.value = date
    }

    /**
     * Reports the app window's size class. [applyOrientationEntryView] is true when the window is first
     * shown or its orientation flips; only then does entering landscape swap Day for the multi-day view.
     */
    fun setWindowLayout(layout: CalendarWindowLayout, applyOrientationEntryView: Boolean) {
        windowLayout.value = layout
        if (applyOrientationEntryView) {
            useLandscapeEntryView.value = layout.isLandscape
        }
    }

    /** The cards selected for a bulk action. Focus mode leaves them on screen until they are no longer selected. */
    fun setSelection(items: List<DetailSheet>) {
        selection.value = items
    }

    private suspend fun DetailSheet.stillExists(): Boolean = when (this) {
        is DetailSheet.Task -> repository.taskByResource(task.resourceHref) != null
        is DetailSheet.Event -> if (event.repeats) {
            calendarLaunchResolver.resolve(
                CalendarLaunchTarget(
                    action = CalendarLaunchAction.OpenOccurrence,
                    occurrence = CalendarOccurrenceId.Event(event.resourceHref, event.occurrenceStartMillis()),
                ),
            ) != null
        } else {
            repository.eventByResource(event.resourceHref) != null
        }
    }

    fun today() {
        selectDate(LocalDate.now())
    }

    /**
     * The visible events and dated tasks of [start] until [endExclusive], independent of the
     * selected view: for overviews that show more than it, such as the desktop's year view.
     */
    fun observeRange(start: LocalDate, endExclusive: LocalDate): Flow<Pair<List<EventEntity>, List<TaskEntity>>> {
        val startMillis = start.atStartOfDay(zoneId).toInstant().toEpochMilli()
        val endMillis = endExclusive.atStartOfDay(zoneId).toInstant().toEpochMilli()
        return combine(
            repository.observeEvents(startMillis, endMillis),
            repository.observeDatedTasks(startMillis, endMillis),
            collectionVisibility,
            supportTask,
        ) { events, tasks, visibility, support ->
            visibility.visibleEvents(events) to visibility.visibleTasks(tasks).withChristmasSupport(support, startMillis, endMillis)
        }
    }

    fun messageShown() {
        message.update { null }
    }

    private companion object {
        const val EXPLICIT_LAUNCH_SUPPRESSION_MILLIS = 15_000L
        const val SUPPORT_CARD_WAIT_MILLIS = 5_000L
    }

}

private const val GONE_ITEM_RECHECK_MILLIS = 1_000L

private fun LocalDate.multiDayDataRange(dayCount: Int): CalendarRange {
    val monthStart = withDayOfMonth(1)
    val forwardMonths = if (dayCount.coerceMultiDayCount() > DEFAULT_MULTI_DAY_COUNT) 4L else 3L
    return CalendarRange(
        startDate = monthStart.minusMonths(1),
        endExclusiveDate = monthStart.plusMonths(forwardMonths),
    )
}

suspend fun applyFirstDayOfWeekChange(
    dayOfWeek: DayOfWeek,
    activeWeekDate: () -> LocalDate?,
    persistFirstDayOfWeek: suspend (DayOfWeek) -> Unit,
    publishedFirstDayOfWeek: Flow<DayOfWeek>,
    selectDate: (LocalDate) -> Unit,
) {
    persistFirstDayOfWeek(dayOfWeek)
    publishedFirstDayOfWeek.first { it == dayOfWeek }
    activeWeekDate()?.let { selectDate(it.startOfWeek(dayOfWeek)) }
}

fun restorePersistedSelectedDate(
    storedDate: Flow<LocalDate>,
    storedView: Flow<CalendarViewMode>,
    weekViewEnabled: Flow<Boolean>,
    firstDayOfWeek: Flow<DayOfWeek>,
): Flow<LocalDate> = combine(
    storedDate,
    storedView,
    weekViewEnabled,
    firstDayOfWeek,
) { date, view, weekEnabled, weekStart ->
    timelineRestoreDate(date, view, weekEnabled, weekStart)
}.take(1)
