package com.kgs.calendar.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.SuspendingPointerInputModifierNode
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.LayoutAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.ObserverModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.observeReads
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.kgs.calendar.data.local.entity.EventEntity
import com.kgs.calendar.data.local.entity.TaskEntity
import com.kgs.calendar.data.trash.trashRetentionDays
import com.kgs.calendar.ui.platform.detectSecondaryClicks
import com.kgs.calendar.domain.source.isReadOnlyCollection
import com.kgs.calendar.ui.res.stringResource
import com.kgs.calendar.ui.model.occurrenceStartForEdit
import com.kgs.calendar.ui.shell.CalendarShellUiState
import com.kgs.calendar.ui.shell.editorSchedule
import kotlinx.datetime.LocalDate
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import com.kgs.calendar.time.*
import kotlinx.datetime.*
import com.kgs.calendar.ui.res.Res

/*
 * The right-click menu of an event or task card, wherever the card is: what the "⋮" menu of its
 * details offers (duplicate, copy to another calendar, delete), with editing first. One menu for
 * the whole app ([ItemContextMenuHost]); cards ask for it with [itemContextMenu].
 */

/** Which item's menu is open, and where in the window it was asked for. */
internal data class ItemContextMenuRequest(val item: DetailSheet, val windowPosition: Offset)

@Stable
internal class ItemContextMenuState {
    val selection = CalendarSelection()
    val anchors = PopupAnchors()
    var request by mutableStateOf<ItemContextMenuRequest?>(null)
}

internal val LocalItemContextMenu = staticCompositionLocalOf<ItemContextMenuState?> { null }

/** A right click on this card opens [event]'s menu. */
@Composable
internal fun Modifier.itemContextMenu(event: EventEntity): Modifier = itemContextMenu(event) { DetailSheet.Event(event) }

/** A right click on this card opens [task]'s menu. */
@Composable
internal fun Modifier.itemContextMenu(task: TaskEntity): Modifier =
    if (task.isChristmasSupport) this else itemContextMenu(task) { DetailSheet.Task(task) }

// Keep hit testing and the selection ring inside the card’s layout modifiers.
@Composable
private fun Modifier.itemContextMenu(key: Any, item: () -> DetailSheet): Modifier {
    val menu = LocalItemContextMenu.current ?: return this
    return this then CardMenuElement(menu, key, item, ink = WarmInk, page = MaterialTheme.colorScheme.background)
}

private class CardMenuElement(
    private val menu: ItemContextMenuState,
    private val key: Any,
    private val item: () -> DetailSheet,
    private val ink: Color,
    private val page: Color,
) : ModifierNodeElement<CardMenuNode>() {
    override fun create() = CardMenuNode(menu, item, ink, page)
    override fun update(node: CardMenuNode) = node.update(menu, item, ink, page)
    override fun equals(other: Any?) =
        other is CardMenuElement && menu === other.menu && key === other.key && ink == other.ink && page == other.page

    override fun hashCode() = key.hashCode()
    override fun InspectorInfo.inspectableProperties() {
        name = "itemContextMenu"
    }
}

/**
 * What every card of the calendar can do on a computer. One node for all of it, which only starts to work
 * when the mouse comes or the card is selected: a page of a full week has hundreds of cards.
 */
private class CardMenuNode(
    private var menu: ItemContextMenuState,
    private var item: () -> DetailSheet,
    private var ink: Color,
    private var page: Color,
) : DelegatingNode(), DrawModifierNode, LayoutAwareModifierNode, ObserverModifierNode {
    private var coordinates: LayoutCoordinates? = null
    private val place = PopupAnchors.CardPlace(key = { item().selectionKey }, coordinates = { coordinates })
    private var selected = false
    private var ring: Animatable<Float, AnimationVector1D>? = null
    private val pointer = delegate(
        SuspendingPointerInputModifierNode {
            // At once, or they miss the press this was started for: a finger comes without moving there first.
            coroutineScope {
                launch(start = CoroutineStart.UNDISPATCHED) { selectOnCtrlClick(menu.selection, menu.anchors, { coordinates }) { item() } }
                launch(start = CoroutineStart.UNDISPATCHED) {
                    detectSecondaryClicks { position ->
                        coordinates?.takeIf { it.isAttached }?.let {
                            menu.request = ItemContextMenuRequest(item(), it.localToWindow(position))
                        }
                    }
                }
            }
        },
    )

    fun update(menu: ItemContextMenuState, item: () -> DetailSheet, ink: Color, page: Color) {
        if (menu !== this.menu) {
            this.menu.anchors.places -= place
            menu.anchors.places += place
            pointer.resetPointerInputHandler()
        }
        this.menu = menu
        this.item = item
        this.ink = ink
        this.page = page
        followSelection()
    }

    override fun onAttach() {
        menu.anchors.places += place
        followSelection()
    }

    override fun onDetach() {
        menu.anchors.places -= place
        coordinates = null
    }

    override fun onPlaced(coordinates: LayoutCoordinates) {
        this.coordinates = coordinates
    }

    override fun onObservedReadsChanged() = followSelection()

    private fun followSelection() {
        var now = false
        observeReads { now = menu.selection.items.let { it.isNotEmpty() && item().selectionKey in it } }
        if (now == selected) return
        selected = now
        val ring = ring ?: Animatable(if (now) 0f else 1f).also { ring = it }
        coroutineScope.launch { ring.animateTo(if (now) 1f else 0f, tween(MotionShort, easing = MotionStandard)) }
        invalidateDraw()
    }

    override fun ContentDrawScope.draw() {
        val progress = ring?.value ?: 0f
        if (progress <= 0.001f) drawContent() else drawSelected(progress, ink, page)
    }
}

/** The open item menu, and the copy and delete dialogs it leads to. */
@Composable
internal fun ItemContextMenuHost(
    menu: ItemContextMenuState,
    viewModel: CalendarViewModel,
    state: CalendarUiState,
    shell: CalendarShellUiState,
    today: LocalDate,
) {
    var copying by remember { mutableStateOf<DetailSheet?>(null) }
    var deleting by remember { mutableStateOf<DetailSheet?>(null) }
    val request = menu.request
    if (request != null) {
        val item = request.item
        val actions = item.menuActions(state)
        fun close() {
            menu.request = null
        }
        Popup(
            popupPositionProvider = with(LocalDensity.current) {
                val shadowRoom = ItemMenuShadowRoom.roundToPx()
                remember(request.windowPosition, shadowRoom) { AtPointPositionProvider(request.windowPosition, shadowRoom) }
            },
            onDismissRequest = ::close,
            properties = PopupProperties(focusable = true),
        ) {
            val reveal = remember(request) { Animatable(0f) }
            LaunchedEffect(request) { reveal.animateTo(1f, tween(MotionShort, easing = MotionEmphasized)) }
            Surface(
                shape = ItemMenuShape,
                color = popupSurfaceColor(),
                modifier = Modifier
                    .padding(ItemMenuShadowRoom)
                    .appearing({ reveal.value }, fromScale = 0.94f, elevation = 10.dp, shape = ItemMenuShape, origin = TransformOrigin(0f, 0f))
                    .onPreviewKeyEvent { event ->
                        if (event.key == Key.Escape) {
                            close()
                            true
                        } else {
                            false
                        }
                    },
            ) {
                Column(
                    Modifier
                        .width(IntrinsicSize.Max)
                        .widthIn(min = 210.dp, max = 300.dp)
                        .padding(vertical = 6.dp),
                ) {
                    Text(
                        item.title().ifBlank { stringResource(Res.string.no_title) },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 4.dp),
                    )
                    MorphMenuRow(
                        label = stringResource(Res.string.edit),
                        selected = false,
                        role = Role.Button,
                        onClick = {
                            close()
                            when (item) {
                                is DetailSheet.Event -> shell.editEvent(item.event, item.event.editorSchedule())
                                is DetailSheet.Task -> shell.editTask(item.task, item.task.editorSchedule(today))
                            }
                        },
                        leading = { MenuIcon(Icons.Default.Edit) },
                    )
                    MorphMenuRow(
                        label = stringResource(Res.string.duplicate),
                        selected = false,
                        role = Role.Button,
                        onClick = {
                            close()
                            when (item) {
                                is DetailSheet.Event -> shell.duplicateEvent(item.event, item.event.editorSchedule())
                                is DetailSheet.Task -> shell.duplicateTask(item.task, item.task.editorSchedule(today))
                            }
                        },
                        leading = { MenuIcon(Icons.Default.ContentCopy) },
                    )
                    MorphMenuRow(
                        label = stringResource(Res.string.copy_to),
                        selected = false,
                        enabled = actions.copyTargets.isNotEmpty(),
                        role = Role.Button,
                        onClick = {
                            close()
                            copying = item
                        },
                        leading = { MenuIcon(Icons.Default.DriveFileMove) },
                    )
                    if (actions.canDelete) {
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        )
                        MorphMenuRow(
                            label = stringResource(Res.string.delete),
                            selected = false,
                            labelColor = MaterialTheme.colorScheme.error,
                            role = Role.Button,
                            onClick = {
                                close()
                                deleting = item
                            },
                            leading = { MenuIcon(Icons.Default.Delete, MaterialTheme.colorScheme.error) },
                        )
                    }
                }
            }
        }
    }
    copying?.let { item ->
        val actions = item.menuActions(state)
        CopyTargetDialog(
            copyTargets = actions.copyTargets,
            hiddenCollectionHrefs = actions.hiddenCollectionHrefs,
            onDismiss = { copying = null },
            onCopyTo = { href ->
                copying = null
                when (item) {
                    is DetailSheet.Event -> viewModel.edits.copyEventTo(item.event.resourceHref, href)
                    is DetailSheet.Task -> viewModel.edits.copyTaskTo(item.task.resourceHref, href)
                }
            },
        )
    }
    deleting?.let { item ->
        val actions = item.menuActions(state)
        val event = (item as? DetailSheet.Event)?.event
        DeleteConfirmationDialog(
            itemLabel = stringResource(if (event != null) Res.string.event else Res.string.task),
            recurringScopes = event != null && (event.isRecurring || !event.recurrenceRule.isNullOrBlank()),
            trashRetentionDays = actions.trashRetentionDays,
            onDismiss = { deleting = null },
            onDeleteThis = {
                deleting = null
                event?.let { viewModel.edits.deleteEventOccurrence(it.resourceHref, it.occurrenceStartForEdit()) }
            },
            onDeleteFollowing = {
                deleting = null
                event?.let { viewModel.edits.deleteEventFollowing(it.resourceHref, it.occurrenceStartForEdit()) }
            },
            onDeleteAll = {
                deleting = null
                when (item) {
                    is DetailSheet.Event -> viewModel.edits.deleteEvent(item.event.resourceHref)
                    is DetailSheet.Task -> viewModel.edits.deleteTask(item.task.resourceHref)
                }
            },
        )
    }
}

@Composable
private fun MenuIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, tint: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
}

/** What the item's menu can do, as its details' "⋮" menu decides it. */
internal class ItemMenuActions(
    val copyTargets: List<com.kgs.calendar.data.local.entity.CollectionEntity>,
    val hiddenCollectionHrefs: Set<String>,
    val canDelete: Boolean,
    val trashRetentionDays: Int?,
)

internal fun DetailSheet.menuActions(state: CalendarUiState): ItemMenuActions {
    val href = when (this) {
        is DetailSheet.Event -> event.collectionHref
        is DetailSheet.Task -> task.collectionHref
    }
    val source = state.collections.firstOrNull { it.href == href }
    val events = this is DetailSheet.Event
    return ItemMenuActions(
        copyTargets = state.collections.filter {
            it.isEnabled && (if (events) it.supportsEvents else it.supportsTasks) && it.href != href && !it.isReadOnlyCollection()
        },
        hiddenCollectionHrefs = if (events) state.collectionVisibility.hrefsHidingEvents else state.collectionVisibility.hrefsHidingTasks,
        canDelete = source?.isReadOnlyCollection() != true,
        trashRetentionDays = trashRetentionDays(source, state.accounts.firstOrNull { it.id == source?.accountId }),
    )
}

private fun DetailSheet.title(): String = when (this) {
    is DetailSheet.Event -> event.title
    is DetailSheet.Task -> task.title
}

/** Opens at the pointer, towards the bottom right, or the other way where the window ends. */
private class AtPointPositionProvider(private val point: Offset, private val shadowRoom: Int) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        // The surface sits inside room for its shadow; its corner goes to the pointer.
        val x = point.x.roundToInt() - shadowRoom
        val y = point.y.roundToInt() - shadowRoom
        val width = popupContentSize.width
        val height = popupContentSize.height
        val left = if (x + width > windowSize.width) x - width + 2 * shadowRoom else x
        val top = if (y + height > windowSize.height) y - height + 2 * shadowRoom else y
        return IntOffset(
            left.coerceIn(0, (windowSize.width - width).coerceAtLeast(0)),
            top.coerceIn(0, (windowSize.height - height).coerceAtLeast(0)),
        )
    }
}

private val ItemMenuShape = RoundedCornerShape(22.dp)
private val ItemMenuShadowRoom = 12.dp
