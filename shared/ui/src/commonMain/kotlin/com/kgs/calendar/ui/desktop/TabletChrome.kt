package com.kgs.calendar.ui.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.kgs.calendar.data.settings.TabletPanes
import com.kgs.calendar.ui.CalendarViewModel
import com.kgs.calendar.ui.layout.FoldPosture
import com.kgs.calendar.ui.layout.LocalFoldPosture
import com.kgs.calendar.ui.layout.currentCalendarWindowLayout

/**
 * Gives a large touch screen the desktop's columns, toolbar and floating windows ([CalendarChrome.Tablet]).
 * Phones, small split-screen windows and half-opened foldables keep the phone layout. The columns are
 * remembered separately for the upright and the sideways screen.
 */
@Composable
internal fun ProvideTabletChrome(viewModel: CalendarViewModel, content: @Composable () -> Unit) {
    val window = currentCalendarWindowLayout()
    val chrome = tabletChromeFor(LocalCalendarChrome.current, window.isLargeScreen, LocalFoldPosture.current)
    val saved by viewModel.tabletPanes.collectAsState()
    val loaded = saved != null
    val desktopPanes = LocalPaneLayout.current
    // Both exist all the time, so a turned screen finds everything as it was left.
    val portrait = remember(loaded) { saved?.portrait.toPaneLayout(landscape = false, viewModel) }
    val landscape = remember(loaded) { saved?.landscape.toPaneLayout(landscape = true, viewModel) }
    CompositionLocalProvider(
        LocalCalendarChrome provides chrome,
        LocalPaneLayout provides when {
            chrome != CalendarChrome.Tablet -> desktopPanes
            window.isLandscape -> landscape
            else -> portrait
        },
        content = content,
    )
}

internal fun tabletChromeFor(given: CalendarChrome, largeScreen: Boolean, posture: FoldPosture): CalendarChrome =
    if (given == CalendarChrome.Mobile && largeScreen && posture == FoldPosture.Normal) CalendarChrome.Tablet else given

/** Before anything was changed, the sidebar is open sideways, where there is room, and put away upright. */
private fun TabletPanes?.toPaneLayout(landscape: Boolean, viewModel: CalendarViewModel) = PaneLayoutPreferences(
    sidebarWidthDp = this?.sidebarWidthDp ?: PaneLayoutPreferences.DefaultSidebarWidthDp,
    tasksPaneWidthDp = this?.tasksWidthDp ?: PaneLayoutPreferences.DefaultTasksPaneWidthDp,
    tasksPanePinned = this?.tasksPinned ?: false,
    sidebarPinned = this?.sidebarPinned ?: landscape,
    keepsCalendarRoom = true,
    onChanged = {
        viewModel.settings.setTabletPanes(
            landscape,
            TabletPanes(it.sidebarWidthDp, it.sidebarPinned, it.tasksPaneWidthDp, it.tasksPanePinned),
        )
    },
)
