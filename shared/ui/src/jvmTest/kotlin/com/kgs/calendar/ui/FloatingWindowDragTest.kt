@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.kgs.calendar.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.kgs.calendar.ui.desktop.CalendarChrome
import com.kgs.calendar.ui.desktop.LocalCalendarChrome
import com.kgs.calendar.ui.theme.KgsCalendarTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The floating window dragged by a mouse that sends 1000 moves a second, at 60 frames a second. */
class FloatingWindowDragTest {
    private var composed = 0
    private var measured = 0
    private var drawn = 0
    private var place = Offset.Zero
    private var size = IntSize.Zero
    private var time = 0L
    private val menu = ItemContextMenuState()
    private val dispatcher = QueueDispatcher()

    private fun scene(weighted: Boolean = true, test: ImageComposeScene.() -> Unit) {
        val scene = ImageComposeScene(1600, 900, coroutineContext = dispatcher) {
            KgsCalendarTheme(darkTheme = false) {
                CompositionLocalProvider(LocalCalendarChrome provides CalendarChrome.Desktop, LocalItemContextMenu provides menu) {
                    DesktopCalendarPopup(
                        Modifier, Color.White, dismiss = {}, back = null, dismissOutside = false, editor = true,
                        preferredHeight = null, weighted = weighted,
                    ) {
                        SideEffect { composed++ }
                        Column(
                            Modifier.fillMaxSize()
                                .onGloballyPositioned { place = it.positionInRoot() }
                                .verticalScroll(rememberScrollState())
                                .layout { measurable, constraints ->
                                    measured++
                                    val placeable = measurable.measure(constraints)
                                    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                                }
                                .drawBehind { drawn++ },
                        ) {
                            repeat(60) { Text("A long event with many notes, line $it") }
                        }
                    }
                }
            }
        }
        try {
            repeat(30) { scene.frame() }
            scene.test()
        } finally {
            scene.close()
            dispatcher.runQueued()
        }
    }

    private fun ImageComposeScene.frame() {
        dispatcher.runQueued()
        time += 16_000_000
        render(time).close()
        dispatcher.runQueued()
    }

    private fun ImageComposeScene.mouse(type: PointerEventType, at: Offset) = sendPointerEvent(type, at, timeMillis = time / 1_000_000)

    /** Where the handle at the window's top is. */
    private fun handle() = place + Offset(240f, -10f)

    @Test
    fun aDragOnlyMovesTheWindow() = scene {
        val grabbed = handle()
        val start = place
        mouse(PointerEventType.Move, grabbed)
        mouse(PointerEventType.Press, grabbed)
        // Past the touch slop, with the handle's pressed and hovered looks settled.
        mouse(PointerEventType.Move, grabbed + Offset(30f, 0f))
        repeat(20) { frame() }
        assertEquals(30f, place.x - start.x, 1f)
        composed = 0
        measured = 0
        drawn = 0
        var pointer = 30f
        repeat(30) {
            repeat(16) {
                pointer += 0.8f
                mouse(PointerEventType.Move, grabbed + Offset(pointer, 0f))
            }
            frame()
            // The offscreen scene may draw a frame's change one frame later. PopupMotionTest checks
            // every single frame.
            val behind = pointer - (place.x - start.x)
            assertTrue(behind in -1f..49f + 16 * 0.8f, "$behind behind in frame $it")
        }
        assertTrue(pointer - (place.x - start.x) > 10f, "no weight")
        mouse(PointerEventType.Release, grabbed + Offset(pointer, 0f))
        repeat(20) { frame() }
        assertEquals(pointer, place.x - start.x, 1f)
        assertEquals(listOf(0, 0, 0), listOf(composed, measured, drawn), "composed, measured and drawn again")
    }

    @Test
    fun crossingTheDraftOnlyMovesTheWindowToo() {
        menu.anchors.drafts["draft"] = Rect(700f, 200f, 900f, 400f)
        scene {
            val grabbed = handle()
            val start = place
            val across = if (start.x < 700f) 1f else -1f
            mouse(PointerEventType.Move, grabbed)
            mouse(PointerEventType.Press, grabbed)
            mouse(PointerEventType.Move, grabbed + Offset(across * 5f, 0f))
            repeat(5) { frame() }
            composed = 0
            measured = 0
            val steps = mutableListOf<Float>()
            for (step in 1..80) {
                if (step <= 40) mouse(PointerEventType.Move, grabbed + Offset(across * step * 18f, 0f))
                val before = place.x
                frame()
                steps += (place.x - before) * across
            }
            mouse(PointerEventType.Release, grabbed + Offset(across * 720f, 0f))
            repeat(30) { frame() }
            assertTrue((place.x - start.x) * across > 600f, "still on its side, at ${place.x}")
            // At 130 px a frame at most, or twice that after a frame drawn late; a jump would be over 600.
            assertTrue(steps.all { it >= 0f && it < 300f }, "$steps")
            assertEquals(listOf(0, 0), listOf(composed, measured), "composed and measured again")
        }
    }

    @Test
    fun withReducedMotionTheWindowIsUnderThePointer() = scene(weighted = false) {
        val grabbed = handle()
        val start = place
        mouse(PointerEventType.Move, grabbed)
        mouse(PointerEventType.Press, grabbed)
        for (step in 1..20) {
            mouse(PointerEventType.Move, grabbed + Offset(step * 10f, 0f))
            frame()
            // Drawn one frame late at most; a window with weight would be further behind.
            assertTrue(step * 10f - (place.x - start.x) in -1f..11f, "at ${place.x - start.x} in step $step")
        }
        frame()
        assertEquals(200f, place.x - start.x, 1f)
        mouse(PointerEventType.Release, grabbed + Offset(200f, 0f))
    }

    @Test
    fun theShadowFadesWithTheWindow() {
        var close: ((() -> Unit) -> Unit)? = null
        var closed by mutableStateOf(false)
        val scene = ImageComposeScene(1000, 900, coroutineContext = dispatcher) {
            KgsCalendarTheme(darkTheme = false) {
                Box(Modifier.fillMaxSize().background(Color.White))
                CompositionLocalProvider(LocalCalendarChrome provides CalendarChrome.Desktop, LocalItemContextMenu provides menu) {
                    // The window is in the middle, 480 wide and 640 high.
                    if (!closed) DesktopCalendarPopup(
                        Modifier, Color.Black, dismiss = {}, back = null, dismissOutside = false, editor = false,
                        preferredHeight = 640.dp,
                    ) { close = LocalSheetCloseAnimator.current }
                }
            }
        }
        /** How dark it is in the window and just below it, from 0 to 1. */
        fun frame(): Pair<Float, Float> {
            dispatcher.runQueued()
            // Short steps: the offscreen scene may draw a frame late, which leaves too few to look at.
            time += 5_000_000
            val image = scene.render(time)
            val pixels = image.toComposeImageBitmap().toPixelMap()
            image.close()
            dispatcher.runQueued()
            return 1f - pixels[500, 600].red to 1f - pixels[500, 776].red
        }
        try {
            val opening = List(80) { frame() }
            val full = opening.last().second
            assertTrue(full > 0.02f, "no shadow at all: $full")
            fun check(phase: String, frames: List<Pair<Float, Float>>) {
                val fading = frames.filter { it.first in 0.4f..0.95f }
                assertTrue(fading.size >= 2, "$phase: $frames")
                fading.forEach { (window, shadow) ->
                    assertTrue(shadow > full * window * 0.5f && shadow < full, "$phase: a window at $window with a shadow of $shadow of $full")
                }
            }
            check("opening", opening)
            close!!.invoke { closed = true }
            check("closing", List(40) { frame() })
        } finally {
            scene.close()
            dispatcher.runQueued()
        }
    }

    /** An editor opened from a card in the agenda, on an unfolded phone and an upright tablet. */
    @Test
    fun afterTheKeyboardTheEditorIsWhereItWas() {
        for (height in listOf(757, 1280)) for (card in listOf(Rect(14f, 300f, 716f, 360f), Rect(14f, 60f, 716f, 120f))) {
            menu.anchors.card = card
            var keyboard by mutableStateOf(0.dp)
            val scene = ImageComposeScene(730, height, coroutineContext = dispatcher) {
                KgsCalendarTheme(darkTheme = false) {
                    CompositionLocalProvider(LocalCalendarChrome provides CalendarChrome.Tablet, LocalItemContextMenu provides menu) {
                        DesktopCalendarPopup(
                            Modifier.padding(bottom = keyboard), Color.White, dismiss = {}, back = null, dismissOutside = false,
                            editor = true, preferredHeight = null,
                        ) { Box(Modifier.fillMaxSize().onGloballyPositioned { place = it.positionInRoot(); size = it.size }) }
                    }
                }
            }
            try {
                repeat(30) { scene.frame() }
                val before = place to size
                // Not squeezed in above or below the card it came from.
                assertTrue(size.height > minOf(height - 80, 740), "${size.height} of $height")
                for (step in 1..10) { keyboard = (step * 30).dp; scene.frame() }
                repeat(30) { scene.frame() }
                assertTrue(place.y + size.height <= height - 300f && size.height > 330, "under the keyboard: $place, $size")
                for (step in 9 downTo 0) { keyboard = (step * 30).dp; scene.frame() }
                repeat(30) { scene.frame() }
                assertEquals(before, place to size)
            } finally {
                scene.close()
                dispatcher.runQueued()
            }
        }
    }
}
