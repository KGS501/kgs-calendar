package com.kgs.calendar.widget

import com.kgs.calendar.time.*
import kotlinx.datetime.*
import android.content.Context
import android.appwidget.AppWidgetManager
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.kgs.calendar.R
import com.kgs.calendar.data.LOCAL_COLLECTION
import com.kgs.calendar.data.RepositoryHarness
import com.kgs.calendar.data.TEST_ZONE
import com.kgs.calendar.data.eventPayload
import com.kgs.calendar.data.settings.SettingsStore
import com.kgs.calendar.data.settings.WidgetWeekSettings
import com.kgs.calendar.data.settings.WidgetWeekSpan
import com.kgs.calendar.ui.ChristmasSupport
import com.kgs.calendar.ui.isChristmasSupport
import com.kgs.calendar.widget.data.WidgetReads
import com.kgs.calendar.widget.model.MonthCommand
import kotlinx.coroutines.flow.first
import com.kgs.calendar.data.settings.WidgetTaskDisplayMode
import com.kgs.calendar.data.taskPayload
import com.kgs.calendar.domain.model.CalendarOccurrenceId
import com.kgs.calendar.reminder.TaskMutationCoordinator
import com.kgs.calendar.reminder.TaskNotificationReconciler
import com.kgs.calendar.widget.model.WidgetListRowType
import com.kgs.calendar.widget.render.toRemoteViews
import com.kgs.calendar.widget.model.WidgetCollectionSnapshot
import com.kgs.calendar.widget.update.WidgetTaskToggle
import java.io.File
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.YearMonth
import java.util.TimeZone
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/**
 * Builds each widget kind with the production renderer and an in-memory repository.
 * Inflates the resulting RemoteViews to catch wiring mistakes.
 */
@RunWith(RobolectricTestRunner::class)
class WidgetKindRenderingTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var harness: RepositoryHarness
    private lateinit var dataStoreScope: CoroutineScope
    private lateinit var widgets: WidgetDependencies
    private val context: Context get() = harness.context
    private val today = LocalDate.now(TEST_ZONE)
    private val appWidgetId = 41
    private val defaultTimeZone = TimeZone.getDefault()

    @Before
    fun setUp() {
        // Widget code resolves the system zone; keep it in line with the harness zone.
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone(TEST_ZONE.id))
        harness = RepositoryHarness()
        dataStoreScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val settingsStore = newSettings("settings")
        widgets = WidgetDependencies(context, settingsStore, harness.components.queries)
        runBlocking {
            // Keep the baseline row counts independent of the actual day of the test run.
            settingsStore.dismissChristmasSupport(today.year)
            harness.repository.ensureLocalCalendar()
            harness.repository.createEvent(eventPayload("Standup", today, LocalTime.of(9, 0), LocalTime.of(9, 30)))
            harness.repository.createEvent(eventPayload("Offsite", today, start = null, end = null, allDay = true))
            harness.repository.createTask(taskPayload("Write report", dueDate = today))
            harness.repository.createTask(taskPayload("Buy milk"))
        }
    }

    private fun newSettings(name: String) = SettingsStore(
        PreferenceDataStoreFactory.create(scope = dataStoreScope) {
            File(tempFolder.root, "$name.preferences_pb")
        },
    )

    @After
    fun tearDown() {
        dataStoreScope.cancel()
        harness.close()
        TimeZone.setDefault(defaultTimeZone)
    }

    @Test
    fun agendaSectionsFollowTheCalendarWeekPreference() = runBlocking {
        val later = today.plusDays(10)
        harness.repository.createTask(taskPayload("Later", dueDate = later))
        widgets.settingsStore.setShowCalendarWeeks(true)
        val renderer = widgets.renderer()
        for (kind in listOf(KgsWidgetKind.Agenda, KgsWidgetKind.Multi)) {
            val rows = requireNotNull(renderer.collectionSnapshot(kind, appWidgetId)).rows
            val headings = rows.filter { it.type == WidgetListRowType.Section }
            assertEquals(listOf(today, later), headings.map { it.date })
            assertTrue(headings.all { it.title.contains(it.date.year.toString()) })
            assertEquals(2, headings.map { it.stableId }.distinct().size)
            assertEquals(2, rows.count { it.type != WidgetListRowType.Section && it.showAgendaDate })
        }
    }

    @Test
    fun agendaWidgetListsTodaysEventsAndTasks() = runBlocking {
        val renderer = widgets.renderer()
        val snapshot = requireNotNull(renderer.collectionSnapshot(KgsWidgetKind.Agenda, appWidgetId))

        assertEquals(
            listOf("Offsite", "Write report", "Standup"),
            snapshot.rows.filter { it.type != WidgetListRowType.Section }.map { it.title },
        )
        val views = renderer.render(KgsWidgetKind.Agenda, appWidgetId, Bundle(), collectionSnapshot = snapshot)
        assertEquals(R.layout.widget_calendar, views.layoutId)
        assertTrue(texts(views).contains("Agenda"))

        val items = collectionItems(snapshot)
        assertEquals(snapshot.rows.size, items.size)
        assertTrue(texts(items.last()).contains("Standup"))
        assertTrue(widgetImageFiles().isEmpty())
    }

    @Test
    fun agendaAndMultiCarryOpenOverdueTasksAndPreserveOccurrenceTargets() = runBlocking {
        val repository = harness.repository
        repository.createTask(taskPayload("Very old", dueDate = today.minusDays(400)))
        repository.createTask(taskPayload("Daily", dueDate = today.minusDays(2)).copy(recurrenceRule = "FREQ=DAILY"))
        widgets.settingsStore.setTasksWidgetIncludeOverdue(false)
        val renderer = widgets.renderer()
        suspend fun todayRows(kind: KgsWidgetKind) =
            requireNotNull(renderer.collectionSnapshot(kind, appWidgetId)).rows.filter { it.date == today }
        val agenda = todayRows(KgsWidgetKind.Agenda)
        val old = agenda.single { it.title == "Very old" }
        val daily = agenda.filter { it.title == "Daily" }
        assertEquals(3, daily.size)
        assertEquals(3, daily.map { it.stableId }.distinct().size)
        assertEquals(3, daily.mapNotNull { it.taskOccurrenceMillis }.distinct().size)
        assertEquals(agenda.map { it.stableId }, todayRows(KgsWidgetKind.Multi).map { it.stableId })
        repository.setTaskStatus(requireNotNull(old.taskResourceHref), "COMPLETED")
        val missed = daily.minBy { requireNotNull(it.taskOccurrenceMillis) }
        repository.setTaskOccurrenceStatus(
            requireNotNull(missed.taskResourceHref), requireNotNull(missed.taskOccurrenceMillis), "COMPLETED",
        )
        for (kind in listOf(KgsWidgetKind.Agenda, KgsWidgetKind.Multi)) {
            val after = todayRows(kind)
            assertFalse(after.any { it.title == "Very old" || it.stableId == missed.stableId })
            assertEquals(2, after.count { it.title == "Daily" })
        }
    }

    @Test
    fun tasksWidgetListsPlannedTasks() = runBlocking {
        val renderer = widgets.renderer()
        val snapshot = requireNotNull(renderer.collectionSnapshot(KgsWidgetKind.Tasks, appWidgetId))

        assertEquals(listOf("Write report"), snapshot.rows.map { it.title })
        assertEquals(WidgetListRowType.Task, snapshot.rows.single().type)
        val views = renderer.render(KgsWidgetKind.Tasks, appWidgetId, Bundle(), collectionSnapshot = snapshot)
        assertEquals(R.layout.widget_calendar_tasks, views.layoutId)
        assertTrue(texts(views).contains("Tasks"))

        val items = collectionItems(snapshot)
        assertTrue(texts(items.single()).contains("Write report"))
    }

    @Test
    fun theTasksWidgetHeaderFitsInEveryWidth() = runBlocking {
        val density = context.resources.displayMetrics.density
        for ((widthDp, labelled) in listOf(110 to false, 130 to false, 220 to true, 320 to true)) {
            val options = Bundle().apply {
                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, widthDp)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 200)
            }
            val root = widgets.renderer().render(KgsWidgetKind.Tasks, appWidgetId, options).apply(context, FrameLayout(context))
            val width = (widthDp * density).toInt()
            root.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec((200 * density).toInt(), View.MeasureSpec.EXACTLY),
            )
            root.layout(0, 0, root.measuredWidth, root.measuredHeight)
            val sort = root.findViewById<View>(R.id.widget_sort)
            val add = root.findViewById<View>(R.id.widget_badge)
            assertEquals("$widthDp dp", if (labelled) View.VISIBLE else View.GONE, root.findViewById<View>(R.id.widget_sort_label_flipper).visibility)
            assertEquals("Date", sort.contentDescription)
            assertTrue("$widthDp dp: sort starts at ${sort.left}", sort.left >= 0)
            assertTrue("$widthDp dp: the buttons overlap", sort.right <= add.left)
            assertTrue("$widthDp dp: + ends at ${add.right}", add.right <= width - (12 * density).toInt())
            assertEquals("$widthDp dp: + is squeezed", (34 * density).toInt(), add.width)
        }
    }

    @Test
    fun compactWeeksPersistIndependentlyAndOnlyRenderSelectedRows() = runBlocking {
        val store = widgets.settingsStore
        assertEquals(WidgetWeekSettings(), store.widgetWeeks.first())
        store.setFirstDayOfWeek(DayOfWeek.SUNDAY)
        store.setMonthWeekSpan(WidgetWeekSpan.Two)
        store.setMultiWeekSpan(WidgetWeekSpan.Four)
        assertEquals(WidgetWeekSettings(WidgetWeekSpan.Two, WidgetWeekSpan.Four), store.widgetWeeks.first())

        val renderer = widgets.renderer()
        val month = renderer.prepareMonthUpdate(appWidgetId, Bundle())
        val multi = renderer.prepareMultiUpdate(appWidgetId + 1, Bundle())
        assertEquals(14, month.page.cells.size)
        assertEquals(28, multi.page.cells.size)
        assertEquals(DayOfWeek.SUNDAY, month.page.openDate.dayOfWeek)
        assertTrue(month.page.showsToday(today))
        assertEquals(month.page.openDate, multi.page.openDate)
        assertEquals(3, month.page.cells.single { it.date == today }.totalItemCount)
        val monthView = renderer.renderMonthUpdate(month).views.apply(context, FrameLayout(context))
        val multiView = renderer.render(KgsWidgetKind.Multi, appWidgetId + 1, Bundle(), preparedMulti = multi)
            .apply(context, FrameLayout(context))
        for (title in listOf(
            monthView.findViewById<TextView>(R.id.widget_title),
            multiView.findViewById<TextView>(R.id.widget_multi_month_title),
        )) {
            assertEquals(View.VISIBLE, title.visibility)
            assertTrue(title.isHorizontalFadingEdgeEnabled)
            assertTrue(title.ellipsize == null)
            assertEquals(1, title.maxLines)
        }
        // Each grid has a weekday header in addition to the selected rows.
        assertEquals(3, monthView.findViewById<ViewGroup>(R.id.widget_month_page_a).childCount)
        assertEquals(5, multiView.findViewById<ViewGroup>(R.id.widget_month_section).childCount)

        widgets.state.month.apply(appWidgetId, MonthCommand.Next, span = WidgetWeekSpan.Two)
        val next = renderer.prepareMonthUpdate(appWidgetId, Bundle())
        assertEquals(month.page.cells.last().date.plusDays(1), next.page.openDate)
        assertFalse(next.page.showsToday(today))
        assertTrue(next.signature != month.signature)
        widgets.state.month.apply(appWidgetId, MonthCommand.Today)
        assertEquals(month.page, renderer.prepareMonthUpdate(appWidgetId, Bundle()).page)
        store.setMonthWeekSpan(WidgetWeekSpan.FullMonth)
        assertEquals(WidgetWeekSettings(multi = WidgetWeekSpan.Four), store.widgetWeeks.first())
        assertTrue(renderer.prepareMonthUpdate(appWidgetId, Bundle()).page.rowCount in 5..6)
    }

    @Test
    fun monthWidgetPlacesItemsOnToday() = runBlocking {
        val renderer = widgets.renderer()
        // The default 320-dp height uses dots in six-row months. This test checks labels,
        // so provide enough space for text independently of the current month and orientation.
        val options = Bundle().apply {
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 360)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 360)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 560)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 560)
        }
        val prepared = renderer.prepareMonthUpdate(appWidgetId, options)

        assertEquals(YearMonth.from(today), prepared.page.month)
        assertFalse(prepared.renderSpec.usesDotCells)
        assertTrue(prepared.page.rowCount in 4..6)
        assertEquals(3, prepared.itemCount)
        val todayCell = prepared.page.cells.single { it.date == today }
        assertEquals(setOf("Offsite", "Write report", "Standup"), todayCell.items.map { it.title }.toSet())
        assertNotNull(prepared.signature)
        assertNotNull(widgets.state.monthPages.get(YearMonth.from(today), prepared.settings, TEST_ZONE.id))

        val result = renderer.renderMonthUpdate(prepared)
        assertEquals(R.layout.widget_month_calendar, result.views.layoutId)
        val texts = texts(result.views)
        assertTrue(texts.contains(today.dayOfMonth.toString()))
        assertTrue(texts.contains("Offsite"))
    }

    @Test
    fun multiWidgetCombinesMonthAndAgenda() = runBlocking {
        val renderer = widgets.renderer()
        val prepared = renderer.prepareMultiUpdate(appWidgetId, Bundle())

        assertEquals(YearMonth.from(today), prepared.page.month)
        assertEquals(
            listOf("Offsite", "Write report", "Standup"),
            prepared.collectionSnapshot.rows.filter { it.type != WidgetListRowType.Section }.map { it.title },
        )
        val views = renderer.render(KgsWidgetKind.Multi, appWidgetId, Bundle(), preparedMulti = prepared)
        assertEquals(R.layout.widget_calendar_multi, views.layoutId)
        assertTrue(texts(views).contains(today.dayOfMonth.toString()))

        val items = collectionItems(prepared.collectionSnapshot)
        assertEquals(prepared.collectionSnapshot.rows.size, items.size)
    }

    @Test
    fun dayWidgetShowsTimedAndAllDayItems() = runBlocking {
        val renderer = widgets.renderer()
        val grid = renderer.prepareDayUpdate(appWidgetId, Bundle())

        val standupRow = grid.gridRows.single { row -> row.timedItems.any { it.item.title == "Standup" } }
        assertEquals(9, standupRow.hour)
        assertEquals(today, grid.timeline.day)
        assertEquals(listOf("Offsite", "Write report"), grid.timeline.allDayItems.map { it.title })

        val views = renderer.render(KgsWidgetKind.Day, appWidgetId, Bundle())
        assertEquals(R.layout.widget_day_calendar, views.layoutId)
        assertTrue(texts(views).contains("+"))
        assertTrue(widgetImageFiles().isEmpty())
        assertTrue(texts(views).contains("Offsite"))
        val row = standupRow.toRemoteViews(context, context.packageName, grid.palette, 300f)
        assertTrue(texts(row).contains("09:00"))
        assertTrue(texts(row).contains("Standup"))
    }

    @Test
    fun tasksWidgetListsTheCurrentOccurrenceOfARecurringTaskAndItsToggleCompletesOnlyThatOne() = runBlocking {
        val repository = harness.repository
        repository.createTask(taskPayload("Water plants", dueDate = today.minusDays(3)).copy(recurrenceRule = "FREQ=DAILY"))
        val renderer = widgets.renderer()
        val waterRows = requireNotNull(renderer.collectionSnapshot(KgsWidgetKind.Tasks, appWidgetId)).rows
            .filter { it.title == "Water plants" }
        // Like the app's planned list, each missed occurrence is listed beside the current one.
        assertEquals(listOf(3L, 2L, 1L, 0L).map { today.minusDays(it) }, waterRows.map { it.date }.sorted())
        assertEquals(waterRows.size, waterRows.map { it.stableId }.toSet().size)
        val row = waterRows.single { it.date == today }
        val resourceHref = requireNotNull(row.taskResourceHref)
        val occurrenceMillis = requireNotNull(row.taskOccurrenceMillis)

        val statusWrites = mutableListOf<CalendarOccurrenceId.Task?>()
        WidgetTaskToggle(
            taskByResource = repository::taskByResource,
            currentOccurrence = { null },
            coordinator = TaskMutationCoordinator(
                persistStatus = { href, status, occurrenceId ->
                    statusWrites += occurrenceId
                    if (occurrenceId == null) {
                        repository.setTaskStatus(href, status)
                    } else {
                        repository.setTaskOccurrenceStatus(href, occurrenceId.recurrenceIdMillis, status)
                    }
                },
                pushPendingChanges = {},
                notificationReconciler = object : TaskNotificationReconciler {
                    override suspend fun cancelOccurrence(occurrenceId: CalendarOccurrenceId.Task) = Unit
                    override suspend fun cancelResource(resourceHref: String) = Unit
                },
                rescheduleReminders = {},
                updateWidgets = {},
            ),
        ).toggle(resourceHref, occurrenceMillis)

        assertEquals(listOf(CalendarOccurrenceId.Task(resourceHref, occurrenceMillis)), statusWrites)
        assertFalse(requireNotNull(harness.task(resourceHref)).isCompleted)
        val after = requireNotNull(renderer.collectionSnapshot(KgsWidgetKind.Tasks, appWidgetId)).rows
            .filter { it.title == "Water plants" }
        // The series moves to its next occurrence; the missed ones stay listed until completed.
        assertEquals(listOf(-3L, -2L, -1L, 1L).map { today.plusDays(it) }, after.map { it.date }.sorted())
        val next = after.single { it.date == today.plusDays(1) }
        assertFalse(next.completed)
    }

    @Test
    fun tasksWidgetForTodayListsEveryMissedOccurrenceUntilItIsCompleted() = runBlocking {
        val repository = harness.repository
        repository.createTask(taskPayload("Water plants", dueDate = today.minusDays(3)).copy(recurrenceRule = "FREQ=DAILY"))
        repository.createTask(taskPayload("Pay bill", dueDate = today.minusDays(1)))
        widgets.settingsStore.setTasksWidgetDisplayMode(WidgetTaskDisplayMode.Today)
        val renderer = widgets.renderer()

        val rows = requireNotNull(renderer.collectionSnapshot(KgsWidgetKind.Tasks, appWidgetId)).rows
        val waterRows = rows.filter { it.title == "Water plants" }
        assertEquals(listOf(3L, 2L, 1L, 0L).map { today.minusDays(it) }, waterRows.map { it.date })
        assertEquals(rows.size, rows.map { it.stableId }.toSet().size)
        assertEquals(today.minusDays(1), rows.single { it.title == "Pay bill" }.date)

        val missed = waterRows[1]
        repository.setTaskOccurrenceStatus(
            requireNotNull(missed.taskResourceHref),
            requireNotNull(missed.taskOccurrenceMillis),
            "COMPLETED",
        )
        val afterCompletion = requireNotNull(renderer.collectionSnapshot(KgsWidgetKind.Tasks, appWidgetId)).rows
        assertEquals(
            listOf(3L, 1L, 0L).map { today.minusDays(it) },
            afterCompletion.filter { it.title == "Water plants" }.map { it.date },
        )

        widgets.settingsStore.setTasksWidgetIncludeOverdue(false)
        val withoutOverdue = requireNotNull(renderer.collectionSnapshot(KgsWidgetKind.Tasks, appWidgetId)).rows
        assertEquals(listOf(today), withoutOverdue.filter { it.title == "Water plants" }.map { it.date })
        assertTrue(withoutOverdue.none { it.title == "Pay bill" })
    }

    @Test
    fun tasksWidgetShowsClosedSubtasksOnlyWhenCompletedTasksAreShown() = runBlocking {
        val repository = harness.repository
        repository.createTask(taskPayload("Trip", dueDate = today))
        repository.createTask(taskPayload("Party", dueDate = today))
        val tasks = harness.tasksIn(LOCAL_COLLECTION)
        val trip = tasks.single { it.title == "Trip" }
        val party = tasks.single { it.title == "Party" }
        repository.createTask(taskPayload("Pack", parentUid = trip.uid))
        repository.createTask(taskPayload("Book hotel", parentUid = trip.uid, isCompleted = true))
        repository.createTask(taskPayload("Invite", parentUid = party.uid, isCompleted = true))

        // As in the app, closed subtasks are listed (muted) while completed tasks are shown.
        widgets.settingsStore.setShowCompletedTasksInCalendar(true)
        val shown = requireNotNull(widgets.renderer().collectionSnapshot(KgsWidgetKind.Tasks, appWidgetId)).rows
        assertEquals(
            setOf("Party", "Invite", "Trip", "Pack", "Book hotel", "Write report"),
            shown.map { it.title }.toSet(),
        )
        assertTrue(shown.single { it.title == "Book hotel" }.completed)
        assertEquals(2, shown.single { it.title == "Trip" }.childCount)
        assertEquals(1, shown.single { it.title == "Party" }.childCount)

        widgets.settingsStore.setShowCompletedTasksInCalendar(false)
        val rows = requireNotNull(widgets.renderer().collectionSnapshot(KgsWidgetKind.Tasks, appWidgetId)).rows

        assertEquals(listOf("Party", "Trip", "Pack", "Write report"), rows.map { it.title })
        assertEquals(1, rows.single { it.title == "Trip" }.childCount)
        assertEquals(0, rows.single { it.title == "Party" }.childCount)
    }

    private fun widgetImageFiles(): List<File> =
        File(context.filesDir, "widget_images/day_$appWidgetId").listFiles().orEmpty().filter { it.extension == "png" }

    private fun collectionItems(snapshot: WidgetCollectionSnapshot) = snapshot.rows.map {
        it.toRemoteViews(context, context.packageName, snapshot.palette, snapshot.kind, appWidgetId)
    }

    @Test
    fun widgetReadsRespectTheLocalChristmasWindowAndDismissal() = runBlocking {
        val day = LocalDate(2026, 12, 24)
        val from = harness.startOfDay(day)
        val to = harness.startOfDay(day.plusDays(1))
        val settings = newSettings("seasonal")
        fun reads(offset: Long) = WidgetReads(widgets.queries, settings, TEST_ZONE, day.plusDays(offset))
        assertTrue(reads(-1).range(from, to).second.none { it.isChristmasSupport })
        assertEquals(1, reads(0).range(from, to).second.count { it.isChristmasSupport })
        settings.setLanguageMode(com.kgs.calendar.data.settings.AppLanguageMode.German)
        assertEquals("Open-Source-Projekte unterstützen", reads(0).taskListSnapshot(from).single { it.isChristmasSupport }.title)
        assertEquals(1, reads(1).taskListSnapshot(to).count { it.isChristmasSupport })
        assertEquals(1, reads(1).range(to, to + 1).second.count { it.isChristmasSupport })
        assertTrue(reads(1).range(from, to).second.none { it.isChristmasSupport })
        assertEquals(1, reads(2).range(from, harness.startOfDay(day.plusDays(3))).second.count { it.isChristmasSupport })
        assertTrue(reads(3).taskListSnapshot(from).none { it.isChristmasSupport })
        settings.dismissChristmasSupport(2026)
        assertTrue(reads(0).taskListSnapshot(from).none { it.isChristmasSupport })
        assertTrue(reads(0).range(from, to).second.none { it.isChristmasSupport })
        val nextYear = WidgetReads(widgets.queries, settings, TEST_ZONE, LocalDate(2027, 12, 26))
        val card = nextYear.taskListSnapshot(from).single { it.isChristmasSupport }
        assertEquals(ChristmasSupport.resource(2027), card.resourceHref)
        assertEquals(harness.startOfDay(LocalDate(2027, 12, 26)), card.dueAtMillis)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun priorityCardsKeepRealTextAndCheckboxAcrossWidthsAndFontScales() = runBlocking {
        val snapshot = requireNotNull(widgets.renderer().collectionSnapshot(KgsWidgetKind.Tasks, appWidgetId))
        for (priority in listOf(1, 2, null)) {
            val row = snapshot.rows.single().copy(priority = priority, priorityMotionEnabled = true)
            val views = collectionItems(snapshot.copy(rows = listOf(row))).single()
            for (scale in listOf(1f, 1.5f)) {
                val configuration = android.content.res.Configuration(context.resources.configuration).apply { fontScale = scale }
                val host = context.createConfigurationContext(configuration)
                val view = views.apply(host, FrameLayout(host))
                for (width in listOf(210, 360, 540)) {
                    val pixels = (width * host.resources.displayMetrics.density).toInt()
                    view.measure(View.MeasureSpec.makeMeasureSpec(pixels, View.MeasureSpec.EXACTLY), 0)
                    view.layout(0, 0, pixels, view.measuredHeight)
                    val title = view.findViewById<TextView>(R.id.widget_native_title)
                    assertEquals("Write report", title.text.toString())
                    assertTrue(title.width > 0)
                    assertEquals(1f, title.textScaleX, 0f)
                    if (scale == 1f && width == 360) {
                        val density = host.resources.displayMetrics.density
                        val meta = view.findViewById<TextView>(R.id.widget_native_meta)
                        val padding = view.paddingTop + view.paddingBottom
                        // Keep the compact card budget separate from the space for the animated halo.
                        val body = view.height - padding
                        assertTrue(
                            "Body ${body}px at density $density, title ${title.height}px, meta ${meta.height}px",
                            body / density in 42f..47f,
                        )
                        val gap = padding + host.resources.getDimensionPixelSize(R.dimen.widget_row_overlap)
                        assertTrue("Card gap $gap", gap / density in 5f..8f)
                    }
                    assertTrue(view.findViewById<View>(R.id.widget_task_status) is android.widget.CheckBox)
                }
            }
        }
    }

    private fun texts(views: RemoteViews): List<String> {
        val texts = mutableListOf<String>()
        fun collect(view: View) {
            if (view.visibility != View.VISIBLE) return
            if (view is TextView && view.text.isNotEmpty()) texts += view.text.toString()
            if (view is ViewGroup) (0 until view.childCount).forEach { collect(view.getChildAt(it)) }
        }
        collect(views.apply(context, FrameLayout(context)))
        return texts
    }
}
