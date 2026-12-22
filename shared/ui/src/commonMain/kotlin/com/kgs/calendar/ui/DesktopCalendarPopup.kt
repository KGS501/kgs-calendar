package com.kgs.calendar.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.composed
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kgs.calendar.ui.res.Res
import com.kgs.calendar.ui.res.stringResource
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

// Detail sheets report their actual laid-out height inside the scrollable viewport.
// Maps, notes and subtasks can change it after the first frame.
internal val LocalDetailContentHeight = compositionLocalOf<((Int) -> Unit)?> { null }

internal fun popupDragPosition(window: Size, popup: Size, margin: Float, requested: Offset): Offset {
    val dx = ((window.width - popup.width) / 2f).coerceIn(0f, margin)
    val dy = ((window.height - popup.height) / 2f).coerceIn(0f, margin)
    return Offset(
        requested.x.coerceIn(dx, maxOf(dx, window.width - popup.width - dx)),
        requested.y.coerceIn(dy, maxOf(dy, window.height - popup.height - dy)),
    )
}

internal class PopupAnchors {
    var card: Rect? = null
    // During a day transition both the overlay and pager may own a wireframe.
    val drafts = mutableStateMapOf<Any, Rect>()
}

/**
 * Tells the floating window where a draft is, so it keeps clear of it. [visibleY] is the vertical
 * range, in the draft's own coordinates, that is on the screen (null: all of it).
 */
@Composable
internal fun Modifier.reportDraftBounds(visibleY: (() -> ClosedFloatingPointRange<Float>)? = null): Modifier {
    val anchors = LocalItemContextMenu.current?.anchors ?: return this
    val token = remember { Any() }
    DisposableEffect(anchors) { onDispose { anchors.drafts.remove(token) } }
    val currentVisibleY by rememberUpdatedState(visibleY)
    return onGloballyPositioned {
        val bounds = it.boundsInRoot()
        val rect = currentVisibleY?.invoke()?.let { visible ->
            val top = it.localToRoot(Offset.Zero).y
            bounds.copy(
                top = maxOf(bounds.top, top + visible.start),
                bottom = minOf(bounds.bottom, top + visible.endInclusive),
            )
        } ?: bounds
        if (rect.isEmpty) anchors.drafts.remove(token) else anchors.drafts[token] = rect
    }
}

/**
 * Where a popup of [desired] size goes without covering [avoid]. All coordinates are in the root, so a
 * popup may cover either pane. With [preferred], where the user put it, it goes as close to there as it
 * can. It gets smaller only where no side has room for all of it, and covers [avoid] only when that
 * leaves no usable room at all.
 */
internal fun popupPlacement(
    window: Size, desired: Size, avoid: Rect?, gap: Float, preferred: Offset? = null,
    preserveSize: Boolean = false,
): Rect {
    val inset = minOf(gap, window.width / 4, window.height / 4)
    val area = Rect(inset, inset, window.width - inset, window.height - inset)
    val width = minOf(desired.width, area.width)
    val height = minOf(desired.height, area.height)
    fun place(space: Rect): Rect {
        val w = minOf(width, space.width)
        val h = minOf(height, space.height)
        val x = (preferred?.x ?: (space.center.x - w / 2)).coerceIn(space.left, maxOf(space.left, space.right - w))
        val y = (preferred?.y ?: (space.center.y - h / 2)).coerceIn(space.top, maxOf(space.top, space.bottom - h))
        return Rect(Offset(x, y), Size(w, h))
    }
    val centered = place(area)
    if (avoid == null || avoid.isEmpty || !centered.overlaps(avoid.inflate(gap))) return centered
    val options = listOf(
        area.copy(right = avoid.left - gap),
        area.copy(left = avoid.right + gap),
        area.copy(bottom = avoid.top - gap),
        area.copy(top = avoid.bottom + gap),
    ).filter { !it.isEmpty }.map(::place)
        .filter { !preserveSize || it.size == centered.size }
    if (preferred != null) {
        val nearest = compareBy<Rect> { (it.topLeft - preferred).getDistanceSquared() }
        options.filter { it.size == centered.size }.minWithOrNull(nearest)?.let { return it }
        options.filter { it.isUsableFor(width, height) }.minWithOrNull(nearest)?.let { return it }
    }
    if (!preserveSize && options.none { it.isUsableFor(width, height) }) {
        // The draft fills nearly the whole window (a whole day in the day view).
        val corners = listOf(
            centered.topLeft, area.topLeft, Offset(area.right - width, area.top),
            Offset(area.left, area.bottom - height), Offset(area.right - width, area.bottom - height),
        )
        return corners.map { Rect(it, centered.size) }.minBy { corner ->
            corner.intersect(avoid).let { if (it.isEmpty) 0f else it.width * it.height }
        }
    }
    // Prefer a usable editor to a narrow strip. On a single-day timeline the best
    // available rectangle is often above or below the draft.
    return options.maxByOrNull {
        minOf(it.width / width, it.height / height) * 2f + it.width * it.height / (width * height)
    } ?: centered
}

/** Large enough to edit in, when there is no room for the full [width] and [height]. */
private fun Rect.isUsableFor(width: Float, height: Float): Boolean =
    this.width >= width * 0.7f && this.height >= height * 0.35f

@Composable
internal fun DesktopCalendarPopup(
    modifier: Modifier,
    color: Color,
    dismiss: () -> Unit,
    back: (() -> Unit)?,
    dismissOutside: Boolean,
    editor: Boolean,
    preferredHeight: Dp?,
    content: @Composable ColumnScope.() -> Unit,
) {
    val anchors = LocalItemContextMenu.current?.anchors
    val clicked = remember { anchors?.card }
    var manual by remember { mutableStateOf<Offset?>(null) }
    val lastPosition = remember { arrayOfNulls<Offset>(1) }
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var closing by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { progress.animateTo(1f, tween(145, easing = MotionStandard)) }
    val close: (() -> Unit) -> Unit = { action ->
        if (!closing) {
            closing = true
            scope.launch {
                progress.animateTo(0f, tween(95))
                action()
                closing = false
                progress.snapTo(1f)
            }
        }
    }
    BackHandler { if (back != null) back() else close(dismiss) }
    BoxWithConstraints(Modifier.fillMaxSize().then(modifier)) {
        if (dismissOutside) Box(Modifier.matchParentSize().clickable(
            interactionSource = remember { MutableInteractionSource() }, indication = null,
        ) { close(dismiss) })
        val density = LocalDensity.current
        val draft = if (editor) anchors?.drafts?.values?.maxByOrNull { it.width * it.height } else null
        val window = Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
        val margin = with(density) { 14.dp.toPx() }
        var measuredHeight by remember { mutableIntStateOf(0) }
        val desired = with(density) {
            val height = when {
                editor -> 820.dp.toPx()
                measuredHeight > 0 -> measuredHeight + SheetHandleHeight.toPx()
                else -> (preferredHeight ?: 640.dp).toPx()
            }
            Size(480.dp.toPx(), maxOf(320.dp.toPx(), height))
        }
        val rect = remember(window, desired, draft, margin) {
            // Keep a stable text width while measuring notes. A detail window may cover
            // the source card, while an editor should leave the draft visible.
            // It moves only as far as a moved draft needs, and stays put when the draft
            // is scrolled out of sight.
            val last = lastPosition[0].takeIf { editor }
            popupPlacement(
                window, desired, draft ?: clicked.takeIf { last == null }, margin,
                preferred = last, preserveSize = !editor,
            )
        }
        val currentRect by rememberUpdatedState(rect)
        val currentWindow by rememberUpdatedState(window)
        val currentDesired by rememberUpdatedState(desired)
        val currentDraft by rememberUpdatedState(draft)
        // Read pointer updates only during layout. Restarting a spring for every
        // move leaves the window behind the cursor until the mouse stops.
        // The window goes where the user puts it, except over the draft being edited.
        fun bounds(): Rect {
            val requested = manual ?: return currentRect
            val avoid = currentDraft ?: return Rect(
                popupDragPosition(currentWindow, currentRect.size, margin, requested), currentRect.size,
            )
            return popupPlacement(currentWindow, currentDesired, avoid, margin, preferred = requested)
        }
        val dragHandle = Modifier.composed {
            val handle = remember { arrayOfNulls<LayoutCoordinates>(1) }
            // Where the button went down: a drag only starts past the touch slop, and measuring
            // from there would leave the window that far behind the pointer for the whole drag.
            val pressed = remember { arrayOfNulls<Offset>(1) }
            Modifier
                .onGloballyPositioned { handle[0] = it }
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val down = event.changes.firstOrNull { it.pressed && !it.previousPressed } ?: continue
                            pressed[0] = handle[0]?.takeIf { it.isAttached }?.localToRoot(down.position)
                        }
                    }
                }
                .pointerInput(Unit) {
                    var startPointer = Offset.Zero
                    var startWindow = Offset.Zero
                    detectDragGestures(
                        onDragStart = { local ->
                            startPointer = pressed[0] ?: handle[0]?.takeIf { it.isAttached }?.localToRoot(local) ?: local
                            startWindow = bounds().topLeft
                        },
                        onDragEnd = { manual = bounds().topLeft },
                        onDragCancel = { manual = bounds().topLeft },
                    ) { change, _ ->
                        change.consume()
                        val pointer = handle[0]?.takeIf { it.isAttached }?.localToRoot(change.position) ?: return@detectDragGestures
                        manual = popupDragPosition(currentWindow, currentRect.size, margin, startWindow + (pointer - startPointer))
                    }
                }
        }
        Surface(
            modifier = Modifier
                .layout { measurable, _ ->
                    val bounds = bounds()
                    lastPosition[0] = bounds.topLeft
                    val placeable = measurable.measure(
                        Constraints.fixed(bounds.width.roundToInt(), bounds.height.roundToInt()),
                    )
                    layout(placeable.width, placeable.height) {
                        placeable.place(bounds.left.roundToInt(), bounds.top.roundToInt())
                    }
                }
                .testTag(KgsModalBottomSheetSurfaceTag)
                .graphicsLayer {
                    alpha = progress.value
                    scaleX = 0.97f + 0.03f * progress.value
                    scaleY = scaleX
                },
            color = color, shape = RoundedCornerShape(22.dp), shadowElevation = 14.dp,
        ) {
            CompositionLocalProvider(
                LocalSheetHeaderDragModifier provides dragHandle,
                LocalDetailContentHeight provides { height -> measuredHeight = height },
                LocalSheetCloseAnimator provides close,
                LocalOnPopupSurface provides true,
            ) {
                Column(Modifier.fillMaxSize()) {
                    KgsSheetHandle(dragHandle.desktopTooltip(
                        stringResource(Res.string.desktop_move_window), preferAbove = true,
                    ))
                    content()
                }
            }
        }
    }
}
