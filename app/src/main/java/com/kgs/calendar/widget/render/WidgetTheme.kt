package com.kgs.calendar.widget.render

import android.os.Build
import android.widget.RemoteViews
import com.kgs.calendar.widget.theme.WidgetPalette

// RemoteViews resolves these pairs against the host configuration, including re-inflation
// after a night-mode change while the provider process is absent.
internal fun RemoteViews.widgetTextColor(id: Int, palette: WidgetPalette, value: Int) =
    themedInt(id, "setTextColor", palette, value)

internal fun RemoteViews.widgetBackground(id: Int, palette: WidgetPalette, value: Int) =
    themedInt(id, "setBackgroundResource", palette, value)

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
