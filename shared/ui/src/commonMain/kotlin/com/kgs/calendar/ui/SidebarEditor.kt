package com.kgs.calendar.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kgs.calendar.data.local.entity.CollectionEntity
import com.kgs.calendar.domain.source.CalendarSourceGroup
import com.kgs.calendar.ui.components.GripHandleIcon
import com.kgs.calendar.ui.res.Res
import com.kgs.calendar.ui.res.stringResource
import com.kgs.calendar.ui.sources.displayName

internal typealias SidebarSection = Pair<CalendarSourceGroup, List<CollectionEntity>>

/** Only rank existing siblings. Source membership always comes from the group model. */
internal fun orderedSidebar(groups: List<CalendarSourceGroup>, order: List<String>): List<SidebarSection> {
    val ranks = order.withIndex().associate { it.value to it.index }
    return groups.sortedBy { ranks["group:" + it.key] ?: Int.MAX_VALUE }.mapNotNull { group ->
        val calendars = group.collections.filter { it.isEnabled }.sortedWith(
            compareBy<CollectionEntity> { ranks["calendar:" + it.href] ?: Int.MAX_VALUE }
                .thenBy { if (it.supportsEvents) (if (it.supportsTasks) 0 else 1) else 2 }
                .thenBy { it.displayName.lowercase() },
        )
        if (calendars.isEmpty()) null else group to calendars
    }
}

internal fun sidebarTarget(heights: List<Float>, from: Int, delta: Float): Int {
    var target = from
    var distance = kotlin.math.abs(delta)
    val direction = if (delta > 0) 1 else -1
    while (target + direction in heights.indices) {
        val next = heights[target + direction]
        if (distance < next / 2) break
        distance -= next
        target += direction
    }
    return target
}

@Composable
internal fun SidebarEditor(initial: List<SidebarSection>) {
    val controls = LocalViewControls.current ?: return
    var sections by remember(initial) { mutableStateOf(initial) }
    fun save(updated: List<SidebarSection>) {
        sections = updated
        controls.settings.setSidebarOrder(updated.flatMap { (group, calendars) ->
            listOf("group:" + group.key) + calendars.map { "calendar:" + it.href }
        })
    }
    SidebarSiblings(sections, { it.first.key }, { it.second.size + 1 }, ::save) { section, handle ->
        SidebarLabel(section.first.displayName(), null, handle)
        SidebarSiblings(section.second, { it.href }, { 1 }, { calendars ->
            save(sections.map { if (it.first.key == section.first.key) it.first to calendars else it })
        }) { calendar, childHandle ->
            SidebarLabel(calendar.displayName, Color(calendar.color), childHandle)
        }
    }
}

private val rowHeight = 48.dp

@Composable
private fun SidebarLabel(label: String, color: Color?, handle: Modifier) {
    Row(
        Modifier.fillMaxWidth().height(rowHeight).background(MaterialTheme.colorScheme.surface)
            .padding(start = if (color == null) 18.dp else 34.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (color != null) {
            Box(Modifier.size(13.dp).background(color, CircleShape))
            Spacer(Modifier.width(10.dp))
        }
        Text(label, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = if (color == null) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium)
        Box(handle.size(rowHeight), contentAlignment = Alignment.Center) {
            Icon(GripHandleIcon, stringResource(Res.string.move), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun <T> SidebarSiblings(
    rows: List<T>,
    id: (T) -> String,
    units: (T) -> Int,
    commit: (List<T>) -> Unit,
    content: @Composable (T, Modifier) -> Unit,
) {
    val step = with(LocalDensity.current) { rowHeight.roundToPx().toFloat() }
    val heights = rows.map { step * units(it) }
    val ids = rows.map(id)
    var from by remember(ids) { mutableStateOf<Int?>(null) }
    var delta by remember { mutableFloatStateOf(0f) }
    var handleTop by remember { mutableFloatStateOf(0f) }
    val save by rememberUpdatedState(commit)
    val target by remember(ids, heights) {
        derivedStateOf { from?.let { sidebarTarget(heights, it, delta) } }
    }
    ReorderAutoScroll(from != null, { Rect(0f, handleTop, 1f, handleTop + step) }) { delta += it }
    Column {
        rows.forEachIndexed { index, row ->
            key(ids[index]) {
                val dragging = index == from
                val origin = from ?: index
                val destination = target ?: origin
                val shift by animateFloatAsState(
                    when {
                        index > origin && index <= destination -> -heights[origin]
                        index < origin && index >= destination -> heights[origin]
                        else -> 0f
                    },
                    if (from == null) snap() else tween(170, easing = MotionStandard),
                    label = "sidebarShift",
                )
                Column(Modifier.reorderLift(dragging) {
                    if (dragging) delta.coerceIn(-heights.take(index).sum(), heights.drop(index + 1).sum()) else shift
                }) {
                    val currentRows by rememberUpdatedState(rows)
                    val handle = Modifier.onGloballyPositioned {
                        if (dragging) handleTop = it.positionInWindow().y
                    }.pointerInput(ids, index, step) {
                        detectDragGestures(
                            onDragStart = { delta = 0f; from = index },
                            onDragCancel = { from = null },
                            onDragEnd = {
                                val to = target ?: index
                                from = null
                                if (index != to) save(currentRows.toMutableList().apply { add(to, removeAt(index)) })
                            },
                        ) { change, amount ->
                            change.consume()
                            delta += amount.y
                        }
                    }
                    content(row, handle)
                }
            }
        }
    }
}
