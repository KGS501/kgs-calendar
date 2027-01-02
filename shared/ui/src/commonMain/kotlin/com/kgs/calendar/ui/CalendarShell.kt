@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package com.kgs.calendar.ui

import com.kgs.calendar.time.*
import kotlinx.datetime.*
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import com.kgs.calendar.ui.platform.appStatusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.UnfoldLess
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.kgs.calendar.ui.res.Res
import com.kgs.calendar.data.local.entity.TaskEntity
import com.kgs.calendar.domain.model.CalendarViewMode
import com.kgs.calendar.domain.model.contains
import com.kgs.calendar.ui.agenda.AgendaNavigationRequest
import com.kgs.calendar.ui.calendar.DayStartHour
import com.kgs.calendar.ui.calendar.overviewPanelHeight
import com.kgs.calendar.ui.desktop.ColumnButtonSlot
import com.kgs.calendar.ui.desktop.TabletViewSwitcher
import com.kgs.calendar.ui.desktop.TabletViewSwitcherGap
import com.kgs.calendar.ui.desktop.tabletViewSwitcherWidth
import com.kgs.calendar.ui.desktop.tabletViews
import com.kgs.calendar.ui.layout.FoldPosture
import com.kgs.calendar.ui.layout.LocalFoldPosture
import com.kgs.calendar.ui.layout.currentCalendarWindowLayout
import com.kgs.calendar.ui.layout.tabletopShellLayout
import com.kgs.calendar.ui.layout.usesTabletopSplit
import com.kgs.calendar.ui.month.MonthOverviewPresentation
import com.kgs.calendar.ui.month.tabletopMonthOverviewPresentation
import com.kgs.calendar.ui.month.MonthGestureAxis
import com.kgs.calendar.ui.month.MonthOverviewGestureReducer
import com.kgs.calendar.ui.month.MonthOverviewGestureState
import com.kgs.calendar.ui.time.LocalCalendarTimeSnapshot
import com.kgs.calendar.ui.timeline.TimelineOrientationZoom
import com.kgs.calendar.ui.timeline.TimelineOrientationViewportMemory
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import com.kgs.calendar.time.ZoneId
import com.kgs.calendar.time.DateTimeFormatter
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import com.kgs.calendar.ui.res.stringResource

data class TimelineToolbarMonthOffset(
    val x: Dp,
    val y: Dp,
)

private const val TimelineZoomPersistenceDebounceMillis = 250L

fun timelineToolbarMonthOffset(showCalendarWeeks: Boolean): TimelineToolbarMonthOffset =
    if (showCalendarWeeks) {
        TimelineToolbarMonthOffset(x = (-8).dp, y = 0.dp)
    } else {
        TimelineToolbarMonthOffset(x = 0.dp, y = 0.dp)
    }

@Composable
fun CalendarShell(
    state: CalendarUiState,
    onMenu: () -> Unit,
    onDateSelected: (LocalDate) -> Unit,
    onViewSelected: (CalendarViewMode) -> Unit,
    onMultiDayCountChanged: (Int) -> Unit,
    onTimelineHourHeightChanged: (Boolean, Float) -> Unit = { _, _ -> },
    onLandscapeTimelineCompactChanged: (Boolean) -> Unit = {},
    onToday: () -> Unit,
    onSearch: () -> Unit,
    onTasks: () -> Unit,
    onTaskStatusChanged: (TaskEntity, String) -> Unit,
    onEventMoved: (String, Long, LocalDate, kotlinx.datetime.LocalTime, kotlinx.datetime.LocalTime) -> Unit,
    onTaskMoved: (String, Long, LocalDate, kotlinx.datetime.LocalTime, kotlinx.datetime.LocalTime) -> Unit,
    onEventMovedAllDay: (String, Long, LocalDate) -> Unit,
    onTaskMovedAllDay: (String, Long, LocalDate) -> Unit,
    onSlotSelected: (LocalDate, kotlinx.datetime.LocalTime) -> Unit,
    onAllDaySlotSelected: (LocalDate) -> Unit,
    draftEvent: DraftEventSelection?,
    onDraftEventChanged: (DraftEventSelection) -> Unit,
    onDraftInteraction: () -> Unit,
    onDraftTap: () -> Unit,
    timelineBottomInset: Dp,
    onDetail: (DetailSheet) -> Unit,
    overdueTasksExpanded: Boolean,
    onOverdueTasksExpandedChange: (Boolean) -> Unit,
    onLoadEarlierAgenda: () -> Unit = {},
    onLoadLaterAgenda: () -> Unit = {},
    timelineViewportMemory: TimelineOrientationViewportMemory? = null,
    foregroundRecenterRequest: Int = 0,
    /** False where the window has its own toolbar and month navigation (the desktop). */
    showToolbar: Boolean = true,
    /** On a tablet, what its columns change about the toolbar. */
    tabletToolbar: TabletToolbar? = null,
    /** A date to move the month grid or agenda to, requested from outside, e.g. the desktop toolbar. */
    dateRequest: com.kgs.calendar.ui.shell.DateRequest? = null,
    /** The desktop's year view, shown instead of the selected view while [yearViewOpen]. */
    yearViewOpen: Boolean = false,
    yearView: (@Composable (morphDay: LocalDate, onOpenDay: (LocalDate) -> Unit) -> Unit)? = null,
    /** A day of the year view opens: the year view closes as the day view comes in. */
    onYearViewDayOpened: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val density = androidx.compose.ui.platform.LocalDensity.current
    var monthOverviewOpen by rememberSaveable { mutableStateOf(false) }
    var yearStripOpen by rememberSaveable { mutableStateOf(false) }
    var monthOverviewDismissDragPx by remember { mutableFloatStateOf(0f) }
    var monthOverviewGestureClosing by remember { mutableStateOf(false) }
    var overviewMonthText by rememberSaveable { mutableStateOf(YearMonth.from(state.selectedDate).toString()) }
    var monthMorphDayText by rememberSaveable { mutableStateOf(state.selectedDate.toString()) }
    var monthDayTransitionPending by remember { mutableStateOf(false) }
    var dayRequestedFromYear by remember { mutableStateOf<LocalDate?>(null) }
    val overviewMonth = remember(overviewMonthText) { YearMonth.parse(overviewMonthText) }
    val monthMorphDay = remember(monthMorphDayText) { LocalDate.parse(monthMorphDayText) }
    val isMonthView = state.selectedView == CalendarViewMode.Month
    val windowLayout = currentCalendarWindowLayout()
    val isLandscape = windowLayout.isLandscape
    // Rotated phones show the month drop-down as a full-height panel beside a vertical month strip.
    // Large screens have room to keep the timeline visible below the stacked drop-down instead.
    val monthOverviewSideBySide = windowLayout.usesSideBySideMonthOverview
    // Tabletop posture (half-opened, horizontal hinge): the month overview always fills the top half and
    // Day, Multiple days and Agenda sit below the hinge. In the book posture the shell simply fills the left pane.
    val tabletopPosture = LocalFoldPosture.current as? FoldPosture.Tabletop
    val tabletopSplit = tabletopPosture != null && state.selectedView.usesTabletopSplit()
    var shellTopInRootPx by remember { mutableFloatStateOf(0f) }
    val tabletopLayout = tabletopPosture?.let { posture ->
        with(density) {
            tabletopShellLayout(
                hingeTop = (posture.hingeTopPx - shellTopInRootPx).toDp(),
                hingeBottom = (posture.hingeBottomPx - shellTopInRootPx).toDp(),
                toolbarBottom = WindowInsets.appStatusBars.asPaddingValues().calculateTopPadding() + 58.dp,
            )
        }
    }
    val fallbackTimelineViewportMemory = remember { TimelineOrientationViewportMemory() }
    val viewportMemory = timelineViewportMemory ?: fallbackTimelineViewportMemory
    val portraitTimeScroll = rememberScrollState()
    val landscapeTimeScroll = rememberScrollState()
    val dayTimeScroll = if (isLandscape) landscapeTimeScroll else portraitTimeScroll
    var portraitInitialScrollApplied by remember { mutableStateOf(false) }
    var landscapeInitialScrollApplied by remember { mutableStateOf(false) }
    val dayInitialScrollApplied = if (isLandscape) {
        landscapeInitialScrollApplied
    } else {
        portraitInitialScrollApplied
    }
    var agendaNavigationSerial by rememberSaveable { mutableLongStateOf(0L) }
    var agendaNavigationRequest by remember {
        mutableStateOf(AgendaNavigationRequest(agendaNavigationSerial, state.selectedDate))
    }
    fun requestAgendaNavigation(date: LocalDate) {
        agendaNavigationSerial += 1L
        agendaNavigationRequest = AgendaNavigationRequest(agendaNavigationSerial, date)
    }
    var monthJumpRequest by remember { mutableStateOf<YearMonth?>(null) }
    var handledForegroundRecenterSerial by rememberSaveable { mutableStateOf(0) }
    var landscapeTimelineCompactRequested by rememberSaveable { mutableStateOf(state.landscapeTimelineCompact) }
    LaunchedEffect(state.landscapeTimelineCompact) {
        landscapeTimelineCompactRequested = state.landscapeTimelineCompact
    }
    var portraitHourHeightDp by rememberSaveable {
        mutableFloatStateOf(state.portraitTimelineHourHeightDp)
    }
    var landscapeHourHeightDp by rememberSaveable {
        mutableFloatStateOf(state.landscapeTimelineHourHeightDp)
    }
    var lastObservedPortraitHourHeightDp by remember {
        mutableFloatStateOf(state.portraitTimelineHourHeightDp)
    }
    var lastObservedLandscapeHourHeightDp by remember {
        mutableFloatStateOf(state.landscapeTimelineHourHeightDp)
    }
    val orientationZoom = TimelineOrientationZoom(
        portraitHourHeightDp = portraitHourHeightDp,
        landscapeHourHeightDp = landscapeHourHeightDp,
    )
    val requestedHourHeightDp = orientationZoom.hourHeightDp(isLandscape)

    LaunchedEffect(state.portraitTimelineHourHeightDp) {
        val localValueWasClean =
            abs(portraitHourHeightDp - lastObservedPortraitHourHeightDp) <= 0.001f
        lastObservedPortraitHourHeightDp = state.portraitTimelineHourHeightDp
        if (localValueWasClean) {
            portraitHourHeightDp = state.portraitTimelineHourHeightDp
        }
    }
    LaunchedEffect(state.landscapeTimelineHourHeightDp) {
        val localValueWasClean =
            abs(landscapeHourHeightDp - lastObservedLandscapeHourHeightDp) <= 0.001f
        lastObservedLandscapeHourHeightDp = state.landscapeTimelineHourHeightDp
        if (localValueWasClean) {
            landscapeHourHeightDp = state.landscapeTimelineHourHeightDp
        }
    }
    LaunchedEffect(portraitHourHeightDp) {
        delay(TimelineZoomPersistenceDebounceMillis)
        if (abs(portraitHourHeightDp - state.portraitTimelineHourHeightDp) > 0.001f) {
            onTimelineHourHeightChanged(false, portraitHourHeightDp)
        }
    }
    LaunchedEffect(landscapeHourHeightDp) {
        delay(TimelineZoomPersistenceDebounceMillis)
        if (abs(landscapeHourHeightDp - state.landscapeTimelineHourHeightDp) > 0.001f) {
            onTimelineHourHeightChanged(true, landscapeHourHeightDp)
        }
    }
    val statusTop = WindowInsets.appStatusBars.asPaddingValues().calculateTopPadding()
    val landscapeHeaderPresentation = timelineHeaderPresentation(
        isLandscape = true,
        landscapeCompactRequested = landscapeTimelineCompactRequested,
        showCalendarWeeks = state.showCalendarWeeks,
    )
    val landscapeMultiDayControlsTopOffset by animateDpAsState(
        targetValue = landscapeHeaderPresentation.multiDayControlsTopOffset,
        animationSpec = tween(340, easing = MotionEmphasized),
        label = "landscapeMultiDayControlsTopOffset",
    )
    val showLandscapeTimelineControl = isLandscape &&
        state.selectedView.group() == CalendarViewGroup.Timeline &&
        (tabletopSplit || (!monthOverviewOpen && !monthOverviewGestureClosing))
    val showLandscapeMultiDayControls = showLandscapeTimelineControl &&
        !yearViewOpen &&
        state.selectedView == CalendarViewMode.ThreeDay &&
        !state.weekViewEnabled &&
        state.multiDaySidebarControlsEnabled
    val today = LocalCalendarTimeSnapshot.current.today

    LaunchedEffect(dateRequest) {
        val date = dateRequest?.date ?: return@LaunchedEffect
        when (state.selectedView) {
            CalendarViewMode.Agenda -> requestAgendaNavigation(date)
            CalendarViewMode.Month -> monthJumpRequest = YearMonth.from(date)
            else -> Unit
        }
    }

    LaunchedEffect(foregroundRecenterRequest) {
        if (foregroundRecenterRequest <= handledForegroundRecenterSerial) return@LaunchedEffect
        handledForegroundRecenterSerial = foregroundRecenterRequest
        when (state.selectedView) {
            CalendarViewMode.Agenda -> {
                requestAgendaNavigation(today)
            }
            CalendarViewMode.Month -> monthJumpRequest = YearMonth.from(today)
            else -> Unit
        }
    }

    LaunchedEffect(state.selectedDate) {
        overviewMonthText = YearMonth.from(state.selectedDate).toString()
        if (!monthDayTransitionPending) monthMorphDayText = state.selectedDate.toString()
    }
    // The year grid overlays the last selected view. Wait for both navigation
    // changes before uncovering it, or a previous month/week flashes during the morph.
    LaunchedEffect(dayRequestedFromYear, yearViewOpen, state.selectedView, state.selectedDate) {
        val requested = dayRequestedFromYear ?: return@LaunchedEffect
        if (!yearViewOpen || (state.selectedView == CalendarViewMode.Day && state.selectedDate == requested)) {
            dayRequestedFromYear = null
            monthDayTransitionPending = false
            if (yearViewOpen) onYearViewDayOpened()
        }
    }
    LaunchedEffect(isMonthView) {
        if (isMonthView) {
            monthOverviewOpen = false
            monthOverviewGestureClosing = false
            monthOverviewDismissDragPx = 0f
        } else {
            yearStripOpen = false
        }
    }
    val monthOverviewVisible = tabletopSplit ||
        ((monthOverviewOpen || monthOverviewGestureClosing) && !isMonthView)
    val monthOverviewExpandedHeight = if (tabletopSplit && tabletopLayout != null) {
        tabletopLayout.monthOverviewHeight
    } else if (monthOverviewSideBySide) {
        val statusTop = WindowInsets.appStatusBars.asPaddingValues().calculateTopPadding()
        (windowLayout.heightDp.dp - 58.dp - statusTop).coerceAtLeast(0.dp)
    } else {
        overviewMonth.overviewPanelHeight(state.firstDayOfWeek)
    }
    // The hinge band below the overview: the selected view's date header starts at its bottom edge.
    val tabletopHingeHeight by animateDpAsState(
        targetValue = if (tabletopSplit && tabletopLayout != null) tabletopLayout.hingeHeight else 0.dp,
        animationSpec = tween(220, easing = MotionEmphasized),
        label = "tabletopHingeHeight",
    )
    val tabletopViewTop by animateDpAsState(
        targetValue = if (tabletopSplit && tabletopLayout != null) {
            tabletopLayout.monthOverviewHeight + tabletopLayout.hingeHeight
        } else {
            0.dp
        },
        animationSpec = tween(220, easing = MotionEmphasized),
        label = "tabletopViewTop",
    )
    // Unfolding keeps the tabletop presentation while the overview collapses, so its content does not jump.
    val currentTabletopSideBySide = tabletopLayout?.takeIf { tabletopSplit }?.let { layout ->
        tabletopMonthOverviewPresentation(
            widthDp = windowLayout.widthDp.toFloat(),
            heightDp = layout.monthOverviewHeight.value,
        ) == MonthOverviewPresentation.SideBySide
    }
    var lastTabletopSideBySide by remember { mutableStateOf(false) }
    SideEffect { currentTabletopSideBySide?.let { lastTabletopSideBySide = it } }
    val tabletopOverviewSideBySide = currentTabletopSideBySide ?: lastTabletopSideBySide
    var tabletopOverviewCollapsing by remember { mutableStateOf(false) }
    val monthOverviewHeight by animateDpAsState(
        targetValue = if (monthOverviewVisible) monthOverviewExpandedHeight else 0.dp,
        animationSpec = tween(220, easing = MotionEmphasized),
        label = "monthOverviewHeight",
    )
    LaunchedEffect(tabletopSplit, monthOverviewHeight == 0.dp, monthOverviewOpen) {
        tabletopOverviewCollapsing = when {
            tabletopSplit -> true
            monthOverviewOpen || monthOverviewHeight == 0.dp -> false
            else -> tabletopOverviewCollapsing
        }
    }
    val tabletopOverviewPresentation = tabletopSplit || (tabletopOverviewCollapsing && !monthOverviewOpen)
    val monthOverviewAlpha by animateFloatAsState(
        targetValue = if (monthOverviewVisible) 1f else 0f,
        animationSpec = tween(160, easing = MotionStandard),
        label = "monthOverviewAlpha",
    )
    val monthOverviewDismissRangePx = with(density) { monthOverviewExpandedHeight.toPx() }.coerceAtLeast(1f)
    val currentMonthOverviewDismissRangePx = rememberUpdatedState(monthOverviewDismissRangePx)
    val monthOverviewVisibleHeight = with(density) {
        (monthOverviewHeight.toPx() + monthOverviewDismissDragPx).coerceAtLeast(0f).toDp()
    }
    val monthDismissThresholdPx = with(density) { 58.dp.toPx() }
    val monthDismissProgress = (-monthOverviewDismissDragPx / (monthOverviewDismissRangePx * 0.55f)).coerceIn(0f, 1f)
    fun applyMonthOverviewDismissDrag(deltaY: Float) {
        monthOverviewGestureClosing = false
        monthOverviewDismissDragPx = (monthOverviewDismissDragPx + deltaY)
            .coerceIn(-currentMonthOverviewDismissRangePx.value, 0f)
    }

    fun settleMonthOverviewDismissDrag() {
        val shouldClose = monthOverviewDismissDragPx <= -monthDismissThresholdPx
        val dismissRangePx = currentMonthOverviewDismissRangePx.value
        scope.launch {
            if (shouldClose) monthOverviewGestureClosing = true
            animate(
                initialValue = monthOverviewDismissDragPx,
                targetValue = if (shouldClose) -dismissRangePx else 0f,
                animationSpec = tween(
                    durationMillis = if (shouldClose) 170 else MotionMedium,
                    easing = if (shouldClose) MotionStandardAccelerate else MotionEmphasized,
                ),
            ) { value, _ ->
                monthOverviewDismissDragPx = value
            }
            if (shouldClose) {
                monthOverviewOpen = false
                monthOverviewGestureClosing = false
                monthOverviewDismissDragPx = -dismissRangePx
                delay(240)
                if (!monthOverviewOpen && !monthOverviewGestureClosing) {
                    monthOverviewDismissDragPx = 0f
                }
            }
        }
    }

    // AnimatedContent keeps the outgoing screen alive. Retain the last coherent data snapshot for
    // each expensive view so entering Agenda never makes the outgoing timeline process Agenda's
    // wider range, and leaving Agenda never makes it rebuild against the timeline range.
    val retainedTimelineState = remember { arrayOfNulls<CalendarUiState>(1) }
    val retainedAgendaState = remember { arrayOfNulls<CalendarUiState>(1) }
    val currentGroup = state.selectedView.group()
    val dataSnapshotCoherent = state.loadedDataRange == state.requestedDataRange
    if (dataSnapshotCoherent) {
        when (currentGroup) {
            CalendarViewGroup.Timeline -> retainedTimelineState[0] = state
            CalendarViewGroup.Agenda -> retainedAgendaState[0] = state
            else -> Unit
        }
    }
    val timelineRenderState = state.timelineForTransition(retainedTimelineState[0])
    val agendaRenderState = retainedAgendaState[0] ?: state.copy(
        events = emptyList(),
        datedTasks = emptyList(),
        loadedDataRange = null,
    )

    Box(
        Modifier
            .fillMaxSize()
            .then(
                if (tabletopPosture != null) {
                    Modifier.onGloballyPositioned { shellTopInRootPx = it.positionInRoot().y }
                } else {
                    Modifier
                },
            )
            // Calendar chrome owns the solid backing. The toolbar itself is a transparent
            // foreground layer so the calendar-week band can occupy its intentional 10 dp
            // overlap without being painted over by an opaque sibling.
            .background(MaterialTheme.colorScheme.background),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .monthOverviewTimelineDismissGesture(
                    enabled = monthOverviewOpen && !isMonthView && !monthOverviewSideBySide && !tabletopSplit,
                    onVerticalDrag = ::applyMonthOverviewDismissDrag,
                    onVerticalEnd = ::settleMonthOverviewDismissDrag,
                ),
        ) {
        if (showToolbar) CalendarToolbar(
            state = state,
            tablet = tabletToolbar,
            onViewSelected = { view ->
                if (overdueTasksExpanded) onOverdueTasksExpandedChange(false)
                onViewSelected(view)
            },
            onMenu = {
                if (overdueTasksExpanded) onOverdueTasksExpandedChange(false) else onMenu()
            },
            onToday = {
                if (overdueTasksExpanded) {
                    onOverdueTasksExpandedChange(false)
                } else {
                    if (state.selectedView == CalendarViewMode.Agenda) {
                        requestAgendaNavigation(today)
                    }
                    onToday()
                    if (isMonthView) monthJumpRequest = YearMonth.from(today)
                }
            },
            onSearch = {
                if (overdueTasksExpanded) onOverdueTasksExpandedChange(false) else onSearch()
            },
            onTasks = {
                if (overdueTasksExpanded) onOverdueTasksExpandedChange(false) else onTasks()
            },
            monthOverviewOpen = if (isMonthView) yearStripOpen else monthOverviewOpen,
            // The tabletop overview is always visible above the hinge, so it has no drop-down toggle.
            monthToggleEnabled = !tabletopSplit,
            // The book posture shows the task sidebar as a permanent pane, so it needs no button.
            tasksButtonVisible = LocalFoldPosture.current !is FoldPosture.Book && tabletToolbar?.tasksPinned != true,
            showTimelineCompactControl = showLandscapeTimelineControl,
            timelineCompact = landscapeTimelineCompactRequested,
            onTimelineCompactToggle = {
                landscapeTimelineCompactRequested = !landscapeTimelineCompactRequested
                onLandscapeTimelineCompactChanged(landscapeTimelineCompactRequested)
            },
            onMonthClick = {
                if (overdueTasksExpanded) {
                    onOverdueTasksExpandedChange(false)
                } else if (isMonthView) {
                    yearStripOpen = !yearStripOpen
                } else {
                    monthOverviewGestureClosing = false
                    monthOverviewDismissDragPx = 0f
                    monthOverviewOpen = !monthOverviewOpen
                }
            },
        )
        AnimatedVisibility(
            visible = isMonthView && yearStripOpen,
            enter = expandVertically(animationSpec = tween(MotionMedium, easing = MotionEmphasized)) + fadeIn(tween(MotionShort)),
            exit = shrinkVertically(animationSpec = tween(MotionMedium, easing = MotionStandardAccelerate)) + fadeOut(tween(MotionShort)),
        ) {
            YearStrip(
                selectedYear = state.selectedDate.year,
                onYearSelected = { year ->
                    onDateSelected(LocalDate.of(year, 1, 1))
                    monthJumpRequest = YearMonth.of(year, 1)
                },
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(monthOverviewVisibleHeight)
                .testTag("calendar-month-overview-container")
                .clipToBounds()
                .graphicsLayer {
                    alpha = monthOverviewAlpha * (1f - monthDismissProgress * 0.35f)
                },
        ) {
            val dismissibleSideBySide = monthOverviewSideBySide && !tabletopSplit
            MonthOverview(
                month = overviewMonth,
                state = state,
                firstDayOfWeek = state.firstDayOfWeek,
                sideBySide = if (tabletopOverviewPresentation) tabletopOverviewSideBySide else monthOverviewSideBySide,
                fillHeight = tabletopOverviewPresentation,
                onVerticalDismissDrag = if (dismissibleSideBySide) ::applyMonthOverviewDismissDrag else null,
                onVerticalDismissEnd = if (dismissibleSideBySide) ::settleMonthOverviewDismissDrag else null,
                onDaySelected = rememberHandler { day: LocalDate ->
                    overviewMonthText = YearMonth.from(day).toString()
                    if (state.selectedView == CalendarViewMode.Agenda) {
                        requestAgendaNavigation(day)
                    }
                    onDateSelected(day)
                },
                onMonthSelected = rememberHandler { month: YearMonth ->
                    val selection = monthOverviewSelectionPlan(month, state.selectedView)
                    overviewMonthText = month.toString()
                    selection.agendaScrollTargetDate?.let { targetDate ->
                        requestAgendaNavigation(targetDate)
                    }
                    onDateSelected(selection.selectedDate)
                },
            )
        }
        if (tabletopHingeHeight > 0.dp) {
            Spacer(Modifier.fillMaxWidth().height(tabletopHingeHeight))
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .testTag(CalendarViewContainerTag),
        ) {
            SharedTransitionLayout(modifier = Modifier.matchParentSize()) {
                CompositionLocalProvider(LocalSharedTransitionScope provides this) {
                    // A day opens out of the month and year grids the same way.
                    fun openDayFromGrid(day: LocalDate, fromYear: Boolean) {
                        if (monthDayTransitionPending) return
                        monthDayTransitionPending = true
                        monthMorphDayText = day.toString()
                        scope.launch {
                            withFrameNanos { }
                            onDateSelected(day)
                            withFrameNanos { }
                            if (fromYear) dayRequestedFromYear = day
                            onViewSelected(CalendarViewMode.Day)
                            if (!fromYear) monthDayTransitionPending = false
                        }
                    }
                    AnimatedContent(
                        targetState = if (yearViewOpen && yearView != null) CalendarViewGroup.Year else state.selectedView.group(),
                        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
                        transitionSpec = {
                            val grids = setOf(CalendarViewGroup.MonthGrid, CalendarViewGroup.Year)
                            val timelineMonth =
                                (initialState == CalendarViewGroup.Timeline && targetState in grids) ||
                                    (initialState in grids && targetState == CalendarViewGroup.Timeline)
                            if (timelineMonth) {
                                fadeIn(animationSpec = tween(MorphDurationMs, easing = MorphEasing)) togetherWith
                                    fadeOut(animationSpec = tween(MorphDurationMs, easing = MorphEasing))
                            } else {
                                (
                                    fadeIn(animationSpec = tween(MotionMedium, delayMillis = 90, easing = MotionStandard)) +
                                        scaleIn(
                                            initialScale = 0.985f,
                                            animationSpec = tween(MotionMedium, delayMillis = 90, easing = MotionStandard),
                                        )
                                    ) togetherWith (
                                    fadeOut(animationSpec = tween(90, easing = MotionStandardAccelerate)) +
                                        scaleOut(
                                            targetScale = 0.995f,
                                            animationSpec = tween(90, easing = MotionStandardAccelerate),
                                        )
                                    )
                            }.using(SizeTransform(clip = false))
                        },
                        label = "calendarViewMorph",
                    ) { group ->
                        val morphScope = this
                        CompositionLocalProvider(LocalMorphAnimatedVisibilityScope provides morphScope) {
                            when (group) {
                                CalendarViewGroup.Timeline -> TimelineView(
                                    state = timelineRenderState,
                                    selectedView = timelineRenderState.selectedView,
                                    onDateSelected = onDateSelected,
                                    onViewSelected = onViewSelected,
                                    onMultiDayCountChanged = onMultiDayCountChanged,
                                    onTaskStatusChanged = onTaskStatusChanged,
                                    onEventMoved = onEventMoved,
                                    onTaskMoved = onTaskMoved,
                                    onEventMovedAllDay = onEventMovedAllDay,
                                    onTaskMovedAllDay = onTaskMovedAllDay,
                                    onSlotSelected = onSlotSelected,
                                    onAllDaySlotSelected = onAllDaySlotSelected,
                                    draftEvent = draftEvent,
                                    onDraftEventChanged = onDraftEventChanged,
                                    onDraftInteraction = onDraftInteraction,
                                    onDraftTap = onDraftTap,
                                    timelineBottomInset = timelineBottomInset,
                                    onDetail = onDetail,
                                    overdueTasksExpanded = overdueTasksExpanded,
                                    onOverdueTasksExpandedChange = onOverdueTasksExpandedChange,
                                    timeScroll = dayTimeScroll,
                                    hourHeightDp = requestedHourHeightDp,
                                    onHourHeightChange = { changed ->
                                        if (isLandscape) {
                                            landscapeHourHeightDp = changed
                                        } else {
                                            portraitHourHeightDp = changed
                                        }
                                    },
                                    onTimeScrollChanged = { scrollPx ->
                                        val hourHeightPx = with(density) {
                                            requestedHourHeightDp.dp.toPx()
                                        }.coerceAtLeast(0.001f)
                                        viewportMemory.updateTopMinute(
                                            isLandscape = isLandscape,
                                            topMinute = DayStartHour * 60f +
                                                scrollPx / hourHeightPx * 60f,
                                        )
                                    },
                                    initialTimeScrollMinute = viewportMemory.topMinute(isLandscape),
                                    initialTimeScrollApplied = dayInitialScrollApplied,
                                    onInitialTimeScrollApplied = {
                                        if (isLandscape) {
                                            landscapeInitialScrollApplied = true
                                        } else {
                                            portraitInitialScrollApplied = true
                                        }
                                    },
                                    monthMorphDay = monthMorphDay,
                                    isLandscape = isLandscape,
                                    landscapeCompactRequested = landscapeTimelineCompactRequested,
                                )
                                CalendarViewGroup.MonthGrid -> MonthView(
                                    state = state,
                                    onMonthChanged = { month ->
                                        if (YearMonth.from(state.selectedDate) != month) {
                                            // Back in the current month, the other views open today again.
                                            onDateSelected(if (month == YearMonth.from(today)) today else month.atDay(1))
                                        }
                                    },
                                    onOpenDay = { day -> openDayFromGrid(day, fromYear = false) },
                                    morphDay = monthMorphDay,
                                    jumpRequest = monthJumpRequest,
                                    onJumpConsumed = { monthJumpRequest = null },
                                    onDetail = onDetail,
                                )
                                CalendarViewGroup.Agenda -> AgendaList(
                                    state = agendaRenderState,
                                    onTaskStatusChanged = onTaskStatusChanged,
                                    onDetail = onDetail,
                                    navigationRequest = agendaNavigationRequest,
                                    onLoadEarlier = onLoadEarlierAgenda,
                                    onLoadLater = onLoadLaterAgenda,
                                )
                                CalendarViewGroup.Tasks -> TaskInbox(state, onTaskStatusChanged, onDetail)
                                CalendarViewGroup.Year -> yearView?.invoke(monthMorphDay) { day -> openDayFromGrid(day, fromYear = true) }
                            }
                        }
                    }
                }
            }
        }
        }
        AnimatedVisibility(
            visible = showLandscapeMultiDayControls,
            enter = slideInHorizontally(
                initialOffsetX = { -it },
                animationSpec = tween(280, easing = MotionEmphasized),
            ) + fadeIn(animationSpec = tween(180, easing = MotionStandard)),
            exit = slideOutHorizontally(
                targetOffsetX = { -it },
                animationSpec = tween(280, easing = MotionEmphasized),
            ) + fadeOut(animationSpec = tween(180, easing = MotionStandard)),
            modifier = Modifier
                .align(Alignment.TopStart)
                .offset(y = (if (showToolbar) statusTop + 58.dp else 0.dp) + landscapeMultiDayControlsTopOffset + tabletopViewTop)
                .width(TimeSidebarWidth)
                .height(landscapeHeaderPresentation.multiDayControlsHeight)
                .zIndex(40f),
        ) {
            MultiDayCountControls(
                dayCount = state.multiDayCount,
                onDayCountChanged = onMultiDayCountChanged,
            )
        }
    }
}

@Composable
fun Modifier.monthOverviewTimelineDismissGesture(
    enabled: Boolean,
    onVerticalDrag: (Float) -> Unit,
    onVerticalEnd: () -> Unit,
): Modifier {
    val currentVerticalDrag by rememberUpdatedState(onVerticalDrag)
    val currentVerticalEnd by rememberUpdatedState(onVerticalEnd)
    if (!enabled) return this
    return pointerInput(enabled) {
        val reducer = MonthOverviewGestureReducer()
        awaitEachGesture {
            var gesture = MonthOverviewGestureState()
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val dragAmount = event.changes.firstOrNull()?.let { change ->
                    change.position - change.previousPosition
                } ?: Offset.Zero
                if (dragAmount != Offset.Zero) {
                    gesture = reducer.update(
                        delta = dragAmount,
                        touchSlop = viewConfiguration.touchSlop,
                        state = gesture,
                    )
                }
                if (gesture.axis == MonthGestureAxis.Vertical) {
                    event.changes.forEach { it.consume() }
                    currentVerticalDrag(dragAmount.y)
                }
                if (event.changes.none { it.pressed }) {
                    when (gesture.axis) {
                        MonthGestureAxis.Vertical -> currentVerticalEnd()
                        MonthGestureAxis.Undecided -> Unit
                        MonthGestureAxis.Horizontal -> Unit
                    }
                    break
                }
            }
        }
    }
}

/** A tablet's toolbar is the phone's with the views in it; a pinned column needs no button. */
class TabletToolbar(
    val sidebarPinned: Boolean,
    val tasksPinned: Boolean,
    /** Where the search button is, in the root: the search grows out of it. */
    val onSearchBounds: (Rect) -> Unit,
)

@Composable
private fun CalendarToolbar(
    state: CalendarUiState,
    tablet: TabletToolbar?,
    onViewSelected: (CalendarViewMode) -> Unit,
    onMenu: () -> Unit,
    onToday: () -> Unit,
    onSearch: () -> Unit,
    onTasks: () -> Unit,
    monthOverviewOpen: Boolean,
    monthToggleEnabled: Boolean,
    tasksButtonVisible: Boolean,
    showTimelineCompactControl: Boolean,
    timelineCompact: Boolean,
    onTimelineCompactToggle: () -> Unit,
    onMonthClick: () -> Unit,
) {
    val statusTop = WindowInsets.appStatusBars.asPaddingValues().calculateTopPadding()
    val today = LocalCalendarTimeSnapshot.current.today
    val hasOpenTasks = remember(state.scheduledOpenTasks, state.missedTaskOccurrences, state.datedTasks, today) {
        hasTaskToolbarAttention(
            tasks = state.scheduledOpenTasks + state.missedTaskOccurrences + state.datedTasks,
            today = today,
            zoneId = ZoneId.systemDefault(),
        )
    }
    val monthOffset = timelineToolbarMonthOffset(
        showCalendarWeeks = state.selectedView.group() == CalendarViewGroup.Timeline &&
            state.showCalendarWeeks,
    )
    val labelledToggleMinWidth = if (showTimelineCompactControl) labelledTimelineToggleMinWidth() else 0.dp
    val views = tablet?.let { tabletViews(state) }.orEmpty()
    val viewSwitcherWidth = if (tablet != null) tabletViewSwitcherWidth(views.map { it.second }) else 0.dp
    val monthWidth = if (tablet != null) widestToolbarMonth() else 0.dp
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("calendar-toolbar")
            .zIndex(30f)
            .height(58.dp + statusTop)
    ) {
        // Without room in the middle the toggle is an icon among the buttons, and the month makes way.
        val toggleInRow = showTimelineCompactControl && (tablet != null || maxWidth < labelledToggleMinWidth)
        // A tablet's toolbar has the views in it while every month's name fits beside them and the buttons.
        val buttons = 3 + (if (tasksButtonVisible) 1 else 0) + (if (tablet?.sidebarPinned == false) 1 else 0)
        val widthWithoutViews = monthWidth + 42.dp * buttons + (if (toggleInRow) 34.dp else 0.dp) + 50.dp
        val viewsShown = tablet != null && maxWidth >= widthWithoutViews + viewSwitcherWidth + TabletViewSwitcherGap
        val shortMonth = if (tablet != null) maxWidth < widthWithoutViews else toggleInRow && maxWidth < 420.dp
        val showMonthChevron = monthToggleEnabled && !(toggleInRow && maxWidth < 360.dp)
        Row(
            modifier = Modifier
                .fillMaxSize()
                .blockTaps()
                .padding(start = 4.dp, top = statusTop, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            val menu: @Composable () -> Unit = {
                IconButton(onClick = onMenu, modifier = Modifier.size(42.dp).desktopTooltip(stringResource(Res.string.menu))) {
                    Icon(
                        Icons.Default.Menu,
                        contentDescription = com.kgs.calendar.ui.res.stringResource(Res.string.menu),
                        tint = WarmInk,
                        modifier = Modifier.size(25.dp),
                    )
                }
            }
            // An unpinned sidebar slides in from here; pinned, its own pin puts it away.
            if (tablet == null) menu() else ColumnButtonSlot(visible = !tablet.sidebarPinned, fromStart = true, content = menu)
            Row(
                modifier = Modifier
                    .weight(1f)
                    .testTag("calendar-toolbar-month")
                    .offset(x = monthOffset.x, y = monthOffset.y)
                    .clip(RoundedCornerShape(22.dp))
                    .clickable(enabled = monthToggleEnabled, onClick = onMonthClick)
                    .padding(horizontal = 4.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                AnimatedContent(
                    targetState = when (state.selectedView) {
                        CalendarViewMode.Month -> state.selectedDate.year.toString()
                        CalendarViewMode.Agenda -> com.kgs.calendar.ui.res.stringResource(Res.string.agenda)
                        else -> state.selectedDate.format(
                            DateTimeFormatter.ofPattern(if (shortMonth) "MMM" else "MMMM", LocalAppLocale.current),
                        ).removeSuffix(".")
                    },
                    transitionSpec = {
                        ((
                            slideInVertically(animationSpec = tween(MotionMedium, easing = MotionStandard)) { it / 3 } +
                                fadeIn(animationSpec = tween(MotionMedium, easing = MotionStandard))
                            ) togetherWith (
                            slideOutVertically(animationSpec = tween(MotionShort, easing = MotionStandardAccelerate)) { -it / 3 } +
                                fadeOut(animationSpec = tween(MotionShort, easing = MotionStandardAccelerate))
                            )).using(SizeTransform(clip = false))
                    },
                    label = "toolbarMonth",
                ) { month ->
                    Text(
                        text = month,
                        style = toolbarMonthStyle(),
                        color = WarmInk,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                }
                AnimatedVisibility(
                    visible = showMonthChevron,
                    enter = expandHorizontally(tween(MotionMedium, easing = MotionEmphasized)) + fadeIn(tween(MotionShort)),
                    exit = shrinkHorizontally(tween(MotionMedium, easing = MotionStandardAccelerate)) + fadeOut(tween(MotionShort)),
                ) {
                    // The chevron turns over smoothly as the month overview opens and closes.
                    val chevronRotation by animateFloatAsState(
                        targetValue = if (monthOverviewOpen) 180f else 0f,
                        animationSpec = tween(MotionMedium, easing = MotionEmphasized),
                        label = "monthChevron",
                    )
                    Icon(
                        Icons.Default.KeyboardArrowDown,
                        contentDescription = null,
                        tint = WarmInk,
                        modifier = Modifier
                            .size(20.dp)
                            .graphicsLayer { rotationZ = chevronRotation },
                    )
                }
            }
            if (tablet != null) ColumnButtonSlot(visible = viewsShown, fromStart = false) {
                TabletViewSwitcher(
                    views = views,
                    selected = state.selectedView,
                    onSelected = onViewSelected,
                    modifier = Modifier.padding(end = TabletViewSwitcherGap).width(viewSwitcherWidth),
                )
            }
            AnimatedVisibility(
                visible = toggleInRow,
                enter = expandHorizontally(tween(MotionMedium, easing = MotionEmphasized)) + fadeIn(tween(MotionShort)),
                exit = shrinkHorizontally(tween(MotionMedium, easing = MotionStandardAccelerate)) + fadeOut(tween(MotionShort)),
            ) {
                TimelineCompactToggle(timelineCompact, showLabel = false, onClick = onTimelineCompactToggle)
            }
            IconButton(
                onClick = onSearch,
                modifier = Modifier
                    .then(if (tablet != null) Modifier.onGloballyPositioned { tablet.onSearchBounds(it.boundsInRoot()) } else Modifier)
                    .size(40.dp)
                    .desktopTooltip(stringResource(Res.string.search)),
            ) {
                Icon(
                    Icons.Default.Search,
                    contentDescription = com.kgs.calendar.ui.res.stringResource(Res.string.search),
                    tint = WarmInk,
                    modifier = Modifier.size(24.dp),
                )
            }
            FocusButton()
            IconButton(onClick = onToday, modifier = Modifier.size(40.dp).desktopTooltip(stringResource(Res.string.today))) {
                val description = stringResource(Res.string.today)
                TodayDateIcon(
                    day = LocalCalendarTimeSnapshot.current.today.dayOfMonth,
                    modifier = Modifier.size(24.dp).semantics { contentDescription = description },
                )
            }
            AnimatedVisibility(
                visible = tasksButtonVisible,
                enter = expandHorizontally(tween(if (tablet != null) MotionLong else MotionMedium, easing = MotionEmphasized)) + fadeIn(tween(MotionShort)),
                exit = shrinkHorizontally(tween(MotionMedium, easing = MotionStandardAccelerate)) + fadeOut(tween(MotionShort)),
            ) {
                IconButton(onClick = onTasks, modifier = Modifier.size(40.dp).desktopTooltip(stringResource(Res.string.tasks))) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Default.CheckCircle,
                            contentDescription = com.kgs.calendar.ui.res.stringResource(Res.string.tasks),
                            tint = WarmInk,
                            modifier = Modifier.size(24.dp),
                        )
                        if (hasOpenTasks) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .offset(x = 2.dp, y = (-1).dp)
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .testTag("tasks-open-indicator")
                                    .background(WarmBrown),
                            )
                        }
                    }
                }
            }
        }
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .height(58.dp),
            contentAlignment = Alignment.Center,
        ) {
            AnimatedVisibility(
                visible = showTimelineCompactControl && !toggleInRow,
                enter = slideInVertically(
                    initialOffsetY = { -it * 2 },
                    animationSpec = tween(360, easing = MotionEmphasized),
                ) + fadeIn(tween(220, delayMillis = 70, easing = MotionStandard)),
                exit = slideOutVertically(
                    targetOffsetY = { -it * 2 },
                    animationSpec = tween(240, easing = MotionStandardAccelerate),
                ) + fadeOut(tween(150, easing = MotionStandardAccelerate)),
            ) {
                TimelineCompactToggle(timelineCompact, showLabel = true, onClick = onTimelineCompactToggle)
            }
        }
    }
}

/** Hides or shows the all-day section of a timeline in a low window. */
@Composable
private fun TimelineCompactToggle(compact: Boolean, showLabel: Boolean, onClick: () -> Unit) {
    AnimatedContent(
        targetState = compact,
        transitionSpec = {
            (scaleIn(initialScale = 0.92f, animationSpec = tween(220, easing = MotionEmphasized)) + fadeIn(tween(160))) togetherWith
                (scaleOut(targetScale = 0.92f, animationSpec = tween(180, easing = MotionStandardAccelerate)) + fadeOut(tween(120)))
        },
        label = "landscapeTimelineCompactAction",
    ) { isCompact ->
        val actionLabel = stringResource(
            if (isCompact) Res.string.show_timeline_all_day_section else Res.string.hide_timeline_all_day_section,
        )
        val pillBackground = multiDayCountRailColor()
        val pillContent = if (pillBackground.isDark()) {
            androidx.compose.ui.graphics.Color.White
        } else {
            androidx.compose.ui.graphics.Color(0xFF1C1A18)
        }
        Row(
            modifier = Modifier
                .testTag("landscapeTimelineCompactToggle")
                .height(28.dp)
                .clip(RoundedCornerShape(percent = 50))
                .background(pillBackground)
                .desktopTooltip(actionLabel)
                .clickable(onClick = onClick)
                .padding(horizontal = if (showLabel) TimelineCompactTogglePadding else 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(TimelineCompactToggleSpacing),
        ) {
            Icon(
                imageVector = if (isCompact) Icons.Default.UnfoldMore else Icons.Default.UnfoldLess,
                contentDescription = actionLabel,
                tint = pillContent,
                modifier = Modifier.size(TimelineCompactToggleIconSize),
            )
            if (showLabel) {
                Text(
                    text = actionLabel,
                    color = pillContent,
                    style = timelineCompactToggleStyle(),
                    maxLines = 1,
                )
            }
        }
    }
}

private val TimelineCompactTogglePadding = 11.dp
private val TimelineCompactToggleSpacing = 5.dp
private val TimelineCompactToggleIconSize = 16.dp

@Composable
private fun timelineCompactToggleStyle() = LocalTextStyle.current.copy(
    fontSize = 12.sp,
    lineHeight = 14.sp,
    fontWeight = FontWeight.SemiBold,
)

@Composable
private fun toolbarMonthStyle() = MaterialTheme.typography.headlineLarge.copy(
    fontSize = 26.sp,
    lineHeight = 30.sp,
    fontWeight = FontWeight.SemiBold,
)

/** How wide the longest month's name is in the toolbar. */
@Composable
private fun widestToolbarMonth(): Dp {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val locale = LocalAppLocale.current
    val style = toolbarMonthStyle()
    return remember(measurer, density, locale, style) {
        val format = DateTimeFormatter.ofPattern("MMMM", locale)
        with(density) {
            (1..12).maxOf { measurer.measure(LocalDate(2026, it, 1).format(format), style, softWrap = false, maxLines = 1).size.width }.toDp()
        }
    }
}

/** The narrowest toolbar whose middle has room for the labelled toggle, beside every month's name and the buttons. */
@Composable
private fun labelledTimelineToggleMinWidth(): Dp {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val month = widestToolbarMonth()
    val toggleStyle = timelineCompactToggleStyle()
    val hide = stringResource(Res.string.hide_timeline_all_day_section)
    val show = stringResource(Res.string.show_timeline_all_day_section)
    return remember(measurer, density, month, toggleStyle, hide, show) {
        fun width(text: String, style: TextStyle) =
            with(density) { measurer.measure(text, style, softWrap = false, maxLines = 1).size.width.toDp() }
        val toggle = maxOf(width(hide, toggleStyle), width(show, toggleStyle)) +
            TimelineCompactToggleIconSize + TimelineCompactToggleSpacing + TimelineCompactTogglePadding * 2
        // The menu button, the month and its chevron on the left; four buttons on the right.
        val side = maxOf(4.dp + 42.dp + 2.dp + 4.dp + month + 2.dp + 20.dp + 4.dp, 40.dp * 4 + 2.dp * 3 + 8.dp)
        toggle + (side + 4.dp) * 2
    }
}

/** The box holding the selected view; in the tabletop posture its top edge sits at the hinge. */
const val CalendarViewContainerTag = "calendar-view-container"

// Only an outgoing screen keeps its geometry. A header tap changes mode and then date,
// each of which can request a new range while the previous window still covers the day.
internal fun CalendarUiState.timelineForTransition(retained: CalendarUiState?): CalendarUiState {
    if (retained === this) return this
    if (retained != null) {
        if (selectedView.group() != CalendarViewGroup.Timeline) return retained
        if (retained.loadedDataRange?.contains(selectedDate) == true &&
            retained.collectionVisibility == collectionVisibility && retained.accounts == accounts
        ) {
            return copy(
                events = retained.events,
                datedTasks = retained.datedTasks,
                loadedDataRange = retained.loadedDataRange,
            )
        }
    }
    return copy(events = emptyList(), datedTasks = emptyList(), loadedDataRange = null)
}

private enum class CalendarViewGroup { Timeline, MonthGrid, Agenda, Tasks, Year }

private fun CalendarViewMode.group(): CalendarViewGroup = when (this) {
    CalendarViewMode.Day, CalendarViewMode.ThreeDay -> CalendarViewGroup.Timeline
    CalendarViewMode.Month -> CalendarViewGroup.MonthGrid
    CalendarViewMode.Agenda -> CalendarViewGroup.Agenda
    CalendarViewMode.Tasks -> CalendarViewGroup.Tasks
}
