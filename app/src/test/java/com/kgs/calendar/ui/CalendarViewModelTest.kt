package com.kgs.calendar.ui

import com.kgs.calendar.time.*
import kotlinx.datetime.*
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.viewModelScope
import app.cash.turbine.test
import com.kgs.calendar.data.LOCAL_COLLECTION
import com.kgs.calendar.data.RepositoryHarness
import com.kgs.calendar.data.TEST_ZONE
import com.kgs.calendar.data.eventPayload
import com.kgs.calendar.data.local.entity.TaskEntity
import com.kgs.calendar.data.recurrence.occurrenceAt
import com.kgs.calendar.data.settings.SettingsStore
import com.kgs.calendar.data.settings.WidgetTaskSortMode
import com.kgs.calendar.data.taskPayload
import com.kgs.calendar.domain.event.selectionKey
import com.kgs.calendar.domain.model.CalendarOccurrenceId
import com.kgs.calendar.domain.model.CalendarRange
import com.kgs.calendar.domain.model.CalendarViewMode
import com.kgs.calendar.domain.model.CalendarWindowLayout
import com.kgs.calendar.domain.model.visibleRangeFor
import com.kgs.calendar.domain.source.CalendarSourceGroupKind
import com.kgs.calendar.domain.source.CollectionVisibility
import com.kgs.calendar.navigation.CalendarLaunchAction
import com.kgs.calendar.navigation.CalendarLaunchResolver
import com.kgs.calendar.navigation.CalendarLaunchTarget
import com.kgs.calendar.navigation.SharedEventDraft
import com.kgs.calendar.reminder.TaskMutationCoordinator
import com.kgs.calendar.reminder.TaskNotificationReconciler
import com.kgs.calendar.sync.SourceCalendarMutationCoordinator
import com.kgs.calendar.ui.model.orderedOverdueTasks
import com.kgs.calendar.ui.timeline.TimelineOrientationViewportMemory
import com.kgs.calendar.widget.KgsWidgetKind
import java.io.File
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class CalendarViewModelTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val mainDispatcher = StandardTestDispatcher()
    private lateinit var harness: RepositoryHarness
    private lateinit var dataStoreScope: CoroutineScope
    private lateinit var settingsStore: SettingsStore
    private val widgetRefresher = RecordingWidgetRefresher()
    private val lifecycleSignals = FakeAppLifecycleSignals()
    private val reminderReschedules = MutableStateFlow(0)
    private val viewModels = mutableListOf<CalendarViewModel>()
    private val today = LocalDate.now(TEST_ZONE)

    @Before
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)
        harness = RepositoryHarness()
        dataStoreScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        settingsStore = SettingsStore(
            PreferenceDataStoreFactory.create(scope = dataStoreScope) {
                File(tempFolder.root, "settings.preferences_pb")
            },
        )
    }

    @After
    fun tearDown() {
        viewModels.forEach { it.viewModelScope.cancel() }
        dataStoreScope.cancel()
        harness.close()
        Dispatchers.resetMain()
    }

    @Test
    fun widgetLaunchTargetDefinesInitialState() = runTest {
        val date = LocalDate.of(2026, 3, 18)

        val viewModel = viewModel(
            widgetTarget = CalendarWidgetLaunchTarget(date = date, viewMode = CalendarViewMode.Month),
        )

        val initial = viewModel.uiState.value
        assertEquals(date, initial.selectedDate)
        assertEquals(CalendarViewMode.Month, initial.selectedView)
        assertEquals(1, initial.dateNavigationSerial)
        assertEquals(visibleRangeFor(date, CalendarViewMode.Month), initial.visibleRange)
        assertEquals(false, initial.initialDataLoaded)

        val loaded = viewModel.awaitState { it.initialDataLoaded }
        assertEquals(date, loaded.selectedDate)
        assertEquals(CalendarViewMode.Month, loaded.selectedView)
    }

    @Test
    fun initialWidgetCreateEventIsDeliveredExactlyOnce() = runTest {
        val date = LocalDate.of(2026, 3, 18)
        val viewModel = viewModel(
            widgetTarget = CalendarWidgetLaunchTarget(date = date, viewMode = CalendarViewMode.Day, createEvent = true),
        )

        viewModel.uiEvents.test {
            assertEquals(CalendarUiEvent.CreateEvent(date), awaitItem())
            expectNoEvents()
        }
        advanceUntilIdle()
        // A second collector, e.g. after the activity was recreated, must not see it again.
        viewModel.uiEvents.test { expectNoEvents() }
    }

    @Test
    fun restoredActivityReappliesLaunchSelectionWithoutEvents() = runTest {
        val date = LocalDate.of(2026, 3, 18)
        val viewModel = viewModel(
            widgetTarget = CalendarWidgetLaunchTarget(date = date, viewMode = CalendarViewMode.Day, createEvent = true),
            deliverInitialLaunchEvents = false,
        )

        assertEquals(date, viewModel.uiState.value.selectedDate)
        advanceUntilIdle()
        viewModel.uiEvents.test { expectNoEvents() }
    }

    @Test
    fun initialShareOpensThePrefilledEditorExactlyOnce() = runTest {
        settingsStore.setWelcomeCompleted(true)
        val draft = SharedEventDraft("Team lunch", "Hi all,\nlunch at noon")
        val viewModel = viewModel(sharedEvent = draft)

        viewModel.uiEvents.test {
            assertEquals(CalendarUiEvent.CreateSharedEvent(draft), awaitItem())
            expectNoEvents()
        }
        // It only waits for the loaded data, which the editor defaults come from.
        assertTrue(viewModel.uiState.value.initialDataLoaded)
        advanceUntilIdle()
        // A second collector, e.g. after the activity was recreated, must not see it again.
        viewModel.uiEvents.test { expectNoEvents() }
    }

    @Test
    fun restoredActivityDoesNotReplayTheShare() = runTest {
        settingsStore.setWelcomeCompleted(true)
        val viewModel = viewModel(
            sharedEvent = SharedEventDraft("Team lunch", "Hi all"),
            deliverInitialLaunchEvents = false,
        )

        viewModel.awaitState { it.initialDataLoaded && it.welcomeCompleted }
        advanceUntilIdle()
        viewModel.uiEvents.test { expectNoEvents() }
    }

    @Test
    fun warmShareReplacesAnOlderShareThatStillWaits() = runTest {
        settingsStore.setWelcomeCompleted(true)
        val viewModel = viewModel()
        val newer = SharedEventDraft("Newer", "second")
        viewModel.awaitState { it.initialDataLoaded && it.welcomeCompleted }

        viewModel.uiEvents.test {
            viewModel.openFromShare(SharedEventDraft("Older", "first"))
            viewModel.openFromShare(newer)
            assertEquals(CalendarUiEvent.CreateSharedEvent(newer), awaitItem())
            expectNoEvents()
        }
    }

    @Test
    fun shareWaitsForTheWelcomeScreenAndTheCalendarConnection() = runTest {
        val draft = SharedEventDraft("Team lunch", "Hi all")
        val viewModel = viewModel(sharedEvent = draft)

        viewModel.uiEvents.test {
            viewModel.awaitState { it.initialDataLoaded && !it.welcomeCompleted }
            advanceUntilIdle()
            expectNoEvents()

            // "Connect existing calendars": the share waits until settings close again.
            viewModel.holdSharedEvent(true)
            settingsStore.setWelcomeCompleted(true)
            viewModel.awaitState { it.welcomeCompleted }
            advanceUntilIdle()
            expectNoEvents()

            viewModel.holdSharedEvent(false)
            assertEquals(CalendarUiEvent.CreateSharedEvent(draft), awaitItem())
            expectNoEvents()
        }
    }

    @Test
    fun widgetCreateTaskAndOpenEventAreDeliveredOnce() = runTest {
        harness.repository.ensureLocalCalendar()
        harness.repository.createEvent(eventPayload("Dentist", today))
        val event = harness.eventsIn(LOCAL_COLLECTION).single()
        val viewModel = viewModel()

        viewModel.uiEvents.test {
            viewModel.openFromWidget(date = today, viewMode = null, createTaskScheduled = false)
            assertEquals(CalendarUiEvent.CreateTask(today, scheduledForDay = false), awaitItem())

            viewModel.openFromWidget(date = today, viewMode = CalendarViewMode.Day, openEventUid = event.uid)
            val opened = awaitItem()
            assertTrue(opened is CalendarUiEvent.OpenEvent)
            assertEquals(event.resourceHref, (opened as CalendarUiEvent.OpenEvent).event.resourceHref)
            expectNoEvents()
        }
        advanceUntilIdle()
        viewModel.uiEvents.test { expectNoEvents() }
        // A task launch keeps the current view and day. Only the event launch navigates.
        assertEquals(1, viewModel.uiState.value.dateNavigationSerial)
        assertTrue(viewModel.uiState.value.selectedView != CalendarViewMode.Tasks)
    }

    @Test
    fun notificationLaunchNavigatesAndOpensTheOccurrence() = runTest {
        val day = LocalDate.of(2026, 5, 4)
        harness.repository.ensureLocalCalendar()
        harness.repository.createEvent(eventPayload("Standup", day))
        val event = harness.eventsIn(LOCAL_COLLECTION).single()
        val viewModel = viewModel()

        viewModel.uiEvents.test {
            viewModel.openFromCalendarLaunch(
                CalendarLaunchTarget(
                    action = CalendarLaunchAction.OpenOccurrence,
                    occurrence = CalendarOccurrenceId.Event(event.resourceHref, harness.millis(day, LocalTime.of(10, 0))),
                ),
            )
            val opened = awaitItem()
            assertEquals(event.resourceHref, (opened as CalendarUiEvent.OpenEvent).event.resourceHref)
            expectNoEvents()
        }
        // The view reaches uiState one emission after the date, so wait for both.
        viewModel.awaitState { it.selectedDate == day && it.selectedView == CalendarViewMode.Day }
    }

    @Test
    fun foregroundAfterLongBackgroundRecentersOnToday() = runTest {
        val viewModel = viewModel()
        viewModel.selectView(CalendarViewMode.Day)
        viewModel.selectDate(today.minusDays(20))
        viewModel.awaitState { it.selectedDate == today.minusDays(20) }
        val now = nowMillis()
        settingsStore.setLastBackgroundedAtMillis(now - 10 * 60_000L)

        viewModel.uiEvents.test {
            lifecycleSignals.foregrounded.emit(now)
            assertEquals(CalendarUiEvent.ForegroundRecentered, awaitItem())
        }
        viewModel.awaitState { it.selectedDate == today }
    }

    @Test
    fun selectDateAndViewUpdateVisibleRange() = runTest {
        val viewModel = viewModel()
        val date = LocalDate.of(2026, 7, 15)

        viewModel.selectView(CalendarViewMode.Day)
        // selectDate anchors the date to the current view, so let the view settle first.
        viewModel.awaitState { it.selectedView == CalendarViewMode.Day }
        viewModel.selectDate(date)
        // Range and view are separate inputs, so wait for the state in which both have settled.
        val dayRange = CalendarRange(LocalDate.of(2026, 6, 14), LocalDate.of(2026, 8, 15))
        viewModel.awaitState {
            it.selectedView == CalendarViewMode.Day && it.selectedDate == date && it.visibleRange == dayRange
        }

        viewModel.selectView(CalendarViewMode.Month)
        val monthRange = CalendarRange(LocalDate.of(2026, 5, 1), LocalDate.of(2026, 10, 1))
        val monthState = viewModel.awaitState {
            it.selectedView == CalendarViewMode.Month && it.visibleRange == monthRange
        }
        assertEquals(date, monthState.selectedDate)
    }

    @Test
    fun windowSizeClassPicksItsOwnMultiDayCount() = runTest {
        val viewModel = viewModel()
        viewModel.awaitState { it.initialDataLoaded && it.multiDayCount == 3 }

        val tabletLandscape = CalendarWindowLayout(isLandscape = true, widthDp = 1280, heightDp = 800)
        viewModel.setWindowLayout(tabletLandscape, applyOrientationEntryView = true)
        viewModel.awaitState { it.multiDayCount == 5 }

        // The +/- controls on the unfolded screen change only the large-screen value ...
        viewModel.settings.setMultiDayCount(6)
        viewModel.awaitState { it.multiDayCount == 6 && it.largeLandscapeMultiDayCount == 6 }

        // ... so the folded phone screen keeps its own count.
        viewModel.setWindowLayout(CalendarWindowLayout.PhoneLandscape, applyOrientationEntryView = false)
        val folded = viewModel.awaitState { it.multiDayCount == 3 }
        assertEquals(3, folded.landscapeMultiDayCount)
        assertEquals(6, folded.largeLandscapeMultiDayCount)

        viewModel.setWindowLayout(
            CalendarWindowLayout(isLandscape = false, widthDp = 673, heightDp = 841),
            applyOrientationEntryView = true,
        )
        viewModel.awaitState { it.multiDayCount == 4 }
    }

    @Test
    fun enteringLandscapeSwapsDayForMultipleDaysOnlyWhenTheOrientationChanges() = runTest {
        val viewModel = viewModel()
        viewModel.selectView(CalendarViewMode.Day)
        viewModel.awaitState { it.selectedView == CalendarViewMode.Day }

        val tabletLandscape = CalendarWindowLayout(isLandscape = true, widthDp = 1280, heightDp = 800)
        viewModel.setWindowLayout(tabletLandscape, applyOrientationEntryView = true)
        viewModel.awaitState { it.selectedView == CalendarViewMode.ThreeDay }

        // Choosing Day in landscape sticks while the window is only resized (split screen, freeform).
        viewModel.selectView(CalendarViewMode.Day)
        viewModel.awaitState { it.selectedView == CalendarViewMode.Day }
        viewModel.setWindowLayout(tabletLandscape.copy(widthDp = 1000), applyOrientationEntryView = false)
        viewModel.settings.setShowCalendarWeeks(true)
        val resized = viewModel.awaitState { it.showCalendarWeeks }
        assertEquals(CalendarViewMode.Day, resized.selectedView)
    }

    @Test
    fun settingsChangesReachUiStateAndRefreshWidgets() = runTest {
        val viewModel = viewModel()
        viewModel.awaitState { it.initialDataLoaded }

        viewModel.settings.setShowCalendarWeeks(true)
        viewModel.settings.setTasksWidgetSortMode(WidgetTaskSortMode.Priority)

        val state = viewModel.awaitState {
            it.showCalendarWeeks && it.widgetSettings.tasksWidgetSortMode == WidgetTaskSortMode.Priority
        }
        assertTrue(state.showCalendarWeeks)
        assertEquals(
            listOf(KgsWidgetKind.Tasks to false),
            widgetRefresher.awaitUpdates { it.isNotEmpty() },
        )
    }

    @Test
    fun searchResultsExcludeHiddenCollections() = runTest {
        harness.repository.ensureLocalCalendar()
        harness.repository.createEvent(eventPayload("Dentist", today))
        val viewModel = viewModel()

        viewModel.search.setSearchQuery("Dentist")
        val found = viewModel.awaitState { it.searchResults.isNotEmpty() }
        assertEquals(listOf("Dentist"), found.searchResults.map { it.title })

        viewModel.settings.setCollectionVisibleInViews(LOCAL_COLLECTION, visible = false)
        val hidden = viewModel.awaitState { LOCAL_COLLECTION in it.hiddenCollectionHrefs && it.searchResults.isEmpty() }
        assertEquals("Dentist", hidden.searchQuery)
    }

    @Test
    fun searchResultsStayWhileTheSameSearchRunsAgain() = runTest {
        harness.repository.ensureLocalCalendar()
        harness.repository.createEvent(eventPayload("Team standup", today))
        val visibility = MutableStateFlow(CollectionVisibility())
        val search = SearchStateHolder(harness.repository, visibility, TEST_ZONE)
        search.setSearchQuery("Team")

        search.state.test(timeout = 30.seconds) {
            while (awaitItem().results.isEmpty()) Unit
            // The test's clock doesn't wait for the 120 ms a quick search has, so now and then one of these counts as slow.
            repeat(300) { round ->
                visibility.value = CollectionVisibility(tasksHiddenIn = setOf("calendar $round"))
                assertEquals(listOf("Team standup"), awaitItem().results.map { it.title })
            }

            // Another search still empties the page before its own results arrive.
            search.setSearchQuery("Dentist")
            var next = awaitItem()
            while (next.query != "Dentist") next = awaitItem()
            assertEquals(emptyList<String>(), next.results.map { it.title })
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun hidingOnlyTheTasksOfACalendarKeepsItsEventsAndReplansReminders() = runTest {
        settingsStore.dismissChristmasSupport(today.year)
        harness.repository.ensureLocalCalendar()
        harness.repository.createEvent(eventPayload("Team standup", today))
        harness.repository.createTask(taskPayload("Team report", dueDate = today))
        val viewModel = viewModel()
        viewModel.search.setSearchQuery("Team")
        viewModel.awaitState { state ->
            state.events.any { it.title == "Team standup" } &&
                state.datedTasks.any { it.title == "Team report" } &&
                state.searchResults.isNotEmpty() &&
                state.searchTaskResults.isNotEmpty()
        }
        val reschedulesBefore = reminderReschedules.value

        viewModel.settings.setCollectionTasksVisible(LOCAL_COLLECTION, visible = false)

        val hidden = viewModel.awaitState { state ->
            LOCAL_COLLECTION in state.collectionVisibility.tasksHiddenIn &&
                state.datedTasks.isEmpty() &&
                state.scheduledOpenTasks.isEmpty() &&
                state.searchTaskResults.isEmpty()
        }
        assertEquals(listOf("Team standup"), hidden.events.map { it.title })
        assertEquals(listOf("Team standup"), hidden.searchResults.map { it.title })
        assertTrue(hidden.hiddenCollectionHrefs.isEmpty())
        awaitReminderReschedules { it > reschedulesBefore }
    }

    @Test
    fun hidingACalendarReplansReminders() = runTest {
        harness.repository.ensureLocalCalendar()
        val viewModel = viewModel()
        val reschedulesBefore = reminderReschedules.value

        viewModel.settings.setCollectionVisibleInViews(LOCAL_COLLECTION, visible = false)

        viewModel.awaitState { LOCAL_COLLECTION in it.hiddenCollectionHrefs }
        awaitReminderReschedules { it > reschedulesBefore }
    }

    @Test
    fun completingARecurringTaskInTheTaskListCompletesOnlyTheListedOccurrence() = runTest {
        harness.repository.ensureLocalCalendar()
        harness.repository.createTask(taskPayload("Water plants", dueDate = today.minusDays(3)).copy(recurrenceRule = "FREQ=DAILY"))
        val viewModel = viewModel()
        val listed = viewModel.awaitState { state -> state.scheduledOpenTasks.any { it.title == "Water plants" } }
            .scheduledOpenTasks.single { it.title == "Water plants" }
        assertEquals(today, listed.dueDate())

        viewModel.edits.setTaskStatus(listed, "COMPLETED")

        val next = viewModel.awaitState { state ->
            state.scheduledOpenTasks.singleOrNull { it.title == "Water plants" }?.dueDate() == today.plusDays(1)
        }.scheduledOpenTasks.single { it.title == "Water plants" }
        assertFalse(next.isCompleted)
        val master = harness.repository.taskByResource(listed.resourceHref)!!
        assertFalse(master.isCompleted)
        assertTrue(master.occurrenceAt(listed.startAtMillis ?: listed.dueAtMillis!!).isCompleted)
    }

    @Test
    fun tickingAMissedOccurrenceInTheOverdueListCompletesOnlyThatOccurrence() = runTest {
        settingsStore.dismissChristmasSupport(today.year)
        harness.repository.ensureLocalCalendar()
        harness.repository.createTask(taskPayload("Water plants", dueDate = today.minusDays(3)).copy(recurrenceRule = "FREQ=DAILY"))
        harness.repository.createTask(taskPayload("Single", dueDate = today.minusDays(1)))
        val viewModel = viewModel()
        val initial = viewModel.awaitState { state ->
            state.missedTaskOccurrences.size == 3 && state.scheduledOpenTasks.size == 2
        }
        val overdue = orderedOverdueTasks(initial.scheduledOpenTasks + initial.missedTaskOccurrences, today, TEST_ZONE)
        assertEquals(
            listOf("Water plants", "Water plants", "Single", "Water plants"),
            overdue.map { it.title },
        )
        assertEquals(
            listOf(today.minusDays(3), today.minusDays(2), today.minusDays(1), today.minusDays(1)),
            overdue.map { it.dueDate() },
        )
        assertEquals(today, initial.scheduledOpenTasks.single { it.title == "Water plants" }.dueDate())

        val ticked = initial.missedTaskOccurrences.single { it.dueDate() == today.minusDays(2) }
        viewModel.edits.setTaskStatus(ticked, "COMPLETED")

        val after = viewModel.awaitState { state ->
            state.missedTaskOccurrences.map { it.dueDate() } == listOf(today.minusDays(3), today.minusDays(1))
        }
        assertEquals(today, after.scheduledOpenTasks.single { it.title == "Water plants" }.dueDate())
        assertEquals(today.minusDays(1), after.scheduledOpenTasks.single { it.title == "Single" }.dueDate())
        val master = harness.repository.taskByResource(ticked.resourceHref)!!
        assertFalse(master.isCompleted)
        assertTrue(master.occurrenceAt(ticked.dueAtMillis!!).isCompleted)
    }

    @Test
    fun editorAcknowledgesOneLocalWriteWhileTheUploadIsStillBlocked() = runTest {
        harness.repository.ensureLocalCalendar()
        val payload = taskPayload("First title", dueDate = today)
        harness.repository.createTask(payload)
        val href = harness.tasksIn(LOCAL_COLLECTION).single().resourceHref
        val uploading = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val vm = viewModel(pushTask = {
            uploading.complete(Unit)
            release.await()
            error("Upload unavailable")
        })
        val outcome = EditorSaveOutcome(LOCAL_COLLECTION, HiddenSaveKind.Task, finishCreation = false)
        val edits = vm.edits
        var submissions = 0
        fun save() = edits.trackEditorSave(outcome) {
            submissions++
            edits.updateTask(href, payload.copy(title = "Saved once"))
        }
        try {
            save()
            save()
            withContext(Dispatchers.Default) { withTimeout(30_000) { uploading.await() } }
            assertEquals(EditorSaveState.Saved(outcome), edits.editorSave.value)
            assertEquals("Saved once", harness.repository.taskByResource(href)!!.title)
            save()
            assertEquals(1, submissions)
            edits.editorSaveHandled()
        } finally {
            release.complete(Unit)
        }
        advanceUntilIdle()
        assertEquals(EditorSaveState.Idle, edits.editorSave.value)
    }

    @Test
    fun christmasSupportFollowsTheDayAndReturnsNextYearAfterADismissal() = runTest {
        val vm = viewModel(widgetTarget = CalendarWidgetLaunchTarget(LocalDate(2026, 12, 24), CalendarViewMode.Agenda))
        fun CalendarUiState.cards() = allTasks.filter { it.isChristmasSupport }
        for (year in 2026..2028) {
            vm.setCurrentDay(LocalDate(year, 12, 23))
            vm.awaitState { it.initialDataLoaded && it.cards().isEmpty() }
            for (day in 24..26) {
                val today = LocalDate(year, 12, day)
                vm.setCurrentDay(today)
                val state = vm.awaitState { state -> state.cards().any { it.dueDate() == today } }
                assertEquals(1, state.scheduledOpenTasks.count { it.isChristmasSupport })
                assertTrue(orderedOverdueTasks(state.scheduledOpenTasks, today, TEST_ZONE).isEmpty())
            }
            vm.setCurrentDay(LocalDate(year, 12, 27))
            vm.awaitState { it.cards().isEmpty() }
            vm.setCurrentDay(LocalDate(year, 12, 25))
            vm.edits.deleteTask(vm.awaitState { it.cards().isNotEmpty() }.cards().first().resourceHref)
            vm.awaitState { it.cards().isEmpty() }
            vm.setCurrentDay(LocalDate(year, 12, 26))
            assertEquals((2026..year).toSet(), settingsStore.christmasSupportDismissedYears.first())
            advanceUntilIdle()
            assertTrue(vm.uiState.value.cards().isEmpty())
        }
    }

    @Test
    fun aWidgetTapOpensTheChristmasCardOnceTheAppNoticedTheNewDay() = runTest {
        val vm = viewModel()
        vm.setCurrentDay(LocalDate(2027, 12, 23))
        vm.awaitState { it.initialDataLoaded }
        vm.openFromWidget(LocalDate(2027, 12, 24), viewMode = null, openTaskUid = ChristmasSupport.resource(2027))
        vm.setCurrentDay(LocalDate(2027, 12, 24))
        val opened = vm.uiEvents.first() as CalendarUiEvent.OpenTask
        assertEquals(ChristmasSupport.resource(2027), opened.task.resourceHref)
    }

    @Test
    fun christmasSupportOnlyAppearsDuringTheLocalWindowAndNeverCreatesAResource() = runTest {
        val date = LocalDate(2026, 12, 24)
        val vm = viewModel(widgetTarget = CalendarWidgetLaunchTarget(date, CalendarViewMode.Day))
        vm.setCurrentDay(date.minusDays(1))
        assertTrue(vm.awaitState { it.initialDataLoaded }.allTasks.none { it.isChristmasSupport })
        vm.setCurrentDay(date)
        val active = vm.awaitState { state -> state.datedTasks.any { it.isChristmasSupport } }
        val card = active.allTasks.single { it.isChristmasSupport }
        assertEquals(date, card.dueDate())
        assertEquals(SponsorProjectUrl, card.url)
        settingsStore.setLanguageMode(com.kgs.calendar.data.settings.AppLanguageMode.German)
        vm.awaitState { state -> state.datedTasks.any { it.isChristmasSupport && it.notes == "😶‍🌫️Vielleicht diese App?" } }
        assertTrue(harness.repository.taskByResource(card.resourceHref) == null)
        vm.setCurrentDay(date.plusDays(3))
        vm.awaitState { state -> state.allTasks.none { it.isChristmasSupport } }
        vm.setCurrentDay(date.plusDays(1))
        vm.awaitState { state -> state.scheduledOpenTasks.any { it.isChristmasSupport } }
        assertTrue(orderedOverdueTasks(listOf(card), date.plusDays(1), TEST_ZONE).isEmpty())
        vm.edits.setTaskStatus(card, "CANCELLED")
        vm.awaitState { state -> state.allTasks.none { it.isChristmasSupport } }
        assertEquals(setOf(2026), settingsStore.christmasSupportDismissedYears.first())
        assertTrue(harness.pendingMutations().isEmpty())
        assertTrue(harness.database.trashDao().all().isEmpty())
        assertTrue(harness.database.taskDao().all().isEmpty())
        val restarted = viewModel()
        restarted.setCurrentDay(date)
        assertTrue(restarted.awaitState { it.initialDataLoaded }.allTasks.none { it.isChristmasSupport })
    }

    @Test
    fun christmasDeleteAndCompletionOnlyDismissTheCard() = runTest {
        val vm = viewModel()
        vm.setCurrentDay(LocalDate(2026, 12, 24))
        val card = vm.awaitState { state -> state.allTasks.any { it.isChristmasSupport } }
            .allTasks.single { it.isChristmasSupport }
        vm.edits.deleteTask(card.resourceHref)
        vm.awaitState { state -> state.allTasks.none { it.isChristmasSupport } }
        vm.edits.setTaskCompleted(card.resourceHref, true)
        advanceUntilIdle()
        assertEquals(setOf(2026), settingsStore.christmasSupportDismissedYears.first())
        assertTrue(harness.database.trashDao().all().isEmpty())
        assertTrue(harness.pendingMutations().isEmpty())
    }

    @Test
    fun focusModeKeepsTheSelectedCardsUntilTheyAreDeselected() = runTest {
        // The seasonal support card has no calendar and may be there on the day the test runs.
        fun List<TaskEntity>.titles() = filterNot { it.isChristmasSupport }.map { it.title }
        harness.repository.ensureLocalCalendar()
        harness.repository.createEvent(eventPayload("Standup", today).copy(recurrenceRule = "FREQ=DAILY"))
        harness.repository.createEvent(eventPayload("Dentist", today))
        harness.repository.createEvent(eventPayload("Lunch", today))
        harness.repository.createTask(taskPayload("Report", dueDate = today))
        harness.repository.createTask(taskPayload("Milk"))
        val vm = viewModel(widgetTarget = CalendarWidgetLaunchTarget(today, CalendarViewMode.Agenda))
        val all = vm.awaitState { state ->
            state.events.count { it.title == "Standup" } > 2 && state.datedTasks.any { it.title == "Report" } && state.inboxTasks.isNotEmpty()
        }
        val standup = all.events.filter { it.title == "Standup" }[1]
        val dentist = DetailSheet.Event(all.events.single { it.title == "Dentist" })
        val report = DetailSheet.Task(all.datedTasks.single { it.title == "Report" })
        vm.setSelection(listOf(DetailSheet.Event(standup), dentist, report))
        settingsStore.configureFocus(setOf("another-calendar"), activate = true)

        val focused = vm.awaitState { it.collectionVisibility.focus != null && it.inboxTasks.isEmpty() && it.events.size == 2 }
        assertEquals(setOf(standup.startsAtMillis), focused.events.filter { it.title == "Standup" }.map { it.startsAtMillis }.toSet())
        assertEquals(listOf("Report"), focused.datedTasks.titles())
        assertEquals(listOf("Report"), focused.scheduledOpenTasks.titles())
        val range = vm.observeRange(today, today.plusDays(7)).first()
        assertEquals(setOf("Standup", "Dentist"), range.first.map { it.title }.toSet())
        assertEquals(2, range.first.size)

        // A change to the stored item, as after a sync, neither hides nor drops it.
        val edited = harness.repository.eventByResource(dentist.event.resourceHref)!!.copy(location = "Berlin")
        harness.database.eventDao().upsert(edited)
        vm.awaitState { state -> state.events.any { it.title == "Dentist" && it.location == "Berlin" } }

        // Another reason to hide it wins over the selection.
        settingsStore.setCollectionHiddenInViews(LOCAL_COLLECTION, hidden = true)
        vm.awaitState { it.events.isEmpty() && it.datedTasks.titles().isEmpty() }
        settingsStore.setCollectionHiddenInViews(LOCAL_COLLECTION, hidden = false)
        vm.awaitState { it.events.size == 2 }

        vm.setSelection(listOf(DetailSheet.Event(standup), report))
        vm.awaitState { state -> state.events.map { it.title } == listOf("Standup") }
        vm.setSelection(emptyList())
        vm.awaitState { it.events.isEmpty() && it.datedTasks.titles().isEmpty() && it.collectionVisibility.focus != null }

        settingsStore.toggleFocus()
        vm.awaitState { state -> state.events.any { it.title == "Lunch" } && state.collectionVisibility.focus == null }
    }

    @Test
    fun aSelectionDropsWhatWasDeletedElsewhereAndKeepsAMovedDate() = runTest {
        harness.repository.ensureLocalCalendar()
        harness.repository.createEvent(eventPayload("Standup", today).copy(recurrenceRule = "FREQ=DAILY"))
        harness.repository.createEvent(eventPayload("Dentist", today))
        harness.repository.createTask(taskPayload("Report", dueDate = today))
        val vm = viewModel(widgetTarget = CalendarWidgetLaunchTarget(today, CalendarViewMode.Agenda))
        val state = vm.awaitState { state -> state.events.count { it.title == "Standup" } > 3 && state.datedTasks.any { it.title == "Report" } }
        val dates = state.events.filter { it.title == "Standup" }
        val dentist = state.events.single { it.title == "Dentist" }
        val report = state.datedTasks.single { it.title == "Report" }
        val standup = dates[0].resourceHref
        vm.setSelection(
            listOf(DetailSheet.Event(dates[1]), DetailSheet.Event(dates[2]), DetailSheet.Event(dentist), DetailSheet.Task(report)),
        )
        harness.repository.moveTimedEvent(standup, dates[2].startsAtMillis, today.plusDays(2), LocalTime.of(18, 0), LocalTime.of(19, 0))
        val moved = vm.awaitState { state -> state.events.any { it.startsAtMillis == dates[2].startsAtMillis + 8 * HOUR } }
            .events.single { it.startsAtMillis == dates[2].startsAtMillis + 8 * HOUR }
        assertEquals(dates[2].selectionKey, moved.selectionKey)
        vm.goneFromSelection.test {
            harness.repository.deleteEventOccurrence(standup, dates[1].startsAtMillis)
            assertEquals(setOf(dates[1].selectionKey), awaitItem())
            harness.repository.deleteEvent(dentist.resourceHref)
            harness.repository.deleteTask(report.resourceHref)
            var gone = emptySet<String>()
            while (gone.size < 3) gone = awaitItem()
            assertEquals(setOf(dates[1].selectionKey, dentist.selectionKey, report.selectionKey), gone)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun taskListFollowsTheCurrentDay() = runTest {
        settingsStore.dismissChristmasSupport(today.year)
        harness.repository.ensureLocalCalendar()
        harness.repository.createTask(taskPayload("Water plants", dueDate = today.minusDays(3)).copy(recurrenceRule = "FREQ=DAILY"))
        val viewModel = viewModel()
        viewModel.awaitState { state -> state.scheduledOpenTasks.singleOrNull()?.dueDate() == today }

        viewModel.setCurrentDay(today.plusDays(1))

        viewModel.awaitState { state -> state.scheduledOpenTasks.singleOrNull()?.dueDate() == today.plusDays(1) }
    }

    private fun TaskEntity.dueDate(): LocalDate = Instant.ofEpochMilli(dueAtMillis!!).atZone(TEST_ZONE).toLocalDate()

    private suspend fun awaitReminderReschedules(predicate: (Int) -> Boolean) =
        withContext(Dispatchers.Default) {
            withTimeout(30_000) { reminderReschedules.first(predicate) }
        }

    @Test
    fun feedsOfOneWebsiteShareASidebarGroupThatCalendarsCanLeave() = runTest {
        val viewModel = viewModel()
        viewModel.awaitState { it.initialDataLoaded }
        listOf("/school/term.ics", "/school/exams.ics").forEach { path ->
            harness.server.setFeed(path, "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nX-WR-CALNAME:${path.substringAfterLast('/')}\r\nEND:VCALENDAR\r\n")
            harness.repository.addReadOnlyCalendar(harness.server.url(path))
        }

        // Each feed's calendar exists as a placeholder before its download names it.
        val grouped = viewModel.awaitState { state ->
            state.calendarGroups.any { group -> group.collections.map { it.displayName }.sorted() == listOf("exams.ics", "term.ics") }
        }
        val feedGroup = grouped.calendarGroups.single { it.collections.size == 2 }
        assertEquals(CalendarSourceGroupKind.ReadOnlyUrl, feedGroup.kind)
        assertEquals(listOf("exams.ics", "term.ics"), feedGroup.collections.map { it.displayName }.sorted())

        val exams = feedGroup.collections.single { it.displayName == "exams.ics" }
        viewModel.sources.moveCollectionToNewGroup(exams.href, "Exams")
        val moved = viewModel.awaitState { state -> state.calendarGroups.any { it.kind == CalendarSourceGroupKind.Custom && it.collections.isNotEmpty() } }
        val custom = moved.calendarGroups.single { it.kind == CalendarSourceGroupKind.Custom }
        assertEquals("Exams", custom.name)
        assertEquals(listOf(exams.href), custom.collections.map { it.href })

        viewModel.sources.moveCollectionToGroup(exams.href, null)
        val back = viewModel.awaitState { state -> state.calendarGroups.single { it.key == feedGroup.key }.collections.size == 2 }
        // The group stays, empty, until the user deletes it.
        assertEquals(emptyList<String>(), back.calendarGroups.single { it.kind == CalendarSourceGroupKind.Custom }.collections.map { it.href })

        viewModel.sources.deleteGroup(custom.key)
        viewModel.awaitState { state -> state.calendarGroups.none { it.kind == CalendarSourceGroupKind.Custom } }
        assertTrue(settingsStore.calendarGroupSettings.first().names.isEmpty())
    }

    @Test
    fun aSourceAndItsSidebarGroupShareOneName() = runTest {
        // Older versions kept a sidebar name apart from the source's name.
        settingsStore.setCalendarGroupName("local", "Named in the sidebar")
        harness.repository.ensureLocalCalendar()
        val viewModel = viewModel()

        // Room publishes the rename before DataStore removes the old sidebar override.
        // Wait for both updates on the view model's existing subscription.
        val adopted = viewModel.awaitState { state ->
            state.accounts.singleOrNull { it.id == "local" }?.displayName == "Named in the sidebar" &&
                state.calendarGroupSettings.names.isEmpty()
        }
        assertEquals("Named in the sidebar", adopted.calendarGroups.single { it.key == "local" }.name)
        assertTrue(settingsStore.calendarGroupSettings.first().names.isEmpty())

        // Renaming the group from the sidebar renames the source shown in the settings.
        viewModel.sources.renameGroup("local", "Home")
        val renamed = viewModel.awaitState { state -> state.accounts.single { it.id == "local" }.displayName == "Home" }
        assertEquals("Home", renamed.calendarGroups.single { it.key == "local" }.name)
    }

    private fun viewModel(
        widgetTarget: CalendarWidgetLaunchTarget? = null,
        sharedEvent: SharedEventDraft? = null,
        deliverInitialLaunchEvents: Boolean = true,
        pushTask: suspend (Long) -> Unit = harness.repository::pushPendingChangesCreatedSince,
    ): CalendarViewModel {
        val repository = harness.repository
        return CalendarViewModel(
            repository = repository,
            settingsStore = settingsStore,
            sourceCalendarMutationCoordinator = SourceCalendarMutationCoordinator(
                includeDisabledProviderCalendars = { false },
                fullRefresh = {},
                reconcileLocalState = {},
            ),
            taskMutationCoordinator = TaskMutationCoordinator(
                persistStatus = { resourceHref, status, occurrenceId ->
                    if (occurrenceId == null) {
                        repository.setTaskStatus(resourceHref, status)
                    } else {
                        repository.setTaskOccurrenceStatus(resourceHref, occurrenceId.recurrenceIdMillis, status)
                    }
                },
                pushPendingChanges = pushTask,
                notificationReconciler = NoOpNotificationReconciler,
                rescheduleReminders = {},
                updateWidgets = {},
            ),
            calendarLaunchResolver = CalendarLaunchResolver(
                eventByResource = repository::eventByResource,
                taskByResource = repository::taskByResource,
                expandEvents = repository::expandEventReminderOccurrences,
                expandTasks = repository::expandTaskReminderOccurrences,
                zoneId = TEST_ZONE,
            ),
            timelineViewportMemory = TimelineOrientationViewportMemory(),
            widgetRefresher = widgetRefresher,
            reminderRescheduler = ReminderRescheduler { reminderReschedules.update { it + 1 } },
            appLifecycleSignals = lifecycleSignals,
            uiStrings = UiStrings { "string-$it" },
            fixedZoneId = TEST_ZONE,
            initialWidgetLaunchTarget = widgetTarget,
            initialSharedEvent = sharedEvent,
            deliverInitialLaunchEvents = deliverInitialLaunchEvents,
        ).also(viewModels::add)
    }
}

/** Waits in wall-clock time: Room and DataStore deliver on their own threads. */
private const val HOUR = 3_600_000L

private suspend fun CalendarViewModel.awaitState(predicate: (CalendarUiState) -> Boolean): CalendarUiState =
    withContext(Dispatchers.Default) {
        withTimeout(30_000) { uiState.first(predicate) }
    }

private class RecordingWidgetRefresher : WidgetRefresher {
    private val updates = MutableStateFlow<List<Pair<KgsWidgetKind?, Boolean>>>(emptyList())

    override fun updateAll() {
        updates.update { it + (null to false) }
    }

    override fun update(kind: KgsWidgetKind, forceFullDayUpdate: Boolean) {
        updates.update { it + (kind to forceFullDayUpdate) }
    }

    suspend fun awaitUpdates(predicate: (List<Pair<KgsWidgetKind?, Boolean>>) -> Boolean) =
        withContext(Dispatchers.Default) {
            withTimeout(30_000) { updates.first(predicate) }
        }
}

private class FakeAppLifecycleSignals : AppLifecycleSignals {
    val foregrounded = MutableSharedFlow<Long>()
    override val processForegroundedAt: Flow<Long> = foregrounded

    override fun registerAndroidCalendarObserverIfPermitted() = Unit
}

private object NoOpNotificationReconciler : TaskNotificationReconciler {
    override suspend fun cancelOccurrence(occurrenceId: CalendarOccurrenceId.Task) = Unit

    override suspend fun cancelResource(resourceHref: String) = Unit
}
