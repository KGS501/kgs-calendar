package com.kgs.calendar.widget

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.kgs.calendar.data.settings.SettingsStore
import com.kgs.calendar.data.settings.WidgetPreferences
import com.kgs.calendar.data.settings.WidgetWeekSpan
import com.kgs.calendar.data.settings.WidgetTaskSortMode
import com.kgs.calendar.widget.data.forWidget
import com.kgs.calendar.widget.update.widgetsAffectedBy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class WidgetRefreshCoverageTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun renderInputsDriveSelectiveInvalidation() = runTest {
        val context: Context = ApplicationProvider.getApplicationContext()
        val store = SettingsStore(PreferenceDataStoreFactory.create(scope = backgroundScope) {
            folder.root.resolve("widgets.preferences_pb")
        })
        val before = store.widgetPreferences.first()
        fun affected(next: WidgetPreferences) = KgsWidgetKind.entries.filter {
            before.forWidget(context, it) != next.forWidget(context, it)
        }.toSet()
        store.setTasksWidgetSortMode(WidgetTaskSortMode.Priority)
        assertEquals(setOf(KgsWidgetKind.Tasks), affected(store.widgetPreferences.first()))
        assertEquals(setOf(KgsWidgetKind.Day), affected(before.copy(dayWidgetStartHour = before.dayWidgetStartHour + 1)))
        assertEquals(setOf(KgsWidgetKind.Multi), affected(before.copy(multiWidgetMonthPercent = before.multiWidgetMonthPercent + 1)))
        assertEquals(
            KgsWidgetKind.entries.toSet() - KgsWidgetKind.Month,
            affected(before.copy(priorityAnimationsEnabled = !before.priorityAnimationsEnabled)),
        )
        assertEquals(setOf(KgsWidgetKind.Month), affected(before.copy(visibleWeeks = before.visibleWeeks.copy(month = WidgetWeekSpan.Two))))
        assertEquals(setOf(KgsWidgetKind.Multi), affected(before.copy(visibleWeeks = before.visibleWeeks.copy(multi = WidgetWeekSpan.Three))))
        assertEquals(setOf(KgsWidgetKind.Agenda, KgsWidgetKind.Multi),
            affected(before.copy(showCalendarWeeks = !before.showCalendarWeeks)))
        assertEquals(emptySet<KgsWidgetKind>(), affected(before))
    }

    @Test
    fun onlyEventEditsCanSkipTasks() {
        val all = KgsWidgetKind.entries.toSet()
        assertEquals(all - KgsWidgetKind.Tasks, widgetsAffectedBy(setOf("events")))
        assertEquals(all, widgetsAffectedBy(setOf("events", "tasks")))
        assertEquals(all, widgetsAffectedBy(setOf("collections")))
    }
}
