package com.kgs.calendar.ui

import com.kgs.calendar.data.settings.WidgetWeekSpan
import com.kgs.calendar.time.*
import kotlinx.datetime.*
import com.kgs.calendar.data.settings.ReminderPresets
import com.kgs.calendar.data.local.entity.CollectionEntity
import com.kgs.calendar.data.settings.TaskDefaultDates
import com.kgs.calendar.data.settings.AppColorMode
import com.kgs.calendar.data.settings.AppLanguageMode
import com.kgs.calendar.data.settings.AppThemeMode
import com.kgs.calendar.data.settings.SettingsStore
import com.kgs.calendar.data.settings.TaskColorMode
import com.kgs.calendar.data.settings.WidgetColorMode
import com.kgs.calendar.data.settings.WidgetTaskCreateMode
import com.kgs.calendar.data.settings.WidgetTaskDisplayMode
import com.kgs.calendar.data.settings.WidgetTaskSortMode
import com.kgs.calendar.data.settings.WidgetTaskSubtaskDefaultMode
import com.kgs.calendar.data.settings.WidgetThemeMode
import com.kgs.calendar.domain.model.CalendarViewMode
import com.kgs.calendar.domain.model.CalendarWindowLayout
import com.kgs.calendar.domain.model.MultiDayCountBucket
import com.kgs.calendar.domain.model.coerceMultiDayCount
import com.kgs.calendar.domain.model.startOfWeek
import com.kgs.calendar.widget.KgsWidgetKind
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** App, editor-default and widget settings mutations, including their widget/reminder refreshes. */
class SettingsActions constructor(
    private val scope: CoroutineScope,
    private val settingsStore: SettingsStore,
    widgetRefresher: WidgetRefresher,
    private val reminderRescheduler: ReminderRescheduler,
    private val message: MutableStateFlow<String?>,
    private val currentState: () -> CalendarUiState,
    private val windowLayout: () -> CalendarWindowLayout,
    private val publishedFirstDayOfWeek: Flow<DayOfWeek>,
    private val selectDate: (LocalDate) -> Unit,
) {
    private val manualRefresh = widgetRefresher.takeUnless { it.observesSettings }

    fun configureFocus(hrefs: Set<String>, activate: Boolean) {
        scope.launch { settingsStore.configureFocus(hrefs, activate) }
    }
    fun toggleFocus() { scope.launch { settingsStore.toggleFocus() } }
    fun setPriorityLabels(enabled: Boolean) { scope.launch { settingsStore.setPriorityLabels(enabled) } }
    fun setHideCreate(enabled: Boolean) { scope.launch { settingsStore.setHideCreate(enabled) } }
    fun setTabletPanes(landscape: Boolean, panes: com.kgs.calendar.data.settings.TabletPanes) {
        scope.launch { settingsStore.setTabletPanes(landscape, panes) }
    }
    fun setSidebarOrder(keys: List<String>) { scope.launch { settingsStore.setSidebarOrder(keys) } }

    fun setThemeMode(mode: AppThemeMode) {
        scope.launch {
            settingsStore.setThemeMode(mode)
            manualRefresh?.updateAll()
        }
    }

    fun setColorMode(mode: AppColorMode) {
        scope.launch {
            settingsStore.setColorMode(mode)
            manualRefresh?.updateAll()
        }
    }

    fun setWidgetThemeMode(kind: KgsWidgetKind, mode: WidgetThemeMode) {
        scope.launch {
            when (kind) {
                KgsWidgetKind.Month -> settingsStore.setMonthWidgetThemeMode(mode)
                KgsWidgetKind.Agenda -> settingsStore.setAgendaWidgetThemeMode(mode)
                KgsWidgetKind.Tasks -> settingsStore.setTasksWidgetThemeMode(mode)
                KgsWidgetKind.Day -> settingsStore.setDayWidgetThemeMode(mode)
                KgsWidgetKind.Multi -> settingsStore.setMultiWidgetThemeMode(mode)
            }
            manualRefresh?.update(kind, forceFullDayUpdate = kind == KgsWidgetKind.Day)
        }
    }

    fun setWidgetColorMode(kind: KgsWidgetKind, mode: WidgetColorMode) {
        scope.launch {
            when (kind) {
                KgsWidgetKind.Month -> settingsStore.setMonthWidgetColorMode(mode)
                KgsWidgetKind.Agenda -> settingsStore.setAgendaWidgetColorMode(mode)
                KgsWidgetKind.Tasks -> settingsStore.setTasksWidgetColorMode(mode)
                KgsWidgetKind.Day -> settingsStore.setDayWidgetColorMode(mode)
                KgsWidgetKind.Multi -> settingsStore.setMultiWidgetColorMode(mode)
            }
            manualRefresh?.update(kind, forceFullDayUpdate = kind == KgsWidgetKind.Day)
        }
    }

    fun setMonthWeekSpan(span: WidgetWeekSpan) {
        scope.launch {
            settingsStore.setMonthWeekSpan(span)
            manualRefresh?.update(KgsWidgetKind.Month)
        }
    }

    fun setMultiWeekSpan(span: WidgetWeekSpan) {
        scope.launch {
            settingsStore.setMultiWeekSpan(span)
            manualRefresh?.update(KgsWidgetKind.Multi)
        }
    }

    fun setMultiWidgetMonthPercent(monthPercent: Int) {
        scope.launch {
            settingsStore.setMultiWidgetMonthPercent(monthPercent)
            manualRefresh?.update(KgsWidgetKind.Multi)
        }
    }

    fun setTasksWidgetDisplayMode(mode: WidgetTaskDisplayMode) {
        scope.launch {
            settingsStore.setTasksWidgetDisplayMode(mode)
            manualRefresh?.update(KgsWidgetKind.Tasks)
        }
    }

    fun setTasksWidgetIncludeOverdue(include: Boolean) {
        scope.launch {
            settingsStore.setTasksWidgetIncludeOverdue(include)
            manualRefresh?.update(KgsWidgetKind.Tasks)
        }
    }

    fun setTasksWidgetSortMode(mode: WidgetTaskSortMode) {
        scope.launch {
            settingsStore.setTasksWidgetSortMode(mode)
            manualRefresh?.update(KgsWidgetKind.Tasks)
        }
    }

    fun setTasksWidgetCreateMode(mode: WidgetTaskCreateMode) {
        scope.launch {
            settingsStore.setTasksWidgetCreateMode(mode)
            manualRefresh?.update(KgsWidgetKind.Tasks)
        }
    }

    fun setTasksWidgetSubtaskDefaultMode(mode: WidgetTaskSubtaskDefaultMode) {
        scope.launch {
            settingsStore.setTasksWidgetSubtaskDefaultMode(mode)
            manualRefresh?.update(KgsWidgetKind.Tasks)
        }
    }

    fun setDayWidgetScalePercent(scalePercent: Int) {
        scope.launch {
            settingsStore.setDayWidgetScalePercent(scalePercent)
            manualRefresh?.update(KgsWidgetKind.Day, forceFullDayUpdate = true)
        }
    }

    fun setDayWidgetStartHour(startHour: Int) {
        scope.launch {
            settingsStore.setDayWidgetStartHour(startHour)
            manualRefresh?.update(KgsWidgetKind.Day, forceFullDayUpdate = true)
        }
    }

    fun setDayWidgetStartAtCurrentHour(enabled: Boolean) {
        scope.launch {
            settingsStore.setDayWidgetStartAtCurrentHour(enabled)
            manualRefresh?.update(KgsWidgetKind.Day, forceFullDayUpdate = true)
        }
    }

    fun setLanguageMode(mode: AppLanguageMode) {
        scope.launch { settingsStore.setLanguageMode(mode) }
    }

    fun setTaskColorMode(mode: TaskColorMode) {
        scope.launch {
            settingsStore.setTaskColorMode(mode)
            manualRefresh?.updateAll()
        }
    }

    fun setFocusTitleOnCreate(enabled: Boolean) {
        scope.launch { settingsStore.setFocusTitleOnCreate(enabled) }
    }

    fun setFirstDayOfWeek(dayOfWeek: DayOfWeek) {
        scope.launch {
            applyFirstDayOfWeekChange(
                dayOfWeek = dayOfWeek,
                activeWeekDate = {
                    currentState().takeIf {
                        it.weekViewEnabled && it.selectedView == CalendarViewMode.ThreeDay
                    }?.selectedDate
                },
                persistFirstDayOfWeek = settingsStore::setFirstDayOfWeek,
                publishedFirstDayOfWeek = publishedFirstDayOfWeek,
                selectDate = selectDate,
            )
        }
    }

    fun setShowCompletedTasksInCalendar(show: Boolean) {
        scope.launch { settingsStore.setShowCompletedTasksInCalendar(show) }
    }

    fun setShowCalendarWeeks(show: Boolean) {
        scope.launch { settingsStore.setShowCalendarWeeks(show) }
    }

    fun setPriorityAnimationsEnabled(enabled: Boolean) {
        scope.launch {
            settingsStore.setPriorityAnimationsEnabled(enabled)
            manualRefresh?.update(KgsWidgetKind.Tasks)
        }
    }

    fun setOverdueSummaryPriorityAnimationEnabled(enabled: Boolean) {
        scope.launch {
            settingsStore.setOverdueSummaryPriorityAnimationEnabled(enabled)
        }
    }

    fun setSubtasksExpandedByDefault(expanded: Boolean) {
        scope.launch {
            settingsStore.setSubtasksExpandedByDefault(expanded)
            manualRefresh?.update(KgsWidgetKind.Tasks)
        }
    }

    fun setAutoLoadMapPreviews(enabled: Boolean) {
        scope.launch { settingsStore.setAutoLoadMapPreviews(enabled) }
    }

    fun setProMode(enabled: Boolean) {
        scope.launch { settingsStore.setProMode(enabled) }
    }

    fun setHapticFeedbackEnabled(enabled: Boolean) {
        scope.launch { settingsStore.setHapticFeedbackEnabled(enabled) }
    }

    fun setMaxVisibleAllDayItems(maxItems: Int) {
        scope.launch { settingsStore.setMaxVisibleAllDayItems(maxItems) }
    }

    /** Changes the Multiple days count of the current window's size class and orientation. */
    fun setMultiDayCount(count: Int) {
        setMultiDayCount(windowLayout().multiDayCountBucket, count)
    }

    fun setMultiDayCount(bucket: MultiDayCountBucket, count: Int) {
        when (bucket) {
            MultiDayCountBucket.Portrait -> setPortraitMultiDayCount(count)
            MultiDayCountBucket.Landscape -> setLandscapeMultiDayCount(count)
            MultiDayCountBucket.LargePortrait ->
                scope.launch { settingsStore.setLargePortraitMultiDayCount(count.coerceMultiDayCount()) }
            MultiDayCountBucket.LargeLandscape ->
                scope.launch { settingsStore.setLargeLandscapeMultiDayCount(count.coerceMultiDayCount()) }
        }
    }

    fun setPortraitMultiDayCount(count: Int) {
        scope.launch { settingsStore.setPortraitMultiDayCount(count.coerceMultiDayCount()) }
    }

    fun setLandscapeMultiDayCount(count: Int) {
        scope.launch { settingsStore.setLandscapeMultiDayCount(count.coerceMultiDayCount()) }
    }

    fun setTimelineHourHeight(isLandscape: Boolean, hourHeightDp: Float) {
        scope.launch {
            if (isLandscape) {
                settingsStore.setLandscapeTimelineHourHeightDp(hourHeightDp)
            } else {
                settingsStore.setPortraitTimelineHourHeightDp(hourHeightDp)
            }
        }
    }

    fun setSyncIntervalMinutes(minutes: Int) {
        scope.launch { settingsStore.setSyncIntervalMinutes(minutes) }
    }

    fun setLandscapeTimelineCompact(compact: Boolean) {
        scope.launch { settingsStore.setLandscapeTimelineCompact(compact) }
    }

    fun setWeekViewEnabled(enabled: Boolean) {
        val state = currentState()
        if (enabled && state.selectedView == CalendarViewMode.ThreeDay) {
            selectDate(state.selectedDate.startOfWeek(state.firstDayOfWeek))
        }
        scope.launch { settingsStore.setWeekViewEnabled(enabled) }
    }

    fun setFullWeekSwipeEnabled(enabled: Boolean) {
        val state = currentState()
        if (enabled && state.weekViewEnabled && state.selectedView == CalendarViewMode.ThreeDay) {
            selectDate(state.selectedDate.startOfWeek(state.firstDayOfWeek))
        }
        scope.launch { settingsStore.setFullWeekSwipeEnabled(enabled) }
    }

    fun setMultiDaySidebarControlsEnabled(enabled: Boolean) {
        scope.launch { settingsStore.setMultiDaySidebarControlsEnabled(enabled) }
    }

    fun setReminderPresets(presets: ReminderPresets) {
        scope.launch { settingsStore.setReminderPresets(presets) }
    }

    fun setDefaultEventDurationMinutes(minutes: Int) {
        scope.launch { settingsStore.setDefaultEventDurationMinutes(minutes) }
    }

    fun setDefaultTaskDates(dates: TaskDefaultDates) {
        scope.launch { settingsStore.setDefaultTaskDates(dates) }
    }

    fun setDefaultTaskHasTime(hasTime: Boolean) {
        scope.launch { settingsStore.setDefaultTaskHasTime(hasTime) }
    }

    fun setDefaultEventReminderMinutes(reminders: Set<Int>) {
        scope.launch { settingsStore.setDefaultEventReminderMinutes(reminders) }
    }

    fun setDefaultTaskReminderMinutes(reminders: Set<Int>) {
        scope.launch { settingsStore.setDefaultTaskReminderMinutes(reminders) }
    }

    fun setTaskStartNotificationsEnabled(enabled: Boolean) {
        updateNotificationSetting { settingsStore.setTaskStartNotificationsEnabled(enabled) }
    }

    fun setTaskEndNotificationsEnabled(enabled: Boolean) {
        updateNotificationSetting { settingsStore.setTaskEndNotificationsEnabled(enabled) }
    }

    fun setEventStartNotificationsEnabled(enabled: Boolean) {
        updateNotificationSetting { settingsStore.setEventStartNotificationsEnabled(enabled) }
    }

    fun setEventEndNotificationsEnabled(enabled: Boolean) {
        updateNotificationSetting { settingsStore.setEventEndNotificationsEnabled(enabled) }
    }

    fun setDefaultEventCollectionHref(href: String?) {
        scope.launch { settingsStore.setDefaultEventCollectionHref(href) }
    }

    fun setDefaultTaskCollectionHref(href: String?) {
        scope.launch { settingsStore.setDefaultTaskCollectionHref(href) }
    }

    fun setEventFieldOrder(order: List<String>) {
        scope.launch { settingsStore.setEventFieldOrder(order) }
    }

    fun setTaskFieldOrder(order: List<String>) {
        scope.launch { settingsStore.setTaskFieldOrder(order) }
    }

    fun setCollectionVisibleInViews(href: String, visible: Boolean) {
        updateCollectionVisibility { settingsStore.setCollectionHiddenInViews(href, hidden = !visible) }
    }

    fun setCollectionEventsVisible(href: String, visible: Boolean) {
        updateCollectionVisibility { settingsStore.setCollectionEventsHidden(href, hidden = !visible) }
    }

    fun setCollectionTasksVisible(href: String, visible: Boolean) {
        updateCollectionVisibility { settingsStore.setCollectionTasksHidden(href, hidden = !visible) }
    }

    /** Whether the categories used in [collection] join the user's own category suggestions. */
    fun setCollectionCategorySync(collection: CollectionEntity, synced: Boolean) {
        scope.launch { settingsStore.setCategorySync(collection, synced) }
    }

    /** Hidden items never notify, so every visibility change replaces the planned reminders at once. */
    private fun updateCollectionVisibility(block: suspend () -> Unit) {
        scope.launch {
            block()
            runCatching { reminderRescheduler.reschedule() }
        }
    }

    val whatsNewPending = settingsStore.whatsNewPending

    fun dismissWhatsNew() {
        scope.launch { settingsStore.dismissWhatsNew() }
    }

    fun completeWelcome() {
        scope.launch { settingsStore.setWelcomeCompleted(true) }
    }

    private fun updateNotificationSetting(block: suspend () -> Unit) {
        scope.launch {
            runCatching {
                block()
                reminderRescheduler.reschedule()
                message.value = null
            }.onFailure {
                message.value = it.message ?: "Could not update notifications."
            }
        }
    }
}
