package com.kgs.calendar.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.kgs.calendar.ui.platform.dialogAboveKeyboard
import com.kgs.calendar.ui.theme.LocalAppFontFamily
import androidx.compose.ui.graphics.graphicsLayer
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * Popups share one look with the settings and the editor: a plain surface with large rounding,
 * a bold title, filled choice cards instead of outlined boxes, and a filled pill for the main
 * action next to a quiet text button.
 */

val DialogShape = RoundedCornerShape(28.dp)

/**
 * Every popup uses nearly the whole width of a phone instead of the platform's narrow default,
 * and stays at a readable width on tablets. Use with [WideDialogProperties].
 */
fun Modifier.wideDialogWidth(): Modifier = widthIn(max = WideDialogMaxWidth).fillMaxWidth().padding(horizontal = 16.dp)

val WideDialogProperties = DialogProperties(usePlatformDefaultWidth = false)

private val WideDialogMaxWidth = 520.dp

/**
 * Material's alert dialog in the app's popup style. Unlike Material's, it gives up its spacing in a
 * low window, so that a text field stays visible above the keyboard of a phone held sideways.
 * A [text] that can be higher than a low window has to scroll.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KgsAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    containerColor: Color = popupSurfaceColor(),
    titleContentColor: Color = WarmInk,
    textContentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    BasicAlertDialog(
        onDismissRequest = onDismissRequest,
        modifier = modifier.wideDialogWidth().dialogEntrance(),
        properties = WideDialogProperties,
    ) {
        Surface(Modifier.dialogAboveKeyboard(), shape = DialogShape, color = containerColor) {
            BoxWithConstraints(propagateMinConstraints = true) {
                var typing by remember { mutableStateOf(false) }
                val room = dialogRoom(maxHeight)
                val tight = maxHeight < DialogTitleMinHeight
                val fieldOnly = typing && maxHeight < DialogButtonsMinHeight
                Column(Modifier.padding(horizontal = 24.dp, vertical = lerp(6.dp, 24.dp, room))) {
                    // Above the keyboard of a small phone held sideways, there is no room for more than the field and the buttons.
                    if (title != null && !(typing && tight)) {
                        CompositionLocalProvider(LocalContentColor provides titleContentColor) {
                            ProvideTextStyle(
                                MaterialTheme.typography.headlineSmall.merge(DialogTitleStyle.copy(fontFamily = LocalAppFontFamily.current)),
                            ) { Box(Modifier.padding(bottom = lerp(6.dp, 16.dp, room))) { title() } }
                        }
                    }
                    if (text != null) {
                        CompositionLocalProvider(LocalContentColor provides textContentColor) {
                            ProvideTextStyle(MaterialTheme.typography.bodyMedium) {
                                Box(
                                    Modifier
                                        .weight(1f, fill = false)
                                        .padding(bottom = lerp(8.dp, 24.dp, room))
                                        .onFocusChanged { typing = it.hasFocus },
                                ) { ProvidePopupSurface(text) }
                            }
                        }
                    }
                    // With a number row above it, the keyboard leaves room for the field alone; the buttons are back once it closes.
                    if (!fieldOnly) {
                        DialogButtons(Modifier.align(Alignment.End), confirmButton, dismissButton)
                    }
                }
            }
        }
    }
}

/**
 * How much spacing a popup in a window of this height can have: all of it at 1, the least at 0.
 * A phone held sideways has around 190 dp above its keyboard.
 */
internal fun dialogRoom(height: Dp): Float = ((height - 200.dp) / 120.dp).coerceIn(0f, 1f)

private val DialogTitleMinHeight = 180.dp
private val DialogButtonsMinHeight = 120.dp

/** The buttons in a row, or below each other with the main action on top if they are too wide for one. */
@Composable
private fun DialogButtons(modifier: Modifier, confirm: @Composable () -> Unit, dismiss: (@Composable () -> Unit)?) {
    ProvideTextStyle(MaterialTheme.typography.labelLarge) {
        Layout(
            contents = listOf(dismiss ?: {}, confirm),
            modifier = modifier,
        ) { slots, constraints ->
            val loose = constraints.copy(minWidth = 0, minHeight = 0)
            val (first, last) = slots.map { slot -> slot.map { it.measure(loose) } }
            val placeables = first + last
            val gap = 8.dp.roundToPx()
            val rowWidth = placeables.sumOf { it.width } + gap * (placeables.size - 1).coerceAtLeast(0)
            if (rowWidth <= constraints.maxWidth) {
                val height = placeables.maxOfOrNull { it.height } ?: 0
                layout(rowWidth.coerceAtLeast(0), height) {
                    var x = 0
                    placeables.forEach { it.placeRelative(x, 0); x += it.width + gap }
                }
            } else {
                val rowGap = 12.dp.roundToPx()
                val width = placeables.maxOf { it.width }
                layout(width, placeables.sumOf { it.height } + rowGap * (placeables.size - 1)) {
                    var y = 0
                    (last + first).forEach { it.placeRelative(width - it.width, y); y += it.height + rowGap }
                }
            }
        }
    }
}

/**
 * How a popup comes in: it fades in while rising a little and growing from just below its size,
 * instead of appearing at once. Put it on the dialog's outermost content.
 */
@Composable
fun Modifier.dialogEntrance(): Modifier {
    val progress = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(0f) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        progress.animateTo(1f, androidx.compose.animation.core.tween(MotionMedium, easing = MotionEmphasized))
    }
    return graphicsLayer {
        val p = progress.value
        alpha = p
        val scale = 0.94f + 0.06f * p
        scaleX = scale
        scaleY = scale
        translationY = (1f - p) * 14.dp.toPx()
    }
}

private val DialogTitleStyle = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold)

/** The main action of a popup: a filled pill, red for destructive actions. */
@Composable
fun DialogConfirmButton(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    destructive: Boolean = false,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(24.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (destructive) MaterialTheme.colorScheme.error else WarmBrown,
            contentColor = if (destructive) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimary,
        ),
    ) {
        Text(text, fontWeight = FontWeight.SemiBold)
    }
}

/** The secondary action of a popup, such as "Cancel". */
@Composable
fun DialogDismissButton(text: String, onClick: () -> Unit) {
    TextButton(onClick = onClick) {
        Text(text, color = WarmBrown, fontWeight = FontWeight.Medium)
    }
}

/** Choice rows of a popup as one filled card, separated by thin gaps instead of outlines. */
@Composable
fun DialogChoiceGroup(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp)),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        content = content,
    )
}

/** One choice in a [DialogChoiceGroup]: tinted when selected, with a check at the end. */
@Composable
fun DialogChoiceRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    subtitleColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    leading: (@Composable () -> Unit)? = null,
    role: Role = Role.RadioButton,
) {
    val container by animateColorAsState(
        targetValue = if (selected) WarmPeach else editorSectionColor(),
        animationSpec = tween(MotionShort, easing = MotionStandard),
        label = "dialogChoiceRow",
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .background(container)
            .clickable(role = role, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        leading?.invoke()
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                label,
                color = WarmInk,
                fontSize = 16.sp,
                lineHeight = 21.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            )
            if (subtitle != null) {
                Text(subtitle, color = subtitleColor, fontSize = 13.sp, lineHeight = 17.sp)
            }
        }
        if (selected) {
            Icon(Icons.Default.Check, contentDescription = null, tint = WarmBrown, modifier = Modifier.size(20.dp))
        }
    }
}

/**
 * A segmented control without outlines: the options sit on a tinted track and the chosen one is
 * a pill with the color of a switch that is on. The pill slides to a new choice, and the labels'
 * colors follow it. Used for short exclusive choices.
 */
@Composable
fun <T> DialogSegmentedControl(
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelected: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val chosen = options.indexOf(selected)
    // A setting comes back changed only once it is saved and gone through the calendar. The pill sets off at
    // the tap, and returns if the choice isn't taken.
    var tapped by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(tapped, chosen) {
        if (tapped != chosen) delay(SegmentChoiceTimeoutMillis)
        tapped = null
    }
    val index = tapped ?: chosen
    val position = remember { Animatable(index.coerceAtLeast(0).toFloat()) }
    // Nothing may be chosen yet; the pill then fades in at the first choice.
    val presence = remember { Animatable(if (index < 0) 0f else 1f) }
    LaunchedEffect(index) {
        if (index < 0) {
            presence.animateTo(0f, tween(MotionShort, easing = MotionStandard))
        } else {
            if (presence.value == 0f) position.snapTo(index.toFloat())
            launch { presence.animateTo(1f, tween(MotionShort, easing = MotionStandard)) }
            position.animateTo(index.toFloat(), tween(MotionLong, easing = MotionEmphasized))
        }
    }
    val selectedText = selectedSegmentContentColor()
    val labels = options.map { label(it) }
    val widestLabel = widestSegmentLabel(labels)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(editorSectionColor())
            .padding(4.dp),
    ) {
        SlidingSegmentPill(options.size, position = { position.value }, alpha = { presence.value }, gap = 4.dp)
        Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            options.forEachIndexed { i, option ->
                // How much of the pill lies under this label.
                val share = (1f - abs(position.value - i)).coerceIn(0f, 1f) * presence.value
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 40.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .selectable(selected = i == index, role = Role.Tab) {
                            tapped = i
                            onSelected(option)
                        }
                        .padding(horizontal = 8.dp, vertical = 9.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        labels[i],
                        modifier = Modifier.shrinkWithLabelsUpTo(widestLabel),
                        color = lerp(MaterialTheme.colorScheme.onSurfaceVariant, selectedText, share),
                        fontSize = SegmentLabelSize,
                        lineHeight = SegmentLabelLineHeight,
                        fontWeight = if (share >= 0.5f) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

private const val SegmentChoiceTimeoutMillis = 1_500L
private val SegmentLabelSize = 14.sp
private val SegmentLabelLineHeight = 18.sp

/** Width in pixels of the widest of [labels], each as bold as when it is chosen. */
@Composable
private fun widestSegmentLabel(labels: List<String>): Int {
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val style = LocalTextStyle.current.merge(
        fontSize = SegmentLabelSize,
        lineHeight = SegmentLabelLineHeight,
        fontWeight = FontWeight.SemiBold,
    )
    return remember(measurer, style, labels) {
        labels.maxOfOrNull { measurer.measure(it, style, maxLines = 1, softWrap = false).size.width } ?: 0
    }
}

/**
 * Shrinks a label by as much as one [widest] pixels wide needs to fit, so that no label of a control is cut
 * off and all stay equally large. The label keeps its height, and the control with it.
 */
private fun Modifier.shrinkWithLabelsUpTo(widest: Int): Modifier = layout { measurable, constraints ->
    val label = measurable.measure(Constraints())
    val scale = if (widest > constraints.maxWidth) constraints.maxWidth.toFloat() / widest else 1f
    val width = label.width.coerceAtMost(constraints.maxWidth)
    layout(width, label.height) {
        if (scale == 1f) {
            label.place(0, 0)
        } else {
            label.placeWithLayer((width - label.width) / 2, 0) {
                scaleX = scale
                scaleY = scale
            }
        }
    }
}

/**
 * The pill behind the chosen one of [count] equally wide segments. [position] is the segment it lies
 * under, with fractions while it slides. It takes the size of the segments beside it in the box.
 */
@Composable
fun BoxScope.SlidingSegmentPill(count: Int, position: () -> Float, alpha: () -> Float = { 1f }, gap: Dp = 0.dp) {
    // Sized in the same pass as the segments, so the pill shows from the first frame.
    Box(
        Modifier
            .matchParentSize()
            .layout { measurable, constraints ->
                // Asked for its intrinsic width, the box has unbounded constraints; the pill adds nothing.
                if (!constraints.hasBoundedWidth || !constraints.hasBoundedHeight) return@layout layout(0, 0) {}
                val space = gap.roundToPx()
                val segment = (constraints.maxWidth - space * (count - 1)) / count
                val pill = measurable.measure(Constraints.fixed(segment, constraints.maxHeight))
                layout(constraints.maxWidth, constraints.maxHeight) {
                    pill.placeRelative((position() * (segment + space)).roundToInt(), 0)
                }
            }
            .graphicsLayer { this.alpha = alpha() }
            .clip(RoundedCornerShape(18.dp))
            .background(selectedSegmentColor()),
    )
}

/** A filled text field without an outline, for numbers and short input inside popups. */
@Composable
fun DialogTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    numeric: Boolean = false,
) {
    TextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = if (numeric) KeyboardOptions(keyboardType = KeyboardType.Number) else KeyboardOptions.Default,
        shape = RoundedCornerShape(16.dp),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = editorSectionColor(),
            unfocusedContainerColor = editorSectionColor(),
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent,
            focusedLabelColor = WarmBrown,
            cursorColor = WarmBrown,
        ),
        modifier = modifier,
    )
}

/** Colors that turn an outlined text field into a filled one without an outline, for popups. */
@Composable
fun dialogFieldColors(): TextFieldColors = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Color.Transparent,
    unfocusedBorderColor = Color.Transparent,
    disabledBorderColor = Color.Transparent,
    errorBorderColor = Color.Transparent,
    focusedContainerColor = editorSectionColor(),
    unfocusedContainerColor = editorSectionColor(),
    cursorColor = WarmBrown,
)

/** A small caption above a popup field, instead of a label inside its outline. */
@Composable
fun DialogFieldCaption(text: String) {
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp, lineHeight = 17.sp, modifier = Modifier.padding(start = 4.dp))
}

/** The pill of a segmented control has the color of a switch that is on. */
@Composable
fun selectedSegmentColor(): Color = SwitchDefaults.colors().checkedTrackColor

/** The label on [selectedSegmentColor]. */
@Composable
fun selectedSegmentContentColor(): Color = selectedSegmentColor().readableContent(MaterialTheme.colorScheme.onPrimary)

/** An on/off choice inside a popup, as a filled row with a switch. */
@Composable
fun DialogSwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .background(editorSectionColor())
            .clickable(role = Role.Switch) { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = WarmInk, fontSize = 16.sp, lineHeight = 21.sp, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = null)
    }
}
