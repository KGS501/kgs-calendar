package com.kgs.calendar.widget.render

import com.kgs.calendar.time.*
import kotlinx.datetime.*
import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import com.kgs.calendar.R
import com.kgs.calendar.data.settings.WidgetTaskSortMode
import com.kgs.calendar.widget.dpToPx
import com.kgs.calendar.widget.model.widgetLabel
import kotlinx.datetime.LocalDate

internal fun RemoteViews.bindTasksSortButtonState(
    context: Context,
    appWidgetId: Int,
    mode: WidgetTaskSortMode,
    widthDp: Float,
    iconOnly: Boolean = false,
) {
    setDisplayedChild(R.id.widget_sort_label_flipper, mode.ordinal)
    setViewVisibility(R.id.widget_sort_label_flipper, if (iconOnly) View.GONE else View.VISIBLE)
    setContentDescription(R.id.widget_sort, mode.widgetLabel(context))
    // The icon keeps its margin towards the label, so uneven padding centres it.
    setViewPadding(
        R.id.widget_sort,
        context.dpToPx(if (iconOnly) 9 else 13),
        0,
        context.dpToPx(if (iconOnly) 4 else 13),
        0,
    )
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        setViewLayoutWidth(R.id.widget_sort, if (iconOnly) SortIconButtonWidthDp else widthDp, TypedValue.COMPLEX_UNIT_DIP)
    }
    val sortPendingIntent = WidgetPendingIntents(context).tasksSortPendingIntent(appWidgetId)
    setOnClickPendingIntent(R.id.widget_sort, sortPendingIntent)
    setOnClickPendingIntent(R.id.widget_sort_icon, sortPendingIntent)
    setOnClickPendingIntent(R.id.widget_sort_label_flipper, sortPendingIntent)
    setOnClickPendingIntent(R.id.widget_sort_label_date, sortPendingIntent)
    setOnClickPendingIntent(R.id.widget_sort_label_priority, sortPendingIntent)
    setOnClickPendingIntent(R.id.widget_sort_label_status, sortPendingIntent)
}

private const val SortIconButtonWidthDp = 35f

/** Whether the header, without its title, is too narrow for a sort button of [buttonWidthDp] beside the "+". */
internal fun tasksSortNeedsIconOnly(widgetWidthDp: Int, buttonWidthDp: Float): Boolean =
    widgetWidthDp < 12f + buttonWidthDp + 8f + 34f + 12f

internal fun WidgetTaskSortMode.widgetButtonWidthDp(context: Context): Float {
    val density = context.resources.displayMetrics.density.coerceAtLeast(1f)
    val textSizePx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 12f, context.resources.displayMetrics)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = textSizePx
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    val labelWidthDp = paint.measureText(widgetLabel(context)) / density
    return (13f + 17f + 5f + labelWidthDp + 13f + 8f).coerceAtLeast(70f)
}
