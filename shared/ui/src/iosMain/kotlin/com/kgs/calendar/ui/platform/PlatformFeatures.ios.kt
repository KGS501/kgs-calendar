package com.kgs.calendar.ui.platform

import com.kgs.calendar.ui.res.Res
import com.kgs.calendar.ui.res.StringResource
import platform.UIKit.UIAccessibilityIsReduceMotionEnabled
import platform.UIKit.UIDevice
import platform.UIKit.UIUserInterfaceIdiomPad

/** WidgetKit widgets are not built yet; device calendars come from EventKit. */
actual object PlatformFeatures {
    actual val isIos: Boolean = true
    actual val isWindows: Boolean = false
    actual val deviceCalendars: Boolean = true
    actual val deviceCalendarsName: StringResource
        get() = if (UIDevice.currentDevice.userInterfaceIdiom == UIUserInterfaceIdiomPad) Res.string.device_calendars_ipad else Res.string.device_calendars_ios
    actual val homeScreenWidgets: Boolean = false
    actual val systemColors: Boolean = false
    actual val systemColorsLabel: StringResource = Res.string.android_colors
    actual val haptics: Boolean = true
    actual val reducedMotion: Boolean get() = UIAccessibilityIsReduceMotionEnabled()
    actual val combinesShaders: Boolean = true
    actual val privacyDeleteBody: StringResource = Res.string.privacy_delete_body_ios
}
