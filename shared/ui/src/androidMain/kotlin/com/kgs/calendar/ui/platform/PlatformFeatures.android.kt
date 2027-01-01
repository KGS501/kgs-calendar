package com.kgs.calendar.ui.platform

import android.animation.ValueAnimator
import android.os.Build
import com.kgs.calendar.ui.res.Res
import com.kgs.calendar.ui.res.StringResource

actual object PlatformFeatures {
    actual val isIos: Boolean = false
    actual val isWindows: Boolean = false
    actual val deviceCalendars: Boolean = true
    actual val deviceCalendarsName: StringResource = Res.string.android_device_calendars
    actual val homeScreenWidgets: Boolean = true
    actual val systemColors: Boolean = true
    actual val systemColorsLabel: StringResource = Res.string.android_colors
    actual val haptics: Boolean = true
    actual val reducedMotion: Boolean get() = !ValueAnimator.areAnimatorsEnabled()
    actual val combinesShaders: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
    actual val privacyDeleteBody: StringResource = Res.string.privacy_delete_body
}
