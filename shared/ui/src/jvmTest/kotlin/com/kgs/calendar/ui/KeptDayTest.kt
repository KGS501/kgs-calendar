package com.kgs.calendar.ui

import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import com.kgs.calendar.data.settings.SettingsStore
import com.kgs.calendar.data.settings.TabletPanes
import com.kgs.calendar.domain.model.CalendarViewMode
import com.kgs.calendar.domain.model.startOfWeek
import com.kgs.calendar.time.minusDays
import com.kgs.calendar.time.plusDays
import com.kgs.calendar.time.now
import com.kgs.calendar.ui.desktop.CalendarChrome
import com.kgs.calendar.ui.desktop.PaneLayoutPreferences
import com.kgs.calendar.ui.timeline.animateToDay
import com.kgs.calendar.ui.timeline.pagePosition
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

/** Where only the end of a movement counts, a few long frames show it as well. */
private const val QuickMillis = 100

/** The calendar stays on the day a person chose, however the app starts and whatever happens to the columns' width. */
class KeptDayTest {
    private val today = LocalDate.now()

    private class Screen(val name: String, val width: Int, val height: Int, val chrome: CalendarChrome = CalendarChrome.Mobile)

    private val upright = Screen("upright", 1032, 1376)
    private val sideways = Screen("sideways", 1376, 1032)
    private val phone = Screen("phone", 402, 874)
    private val desktop = Screen("desktop", 1400, 900, CalendarChrome.Desktop)
    private val screens = listOf(upright, sideways, phone, desktop)

    private enum class View(val mode: CalendarViewMode, val week: Boolean = false) {
        Days(CalendarViewMode.ThreeDay), Week(CalendarViewMode.ThreeDay, week = true), Day(CalendarViewMode.Day),
    }

    private fun app(screen: Screen, view: View, date: LocalDate, test: Tablet.() -> Unit) =
        Tablet(screen.width, screen.height, screen.chrome, demo = false, prepare = {
            setFirstDayOfWeek(DayOfWeek.MONDAY)
            setWeekViewEnabled(view.week)
            setSelectedView(view.mode)
            setSelectedDate(date)
            setPortraitMultiDayCount(5)
            setLargePortraitMultiDayCount(6)
            setLargeLandscapeMultiDayCount(5)
            pinTasks()
        }).use { it.test() }

    private suspend fun SettingsStore.pinTasks() {
        for (landscape in listOf(false, true)) setTabletPanes(landscape, TabletPanes(296f, landscape, 336f, tasksPinned = true))
    }

    private fun Tablet.selected() = ui { viewModel.uiState.value.selectedDate }

    @Test
    fun restartsKeepTheDay() {
        val problems = mutableListOf<String>()
        for (screen in screens) for (view in View.entries) if (view == View.Days || screen == upright || screen == desktop) app(screen, view, today) {
            // On a slow device a whole movement fits between two frames.
            for ((days, frameMillis) in listOf(-4 to 700, 24 to 16)) {
                val saved = today.plusDays(days.toLong())
                // The week starts with its first day.
                val shown = if (view.week) saved.startOfWeek(DayOfWeek.MONDAY) else saved
                save(saved)
                val case = "${screen.name}, $view, $days days, $frameMillis ms a frame"
                val places = mutableListOf<Int?>()
                // The sidebar and the tasks of a window on a computer appear a moment later here.
                val window = PaneLayoutPreferences(sidebarPinned = false)
                restart(window, frameMillis) { frame ->
                    if (frame == 4) ui { window.pinSidebar(true, screen.width.toFloat()); window.pinTasksPane(true) }
                    // Two frames in which what was loaded reaches the timeline, still under the start screen.
                    if (frame >= 2) places += offsetOfSelectedDay()
                }
                if (places.any { it != 0 }) problems += "$case: moved, ${places.distinct()}"
                if (selected() != shown) problems += "$case: shows ${selected()} and not $shown"
                val next = savedDate()
                if (next != saved) problems += "$case: saved $next and not $saved"
            }
        }
        assertEquals(emptyList(), problems)
    }

    /** What changes the columns' width, and changes it back. */
    private fun Tablet.changeWidth(screen: Screen, changed: Boolean) = ui {
        if (screen.chrome == CalendarChrome.Desktop) panes.pinTasksPane(changed)
    }.also {
        if (screen.chrome != CalendarChrome.Desktop) resize(if (changed) screen.width * 3 / 4 else screen.width, screen.height)
    }

    @Test
    fun aChosenDayIsReachedWhileTheColumnsChange() {
        val problems = mutableListOf<String>()
        for ((screen, view) in listOf(sideways to View.Days, sideways to View.Day, desktop to View.Week)) app(screen, view, today) {
            var day = today
            var changed = false
            for ((days, frame) in listOf(3 to 4, -6 to 9, 40 to 1, -40 to 15)) {
                day = day.plusDays(days.toLong())
                ui { viewModel.selectDate(day) }
                frames(frame)
                changed = !changed
                changeWidth(screen, changed)
                // A turned screen may open another view, and the zoom to it has to end before the next day is chosen.
                settle()
                val case = "${screen.name}, $view, $days days, width changed in frame $frame"
                if (selected() != day) problems += "$case: shows ${selected()} and not $day"
                if (offsetOfSelectedDay() != 0) problems += "$case: it is at ${offsetOfSelectedDay()}"
            }
        }
        assertEquals(emptyList(), problems)
    }

    /**
     * A drag leads to the same day whatever happens to the width after it. How many days a throw covers depends on
     * their width, as ever, but it ends exactly on a day too, and that one is saved.
     */
    @Test
    fun aSwipeEndsOnItsDayWhileTheColumnsChange() = swipesEndOnTheirDay(upright to View.Days, phone to View.Day)

    /** Until it ends, the week before it is still the chosen one, but the days don't go back there. */
    @Test
    fun aWeekSwipeEndsInItsWeekWhileTheColumnsChange() = swipesEndOnTheirDay(upright to View.Week, phone to View.Week)

    private fun swipesEndOnTheirDay(vararg cases: Pair<Screen, View>) {
        val problems = mutableListOf<String>()
        for ((screen, view) in cases) app(screen, view, today) {
            val wide = screen.width
            fun swipe(slow: Boolean, change: Int?): LocalDate {
                val from = selected()
                resize(wide, screen.height)
                settle(QuickMillis)
                val y = screen.height * 0.6f
                val start = wide * 0.65f
                val way = wide * if (slow) 0.5f else 0.3f
                press(Offset(start, y))
                frames(1)
                for (step in 1..6) {
                    moveTo(Offset(start - way * step / 6, y))
                    frames(1)
                }
                if (slow) repeat(12) {
                    moveTo(Offset(start - way - 0.1f * it, y))
                    frames(1)
                }
                release(Offset(start - way, y))
                if (change != null) {
                    frames(change)
                    resize(wide * 3 / 4, screen.height)
                }
                settle(QuickMillis)
                val end = selected()
                val case = "${screen.name}, $view, slow $slow, width changed in frame $change"
                if (end <= from) problems += "$case: $end after $from"
                if (offsetOfSelectedDay() != 0) problems += "$case: at ${offsetOfSelectedDay()}"
                if (savedDate() != end) problems += "$case: saved ${savedDate()} and not $end"
                ui { viewModel.selectDate(from) }
                settle(QuickMillis)
                return end
            }
            for (slow in listOf(true, false)) {
                val end = if (slow) swipe(slow = true, change = null) else null
                for (change in listOf(2, 7)) {
                    val other = swipe(slow, change)
                    if (slow && other != end) problems += "${screen.name}, $view, width changed in frame $change: $other and not $end"
                }
            }
        }
        assertEquals(emptyList(), problems)
    }

    /** A finger that catches the days on their way decides where they stay. */
    @Test
    fun aSwipeDuringAMoveCounts() {
        val problems = mutableListOf<String>()
        for ((screen, view) in listOf(upright to View.Days, upright to View.Week, phone to View.Day)) app(screen, view, today) {
            for (frame in listOf(3, 12)) {
                val from = selected()
                ui { viewModel.selectDate(from.minusDays(21)) }
                frames(frame)
                val y = screen.height * 0.6f
                press(Offset(screen.width * 0.45f, y))
                frames(1)
                for (step in 1..8) {
                    moveTo(Offset(screen.width * (0.45f - 0.04f * step), y))
                    frames(1)
                }
                release(Offset(screen.width * 0.13f, y))
                settle(QuickMillis)
                if (offsetOfSelectedDay() != 0) problems += "${screen.name}, $view, frame $frame: ${selected()} is at ${offsetOfSelectedDay()}"
                if (savedDate() != selected()) problems += "${screen.name}, $view, frame $frame: ${selected()} isn't saved"
            }
        }
        assertEquals(emptyList(), problems)
    }

    /** At a steady width the days move as they always did, in every frame. */
    @Test
    fun aMoveLooksLikeComposesOwn() {
        val spec = tween<Float>(durationMillis = 320, easing = MotionEmphasized)
        for (count in listOf(1, 3, 6)) {
            lateinit var states: List<PagerState>
            lateinit var scope: CoroutineScope
            val scene = ImageComposeScene(1000, 100, coroutineContext = Dispatchers.Unconfined) {
                states = List(2) { rememberPagerState(500) { 1000 } }
                scope = rememberCoroutineScope()
                Column {
                    for (state in states) HorizontalPager(state, Modifier.fillMaxWidth().height(50.dp), pageSize = PageSize.Fixed((1000f / count - 4f).dp), pageSpacing = 4.dp) {}
                }
            }
            try {
                var time = 0L
                fun frame() = scene.render(time.also { time += 16_000_000L }).close()
                repeat(2) { frame() }
                for (target in listOf(501, 498, 503, 507, 470, 471, 900)) {
                    scope.launch { states[0].animateScrollToPage(target, animationSpec = spec) }
                    scope.launch { states[1].animateToDay(target, spec) }
                    repeat(24) {
                        frame()
                        assertEquals(states[0].pagePosition(), states[1].pagePosition(), "$count columns, to $target, frame $it")
                    }
                    assertEquals(target.toFloat(), states[1].pagePosition())
                }
            } finally {
                scene.close()
            }
        }
    }
}
