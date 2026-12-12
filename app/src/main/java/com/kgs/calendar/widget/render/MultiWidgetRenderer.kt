package com.kgs.calendar.widget.render

import com.kgs.calendar.time.*
import kotlinx.datetime.*
import android.content.Context
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.RemoteViews
import com.kgs.calendar.R
import com.kgs.calendar.widget.KgsWidgetKind
import com.kgs.calendar.widget.WIDGET_MULTI_CONTENT_PADDING_DP
import com.kgs.calendar.widget.bitmap.widgetTodayDateIconBitmap
import com.kgs.calendar.widget.dpToPx
import com.kgs.calendar.widget.model.PreparedMultiWidgetRender
import com.kgs.calendar.widget.model.emptyText
import com.kgs.calendar.widget.model.shouldHideWidgetTitle
import com.kgs.calendar.widget.withWidgetLocale
import kotlinx.datetime.YearMonth
import com.kgs.calendar.time.ZoneId

internal class MultiWidgetRenderer(
    private val context: Context,
    private val zoneId: ZoneId,
    private val monthPages: WidgetMonthPageBinder,
) {
    private val packageName = context.packageName
    private val intents = WidgetPendingIntents(context)

    fun renderMultiWidget(
        appWidgetId: Int,
        renderData: PreparedMultiWidgetRender,
    ): RemoteViews {
        require(renderData.appWidgetId == appWidgetId)
        val today = renderData.today
        val settings = renderData.settings
        val textContext = context.withWidgetLocale(settings.locale)
        val palette = renderData.palette
        val size = renderData.size
        val contentPaddingDp = WIDGET_MULTI_CONTENT_PADDING_DP
        val monthPanelHeightDp = renderData.monthPanelHeightDp
        val agendaPanelHeightDp = renderData.agendaPanelHeightDp
        val page = renderData.page
        val monthSpec = renderData.monthSpec
        val views = RemoteViews(packageName, R.layout.widget_calendar_multi)
        val contentPadding = context.dpToPx(contentPaddingDp)
        val openApp = intents.openMainAppPendingIntent(appWidgetId)

        views.widgetBackground(R.id.widget_root, palette, palette.rootBackgroundRes)
        views.setViewPadding(R.id.widget_content, contentPadding, contentPadding, contentPadding, 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            views.setViewLayoutHeight(R.id.widget_multi_month_panel, monthPanelHeightDp.toFloat(), TypedValue.COMPLEX_UNIT_DIP)
            views.setViewLayoutHeight(R.id.widget_multi_agenda_panel, agendaPanelHeightDp.toFloat(), TypedValue.COMPLEX_UNIT_DIP)
        }
        views.setOnClickPendingIntent(R.id.widget_root, openApp)

        val multiMonthTitle = page.title(settings.locale)
        val hideMultiMonthTitle = shouldHideWidgetTitle(size.widthDp - contentPaddingDp * 2, multiMonthTitle, reservedDp = 150f, textSp = monthSpec.titleTextSp)
        val showingCurrentMonth = page.month == YearMonth.from(today)
        views.setTextViewText(R.id.widget_multi_month_title, multiMonthTitle)
        views.widgetTextColor(R.id.widget_multi_month_title, palette, palette.text)
        views.setTextViewTextSize(R.id.widget_multi_month_title, TypedValue.COMPLEX_UNIT_SP, monthSpec.titleTextSp)
        views.setViewVisibility(R.id.widget_multi_month_title, if (hideMultiMonthTitle) View.GONE else View.VISIBLE)
        views.setInt(R.id.widget_multi_month_header, "setGravity", if (hideMultiMonthTitle) Gravity.CENTER else Gravity.CENTER_VERTICAL)
        views.setTextViewText(R.id.widget_multi_month_badge, "+")
        views.setTextViewTextSize(R.id.widget_multi_month_badge, TypedValue.COMPLEX_UNIT_SP, 17f)
        views.widgetTextColor(R.id.widget_multi_month_badge, palette, palette.onAccent)
        views.widgetBackground(R.id.widget_multi_month_badge, palette, palette.badgeBackgroundRes)
        views.setOnClickPendingIntent(R.id.widget_multi_month_badge, intents.createEventPendingIntent(appWidgetId, today))
        views.setImageViewBitmap(R.id.widget_day_today, widgetTodayDateIconBitmap(context, palette.onAccent, today.dayOfMonth))
        views.widgetBackground(R.id.widget_day_today, palette, palette.badgeBackgroundRes)
        views.setViewVisibility(R.id.widget_day_today, if (showingCurrentMonth) View.GONE else View.VISIBLE)
        views.setOnClickPendingIntent(R.id.widget_day_today, intents.monthTodayPendingIntent(appWidgetId, targetKind = KgsWidgetKind.Multi))
        views.setTextViewText(R.id.widget_month_prev, "\u2039")
        views.setTextViewText(R.id.widget_month_next, "\u203A")
        views.widgetTextColor(R.id.widget_month_prev, palette, palette.accent)
        views.widgetTextColor(R.id.widget_month_next, palette, palette.accent)
        views.setOnClickPendingIntent(R.id.widget_month_prev, intents.monthNavigationPendingIntent(appWidgetId, previous = true, targetKind = KgsWidgetKind.Multi))
        views.setOnClickPendingIntent(R.id.widget_month_next, intents.monthNavigationPendingIntent(appWidgetId, previous = false, targetKind = KgsWidgetKind.Multi))
        views.setOnClickPendingIntent(
            R.id.widget_multi_month_title,
            intents.openAppPendingIntent(KgsWidgetKind.Month, 66_000 + appWidgetId, page.month.atDay(1)),
        )
        monthPages.bindMonthPage(
            views = views,
            pageContainerId = R.id.widget_month_section,
            page = page,
            settings = settings,
            palette = palette,
            renderSpec = monthSpec,
            appWidgetId = appWidgetId,
        )
        views.setViewVisibility(R.id.widget_month_section, View.VISIBLE)

        views.bindCollectionBottomFade(palette, visible = true)
        views.widgetBackground(R.id.widget_multi_agenda_top_fade, palette, palette.topFadeRes)
        views.setTextViewText(R.id.widget_empty, KgsWidgetKind.Multi.emptyText(textContext))
        views.widgetTextColor(R.id.widget_empty, palette, palette.muted)
        views.setViewVisibility(R.id.widget_empty, View.GONE)
        views.setViewVisibility(R.id.widget_list, View.VISIBLE)
        views.bindDirectCollectionItems(
            context = textContext,
            packageName = packageName,
            palette = palette,
            rows = renderData.collectionSnapshot.rows,
            sourceKind = KgsWidgetKind.Multi,
            appWidgetId = appWidgetId,
        )
        views.setEmptyView(R.id.widget_list, R.id.widget_empty)
        views.setPendingIntentTemplate(R.id.widget_list, intents.collectionClickPendingIntent(KgsWidgetKind.Multi, appWidgetId))
        return views
    }
}
