package com.kgs.calendar.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.indication
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kgs.calendar.data.local.entity.AccountEntity
import com.kgs.calendar.data.local.entity.CollectionEntity
import com.kgs.calendar.domain.source.CalendarSourceGroup
import com.kgs.calendar.ui.components.GripHandleIcon
import com.kgs.calendar.ui.res.Res
import com.kgs.calendar.ui.res.stringResource
import com.kgs.calendar.ui.sources.SourceAvatar
import com.kgs.calendar.ui.sources.avatarColor
import com.kgs.calendar.ui.sources.displayName
import com.kgs.calendar.ui.sources.image
import com.kgs.calendar.ui.sources.shownName
import com.kgs.calendar.ui.sources.subtitle
import androidx.compose.ui.layout.Layout
import kotlin.math.roundToInt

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

// Keep the full page height and move the freed space above/below the folded stack.
// This uses actual measured heights on every frame, including when scrolling is at a limit.
internal data class GroupFoldAnchor(
    val index: Int,
    val top: Int,
    val height: Int,
    private val drop: Drop? = null,
) {
    data class Drop(val stackOffset: Int, val cardOffset: Int, val remainingHeight: Int)

    fun released(destination: Int, delta: Float, sizes: List<Int>): GroupFoldAnchor {
        // The released card may be well beyond the collapsed stack. Only that card
        // follows the pointer. The neighbours start exactly where folding left them.
        val total = sizes.sum()
        val stack = offset(sizes.take(index).sum(), total, index)
        val reordered = sizes.toMutableList().apply { add(destination, removeAt(index)) }
        val card = top + delta.roundToInt() - reordered.take(destination).sum()
        return copy(index = destination, drop = Drop(stack, card, height - total))
    }

    fun offset(currentTop: Int, currentHeight: Int, rowIndex: Int): Int {
        val remaining = (height - currentHeight).coerceAtLeast(0)
        if (drop == null) return (top - currentTop).coerceIn(0, remaining)
        if (drop.remainingHeight <= 0) return 0
        val fraction = (remaining.toFloat() / drop.remainingHeight).coerceAtMost(1f)
        val initial = if (rowIndex == index) drop.cardOffset else drop.stackOffset
        return (initial * fraction).roundToInt()
    }
}

@Composable
private fun AnchoredGroups(anchor: GroupFoldAnchor?, content: @Composable () -> Unit) {
    Layout(content = content, modifier = Modifier.fillMaxWidth()) { children, constraints ->
        val rows = children.map { it.measure(constraints.copy(minHeight = 0)) }
        val height = rows.sumOf { it.height }
        val top = if (anchor == null) 0 else rows.take(anchor.index).sumOf { it.height }
        layout(constraints.maxWidth, maxOf(height, anchor?.height ?: 0)) {
            var y = 0
            rows.forEachIndexed { index, row ->
                row.placeRelative(0, y + (anchor?.offset(top, height, index) ?: 0))
                y += row.height
            }
        }
    }
}

private val GroupHeaderHeight = 64.dp
private val CalendarRowHeight = 48.dp
private val GroupGap = 12.dp
private val CalendarGap = 6.dp
private val GroupShape = RoundedCornerShape(20.dp)
private val CalendarShape = RoundedCornerShape(14.dp)
private const val CollapseMillis = 260

/**
 * Settings → Calendars → Calendar order. Each group is a card holding its calendars as inset rows.
 * Calendars only move within their group. Dragging a group folds every group down to its header, so
 * groups can only land between groups, and unfolds them again after the drop. The sidebar shows this
 * order and calendar pickers follow it; inactive calendars are listed below, to open and turn back on.
 */
@Composable
internal fun SidebarOrderEditor(
    state: CalendarUiState,
    accounts: List<AccountEntity>,
    onCollectionsReordered: (List<String>) -> Unit,
    onCollectionClick: (CollectionEntity) -> Unit,
) {
    val controls = LocalViewControls.current ?: return
    val order = LocalViewOptions.current.sidebarOrder
    val initial = remember(state.calendarGroups, order) { orderedSidebar(state.calendarGroups, order) }
    var sections by remember { mutableStateOf(initial) }
    LaunchedEffect(initial) { sections = initial }
    val currentCollections by rememberUpdatedState(state.collections)
    fun save(updated: List<SidebarSection>) {
        sections = updated
        controls.settings.setSidebarOrder(updated.flatMap { (group, calendars) ->
            listOf("group:" + group.key) + calendars.map { "calendar:" + it.href }
        })
        // Pickers list calendars by their stored order: the sidebar's first, then the rest as they were.
        val shown = updated.flatMap { (_, calendars) -> calendars.map { it.href } }.distinct()
        val placed = shown.toSet()
        onCollectionsReordered(shown + currentCollections.map { it.href }.filterNot { it in placed })
    }

    val density = androidx.compose.ui.platform.LocalDensity.current
    val gapPx = with(density) { GroupGap.toPx() }
    val headerPx = with(density) { GroupHeaderHeight.toPx() }
    val ids = sections.map { it.first.key }
    val measured = remember { mutableStateMapOf<String, Float>() }
    var from by remember { mutableStateOf<Int?>(null) }
    var delta by remember { mutableFloatStateOf(0f) }
    var handleTop by remember { mutableFloatStateOf(0f) }
    val fold = updateTransition(from != null, label = "groupFold")
    var anchor by remember { mutableStateOf<GroupFoldAnchor?>(null) }
    var calendarDragging by remember { mutableStateOf(false) }
    fun measuredSizes() = ids.map { (measured[it] ?: headerPx).roundToInt() + gapPx.roundToInt() }
    val heights = ids.map { (measured[it] ?: headerPx) + gapPx }
    val target by remember(ids) {
        derivedStateOf { from?.let { start -> sidebarTarget(ids.map { (measured[it] ?: headerPx) + gapPx }, start, delta) } }
    }

    ReorderAutoScroll(from != null, { Rect(0f, handleTop, 1f, handleTop + headerPx) }) { delta += it }
    Column(Modifier.fillMaxWidth()) {
        AnchoredGroups(anchor.takeIf { fold.targetState || fold.currentState || fold.isRunning }) {
            sections.forEachIndexed { index, section ->
                val (group, calendars) = section
                key(group.key) {
                    val dragging = index == from
                    val origin = from ?: index
                    val destination = target ?: origin
                    val shift by animateFloatAsState(
                        when {
                            from == null -> 0f
                            index > origin && index <= destination -> -heights[origin]
                            index < origin && index >= destination -> heights[origin]
                            else -> 0f
                        },
                        if (from == null) snap() else tween(170, easing = MotionStandard),
                        label = "sidebarGroupShift",
                    )
                    Column(
                        Modifier
                            .padding(bottom = GroupGap)
                            .reorderLift(dragging, GroupShape, anchorTop = true) {
                                if (dragging) delta else shift
                            }
                            .onSizeChanged { measured[group.key] = it.height.toFloat() }
                            .fillMaxWidth()
                            .background(settingsControlColor(), GroupShape),
                    ) {
                        val currentSections by rememberUpdatedState(sections)
                        val handle = Modifier
                            .onGloballyPositioned { if (dragging) handleTop = it.positionInWindow().y }
                            .pointerInput(ids, index) {
                                detectDragGestures(
                                    onDragStart = start@{
                                        if (calendarDragging) return@start
                                        delta = 0f
                                        // Capture the expanded stack before the first collapse frame.
                                        val sizes = measuredSizes()
                                        anchor = GroupFoldAnchor(index, sizes.take(index).sum(), sizes.sum())
                                        from = index
                                    },
                                    onDragCancel = { from = null },
                                    onDragEnd = end@{
                                        val start = from ?: return@end
                                        val to = target ?: start
                                        anchor = anchor?.released(to, delta, measuredSizes())
                                        from = null
                                        val updated = currentSections.toMutableList().apply { add(to, removeAt(start)) }
                                        if (start != to) save(updated)
                                    },
                                ) drag@{ change, amount ->
                                    if (from == null) return@drag
                                    change.consume()
                                    delta += amount.y
                                }
                            }
                        GroupHeader(group, state, handle.takeIf { sections.size > 1 })
                        fold.AnimatedVisibility(
                            visible = { !it },
                            enter = expandVertically(tween(CollapseMillis, easing = MotionStandard), expandFrom = Alignment.Top) +
                                fadeIn(tween(CollapseMillis)),
                            exit = shrinkVertically(tween(CollapseMillis, easing = MotionStandard), shrinkTowards = Alignment.Top) +
                                fadeOut(tween(CollapseMillis / 2)),
                        ) {
                            CalendarRows(
                                calendars = calendars,
                                hidden = state.hiddenCollectionHrefs,
                                onClick = onCollectionClick,
                                enabled = from == null,
                                onDragging = { calendarDragging = it },
                                commit = { reordered ->
                                    save(currentSections.map { if (it.first.key == group.key) it.first to reordered else it })
                                },
                            )
                        }
                    }
                }
            }
        }
        val inactive = state.collections.filter { it.isVisibleInSettingsCalendarList() && !it.isEnabled }
        if (inactive.isNotEmpty()) InactiveCalendars(inactive, accounts, state.hiddenCollectionHrefs, onCollectionClick)
        if (sections.isEmpty() && inactive.isEmpty()) {
            Text(
                stringResource(Res.string.no_calendars_synced),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp,
                lineHeight = 16.sp,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
    }
}

@Composable
private fun GroupHeader(group: CalendarSourceGroup, state: CalendarUiState, handle: Modifier?) {
    val name = group.displayName()
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    Row(
        Modifier.fillMaxWidth().height(GroupHeaderHeight)
            .hoverable(hover, enabled = handle != null)
            .background(if (hovered) WarmInk.copy(alpha = 0.06f) else Color.Transparent, GroupShape)
            .padding(start = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SourceAvatar(name, group.image(state.sourceImages), 36.dp, group.avatarColor(state.calendarGroupSettings))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(name, color = WarmInk, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(group.subtitle(), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, lineHeight = 16.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        // A lone group has nothing to trade places with.
        if (handle != null) Grip(handle, 56.dp) else Spacer(Modifier.width(14.dp))
    }
}

@Composable
private fun Grip(handle: Modifier, width: Dp) {
    val grip = remember { MutableInteractionSource() }
    val hovered by grip.collectIsHoveredAsState()
    Box(handle.fillMaxHeight().width(width).hoverable(grip)
        .desktopTooltip(stringResource(Res.string.desktop_reorder)), contentAlignment = Alignment.Center) {
        Box(Modifier.size(34.dp).background(if (hovered) WarmInk.copy(alpha = 0.12f) else Color.Transparent,
            RoundedCornerShape(11.dp)), contentAlignment = Alignment.Center) {
            Icon(GripHandleIcon, stringResource(Res.string.move), tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
        }
    }
}

@Composable
private fun CalendarRows(
    calendars: List<CollectionEntity>,
    hidden: Set<String>,
    onClick: (CollectionEntity) -> Unit,
    enabled: Boolean,
    onDragging: (Boolean) -> Unit,
    commit: (List<CollectionEntity>) -> Unit,
) {
    val step = with(androidx.compose.ui.platform.LocalDensity.current) { (CalendarRowHeight + CalendarGap).toPx() }
    val ids = calendars.map { it.href }
    var from by remember(ids) { mutableStateOf<Int?>(null) }
    var delta by remember { mutableFloatStateOf(0f) }
    var handleTop by remember { mutableFloatStateOf(0f) }
    val save by rememberUpdatedState(commit)
    val target by remember(ids, step) { derivedStateOf { from?.let { sidebarTarget(List(ids.size) { step }, it, delta) } } }
    ReorderAutoScroll(from != null, { Rect(0f, handleTop, 1f, handleTop + step) }) { delta += it }
    // The inset rows read as the group's content: a lighter well, smaller corners, a colour dot.
    val well = WarmInk.copy(alpha = 0.05f)
    val card = settingsControlColor()
    Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
        calendars.forEachIndexed { index, calendar ->
            key(calendar.href) {
                val dragging = index == from
                val origin = from ?: index
                val destination = target ?: origin
                val shift by animateFloatAsState(
                    when {
                        from == null -> 0f
                        index > origin && index <= destination -> -step
                        index < origin && index >= destination -> step
                        else -> 0f
                    },
                    if (from == null) snap() else tween(170, easing = MotionStandard),
                    label = "sidebarCalendarShift",
                )
                val highlight = remember { MutableInteractionSource() }
                Row(
                    Modifier
                        .padding(bottom = if (index < calendars.lastIndex) CalendarGap else 0.dp)
                        .reorderLift(dragging, CalendarShape) {
                            if (dragging) delta.coerceIn(-step * index, step * (calendars.lastIndex - index)) else shift
                        }
                        .fillMaxWidth()
                        .height(CalendarRowHeight)
                        .background(card, CalendarShape)
                        .background(well, CalendarShape)
                        .hoverable(highlight, enabled = enabled)
                        .indication(highlight, LocalIndication.current),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val isHidden = calendar.href in hidden
                    // The row opens the calendar's settings; the grip beside it only drags.
                    Row(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .desktopTooltip(stringResource(Res.string.caldav_edit_calendar))
                            .clickable(interactionSource = highlight, indication = null, enabled = enabled) { onClick(calendar) }
                            .padding(start = 14.dp, end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(12.dp).background(Color(calendar.color).copy(alpha = if (isHidden) 0.35f else 1f), CircleShape))
                        Spacer(Modifier.width(12.dp))
                        Text(calendar.displayName, Modifier.weight(1f, fill = false), color = WarmInk.copy(alpha = if (isHidden) 0.6f else 1f),
                            fontSize = 15.sp, lineHeight = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (isHidden) {
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(Res.string.calendar_hidden), color = SyncPendingOrange, fontSize = 12.sp,
                                lineHeight = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                        }
                    }
                    if (calendars.size > 1) {
                        val currentCalendars by rememberUpdatedState(calendars)
                        Grip(
                            Modifier
                                .onGloballyPositioned { if (dragging) handleTop = it.positionInWindow().y }
                                .pointerInput(ids, index, enabled) {
                                    if (!enabled) return@pointerInput
                                    detectDragGestures(
                                        onDragStart = { delta = 0f; from = index; onDragging(true) },
                                        onDragCancel = { from = null; onDragging(false) },
                                        onDragEnd = {
                                            val to = target ?: index
                                            from = null
                                            onDragging(false)
                                            if (index != to) save(currentCalendars.toMutableList().apply { add(to, removeAt(index)) })
                                        },
                                    ) { change, amount ->
                                        change.consume()
                                        delta += amount.y
                                    }
                                },
                            48.dp,
                        )
                    }
                }
            }
        }
    }
}

/** Calendars that are turned off: not ordered, only listed so they can be opened and turned back on. */
@Composable
private fun InactiveCalendars(
    calendars: List<CollectionEntity>,
    accounts: List<AccountEntity>,
    hidden: Set<String>,
    onClick: (CollectionEntity) -> Unit,
) {
    val accountNames = accounts.associate { it.id to it.shownName() }
    val source = stringResource(Res.string.source)
    val hiddenLabel = stringResource(Res.string.calendar_hidden)
    Text(
        stringResource(Res.string.inactive_calendars),
        color = WarmBrown,
        fontSize = 14.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 6.dp, start = 16.dp, bottom = 8.dp),
    )
    Column(
        Modifier.fillMaxWidth().background(settingsControlColor().copy(alpha = 0.72f), GroupShape).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(CalendarGap),
    ) {
        calendars.forEach { calendar ->
            key(calendar.href) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(CalendarRowHeight)
                        .clip(CalendarShape)
                        .background(WarmInk.copy(alpha = 0.04f))
                        .clickable { onClick(calendar) }
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(12.dp).background(Color(calendar.color).copy(alpha = 0.45f), CircleShape))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(calendar.displayName, color = WarmInk.copy(alpha = 0.72f), fontSize = 15.sp, lineHeight = 20.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val owner = accountNames[calendar.accountId] ?: source
                        Text(if (calendar.href in hidden) "$owner · $hiddenLabel" else owner,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, lineHeight = 16.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}