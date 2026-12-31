package com.kgs.calendar.widget

import com.kgs.calendar.time.*
import kotlinx.datetime.*
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.kgs.calendar.data.settings.WidgetWeekSpan
import com.kgs.calendar.widget.model.MonthCommand
import com.kgs.calendar.widget.render.WidgetPendingIntents
import com.kgs.calendar.widget.state.WidgetStateStore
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

/** Widget state written by earlier app versions must survive the move to [WidgetStateStore]. */
@RunWith(RobolectricTestRunner::class)
class WidgetStateStoreTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val legacyPreferences = context.getSharedPreferences("kgs_widget_state", Context.MODE_PRIVATE)

    @Before
    fun clearPreferences() {
        legacyPreferences.edit().clear().commit()
    }

    @Test
    fun readsMonthNavigationStateWrittenUnderLegacyKeys() {
        legacyPreferences.edit()
            .putString("month_11", "2026-03")
            .putInt("month_page_11", 1)
            .putInt("month_direction_11", -1)
            .putLong("month_revision_11", 42L)
            .commit()

        val state = WidgetStateStore(context)

        assertEquals(YearMonth.of(2026, 3), state.month.month(11, fallback = YearMonth.of(2030, 1)))
        assertEquals(42L, state.month.revision(11))
        assertEquals(YearMonth.of(2030, 1), state.month.month(12, fallback = YearMonth.of(2030, 1)))

        val next = state.month.apply(11, MonthCommand.Next)
        assertEquals(YearMonth.of(2026, 4), next.month)
        assertEquals(43L, next.revision)
        assertEquals("2026-04", legacyPreferences.getString("month_11", null))
        assertEquals(43L, legacyPreferences.getLong("month_revision_11", 0L))

        state.month.clear(11)
        assertFalse(legacyPreferences.contains("month_11"))
        assertFalse(legacyPreferences.contains("month_page_11"))
        assertFalse(legacyPreferences.contains("month_direction_11"))
        assertFalse(legacyPreferences.contains("month_revision_11"))
    }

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
        val clock = java.time.Clock.fixed(java.time.Instant.parse("2026-12-31T12:00:00Z"), java.time.ZoneOffset.UTC)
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
        assertEquals(YearMonth(2026, 12), today.month)
        assertFalse(legacyPreferences.contains("month_week_anchor_11"))
        restored.month.apply(11, MonthCommand.Previous, clock, WidgetWeekSpan.Four)
        restored.month.clear(11)
        assertFalse(legacyPreferences.contains("month_week_anchor_11"))
    }

    @Test
    fun readsDayWidgetStateWrittenUnderLegacyKeys() {
        legacyPreferences.edit()
            .putString("day_7", "2026-10-05")
            .putString("day_initial_scroll_v10_ordered_7", "8")
            .putBoolean("day_initialized_v14_ordered_7", true)
            .putBoolean("day_all_day_expanded_7", true)
            .commit()

        val state = WidgetStateStore(context)

        assertEquals(LocalDate.of(2026, 10, 5), state.day.day(7, fallback = LocalDate.of(2030, 1, 1)))
        assertTrue(state.day.isInitialized(7))
        assertTrue(state.day.isAllDayExpanded(7))
        assertFalse(state.day.needsInitialScroll(7, startHour = 8))
        assertTrue(state.day.needsInitialScroll(7, startHour = 9))

        state.day.offset(7, 1)
        assertEquals("2026-10-06", legacyPreferences.getString("day_7", null))

        state.day.clear(7)
        assertFalse(legacyPreferences.contains("day_7"))
        assertFalse(legacyPreferences.contains("day_initial_scroll_v10_ordered_7"))
        assertFalse(legacyPreferences.contains("day_initialized_v14_ordered_7"))
        assertFalse(legacyPreferences.contains("day_all_day_expanded_7"))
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
