@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package com.kgs.calendar.ui

import com.kgs.calendar.time.*
import kotlinx.datetime.*
import com.kgs.calendar.ui.res.StringResource
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CalendarLocale
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerFormatter
import androidx.compose.material3.DatePickerState
import androidx.compose.material3.DisplayMode
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.runtime.CompositionLocalProvider
import com.kgs.calendar.ui.components.ClearableOutlinedTextField as OutlinedTextField
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import com.kgs.calendar.time.DateTimeFormatter
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import com.kgs.calendar.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.kgs.calendar.ui.res.Res
import com.kgs.calendar.ui.editor.EditorScheduleState
import com.kgs.calendar.ui.time.LocalCalendarTimeSnapshot
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import com.kgs.calendar.time.AppLocale as Locale
import kotlinx.datetime.LocalTime
import com.kgs.calendar.time.ZoneOffset
import kotlin.math.max
import kotlin.math.min
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import com.kgs.calendar.ui.theme.MaxAppFontScale
import androidx.compose.material3.TimePickerLayoutType
import com.kgs.calendar.ui.platform.ProvidePlatformLocale
import com.kgs.calendar.ui.platform.bestDateTimePattern
import com.kgs.calendar.ui.platform.toCalendarLocale

@Composable
fun ReadOnlyEditorNotice(title: String) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            title.ifBlank { stringResource(Res.string.no_title) },
            color = WarmInk,
            fontSize = 22.sp,
            lineHeight = 25.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            stringResource(Res.string.read_only_editor_notice),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 13.sp,
            lineHeight = 17.sp,
        )
    }
}

@Composable
fun NoWritableSourceNotice(
    title: String,
    body: String,
    action: String,
    onAction: () -> Unit,
) {
    Column(
        modifier = Modifier
            .editorInset()
            .fillMaxWidth()
            .padding(top = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            title,
            color = WarmInk,
            fontSize = 20.sp,
            lineHeight = 24.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            body,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 14.sp,
            lineHeight = 19.sp,
        )
        TextButton(
            onClick = onAction,
            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 6.dp),
        ) {
            Text(
                action,
                color = MaterialTheme.colorScheme.primary,
                fontSize = 15.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.SemiBold,
                textDecoration = TextDecoration.Underline,
            )
        }
    }
}

@Composable
fun InvalidTimeRangeDialog(
    onDismiss: () -> Unit,
    message: StringResource = Res.string.invalid_time_range_message,
) {
    KgsAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(appString(Res.string.invalid_time_range_title)) },
        text = { Text(appString(message)) },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(appString(Res.string.ok))
            }
        },
        containerColor = popupSurfaceColor(),
    )
}

@Composable
fun EventScheduleEditor(
    schedule: EditorScheduleState,
    onScheduleChange: (EditorScheduleState) -> Unit,
    endIsError: Boolean = false,
) {
    Column(
        modifier = Modifier.animateContentSize(animationSpec = tween(MotionMedium, easing = MotionStandard)),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        EditorScheduleLine(label = stringResource(Res.string.start)) {
            DatePickerField(
                value = schedule.startDateText,
                onValueChange = { onScheduleChange(schedule.moveEventStart(dateText = it)) },
                label = stringResource(Res.string.start_date),
                modifier = Modifier.weight(1f).testTag("editor-start-date"),
            )
            AnimatedVisibility(
                visible = !schedule.allDay,
                enter = fadeIn(animationSpec = tween(MotionMedium, easing = MotionStandard)) +
                    expandHorizontally(animationSpec = tween(MotionMedium, easing = MotionStandard), expandFrom = Alignment.Start),
                exit = fadeOut(animationSpec = tween(MotionShort, easing = MotionStandardAccelerate)) +
                    shrinkHorizontally(animationSpec = tween(MotionShort, easing = MotionStandardAccelerate), shrinkTowards = Alignment.Start),
            ) {
                TimePickerField(
                    value = schedule.startTimeText,
                    onValueChange = { onScheduleChange(schedule.moveEventStart(timeText = it)) },
                    label = stringResource(Res.string.start),
                    modifier = Modifier.width(editorTimeChipWidth()).testTag("editor-start-time"),
                )
            }
        }
        EditorScheduleLine(label = stringResource(Res.string.end)) {
            DatePickerField(
                value = schedule.endDateText,
                onValueChange = { onScheduleChange(schedule.copy(endDateText = it).recalculatePreview()) },
                label = stringResource(Res.string.end_date),
                isError = endIsError,
                modifier = Modifier.weight(1f).testTag("editor-end-date"),
            )
            AnimatedVisibility(
                visible = !schedule.allDay,
                enter = fadeIn(animationSpec = tween(MotionMedium, easing = MotionStandard)) +
                    expandHorizontally(animationSpec = tween(MotionMedium, easing = MotionStandard), expandFrom = Alignment.Start),
                exit = fadeOut(animationSpec = tween(MotionShort, easing = MotionStandardAccelerate)) +
                    shrinkHorizontally(animationSpec = tween(MotionShort, easing = MotionStandardAccelerate), shrinkTowards = Alignment.Start),
            ) {
                TimePickerField(
                    value = schedule.endTimeText,
                    onValueChange = { onScheduleChange(schedule.copy(endTimeText = it).recalculatePreview()) },
                    label = stringResource(Res.string.end),
                    isError = endIsError,
                    modifier = Modifier.width(editorTimeChipWidth()).testTag("editor-end-time"),
                )
            }
        }
    }
}

private val EditorTimeChipWidth = 76.dp

/** The width of a time chip, which grows with the font so the time is never cut off. */
@Composable
fun editorTimeChipWidth(): Dp =
    EditorTimeChipWidth * LocalDensity.current.fontScale.coerceIn(1f, MaxAppFontScale)

/**
 * One line of a schedule: a short label such as "Start", then its date and time chips. With a
 * large font the label sits above the chips, so the date keeps room for its text.
 */
@Composable
fun EditorScheduleLine(
    label: String,
    content: @Composable RowScope.() -> Unit,
) {
    val labelAbove = LocalDensity.current.fontScale > EditorScheduleLabelAboveFontScale
    val labelText: @Composable (Modifier) -> Unit = { modifier ->
        Text(
            label,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 14.sp,
            lineHeight = 18.sp,
            maxLines = 1,
            softWrap = false,
            modifier = modifier,
        )
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(animationSpec = tween(MotionMedium, easing = MotionStandard)),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (labelAbove) labelText(Modifier.padding(start = 4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!labelAbove) labelText(Modifier.width(48.dp))
            content()
        }
    }
}

private const val EditorScheduleLabelAboveFontScale = 1.15f

@Composable
fun editorDateLabel(isoDate: String): String {
    val locale = LocalAppLocale.current
    val today = LocalCalendarTimeSnapshot.current.today
    return remember(isoDate, locale, today) { formatEditorDate(isoDate, locale, today) }
}

/**
 * The weekday with a short date in the locale's own order, e.g. "Thu, Oct 22" or "Do., 22. Okt.";
 * the year is added when it is not the current one.
 */
fun formatEditorDate(isoDate: String, locale: Locale, today: LocalDate = LocalDate.now()): String =
    runCatching {
        val date = LocalDate.parse(isoDate)
        val skeleton = if (date.year == today.year) "EEEdMMM" else "EEEdMMMy"
        date.format(DateTimeFormatter.ofPattern(com.kgs.calendar.ui.platform.bestDateTimePattern(locale, skeleton), locale))
    }.getOrDefault(isoDate)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DatePickerField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
    supportingText: String? = null,
    showLabel: Boolean = false,
    containerColor: Color = MaterialTheme.colorScheme.surface,
) {
    var dialogOpen by remember { mutableStateOf(false) }
    PickerOutlinedField(
        value = editorDateLabel(value),
        label = label,
        onClick = { dialogOpen = true },
        isError = isError,
        supportingText = supportingText,
        showLabel = showLabel,
        containerColor = containerColor,
        modifier = modifier,
    )
    if (dialogOpen) {
        val initialDate = runCatching { LocalDate.parse(value) }.getOrDefault(LocalCalendarTimeSnapshot.current.today)
        val locale = LocalAppLocale.current
        val pickerState = remember {
            DatePickerState(
                locale = locale.toCalendarLocale(),
                initialSelectedDateMillis = initialDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            )
        }
        PickerPopupTheme {
            DatePickerDialog(
                onDismissRequest = { dialogOpen = false },
                confirmButton = {
                    TextButton(
                        onClick = {
                            pickerState.selectedDateMillis?.let { millis ->
                                onValueChange(Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate().toString())
                            }
                            dialogOpen = false
                        },
                    ) {
                        Text(stringResource(Res.string.apply))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { dialogOpen = false }) {
                        Text(stringResource(Res.string.cancel))
                    }
                },
            ) {
                DatePickerContent(pickerState)
            }
        }
    }
}

/**
 * The date picker in the app's language and with its first day of the week. It leaves out its header where the
 * window is too low for it. Typing a date is Material's.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DatePickerContent(state: DatePickerState) {
    val locale = LocalAppLocale.current
    // A dialog on Android starts over with the system's language.
    ProvidePlatformLocale(locale) {
        BoxWithConstraints {
            // Typing a date takes little room.
            val header = if (state.displayMode == DisplayMode.Input) DatePickerHeader.Full else datePickerHeader(maxHeight, LocalDensity.current.fontScale)
            val formatter = remember(locale) { AppDatePickerFormatter(locale) }
            val title: @Composable () -> Unit = {
                Text(stringResource(Res.string.choose_date), modifier = Modifier.padding(start = 24.dp, end = 12.dp, top = 16.dp))
            }
            val date: @Composable () -> Unit = {
                // Large enough as it is: with larger text the year no longer fits beside the button.
                val style = LocalTextStyle.current
                val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
                ProvideTextStyle(style.copy(fontSize = style.fontSize / fontScale, lineHeight = style.lineHeight / fontScale)) {
                    DatePickerDefaults.DatePickerHeadline(
                        selectedDateMillis = state.selectedDateMillis,
                        displayMode = state.displayMode,
                        dateFormatter = formatter,
                        modifier = Modifier.padding(start = 24.dp, end = 12.dp, top = if (header == DatePickerHeader.Full) 0.dp else 12.dp, bottom = 12.dp),
                    )
                }
            }
            AnimatedContent(state.displayMode, label = "datePickerMode") { mode ->
                if (mode == DisplayMode.Input) {
                    DatePicker(
                        state = state,
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        dateFormatter = formatter,
                        title = title,
                        headline = date,
                    )
                } else {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        if (header != DatePickerHeader.None) {
                            DatePickerTop(title.takeIf { header == DatePickerHeader.Full }, date, onType = { state.displayMode = DisplayMode.Input })
                        }
                        DatePickerMonths(state, formatter, LocalFirstDayOfWeek.current)
                    }
                }
            }
        }
    }
}

/** The title, the chosen date and the button to type it instead, like the top of Material's date picker. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DatePickerTop(title: (@Composable () -> Unit)?, date: @Composable () -> Unit, onType: () -> Unit) {
    val colors = DatePickerDefaults.colors()
    Column(
        modifier = Modifier.fillMaxWidth().then(if (title != null) Modifier.heightIn(min = 119.dp) else Modifier),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        if (title != null) {
            CompositionLocalProvider(LocalContentColor provides colors.titleContentColor) {
                ProvideTextStyle(MaterialTheme.typography.labelLarge, title)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                CompositionLocalProvider(LocalContentColor provides colors.headlineContentColor) {
                    ProvideTextStyle(MaterialTheme.typography.headlineLarge, date)
                }
            }
            IconButton(onClick = onType, modifier = Modifier.padding(end = 12.dp, bottom = 12.dp)) {
                Icon(Icons.Default.Edit, stringResource(Res.string.date_picker_type_date), tint = colors.navigationContentColor)
            }
        }
    }
    HorizontalDivider(color = colors.dividerColor)
}

/** What the date picker shows above its month. */
internal enum class DatePickerHeader { Full, Date, None }

/** The most that fits above the month into [height], which is the dialog's without its buttons. */
internal fun datePickerHeader(height: Dp, fontScale: Float): DatePickerHeader {
    // The month's name, the weekdays and six weeks. The full header is at least 120 dp high, less a rounded pixel.
    val month = 56.dp + 48.dp * 7
    val date = 40.dp + 12.dp + 1.dp
    val title = 16.dp + 20.dp * fontScale
    return when {
        height >= month + maxOf(title + date, 119.dp) -> DatePickerHeader.Full
        height >= month + date + 12.dp -> DatePickerHeader.Date
        else -> DatePickerHeader.None
    }
}

/** Dates in the app's language, written as elsewhere in the app; Material takes the system's language on iOS. */
@OptIn(ExperimentalMaterial3Api::class)
private class AppDatePickerFormatter(private val appLocale: Locale) : DatePickerFormatter {
    private val locale = appLocale.toCalendarLocale()
    private val formatter = DatePickerDefaults.dateFormatter()

    override fun formatMonthYear(monthMillis: Long?, locale: CalendarLocale): String? = formatter.formatMonthYear(monthMillis, this.locale)

    override fun formatDate(dateMillis: Long?, locale: CalendarLocale, forContentDescription: Boolean): String? =
        if (dateMillis == null || forContentDescription) {
            formatter.formatDate(dateMillis, this.locale, forContentDescription)
        } else {
            Instant.ofEpochMilli(dateMillis).atZone(ZoneOffset.UTC).toLocalDate()
                .format(DateTimeFormatter.ofPattern(bestDateTimePattern(appLocale, "dMMMy"), appLocale))
        }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimePickerField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
    supportingText: String? = null,
) {
    var dialogOpen by remember { mutableStateOf(false) }
    PickerOutlinedField(
        value = value,
        label = label,
        onClick = { dialogOpen = true },
        isError = isError,
        supportingText = supportingText,
        modifier = modifier,
    )
    if (dialogOpen) {
        val initialTime = runCatching { LocalTime.parse(value) }.getOrDefault(LocalTime.now())
        val pickerState = rememberTimePickerState(
            initialHour = initialTime.hour,
            initialMinute = initialTime.minute,
            is24Hour = true,
        )
        Dialog(onDismissRequest = { dialogOpen = false }) {
            PickerPopupTheme {
                Surface(
                    modifier = Modifier.widthIn(min = 328.dp, max = 360.dp).dialogEntrance(),
                    shape = RoundedCornerShape(26.dp),
                    color = popupSurfaceColor(),
                    tonalElevation = 6.dp,
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            stringResource(Res.string.choose_time),
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 18.sp,
                            lineHeight = 22.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        val accent = WarmBrown
                        val accentContainer = accentContainerColor()
                        val onAccent = if (accent.isDark()) Color.White else Color(0xFF1C1A18)
                        val onAccentContainer = if (accentContainer.isDark()) Color.White else Color(0xFF1C1A18)
                        TimePicker(
                            state = pickerState,
                            // The dialog is narrow; the side-by-side layout of wide or landscape windows doesn't fit.
                            layoutType = TimePickerLayoutType.Vertical,
                            colors = TimePickerDefaults.colors(
                                clockDialColor = popupControlSurfaceColor(),
                                selectorColor = accent,
                                containerColor = popupSurfaceColor(),
                                periodSelectorBorderColor = MaterialTheme.colorScheme.outline,
                                clockDialSelectedContentColor = onAccent,
                                clockDialUnselectedContentColor = MaterialTheme.colorScheme.onSurface,
                                periodSelectorSelectedContainerColor = accentContainer,
                                periodSelectorUnselectedContainerColor = popupControlSurfaceColor(),
                                periodSelectorSelectedContentColor = onAccentContainer,
                                periodSelectorUnselectedContentColor = MaterialTheme.colorScheme.onSurface,
                                timeSelectorSelectedContainerColor = accentContainer,
                                timeSelectorUnselectedContainerColor = popupControlSurfaceColor(),
                                timeSelectorSelectedContentColor = onAccentContainer,
                                timeSelectorUnselectedContentColor = MaterialTheme.colorScheme.onSurface,
                            ),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TextButton(onClick = { dialogOpen = false }) {
                                Text(stringResource(Res.string.cancel))
                            }
                            TextButton(
                                onClick = {
                                    onValueChange(LocalTime.of(pickerState.hour, pickerState.minute).toString())
                                    dialogOpen = false
                                },
                            ) {
                                Text(stringResource(Res.string.apply))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PickerPopupTheme(content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val popupSurface = popupSurfaceColor()
    val controlSurface = popupControlSurfaceColor()
    val accentContainer = accentContainerColor()
    val onAccent = if (WarmBrown.isDark()) Color.White else Color(0xFF1C1A18)
    val onAccentContainer = if (accentContainer.isDark()) Color.White else Color(0xFF1C1A18)
    MaterialTheme(
        colorScheme = colors.copy(
            primary = WarmBrown,
            onPrimary = onAccent,
            primaryContainer = accentContainer,
            onPrimaryContainer = onAccentContainer,
            secondary = WarmBrown,
            onSecondary = onAccent,
            secondaryContainer = accentContainer,
            onSecondaryContainer = onAccentContainer,
            tertiary = WarmBrown,
            onTertiary = onAccent,
            tertiaryContainer = accentContainer,
            onTertiaryContainer = onAccentContainer,
            surface = popupSurface,
            surfaceVariant = controlSurface,
            surfaceContainerLowest = popupSurface,
            surfaceContainerLow = popupSurface,
            surfaceContainer = popupSurface,
            surfaceContainerHigh = popupSurface,
            surfaceContainerHighest = controlSurface,
        ),
        typography = MaterialTheme.typography,
        content = content,
    )
}

/** A date or time as a tappable chip on the editor card; [label] names it for screen readers. */
@Composable
fun PickerOutlinedField(
    value: String,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
    supportingText: String? = null,
    showLabel: Boolean = false,
    containerColor: Color = MaterialTheme.colorScheme.surface,
) {
    val shape = RoundedCornerShape(14.dp)
    val error = MaterialTheme.colorScheme.error
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (showLabel) {
            Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp, lineHeight = 16.sp)
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 44.dp)
                .clip(shape)
                .background(if (isError) error.copy(alpha = 0.12f) else containerColor)
                .clickable(onClickLabel = label, role = Role.Button, onClick = onClick)
                .semantics { contentDescription = "$label: $value" }
                .padding(horizontal = 12.dp, vertical = 10.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(
                value,
                color = if (isError) error else WarmInk,
                fontSize = 16.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (supportingText != null) {
            Text(supportingText, color = if (isError) error else MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, lineHeight = 15.sp)
        }
    }
}
