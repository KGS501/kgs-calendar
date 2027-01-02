package com.kgs.calendar.ui.shell

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.semantics.clearAndSetSemantics
import kotlinx.coroutines.delay

/**
 * The calendar, which stays there under a page over the whole window without being drawn. That spares the
 * work, and Android 10 needs it: its renderer joins the page's plain background with the one of a tablet's
 * pinned tasks, which are drawn after that and so showed through the page. For the same time screen readers
 * don't find the calendar, and the Tab key doesn't go into it.
 */
@Composable
internal fun CalendarUnderPages(shell: CalendarShellUiState, calendar: @Composable () -> Unit) {
    val hidden = shell.calendarHidden
    Box(
        Modifier
            .fillMaxSize()
            .drawWithContent { if (!shell.calendarHidden) drawContent() }
            .then(if (hidden) Modifier.clearAndSetSemantics {} else Modifier)
            .focusProperties { onEnter = { if (shell.calendarHidden) cancelFocusChange() } }
            .focusGroup(),
    ) { calendar() }
}

/**
 * [latest], but while the calendar is [hidden] only once it has stayed the same for a moment. A setting
 * changes the whole calendar under the settings, and doing that at the tap held up the control's own
 * movement. When the page starts to leave, the calendar has [latest] at once.
 */
@Composable
internal fun <T> calmWhileHidden(latest: T, hidden: Boolean): T {
    var shown by remember { mutableStateOf(latest) }
    LaunchedEffect(latest, hidden) {
        if (hidden) delay(HiddenCalendarCalmMillis)
        shown = latest
    }
    return if (hidden) shown else latest
}

/** Longer than the settings' controls take to move. */
internal const val HiddenCalendarCalmMillis = 600L
