package com.kgs.calendar.ui.layout

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kgs.calendar.domain.model.CalendarWindowLayout
import com.kgs.calendar.ui.desktop.CalendarChrome
import com.kgs.calendar.ui.desktop.LocalCalendarChrome

/** Bottom sheets (editor, details) never grow wider than this; the Material guideline for large screens. */
val SheetMaxWidth = 640.dp

/** Settings pages keep readable line lengths on tablets. */
val SettingsContentMaxWidth = 720.dp

/** Agenda and search result lists; wide enough for the date column plus comfortable cards. */
val ListContentMaxWidth = 840.dp

/** The same lists on a tablet or an unfolded phone, whose wide cards would be mostly empty: as narrow as on a big phone. */
val TabletListMaxWidth = 560.dp

/** The welcome screen's logo, question and two large buttons. */
val WelcomeContentMaxWidth = 560.dp

/** The current app window (on Android from the possibly split-screen or freeform window configuration). */
@Composable
expect fun currentCalendarWindowLayout(): CalendarWindowLayout

/**
 * [maxWidth] on a large screen (tablet, unfolded foldable), otherwise [Dp.Unspecified]. Phones keep the full
 * window width in both orientations, even when a rotated phone is wider than [maxWidth].
 */
@Composable
fun largeScreenMaxWidth(maxWidth: Dp): Dp =
    if (currentCalendarWindowLayout().isLargeScreen) maxWidth else Dp.Unspecified

/** The width of the agenda and the search results, centred in what is left beside the side columns. */
@Composable
fun agendaMaxWidth(): Dp =
    if (LocalCalendarChrome.current == CalendarChrome.Tablet) TabletListMaxWidth else largeScreenMaxWidth(ListContentMaxWidth)

/**
 * Fills the available width up to [maxWidth] and centres the result. With an unspecified [maxWidth] (see
 * [largeScreenMaxWidth]) or a parent that is not wider than [maxWidth], it is exactly `fillMaxWidth()`.
 */
fun Modifier.centeredMaxWidth(maxWidth: Dp): Modifier = if (maxWidth == Dp.Unspecified) {
    fillMaxWidth()
} else {
    this
        .fillMaxWidth()
        .wrapContentWidth(Alignment.CenterHorizontally)
        .widthIn(max = maxWidth)
        .fillMaxWidth()
}

/**
 * Horizontal padding that keeps content of at most [maxWidth] centred in [availableWidth] while the
 * scrollable container itself still spans the full width. Returns [basePadding] whenever the content fits
 * or [maxWidth] is unspecified.
 */
fun centeredContentPadding(availableWidth: Dp, maxWidth: Dp, basePadding: Dp): Dp =
    if (maxWidth == Dp.Unspecified) {
        basePadding
    } else {
        basePadding + ((availableWidth - maxWidth) / 2).coerceAtLeast(0.dp)
    }
