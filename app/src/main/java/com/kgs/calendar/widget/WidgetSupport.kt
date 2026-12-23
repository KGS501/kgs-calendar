package com.kgs.calendar.widget

import android.content.Context
import android.content.res.Configuration
import com.kgs.calendar.data.settings.AppLanguageMode
import java.util.Locale
import kotlin.math.roundToInt

internal const val TAG = "KgsWidget"
internal const val EXTRA_WIDGET_SOURCE = "kgs_widget_source"
internal const val EXTRA_WIDGET_KIND = "kgs_widget_kind"
internal const val EXTRA_WIDGET_DATE = "kgs_widget_date"
internal const val EXTRA_WIDGET_ACTION = "kgs_widget_action"
internal const val EXTRA_WIDGET_TASK_UID = "kgs_widget_task_uid"
internal const val EXTRA_WIDGET_EVENT_UID = "kgs_widget_event_uid"
internal const val EXTRA_WIDGET_OCCURRENCE_MILLIS = "kgs_widget_occurrence_millis"
internal const val EXTRA_WIDGET_TASK_CREATE_MODE = "kgs_widget_task_create_mode"
internal const val WIDGET_ACTION_CREATE_EVENT = "create_event"
internal const val WIDGET_ACTION_CREATE_TASK = "create_task"
internal const val WIDGET_ACTION_OPEN_TASK = "open_task"
internal const val WIDGET_ACTION_OPEN_EVENT = "open_event"
internal const val WIDGET_TASK_CREATE_UNPLANNED = "Unplanned"
internal const val EXTRA_COLLECTION_ACTION = "kgs_widget_collection_action"
internal const val COLLECTION_ACTION_OPEN = "open"
internal const val COLLECTION_ACTION_TOGGLE_TASK = "toggle_task"
internal const val COLLECTION_ACTION_TOGGLE_SUBTASKS = "toggle_subtasks"
internal const val WIDGET_MONTH_DOT_SIZE_DP = 3.5f
internal const val WIDGET_MONTH_SPAN_FADE_WIDTH_DP = 14f
internal const val WIDGET_MONTH_SPAN_FADE_TEXT_INSET_DP = 3f
internal const val WIDGET_MONTH_RESIZE_DEBOUNCE_MS = 320L
internal const val WIDGET_MULTI_CONTENT_PADDING_DP = 12
internal const val WIDGET_MONTH_RENDER_SIGNATURE_VERSION = 42
internal const val WIDGET_DAY_START_HOUR = 0
internal const val WIDGET_DAY_END_HOUR = 23
internal const val WIDGET_DAY_ROOT_PADDING_DP = 12
internal const val WIDGET_DAY_LIST_SIDE_BLEED_DP = 0f
internal const val WIDGET_DAY_ROW_SIDE_INSET_DP = 0f
internal const val WIDGET_DAY_HEADER_HEIGHT_DP = 38
internal const val WIDGET_DAY_TIMELINE_TOP_MARGIN_DP = 6
// Nothing clips a widget to its round corners before Android 12: these keep the bitmap out of them.
internal const val WIDGET_DAY_BITMAP_BOTTOM_MARGIN_DP = 10
internal const val WIDGET_DAY_BITMAP_RIGHT_INSET_DP = 4f
internal const val WIDGET_DAY_HOUR_ROW_HEIGHT_DP = 46
internal const val WIDGET_DAY_ALL_DAY_CARD_HEIGHT_DP = 24
internal const val WIDGET_DAY_ALL_DAY_TOP_PADDING_DP = 7f
internal const val WIDGET_DAY_ALL_DAY_LANE_STRIDE_DP = 29f
internal const val WIDGET_DAY_TIME_COLUMN_WIDTH_DP = 30f
internal const val WIDGET_DAY_GRID_GAP_DP = 0f
internal const val WIDGET_DAY_CARD_MIN_TOUCH_HEIGHT_DP = 22f
internal const val WIDGET_DAY_BOUNDARY_ROW_HEIGHT_DP = 18f
internal const val WIDGET_COLLECTION_RENDER_SIGNATURE_VERSION = 18
internal const val WIDGET_TASK_MAX_DEPTH = 5
internal const val WIDGET_TASK_MIN_CARD_WIDTH_DP = 48f
internal const val WIDGET_COLLECTION_VIEW_TYPE_COUNT = 10
internal const val WIDGET_AGENDA_MAX_ROWS = 60

internal fun AppLanguageMode.toLocale(context: Context): Locale =
    localeTag?.let(Locale::forLanguageTag) ?: context.resources.configuration.locales[0] ?: Locale.getDefault()

internal fun Context.withWidgetLocale(locale: Locale): Context {
    val configuration = Configuration(resources.configuration)
    configuration.setLocale(locale)
    return createConfigurationContext(configuration)
}

internal fun Context.dpToPx(value: Int): Int =
    (value * resources.displayMetrics.density).roundToInt()

internal fun Context.dpToPx(value: Float): Float =
    value * resources.displayMetrics.density
