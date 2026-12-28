package com.kgs.calendar.widget

import com.kgs.calendar.time.*
import kotlinx.datetime.*
import android.content.Context
import com.kgs.calendar.widget.model.next
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.kgs.calendar.data.query.CalendarQueries
import com.kgs.calendar.data.settings.SettingsStore
import com.kgs.calendar.widget.data.WidgetMonthPageSource
import com.kgs.calendar.widget.render.KgsWidgetRenderer
import com.kgs.calendar.widget.state.WidgetStateStore
import com.kgs.calendar.widget.update.KgsWidgetUpdateScheduler
import com.kgs.calendar.widget.update.KgsWidgetUpdater
import com.kgs.calendar.widget.update.WidgetReturnToToday
import com.kgs.calendar.time.ZoneId

/**
 * Everything the widgets need, owned by [com.kgs.calendar.AppGraph]. Widget entry points
 * (providers and receivers) fetch it once and pass it down.
 */
internal class WidgetDependencies(
    context: Context,
    val settingsStore: SettingsStore,
    val queries: CalendarQueries,
    val state: WidgetStateStore = WidgetStateStore(context),
) {
    val appContext: Context = context.applicationContext
    val updater = KgsWidgetUpdater(this)
    val scheduler = KgsWidgetUpdateScheduler(this)
    val returnToToday = WidgetReturnToToday(this)

    private val sortLock = Mutex()

    suspend fun cycleTasksSort() = sortLock.withLock {
        settingsStore.setTasksWidgetSortMode(settingsStore.tasksWidgetSortMode.first().next())
    }

    fun renderer(zoneId: ZoneId = ZoneId.systemDefault()): KgsWidgetRenderer =
        KgsWidgetRenderer(this, zoneId = zoneId)

    fun monthPageSource(zoneId: ZoneId = ZoneId.systemDefault()): WidgetMonthPageSource =
        WidgetMonthPageSource(appContext, com.kgs.calendar.widget.data.WidgetReads(queries, settingsStore, zoneId), zoneId)
}
