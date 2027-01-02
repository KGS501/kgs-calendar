@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package com.kgs.calendar.ui

import com.kgs.calendar.ui.platform.PlatformFeatures
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import com.kgs.calendar.ui.fadingScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Label
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Notes
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Percent
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import com.kgs.calendar.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.Role
import com.kgs.calendar.ui.components.GripHandleIcon
import com.kgs.calendar.ui.sources.shownName
import com.kgs.calendar.ui.sources.displayName
import com.kgs.calendar.ui.sources.groupOf
import com.kgs.calendar.domain.source.CalendarSourceGroup
import com.kgs.calendar.domain.source.isReadOnlyCollection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.input.key.key
import androidx.compose.ui.zIndex
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.Dp
import com.kgs.calendar.ui.res.Res
import com.kgs.calendar.data.local.entity.AccountEntity
import com.kgs.calendar.data.local.entity.CollectionEntity
import com.kgs.calendar.data.settings.AppThemeMode
import kotlinx.coroutines.flow.map
import kotlin.math.max
import kotlin.math.roundToInt

@Composable
fun CollectionSelectionDialog(
    title: String,
    selectedHref: String?,
    collections: List<CollectionEntity>,
    hiddenCollectionHrefs: Set<String> = emptySet(),
    onSelected: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    KgsAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            DialogChoiceGroup(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .fadingScroll(rememberScrollState()),
            ) {
                DialogChoiceRow(label = appString(Res.string.automatic), selected = selectedHref == null, onClick = { onSelected(null) })
                collections.forEach { collection ->
                    val hidden = collection.href in hiddenCollectionHrefs
                    DialogChoiceRow(
                        label = collection.displayName,
                        subtitle = if (hidden) appString(Res.string.calendar_hidden) else collection.localizedKindLabel(),
                        subtitleColor = if (hidden) SyncPendingOrange else MaterialTheme.colorScheme.onSurfaceVariant,
                        selected = selectedHref == collection.href,
                        leading = { Box(Modifier.size(14.dp).clip(CircleShape).background(Color(collection.color))) },
                        onClick = { onSelected(collection.href) },
                    )
                }
            }
        },
        confirmButton = { DialogDismissButton(appString(Res.string.close), onClick = onDismiss) },
    )
}

enum class DurationUnit(val label: String, val minutes: Int) {
    Minutes("Minutes", 1),
    Hours("Hours", 60),
}

private enum class EventDurationChoice {
    ThirtyMinutes,
    OneHour,
    Custom,
}

/** The app themes as tiles with their colors; the selected one is filled with the accent. */
@Composable
fun ThemeSwatchPicker(
    selected: AppThemeMode,
    onSelected: (AppThemeMode) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(settingsControlColor())
            .padding(horizontal = 12.dp, vertical = 12.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            AppThemeMode.entries.filter { it != AppThemeMode.SystemDynamic || PlatformFeatures.systemColors }.forEach { mode ->
                ThemeSwatch(
                    label = mode.localizedLabel(),
                    colors = mode.themePreviewColors(scheme),
                    selected = selected == mode,
                    onClick = { onSelected(mode) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun ThemeSwatch(
    label: String,
    colors: List<Color>,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val container = if (selected) WarmPeach else Color.Transparent
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(container)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(CircleShape)
                .background(colors.getOrElse(1) { Color.LightGray }),
            contentAlignment = Alignment.Center,
        ) {
            // The main color as a large dot, the accent as a small one beside it.
            Box(Modifier.size(30.dp).clip(CircleShape).background(colors.first()))
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 6.dp, bottom = 6.dp)
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(colors.getOrElse(3) { colors.first() }),
            )
            if (selected) {
                Icon(Icons.Default.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
            }
        }
        Text(
            label,
            color = WarmInk,
            fontSize = 12.sp,
            lineHeight = 15.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
fun AppThemeMode.themePreviewColors(currentScheme: androidx.compose.material3.ColorScheme): List<Color> = when (this) {
    AppThemeMode.KgsBlue -> listOf(Color(0xFF2563A8), Color(0xFFDCEBFF), Color.White, Color(0xFF4FA7BD))
    AppThemeMode.KgsWarm -> listOf(Color(0xFF9E572B), Color(0xFFFBE9E2), Color.White, Color(0xFF56B0A2))
    AppThemeMode.KgsFresh -> listOf(Color(0xFF0E7C66), Color(0xFFDDF2EC), Color.White, Color(0xFFE29D3E))
    AppThemeMode.SystemDynamic -> listOf(currentScheme.primary, currentScheme.background, currentScheme.surface, currentScheme.tertiary)
}

@Composable
fun EventDurationDialog(
    currentMinutes: Int,
    onSelected: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val initialChoice = remember(currentMinutes) {
        when (currentMinutes) {
            30 -> EventDurationChoice.ThirtyMinutes
            60 -> EventDurationChoice.OneHour
            else -> EventDurationChoice.Custom
        }
    }
    var choice by remember(currentMinutes) { mutableStateOf(initialChoice) }
    val initialUnit = remember(currentMinutes) {
        if (currentMinutes >= 60 && currentMinutes % 60 == 0) DurationUnit.Hours else DurationUnit.Minutes
    }
    var unit by remember(currentMinutes) { mutableStateOf(initialUnit) }
    var amountText by remember(currentMinutes) {
        mutableStateOf((if (initialUnit == DurationUnit.Hours) currentMinutes / 60 else currentMinutes).coerceAtLeast(1).toString())
    }
    val minuteDurationLabel = DurationUnit.Minutes.localizedLabel()
    val hourDurationLabel = DurationUnit.Hours.localizedLabel()
    val durationUnitLabels = listOf(
        DurationUnit.Minutes to minuteDurationLabel,
        DurationUnit.Hours to hourDurationLabel,
    )
    ModalEditorDialog(title = appString(Res.string.default_event_duration), onDismiss = onDismiss) {
        DialogChoiceGroup {
        PresetListRow(
            label = appString(Res.string.thirty_min),
            selected = choice == EventDurationChoice.ThirtyMinutes,
            onClick = { choice = EventDurationChoice.ThirtyMinutes },
        )
        PresetListRow(
            label = appString(Res.string.one_hour),
            selected = choice == EventDurationChoice.OneHour,
            onClick = { choice = EventDurationChoice.OneHour },
        )
        PresetListRow(
            label = appString(Res.string.custom_duration),
            selected = choice == EventDurationChoice.Custom,
            onClick = { choice = EventDurationChoice.Custom },
        )
        }
        AnimatedVisibility(visible = choice == EventDurationChoice.Custom) {
            NumberUnitRow(
                amount = amountText,
                onAmountChange = {
                    amountText = it
                    choice = EventDurationChoice.Custom
                },
                unitLabel = durationUnitLabels.firstOrNull { it.first == unit }?.second ?: minuteDurationLabel,
                onUnitSelected = { label ->
                    durationUnitLabels.firstOrNull { it.second == label }?.let { selectedUnit ->
                        unit = selectedUnit.first
                        choice = EventDurationChoice.Custom
                    }
                },
                unitOptions = durationUnitLabels.map { it.second },
                label = appString(Res.string.duration),
            )
        }
        DialogActions(
            onDismiss = onDismiss,
            onSave = {
                val minutes = when (choice) {
                    EventDurationChoice.ThirtyMinutes -> 30
                    EventDurationChoice.OneHour -> 60
                    EventDurationChoice.Custom -> (amountText.toIntOrNull() ?: 1).coerceAtLeast(1) * unit.minutes
                }
                onSelected(minutes.coerceIn(5, 24 * 60))
            },
            saveEnabled = choice != EventDurationChoice.Custom || amountText.toIntOrNull() != null,
        )
    }
}

@Composable
fun FieldOrderList(
    fields: List<String>,
    onChanged: (List<String>) -> Unit,
) {
    var ordered by remember { mutableStateOf(fields) }
    LaunchedEffect(fields) {
        if (fields != ordered) ordered = fields
    }
    val density = LocalDensity.current
    val rowHeightDp = ReorderRowHeight
    val spacingDp = ReorderRowGap
    val stepPx = with(density) { (rowHeightDp + spacingDp).toPx() }
    var draggingIndex by remember { mutableStateOf<Int?>(null) }
    var dragOffsetPx by remember { mutableFloatStateOf(0f) }
    val targetIndex = draggingIndex?.let { start ->
        (start + (dragOffsetPx / stepPx).roundToInt()).coerceIn(0, ordered.lastIndex)
    }
    val autoScroll = rememberReorderAutoScrollState(rowHeightDp)
    ReorderAutoScroll(
        dragging = draggingIndex != null,
        rowBounds = { autoScroll.draggedRowBounds(dragOffsetPx) },
        onScrolled = { scrolled ->
            dragOffsetPx += scrolled
            autoScroll.scrolledPx += scrolled
        },
    )

    // Nothing here may clip: a lifted row's shadow reaches past the list's edges.
    Column(
        verticalArrangement = Arrangement.spacedBy(spacingDp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        ordered.forEachIndexed { index, field ->
            key(field) {
                val isDragging = index == draggingIndex
                val displacement = when {
                    isDragging || draggingIndex == null || targetIndex == null -> 0f
                    draggingIndex!! < targetIndex!! && index > draggingIndex!! && index <= targetIndex!! -> -stepPx
                    draggingIndex!! > targetIndex!! && index < draggingIndex!! && index >= targetIndex!! -> stepPx
                    else -> 0f
                }
                val animatedDisplacement by animateFloatAsState(
                    targetValue = displacement,
                    animationSpec = if (draggingIndex == null) snap() else tween(MotionMedium, easing = MotionStandard),
                    label = "fieldOrderShift",
                )
                Box(
                    modifier = Modifier
                        .onGloballyPositioned { autoScroll.rowTops[field] = it.positionInWindow().y }
                        .reorderLift(isDragging) { if (isDragging) dragOffsetPx else animatedDisplacement }
                        .fillMaxWidth()
                        .height(rowHeightDp)
                        .background(settingsControlColor()),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(start = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SettingsIconBadge(field.settingsFieldIcon())
                        Spacer(Modifier.width(16.dp))
                        Text(
                            field.localizedSettingsFieldLabel(),
                            color = WarmInk,
                            fontSize = 16.sp,
                            lineHeight = 21.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .width(56.dp)
                                .pointerInput(field, index) {
                                    detectDragGestures(
                                        onDragStart = {
                                            draggingIndex = index
                                            dragOffsetPx = 0f
                                            autoScroll.start(field)
                                        },
                                        onDrag = { change, dragAmount ->
                                            change.consume()
                                            dragOffsetPx += dragAmount.y
                                        },
                                        onDragEnd = {
                                            val start = draggingIndex
                                            if (start != null) {
                                                val end = (start + (dragOffsetPx / stepPx).roundToInt()).coerceIn(0, ordered.lastIndex)
                                                if (start != end) {
                                                    val mutable = ordered.toMutableList()
                                                    val moved = mutable.removeAt(start)
                                                    mutable.add(end, moved)
                                                    ordered = mutable
                                                    onChanged(mutable)
                                                }
                                            }
                                            draggingIndex = null
                                            dragOffsetPx = 0f
                                        },
                                        onDragCancel = {
                                            draggingIndex = null
                                            dragOffsetPx = 0f
                                        },
                                    )
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(GripHandleIcon, contentDescription = stringResource(Res.string.move), tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(24.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun String.localizedSettingsFieldLabel(): String = when (this) {
    "time" -> stringResource(Res.string.field_time)
    "status" -> stringResource(Res.string.field_status)
    "location" -> stringResource(Res.string.field_location)
    "reminders" -> stringResource(Res.string.field_reminders)
    "notes" -> stringResource(Res.string.field_notes)
    "categories" -> stringResource(Res.string.field_categories)
    "tags" -> stringResource(Res.string.field_categories)
    "color" -> stringResource(Res.string.field_color)
    "participants" -> stringResource(Res.string.field_participants)
    "recurrence" -> stringResource(Res.string.field_recurrence)
    "url" -> stringResource(Res.string.field_url)
    "priority" -> stringResource(Res.string.field_priority)
    "progress" -> stringResource(Res.string.field_progress)
    else -> replaceFirstChar { it.titlecase() }
}

private fun String.settingsFieldIcon(): ImageVector = when (this) {
    "time" -> Icons.Default.AccessTime
    "status" -> Icons.Default.CheckCircle
    "location" -> Icons.Default.LocationOn
    "reminders" -> Icons.Default.Notifications
    "notes" -> Icons.Default.Notes
    "categories" -> Icons.Default.Label
    "tags" -> Icons.Default.Label
    "color" -> Icons.Default.Palette
    "participants" -> Icons.Default.PersonAdd
    "recurrence" -> Icons.Default.Repeat
    "url" -> Icons.Default.Link
    "priority" -> Icons.Default.Flag
    "progress" -> Icons.Default.Percent
    else -> Icons.Default.Edit
}

private val ReorderRowHeight = 64.dp
private val ReorderRowGap = 8.dp
private val ReorderCardShape = RoundedCornerShape(20.dp)

/**
 * Where the rows of a reorder list are in the window, so [ReorderAutoScroll] knows where the
 * dragged row is: its top when the drag started, moved by the finger. The drag offset also holds
 * what the page scrolled ([scrolledPx]), which moved the row along with the page.
 */
private class ReorderAutoScrollState(private val rowHeightPx: Float) {
    val rowTops = mutableMapOf<String, Float>()
    var scrolledPx = 0f
    private var startTop = 0f

    fun start(key: String) {
        startTop = rowTops[key] ?: 0f
        scrolledPx = 0f
    }

    fun draggedRowBounds(dragOffsetPx: Float): Rect {
        val top = startTop + dragOffsetPx - scrolledPx
        return Rect(0f, top, 0f, top + rowHeightPx)
    }
}

@Composable
private fun rememberReorderAutoScrollState(rowHeight: Dp): ReorderAutoScrollState {
    val rowHeightPx = with(LocalDensity.current) { rowHeight.toPx() }
    return remember(rowHeightPx) { ReorderAutoScrollState(rowHeightPx) }
}

/**
 * Each row of a reorderable list is its own rounded card. While dragged it follows the finger
 * in front of the others, grows slightly and casts a shadow that fades in and out.
 */
@Composable
internal fun Modifier.reorderLift(
    isDragging: Boolean,
    shape: androidx.compose.ui.graphics.Shape = ReorderCardShape,
    anchorTop: Boolean = false,
    translation: () -> Float,
): Modifier {
    val elevation by animateDpAsState(
        targetValue = if (isDragging) 12.dp else 0.dp,
        animationSpec = tween(MotionMedium, easing = MotionStandard),
        label = "reorderLiftElevation",
    )
    val scale by animateFloatAsState(
        targetValue = if (isDragging) 1.03f else 1f,
        animationSpec = tween(MotionMedium, easing = MotionStandard),
        label = "reorderLiftScale",
    )
    return this
        // Stays in front until the shadow has faded after the drop.
        .zIndex(if (isDragging || elevation > 0.dp) 10f else 0f)
        .graphicsLayer {
            translationY = translation()
            // Wide desktop rows have the same inset as phone rows. Limit growth to
            // 4 dp per side and keep the grip at the top as a group collapses.
            val lift = minOf(scale, 1f + 8.dp.toPx() / size.width.coerceAtLeast(1f))
            scaleX = lift
            scaleY = lift
            if (anchorTop) transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f)
            shadowElevation = elevation.toPx()
            this.shape = shape
            clip = true
        }
}
