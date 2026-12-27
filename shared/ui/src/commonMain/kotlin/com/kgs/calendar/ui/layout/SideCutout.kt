package com.kgs.calendar.ui.layout

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Stands in for the device's cutout in tests, where the platform reports none. */
internal val LocalSideCutout = staticCompositionLocalOf<WindowInsets?> { null }

/**
 * The space beside the camera cutout or Dynamic Island of a phone turned sideways, on the side it is on,
 * and beside Android's three navigation buttons, which are then at the side as well.
 * Nothing on an upright phone, on the desktop, and on large screens, whose layout has its own insets.
 */
internal val WindowInsets.Companion.sideCutout: WindowInsets
    @Composable get() = LocalSideCutout.current ?: if (currentCalendarWindowLayout().isLargeScreen) {
        WindowInsets(0.dp)
    } else {
        displayCutout.union(navigationBars).only(WindowInsetsSides.Horizontal)
    }

/** Keeps the content clear of the [sideCutout]; the background goes before it, so it still reaches the screen's edge. */
@Composable
internal fun Modifier.sideCutoutPadding(): Modifier = windowInsetsPadding(WindowInsets.sideCutout)
