package com.kgs.calendar.ui.shell

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.semantics.clearAndSetSemantics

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
