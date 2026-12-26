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
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.kgs.calendar.ui.platform.appStatusBars
import com.kgs.calendar.ui.res.Res
import com.kgs.calendar.ui.res.stringResource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.exp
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
        options.filter { it.size.isUsableFor(centered.size) }.minWithOrNull(nearest)?.let { return it }
    }
    if (!preserveSize && options.none { it.size.isUsableFor(centered.size) }) {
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

/**
 * Where a floating window is drawn. It belongs at [resting]; it is drawn off from there by how far it
 * still has to glide, past the draft or back from it, so it never disappears in one spot to appear in
 * another. Pointer moves only write where it belongs. One loop, frame by frame, takes the rest of the way
 * down to nothing; it is never started anew while it runs, also when the window turns round in mid-glide.
 */
@Stable
internal class PopupMotion(private val scope: CoroutineScope) {
    var resting by mutableStateOf<Rect?>(null)
        private set
    private var behind by mutableStateOf(Rect.Zero)
    private var speed = Rect.Zero
    private var gliding = false

    /** Read while placing the window only, so that a drag neither recomposes nor measures it. */
    val bounds: Rect? get() = resting?.combine(behind) { place, off -> place + off }

    /** Changes only where a side has less room than the window needs. */
    val size: IntSize by derivedStateOf {
        bounds?.let { IntSize(it.width.roundToInt(), it.height.roundToInt()) } ?: IntSize.Zero
    }

    fun moveTo(next: Rect) {
        resting = next
    }

    fun glideTo(next: Rect) {
        val from = bounds
        resting = next
        if (from == null) return
        behind = from.combine(next) { drawn, place -> drawn - place }
        if (gliding || behind == Rect.Zero) return
        gliding = true
        scope.launch {
            try {
                var last = withFrameNanos { it }
                while (!settled()) withFrameNanos { now ->
                    advance((now - last) / 1e9f)
                    last = now
                }
            } finally {
                behind = Rect.Zero
                speed = Rect.Zero
                gliding = false
            }
        }
    }

    /** A spring without overshoot over [seconds], exact for any frame length. */
    private fun advance(seconds: Float) {
        val fade = exp(-GlideRate * seconds)
        val push = speed.combine(behind) { v, x -> v + GlideRate * x }
        speed = speed.combine(push) { v, p -> (v - GlideRate * p * seconds) * fade }
        behind = behind.combine(push) { x, p -> (x + p * seconds) * fade }
    }

    private fun settled() = listOf(behind.left, behind.top, behind.right, behind.bottom).all { abs(it) < 0.5f }

    private inline fun Rect.combine(other: Rect, with: (Float, Float) -> Float) =
        Rect(with(left, other.left), with(top, other.top), with(right, other.right), with(bottom, other.bottom))

    private companion object {
        /** From side to side in about a third of a second. */
        const val GlideRate = 20f
    }
}

/** A floating window being dragged. A draft it mustn't cover may move or go away meanwhile. */
private class PopupDragSession(private val motion: PopupMotion) {
    private var window = Size.Zero
    private var desired = Size.Zero
    private var margin = 0f
    private var push = 0f
    private var glideFrom = 0f
    private var active = false
    private var drag: PopupDrag? = null
    private var pointed: Offset? = null

    fun surroundings(window: Size, desired: Size, margin: Float, push: Float, glideFrom: Float) {
        this.window = window
        this.desired = desired
        this.margin = margin
        this.push = push
        this.glideFrom = glideFrom
    }

    fun start(draft: Rect?) {
        active = true
        pointed = null
        avoid(draft)
    }

    fun moveTo(position: Offset) {
        pointed = position
        val drag = drag
        val next = drag?.moveTo(position) ?: free(position)
        if (drag?.crossed == true) motion.glideTo(next) else motion.moveTo(next)
    }

    /** Whether a drag is going on, which then goes on around the changed [draft] or window. */
    fun draftChanged(draft: Rect?): Boolean {
        if (!active) return false
        avoid(draft)
        val position = pointed ?: return true
        val next = drag?.moveTo(position) ?: free(position)
        val before = motion.resting
        if (before != null && (next.topLeft - before.topLeft).getDistance() > glideFrom) motion.glideTo(next) else motion.moveTo(next)
        return true
    }

    /** Lets go of the window, which then settles clear of the draft. Returns where. */
    fun end(): Rect {
        active = false
        val here = motion.resting ?: Rect.Zero
        val rest = if (pointed == null) here else drag?.rest() ?: here
        if (rest != here) motion.glideTo(rest)
        return rest
    }

    private fun avoid(draft: Rect?) {
        val from = motion.resting ?: return
        drag = draft?.takeIf { !it.isEmpty }?.let { PopupDrag(window, desired, it, margin, push, from) }
    }

    private fun free(position: Offset): Rect {
        val size = Size(minOf(desired.width, window.width - 2 * margin), minOf(desired.height, window.height - 2 * margin))
        return Rect(popupDragPosition(window, size, margin, position), size)
    }
}

/** How far the pointer pushes a floating window into the draft before it goes over to the other side. */
private val PushToCross = 96.dp

/** A moved draft pushes the window along; from here on it glides instead. */
private val GlideFrom = 16.dp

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
    // Where the user put the window, if they moved it.
    val manual = remember { arrayOfNulls<Offset>(1) }
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val motion = remember { PopupMotion(scope) }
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
    // On tablets the window stays clear of the status bar, the navigation bar and the keyboard. Positions
    // in here start below the status bar, while cards and drafts are known by where they are in the root.
    val topInset = with(LocalDensity.current) { WindowInsets.appStatusBars.asPaddingValues().calculateTopPadding().toPx() }
    BoxWithConstraints(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.appStatusBars)
            .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime)).then(modifier),
    ) {
        if (dismissOutside) Box(Modifier.matchParentSize().clickable(
            interactionSource = remember { MutableInteractionSource() }, indication = null,
        ) { close(dismiss) })
        val density = LocalDensity.current
        val draft = if (editor) anchors?.drafts?.values?.maxByOrNull { it.width * it.height }?.translate(0f, -topInset) else null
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
        val push = with(density) { PushToCross.toPx() }
        val glideFrom = with(density) { GlideFrom.toPx() }
        val currentDraft by rememberUpdatedState(draft)
        val dragging = remember { PopupDragSession(motion) }
        val shown = remember { arrayOfNulls<Any>(2) }
        remember(window, desired, draft, margin) {
            // Keep a stable text width while measuring notes. A detail window may cover
            // the source card, while an editor should leave the draft visible.
            // It moves only as far as a moved draft needs, and stays put when the draft
            // is scrolled out of sight.
            val before = motion.resting
            dragging.surroundings(window, desired, margin, push, glideFrom)
            if (!dragging.draftChanged(draft)) {
                val preferred = manual[0] ?: before?.topLeft?.takeIf { editor }
                val next = popupPlacement(
                    window, desired, draft ?: clicked?.takeIf { preferred == null }?.translate(0f, -topInset), margin,
                    preferred = preferred, preserveSize = !editor,
                )
                val draftMoved = before != null && shown[0] == window && shown[1] == desired
                if (draftMoved && (next.topLeft - before.topLeft).getDistance() > glideFrom) motion.glideTo(next) else motion.moveTo(next)
            }
            shown[0] = window
            shown[1] = desired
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
                    fun release() {
                        manual[0] = dragging.end().topLeft
                    }
                    detectDragGestures(
                        onDragStart = { local ->
                            startPointer = pressed[0] ?: handle[0]?.takeIf { it.isAttached }?.localToRoot(local) ?: local
                            startWindow = motion.resting?.topLeft ?: Offset.Zero
                            dragging.start(currentDraft)
                        },
                        onDragEnd = ::release,
                        onDragCancel = ::release,
                    ) { change, _ ->
                        change.consume()
                        val pointer = handle[0]?.takeIf { it.isAttached }?.localToRoot(change.position) ?: return@detectDragGestures
                        dragging.moveTo(startWindow + (pointer - startPointer))
                    }
                }
        }
        Surface(
            modifier = Modifier
                .layout { measurable, _ ->
                    val size = motion.size
                    val placeable = measurable.measure(Constraints.fixed(size.width, size.height))
                    layout(placeable.width, placeable.height) {
                        motion.bounds?.let { placeable.place(it.left.roundToInt(), it.top.roundToInt()) }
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
