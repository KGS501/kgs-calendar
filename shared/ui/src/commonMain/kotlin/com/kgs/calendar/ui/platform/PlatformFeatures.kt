package com.kgs.calendar.ui.platform

import com.kgs.calendar.ui.res.StringResource

/** Features that exist on one platform only; the shared UI hides what the platform lacks. */
expect object PlatformFeatures {
    /** The iOS app; texts that name the platform (Android, iPhone) follow it. */
    val isIos: Boolean

    /** The Windows app; its texts follow it the same way, and it doesn't use the device's location. */
    val isWindows: Boolean

    /** Calendars of other apps on the device (Android's Calendar Provider, iOS's EventKit). */
    val deviceCalendars: Boolean

    /** Those calendars by the platform's name: "Android device calendars", "iPhone calendars". */
    val deviceCalendarsName: StringResource

    /** Home-screen widgets. */
    val homeScreenWidgets: Boolean

    /** A palette taken from the system (Android 12+ wallpaper colours, Windows' accent colour). */
    val systemColors: Boolean

    /** The system palette's name in the colour choice. */
    val systemColorsLabel: StringResource

    /** Vibration on touch (not on the desktop). */
    val haptics: Boolean

    /** The user has asked the system for less motion. */
    val reducedMotion: Boolean

    /** Two gradients can be drawn as one (not on Android before 9). */
    val combinesShaders: Boolean

    /** What removing a source and uninstalling the app delete here. */
    val privacyDeleteBody: StringResource
}
