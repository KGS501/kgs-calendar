package com.kgs.calendar

import android.app.Activity
import android.content.res.Resources
import android.os.Build
import androidx.annotation.StyleRes
import com.kgs.calendar.data.settings.AppColorMode
import com.kgs.calendar.data.settings.AppThemeMode
import com.kgs.calendar.data.settings.SettingsStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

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

/**
 * The saved theme and light or dark setting for the loading screen's first frame, which would otherwise follow the
 * system until the settings are loaded and then change. The read is short, and Android's start window stays meanwhile.
 */
internal fun SettingsStore.startColors(): Pair<AppThemeMode, AppColorMode> = runCatching {
    runBlocking { withTimeoutOrNull(StartColorsTimeoutMillis) { themeMode.first() to colorMode.first() } }
}.getOrNull() ?: (AppThemeMode.KgsBlue to AppColorMode.Auto)

private const val StartColorsTimeoutMillis = 500L
