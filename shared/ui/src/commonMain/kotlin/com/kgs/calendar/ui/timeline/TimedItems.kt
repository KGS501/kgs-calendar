@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package com.kgs.calendar.ui

import com.kgs.calendar.time.*
import kotlinx.datetime.*
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Event
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import androidx.compose.ui.input.key.key
import androidx.compose.ui.zIndex
import com.kgs.calendar.ui.haptics.DragSnapHaptics
import com.kgs.calendar.ui.haptics.LocalKgsHaptics
import com.kgs.calendar.data.local.entity.EventEntity
import com.kgs.calendar.data.local.entity.TaskEntity
import com.kgs.calendar.data.settings.TaskColorMode
import com.kgs.calendar.domain.event.displayColor
import com.kgs.calendar.domain.event.isTentative
import com.kgs.calendar.domain.task.displayColor
import com.kgs.calendar.domain.task.effectiveStatus
import com.kgs.calendar.domain.time.toTimeText
import com.kgs.calendar.domain.task.isInactive
import com.kgs.calendar.domain.task.taskPriorityIntensity
import com.kgs.calendar.ui.calendar.DayEndHour
import com.kgs.calendar.ui.calendar.DayStartHour
import com.kgs.calendar.ui.editor.EditorSchedulePreview
import com.kgs.calendar.ui.layout.TimedCalendarItem
import com.kgs.calendar.ui.layout.TimedPlacement
import com.kgs.calendar.ui.layout.layoutTimedItemsForDay
import com.kgs.calendar.ui.layout.TimelineLane
import com.kgs.calendar.ui.model.occurrenceStartForEdit
import com.kgs.calendar.ui.timeline.TimelineDragBounds
import com.kgs.calendar.ui.timeline.TimelineDragPoint
import com.kgs.calendar.ui.timeline.TimelineDraggedItem
import com.kgs.calendar.ui.timeline.TimelineDraggedItemKind
import com.kgs.calendar.ui.timeline.TimelineDragItemKey
import com.kgs.calendar.ui.timeline.TimelineTimedDragStart
import kotlinx.coroutines.delay
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.cos
import kotlin.math.sqrt
import com.kgs.calendar.ui.theme.LocalAppFontFamily

@Composable
fun DayTimedColumn(
    day: LocalDate,
    hourHeightDp: Float,
    dayWidthPx: Float,
    taskColorMode: TaskColorMode,
    events: List<EventEntity>,
    tasks: List<TaskEntity>,
    draftEvent: DraftEventSelection?,
    onDraftEventChanged: (DraftEventSelection) -> Unit,
    onDraftInteraction: () -> Unit,
    onDraftTap: () -> Unit,
    timeScroll: androidx.compose.foundation.ScrollState,
    gridViewportHeightPx: Int,
    onSlotSelected: (LocalDate, LocalTime) -> Unit,
    onTaskStatusChanged: (TaskEntity, String) -> Unit,
    onEventMoved: (String, Long, LocalDate, LocalTime, LocalTime) -> Unit,
    onTaskMoved: (String, Long, LocalDate, LocalTime, LocalTime) -> Unit,
    onEventMovedAllDay: (String, Long, LocalDate) -> Unit,
    onTaskMovedAllDay: (String, Long, LocalDate) -> Unit,
    onDetail: (DetailSheet) -> Unit,
    modifier: Modifier = Modifier,
    drawGrid: Boolean = true,
    /** How many cards fit next to each other, instead of over each other. */
    sideBySideColumns: Int = 1,
) {
    val gridColor = WarmGrid
    val fontScale = LocalDensity.current.fontScale
    val priorityLabels = LocalViewOptions.current.priorityLabels
    val timedItems = remember(day, events, tasks, hourHeightDp, fontScale, priorityLabels, sideBySideColumns) {
        layoutTimedItemsForDay(
            day = day,
            hourHeightDp = hourHeightDp,
            events = events.filter { !it.allDay },
            tasks = tasks,
            fontScale = fontScale,
            priorityLabels = priorityLabels,
            sideBySideColumns = sideBySideColumns,
        )
    }
    Box(modifier = modifier) {
        if (drawGrid) {
            Box(
                Modifier
                    .matchParentSize()
                    .drawBehind {
                        forEachHour(hourHeightDp, 0f, size.height) { hour ->
                            drawRoundRect(gridColor, hour.topLeft, hour.size, CornerRadius(HourCellCorner.toPx()))
                        }
                    },
            )
        }
        timedItems.forEach { layout ->
            val identity = when (val item = layout.item) {
                is TimedCalendarItem.EventItem -> item.event.resourceHref to item.event.startsAtMillis
                is TimedCalendarItem.TaskItem -> item.task.resourceHref to (item.task.startAtMillis ?: item.task.dueAtMillis)
            }
            androidx.compose.runtime.key(identity) {
                when (val item = layout.item) {
                    is TimedCalendarItem.EventItem -> TimedEventBlock(
                        event = item.event,
                        placement = layout.placement,
                        column = layout.column,
                        sideBySideColumns = sideBySideColumns,
                        day = day,
                        hourHeightDp = hourHeightDp,
                        color = item.event.displayColor(),
                        dayWidthPx = dayWidthPx,
                        onMove = { targetDate, start, end ->
                            onEventMoved(item.event.resourceHref, item.event.occurrenceStartForEdit(), targetDate, start, end)
                        },
                        onMoveAllDay = { targetDate ->
                            onEventMovedAllDay(item.event.resourceHref, item.event.occurrenceStartForEdit(), targetDate)
                        },
                        onClick = { onDetail(DetailSheet.Event(item.event)) },
                    )
                    is TimedCalendarItem.TaskItem -> TimedTaskBlock(
                        task = item.task,
                        placement = layout.placement,
                        column = layout.column,
                        sideBySideColumns = sideBySideColumns,
                        day = day,
                        hourHeightDp = hourHeightDp,
                        color = item.task.displayColor(taskColorMode),
                        dayWidthPx = dayWidthPx,
                        onTaskStatusChanged = onTaskStatusChanged,
                        onMove = { targetDate, start, end ->
                            onTaskMoved(
                                item.task.resourceHref,
                                item.task.startAtMillis ?: item.task.dueAtMillis ?: nowMillis(),
                                targetDate,
                                start,
                                end,
                            )
                        },
                        onMoveAllDay = { targetDate ->
                            onTaskMovedAllDay(
                                item.task.resourceHref,
                                item.task.startAtMillis ?: item.task.dueAtMillis ?: nowMillis(),
                                targetDate,
                            )
                        },
                        onClick = { onDetail(DetailSheet.Task(item.task)) },
                    )
                }
            }
        }
        draftEvent?.takeIf { !it.allDay }?.let { draft ->
            DraftEventWireframe(
                draft = EditorSchedulePreview(draft.date, draft.start, draft.end, draft.allDay),
                color = draft.color,
                hourHeightDp = hourHeightDp,
                dayWidthPx = dayWidthPx,
                onDraftChanged = { changed ->
                    onDraftEventChanged(
                        DraftEventSelection(changed.date, changed.start, changed.end, draft.color, changed.allDay),
                    )
                },
                onInteraction = onDraftInteraction,
                onTap = onDraftTap,
                timeScroll = timeScroll,
                gridViewportHeightPx = gridViewportHeightPx,
            )
        }
    }
}

@Composable
fun FadingTimedText(
    text: String,
    color: Color,
    fontSize: TextUnit,
    lineHeight: TextUnit,
    modifier: Modifier = Modifier,
    fontWeight: FontWeight = FontWeight.Normal,
    maxLines: Int = 1,
    textScale: Float = 1f,
    textDecoration: TextDecoration? = null,
    shadow: Shadow? = null,
) {
    // Single-line text must not wrap; otherwise a title like "Klavier Maximilian"
    // wraps after the first word and the wrapped line gets clipped by maxLines=1,
    // leaving only "Klavier" visible. With softWrap disabled the overflow runs
    // off the right edge where the gradient below fades it out.
    val softWrap = maxLines > 1
    // Scale by adjusting font/line-height directly rather than via graphicsLayer.
    // graphicsLayer scaling with transformOrigin = (0,0) shrinks the rendered text
    // toward the top-left, leaving the right side of the layout visually empty —
    // which made the gradient look like it started far from the card's edge.
    val scaledFontSize = (fontSize.value * textScale).sp
    val scaledLineHeight = (lineHeight.value * textScale).sp
    Box(
        modifier = modifier
            .fillMaxWidth()
            .rightEdgeFadeMask(),
    ) {
        Text(
            text = text,
            color = color,
            fontSize = scaledFontSize,
            lineHeight = scaledLineHeight,
            fontWeight = fontWeight,
            textDecoration = textDecoration,
            style = TextStyle(shadow = shadow, fontFamily = LocalAppFontFamily.current),
            maxLines = maxLines,
            softWrap = softWrap,
            overflow = TextOverflow.Clip,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

private fun Modifier.rightEdgeFadeMask(edgeWidth: Dp = 22.dp): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            val edge = edgeWidth.toPx().coerceAtMost(size.width)
            drawRect(
                brush = Brush.horizontalGradient(
                    0.00f to Color.Black,
                    0.55f to Color.Black.copy(alpha = 0.95f),
                    0.78f to Color.Black.copy(alpha = 0.65f),
                    0.92f to Color.Black.copy(alpha = 0.22f),
                    1.00f to Color.Transparent,
                    startX = size.width - edge,
                    endX = size.width,
                ),
                topLeft = Offset(size.width - edge, 0f),
                size = Size(edge, size.height),
                blendMode = BlendMode.DstIn,
            )
        }

fun Modifier.bottomEdgeFadeMask(edgeHeight: Dp = 8.dp): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            val edge = edgeHeight.toPx().coerceAtMost(size.height)
            drawRect(
                brush = Brush.verticalGradient(
                    0f to Color.Black,
                    1f to Color.Transparent,
                    startY = size.height - edge,
                    endY = size.height,
                ),
                topLeft = Offset(0f, size.height - edge),
                size = Size(size.width, edge),
                blendMode = BlendMode.DstIn,
            )
        }

@Composable
fun tentativeReadableTextStyle(enabled: Boolean): TextStyle =
    if (enabled) {
        val backdrop = if (MaterialTheme.colorScheme.background.isDark()) Color.Black else Color.White
        TextStyle(
            fontFamily = LocalAppFontFamily.current,
            shadow = Shadow(
                color = backdrop.copy(alpha = 0.88f),
                offset = Offset(0f, 1f),
                blurRadius = 3.2f,
            ),
        )
    } else {
        TextStyle(fontFamily = LocalAppFontFamily.current)
    }

private enum class ParticipantDisplayMode { Hidden, Compact, Full }

private data class ParticipantDisplayTarget(
    val mode: ParticipantDisplayMode,
    val fullLimit: Int,
)

/** What a screen reader says for a card, which shows its time only by its place: "Yoga, 18:00-19:00, Studio". */
private fun spokenCardName(title: String, start: Long?, end: Long?, location: String): String =
    listOf(title, listOfNotNull(start, end).distinct().joinToString("-") { it.toTimeText() }, location)
        .filter(String::isNotBlank)
        .joinToString()

private fun EventEntity.spokenName(location: String) = spokenCardName(title, startsAtMillis, endsAtMillis, location)

private fun TaskEntity.spokenName(location: String) =
    spokenCardName(title, startAtMillis?.takeIf { startHasTime }, dueAtMillis?.takeIf { dueHasTime }, location)

@Composable
private fun TimedEventBlock(
    event: EventEntity,
    placement: TimedPlacement,
    column: TimelineLane,
    sideBySideColumns: Int,
    day: LocalDate,
    hourHeightDp: Float,
    color: Int,
    dayWidthPx: Float,
    onMove: (LocalDate, LocalTime, LocalTime) -> Unit,
    onMoveAllDay: (LocalDate) -> Unit,
    onClick: () -> Unit,
) {
    val darkPalette = CurrentDarkPalette
    val visuals = remember(event.status, event.manualColor, event.color, color, darkPalette) {
        event.cardVisuals(darkPalette = darkPalette)
    }
    // See-through (tentative, muted or cancelled) cards stay so in front of another card: that one is
    // cut away there, and the timeline shows through as it does behind any other card.
    val background = visuals.background
    val textColor = visuals.contentColor
    val pendingAlpha = pendingDeleteAlpha(event)
    val attendees = remember(event.attendeesJson) { event.attendeesJson.toCalendarParticipants() }
    var dragX by remember(event.resourceHref, event.startsAtMillis) { mutableStateOf(0f) }
    var dragY by remember(event.resourceHref, event.startsAtMillis) { mutableStateOf(0f) }
    var isDragging by remember(event.resourceHref, event.startsAtMillis) { mutableStateOf(false) }
    var rootOverlayDrag by remember(event.resourceHref, event.startsAtMillis) { mutableStateOf(false) }
    var cardCoordinates by remember(event.resourceHref, event.startsAtMillis) { mutableStateOf<LayoutCoordinates?>(null) }
    val dragReporter = LocalTimedDragReporter.current
    val haptics = LocalKgsHaptics.current
    // occurrenceStartForEdit reads the item's overrides (JSON); every card recomposes when a drag starts or ends.
    val dragKey = remember(event) {
        TimelineDragItemKey(TimelineDraggedItemKind.Event, event.resourceHref, event.occurrenceStartForEdit())
    }
    val hiddenByOverlay = LocalTimelineDraggedItem.current == dragKey
    val movable = canMoveItemsOf(event.collectionHref)
    val latestOverlayDragging by rememberUpdatedState(isDragging && rootOverlayDrag)
    DisposableEffect(dragKey, dragReporter) {
        // A card that leaves mid-drag takes its gesture with it, so its overlay goes too.
        onDispose { if (latestOverlayDragging) dragReporter.cancel(dragKey) }
    }
    val density = LocalDensity.current
    val hourHeightPxForDrag = with(density) { hourHeightDp.dp.toPx() }
    val dayStepPx = dayWidthPx + with(density) { DayColumnSpacing.toPx() }
    val duration = (placement.endMinute - placement.startMinute).coerceAtLeast(DraftMinDurationMinutes)
    val snappedDayDelta = if (dayStepPx > 0f) (dragX / dayStepPx).roundToInt() else 0
    val snappedMinuteDelta = if (hourHeightPxForDrag > 0f) {
        ((dragY / hourHeightPxForDrag) * 60f).roundToInt().snapDraftMinute()
    } else {
        0
    }
    val snappedStart = (placement.startMinute + snappedMinuteDelta)
        .snapDraftMinute()
        .coerceIn(DayStartHour * 60, (DayEndHour + 1) * 60 - duration)
    val snappedDragYPx = with(density) { ((snappedStart - placement.startMinute) / 60f * hourHeightDp).dp.toPx() }
    // Root-overlay drags tick in TimelineView, which owns their drop target.
    if (isDragging && !rootOverlayDrag) DragSnapHaptics(slot = snappedDayDelta to snappedStart)
    val animatedDragX by steadyFloatAsState(
        targetValue = if (isDragging) snappedDayDelta * dayStepPx else 0f,
        animationSpec = tween(110, easing = MotionStandard),
        label = "eventDragX",
    )
    val animatedDragY by steadyFloatAsState(
        targetValue = if (isDragging) snappedDragYPx else 0f,
        animationSpec = tween(110, easing = MotionStandard),
        label = "eventDragY",
    )
    val titleScale = ((placement.heightDp - 13f) / 20f).coerceIn(0f, 1f)
    val compactVerticalPadding = (1.5f + titleScale * 1.5f).dp
    val compactTitleScale = 0.9f + titleScale * 0.1f
    val showTitle = placement.heightDp >= 13f
    val titleMaxLines = if (placement.heightDp >= 43f) 2 else 1
    val displayLocation = remember(event.location, event.locationMapVerified) {
        event.location
            ?.cardLocationText(event.locationMapVerified)
            .orEmpty()
    }
    val showLocation = placement.heightDp >= 40f && displayLocation.isNotBlank()
    val locationMaxLines = when {
        placement.heightDp >= 86f -> 4
        placement.heightDp >= 68f -> 3
        placement.heightDp >= 52f -> 2
        else -> 1
    }
    val participantMode = when {
        attendees.isEmpty() || placement.heightDp < 5f -> ParticipantDisplayMode.Hidden
        placement.heightDp >= 72f -> ParticipantDisplayMode.Full
        else -> ParticipantDisplayMode.Compact
    }
    val compactParticipantScale = ((placement.heightDp - 5f) / 18f).coerceIn(0.34f, 1f)
    val participantLimit = if (displayLocation.isNotBlank() && placement.heightDp < 88f) 2 else 6
    val participantTarget = ParticipantDisplayTarget(
        mode = participantMode,
        fullLimit = if (participantMode == ParticipantDisplayMode.Full) participantLimit else 0,
    )
    val fadeTextBottom = titleMaxLines > 1 || showLocation
    val textShadow = if (event.isTentative()) {
        Shadow(
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
            offset = Offset(0f, 1f),
            blurRadius = 3.2f,
        )
    } else {
        null
    }
    val dragModifier = Modifier.pointerInput(event.resourceHref, event.startsAtMillis, placement, hourHeightDp, dayWidthPx) {
        val hourHeightPx = with(density) { hourHeightDp.dp.toPx() }
        val dayStep = dayWidthPx + with(density) { DayColumnSpacing.toPx() }
        detectDragGesturesAfterLongPress(
            onDragStart = { offset ->
                haptics.dragStart()
                isDragging = true
                val coordinates = cardCoordinates
                rootOverlayDrag = dragReporter.usesRootOverlay && coordinates != null
                if (rootOverlayDrag && coordinates != null) {
                    val pointer = coordinates.localToRoot(offset)
                    val topLeft = coordinates.positionInRoot()
                    rootOverlayDrag = dragReporter.start(
                        TimelineTimedDragStart(
                            item = TimelineDraggedItem(
                                kind = TimelineDraggedItemKind.Event,
                                resourceHref = event.resourceHref,
                                occurrenceMillis = event.occurrenceStartForEdit(),
                                title = event.title,
                                location = displayLocation,
                                colorArgb = background.toArgb(),
                                priority = null,
                                completed = false,
                                sourceDate = day,
                                startMinute = placement.startMinute,
                                endMinute = placement.endMinute,
                            ),
                            pointerInRoot = TimelineDragPoint(pointer.x, pointer.y),
                            cardBoundsInRoot = TimelineDragBounds(
                                left = topLeft.x,
                                top = topLeft.y,
                                width = coordinates.size.width.toFloat(),
                                height = coordinates.size.height.toFloat(),
                            ),
                        ),
                    )
                }
            },
            onDrag = { change, dragAmount ->
                change.consume()
                if (rootOverlayDrag) {
                    cardCoordinates?.localToRoot(change.position)?.let { pointer ->
                        dragReporter.update(TimelineDragPoint(pointer.x, pointer.y))
                    }
                } else {
                    dragX += dragAmount.x
                    dragY += dragAmount.y
                }
            },
            onDragCancel = {
                if (rootOverlayDrag) dragReporter.cancel(dragKey)
                isDragging = false
                rootOverlayDrag = false
                dragX = 0f
                dragY = 0f
            },
            onDragEnd = {
                haptics.drop()
                if (rootOverlayDrag) {
                    dragReporter.end()
                } else {
                    val dayDelta = if (dayStep > 0f) (dragX / dayStep).roundToInt() else 0
                    val minuteDelta = ((dragY / hourHeightPx) * 60f).roundToInt().snapDraftMinute()
                    val nextStart = (placement.startMinute + minuteDelta)
                        .snapDraftMinute()
                        .coerceIn(DayStartHour * 60, (DayEndHour + 1) * 60 - duration)
                    val targetDate = day.plusDays(dayDelta.toLong())
                    val movedTopPx = with(density) { placement.topDp.dp.toPx() } + dragY
                    if (movedTopPx < with(density) { (-16).dp.toPx() }) {
                        onMoveAllDay(targetDate)
                    } else {
                        onMove(targetDate, nextStart.toDraftLocalTime(), (nextStart + duration).toDraftLocalTime())
                    }
                }
                isDragging = false
                rootOverlayDrag = false
                dragX = 0f
                dragY = 0f
            },
        )
    }
    val lane = rememberAnimatedLane(column, sideBySideColumns)
    val depth = lane.depth(column)
    if (depth > 0 && !hiddenByOverlay && !isDragging) TimelineGap(placement, lane, hourHeightDp, depth, alpha = pendingAlpha)
    Row(
        modifier = Modifier
            .offset {
                IntOffset(
                    animatedDragX.roundToInt(),
                    with(density) { (placement.topDp.dp.toPx() + animatedDragY).roundToInt() },
                )
            }
            .zIndex(if (isDragging) 20f else depth * 4f + 1f)
            .fillMaxWidth()
            .height(placement.heightDp.dp),
    ) {
        val shape = RoundedCornerShape(CardCorner)
        Box(
            modifier = Modifier
                .animatedLane(lane)
                .fillMaxHeight()
                // Option B: morph this card out of / into its month-cell pill (matched by uid).
                .morphBounds(
                    key = "item-${event.resourceHref}",
                    enabled = EnablePerItemMorph && day == LocalMorphItemDay.current,
                    enter = MorphItemCardEnter,
                    exit = MorphItemCardExit,
                    boundsTransform = MorphItemBoundsTransform,
                )
                .padding(vertical = CardVerticalPadding)
                .alpha(if (hiddenByOverlay) 0f else pendingAlpha)
                .background(background, shape)
                .onGloballyPositioned { cardCoordinates = it }
                .testTag("timeline-timed-event-${event.resourceHref}")
                .itemContextMenu(event)
                .then(if (movable) dragModifier else Modifier),
        ) {
            Box(
                Modifier
                    .matchParentSize()
                    .clip(shape)
                    .clickable(onClick = onClick)
                    .semantics { contentDescription = event.spokenName(displayLocation) },
            )
            Box(Modifier.matchParentSize()) {
                if (showTitle) {
                    Column(
                        modifier = Modifier
                            .fillMaxHeight()
                            .then(if (fadeTextBottom) Modifier.bottomEdgeFadeMask() else Modifier)
                            .padding(start = 6.dp, end = 0.dp, top = compactVerticalPadding, bottom = 0.dp),
                        verticalArrangement = Arrangement.Top,
                    ) {
                        FadingTimedText(
                            text = event.title,
                            modifier = Modifier.namedByCard(),
                            color = textColor,
                            fontSize = 12.sp,
                            lineHeight = 13.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = titleMaxLines,
                            textScale = compactTitleScale,
                            textDecoration = visuals.textDecoration,
                            shadow = textShadow,
                        )
                        if (showLocation) {
                            FadingTimedText(
                                text = displayLocation,
                                modifier = Modifier.namedByCard(),
                                color = textColor.copy(alpha = 0.86f),
                                fontSize = 11.sp,
                                lineHeight = 12.sp,
                                maxLines = locationMaxLines,
                                textDecoration = visuals.textDecoration,
                                shadow = textShadow,
                            )
                        }
                    }
                }
            }
            // Most events have no participants, and this is laid out in every frame of a morph.
            if (attendees.isNotEmpty()) AnimatedContent(
                targetState = participantTarget,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .fillMaxWidth(),
                transitionSpec = {
                    val shrinking = initialState.mode == ParticipantDisplayMode.Full &&
                        (targetState.mode != ParticipantDisplayMode.Full || targetState.fullLimit < initialState.fullLimit)
                    val entering = if (shrinking) {
                        fadeIn(tween(120, delayMillis = 90, easing = MotionStandard)) +
                            scaleIn(tween(120, delayMillis = 90, easing = MotionStandard), initialScale = 0.9f)
                    } else {
                        fadeIn(tween(150, easing = MotionStandard)) +
                            scaleIn(tween(150, easing = MotionStandard), initialScale = 0.86f)
                    }
                    val exiting = if (shrinking) {
                        fadeOut(tween(90, easing = MotionStandard)) +
                            scaleOut(tween(90, easing = MotionStandard), targetScale = 0.92f)
                    } else {
                        fadeOut(tween(110, easing = MotionStandard)) +
                            scaleOut(tween(110, easing = MotionStandard), targetScale = 0.86f)
                    }
                    entering.togetherWith(exiting).using(SizeTransform(clip = false))
                },
                label = "participantStackMorph",
            ) { target ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer { clip = false },
                    contentAlignment = Alignment.BottomEnd,
                ) {
                    when (target.mode) {
                        ParticipantDisplayMode.Full -> EventParticipantStack(
                            attendees = attendees,
                            eventColor = visuals.baseColor,
                            contentColor = textColor,
                            modifier = Modifier
                                .padding(end = 4.dp, bottom = 2.dp)
                                .fillMaxWidth(0.92f),
                            circleSize = 22.dp,
                            maxVisible = target.fullLimit,
                        )

                        ParticipantDisplayMode.Compact -> CompactParticipantStatusDots(
                            attendees = attendees,
                            scale = compactParticipantScale,
                            modifier = Modifier.padding(end = 3.dp),
                        )

                        ParticipantDisplayMode.Hidden -> Spacer(Modifier.size(0.dp))
                    }
                }
            }
            Box(
                Modifier
                    .matchParentSize()
                    .then(
                        when {
                            visuals.dashedBorder && visuals.borderColor != null -> Modifier.dashedBorder(visuals.borderColor, 10.dp)
                            visuals.borderColor != null -> Modifier.border(1.dp, visuals.borderColor, shape)
                            else -> Modifier
                        },
                    ),
            )
            PendingMutationBadge(
                event = event,
                modifier = Modifier.align(Alignment.TopEnd).offset(x = 2.dp, y = (-2).dp),
            )
        }
    }
}

@Composable
private fun TimedTaskBlock(
    task: TaskEntity,
    placement: TimedPlacement,
    column: TimelineLane,
    sideBySideColumns: Int,
    day: LocalDate,
    hourHeightDp: Float,
    color: Int,
    dayWidthPx: Float,
    onTaskStatusChanged: (TaskEntity, String) -> Unit,
    onMove: (LocalDate, LocalTime, LocalTime) -> Unit,
    onMoveAllDay: (LocalDate) -> Unit,
    onClick: () -> Unit,
) {
    val background = remember(color) { Color(color) }
    val textColor = remember(color) { if (background.isDark()) Color.White else Color(0xFF1C1A18) }
    val pendingAlpha = pendingDeleteAlpha(task)
    var lastCompleted by remember(task.resourceHref) { mutableStateOf(task.isCompleted) }
    var burstKey by remember(task.resourceHref) { mutableStateOf(0) }
    LaunchedEffect(task.isCompleted) {
        if (task.isCompleted && !lastCompleted) burstKey++
        lastCompleted = task.isCompleted
    }
    val inactive = task.isInactive()
    val textDecoration = task.cardTextDecoration()
    val taskAlpha by steadyFloatAsState(
        targetValue = if (inactive) 0.48f else 1f,
        animationSpec = tween(MotionMedium, easing = MotionStandard),
        label = "timedTaskAlpha",
    )
    var dragX by remember(task.resourceHref, task.startAtMillis, task.dueAtMillis) { mutableStateOf(0f) }
    var dragY by remember(task.resourceHref, task.startAtMillis, task.dueAtMillis) { mutableStateOf(0f) }
    var isDragging by remember(task.resourceHref, task.startAtMillis, task.dueAtMillis) { mutableStateOf(false) }
    var rootOverlayDrag by remember(task.resourceHref, task.startAtMillis, task.dueAtMillis) { mutableStateOf(false) }
    var cardCoordinates by remember(task.resourceHref, task.startAtMillis, task.dueAtMillis) { mutableStateOf<LayoutCoordinates?>(null) }
    val dragReporter = LocalTimedDragReporter.current
    val haptics = LocalKgsHaptics.current
    val dragKey = TimelineDragItemKey(TimelineDraggedItemKind.Task, task.resourceHref)
    val hiddenByOverlay = LocalTimelineDraggedItem.current == dragKey
    val movable = canMoveItemsOf(task.collectionHref)
    val latestOverlayDragging by rememberUpdatedState(isDragging && rootOverlayDrag)
    DisposableEffect(dragKey, dragReporter) {
        onDispose { if (latestOverlayDragging) dragReporter.cancel(dragKey) }
    }
    val density = LocalDensity.current
    val hourHeightPxForDrag = with(density) { hourHeightDp.dp.toPx() }
    val dayStepPx = dayWidthPx + with(density) { DayColumnSpacing.toPx() }
    val duration = (placement.endMinute - placement.startMinute).coerceAtLeast(DraftMinDurationMinutes)
    val snappedDayDelta = if (dayStepPx > 0f) (dragX / dayStepPx).roundToInt() else 0
    val snappedMinuteDelta = if (hourHeightPxForDrag > 0f) {
        ((dragY / hourHeightPxForDrag) * 60f).roundToInt().snapDraftMinute()
    } else {
        0
    }
    val snappedStart = (placement.startMinute + snappedMinuteDelta)
        .snapDraftMinute()
        .coerceIn(DayStartHour * 60, (DayEndHour + 1) * 60 - duration)
    val snappedDragYPx = with(density) { ((snappedStart - placement.startMinute) / 60f * hourHeightDp).dp.toPx() }
    // Root-overlay drags tick in TimelineView, which owns their drop target.
    if (isDragging && !rootOverlayDrag) DragSnapHaptics(slot = snappedDayDelta to snappedStart)
    val animatedDragX by steadyFloatAsState(
        targetValue = if (isDragging) snappedDayDelta * dayStepPx else 0f,
        animationSpec = tween(110, easing = MotionStandard),
        label = "taskDragX",
    )
    val animatedDragY by steadyFloatAsState(
        targetValue = if (isDragging) snappedDragYPx else 0f,
        animationSpec = tween(110, easing = MotionStandard),
        label = "taskDragY",
    )
    val titleScale = ((placement.heightDp - 18f) / 18f).coerceIn(0f, 1f)
    val compactVerticalPadding = (1.5f + titleScale * 1.5f).dp
    val compactTitleScale = 0.9f + titleScale * 0.1f
    val showTitle = placement.heightDp >= 18f
    val titleMaxLines = if (placement.heightDp >= 43f) 2 else 1
    val displayLocation = remember(task.location, task.locationMapVerified) {
        task.location
            ?.cardLocationText(task.locationMapVerified)
            .orEmpty()
    }
    val showLocation = placement.heightDp >= 42f && displayLocation.isNotBlank()
    val locationMaxLines = when {
        placement.heightDp >= 86f -> 4
        placement.heightDp >= 68f -> 3
        placement.heightDp >= 52f -> 2
        else -> 1
    }
    val checkboxBoxSize = min(18f, (placement.heightDp - 2f).coerceAtLeast(15f))
    val checkboxIconSize = min(15f, checkboxBoxSize)
    val checkboxTopOffset = min(
        compactVerticalPadding.value,
        max(0f, ((placement.heightDp - 2f) - checkboxBoxSize) / 2f),
    ).dp
    val dragModifier = Modifier.pointerInput(task.resourceHref, placement, hourHeightDp, dayWidthPx) {
        val hourHeightPx = with(density) { hourHeightDp.dp.toPx() }
        val dayStep = dayWidthPx + with(density) { DayColumnSpacing.toPx() }
        detectDragGesturesAfterLongPress(
            onDragStart = { offset ->
                haptics.dragStart()
                isDragging = true
                val coordinates = cardCoordinates
                rootOverlayDrag = dragReporter.usesRootOverlay && coordinates != null
                if (rootOverlayDrag && coordinates != null) {
                    val pointer = coordinates.localToRoot(offset)
                    val topLeft = coordinates.positionInRoot()
                    rootOverlayDrag = dragReporter.start(
                        TimelineTimedDragStart(
                            item = TimelineDraggedItem(
                                kind = TimelineDraggedItemKind.Task,
                                resourceHref = task.resourceHref,
                                occurrenceMillis = task.startAtMillis ?: task.dueAtMillis ?: nowMillis(),
                                title = task.title,
                                location = displayLocation,
                                colorArgb = background.toArgb(),
                                priority = task.priority,
                                completed = inactive,
                                sourceDate = day,
                                startMinute = placement.startMinute,
                                endMinute = placement.endMinute,
                            ),
                            pointerInRoot = TimelineDragPoint(pointer.x, pointer.y),
                            cardBoundsInRoot = TimelineDragBounds(
                                left = topLeft.x,
                                top = topLeft.y,
                                width = coordinates.size.width.toFloat(),
                                height = coordinates.size.height.toFloat(),
                            ),
                        ),
                    )
                }
            },
            onDrag = { change, dragAmount ->
                change.consume()
                if (rootOverlayDrag) {
                    cardCoordinates?.localToRoot(change.position)?.let { pointer ->
                        dragReporter.update(TimelineDragPoint(pointer.x, pointer.y))
                    }
                } else {
                    dragX += dragAmount.x
                    dragY += dragAmount.y
                }
            },
            onDragCancel = {
                if (rootOverlayDrag) dragReporter.cancel(dragKey)
                isDragging = false
                rootOverlayDrag = false
                dragX = 0f
                dragY = 0f
            },
            onDragEnd = {
                haptics.drop()
                if (rootOverlayDrag) {
                    dragReporter.end()
                } else {
                    val dayDelta = if (dayStep > 0f) (dragX / dayStep).roundToInt() else 0
                    val minuteDelta = ((dragY / hourHeightPx) * 60f).roundToInt().snapDraftMinute()
                    val nextStart = (placement.startMinute + minuteDelta)
                        .snapDraftMinute()
                        .coerceIn(DayStartHour * 60, (DayEndHour + 1) * 60 - duration)
                    val targetDate = day.plusDays(dayDelta.toLong())
                    val movedTopPx = with(density) { placement.topDp.dp.toPx() } + dragY
                    if (movedTopPx < with(density) { (-16).dp.toPx() }) {
                        onMoveAllDay(targetDate)
                    } else {
                        onMove(targetDate, nextStart.toDraftLocalTime(), (nextStart + duration).toDraftLocalTime())
                    }
                }
                isDragging = false
                rootOverlayDrag = false
                dragX = 0f
                dragY = 0f
            },
        )
    }
    val lane = rememberAnimatedLane(column, sideBySideColumns)
    val depth = lane.depth(column)
    val motion = rememberPriorityMotion(if (inactive) null else task.priority)
    if (depth > 0 && !hiddenByOverlay && !isDragging) TimelineGap(placement, lane, hourHeightDp, depth, alpha = pendingAlpha, motion)
    Row(
        modifier = Modifier
            .offset {
                IntOffset(
                    animatedDragX.roundToInt(),
                    with(density) { (placement.topDp.dp.toPx() + animatedDragY).roundToInt() },
                )
            }
            .zIndex(if (isDragging) 20f else depth * 4f + if (!inactive && taskPriorityIntensity(task.priority) > 0f) 3f else 1f)
            .fillMaxWidth()
            .height(placement.heightDp.dp),
        verticalAlignment = Alignment.Top,
    ) {
        val shape = RoundedCornerShape(CardCorner)
        Box(
            modifier = Modifier
                .animatedLane(lane)
                .fillMaxHeight()
                // Option B: morph this task card out of / into its month-cell pill (matched by uid).
                .morphBounds(
                    key = "item-${task.resourceHref}",
                    enabled = EnablePerItemMorph && day == LocalMorphItemDay.current,
                    enter = MorphItemCardEnter,
                    exit = MorphItemCardExit,
                    boundsTransform = MorphItemBoundsTransform,
                )
                .priorityMotion(motion, background)
                .padding(vertical = CardVerticalPadding)
                .alpha(if (hiddenByOverlay) 0f else taskAlpha * pendingAlpha)
                .background(background, shape)
                .onGloballyPositioned { cardCoordinates = it }
                .testTag("timeline-timed-task-${task.resourceHref}")
                .itemContextMenu(task)
                .then(if (movable) dragModifier else Modifier),
        ) {
            TaskCardCompletionBurst(burstKey, color = textColor, modifier = Modifier.matchParentSize())
            Box(
                Modifier
                    .matchParentSize()
                    .clip(shape)
                    .clickable(onClick = onClick)
                    .semantics { contentDescription = task.spokenName(displayLocation) },
            )
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 5.dp),
                verticalAlignment = Alignment.Top,
            ) {
                TaskStatusCheckbox(
                    status = task.effectiveStatus(),
                    title = task.title,
                    tint = textColor,
                    onStatusChange = { onTaskStatusChanged(task, it) },
                    boxSize = checkboxBoxSize.dp,
                    iconSize = checkboxIconSize.dp,
                    modifier = Modifier.offset(y = checkboxTopOffset),
                )
                val secondLine = placement.heightDp >= 35f
                val compactPill = !secondLine && showsPriorityLabel(task)
                // The checkbox glyph already carries a little inner margin, so the pill can sit tight
                // against it. Centre it on the checkbox rather than on the title's first baseline.
                Spacer(Modifier.width(if (compactPill) 1.dp else 3.dp))
                if (compactPill) Box(
                    Modifier.offset(y = checkboxTopOffset).height(checkboxBoxSize.dp),
                    contentAlignment = Alignment.CenterStart,
                ) { PriorityLabel(task, textColor, endGap = 2.dp) }
                if (showTitle) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .then(if (titleMaxLines > 1 || showLocation) Modifier.bottomEdgeFadeMask() else Modifier)
                            .padding(top = compactVerticalPadding),
                    ) {
                        FadingTimedText(
                            text = task.title,
                            modifier = Modifier.namedByCard(),
                            color = textColor,
                            maxLines = titleMaxLines,
                            fontSize = 12.sp,
                            lineHeight = 13.sp,
                            fontWeight = FontWeight.Medium,
                            textScale = compactTitleScale,
                            textDecoration = textDecoration,
                        )
                        if (secondLine) Row(verticalAlignment = Alignment.CenterVertically) {
                            PriorityLabel(task, textColor)
                            if (showLocation) FadingTimedText(
                                text = displayLocation,
                                modifier = Modifier.namedByCard(),
                                color = textColor.copy(alpha = 0.86f),
                                fontSize = 11.sp,
                                lineHeight = 12.sp,
                                maxLines = locationMaxLines,
                                textDecoration = textDecoration,
                            )
                        }
                    }
                }
            }
            PendingMutationBadge(
                task = task,
                modifier = Modifier.align(Alignment.TopEnd).offset(x = 2.dp, y = (-2).dp),
            )
        }
    }
}

/** The pulse of an important task. [color] is its glow. */
@Composable
fun Modifier.taskPriorityMotion(
    priority: Int?,
    color: Color,
    expandHorizontally: Boolean = true,
): Modifier = priorityMotion(rememberPriorityMotion(priority), color, expandHorizontally)

/** The running pulse of a card, for the card itself and for the gap around it. Read it only while drawing. */
private class PriorityMotion(val intensity: Float, private val pulseState: State<Float>, private val shakePhase: State<Float>?) {
    val pulse: Float get() = pulseState.value
    val scale: Float get() = 1f + intensity * 0.018f * pulse
    val translationX: Float get() = if (shakePhase != null) cos(shakePhase.value * PI * 6.0).toFloat() * 1.6f else 0f
    val translationY: Float get() = (pulse - 0.5f) * -2f * intensity
}

@Composable
private fun rememberPriorityMotion(priority: Int?): PriorityMotion? {
    if (!PriorityAnimationsEnabled) return null
    val intensity = taskPriorityIntensity(priority)
    if (intensity <= 0f) return null
    val duration = (1050 - (intensity * 420f)).roundToInt().coerceAtLeast(520)
    val pulseState: State<Float>
    val shakePhase: State<Float>?
    val clock = LocalPriorityClock.current
    if (clock != null) {
        if (!androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused) return null
        DisposableEffect(clock) {
            clock.subscribe()
            onDispose { clock.unsubscribe() }
        }
        pulseState = remember(clock, duration) {
            androidx.compose.runtime.derivedStateOf {
                val phase = (clock.millis.longValue % (duration * 2)) / duration.toFloat()
                MotionStandard.transform(if (phase > 1f) 2f - phase else phase)
            }
        }
        shakePhase = if (priority == 1) remember(clock) {
            androidx.compose.runtime.derivedStateOf { (clock.millis.longValue % 260) / 260f }
        } else null
    } else {
        val transition = rememberInfiniteTransition(label = "taskPriorityMotion")
        pulseState = transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = duration, easing = MotionStandard),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "taskPriorityPulseValue",
        )
        shakePhase = if (priority == 1) transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(260, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "taskPriorityShakePhase",
        ) else null
    }
    return remember(intensity, pulseState, shakePhase) { PriorityMotion(intensity, pulseState, shakePhase) }
}

private fun Modifier.priorityMotion(motion: PriorityMotion?, color: Color, expandHorizontally: Boolean = true): Modifier {
    if (motion == null) return this
    return this
        .graphicsLayer {
            // Pulse and shake only change the layer, never recompose the card.
            translationX = motion.translationX
            translationY = motion.translationY
            scaleX = if (expandHorizontally) motion.scale else 1f
            scaleY = motion.scale
        }
        .drawBehind {
            val pulse = motion.pulse
            val intensity = motion.intensity
            val spread = 8.dp.toPx() * intensity * (0.45f + pulse)
            val horizontalSpread = if (expandHorizontally) spread else 0f
            drawRoundRect(
                color = color.copy(alpha = 0.18f * intensity * (0.45f + 0.55f * pulse)),
                topLeft = Offset(-horizontalSpread / 2f, -spread / 2f),
                size = Size(size.width + horizontalSpread, size.height + spread),
                cornerRadius = CornerRadius(8.dp.toPx() + spread / 3f, 8.dp.toPx() + spread / 3f),
            )
        }
}

/**
 * Shows the timeline under a card that lies in front of others and in a thin gap along its edge, as
 * if they were cut out there. Drawn before all cards of the same depth, so that cards side by side
 * stay whole.
 *
 * It paints the page and the hours once more over the cards behind. Erasing or clipping those looks
 * the same but makes every frame clearly slower on older phones, and so does a clip around the hours.
 */
@Composable
private fun TimelineGap(
    placement: TimedPlacement,
    lane: AnimatedLane,
    hourHeightDp: Float,
    depth: Int,
    alpha: Float,
    motion: PriorityMotion? = null,
) {
    val pageColor = MaterialTheme.colorScheme.background
    val hourColor = WarmGrid
    Spacer(
        Modifier
            .offset { IntOffset(0, placement.topDp.dp.toPx().roundToInt()) }
            .zIndex(depth * 4f)
            .fillMaxWidth()
            .height(placement.heightDp.dp)
            // With a layer of its own the pulse of a task redraws the gap and not the whole day.
            .then(if (motion != null) Modifier.graphicsLayer() else Modifier)
            .drawWithCache {
                val path = Path()
                val padding = CardVerticalPadding.roundToPx()
                val top = placement.topDp.dp.toPx().roundToInt()
                onDrawBehind {
                    val (start, end) = lane.edges(size.width.roundToInt())
                    val rightToLeft = layoutDirection == LayoutDirection.Rtl
                    val scale = motion?.scale ?: 1f
                    val growX = (end - start) * (scale - 1f) / 2f
                    val growY = size.height * (scale - 1f) / 2f
                    val card = Rect(
                        left = (if (rightToLeft) size.width - end else start.toFloat()) - growX,
                        top = padding - growY,
                        right = (if (rightToLeft) size.width - start else end.toFloat()) + growX,
                        bottom = size.height - padding + growY,
                    ).translate(motion?.translationX ?: 0f, motion?.translationY ?: 0f)
                    val gap = CardCutoutGap.toPx()
                    val area = card.inflate(gap)
                    val corner = minOf(CardCorner.toPx(), card.minDimension / 2f) + gap
                    drawRoundRect(pageColor, area.topLeft, area.size, CornerRadius(corner), alpha = alpha)
                    forEachHour(hourHeightDp, area.top + top, area.bottom + top) { hour ->
                        val visible = hour.translate(0f, -top.toFloat()).partWithin(area, corner, HourCellCorner.toPx()) ?: return@forEachHour
                        path.rewind()
                        path.addRoundRect(visible)
                        drawPath(path, hourColor, alpha)
                    }
                }
            },
    )
}

/** The hour boxes of a day that lie between [from] and [to]. */
private inline fun DrawScope.forEachHour(hourHeightDp: Float, from: Float, to: Float, draw: (Rect) -> Unit) {
    val rowHeight = hourHeightDp.dp.toPx()
    val cellHeight = (rowHeight - HourCellGap.toPx()).coerceAtLeast(0f)
    val cellInset = HourCellGap.toPx() / 2f
    val first = (from / rowHeight).toInt().coerceAtLeast(0)
    val last = (to / rowHeight).toInt().coerceAtMost(DayEndHour - DayStartHour)
    for (index in first..last) draw(Rect(Offset(0f, index * rowHeight + cellInset), Size(size.width, cellHeight)))
}

/**
 * The part of this rectangle within [area], both with round corners. Where a round corner of [area]
 * is cut off, an elliptic one runs between the same two points.
 */
private fun Rect.partWithin(area: Rect, areaCorner: Float, corner: Float): RoundRect? {
    if (!overlaps(area)) return null
    val part = intersect(area)
    // [dx] and [dy]: how far the part's corner lies inside the corner of the area, and of this rectangle.
    fun corner(areaDx: Float, areaDy: Float, ownDx: Float, ownDy: Float): CornerRadius {
        val ofArea = cornerCutAt(areaCorner, areaDx, areaDy)
        val own = cornerCutAt(corner, ownDx, ownDy)
        return if (ofArea.x * ofArea.y >= own.x * own.y) ofArea else own
    }
    return RoundRect(
        part,
        topLeft = corner(part.left - area.left, part.top - area.top, part.left - left, part.top - top),
        topRight = corner(area.right - part.right, part.top - area.top, right - part.right, part.top - top),
        bottomRight = corner(area.right - part.right, area.bottom - part.bottom, right - part.right, bottom - part.bottom),
        bottomLeft = corner(part.left - area.left, area.bottom - part.bottom, part.left - left, bottom - part.bottom),
    )
}

/** What is left of a round corner when [dx] is cut off at its side and [dy] at its top. */
private fun cornerCutAt(radius: Float, dx: Float, dy: Float): CornerRadius {
    fun along(cut: Float) = if (cut >= radius) 0f else radius - sqrt(radius * radius - (radius - cut) * (radius - cut))
    val x = along(dy) - dx
    val y = along(dx) - dy
    return if (x <= 0f || y <= 0f) CornerRadius.Zero else CornerRadius(x, y)
}

private val HourCellCorner = 10.dp
private val CardCorner = 10.dp
private val CardVerticalPadding = 1.dp
private val CardCutoutGap = 1.5.dp

private class AnimatedLane(private val left: State<Float>, private val right: State<Float>) {
    /** Start and end in a day of [width] pixels. */
    fun edges(width: Int): Pair<Int, Int> {
        val start = (width * left.value).roundToInt()
        return start to start + ((width * right.value).roundToInt() - start).coerceAtLeast(1)
    }

    private var depth = 0

    /** The depth in [column]. A card that moves out from over another one keeps its own until it is there. */
    @Composable
    fun depth(column: TimelineLane): Int {
        val arrived by remember(column) { derivedStateOf { left.value == column.left && right.value == column.right } }
        depth = if (arrived) column.depth else maxOf(depth, column.depth)
        return depth
    }
}

/**
 * Keep each occurrence alive across visibility changes and reflow it into its new lane. Where that is because
 * the day has another number of [sideBySideColumns], it moves in step with a day that grows or shrinks between
 * the 1-day and the multi-day view.
 */
@Composable
private fun rememberAnimatedLane(column: TimelineLane, sideBySideColumns: Int): AnimatedLane {
    val spec = remember(column) { LaneSpec() }
    val seen = remember { intArrayOf(sideBySideColumns) }
    if (seen[0] != sideBySideColumns) {
        seen[0] = sideBySideColumns
        spec.withDay = true
    }
    val animation = if (spec.withDay) tween<Float>(MorphDurationMs, easing = MorphEasing) else tween(MotionMedium, easing = MotionStandard)
    val left = steadyFloatAsState(column.left, animation, label = "laneStart")
    val right = steadyFloatAsState(column.right, animation, label = "laneEnd")
    return remember(left, right) { AnimatedLane(left, right) }
}

private class LaneSpec { var withDay = false }

private fun Modifier.animatedLane(lane: AnimatedLane): Modifier = layout { measurable, constraints ->
    val width = constraints.maxWidth
    val (x, end) = lane.edges(width)
    val w = end - x
    val card = measurable.measure(constraints.copy(minWidth = w, maxWidth = w))
    layout(width, card.height) { card.placeRelative(x, 0) }
}
