package com.kgs.calendar.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.unit.dp
import com.kgs.calendar.ui.res.Res
import com.kgs.calendar.ui.res.stringResource

internal val DetailSheet.selectionKey: String
    get() = when (this) {
        is DetailSheet.Event -> event.resourceHref
        is DetailSheet.Task -> task.resourceHref
    }

// Limit the change to 2% and at most one dp per edge, even on very wide cards.
internal fun selectionContentScale(size: Size, progress: Float, pixelPerDp: Float): Float =
    1f - progress * minOf(0.02f, 2f * pixelPerDp / size.maxDimension.coerceAtLeast(1f))

internal class CalendarSelection {
    val items = mutableStateMapOf<String, DetailSheet>()
    var saving by mutableStateOf(false)

    fun toggle(item: DetailSheet) {
        if (saving || item.trashedItem != null) return
        val key = item.selectionKey
        if (items.remove(key) == null) items[key] = item
    }
}

internal fun Modifier.selectionInput(
    selection: CalendarSelection,
    anchors: PopupAnchors,
    holder: () -> androidx.compose.ui.layout.LayoutCoordinates?,
    item: () -> DetailSheet,
) =
    pointerInput(selection) {
        awaitPointerEventScope {
            var down: Offset? = null
            var moved = false
            while (true) {
                // Capture before the timeline drag, checkbox and ordinary click handlers.
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull() ?: continue
                if (change.changedToDownIgnoreConsumed()) anchors.card = holder()?.takeIf { it.isAttached }?.boundsInRoot()
                if (change.changedToDownIgnoreConsumed() && !change.isConsumed &&
                    event.buttons.isPrimaryPressed && event.keyboardModifiers.isCtrlPressed
                ) {
                    down = change.position
                    moved = false
                }
                val start = down ?: continue
                if ((change.position - start).getDistance() > viewConfiguration.touchSlop) moved = true
                change.consume()
                if (!change.pressed) {
                    down = null
                    if (!moved && change.position.x in 0f..size.width.toFloat() &&
                        change.position.y in 0f..size.height.toFloat()) selection.toggle(item())
                }
            }
        }
    }.composed {
        // Within the card's own bounds: a thin ring in the ink colour on the card's edge, a hairline
        // of the page between it and the card, and the card's content drawn a little smaller inside,
        // so the ring never overlaps the card's text or its neighbours.
        val selected = selection.items.isNotEmpty() && item().selectionKey in selection.items
        val progress by animateFloatAsState(
            if (selected) 1f else 0f, tween(MotionShort, easing = MotionStandard), label = "selectionRing",
        )
        val ink = WarmInk
        val page = MaterialTheme.colorScheme.background
        Modifier.drawWithContent {
            if (progress <= 0.001f) {
                drawContent()
                return@drawWithContent
            }
            val ring = minOf(1.5.dp.toPx(), size.minDimension / 10f) * progress
            val gap = ring * 0.6f
            val scale = selectionContentScale(size, progress, 1.dp.toPx())
            withTransform({ scale(scale, scale, center) }) { this@drawWithContent.drawContent() }
            val radius = minOf(10.dp.toPx(), size.minDimension / 2)
            drawRoundRect(
                page,
                topLeft = Offset(ring + gap / 2, ring + gap / 2),
                size = Size(size.width - 2 * ring - gap, size.height - 2 * ring - gap),
                cornerRadius = CornerRadius((radius - ring).coerceAtLeast(0f)),
                style = Stroke(gap),
            )
            drawRoundRect(
                ink.copy(alpha = ink.alpha * progress),
                topLeft = Offset(ring / 2, ring / 2),
                size = Size(size.width - ring, size.height - ring),
                cornerRadius = CornerRadius(radius),
                style = Stroke(ring),
            )
        }
    }
@Composable
internal fun SelectionBar(selection: CalendarSelection, state: CalendarUiState, edits: CalendarEditActions) {
    if (selection.items.isEmpty()) return
    val items = selection.items.values.toList()
    val actions = remember(items, state.collections, state.collectionVisibility, state.accounts) {
        items.map { it.menuActions(state) }
    }
    val targets = actions.first().copyTargets.filter { target -> actions.all { target in it.copyTargets } }
    val canDelete = actions.all { it.canDelete }
    var copying by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    fun apply(target: String?) {
        selection.saving = true
        edits.applySelection(items, target) { saved ->
            saved.forEach { selection.items.remove(it) }
            selection.saving = false
        }
    }
    val count = stringResource(Res.string.selection_count, items.size)
    Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.BottomCenter) {
        Surface(shape = RoundedCornerShape(24.dp), shadowElevation = 10.dp, tonalElevation = 6.dp) {
            Row(Modifier.padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(count)
                Spacer(Modifier.width(10.dp))
                TextButton(enabled = targets.isNotEmpty() && !selection.saving, onClick = { copying = true }) {
                    Text(stringResource(Res.string.copy_to))
                }
                TextButton(enabled = canDelete && !selection.saving, onClick = { deleting = true }) {
                    Text(stringResource(Res.string.delete))
                }
                IconButton(modifier = Modifier.desktopTooltip(stringResource(Res.string.cancel)), enabled = !selection.saving, onClick = { selection.items.clear() }) {
                    Icon(Icons.Default.Close, stringResource(Res.string.cancel))
                }
            }
        }
    }
    if (copying) CopyTargetDialog(
        copyTargets = targets,
        hiddenCollectionHrefs = actions.flatMap { it.hiddenCollectionHrefs }.toSet(),
        onDismiss = { copying = false },
        onCopyTo = { copying = false; apply(it) },
    )
    if (deleting) KgsAlertDialog(
        onDismissRequest = { deleting = false },
        title = { Text(count) },
        text = { Text(stringResource(Res.string.bulk_delete_confirm)) },
        confirmButton = {
            TextButton(enabled = canDelete, onClick = { deleting = false; apply(null) }) {
                Text(stringResource(Res.string.delete), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text(stringResource(Res.string.cancel)) } },
    )
}
