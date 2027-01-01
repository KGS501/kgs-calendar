@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package com.kgs.calendar.ui

import com.kgs.calendar.time.*
import kotlinx.datetime.*
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import com.kgs.calendar.ui.platform.appStatusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import com.kgs.calendar.ui.components.ClearableOutlinedTextField as OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import com.kgs.calendar.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.kgs.calendar.ui.res.Res
import com.kgs.calendar.data.local.entity.EventEntity
import com.kgs.calendar.data.local.entity.TaskEntity
import com.kgs.calendar.data.settings.TaskColorMode
import com.kgs.calendar.domain.event.displayColor
import com.kgs.calendar.domain.event.isTentative
import com.kgs.calendar.domain.event.occursOn
import com.kgs.calendar.domain.task.displayColor
import com.kgs.calendar.domain.task.effectiveStatus
import com.kgs.calendar.domain.task.isInactive
import com.kgs.calendar.domain.task.withoutHiddenClosedSubtasks
import com.kgs.calendar.domain.time.toDate
import com.kgs.calendar.ui.agenda.AgendaNavigationRequest
import com.kgs.calendar.ui.agenda.AgendaTimeline
import com.kgs.calendar.ui.model.taskDate
import com.kgs.calendar.ui.time.LocalCalendarTimeSnapshot
import kotlinx.datetime.LocalDate
import com.kgs.calendar.time.DateTimeFormatter
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.cos
import kotlin.math.sin
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.ui.platform.testTag
import androidx.compose.runtime.key
import com.kgs.calendar.ui.model.orderedOverdueTasks
import com.kgs.calendar.ui.model.overdueEntryKey
import com.kgs.calendar.time.ZoneId
import com.kgs.calendar.ui.layout.sideCutoutPadding

@Composable
fun CompletionBurst(playKey: Int, color: Color, modifier: Modifier = Modifier) {
    val progress = remember { Animatable(1f) }
    LaunchedEffect(playKey) {
        if (playKey > 0) {
            progress.snapTo(0f)
            progress.animateTo(1f, animationSpec = tween(MotionLong, easing = MotionStandard))
        }
    }
    if (playKey <= 0 || progress.value >= 1f) return
    Canvas(modifier.fillMaxSize()) {
        val p = progress.value
        val alpha = (1f - p).coerceIn(0f, 1f)
        val center = Offset(size.width / 2f, size.height / 2f)
        drawCircle(color.copy(alpha = 0.22f * alpha), radius = size.minDimension * (0.34f + p * 0.75f), center = center)
        repeat(10) { index ->
            val angle = (kotlin.math.PI * 2.0 * index / 10.0).toFloat()
            val distance = size.minDimension * (0.18f + p * 0.62f)
            val particleCenter = Offset(
                x = center.x + kotlin.math.cos(angle) * distance,
                y = center.y + kotlin.math.sin(angle) * distance,
            )
            drawCircle(
                color = if (index % 2 == 0) DraftAccent.copy(alpha = alpha) else color.copy(alpha = alpha),
                radius = size.minDimension * (0.08f * (1f - p * 0.45f)),
                center = particleCenter,
            )
        }
    }
}
@Composable
fun TaskCardCompletionBurst(playKey: Int, color: Color, modifier: Modifier = Modifier) {
    val progress = remember { Animatable(1f) }
    LaunchedEffect(playKey) {
        if (playKey > 0) {
            progress.snapTo(0f)
            progress.animateTo(1f, animationSpec = tween(620, easing = MotionEmphasized))
        }
    }
    if (playKey <= 0 || progress.value >= 1f) return
    Canvas(modifier.fillMaxSize()) {
        val p = progress.value
        val alpha = (1f - p).coerceIn(0f, 1f)
        val center = Offset(size.width / 2f, size.height / 2f)
        val glowRadius = max(size.width, size.height) * (0.18f + p * 0.82f)
        drawRoundRect(
            color = color.copy(alpha = 0.22f * alpha),
            topLeft = Offset(-size.width * 0.08f * p, -size.height * 0.42f * p),
            size = Size(size.width * (1f + 0.16f * p), size.height * (1f + 0.84f * p)),
            cornerRadius = CornerRadius(16.dp.toPx() + p * 18.dp.toPx(), 16.dp.toPx() + p * 18.dp.toPx()),
        )
        drawCircle(color.copy(alpha = 0.18f * alpha), radius = glowRadius, center = center)
        repeat(18) { index ->
            val lane = index / 6f
            val baseX = size.width * ((index % 6) + 0.5f) / 6f
            val angle = (kotlin.math.PI * 2.0 * (index / 18.0) + lane * 0.55).toFloat()
            val distance = size.minDimension * (0.12f + p * (0.95f + lane * 0.12f))
            val particleCenter = Offset(
                x = baseX + kotlin.math.cos(angle) * distance,
                y = center.y + kotlin.math.sin(angle) * distance * 0.7f,
            )
            drawCircle(
                color = if (index % 3 == 0) DraftAccent.copy(alpha = alpha) else color.copy(alpha = alpha * 0.92f),
                radius = size.minDimension.coerceAtLeast(18f) * (0.045f + (1f - p) * 0.045f),
                center = particleCenter,
            )
        }
    }
}

@Composable
private fun OneDayList(state: CalendarUiState, onTaskStatusChanged: (TaskEntity, String) -> Unit, onDetail: (DetailSheet) -> Unit) {
    AgendaDaySection(
        state.selectedDate,
        state.events.filter { it.occursOn(state.selectedDate) },
        state.datedTasks.filter { it.taskDate() == state.selectedDate },
        state.taskColorMode,
        state.subtasksExpandedByDefault,
        onTaskStatusChanged,
        onDetail,
    )
}

@Composable
fun AgendaList(
    state: CalendarUiState,
    onTaskStatusChanged: (TaskEntity, String) -> Unit,
    onDetail: (DetailSheet) -> Unit,
    navigationRequest: AgendaNavigationRequest,
    onLoadEarlier: () -> Unit,
    onLoadLater: () -> Unit,
) {
    val calendarTasks = remember(state.datedTasks, state.showCompletedTasksInCalendar) {
        if (state.showCompletedTasksInCalendar) state.datedTasks else state.datedTasks.filterNot { it.isCompleted }
    }
    AgendaTimeline(
        events = state.events,
        tasks = calendarTasks,
        scheduledTasks = state.scheduledOpenTasks,
        missedOccurrences = state.missedTaskOccurrences,
        loadedRange = state.loadedDataRange.takeIf { it == state.requestedDataRange },
        navigationRequest = navigationRequest,
        today = LocalCalendarTimeSnapshot.current.today,
        taskColorMode = state.taskColorMode,
        stickyHeaderBackground = MaterialTheme.colorScheme.background,
        emptyMessage = stringResource(Res.string.no_events_or_tasks),
        showCalendarWeeks = state.showCalendarWeeks,
        firstDayOfWeek = state.firstDayOfWeek,
        onTaskStatusChanged = onTaskStatusChanged,
        onDetail = onDetail,
        onLoadEarlier = onLoadEarlier,
        onLoadLater = onLoadLater,
    )
}

@Composable
private fun AgendaDaySection(
    date: LocalDate,
    events: List<EventEntity>,
    tasks: List<TaskEntity>,
    taskColorMode: TaskColorMode,
    subtasksExpandedByDefault: Boolean,
    onTaskStatusChanged: (TaskEntity, String) -> Unit,
    onDetail: (DetailSheet) -> Unit,
) {
    val hierarchy = rememberTaskHierarchyPresentation(
        tasks.sortedBy { it.startAtMillis ?: it.dueAtMillis ?: Long.MAX_VALUE },
        expandedByDefault = subtasksExpandedByDefault,
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        AgendaDateColumn(date)
        Column(
            modifier = Modifier
                .weight(1f)
                .graphicsLayer { clip = false },
        ) {
            events.sortedBy { it.startsAtMillis }.forEach { event ->
                AgendaEventCard(event) { onDetail(DetailSheet.Event(event)) }
            }
            hierarchy.entries.forEach { entry ->
                val task = entry.task
                AnimatedTaskHierarchyEntry(entry) {
                    TaskRow(
                        task = task,
                        taskColorMode = taskColorMode,
                        onTaskStatusChanged = onTaskStatusChanged,
                        prominent = true,
                        hierarchyDepth = entry.depth,
                        hierarchyContinuationLevels = entry.continuationLevels,
                        hierarchyLastSibling = entry.lastSibling,
                        hasSubtasks = entry.hasChildren,
                        subtasksExpanded = entry.expanded,
                        onToggleSubtasks = { hierarchy.toggle(task) },
                        outerHorizontalPadding = 0.dp,
                        outerVerticalPadding = 0.dp,
                    ) { onDetail(DetailSheet.Task(task)) }
                }
            }
        }
    }
}

@Composable
private fun AgendaDateColumn(date: LocalDate) {
    Column(
        modifier = Modifier.width(38.dp).padding(top = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            date.format(DateTimeFormatter.ofPattern("MMM", LocalAppLocale.current)).replace(".", ""),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 10.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            date.dayOfMonth.toString(),
            color = WarmInk,
            fontSize = 22.sp,
            lineHeight = 24.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun AgendaEventCard(event: EventEntity, onClick: () -> Unit) {
    // Render exactly like the 3-day / 1-day cards (cardVisuals with no muting): the old
    // muted=isPast greyed past events into washed-out cards with dark text in dark mode.
    val darkPalette = CurrentDarkPalette
    val visuals = remember(event.status, event.manualColor, event.color, darkPalette) {
        event.cardVisuals(darkPalette = darkPalette)
    }
    val attendees = remember(event.attendeesJson) { event.attendeesJson.toCalendarParticipants() }
    val eventTextStyle = tentativeReadableTextStyle(event.isTentative())
    val shape = RoundedCornerShape(12.dp)
    val pendingAlpha = pendingDeleteAlpha(event)
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(containerColor = visuals.background),
        shape = shape,
        modifier = Modifier
            .fillMaxWidth()
            .itemContextMenu(event)
            .alpha(pendingAlpha)
            .then(
                when {
                    visuals.dashedBorder && visuals.borderColor != null -> Modifier.dashedBorder(visuals.borderColor, 12.dp)
                    visuals.borderColor != null -> Modifier.border(1.dp, visuals.borderColor, shape)
                    else -> Modifier
                },
            ),
    ) {
        Box(Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp).padding(end = if (attendees.isNotEmpty()) 44.dp else 0.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    event.title,
                    color = visuals.contentColor,
                    fontSize = 14.sp,
                    lineHeight = 17.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textDecoration = visuals.textDecoration,
                    style = eventTextStyle,
                )
                Text(
                    event.localizedTimeLabel(),
                    color = visuals.contentColor.copy(alpha = 0.78f),
                    fontSize = 12.sp,
                    lineHeight = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textDecoration = visuals.textDecoration,
                    style = eventTextStyle,
                )
                event.location?.takeIf { it.isNotBlank() }?.let {
                    Text(
                        it.cardLocationText(event.locationMapVerified),
                        color = visuals.contentColor.copy(alpha = 0.74f),
                        fontSize = 11.sp,
                        lineHeight = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textDecoration = visuals.textDecoration,
                        style = eventTextStyle,
                    )
                }
            }
            EventParticipantStack(
                attendees = attendees,
                eventColor = visuals.baseColor,
                contentColor = visuals.contentColor,
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 8.dp, bottom = 7.dp).fillMaxWidth(0.58f),
                circleSize = 23.dp,
                maxVisible = 4,
            )
            PendingMutationBadge(
                event = event,
                modifier = Modifier.align(Alignment.TopEnd).offset(x = 2.dp, y = (-2).dp),
            )
        }
    }
}

@Composable
fun TaskInbox(
    state: CalendarUiState,
    onTaskStatusChanged: (TaskEntity, String) -> Unit,
    onDetail: (DetailSheet) -> Unit,
    onShowCompleted: (() -> Unit)? = null,
) {
    var plannedSort by rememberSaveable { mutableStateOf(PlannedTaskSort.Date) }
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val activeRootTasks = remember(state.taskHierarchyTasks, state.showCompletedTasksInCalendar) {
        state.taskHierarchyTasks.partitionByRootActivity().activeRootTasks
            .withoutHiddenClosedSubtasks(state.showCompletedTasksInCalendar)
    }
    val activeSections = remember(activeRootTasks) { activeRootTasks.partitionByRootSchedule() }
    val openInboxTasks = remember(activeSections.first, plannedSort) {
        if (plannedSort == PlannedTaskSort.Date) activeSections.first
        else activeSections.first.sortedWith(plannedSort.comparator())
    }
    val scheduledTasks = remember(activeSections.second, plannedSort) {
        activeSections.second.sortedWith(plannedSort.comparator())
    }
    val showDateColumn = plannedSort == PlannedTaskSort.Date
    val calendarTime = LocalCalendarTimeSnapshot.current
    val overdueTasks = remember(state.scheduledOpenTasks, state.missedTaskOccurrences, calendarTime.today, calendarTime.revision, plannedSort) {
        orderedOverdueTasks(
            tasks = state.scheduledOpenTasks + state.missedTaskOccurrences,
            today = calendarTime.today,
            zoneId = ZoneId.systemDefault(),
        ).let { if (showDateColumn) it else it.sortedWith(plannedSort.comparator()) }
    }
    val inboxSectionTasks = openInboxTasks
    // An overdue task is listed once, in the overdue section; a recurring series stays planned.
    val scheduledSectionTasks = remember(scheduledTasks, overdueTasks) {
        val overdueKeys = overdueTasks.mapTo(HashSet()) { it.overdueEntryKey() }
        scheduledTasks.filterNot { it.overdueEntryKey() in overdueKeys }
    }
    val expansionMemory = LocalTaskExpansionMemory.current
    val inboxHierarchy = rememberTaskHierarchyPresentation(inboxSectionTasks, state.subtasksExpandedByDefault, memory = expansionMemory)
    val scheduledHierarchy = rememberTaskHierarchyPresentation(scheduledSectionTasks, state.subtasksExpandedByDefault, memory = expansionMemory)
    val scheduledRows = remember(scheduledHierarchy.entries, showDateColumn) {
        var lastDate: LocalDate? = null
        scheduledHierarchy.entries.map { entry ->
            val date = (entry.task.startAtMillis ?: entry.task.dueAtMillis)?.toDate()
            val root = entry.depth == 0
            ScheduledRow(entry, date, showDate = showDateColumn && root && date != lastDate)
                .also { if (root) lastDate = date }
        }
    }
    val listState = rememberLazyListState()
    Box(
        modifier = Modifier
            .fillMaxSize(),
    ) {
        // Only the rows in sight are there: this list can hold thousands of tasks, and as a drawer it
        // stays composed while it is closed.
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .scrollEdges(listState),
            contentPadding = PaddingValues(bottom = navBottom + 18.dp),
        ) {
            // Always the first item, so that a list at its top stays there when tasks come in above.
            item(key = "top", contentType = "space") { Spacer(Modifier.height(14.dp)) }
            if (overdueTasks.size <= OverdueTasksInOnePiece) {
                item(key = "overdue", contentType = "overdue") {
                    OverdueTaskSection(
                        tasks = overdueTasks,
                        taskColorMode = state.taskColorMode,
                        onTaskStatusChanged = onTaskStatusChanged,
                        onDetail = onDetail,
                    )
                }
            } else {
                longOverdueTaskSection(
                    tasks = overdueTasks,
                    taskColorMode = state.taskColorMode,
                    onTaskStatusChanged = onTaskStatusChanged,
                    onDetail = onDetail,
                )
            }
            item(key = "inbox-header", contentType = "header") {
                TaskInboxSectionHeader(
                    title = stringResource(Res.string.no_date),
                    count = inboxSectionTasks.size,
                )
                if (inboxSectionTasks.isEmpty()) {
                    Text(
                        stringResource(Res.string.no_unscheduled_tasks),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp,
                        lineHeight = 16.sp,
                        modifier = Modifier.padding(start = 22.dp, end = 4.dp, top = 12.dp, bottom = 8.dp),
                    )
                }
                Spacer(Modifier.height(4.dp))
            }
            items(inboxHierarchy.entries, key = { "inbox-${it.identityKey}" }, contentType = { "task" }) { entry ->
                val task = entry.task
                AnimatedTaskHierarchyEntry(entry) {
                    TaskRow(
                        task = task,
                        taskColorMode = state.taskColorMode,
                        onTaskStatusChanged = onTaskStatusChanged,
                        prominent = true,
                        hierarchyDepth = entry.depth,
                        hierarchyContinuationLevels = entry.continuationLevels,
                        hierarchyLastSibling = entry.lastSibling,
                        hasSubtasks = entry.hasChildren,
                        subtasksExpanded = entry.expanded,
                        onToggleSubtasks = { inboxHierarchy.toggle(task) },
                        outerHorizontalPadding = 18.dp,
                        outerVerticalPadding = 3.dp,
                    ) { onDetail(DetailSheet.Task(task)) }
                }
            }
            item(key = "scheduled-header", contentType = "header") {
                Spacer(Modifier.height(20.dp))
                HorizontalDivider(color = WarmLine.copy(alpha = 0.72f), modifier = Modifier.padding(horizontal = 4.dp))
                Spacer(Modifier.height(4.dp))
                TaskInboxSectionHeader(
                    title = stringResource(Res.string.with_date),
                    count = scheduledSectionTasks.size,
                    actionLabel = plannedSort.localizedLabel(),
                    actionIcon = Icons.Default.Sort,
                    onActionClick = {
                        // The list stays where it is instead of following the task at its top to its new place.
                        listState.requestScrollToItem(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
                        plannedSort = plannedSort.next()
                    },
                )
                Spacer(Modifier.height(4.dp))
                if (scheduledSectionTasks.isEmpty()) {
                    Text(
                        stringResource(Res.string.no_scheduled_open_tasks),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp,
                        lineHeight = 16.sp,
                        modifier = Modifier.padding(start = 22.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                    )
                }
            }
            items(scheduledRows, key = { "scheduled-${it.entry.identityKey}" }, contentType = { "scheduled" }) { row ->
                val entry = row.entry
                val task = entry.task
                AnimatedTaskHierarchyEntry(entry) {
                    ScheduledTaskRow(
                        task = task,
                        showDateColumn = showDateColumn,
                        showDate = row.showDate,
                        date = row.date,
                        taskColorMode = state.taskColorMode,
                        onTaskStatusChanged = onTaskStatusChanged,
                        hierarchyDepth = entry.depth,
                        hierarchyContinuationLevels = entry.continuationLevels,
                        hierarchyLastSibling = entry.lastSibling,
                        hasSubtasks = entry.hasChildren,
                        subtasksExpanded = entry.expanded,
                        onToggleSubtasks = { scheduledHierarchy.toggle(task) },
                        onClick = { onDetail(DetailSheet.Task(task)) },
                    )
                }
            }
            item(key = "end", contentType = "end") {
                if (onShowCompleted != null) {
                    Spacer(Modifier.height(22.dp))
                    HorizontalDivider(color = WarmLine.copy(alpha = 0.72f), modifier = Modifier.padding(horizontal = 4.dp))
                    Spacer(Modifier.height(4.dp))
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(onClick = onShowCompleted),
                        shape = RoundedCornerShape(14.dp),
                        // Light accent fill in light mode; a proper dark elevated surface in dark mode
                        // (the old white-blended fill stayed light and clashed with the dark UI).
                        color = if (MaterialTheme.colorScheme.background.isDark()) {
                            MaterialTheme.colorScheme.surfaceVariant
                        } else {
                            WarmBrown.blendWith(Color.White, 0.82f)
                        },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(Icons.Default.CheckCircle, contentDescription = null, tint = WarmBrown, modifier = Modifier.size(20.dp))
                            Text(
                                stringResource(Res.string.completed_tasks),
                                color = WarmInk,
                                fontSize = 14.sp,
                                lineHeight = 17.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                            )
                            Icon(Icons.Default.ChevronRight, contentDescription = null, tint = WarmBrown.copy(alpha = 0.7f), modifier = Modifier.size(20.dp))
                        }
                    }
                }
                Spacer(Modifier.height(32.dp))
            }
        }
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(18.dp)
                .background(
                    Brush.verticalGradient(
                        0f to MaterialTheme.colorScheme.background.copy(alpha = 0f),
                        1f to MaterialTheme.colorScheme.background,
                    ),
                ),
        )
    }
}

/** A planned task in the list, with the day at its side where a new one begins. */
private data class ScheduledRow(val entry: TaskHierarchyEntry, val date: LocalDate?, val showDate: Boolean)

@Composable
fun CompletedTasksView(
    tasks: List<TaskEntity>,
    taskColorMode: TaskColorMode,
    subtasksExpandedByDefault: Boolean,
    onTaskStatusChanged: (TaskEntity, String) -> Unit,
    onTaskClick: (TaskEntity) -> Unit,
    onClose: () -> Unit,
    /** Inside the task sidebar rather than a page of its own. */
    embedded: Boolean = false,
) {
    BackHandler(enabled = true) { onClose() }
    var query by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()
    val statusTop = WindowInsets.appStatusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val filtered = remember(tasks, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) tasks else tasks.filter {
            it.title.lowercase().contains(q) ||
                (it.notes?.lowercase()?.contains(q) == true) ||
                (it.categories?.lowercase()?.contains(q) == true)
        }
    }
    val hierarchy = rememberTaskHierarchyPresentation(
        tasks = filtered,
        expandedByDefault = subtasksExpandedByDefault,
        distinguishOccurrences = true,
        memory = LocalTaskExpansionMemory.current,
    )
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .then(if (embedded) Modifier else Modifier.sideCutoutPadding())
                .padding(top = if (embedded) statusTop + 18.dp else statusTop)
                // The list has its own space for the navigation bar.
                .windowInsetsPadding(WindowInsets.ime.exclude(WindowInsets.navigationBars)),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                IconButton(onClick = onClose, modifier = Modifier.desktopTooltip(stringResource(Res.string.close))) {
                    Icon(Icons.Default.ArrowBack, contentDescription = stringResource(Res.string.back), tint = WarmInk)
                }
                Text(
                    stringResource(Res.string.completed_tasks),
                    color = WarmInk,
                    fontSize = 20.sp,
                    lineHeight = 24.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
            }
            OutlinedTextField(
                value = query,
                onValueChange = {
                    query = it
                    // The matches are shown from the first one on, whichever task was at the top.
                    listState.requestScrollToItem(0)
                },
                placeholder = { Text(stringResource(Res.string.search_ellipsis)) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            )
            if (filtered.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        if (tasks.isEmpty()) stringResource(Res.string.no_completed_tasks) else stringResource(Res.string.no_matches),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 14.sp,
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .scrollEdges(listState),
                    contentPadding = PaddingValues(top = 6.dp, bottom = navBottom + 18.dp),
                ) {
                    items(hierarchy.entries, key = { it.identityKey }, contentType = { "task" }) { entry ->
                        val task = entry.task
                        AnimatedTaskHierarchyEntry(entry) {
                            TaskRow(
                                task = task,
                                taskColorMode = taskColorMode,
                                onTaskStatusChanged = onTaskStatusChanged,
                                prominent = true,
                                hierarchyDepth = entry.depth,
                                hierarchyContinuationLevels = entry.continuationLevels,
                                hierarchyLastSibling = entry.lastSibling,
                                hasSubtasks = entry.hasChildren,
                                subtasksExpanded = entry.expanded,
                                onToggleSubtasks = { hierarchy.toggle(task) },
                                outerHorizontalPadding = 16.dp,
                                outerVerticalPadding = 3.dp,
                                onClick = { onTaskClick(task) },
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * The first section of the task list: open tasks whose date has passed, in a tinted card so that
 * they stand out. It is only there while tasks are overdue, and folds in and out. Which day they were
 * set for doesn't matter here, so the days that the list sorted by date has at its side are left out.
 */
@Composable
private fun OverdueTaskSection(
    tasks: List<TaskEntity>,
    taskColorMode: TaskColorMode,
    onTaskStatusChanged: (TaskEntity, String) -> Unit,
    onDetail: (DetailSheet) -> Unit,
) {
    // Keeps the last tasks while the section folds away after the last one was done.
    val lastTasks = remember { arrayOf(tasks) }
    if (tasks.isNotEmpty()) lastTasks[0] = tasks
    val shownTasks = lastTasks[0]
    AnimatedVisibility(
        visible = tasks.isNotEmpty(),
        enter = expandVertically(tween(MotionMedium, easing = MotionEmphasized)) + fadeIn(tween(MotionMedium, easing = MotionStandard)),
        exit = shrinkVertically(tween(MotionMedium, easing = MotionStandardAccelerate)) + fadeOut(tween(MotionShort, easing = MotionStandardAccelerate)),
    ) {
        // A tinted backdrop rather than a clipping surface: pulsing priority cards may grow past it.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, bottom = 14.dp)
                .background(WarmBrown.copy(alpha = OverdueTint), RoundedCornerShape(OverdueCorner))
                .testTag(OverdueTaskSectionTag),
        ) {
            Column(
                modifier = Modifier
                    .animateContentSize(animationSpec = tween(MotionMedium, easing = MotionStandard))
                    .padding(top = 12.dp, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                OverdueTaskHeader(shownTasks.size)
                shownTasks.forEach { task ->
                    key(task.overdueEntryKey()) {
                        OverdueTaskRow(task, taskColorMode, onTaskStatusChanged, onDetail)
                    }
                }
            }
        }
    }
}

/** A long overdue section, its rows one by one and without the animations of their number. Looks the same. */
private fun LazyListScope.longOverdueTaskSection(
    tasks: List<TaskEntity>,
    taskColorMode: TaskColorMode,
    onTaskStatusChanged: (TaskEntity, String) -> Unit,
    onDetail: (DetailSheet) -> Unit,
) {
    item(key = "overdue", contentType = "overdue-header") {
        OverdueTaskPart(
            Modifier.testTag(OverdueTaskSectionTag),
            shape = RoundedCornerShape(topStart = OverdueCorner, topEnd = OverdueCorner),
        ) {
            Column(Modifier.padding(top = 12.dp)) { OverdueTaskHeader(tasks.size) }
        }
    }
    itemsIndexed(
        tasks,
        key = { _, task -> "overdue-${task.overdueEntryKey()}" },
        contentType = { _, _ -> "overdue-task" },
    ) { index, task ->
        val last = index == tasks.lastIndex
        OverdueTaskPart(
            Modifier
                .zIndex(taskPriorityLayerZ(task, PriorityAnimationsEnabled))
                .padding(bottom = if (last) 14.dp else 0.dp),
            shape = if (last) RoundedCornerShape(bottomStart = OverdueCorner, bottomEnd = OverdueCorner) else RectangleShape,
        ) {
            Box(Modifier.padding(top = 2.dp, bottom = if (last) 8.dp else 0.dp)) {
                OverdueTaskRow(task, taskColorMode, onTaskStatusChanged, onDetail)
            }
        }
    }
}

@Composable
private fun OverdueTaskPart(modifier: Modifier, shape: Shape, content: @Composable () -> Unit) {
    Box(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .background(WarmBrown.copy(alpha = OverdueTint), shape),
    ) { content() }
}

@Composable
private fun OverdueTaskHeader(count: Int) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Default.Schedule, contentDescription = null, tint = WarmBrown, modifier = Modifier.size(20.dp))
        Text(
            stringResource(Res.string.overdue),
            color = WarmInk,
            fontSize = 16.sp,
            lineHeight = 20.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f),
        )
        Surface(shape = RoundedCornerShape(999.dp), color = WarmBrown) {
            Text(
                count.toString(),
                color = accentContainerContentColor(),
                fontSize = 12.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
            )
        }
    }
}

@Composable
private fun OverdueTaskRow(
    task: TaskEntity,
    taskColorMode: TaskColorMode,
    onTaskStatusChanged: (TaskEntity, String) -> Unit,
    onDetail: (DetailSheet) -> Unit,
) {
    ScheduledTaskRow(
        task = task,
        showDateColumn = false,
        showDate = false,
        date = null,
        taskColorMode = taskColorMode,
        onTaskStatusChanged = onTaskStatusChanged,
        onClick = { onDetail(DetailSheet.Task(task)) },
    )
}

/** Up to this many, the overdue tasks are one item of the list, so that the section can animate as a whole. */
private const val OverdueTasksInOnePiece = 16
private const val OverdueTint = 0.12f
private val OverdueCorner = 20.dp

const val OverdueTaskSectionTag = "overdue-task-section"

@Composable
private fun TaskInboxSectionHeader(
    title: String,
    count: Int,
    actionLabel: String? = null,
    actionIcon: ImageVector? = null,
    onActionClick: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 18.dp, end = 18.dp, top = 10.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = WarmBrown,
            ) {
                Text(
                    count.toString(),
                    color = accentContainerContentColor(),
                    fontSize = 11.sp,
                    lineHeight = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
            Text(
                title,
                color = WarmInk,
                fontSize = 14.sp,
                lineHeight = 17.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (actionLabel != null && onActionClick != null) {
                val sortShape = RoundedCornerShape(999.dp)
                Surface(
                    modifier = Modifier
                        .width(118.dp)
                        .animateContentSize(animationSpec = tween(MotionMedium, easing = MotionStandard))
                        .clip(sortShape)
                        .desktopTooltip(stringResource(Res.string.tasks_widget_sort))
                        .clickable(onClick = onActionClick),
                    shape = sortShape,
                    color = WarmBrown,
                    border = null,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        if (actionIcon != null) {
                            Icon(actionIcon, contentDescription = null, tint = accentContainerContentColor(), modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(7.dp))
                        }
                        AnimatedContent(
                            targetState = actionLabel,
                            transitionSpec = { fadeIn(tween(MotionShort)) togetherWith fadeOut(tween(MotionShort)) },
                            label = "taskSortLabel",
                        ) { label ->
                            Text(
                                label,
                                color = accentContainerContentColor(),
                                fontSize = 12.sp,
                                lineHeight = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ScheduledTaskRow(
    task: TaskEntity,
    showDateColumn: Boolean,
    showDate: Boolean,
    date: LocalDate?,
    taskColorMode: TaskColorMode,
    onTaskStatusChanged: (TaskEntity, String) -> Unit,
    hierarchyDepth: Int = 0,
    hierarchyContinuationLevels: Set<Int> = emptySet(),
    hierarchyLastSibling: Boolean = true,
    hasSubtasks: Boolean = false,
    subtasksExpanded: Boolean = true,
    onToggleSubtasks: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(0.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Spacer(Modifier.width(16.dp))
        AnimatedVisibility(
            visible = showDateColumn,
            enter = slideInHorizontally(animationSpec = tween(MotionMedium, easing = MotionStandard)) { -it } +
                expandHorizontally(animationSpec = tween(MotionMedium, easing = MotionStandard), expandFrom = Alignment.Start) +
                fadeIn(animationSpec = tween(MotionShort, easing = MotionStandard)),
            exit = slideOutHorizontally(animationSpec = tween(MotionShort, easing = MotionStandardAccelerate)) { -it } +
                shrinkHorizontally(animationSpec = tween(MotionShort, easing = MotionStandardAccelerate), shrinkTowards = Alignment.Start) +
                fadeOut(animationSpec = tween(MotionShort, easing = MotionStandardAccelerate)),
        ) {
            MiniTaskDateColumn(
                date = date,
                visible = showDate,
                modifier = Modifier.padding(top = 7.dp),
            )
        }
        val rowHorizontalPadding by animateDpAsState(
            targetValue = 2.dp,
            animationSpec = tween(MotionMedium, easing = MotionStandard),
            label = "scheduledTaskRowHorizontalPadding",
        )
        val rowVerticalPadding by animateDpAsState(
            targetValue = 3.dp,
            animationSpec = tween(MotionMedium, easing = MotionStandard),
            label = "scheduledTaskRowVerticalPadding",
        )
        TaskRow(
            task = task,
            taskColorMode = taskColorMode,
            onTaskStatusChanged = onTaskStatusChanged,
            prominent = true,
            hierarchyDepth = hierarchyDepth,
            hierarchyContinuationLevels = hierarchyContinuationLevels,
            hierarchyLastSibling = hierarchyLastSibling,
            hasSubtasks = hasSubtasks,
            subtasksExpanded = subtasksExpanded,
            onToggleSubtasks = onToggleSubtasks,
            modifier = Modifier.weight(1f),
            outerHorizontalPadding = rowHorizontalPadding,
            outerVerticalPadding = rowVerticalPadding,
            onClick = onClick,
        )
        Spacer(Modifier.width(16.dp))
    }
}

@Composable
private fun MiniTaskDateColumn(date: LocalDate?, visible: Boolean, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.width(30.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (visible) {
            if (date == null) {
                Text(stringResource(Res.string.no_date_short_top), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 9.sp, lineHeight = 11.sp, fontWeight = FontWeight.SemiBold)
                Text(stringResource(Res.string.no_date_short_bottom), color = WarmInk, fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.SemiBold)
            } else {
                Text(
                    date.format(DateTimeFormatter.ofPattern("MMM", LocalAppLocale.current)).replace(".", ""),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 9.sp,
                    lineHeight = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    date.dayOfMonth.toString(),
                    color = WarmInk,
                    fontSize = 17.sp,
                    lineHeight = 19.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun EventRow(event: EventEntity, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.fillMaxWidth().itemContextMenu(event),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(Color(event.displayColor())))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(event.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                Text(event.localizedTimeLabel(), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun TaskRow(
    task: TaskEntity,
    taskColorMode: TaskColorMode,
    onTaskStatusChanged: (TaskEntity, String) -> Unit,
    prominent: Boolean = false,
    hierarchyDepth: Int = 0,
    hierarchyContinuationLevels: Set<Int> = emptySet(),
    hierarchyLastSibling: Boolean = true,
    hasSubtasks: Boolean = false,
    subtasksExpanded: Boolean = true,
    onToggleSubtasks: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    outerHorizontalPadding: Dp? = null,
    outerVerticalPadding: Dp? = null,
    connectorStemInset: Dp? = null,
    fixedCardHeight: Dp? = null,
    fadeTextAtBottom: Boolean = false,
    priorityMotionEnabled: Boolean = true,
    detailMorphKey: String? = null,
    detailMorphFromHeader: Boolean = false,
    statusToggleEnabled: Boolean = true,
    onClick: () -> Unit,
) {
    val hierarchyLineColor = TaskHierarchyLine
    val detailMorphProgress = if (detailMorphFromHeader) rememberTaskDetailMorphProgress() else 1f
    val subtaskArrowRotation by animateFloatAsState(
        targetValue = if (subtasksExpanded) 0f else -90f,
        animationSpec = tween(MotionMedium, easing = MotionStandard),
        label = "subtaskArrowRotation",
    )
    var lastCompleted by remember(task.resourceHref) { mutableStateOf(task.isCompleted) }
    var burstKey by remember(task.resourceHref) { mutableStateOf(0) }
    LaunchedEffect(task.isCompleted) {
        if (task.isCompleted && !lastCompleted) burstKey++
        lastCompleted = task.isCompleted
    }
    val inactive = task.isInactive()
    val textDecoration = task.cardTextDecoration()
    val taskAlpha by animateFloatAsState(
        targetValue = if (inactive) 0.62f else 1f,
        animationSpec = tween(MotionMedium, easing = MotionStandard),
        label = "taskRowAlpha",
    )
    val cardColor = Color(task.displayColor(taskColorMode))
    val renderedCardColor by animateColorAsState(
        targetValue = if (inactive) {
            cardColor.blendWith(MaterialTheme.colorScheme.background, 0.48f).copy(alpha = 1f)
        } else {
            cardColor.copy(alpha = 1f)
        },
        animationSpec = tween(MotionMedium, easing = MotionStandard),
        label = "taskRowCardColor",
    )
    val baseContentColor = if (renderedCardColor.isDark()) Color.White else Color(0xFF1C1A18)
    val contentColor = baseContentColor.copy(alpha = taskAlpha)
    val pendingAlpha = pendingDeleteAlpha(task)
    val motionPadding = outerHorizontalPadding ?: if (prominent) 16.dp else 0.dp
    val verticalMotionPadding = outerVerticalPadding ?: if (prominent) 5.dp else 0.dp
    val hierarchyExitProgress = LocalTaskHierarchyExitProgress.current.coerceIn(0f, 1f)
    val renderedVerticalMotionPadding = verticalMotionPadding * (1f - hierarchyExitProgress)
    val hierarchyConnectorProgress = if (hierarchyExitProgress <= 0f) {
        1f
    } else {
        1f - phasedProgress(hierarchyExitProgress, 0f, 0.72f)
    }
    val hierarchyExitCardAlpha = if (hierarchyExitProgress < 0.82f) {
        1f
    } else {
        1f - phasedProgress(hierarchyExitProgress, 0.82f, 1f)
    }
    val cardRadius = if (prominent) 14.dp else 8.dp
    val renderedCardRadius = rememberTaskDetailMorphCornerRadius(
        enabled = detailMorphKey != null,
        ownRadius = cardRadius,
        counterpartRadius = 18.dp,
    )
    val resolvedConnectorStemInset = connectorStemInset ?: (motionPadding + TaskHierarchyStemInset)
    val parentTailTarget = if (hasSubtasks && subtasksExpanded) 1f else 0f
    val parentTailProgress by animateFloatAsState(
        targetValue = parentTailTarget,
        animationSpec = tween(
            durationMillis = if (parentTailTarget == 0f) MotionShort else MotionMedium,
            easing = if (parentTailTarget == 0f) MotionStandardAccelerate else MotionEmphasized,
        ),
        label = "taskHierarchyParentTailProgress",
    )
    val priorityMotionTask = task.takeIf { priorityMotionEnabled }
    val titleFontSize = if (detailMorphFromHeader) lerpFloat(22f, 13f, detailMorphProgress).sp else if (prominent) 13.sp else 14.sp
    val titleLineHeight = if (detailMorphFromHeader) lerpFloat(26f, 16f, detailMorphProgress).sp else if (prominent) 16.sp else 17.sp
    val subtitleFontSize = if (detailMorphFromHeader) lerpFloat(12f, 11f, detailMorphProgress).sp else if (prominent) 11.sp else 12.sp
    val subtitleLineHeight = if (detailMorphFromHeader) lerpFloat(14f, 14f, detailMorphProgress).sp else if (prominent) 14.sp else 15.sp
    val checkboxBoxSize = if (detailMorphFromHeader) lerpFloat(42f, 30f, detailMorphProgress).dp else if (prominent) 30.dp else 40.dp
    val checkboxIconSize = if (detailMorphFromHeader) lerpFloat(28f, 20f, detailMorphProgress).dp else if (prominent) 20.dp else 24.dp
    val cardContentHorizontalPadding = if (detailMorphFromHeader) lerpFloat(14f, 9f, detailMorphProgress).dp else if (prominent) 9.dp else 12.dp
    val cardContentTopPadding = if (detailMorphFromHeader) lerpFloat(12f, 7f, detailMorphProgress).dp else if (prominent) 7.dp else 10.dp
    val cardContentBottomPadding = when {
        detailMorphFromHeader -> lerpFloat(12f, if (fadeTextAtBottom) 0f else 7f, detailMorphProgress).dp
        fadeTextAtBottom -> 0.dp
        prominent -> 7.dp
        else -> 10.dp
    }
    val checkboxTextSpacing = if (detailMorphFromHeader) lerpFloat(10f, 6f, detailMorphProgress).dp else if (prominent) 6.dp else 8.dp
    val titleFontWeight = if (detailMorphFromHeader) {
        FontWeight(lerpFloat(600f, 500f, detailMorphProgress).roundToInt())
    } else if (prominent) {
        FontWeight.Medium
    } else {
        FontWeight.Normal
    }
    val subtitleText = if (detailMorphFromHeader && detailMorphProgress < 0.48f) {
        stringResource(if (task.isCompleted) Res.string.completed_task else Res.string.task)
    } else {
        task.localizedTaskTimeLabel()
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .zIndex(
                taskHierarchyLayerZ(hierarchyDepth) +
                    (priorityMotionTask?.let { taskPriorityLayerZ(it, PriorityAnimationsEnabled) } ?: 0f),
            ),
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .zIndex(0f)
                .taskHierarchyConnector(
                    depth = hierarchyDepth,
                    continuationLevels = hierarchyContinuationLevels,
                    lastSibling = hierarchyLastSibling,
                    branchEndInset = motionPadding,
                    stemInset = resolvedConnectorStemInset,
                    progress = hierarchyConnectorProgress,
                    lineColor = hierarchyLineColor,
                )
                .taskHierarchyParentTail(
                    depth = hierarchyDepth,
                    stemInset = resolvedConnectorStemInset,
                    verticalPadding = renderedVerticalMotionPadding,
                    progress = parentTailProgress,
                    lineColor = hierarchyLineColor,
                ),
        )
        Card(
            onClick = onClick,
            shape = RoundedCornerShape(renderedCardRadius),
            colors = CardDefaults.cardColors(containerColor = renderedCardColor),
            modifier = Modifier
                .padding(start = (hierarchyDepth * 18).dp)
                .padding(horizontal = motionPadding, vertical = renderedVerticalMotionPadding)
                .fillMaxWidth()
                .then(fixedCardHeight?.let { Modifier.height(it) } ?: Modifier)
                .then(detailMorphKey?.let { Modifier.taskDetailMorph(it, renderedCardRadius) } ?: Modifier)
                .zIndex(1f)
                .alpha(pendingAlpha * hierarchyExitCardAlpha)
                .taskPriorityMotion(if (inactive || !priorityMotionEnabled) null else task.priority, cardColor)
                .itemContextMenu(task),
        ) {
            Box(Modifier.fillMaxWidth()) {
                if (task.isChristmasSupport) WinterDecoration(Modifier.matchParentSize())
                TaskCardCompletionBurst(burstKey, color = contentColor, modifier = Modifier.matchParentSize())
                Row(
                    Modifier
                        .then(if (fixedCardHeight != null) Modifier.fillMaxSize() else Modifier)
                        .padding(horizontal = cardContentHorizontalPadding)
                        .padding(
                            top = cardContentTopPadding,
                            bottom = cardContentBottomPadding,
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TaskStatusCheckbox(
                        status = task.effectiveStatus(),
                        tint = contentColor,
                        onStatusChange = { onTaskStatusChanged(task, it) },
                        boxSize = checkboxBoxSize,
                        iconSize = checkboxIconSize,
                        enabled = statusToggleEnabled,
                        title = task.title,
                    )
                    Spacer(Modifier.width(checkboxTextSpacing))
                    if (subtitleText.isBlank()) PriorityLabel(task, contentColor)
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .then(
                                if (fadeTextAtBottom) {
                                    Modifier
                                        .fillMaxHeight()
                                        .then(rememberBottomEdgeFade(10.dp))
                                } else {
                                    Modifier
                                },
                            ),
                        verticalArrangement = Arrangement.spacedBy(1.dp),
                    ) {
                        if (fadeTextAtBottom) {
                            FadingTimedText(
                                text = task.title,
                                color = contentColor,
                                fontSize = titleFontSize,
                                lineHeight = titleLineHeight,
                                fontWeight = titleFontWeight,
                                maxLines = if (prominent) 2 else 1,
                                textDecoration = textDecoration,
                            )
                            AnimatedContent(
                                targetState = subtitleText,
                                transitionSpec = {
                                    fadeIn(tween(110, easing = MotionStandard)) togetherWith
                                        fadeOut(tween(110, easing = MotionStandardAccelerate))
                                },
                                label = "taskRowMorphSubtitle",
                            ) { text ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (text.isNotBlank()) PriorityLabel(task, contentColor)
                                    FadingTimedText(
                                        text = text,
                                        color = contentColor.copy(alpha = 0.74f),
                                        fontSize = subtitleFontSize,
                                        lineHeight = subtitleLineHeight,
                                        textDecoration = textDecoration,
                                    )
                                }
                            }
                        } else {
                            Text(
                                task.title,
                                maxLines = if (prominent) 2 else 1,
                                overflow = TextOverflow.Ellipsis,
                                color = contentColor,
                                fontSize = titleFontSize,
                                lineHeight = titleLineHeight,
                                fontWeight = titleFontWeight,
                                textDecoration = textDecoration,
                            )
                            AnimatedContent(
                                targetState = subtitleText,
                                transitionSpec = {
                                    fadeIn(tween(110, easing = MotionStandard)) togetherWith
                                        fadeOut(tween(110, easing = MotionStandardAccelerate))
                                },
                                label = "taskRowMorphSubtitle",
                            ) { text ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (text.isNotBlank()) PriorityLabel(task, contentColor)
                                    Text(
                                        text,
                                        color = contentColor.copy(alpha = 0.74f),
                                        fontSize = subtitleFontSize,
                                        lineHeight = subtitleLineHeight,
                                        textDecoration = textDecoration,
                                    )
                                }
                            }
                        }
                    }
                    if (detailMorphFromHeader) {
                        val targetActionWidth = if (hasSubtasks && onToggleSubtasks != null) 30f else 0f
                        val actionWidth = lerpFloat(96f, targetActionWidth, detailMorphProgress).dp
                        Box(
                            modifier = Modifier
                                .width(actionWidth)
                                .height(42.dp),
                            contentAlignment = Alignment.CenterEnd,
                        ) {
                            Row(
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .alpha(1f - phasedProgress(detailMorphProgress, 0.08f, 0.62f)),
                            ) {
                                Icon(
                                    Icons.Default.Edit,
                                    contentDescription = null,
                                    tint = contentColor,
                                    modifier = Modifier.size(24.dp),
                                )
                                Spacer(Modifier.width(24.dp))
                                Icon(
                                    Icons.Default.MoreVert,
                                    contentDescription = null,
                                    tint = contentColor,
                                    modifier = Modifier.size(24.dp),
                                )
                            }
                            if (hasSubtasks && onToggleSubtasks != null) {
                                IconButton(
                                    onClick = onToggleSubtasks,
                                    modifier = Modifier
                                        .size(30.dp)
                                        .alpha(phasedProgress(detailMorphProgress, 0.42f, 0.88f)),
                                ) {
                                    Icon(
                                        Icons.Default.KeyboardArrowDown,
                                        contentDescription = stringResource(
                                            if (subtasksExpanded) Res.string.collapse_subtasks else Res.string.expand_subtasks,
                                        ),
                                        tint = contentColor,
                                        modifier = Modifier
                                            .size(20.dp)
                                            .graphicsLayer { rotationZ = subtaskArrowRotation },
                                    )
                                }
                            }
                        }
                    } else if (hasSubtasks && onToggleSubtasks != null) {
                        IconButton(
                            onClick = onToggleSubtasks,
                            modifier = Modifier.size(if (prominent) 30.dp else 36.dp)
                                .desktopTooltip(stringResource(if (subtasksExpanded) Res.string.collapse_subtasks else Res.string.expand_subtasks)),
                        ) {
                            Icon(
                                Icons.Default.KeyboardArrowDown,
                                contentDescription = stringResource(
                                    if (subtasksExpanded) Res.string.collapse_subtasks else Res.string.expand_subtasks,
                                ),
                                tint = contentColor,
                                modifier = Modifier
                                    .size(20.dp)
                                    .graphicsLayer { rotationZ = subtaskArrowRotation },
                            )
                        }
                    }
                }
                PendingMutationBadge(
                    task = task,
                    modifier = Modifier.align(Alignment.TopEnd).offset(x = 2.dp, y = (-2).dp),
                )
            }
        }
    }
}
