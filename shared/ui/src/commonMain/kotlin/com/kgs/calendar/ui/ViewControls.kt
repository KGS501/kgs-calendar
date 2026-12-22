package com.kgs.calendar.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kgs.calendar.data.settings.ViewOptions
import com.kgs.calendar.ui.platform.onSecondaryClick
import com.kgs.calendar.ui.res.Res
import com.kgs.calendar.ui.res.stringResource
import com.kgs.calendar.ui.sources.displayName

internal val LocalViewOptions = compositionLocalOf { ViewOptions() }
internal val LocalViewControls = staticCompositionLocalOf<ViewControls?> { null }

internal class ViewControls(val settings: SettingsActions) {
    // null while closed. The first toolbar click both configures and enables focus.
    var activateOnSave by mutableStateOf<Boolean?>(null)
    fun configure(activate: Boolean) { activateOnSave = activate }
    fun toggle(options: ViewOptions) {
        if (options.focusCalendars.isEmpty()) configure(true) else settings.toggleFocus()
    }
}

@Composable
internal fun FocusButton() {
    val controls = LocalViewControls.current ?: return
    val options = LocalViewOptions.current
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = Modifier.size(40.dp)
            .clip(CircleShape)
            .background(if (options.focused) colors.primary else Color.Transparent)
            .desktopTooltip(stringResource(Res.string.focus_mode))
            .semantics { toggleableState = ToggleableState(options.focused) }
            .combinedClickable(
                role = Role.Checkbox,
                onClick = { controls.toggle(options) },
                onLongClickLabel = stringResource(Res.string.focus_choose),
                onLongClick = { controls.configure(false) },
            )
            .onSecondaryClick { controls.configure(false) },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Outlined.CenterFocusStrong, stringResource(Res.string.focus_mode), Modifier.size(23.dp),
            tint = if (options.focused) colors.onPrimary else WarmInk,
        )
    }
}

@Composable
internal fun FocusPicker(state: CalendarUiState, controls: ViewControls, options: ViewOptions) {
    val activate = controls.activateOnSave ?: return
    val available = state.collections.filter { it.isEnabled }.mapTo(mutableSetOf()) { it.href }
    var selected by remember { mutableStateOf(options.focusCalendars.intersect(available)) }
    val close = { controls.activateOnSave = null }
    val order = options.sidebarOrder
    val sections = remember(state.calendarGroups, order) { orderedSidebar(state.calendarGroups, order) }
    // Styled like the search's calendar menu: colour dots that fill in when picked, on soft rows.
    KgsAlertDialog(
        onDismissRequest = close,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(Res.string.focus_mode), maxLines = 1)
                explanation(Res.string.focus_choose_help)?.let { help ->
                    Text(
                        help,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 14.sp,
                        lineHeight = 19.sp,
                        fontWeight = FontWeight.Normal,
                    )
                }
            }
        },
        text = {
            val scroll = rememberScrollState()
            val peek = remember { PeekRows() }
            Column(
                Modifier
                    .heightIn(max = 440.dp)
                    .peekHeight(peek, 0.dp)
                    .fadingScroll(scroll),
            ) {
                CompositionLocalProvider(LocalPeekRows provides peek) {
                    sections.forEachIndexed { index, (group, calendars) ->
                        Text(
                            group.displayName().uppercase(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 11.sp,
                            letterSpacing = 0.8.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            modifier = Modifier.peekRow().padding(start = 20.dp, top = if (index == 0) 0.dp else 14.dp, bottom = 4.dp),
                        )
                        calendars.forEach { calendar ->
                            val checked = calendar.href in selected
                            MorphMenuRow(
                                label = calendar.displayName,
                                selected = checked,
                                role = Role.Checkbox,
                                onClick = { selected = if (checked) selected - calendar.href else selected + calendar.href },
                                leading = { picked -> CalendarColorDot(Color(calendar.color), filled = picked) },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !activate || selected.isNotEmpty(), onClick = {
                controls.settings.configureFocus(selected.intersect(available), activate || options.focused)
                close()
            }) { Text(stringResource(Res.string.save)) }
        },
        dismissButton = { TextButton(onClick = close) { Text(stringResource(Res.string.cancel)) } },
    )
}