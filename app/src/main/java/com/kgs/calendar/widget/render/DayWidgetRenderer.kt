package com.kgs.calendar.widget.render

import com.kgs.calendar.time.*
import kotlinx.datetime.*
import com.kgs.calendar.ui.time.dayMonthFormatter
import android.content.Context
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.RemoteViews
import com.kgs.calendar.R
import com.kgs.calendar.data.settings.WidgetTaskCreateMode
import com.kgs.calendar.widget.KgsWidgetKind
import com.kgs.calendar.widget.WIDGET_DAY_LIST_SIDE_BLEED_DP
import com.kgs.calendar.widget.WIDGET_DAY_ROOT_PADDING_DP
import com.kgs.calendar.widget.WidgetLog
import com.kgs.calendar.widget.bitmap.dayTimelineBitmap
import com.kgs.calendar.widget.bitmap.widgetTodayDateIconBitmap
import com.kgs.calendar.widget.dpToPx
import com.kgs.calendar.widget.model.PreparedDayWidgetRender
import com.kgs.calendar.widget.model.WidgetDayGridRow
import com.kgs.calendar.widget.model.dayGridContentWidthDp
import com.kgs.calendar.widget.model.firstVisibleDayHour
import com.kgs.calendar.widget.model.shouldHideWidgetTitle
import com.kgs.calendar.widget.withWidgetLocale
import com.kgs.calendar.time.ZoneId

internal class DayWidgetRenderer(
    private val context: Context,
    private val zoneId: ZoneId,
) {
    private val packageName = context.packageName
    private val intents = WidgetPendingIntents(context)

    fun renderDayWidget(
        prepared: PreparedDayWidgetRender,
    ): RemoteViews {
        val appWidgetId = prepared.appWidgetId
        val settings = prepared.settings
        val textContext = context.withWidgetLocale(settings.locale)
        val palette = prepared.palette
        val today = prepared.today
        val day = prepared.day
        val size = prepared.size
        val timeline = prepared.timeline
        val contentWidthDp = size.dayGridContentWidthDp()
        val gridRows = prepared.gridRows
        val views = RemoteViews(packageName, R.layout.widget_day_calendar)
        val contentPadding = context.dpToPx(WIDGET_DAY_ROOT_PADDING_DP)
        views.widgetBackground(R.id.widget_root, palette, palette.rootBackgroundRes)
        views.widgetBackground(R.id.widget_header, palette, palette.rootBackgroundRes)
        views.widgetBackground(R.id.widget_day_header_compact, palette, palette.rootBackgroundRes)
        views.setViewPadding(R.id.widget_content, contentPadding, contentPadding, contentPadding, 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            views.setViewLayoutMargin(R.id.widget_day_list_viewport, RemoteViews.MARGIN_BOTTOM, 0f, TypedValue.COMPLEX_UNIT_DIP)
        }
        val dayTitle = day.format(dayMonthFormatter(settings.locale, weekday = "EEE"))
        val hideDayTitle = shouldHideWidgetTitle(size.widthDp, dayTitle, reservedDp = 174f, textSp = 16f)
        views.setViewVisibility(R.id.widget_header, if (hideDayTitle) View.GONE else View.VISIBLE)
        views.setViewVisibility(R.id.widget_day_header_compact, if (hideDayTitle) View.VISIBLE else View.GONE)
        views.setTextViewText(R.id.widget_title, dayTitle)
        views.widgetTextColor(R.id.widget_title, palette, palette.text)
        views.setViewVisibility(R.id.widget_title, View.VISIBLE)
        views.setInt(R.id.widget_header, "setGravity", Gravity.CENTER_VERTICAL)
        views.setImageViewBitmap(R.id.widget_day_today, widgetTodayDateIconBitmap(context, palette.onAccent, today.dayOfMonth))
        views.setImageViewBitmap(R.id.widget_day_today_compact, widgetTodayDateIconBitmap(context, palette.onAccent, today.dayOfMonth))
        views.widgetBackground(R.id.widget_day_today, palette, palette.badgeBackgroundRes)
        views.widgetBackground(R.id.widget_day_today_compact, palette, palette.badgeBackgroundRes)
        val todayVisibility = if (day == today) View.GONE else View.VISIBLE
        views.setViewVisibility(R.id.widget_day_today, todayVisibility)
        views.setViewVisibility(R.id.widget_day_today_compact, todayVisibility)
        views.setOnClickPendingIntent(R.id.widget_day_today, intents.dayTodayPendingIntent(appWidgetId))
        views.setOnClickPendingIntent(R.id.widget_day_today_compact, intents.dayTodayPendingIntent(appWidgetId))
        views.setTextViewText(R.id.widget_badge, "+")
        views.setTextViewText(R.id.widget_badge_compact, "+")
        views.setTextViewTextSize(R.id.widget_badge, TypedValue.COMPLEX_UNIT_SP, 17f)
        views.setTextViewTextSize(R.id.widget_badge_compact, TypedValue.COMPLEX_UNIT_SP, 17f)
        views.widgetTextColor(R.id.widget_badge, palette, palette.onAccent)
        views.widgetTextColor(R.id.widget_badge_compact, palette, palette.onAccent)
        views.widgetBackground(R.id.widget_badge, palette, palette.badgeBackgroundRes)
        views.widgetBackground(R.id.widget_badge_compact, palette, palette.badgeBackgroundRes)
        val createTaskIntent = intents.createTaskPendingIntent(appWidgetId, day, WidgetTaskCreateMode.Today)
        views.setOnClickPendingIntent(R.id.widget_badge, createTaskIntent)
        views.setOnClickPendingIntent(R.id.widget_badge_compact, createTaskIntent)
        views.setTextViewText(R.id.widget_month_prev, "\u2039")
        views.setTextViewText(R.id.widget_month_next, "\u203A")
        views.setTextViewText(R.id.widget_month_prev_compact, "\u2039")
        views.setTextViewText(R.id.widget_month_next_compact, "\u203A")
        views.widgetTextColor(R.id.widget_month_prev, palette, palette.accent)
        views.widgetTextColor(R.id.widget_month_next, palette, palette.accent)
        views.widgetTextColor(R.id.widget_month_prev_compact, palette, palette.accent)
        views.widgetTextColor(R.id.widget_month_next_compact, palette, palette.accent)
        val previousDayIntent = intents.dayNavigationPendingIntent(appWidgetId, previous = true)
        val nextDayIntent = intents.dayNavigationPendingIntent(appWidgetId, previous = false)
        views.setOnClickPendingIntent(R.id.widget_month_prev, previousDayIntent)
        views.setOnClickPendingIntent(R.id.widget_month_prev_compact, previousDayIntent)
        views.setOnClickPendingIntent(R.id.widget_month_next, nextDayIntent)
        views.setOnClickPendingIntent(R.id.widget_month_next_compact, nextDayIntent)
        val openApp = intents.openMainAppPendingIntent(appWidgetId)
        views.setOnClickPendingIntent(R.id.widget_root, openApp)
        views.setOnClickPendingIntent(R.id.widget_content, openApp)
        views.setOnClickPendingIntent(R.id.widget_title, openApp)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            views.setViewVisibility(R.id.widget_day_bitmap_viewport, View.GONE)
            views.setViewVisibility(R.id.widget_day_list_viewport, View.VISIBLE)
            views.setViewVisibility(R.id.widget_list, View.VISIBLE)
            if (timeline.allDayItems.isNotEmpty()) {
                views.setViewVisibility(R.id.widget_day_all_day_section, View.VISIBLE)
                WidgetDayGridRow(
                    day = timeline.day,
                    hour = null,
                    allDayItems = timeline.allDayItems,
                    priorityAnimationsEnabled = settings.priorityAnimationsEnabled,
                    maxVisibleAllDayItems = settings.maxVisibleAllDayItems,
                    allDayExpanded = prepared.allDayExpanded,
                ).bindAllDay(
                    target = views,
                    context = textContext,
                    packageName = packageName,
                    palette = palette,
                    widthDp = contentWidthDp,
                    appWidgetId = appWidgetId,
                )
            } else {
                views.setViewVisibility(R.id.widget_day_all_day_section, View.GONE)
                views.removeAllViews(R.id.widget_day_all_day_overlay)
            }
            views.setPendingIntentTemplate(R.id.widget_list, intents.collectionClickPendingIntent(KgsWidgetKind.Day, appWidgetId))
            views.bindDirectDayGridItems(
                context = textContext,
                packageName = packageName,
                palette = palette,
                rows = gridRows,
                widthDp = contentWidthDp + WIDGET_DAY_LIST_SIDE_BLEED_DP * 2f,
                appWidgetId = appWidgetId,
            )
            if (prepared.startsAtTop) views.setScrollPosition(R.id.widget_list, 0)
        } else {
            views.setOnClickPendingIntent(R.id.widget_day_timeline_art, openApp)
            views.setViewVisibility(R.id.widget_day_all_day_section, View.GONE)
            views.setViewVisibility(R.id.widget_day_bitmap_viewport, View.VISIBLE)
            views.widgetBackground(R.id.widget_day_bitmap_fade, palette, palette.topFadeRes)
            // Hides the whole viewport: it has the same weight as the bitmap and would take half its height.
            views.setViewVisibility(R.id.widget_day_list_viewport, View.GONE)
            val firstVisibleHour = settings.firstVisibleDayHour(day, today, LocalTime.now(zoneId))
            views.setImageViewBitmap(
                R.id.widget_day_timeline_art,
                dayTimelineBitmap(context, zoneId, size, palette, timeline, firstVisibleHour),
            )
        }
        views.bindCollectionBottomFade(palette, visible = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
        views.setViewVisibility(R.id.widget_empty, View.GONE)
        views.setViewVisibility(R.id.widget_month_section, View.GONE)
        WidgetLog.d(context, "Day widget $appWidgetId size=${size.widthDp}x${size.heightDp} date=$day timed=${timeline.timedItems.size} allDay=${timeline.allDayItems.size}")
        return views
    }
}
