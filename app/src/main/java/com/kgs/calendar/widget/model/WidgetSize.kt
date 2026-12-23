package com.kgs.calendar.widget.model

import android.appwidget.AppWidgetManager
import android.os.Build
import android.util.SizeF
import android.os.Bundle
import com.kgs.calendar.widget.KgsWidgetKind

internal data class WidgetSize(
    val widthDp: Int,
    val heightDp: Int,
) {
    val compact: Boolean = widthDp < 280 || heightDp < 300

    companion object {
        // The foreground app can rotate independently of the launcher. Only use host dimensions.
        @Suppress("DEPRECATION")
        fun variants(options: Bundle, kind: KgsWidgetKind): List<WidgetSize> {
            if (kind == KgsWidgetKind.Tasks || kind == KgsWidgetKind.Agenda) return emptyList()
            if (Build.VERSION.SDK_INT >= 32) {
                val sizes = options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
                    .orEmpty().filter { it.width >= 1 && it.height >= 1 }
                    .map { WidgetSize(it.width.toInt(), it.height.toInt()) }.distinct()
                // Bound the combined Binder payload on resizable and foldable hosts.
                if (sizes.isNotEmpty()) {
                    val order = compareBy<WidgetSize>({ it.widthDp }, { it.heightDp })
                    return listOf(sizes.minWith(order), sizes.maxWith(order)).distinct()
                }
            }
            return listOf(from(options, kind))
        }

        /** The size in landscape, when it differs from the portrait size that [from] returns. */
        fun landscape(options: Bundle, kind: KgsWidgetKind): WidgetSize? {
            val width = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 0)
            val height = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
            return WidgetSize(width, height).takeIf { width > 0 && height > 0 && it != from(options, kind) }
        }

        fun from(options: Bundle, kind: KgsWidgetKind): WidgetSize {
            val fallback = when (kind) {
                KgsWidgetKind.Month -> 320 to 320
                KgsWidgetKind.Multi -> 320 to 460
                else -> 320 to 180
            }
            val minWidth = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
            val maxWidth = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 0)
            val minHeight = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
            val maxHeight = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0)
            val currentWidth = minWidth.takeIf { it > 0 } ?: maxWidth
            val currentHeight = maxHeight.takeIf { it > 0 } ?: minHeight
            return WidgetSize(
                widthDp = currentWidth.takeIf { it > 0 } ?: fallback.first,
                heightDp = currentHeight.takeIf { it > 0 } ?: fallback.second,
            )
        }
    }
}

internal fun WidgetSize.dayGridContentWidthDp(): Float =
    widthDp.toFloat().coerceAtLeast(96f)

internal fun shouldHideWidgetTitle(
    widthDp: Number,
    title: String,
    reservedDp: Float,
    textSp: Float,
): Boolean {
    val available = (widthDp.toFloat() - reservedDp).coerceAtLeast(0f)
    if (available < 28f) return true
    val estimatedTitleWidth = title.length * textSp * 0.54f
    if (estimatedTitleWidth <= 0f) return false
    return available / estimatedTitleWidth < 0.38f
}
