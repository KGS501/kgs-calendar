package com.kgs.calendar.ui

import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.kgs.calendar.domain.model.MAX_MULTI_DAY_COUNT
import kotlin.math.roundToInt

/** Wide enough for both handles of a wireframe side by side. */
private val MinLane = 112.dp

private class SeenEditor(var page: Int, var draftPage: Int, var days: EditorDays) {
    /**
     * Whether the draft's day was shown. It stays in sight when a turned screen has fewer columns, also
     * when the turn started the app's screen anew.
     */
    var shown = draftPage - page in 0 until MAX_MULTI_DAY_COUNT
    var heading = 0
    var flip: PopupSide? = null
    /** The page the timeline was sent to for the editor, until it gets there. */
    var sentTo: Int? = null
}

/**
 * Keeps room for the floating editor beside its wireframe: works out where both go ([PopupAnchors.spot])
 * and has the timeline move there ([onShift], by a number of days from [basePage]). The window reads the
 * same spot, so both set off together.
 *
 * [page] is where the timeline is or is going, [settled] whether it has got there, and [swiped]
 * whether the user is moving it. A timeline in the user's hands is left alone.
 */
@Composable
internal fun KeepEditorBeside(
    anchors: PopupAnchors,
    draftPage: Int?,
    basePage: Int,
    page: Int,
    days: EditorDays,
    canShift: Boolean,
    settled: () -> Boolean,
    swiped: () -> Boolean,
    morphing: Boolean,
    onShift: (Int) -> Unit,
) {
    DisposableEffect(anchors) {
        onDispose {
            anchors.spot = null
            anchors.swiped = false
        }
    }
    val currentOnShift by rememberUpdatedState(onShift)
    val area = anchors.editor
    if (area == null || draftPage == null || days.dayWidth <= 0f) {
        SideEffect {
            anchors.spot = null
            anchors.swiped = false
        }
        LaunchedEffect(Unit) { currentOnShift(0) }
        return
    }
    val seen = remember { SeenEditor(basePage, draftPage, days) }
    val flip = anchors.flip
    if (seen.draftPage != draftPage || seen.page != basePage) {
        seen.heading = if (seen.draftPage == draftPage && seen.sentTo != basePage) basePage - seen.page else 0
        seen.flip = null
        seen.shown = false
        seen.draftPage = draftPage
        seen.page = basePage
    }
    if (flip != null) seen.flip = flip
    val slot = draftPage - basePage
    if (slot in 0 until days.count) seen.shown = true
    val arrived = settled()
    if (swiped() || (arrived && seen.sentTo == page)) seen.sentTo = null
    val moving = !morphing && (swiped() || (!arrived && seen.sentTo != page))
    val minLane = with(LocalDensity.current) { MinLane.toPx() }
    val spot = if (moving) {
        anchors.spot
    } else {
        editorSpot(
            area, days, slot, minLane = minLane, canShift = canShift,
            side = seen.flip ?: anchors.side, flip = seen.flip != null, heading = seen.heading,
            follow = seen.shown,
        )
    }
    SideEffect {
        anchors.spot = spot
        anchors.swiped = moving
        if (flip != null) anchors.flip = null
    }
    val shift = spot?.stand?.shift ?: 0
    LaunchedEffect(basePage, shift, moving, morphing, days) {
        if (moving || morphing) return@LaunchedEffect
        // While a column beside the calendar opens or closes, only where that ends counts.
        if (days != seen.days) {
            repeat(3) { withFrameNanos { } }
            seen.days = days
        }
        if (shift != 0) seen.sentTo = basePage + shift
        currentOnShift(shift)
    }
}

/** The part of its day that a wireframe takes, which makes room for the editor's window in the day view. */
@Composable
internal fun draftLane(): Pair<State<Float>, State<Float>> {
    val lane = LocalItemContextMenu.current?.anchors?.spot?.stand?.lane ?: FullLane
    val spec = tween<Float>(320, easing = MotionEmphasized)
    return steadyFloatAsState(lane.start, spec, label = "draftLaneStart") to
        steadyFloatAsState(lane.endInclusive, spec, label = "draftLaneEnd")
}

internal fun Modifier.inLane(lane: Pair<State<Float>, State<Float>>): Modifier = layout { measurable, constraints ->
    val left = (lane.first.value * constraints.maxWidth).roundToInt()
    val width = (lane.second.value * constraints.maxWidth).roundToInt() - left
    val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
    layout(constraints.maxWidth, placeable.height) { placeable.place(left, 0) }
}
