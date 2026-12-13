package com.kgs.calendar.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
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
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

internal class PopupAnchors {
    var card: Rect? = null
    // During a day transition both the overlay and pager may own a wireframe.
    val drafts = mutableStateMapOf<Any, Rect>()
}

@Composable
internal fun Modifier.reportDraftBounds(): Modifier {
    val anchors = LocalItemContextMenu.current?.anchors ?: return this
    val token = remember { Any() }
    DisposableEffect(anchors) { onDispose { anchors.drafts.remove(token) } }
    return onGloballyPositioned {
        val rect = it.boundsInRoot()
        if (rect.isEmpty) anchors.drafts.remove(token) else anchors.drafts[token] = rect
    }
}

/** All coordinates are in the root, so a popup may cover either pane. */
internal fun popupPlacement(
    window: Size, desired: Size, avoid: Rect?, gap: Float, preferred: Offset? = null,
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
    // Prefer a usable editor to a narrow strip. On a single-day timeline the best
    // available rectangle is often above or below the draft.
    return options.maxByOrNull {
        minOf(it.width / width, it.height / height) * 2f + it.width * it.height / (width * height)
    } ?: centered
}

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
        val rect = with(density) {
            popupPlacement(
                Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat()),
                Size(480.dp.toPx(), if (editor) 820.dp.toPx() else (preferredHeight ?: 640.dp).coerceIn(320.dp, 780.dp).toPx()),
                draft ?: clicked.takeIf { manual == null }, 14.dp.toPx(), manual,
            )
        }
        val position by rememberUpdatedState(rect.topLeft)
        // The window follows the pointer through a spring: a touch behind it, settling with a small
        // rebound, like an object floating in space. The pointer is tracked in root coordinates,
        // so the handle moving under it does not eat part of the drag.
        val shown = remember { Animatable(rect.topLeft, Offset.VectorConverter) }
        LaunchedEffect(rect.topLeft) {
            if (shown.value != rect.topLeft) {
                shown.animateTo(rect.topLeft, spring(dampingRatio = 0.62f, stiffness = 1100f, visibilityThreshold = Offset(0.5f, 0.5f)))
            }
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
                            startWindow = position
                        },
                        onDragEnd = { manual = position },
                        onDragCancel = { manual = position },
                    ) { change, _ ->
                        change.consume()
                        val pointer = handle[0]?.takeIf { it.isAttached }?.localToRoot(change.position) ?: return@detectDragGestures
                        manual = startWindow + (pointer - startPointer)
                    }
                }
        }
        Surface(
            modifier = Modifier.offset { IntOffset(shown.value.x.roundToInt(), shown.value.y.roundToInt()) }
                .size(with(density) { rect.width.toDp() }, with(density) { rect.height.toDp() })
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
                LocalSheetCloseAnimator provides close,
                LocalOnPopupSurface provides true,
            ) {
                Column(Modifier.fillMaxSize()) {
                    KgsSheetHandle(dragHandle)
                    content()
                }
            }
        }
    }
}
