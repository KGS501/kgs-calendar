package com.kgs.calendar.widget.model

import com.kgs.calendar.widget.KgsWidgetKind
import com.kgs.calendar.widget.theme.WidgetPalette

internal data class WidgetCollectionSnapshot(
    val kind: KgsWidgetKind,
    val appWidgetId: Int,
    val settings: WidgetRenderSettings,
    val palette: WidgetPalette,
    val renderSize: WidgetSize,
    val rows: List<WidgetListRow>,
    val signature: String,
)
