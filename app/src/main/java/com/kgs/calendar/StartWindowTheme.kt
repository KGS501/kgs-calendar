package com.kgs.calendar

import android.app.Activity
import android.content.res.Resources
import android.os.Build
import androidx.annotation.StyleRes
import com.kgs.calendar.data.settings.AppColorMode

/** Theme of the start window for the app's light or dark setting; Auto keeps the one of the manifest. */
@StyleRes
internal fun AppColorMode.startWindowTheme(): Int = when (this) {
    AppColorMode.Auto -> Resources.ID_NULL
    AppColorMode.Light -> R.style.Theme_KgsCalendar_StartLight
    AppColorMode.Dark -> R.style.Theme_KgsCalendar_StartDark
}

/**
 * Lets Android's start window follow the app's own setting from the next start on. Android draws it before the app
 * runs and remembers the theme from Android 12 on; older versions only know the system's dark mode.
 */
internal fun Activity.followInStartWindow(colorMode: AppColorMode) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        splashScreen.setSplashScreenTheme(colorMode.startWindowTheme())
    }
}
