@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package com.kgs.calendar.ui

import androidx.compose.ui.semantics.hideFromAccessibility
import com.kgs.calendar.time.*
import kotlinx.datetime.*
import com.kgs.calendar.ui.time.dayMonthFormatter
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import com.kgs.calendar.ui.fadingScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import com.kgs.calendar.ui.res.pluralStringResource
import com.kgs.calendar.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.input.key.key
import androidx.compose.ui.zIndex
import com.kgs.calendar.ui.haptics.DragSnapHaptics
import com.kgs.calendar.ui.haptics.LocalKgsHaptics
import com.kgs.calendar.ui.res.Res
import com.kgs.calendar.data.local.entity.EventEntity
import com.kgs.calendar.data.local.entity.TaskEntity
import com.kgs.calendar.data.settings.TaskColorMode
import com.kgs.calendar.domain.event.displayColor
import com.kgs.calendar.domain.event.isAllDayTopItemOn
import com.kgs.calendar.domain.event.isTentative
import com.kgs.calendar.domain.model.MAX_MULTI_DAY_COUNT
import com.kgs.calendar.domain.task.displayColor
import com.kgs.calendar.domain.task.effectiveStatus
import com.kgs.calendar.domain.task.isInactive
import com.kgs.calendar.domain.task.taskPriorityIntensity
import com.kgs.calendar.domain.time.toDate
import com.kgs.calendar.ui.calendar.DayEndHour
import com.kgs.calendar.ui.calendar.DayPagerPageCount
import com.kgs.calendar.ui.calendar.DayStartHour
import com.kgs.calendar.ui.calendar.DefaultTaskDurationMillis as DEFAULT_TASK_DURATION_MILLIS
import com.kgs.calendar.ui.calendar.toDayDate
import com.kgs.calendar.ui.calendar.toDayPage
import com.kgs.calendar.ui.layout.AllDayOverlayItem
import com.kgs.calendar.ui.layout.allDayContinuationFadeVisualProgress
import com.kgs.calendar.ui.layout.allDayLeadingCornerProgress
import com.kgs.calendar.ui.layout.allDayLeadingCornerRadiusFraction
import com.kgs.calendar.ui.layout.allDayLeadingContinuationProgress
import com.kgs.calendar.ui.layout.allDayPageLeftX
import com.kgs.calendar.ui.layout.allDaySegmentVisualVisibility
import com.kgs.calendar.ui.layout.allDaySegmentContinuesPastViewport
import com.kgs.calendar.ui.layout.allDayStableSurfaceLeft
import com.kgs.calendar.ui.layout.allDayTrailingCornerProgress
import com.kgs.calendar.ui.layout.allDayViewportCardBounds
import com.kgs.calendar.ui.layout.buildAllDayScene
import com.kgs.calendar.ui.layout.buildAllDayViewportWindow
import com.kgs.calendar.ui.layout.interpolateAllDayTransitionLane
import com.kgs.calendar.ui.layout.interpolateAllDayVisualPieceFrame
import com.kgs.calendar.ui.layout.rightEdgeSquashGeometry
import com.kgs.calendar.ui.layout.shouldPreserveRightExitCardShape
import com.kgs.calendar.ui.model.allDayTopStartDate
import com.kgs.calendar.ui.model.continuesAllDayTopItemAfter
import com.kgs.calendar.ui.model.isFullDayTaskOn
import com.kgs.calendar.ui.model.highestOverduePriority
import com.kgs.calendar.ui.model.overdueEntryKey
import com.kgs.calendar.ui.model.occurrenceStartForEdit
import com.kgs.calendar.ui.timeline.AllDayReservation
import com.kgs.calendar.ui.timeline.TimelineDragItemKey
import com.kgs.calendar.ui.timeline.TimelineDragBounds
import com.kgs.calendar.ui.timeline.TimelineDragPoint
import com.kgs.calendar.ui.timeline.TimelineDraggedItem
import com.kgs.calendar.ui.timeline.TimelineDraggedItemKind
import com.kgs.calendar.ui.timeline.TimelineDraggedItemOrigin
import com.kgs.calendar.ui.timeline.TimelineTimedDragStart
import kotlinx.coroutines.flow.map
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import com.kgs.calendar.time.DateTimeFormatter
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.floor
import com.kgs.calendar.ui.theme.LocalAppFontFamily

fun allDayReservationFor(
    date: LocalDate,
    events: List<EventEntity>,
    tasks: List<TaskEntity>,
    taskColorMode: TaskColorMode,
): AllDayReservation {
    val page = date.toDayPage()
    val occupiedLanes = buildAllDayOverlayItems(
        events = events,
        tasks = tasks,
        taskColorMode = taskColorMode,
        visibleStartPage = page,
        visibleEndPage = page,
    ).filter { page in it.startPage..it.endPage }
        .mapTo(mutableSetOf()) { it.lane }
    return AllDayReservation(date = date, lane = firstFreeLaneIndex(occupiedLanes))
}

fun AllDayReservation.minimumViewportHeight(): Dp {
    val rowCount = lane + 1
    return (rowCount * 24 + (rowCount - 1) * 5 + 15).dp
}

@Composable
fun AllDayViewportOverlay(
    events: List<EventEntity>,
    tasks: List<TaskEntity>,
    taskColorMode: TaskColorMode,
    anchorPage: Int,
    anchorOffsetPx: Float,
    dayWidthPx: Float,
    dayStepPx: Float,
    viewportWidthPx: Float,
    layoutViewportWidthPx: Float = viewportWidthPx,
    topOffset: Dp,
    height: Dp,
    timedGridTopPadding: Dp,
    hourHeightDp: Float,
    timeScrollPx: Int,
    defaultEventDurationMinutes: Int,
    draftEvent: DraftEventSelection?,
    onDraftTap: () -> Unit,
    onAllDaySlotSelected: (LocalDate) -> Unit,
    onEventMoved: (String, Long, LocalDate, LocalTime, LocalTime) -> Unit,
    onTaskMoved: (String, Long, LocalDate, LocalTime, LocalTime) -> Unit,
    onEventMovedAllDay: (String, Long, LocalDate) -> Unit,
    onTaskMovedAllDay: (String, Long, LocalDate) -> Unit,
    maxVisibleItems: Int,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onTaskStatusChanged: (TaskEntity, String) -> Unit,
    onDetail: (DetailSheet) -> Unit,
    reservation: AllDayReservation? = null,
    allowVerticalOverflow: Boolean = false,
) {
    if (height <= 0.dp || viewportWidthPx <= 0f || dayStepPx <= 0f) return
    val bufferStartPage = (anchorPage - 10).coerceAtLeast(0)
    val bufferEndPage = (anchorPage + 14).coerceAtMost(DayPagerPageCount - 1)
    val density = LocalDensity.current
    val daySpacingPx = (dayStepPx - dayWidthPx).coerceAtLeast(0f)
    val continuationFadeExitDistancePx = with(density) { 20.dp.toPx() }
    val continuationRenderBleedPx = max(
        continuationFadeExitDistancePx,
        daySpacingPx + with(density) { 9.dp.toPx() },
    )
    val viewportWindow = remember(
        anchorPage,
        anchorOffsetPx,
        dayWidthPx,
        dayStepPx,
        viewportWidthPx,
        layoutViewportWidthPx,
        continuationRenderBleedPx,
        bufferStartPage,
        bufferEndPage,
    ) {
        buildAllDayViewportWindow(
            anchorPage = anchorPage,
            anchorOffsetPx = anchorOffsetPx,
            dayWidthPx = dayWidthPx,
            dayStepPx = dayStepPx,
            viewportWidthPx = viewportWidthPx,
            bufferStartPage = bufferStartPage,
            bufferEndPage = bufferEndPage,
            renderBleedPx = continuationRenderBleedPx,
            layoutViewportWidthPx = layoutViewportWidthPx,
        )
    }
    val visibleStartPage = viewportWindow.layoutStartPage
    val visibleEndPage = viewportWindow.layoutEndPage
    val layoutStartPage = visibleStartPage
    val layoutEndPage = visibleEndPage
    val sourceItems = remember(events, tasks, layoutStartPage, layoutEndPage, taskColorMode) {
        buildAllDayOverlayItems(
            events = events,
            tasks = tasks,
            taskColorMode = taskColorMode,
            visibleStartPage = layoutStartPage,
            visibleEndPage = layoutEndPage,
        )
    }
    val scene = remember(sourceItems, layoutStartPage, layoutEndPage, maxVisibleItems) {
        buildAllDayScene(
            overlayItems = sourceItems,
            visibleStartPage = layoutStartPage,
            visibleEndPage = layoutEndPage,
            maxVisibleItems = maxVisibleItems,
        )
    }
    // The visible items, in the rows of this window.
    val overlayItems = scene.overlayItems
    val pageItemsByPage = scene.pageItemsByPage
    val collapsedVisibleItemLimit = scene.metrics.collapsedVisibleItemLimit
    val overflowLane = scene.metrics.overflowLane
    val expansionProgress by steadyFloatAsState(
        targetValue = if (expanded) 1f else 0f,
        animationSpec = tween(MotionMedium, easing = MotionEmphasized),
        label = "allDayOverflowExpansionProgress",
    )
    val renderExpandedItems = expanded || expansionProgress > 0.01f
    val renderCollapsedItems = !expanded || expansionProgress < 0.999f
    val collapsedConnectorAlpha = (1f - expansionProgress).coerceIn(0f, 1f)
    val collapsedSegmentsByItem = remember(scene) { scene.collapsedLayout.segments.groupBy { it.item.id } }
    var draggingAllDayItemId by remember { mutableStateOf<String?>(null) }
    fun moveAllDayItemToTimed(item: AllDayOverlayItem, date: LocalDate, start: LocalTime, end: LocalTime) {
        item.event?.let { event ->
            onEventMoved(event.resourceHref, event.occurrenceStartForEdit(), date, start, end)
        }
        item.task?.let { task ->
            onTaskMoved(task.resourceHref, task.startAtMillis ?: task.dueAtMillis ?: nowMillis(), date, start, end)
        }
    }
    fun moveAllDayItemToAllDay(item: AllDayOverlayItem, date: LocalDate) {
        item.event?.let { event ->
            onEventMovedAllDay(event.resourceHref, event.occurrenceStartForEdit(), date)
        }
        item.task?.let { task ->
            onTaskMovedAllDay(task.resourceHref, task.startAtMillis ?: task.dueAtMillis ?: nowMillis(), date)
        }
    }
    Box(
        modifier = Modifier
            .offset(y = topOffset)
            .fillMaxWidth()
            .height(height)
            .then(
                if (draggingAllDayItemId == null && !allowVerticalOverflow) {
                    Modifier.verticalClipAllowHorizontalOverflow()
                } else {
                    Modifier
                },
            )
            .testTag("timeline-all-day-overlay")
            .zIndex(9f),
    ) {
        val latestSlotTap by rememberUpdatedState<(Float) -> Unit>(newValue = { x ->
            val pageDelta = floor((x - anchorOffsetPx) / dayStepPx).toInt()
            onAllDaySlotSelected((anchorPage + pageDelta).coerceIn(0, DayPagerPageCount - 1).toDayDate())
        })
        Box(
            modifier = Modifier
                .matchParentSize()
                .pointerInput(Unit) { detectTapGestures { offset -> latestSlotTap(offset.x) } },
        )
        scene.visualPieces.forEach { piece ->
                key("all-day-piece:${piece.key}") {
                    val item = piece.item
                    val itemStartX = allDayPageLeftX(item.startPage, anchorPage, anchorOffsetPx, dayStepPx)
                    val itemEndX = allDayPageLeftX(item.endPage, anchorPage, anchorOffsetPx, dayStepPx) + dayWidthPx
                    val expandedBounds = allDayViewportCardBounds(
                        segmentStartX = itemStartX,
                        segmentEndX = itemEndX,
                        continuesAfterSegment = false,
                        viewportWidthPx = viewportWidthPx,
                    )
                    val expandedGeometry = rightEdgeSquashGeometry(
                        visibleLeftX = expandedBounds.visibleLeftX,
                        visibleRightX = expandedBounds.visibleRightX,
                        minimumLayoutWidthPx = with(density) { 16.dp.toPx() },
                        enabled = shouldPreserveRightExitCardShape(
                            visibleRightX = expandedBounds.visibleRightX,
                            viewportWidthPx = viewportWidthPx,
                            trailingSurfaceOverflowPx = (itemEndX - expandedBounds.visibleRightX).coerceAtLeast(0f),
                        ),
                    )
                    val segment = piece.collapsedSegment
                    val collapsedStartTarget = (segment?.startPage?.takeIf { it > layoutStartPage } ?: item.startPage).toFloat()
                    val collapsedEndTarget = (segment?.endPage?.takeIf { it < layoutEndPage } ?: item.endPage).toFloat()
                    val collapsedStartX = anchorOffsetPx + (collapsedStartTarget - anchorPage) * dayStepPx
                    val collapsedEndX = anchorOffsetPx + (collapsedEndTarget - anchorPage) * dayStepPx + dayWidthPx
                    val collapsedContinuesPastViewport = segment?.let {
                        allDaySegmentContinuesPastViewport(
                            itemStartPage = item.startPage,
                            itemEndPage = item.endPage,
                            segmentEndPage = it.endPage,
                            visibleEndPage = layoutEndPage,
                            segmentEndX = collapsedEndX,
                            viewportEndX = viewportWidthPx,
                        )
                    } ?: false
                    val collapsedContinuesBeforeViewport = segment?.let {
                        it.startPage == layoutStartPage && item.startPage < layoutStartPage
                    } == true
                    val collapsedBounds = allDayViewportCardBounds(
                        segmentStartX = collapsedStartX,
                        segmentEndX = collapsedEndX,
                        continuesAfterSegment = segment?.let {
                            collapsedContinuesPastViewport && item.endPage > it.endPage
                        } == true,
                        viewportWidthPx = viewportWidthPx,
                        continuesBeforeSegment = collapsedContinuesBeforeViewport,
                    )
                    val collapsedGeometry = rightEdgeSquashGeometry(
                        visibleLeftX = collapsedBounds.visibleLeftX,
                        visibleRightX = collapsedBounds.visibleRightX,
                        minimumLayoutWidthPx = with(density) { 16.dp.toPx() },
                        enabled = shouldPreserveRightExitCardShape(
                            visibleRightX = collapsedBounds.visibleRightX,
                            viewportWidthPx = viewportWidthPx,
                            trailingSurfaceOverflowPx = (itemEndX - collapsedBounds.visibleRightX).coerceAtLeast(0f),
                        ),
                    )
                    val collapsedFadeProgress = segment?.let {
                        allDayLeadingContinuationProgress(
                            itemStartPage = item.startPage,
                            itemEndPage = item.endPage,
                            itemStartX = itemStartX,
                            itemEndX = collapsedEndX,
                            dayWidthPx = dayWidthPx,
                            fadeExitDistancePx = continuationFadeExitDistancePx,
                        )
                    } ?: 0f
                    val expandedFadeProgress = allDayLeadingContinuationProgress(
                        itemStartPage = item.startPage,
                        itemEndPage = item.endPage,
                        itemStartX = itemStartX,
                        itemEndX = itemEndX,
                        dayWidthPx = dayWidthPx,
                        fadeExitDistancePx = continuationFadeExitDistancePx,
                    )
                    val animatedCollapsedLane by steadyFloatAsState(
                        targetValue = (segment?.lane ?: overflowLane).toFloat(),
                        animationSpec = tween(MotionMedium, easing = MotionEmphasized),
                        label = "allDayPieceCollapsedLane",
                    )
                    val animatedExpandedLane by steadyFloatAsState(
                        targetValue = item.lane.toFloat(),
                        animationSpec = tween(MotionMedium, easing = MotionEmphasized),
                        label = "allDayPieceExpandedLane",
                    )
                    val frame = interpolateAllDayVisualPieceFrame(
                        collapsedLeftX = collapsedGeometry.layoutLeftX,
                        collapsedWidthPx = collapsedGeometry.layoutWidthPx,
                        collapsedLane = animatedCollapsedLane,
                        collapsedLeadingContinuationProgress = collapsedFadeProgress,
                        expandedLeftX = expandedGeometry.layoutLeftX,
                        expandedWidthPx = expandedGeometry.layoutWidthPx,
                        expandedLane = animatedExpandedLane,
                        expandedLeadingContinuationProgress = expandedFadeProgress,
                        expansionProgress = expansionProgress,
                        primary = piece.primary,
                        visibleWhenCollapsed = segment != null,
                    )
                    if (frame.alpha > 0.001f && frame.widthPx > 1f) {
                        val chipTopDp = 7.dp + (frame.lane * 29f).dp
                        AllDayViewportChip(
                            item = item,
                            visualPieceKey = piece.key,
                            chipLeftPx = frame.leftX,
                            chipTopDp = chipTopDp,
                            allDayHeight = height,
                            timedGridTopPadding = timedGridTopPadding,
                            hourHeightDp = hourHeightDp,
                            timeScrollPx = timeScrollPx,
                            anchorPage = anchorPage,
                            anchorOffsetPx = anchorOffsetPx,
                            dayStepPx = dayStepPx,
                            defaultDurationMinutes = if (item.task != null) (DEFAULT_TASK_DURATION_MILLIS / 60_000L).toInt() else defaultEventDurationMinutes,
                            leadingContinuationProgress = frame.leadingContinuationProgress,
                            leadingCornerProgress = allDayLeadingCornerProgress(
                                itemStartPage = item.startPage,
                                itemEndPage = item.endPage,
                                itemStartX = itemStartX,
                                dayWidthPx = dayWidthPx,
                            ),
                            trailingCornerProgress = allDayTrailingCornerProgress(
                                itemStartPage = item.startPage,
                                itemEndPage = item.endPage,
                                itemEndX = itemEndX,
                                dayWidthPx = dayWidthPx,
                                viewportEndX = viewportWidthPx,
                            ),
                            transitionAlpha = frame.alpha,
                            transitionScaleY = if (segment == null) {
                                0.94f + 0.06f * expansionProgress
                            } else {
                                1f
                            },
                            showPrimaryContent = piece.primary,
                            // A card going into or coming out of a day's overflow fades at that edge; in the
                            // overflow's own row it reaches under the overflow card.
                            leadingAbstractionFade = if (segment?.fromOverflow == true) 1f - expansionProgress else 0f,
                            trailingAbstractionFade = if (segment?.intoOverflow == true) 1f - expansionProgress else 0f,
                            leadingAbstractionReaches = segment?.lane == overflowLane,
                            trailingAbstractionReaches = segment?.lane == overflowLane,
                            modifier = Modifier
                                .offset {
                                    IntOffset(
                                        x = frame.leftX.roundToInt(),
                                        y = with(density) { chipTopDp.roundToPx() },
                                    )
                                }
                                .width(with(density) { frame.widthPx.toDp() }),
                            onTaskStatusChanged = onTaskStatusChanged,
                            onDetail = onDetail,
                            onMoveToTimed = ::moveAllDayItemToTimed,
                            onMoveToAllDay = ::moveAllDayItemToAllDay,
                            onDragStateChanged = { active -> draggingAllDayItemId = if (active) item.id else null },
                        )
                    }
                }
            }
        scene.overflowGroups.forEach { group ->
            val dayLeft = allDayPageLeftX(group.page, anchorPage, anchorOffsetPx, dayStepPx)
            val visibleLeft = dayLeft.coerceAtLeast(0f)
            val visibleRight = (dayLeft + dayWidthPx).coerceAtMost(viewportWidthPx)
            if (visibleRight - visibleLeft <= 1f || !renderCollapsedItems) return@forEach
            key("all-day-overflow:${group.page}") {
                AllDayOverflowChip(
                    modifier = Modifier
                        .offset {
                            IntOffset(visibleLeft.roundToInt(), with(density) { (7.dp + (group.lane * 29).dp).roundToPx() })
                        }
                        .width(with(density) { (visibleRight - visibleLeft).toDp() })
                        .height(22.dp)
                        // Continuation surfaces (including priority tasks) pass underneath the stack.
                        .zIndex(4f)
                        .graphicsLayer { alpha = collapsedConnectorAlpha }
                        .testTag("timeline-all-day-overflow:${group.page}:${group.lane}"),
                    hiddenItems = group.items,
                    onClick = { if (!expanded) onExpandedChange(true) },
                )
            }
        }
        reservation?.let { reserved ->
            val reservedPage = reserved.date.toDayPage()
            val left = allDayPageLeftX(reservedPage, anchorPage, anchorOffsetPx, dayStepPx)
            val visibleLeft = left.coerceAtLeast(0f)
            val visibleRight = (left + dayWidthPx).coerceAtMost(viewportWidthPx)
            if (reservedPage in visibleStartPage..visibleEndPage && visibleRight - visibleLeft > 1f) {
                val animatedLane by steadyFloatAsState(
                    targetValue = reserved.lane.toFloat(),
                    animationSpec = tween(MotionMedium, easing = MotionEmphasized),
                    label = "allDayReservationLane",
                )
                Box(
                    modifier = Modifier
                        .offset {
                            IntOffset(
                                x = visibleLeft.roundToInt(),
                                y = with(density) { (7.dp + (animatedLane * 29f).dp).roundToPx() },
                            )
                        }
                        .width(with(density) { (visibleRight - visibleLeft).toDp() })
                        .height(24.dp)
                        .zIndex(18f)
                        .padding(horizontal = 2.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(WarmBrown.copy(alpha = 0.10f))
                        .border(1.dp, WarmBrown.copy(alpha = 0.38f), RoundedCornerShape(8.dp))
                        .testTag("timeline-all-day-reservation-${reserved.date}-${reserved.lane}"),
                )
            }
        }
        draftEvent?.takeIf { it.allDay }?.let { draft ->
            val draftPage = draft.date.toDayPage()
            val left = allDayPageLeftX(draftPage, anchorPage, anchorOffsetPx, dayStepPx)
            val (laneStart, laneEnd) = draftLane()
            val visibleLeft = (left + laneStart.value * dayWidthPx).coerceAtLeast(0f)
            val visibleRight = (left + laneEnd.value * dayWidthPx).coerceAtMost(viewportWidthPx)
            val draftRow = if (renderExpandedItems) {
                firstFreeLaneIndex(
                    overlayItems
                        .filter { draftPage in it.startPage..it.endPage }
                        .map { it.lane }
                        .toSet(),
                )
            } else {
                val pageItems = pageItemsByPage[draftPage].orEmpty()
                val visibleDraftSlots = when {
                    maxVisibleItems <= 0 -> 0
                    pageItems.size > maxVisibleItems -> collapsedVisibleItemLimit
                    else -> maxVisibleItems
                }
                if (pageItems.size < visibleDraftSlots) pageItems.size else null
            }
            if (visibleRight - visibleLeft > 1f && draftRow != null) {
                val animatedDraftLane by steadyFloatAsState(
                    targetValue = draftRow.toFloat(),
                    animationSpec = tween(MotionMedium, easing = MotionEmphasized),
                    label = "allDayDraftLane",
                )
                Box(
                    modifier = Modifier
                        .offset {
                            IntOffset(
                                x = visibleLeft.roundToInt(),
                                y = with(density) { (7.dp + (animatedDraftLane * 29f).dp).roundToPx() },
                            )
                        }
                        .width(with(density) { (visibleRight - visibleLeft).toDp() })
                        .height(24.dp)
                        .reportDraftBounds()
                        .testTag("editor-wireframe-all-day")
                        .zIndex(20f)
                        .padding(horizontal = 2.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(draft.color).copy(alpha = 0.14f))
                        .border(1.5.dp, Color(draft.color), RoundedCornerShape(8.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onDraftTap,
                        ),
                )
            }
        }
    }
}

/** A card's title that is already the name of the card's tap area, so a screen reader says it once. */
private fun Modifier.namedByCard(): Modifier = semantics { hideFromAccessibility() }

@Composable
private fun AllDayOverflowChip(
    modifier: Modifier,
    hiddenItems: List<AllDayOverlayItem>,
    onClick: () -> Unit,
) {
    val description = stringResource(Res.string.hidden_all_day_items, hiddenItems.size,
        hiddenItems.joinToString(", ") { it.title })
    val shape = RoundedCornerShape(8.dp)
    val frontColor = if (MaterialTheme.colorScheme.background.isDark()) Color(0xFF7E8A96) else Color(0xFFA4AFBA)
    val rearColor = if (MaterialTheme.colorScheme.background.isDark()) Color(0xFF687683) else Color(0xFFB4BEC8)
    val stackColors = listOf(
        rearColor,
        rearColor.copy(alpha = 0.92f),
    )
    val textColor = if (frontColor.isDark()) Color.White else Color(0xFF1C1A18)
    Box(
        modifier = modifier
            .semantics { contentDescription = description }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        stackColors.forEachIndexed { index, color ->
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(18.dp)
                    .align(Alignment.TopCenter)
                    .offset(y = (3 + index * 2).dp)
                    .padding(horizontal = (4 + index * 3).dp)
                    .clip(shape)
                    .background(color),
            )
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(20.dp)
                .align(Alignment.TopCenter)
                .clip(shape)
                .background(frontColor),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "•••",
                color = textColor,
                fontSize = 13.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip,
            )
        }
    }
}

private val AllDayAbstractionFadeReach = 24.dp
private val AllDayAbstractionContinuationExtension = 16.dp

/** Fade actual extended event pixels into the hidden interval, rather than ending a rounded chip at its boundary. */
private fun Modifier.allDayAbstractionEdgeFade(
    leading: Float,
    trailing: Float,
    leadingReach: Float = leading,
    trailingReach: Float = trailing,
): Modifier {
    if (leading <= 0.001f && trailing <= 0.001f) return this
    return drawWithContent {
        // Include the existing leading viewport fade outside the card bounds.
        // A bounds-clipped graphicsLayer would cut that fade off at the sidebar.
        val edge = min(AllDayAbstractionFadeReach.toPx(), size.width / 2f).coerceAtLeast(1f)
        val leadingExtension = AllDayAbstractionContinuationExtension.toPx() * leadingReach
        val trailingExtension = AllDayAbstractionContinuationExtension.toPx() * trailingReach
        val bleed = 20.dp.toPx()
        drawContext.canvas.saveLayer(
            androidx.compose.ui.geometry.Rect(-bleed, 0f, size.width + trailingExtension, size.height),
            androidx.compose.ui.graphics.Paint(),
        )
        drawContent()
        if (leading > 0f) drawRect(
            Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 1f - leading), Color.Black), -leadingExtension, edge * leading),
            topLeft = Offset(-bleed, 0f), size = androidx.compose.ui.geometry.Size(size.width + bleed + trailingExtension, size.height),
            blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
        )
        if (trailing > 0f) drawRect(
            Brush.horizontalGradient(listOf(Color.Black, Color.Black.copy(alpha = 1f - trailing)), size.width - edge * trailing, size.width + trailingExtension),
            topLeft = Offset(-bleed, 0f), size = androidx.compose.ui.geometry.Size(size.width + bleed + trailingExtension, size.height),
            blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
        )
        drawContext.canvas.restore()
    }
}

private fun Modifier.leadingContinuationFade(
    color: Color,
    progress: Float,
    leadingRadius: Dp,
    alphaMultiplier: Float = 1f,
    edgeWidth: Dp = 20.dp,
): Modifier {
    val strength = allDayContinuationFadeVisualProgress(
        continuationProgress = progress,
        transitionProgress = alphaMultiplier,
    )
    if (strength <= 0.001f) return this
    return drawBehind {
        val edge = edgeWidth.toPx() * strength
        val radius = leadingRadius.toPx().coerceIn(0f, size.height / 2f)
        val curveOverlap = radius * 0.1f
        val fadePath = androidx.compose.ui.graphics.Path().apply {
            moveTo(-edge, 0f)
            lineTo(radius, 0f)
            if (radius > 0f) {
                quadraticTo(curveOverlap, curveOverlap, 0f, radius)
            }
            lineTo(0f, size.height - radius)
            if (radius > 0f) {
                quadraticTo(curveOverlap, size.height - curveOverlap, radius, size.height)
            }
            lineTo(-edge, size.height)
            close()
        }
        drawPath(
            path = fadePath,
            brush = Brush.horizontalGradient(
                0f to color.copy(alpha = 0f),
                0.45f to color.copy(alpha = 0.12f * strength),
                0.78f to color.copy(alpha = 0.58f * strength),
                1f to color.copy(alpha = strength),
                startX = -edge,
                endX = 0f,
            ),
        )
    }
}

private fun Modifier.allDayCardSurface(
    color: Color,
    borderColor: Color?,
    dashedBorder: Boolean,
    leadingRadius: Dp,
    trailingRadius: Dp,
    leadingExtension: Dp = 0.dp,
    trailingExtension: Dp = 0.dp,
): Modifier = drawWithContent {
    val leadingRadiusPx = leadingRadius.toPx()
    val trailingRadiusPx = trailingRadius.toPx()
    val borderStroke = when {
        borderColor == null -> 0f
        dashedBorder -> 1.8.dp.toPx()
        else -> 1.dp.toPx()
    }
    val pathLeft = allDayStableSurfaceLeft(
        visibleWidthPx = size.width,
        leadingRadiusPx = leadingRadiusPx,
        trailingRadiusPx = trailingRadiusPx,
        borderStrokePx = borderStroke,
    )
    val surfaceLeft = pathLeft - leadingExtension.toPx()
    val surfaceRight = size.width + trailingExtension.toPx()
    val backgroundPath = androidx.compose.ui.graphics.Path().apply {
        addRoundRect(
            androidx.compose.ui.geometry.RoundRect(
                rect = androidx.compose.ui.geometry.Rect(
                    left = surfaceLeft,
                    top = 0f,
                    right = surfaceRight,
                    bottom = size.height,
                ),
                topLeft = CornerRadius(leadingRadiusPx, leadingRadiusPx),
                topRight = CornerRadius(trailingRadiusPx, trailingRadiusPx),
                bottomRight = CornerRadius(trailingRadiusPx, trailingRadiusPx),
                bottomLeft = CornerRadius(leadingRadiusPx, leadingRadiusPx),
            ),
        )
    }
    // Keep the stable rounded path clipped at the layout edge unless it is an
    // explicit continuation underneath an abstraction.
    clipRect(left = -leadingExtension.toPx(), right = surfaceRight) {
        drawPath(path = backgroundPath, color = color)
        clipRect { this@drawWithContent.drawContent() }
        if (borderColor != null) {
            val inset = borderStroke / 2f
            val borderLeadingRadius = (leadingRadiusPx - inset).coerceAtLeast(0f)
            val borderTrailingRadius = (trailingRadiusPx - inset).coerceAtLeast(0f)
            val borderPath = androidx.compose.ui.graphics.Path().apply {
                addRoundRect(
                    androidx.compose.ui.geometry.RoundRect(
                        rect = androidx.compose.ui.geometry.Rect(
                            left = surfaceLeft + inset,
                            top = inset,
                            right = surfaceRight - inset,
                            bottom = size.height - inset,
                        ),
                        topLeft = CornerRadius(borderLeadingRadius, borderLeadingRadius),
                        topRight = CornerRadius(borderTrailingRadius, borderTrailingRadius),
                        bottomRight = CornerRadius(borderTrailingRadius, borderTrailingRadius),
                        bottomLeft = CornerRadius(borderLeadingRadius, borderLeadingRadius),
                    ),
                )
            }
            drawPath(
                path = borderPath,
                color = borderColor,
                style = Stroke(
                    width = borderStroke,
                    pathEffect = if (dashedBorder) {
                        PathEffect.dashPathEffect(floatArrayOf(10.dp.toPx(), 7.dp.toPx()))
                    } else {
                        null
                    },
                ),
            )
        }
    }
}

@Composable
private fun AllDayViewportChip(
    item: AllDayOverlayItem,
    visualPieceKey: String,
    modifier: Modifier,
    chipLeftPx: Float,
    chipTopDp: Dp,
    allDayHeight: Dp,
    timedGridTopPadding: Dp,
    hourHeightDp: Float,
    timeScrollPx: Int,
    anchorPage: Int,
    anchorOffsetPx: Float,
    dayStepPx: Float,
    defaultDurationMinutes: Int,
    leadingContinuationProgress: Float,
    leadingCornerProgress: Float,
    trailingCornerProgress: Float,
    transitionAlpha: Float = 1f,
    transitionScaleY: Float = 1f,
    showPrimaryContent: Boolean = true,
    leadingAbstractionFade: Float = 0f,
    trailingAbstractionFade: Float = 0f,
    /** Whether the faded edge reaches under the overflow card next to it, which is in the same row. */
    leadingAbstractionReaches: Boolean = false,
    trailingAbstractionReaches: Boolean = false,
    onTaskStatusChanged: (TaskEntity, String) -> Unit,
    onDetail: (DetailSheet) -> Unit,
    onMoveToTimed: (AllDayOverlayItem, LocalDate, LocalTime, LocalTime) -> Unit,
    onMoveToAllDay: (AllDayOverlayItem, LocalDate) -> Unit,
    onDragStateChanged: (Boolean) -> Unit,
) {
    val darkPalette = CurrentDarkPalette
    val eventVisuals = remember(item.event?.status, item.event?.manualColor, item.event?.color, darkPalette) {
        item.event?.cardVisuals(darkPalette = darkPalette)
    }
    val color = eventVisuals?.background ?: Color(item.color)
    val textColor = eventVisuals?.contentColor ?: if (color.isDark()) Color.White else Color(0xFF1C1A18)
    val eventTextStyle = tentativeReadableTextStyle(item.event?.isTentative() == true)
    val pendingAlpha = pendingDeleteAlpha(item.event, item.task)
    val density = LocalDensity.current
    // Square at a full interruption, then round with the same gesture that retracts
    // the fade. Viewport continuations still keep their normal corner morph.
    val leadingRadius = 8.dp * allDayLeadingCornerRadiusFraction(max(leadingCornerProgress, leadingAbstractionFade))
    val trailingRadius = 8.dp * allDayLeadingCornerRadiusFraction(max(trailingCornerProgress, trailingAbstractionFade))
    val shape = RoundedCornerShape(
        topStart = leadingRadius,
        bottomStart = leadingRadius,
        topEnd = trailingRadius,
        bottomEnd = trailingRadius,
    )
    val alpha by steadyFloatAsState(
        targetValue = if (item.completed) 0.48f else 1f,
        animationSpec = tween(MotionMedium, easing = MotionStandard),
        label = "allDayViewportChipAlpha",
    )
    val stableVisualAlpha = alpha * pendingAlpha
    val cardVisualAlpha = stableVisualAlpha * transitionAlpha.coerceIn(0f, 1f)
    var lastCompleted by remember(item.task?.uid) { mutableStateOf(item.completed) }
    var burstKey by remember(item.task?.uid) { mutableStateOf(0) }
    LaunchedEffect(item.completed) {
        if (item.completed && !lastCompleted) burstKey++
        lastCompleted = item.completed
    }
    val haptics = LocalKgsHaptics.current
    var dragX by remember(item.id) { mutableFloatStateOf(0f) }
    var dragY by remember(item.id) { mutableFloatStateOf(0f) }
    var isDragging by remember(item.id) { mutableStateOf(false) }
    var dragPointerOffset by remember(item.id) { mutableStateOf(Offset.Zero) }
    val chipTopPxForDrag = with(density) { chipTopDp.toPx() }
    val allDayHeightPxForDrag = with(density) { allDayHeight.toPx() }
    val timedGridStartPxForDrag = allDayHeightPxForDrag + with(density) { timedGridTopPadding.toPx() }
    val hourHeightPxForDrag = with(density) { hourHeightDp.dp.toPx() }
    val laneTopPx = with(density) { 7.dp.toPx() }
    val laneStridePx = with(density) { 29.dp.toPx() }
    val rawFingerX = chipLeftPx + dragPointerOffset.x + dragX
    val rawFingerY = chipTopPxForDrag + dragPointerOffset.y + dragY
    val snappedPageDelta = if (dayStepPx > 0f) floor((rawFingerX - anchorOffsetPx) / dayStepPx).toInt() else 0
    val snappedPage = (anchorPage + snappedPageDelta).coerceIn(0, DayPagerPageCount - 1)
    val snappedLeftPx = allDayPageLeftX(snappedPage, anchorPage, anchorOffsetPx, dayStepPx)
    val draggedIntoTimedGrid = rawFingerY >= allDayHeightPxForDrag && hourHeightPxForDrag > 0f && dayStepPx > 0f
    val timedPreviewHeight = ((defaultDurationMinutes.coerceIn(DraftMinDurationMinutes, 24 * 60 - 1) / 60f) * hourHeightDp).dp
    val displayHeight by steadyDpAsState(
        targetValue = if (isDragging && draggedIntoTimedGrid) timedPreviewHeight else 24.dp,
        animationSpec = tween(90, easing = MotionStandard),
        label = "allDayDraggedPreviewHeight",
    )
    val snappedDragX = snappedLeftPx - chipLeftPx
    val snappedDragY = if (draggedIntoTimedGrid) {
        val duration = defaultDurationMinutes.coerceIn(DraftMinDurationMinutes, 24 * 60 - 1)
        val gridY = (rawFingerY - timedGridStartPxForDrag + timeScrollPx).coerceAtLeast(0f)
        val minuteOffset = ((gridY / hourHeightPxForDrag) * 60f).roundToInt().snapDraftMinute()
        val startMinute = (DayStartHour * 60 + minuteOffset)
            .coerceIn(DayStartHour * 60, (DayEndHour + 1) * 60 - duration)
        timedGridStartPxForDrag +
            (((startMinute - DayStartHour * 60) / 60f) * hourHeightPxForDrag) -
            timeScrollPx -
            chipTopPxForDrag
    } else {
        val lane = if (laneStridePx > 0f) ((rawFingerY - laneTopPx) / laneStridePx).roundToInt().coerceAtLeast(0) else 0
        (laneTopPx + lane * laneStridePx).coerceIn(0f, (allDayHeightPxForDrag - with(density) { 24.dp.toPx() }).coerceAtLeast(0f)) -
            chipTopPxForDrag
    }
    // One light tick each time the dragged chip visibly snaps to another day, lane or time slot.
    if (isDragging) DragSnapHaptics(slot = snappedDragX.roundToInt() to snappedDragY.roundToInt())
    val displayDragX by steadyFloatAsState(
        targetValue = if (isDragging) snappedDragX else 0f,
        animationSpec = tween(90, easing = MotionStandard),
        label = "allDayDraggedSnapX",
    )
    val displayDragY by steadyFloatAsState(
        targetValue = if (isDragging) snappedDragY else 0f,
        animationSpec = tween(90, easing = MotionStandard),
        label = "allDayDraggedSnapY",
    )
    // Where the chip is changes in every frame of a swipe or a morph; the gesture asks for it when it ends.
    val latestDrop by rememberUpdatedState<() -> Unit>(newValue = {
        val hourHeightPx = with(density) { hourHeightDp.dp.toPx() }
        val fingerX = chipLeftPx + dragPointerOffset.x + dragX
        val fingerY = chipTopPxForDrag + dragPointerOffset.y + dragY
        val pageDelta = if (dayStepPx > 0f) floor((fingerX - anchorOffsetPx) / dayStepPx).toInt() else 0
        val targetDate = (anchorPage + pageDelta).coerceIn(0, DayPagerPageCount - 1).toDayDate()
        if (fingerY >= allDayHeightPxForDrag && hourHeightPx > 0f && dayStepPx > 0f) {
            val duration = defaultDurationMinutes.coerceIn(DraftMinDurationMinutes, 24 * 60 - 1)
            val gridY = (fingerY - timedGridStartPxForDrag + timeScrollPx).coerceAtLeast(0f)
            val minuteOffset = ((gridY / hourHeightPx) * 60f).roundToInt().snapDraftMinute()
            val startMinute = (DayStartHour * 60 + minuteOffset)
                .coerceIn(DayStartHour * 60, (DayEndHour + 1) * 60 - duration)
            onMoveToTimed(item, targetDate, startMinute.toDraftLocalTime(), (startMinute + duration).toDraftLocalTime())
        } else {
            onMoveToAllDay(item, targetDate)
        }
    })
    val latestOnDragStateChanged by rememberUpdatedState(onDragStateChanged)
    val dragModifier = Modifier.pointerInput(item.id) {
        detectDragGesturesAfterLongPress(
            onDragStart = { offset ->
                haptics.dragStart()
                dragPointerOffset = offset
                isDragging = true
                latestOnDragStateChanged(true)
            },
            onDrag = { change, dragAmount ->
                change.consume()
                dragX += dragAmount.x
                dragY += dragAmount.y
            },
            onDragCancel = {
                isDragging = false
                dragX = 0f
                dragY = 0f
                latestOnDragStateChanged(false)
            },
            onDragEnd = {
                haptics.drop()
                latestDrop()
                isDragging = false
                dragX = 0f
                dragY = 0f
                latestOnDragStateChanged(false)
            },
        )
    }
    Box(
        modifier = modifier
            .wrapContentHeight(Alignment.Top, unbounded = true)
            .requiredHeight(displayHeight)
            .testTag(
                if (showPrimaryContent) {
                    "timeline-all-day-item-${item.id}"
                } else {
                    "timeline-all-day-piece-$visualPieceKey"
                },
            )
            .zIndex(
                when {
                    isDragging -> 80f
                    item.task != null && !item.completed && taskPriorityIntensity(item.task.priority) > 0f -> 3f
                    else -> 0f
                },
            )
            .offset {
                IntOffset(
                    x = displayDragX.roundToInt(),
                    y = displayDragY.roundToInt(),
                )
            }
            .allDayAbstractionEdgeFade(
                leading = leadingAbstractionFade,
                trailing = trailingAbstractionFade,
                leadingReach = if (leadingAbstractionReaches) leadingAbstractionFade else 0f,
                trailingReach = if (trailingAbstractionReaches) trailingAbstractionFade else 0f,
            )
            .then(
                Modifier.leadingContinuationFade(
                    color = color,
                    progress = leadingContinuationProgress,
                    leadingRadius = leadingRadius,
                    alphaMultiplier = stableVisualAlpha,
                ),
            )
            .graphicsLayer {
                this.alpha = cardVisualAlpha
                scaleY = transitionScaleY.coerceIn(0f, 1f)
            }
            .then(
                if (item.task != null && !item.completed) {
                    Modifier.taskPriorityMotion(item.task.priority, color)
                } else {
                    Modifier
                },
            )
            .allDayCardSurface(
                color = color,
                borderColor = eventVisuals?.borderColor,
                dashedBorder = eventVisuals?.dashedBorder == true,
                leadingRadius = leadingRadius,
                trailingRadius = trailingRadius,
                leadingExtension = AllDayAbstractionContinuationExtension * if (leadingAbstractionReaches) leadingAbstractionFade else 0f,
                trailingExtension = AllDayAbstractionContinuationExtension * if (trailingAbstractionReaches) trailingAbstractionFade else 0f,
            )
            .then(if (canMoveItemsOf(item.event?.collectionHref ?: item.task?.collectionHref.orEmpty())) dragModifier else Modifier)
            .then(item.event?.let { Modifier.itemContextMenu(it) } ?: item.task?.let { Modifier.itemContextMenu(it) } ?: Modifier),
    ) {
        Box(
            Modifier
                .matchParentSize()
                .clip(shape)
                .clickable {
                    item.event?.let { onDetail(DetailSheet.Event(it)) }
                    item.task?.let { onDetail(DetailSheet.Task(it)) }
                }
                .semantics { contentDescription = item.title },
        )
        if (showPrimaryContent) {
            TaskCardCompletionBurst(burstKey, color = textColor, modifier = Modifier.matchParentSize())
        }
        if (showPrimaryContent) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        start = 6.dp + AllDayAbstractionFadeReach * leadingAbstractionFade,
                        end = 6.dp,
                        top = 3.dp,
                        bottom = 3.dp,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (item.task != null) {
                    TaskStatusCheckbox(
                        status = item.task.effectiveStatus(),
                        tint = textColor,
                        onStatusChange = { onTaskStatusChanged(item.task, it) },
                        boxSize = 18.dp,
                        iconSize = 15.dp,
                        title = item.title,
                    )
                    Spacer(Modifier.width(if (showsPriorityLabel(item.task)) 2.dp else 4.dp))
                    PriorityLabel(item.task, textColor)
                }
                Text(
                    item.title,
                    color = textColor,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.sp,
                    lineHeight = 13.sp,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Clip,
                    textDecoration = item.task?.cardTextDecoration() ?: eventVisuals?.textDecoration,
                    style = eventTextStyle,
                    modifier = Modifier.namedByCard(),
                )
            }
        }
        if (showPrimaryContent) {
            PendingMutationBadge(item.event, item.task, Modifier.align(Alignment.TopEnd).offset(x = 2.dp, y = (-2).dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AllDayArea(
    day: LocalDate,
    visibleStartDate: LocalDate,
    visibleEndDate: LocalDate,
    events: List<EventEntity>,
    tasks: List<TaskEntity>,
    height: Dp,
    onTaskStatusChanged: (TaskEntity, String) -> Unit,
    onDetail: (DetailSheet) -> Unit,
    modifier: Modifier = Modifier,
) {
    var taskPopupOpen by remember(day) { mutableStateOf(false) }
    val allDayEvents = events.filter { it.isAllDayTopItemOn(day) }.take(2)
    val allDayTasks = tasks.filter { it.isFullDayTaskOn(day) }
    // Only the single day being morphed into/out of the month grid registers per-item shared
    // elements, so all-day chips on neighbouring days don't claim stray morph keys.
    val morphThisDay = day == LocalMorphItemDay.current
    if (allDayEvents.isEmpty() && allDayTasks.isEmpty()) {
        Spacer(
            modifier
                .height(height)
                .fillMaxWidth()
                .blockTaps(),
        )
        return
    }
    if (taskPopupOpen) {
        KgsModalBottomSheet(
            onDismissRequest = { taskPopupOpen = false },
            initialContentHeight = (116 + allDayTasks.size * 58).dp,
        ) {
            DayTasksSheet(
                day = day,
                tasks = allDayTasks,
                onTaskStatusChanged = onTaskStatusChanged,
                onTaskClick = { task ->
                    taskPopupOpen = false
                    onDetail(DetailSheet.Task(task))
                },
            )
        }
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .verticalClipAllowHorizontalOverflow()
            .blockTaps()
            .padding(top = 7.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        allDayEvents.forEach {
            val starts = it.allDayTopStartDate() ?: day
            val showTitle = day == maxOf(starts, visibleStartDate)
            AllDayChip(
                title = if (showTitle) it.title else "",
                color = Color(it.displayColor()),
                event = it,
                continuesFromPrevious = it.isAllDayTopItemOn(day.minusDays(1)) && day > visibleStartDate,
                continuesToNext = it.continuesAllDayTopItemAfter(day),
                onClick = { onDetail(DetailSheet.Event(it)) },
                morphDay = morphThisDay,
            )
        }
        if (allDayTasks.isNotEmpty()) {
            val singleTask = allDayTasks.singleOrNull()
            val showSingleTaskTitle = singleTask?.let { task ->
                val starts = task.startAtMillis?.toDate() ?: task.dueAtMillis?.toDate() ?: day
                day == maxOf(starts, visibleStartDate)
            } ?: true
            AllDayTaskChip(
                title = if (allDayTasks.size == 1) {
                    if (showSingleTaskTitle) allDayTasks.first().title else ""
                } else {
                    stringResource(Res.string.task_count, allDayTasks.size)
                },
                color = Color(allDayTasks.first().color),
                completed = allDayTasks.size == 1 && allDayTasks.first().isInactive(),
                priority = singleTask?.priority,
                continuesFromPrevious = singleTask?.isFullDayTaskOn(day.minusDays(1)) == true && day > visibleStartDate,
                continuesToNext = singleTask?.isFullDayTaskOn(day.plusDays(1)) == true && day < visibleEndDate,
                status = singleTask?.effectiveStatus(),
                task = singleTask,
                onStatusChange = if (singleTask != null) {
                    { status -> onTaskStatusChanged(singleTask, status) }
                } else {
                    null
                },
                onClick = {
                    if (allDayTasks.size == 1) {
                        onDetail(DetailSheet.Task(allDayTasks.first()))
                    } else {
                        taskPopupOpen = true
                    }
                },
                morphUid = if (morphThisDay && allDayTasks.size == 1) allDayTasks.first().resourceHref else null,
            )
        }
    }
}


@Composable
private fun DayTasksSheet(
    day: LocalDate,
    tasks: List<TaskEntity>,
    onTaskStatusChanged: (TaskEntity, String) -> Unit,
    onTaskClick: (TaskEntity) -> Unit,
) {
    val sheetScrollState = rememberScrollState()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .fadingScroll(sheetScrollState)
            .padding(horizontal = 22.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            day.format(dayMonthFormatter(LocalAppLocale.current, month = "MMMM", weekday = "EEEE")),
            color = WarmInk,
            fontSize = 22.sp,
            lineHeight = 26.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Text(stringResource(Res.string.task_count, tasks.size), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp, lineHeight = 17.sp)
        tasks.forEach { task ->
            TaskRow(
                task = task,
                taskColorMode = TaskColorMode.Collection,
                onTaskStatusChanged = onTaskStatusChanged,
                onClick = { onTaskClick(task) },
            )
        }
        Spacer(Modifier.height(8.dp))
    }
}

private val OverdueTaskChipHeight = 24.dp
private val OverdueTaskChipSpacing = 5.dp
private val OverduePanelContentPadding = 5.dp
private val OverduePanelFooterHeight = 24.dp

fun overdueTasksPanelContentHeight(taskCount: Int): Dp {
    val count = taskCount.coerceAtLeast(0)
    val gaps = (count - 1).coerceAtLeast(0)
    return OverduePanelFooterHeight +
        OverduePanelContentPadding * 2 +
        OverdueTaskChipHeight * count +
        OverdueTaskChipSpacing * gaps
}

@Composable
fun OverdueTasksBand(
    tasks: List<TaskEntity>,
    layoutWidth: Dp,
    taskColorMode: TaskColorMode,
    animateHighestPriority: Boolean,
    expanded: Boolean,
    maxExpandedHeight: Dp,
    dragSourceDate: LocalDate,
    dragStartMinute: Int,
    onExpandedChange: (Boolean) -> Unit,
    onTaskStatusChanged: (TaskEntity, String) -> Unit,
    onTaskClick: (TaskEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    var draggingTaskHref by remember { mutableStateOf<String?>(null) }
    val expandedContentHeight = overdueTasksPanelContentHeight(tasks.size)
    val targetHeight = if (expanded) minOf(expandedContentHeight, maxExpandedHeight) else OverduePanelFooterHeight
    val panelHeight by steadyDpAsState(
        targetValue = targetHeight,
        animationSpec = tween(
            durationMillis = if (expanded) 380 else 320,
            easing = MotionEmphasized,
        ),
        label = "overdueTasksPanelHeight",
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(panelHeight),
    ) {
        if (tasks.isEmpty()) return@Box
        val fullLabel = pluralStringResource(Res.plurals.overdue_tasks_count, tasks.size, tasks.size)
        val tasksLabel = pluralStringResource(Res.plurals.overdue_tasks_short_count, tasks.size, tasks.size)
        val countLabel = tasks.size.toString()
        val minimizeLabel = stringResource(Res.string.minimize_overdue_tasks)
        val labelStyle = TextStyle(
            fontFamily = LocalAppFontFamily.current,
            fontSize = 12.sp,
            lineHeight = 13.sp,
            fontWeight = FontWeight.SemiBold,
        )
        val textMeasurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val availableLabelWidthPx = with(density) {
            (layoutWidth - 10.dp - 16.dp - 4.dp).coerceAtLeast(0.dp).roundToPx()
        }
        val labelCandidates = if (expanded) listOf(minimizeLabel) else listOf(fullLabel, tasksLabel, countLabel)
        val visibleLabel = labelCandidates.firstOrNull { candidate ->
            textMeasurer.measure(
                text = candidate,
                style = labelStyle,
                maxLines = 1,
                softWrap = false,
            ).size.width <= availableLabelWidthPx
        }
        val highestPriority = remember(tasks) { tasks.highestOverduePriority() }
        val shape = RoundedCornerShape(8.dp)
        val darkMode = MaterialTheme.colorScheme.background.isDark()
        val collapsedContainerColor = WarmBrown
        val containerColor by animateColorAsState(
            targetValue = if (expanded) WarmGrid else collapsedContainerColor,
            animationSpec = tween(
                durationMillis = if (expanded) 380 else 320,
                easing = MotionEmphasized,
            ),
            label = "overdueTasksPanelColor",
        )
        val shadowElevation by steadyDpAsState(
            targetValue = if (expanded) 12.dp else 4.dp,
            animationSpec = tween(
                durationMillis = if (expanded) 380 else 320,
                easing = MotionEmphasized,
            ),
            label = "overdueTasksPanelShadow",
        )
        val collapsedContentColor = if (darkMode) Color.Black else Color.White
        val collapsedIconColor = if (darkMode) DefaultUiTokens.warmBrown else Color.White
        val expandedContentColor = if (WarmGrid.isDark()) Color.White else Color(0xFF1C1A18)
        val contentColor by animateColorAsState(
            targetValue = if (expanded) expandedContentColor else collapsedContentColor,
            animationSpec = tween(
                durationMillis = if (expanded) 380 else 320,
                easing = MotionEmphasized,
            ),
            label = "overdueTasksPanelContentColor",
        )
        val iconColor by animateColorAsState(
            targetValue = if (expanded) WarmBrown else collapsedIconColor,
            animationSpec = tween(
                durationMillis = if (expanded) 380 else 320,
                easing = MotionEmphasized,
            ),
            label = "overdueTasksPanelIconColor",
        )
        val motionModifier = if (animateHighestPriority) {
            Modifier.taskPriorityMotion(
                priority = highestPriority,
                color = collapsedContainerColor,
                expandHorizontally = true,
            )
        } else {
            Modifier
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(if (expanded) Modifier else motionModifier),
        ) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .shadow(shadowElevation, shape, clip = false)
                    .allDayCardSurface(
                        color = containerColor,
                        borderColor = null,
                        dashedBorder = false,
                        leadingRadius = 8.dp,
                        trailingRadius = 8.dp,
                    )
                    .clip(shape),
            ) {
                AnimatedVisibility(
                    visible = expanded || draggingTaskHref != null,
                    enter = fadeIn(
                        animationSpec = tween(MotionShort, delayMillis = MotionShort / 2, easing = MotionStandard),
                    ) + slideInVertically(
                        animationSpec = tween(MotionMedium, easing = MotionEmphasized),
                        initialOffsetY = { -it / 10 },
                    ),
                    exit = fadeOut(animationSpec = tween(MotionShort, easing = MotionStandard)),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    val scrollState = rememberScrollState()
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .alpha(if (expanded) 1f else 0f)
                            .padding(bottom = OverduePanelFooterHeight)
                            .scrollEdges(scrollState, fadeBottom = false)
                            .verticalScroll(scrollState)
                            .padding(
                                horizontal = OverduePanelContentPadding,
                                vertical = OverduePanelContentPadding,
                            ),
                        verticalArrangement = Arrangement.spacedBy(OverdueTaskChipSpacing),
                    ) {
                        tasks.forEach { task ->
                            key(task.overdueEntryKey()) {
                                OverdueTaskChip(
                                    task = task,
                                    color = Color(task.displayColor(taskColorMode)),
                                    sourceDate = dragSourceDate,
                                    startMinute = dragStartMinute,
                                    onDragStarted = {
                                        draggingTaskHref = task.resourceHref
                                        onExpandedChange(false)
                                    },
                                    onDragFinished = { draggingTaskHref = null },
                                    onStatusChange = { status ->
                                        onTaskStatusChanged(task, status)
                                    },
                                    onClick = { onTaskClick(task) },
                                )
                            }
                        }
                    }
                }
            }
            // Keep footer content outside the shaped clip. When today's column leaves on the
            // left, the fixed-width row can translate with it instead of losing letters at its
            // shrinking right edge.
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(OverduePanelFooterHeight)
                    .clip(if (expanded) RoundedCornerShape(bottomStart = 8.dp, bottomEnd = 8.dp) else shape)
                    .desktopTooltip(if (expanded) minimizeLabel else fullLabel)
                    .clickable { onExpandedChange(!expanded) }
                    .semantics { contentDescription = if (expanded) minimizeLabel else fullLabel }
                    .testTag("timeline-overdue-summary"),
            ) {
                Row(
                    modifier = Modifier
                        .width(layoutWidth)
                        .fillMaxHeight()
                        .padding(horizontal = 5.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Start,
                ) {
                    AnimatedContent(
                        targetState = expanded,
                        transitionSpec = {
                            (
                                fadeIn(
                                    tween(
                                        durationMillis = MotionShort,
                                        delayMillis = MotionShort / 2,
                                        easing = MotionEmphasized,
                                    ),
                                ) + scaleIn(
                                    animationSpec = tween(
                                        durationMillis = MotionShort,
                                        delayMillis = MotionShort / 2,
                                        easing = MotionEmphasized,
                                    ),
                                    initialScale = 0.72f,
                                )
                                ) togetherWith
                                (
                                    fadeOut(tween(MotionShort / 2, easing = MotionStandard)) +
                                        scaleOut(
                                            animationSpec = tween(MotionShort / 2, easing = MotionStandard),
                                            targetScale = 0.72f,
                                        )
                                    )
                        },
                        label = "overdueTasksFooterIcon",
                    ) { isExpanded ->
                        Icon(
                            imageVector = if (isExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.TaskAlt,
                            contentDescription = null,
                            tint = iconColor,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    if (visibleLabel != null) {
                        Spacer(Modifier.width(4.dp))
                        AnimatedContent(
                            targetState = visibleLabel,
                            transitionSpec = {
                                (
                                    slideInVertically(
                                        animationSpec = tween(
                                            durationMillis = MotionShort,
                                            delayMillis = MotionShort / 2,
                                            easing = MotionEmphasized,
                                        ),
                                    ) { it / 2 } + fadeIn(
                                        tween(
                                            durationMillis = MotionShort,
                                            delayMillis = MotionShort / 2,
                                            easing = MotionEmphasized,
                                        ),
                                    )
                                    ) togetherWith
                                    (
                                        slideOutVertically(
                                            animationSpec = tween(MotionShort / 2, easing = MotionStandard),
                                        ) { -it / 2 } + fadeOut(
                                            tween(MotionShort / 2, easing = MotionStandard),
                                        )
                                        )
                            },
                            label = "overdueTasksFooterLabel",
                        ) { label ->
                            Text(
                                text = label,
                                color = contentColor,
                                style = labelStyle,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Clip,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OverdueTaskChip(
    task: TaskEntity,
    color: Color,
    sourceDate: LocalDate,
    startMinute: Int,
    onDragStarted: () -> Unit,
    onDragFinished: () -> Unit,
    onStatusChange: (String) -> Unit,
    onClick: () -> Unit,
) {
    val inactive = task.isInactive()
    val textColor = if (color.isDark()) Color.White else Color(0xFF1C1A18)
    val shape = RoundedCornerShape(10.dp)
    val dragReporter = LocalTimedDragReporter.current
    val haptics = LocalKgsHaptics.current
    var coordinates by remember(task.resourceHref) { mutableStateOf<LayoutCoordinates?>(null) }
    var rootOverlayDrag by remember(task.resourceHref) { mutableStateOf(false) }
    val durationMinutes = (DEFAULT_TASK_DURATION_MILLIS / 60_000L).toInt()
    val displayLocation = remember(task.location, task.locationMapVerified) {
        task.location?.cardLocationText(task.locationMapVerified).orEmpty()
    }
    val pendingAlpha = pendingDeleteAlpha(task)
    val dragModifier = Modifier.pointerInput(task.resourceHref, sourceDate, startMinute, dragReporter) {
        detectDragGesturesAfterLongPress(
            onDragStart = { offset ->
                val cardCoordinates = coordinates ?: return@detectDragGesturesAfterLongPress
                if (dragReporter.usesRootOverlay) {
                    val pointer = cardCoordinates.localToRoot(offset)
                    val topLeft = cardCoordinates.positionInRoot()
                    rootOverlayDrag = dragReporter.start(
                        TimelineTimedDragStart(
                            item = TimelineDraggedItem(
                                kind = TimelineDraggedItemKind.Task,
                                resourceHref = task.resourceHref,
                                occurrenceMillis = task.startAtMillis ?: task.dueAtMillis ?: nowMillis(),
                                title = task.title,
                                location = displayLocation,
                                colorArgb = color.toArgb(),
                                priority = task.priority,
                                completed = inactive,
                                sourceDate = sourceDate,
                                startMinute = startMinute,
                                endMinute = startMinute + durationMinutes,
                                origin = TimelineDraggedItemOrigin.OverduePanel,
                            ),
                            pointerInRoot = TimelineDragPoint(pointer.x, pointer.y),
                            cardBoundsInRoot = TimelineDragBounds(
                                left = topLeft.x,
                                top = topLeft.y,
                                width = cardCoordinates.size.width.toFloat(),
                                height = cardCoordinates.size.height.toFloat(),
                            ),
                        ),
                    )
                }
                if (rootOverlayDrag) {
                    haptics.dragStart()
                    onDragStarted()
                }
            },
            onDrag = { change, _ ->
                change.consume()
                if (rootOverlayDrag) {
                    coordinates?.localToRoot(change.position)?.let { pointer ->
                        dragReporter.update(TimelineDragPoint(pointer.x, pointer.y))
                    }
                }
            },
            onDragCancel = {
                if (rootOverlayDrag) dragReporter.cancel(TimelineDragItemKey(TimelineDraggedItemKind.Task, task.resourceHref))
                rootOverlayDrag = false
                onDragFinished()
            },
            onDragEnd = {
                if (rootOverlayDrag) {
                    haptics.drop()
                    dragReporter.end()
                }
                rootOverlayDrag = false
                onDragFinished()
            },
        )
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(OverdueTaskChipHeight)
            .onGloballyPositioned { coordinates = it }
            .alpha((if (inactive) 0.48f else 1f) * pendingAlpha)
            .taskPriorityMotion(if (inactive) null else task.priority, color)
            .background(color, shape)
            .then(if (canMoveItemsOf(task.collectionHref)) dragModifier else Modifier)
            .itemContextMenu(task)
            .testTag("timeline-overdue-task-${task.resourceHref}"),
    ) {
        Box(
            Modifier
                .matchParentSize()
                .clip(shape)
                .clickable(onClick = onClick)
                .semantics { contentDescription = task.title },
        )
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 5.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TaskStatusCheckbox(
                status = task.effectiveStatus(),
                tint = textColor,
                onStatusChange = onStatusChange,
                boxSize = 18.dp,
                iconSize = 15.dp,
                title = task.title,
            )
            Spacer(Modifier.width(if (showsPriorityLabel(task)) 2.dp else 4.dp))
            PriorityLabel(task, textColor)
            FadingTimedText(
                text = task.title,
                color = textColor,
                fontWeight = FontWeight.SemiBold,
                fontSize = 12.sp,
                lineHeight = 13.sp,
                modifier = Modifier.weight(1f).namedByCard(),
            )
        }
        PendingMutationBadge(
            task,
            Modifier.align(Alignment.TopEnd).offset(x = 2.dp, y = (-2).dp),
        )
    }
}

@Composable
private fun AllDayChip(
    title: String,
    color: Color,
    event: EventEntity? = null,
    continuesFromPrevious: Boolean,
    continuesToNext: Boolean,
    onClick: () -> Unit,
    morphDay: Boolean = false,
) {
    val darkPalette = CurrentDarkPalette
    val visuals = remember(event?.status, event?.manualColor, event?.color, darkPalette) {
        event?.cardVisuals(darkPalette = darkPalette)
    }
    val chipColor = visuals?.background ?: color
    val textColor = visuals?.contentColor ?: if (chipColor.isDark()) Color.White else Color(0xFF1C1A18)
    val shape = continuationShape(continuesFromPrevious, continuesToNext)
    val leadingFadeProgress by steadyFloatAsState(
        targetValue = if (continuesFromPrevious) 1f else 0f,
        animationSpec = tween(MotionMedium, easing = MotionEmphasized),
        label = "allDayChipLeadingContinuationFade",
    )
    val eventTextStyle = tentativeReadableTextStyle(event?.isTentative() == true)
    val pendingAlpha = event?.let { pendingDeleteAlpha(it) } ?: 1f
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(24.dp)
            // Option B: an all-day event morphs out of / into its month-cell pill (matched by uid),
            // just like the timed cards, so the events already visible in the month rectangle travel
            // into the all-day band instead of merely scaling with the grid.
            .morphBounds(
                key = "item-${event?.uid}",
                enabled = EnablePerItemMorph && morphDay && event?.uid != null,
                enter = MorphItemCardEnter,
                exit = MorphItemCardExit,
                boundsTransform = MorphItemBoundsTransform,
            )
            .alpha(pendingAlpha)
            .then(
                Modifier.leadingContinuationFade(
                    color = chipColor,
                    progress = leadingFadeProgress,
                    leadingRadius = if (continuesFromPrevious) 0.dp else 8.dp,
                ),
            )
            .drawContinuationBridge(chipColor, continuesFromPrevious, continuesToNext)
            .background(chipColor, shape)
            .then(
                when {
                    visuals?.dashedBorder == true && visuals.borderColor != null -> Modifier.dashedBorder(visuals.borderColor, 7.dp)
                    visuals?.borderColor != null -> Modifier.border(1.dp, visuals.borderColor, shape)
                    else -> Modifier
                },
            ),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .matchParentSize()
                .clip(shape)
                .then(event?.let { Modifier.itemContextMenu(it) } ?: Modifier)
                .clickable(onClick = onClick)
                .semantics { contentDescription = title },
        )
        Text(
            text = title,
            color = textColor,
            fontWeight = FontWeight.SemiBold,
            fontSize = 12.sp,
            lineHeight = 13.sp,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip,
            textDecoration = visuals?.textDecoration,
            style = eventTextStyle,
            modifier = Modifier
                .namedByCard()
                .padding(horizontal = 6.dp, vertical = 3.dp)
                .wrapContentWidth(unbounded = true),
        )
        event?.let {
            PendingMutationBadge(it, Modifier.align(Alignment.TopEnd).offset(x = 2.dp, y = (-2).dp))
        }
    }
}

@Composable
private fun AllDayTaskChip(
    title: String,
    color: Color,
    completed: Boolean,
    priority: Int?,
    continuesFromPrevious: Boolean,
    continuesToNext: Boolean,
    status: String?,
    task: TaskEntity?,
    onStatusChange: ((String) -> Unit)?,
    onClick: () -> Unit,
    morphUid: String? = null,
) {
    var lastCompleted by remember { mutableStateOf(completed) }
    var burstKey by remember { mutableStateOf(0) }
    LaunchedEffect(completed) {
        if (completed && !lastCompleted) burstKey++
        lastCompleted = completed
    }
    val alpha by steadyFloatAsState(
        targetValue = if (completed) 0.48f else 1f,
        animationSpec = tween(MotionMedium, easing = MotionStandard),
        label = "allDayTaskAlpha",
    )
    val shape = continuationShape(continuesFromPrevious, continuesToNext)
    val leadingFadeProgress by steadyFloatAsState(
        targetValue = if (continuesFromPrevious) 1f else 0f,
        animationSpec = tween(MotionMedium, easing = MotionEmphasized),
        label = "allDayTaskLeadingContinuationFade",
    )
    val pendingAlpha = task?.let { pendingDeleteAlpha(it) } ?: 1f
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(24.dp)
            // Option B: a single full-day task morphs out of / into its month-cell pill (matched by
            // uid). Only when it's the lone all-day task — a collapsed "N tasks" chip has no
            // single source pill to match.
            .morphBounds(
                key = "item-${morphUid}",
                enabled = EnablePerItemMorph && morphUid != null,
                enter = MorphItemCardEnter,
                exit = MorphItemCardExit,
                boundsTransform = MorphItemBoundsTransform,
            )
            .alpha(alpha * pendingAlpha)
            .then(
                Modifier.leadingContinuationFade(
                    color = color,
                    progress = leadingFadeProgress,
                    leadingRadius = if (continuesFromPrevious) 0.dp else 8.dp,
                ),
            )
            .taskPriorityMotion(if (completed) null else priority, color)
            .drawContinuationBridge(color, continuesFromPrevious, continuesToNext)
            .background(color, shape),
    ) {
        TaskCardCompletionBurst(burstKey, color = if (color.isDark()) Color.White else WarmBrown, modifier = Modifier.matchParentSize())
        Box(
            Modifier
                .matchParentSize()
                .clip(shape)
                .then(task?.let { Modifier.itemContextMenu(it) } ?: Modifier)
                .clickable(onClick = onClick)
                .semantics { contentDescription = title },
        )
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 5.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val checkTint = if (color.isDark()) Color.White else Color(0xFF1C1A18)
            if (status != null && onStatusChange != null) {
                TaskStatusCheckbox(
                    status = status,
                    tint = checkTint,
                    onStatusChange = onStatusChange,
                    boxSize = 20.dp,
                    iconSize = 16.dp,
                    title = title,
                )
            } else {
                Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (completed) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                        contentDescription = null,
                        tint = checkTint,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            Spacer(Modifier.width(if (task != null && showsPriorityLabel(task)) 2.dp else 4.dp))
            if (task != null) PriorityLabel(task, checkTint)
            Text(
                text = title,
                color = if (color.isDark()) Color.White else Color(0xFF1C1A18),
                fontWeight = FontWeight.SemiBold,
                fontSize = 12.sp,
                lineHeight = 13.sp,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip,
                textDecoration = if (status.equals("CANCELLED", ignoreCase = true)) TextDecoration.LineThrough else null,
                modifier = Modifier.namedByCard().wrapContentWidth(unbounded = true),
            )
        }
        task?.let {
            PendingMutationBadge(it, Modifier.align(Alignment.TopEnd).offset(x = 2.dp, y = (-2).dp))
        }
    }
}
