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
import com.kgs.calendar.domain.event.repeats
import com.kgs.calendar.domain.event.selectionKey
import com.kgs.calendar.ui.model.occurrenceStartForEdit
import com.kgs.calendar.ui.res.Res
import com.kgs.calendar.ui.res.stringResource
import kotlinx.coroutines.launch

/** Each occurrence of a repeating event is selected on its own; a task always stands for all its repeats. */
internal val DetailSheet.selectionKey: String
    get() = when (this) {
        is DetailSheet.Event -> event.selectionKey
        is DetailSheet.Task -> task.selectionKey
    }

/** One write of a bulk delete: [occurrenceStartMillis] is where [scope] applies in a repeating event. */
internal data class SelectionDelete(
    val resourceHref: String,
    val isTask: Boolean,
    val scope: EventDeleteScope,
    val occurrenceStartMillis: Long?,
    /** The selected items this write settles. */
    val keys: Set<String>,
)

/**
 * What deleting [items] writes. [scope] is the user's choice for the repeating events among them, each
 * series on its own: only the selected occurrences, everything from its earliest selected one on, or all.
 */
internal fun selectionDeletes(items: List<DetailSheet>, scope: EventDeleteScope): List<SelectionDelete> {
    val single = items.filterNot { it is DetailSheet.Event && it.event.repeats }.map {
        SelectionDelete(it.resourceHref, it is DetailSheet.Task, EventDeleteScope.All, null, setOf(it.selectionKey))
    }
    val series = items.filterIsInstance<DetailSheet.Event>().filter { it.event.repeats }.groupBy { it.event.resourceHref }
    return single + series.flatMap { (href, selected) ->
        val occurrences = selected.sortedBy { it.event.occurrenceStartForEdit() }
        val keys = selected.mapTo(mutableSetOf()) { it.selectionKey }
        when (scope) {
            EventDeleteScope.This -> occurrences.map {
                SelectionDelete(href, false, scope, it.event.occurrenceStartForEdit(), setOf(it.selectionKey))
            }
            EventDeleteScope.ThisAndFollowing ->
                listOf(SelectionDelete(href, false, scope, occurrences.first().event.occurrenceStartForEdit(), keys))
            EventDeleteScope.All -> listOf(SelectionDelete(href, false, scope, null, keys))
        }
    }
}

internal val DetailSheet.collectionHref: String
    get() = when (this) {
        is DetailSheet.Event -> event.collectionHref
        is DetailSheet.Task -> task.collectionHref
    }

internal val DetailSheet.resourceHref: String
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

/** Tells [viewModel] what is selected, so that focus mode keeps it on screen, and drops what no longer exists. */
@Composable
internal fun SelectionEffects(selection: CalendarSelection, viewModel: CalendarViewModel) {
    LaunchedEffect(selection, viewModel) {
        try {
            launch { viewModel.goneFromSelection.collect { gone -> gone.forEach { selection.items.remove(it) } } }
            snapshotFlow { selection.items.values.toList() }.collect(viewModel::setSelection)
        } finally {
            viewModel.setSelection(emptyList())
        }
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
                if (change.changedToDownIgnoreConsumed()) {
                    anchors.card = holder()?.takeIf { it.isAttached }?.boundsInRoot()
                    anchors.cardKey = item().selectionKey
                }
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
        val currentHolder by rememberUpdatedState(holder)
        val currentItem by rememberUpdatedState(item)
        DisposableEffect(anchors) {
            val place = PopupAnchors.CardPlace(key = { currentItem().selectionKey }, coordinates = { currentHolder() })
            anchors.places += place
            onDispose { anchors.places -= place }
        }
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
    val finished: (Set<String>) -> Unit = { saved ->
        saved.forEach { selection.items.remove(it) }
        selection.saving = false
    }
    fun delete(scope: EventDeleteScope) {
        deleting = false
        selection.saving = true
        edits.deleteSelection(selectionDeletes(items, scope), finished)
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
        onCopyTo = { target ->
            copying = false
            selection.saving = true
            edits.copySelection(items, target, finished)
        },
    )
    if (deleting) {
        val repeatingTasks = items.any { it is DetailSheet.Task && !it.task.recurrenceRule.isNullOrBlank() }
        val taskNote = if (repeatingTasks) "\n\n" + stringResource(Res.string.bulk_delete_recurring_tasks) else ""
        DeleteConfirmationDialog(
            itemLabel = stringResource(if (items.first() is DetailSheet.Event) Res.string.event else Res.string.task),
            recurringScopes = items.any { it is DetailSheet.Event && it.event.repeats },
            trashRetentionDays = null,
            // One selected item reads like deleting it from its own menu.
            texts = if (items.size == 1) null else DeleteDialogTexts(
                scopeTitle = stringResource(Res.string.bulk_delete_question, items.size),
                scopeQuestion = stringResource(Res.string.bulk_delete_series_question) + taskNote,
                onlyThis = stringResource(Res.string.only_selected_events),
                thisAndFollowing = stringResource(Res.string.selected_and_following_events),
                all = stringResource(Res.string.all_events_in_their_series),
                onlyThisResult = stringResource(Res.string.only_selected_deleted),
                thisAndFollowingResult = stringResource(Res.string.selected_and_following_deleted),
                allResult = stringResource(Res.string.all_selected_series_deleted),
                plainTitle = stringResource(Res.string.bulk_delete_question, items.size),
                plainResult = stringResource(Res.string.bulk_delete_confirm) + taskNote,
            ),
            onDismiss = { deleting = false },
            onDeleteThis = { delete(EventDeleteScope.This) },
            onDeleteFollowing = { delete(EventDeleteScope.ThisAndFollowing) },
            onDeleteAll = { delete(EventDeleteScope.All) },
        )
    }
}
