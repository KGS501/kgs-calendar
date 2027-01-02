package com.kgs.calendar.ui.desktop

import com.kgs.calendar.ui.desktopTooltip
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.ui.zIndex
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kgs.calendar.ui.MotionEmphasized
import com.kgs.calendar.ui.MotionMedium
import com.kgs.calendar.ui.WarmInk
import com.kgs.calendar.ui.WarmBrown
import com.kgs.calendar.ui.platform.ResizeHorizontalPointerIcon
import kotlin.math.ceil

/**
 * The sizes of the side-by-side panes the user can drag: the desktop's sidebar and pinned task
 * pane, and the settings' list column. The desktop keeps them between launches.
 */
class PaneLayoutPreferences(
    sidebarWidthDp: Float = DefaultSidebarWidthDp,
    tasksPaneWidthDp: Float = DefaultTasksPaneWidthDp,
    tasksPanePinned: Boolean = false,
    settingsListFraction: Float = DefaultSettingsListFraction,
    sheetPosition: Float = DefaultSheetPosition,
    yearRowHeightDp: Float = DefaultYearRowHeightDp,
    monthRowScale: Float = 1f,
    sidebarPinned: Boolean = true,
    /**
     * Columns get narrower to keep room for the calendar (see [fitted]). Where that isn't enough, one gives way
     * on tablets; in a desktop window both stay, and the calendar gets what is left.
     */
    private val columnsGiveWay: Boolean = false,
    private val onChanged: (PaneLayoutPreferences) -> Unit = {},
) {
    var sidebarWidthDp by mutableFloatStateOf(sidebarWidthDp.coerceIn(SidebarWidthRangeDp))
    var tasksPaneWidthDp by mutableFloatStateOf(tasksPaneWidthDp.coerceIn(TasksPaneWidthRangeDp))
    var tasksPanePinned by mutableStateOf(tasksPanePinned)
        private set

    /** Always true on the desktop; on tablets the sidebar can be unpinned and then slides in over the calendar. */
    var sidebarPinned by mutableStateOf(sidebarPinned)
        private set
    var settingsListFraction by mutableFloatStateOf(settingsListFraction.coerceIn(SettingsListFractionRange))

    /** The least the settings' list gets, for the longest word in it (see [settingsListWidth]). */
    internal var minSettingsListFraction by mutableFloatStateOf(0f)

    /**
     * Where bottom sheets sit on screens wider than a sheet: 0 at the left edge, 1 at the right,
     * 0.5 centered. Dragging a sheet's handle sideways moves it; every sheet opens there.
     */
    var sheetPosition by mutableFloatStateOf(sheetPosition.coerceIn(0f, 1f))

    /** How tall the year view's month rows are; the user zooms them in steps. */
    var yearRowHeightDp by mutableFloatStateOf(yearRowHeightDp.coerceIn(YearRowHeightRangeDp))
        private set

    fun zoomYearRows(steps: Int) {
        val next = (yearRowHeightDp * if (steps > 0) 1.15f else 1f / 1.15f).coerceIn(YearRowHeightRangeDp)
        if (next != yearRowHeightDp) {
            yearRowHeightDp = next
            commit()
        }
    }

    /** How much taller (or lower) than usual the month view's week rows are; Ctrl and the mouse wheel. */
    var monthRowScale by mutableFloatStateOf(monthRowScale.coerceIn(MonthRowScaleRange))
        private set

    fun zoomMonthRows(steps: Int) {
        val next = (monthRowScale * if (steps > 0) 1.15f else 1f / 1.15f).coerceIn(MonthRowScaleRange)
        if (next != monthRowScale) {
            // Close to the usual height snaps to it, so the way back always ends exactly there.
            monthRowScale = if (kotlin.math.abs(next - 1f) < 0.04f) 1f else next
            commit()
        }
    }

    fun dragSheet(deltaPx: Float, freeWidthPx: Float) {
        if (freeWidthPx <= 0f) return
        sheetPosition = (sheetPosition + deltaPx / freeWidthPx).coerceIn(0f, 1f)
    }

    /** The columns that are open beside the calendar in a window [windowWidthDp] wide, and their widths. */
    fun fitted(windowWidthDp: Float): FittedPanes {
        val sidebar = sidebarWidthDp.takeIf { sidebarPinned }
        val tasks = tasksPaneWidthDp.takeIf { tasksPanePinned }
        return fitPanes(windowWidthDp, sidebar, tasks, columnsGiveWay)
    }

    fun dragSidebar(deltaDp: Float, windowWidthDp: Float) {
        val shown = fitted(windowWidthDp)
        val from = shown.sidebarWidthDp ?: return
        val width = (from + deltaDp).coerceIn(widthRange(SidebarWidthRangeDp, windowWidthDp, shown.tasksWidthDp))
        if (width == from) return
        sidebarWidthDp = width
        // The other column stays as it is shown, or it would take or give room at every step.
        shown.tasksWidthDp?.let { tasksPaneWidthDp = it }
    }

    /** The pane is right of its seam, so dragging the seam left makes it wider. */
    fun dragTasksPane(deltaDp: Float, windowWidthDp: Float) {
        val shown = fitted(windowWidthDp)
        val from = shown.tasksWidthDp ?: return
        val width = (from - deltaDp).coerceIn(widthRange(TasksPaneWidthRangeDp, windowWidthDp, shown.sidebarWidthDp))
        if (width == from) return
        tasksPaneWidthDp = width
        shown.sidebarWidthDp?.let { sidebarWidthDp = it }
    }

    private fun widthRange(
        range: ClosedFloatingPointRange<Float>, windowWidthDp: Float, otherWidthDp: Float?,
    ): ClosedFloatingPointRange<Float> {
        val free = windowWidthDp - MinCalendarWidthDp - PaneSeamWidth.value - (otherWidthDp?.plus(PaneSeamWidth.value) ?: 0f)
        return range.start..free.coerceIn(range)
    }

    /** Whether a window [windowWidthDp] wide has room for the column beside the calendar at all. */
    fun canPinSidebar(windowWidthDp: Float): Boolean =
        fitPanes(windowWidthDp, SidebarWidthRangeDp.start, null).sidebarWidthDp != null

    fun canPinTasks(windowWidthDp: Float): Boolean =
        !columnsGiveWay || fitPanes(windowWidthDp, null, TasksPaneWidthRangeDp.start).tasksWidthDp != null

    /** Pins or unpins the sidebar; where both columns don't fit, the newly pinned one takes the other's place. */
    fun pinSidebar(pinned: Boolean, windowWidthDp: Float) {
        sidebarPinned = pinned
        if (pinned && tasksPanePinned && !bothFit(windowWidthDp)) tasksPanePinned = false
        commit()
    }

    fun pinTasksPane(pinned: Boolean, windowWidthDp: Float) {
        if (pinned && sidebarPinned && !bothFit(windowWidthDp)) sidebarPinned = false
        pinTasksPane(pinned)
    }

    private fun bothFit(windowWidthDp: Float) = !columnsGiveWay ||
        fitPanes(windowWidthDp, SidebarWidthRangeDp.start, TasksPaneWidthRangeDp.start).let {
            it.sidebarWidthDp != null && it.tasksWidthDp != null
        }

    fun dragSettingsList(deltaDp: Float, totalWidthDp: Float) {
        if (totalWidthDp <= 0f) return
        val least = minSettingsListFraction.coerceIn(SettingsListFractionRange)
        settingsListFraction = (settingsListFraction.coerceAtLeast(least) + deltaDp / totalWidthDp)
            .coerceIn(least, SettingsListFractionRange.endInclusive)
    }

    fun pinTasksPane(pinned: Boolean) {
        tasksPanePinned = pinned
        commit()
    }

    /** Stores the current sizes, e.g. when a drag ends. */
    fun commit() = onChanged(this)

    companion object {
        const val DefaultSidebarWidthDp = 296f
        const val DefaultTasksPaneWidthDp = 336f
        const val DefaultSettingsListFraction = 0.4f
        const val DefaultSheetPosition = 0.5f
        const val DefaultYearRowHeightDp = 118f
        val YearRowHeightRangeDp = 48f..300f
        val MonthRowScaleRange = 0.6f..2.2f
        val SidebarWidthRangeDp = 248f..420f
        val TasksPaneWidthRangeDp = 280f..520f
        val SettingsListFractionRange = 0.28f..0.6f
    }
}

/**
 * The width of the settings' list beside its page: as the user shared it, but no less than its longest word takes,
 * so that large text doesn't break inside words. The page keeps its share of at least two fifths.
 */
internal fun Modifier.settingsListWidth(panes: PaneLayoutPreferences, totalWidth: Dp): Modifier = layout { measurable, constraints ->
    val total = totalWidth.toPx()
    val least = (measurable.minIntrinsicWidth(constraints.maxHeight) / total).coerceAtMost(PaneLayoutPreferences.SettingsListFractionRange.endInclusive)
    panes.minSettingsListFraction = least
    val width = ceil(total * maxOf(panes.settingsListFraction, least)).toInt()
    val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
    layout(width, placeable.height) { placeable.place(0, 0) }
}

/** The widths of the side columns that are open beside the calendar; null for one that isn't. */
data class FittedPanes(val sidebarWidthDp: Float?, val tasksWidthDp: Float?)

/** The calendar's own column gets no narrower than this while the others can, about a small phone's width. */
internal const val MinCalendarWidthDp = 300f

/**
 * Fits the wanted columns into a window: both get narrower first, down to their smallest widths. Where that
 * isn't enough, the tasks and then the sidebar [giveWay] and go back to sliding in over the calendar, or both
 * stay at their smallest.
 */
internal fun fitPanes(windowWidthDp: Float, sidebarWidthDp: Float?, tasksWidthDp: Float?, giveWay: Boolean = true): FittedPanes {
    val free = windowWidthDp - MinCalendarWidthDp
    val seam = PaneSeamWidth.value
    val sidebarMin = PaneLayoutPreferences.SidebarWidthRangeDp.start
    val tasksMin = PaneLayoutPreferences.TasksPaneWidthRangeDp.start
    if (sidebarWidthDp != null && tasksWidthDp != null) {
        val room = free - 2 * seam
        val excess = sidebarWidthDp + tasksWidthDp - room
        if (excess <= 0f) return FittedPanes(sidebarWidthDp, tasksWidthDp)
        val sidebarSpare = sidebarWidthDp - sidebarMin
        val tasksSpare = tasksWidthDp - tasksMin
        val spare = sidebarSpare + tasksSpare
        if (spare < excess) return if (giveWay) fitPanes(windowWidthDp, sidebarWidthDp, null) else FittedPanes(sidebarMin, tasksMin)
        return FittedPanes(sidebarWidthDp - excess * sidebarSpare / spare, tasksWidthDp - excess * tasksSpare / spare)
    }
    val room = free - seam
    return FittedPanes(
        sidebarWidthDp?.takeIf { !giveWay || room >= sidebarMin }?.coerceAtMost(maxOf(room, sidebarMin)),
        tasksWidthDp?.takeIf { !giveWay || room >= tasksMin }?.coerceAtMost(maxOf(room, tasksMin)),
    )
}

val LocalPaneLayout = staticCompositionLocalOf { PaneLayoutPreferences() }

/**
 * The seam between two panes: no line, only a small pill in its middle that a pointer can grab
 * to move it. The pill grows and darkens while hovered or dragged, and only the pill takes the
 * drag, so the rest of the seam stays out of the way. [onDrag] gets the movement in dp,
 * [onDragEnd] follows the release.
 */
@Composable
internal fun PaneSeam(
    onDrag: (Float) -> Unit,
    onDragEnd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val touch = LocalCalendarChrome.current == CalendarChrome.Tablet
    val currentOnDrag by rememberUpdatedState(onDrag)
    val currentOnDragEnd by rememberUpdatedState(onDragEnd)
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val dragged by interaction.collectIsDraggedAsState()
    val emphasis by animateFloatAsState(
        targetValue = when {
            dragged -> 1f
            hovered -> 0.75f
            else -> 0f
        },
        animationSpec = tween(MotionMedium, easing = MotionEmphasized),
        label = "paneSeamEmphasis",
    )
    Box(
        modifier = modifier
            .then(if (touch) Modifier.zIndex(1f) else Modifier)
            .fillMaxHeight()
            .width(PaneSeamWidth),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                // A finger needs more room than the seam has: on tablets the grip reaches over both neighbours.
                .then(if (touch) Modifier.requiredWidth(PaneGripTouchWidth) else Modifier.fillMaxWidth())
                .height(if (touch) 120.dp else 96.dp)
                .desktopTooltip(com.kgs.calendar.ui.res.stringResource(com.kgs.calendar.ui.res.Res.string.desktop_resize))
                .pointerHoverIcon(ResizeHorizontalPointerIcon)
                .hoverable(interaction)
                .draggable(
                    state = rememberDraggableState { deltaPx -> currentOnDrag(deltaPx / density.density) },
                    orientation = Orientation.Horizontal,
                    interactionSource = interaction,
                    // Only the grip is grabbed here, so it follows the finger from where it was touched.
                    startDragImmediately = touch,
                    onDragStopped = { currentOnDragEnd() },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .size(width = 4.dp + 2.dp * emphasis, height = 36.dp + 28.dp * emphasis)
                    .clip(CircleShape)
                    .background(lerp(WarmInk.copy(alpha = 0.16f), WarmBrown.copy(alpha = 0.85f), emphasis)),
            )
        }
    }
}

internal val PaneSeamWidth = 16.dp
private val PaneGripTouchWidth = 40.dp
