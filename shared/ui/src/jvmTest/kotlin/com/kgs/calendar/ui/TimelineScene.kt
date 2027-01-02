package com.kgs.calendar.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.kgs.calendar.data.local.entity.EventEntity
import com.kgs.calendar.domain.model.CalendarRange
import com.kgs.calendar.domain.model.CalendarViewMode
import com.kgs.calendar.time.*
import com.kgs.calendar.ui.desktop.CalendarChrome
import com.kgs.calendar.ui.desktop.LocalCalendarChrome
import com.kgs.calendar.ui.theme.KgsCalendarTheme
import java.awt.EventQueue
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Runnable
import kotlinx.datetime.LocalDate
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ImageInfo
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement

/** The timeline drawn offscreen, frame by frame, with a clock the test moves. */
internal class TimelineScene(
    events: List<EventEntity>,
    selectedDate: LocalDate,
    view: CalendarViewMode = CalendarViewMode.ThreeDay,
    draft: DraftEventSelection? = null,
    chrome: CalendarChrome = CalendarChrome.Desktop,
    private val width: Int = 1200,
    private val height: Int = 800,
    landscape: Boolean = true,
    /** Beside the month view, with the transition between them, as in the app. Compose then measures everything in two passes. */
    inMonthTransition: Boolean = false,
    density: Float = 1f,
) : AutoCloseable {
    init {
        check(EventQueue.isDispatchThread()) { "Use the OnMainThread rule" }
    }

    var state by mutableStateOf(
        CalendarUiState(
            events = events,
            selectedDate = selectedDate,
            selectedView = view,
            weekViewEnabled = true,
            fullWeekSwipeEnabled = true,
            loadedDataRange = CalendarRange(selectedDate.minusDays(60), selectedDate.plusDays(60)),
        ),
    )
    var draft by mutableStateOf(draft)
    val menu = ItemContextMenuState()
    val scroll = ScrollState(0)
    private var time = 0L

    /** How long a frame takes. On a slow device a whole movement fits between two of them. */
    var frameMillis = 16L

    /** Whether the start screen still covers the timeline. */
    var startScreenShown = false
    private val dispatcher = QueueDispatcher()
    private val scene = ImageComposeScene(width, height, Density(density), coroutineContext = dispatcher) {
        KgsCalendarTheme(darkTheme = false) {
            CompositionLocalProvider(LocalCalendarChrome provides chrome, LocalItemContextMenu provides menu, LocalStartScreenShown provides { startScreenShown }) {
                // The page the timeline lies on in the app.
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
                MonthTransition(inMonthTransition, state) { state -> TimelineView(
                    state = state,
                    selectedView = state.selectedView,
                    onDateSelected = { this@TimelineScene.state = this@TimelineScene.state.copy(selectedDate = it) },
                    onViewSelected = { this@TimelineScene.state = this@TimelineScene.state.copy(selectedView = it) },
                    onMultiDayCountChanged = {},
                    onTaskStatusChanged = { _, _ -> },
                    onEventMoved = { _, _, _, _, _ -> },
                    onTaskMoved = { _, _, _, _, _ -> },
                    onEventMovedAllDay = { _, _, _ -> },
                    onTaskMovedAllDay = { _, _, _ -> },
                    onSlotSelected = { _, _ -> },
                    onAllDaySlotSelected = {},
                    draftEvent = this@TimelineScene.draft,
                    onDraftEventChanged = { this@TimelineScene.draft = it },
                    onDraftInteraction = {},
                    onDraftTap = {},
                    timelineBottomInset = 0.dp,
                    onDetail = {},
                    timeScroll = scroll,
                    hourHeightDp = HourHeight,
                    onHourHeightChange = {},
                    initialTimeScrollApplied = true,
                    onInitialTimeScrollApplied = {},
                    monthMorphDay = state.selectedDate,
                    isLandscape = landscape,
                ) }
            }
        }
    }

    fun render() = draw().close()

    private fun draw(): org.jetbrains.skia.Image {
        dispatcher.runQueued()
        return scene.render(nextTime()).also { dispatcher.runQueued() }
    }

    private fun nextTime(): Long {
        time += frameMillis * 1_000_000L
        return time
    }

    fun frame(): Bitmap {
        val image = draw()
        return Bitmap.makeFromImage(image).also { image.close() }
    }

    fun settle(frames: Int = 60): Bitmap {
        repeat(frames - 1) { frame().close() }
        return frame()
    }

    fun click(at: Offset) {
        press(at)
        release(at)
    }

    fun press(at: Offset) {
        pointer(PointerEventType.Move, at)
        pointer(PointerEventType.Press, at)
    }

    fun move(to: Offset) = pointer(PointerEventType.Move, to)

    fun release(at: Offset) = pointer(PointerEventType.Release, at)

    /** How far the first of the chosen days is from its place. */
    fun offsetOfSelectedDay(): Int? {
        fun find(node: SemanticsNode): Int? =
            node.config.getOrNull(TimelineSelectedDayOffsetPxSemanticsKey) ?: node.children.firstNotNullOfOrNull(::find)
        return scene.semanticsOwners.firstNotNullOfOrNull { find(it.unmergedRootSemanticsNode) }
    }

    /** At the time of the scene, so that a swipe is as fast in every run. */
    private fun pointer(type: PointerEventType, at: Offset) = scene.sendPointerEvent(type, at, timeMillis = time / 1_000_000)

    override fun close() {
        scene.close()
        // Compose ends in the queue. Until then it keeps the scene, and a few hundred of them fill the memory.
        dispatcher.runQueued()
    }

    companion object {
        const val HourHeight = 52f
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun MonthTransition(present: Boolean, state: CalendarUiState, timeline: @Composable (CalendarUiState) -> Unit) {
    if (!present) return timeline(state)
    // While it leaves, the timeline keeps what it showed last.
    val last = remember { arrayOf(state) }
    if (state.selectedView != CalendarViewMode.Month) last[0] = state
    SharedTransitionLayout {
        AnimatedContent(
            targetState = state.selectedView == CalendarViewMode.Month,
            transitionSpec = {
                (fadeIn(tween(MorphDurationMs, easing = MorphEasing)) togetherWith fadeOut(tween(MorphDurationMs, easing = MorphEasing)))
                    .using(SizeTransform(clip = false))
            },
        ) { month ->
            CompositionLocalProvider(
                LocalSharedTransitionScope provides this@SharedTransitionLayout,
                LocalMorphAnimatedVisibilityScope provides this,
            ) {
                if (month) MonthView(state, {}, {}, state.selectedDate, null, {}, {}) else timeline(last[0])
            }
        }
    }
}

/**
 * Runs each test on the thread Compose works on in the app. Compose reports changed states from there. To a frame that
 * is drawn on another thread at that moment they may come too late: a part of it stays behind and jumps in the next.
 */
class OnMainThread : TestRule {
    override fun apply(test: Statement, description: Description) = object : Statement() {
        override fun evaluate() {
            var result = Result.success(Unit)
            EventQueue.invokeAndWait { result = runCatching { test.evaluate() } }
            result.getOrThrow()
        }
    }
}

/**
 * Runs coroutines one after the other, as the app's main thread does. Compose's own default for
 * offscreen scenes runs them on the spot, which hides mistakes that depend on their order.
 */
internal class QueueDispatcher : CoroutineDispatcher() {
    private val queue = ConcurrentLinkedQueue<Runnable>()

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        queue += block
    }

    fun runQueued() {
        while (true) (queue.poll() ?: return).run()
    }
}

internal fun timedEvent(id: String, date: LocalDate, start: Int, end: Int, color: Int, title: String = id, allDay: Boolean = false) = EventEntity(
    uid = id, collectionHref = "mine", resourceHref = "mine/$id", title = title, description = null, location = null,
    startsAtMillis = date.atTime(start, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
    endsAtMillis = date.atTime(end, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
    allDay = allDay, recurrenceRule = null, isRecurring = false, color = color,
)

/**
 * Where [color] is, down to [untilY], to the exact shade: something see-through or fading has none of it.
 * Small text may have none either, as its strokes are thinner than a pixel: allow it to be [off] a little.
 */
internal fun Bitmap.boundsOf(color: Int, untilY: Int = height, off: Int = 0): androidx.compose.ui.unit.IntRect? {
    val pixels = java.nio.ByteBuffer.wrap(checkNotNull(readPixels(ImageInfo.makeN32Premul(width, height))))
        .order(java.nio.ByteOrder.LITTLE_ENDIAN).asIntBuffer()
    var left = Int.MAX_VALUE; var top = Int.MAX_VALUE; var right = -1; var bottom = -1
    for (y in 0 until untilY) for (x in 0 until width) if (isNear(pixels[y * width + x], color, off)) {
        if (x < left) left = x
        if (x > right) right = x
        if (y < top) top = y
        if (y > bottom) bottom = y
    }
    return if (right < 0) null else androidx.compose.ui.unit.IntRect(left, top, right + 1, bottom + 1)
}

private fun isNear(pixel: Int, color: Int, off: Int) = pixel == color ||
    off > 0 && listOf(16, 8, 0).all { kotlin.math.abs((pixel shr it and 255) - (color shr it and 255)) <= off }
