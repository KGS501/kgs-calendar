package com.kgs.calendar.widget.state

import com.kgs.calendar.data.settings.WidgetWeekSpan
import com.kgs.calendar.time.*
import kotlinx.datetime.*
import android.content.Context
import android.content.SharedPreferences
import com.kgs.calendar.widget.model.MonthCommand
import com.kgs.calendar.widget.model.MonthNavSnapshot
import com.kgs.calendar.widget.model.MonthNavStorage
import com.kgs.calendar.widget.model.MonthNavSynchronizationDomain
import com.kgs.calendar.widget.model.WidgetMonthNavigation
import java.time.Clock
import java.util.concurrent.ConcurrentHashMap
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth

internal class WidgetMonthState(private val context: Context) {
    private val synchronization = MonthNavSynchronizationDomain()

    fun apply(
        appWidgetId: Int,
        command: MonthCommand,
        clock: Clock = Clock.systemDefaultZone(),
        span: WidgetWeekSpan = WidgetWeekSpan.FullMonth,
    ): MonthNavSnapshot =
        WidgetMonthNavigation(PreferencesMonthNavStorage(preferences()), clock)
            .navigate(appWidgetId, command, span)

    fun isCurrent(snapshot: MonthNavSnapshot): Boolean =
        WidgetMonthNavigation(
            storage = PreferencesMonthNavStorage(preferences()),
            clock = Clock.systemDefaultZone(),
        ).isCurrent(snapshot)

    fun applyIfCurrent(
        snapshot: MonthNavSnapshot,
        block: () -> Unit,
    ): Boolean =
        WidgetMonthNavigation(
            storage = PreferencesMonthNavStorage(preferences()),
            clock = Clock.systemDefaultZone(),
        ).applyIfCurrent(snapshot, block)

    fun applyIfRevisionCurrent(
        appWidgetId: Int,
        revision: Long,
        block: () -> Unit,
    ): Boolean =
        WidgetMonthNavigation(
            storage = PreferencesMonthNavStorage(preferences()),
            clock = Clock.systemDefaultZone(),
        ).applyIfRevisionCurrent(appWidgetId, revision, block)

    fun snapshot(appWidgetId: Int): MonthNavSnapshot? = PreferencesMonthNavStorage(preferences()).read(appWidgetId)

    fun month(appWidgetId: Int, fallback: YearMonth): YearMonth = snapshot(appWidgetId)?.month ?: fallback

    fun revision(appWidgetId: Int): Long =
        PreferencesMonthNavStorage(preferences()).read(appWidgetId)?.revision ?: 0L

    /** The widgets that were paged away from today. */
    fun away(): Set<Int> = preferences().idsWith(MONTH_PREFIX)

    fun clear(appWidgetId: Int) {
        synchronization.withWidgetLock(appWidgetId) {
            preferences().edit()
                .remove("$MONTH_PREFIX$appWidgetId")
                .remove("$WEEK_ANCHOR_PREFIX$appWidgetId")
                .remove("$PAGE_PREFIX$appWidgetId")
                .remove("$DIRECTION_PREFIX$appWidgetId")
                .remove("$REVISION_PREFIX$appWidgetId")
                .remove("$OLD_MONTH_PREFIX$appWidgetId")
                .remove("$OLD_WEEK_ANCHOR_PREFIX$appWidgetId")
                .commit()
        }
    }

    private fun preferences(): SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private companion object {
        const val PREFS_NAME = "kgs_widget_state"
        const val MONTH_PREFIX = "month_away_"
        const val WEEK_ANCHOR_PREFIX = "month_away_week_"

        // Up to version 63 these also held the current month and week, and nobody can tell which ones do. Not read.
        const val OLD_MONTH_PREFIX = "month_"
        const val OLD_WEEK_ANCHOR_PREFIX = "month_week_anchor_"
        const val PAGE_PREFIX = "month_page_"
        const val DIRECTION_PREFIX = "month_direction_"
        const val REVISION_PREFIX = "month_revision_"
    }

    private inner class PreferencesMonthNavStorage(
        private val preferences: SharedPreferences,
    ) : MonthNavStorage {
        override fun update(
            widgetId: Int,
            transform: (MonthNavSnapshot?) -> MonthNavSnapshot,
        ): MonthNavSnapshot = synchronization.withWidgetLock(widgetId) {
            val updated = transform(readLocked(widgetId))
            check(
                preferences.edit()
                    .putString("$MONTH_PREFIX$widgetId", updated.month?.toString())
                    .putString("$WEEK_ANCHOR_PREFIX$widgetId", updated.weekAnchor?.toString())
                    .putInt("$PAGE_PREFIX$widgetId", updated.page.coerceIn(0, 1))
                    .putInt("$DIRECTION_PREFIX$widgetId", updated.direction.coerceIn(-1, 1))
                    .putLong("$REVISION_PREFIX$widgetId", updated.revision)
                    .commit(),
            ) { "Failed to commit month widget navigation state" }
            updated
        }

        override fun read(widgetId: Int): MonthNavSnapshot? = synchronization.withWidgetLock(widgetId) {
            readLocked(widgetId)
        }

        override fun applyIfCurrent(
            snapshot: MonthNavSnapshot,
            block: () -> Unit,
        ): Boolean = synchronization.withWidgetLock(snapshot.widgetId) {
            if (readLocked(snapshot.widgetId)?.revision != snapshot.revision) {
                false
            } else {
                block()
                true
            }
        }

        override fun applyIfRevisionCurrent(
            widgetId: Int,
            revision: Long,
            block: () -> Unit,
        ): Boolean = synchronization.withWidgetLock(widgetId) {
            if ((readLocked(widgetId)?.revision ?: 0L) != revision) {
                false
            } else {
                block()
                true
            }
        }

        private fun readLocked(widgetId: Int): MonthNavSnapshot? {
            if (!preferences.contains("$REVISION_PREFIX$widgetId")) return null
            return MonthNavSnapshot(
                widgetId = widgetId,
                month = preferences.getString("$MONTH_PREFIX$widgetId", null)
                    ?.let { runCatching { YearMonth.parse(it) }.getOrNull() },
                weekAnchor = preferences.getString("$WEEK_ANCHOR_PREFIX$widgetId", null)
                    ?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
                page = preferences.getInt("$PAGE_PREFIX$widgetId", 0).coerceIn(0, 1),
                direction = preferences.getInt("$DIRECTION_PREFIX$widgetId", 0).coerceIn(-1, 1),
                revision = preferences.getLong("$REVISION_PREFIX$widgetId", 0L),
            )
        }
    }
}

/** The ids of the widgets that have a value under [prefix]. */
private fun SharedPreferences.idsWith(prefix: String): Set<Int> =
    all.keys.mapNotNullTo(mutableSetOf()) { key -> key.takeIf { it.startsWith(prefix) }?.removePrefix(prefix)?.toIntOrNull() }

internal class WidgetDayState(private val context: Context) {
    private val toStart = ConcurrentHashMap.newKeySet<Int>()

    /** The day the widget was paged to, or the [fallback], today, which is never kept as a date. */
    fun day(appWidgetId: Int, fallback: LocalDate): LocalDate {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString("$DAY_PREFIX$appWidgetId", null)
        return raw?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: fallback
    }

    fun offset(appWidgetId: Int, days: Int, today: LocalDate = LocalDate.now()) {
        val target = day(appWidgetId, today).plusDays(days.toLong())
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString("$DAY_PREFIX$appWidgetId", target.takeUnless { it == today }?.toString())
            .apply()
    }

    /** The widgets that were paged away from today. */
    fun away(): Set<Int> = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).idsWith(DAY_PREFIX)

    /** Whether the hours have to start at the top again. A launcher keeps the place a list was scrolled to. */
    fun startsAtTop(appWidgetId: Int): Boolean = appWidgetId in toStart

    fun markAtTop(appWidgetId: Int) {
        toStart -= appWidgetId
    }

    fun resetToToday(appWidgetId: Int) {
        toStart += appWidgetId
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove("$DAY_PREFIX$appWidgetId")
            .remove("$INITIAL_SCROLL_PREFIX$appWidgetId")
            .apply()
    }

    fun needsInitialScroll(appWidgetId: Int, startHour: Int): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val key = "$INITIAL_SCROLL_PREFIX$appWidgetId"
        val value = startHour.coerceIn(0, 23).toString()
        return prefs.getString(key, null) != value
    }

    fun markInitialScrollApplied(appWidgetId: Int, startHour: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString("$INITIAL_SCROLL_PREFIX$appWidgetId", startHour.coerceIn(0, 23).toString())
            .apply()
    }

    fun requestConfiguredScroll(appWidgetId: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove("$INITIAL_SCROLL_PREFIX$appWidgetId")
            .apply()
    }

    fun isInitialized(appWidgetId: Int): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean("$INITIALIZED_PREFIX$appWidgetId", false)

    fun markInitialized(appWidgetId: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean("$INITIALIZED_PREFIX$appWidgetId", true)
            .apply()
    }

    fun isAllDayExpanded(appWidgetId: Int): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean("$ALL_DAY_EXPANDED_PREFIX$appWidgetId", false)

    fun setAllDayExpanded(appWidgetId: Int, expanded: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean("$ALL_DAY_EXPANDED_PREFIX$appWidgetId", expanded)
            .apply()
    }

    fun clear(appWidgetId: Int) {
        toStart -= appWidgetId
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove("$DAY_PREFIX$appWidgetId")
            .remove("$OLD_DAY_PREFIX$appWidgetId")
            .remove("$INITIAL_SCROLL_PREFIX$appWidgetId")
            .remove("$INITIALIZED_PREFIX$appWidgetId")
            .remove("$ALL_DAY_EXPANDED_PREFIX$appWidgetId")
            .apply()
    }

    private companion object {
        const val PREFS_NAME = "kgs_widget_state"
        const val DAY_PREFIX = "day_away_"

        // Up to version 63 this also held today's date. Not read, as for the months.
        const val OLD_DAY_PREFIX = "day_"
        const val INITIAL_SCROLL_PREFIX = "day_initial_scroll_v10_ordered_"
        const val INITIALIZED_PREFIX = "day_initialized_v14_ordered_"
        const val ALL_DAY_EXPANDED_PREFIX = "day_all_day_expanded_"
    }
}

internal class WidgetTaskExpansionState(private val context: Context) {
    fun isExpanded(appWidgetId: Int, taskResourceHref: String, defaultExpanded: Boolean): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(key(appWidgetId, taskResourceHref), defaultExpanded)

    @Synchronized
    fun toggle(appWidgetId: Int, taskResourceHref: String, defaultExpanded: Boolean) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val key = key(appWidgetId, taskResourceHref)
        prefs.edit()
            .putBoolean(key, !prefs.getBoolean(key, defaultExpanded))
            .apply()
    }

    fun setExpanded(appWidgetId: Int, taskResourceHref: String, expanded: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(key(appWidgetId, taskResourceHref), expanded)
            .apply()
    }

    @Synchronized
    fun clear(appWidgetId: Int) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val editor = prefs.edit()
        prefs.all.keys.filter { it.startsWith("$EXPANDED_PREFIX$appWidgetId:") }.forEach { editor.remove(it) }
        editor.apply()
    }

    private fun key(appWidgetId: Int, taskResourceHref: String): String =
        "$EXPANDED_PREFIX$appWidgetId:${taskResourceHref.hashCode()}"

    private companion object {
        const val PREFS_NAME = "kgs_widget_state"
        const val EXPANDED_PREFIX = "task_expanded_"
    }
}
