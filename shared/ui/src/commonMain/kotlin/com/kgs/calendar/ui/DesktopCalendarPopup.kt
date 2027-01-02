package com.kgs.calendar.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kgs.calendar.ui.platform.PlatformFeatures
import com.kgs.calendar.ui.platform.appStatusBars
import com.kgs.calendar.ui.res.Res
import com.kgs.calendar.ui.res.stringResource
import kotlinx.coroutines.launch
import kotlin.math.abs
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
    /** The card that was pressed last, and what it shows. */
    var card: Rect? = null
    var cardKey: String? = null

    /** Every card there is, also those on the pages beside the shown one. */
    val places = mutableSetOf<CardPlace>()

    class CardPlace(val key: () -> String, val coordinates: () -> LayoutCoordinates?)

    /** Where the card with this [key] is now; null when it isn't on the screen. */
    fun whereIs(key: String): Rect? = places.filter { it.key() == key }
        .mapNotNull { place -> place.coordinates()?.takeIf { it.isAttached }?.boundsInRoot()?.takeIf { !it.isEmpty } }
        .maxByOrNull { it.width * it.height }

    // During a day transition both the overlay and pager may own a wireframe.
    val drafts = mutableStateMapOf<Any, Rect>()

    /** Set while an editor's floating window is open. */
    var editor by mutableStateOf<EditorArea?>(null)

    /** Where the timeline puts the draft beside that window; null when it shows none. */
    var spot by mutableStateOf<EditorSpot?>(null)

    /** Whether the timeline is moving under the user's finger, or the draft is on its way to another day. */
    var swiped by mutableStateOf(false)
    var carried by mutableStateOf(false)

    /** The side of the draft the window is on. */
    var side by mutableStateOf<PopupSide?>(null)

    /** Asks the timeline to make room on this side. */
    var flip by mutableStateOf<PopupSide?>(null)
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
 * leaves no usable room at all; a strip of it stays free even then. On [side] there is room, if a little
 * less: the popup goes there unless it is somewhere clear of [avoid] already.
 */
internal fun popupPlacement(
    window: Size, desired: Size, avoid: Rect?, gap: Float, preferred: Offset? = null,
    preserveSize: Boolean = false, side: PopupSide? = null,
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
    // A place's size comes from its edges, so it can be a rounding error off.
    fun isWhole(place: Rect) = place.width > width - 0.5f && place.height > height - 0.5f
    val centered = place(area)
    if (avoid == null || avoid.isEmpty || !centered.overlaps(avoid.inflate(gap))) return centered
    val beside = when (side) {
        PopupSide.Left -> area.copy(right = avoid.left - gap)
        PopupSide.Right -> area.copy(left = avoid.right + gap)
        else -> Rect.Zero
    }
    if (!beside.isEmpty) return place(beside)
    val options = listOf(
        area.copy(right = avoid.left - gap),
        area.copy(left = avoid.right + gap),
        area.copy(bottom = avoid.top - gap),
        area.copy(top = avoid.bottom + gap),
    ).filter { !it.isEmpty }.map(::place)
        .filter { !preserveSize || isWhole(it) }
    if (preferred != null) {
        val nearest = compareBy<Rect> { (it.topLeft - preferred).getDistanceSquared() }
        options.filter { isWhole(it) }.minWithOrNull(nearest)?.let { return it }
        options.filter { it.size.isUsableFor(centered.size) }.minWithOrNull(nearest)?.let { return it }
    }
    if (!preserveSize && options.none { it.size.isUsableFor(centered.size) }) {
        // The draft fills nearly the whole window (a whole day in the day view).
        val corners = listOf(
            centered.topLeft, area.topLeft, Offset(area.right - width, area.top),
            Offset(area.left, area.bottom - height), Offset(area.right - width, area.bottom - height),
        )
        val corner = corners.map { Rect(it, centered.size) }.minBy { corner ->
            corner.intersect(avoid).let { if (it.isEmpty) 0f else it.width * it.height }
        }
        val strip = minOf(StripGaps * gap, avoid.width)
        val free = maxOf(corner.left - avoid.left, avoid.right - corner.right, corner.top - avoid.top, avoid.bottom - corner.bottom)
        return if (free >= strip) corner else place(area.copy(left = minOf(avoid.left + strip, area.center.x)))
    }
    // Prefer a usable editor to a narrow strip. On a single-day timeline the best
    // available rectangle is often above or below the draft.
    return options.maxByOrNull {
        minOf(it.width / width, it.height / height) * 2f + it.width * it.height / (width * height)
    } ?: centered
}

/** How much of a draft stays free where the window has to cover it: this many times the gap beside it. */
private const val StripGaps = 5

/**
 * Where a window goes while the draft [avoid] is on its way across the screen: out of its way if there
 * is room beside it, and nowhere if not, instead of from one crammed place to the next.
 */
internal fun popupBesideMoving(window: Size, desired: Size, avoid: Rect, gap: Float, here: Rect): Rect {
    if (!here.overlaps(avoid.inflate(gap - 1f))) return here
    val enough = minOf(desired.width, window.width - 2 * gap) * ComfortableShare
    val side = listOf(PopupSide.Left to avoid.left - 2 * gap, PopupSide.Right to window.width - avoid.right - 2 * gap)
        .filter { (_, room) -> room >= enough }
        .minByOrNull { (side, _) -> if (side == PopupSide.Left) here.right - avoid.left else avoid.right - here.left }
        ?.first ?: return here
    return popupPlacement(window, desired, avoid, gap, preferred = here.topLeft, side = side)
}

/** The place of an editor's window without the keyboard, which only makes the space it has lower. */
private class PopupHome {
    var place: Offset? = null
        private set
    private var window = Size.Zero

    fun note(place: Offset, window: Size) {
        if (window.width == this.window.width && window.height < this.window.height) return
        this.place = place
        this.window = window
    }
}

/** A floating window being dragged. A draft it mustn't cover may move or go away meanwhile. */
private class PopupDragSession(private val motion: PopupMotion, private val onWantsSide: (PopupSide) -> Unit) {
    private var window = Size.Zero
    private var desired = Size.Zero
    private var margin = 0f
    private var push = 0f
    private var glideFrom = 0f
    private var active = false
    private var drag: PopupDrag? = null
    private var pointed: Offset? = null
    private var draft: Rect? = null

    /** The window's side of the draft, and where the draft would go for the window to have the other. */
    private var kept: PopupSide? = null
    private var mirrored: Rect? = null

    fun surroundings(
        window: Size, desired: Size, margin: Float, push: Float, glideFrom: Float, kept: PopupSide?, mirrored: Rect?,
    ) {
        this.kept = kept
        this.mirrored = mirrored
        this.window = window
        this.desired = desired
        this.margin = margin
        this.push = push
        this.glideFrom = glideFrom
    }

    fun start(draft: Rect?) {
        active = true
        pointed = null
        motion.grab()
        avoid(draft)
    }

    fun moveTo(position: Offset) {
        pointed = position
        val drag = drag
        val next = drag?.moveTo(position) ?: free(position)
        // The timeline has to know of it even where there is room: it may have moved for the side the window leaves.
        val mirrors = drag?.crossed == true && mirrored != null && drag.side == kept?.opposite
        if (drag?.wantsOtherSide == true || mirrors) return otherSide(position)
        if (drag?.crossed == true) motion.glideTo(next) else motion.follow(next)
    }

    /** The draft makes room, and the window goes there at the same time. */
    private fun otherSide(position: Offset) {
        val from = draft ?: return
        val to = mirrored ?: return
        val side = kept?.opposite ?: return
        draft = to
        mirrored = from
        kept = side
        val size = motion.resting?.size ?: return
        val drag = PopupDrag(window, desired, to, margin, push, Rect(position, size), side, canMirror = true)
        this.drag = drag
        motion.glideTo(drag.moveTo(position))
        onWantsSide(side)
    }

    /** Whether a drag is going on, which then goes on around the changed [draft] or window. */
    fun draftChanged(draft: Rect?): Boolean {
        if (!active) return false
        // It has arrived where it was asked to go.
        if (draft != null && this.draft?.isAbout(draft) == true) return true
        avoid(draft)
        val position = pointed ?: return true
        val next = drag?.moveTo(position) ?: free(position)
        val before = motion.resting
        if (before != null && (next.topLeft - before.topLeft).getDistance() > glideFrom) motion.glideTo(next) else motion.place(next)
        return true
    }

    /** Lets go of the window, which then settles clear of the draft. Returns where. */
    fun end(): Rect {
        active = false
        motion.release()
        val here = motion.resting ?: Rect.Zero
        val rest = if (pointed == null) here else drag?.rest() ?: here
        // Around a corner of the draft it got to the other side without having crossed it.
        val side = drag?.side
        if (pointed != null && side != null && side == kept?.opposite) onWantsSide(side)
        if (rest != here) motion.glideTo(rest)
        return rest
    }

    private fun avoid(draft: Rect?) {
        val from = motion.resting ?: return
        this.draft = draft
        drag = draft?.takeIf { !it.isEmpty }?.let {
            PopupDrag(window, desired, it, margin, push, from, kept, canMirror = mirrored != null)
        }
    }

    private fun free(position: Offset): Rect {
        val size = Size(minOf(desired.width, window.width - 2 * margin), minOf(desired.height, window.height - 2 * margin))
        return Rect(popupDragPosition(window, size, margin, position), size)
    }
}

/**
 * Fades and grows a floating surface in, and out again, together with its shadow. The shadow has to be
 * this layer's own: a fading layer is drawn into a buffer of just its size, so the shadow of anything
 * inside it, such as a Surface's, is cut off until the layer is opaque and then appears all at once.
 */
internal fun Modifier.appearing(
    progress: () -> Float,
    fromScale: Float,
    elevation: Dp,
    shape: Shape,
    origin: TransformOrigin = TransformOrigin.Center,
    opacity: () -> Float = { 1f },
): Modifier = graphicsLayer {
    val shown = progress()
    alpha = shown * opacity()
    scaleX = fromScale + (1f - fromScale) * shown
    scaleY = scaleX
    transformOrigin = origin
    shadowElevation = elevation.toPx()
    this.shape = shape
    clip = true
}

private val PopupShape = RoundedCornerShape(22.dp)

/** How far the pointer pushes a floating window into the draft before it goes over to the other side. */
private val PushToCross = 96.dp

/** How far a dragged window can fall behind the pointer, however fast that moves. */
private val MaxTrail = 48.dp

/** How long the window waits for the timeline to make room; no longer where no timeline is shown. */
private const val FramesToWait = 3

/** How far a card moves without having gone anywhere: a task wiggles for its priority. */
private val CardWobble = 5.dp

/** How long a window follows its card after the screen was turned. */
private const val TurnNanos = 1_000_000_000L

private fun Rect.isAbout(other: Rect, tolerance: Float = 2f) = abs(left - other.left) < tolerance && abs(right - other.right) < tolerance &&
    abs(top - other.top) < tolerance && abs(bottom - other.bottom) < tolerance

/** How much of a window is seen while a draft passes under it. */
private const val PassedOpacity = 0.35f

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
    // Read when the window opens.
    weighted: Boolean = !PlatformFeatures.reducedMotion,
    content: @Composable ColumnScope.() -> Unit,
) {
    val anchors = LocalItemContextMenu.current?.anchors
    val clickedKey = remember { anchors?.cardKey }
    var clicked by remember { mutableStateOf(anchors?.card) }
    // Where the user put the window, if they moved it.
    val manual = remember { arrayOfNulls<Offset>(1) }
    // Where an editor was before the keyboard pushed it up, to go back there afterwards.
    val home = remember { PopupHome() }
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val motion = remember {
        PopupMotion(maxTrail = with(density) { MaxTrail.toPx() }, weighted = weighted)
    }
    LaunchedEffect(motion) { motion.run() }
    var closing by remember { mutableStateOf(false) }
    var opening by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        // The timeline first says where the draft goes, and the window opens beside that at once.
        if (editor && anchors != null) {
            var frames = 0
            while (anchors.spot == null && frames++ < FramesToWait) withFrameNanos { }
            withFrameNanos { }
        }
        opening = false
        progress.animateTo(1f, tween(145, easing = MotionStandard))
    }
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
    val topInset = with(density) { WindowInsets.appStatusBars.asPaddingValues().calculateTopPadding().toPx() }
    val leftInset = WindowInsets.navigationBars.union(WindowInsets.ime).getLeft(density, LocalLayoutDirection.current).toFloat()
    BoxWithConstraints(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.appStatusBars)
            .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime)).then(modifier),
    ) {
        if (dismissOutside) Box(Modifier.matchParentSize().clickable(
            interactionSource = remember { MutableInteractionSource() }, indication = null,
        ) { close(dismiss) })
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
        // On a turned screen the card is somewhere else, once the calendar has settled there.
        val widthBefore = remember { floatArrayOf(window.width) }
        val wobble = with(density) { CardWobble.toPx() }
        // An editor with a draft on the timeline keeps to that instead.
        val drafted = remember { booleanArrayOf(false) }
        if (anchors != null && clickedKey != null) LaunchedEffect(window.width) {
            if (widthBefore[0] == window.width) return@LaunchedEffect
            widthBefore[0] = window.width
            val turned = withFrameNanos { it }
            // A card that is gone, or is just being laid out again, leaves the window where it is.
            while (withFrameNanos { it } - turned < TurnNanos) {
                if (drafted[0]) break
                val here = anchors.whereIs(clickedKey) ?: continue
                // A card that only wobbles doesn't take the window along.
                if (clicked?.isAbout(here, wobble) != true) clicked = here
            }
        }
        val push = with(density) { PushToCross.toPx() }
        val glideFrom = with(density) { GlideFrom.toPx() }
        if (editor && anchors != null) {
            val area = EditorArea(leftInset + margin, leftInset + window.width - margin, desired.width, margin)
            SideEffect { anchors.editor = area }
            DisposableEffect(anchors) {
                anchors.side = null
                anchors.flip = null
                onDispose { anchors.editor = null }
            }
        }
        val spot = anchors?.spot?.takeIf { editor }
        // While the days or the draft move under the user's finger, the draft is wherever it is just now,
        // and else where the timeline puts it, even if it is still gliding there.
        val moving = editor && anchors != null && (anchors.swiped || anchors.carried)
        val currentSpot by rememberUpdatedState(spot)
        val currentMoving by rememberUpdatedState(moving)
        val draft by remember(editor, anchors, topInset, leftInset, window) {
            derivedStateOf {
                val place = currentSpot?.stand.takeIf { !currentMoving }
                val shown = if (editor) anchors?.drafts?.values?.maxByOrNull { it.width * it.height } else null
                when {
                    place == null -> shown?.translate(-leftInset, -topInset)
                    shown != null -> Rect(place.left - leftInset, shown.top - topInset, place.right - leftInset, shown.bottom - topInset)
                    // Scrolled out of sight. The window opens beside its day all the same.
                    opening -> Rect(place.left - leftInset, 0f, place.right - leftInset, window.height)
                    else -> null
                }
            }
        }
        val mirrored = draft?.let { here ->
            spot?.mirrored?.takeIf { !moving }?.let { here.copy(left = it.left - leftInset, right = it.right - leftInset) }
        }
        val currentDraft by rememberUpdatedState(draft)
        val dragging = remember {
            PopupDragSession(motion) { side ->
                anchors?.side = side
                anchors?.flip = side
            }
        }
        val shown = remember { arrayOfNulls<Any>(3) }
        val passed = remember(window, desired, draft, margin, moving, spot, clicked) {
            val draft = draft
            // Keep a stable text width while measuring notes. A detail window may cover
            // the source card, while an editor should leave the draft visible.
            // It moves only as far as a moved draft needs, and stays put when the draft
            // is scrolled out of sight.
            val before = motion.resting.takeIf { !opening || !editor }
            val side = spot?.stand?.side
            if (spot != null || draft != null) drafted[0] = true
            dragging.surroundings(window, desired, margin, push, glideFrom, side.takeIf { !moving }, mirrored)
            if (!dragging.draftChanged(draft)) {
                val resized = before == null || shown[0] != window || shown[1] != desired
                if (before != null && !resized) home.note(before.topLeft, window)
                val cardMoved = before != null && shown[2] != clicked
                val preferred = manual[0] ?: home.place?.takeIf { editor && before != null && !cardMoved }
                val next = when {
                    before != null && moving && draft != null -> popupBesideMoving(window, desired, draft, margin, before)
                    before != null && editor && draft == null && !resized && !cardMoved -> before
                    else -> popupPlacement(
                        window, desired, draft ?: clicked?.takeIf { preferred == null }?.translate(-leftInset, -topInset), margin,
                        preferred = preferred, preserveSize = !editor || draft == null, side = side.takeIf { draft != null },
                    )
                }
                if (before == null || cardMoved) home.note(next.topLeft, window)
                val draftMoved = before != null && !resized
                if (draftMoved && (next.topLeft - before.topLeft).getDistance() > glideFrom) motion.glideTo(next) else motion.place(next)
            }
            shown[0] = window
            shown[1] = desired
            shown[2] = clicked
            moving && draft != null && motion.resting?.overlaps(draft) == true
        }
        // A draft that passes under the window stays in sight.
        val opacity by animateFloatAsState(if (passed) PassedOpacity else 1f, tween(MotionShort), label = "passedWindow")
        fun noteSide() {
            val draft = currentDraft?.takeIf { !currentMoving } ?: return
            val here = motion.resting ?: return
            when {
                here.right <= draft.left -> anchors?.side = PopupSide.Left
                here.left >= draft.right -> anchors?.side = PopupSide.Right
            }
        }
        if (editor && !opening) SideEffect { noteSide() }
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
                        if (editor) noteSide()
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
                .appearing({ progress.value }, fromScale = 0.97f, elevation = 14.dp, shape = PopupShape, opacity = { opacity }),
            color = color, shape = PopupShape,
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
