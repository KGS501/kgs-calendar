package com.kgs.calendar.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.DpOffset
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import com.kgs.calendar.ui.res.KgsDrawables
import com.kgs.calendar.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kgs.calendar.ui.res.Res
import com.kgs.calendar.ui.haptics.rememberSliderStepHaptics
import kotlin.math.roundToInt
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import com.kgs.calendar.ui.res.pluralStringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.platform.testTag

/*
 * Settings are laid out as titled groups of rows. A group is one rounded card; its rows are
 * separated by thin gaps instead of lines. Titles wrap instead of being cut off, and only
 * settings that need it carry a short description under their title.
 */

val SettingsGroupShape = RoundedCornerShape(24.dp)
private val SettingsRowMinHeight = 60.dp
private val SettingsRowGap = 2.dp

/** A titled card of settings rows, with an optional note below it. */
@Composable
fun SettingsGroup(
    modifier: Modifier = Modifier,
    title: String? = null,
    footer: String? = null,
    horizontalPadding: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxWidth().padding(horizontal = horizontalPadding)) {
        if (title != null) {
            Text(
                title,
                color = WarmBrown,
                fontSize = 14.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
            )
        }
        Column(
            modifier = Modifier.fillMaxWidth().clip(SettingsGroupShape),
            verticalArrangement = Arrangement.spacedBy(SettingsRowGap),
            content = content,
        )
        if (footer != null) {
            SettingsFootnote(footer, Modifier.padding(top = 8.dp))
        }
    }
}

/** A short explanation below a group or a form; pro mode leaves it out. */
@Composable
fun SettingsFootnote(text: String, modifier: Modifier = Modifier) {
    if (LocalProMode.current) return
    Text(
        text,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        modifier = modifier.padding(horizontal = 16.dp),
    )
}

/** The row color inside settings groups; a sheet that is itself white provides a tint instead. */
val LocalSettingsRowColor = compositionLocalOf<Color?> { null }

@Composable
fun settingsControlColor(): Color = when {
    // White rows would vanish on a white popup, and the sheet's tint is not the popup's.
    LocalOnPopupSurface.current -> popupFieldColor()
    else -> LocalSettingsRowColor.current
        ?: if (MaterialTheme.colorScheme.background.isDark()) MaterialTheme.colorScheme.surface else Color.White
}

@Composable
fun accentContainerContentColor(): Color =
    if (MaterialTheme.colorScheme.background.isDark()) {
        MaterialTheme.colorScheme.background
    } else {
        if (WarmBrown.isDark()) Color.White else Color(0xFF1C1A18)
    }

/** The background of a row inside a [SettingsGroup]. */
private fun Modifier.settingsRowBackground(color: Color): Modifier = fillMaxWidth().background(color)

/** An icon in its area's muted color on a soft tint of it, so each settings area is recognizable at a glance. */
@Composable
fun SettingsColorBadge(icon: ImageVector, color: Color) {
    val dark = MaterialTheme.colorScheme.background.isDark()
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(color.copy(alpha = if (dark) 0.28f else 0.14f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = if (dark) color.blendWith(Color.White, 0.45f) else color, modifier = Modifier.size(21.dp))
    }
}

/** An icon in a soft accent circle, used in front of navigation rows. */
@Composable
fun SettingsIconBadge(icon: ImageVector, tint: Color = WarmBrown) {
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(CircleShape)
            .background(tint.copy(alpha = if (MaterialTheme.colorScheme.background.isDark()) 0.22f else 0.12f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(21.dp))
    }
}

/**
 * The base settings row: an optional leading icon or picture, a title that wraps, an optional
 * [subtitle] and trailing content. Clickable when [onClick] is set.
 */
@Composable
fun SettingsRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconColor: Color? = null,
    leading: (@Composable () -> Unit)? = null,
    titleColor: Color = WarmInk,
    subtitleColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    enabled: Boolean = true,
    role: Role? = null,
    containerColor: Color = settingsControlColor(),
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .settingsRowBackground(containerColor)
            .then(if (onClick != null) Modifier.clickable(enabled = enabled, role = role, onClick = onClick) else Modifier)
            .heightIn(min = SettingsRowMinHeight)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .alpha(if (enabled) 1f else 0.5f),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        when {
            leading != null -> leading()
            icon != null && iconColor != null -> SettingsColorBadge(icon, iconColor)
            icon != null -> SettingsIconBadge(icon)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = titleColor, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, color = subtitleColor, fontSize = 13.sp, lineHeight = 18.sp)
            }
        }
        trailing?.invoke()
    }
}

/** A color setting: its title and the app's color choices ([ColorChoiceRow]) below it. */
@Composable
fun SettingsColorRow(
    title: String,
    selectedColor: Int?,
    automaticColor: Int,
    onColorSelected: (Int?) -> Unit,
    subtitle: String? = null,
) {
    Column(
        modifier = Modifier
            .settingsRowBackground(settingsControlColor())
            .padding(vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = WarmInk, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp, lineHeight = 18.sp)
            }
        }
        ColorChoiceRow(
            selectedColor = selectedColor,
            automaticColor = automaticColor,
            onColorSelected = onColorSelected,
            contentPadding = PaddingValues(horizontal = 16.dp),
            viewportBleed = 0.dp,
        )
    }
}

/** A row that opens a page; [warning] marks a source that needs attention. */
@Composable
fun SettingsNavRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconColor: Color? = null,
    leading: (@Composable () -> Unit)? = null,
    warning: Boolean = false,
    trailingText: String? = null,
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    // Selected: the section open beside the main page in two-column settings. In dark mode the
    // accent container is light, so the row is tinted instead to keep its light text readable.
    val selectedContainer = if (MaterialTheme.colorScheme.background.isDark()) {
        settingsControlColor().blendWith(WarmBrown, 0.28f)
    } else {
        accentContainerColor()
    }
    // Not the color itself: between light and dark the row has to change at once, like all around it.
    val selection by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = tween(MotionShort, easing = MotionStandard),
        label = "settingsNavRowSelection",
    )
    SettingsRow(
        title = title,
        subtitle = subtitle,
        icon = icon,
        iconColor = iconColor,
        leading = leading,
        modifier = modifier,
        containerColor = lerp(settingsControlColor(), selectedContainer, selection),
        onClick = onClick,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (warning) {
                Icon(
                    Icons.Default.ErrorOutline,
                    contentDescription = stringResource(Res.string.problems),
                    tint = SyncPendingOrange,
                    modifier = Modifier.size(20.dp),
                )
            }
            if (trailingText != null) {
                Text(trailingText, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp, lineHeight = 18.sp)
            }
            Icon(
                Icons.Default.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

/**
 * A source in the source list. The row opens the source's page; its chevron shows or hides the
 * source's [calendars] below it, indented, each opening its own settings. Only the fold-out has a
 * chevron, so a row that opens a page is never mistaken for one that folds.
 */
@Composable
fun SettingsSourceRow(
    title: String,
    subtitle: String?,
    leading: @Composable () -> Unit,
    warning: Boolean,
    calendars: List<SettingsSourceCalendar>,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onOpen: () -> Unit,
    calendarIndent: Dp = 0.dp,
) {
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(MotionMedium, easing = MotionStandard),
        label = "sourceCalendarsChevron",
    )
    Column {
        SettingsRow(title = title, subtitle = subtitle, leading = leading, onClick = onOpen) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                if (warning) {
                    Icon(
                        Icons.Default.ErrorOutline,
                        contentDescription = stringResource(Res.string.problems),
                        tint = SyncPendingOrange,
                        modifier = Modifier.size(20.dp),
                    )
                }
                if (calendars.isNotEmpty()) {
                    val label = stringResource(if (expanded) Res.string.source_calendars_collapse else Res.string.source_calendars_expand)
                    IconButton(onClick = { onExpandedChange(!expanded) }, modifier = Modifier.size(40.dp).desktopTooltip(label)) {
                        Icon(
                            Icons.Default.ExpandMore,
                            contentDescription = label,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(24.dp).rotate(chevronRotation),
                        )
                    }
                }
            }
        }
        AnimatedVisibility(
            visible = expanded && calendars.isNotEmpty(),
            enter = expandVertically(tween(MotionMedium, easing = MotionStandard)) + fadeIn(tween(MotionMedium)),
            exit = shrinkVertically(tween(MotionMedium, easing = MotionStandardAccelerate)) + fadeOut(tween(MotionShort)),
        ) {
            Column(Modifier.padding(top = SettingsRowGap), verticalArrangement = Arrangement.spacedBy(SettingsRowGap)) {
                calendars.forEach { calendar ->
                    SettingsRow(
                        title = calendar.name,
                        subtitle = calendar.subtitle,
                        titleColor = WarmInk.copy(alpha = if (calendar.dimmed) 0.6f else 1f),
                        leading = { Box(Modifier.padding(start = calendarIndent + 8.dp)) { calendar.avatar() } },
                        onClick = calendar.onClick,
                        trailing = if (calendar.warning) {
                            {
                                Icon(
                                    Icons.Default.ErrorOutline,
                                    contentDescription = stringResource(Res.string.problems),
                                    tint = SyncPendingOrange,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        } else {
                            null
                        },
                    )
                }
            }
        }
    }
}

/** A calendar shown under its source in [SettingsSourceRow]; [avatar] is the picture of its group. */
class SettingsSourceCalendar(
    val name: String,
    val subtitle: String?,
    val dimmed: Boolean,
    val warning: Boolean,
    val avatar: @Composable () -> Unit,
    val onClick: () -> Unit,
)

/** A row that shows its current [value] below the title and opens a picker. */
@Composable
fun SettingsValueRow(
    title: String,
    value: String,
    icon: ImageVector? = null,
    onClick: () -> Unit,
) {
    SettingsRow(title = title, icon = icon, role = Role.DropdownList, onClick = onClick) {
        SettingsValuePill(value)
    }
}

/** The current value of a setting as a tinted pill at the row's end, like a closed menu. */
@Composable
private fun SettingsValuePill(value: String) {
    Box(Modifier.clip(SettingsValuePillShape).background(editorSectionColor())) {
        SettingsValuePillContent(value)
    }
}

private val SettingsValuePillShape = RoundedCornerShape(16.dp)

/** The value and the up-down arrows of a value pill, without its background. */
@Composable
private fun SettingsValuePillContent(value: String, morphKey: Any? = null, singleLine: Boolean = false) {
    Row(
        modifier = Modifier.padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            value,
            color = WarmBrown,
            fontSize = 14.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = if (singleLine) 1 else 2,
            softWrap = !singleLine,
            textAlign = TextAlign.End,
            modifier = Modifier
                .widthIn(max = 150.dp)
                .then(if (morphKey != null) Modifier.morphElement(morphLabelKey(morphKey)) else Modifier),
        )
        Icon(Icons.Default.UnfoldMore, contentDescription = null, tint = WarmBrown, modifier = Modifier.size(18.dp))
    }
}

@Composable
fun SettingsSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    subtitle: String? = null,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    warningUnchecked: Boolean = false,
) {
    SettingsRow(
        title = title,
        subtitle = subtitle,
        icon = icon,
        enabled = enabled,
        role = Role.Switch,
        onClick = { onCheckedChange(!checked) },
    ) {
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
            colors = if (warningUnchecked) {
                SwitchDefaults.colors(
                    uncheckedThumbColor = SyncPendingOrange,
                    uncheckedTrackColor = SyncPendingOrange.copy(alpha = 0.28f),
                    uncheckedBorderColor = SyncPendingOrange,
                )
            } else {
                SwitchDefaults.colors()
            },
        )
    }
}

/**
 * A number on a small fixed scale. The setting is saved when the finger lifts, so dragging
 * does not store every step in between.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSliderRow(
    title: String,
    value: Int,
    range: IntRange,
    onValueChanged: (Int) -> Unit,
    subtitle: String? = null,
    step: Int = 1,
    endIcon: ImageVector? = null,
    valueLabel: (Int) -> String = { it.toString() },
) {
    var dragged by remember(value) { mutableStateOf<Int?>(null) }
    val shown = dragged ?: value
    val safeStep = step.coerceAtLeast(1)
    val span = (range.last - range.first).coerceAtLeast(safeStep)
    Column(
        modifier = Modifier
            .settingsRowBackground(settingsControlColor())
            .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp),
    ) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, color = WarmInk, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium)
                if (!subtitle.isNullOrBlank()) {
                    Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp, lineHeight = 18.sp)
                }
            }
            SliderValue(shown, valueLabel(shown), WarmBrown)
        }
        val stepHaptics = rememberSliderStepHaptics(shown)
        val steps = (span / safeStep - 1).coerceAtLeast(0)
        val accent = WarmBrown
        val onAccent = MaterialTheme.colorScheme.onPrimary
        Row(verticalAlignment = Alignment.CenterVertically) {
            AnimatedSlider(
                modifier = Modifier.weight(1f).semantics { stateDescription = valueLabel(shown) },
                value = shown.toFloat(),
                range = range.first.toFloat()..range.last.toFloat(),
                steps = steps,
                inset = 7.dp,
                onChange = {
                    val snapped = range.first + (((it - range.first) / safeStep).roundToInt() * safeStep)
                    val next = snapped.coerceIn(range.first, range.last)
                    stepHaptics(next)
                    dragged = next
                },
                onFinished = { dragged?.let { if (it != value) onValueChanged(it) } },
            ) { fraction, held ->
                val x = fraction * size.width
                val y = center.y
                val radius = 7.dp.toPx()
                val halfWidth = (2f + held).dp.toPx()
                val halfHeight = (12f + 2f * held).dp.toPx()
                val gap = halfWidth + 3.dp.toPx()
                fun segment(left: Float, right: Float, color: Color) {
                    val width = right - left
                    val opacity = ((width - 2.dp.toPx()) / radius).coerceIn(0f, 1f)
                    if (opacity > 0f) drawRoundRect(
                        color.copy(alpha = color.alpha * opacity), Offset(left, y - radius),
                        Size(width, radius * 2), CornerRadius(radius),
                    )
                }
                segment(-radius, x - gap, accent)
                segment(x + gap, size.width + radius, accent.copy(alpha = 0.16f))
                if (steps <= 12) {
                    for (tick in 0..steps + 1) {
                        val at = tick * size.width / (steps + 1)
                        if (kotlin.math.abs(at - x) > gap + 1.dp.toPx()) {
                            drawCircle(if (at < x) onAccent.copy(alpha = 0.7f) else accent.copy(alpha = 0.55f),
                                1.5.dp.toPx(), Offset(at, y))
                        }
                    }
                }
                drawRoundRect(accent, Offset(x - halfWidth, y - halfHeight),
                    Size(2 * halfWidth, 2 * halfHeight), CornerRadius(halfWidth))
            }
            if (endIcon != null) {
                val atEnd = shown == range.last
                val fill by animateColorAsState(if (atEnd) accent else accent.copy(alpha = 0.12f), tween(160))
                val ink by animateColorAsState(if (atEnd) onAccent else accent, tween(160))
                val shape = RoundedCornerShape(32)
                Box(
                    modifier = Modifier.size(48.dp)
                        .desktopTooltip(valueLabel(range.last))
                        .clip(shape)
                        .clickable(role = Role.Button) {
                            stepHaptics(range.last)
                            dragged = range.last
                            if (range.last != value) onValueChanged(range.last)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(endIcon, contentDescription = valueLabel(range.last), tint = ink,
                        modifier = Modifier.size(36.dp).background(fill, shape).padding(7.dp))
                }
            }
        }
    }
}

/** A slider over a short list of fixed [options], such as sync intervals. */
@Composable
fun <T> SettingsStepSliderRow(
    title: String,
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelected: (T) -> Unit,
    subtitle: String? = null,
) {
    val labels = options.map { label(it) }
    SettingsSliderRow(
        title = title,
        subtitle = subtitle,
        value = options.indexOf(selected).coerceAtLeast(0),
        range = 0..options.lastIndex,
        valueLabel = { labels[it] },
        onValueChanged = { onSelected(options[it]) },
    )
}

/**
 * A choice between two or three short options as one segmented control on a single line.
 * Longer or more options use [SettingsDropdownRow] instead, so nothing wraps.
 */
@Composable
fun <T> SettingsSegmentedRow(
    title: String,
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelected: (T) -> Unit,
    subtitle: String? = null,
) {
    Column(
        modifier = Modifier
            .settingsRowBackground(settingsControlColor())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = WarmInk, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp, lineHeight = 18.sp)
            }
        }
        DialogSegmentedControl(options = options, selected = selected, label = label, onSelected = onSelected)
    }
}

/**
 * A setting with several options: the row shows the current choice, and a tap opens a menu of
 * all options right at the row.
 */
@Composable
fun <T> SettingsDropdownRow(
    title: String,
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelected: (T) -> Unit,
    subtitle: String? = null,
    icon: ImageVector? = null,
    optionIcon: ((T) -> ImageVector?)? = null,
    singleLineValue: Boolean = false,
) {
    var expanded by remember { mutableStateOf(false) }
    val labels = options.map { label(it) }
    val selectedIndex = options.indexOf(selected).coerceAtLeast(0)
    SettingsRow(
        title = title,
        subtitle = subtitle,
        icon = icon,
        role = Role.DropdownList,
        onClick = { expanded = true },
    ) {
        // The menu grows out of the value pill, from its end, and the chosen value travels to its row.
        MorphingDropdown(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            buttonShape = SettingsValuePillShape,
            buttonColor = editorSectionColor(),
            alignEnd = true,
            button = { SettingsValuePillContent(labels[selectedIndex], morphKey = selectedIndex, singleLine = singleLineValue) },
        ) {
            options.forEachIndexed { index, option ->
                val optionIconVector = optionIcon?.invoke(option)
                MorphMenuRow(
                    label = labels[index],
                    selected = option == selected,
                    morphKey = index,
                    onClick = {
                        expanded = false
                        onSelected(option)
                    },
                    leading = optionIconVector?.let { vector ->
                        { isSelected ->
                            Icon(vector, contentDescription = null, tint = if (isSelected) WarmBrown else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                )
            }
        }
    }
}

/** The main action of a page, such as adding a calendar: a filled, full-width button. */
@Composable
fun SettingsPrimaryAction(
    label: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .height(56.dp)
            .clip(RoundedCornerShape(28.dp))
            .desktopTooltip(label)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .alpha(if (enabled) 1f else 0.5f),
        shape = RoundedCornerShape(28.dp),
        color = WarmBrown,
        contentColor = MaterialTheme.colorScheme.onPrimary,
    ) {
        Row(
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp))
            Box(Modifier.width(10.dp))
            Text(label, fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

data class SourceExampleBrand(
    val name: String,
    val color: Color,
    val iconRes: androidx.compose.ui.graphics.vector.ImageVector? = null,
    val imageVector: ImageVector? = null,
)

/**
 * One kind of calendar source on the "Add calendar" page: its own card with a colored icon, a
 * short description, what it can do, and example services in their brand colors.
 */
@Composable
fun SourceOptionCard(
    title: String,
    leadingIcon: ImageVector,
    color: Color,
    chips: List<Pair<String, Color>>,
    examples: List<SourceExampleBrand>,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(SettingsGroupShape)
            .background(settingsControlColor())
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SettingsColorBadge(leadingIcon, color)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(title, color = WarmInk, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
                // What the source holds and how it syncs, as the same chips the sidebar uses.
                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    chips.forEach { (label, chipColor) -> CalendarCapabilityChip(label, chipColor) }
                }
            }
            Icon(
                Icons.Default.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.size(22.dp),
            )
        }
        if (examples.isNotEmpty()) {
            FadedHorizontalScrollRow(
                contentPadding = PaddingValues(start = 72.dp, end = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                examples.forEach { brand ->
                    SourceExamplePill(brand)
                }
            }
        }
    }
}

/** Chip colors for what a calendar source holds and how it syncs. */
object SourceChipColors {
    val Events = Color(0xFF2F5AEA)
    val Tasks = Color(0xFF00A86B)
    val FullSync = Color(0xFF7B5EA7)
    val ReadOnly = Color(0xFFB7791F)
    val DeviceOnly = Color(0xFF64748B)
}

@Composable
private fun SourceExamplePill(brand: SourceExampleBrand) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(brand.color.copy(alpha = if (MaterialTheme.colorScheme.background.isDark()) 0.24f else 0.10f))
            .padding(start = 4.dp, top = 4.dp, end = 10.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(CircleShape)
                .background(brand.color),
            contentAlignment = Alignment.Center,
        ) {
            when {
                brand.iconRes != null -> Icon(
                    painter = rememberVectorPainter(brand.iconRes),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(13.dp),
                )
                brand.imageVector != null -> Icon(
                    imageVector = brand.imageVector,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(13.dp),
                )
            }
        }
        Text(
            brand.name,
            color = WarmInk,
            fontSize = 12.sp,
            lineHeight = 15.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

/** A label and a read-only value, such as a count on the problems page. */
@Composable
fun SettingsInfoRow(label: String, value: String) {
    SettingsRow(title = label, subtitle = value)
}

@Composable
fun CalendarMetadataRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            label,
            color = WarmInk,
            fontSize = 12.sp,
            lineHeight = 15.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.width(118.dp),
        )
        Text(
            value,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 12.sp,
            lineHeight = 15.sp,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

/**
 * The round warning button at the top right of the settings, shown while there are problems; it
 * opens the Problems page. A small count sits on its edge.
 */
@Composable
fun SettingsProblemsButton(count: Int, onClick: () -> Unit) {
    // Keeps the last count while the button scales away after the last problem was solved.
    val lastCount = remember { intArrayOf(count) }
    if (count > 0) lastCount[0] = count
    AnimatedVisibility(
        visible = count > 0,
        enter = scaleIn(tween(MotionMedium, easing = MotionEmphasized), initialScale = 0.6f) + fadeIn(tween(MotionShort)),
        exit = scaleOut(tween(MotionShort, easing = MotionStandardAccelerate), targetScale = 0.6f) + fadeOut(tween(MotionShort)),
    ) {
        val color = SyncPendingOrange
        val shownCount = lastCount[0]
        val description = pluralStringResource(Res.plurals.problem_count, shownCount, shownCount)
        Box(
            modifier = Modifier
                .size(48.dp)
                .testTag(SettingsProblemsButtonTag),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(color.copy(alpha = if (MaterialTheme.colorScheme.background.isDark()) 0.34f else 0.18f))
                    .clickable(role = Role.Button, onClick = onClick)
                    .semantics { contentDescription = description },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = color, modifier = Modifier.size(22.dp))
            }
            Surface(
                shape = CircleShape,
                color = color,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 2.dp, end = 2.dp)
                    .heightIn(min = 18.dp)
                    .widthIn(min = 18.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        if (shownCount > 99) "99+" else shownCount.toString(),
                        color = Color.White,
                        fontSize = 10.sp,
                        lineHeight = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 3.dp),
                    )
                }
            }
        }
    }
}

const val SettingsProblemsButtonTag = "settings-problems-button"
