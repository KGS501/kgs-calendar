package com.kgs.calendar.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.kgs.calendar.domain.model.CalendarViewMode
import com.kgs.calendar.ui.CalendarShell
import com.kgs.calendar.ui.CalendarUiState
import com.kgs.calendar.ui.EventEditorSheet
import com.kgs.calendar.ui.editor.EditorDraftStore
import com.kgs.calendar.ui.editor.EditorScheduleState
import com.kgs.calendar.ui.shell.timelineSlotDraftPreview
import com.kgs.calendar.ui.theme.KgsCalendarTheme
import java.awt.AWTEvent
import java.awt.Toolkit
import java.awt.event.AWTEventListener
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalTime

/**
 * Plays the changes between the calendar's views once, and opens the editor, out of sight, shortly after
 * the start.
 *
 * Java runs code slowly until it has run it a few hundred times. Without this, that is what the first
 * animations after each start are spent on: they take about twice as long per frame as later ones, and
 * stutter. It works on the window's own thread, which is the only one Compose may use, so it only goes
 * on while the user does nothing, one short frame at a time, and gives way at once.
 */
suspend fun warmUpAnimations(
    state: CalendarUiState,
    density: Density,
    /** What the window provides around the calendar: its fonts and its layout. */
    surroundings: @Composable (content: @Composable () -> Unit) -> Unit,
    isIdle: () -> Boolean,
) = withContext(Dispatchers.Main) {
    var shown by mutableStateOf(state.copy(selectedView = CalendarViewMode.ThreeDay))
    var editing by mutableStateOf(false)
    // Small, so that hardly any time goes into painting; the code is the same.
    val scene = ImageComposeScene(WarmUpWidth, WarmUpHeight, density, coroutineContext = Dispatchers.Main) {
        surroundings {
            KgsCalendarTheme(themeMode = state.themeMode) {
                Box(Modifier.fillMaxSize()) {
                    CalendarShell(
                        state = shown,
                        onMenu = {},
                        onDateSelected = { shown = shown.copy(selectedDate = it) },
                        onViewSelected = {},
                        onMultiDayCountChanged = {},
                        onToday = {},
                        onSearch = {},
                        onTasks = {},
                        onTaskStatusChanged = { _, _ -> },
                        onEventMoved = { _, _, _, _, _ -> },
                        onTaskMoved = { _, _, _, _, _ -> },
                        onEventMovedAllDay = { _, _, _ -> },
                        onTaskMovedAllDay = { _, _, _ -> },
                        onSlotSelected = { _, _ -> },
                        onAllDaySlotSelected = {},
                        draftEvent = null,
                        onDraftEventChanged = {},
                        onDraftInteraction = {},
                        onDraftTap = {},
                        timelineBottomInset = 0.dp,
                        onDetail = {},
                        overdueTasksExpanded = false,
                        onOverdueTasksExpandedChange = {},
                        showToolbar = false,
                    )
                    if (editing) Box(Modifier.width(WarmUpEditorWidth)) { UnseenEditor(shown) }
                }
            }
        }
    }
    try {
        var time = 0L
        suspend fun play(frames: Int) = repeat(frames) {
            while (!isIdle()) delay(IdleCheckMs)
            time += FrameNanos
            scene.render(time).close()
            // The window draws and takes input in between.
            delay(PauseMs)
        }
        play(WarmUpFramesPerView)
        // It comes up in a single frame, which is the longest there is.
        repeat(WarmUpEditors) {
            editing = true
            play(WarmUpFramesPerEditor)
            editing = false
            play(1)
        }
        for (view in WarmUpViews) {
            shown = shown.copy(selectedView = view)
            play(WarmUpFramesPerView)
        }
    } finally {
        scene.close()
    }
}

/** The editor for a new event, which nobody sees and which keeps nothing. */
@Composable
private fun UnseenEditor(state: CalendarUiState) {
    val drafts = remember { EditorDraftStore() }
    var schedule by remember { mutableStateOf(EditorScheduleState.fromPreview(timelineSlotDraftPreview(state.selectedDate, LocalTime(9, 0), 60))) }
    EventEditorSheet(
        state = state,
        schedule = schedule,
        onScheduleChange = { schedule = it },
        expanded = false,
        initialEvent = null,
        draftStore = drafts,
        draftId = null,
        onSave = {},
        onSwitchToTask = {},
        onClose = {},
    )
}

/** Tells whether the user has left the mouse and the keyboard alone for a moment, until it is closed. */
class UserIdle : AutoCloseable {
    @Volatile
    private var lastInput = System.nanoTime()
    private val listener = AWTEventListener { lastInput = System.nanoTime() }

    init {
        Toolkit.getDefaultToolkit().addAWTEventListener(
            listener,
            AWTEvent.MOUSE_EVENT_MASK or AWTEvent.MOUSE_MOTION_EVENT_MASK or AWTEvent.MOUSE_WHEEL_EVENT_MASK or AWTEvent.KEY_EVENT_MASK,
        )
    }

    fun isIdle(): Boolean = System.nanoTime() - lastInput > IdleAfterNanos

    override fun close() = Toolkit.getDefaultToolkit().removeAWTEventListener(listener)
}

private val WarmUpViews = listOf(
    CalendarViewMode.Day, CalendarViewMode.ThreeDay, CalendarViewMode.Day,
    CalendarViewMode.ThreeDay, CalendarViewMode.Month, CalendarViewMode.ThreeDay, CalendarViewMode.Agenda,
    CalendarViewMode.ThreeDay,
)
private const val WarmUpWidth = 1000
private const val WarmUpHeight = 640
private const val WarmUpFramesPerView = 32
private val WarmUpEditorWidth = 420.dp
private const val WarmUpEditors = 4
private const val WarmUpFramesPerEditor = 4
private const val FrameNanos = 16_000_000L
private const val PauseMs = 6L
private const val IdleCheckMs = 80L
private const val IdleAfterNanos = 700_000_000L
