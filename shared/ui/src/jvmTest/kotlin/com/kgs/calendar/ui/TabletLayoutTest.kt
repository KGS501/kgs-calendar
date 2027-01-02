@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.kgs.calendar.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewModelScope
import com.kgs.calendar.data.settings.AppColorMode
import com.kgs.calendar.data.settings.AppLanguageMode
import com.kgs.calendar.data.settings.SettingsStore
import com.kgs.calendar.data.settings.TabletPanes
import com.kgs.calendar.desktop.DesktopAppGraph
import com.kgs.calendar.desktop.seedDemoData
import com.kgs.calendar.domain.model.CalendarViewMode
import com.kgs.calendar.domain.model.startOfWeek
import com.kgs.calendar.time.appLocaleOf
import com.kgs.calendar.time.defaultAppLocale
import com.kgs.calendar.time.plusDays
import com.kgs.calendar.ui.desktop.CalendarChrome
import com.kgs.calendar.ui.desktop.DesktopYearViewTag
import com.kgs.calendar.ui.desktop.LocalCalendarChrome
import com.kgs.calendar.ui.desktop.LocalPaneLayout
import com.kgs.calendar.ui.desktop.PaneLayoutPreferences
import com.kgs.calendar.ui.platform.DefaultDesktopShortcuts
import com.kgs.calendar.ui.platform.DesktopShortcuts
import com.kgs.calendar.ui.platform.LocalDesktopShortcuts
import com.kgs.calendar.ui.platform.ShortcutBindings
import com.kgs.calendar.ui.platform.desktopShortcutLabel
import com.kgs.calendar.ui.platform.isDesktopModifierKey
import com.kgs.calendar.ui.res.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import java.nio.file.Files
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Month
import java.time.format.DateTimeFormatter
import javax.swing.SwingUtilities
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** "Sun" or "Do", or a day of the month. */
private val DayHeaderText = Regex("\\p{Lu}\\p{Ll}{1,2}|\\d{1,2}")

/** The whole app with demo data on a tablet's touch screen, one dp per pixel, driven by taps and swipes. */
class TabletLayoutTest {
    @Test
    fun sidewaysTheColumnsPinAndUnpin() = tablet(1280, 800) {
        shot("landscape-start")
        // The sidebar is open from the start; its pin puts it away.
        tap(Res.string.tablet_unpin_sidebar)
        frames(6); shot("landscape-sidebar-leaving")
        settle()
        assertEquals(false, panes(landscape = true).sidebarPinned)
        shot("landscape-sidebar-away")
        // Its button slides it in over the calendar, and the pin makes it a column again.
        tap(Res.string.menu)
        frames(5); shot("landscape-sidebar-entering")
        settle(); shot("landscape-sidebar-drawer")
        tap(Res.string.tablet_pin_sidebar)
        frames(1)
        val pin = where(Res.string.tablet_unpin_sidebar)
        frames(8); shot("landscape-sidebar-docking")
        assertEquals(pin, where(Res.string.tablet_unpin_sidebar), "the sidebar moved while it became a column")
        settle(); shot("landscape-sidebar-pinned")
        assertEquals(true, panes(landscape = true).sidebarPinned)
        // The tasks do the same from the other side.
        tap(Res.string.tasks)
        settle(); shot("landscape-tasks-drawer")
        tap(Res.string.desktop_pin_tasks)
        frames(8); shot("landscape-tasks-docking")
        settle(); shot("landscape-both-pinned")
        panes(landscape = true).let { assertTrue(it.sidebarPinned && it.tasksPinned, "$it") }
        // The grip makes the tasks wider, and the width is kept.
        swipe(from = Offset(936f, 400f), to = Offset(896f, 400f))
        assertEquals(376f, panes(landscape = true).tasksWidthDp, 12f)
        settle(); shot("landscape-tasks-wider")
        assertEquals(null, savedPanes(landscape = false))
    }

    @Test
    fun uprightOneColumnTakesTheOthersPlace() = tablet(800, 1280) {
        shot("portrait-start")
        tap(Res.string.menu)
        settle(); shot("portrait-sidebar-drawer")
        // A tap beside the drawer closes it, a swipe to its edge as well; neither pins it.
        tap(700f, 700f)
        settle(); shot("portrait-sidebar-closed")
        assertEquals(null, savedPanes(landscape = false))
        tap(Res.string.menu)
        settle()
        tap(Res.string.tablet_pin_sidebar)
        settle(); shot("portrait-sidebar-pinned")
        assertEquals(true, panes(landscape = false).sidebarPinned)
        tap(Res.string.tasks)
        settle(); shot("portrait-tasks-over-sidebar")
        tap(Res.string.desktop_pin_tasks)
        frames(8); shot("portrait-tasks-docking")
        settle(); shot("portrait-tasks-pinned")
        // The narrow toolbar's buttons don't cover each other.
        val buttons = listOf(Res.string.menu, Res.string.today, Res.string.search).map(::where).sortedBy { it.left }
        buttons.zipWithNext { a, b -> assertTrue(a.right <= b.left, "$a covers $b") }
        panes(landscape = false).let { assertTrue(it.tasksPinned && !it.sidebarPinned, "$it") }
    }

    @Test
    fun aSwipePutsTheDrawerAway() = tablet(800, 1280) {
        tap(Res.string.tasks)
        settle()
        swipe(from = Offset(560f, 900f), to = Offset(600f, 900f))
        settle(); shot("portrait-short-swipe")
        swipe(from = Offset(560f, 900f), to = Offset(720f, 900f))
        settle(); shot("portrait-long-swipe")
    }

    @Test
    fun theViewsFillTheTablet() = tablet(1280, 800) {
        for (view in CalendarViewMode.entries) {
            select(view)
            settle(); shot("landscape-view-$view")
        }
        dark()
        select(CalendarViewMode.Month)
        settle(); shot("landscape-month-dark")
    }

    @Test
    fun overdueTasksHaveNoDaysBesideThem() = tablet(800, 1280) {
        tap(Res.string.tasks)
        settle(); shot("portrait-overdue-tasks")
        // The list sorted by date has the month and the day beside its cards.
        val month = DateTimeFormatter.ofPattern("MMM", defaultAppLocale())
        val months = Month.entries.map { LocalDate.of(2026, it, 1).format(month).replace(".", "") }
        assertTrue(texts().any { it in months }, "the planned tasks lost their days: ${texts()}")
        val overdue = texts(OverdueTaskSectionTag)
        assertTrue(overdue.size > 3, "no overdue tasks: $overdue")
        assertTrue(overdue.none { it in months }, "$overdue")
    }

    @Test
    fun anEventOpensInAFloatingWindow() = tablet(1280, 800) {
        // The agenda shows some of these on every day of the week.
        select(CalendarViewMode.Agenda)
        settle()
        tapText("Birthday: Lisa", "Team stand-up", "Laundry day", "Grandma visiting", "Design review", "Lunch with Max")
        settle(); shot("event-window")
        val opened = assertNotNull(window(), "no window opened")
        assertTrue(opened.width in 300f..520f && opened.left > 0f && opened.right < 1280f && opened.top > 0f, "$opened")
        // Its handle moves it with the finger, and it stays where it is put.
        val handle = Offset(opened.center.x, opened.top + 10f)
        val target = if (opened.center.x > 640f) -160f else 160f
        swipe(from = handle, to = handle + Offset(target, 0f))
        settle(); shot("event-window-moved")
        assertEquals(opened.left + target, assertNotNull(window()).left, 3f)
        // A tap beside it closes it.
        tap(if (target < 0) 1262f else 18f, 780f)
        settle(); shot("event-window-closed")
        assertEquals(null, window())
    }

    @Test
    fun theDayViewOpensTheDayTheWeekWasOpenedFrom() = tablet(800, 1280) {
        ui { viewModel.settings.setWeekViewEnabled(true); viewModel.settings.setFullWeekSwipeEnabled(true) }
        fun show(view: CalendarViewMode, date: kotlinx.datetime.LocalDate? = null) {
            // By way of the month: this scene can't scroll the timeline to a date.
            if (date != null) {
                select(CalendarViewMode.Month)
                settle()
                ui { viewModel.selectDate(date) }
                settle()
            }
            select(view)
            repeat(3) { settle() }
        }
        fun opened() = viewModel.uiState.value.selectedDate
        val today = LocalDate.now().let { kotlinx.datetime.LocalDate(it.year, it.monthValue, it.dayOfMonth) }
        val first = today.startOfWeek(viewModel.uiState.value.firstDayOfWeek)
        val other = first.plusDays(if (today == first.plusDays(2)) 3 else 2)
        show(CalendarViewMode.Day, other)
        show(CalendarViewMode.ThreeDay)
        assertEquals(first, opened())
        show(CalendarViewMode.Day)
        assertEquals(other, opened(), "not the day from before")
        // A date that is tapped opens, also the first.
        show(CalendarViewMode.ThreeDay)
        tap(96f, 80f)
        repeat(3) { settle() }
        assertEquals(CalendarViewMode.Day, viewModel.uiState.value.selectedView)
        assertEquals(first, opened(), "not the tapped day")
        // So does one that was chosen while the week is shown, as in the small calendar.
        val chosen = first.plusDays(5)
        show(CalendarViewMode.ThreeDay)
        ui { viewModel.selectDate(chosen) }
        settle()
        show(CalendarViewMode.Day)
        assertEquals(chosen, opened(), "not the chosen day")
        // Another week has neither that day nor today.
        show(CalendarViewMode.ThreeDay, first.plusDays(7))
        show(CalendarViewMode.Day)
        assertEquals(first.plusDays(7), opened(), "not the first day")
        show(CalendarViewMode.ThreeDay, first)
        show(CalendarViewMode.Day)
        assertEquals(today, opened(), "not today")
    }

    @Test
    fun aTurnedWindowGoesBesideItsCardAgain() = tablet(1280, 800) {
        val task = "Prepare slides"
        select(CalendarViewMode.ThreeDay)
        settle()
        for ((width, height, edited) in listOf(
            Triple(800, 1280, false), Triple(1280, 800, false), Triple(800, 1280, true), Triple(1280, 800, true),
        )) {
            tapText(task)
            settle()
            if (edited) { tap(Res.string.edit); repeat(2) { settle() } }
            shot("before-turning-to-$width-$edited")
            resize(width, height)
            repeat(3) { settle() }
            shot("turned-to-$width-$edited")
            val window = assertNotNull(window(), "the window closed")
            // Closed, so that the card can be found. A tap beside it doesn't close an editor.
            if (edited) tap(Res.string.close) else tap(18f, height - 20f)
            repeat(2) { settle() }
            assertEquals(null, window(), "still open")
            val card = where(task)
            assertTrue(!window.overlaps(card), "turned to $width, edited $edited: $window covers $card")
        }
        // Where the user puts it, it stays.
        for (edited in listOf(false, true)) {
            resize(1280, 800)
            repeat(3) { settle() }
            tapText(task)
            settle()
            if (edited) { tap(Res.string.edit); repeat(2) { settle() } }
            val opened = assertNotNull(window())
            val handle = Offset(opened.center.x, opened.top + 10f)
            swipe(from = handle, to = Offset(260f, handle.y))
            settle()
            val put = assertNotNull(window())
            assertTrue(put.left < opened.left, "not moved")
            resize(800, 1280)
            repeat(3) { settle() }
            shot("turned-after-moving-$edited")
            assertEquals(put.topLeft, assertNotNull(window()).topLeft, "edited $edited")
            if (!edited) tap(780f, 1260f)
            repeat(2) { settle() }
        }
    }

    /** An unfolded foldable: the phone's toolbar, with the views in it while no column is pinned. */
    @Test
    fun theToolbarHoldsTheViewsWhileTheyFit() = tablet(740, 840) {
        settle(); shot("foldable-start")
        assertTrue(shows(Res.string.agenda) && shows(Res.string.month), "no views in the toolbar")
        tapText(Res.string.month.text(defaultAppLocale()))
        settle(); shot("foldable-month")
        assertEquals(CalendarViewMode.Month, view())
        // Opened over the calendar, the sidebar has them as well, and choosing one closes it.
        tap(Res.string.menu)
        settle(); shot("foldable-drawer")
        tapText(Res.string.day.text(defaultAppLocale()))
        settle(); shot("foldable-drawer-chosen")
        assertEquals(CalendarViewMode.Day, view())
        assertTrue(!shows(Res.string.refresh), "the drawer is still open")
        // Pinned, it leaves no room for them in the toolbar; everything else stays there, side by side.
        tap(Res.string.menu)
        settle()
        tap(Res.string.tablet_pin_sidebar)
        settle(); shot("foldable-pinned")
        val controls = listOf(Res.string.tablet_unpin_sidebar, Res.string.search, Res.string.focus_mode, Res.string.today, Res.string.tasks).map(::where)
        controls.zipWithNext { a, b -> assertTrue(a.right <= b.left, "$a covers $b") }
        assertTrue(controls.last().right <= 740f, "$controls")
        assertEquals(1, count(Res.string.agenda), "the views are there twice")
        tapText(Res.string.agenda.text(defaultAppLocale()))
        settle(); shot("foldable-pinned-agenda")
        assertEquals(CalendarViewMode.Agenda, view())
        // The column moves a good way in both directions.
        val seam = panes(landscape = false).sidebarWidthDp + 8f
        swipe(from = Offset(seam, 420f), to = Offset(seam + 300f, 420f))
        assertTrue(panes(landscape = false).sidebarWidthDp > 400f, "${panes(landscape = false)}")
        settle(); shot("foldable-sidebar-wide")
    }

    @Test
    fun theCreateButtonStaysInTheCalendarsColumn() = tablet(1280, 800) {
        val alone = where(Res.string.create)
        tap(Res.string.tasks)
        settle()
        tap(Res.string.desktop_pin_tasks)
        settle(); shot("landscape-create-beside-tasks")
        val tasks = panes(landscape = true).tasksWidthDp
        // The tasks' own button has another name.
        val beside = where(Res.string.create)
        assertEquals(alone.left - tasks - 16f, beside.left, 2f)
        tap(Res.string.create)
        settle(); shot("landscape-create-menu")
        assertTrue(shows(Res.string.event) && shows(Res.string.task))
    }

    @Test
    fun theSearchFillsTheCalendarsColumn() = tablet(740, 840) {
        tap(Res.string.search)
        frames(6); shot("foldable-search-opening")
        settle(); shot("foldable-search")
        val back = where(Res.string.back)
        assertTrue(back.left >= 0f && back.top >= 0f, "$back")
        tap(Res.string.back)
        frames(6); shot("foldable-search-closing")
        settle(); shot("foldable-search-closed")
        assertTrue(shows(Res.string.agenda), "the toolbar didn't come back")
    }

    /** With many days beside a pinned column, "Sun 27" lost its last digit. */
    @Test
    fun theDatesAboveNarrowDaysStayWhole() = tablet(840, 740) {
        select(CalendarViewMode.ThreeDay)
        for (days in 3..7) {
            ui { viewModel.settings.setMultiDayCount(days) }
            settle(); settle(); shot("dates-$days")
            assertEquals(emptyList<String>(), cutDates(), "$days days")
        }
    }

    /** Full-width cards were mostly empty. On a computer the list may stay wider. */
    @Test
    fun theAgendaIsANarrowListInTheMiddle() {
        for ((width, height) in listOf(740 to 840, 1280 to 800, 600 to 960)) tablet(width, height) {
            select(CalendarViewMode.Agenda)
            awaitTaggedLike("agenda-row-"); shot("agenda-$width")
            val list = assertNotNull(tagged("agenda-timeline-list"))
            val rows = taggedLike("agenda-row-")
            assertTrue(rows.size > 3, "$rows")
            for (row in rows) {
                assertTrue(row.width <= 560f && row.width > 480f, "$row in $list")
                assertEquals(list.center.x, row.center.x, 1f, "$row in $list")
            }
            openSearch()
            search("sync")
            repeat(2) { settle() }
            shot("agenda-search-$width")
        }
        Tablet(1280, 800, startChrome = CalendarChrome.Desktop).use { it.run {
            select(CalendarViewMode.Agenda)
            awaitTaggedLike("agenda-row-"); shot("agenda-desktop")
            val rows = taggedLike("agenda-row-")
            assertTrue(rows.isNotEmpty() && rows.all { row -> row.width > 600f }, "$rows")
        } }
    }

    @Test
    fun theYearViewIsForTheDesktopOnly() = tablet(1280, 800) {
        select(CalendarViewMode.Day)
        settle()
        assertTrue(!shows(Res.string.desktop_year))
        press(Key.Y)
        assertTrue(!yearViewShown(), "the key opened the year view")
        // The desktop keeps it, and it closes when the window turns into a tablet's.
        chrome = CalendarChrome.Desktop
        settle()
        assertTrue(shows(Res.string.desktop_year))
        press(Key.Y)
        shot("desktop-year")
        assertTrue(yearViewShown(), "the key didn't open the year view")
        chrome = CalendarChrome.Mobile
        settle(); shot("landscape-year-closed")
        assertTrue(!yearViewShown() && !shows(Res.string.desktop_year))
        chrome = CalendarChrome.Desktop
        settle()
        assertTrue(!yearViewShown(), "the year view came back")
    }

    /** A drag by exactly one day or a little more went back to where it began. */
    @Test
    fun aDragEndsOnTheNearestDay() = tablet(740, 840) {
        select(CalendarViewMode.ThreeDay)
        ui { viewModel.settings.setMultiDayCount(4) }
        settle()
        val timeline = assertNotNull(tagged("timeline-gesture-surface"))
        val day = (timeline.right - timeline.left - TimeSidebarWidth.value) / 4
        val wrong = mutableListOf<String>()
        for (way in listOf(0.3f, 0.9f, 0.98f, 1f, 1.02f, 1.05f, 1.08f, 1.11f, 1.3f, 2f, 2.05f, 2.1f)) {
            val before = viewModel.uiState.value.selectedDate.toEpochDays().toInt()
            // The finger's first few pixels only start the drag.
            val start = Offset(timeline.left + TimeSidebarWidth.value + 20f, timeline.center.y)
            swipe(start, Offset(start.x + way * day, start.y), rest = 6)
            repeat(2) { settle() }
            val moved = before - viewModel.uiState.value.selectedDate.toEpochDays().toInt()
            if (moved != way.roundToInt()) wrong += "$way days: $moved"
        }
        assertEquals(emptyList<String>(), wrong)
    }

    /** Turning a phone sideways shows more days, but a window is wider than tall most of the time. */
    @Test
    fun aDesktopWindowKeepsTheDayView() = Tablet(800, 1000, startChrome = CalendarChrome.Desktop).use { it.run {
        select(CalendarViewMode.Day)
        settle()
        for ((width, height) in listOf(1280 to 800, 800 to 1000, 1280 to 800)) {
            resize(width, height)
            settle()
            assertEquals(CalendarViewMode.Day, ui { viewModel.uiState.value.selectedView }, "$width x $height")
        }
    } }

    @Test
    fun theCalendarComesBackFromUnderTheSettings() = tablet(1280, 800) {
        tap(Res.string.tasks)
        settle()
        tap(Res.string.desktop_pin_tasks)
        settle(); settle()
        val colors = colorsInView()
        where(Res.string.app_settings.text(defaultAppLocale())).center.let { tap(it.x, it.y) }
        settle(); shot("settings-over-tasks")
        val covered = colorsInView()
        tap(Res.string.back)
        // Already while the settings fade away.
        frames(2); shot("settings-leaving")
        settle(); shot("settings-left")
        colorsInView().let { assertTrue(it > (colors + covered) / 2, "the calendar is gone: $it of $colors, under the settings $covered") }
    }

    /** The lowest that a desktop window gets, less its title bar. */
    @Test
    fun theCalendarsStayReachableInALowWindow() = tablet(1000, 520) {
        chrome = CalendarChrome.Desktop
        settle(); shot("low-window")
        val settings = where(Res.string.app_settings.text(defaultAppLocale()))
        swipe(from = Offset(150f, 400f), to = Offset(150f, 100f))
        settle(); shot("low-window-scrolled")
        val calendar = where("Lokal")
        assertTrue(calendar.bottom < settings.top, "$calendar is below the button at $settings")
        assertEquals(settings, where(Res.string.app_settings.text(defaultAppLocale())), "the button scrolled along")
    }

    @Test
    fun theSearchOpensAtTheFirstResultFromToday() {
        // An unfolded foldable, a phone and a desktop window.
        for ((width, height) in listOf(730 to 757, 400 to 860, 1200 to 800)) tablet(width, height) {
            if (width == 1200) chrome = CalendarChrome.Desktop
            settle()
            openSearch()
            search("sync")
            settle(); settle(); shot("search-$width")
            val today = LocalDate.now()
            val days = texts("agenda-header-day")
            // Past results come before the first one from today on, which has its day pinned beside it.
            assertTrue(days.isNotEmpty(), "no results")
            val first = generateSequence(today) { it.plusDays(1) }.first { it.dayOfWeek == DayOfWeek.TUESDAY }
            assertEquals(first.dayOfMonth.toString(), days.first(), "$days")
        }
    }

    /** "Mon" touched the edges of today's box, and at large text weekdays, months and years were cut. */
    @Test
    fun theAgendasHeaderShowsWholeDates() {
        val problems = mutableListOf<String>()
        // A phone, a tablet and a narrow phone with calendar weeks. The apps end at 1.5, this scene doesn't.
        val screens = listOf(Triple(400, 860, 1f), Triple(400, 860, 1.5f), Triple(1280, 800, 1f), Triple(1280, 800, 1.5f), Triple(360, 640, 1.5f), Triple(360, 640, 2f))
        for (language in listOf(AppLanguageMode.English, AppLanguageMode.German)) for ((width, height, fontScale) in screens) {
            tablet(width, height, fontScale, language) {
                fun check(page: String, list: String) {
                    val name = "$page-${locale.language}-$width-$fontScale"
                    shot(name)
                    // The search lies over the agenda, which has the same header.
                    val column = taggedLike("agenda-header-day").last()
                    val month = taggedLike("agenda-header-month").last()
                    val dates = lettersIn("agenda-header-day")
                    assertTrue(dates.size >= 2, "$name: $dates")
                    for ((text, letters) in dates) {
                        if (letters.left < column.left + 4f || letters.right > column.right - 4f) problems += "$name: no room beside $text, $letters in $column"
                        assertEquals(column.center.x, letters.center.x, 1f, "$name: $text")
                    }
                    for (lane in listOf("month", "year", "week").map { "agenda-header-$it" }) problems += cutIn(lane).map { "$name: $it is cut" }
                    val cards = ui { topmost(list).filter { SemanticsActions.OnClick in it.config }.map { it.boundsInRoot } }.filter { it.width > 200f }
                    assertTrue(cards.isNotEmpty(), "$name: no cards")
                    // A card that pulses is a little larger.
                    if (cards.none { abs(it.left - month.left) < 1f }) problems += "$name: the cards aren't below the month, $cards, $month"
                    // Past cards lie behind the first month, which stays at the top.
                    for ((text, letters) in lettersIn("agenda-header-month").drop(1)) {
                        if (cards.any { it.overlaps(letters) }) problems += "$name: $text touches a card"
                    }
                }
                if (width == 360) ui { viewModel.settings.setShowCalendarWeeks(true) }
                select(CalendarViewMode.Agenda)
                awaitTaggedLike("agenda-row-")
                assertNotNull(tagged("agenda-current-day"), "today isn't marked")
                check("agenda", list = "agenda-timeline-list")
                openSearch()
                search("sync")
                repeat(2) { settle() }
                check("search", list = "search-results-list")
            }
        }
        assertEquals(emptyList(), problems)
    }

    /** No month in the demo data is as long as "September". */
    @Test
    fun theAgendasColumnsFitTheLongestMonth() {
        val measures = AgendaMeasures(dateWidth = 69.dp, monthWidth = 140.dp, yearWidth = 66.dp, weekWidth = 86.dp, headerLineHeight = 33.dp)
        assertEquals(39.dp, measures.headerHeight)
        // Room for everything, a smaller gap, and smaller text only where even that doesn't fit.
        assertEquals(AgendaHeaderColumns(145.dp, 66.dp, 1f), agendaHeaderColumns(measures, 300.dp, showCalendarWeeks = false))
        assertEquals(AgendaHeaderColumns(142.dp, 66.dp, 1f), agendaHeaderColumns(measures, 213.dp, showCalendarWeeks = false))
        val tight = agendaHeaderColumns(measures, 243.dp, showCalendarWeeks = true)
        assertTrue(tight.textScale in 0.7f..0.8f, "$tight")
        assertEquals(243f, (tight.monthWidth + tight.yearWidth + measures.weekWidth * (tight.textScale / 0.98f)).value + 10f, 0.1f)
        // At normal text the year stays where it was.
        assertEquals(120.dp, agendaHeaderColumns(measures.copy(monthWidth = 93.dp, yearWidth = 44.dp), 300.dp, showCalendarWeeks = false).monthWidth)
    }

    /** On an unfolded foldable the list's longest German words didn't fit at large text; the smallest tablet shows one page then. */
    @Test
    fun theSettingsListBreaksNoWords() {
        for (width in listOf(600, 730)) for (fontScale in listOf(1f, 1.3f, 1.5f)) {
            tablet(width, 757, fontScale, AppLanguageMode.German) {
                // The nodes include the hidden calendar. In narrow day columns its titles may break, which depends on the weekday.
                select(CalendarViewMode.Agenda)
                awaitTaggedLike("agenda-row-")
                tap(Res.string.menu)
                settle()
                where(Res.string.app_settings.text(locale)).center.let { tap(it.x, it.y) }
                settle(); shot("settings-$width-$fontScale")
                assertEquals(emptyList(), brokenWords(), "at $width dp and text size $fontScale")
            }
        }
    }

    private fun tablet(
        width: Int,
        height: Int,
        fontScale: Float = 1f,
        language: AppLanguageMode = AppLanguageMode.System,
        test: Tablet.() -> Unit,
    ) {
        Tablet(width, height, fontScale = fontScale, language = language).use { it.test() }
    }
}

/** With [startChrome] Desktop it is a window on Windows instead. Without [demo] the calendar is empty. */
internal class Tablet(
    private var width: Int,
    private var height: Int,
    // Not named like the property, which the scene has to read.
    startChrome: CalendarChrome = CalendarChrome.Mobile,
    demo: Boolean = true,
    fontScale: Float = 1f,
    language: AppLanguageMode = AppLanguageMode.System,
    /** What was set before the app starts. */
    prepare: suspend SettingsStore.() -> Unit = {},
) : AutoCloseable {
    private val folder = Files.createTempDirectory("kgs-tablet").toFile()
    private val graph = DesktopAppGraph(folder)
    lateinit var viewModel: CalendarViewModel
        private set
    private val fontScale = fontScale
    private lateinit var scene: ImageComposeScene
    private var time = 0L
    // Its own, so that no test finds the columns another one pinned.
    var panes = PaneLayoutPreferences()
        private set
    private val info = object : WindowInfo {
        override val isWindowFocused = true
        override var containerSize by mutableStateOf(IntSize(width, height))
    }
    private val shortcuts = DesktopShortcuts(ShortcutBindings(DefaultDesktopShortcuts, label = ::desktopShortcutLabel, isModifierOnly = ::isDesktopModifierKey))

    val locale = language.localeTag?.let(::appLocaleOf) ?: defaultAppLocale()

    /** What the platform gives: a large touch screen makes a tablet of [CalendarChrome.Mobile]. */
    var chrome by mutableStateOf(startChrome)
    private class Owner : LifecycleOwner {
        override val lifecycle = LifecycleRegistry.createUnsafe(this)
    }

    init {
        runBlocking {
            if (demo) seedDemoData(graph.repository)
            graph.settingsStore.setColorMode(AppColorMode.Light)
            graph.settingsStore.setLanguageMode(language)
            graph.settingsStore.setWelcomeCompleted(true)
            graph.settingsStore.dismissWhatsNew()
            graph.settingsStore.prepare()
        }
        open()
        until("the calendar is loaded") { isLoaded() }
        repeat(2) { settle() }
    }

    private fun isLoaded() = viewModel.uiState.value.initialDataLoaded && viewModel.tabletPanes.value != null

    private fun open() {
        viewModel = graph.createViewModel()
        val owner = Owner()
        ui {
            owner.lifecycle.currentState = Lifecycle.State.RESUMED
            // On the UI thread and one after the other, as in the apps. By default, coroutines go on where their delay ended, and
            // the pulse would lock up with a frame; run on the spot, a scroll would begin in the middle of a composition.
            scene = ImageComposeScene(width, height, Density(1f, fontScale), coroutineContext = Dispatchers.Main) {
                CompositionLocalProvider(
                    LocalLifecycleOwner provides owner, LocalCalendarChrome provides chrome, LocalWindowInfo provides info,
                    LocalPaneLayout provides panes,
                    LocalDesktopShortcuts provides shortcuts,
                ) { KgsCalendarApp(viewModel) }
            }
        }
    }

    /**
     * Ends the app and starts it again, with [window] as the columns of a desktop window. Unlike the first start it is
     * drawn from the beginning, as on a device, which may take [frameMillis] for a frame; [onFrame] gets the number
     * of frames since the calendar was loaded.
     */
    fun restart(window: PaneLayoutPreferences = panes, frameMillis: Int = 16, onFrame: (Int) -> Unit = {}) {
        ui {
            scene.close()
            viewModel.viewModelScope.cancel()
        }
        panes = window
        open()
        val end = System.nanoTime() + 20_000_000_000
        var loaded = 0
        while (loaded < 960 / frameMillis + 8) {
            check(System.nanoTime() < end) { "Timed out until the calendar is loaded again" }
            frames(1, frameMillis)
            if (ui { isLoaded() }) onFrame(loaded++) else Thread.sleep(2)
        }
    }

    /** What the app finds at the next start. */
    fun save(date: kotlinx.datetime.LocalDate) = runBlocking { graph.settingsStore.setSelectedDate(date) }

    /** The day the next start begins with. A chosen day is only saved after a while. */
    fun savedDate(): kotlinx.datetime.LocalDate {
        Thread.sleep(800)
        return runBlocking { graph.settingsStore.selectedDate.first() }
    }

    fun <T> ui(block: () -> T): T {
        var result: Result<T>? = null
        SwingUtilities.invokeAndWait { result = runCatching(block) }
        return result!!.getOrThrow()
    }

    private fun until(what: String, condition: () -> Boolean) {
        val end = System.nanoTime() + 20_000_000_000
        while (!ui(condition)) {
            check(System.nanoTime() < end) { "Timed out until $what" }
            Thread.sleep(20)
        }
    }

    private fun render(stepMillis: Int = 16) = scene.render(time.also { time += stepMillis * 1_000_000L })

    fun frames(count: Int, stepMillis: Int = 16) = repeat(count) { ui { render(stepMillis).close() } }

    /** Lets every animation end and the data it asked for arrive. */
    fun settle(stepMillis: Int = 50) {
        frames(800 / stepMillis, stepMillis)
        Thread.sleep(120)
        frames(400 / stepMillis, stepMillis)
    }

    private fun touch(type: PointerEventType, at: Offset) =
        ui { scene.sendPointerEvent(type, at, timeMillis = time / 1_000_000, type = PointerType.Touch) }

    fun press(at: Offset) = touch(PointerEventType.Press, at)
    fun moveTo(at: Offset) = touch(PointerEventType.Move, at)
    fun release(at: Offset) = touch(PointerEventType.Release, at)

    /** Turns or folds the screen. */
    fun resize(width: Int, height: Int) {
        this.width = width
        this.height = height
        ui {
            info.containerSize = IntSize(width, height)
            scene.constraints = Constraints.fixed(width, height)
        }
    }

    fun tap(x: Float, y: Float) {
        touch(PointerEventType.Press, Offset(x, y))
        frames(2)
        touch(PointerEventType.Release, Offset(x, y))
    }

    fun tap(label: StringResource) = where(label).center.let { tap(it.x, it.y) }

    /** Presses a key that nothing in the calendar has the focus for. */
    fun press(key: Key) {
        ui { shortcuts.handleOutsideCalendar(KeyEvent(key, KeyEventType.KeyDown), scene.semanticsOwners) }
        settle()
    }

    fun yearViewShown() = ui { nodes().any { it.has(SemanticsProperties.TestTag) { tag -> tag == DesktopYearViewTag } } }

    /** Whether this text is on the screen. */
    fun shows(text: StringResource): Boolean = count(text) > 0

    fun count(text: StringResource): Int {
        val label = text.text(locale)
        return ui { nodes().count { it.has(SemanticsProperties.Text) { texts -> texts.any { found -> found.text == label } } } }
    }

    /** The topmost control with this name. */
    fun where(label: StringResource): Rect {
        val name = label.text(locale)
        return find("the control \"$name\"", bottom = height.toFloat()) { it.has(SemanticsProperties.ContentDescription) { names -> name in names } }
    }

    /** Where this text is. */
    fun where(text: String): Rect =
        find("\"$text\"", bottom = height.toFloat()) { it.has(SemanticsProperties.Text) { texts -> texts.any { found -> found.text == text } } }

    /** Taps the first of the titles that is on the screen. */
    fun tapText(vararg titles: String) = find("one of ${titles.toList()}") {
        it.has(SemanticsProperties.Text) { texts -> texts.any { text -> text.text in titles } }
    }.center.let { tap(it.x, it.y) }

    /** Where the floating window is, or null without one. */
    fun window(): Rect? = tagged(KgsModalBottomSheetSurfaceTag)

    fun taggedLike(prefix: String): List<Rect> = ui {
        nodes().filter { it.has(SemanticsProperties.TestTag) { name -> name.startsWith(prefix) } }.map { it.boundsInRoot }.filter { !it.isEmpty }
    }

    /** Lets the calendar load until something with such a tag is there. */
    fun awaitTaggedLike(prefix: String) {
        var tries = 0
        do settle() while (taggedLike(prefix).isEmpty() && ++tries < 40)
        settle()
    }

    fun tagged(tag: String): Rect? = ui { nodes().firstOrNull { it.has(SemanticsProperties.TestTag) { name -> name == tag } }?.boundsInRoot }

    /** Everything that can be clicked in the element with this tag, by where it is. */
    fun clickable(tag: String): List<Rect> {
        val area = assertNotNull(tagged(tag), "no $tag")
        return ui { nodes().filter { SemanticsActions.OnClick in it.config }.map { it.boundsInRoot }.filter { !it.isEmpty && area.contains(it.center) } }
    }

    /** How far the selected day is from the timeline's first column. */
    fun offsetOfSelectedDay(): Int? = ui { nodes().firstNotNullOfOrNull { it.config.getOrNull(TimelineSelectedDayOffsetPxSemanticsKey) } }

    /** The lines on the screen that end inside a word. */
    fun brokenWords(): List<String> = ui {
        nodes().filter { !it.boundsInRoot.isEmpty }.mapNotNull { node ->
            val results = mutableListOf<TextLayoutResult>()
            node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
            val layout = results.firstOrNull() ?: return@mapNotNull null
            val text = layout.layoutInput.text.text
            (0 until layout.lineCount - 1).map { layout.getLineEnd(it) }
                .firstOrNull { end -> text[end - 1].isLetter() && text[end].isLetter() }
                ?.let { end -> text.take(end) + "|" + text.drop(end) }
        }
    }

    /** Every text on the screen, or only those in the element with this tag. */
    fun texts(tag: String? = null): List<String> = ui {
        fun texts(node: SemanticsNode): List<String> =
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + node.children.flatMap(::texts)
        if (tag == null) nodes().flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { text -> text.text } }
        else texts(nodes().first { node -> node.has(SemanticsProperties.TestTag) { it == tag } })
    }

    /** The topmost element with this tag and everything in it. */
    fun topmost(tag: String): List<SemanticsNode> {
        fun all(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::all)
        return all(nodes().last { node -> node.has(SemanticsProperties.TestTag) { it == tag } })
    }

    /** The texts in the topmost element with this tag, and where their letters are even if something cuts them off. */
    fun lettersIn(tag: String): List<Pair<String, Rect>> = ui {
        topmost(tag).filter { SemanticsProperties.Text in it.config }.mapNotNull { node ->
            val results = mutableListOf<TextLayoutResult>()
            node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
            val layout = results.firstOrNull() ?: return@mapNotNull null
            val at = node.positionInRoot
            val whole = layout.layoutInput.text.text
            val shown = layout.getLineEnd(0, visibleEnd = true)
            val text = if (shown < whole.length || layout.isLineEllipsized(0)) whole.take(shown) + "…" else whole
            text to Rect(at.x + layout.getLineLeft(0), at.y, at.x + layout.getLineRight(0), at.y + layout.size.height)
        }
    }

    /** The texts in the topmost element with this tag that don't fit into it. */
    fun cutIn(tag: String): List<String> {
        val area = taggedLike(tag).lastOrNull() ?: return emptyList()
        return lettersIn(tag).filter { (text, letters) -> "…" in text || letters.right > area.right + 1f }.map { it.first }
    }

    /** The weekdays and dates in the days' headers that don't fit into their place. */
    fun cutDates(): List<String> = ui {
        nodes().filter { node -> node.has(SemanticsProperties.Text) { texts -> texts.any { DayHeaderText.matches(it.text) } } }.mapNotNull { node ->
            val results = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            node.config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
            node.config[SemanticsProperties.Text].first().text.takeIf { results.any { it.getLineEnd(0) < it.layoutInput.text.length || it.getLineRight(0) - it.getLineLeft(0) > node.size.width + 1f } }
        }
    }

    private fun find(what: String, bottom: Float = height - 60f, matches: (SemanticsNode) -> Boolean): Rect {
        // The drawers are drawn after what they cover.
        val bounds = ui { nodes().filter(matches).map { it.boundsInRoot }.lastOrNull { !it.isEmpty && it.center.x in 0f..width.toFloat() && it.center.y in 0f..bottom } }
        if (bounds == null) shot("missing")
        return assertNotNull(bounds, "$what is not on the screen")
    }

    private fun <T> SemanticsNode.has(key: SemanticsPropertyKey<T>, matches: (T) -> Boolean) = config.getOrNull(key)?.let(matches) == true

    private fun nodes(): List<SemanticsNode> = scene.semanticsOwners.flatMap { owner ->
        fun all(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::all)
        all(owner.unmergedRootSemanticsNode)
    }

    /** With [rest], the finger lies still for that many frames before it goes up, so nothing is thrown. */
    fun swipe(from: Offset, to: Offset, rest: Int = 1) {
        touch(PointerEventType.Press, from)
        for (step in 1..12) {
            frames(1)
            touch(PointerEventType.Move, from + (to - from) * (step / 12f))
        }
        frames(rest)
        touch(PointerEventType.Release, to)
    }

    fun view(): CalendarViewMode = ui { viewModel.uiState.value.selectedView }

    fun select(view: CalendarViewMode) = ui { viewModel.selectView(view) }

    /** A button on a phone, a field on wider windows. */
    fun openSearch() {
        if (shows(Res.string.search)) tapText(Res.string.search.text(locale)) else tap(Res.string.search)
        settle()
    }

    fun search(query: String) = ui { viewModel.search.setSearchQuery(query) }

    fun dark() = runBlocking { graph.settingsStore.setColorMode(AppColorMode.Dark) }

    fun savedPanes(landscape: Boolean): TabletPanes? {
        Thread.sleep(150)
        return ui { viewModel.tabletPanes.value }?.let { if (landscape) it.landscape else it.portrait }
    }

    fun panes(landscape: Boolean): TabletPanes = assertNotNull(savedPanes(landscape), "nothing was saved")

    /** How many colors the window shows; the calendar has many more than the pages over it. */
    fun colorsInView(): Int = ui {
        render().use { image ->
            val bitmap = org.jetbrains.skia.Bitmap.makeFromImage(image)
            val colors = HashSet<Int>()
            for (y in 0 until bitmap.height step 4) for (x in 0 until bitmap.width step 4) colors += bitmap.getColor(x, y)
            colors.size
        }
    }

    /** Pictures for looking at, only when a folder for them is given. */
    fun shot(name: String) {
        val folder = System.getenv("KGS_TEST_SHOTS")?.let(::File) ?: return
        folder.mkdirs()
        ui { render().use { image -> File(folder, "$name.png").writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes) } }
    }

    override fun close() {
        ui { scene.close() }
        folder.deleteRecursively()
    }
}
