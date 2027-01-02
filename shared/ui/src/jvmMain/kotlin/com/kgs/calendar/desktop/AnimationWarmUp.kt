package com.kgs.calendar.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.asComposeCanvas
import androidx.compose.ui.graphics.drawscope.draw
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.kgs.calendar.domain.model.CalendarViewMode
import com.kgs.calendar.time.now
import com.kgs.calendar.ui.CalendarShell
import com.kgs.calendar.ui.CalendarUiState
import com.kgs.calendar.ui.DesktopCalendarPopup
import com.kgs.calendar.ui.DraftEventSelection
import com.kgs.calendar.ui.EventEditorSheet
import com.kgs.calendar.ui.desktop.DesktopYearView
import com.kgs.calendar.ui.editor.EditorDraftStore
import com.kgs.calendar.ui.editor.EditorScheduleState
import com.kgs.calendar.ui.shell.newEventSchedule
import com.kgs.calendar.ui.theme.KgsCalendarTheme
import java.awt.AWTEvent
import java.awt.Toolkit
import java.awt.event.AWTEventListener
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import org.jetbrains.skia.Picture
import org.jetbrains.skia.PictureRecorder
import org.jetbrains.skia.Rect
import org.jetbrains.skia.impl.use

/**
 * Plays the changes between the calendar's views once, out of sight, shortly after the start.
 *
 * Java runs code slowly until it has run it a few hundred times. Without this, that is what the first
 * animations after each start are spent on: they take about twice as long per frame as later ones, and
 * stutter. It works on the window's own thread, which is the only one Compose may use, so it only goes
 * on while the user does nothing, one short frame at a time, and gives way at once.
 *
 * The graphics card needs its programs, too: one for every kind of drawing, which takes it up to 150 ms
 * when it comes up for the first time. So each picture also goes to [drawUnseen], and all views and the
 * editor come up once, in a hurry, before the changes are played in full.
 */
suspend fun warmUpAnimations(
    state: CalendarUiState,
    density: Density,
    /** What the window provides around the calendar: its fonts and its layout. */
    surroundings: @Composable (content: @Composable () -> Unit) -> Unit,
    isIdle: () -> Boolean,
    /** Draws a picture of the given size like the window does, out of sight. */
    drawUnseen: suspend (picture: Picture, width: Int, height: Int) -> Unit = { _, _, _ -> },
) = withContext(Dispatchers.Main) {
    var shown by mutableStateOf(state.copy(selectedView = CalendarViewMode.ThreeDay))
    var year by mutableStateOf(false)
    var editor by mutableStateOf<EditorScheduleState?>(null)
    var frame by mutableIntStateOf(0)
    var drawn: Picture? = null
    // Large enough for the whole editor.
    val width = (WarmUpWidthDp * density.density).roundToInt()
    val height = (WarmUpHeightDp * density.density).roundToInt()
    val scene = ImageComposeScene(width, height, density, coroutineContext = Dispatchers.Main) {
        surroundings {
            KgsCalendarTheme(themeMode = state.themeMode) {
                Box(
                    Modifier.fillMaxSize().drawWithContent {
                        // For drawUnseen, instead of the scene's own image, which the processor would paint.
                        // Anew for every frame, also when only something within has changed.
                        frame
                        PictureRecorder().use { recorder ->
                            val canvas = recorder.beginRecording(Rect.makeWH(size.width, size.height)).asComposeCanvas()
                            draw(this, layoutDirection, canvas, size) { this@drawWithContent.drawContent() }
                            drawn = recorder.finishRecordingAsPicture()
                        }
                    },
                ) {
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
                        draftEvent = editor?.lastValidPreview?.let { DraftEventSelection(it.date, it.start, it.end) },
                        onDraftEventChanged = {},
                        onDraftInteraction = {},
                        onDraftTap = {},
                        timelineBottomInset = 0.dp,
                        onDetail = {},
                        overdueTasksExpanded = false,
                        onOverdueTasksExpandedChange = {},
                        showToolbar = false,
                        yearViewOpen = year,
                        yearView = { morphDay, onOpenDay -> UnseenYear(shown, morphDay, onOpenDay) },
                    )
                    editor?.let { UnseenEditor(shown, it) }
                }
            }
        }
    }
    try {
        var time = 0L
        suspend fun play(frames: Int, frameNanos: Long) = repeat(frames) {
            while (!isIdle()) delay(IdleCheckMs)
            time += frameNanos
            frame++
            scene.render(time).close()
            drawn?.use { drawUnseen(it, width, height) }
            drawn = null
            // The window draws and takes input in between.
            delay(PauseMs)
        }
        suspend fun glance() = play(FirstLookFrames, FirstLookFrameNanos)
        for (view in FirstLookViews) {
            shown = shown.copy(selectedView = view)
            glance()
        }
        year = true
        glance()
        year = false
        editor = newEventSchedule(shown.selectedDate, LocalTime.now(), state.defaultEventDurationMinutes)
        // The window fades in, and half faded it is drawn in another way.
        play(EditorFrames, FrameNanos)
        editor = null
        for (view in WarmUpViews) {
            shown = shown.copy(selectedView = view)
            play(WarmUpFramesPerView, FrameNanos)
        }
    } finally {
        scene.close()
    }
}

@Composable
private fun UnseenYear(state: CalendarUiState, morphDay: LocalDate, onOpenDay: (LocalDate) -> Unit) {
    DesktopYearView(
        selectedDate = state.selectedDate,
        firstDayOfWeek = state.firstDayOfWeek,
        today = state.selectedDate,
        taskColorMode = state.taskColorMode,
        morphDay = morphDay,
        dateRequest = null,
        scrollStep = null,
        observeRange = { _, _ -> flowOf(state.events to state.datedTasks) },
        onYearShown = {},
        onOpenDay = onOpenDay,
        remembered = null,
        onRemember = {},
    )
}

/** The window with the editor for a new event, which nobody sees and which keeps nothing. */
@Composable
private fun UnseenEditor(state: CalendarUiState, new: EditorScheduleState) {
    val drafts = remember { EditorDraftStore() }
    var schedule by remember { mutableStateOf(new) }
    DesktopCalendarPopup(
        modifier = Modifier,
        color = MaterialTheme.colorScheme.surface,
        dismiss = {},
        back = null,
        dismissOutside = false,
        editor = false,
        preferredHeight = null,
        weighted = false,
    ) {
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
}

/** Tells whether the user has left the mouse and the keyboard alone for a moment, until it is closed. */
class UserIdle(private val afterMs: Long = 700) : AutoCloseable {
    @Volatile
    private var lastInput = System.nanoTime()
    private val listener = AWTEventListener { lastInput = System.nanoTime() }

    init {
        Toolkit.getDefaultToolkit().addAWTEventListener(
            listener,
            AWTEvent.MOUSE_EVENT_MASK or AWTEvent.MOUSE_MOTION_EVENT_MASK or AWTEvent.MOUSE_WHEEL_EVENT_MASK or AWTEvent.KEY_EVENT_MASK,
        )
    }

    fun isIdle(): Boolean = System.nanoTime() - lastInput >= afterMs * 1_000_000

    override fun close() = Toolkit.getDefaultToolkit().removeAWTEventListener(listener)
}

private val WarmUpViews = listOf(
    CalendarViewMode.ThreeDay, CalendarViewMode.Day, CalendarViewMode.ThreeDay, CalendarViewMode.Day,
    CalendarViewMode.ThreeDay, CalendarViewMode.Month, CalendarViewMode.ThreeDay, CalendarViewMode.Agenda,
    CalendarViewMode.ThreeDay,
)
private val FirstLookViews = listOf(
    CalendarViewMode.ThreeDay, CalendarViewMode.Month, CalendarViewMode.Agenda, CalendarViewMode.Day, CalendarViewMode.ThreeDay,
)
private const val FirstLookFrames = 4
private const val FirstLookFrameNanos = 120_000_000L
private const val EditorFrames = 14
private const val WarmUpWidthDp = 800
private const val WarmUpHeightDp = 800
private const val WarmUpFramesPerView = 32
private const val FrameNanos = 16_000_000L
private const val PauseMs = 6L
private const val IdleCheckMs = 80L
