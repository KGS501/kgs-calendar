package com.kgs.calendar.ui

import com.kgs.calendar.ui.scrollEdges
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.kgs.calendar.data.settings.ViewOptions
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
    IconToggleButton(
        checked = options.focused,
        onCheckedChange = { controls.toggle(options) },
        modifier = Modifier.size(40.dp),
        colors = IconButtonDefaults.iconToggleButtonColors(
            contentColor = WarmInk,
            checkedContainerColor = MaterialTheme.colorScheme.primary,
            checkedContentColor = MaterialTheme.colorScheme.onPrimary,
        ),
    ) {
        Icon(Icons.Outlined.CenterFocusStrong, stringResource(Res.string.focus_mode), Modifier.size(23.dp))
    }
}

@Composable
internal fun FocusPicker(state: CalendarUiState, controls: ViewControls, options: ViewOptions) {
    val activate = controls.activateOnSave ?: return
    val available = state.collections.filter { it.isEnabled }.mapTo(mutableSetOf()) { it.href }
    var selected by remember { mutableStateOf(options.focusCalendars.intersect(available)) }
    val close = { controls.activateOnSave = null }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(Res.string.focus_choose)) },
        text = {
            val listState = androidx.compose.foundation.lazy.rememberLazyListState()
            LazyColumn(Modifier.heightIn(max = 420.dp).scrollEdges(listState), state = listState) {
                state.calendarGroups.forEach { group ->
                    val calendars = group.collections.filter { it.isEnabled }
                    if (calendars.isNotEmpty()) {
                        item { Text(group.displayName(), style = MaterialTheme.typography.labelLarge) }
                        items(calendars, key = { it.href }) { calendar ->
                            val checked = calendar.href in selected
                            Row(
                                Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox) {
                                    selected = if (it) selected + calendar.href else selected - calendar.href
                                }.padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(checked, null)
                                Spacer(Modifier.width(10.dp))
                                Text(calendar.displayName)
                            }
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
