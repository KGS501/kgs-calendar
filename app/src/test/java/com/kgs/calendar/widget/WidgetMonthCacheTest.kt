package com.kgs.calendar.widget

import com.kgs.calendar.time.*
import kotlinx.datetime.*
import com.kgs.calendar.data.settings.AppThemeMode
import com.kgs.calendar.widget.data.forEachUncachedWidgetMonth
import com.kgs.calendar.widget.model.WidgetMonthPage
import com.kgs.calendar.widget.model.WidgetRenderSettings
import com.kgs.calendar.widget.state.WidgetDataGeneration
import com.kgs.calendar.widget.state.WidgetMonthPageCache
import com.kgs.calendar.widget.state.widgetMonthPageModelNamespace
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.YearMonth
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class WidgetMonthCacheTest {
    private val generation = WidgetDataGeneration()
    private val monthPages = WidgetMonthPageCache(generation)

    @Test
    fun pageModelNamespaceIgnoresPresentationOnlySettings() {
        val settings = WidgetRenderSettings()
        val changedTheme = settings.copy(themeMode = AppThemeMode.SystemDynamic)

        assertEquals(
            widgetMonthPageModelNamespace(settings, "Europe/Berlin"),
            widgetMonthPageModelNamespace(changedTheme, "Europe/Berlin"),
        )
    }

    @Test
    fun pageModelNamespaceChangesWithModelInputs() {
        val settings = WidgetRenderSettings()
        val changedFirstDay = settings.copy(firstDayOfWeek = DayOfWeek.SUNDAY)

        assertNotEquals(
            widgetMonthPageModelNamespace(settings, "Europe/Berlin"),
            widgetMonthPageModelNamespace(changedFirstDay, "Europe/Berlin"),
        )
    }

    @Test
    fun lateWarmerCannotReplaceNewerPage() {
        val month = YearMonth.of(2027, 2)
        val settings = WidgetRenderSettings()
        val previous = generation.current()
        val old = WidgetMonthPage(month, 5, emptyList())
        val fresh = old.copy(rowCount = 6)
        monthPages.put(month, settings, "UTC", old, previous)
        assertEquals(old, monthPages.get(month, settings, "UTC"))
        generation.increment()
        assertEquals(null, monthPages.get(month, settings, "UTC"))
        monthPages.put(month, settings, "UTC", fresh)
        monthPages.put(month, settings, "UTC", old, previous)
        assertEquals(fresh, monthPages.get(month, settings, "UTC"))
        assertEquals(null, monthPages.get(month, settings, "UTC", previous))
    }

    @Test
    fun pageDoesNotCrossModelNamespace() {
        val month = YearMonth.of(2027, 3)
        val monday = WidgetRenderSettings(firstDayOfWeek = DayOfWeek.MONDAY)
        val sunday = monday.copy(firstDayOfWeek = DayOfWeek.SUNDAY)
        monthPages.put(
            month,
            monday,
            "cache-test-b",
            WidgetMonthPage(month, 5, emptyList()),
        )

        assertEquals(
            null,
            monthPages.get(month, sunday, "cache-test-b"),
        )
        assertEquals(
            null,
            monthPages.get(month, monday, "cache-test-c"),
        )
    }

    @Test
    fun warmerRechecksCacheImmediatelyBeforeEachLoad() = runTest {
        val may = YearMonth.of(2026, 5)
        val june = may.plusMonths(1)
        val cached = mutableSetOf<YearMonth>()
        val loaded = mutableListOf<YearMonth>()

        forEachUncachedWidgetMonth(
            months = listOf(may, june),
            isCached = cached::contains,
        ) { month ->
            loaded += month
            cached += month
            if (month == may) cached += june
        }

        assertEquals(listOf(may), loaded)
    }
}
