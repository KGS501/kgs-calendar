@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package com.kgs.calendar.ui

import com.kgs.calendar.time.*
import kotlinx.datetime.*
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.testTag
import com.kgs.calendar.ui.res.stringResource
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerSnapDistance
import androidx.compose.ui.input.key.key
import androidx.compose.ui.zIndex
import com.kgs.calendar.ui.haptics.DragSnapHaptics
import com.kgs.calendar.ui.res.Res
import com.kgs.calendar.data.local.entity.EventEntity
import com.kgs.calendar.data.local.entity.TaskEntity
import com.kgs.calendar.data.settings.TaskColorMode
import com.kgs.calendar.domain.model.CalendarViewMode
import com.kgs.calendar.domain.model.MAX_MULTI_DAY_COUNT
import com.kgs.calendar.domain.model.MIN_MULTI_DAY_COUNT
import com.kgs.calendar.domain.model.coerceMultiDayCount
import com.kgs.calendar.domain.model.dayAfterWeek
import com.kgs.calendar.domain.model.startOfWeek
import com.kgs.calendar.domain.model.timelineDayCount
import com.kgs.calendar.domain.model.timelineVisibleAnchor
import com.kgs.calendar.domain.task.taskPriorityIntensity
import com.kgs.calendar.ui.calendar.DayEndHour
import com.kgs.calendar.ui.calendar.DayPagerPageCount
import com.kgs.calendar.ui.calendar.DayStartHour
import com.kgs.calendar.ui.calendar.DefaultTaskDurationMillis as DEFAULT_TASK_DURATION_MILLIS
import com.kgs.calendar.ui.calendar.toDayDate
import com.kgs.calendar.ui.calendar.toDayPage
import com.kgs.calendar.ui.timeline.animateToDay
import com.kgs.calendar.ui.timeline.fallbackPagerSnapPageLimit
import com.kgs.calendar.ui.timeline.FullWeekPagerFlingBehavior
import com.kgs.calendar.ui.timeline.NearestDayFlingBehavior
import com.kgs.calendar.ui.timeline.FullWeekPagerGestureState
import com.kgs.calendar.ui.timeline.pagePosition
import com.kgs.calendar.ui.timeline.timelineSettledPageSelection
import com.kgs.calendar.ui.timeline.weekStartPageOffset
import com.kgs.calendar.ui.layout.buildAllDayViewportWindow
import com.kgs.calendar.ui.layout.rightEdgeSquashGeometry
import com.kgs.calendar.ui.model.orderedOverdueTasks
import com.kgs.calendar.ui.timeline.TimelineDraggedItemOrigin
import com.kgs.calendar.ui.timeline.NoOpTimelineTimedDragReporter
import com.kgs.calendar.ui.timeline.PinchSnapshot
import com.kgs.calendar.ui.timeline.TimelineDragPoint
import com.kgs.calendar.ui.timeline.TimelineDragReducer
import com.kgs.calendar.ui.timeline.TimelineDragSession
import com.kgs.calendar.ui.timeline.TimelineDraggedItem
import com.kgs.calendar.ui.timeline.TimelineDraggedItemKind
import com.kgs.calendar.ui.timeline.TimelineDragItemKey
import com.kgs.calendar.ui.timeline.key
import com.kgs.calendar.ui.timeline.TimelineDropTarget
import com.kgs.calendar.ui.timeline.TimelineTimedDragReporter
import com.kgs.calendar.ui.timeline.TimelineTimedDragStart
import com.kgs.calendar.ui.timeline.TimelineViewportState
import com.kgs.calendar.ui.timeline.updateVerticalPinch
import com.kgs.calendar.ui.time.LocalCalendarTimeSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import com.kgs.calendar.time.ZoneId
import com.kgs.calendar.time.DateTimeFormatter
import com.kgs.calendar.time.ChronoUnit
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import com.kgs.calendar.ui.theme.LocalAppFontFamily
import com.kgs.calendar.ui.platform.mouseDragScroll
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.material3.LocalTextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import kotlin.math.pow
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed

private val OverdueTasksFloatOffset = 6.dp
private val CalendarWeekMinimumFullLabelWidth = 88.dp
private val CalendarWeekCompactLabelWidth = 36.dp
private const val OverduePanelExpandedViewportFraction = 0.4f

private fun Modifier.clipTimelineViewport(topOverflow: Dp): Modifier = drawWithContent {
    clipRect(
        left = 0f,
        top = -topOverflow.toPx().coerceAtLeast(0f),
        right = size.width,
        bottom = size.height,
    ) {
        this@drawWithContent.drawContent()
    }
}

private data class TimelineRootDragLayout(
    val rootOrigin: TimelineDragPoint,
    val anchorPage: Int,
    val anchorOffsetPx: Float,
    val dayWidthPx: Float,
    val dayStepPx: Float,
    val sidebarWidthPx: Float,
    val dayHeaderHeightPx: Float,
    val fixedAllDayBoundaryY: Float,
    val sourceInsetXPx: Float,
    val initialPointerYPx: Float,
    val initialTimeScrollPx: Int,
    val sourceTopPx: Float,
    val sourceWidthPx: Float,
    val sourceHeightPx: Float,
)

private data class ActiveTimelineTimedDrag(
    val item: TimelineDraggedItem,
    val session: TimelineDragSession,
    val layout: TimelineRootDragLayout,
    val awaitingCommit: Boolean = false,
    /** The calendar's items when the card was dropped: the move has landed once they change. */
    val itemsAtDrop: Pair<Any?, Any?>? = null,
)

private interface TimelineVerticalPinchOwner {
    fun begin(upperY: Float, lowerY: Float): PinchSnapshot?
    fun update(snapshot: PinchSnapshot, upperY: Float, lowerY: Float)
    fun end()

    /** Ctrl and the mouse wheel: zooms by [factor] around [anchorY], gliding there like a pinch. */
    fun zoomBy(anchorY: Float, factor: Float)
}

val TimelineHourHeightDpSemanticsKey =
    SemanticsPropertyKey<Float>("TimelineHourHeightDp")
val TimelineScrollPxSemanticsKey =
    SemanticsPropertyKey<Int>("TimelineScrollPx")
val TimelineSelectedDayOffsetPxSemanticsKey =
    SemanticsPropertyKey<Int>("TimelineSelectedDayOffsetPx")

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TimelineView(
    state: CalendarUiState,
    // The active timeline view — Day (1 column) or ThreeDay (3 columns). The same composable
    // serves both; switching between them animates the column width rather than swapping.
    selectedView: CalendarViewMode,
    onDateSelected: (LocalDate) -> Unit,
    onViewSelected: (CalendarViewMode) -> Unit,
    onMultiDayCountChanged: (Int) -> Unit,
    onTaskStatusChanged: (TaskEntity, String) -> Unit,
    onEventMoved: (String, Long, LocalDate, LocalTime, LocalTime) -> Unit,
    onTaskMoved: (String, Long, LocalDate, LocalTime, LocalTime) -> Unit,
    onEventMovedAllDay: (String, Long, LocalDate) -> Unit,
    onTaskMovedAllDay: (String, Long, LocalDate) -> Unit,
    onSlotSelected: (LocalDate, LocalTime) -> Unit,
    onAllDaySlotSelected: (LocalDate) -> Unit,
    draftEvent: DraftEventSelection?,
    onDraftEventChanged: (DraftEventSelection) -> Unit,
    onDraftInteraction: () -> Unit,
    onDraftTap: () -> Unit,
    timelineBottomInset: Dp,
    onDetail: (DetailSheet) -> Unit,
    overdueTasksExpanded: Boolean = false,
    onOverdueTasksExpandedChange: (Boolean) -> Unit = {},
    // Hoisted so the vertical zoom (pinch) and scroll position are shared between the
    // 3-day and 1-day instances and survive the morph between them.
    timeScroll: androidx.compose.foundation.ScrollState,
    hourHeightDp: Float,
    onHourHeightChange: (Float) -> Unit,
    onTimeScrollChanged: (Int) -> Unit = {},
    initialTimeScrollMinute: Float = 9f * 60f,
    initialTimeScrollApplied: Boolean,
    onInitialTimeScrollApplied: () -> Unit,
    monthMorphDay: LocalDate,
    isLandscape: Boolean = false,
    landscapeCompactRequested: Boolean = false,
) {
    val scope = rememberCoroutineScope()
    // Under the start screen the saved view, day and number of days replace the defaults. Nobody sees or did that, so
    // it happens at once. Asked without waiting for the answer to change: the calendar needs no new frame then.
    val startScreen = LocalStartScreenShown.current
    val startsUp: () -> Boolean = { Snapshot.withoutReadObservation { startScreen() } }
    val calendarTime = LocalCalendarTimeSnapshot.current
    val now = calendarTime.nowMinute
    val density = LocalDensity.current
    val headerPresentation = timelineHeaderPresentation(
        isLandscape = isLandscape,
        landscapeCompactRequested = landscapeCompactRequested,
        showCalendarWeeks = state.showCalendarWeeks,
        weekdayLineHeight = with(density) { RegularDayHeaderSizes.weekdayLine.toDp() },
    )
    val headerRowWidths = if (headerPresentation.mode == TimelineDayHeaderMode.Portrait) null else dayHeaderRowWidths(LocalAppLocale.current)
    val animatedDayHeaderHeight by steadyDpAsState(
        targetValue = headerPresentation.height,
        animationSpec = tween(340, easing = MotionEmphasized),
        label = "timelineDayHeaderHeight",
    )
    val animatedWeekLabelHeight by steadyDpAsState(
        targetValue = headerPresentation.weekLabelHeight,
        animationSpec = tween(340, easing = MotionEmphasized),
        label = "timelineWeekLabelHeight",
    )
    val animatedMultiDayControlsTopOffset by steadyDpAsState(
        targetValue = headerPresentation.multiDayControlsTopOffset,
        animationSpec = tween(340, easing = MotionEmphasized),
        label = "timelineMultiDayControlsTopOffset",
    )
    val calendarWeekAlpha by steadyFloatAsState(
        targetValue = if (state.showCalendarWeeks) 1f else 0f,
        animationSpec = tween(220, easing = MotionStandard),
        label = "timelineWeekLabelAlpha",
    )
    val calendarWeekFontSize = headerPresentation.weekLabelFontSize
    var timelineRootOffset by remember { mutableStateOf(Offset.Zero) }
    var activeTimedDrag by remember { mutableStateOf<ActiveTimelineTimedDrag?>(null) }
    var rawDayViewportWidthPx by remember { mutableStateOf(0) }
    var gridViewportHeightPx by remember { mutableStateOf(0) }
    var timelineViewportHeightPx by remember { mutableStateOf(0) }
    val currentOnTimeScrollChanged = rememberUpdatedState(onTimeScrollChanged)
    val bodyScrollableState = rememberScrollableState { delta ->
        val consumed = timeScroll.dispatchRawDelta(-delta)
        currentOnTimeScrollChanged.value(timeScroll.value)
        -consumed
    }
    val daySpacingPx = with(density) { DayColumnSpacing.roundToPx().toFloat() }
    // The tapped day that is currently expanding into / collapsing out of the 1-day view, plus
    // the multi-day window it morphs within. Non-null only while that morph is playing; it zooms
    // the pager around the day's column. Cleared when the column-count animation settles.
    var morphContext by remember { mutableStateOf<DayMorphContext?>(null) }
    // The day that was selected when the morph began. Another one was chosen since, and stays.
    var selectedBeforeMorph by remember { mutableStateOf(state.selectedDate) }
    // The morph has reached its end: the pager takes on its new layout, one frame before the rest of
    // the timeline goes by the pager again.
    var morphLanded by remember { mutableStateOf(false) }
    // The timeline's OWN mode (Day vs ThreeDay), held independently of selectedView. When the app
    // switches away to month/agenda/tasks, the timeline keeps its last mode while it exits — so a
    // 1-day view collapses back into a month cell (and a 3-day view does NOT pretend to be a day).
    // selectedView is momentarily "Month" for the outgoing timeline, which would otherwise flip
    // this to 3-day and break the reverse morph.
    var timelineMode by remember {
        mutableStateOf(if (selectedView == CalendarViewMode.Day) CalendarViewMode.Day else CalendarViewMode.ThreeDay)
    }
    val isDayMode = timelineMode == CalendarViewMode.Day
    val isWeekMode = !isDayMode && state.weekViewEnabled
    val fullWeekPagingEnabled = isWeekMode && state.fullWeekSwipeEnabled
    val configuredMultiDayCount = state.multiDayCount.coerceMultiDayCount()
    val multiDayCount = timelineDayCount(
        viewMode = CalendarViewMode.ThreeDay,
        weekViewEnabled = state.weekViewEnabled,
        multiDayCount = configuredMultiDayCount,
    )
    val fallbackSnapPageLimit = fallbackPagerSnapPageLimit(
        isDayMode = isDayMode,
        weekViewEnabled = state.weekViewEnabled,
        configuredMultiDayCount = configuredMultiDayCount,
    )
    val targetDayCount = if (isDayMode) 1 else multiDayCount
    val dayEndGutterPx = daySpacingPx
    // Animate the column COUNT as a float between 1 and the configured multi-day count. The pager's fixed page size is
    // derived from it for the steady states; between the 1-day and the multi-day view, [morphContext]
    // zooms the pager so that the day can expand from ANY column.
    val animatedDayCount by steadyFloatAsState(
        targetValue = targetDayCount.toFloat(),
        animationSpec = if (startsUp()) snap() else tween(MorphDurationMs, easing = MorphEasing),
        label = "dayColumnCount",
    )
    // 0 = full multi-day, 1 = full 1-day. Derived from the animating count so everything that moves
    // with the days is always perfectly in step.
    val morphSpan = (multiDayCount - 1).coerceAtLeast(1).toFloat()
    val desktop = com.kgs.calendar.ui.desktop.LocalCalendarChrome.current == com.kgs.calendar.ui.desktop.CalendarChrome.Desktop
    val morphProgress = { ((multiDayCount - animatedDayCount) / morphSpan).coerceIn(0f, 1f) }
    // Day indexing (which dates are visible, all-day stacking) uses the integer target so the
    // content is correct for where we're heading; only the WIDTH interpolates.
    // Track the in-between count as the width animates (round up) so the visible-day window and
    // the all-day band reflect the slide — e.g. a neighbour day's all-day chips stay rendered
    // while it slides out, instead of snapping to the destination count the instant the morph
    // starts.
    // During a morph the pager keeps all days of the multi-day view, and is zoomed around the day that
    // expands or collapses (see DayMorphGeometry). The same cards stay on the screen all along, so none
    // of them fades, and only their sizes are worked out in each frame.
    val playingMorph = morphContext.takeUnless { morphLanded }
    val pagerColumns = when {
        playingMorph != null -> multiDayCount.toFloat()
        morphContext != null -> targetDayCount.toFloat()
        else -> animatedDayCount
    }
    val minDayWidthPx = with(density) { 32.dp.roundToPx() }
    val spacingPx = daySpacingPx.roundToInt()
    val pagerGeometry = dayColumnsGeometry(rawDayViewportWidthPx, pagerColumns, spacingPx, minDayWidthPx)
    val morphGeometry = morphContext?.let { ctx ->
        remember(rawDayViewportWidthPx, multiDayCount, ctx.expandSlot, spacingPx, minDayWidthPx) {
            DayMorphGeometry(
                multi = dayColumnsGeometry(rawDayViewportWidthPx, multiDayCount.toFloat(), spacingPx, minDayWidthPx),
                single = dayColumnsGeometry(rawDayViewportWidthPx, 1f, spacingPx, minDayWidthPx),
                expandSlot = ctx.expandSlot,
                spacingPx = spacingPx,
            )
        }
    }
    val dayViewportWidthPx = pagerGeometry.viewportWidthPx
    // In the 1-day view overlapping cards move next to each other as far as there is room. Only the day that
    // stays does so during a morph.
    val sideBySideColumns = if (isDayMode) {
        with(density) { (rawDayViewportWidthPx.toDp() / SideBySideCardMinWidth).toInt() }
    } else {
        1
    }
    val sideBySideDay = playingMorph?.let { it.days[it.expandSlot] }
    val clampedDayCount = ceil(pagerColumns).roundToInt().coerceIn(1, MAX_MULTI_DAY_COUNT)
    val pagerDayWidthPx = pagerGeometry.dayWidthPx.toFloat()
    val pagerDayStepPx = pagerGeometry.dayStepPx.toFloat()
    // Derive the pager anchor from the active timeline policy, not visibleRange.startDate. The
    // loaded range is intentionally wider than the displayed window for morphs, so its start may
    // be several days earlier than either the focused date or the aligned week anchor.
    val selectedAnchorDate = timelineVisibleAnchor(
        date = state.selectedDate,
        viewMode = timelineMode,
        weekViewEnabled = state.weekViewEnabled,
        fullWeekSwipeEnabled = state.fullWeekSwipeEnabled,
        firstDayOfWeek = state.firstDayOfWeek,
    )
    val selectedPage = selectedAnchorDate.toDayPage()
    // A fixed week moves by a few days for as long as that makes room for the editor beside its
    // wireframe, and goes back afterwards. Its first day and those few days.
    var weekShift by remember { mutableStateOf(selectedPage to 0) }
    val pagerPage = selectedPage + if (fullWeekPagingEnabled && weekShift.first == selectedPage) weekShift.second else 0
    val pagerState = rememberPagerState(initialPage = selectedPage, pageCount = { DayPagerPageCount })
    val alignedWeekPageOffset = remember(state.firstDayOfWeek) {
        weekStartPageOffset(state.firstDayOfWeek)
    }
    val fullWeekGestureState = remember(alignedWeekPageOffset, fullWeekPagingEnabled) {
        FullWeekPagerGestureState(
            initialAnchorPage = selectedPage,
            pageCount = DayPagerPageCount,
            weekStartPageOffset = alignedWeekPageOffset,
        )
    }
    val fullWeekFlingBehavior = remember(pagerState, fullWeekGestureState) {
        FullWeekPagerFlingBehavior(
            pagerState = pagerState,
            gestureState = fullWeekGestureState,
            animationSpec = tween(durationMillis = 320, easing = MotionEmphasized),
        )
    }
    val pagerFlings = PagerDefaults.flingBehavior(
        state = pagerState,
        pagerSnapDistance = PagerSnapDistance.atMost(fallbackSnapPageLimit),
        snapAnimationSpec = tween(durationMillis = 240, easing = MotionEmphasized),
    )
    val fallbackPagerFlingBehavior = remember(pagerState, pagerFlings, density) {
        NearestDayFlingBehavior(
            pagerState = pagerState,
            flings = pagerFlings,
            animationSpec = tween(durationMillis = 240, easing = MotionEmphasized),
            // The pager's own limit between a drag and a throw.
            minimumFlingVelocity = with(density) { 400.dp.toPx() },
        )
    }
    var programmaticTargetPage by remember { mutableStateOf<Int?>(null) }
    var handledWidgetDateNavigationSerial by remember { mutableStateOf(0) }
    val latestMorphContext by rememberUpdatedState(morphContext)
    val latestSelectedDate by rememberUpdatedState(state.selectedDate)
    val latestSelectedPage by rememberUpdatedState(selectedPage)
    val latestPagerPage by rememberUpdatedState(pagerPage)

    LaunchedEffect(selectedPage, fullWeekPagingEnabled, fullWeekGestureState) {
        if (fullWeekPagingEnabled) fullWeekGestureState.resetAnchor(selectedPage)
    }

    LaunchedEffect(pagerState, fullWeekGestureState, fullWeekPagingEnabled) {
        if (!fullWeekPagingEnabled) return@LaunchedEffect
        pagerState.interactionSource.interactions.collect { interaction ->
            when (interaction) {
                is DragInteraction.Start -> fullWeekGestureState.beginGesture(
                    pagePosition = pagerState.pagePosition(),
                    settledPage = pagerState.settledPage,
                )
                is DragInteraction.Stop ->
                    fullWeekGestureState.recordGesturePosition(pagerState.pagePosition())
                is DragInteraction.Cancel -> fullWeekGestureState.cancelGesture()
            }
        }
    }

    LaunchedEffect(pagerState, fullWeekGestureState, fullWeekPagingEnabled) {
        if (!fullWeekPagingEnabled) return@LaunchedEffect
        snapshotFlow { pagerState.pagePosition() }
            .collect(fullWeekGestureState::recordGesturePosition)
    }
    // Where the days are right now. It changes in every frame of a swipe or a morph, so only the few
    // parts of the timeline that move with the days ask for it (each in a FrameScope of its own).
    val dayColumns: () -> DayColumnsFrame = {
        val ctx = morphContext
        if (ctx != null && morphGeometry != null) {
            val frame = morphGeometry.at(morphProgress())
            DayColumnsFrame(
                anchorPage = ctx.days.first().toDayPage(),
                anchorOffsetPx = frame.leftPx(0).toFloat(),
                dayWidthPx = frame.dayWidthPx.toFloat(),
                dayStepPx = frame.dayStepPx.toFloat(),
                viewportWidthPx = frame.viewportWidthPx.toFloat(),
            )
        } else {
            // Keep one physical page as the geometry anchor until it actually leaves the viewport.
            // PagerState.currentPage changes near the middle of a swipe and can briefly get ahead of the
            // layout offsets, which makes viewport-spanning cards correct their x position at settlement.
            val first = pagerState.layoutInfo.visiblePagesInfo.minByOrNull { it.offset }
            DayColumnsFrame(
                anchorPage = (first?.index ?: pagerState.currentPage).coerceIn(0, DayPagerPageCount - 1),
                anchorOffsetPx = first?.offset?.toFloat() ?: (-pagerState.currentPageOffsetFraction * pagerDayStepPx),
                dayWidthPx = pagerDayWidthPx,
                dayStepPx = pagerDayStepPx,
                viewportWidthPx = dayViewportWidthPx.toFloat(),
            )
        }
    }
    fun DayColumnsFrame.visiblePages(): List<Int> {
        val pageBuffer = clampedDayCount + 2
        return buildAllDayViewportWindow(
            anchorPage = anchorPage,
            anchorOffsetPx = anchorOffsetPx,
            dayWidthPx = dayWidthPx,
            dayStepPx = dayStepPx,
            viewportWidthPx = viewportWidthPx,
            bufferStartPage = (anchorPage - pageBuffer).coerceAtLeast(0),
            bufferEndPage = (anchorPage + pageBuffer).coerceAtMost(DayPagerPageCount - 1),
            renderBleedPx = 0f,
            layoutViewportWidthPx = (viewportWidthPx - dayEndGutterPx).coerceAtLeast(0f),
        ).layoutPages
    }
    // The all-day area takes the height of the days that will be shown at the end of a morph, once,
    // together with the columns.
    val pagerVisibleDays = morphContext?.let { ctx ->
        if (isDayMode) listOf(ctx.days[ctx.expandSlot]) else ctx.days
    } ?: remember(pagerGeometry, clampedDayCount) {
        derivedStateOf { dayColumns().visiblePages().map { it.toDayDate() } }
    }.value
    val visibleStartDate = pagerVisibleDays.minOrNull() ?: state.selectedDate
    val visibleEndDate = pagerVisibleDays.maxOrNull() ?: visibleStartDate.plusDays((clampedDayCount - 1).toLong())
    val daysInSight = remember { DaysInSight() }
    // A morph to several days shows them from its start, though its first frame still has the 1-day view's layout.
    daysInSight.days = morphContext?.takeIf { it.targetMode != CalendarViewMode.Day }?.let { it.days.first()..it.days.last() }
        ?: (visibleStartDate..visibleEndDate)
    val overdueTasks = remember(state.scheduledOpenTasks, state.missedTaskOccurrences, calendarTime.today, calendarTime.revision) {
        orderedOverdueTasks(
            tasks = state.scheduledOpenTasks + state.missedTaskOccurrences,
            today = calendarTime.today,
            zoneId = ZoneId.systemDefault(),
        )
    }
    val eventsByDay = remember(state.events) { state.events.indexEventsByDay() }
    val calendarTasks = remember(state.datedTasks, state.showCompletedTasksInCalendar) {
        if (state.showCompletedTasksInCalendar) state.datedTasks else state.datedTasks.filterNot { it.isCompleted }
    }
    val tasksByDay = remember(calendarTasks) { calendarTasks.indexTasksByDay() }
    var allDayExpanded by remember { mutableStateOf(false) }
    val allDayAreaLayout = remember(pagerVisibleDays, state.events, calendarTasks, state.maxVisibleAllDayItems, allDayExpanded, draftEvent, clampedDayCount) {
        pagerVisibleDays.allDayAreaLayout(
            events = state.events,
            tasks = calendarTasks,
            maxVisibleItems = state.maxVisibleAllDayItems,
            expanded = allDayExpanded,
            draftDate = draftEvent?.takeIf { it.allDay }?.date,
        )
    }
    val baseAllDayHeight = allDayAreaLayout.height
    val collapsedViewportRows = allDayAreaLayout.scene
        ?.let { maxOf(it.metrics.collapsedRowCount, allDayAreaLayout.draftRows).toFloat() } ?: 0f
    val collapsedViewportHeight = if (collapsedViewportRows == 0f) 22.dp else (collapsedViewportRows * 29f + 10f).dp
    val visibleReservation = activeTimedDrag?.session?.reservation
        ?.takeIf { reservation -> reservation.date in pagerVisibleDays }
    val visibleAllDayHeight = visibleReservation
        ?.minimumViewportHeight()
        ?.let { reservationHeight -> maxOf(baseAllDayHeight, reservationHeight) }
        ?: baseAllDayHeight
    val requestedAllDayHeight = if (headerPresentation.showAllDaySection) visibleAllDayHeight else 0.dp
    val allDayHasOverflow = headerPresentation.showAllDaySection && remember(
        clampedDayCount,
        pagerVisibleDays,
        state.events,
        calendarTasks,
        state.maxVisibleAllDayItems,
    ) {
        pagerVisibleDays.hasAllDayOverflow(state.events, calendarTasks, state.maxVisibleAllDayItems)
    }
    val allDayArrowRotation by steadyFloatAsState(
        targetValue = if (allDayExpanded) 180f else 0f,
        animationSpec = tween(MotionMedium, easing = MotionEmphasized),
        label = "allDayArrowRotation",
    )
    // The section boundary keeps its normal easing. While it grows, the overlay is temporarily
    // allowed to draw the newly active rows below that boundary so they are never clipped.
    val animatedRestingAllDayHeight by steadyDpAsState(
        targetValue = requestedAllDayHeight,
        animationSpec = tween(MorphDurationMs, easing = MorphEasing),
        label = "allDayHeight",
    )
    val collapsedHeightWeight by steadyFloatAsState(
        targetValue = if (allDayExpanded) 0f else 1f,
        animationSpec = tween(MorphDurationMs, easing = MorphEasing),
        label = "allDayCollapsedHeightWeight",
    )
    val reservedViewportHeight = visibleReservation?.minimumViewportHeight()
        ?.let { maxOf(collapsedViewportHeight, it) } ?: collapsedViewportHeight
    // Only expansion uses a clock. Releasing an empty row follows the finger exactly,
    // including holds and reversals, and moves the timed grid with the same boundary.
    val releasableHeight = if (headerPresentation.showAllDaySection) {
        val restingRows = allDayAreaLayout.scene?.metrics?.collapsedRowCount ?: 0
        val restingHeight = if (restingRows == 0) 22.dp else (restingRows * 29 + 10).dp
        (restingHeight - reservedViewportHeight).coerceAtLeast(0.dp)
    } else 0.dp
    // Read while laying out, so a changing height moves the timeline without recomposing it.
    val animatedAllDayHeight: () -> Dp = {
        (animatedRestingAllDayHeight - releasableHeight * collapsedHeightWeight).coerceAtLeast(0.dp)
    }
    val timedGridTopOffset: () -> Dp = { animatedDayHeaderHeight + animatedAllDayHeight() }
    BackHandler(enabled = overdueTasksExpanded) {
        onOverdueTasksExpandedChange(false)
    }
    val minHourHeightDp = if (gridViewportHeightPx > 0) {
        max(AbsoluteMinHourRowHeightDp, with(density) { gridViewportHeightPx.toDp().value } / (DayEndHour - DayStartHour + 1))
    } else {
        AbsoluteMinHourRowHeightDp
    }

    LaunchedEffect(minHourHeightDp) {
        if (hourHeightDp < minHourHeightDp) onHourHeightChange(minHourHeightDp)
    }

    // What the days were last placed for: the page and the view.
    val placedFor = remember { arrayOf(pagerPage to timelineMode) }
    LaunchedEffect(pagerPage, morphContext, state.dateNavigationSerial, dayViewportWidthPx, timelineMode) {
        val onlyTheWidthChanged = placedFor[0] == pagerPage to timelineMode
        placedFor[0] = pagerPage to timelineMode
        // A morph owns the visible timeline until its final handoff, and moves the hidden pager itself.
        if (morphContext != null) return@LaunchedEffect
        if (state.dateNavigationSerial > handledWidgetDateNavigationSerial) {
            handledWidgetDateNavigationSerial = state.dateNavigationSerial
            programmaticTargetPage = pagerPage
            pagerState.scrollToPage(pagerPage)
            programmaticTargetPage = null
            return@LaunchedEffect
        }
        if (startsUp()) {
            programmaticTargetPage = pagerPage
            pagerState.scrollToPage(pagerPage)
            programmaticTargetPage = null
            return@LaunchedEffect
        }
        // A resized viewport (e.g. a desktop pane dragged wider) keeps the pager's offset as a
        // fraction of the old page: snap back, so no sliver of the neighbouring day shows.
        if (pagerState.currentPage == pagerPage &&
            !pagerState.isScrollInProgress &&
            abs(pagerState.currentPageOffsetFraction) > 0.001f
        ) {
            programmaticTargetPage = pagerPage
            pagerState.scrollToPage(pagerPage)
            programmaticTargetPage = null
            return@LaunchedEffect
        }
        // A swipe goes on to its own day, which isn't the chosen one before it ends there.
        if (onlyTheWidthChanged && programmaticTargetPage == null && pagerState.isScrollInProgress) return@LaunchedEffect
        // A move that was under way goes on: it ends on its day, whatever began this effect anew.
        if (programmaticTargetPage != null || pagerState.currentPage != pagerPage && pagerState.settledPage != pagerPage) {
            programmaticTargetPage = pagerPage
            val distance = pagerPage - pagerState.currentPage
            try {
                if (abs(distance) > 8) {
                    pagerState.scrollToPage(pagerPage - distance.coerceIn(-3, 3))
                }
                pagerState.animateToDay(pagerPage, tween(durationMillis = 320, easing = MotionEmphasized))
            } catch (stopped: CancellationException) {
                // Either this effect begins anew, or a finger took hold of the days: then it decides where they stay.
                currentCoroutineContext().ensureActive()
            }
            programmaticTargetPage = null
        }
    }

    val reachedDayCount by remember(targetDayCount) {
        androidx.compose.runtime.derivedStateOf { abs(animatedDayCount - targetDayCount) < 0.001f }
    }
    // Worked out here and not in the effect: that may run after the mode has already changed again, and
    // would compare it with the column count from before, which ends the morph before it starts.
    val morphArrived = reachedDayCount && morphContext?.targetMode == timelineMode
    LaunchedEffect(morphContext, morphArrived, targetDayCount, selectedPage, state.selectedDate) {
        val ctx = morphContext
        if (ctx != null && morphArrived) {
            programmaticTargetPage = ctx.targetAnchorDate.toDayPage()
            morphLanded = true
            if (state.selectedDate != ctx.targetSelectedDate && state.selectedDate == selectedBeforeMorph) {
                // Commit the selected date only after the visual morph has reached its target.
                // Updating it at tap-time makes middle/right columns relocate to the pager's
                // left edge before their expansion animation begins.
                // Nobody chose this day: a morph that is turned around now still leads back.
                selectedBeforeMorph = ctx.targetSelectedDate
                onDateSelected(ctx.targetSelectedDate)
                return@LaunchedEffect
            }
            // One frame for the pager to be laid out anew, before the rest goes by its layout.
            repeat(2) { withFrameNanos { } }
            morphContext = null
            morphLanded = false
            programmaticTargetPage = null
        }
    }

    // The pager's position belongs to its columns: it changes right after they are composed and before
    // they are laid out, so no frame shows one without the other.
    DisposableEffect(morphContext, morphLanded) {
        morphContext?.let { ctx ->
            val page = (if (morphLanded) ctx.targetAnchorDate else ctx.days.first()).toDayPage()
            if (pagerState.currentPage != page || pagerState.currentPageOffsetFraction != 0f) pagerState.requestScrollToPage(page)
        }
        onDispose { }
    }

    LaunchedEffect(gridViewportHeightPx, hourHeightDp, timeScroll.maxValue) {
        if (!initialTimeScrollApplied && gridViewportHeightPx > 0 && timeScroll.maxValue > 0) {
            val target = with(density) {
                (((initialTimeScrollMinute / 60f) - DayStartHour) * hourHeightDp).dp.roundToPx()
            }
            timeScroll.scrollTo(target.coerceIn(0, timeScroll.maxValue))
            currentOnTimeScrollChanged.value(timeScroll.value)
            onInitialTimeScrollApplied()
        }
    }
    var pinchTargetScrollPx by remember(timeScroll) { mutableFloatStateOf(Float.NaN) }
    val currentPinchBegin = rememberUpdatedState<(Float, Float) -> PinchSnapshot?>(
        newValue = pinchBegin@ { upperY, lowerY ->
            if (gridViewportHeightPx <= 0) return@pinchBegin null
            scope.launch { timeScroll.stopScroll() }
            pinchTargetScrollPx = timeScroll.value.toFloat()
            PinchSnapshot.begin(
                upperY = upperY,
                lowerY = lowerY,
                viewport = TimelineViewportState(
                    hourHeightPx = with(density) { hourHeightDp.dp.toPx() },
                    scrollPx = timeScroll.value.toFloat(),
                ),
                contentStartMinute = DayStartHour * 60,
                contentEndMinute = (DayEndHour + 1) * 60,
                viewportHeightPx = gridViewportHeightPx.toFloat(),
                minHourHeightPx = with(density) { minHourHeightDp.dp.toPx() },
                maxHourHeightPx = with(density) { MaxHourRowHeightDp.dp.toPx() },
                contentTopY = with(density) { timedGridTopOffset().toPx() },
            )
        },
    )
    val currentPinchUpdate = rememberUpdatedState<(PinchSnapshot, Float, Float) -> Unit>(
        newValue = { snapshot, upperY, lowerY ->
            val update = updateVerticalPinch(snapshot, upperY, lowerY)
            pinchTargetScrollPx = update.viewport.scrollPx
            onHourHeightChange(with(density) { update.viewport.hourHeightPx.toDp().value })
            timeScroll.dispatchRawDelta(update.viewport.scrollPx - timeScroll.value)
            currentOnTimeScrollChanged.value(timeScroll.value)
        },
    )
    val verticalPinchOwner = remember {
        object : TimelineVerticalPinchOwner {
            override fun begin(upperY: Float, lowerY: Float): PinchSnapshot? =
                currentPinchBegin.value(upperY, lowerY)

            override fun update(snapshot: PinchSnapshot, upperY: Float, lowerY: Float) {
                currentPinchUpdate.value(snapshot, upperY, lowerY)
            }

            override fun end() {
                val targetScrollPx = pinchTargetScrollPx
                if (!targetScrollPx.isFinite()) return
                scope.launch {
                    withFrameNanos { }
                    timeScroll.scrollTo(targetScrollPx.roundToInt().coerceIn(0, timeScroll.maxValue))
                    currentOnTimeScrollChanged.value(timeScroll.value)
                    pinchTargetScrollPx = Float.NaN
                }
            }

            // The wheel zoom is a pinch whose fingers glide apart (or together) over a few frames.
            private var wheelSnapshot: PinchSnapshot? = null
            private var wheelAnchorY = 0f
            private var wheelScale = 1f
            private var wheelTarget = 1f
            private var wheelGliding = false

            override fun zoomBy(anchorY: Float, factor: Float) {
                val snapshot = wheelSnapshot ?: begin(anchorY - WheelZoomSpanPx, anchorY + WheelZoomSpanPx)?.also {
                    wheelSnapshot = it
                    wheelAnchorY = anchorY
                    wheelScale = 1f
                    wheelTarget = 1f
                } ?: return
                val startHeight = snapshot.initialViewport.hourHeightPx
                wheelTarget = (wheelTarget * factor)
                    .coerceIn(snapshot.minHourHeightPx / startHeight, snapshot.maxHourHeightPx / startHeight)
                if (wheelGliding) return
                wheelGliding = true
                scope.launch {
                    while (true) {
                        withFrameNanos { }
                        val remaining = wheelTarget - wheelScale
                        wheelScale = if (abs(remaining) < 0.002f) wheelTarget else wheelScale + remaining * 0.3f
                        update(snapshot, wheelAnchorY - WheelZoomSpanPx * wheelScale, wheelAnchorY + WheelZoomSpanPx * wheelScale)
                        if (wheelScale == wheelTarget) break
                    }
                    wheelSnapshot = null
                    wheelGliding = false
                    end()
                }
            }
        }
    }
    LaunchedEffect(pinchTargetScrollPx, timeScroll.maxValue) {
        if (!pinchTargetScrollPx.isFinite()) return@LaunchedEffect
        val target = pinchTargetScrollPx.roundToInt().coerceIn(0, timeScroll.maxValue)
        timeScroll.dispatchRawDelta((target - timeScroll.value).toFloat())
        currentOnTimeScrollChanged.value(timeScroll.value)
    }
    var previousTimelineInsetPx by remember { mutableStateOf(0) }
    LaunchedEffect(timelineBottomInset, gridViewportHeightPx) {
        val insetPx = with(density) { timelineBottomInset.roundToPx() }
        val delta = insetPx - previousTimelineInsetPx
        if (delta != 0 && gridViewportHeightPx > 0 && timeScroll.maxValue > 0) {
            withFrameNanos { }
            timeScroll.animateScrollTo((timeScroll.value + delta).coerceIn(0, timeScroll.maxValue))
            currentOnTimeScrollChanged.value(timeScroll.value)
        }
        previousTimelineInsetPx = insetPx
    }

    LaunchedEffect(pagerState, fullWeekGestureState, fullWeekPagingEnabled) {
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .collect { page ->
                if (fullWeekPagingEnabled) fullWeekGestureState.onSettled(page)
                // Header morphs deliberately resize the pager columns. That internal relayout can
                // change settledPage even though the user did not horizontally scroll. Treating it
                // like a swipe is the legacy focus behavior that moves a tapped middle/right date
                // to the left before its 1-day morph. During a morph, the explicit handoff effect
                // above is the sole owner of selected-date updates.
                if (latestMorphContext != null) return@collect
                val target = programmaticTargetPage
                if (target != null) {
                    if (page == target) programmaticTargetPage = null
                    return@collect
                }
                if (page == latestPagerPage) return@collect
                weekShift = latestSelectedPage to 0
                // The programmatic move above clears its target as soon as its animation returns,
                // which can be before this collector sees the new settled page. Comparing with the
                // current selection's anchor page keeps that late echo from selecting the week's
                // first day instead of the chosen date.
                timelineSettledPageSelection(
                    settledPage = page,
                    selectedAnchorPage = latestSelectedPage,
                    selectedDate = latestSelectedDate,
                )?.let(onDateSelected)
            }
    }

    LocalItemContextMenu.current?.anchors?.let { anchors ->
        val days = dayColumnsGeometry(rawDayViewportWidthPx, targetDayCount.toFloat(), spacingPx, minDayWidthPx)
        val morphPage = morphContext?.targetAnchorDate?.toDayPage()
        val page = morphPage ?: pagerPage
        KeepEditorBeside(
            anchors = anchors,
            draftPage = draftEvent?.date?.toDayPage(),
            basePage = morphPage ?: selectedPage,
            page = page,
            days = EditorDays(
                left = timelineRootOffset.x + with(density) { TimeSidebarWidth.toPx() },
                dayWidth = if (days.viewportWidthPx > 0) days.dayWidthPx.toFloat() else 0f,
                dayStep = days.dayStepPx.toFloat(),
                count = targetDayCount,
            ),
            canShift = !isDayMode,
            settled = { pagerState.settledPage == page },
            swiped = { pagerState.isScrollInProgress && programmaticTargetPage == null },
            morphing = morphContext != null,
            onShift = { shift ->
                when {
                    fullWeekPagingEnabled -> weekShift = selectedPage to shift
                    // Like a swipe there, so the timeline also stays there when the editor closes.
                    shift != 0 -> onDateSelected((selectedPage + shift).toDayDate())
                }
            },
        )
    }

    // The day view can't make room by moving a few days. A turned screen may start it anew after several days,
    // on the first of them, while the wireframe was on a later one. A morph says itself which day it opens.
    val editorOnScreen = LocalItemContextMenu.current?.anchors?.editor != null
    val currentDraftDate by rememberUpdatedState(draftEvent?.date)
    LaunchedEffect(editorOnScreen, isDayMode) {
        if (!editorOnScreen || !isDayMode || latestMorphContext != null) return@LaunchedEffect
        val date = currentDraftDate ?: return@LaunchedEffect
        val away = date.toDayPage() - latestSelectedDate.toDayPage()
        if (away != 0 && kotlin.math.abs(away) < MAX_MULTI_DAY_COUNT) onDateSelected(date)
    }

    // The wireframe is what the open editor is about: one that isn't on the screen, because the screen
    // was turned or folded or the hours were scrolled elsewhere, comes into sight.
    val latestDraft by rememberUpdatedState(draftEvent)
    LaunchedEffect(editorOnScreen, gridViewportHeightPx, initialTimeScrollApplied) {
        if (!editorOnScreen || gridViewportHeightPx <= 0 || !initialTimeScrollApplied) return@LaunchedEffect
        withFrameNanos { }
        val draft = latestDraft?.takeIf { !it.allDay } ?: return@LaunchedEffect
        val hourPx = with(density) { hourHeightDp.dp.toPx() }
        val top = (draft.start.minuteOfDay() / 60f - DayStartHour) * hourPx
        val bottom = (draft.end.minuteOfDay() / 60f - DayStartHour) * hourPx
        if (bottom > timeScroll.value && top < timeScroll.value + gridViewportHeightPx) return@LaunchedEffect
        val target = ((top + bottom - gridViewportHeightPx) / 2f).roundToInt()
        timeScroll.animateScrollTo(target.coerceIn(0, timeScroll.maxValue), tween(320, easing = MotionEmphasized))
        currentOnTimeScrollChanged.value(timeScroll.value)
    }

    // Shows [context]'s first frame, which looks exactly like the view before it, and starts the
    // animation in the next one: days that come into view are composed before anything moves.
    suspend fun startMorph(context: DayMorphContext, onStart: () -> Unit = {}) {
        val alreadyMorphing = morphContext != null
        if (!alreadyMorphing) selectedBeforeMorph = state.selectedDate
        morphContext = context
        morphLanded = false
        programmaticTargetPage = context.days.first().toDayPage()
        if (!alreadyMorphing) withFrameNanos { }
        timelineMode = context.targetMode
        onStart()
    }

    // Turns a morph that is still playing around, from where it is.
    fun reversedMorph(context: DayMorphContext): DayMorphContext = if (timelineMode == CalendarViewMode.Day) {
        val anchor = context.days.first()
        context.copy(
            targetMode = CalendarViewMode.ThreeDay,
            targetAnchorDate = anchor,
            targetSelectedDate = state.selectedDate.takeIf {
                timelineVisibleAnchor(
                    it, CalendarViewMode.ThreeDay, state.weekViewEnabled, state.fullWeekSwipeEnabled, state.firstDayOfWeek,
                ) == anchor
            } ?: anchor,
        )
    } else {
        val day = context.days[context.expandSlot]
        context.copy(targetMode = CalendarViewMode.Day, targetAnchorDate = day, targetSelectedDate = day)
    }

    // Expands [day] to the 1-day view, zooming out of its current column in place; null when it isn't shown.
    fun expandMorph(day: LocalDate, leftmost: LocalDate = visibleStartDate): DayMorphContext? {
        val slot = ChronoUnit.DAYS.between(leftmost, day).toInt()
        if (slot !in 0 until multiDayCount) return null
        return DayMorphContext(
            days = (0 until multiDayCount).map { leftmost.plusDays(it.toLong()) },
            expandSlot = slot,
            targetMode = CalendarViewMode.Day,
            targetAnchorDate = day,
            targetSelectedDate = day,
        )
    }

    // The same for the day of an open editor's wireframe. A turned screen shows fewer days and maybe not this
    // one: it is then their last. Null without an editor, or once the user has left its day behind.
    fun expandDraftMorph(): DayMorphContext? {
        val day = draftEvent?.date?.takeIf { editorOnScreen } ?: return null
        val away = ChronoUnit.DAYS.between(visibleStartDate, day)
        if (away !in 0 until MAX_MULTI_DAY_COUNT) return null
        return expandMorph(day, leftmost = visibleStartDate.plusDays((away - multiDayCount + 1).coerceAtLeast(0)))
    }

    // Collapses [day] into its column of the days from [anchor] on.
    fun collapseMorph(day: LocalDate, anchor: LocalDate, selectedDate: LocalDate): DayMorphContext {
        val days = (0 until multiDayCount).map { anchor.plusDays(it.toLong()) }
        return DayMorphContext(
            days = days,
            expandSlot = days.indexOf(day).coerceAtLeast(0),
            targetMode = CalendarViewMode.ThreeDay,
            targetAnchorDate = anchor,
            targetSelectedDate = selectedDate,
        )
    }

    // Tapping a day header morphs between 3-day and 1-day. We capture which day was tapped and
    // its column slot so it can expand FROM that position (not force it leftmost).
    val onHeaderTap: (LocalDate) -> Unit = { day ->
        val playing = morphContext
        val context = when {
            playing != null -> reversedMorph(playing)
            // Collapse to multi-day or Week while preserving this day's target column.
            isDayMode -> (if (state.weekViewEnabled) day.startOfWeek(state.firstDayOfWeek) else day)
                .let { anchor -> collapseMorph(day, anchor, selectedDate = anchor) }
            else -> expandMorph(day)
        }
        if (context != null) {
            // The persisted view setting follows the local mode instead of driving the animation,
            // so a tapped middle/right date cannot be focused left first.
            scope.launch { startMorph(context) { onViewSelected(context.targetMode) } }
        }
    }

    // About a dozen days are composed. What they get stays the same, so that only the ones that change are composed anew.
    val headerTap = rememberHandler(onHeaderTap)
    val currentDayWidthPx by rememberUpdatedState(pagerDayWidthPx)
    val dayWidthNow: () -> Float = remember { { currentDayWidthPx } }

    // The view changed elsewhere: the view switcher, the sidebar or a shortcut. Between the 1-day and
    // the multi-day view it is the same morph, around the selected day.
    var shownView by remember { mutableStateOf(selectedView) }
    var dayBeforeWeek by remember { mutableStateOf<LocalDate?>(null) }
    LaunchedEffect(selectedView) {
        val previousView = shownView
        shownView = selectedView
        if (selectedView != CalendarViewMode.Day && selectedView != CalendarViewMode.ThreeDay) return@LaunchedEffect
        if (previousView == CalendarViewMode.Day && selectedView == CalendarViewMode.ThreeDay) {
            // The selected day may already be the week's first; the one that was open is still on the screen.
            dayBeforeWeek = morphContext?.let { it.days[it.expandSlot] } ?: visibleStartDate
        }
        if (selectedView == timelineMode) return@LaunchedEffect
        val betweenTimelines = previousView == CalendarViewMode.Day || previousView == CalendarViewMode.ThreeDay
        val playing = morphContext
        val context = when {
            !betweenTimelines || rawDayViewportWidthPx <= 0 || startsUp() -> null
            playing != null -> reversedMorph(playing)
            // A week has its first day selected, unless the user chose another one, say in the small calendar.
            selectedView == CalendarViewMode.Day -> expandDraftMorph() ?: expandMorph(
                state.selectedDate.takeUnless { state.weekViewEnabled && it == visibleStartDate }
                    ?: dayAfterWeek(visibleStartDate, dayBeforeWeek, calendarTime.today),
            )
            // The day is only selected once its column is where it belongs.
            visibleStartDate != state.selectedDate -> null
            else -> collapseMorph(
                day = state.selectedDate,
                anchor = timelineVisibleAnchor(
                    state.selectedDate, CalendarViewMode.ThreeDay, state.weekViewEnabled,
                    state.fullWeekSwipeEnabled, state.firstDayOfWeek,
                ),
                selectedDate = state.selectedDate,
            )
        }
        if (context != null) {
            startMorph(context)
        } else {
            morphContext = null
            morphLanded = false
            timelineMode = selectedView
        }
    }

    val todayDate = calendarTime.today
    val todayPage = todayDate.toDayPage()
    fun visibleTodayGeometry(columns: DayColumnsFrame): VisibleTodayGeometry? {
        if (columns.viewportWidthPx <= 0f) return null
        val geometry = CurrentLineGeometry(leftPx = columns.leftPx(todayPage), widthPx = columns.dayWidthPx)
        val visibleLeftPx = max(geometry.leftPx, 0f)
        val visibleRightPx = min(geometry.leftPx + geometry.widthPx, columns.viewportWidthPx)
        val visibleWidthPx = (visibleRightPx - visibleLeftPx).coerceAtLeast(0f)
        if (visibleWidthPx <= 0f) return null
        return VisibleTodayGeometry(
            full = geometry,
            leftPx = visibleLeftPx,
            widthPx = visibleWidthPx,
            visibleFraction = (visibleWidthPx / geometry.widthPx.coerceAtLeast(1f)).coerceIn(0f, 1f),
        )
    }
    val overduePanelExpansionProgress by steadyFloatAsState(
        targetValue = if (overdueTasksExpanded) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (overdueTasksExpanded) 380 else 320,
            easing = MotionEmphasized,
        ),
        label = "overduePanelExpansionProgress",
    )

    val timedDragReducer = remember(density) {
        TimelineDragReducer(
            entryMarginPx = with(density) { 12.dp.toPx() },
            exitMarginPx = with(density) { 16.dp.toPx() },
        )
    }
    val currentDragStart = rememberUpdatedState<(TimelineTimedDragStart) -> Boolean>(
        newValue = dragStart@ { start ->
            if (morphContext != null || pagerDayWidthPx <= 0f) return@dragStart false
            val firstPage = pagerState.layoutInfo.visiblePagesInfo.minByOrNull { it.offset }
            val anchorPage = firstPage?.index ?: pagerState.currentPage
            val anchorOffsetPx = firstPage?.offset?.toFloat() ?: 0f
            val sidebarWidthPx = with(density) { TimeSidebarWidth.toPx() }
            // The pager's whole-pixel days, so a dragged card stays on the columns it crosses.
            val dayStepPx = pagerDayStepPx
            val rootOrigin = TimelineDragPoint(timelineRootOffset.x, timelineRootOffset.y)
            val sourcePageLeft = sidebarWidthPx + anchorOffsetPx +
                (start.item.sourceDate.toDayPage() - anchorPage) * dayStepPx
            val sourceLeft = start.cardBoundsInRoot.left - rootOrigin.x
            val layout = TimelineRootDragLayout(
                rootOrigin = rootOrigin,
                anchorPage = anchorPage,
                anchorOffsetPx = anchorOffsetPx,
                dayWidthPx = pagerDayWidthPx,
                dayStepPx = dayStepPx,
                sidebarWidthPx = sidebarWidthPx,
                dayHeaderHeightPx = with(density) { animatedDayHeaderHeight.toPx() },
                fixedAllDayBoundaryY = with(density) { timedGridTopOffset().toPx() },
                sourceInsetXPx = sourceLeft - sourcePageLeft,
                initialPointerYPx = start.pointerInRoot.y - rootOrigin.y,
                initialTimeScrollPx = timeScroll.value,
                sourceTopPx = start.cardBoundsInRoot.top - rootOrigin.y,
                sourceWidthPx = start.cardBoundsInRoot.width,
                sourceHeightPx = start.cardBoundsInRoot.height,
            )
            activeTimedDrag = ActiveTimelineTimedDrag(
                item = start.item,
                session = TimelineDragSession(
                    target = TimelineDropTarget.Timed(
                        date = start.item.sourceDate,
                        startMinute = start.item.startMinute,
                        endMinute = start.item.endMinute,
                    ),
                ),
                layout = layout,
            )
            true
        },
    )
    val currentDragUpdate = rememberUpdatedState<(TimelineDragPoint) -> Unit>(
        newValue = dragUpdate@ { pointerInRoot ->
            val active = activeTimedDrag ?: return@dragUpdate
            if (active.awaitingCommit) return@dragUpdate
            val layout = active.layout
            val pointerX = pointerInRoot.x - layout.rootOrigin.x
            val pointerY = pointerInRoot.y - layout.rootOrigin.y
            val dayAreaX = pointerX - layout.sidebarWidthPx
            val pageDelta = floor((dayAreaX - layout.anchorOffsetPx) / layout.dayStepPx).toInt()
            val targetPage = (layout.anchorPage + pageDelta).coerceIn(0, DayPagerPageCount - 1)
            val targetDate = targetPage.toDayDate()
            val duration = (active.item.endMinute - active.item.startMinute)
                .coerceAtLeast(DraftMinDurationMinutes)
            val hourHeightPx = with(density) { hourHeightDp.dp.toPx() }.coerceAtLeast(1f)
            val pointerDeltaY = pointerY - layout.initialPointerYPx + (timeScroll.value - layout.initialTimeScrollPx)
            val minuteDelta = ((pointerDeltaY / hourHeightPx) * 60f).roundToInt().snapDraftMinute()
            val startMinute = (active.item.startMinute + minuteDelta)
                .coerceIn(DayStartHour * 60, (DayEndHour + 1) * 60 - duration)
            val timedTarget = TimelineDropTarget.Timed(
                date = targetDate,
                startMinute = startMinute,
                endMinute = startMinute + duration,
            )
            val reservation = allDayReservationFor(
                date = targetDate,
                events = state.events,
                tasks = calendarTasks,
                taskColorMode = state.taskColorMode,
            )
            val allDayTarget = TimelineDropTarget.AllDay(
                date = reservation.date,
                lane = reservation.lane,
            )
            activeTimedDrag = active.copy(
                session = timedDragReducer.update(
                    pointerY = pointerY,
                    boundaryY = layout.fixedAllDayBoundaryY,
                    timedTarget = timedTarget,
                    allDayTarget = allDayTarget,
                    previous = active.session,
                ),
            )
        },
    )
    val currentDragEnd = rememberUpdatedState<() -> Unit>(
        newValue = dragEnd@ {
            val active = activeTimedDrag ?: return@dragEnd
            activeTimedDrag = active.copy(awaitingCommit = true, itemsAtDrop = state.events to state.datedTasks)
            when (val target = active.session.target) {
                is TimelineDropTarget.AllDay -> when (active.item.kind) {
                    TimelineDraggedItemKind.Event -> onEventMovedAllDay(
                        active.item.resourceHref,
                        active.item.occurrenceMillis,
                        target.date,
                    )

                    TimelineDraggedItemKind.Task -> onTaskMovedAllDay(
                        active.item.resourceHref,
                        active.item.occurrenceMillis,
                        target.date,
                    )
                }

                is TimelineDropTarget.Timed -> when (active.item.kind) {
                    TimelineDraggedItemKind.Event -> onEventMoved(
                        active.item.resourceHref,
                        active.item.occurrenceMillis,
                        target.date,
                        target.startMinute.toDraftLocalTime(),
                        target.endMinute.toDraftLocalTime(),
                    )

                    TimelineDraggedItemKind.Task -> onTaskMoved(
                        active.item.resourceHref,
                        active.item.occurrenceMillis,
                        target.date,
                        target.startMinute.toDraftLocalTime(),
                        target.endMinute.toDraftLocalTime(),
                    )
                }
            }
            // The overlay stays on the drop target until the moved item shows there (see below); if
            // the move never lands, the card comes back where it was.
            scope.launch {
                delay(2_500)
                val current = activeTimedDrag
                if (
                    current?.awaitingCommit == true &&
                    current.item.resourceHref == active.item.resourceHref &&
                    current.item.occurrenceMillis == active.item.occurrenceMillis
                ) {
                    activeTimedDrag = null
                }
            }
        },
    )
    // Only the card a drag belongs to may call it off: a card that leaves the screen just after its
    // own drop must not take the overlay away from the next card being dragged.
    val currentDragCancel = rememberUpdatedState<(TimelineDragItemKey) -> Unit>(
        newValue = { item -> if (activeTimedDrag?.item?.key == item) activeTimedDrag = null },
    )
    val timedDragReporter = remember {
        object : TimelineTimedDragReporter {
            override val usesRootOverlay: Boolean = true
            override fun start(start: TimelineTimedDragStart) = currentDragStart.value(start)
            override fun update(pointerInRoot: TimelineDragPoint) = currentDragUpdate.value(pointerInRoot)
            override fun end() = currentDragEnd.value()
            override fun cancel(item: TimelineDragItemKey) = currentDragCancel.value(item)
        }
    }
    // A dropped item shows at its new place as soon as the calendar's items change: the overlay
    // gives way to it then, rather than after a fixed time.
    LaunchedEffect(state.events, state.datedTasks) {
        val dropped = activeTimedDrag ?: return@LaunchedEffect
        val itemsAtDrop = dropped.itemsAtDrop ?: return@LaunchedEffect
        if (itemsAtDrop.first !== state.events || itemsAtDrop.second !== state.datedTasks) activeTimedDrag = null
    }
    val draggedItemKey = activeTimedDrag?.item?.key
    // One light tick each time a dragged event or task snaps to another slot, day or all-day lane.
    activeTimedDrag?.takeUnless { it.awaitingCommit }?.let { DragSnapHaptics(slot = it.session.target) }

    Box(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned {
                timelineRootOffset = it.positionInRoot()
                timelineViewportHeightPx = it.size.height
            }
            .timelineVerticalPinch(verticalPinchOwner)
            .semantics {
                this[TimelineHourHeightDpSemanticsKey] = hourHeightDp
                this[TimelineScrollPxSemanticsKey] = timeScroll.value
                this[TimelineSelectedDayOffsetPxSemanticsKey] =
                    pagerState.layoutInfo.visiblePagesInfo.firstOrNull { it.index == selectedPage }?.offset
                        ?: Int.MIN_VALUE
            }
            .testTag("timeline-gesture-surface")
            // The WHOLE 1-day timeline — time bar, all-day band and grid together — is the shared
            // element for the month-cell <-> day morph, so the entire view scales up out of (and
            // back into) the tapped month cell as one unit. Only enabled in 1-day mode: 3-day zooms
            // the pager instead, and when this is disabled the modifier is a plain no-op.
            // No solid backing: the real elements (grid, time bar, cards) fade in from transparency
            // and the month cross-fades out underneath, so nothing flashes to a flat colour.
            .morphBounds("dayblock-$monthMorphDay", enabled = isDayMode)
            .clipTimelineViewport(
                topOverflow = if (headerPresentation.allowTopOverflow) {
                    -headerPresentation.weekLabelTopOffset
                } else {
                    0.dp
                },
            ),
    ) {
        Row(Modifier.matchParentSize()) {
            Column(Modifier.width(TimeSidebarWidth)) {
                Spacer(
                    modifier = Modifier
                        .height(animatedDayHeaderHeight)
                        .fillMaxWidth(),
                )
                Spacer(Modifier.heightAtLayout(animatedAllDayHeight))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(timeScroll),
                ) {
                    Column {
                        TimeSidebar(
                            hours = DayStartHour..DayEndHour,
                            hourHeightDp = hourHeightDp,
                        )
                        if (timelineBottomInset > 0.dp) {
                            Spacer(Modifier.height(timelineBottomInset + 20.dp))
                        }
                    }
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { rawDayViewportWidthPx = it.width },
            ) {
            // Enable per-item (event/task) morphs out of the month cell only for the real pager in
            // 1-day mode and only when NOT morphing from or to the multi-day view — so the
            // selected day's cards pair up with the month pills, and only those.
            val itemMorphDay = if (morphContext == null && isDayMode) state.selectedDate else null
            CompositionLocalProvider(
                LocalMorphItemDay provides itemMorphDay,
                LocalTimedDragReporter provides timedDragReporter,
                LocalTimelineDraggedItem provides draggedItemKey,
            ) {
            val playingGeometry = morphGeometry.takeIf { playingMorph != null }
            // Narrow columns have a smaller date. Zooming from or to them, the date's size goes along.
            val headerCompactness: (() -> Float)? =
                if (playingGeometry != null && isCompactDayHeader(with(density) { pagerDayWidthPx.toDp() })) {
                    { 1f - morphProgress() }
                } else {
                    null
                }
            // What has the focus is kept in sight by moving the days to it, for the Tab key. A morph leads away from
            // a date that was clicked, and would be taken back to it.
            val keepFocusInSight = LocalBringIntoViewSpec.current
            val keepFocusUnlessMorphing = remember(keepFocusInSight) {
                object : BringIntoViewSpec {
                    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
                        if (latestMorphContext != null) 0f else keepFocusInSight.calculateScrollDistance(offset, size, containerSize)
                }
            }
            val pagerFlingBehavior = if (fullWeekPagingEnabled) fullWeekFlingBehavior else fallbackPagerFlingBehavior
            CompositionLocalProvider(LocalBringIntoViewSpec provides keepFocusUnlessMorphing) {
            HorizontalPager(
                state = pagerState,
                // Calculate from this measure pass, not the previous onSizeChanged callback.
                // On first entry the callback still reports zero (and month morphs resize this
                // viewport). Measuring tiny placeholder pages first lets Pager preserve an
                // obsolete scroll offset when the real one-day width arrives.
                pageSize = remember(pagerColumns, playingGeometry, multiDayCount) {
                    object : PageSize {
                        override fun Density.calculateMainAxisPageSize(availableSpace: Int, pageSpacing: Int): Int =
                            playingGeometry?.at(morphProgress())?.dayWidthPx
                                ?: floor(availableSpace / pagerColumns - pageSpacing).toInt()
                                    .coerceAtLeast(32.dp.roundToPx())
                    }
                },
                pageSpacing = DayColumnSpacing,
                flingBehavior = pagerFlingBehavior,
                // Keep both neighbours composed so they're ready to slide in when the 1-day
                // view widens out to 3-day, instead of popping in once they reach the viewport.
                beyondViewportPageCount = if (desktop) 1 else multiDayCount.coerceAtLeast(2),
                userScrollEnabled = morphContext == null,
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (playingGeometry != null) Modifier.clipToBounds() else Modifier)
                    // Whole-pixel pages rarely add up to the viewport: the pager is exactly as wide
                    // as its days, so no sliver of the next day shows; the few spare pixels stay empty.
                    // During a morph its days reach past the viewport on both sides.
                    .layout { measurable, constraints ->
                        val frame = playingGeometry?.at(morphProgress())
                        val spacing = DayColumnSpacing.roundToPx()
                        val width = if (frame != null) {
                            multiDayCount * frame.dayStepPx
                        } else {
                            val page = floor(constraints.maxWidth / pagerColumns - spacing).toInt()
                                .coerceAtLeast(32.dp.roundToPx())
                            ceil(pagerColumns * (page + spacing)).toInt().coerceAtMost(constraints.maxWidth)
                        }
                        val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
                        layout(constraints.maxWidth, placeable.height) { placeable.place(frame?.leftPx(0) ?: 0, 0) }
                    }
                    .zIndex(1f)
                    // As a finger, a mouse only moves the days once a morph has ended.
                    .then(if (morphContext == null) Modifier.mouseDragScroll(pagerState, Orientation.Horizontal, pagerFlingBehavior) else Modifier),
            ) { page ->
                val day = page.toDayDate()
                val containsTimedDraft = draftEvent?.let { !it.allDay && it.date == day } == true
                // The glow of an important task and the handles of a draft reach out of their day.
                val staysInside = !containsTimedDraft && tasksByDay[day].orEmpty().none { taskPriorityIntensity(it.priority) > 0f }
                val whileHidden = remember { KeptSize() }.modifier {
                    if (playingMorph == null || playingGeometry == null || !staysInside) return@modifier null
                    val frame = playingGeometry.at(morphProgress())
                    val left = frame.leftPx(page - playingMorph.days.first().toDayPage())
                    when {
                        left + frame.dayWidthPx <= 0 -> HiddenSide.Left
                        left >= rawDayViewportWidthPx -> HiddenSide.Right
                        else -> null
                    }
                }
                Box(modifier = Modifier.zIndex(if (containsTimedDraft) 2f else 0f).then(whileHidden)) {
                DayPagerColumn(
                    day = day,
                    allDayHeight = animatedAllDayHeight,
                    hourHeightDp = hourHeightDp,
                    dayWidthPx = dayWidthNow,
                    taskColorMode = state.taskColorMode,
                    events = eventsByDay[day].orEmpty(),
                    tasks = tasksByDay[day].orEmpty(),
                    draftEvent = draftEvent.forDay(day),
                    onDraftEventChanged = onDraftEventChanged,
                    timeScroll = timeScroll,
                    bottomObscuredHeight = timelineBottomInset,
                    bodyScrollableState = bodyScrollableState,
                    onDateSelected = onDateSelected,
                    onDayHeaderClick = headerTap,
                    onSlotSelected = onSlotSelected,
                    onDraftInteraction = onDraftInteraction,
                    onDraftTap = onDraftTap,
                    onTaskStatusChanged = onTaskStatusChanged,
                    onEventMoved = onEventMoved,
                    onTaskMoved = onTaskMoved,
                    onEventMovedAllDay = onEventMovedAllDay,
                    onTaskMovedAllDay = onTaskMovedAllDay,
                    onDetail = onDetail,
                    onGridViewportHeight = { gridViewportHeightPx = it },
                    drawTimedGrid = true,
                    sideBySideColumns = if (sideBySideDay == null || sideBySideDay == day) sideBySideColumns else 1,
                    inSight = remember(day) { { day in daysInSight.days } },
                    dayHeaderHeight = animatedDayHeaderHeight,
                    weekLabelHeight = animatedWeekLabelHeight,
                    dayHeaderMode = headerPresentation.mode,
                    dayHeaderRowWidths = headerRowWidths,
                    dayHeaderCompactness = headerCompactness,
                )
                }
            }
            }
            }
            FrameScope {
                val columns = dayColumns()
                val labelMode = timelineCalendarWeekLabelMode(
                    dayWidthPx = columns.dayWidthPx,
                    minimumFullLabelWidthPx = with(density) { CalendarWeekMinimumFullLabelWidth.toPx() },
                )
                val labelWidthPx = when (labelMode) {
                    TimelineCalendarWeekLabelMode.Full -> columns.dayWidthPx
                    TimelineCalendarWeekLabelMode.Compact -> with(density) { CalendarWeekCompactLabelWidth.toPx() }
                }
                CalendarWeekHeaderBand(
                    placements = timelineCalendarWeekPlacements(
                        visibleDays = columns.visiblePages().map { page ->
                            VisibleTimelineDay(date = page.toDayDate(), leftPx = columns.leftPx(page))
                        },
                        dayWidthPx = columns.dayWidthPx,
                        viewportWidthPx = columns.viewportWidthPx,
                        firstDayOfWeek = state.firstDayOfWeek,
                        labelWidthPx = labelWidthPx,
                    ),
                    labelWidthPx = labelWidthPx,
                    height = animatedWeekLabelHeight,
                    alpha = calendarWeekAlpha,
                    fontSize = calendarWeekFontSize,
                    labelMode = labelMode,
                    modifier = Modifier
                        .fillMaxWidth()
                        .offset(y = headerPresentation.weekLabelTopOffset)
                        .zIndex(12f),
                )
            }
            // The all-day band moves WITH the columns: card bounds remain viewport-clamped, while
            // continuation fades may render into the left gutter.
            FrameScope {
                val columns = dayColumns()
                AllDayViewportOverlay(
                    events = state.events,
                    tasks = calendarTasks,
                    taskColorMode = state.taskColorMode,
                    anchorPage = columns.anchorPage,
                    anchorOffsetPx = columns.anchorOffsetPx,
                    dayWidthPx = columns.dayWidthPx,
                    dayStepPx = columns.dayStepPx,
                    viewportWidthPx = columns.viewportWidthPx,
                    layoutViewportWidthPx = (columns.viewportWidthPx - dayEndGutterPx).coerceAtLeast(0f),
                    topOffset = animatedDayHeaderHeight,
                    height = animatedAllDayHeight(),
                    timedGridTopPadding = 0.dp,
                    hourHeightDp = hourHeightDp,
                    timeScrollPx = { timeScroll.value },
                    defaultEventDurationMinutes = state.defaultEventDurationMinutes,
                    draftEvent = draftEvent,
                    onDraftTap = onDraftTap,
                    onAllDaySlotSelected = onAllDaySlotSelected,
                    onEventMoved = onEventMoved,
                    onTaskMoved = onTaskMoved,
                    onEventMovedAllDay = onEventMovedAllDay,
                    onTaskMovedAllDay = onTaskMovedAllDay,
                    maxVisibleItems = state.maxVisibleAllDayItems,
                    expanded = allDayExpanded,
                    onExpandedChange = { allDayExpanded = it },
                    onTaskStatusChanged = onTaskStatusChanged,
                    onDetail = onDetail,
                    reservation = visibleReservation,
                    allowVerticalOverflow = requestedAllDayHeight > animatedRestingAllDayHeight,
                )
            }
            }
        }
        if (allDayHasOverflow || allDayExpanded) {
            Box(
                modifier = Modifier
                    .offset(y = animatedDayHeaderHeight)
                    .width(TimeSidebarWidth)
                    .heightAtLayout(animatedAllDayHeight)
                    .padding(bottom = 4.dp)
                    .zIndex(14f)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { allDayExpanded = !allDayExpanded },
                    ),
                contentAlignment = Alignment.BottomCenter,
            ) {
                Icon(
                    imageVector = Icons.Default.KeyboardArrowDown,
                    contentDescription = if (allDayExpanded) stringResource(Res.string.collapse_all_day_items) else stringResource(Res.string.expand_all_day_items),
                    tint = WarmInk.copy(alpha = 0.82f),
                    modifier = Modifier
                        .size(28.dp)
                        .graphicsLayer {
                            rotationZ = allDayArrowRotation
                            val arrowScale = 0.94f + 0.06f * abs(allDayArrowRotation - 90f) / 90f
                            scaleX = arrowScale
                            scaleY = arrowScale
                        },
                )
            }
        }
        if (overdueTasksExpanded) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .zIndex(39f)
                    .dismissArea { onOverdueTasksExpandedChange(false) }
                    .testTag("timeline-overdue-dismiss-layer"),
            )
        }
        FrameScope {
            val todayGeometry = visibleTodayGeometry(dayColumns()) ?: return@FrameScope
            CurrentTimeLine(
                now = now,
                todayPageOffset = with(density) { todayGeometry.full.leftPx.toDp() },
                dayWidth = with(density) { todayGeometry.full.widthPx.toDp() },
                hourHeightDp = hourHeightDp,
                topOffset = timedGridTopOffset(),
                scrollOffset = with(density) { timeScroll.value.toDp() },
                modifier = Modifier
                    .matchParentSize()
                    .alpha(todayGeometry.visibleFraction)
                    .zIndex(30f),
            )
        }
        FrameScope {
            val columns = dayColumns()
            val visibleToday = visibleTodayGeometry(columns)
            LaunchedEffect(overdueTasks.isEmpty(), visibleToday == null) {
                if (overdueTasks.isEmpty() || visibleToday == null) onOverdueTasksExpandedChange(false)
            }
            val todayGeometry = visibleToday ?: return@FrameScope
            if (overdueTasks.isNotEmpty()) {
                val overdueExpandedHeight = if (timelineViewportHeightPx > 0) {
                    (with(density) { timelineViewportHeightPx.toDp() } - timedGridTopOffset() - OverdueTasksFloatOffset)
                        .coerceAtLeast(24.dp)
                } else {
                    24.dp
                }
                val expandedGeometry = expandedOverduePanelGeometry(
                    fullLeftPx = todayGeometry.full.leftPx,
                    fullWidthPx = todayGeometry.full.widthPx,
                    viewportWidthPx = columns.viewportWidthPx,
                )
                val collapsedPanelLeftPx = todayGeometry.leftPx
                val collapsedPanelWidthPx = todayGeometry.widthPx
                val panelLeftPx = collapsedPanelLeftPx +
                    (expandedGeometry.leftPx - collapsedPanelLeftPx) * overduePanelExpansionProgress
                val panelWidthPx = collapsedPanelWidthPx +
                    (expandedGeometry.widthPx - collapsedPanelWidthPx) * overduePanelExpansionProgress
                val footerLayoutWidthPx = todayGeometry.full.widthPx +
                    (expandedGeometry.widthPx - todayGeometry.full.widthPx) * overduePanelExpansionProgress
                val trailingSurfaceOverflowPx = (
                    todayGeometry.full.leftPx + todayGeometry.full.widthPx -
                        (todayGeometry.leftPx + todayGeometry.widthPx)
                    ).coerceAtLeast(0f)
                val panelRightPx = panelLeftPx + panelWidthPx
                val panelSquashGeometry = rightEdgeSquashGeometry(
                    visibleLeftX = panelLeftPx,
                    visibleRightX = panelRightPx,
                    minimumLayoutWidthPx = with(density) { 16.dp.toPx() },
                    enabled = trailingSurfaceOverflowPx > 0f && !overdueTasksExpanded,
                )
                Box(
                    modifier = Modifier
                        .offset(
                            x = TimeSidebarWidth + with(density) { panelSquashGeometry.layoutLeftX.toDp() },
                            y = timedGridTopOffset() + OverdueTasksFloatOffset,
                        )
                        .width(with(density) { panelSquashGeometry.layoutWidthPx.toDp() })
                        .zIndex(40f),
                ) {
                    val defaultTaskDurationMinutes = (DEFAULT_TASK_DURATION_MILLIS / 60_000L).toInt()
                    val hourHeightPx = with(density) { hourHeightDp.dp.toPx() }.coerceAtLeast(1f)
                    val overdueOffsetPx = with(density) { OverdueTasksFloatOffset.toPx() }
                    val overdueDragStartMinute = (
                        DayStartHour * 60 +
                            (((timeScroll.value + overdueOffsetPx) / hourHeightPx) * 60f).roundToInt()
                                .snapDraftMinute()
                        ).coerceIn(
                        DayStartHour * 60,
                        (DayEndHour + 1) * 60 - defaultTaskDurationMinutes,
                    )
                    CompositionLocalProvider(LocalTimedDragReporter provides timedDragReporter) {
                        OverdueTasksBand(
                            tasks = overdueTasks,
                            layoutWidth = with(density) { footerLayoutWidthPx.toDp() },
                            taskColorMode = state.taskColorMode,
                            animateHighestPriority = state.overdueSummaryPriorityAnimationEnabled,
                            expanded = overdueTasksExpanded,
                            maxExpandedHeight = overdueExpandedHeight,
                            dragSourceDate = todayDate,
                            dragStartMinute = overdueDragStartMinute,
                            onExpandedChange = onOverdueTasksExpandedChange,
                            onTaskStatusChanged = onTaskStatusChanged,
                            onTaskClick = { task -> onDetail(DetailSheet.Task(task)) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
        androidx.compose.animation.AnimatedVisibility(
            visible = !isLandscape &&
                !isDayMode &&
                !state.weekViewEnabled &&
                state.multiDaySidebarControlsEnabled,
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
                .offset(y = animatedMultiDayControlsTopOffset)
                .width(TimeSidebarWidth)
                .height(headerPresentation.multiDayControlsHeight)
                .zIndex(4f),
        ) {
            MultiDayCountControls(
                dayCount = multiDayCount,
                onDayCountChanged = onMultiDayCountChanged,
            )
        }
        activeTimedDrag?.let { active ->
            TimelineTimedDragOverlay(
                active = active,
                hourHeightDp = hourHeightDp,
                timeScrollPx = timeScroll.value,
            )
        }
    }
}

@Composable
fun MultiDayCountControls(
    dayCount: Int,
    onDayCountChanged: (Int) -> Unit,
) {
    val safeDayCount = dayCount.coerceMultiDayCount()
    val canIncrease = safeDayCount < MAX_MULTI_DAY_COUNT
    val canDecrease = safeDayCount > MIN_MULTI_DAY_COUNT
    val railShape = RoundedCornerShape(topStart = 0.dp, bottomStart = 0.dp, topEnd = 16.dp, bottomEnd = 16.dp)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("multiDayCountRail")
            .clip(railShape)
            .background(multiDayCountRailColor())
            .fillMaxWidth()
            .padding(end = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
    ) {
        MultiDayCountIconButton(
            icon = Icons.Default.Add,
            contentDescription = stringResource(Res.string.increase_multi_day_count),
            enabled = canIncrease,
            onClick = { onDayCountChanged(safeDayCount + 1) },
        )
        MultiDayCountIconButton(
            icon = Icons.Default.Remove,
            contentDescription = stringResource(Res.string.decrease_multi_day_count),
            enabled = canDecrease,
            onClick = { onDayCountChanged(safeDayCount - 1) },
        )
    }
}

@Composable
private fun MultiDayCountIconButton(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val tint = if (enabled) WarmInk else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.28f)
    Box(
        modifier = Modifier
            .size(24.dp)
            .clip(CircleShape)
            .desktopTooltip(contentDescription)
            .clickable(
                enabled = enabled,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
fun multiDayCountRailColor(): Color =
    if (MaterialTheme.colorScheme.background.isDark()) {
        MaterialTheme.colorScheme.surface.blendWith(Color.White, 0.08f)
    } else {
        Color.White
    }

/** Recomposes on its own, so what moves in every frame doesn't take the whole timeline with it. */
@Composable
private fun FrameScope(content: @Composable () -> Unit) = content()

/** A height read while laying out, so that animating it recomposes nothing. */
private fun Modifier.heightAtLayout(height: () -> Dp): Modifier = layout { measurable, constraints ->
    val fixed = height().roundToPx().coerceIn(constraints.minHeight, constraints.maxHeight)
    val placeable = measurable.measure(constraints.copy(minHeight = fixed, maxHeight = fixed))
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
}

/** Not a state: a card asks when its place changes, and does not recompose because its day comes into sight. */
private class DaysInSight { var days: ClosedRange<LocalDate> = LocalDate(1, 1, 1)..LocalDate(1, 1, 1) }

private enum class HiddenSide { Left, Right }

/**
 * Leaves a day at the size it has for as long as it is out of sight. Most days next to the shown ones are during a
 * morph, and laying them out anew in every frame took more time than the ones in sight. They have their right size in
 * the first frame that shows them.
 */
private class KeptSize {
    private var last: Constraints? = null

    /** [hidden] says on which side of the shown days this one is, and is null when it is one of them. */
    fun modifier(hidden: () -> HiddenSide?): Modifier = Modifier.layout { measurable, constraints ->
        val side = hidden()
        val own = last.takeIf { side != null } ?: constraints
        last = own
        val day = measurable.measure(own)
        if (own == constraints) {
            layout(day.width, day.height) { day.place(0, 0) }
        } else {
            // The pager counts on its real size. The kept one may be wider and must not reach into sight.
            layout(constraints.maxWidth, constraints.maxHeight) {
                day.place(if (side == HiddenSide.Left) constraints.maxWidth - day.width else 0, 0)
            }
        }
    }
}

/** A morph between the 1-day and the multi-day view in progress: which multi-day columns are
 * involved and which one expands to fill / collapses from the 1-day view. */
private data class DayMorphContext(
    val days: List<LocalDate>,
    val expandSlot: Int,
    val targetMode: CalendarViewMode,
    /** The first day shown at the end, and the day selected then. */
    val targetAnchorDate: LocalDate,
    val targetSelectedDate: LocalDate,
)

private data class CurrentLineGeometry(
    val leftPx: Float,
    val widthPx: Float,
)

private data class VisibleTodayGeometry(
    val full: CurrentLineGeometry,
    val leftPx: Float,
    val widthPx: Float,
    val visibleFraction: Float,
)

data class OverduePanelGeometry(
    val leftPx: Float,
    val widthPx: Float,
)

fun expandedOverduePanelGeometry(
    fullLeftPx: Float,
    fullWidthPx: Float,
    viewportWidthPx: Float,
): OverduePanelGeometry {
    val viewportWidth = viewportWidthPx.coerceAtLeast(0f)
    if (viewportWidth == 0f) return OverduePanelGeometry(leftPx = 0f, widthPx = 0f)
    val sourceWidth = fullWidthPx.coerceIn(0f, viewportWidth)
    val targetWidth = max(sourceWidth, viewportWidth * OverduePanelExpandedViewportFraction).coerceAtMost(viewportWidth)
    val sourceCenter = fullLeftPx + fullWidthPx / 2f
    val targetLeft = (sourceCenter - targetWidth / 2f).coerceIn(0f, viewportWidth - targetWidth)
    return OverduePanelGeometry(leftPx = targetLeft, widthPx = targetWidth)
}

private fun DraftEventSelection?.forDay(day: LocalDate): DraftEventSelection? {
    val draft = this ?: return null
    return draft.takeIf { draft.date == day }
}

@Composable
private fun CalendarWeekHeaderBand(
    placements: List<TimelineCalendarWeekPlacement>,
    labelWidthPx: Float,
    height: Dp,
    alpha: Float,
    fontSize: Float,
    labelMode: TimelineCalendarWeekLabelMode,
    modifier: Modifier = Modifier,
) {
    if (height <= 0.dp || alpha <= 0f || labelWidthPx <= 0f) return

    val density = LocalDensity.current
    val labelWidth = with(density) { labelWidthPx.toDp() }
    Box(
        modifier = modifier
            .height(height)
            .alpha(alpha),
    ) {
        placements.forEach { placement ->
            key(placement.weekStart) {
                Box(
                    modifier = Modifier
                        .offset { IntOffset(placement.leftPx.roundToInt(), 0) }
                        .width(labelWidth)
                        .fillMaxHeight()
                        .alpha(placement.visualAlpha)
                        .testTag("timeline-calendar-week-${placement.weekStart}"),
                    contentAlignment = Alignment.TopStart,
                ) {
                    when (labelMode) {
                        TimelineCalendarWeekLabelMode.Full -> Text(
                            text = stringResource(Res.string.calendar_week_label, placement.weekNumber),
                            modifier = Modifier.padding(start = 6.dp, end = 4.dp),
                            color = WarmInk.copy(alpha = 0.72f),
                            fontSize = fontSize.sp,
                            lineHeight = fontSize.sp,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Start,
                            maxLines = 1,
                            overflow = TextOverflow.Clip,
                        )
                        TimelineCalendarWeekLabelMode.Compact -> CalendarWeekNumberPill(
                            weekNumber = placement.weekNumber,
                            modifier = Modifier.padding(start = 6.dp),
                            backgroundColor = multiDayCountRailColor(),
                        )
                    }
                }
            }
        }
    }
}

/** The sizes of a portrait day header: the weekday above the date in its circle. */
private class DayHeaderSizes(
    val circle: Dp,
    val weekdayFont: TextUnit,
    val weekdayLine: TextUnit,
    val dayFont: TextUnit,
    val dayLine: TextUnit,
)

private val RegularDayHeaderSizes = DayHeaderSizes(PortraitDayCircleSize, 14.sp, 16.sp, 22.sp, 24.sp)
private val CompactDayHeaderSizes = DayHeaderSizes(32.dp, 11.sp, 13.sp, 17.sp, 19.sp)

private fun isCompactDayHeader(width: Dp): Boolean = width < 44.dp

private fun LocalDate.headerWeekday(locale: com.kgs.calendar.time.AppLocale): String =
    format(DateTimeFormatter.ofPattern("EE", locale)).replace(".", "")

/** How a sideways day header writes the weekday and the date: beside each other, the same smaller, or stacked. */
private enum class DayHeaderFit { Regular, Small, Stacked }

/** The widths a sideways day header needs for the widest weekday, so that all columns look the same. Measured once for all. */
private data class DayHeaderRowWidths(val regular: Float, val small: Float) {
    fun fit(width: Float) = when {
        width >= regular -> DayHeaderFit.Regular
        width >= small -> DayHeaderFit.Small
        else -> DayHeaderFit.Stacked
    }
}

@Composable
private fun dayHeaderRowWidths(locale: com.kgs.calendar.time.AppLocale): DayHeaderRowWidths {
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val density = LocalDensity.current
    val style = LocalTextStyle.current
    return remember(measurer, density, style, locale) {
        val week = LocalDate(2026, 1, 5).let { monday -> (0L until 7L).map { monday.plusDays(it).headerWeekday(locale) } }
        fun width(text: String, size: Float, weight: FontWeight) =
            measurer.measure(text, style.copy(fontSize = size.sp, fontWeight = weight), maxLines = 1).size.width
        fun row(weekdaySize: Float, dateSize: Float, space: Dp) =
            week.maxOf { width(it, weekdaySize, FontWeight.Bold) } + width("28", dateSize, FontWeight.SemiBold) + with(density) { space.toPx() }
        DayHeaderRowWidths(regular = row(13f, 19f, 18.dp), small = row(9f, 14f, 8.dp))
    }
}

/**
 * [morphCompactness] is set while the timeline zooms between the day and columns with a compact header:
 * 0 draws the regular header, 1 exactly the compact one. Only drawing follows it, nothing is composed or
 * laid out anew.
 */
@Composable
private fun DayHeader(
    day: LocalDate,
    selected: Boolean,
    mode: TimelineDayHeaderMode,
    rowWidths: DayHeaderRowWidths?,
    widthPx: () -> Float,
    morphCompactness: (() -> Float)? = null,
    modifier: Modifier = Modifier,
) {
    // Only a change between the two sizes recomposes the header, not every width in between.
    val density = LocalDensity.current
    val initialWidthPx = { Snapshot.withoutReadObservation { widthPx() } }
    var compactWidth by remember { mutableStateOf(isCompactDayHeader(with(density) { initialWidthPx().toDp() })) }
    val compact = morphCompactness == null && compactWidth
    val locale = LocalAppLocale.current
    val weekday = remember(day, locale) { day.headerWeekday(locale) }
    var rowFit by remember(rowWidths) { mutableStateOf(rowWidths?.fit(initialWidthPx())) }
    Box(
        modifier = modifier.onSizeChanged {
            compactWidth = isCompactDayHeader(with(density) { it.width.toDp() })
            rowFit = rowWidths?.fit(it.width.toFloat())
        },
        contentAlignment = Alignment.Center,
    ) {
        val selectedDayTextColor = if (MaterialTheme.colorScheme.background.isDark()) {
            DefaultUiTokens.warmBrown
        } else {
            Color.White
        }
        val sizes = if (compact) CompactDayHeaderSizes else RegularDayHeaderSizes
        when (mode) {
            TimelineDayHeaderMode.Portrait -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    weekday,
                    color = if (selected) WarmBrown else WarmInk,
                    fontWeight = FontWeight.Bold,
                    // The font itself is a little higher than its line, which would push the circle out of the header.
                    modifier = Modifier
                        .height(with(density) { sizes.weekdayLine.toDp() })
                        .wrapContentHeight(unbounded = true)
                        .then(if (morphCompactness == null) Modifier else Modifier.graphicsLayer {
                            val regular = RegularDayHeaderSizes
                            val target = CompactDayHeaderSizes
                            val progress = morphCompactness()
                            val scale = lerp(1f, target.weekdayFont.value / regular.weekdayFont.value, progress)
                            scaleX = scale
                            scaleY = scale
                            // The header is centred, so the weekday's middle is half a circle above it.
                            translationY = progress * (regular.circle - target.circle).toPx() / 2f
                        }),
                    fontSize = sizes.weekdayFont,
                    lineHeight = sizes.weekdayLine,
                    maxLines = 1,
                    overflow = TextOverflow.Clip,
                )
                Box(
                    modifier = Modifier
                        .then(
                            if (morphCompactness == null) Modifier else Modifier.graphicsLayer {
                                val regular = RegularDayHeaderSizes
                                val target = CompactDayHeaderSizes
                                val progress = morphCompactness()
                                val scale = lerp(1f, target.circle / regular.circle, progress)
                                scaleX = scale
                                scaleY = scale
                                // And the circle's middle is half a weekday line below it.
                                translationY = -progress * (regular.weekdayLine.toPx() - target.weekdayLine.toPx()) / 2f
                            },
                        )
                        // The regular circle may be wider than a compact column.
                        .requiredSize(sizes.circle)
                        .clip(CircleShape)
                        .background(if (selected) WarmBrown else Color.Transparent),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        day.dayOfMonth.toString(),
                        modifier = if (morphCompactness == null) Modifier else Modifier.graphicsLayer {
                            val regular = RegularDayHeaderSizes
                            val target = CompactDayHeaderSizes
                            // On top of the circle's scale, for the exact font size at the end.
                            val font = lerp(1f, target.dayFont.value / regular.dayFont.value, morphCompactness())
                            val scale = font / lerp(1f, target.circle / regular.circle, morphCompactness())
                            scaleX = scale
                            scaleY = scale
                        },
                        color = if (selected) selectedDayTextColor else WarmInk,
                        fontSize = sizes.dayFont,
                        lineHeight = sizes.dayLine,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
            }
            TimelineDayHeaderMode.Landscape,
            TimelineDayHeaderMode.LandscapeCompact -> {
                val small = mode == TimelineDayHeaderMode.LandscapeCompact || rowFit != DayHeaderFit.Regular
                val horizontalPadding by steadyDpAsState(
                    targetValue = if (small) 3.dp else 7.dp,
                    animationSpec = tween(300, easing = MotionEmphasized),
                    label = "dayDateHorizontalPadding",
                )
                val weekdaySize by steadyFloatAsState(
                    targetValue = if (small) 9f else 13f,
                    animationSpec = tween(300, easing = MotionEmphasized),
                    label = "dayDateWeekdaySize",
                )
                val dateSize by steadyFloatAsState(
                    targetValue = if (small) 14f else 19f,
                    animationSpec = tween(300, easing = MotionEmphasized),
                    label = "dayDateDateSize",
                )
                val landscapeTextColor = if (selected) selectedDayTextColor else WarmInk
                val pill = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (selected) WarmBrown else Color.Transparent)
                if (rowFit == DayHeaderFit.Stacked) {
                    // Both lines have to fit into a low header, so they don't grow with the font size.
                    fun size(dp: Float) = with(density) { dp.dp.toSp() }
                    Column(pill.padding(horizontal = 3.dp, vertical = 1.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(weekday, color = landscapeTextColor, fontWeight = FontWeight.Bold, fontSize = size(9f), lineHeight = size(11f), maxLines = 1)
                        Text(
                            day.dayOfMonth.toString(),
                            color = landscapeTextColor,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = size(14f),
                            lineHeight = size(16f),
                            maxLines = 1,
                        )
                    }
                } else Row(
                    modifier = pill.padding(horizontal = horizontalPadding, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (small) 2.dp else 4.dp),
                ) {
                    Text(
                        weekday,
                        color = landscapeTextColor,
                        fontWeight = FontWeight.Bold,
                        fontSize = weekdaySize.sp,
                        lineHeight = (weekdaySize + 2f).sp,
                        maxLines = 1,
                    )
                    Text(
                        day.dayOfMonth.toString(),
                        color = landscapeTextColor,
                        fontSize = dateSize.sp,
                        lineHeight = (dateSize + 2f).sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/**
 * Reports when a timed card inside a 3-day pager page starts/stops being dragged.
 * The pager parent uses this to boost the dragging page's zIndex so the card can
 * visually escape the page bounds — without this, dragging an event to a future
 * day renders behind the next page's background, since pager pages are drawn in
 * index order by default.
 */
/** The card the drag overlay currently stands in for; that card hides meanwhile. */
val LocalTimelineDraggedItem = compositionLocalOf<TimelineDragItemKey?> { null }

val LocalTimedDragReporter = compositionLocalOf<TimelineTimedDragReporter> {
    NoOpTimelineTimedDragReporter
}

@Composable
private fun DayPagerColumn(
    day: LocalDate,
    allDayHeight: () -> Dp,
    events: List<EventEntity>,
    tasks: List<TaskEntity>,
    draftEvent: DraftEventSelection?,
    onDraftEventChanged: (DraftEventSelection) -> Unit,
    onDraftInteraction: () -> Unit,
    onDraftTap: () -> Unit,
    hourHeightDp: Float,
    /** The width at rest. Whoever asks for it while composing is composed anew when it changes. */
    dayWidthPx: () -> Float,
    timeScroll: androidx.compose.foundation.ScrollState,
    bottomObscuredHeight: Dp,
    bodyScrollableState: androidx.compose.foundation.gestures.ScrollableState,
    onDateSelected: (LocalDate) -> Unit,
    onDayHeaderClick: (LocalDate) -> Unit,
    onSlotSelected: (LocalDate, LocalTime) -> Unit,
    onTaskStatusChanged: (TaskEntity, String) -> Unit,
    onEventMoved: (String, Long, LocalDate, LocalTime, LocalTime) -> Unit,
    onTaskMoved: (String, Long, LocalDate, LocalTime, LocalTime) -> Unit,
    onEventMovedAllDay: (String, Long, LocalDate) -> Unit,
    onTaskMovedAllDay: (String, Long, LocalDate) -> Unit,
    onDetail: (DetailSheet) -> Unit,
    onGridViewportHeight: (Int) -> Unit,
    taskColorMode: TaskColorMode,
    drawTimedGrid: Boolean = true,
    sideBySideColumns: Int = 1,
    inSight: () -> Boolean = { true },
    dayHeaderHeight: Dp = DayHeaderHeight,
    weekLabelHeight: Dp = 0.dp,
    dayHeaderMode: TimelineDayHeaderMode = TimelineDayHeaderMode.Portrait,
    dayHeaderRowWidths: DayHeaderRowWidths? = null,
    dayHeaderCompactness: (() -> Float)? = null,
) {
    // Just the day's own content (header + timed grid + cards). The month-cell <-> day morph is
    // now applied one level up, on the whole timeline Row (so the time bar and all-day band scale
    // out of the tapped cell too); the 3-day <-> 1-day morph zooms the pager. So this column
    // no longer carries a shared element itself.
    val headerInteraction = remember(day) { MutableInteractionSource() }
    val latestOnSlotSelected by rememberUpdatedState(onSlotSelected)
    val density = LocalDensity.current
    var localGridViewportHeightPx by remember { mutableStateOf(0) }
    val bottomObscuredPx = with(density) { bottomObscuredHeight.roundToPx() }
    val effectiveGridViewportHeightPx = (localGridViewportHeightPx - bottomObscuredPx).coerceAtLeast(0)
    LaunchedEffect(effectiveGridViewportHeightPx) {
        if (effectiveGridViewportHeightPx > 0) onGridViewportHeight(effectiveGridViewportHeightPx)
    }
    Column(Modifier.fillMaxSize()) {
        DayHeader(
            day = day,
            selected = day == LocalCalendarTimeSnapshot.current.today,
            mode = dayHeaderMode,
            rowWidths = dayHeaderRowWidths,
            widthPx = dayWidthPx,
            morphCompactness = dayHeaderCompactness,
            modifier = Modifier
                .zIndex(4f)
                .height(dayHeaderHeight)
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .clickable(
                    interactionSource = headerInteraction,
                    indication = null,
                    onClick = { onDayHeaderClick(day) },
                )
                .padding(top = weekLabelHeight),
        )
        Spacer(
            modifier = Modifier
                .fillMaxWidth()
                .heightAtLayout(allDayHeight)
                .zIndex(4f),
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .onSizeChanged {
                    localGridViewportHeightPx = it.height
                    onGridViewportHeight((it.height - bottomObscuredPx).coerceAtLeast(0))
                }
                .verticalClipAllowHorizontalOverflow()
                .scrollable(state = bodyScrollableState, orientation = Orientation.Vertical),
        ) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .pointerInput(day, hourHeightDp) {
                        val rowHeightPx = with(density) { hourHeightDp.dp.toPx() }
                        detectTapGestures { offset ->
                            val scrolledY = offset.y + timeScroll.value
                            val totalVisibleMinutes = ((scrolledY / rowHeightPx) * 60f)
                                .roundToInt()
                                .snapDraftMinute()
                            val minuteOfDay = (DayStartHour * 60 + totalVisibleMinutes)
                                .coerceIn(DayStartHour * 60, (DayEndHour + 1) * 60 - DraftMinDurationMinutes)
                            latestOnSlotSelected(day, minuteOfDay.toDraftLocalTime())
                        }
                    },
            )
            DayTimedColumn(
                day = day,
                hourHeightDp = hourHeightDp,
                dayWidthPx = dayWidthPx,
                taskColorMode = taskColorMode,
                events = events,
                tasks = tasks,
                draftEvent = draftEvent,
                onDraftEventChanged = onDraftEventChanged,
                onDraftInteraction = onDraftInteraction,
                onDraftTap = onDraftTap,
                timeScroll = timeScroll,
                gridViewportHeightPx = effectiveGridViewportHeightPx,
                onSlotSelected = onSlotSelected,
                onTaskStatusChanged = onTaskStatusChanged,
                onEventMoved = onEventMoved,
                onTaskMoved = onTaskMoved,
                onEventMovedAllDay = onEventMovedAllDay,
                onTaskMovedAllDay = onTaskMovedAllDay,
                onDetail = onDetail,
                drawGrid = drawTimedGrid,
                sideBySideColumns = sideBySideColumns,
                inSight = inSight,
                modifier = Modifier
                    .fillMaxWidth()
                    .offset { IntOffset(0, -timeScroll.value) }
                    // The whole day, taller than the visible grid. Measured within the grid's height,
                    // no card or draft could be taller than the screen.
                    .wrapContentHeight(Alignment.Top, unbounded = true)
                    .height(((DayEndHour - DayStartHour + 1) * hourHeightDp).dp),
            )
        }
    }
}

/** Half the distance between the imagined fingers of a wheel zoom; any positive value works. */
private const val WheelZoomSpanPx = 100f

/** The least a card gets in the 1-day view when overlapping cards stand side by side. */
private val SideBySideCardMinWidth = 150.dp

/** How much one wheel notch zooms. */
private const val WheelZoomStep = 1.18f

private fun Modifier.timelineVerticalPinch(owner: TimelineVerticalPinchOwner): Modifier =
    pointerInput(owner) {
        awaitEachGesture {
            var snapshot: PinchSnapshot? = null
            var ownsGesture = false
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.type == PointerEventType.Scroll && event.keyboardModifiers.isCtrlPressed) {
                    val change = event.changes.firstOrNull()
                    val delta = change?.scrollDelta?.y ?: 0f
                    if (change != null && delta != 0f) {
                        // Wheel up zooms in (taller hours), as in the year and month views.
                        owner.zoomBy(change.position.y, WheelZoomStep.pow(-delta.coerceIn(-3f, 3f)))
                        change.consume()
                    }
                    continue
                }
                val pressed = event.changes.filter { it.pressed }
                if (!ownsGesture && pressed.size >= 2) {
                    val upperY = pressed.minOf { it.position.y }
                    val lowerY = pressed.maxOf { it.position.y }
                    snapshot = owner.begin(upperY, lowerY)
                    ownsGesture = snapshot != null
                }
                val currentSnapshot = snapshot
                if (ownsGesture && currentSnapshot != null && pressed.size >= 2) {
                    val upperY = pressed.minOf { it.position.y }
                    val lowerY = pressed.maxOf { it.position.y }
                    owner.update(currentSnapshot, upperY, lowerY)
                    event.changes.forEach { it.consume() }
                } else if (ownsGesture && pressed.size < 2) {
                    owner.end()
                    ownsGesture = false
                    snapshot = null
                }
                if (event.changes.none { it.pressed }) break
            }
        }
    }

@Composable
private fun TimeSidebar(hours: IntRange, hourHeightDp: Float) {
    val hourCount = hours.count()
    val textColor = WarmInk
    Box(
        modifier = Modifier
            .width(TimeSidebarWidth)
            .height((hourHeightDp * hourCount).dp),
    ) {
        TimeSidebarLabels(hours, hourHeightDp, textColor, Modifier.matchParentSize())
    }
}


@Composable
private fun TimelineTimedDragOverlay(
    active: ActiveTimelineTimedDrag,
    hourHeightDp: Float,
    timeScrollPx: Int,
) {
    val density = LocalDensity.current
    val layout = active.layout
    val target = active.session.target
    val targetPageLeft = layout.anchorOffsetPx +
        (target.date.toDayPage() - layout.anchorPage) * layout.dayStepPx
    val horizontalInsetPx = with(density) { 2.dp.toPx() }
    val targetX = when (target) {
        is TimelineDropTarget.AllDay -> layout.sidebarWidthPx + targetPageLeft + horizontalInsetPx
        is TimelineDropTarget.Timed -> layout.sidebarWidthPx + targetPageLeft +
            if (active.item.origin == TimelineDraggedItemOrigin.OverduePanel) {
                horizontalInsetPx
            } else {
                layout.sourceInsetXPx
            }
    }
    val targetY = when (target) {
        is TimelineDropTarget.AllDay -> layout.dayHeaderHeightPx + with(density) {
            (7.dp + (target.lane * 29).dp).toPx()
        }

        is TimelineDropTarget.Timed -> layout.fixedAllDayBoundaryY +
            ((target.startMinute - DayStartHour * 60) / 60f) * with(density) { hourHeightDp.dp.toPx() } -
            timeScrollPx
    }
    val targetWidth = when (target) {
        is TimelineDropTarget.AllDay -> (layout.dayWidthPx - horizontalInsetPx * 2f).coerceAtLeast(1f)
        is TimelineDropTarget.Timed -> if (active.item.origin == TimelineDraggedItemOrigin.OverduePanel) {
            (layout.dayWidthPx - horizontalInsetPx * 2f).coerceAtLeast(1f)
        } else {
            layout.sourceWidthPx.coerceAtMost(layout.dayWidthPx).coerceAtLeast(1f)
        }
    }
    val targetHeight = when (target) {
        is TimelineDropTarget.AllDay -> with(density) { 24.dp.toPx() }
        is TimelineDropTarget.Timed -> if (active.item.origin == TimelineDraggedItemOrigin.OverduePanel) {
            ((active.item.endMinute - active.item.startMinute) / 60f) * with(density) { hourHeightDp.dp.toPx() }
        } else {
            layout.sourceHeightPx
        }
    }
    val animatedX by steadyFloatAsState(
        targetValue = targetX,
        animationSpec = tween(MotionShort, easing = MotionEmphasized),
        label = "timedDragOverlayX",
    )
    val animatedY by steadyFloatAsState(
        targetValue = targetY,
        animationSpec = tween(MotionShort, easing = MotionEmphasized),
        label = "timedDragOverlayY",
    )
    val animatedWidth by steadyFloatAsState(
        targetValue = targetWidth,
        animationSpec = tween(MotionShort, easing = MotionEmphasized),
        label = "timedDragOverlayWidth",
    )
    val animatedHeight by steadyFloatAsState(
        targetValue = targetHeight,
        animationSpec = tween(MotionShort, easing = MotionEmphasized),
        label = "timedDragOverlayHeight",
    )
    val color = Color(active.item.colorArgb)
    val contentColor = if (color.isDark()) Color.White else Color(0xFF1C1A18)
    val shape = RoundedCornerShape(if (target is TimelineDropTarget.AllDay) 8.dp else 10.dp)
    val cardHeightDp = with(density) { targetHeight.toDp().value }
    val timedTitleScale = ((cardHeightDp - if (active.item.kind == TimelineDraggedItemKind.Task) 18f else 13f) / 20f)
        .coerceIn(0f, 1f)
    val timedVerticalPadding = (1.5f + timedTitleScale * 1.5f).dp
    val timedTitleMaxLines = if (cardHeightDp >= 43f) 2 else 1
    val showLocation = target is TimelineDropTarget.Timed &&
        cardHeightDp >= (if (active.item.kind == TimelineDraggedItemKind.Task) 42f else 40f) &&
        active.item.location.isNotBlank()
    val locationMaxLines = when {
        cardHeightDp >= 86f -> 4
        cardHeightDp >= 68f -> 3
        cardHeightDp >= 52f -> 2
        else -> 1
    }
    Box(
        modifier = Modifier
            .offset { IntOffset(animatedX.roundToInt(), animatedY.roundToInt()) }
            .width(with(density) { animatedWidth.toDp() })
            .height(with(density) { animatedHeight.toDp() })
            .zIndex(100f)
            .shadow(7.dp, shape)
            .then(
                if (active.item.kind == TimelineDraggedItemKind.Task && !active.item.completed) {
                    Modifier.taskPriorityMotion(active.item.priority, color)
                } else {
                    Modifier
                },
            )
            .background(color, shape)
            .testTag("timeline-drag-overlay"),
    ) {
        if (target is TimelineDropTarget.AllDay) {
            Row(
                modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (active.item.kind == TimelineDraggedItemKind.Task) {
                    Icon(
                        imageVector = if (active.item.completed) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                        contentDescription = null,
                        tint = contentColor,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    text = active.item.title,
                    color = contentColor,
                    fontSize = 12.sp,
                    lineHeight = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Clip,
                )
            }
        } else {
            Row(
                modifier = Modifier.fillMaxSize().padding(start = if (active.item.kind == TimelineDraggedItemKind.Task) 5.dp else 6.dp),
                verticalAlignment = Alignment.Top,
            ) {
                if (active.item.kind == TimelineDraggedItemKind.Task) {
                    Icon(
                        imageVector = if (active.item.completed) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                        contentDescription = null,
                        tint = contentColor,
                        modifier = Modifier.padding(top = timedVerticalPadding).size(15.dp),
                    )
                    Spacer(Modifier.width(3.dp))
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .then(if (timedTitleMaxLines > 1 || showLocation) rememberBottomEdgeFade() else Modifier)
                        .padding(top = timedVerticalPadding),
                ) {
                    FadingTimedText(
                        text = active.item.title,
                        color = contentColor,
                        fontSize = 12.sp,
                        lineHeight = 13.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = timedTitleMaxLines,
                        textScale = 0.9f + timedTitleScale * 0.1f,
                        modifier = Modifier.testTag("timeline-drag-overlay-title"),
                    )
                    if (showLocation) {
                        FadingTimedText(
                            text = active.item.location,
                            color = contentColor.copy(alpha = 0.86f),
                            fontSize = 11.sp,
                            lineHeight = 12.sp,
                            maxLines = locationMaxLines,
                            modifier = Modifier.testTag("timeline-drag-overlay-location"),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CurrentTimeLine(
    now: LocalTime,
    todayPageOffset: Dp,
    dayWidth: Dp,
    hourHeightDp: Float,
    topOffset: Dp,
    scrollOffset: Dp,
    modifier: Modifier = Modifier,
) {
    if (now.hour !in DayStartHour..DayEndHour) return
    val minuteOffset = (now.hour * 60 + now.minute) - DayStartHour * 60
    val pillHeight = 18.dp
    val lineCenterY = topOffset + (minuteOffset / 60f * hourHeightDp).dp - scrollOffset
    val lineTopY = lineCenterY - (pillHeight / 2f)
    if (lineTopY < topOffset) return
    val darkPalette = MaterialTheme.colorScheme.background.isDark()
    val indicatorColor = if (darkPalette) Color.White else Color(0xFF1D1511)
    val pillBackground = if (darkPalette) Color.White.copy(alpha = 0.86f) else Color(0xFF1D1511).copy(alpha = 0.72f)
    val pillTextColor = if (darkPalette) Color(0xFF151515) else Color.White
    Box(modifier = modifier) {
        Box(
            modifier = Modifier
                .offset(x = todayPageOffset)
                .offset(y = lineTopY)
                .width(TimeSidebarWidth)
                .height(pillHeight)
                .padding(horizontal = 2.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(pillBackground),
            contentAlignment = Alignment.Center,
        ) {
            Text(now.format(DateTimeFormatter.ofPattern("HH:mm")), color = pillTextColor, fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.Normal)
        }
        Box(
            modifier = Modifier
                .offset(x = TimeSidebarWidth + todayPageOffset, y = lineCenterY)
                .height(1.dp)
                .width(dayWidth)
                .background(indicatorColor.copy(alpha = if (darkPalette) 0.62f else 0.52f)),
        )
    }
}

/** "07:00"…"22:00" down the time column, one per [hourHeightDp]; 10 sp bold, centred. */
@Composable
expect fun TimeSidebarLabels(hours: IntRange, hourHeightDp: Float, textColor: Color, modifier: Modifier)
