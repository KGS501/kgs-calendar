package com.kgs.calendar.ui.desktop

import com.kgs.calendar.ui.desktopTooltip
import com.kgs.calendar.ui.MorphingDropdown
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import com.kgs.calendar.ui.time.LocalCalendarTimeSnapshot
import com.kgs.calendar.ui.blendWith
import com.kgs.calendar.ui.accentContainerContentColor
import com.kgs.calendar.ui.TodayDateIcon
import androidx.compose.ui.semantics.semantics
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.material.icons.filled.Menu
import com.kgs.calendar.ui.MotionLong
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kgs.calendar.domain.model.CalendarViewMode
import com.kgs.calendar.domain.model.coerceMultiDayCount
import com.kgs.calendar.ui.LocalAppLocale
import com.kgs.calendar.ui.res.stringResource
import com.kgs.calendar.ui.CalendarUiState
import com.kgs.calendar.ui.MotionEmphasized
import com.kgs.calendar.ui.MotionMedium
import com.kgs.calendar.ui.MotionShort
import com.kgs.calendar.ui.MotionStandard
import com.kgs.calendar.ui.WarmBrown
import com.kgs.calendar.ui.WarmInk
import com.kgs.calendar.ui.WarmLine
import com.kgs.calendar.ui.accentContainerColor
import com.kgs.calendar.ui.isDark
import com.kgs.calendar.ui.settingsControlColor
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import com.kgs.calendar.time.*
import kotlinx.datetime.*
import com.kgs.calendar.ui.res.Res

/**
 * How the calendar is framed: the phone layout, or the desktop's columns, toolbar and floating windows.
 * [Tablet] is the desktop's frame for touch: without what needs a mouse, with columns that can be put away.
 */
enum class CalendarChrome {
    Mobile, Tablet, Desktop;

    /** Side columns, a toolbar with everything in it, and floating windows instead of sheets. */
    val hasPanes: Boolean get() = this != Mobile
}

val LocalCalendarChrome = staticCompositionLocalOf { CalendarChrome.Mobile }

/** The views of the desktop toolbar: the app's views plus the desktop's year view. */
internal enum class DesktopView { Day, Week, Month, Year, Agenda }

/** The views the switcher offers: the year view needs a desktop's room and pointer, so tablets have none. */
@Composable
private fun offeredViews(): List<DesktopView> =
    if (LocalCalendarChrome.current == CalendarChrome.Tablet) DesktopView.entries - DesktopView.Year else DesktopView.entries

internal fun CalendarUiState.desktopView(yearViewOpen: Boolean): DesktopView = when {
    yearViewOpen -> DesktopView.Year
    selectedView == CalendarViewMode.Day -> DesktopView.Day
    selectedView == CalendarViewMode.Month -> DesktopView.Month
    selectedView == CalendarViewMode.Agenda -> DesktopView.Agenda
    else -> DesktopView.Week
}

/** The selected date one page of the current view earlier (-1) or later (+1), as a swipe would show. */
internal fun CalendarUiState.steppedDate(direction: Int, yearViewOpen: Boolean = false): LocalDate = when {
    yearViewOpen -> selectedDate.plusYears(direction.toLong())
    selectedView == CalendarViewMode.Month -> selectedDate.plusMonths(direction.toLong())
    selectedView == CalendarViewMode.Day -> selectedDate.plusDays(direction.toLong())
    selectedView == CalendarViewMode.Agenda -> selectedDate.plusWeeks(direction.toLong())
    else -> selectedDate.plusDays(direction.toLong() * visibleDayCount())
}

internal fun CalendarUiState.visibleDayCount(): Int = when (selectedView) {
    CalendarViewMode.Day -> 1
    CalendarViewMode.ThreeDay -> if (weekViewEnabled) 7 else multiDayCount.coerceMultiDayCount()
    else -> 1
}

/** The days the main view shows, highlighted in the sidebar's month. */
internal fun CalendarUiState.visibleDays(yearViewOpen: Boolean): ClosedRange<LocalDate>? = when {
    yearViewOpen || selectedView == CalendarViewMode.Agenda -> null
    selectedView == CalendarViewMode.Month -> YearMonth.from(selectedDate).let { it.atDay(1)..it.atEndOfMonth() }
    selectedView == CalendarViewMode.ThreeDay && weekViewEnabled -> {
        val start = selectedDate.with(TemporalAdjusters.previousOrSame(firstDayOfWeek))
        start..start.plusDays(6)
    }
    else -> selectedDate..selectedDate.plusDays(visibleDayCount() - 1L)
}

/**
 * The desktop toolbar: back, today and forward as three round buttons on the left, search in the
 * middle, and the views, "create" and the tasks on the right. The sidebar's month names the shown
 * period, so the toolbar doesn't. The search field hides while the search is open: it has become
 * the search's own field ([onSearchBounds] tells where it is, for that morph).
 */
@Composable
internal fun DesktopToolbar(
    state: CalendarUiState,
    yearViewOpen: Boolean,
    tasksNeedAttention: Boolean,
    tasksPinned: Boolean,
    searchOpen: Boolean,
    onStep: (Int) -> Unit,
    onToday: () -> Unit,
    onViewSelected: (DesktopView) -> Unit,
    onSearch: () -> Unit,
    onSearchBounds: (androidx.compose.ui.geometry.Rect) -> Unit,
    onTasks: () -> Unit,
    onCreateEvent: () -> Unit,
    onCreateTask: () -> Unit,
    modifier: Modifier = Modifier,
    /** Opens the sidebar over the calendar; null while it is a column of its own. */
    onMenu: (() -> Unit)? = null,
) {
    BoxWithConstraints(modifier = modifier.fillMaxWidth().height(DesktopToolbarHeight)) {
        // Narrower windows get narrower view segments and an icon-only create button first.
        val wide = maxWidth >= 1000.dp
        val tablet = LocalCalendarChrome.current == CalendarChrome.Tablet
        val segmentWidth = if (maxWidth >= 1150.dp) 66.dp else 60.dp
        // Beside a pinned task pane or in a small window the views become a drop-down.
        val compact = maxWidth < if (tablet) 740.dp else 810.dp
        // Beside a column on an upright tablet there is no room for the arrows; a swipe does the same.
        val arrows = !tablet || maxWidth >= 520.dp
        DesktopToolbarLayout(
            modifier = Modifier.fillMaxSize().padding(horizontal = 18.dp),
            navigation = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    // An unpinned sidebar slides in from here; pinned, its own pin puts it away.
                    if (tablet) ToolbarSlot(visible = onMenu != null, fromStart = true) {
                        RoundToolbarButton(stringResource(Res.string.menu), onClick = { onMenu?.invoke() }) {
                            Icon(Icons.Default.Menu, contentDescription = null, tint = WarmInk, modifier = Modifier.size(22.dp))
                        }
                    }
                    val previous: @Composable () -> Unit = {
                        RoundToolbarButton(stringResource(Res.string.desktop_previous), onClick = { onStep(-1) }) {
                            Icon(Icons.Default.ChevronLeft, contentDescription = null, tint = WarmInk, modifier = Modifier.size(22.dp))
                        }
                    }
                    val next: @Composable () -> Unit = {
                        RoundToolbarButton(stringResource(Res.string.desktop_next), onClick = { onStep(1) }) {
                            Icon(Icons.Default.ChevronRight, contentDescription = null, tint = WarmInk, modifier = Modifier.size(22.dp))
                        }
                    }
                    if (tablet) ToolbarSlot(visible = arrows, fromStart = true, content = previous) else previous()
                    // Like the app's today button: the calendar icon with today's date.
                    RoundToolbarButton(stringResource(Res.string.today), onClick = onToday) {
                        TodayDateIcon(day = LocalCalendarTimeSnapshot.current.today.dayOfMonth, modifier = Modifier.size(22.dp))
                    }
                    if (tablet) ToolbarSlot(visible = arrows, fromStart = true, content = next) else next()
                }
            },
            search = {
                Box(
                    Modifier
                        .fillMaxSize()
                        .onGloballyPositioned { onSearchBounds(it.boundsInRoot()) }
                        .graphicsLayer { alpha = if (searchOpen) 0f else 1f },
                ) {
                    SearchField(onClick = onSearch)
                }
            },
            actions = {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    com.kgs.calendar.ui.FocusButton()
                    val weekLabel = stringResource(if (state.weekViewEnabled) Res.string.week else Res.string.desktop_days, state.multiDayCount)
                    if (compact) {
                        CompactViewSwitcher(selected = state.desktopView(yearViewOpen), weekLabel = weekLabel, onSelected = onViewSelected)
                    } else {
                        DesktopViewSwitcher(
                            segmentWidth = segmentWidth,
                            selected = state.desktopView(yearViewOpen),
                            weekLabel = weekLabel,
                            onSelected = onViewSelected,
                        )
                    }
                    CreateButton(onCreateEvent = onCreateEvent, onCreateTask = onCreateTask, showLabel = wide)
                    // A pinned task pane is open already; its own pin closes it.
                    val tasksButton: @Composable () -> Unit = { Box {
                        RoundToolbarButton(stringResource(Res.string.tasks), onClick = onTasks, background = Color.Transparent) {
                            Icon(Icons.Default.TaskAlt, contentDescription = null, tint = WarmInk, modifier = Modifier.size(22.dp))
                        }
                        if (tasksNeedAttention) {
                            Box(
                                Modifier
                                    .align(Alignment.TopEnd)
                                    .offset(x = (-6).dp, y = 6.dp)
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(WarmBrown),
                            )
                        }
                    } }
                    if (tablet) {
                        ToolbarSlot(visible = !tasksPinned, fromStart = false, content = tasksButton)
                    } else if (!tasksPinned) {
                        tasksButton()
                    }
                }
            },
        )
    }
}

/** A toolbar button that makes room for itself or gives it back, in step with its column beside the calendar. */
@Composable
private fun ToolbarSlot(visible: Boolean, fromStart: Boolean, content: @Composable () -> Unit) {
    val edge = if (fromStart) Alignment.End else Alignment.Start
    AnimatedVisibility(
        visible = visible,
        enter = expandHorizontally(tween(MotionLong, easing = MotionEmphasized), expandFrom = edge) + fadeIn(tween(MotionMedium)),
        exit = shrinkHorizontally(tween(MotionLong, easing = MotionEmphasized), shrinkTowards = edge) + fadeOut(tween(MotionShort)),
    ) { content() }
}

/** Toolbar controls are a finger's width on tablets and a little lower for the mouse. */
@Composable
private fun toolbarControlSize(): Dp = if (LocalCalendarChrome.current == CalendarChrome.Tablet) 44.dp else 40.dp

/**
 * Places the toolbar's parts: [navigation] at the start, [actions] at the end and [search]
 * centered in the toolbar. When the middle has no room for the search field it fills the space
 * between them instead, down to a search button.
 */
@Composable
private fun DesktopToolbarLayout(
    navigation: @Composable () -> Unit,
    search: @Composable () -> Unit,
    actions: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val control = toolbarControlSize()
    Layout(contents = listOf(navigation, search, actions), modifier = modifier) { measurables, constraints ->
        val (navigationM, searchM, actionsM) = measurables
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val gap = 16.dp.roundToPx()
        val loose = Constraints(maxHeight = height)
        val nav = navigationM.first().measure(loose)
        val acts = actionsM.first().measure(loose)
        val start = nav.width + gap
        val actionsStart = width - acts.width
        val center = width / 2
        val searchMax = SearchMaxWidth.roundToPx()
        val searchMin = SearchMinWidth.roundToPx()
        // As wide as the free space allows, centred while that fits and otherwise shifted towards
        // the start: the field does not have to stay in the window's middle.
        val free = actionsStart - gap - start
        val searchWidth = if (free >= searchMin) minOf(searchMax, free) else control.roundToPx()
        val searchX = (center - searchWidth / 2)
            .coerceAtMost(actionsStart - gap - searchWidth)
            .coerceAtLeast(start)
        val searchPlaceable = searchM.first().measure(Constraints.fixed(searchWidth, control.roundToPx()))
        layout(width, height) {
            nav.placeRelative(0, (height - nav.height) / 2)
            searchPlaceable.placeRelative(searchX, (height - searchPlaceable.height) / 2)
            acts.placeRelative(actionsStart, (height - acts.height) / 2)
        }
    }
}

private val SearchMaxWidth = 480.dp
internal val SearchMinWidth = 160.dp

internal val DesktopToolbarHeight: Dp = 68.dp

/** A round toolbar button with [content] centered, darker while hovered. */
@Composable
private fun RoundToolbarButton(
    description: String,
    onClick: () -> Unit,
    background: Color = settingsControlColor(),
    size: Dp = toolbarControlSize(),
    content: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val fill = when {
        background == Color.Transparent && hovered -> WarmInk.copy(alpha = 0.08f)
        hovered -> background.blendWith(WarmInk, 0.08f)
        else -> background
    }
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(fill)
            .hoverable(interaction)
            .desktopTooltip(description)
            .clickable(interactionSource = interaction, indication = null, onClickLabel = description, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

/** A segmented switch whose highlight slides to the selected view. */
@Composable
private fun DesktopViewSwitcher(
    segmentWidth: Dp,
    selected: DesktopView,
    weekLabel: String,
    onSelected: (DesktopView) -> Unit,
) {
    val options = offeredViews()
    val shown = selected
    fun select(option: DesktopView) {
        if (option != selected) onSelected(option)
    }
    val index = options.indexOf(shown)
    val highlightOffset by animateDpAsState(
        targetValue = segmentWidth * index,
        animationSpec = tween(MotionMedium, easing = MotionEmphasized),
        label = "desktopViewHighlight",
    )
    Box(
        modifier = Modifier
            .height(toolbarControlSize())
            .width(segmentWidth * options.size + 8.dp)
            .clip(RoundedCornerShape(toolbarControlSize() / 2))
            .background(settingsControlColor())
            .padding(4.dp),
    ) {
        Box(
            Modifier
                .offset(x = highlightOffset)
                .width(segmentWidth)
                .fillMaxHeight()
                .clip(RoundedCornerShape(16.dp))
                .background(accentContainerColor()),
        )
        Row {
            options.forEach { option ->
                val label = when (option) {
                    DesktopView.Day -> stringResource(Res.string.day)
                    DesktopView.Week -> weekLabel
                    DesktopView.Month -> stringResource(Res.string.month)
                    DesktopView.Year -> stringResource(Res.string.desktop_year)
                    DesktopView.Agenda -> stringResource(Res.string.agenda)
                }
                val isSelected = option == shown
                val selectedText = if (accentContainerColor().isDark()) Color.White else Color(0xFF1C1A18)
                Box(
                    modifier = Modifier
                        .width(segmentWidth)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(16.dp))
                        .desktopTooltip(label)
                        .clickable { select(option) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        color = if (isSelected) selectedText else WarmInk,
                        fontSize = 13.sp,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun DesktopView.label(weekLabel: String): String = when (this) {
    DesktopView.Day -> stringResource(Res.string.day)
    DesktopView.Week -> weekLabel
    DesktopView.Month -> stringResource(Res.string.month)
    DesktopView.Year -> stringResource(Res.string.desktop_year)
    DesktopView.Agenda -> stringResource(Res.string.agenda)
}

/** The views as a drop-down showing the selected one, where the segmented switch has no room. */
@Composable
private fun CompactViewSwitcher(selected: DesktopView, weekLabel: String, onSelected: (DesktopView) -> Unit) {
    var open by remember { mutableStateOf(false) }
    MorphingDropdown(
        expanded = open,
        onDismissRequest = { open = false },
        buttonShape = RoundedCornerShape(toolbarControlSize() / 2),
        buttonColor = settingsControlColor(),
        alignEnd = true,
        onClick = { open = true },
        onClickLabel = stringResource(Res.string.settings_views),
        menuMinWidth = 160.dp,
        button = {
            Row(
                modifier = Modifier.height(toolbarControlSize()).padding(start = 16.dp, end = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(selected.label(weekLabel), color = WarmInk, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                Icon(Icons.Default.ExpandMore, contentDescription = null, tint = WarmInk, modifier = Modifier.size(20.dp))
            }
        },
        menu = {
            offeredViews().forEach { view ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            open = false
                            onSelected(view)
                        }
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        view.label(weekLabel),
                        color = if (view == selected) WarmBrown else WarmInk,
                        fontSize = 15.sp,
                        fontWeight = if (view == selected) FontWeight.SemiBold else FontWeight.Medium,
                    )
                }
            }
        },
    )
}

/** "New" with the choice of event or task, in the app's morphing drop-down. */
@Composable
private fun CreateButton(onCreateEvent: () -> Unit, onCreateTask: () -> Unit, showLabel: Boolean) {
    var open by remember { mutableStateOf(false) }
    val onAccent = if (WarmBrown.isDark()) Color.White else Color(0xFF1C1A18)
    MorphingDropdown(
        expanded = open,
        onDismissRequest = { open = false },
        buttonShape = RoundedCornerShape(toolbarControlSize() / 2),
        buttonColor = WarmBrown,
        alignEnd = true,
        onClick = { open = true },
        onClickLabel = stringResource(Res.string.settings_new_items),
        role = androidx.compose.ui.semantics.Role.Button,
        menuMinWidth = 180.dp,
        button = {
            Row(
                modifier = Modifier.height(toolbarControlSize()).padding(start = 12.dp, end = if (showLabel) 16.dp else 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    Icons.Default.Add,
                    contentDescription = if (showLabel) null else stringResource(Res.string.create),
                    tint = onAccent,
                    modifier = Modifier.size(20.dp),
                )
                if (showLabel) {
                    Text(
                        stringResource(Res.string.create),
                        color = onAccent,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        },
        menu = {
            CreateMenuRow(Icons.Default.Event, stringResource(Res.string.new_event)) {
                open = false
                onCreateEvent()
            }
            CreateMenuRow(Icons.Default.TaskAlt, stringResource(Res.string.new_task)) {
                open = false
                onCreateTask()
            }
        },
    )
}

@Composable
private fun CreateMenuRow(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(icon, contentDescription = null, tint = WarmBrown, modifier = Modifier.size(20.dp))
        Text(label, color = WarmInk, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun SearchField(onClick: () -> Unit) {
    BoxWithConstraints {
        if (maxWidth < SearchMinWidth) {
            RoundToolbarButton(stringResource(Res.string.search), onClick = onClick, background = Color.Transparent) {
                Icon(Icons.Default.Search, contentDescription = null, tint = WarmInk, modifier = Modifier.size(22.dp))
            }
            return@BoxWithConstraints
        }
        val interaction = remember { MutableInteractionSource() }
        val hovered by interaction.collectIsHoveredAsState()
        Row(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(toolbarControlSize() / 2))
                .background(if (hovered) settingsControlColor().blendWith(WarmInk, 0.05f) else settingsControlColor())
                .hoverable(interaction)
                .desktopTooltip(stringResource(Res.string.search))
                .clickable(interactionSource = interaction, indication = null, onClick = onClick)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Default.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(19.dp))
            Text(
                stringResource(Res.string.search),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (LocalCalendarChrome.current == CalendarChrome.Desktop) Text(
                "Ctrl F",
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(WarmLine.copy(alpha = 0.5f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
    }
}

/** The weekdays in display order, starting with [firstDayOfWeek]. */
internal fun weekdaysFrom(firstDayOfWeek: DayOfWeek): List<DayOfWeek> = (0L until 7L).map { firstDayOfWeek.plus(it) }

/** A short weekday name without trailing period, e.g. "Mo" or "Mon". */
internal fun DayOfWeek.shortLabel(locale: com.kgs.calendar.time.AppLocale, narrow: Boolean = false): String =
    getDisplayName(if (narrow) TextStyle.NARROW_STANDALONE else TextStyle.SHORT_STANDALONE, locale).trimEnd('.')
