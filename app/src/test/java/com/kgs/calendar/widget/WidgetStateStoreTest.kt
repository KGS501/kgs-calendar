package com.kgs.calendar.widget

import com.kgs.calendar.time.*
import kotlinx.datetime.*
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.kgs.calendar.data.settings.WidgetWeekSpan
import com.kgs.calendar.widget.model.MonthCommand
import com.kgs.calendar.widget.render.WidgetPendingIntents
import com.kgs.calendar.widget.state.WidgetStateStore
import java.time.Clock
import org.robolectric.Shadows.shadowOf
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** What a widget was paged to, and what is left of the state that earlier app versions wrote. */
@RunWith(RobolectricTestRunner::class)
class WidgetStateStoreTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val legacyPreferences = context.getSharedPreferences("kgs_widget_state", Context.MODE_PRIVATE)

    @Before
    fun clearPreferences() {
        legacyPreferences.edit().clear().commit()
    }

    @Test
    fun aMonthStoredByAnOlderVersionIsForgottenButItsRevisionAndPageGoOn() {
        legacyPreferences.edit()
            .putString("month_11", "2026-03")
            .putString("month_week_anchor_11", "2026-03-14")
            .putInt("month_page_11", 1)
            .putInt("month_direction_11", -1)
            .putLong("month_revision_11", 42L)
            .commit()

        val state = WidgetStateStore(context)

        assertEquals(YearMonth.of(2030, 1), state.month.month(11, fallback = YearMonth.of(2030, 1)))
        assertEquals(null, state.month.snapshot(11)?.weekAnchor)
        assertEquals(1, state.month.snapshot(11)?.page)
        assertEquals(42L, state.month.revision(11))
        assertEquals(emptySet<Int>(), state.month.away())

        val next = state.month.apply(11, MonthCommand.Next, at("2026-12-31"))
        assertEquals(YearMonth.of(2027, 1), next.month)
        assertEquals(43L, next.revision)
        assertEquals(0, next.page)
        assertEquals(setOf(11), state.month.away())
        assertEquals(YearMonth.of(2027, 1), WidgetStateStore(context).month.month(11, fallback = YearMonth.of(2030, 1)))

        state.month.clear(11)
        assertEquals(emptyMap<String, Any>(), legacyPreferences.all)
    }

    @Test
    fun todayGoesOnWithTheMonth() {
        val state = WidgetStateStore(context)
        val december = at("2026-12-31")
        val spans = listOf(WidgetWeekSpan.FullMonth, WidgetWeekSpan.Two, WidgetWeekSpan.Three, WidgetWeekSpan.Four)
        for ((id, span) in spans.withIndex()) {
            fun followsTheClock(how: String) {
                assertEquals("$span: $how", null, state.month.snapshot(id)?.month)
                assertEquals("$span: $how", null, state.month.snapshot(id)?.weekAnchor)
                assertEquals("$span: $how", YearMonth(2027, 1), state.month.month(id, fallback = YearMonth(2027, 1)))
                assertFalse("$span: $how", id in state.month.away())
            }
            state.month.apply(id, MonthCommand.Today, december, span)
            followsTheClock("today")
            state.month.apply(id, MonthCommand.Next, december, span)
            assertTrue("$span", id in state.month.away())
            state.month.apply(id, MonthCommand.Previous, december, span)
            followsTheClock("next, previous")
            state.month.apply(id, MonthCommand.Previous, december, span)
            state.month.apply(id, MonthCommand.Next, december, span)
            followsTheClock("previous, next")
            state.month.apply(id, MonthCommand.Next, december, span)
            state.month.apply(id, MonthCommand.Today, december, span)
            followsTheClock("next, today")
            assertEquals(7L, state.month.revision(id))
        }
    }

    @Test
    fun pagingBackAfterMidnightStillEndsAtTheCurrentWeek() {
        val state = WidgetStateStore(context)
        state.month.apply(11, MonthCommand.Next, at("2026-12-31"), WidgetWeekSpan.Two)
        state.month.apply(11, MonthCommand.Previous, at("2027-01-01"), WidgetWeekSpan.Two)
        assertEquals(null, state.month.snapshot(11)?.weekAnchor)
    }

    private fun at(date: String): Clock = Clock.fixed(java.time.Instant.parse("${date}T12:00:00Z"), java.time.ZoneOffset.UTC)

    @Test
    fun navigationIntentsKeepDifferentPageSizesIndependent() {
        val intents = WidgetPendingIntents(context)
        val short = intents.monthNavigationPendingIntent(11, previous = false, weeks = 2)
        val full = intents.monthNavigationPendingIntent(11, previous = false, weeks = null)
        val multi = intents.monthNavigationPendingIntent(11, previous = false, weeks = 4, targetKind = KgsWidgetKind.Multi)
        val extra = KgsWidgetProvider.EXTRA_WEEK_COUNT
        assertEquals(2, shadowOf(short).savedIntent.getIntExtra(extra, -1))
        assertEquals(0, shadowOf(full).savedIntent.getIntExtra(extra, -1))
        assertEquals(4, shadowOf(multi).savedIntent.getIntExtra(extra, -1))
        assertFalse(shadowOf(short).savedIntent.filterEquals(shadowOf(full).savedIntent))
        assertEquals(KgsWidgetActionReceiver::class.java.name, shadowOf(multi).savedIntent.component?.className)
        assertEquals(KgsWidgetKind.Multi.name, shadowOf(multi).savedIntent.getStringExtra(EXTRA_WIDGET_KIND))
    }

    @Test
    fun compactNavigationSurvivesRecreationAndTodayResumesFollowingTheCurrentWeek() {
        val clock = at("2026-12-31")
        val state = WidgetStateStore(context)
        val first = state.month.apply(11, MonthCommand.Next, clock, WidgetWeekSpan.Two)
        assertEquals(LocalDate(2027, 1, 14), first.weekAnchor)
        assertEquals(YearMonth(2027, 1), first.month)
        val restored = WidgetStateStore(context)
        assertEquals(first, restored.month.snapshot(11))
        assertEquals(null, restored.month.snapshot(12))
        val next = restored.month.apply(11, MonthCommand.Next, clock, WidgetWeekSpan.Two)
        assertEquals(LocalDate(2027, 1, 28), next.weekAnchor)
        assertFalse(restored.month.isCurrent(first))
        val back = restored.month.apply(11, MonthCommand.Previous, clock, WidgetWeekSpan.Two)
        assertEquals(first.weekAnchor, back.weekAnchor)
        val live = restored.month.apply(11, MonthCommand.Previous, clock, WidgetWeekSpan.Two)
        assertEquals(null, live.weekAnchor)
        restored.month.apply(11, MonthCommand.Next, clock, WidgetWeekSpan.Three)
        val today = restored.month.apply(11, MonthCommand.Today, clock)
        assertEquals(null, today.weekAnchor)
        assertEquals(null, today.month)
        restored.month.apply(11, MonthCommand.Previous, clock, WidgetWeekSpan.Four)
        restored.month.clear(11)
        assertEquals(emptyMap<String, Any>(), legacyPreferences.all)
    }

    @Test
    fun aDayStoredByAnOlderVersionIsForgottenButTheRestIsKept() {
        legacyPreferences.edit()
            .putString("day_7", "2026-10-05")
            .putString("day_initial_scroll_v10_ordered_7", "8")
            .putBoolean("day_initialized_v14_ordered_7", true)
            .putBoolean("day_all_day_expanded_7", true)
            .commit()

        val state = WidgetStateStore(context)

        assertEquals(LocalDate.of(2030, 1, 1), state.day.day(7, fallback = LocalDate.of(2030, 1, 1)))
        assertEquals(emptySet<Int>(), state.day.away())
        assertTrue(state.day.isInitialized(7))
        assertTrue(state.day.isAllDayExpanded(7))
        assertFalse(state.day.needsInitialScroll(7, startHour = 8))
        assertTrue(state.day.needsInitialScroll(7, startHour = 9))

        state.day.clear(7)
        assertEquals(emptyMap<String, Any>(), legacyPreferences.all)
    }

    @Test
    fun todayGoesOnWithTheDay() {
        val state = WidgetStateStore(context)
        val old = LocalDate.of(2026, 12, 31)
        val new = LocalDate.of(2027, 1, 1)

        state.day.offset(7, 1, today = old)
        assertEquals(new, WidgetStateStore(context).day.day(7, fallback = old))
        assertEquals(setOf(7), state.day.away())
        state.day.offset(7, -1, today = old)
        assertEquals("next, previous", new, state.day.day(7, fallback = new))
        assertEquals(emptySet<Int>(), state.day.away())

        state.day.offset(7, -3, today = old)
        assertFalse(state.day.startsAtTop(7))
        state.day.resetToToday(7)
        assertEquals("today", new, state.day.day(7, fallback = new))
        assertTrue(state.day.startsAtTop(7))
        state.day.markAtTop(7)
        assertFalse(state.day.startsAtTop(7))
    }

    @Test
    fun readsTaskExpansionWrittenUnderLegacyKeys() {
        val taskHref = "/calendars/tasks/parent.ics"
        legacyPreferences.edit()
            .putBoolean("task_expanded_5:${taskHref.hashCode()}", false)
            .commit()

        val state = WidgetStateStore(context)

        assertFalse(state.taskExpansion.isExpanded(5, taskHref, defaultExpanded = true))
        assertTrue(state.taskExpansion.isExpanded(6, taskHref, defaultExpanded = true))

        state.taskExpansion.setExpanded(5, taskHref, expanded = true)
        assertTrue(legacyPreferences.getBoolean("task_expanded_5:${taskHref.hashCode()}", false))
    }
}
