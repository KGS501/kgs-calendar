@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package com.kgs.calendar.ui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.filled.Close
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.input.TextFieldValue
import com.kgs.calendar.ui.fadingScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material.icons.filled.Percent
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Check
import androidx.compose.ui.graphics.luminance
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import com.kgs.calendar.ui.platform.LocalPlatformContext
import androidx.compose.animation.animateColorAsState
import com.kgs.calendar.ui.AnimatedSlider
import com.kgs.calendar.ui.SliderValue
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.platform.testTag
import com.kgs.calendar.ui.platform.PlatformFeatures
import com.kgs.calendar.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import com.kgs.calendar.ui.platform.hasLocationPermission
import com.kgs.calendar.ui.platform.lastKnownLocationAnchor
import com.kgs.calendar.ui.platform.rememberLocationPermissionRequest
import com.kgs.calendar.ui.res.Res
import com.kgs.calendar.domain.task.priorityColorArgb
import com.kgs.calendar.ui.haptics.rememberSliderStepHaptics
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import com.kgs.calendar.ui.theme.LocalAppFontFamily
import com.kgs.calendar.ui.platform.colorToHsv

@Composable
fun LocationSelectorField(location: String, onClick: () -> Unit) {
    EditorSection(onClick = onClick) {
        EditorLine(Icons.Default.LocationOn) {
            Text(
                location.ifBlank { stringResource(Res.string.add_location) },
                color = if (location.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant else WarmInk,
                fontSize = 16.sp,
                lineHeight = 21.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun LocationPickerPage(
    initialQuery: String,
    onSelected: (LocationSelection) -> Unit,
    onClose: () -> Unit,
) {
    var query by rememberSaveable(initialQuery) { mutableStateOf(initialQuery) }
    var suggestions by remember { mutableStateOf<List<LocationSuggestion>>(emptyList()) }
    var searchedQuery by rememberSaveable { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val normalizedQuery = query.trim()
    val focusRequester = remember { FocusRequester() }
    val context = LocalPlatformContext.current
    val scope = rememberCoroutineScope()
    var locationAnchor by remember { mutableStateOf<LocationAnchor?>(null) }
    val locationPermissionLauncher = rememberLocationPermissionRequest { granted ->
        if (granted) {
            locationAnchor = context.lastKnownLocationAnchor()
        }
    }

    fun searchLocations() {
        val searchQuery = normalizedQuery
        if (loading || searchQuery.length < 3) {
            suggestions = emptyList()
            searchedQuery = searchQuery
            failed = false
            return
        }
        loading = true
        failed = false
        searchedQuery = searchQuery
        scope.launch {
            runCatching { LocationLookup.search(searchQuery, anchor = locationAnchor) }
                .onSuccess {
                    if (query.trim() == searchQuery) {
                        suggestions = it
                        failed = false
                    }
                }
                .onFailure {
                    if (query.trim() == searchQuery) {
                        suggestions = emptyList()
                        failed = true
                    }
                }
            loading = false
        }
    }

    // The results fill the page: a sheet resting lower would hide the last ones below the screen.
    val expandSheet = LocalSheetExpander.current
    LaunchedEffect(Unit) {
        expandSheet()
        delay(180)
        focusRequester.requestFocus()
        if (context.hasLocationPermission()) {
            locationAnchor = context.lastKnownLocationAnchor()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier
                .editorInset()
                .height(64.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            RoundEditorAction(
                icon = Icons.Default.ArrowBack,
                contentDescription = stringResource(Res.string.back),
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.58f),
                contentColor = WarmInk,
                onClick = onClose,
            )
            CompactSearchField(
                value = query,
                onValueChange = {
                    query = it
                    suggestions = emptyList()
                    searchedQuery = ""
                    failed = false
                },
                placeholder = stringResource(Res.string.search_location),
                onSearch = { searchLocations() },
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(focusRequester),
            )
        }
        Column(
            modifier = Modifier.padding(horizontal = EditorHorizontalPadding),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (locationAnchor == null && !context.hasLocationPermission() && !PlatformFeatures.isWindows) {
                FilledTonalButton(
                    onClick = { locationPermissionLauncher() },
                    colors = ButtonDefaults.filledTonalButtonColors(containerColor = editorSectionColor(), contentColor = WarmBrown),
                ) {
                    Icon(Icons.Default.LocationOn, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(Res.string.use_nearby_location))
                }
            }
        }
        if (loading) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .fadingScroll(rememberScrollState())
                .padding(horizontal = EditorHorizontalPadding),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (normalizedQuery.isNotBlank()) {
                LocationChoiceRow(
                    title = normalizedQuery,
                    subtitle = stringResource(Res.string.use_custom_location),
                    onClick = { onSelected(LocationSelection(normalizedQuery, mapVerified = false)) },
                )
            }
            suggestions.forEach { suggestion ->
                LocationChoiceRow(
                    title = suggestion.primaryName,
                    subtitle = suggestion.displayName,
                    onClick = { onSelected(LocationSelection(suggestion.displayName, mapVerified = true)) },
                )
            }
            if (failed) {
                Text(
                    stringResource(Res.string.location_search_unavailable),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 14.sp,
                    lineHeight = 17.sp,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                )
            } else if (!loading && searchedQuery == normalizedQuery && normalizedQuery.length >= 3 && suggestions.isEmpty()) {
                Text(
                    stringResource(Res.string.no_matching_locations),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 14.sp,
                    lineHeight = 17.sp,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                )
            }
            if (!LocalProMode.current) Text(
                stringResource(if (PlatformFeatures.isWindows) Res.string.location_search_privacy_notice_windows else Res.string.location_search_privacy_notice),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp,
                lineHeight = 15.sp,
                modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 6.dp),
            )
            // The last result scrolls clear of the navigation bar and the keyboard.
            Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars.union(WindowInsets.ime)))
        }
    }
}

/**
 * A search field as tall as the round back button beside it (36 dp), without a leading icon or
 * search button: the keyboard's search key searches. It grows with large font sizes.
 */
@Composable
private fun CompactSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val textStyle = TextStyle(fontFamily = LocalAppFontFamily.current, color = WarmInk, fontSize = 16.sp, lineHeight = 20.sp)
    val focusManager = LocalFocusManager.current
    // A string alone would put the cursor before the location that is there already.
    var field by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    if (field.text != value) field = TextFieldValue(value, TextRange(value.length))
    BasicTextField(
        value = field,
        onValueChange = {
            field = it
            if (it.text != value) onValueChange(it.text)
        },
        singleLine = true,
        textStyle = textStyle,
        cursorBrush = SolidColor(WarmBrown),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSearch() }),
        modifier = modifier.heightIn(min = 36.dp),
    ) { innerTextField ->
        // Drawn here rather than with the Material field frame, whose icon slot is 48 dp tall.
        Row(
            modifier = Modifier
                .heightIn(min = 36.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(editorSectionColor())
                .padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 8.dp, horizontal = 0.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (value.isEmpty()) {
                    Text(placeholder, style = textStyle, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                innerTextField()
            }
            if (value.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .clickable(onClickLabel = stringResource(Res.string.clear_text)) {
                            onValueChange("")
                            focusManager.clearFocus(force = true)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Default.Close, contentDescription = stringResource(Res.string.clear_text), tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                }
            } else {
                Spacer(Modifier.width(12.dp))
            }
        }
    }
}

@Composable
fun LocationChoiceRow(title: String, subtitle: String, onClick: () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        color = editorSectionColor(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Icons.Default.LocationOn, contentDescription = null, tint = WarmBrown, modifier = Modifier.size(21.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, color = WarmInk, fontSize = 16.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
fun PrioritySlider(
    priority: Int,
    onPriorityChange: (Int) -> Unit,
    onPriorityChangeFinished: (Int) -> Unit = {},
) {
    val track = WarmLine
    val current = priority.coerceIn(1, 9)
    val color by animateColorAsState(priorityColor(current), tween(135))
    val haptics = rememberSliderStepHaptics(current)
    var pending by remember { mutableStateOf<Int?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        EditorRowTitle(Icons.Default.Flag, stringResource(Res.string.priority)) {
            SliderValue(current, "$current", color)
        }
        AnimatedSlider(
            value = (10 - current).toFloat(),
            range = 1f..9f,
            steps = 7,
            inset = 15.dp,
            modifier = Modifier.fillMaxWidth().semantics { stateDescription = current.toString() },
            onChange = {
                val next = 10 - it.roundToInt()
                haptics(next)
                pending = next
                onPriorityChange(next)
            },
            onFinished = { pending?.let(onPriorityChangeFinished); pending = null },
        ) { fraction, held ->
            val radius = 7.dp.toPx()
            val x = fraction * size.width
            val y = center.y
            drawRoundRect(track.copy(alpha = 0.62f), Offset(-radius, y - radius),
                Size(size.width + 2 * radius, 2 * radius), CornerRadius(radius))
            for (level in 1..9) {
                val at = size.width * ((9 - level) / 8f)
                drawCircle(priorityColor(level), 4.dp.toPx(), Offset(at, y))
            }
            drawRoundRect(color, Offset(-radius, y - radius), Size(x + radius, 2 * radius), CornerRadius(radius))
            val halfWidth = (8f + held).dp.toPx()
            val halfHeight = (10f + 3f * held).dp.toPx()
            drawRoundRect(color, Offset(x - halfWidth, y - halfHeight),
                Size(2 * halfWidth, 2 * halfHeight), CornerRadius(halfWidth))
        }
        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(Res.string.low), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
            Text(stringResource(Res.string.high), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
        }
    }
}

@Composable
fun ProgressSlider(
    progress: Int,
    onProgressChange: (Int) -> Unit,
    onProgressChangeFinished: (Int) -> Unit = {},
) {
    val track = WarmLine
    val accent = WarmBrown
    val current = progress.coerceIn(0, 100)
    val haptics = rememberSliderStepHaptics(current)
    var pending by remember { mutableStateOf<Int?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        EditorRowTitle(Icons.Default.Percent, stringResource(Res.string.progress)) {
            SliderValue(current, "$current%", accent)
        }
        AnimatedSlider(
            value = current.toFloat(),
            range = 0f..100f,
            inset = 14.dp,
            modifier = Modifier.fillMaxWidth(),
            onChange = {
                val next = it.roundToInt()
                haptics(next)
                pending = next
                onProgressChange(next)
            },
            onFinished = { pending?.let(onProgressChangeFinished); pending = null },
        ) { fraction, held ->
            val radius = 6.dp.toPx()
            val start = Offset(0f, center.y - radius)
            val thumb = Offset(size.width * fraction, center.y)
            drawRoundRect(track.copy(alpha = 0.68f), start, Size(size.width, 2 * radius), CornerRadius(radius))
            drawRoundRect(accent.copy(alpha = 0.52f), start, Size(thumb.x, 2 * radius), CornerRadius(radius))
            drawCircle(Color.White, (12f + 2f * held).dp.toPx(), thumb)
            drawCircle(accent, (8f + 2f * held).dp.toPx(), thumb)
        }
    }
}

fun priorityColor(priority: Int): Color = Color(priorityColorArgb(priority))

@Composable
fun ColorOverrideEditor(
    selectedColor: Int?,
    automaticColor: Int,
    onColorSelected: (Int?) -> Unit,
) {
    EditorSection {
        EditorRowTitle(Icons.Default.Palette, stringResource(Res.string.color))
        ColorChoiceRow(
            selectedColor = selectedColor,
            automaticColor = automaticColor,
            onColorSelected = onColorSelected,
        )
    }
}

/**
 * The one way to pick a color in the app: automatic, one of the preset colors, or any color from
 * the color wheel behind "Custom". A null [selectedColor] is the automatic color.
 */
@Composable
fun ColorChoiceRow(
    selectedColor: Int?,
    automaticColor: Int,
    onColorSelected: (Int?) -> Unit,
    contentPadding: PaddingValues = PaddingValues(horizontal = EditorSectionHorizontalPadding),
    viewportBleed: Dp = EditorSectionHorizontalPadding,
) {
    var colorPickerOpen by remember { mutableStateOf(false) }
    val customColorPresentation = customColorChipPresentation(selectedColor)
    FadedHorizontalScrollRow(
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
        viewportBleed = viewportBleed,
    ) {
        ColorChoiceChip(
            label = stringResource(Res.string.auto),
            color = Color(automaticColor),
            selected = selectedColor == null,
            onClick = { onColorSelected(null) },
        )
        ItemColorPalette.forEach { color ->
            ColorChoiceChip(
                label = null,
                accessibilityName = itemColorName(color),
                color = Color(color),
                selected = selectedColor == color,
                onClick = { onColorSelected(color) },
            )
        }
        ColorEditChip(
            displayedColor = customColorPresentation.displayedColor,
            selected = customColorPresentation.selected,
            onClick = { colorPickerOpen = true },
        )
    }
    if (colorPickerOpen) {
        ColorPickerDialog(
            initialColor = selectedColor ?: automaticColor,
            onDismiss = { colorPickerOpen = false },
            onSave = {
                onColorSelected(it)
                colorPickerOpen = false
            },
        )
    }
}

/** The spoken name of a palette color; anything else goes by its code. */
@Composable
private fun itemColorName(color: Int): String {
    val hex = (color and 0xFFFFFF).toString(16).uppercase().padStart(6, '0')
    return when (ItemColorPalette.indexOf(color)) {
        0 -> stringResource(Res.string.color_blue)
        1 -> stringResource(Res.string.color_cyan)
        2 -> stringResource(Res.string.color_green)
        3 -> stringResource(Res.string.color_light_green)
        4 -> stringResource(Res.string.color_yellow)
        5 -> stringResource(Res.string.color_amber)
        6 -> stringResource(Res.string.color_orange)
        7 -> stringResource(Res.string.color_red)
        8 -> stringResource(Res.string.color_purple)
        9 -> stringResource(Res.string.color_brown)
        else -> "#$hex"
    }
}

data class CustomColorChipPresentation(
    val displayedColor: Int?,
    val selected: Boolean,
)

fun customColorChipPresentation(
    selectedColor: Int?,
    palette: List<Int> = ItemColorPalette,
): CustomColorChipPresentation = CustomColorChipPresentation(
    displayedColor = selectedColor?.takeIf { it !in palette },
    selected = selectedColor != null && selectedColor !in palette,
)

@Composable
fun ColorChoiceChip(
    label: String?,
    color: Color,
    selected: Boolean,
    onClick: () -> Unit,
    /** What a screen reader calls a chip that shows no [label]. */
    accessibilityName: String? = null,
) {
    val shape = RoundedCornerShape(17.dp)
    Surface(
        modifier = Modifier
            .height(34.dp)
            .clip(shape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .then(if (accessibilityName != null) Modifier.semantics { contentDescription = accessibilityName } else Modifier),
        shape = shape,
        color = if (selected) WarmPeach else MaterialTheme.colorScheme.surface,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = if (label == null) 8.dp else 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            ColorSwatch(color = color, selected = selected)
            label?.let { Text(it, color = WarmInk, fontSize = 14.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium) }
        }
    }
}

/** A color dot that shows a check while it is the chosen color. */
@Composable
private fun ColorSwatch(color: Color, selected: Boolean) {
    Box(
        Modifier
            .size(20.dp)
            .clip(CircleShape)
            .background(color),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Icon(Icons.Default.Check, contentDescription = null, tint = if (color.luminance() > 0.62f) Color.Black else Color.White, modifier = Modifier.size(14.dp))
        }
    }
}

@Composable
fun ColorEditChip(
    displayedColor: Int?,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(17.dp)
    Surface(
        modifier = Modifier
            .testTag("customColorChip")
            .height(34.dp)
            .clip(shape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
        shape = shape,
        color = if (selected) WarmPeach else MaterialTheme.colorScheme.surface,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            if (displayedColor != null) {
                Box(
                    Modifier
                        .testTag("customColorSwatch")
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(Color(displayedColor)),
                )
            } else {
                Icon(Icons.Default.Palette, contentDescription = null, tint = WarmBrown, modifier = Modifier.size(18.dp))
            }
            Text(stringResource(Res.string.custom), color = WarmInk, fontSize = 14.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
fun ColorPickerDialog(initialColor: Int, onDismiss: () -> Unit, onSave: (Int) -> Unit) {
    val initialHsv = remember(initialColor) {
        FloatArray(3).also { com.kgs.calendar.ui.platform.colorToHsv(initialColor, it) }
    }
    var hue by rememberSaveable(initialColor) { mutableFloatStateOf(initialHsv[0]) }
    var saturation by rememberSaveable(initialColor) { mutableFloatStateOf(initialHsv[1]) }
    var brightness by rememberSaveable(initialColor) { mutableFloatStateOf(initialHsv[2]) }
    val selected = Color.hsv(hue, saturation, brightness)
    fun selectPreset(color: Int) {
        val hsv = FloatArray(3)
        com.kgs.calendar.ui.platform.colorToHsv(color, hsv)
        hue = hsv[0]
        saturation = hsv[1]
        brightness = hsv[2]
    }
    ModalEditorDialog(title = appString(Res.string.choose_color), onDismiss = onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(selected),
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(ItemColorPalette) { color ->
                    val c = Color(color)
                    val name = itemColorName(color)
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(c)
                            .border(2.dp, if (c.toArgb() == selected.toArgb()) WarmInk else Color.White.copy(alpha = 0.9f), CircleShape)
                            .selectable(selected = c.toArgb() == selected.toArgb(), role = Role.RadioButton) { selectPreset(color) }
                            .semantics { contentDescription = name },
                    )
                }
            }
            Text(
                stringResource(Res.string.custom_color),
                color = WarmInk,
                fontSize = 14.sp,
                lineHeight = 17.sp,
                fontWeight = FontWeight.SemiBold,
            )
            SaturationBrightnessPicker(
                hue = hue,
                saturation = saturation,
                brightness = brightness,
                onChanged = { nextSaturation, nextBrightness ->
                    saturation = nextSaturation
                    brightness = nextBrightness
                },
            )
            HuePicker(
                hue = hue,
                onHueChanged = { hue = it },
            )
            DialogActions(
                onDismiss = onDismiss,
                onSave = { onSave(selected.toArgb()) },
                saveEnabled = true,
            )
        }
    }
}

@Composable
fun SaturationBrightnessPicker(
    hue: Float,
    saturation: Float,
    brightness: Float,
    onChanged: (Float, Float) -> Unit,
) {
    var widthPx by remember { mutableFloatStateOf(1f) }
    var heightPx by remember { mutableFloatStateOf(1f) }
    fun update(position: Offset) {
        onChanged(
            (position.x / widthPx).coerceIn(0f, 1f),
            (1f - position.y / heightPx).coerceIn(0f, 1f),
        )
    }
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(154.dp)
            .clip(shape)
            .background(Brush.horizontalGradient(listOf(Color.White, Color.hsv(hue, 1f, 1f))))
            .drawWithContent {
                drawContent()
                drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
            }
            .onSizeChanged {
                widthPx = it.width.toFloat().coerceAtLeast(1f)
                heightPx = it.height.toFloat().coerceAtLeast(1f)
            }
            .pointerInput(widthPx, heightPx) {
                detectTapGestures { update(it) }
            }
            .pointerInput(widthPx, heightPx) {
                detectDragGestures(
                    onDragStart = ::update,
                    onDrag = { change, _ ->
                        change.consume()
                        update(change.position)
                    },
                )
            },
    ) {
        Box(
            modifier = Modifier
                .offset {
                    IntOffset(
                        x = (saturation * widthPx - 9.dp.toPx()).roundToInt(),
                        y = ((1f - brightness) * heightPx - 9.dp.toPx()).roundToInt(),
                    )
                }
                .size(18.dp)
                .border(2.dp, Color.White, CircleShape)
                .border(1.dp, Color.Black.copy(alpha = 0.48f), CircleShape),
        )
    }
}

@Composable
fun HuePicker(hue: Float, onHueChanged: (Float) -> Unit) {
    val spectrum = remember { Brush.horizontalGradient((0..6).map { Color.hsv(it * 60f, 1f, 1f) }) }
    AnimatedSlider(
        value = hue.coerceIn(0f, 359.99f),
        range = 0f..359.99f,
        modifier = Modifier.fillMaxWidth(),
        onChange = onHueChanged,
    ) { fraction, held ->
        val radius = 7.dp.toPx()
        drawRoundRect(spectrum, Offset(0f, center.y - radius), Size(size.width, 2 * radius), CornerRadius(radius))
        val thumb = Offset(fraction * size.width, center.y)
        drawCircle(Color.White, (10f + held * 2f).dp.toPx(), thumb)
        drawCircle(Color.hsv(fraction * 359.99f, 1f, 1f), (7f + held * 2f).dp.toPx(), thumb)
    }
}

@Composable
fun EditorContainer(
    title: String,
    action: String,
    onAction: () -> Unit,
    onClose: () -> Unit,
    actionEnabled: Boolean = true,
    typeSwitch: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val editorScrollState = rememberScrollState()
    val typeSlide = LocalEditorTypeSlide.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .animateContentSize(animationSpec = tween(MotionMedium, easing = MotionStandard)),
    ) {
        EditorTopBar(
            title = title,
            onClose = onClose,
            onSave = onAction,
            modifier = Modifier.editorInset(),
            saveEnabled = actionEnabled,
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .fadingScroll(editorScrollState),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Spacer(Modifier.height(4.dp))
            if (typeSwitch != null) {
                Box(typeSlide?.run { Modifier.staysInPlace() } ?: Modifier) { typeSwitch() }
            }
            // Only the fields below the switch slide when it changes the editor type.
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(typeSlide?.run { Modifier.slides() } ?: Modifier),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                content = content,
            )
            Spacer(Modifier.height(56.dp))
        }
    }
}
