package com.kgs.calendar.widget.render

import android.content.Context
import android.view.View
import android.widget.RemoteViews
import androidx.core.widget.RemoteViewsCompat
import com.kgs.calendar.R
import com.kgs.calendar.widget.KgsWidgetKind
import com.kgs.calendar.widget.WIDGET_COLLECTION_VIEW_TYPE_COUNT
import com.kgs.calendar.widget.model.WidgetDayGridRow
import com.kgs.calendar.widget.model.WidgetListRow
import com.kgs.calendar.widget.theme.WidgetPalette

// The host clips each adapter item. Reserve the largest visible halo once for the
// whole collection. Only the glow travels vertically, so body gaps stay constant.
internal fun List<WidgetListRow>.collectionGutters(context: Context): Pair<Int, Int>? =
    if (android.animation.ValueAnimator.areAnimatorsEnabled()) {
        asSequence().mapNotNull { it.collectionMotion() }.maxByOrNull { it.scaleY }?.listGutters(context)
    } else null

internal fun RemoteViews.bindDirectCollectionItems(
    context: Context,
    packageName: String,
    palette: WidgetPalette,
    rows: List<WidgetListRow>,
    sourceKind: KgsWidgetKind,
    appWidgetId: Int,
    widthDp: Int = 320,
) {
    val builder = RemoteViewsCompat.RemoteCollectionItems.Builder()
        .setHasStableIds(true)
        .setViewTypeCount(WIDGET_COLLECTION_VIEW_TYPE_COUNT)
    val gutters = rows.collectionGutters(context)
    rows.forEach { row ->
        builder.addItem(row.stableId, row.toRemoteViews(context, packageName, palette, sourceKind, appWidgetId, widthDp, gutters))
    }
    RemoteViewsCompat.setRemoteAdapter(context, this, appWidgetId, R.id.widget_list, builder.build())
}

@androidx.annotation.RequiresApi(31)
internal fun RemoteViews.bindDirectDayGridItems(
    context: Context,
    packageName: String,
    palette: WidgetPalette,
    rows: List<WidgetDayGridRow>,
    widthDp: Float,
    appWidgetId: Int,
) {
    val builder = RemoteViewsCompat.RemoteCollectionItems.Builder()
        .setHasStableIds(true)
        .setViewTypeCount(2)
    rows.forEach { row ->
        builder.addItem(
            row.stableId,
            row.toRemoteViews(
                context = context,
                packageName = packageName,
                palette = palette,
                widthDp = widthDp,
                appWidgetId = appWidgetId,
            ),
        )
    }
    RemoteViewsCompat.setRemoteAdapter(context, this, appWidgetId, R.id.widget_list, builder.build())
}

internal fun RemoteViews.bindCollectionBottomFade(palette: WidgetPalette, visible: Boolean) {
    widgetBackground(R.id.widget_bottom_fade, palette, palette.bottomFadeRes)
    setViewVisibility(R.id.widget_bottom_fade, if (visible) View.VISIBLE else View.GONE)
}
