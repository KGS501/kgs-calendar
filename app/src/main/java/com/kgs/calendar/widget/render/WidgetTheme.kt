package com.kgs.calendar.widget.render

import android.os.Build
import android.widget.RemoteViews
import com.kgs.calendar.R
import com.kgs.calendar.widget.theme.WidgetPalette
import com.kgs.calendar.widget.theme.isDarkColor

// RemoteViews resolves these pairs against the host configuration, including re-inflation
// after a night-mode change while the provider process is absent.
internal fun RemoteViews.widgetTextColor(id: Int, palette: WidgetPalette, value: Int) =
    themedInt(id, "setTextColor", palette, value)

internal fun RemoteViews.widgetBackground(id: Int, palette: WidgetPalette, value: Int) =
    themedInt(id, "setBackgroundResource", palette, value)

/** A colour derived from the palette, e.g. dimmed text, resolved for both night modes. */
internal fun RemoteViews.widgetDerivedColor(id: Int, method: String, palette: WidgetPalette, pick: (WidgetPalette) -> Int) {
    val light = palette.light
    val night = palette.night
    if (Build.VERSION.SDK_INT >= 31 && light != null && night != null) {
        setColorInt(id, method, pick(light), pick(night))
    } else {
        setInt(id, method, pick(palette))
    }
}

private fun RemoteViews.themedInt(id: Int, method: String, palette: WidgetPalette, value: Int) {
    val light = palette.light
    val night = palette.night
    if (Build.VERSION.SDK_INT >= 31 && light != null && night != null) {
        // Both setters take an int. For backgrounds the pair carries drawable resource IDs.
        setColorInt(id, method, palette.resolve(value, light), palette.resolve(value, night))
    } else {
        setInt(id, method, value)
    }
}

private fun WidgetPalette.resolve(value: Int, target: WidgetPalette) = when (value) {
    text -> target.text
    muted -> target.muted
    faint -> target.faint
    accent -> target.accent
    onAccent -> target.onAccent
    monthTodayTextColor -> target.monthTodayTextColor
    overlayOutlineRes -> target.overlayOutlineRes
    rootBackgroundRes -> target.rootBackgroundRes
    itemBackgroundRes -> target.itemBackgroundRes
    compactItemBackgroundRes -> target.compactItemBackgroundRes
    topFadeRes -> target.topFadeRes
    bottomFadeRes -> target.bottomFadeRes
    badgeBackgroundRes -> target.badgeBackgroundRes
    sortBackgroundRes -> target.sortBackgroundRes
    daySelectedBackgroundRes -> target.daySelectedBackgroundRes
    else -> value
}

// Match CurrentTimeLine. The label is 18 dp high with 9 dp ends, independent of accent.
// Send explicit pairs: white is also a common onAccent value, with a different night colour.
internal fun RemoteViews.bindCurrentTime(palette: WidgetPalette, clock: Int, line: Int) {
    fun apply(id: Int, method: String, light: Int, dark: Int) {
        if (Build.VERSION.SDK_INT >= 31 && palette.light != null && palette.night != null) {
            setColorInt(id, method, light, dark)
        } else {
            setInt(id, method, if (palette.rootBackgroundColor.isDarkColor()) dark else light)
        }
    }
    apply(clock, "setBackgroundResource", R.drawable.widget_day_clock, R.drawable.widget_day_clock_dark)
    apply(clock, "setTextColor", 0xFFFFFFFF.toInt(), 0xFF151515.toInt())
    apply(line, "setBackgroundColor", 0x851D1511.toInt(), 0x9EFFFFFF.toInt())
}
