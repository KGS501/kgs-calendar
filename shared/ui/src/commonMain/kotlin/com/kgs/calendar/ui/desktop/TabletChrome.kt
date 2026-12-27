package com.kgs.calendar.ui.desktop

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kgs.calendar.data.settings.TabletPanes
import com.kgs.calendar.domain.model.CalendarViewMode
import com.kgs.calendar.ui.CalendarUiState
import com.kgs.calendar.ui.CalendarViewModel
import com.kgs.calendar.ui.MotionEmphasized
import com.kgs.calendar.ui.MotionLong
import com.kgs.calendar.ui.MotionMedium
import com.kgs.calendar.ui.MotionShort
import com.kgs.calendar.ui.WarmInk
import com.kgs.calendar.ui.accentContainerColor
import com.kgs.calendar.ui.isDark
import com.kgs.calendar.ui.res.Res
import com.kgs.calendar.ui.res.stringResource
import com.kgs.calendar.ui.settingsControlColor
import com.kgs.calendar.ui.layout.FoldPosture
import com.kgs.calendar.ui.layout.LocalFoldPosture
import com.kgs.calendar.ui.layout.currentCalendarWindowLayout

/**
 * Gives a large touch screen the desktop's columns and floating windows ([CalendarChrome.Tablet]) around the
 * phone's toolbar and create button.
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

/** The app's views with their names, in the order of the phone's drawer. */
@Composable
internal fun tabletViews(state: CalendarUiState): List<Pair<CalendarViewMode, String>> = listOf(
    CalendarViewMode.Agenda to stringResource(Res.string.agenda),
    CalendarViewMode.Day to stringResource(Res.string.day),
    CalendarViewMode.ThreeDay to stringResource(if (state.weekViewEnabled) Res.string.week else Res.string.desktop_days, state.multiDayCount),
    CalendarViewMode.Month to stringResource(Res.string.month),
)

internal val TabletViewSwitcherGap = 8.dp
private val SwitcherPadding = 4.dp

@Composable
private fun switcherLabelStyle() = LocalTextStyle.current.copy(fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold)

/** Every view gets as much room as the one with the longest name needs. */
@Composable
internal fun tabletViewSwitcherWidth(labels: List<String>): Dp {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val style = switcherLabelStyle()
    return remember(measurer, density, style, labels) {
        val widest = with(density) { labels.maxOf { measurer.measure(it, style, softWrap = false, maxLines = 1).size.width }.toDp() }
        maxOf(widest + 22.dp, 56.dp) * labels.size + SwitcherPadding * 2
    }
}

/** The views in a tablet's toolbar, with a highlight that slides to the selected one. */
@Composable
internal fun TabletViewSwitcher(
    views: List<Pair<CalendarViewMode, String>>,
    selected: CalendarViewMode,
    onSelected: (CalendarViewMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val index = views.indexOfFirst { it.first == selected }.coerceAtLeast(0)
    val position by animateFloatAsState(index.toFloat(), tween(MotionMedium, easing = MotionEmphasized), label = "tabletViewHighlight")
    val highlight = accentContainerColor()
    val selectedText = if (highlight.isDark()) Color.White else Color(0xFF1C1A18)
    BoxWithConstraints(
        modifier
            .height(40.dp)
            .clip(CircleShape)
            .background(settingsControlColor())
            .padding(SwitcherPadding)
            .selectableGroup(),
    ) {
        val segment = maxWidth / views.size
        Box(Modifier.offset { IntOffset((segment * position).roundToPx(), 0) }.width(segment).fillMaxHeight().clip(CircleShape).background(highlight))
        Row {
            views.forEach { (view, label) ->
                Box(
                    Modifier.width(segment).fillMaxHeight().clip(CircleShape)
                        .selectable(selected = view == selected, role = Role.Tab) { if (view != selected) onSelected(view) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        style = switcherLabelStyle(),
                        color = if (view == selected) selectedText else WarmInk,
                        fontWeight = if (view == selected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** A part of the toolbar that makes room for itself or gives it back, in step with the column beside the calendar. */
@Composable
internal fun ColumnButtonSlot(visible: Boolean, fromStart: Boolean, content: @Composable () -> Unit) {
    val edge = if (fromStart) Alignment.End else Alignment.Start
    AnimatedVisibility(
        visible = visible,
        enter = expandHorizontally(tween(MotionLong, easing = MotionEmphasized), expandFrom = edge) + fadeIn(tween(MotionMedium)),
        exit = shrinkHorizontally(tween(MotionLong, easing = MotionEmphasized), shrinkTowards = edge) + fadeOut(tween(MotionShort)),
    ) { content() }
}
