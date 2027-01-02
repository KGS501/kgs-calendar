package com.kgs.calendar.ui.platform

import com.kgs.calendar.ui.res.Res
import com.kgs.calendar.ui.res.StringResource
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.ptr.IntByReference

/** The Windows app: no device calendars or widgets; "system" colours follow Windows' accent colour. */
actual object PlatformFeatures {
    actual val isIos: Boolean = false
    actual val isWindows: Boolean = true
    actual val deviceCalendars: Boolean = false
    actual val deviceCalendarsName: StringResource = Res.string.android_device_calendars
    actual val homeScreenWidgets: Boolean = false
    actual val systemColors: Boolean = true
    actual val systemColorsLabel: StringResource = Res.string.windows_colors
    actual val haptics: Boolean = false
    actual val combinesShaders: Boolean = true

    /** "Animation effects" in Windows' accessibility settings. */
    actual val reducedMotion: Boolean
        get() = runCatching {
            val animated = IntByReference(1)
            user32.SystemParametersInfoW(SPI_GETCLIENTAREAANIMATION, 0, animated, 0) && animated.value == 0
        }.getOrDefault(false)

    /** Uninstalling a Store app takes its data along; the installer leaves it. */
    actual val privacyDeleteBody: StringResource
        get() = if (WindowsPackage.isStoreApp) Res.string.privacy_delete_body_windows_store else Res.string.privacy_delete_body_windows

    private interface User32 : Library {
        fun SystemParametersInfoW(action: Int, parameter: Int, value: IntByReference, update: Int): Boolean
    }

    private val user32 by lazy { Native.load("user32", User32::class.java) }

    private const val SPI_GETCLIENTAREAANIMATION = 0x1042
}
