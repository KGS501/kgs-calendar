package com.kgs.calendar.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import com.kgs.calendar.ui.theme.LocalAppFontFamily
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kgs.calendar.data.local.entity.EventEntity
import com.kgs.calendar.domain.model.CalendarViewMode
import com.kgs.calendar.time.*
import com.kgs.calendar.ui.desktop.CalendarChrome
import com.kgs.calendar.ui.theme.KgsCalendarTheme
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDate
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ImageInfo
import org.junit.Rule

/** The switch between the 1-day and the multi-day view lays out only the days in sight. Nobody may see that. */
class DaySwitchTest {
    @get:Rule
    val onMainThread = OnMainThread()

    private val wednesday = LocalDate(2026, 11, 4)
    private val pink = 0xFFD81B60.toInt()
    private val teal = 0xFF00897B.toInt()

    private companion object {
        /** How long a switch takes at the most, with its first and last frames, which don't move. */
        const val SwitchFrames = 34
    }

    private class Device(val name: String, val chrome: CalendarChrome, val width: Int, val height: Int, val days: Int, val landscape: Boolean = true)

    private val devices = listOf(
        Device("phone", CalendarChrome.Mobile, 400, 700, days = 3, landscape = false),
        Device("foldable", CalendarChrome.Mobile, 730, 650, days = 4),
        Device("tablet", CalendarChrome.Mobile, 1100, 700, days = 7),
        Device("desktop", CalendarChrome.Desktop, 1200, 700, days = 7),
    )

    private fun Device.scene(view: CalendarViewMode, vararg events: EventEntity) =
        TimelineScene(events.toList(), wednesday, view, chrome = chrome, width = width, height = height, landscape = landscape, inMonthTransition = true).also {
            it.state = it.state.copy(multiDayCount = days, weekViewEnabled = days == 7, fullWeekSwipeEnabled = days == 7)
            it.settle().close()
        }

    private fun onEachDevice(test: (Device) -> Unit) = devices.forEach(test)

    /** Two overlapping cards, which stand side by side in the day where there is room. */
    private fun overlapping(day: LocalDate) = arrayOf(
        timedEvent("long-$day", day, 1, 8, pink, title = "A longer title"),
        timedEvent("short-$day", day, 3, 5, pink, title = "Short"),
    )

    @Test
    fun hiddenDaysStayOutOfSight() = onEachDevice { device ->
        val week = device.days == 7
        val first = if (week) LocalDate(2026, 11, 2) else wednesday
        val hidden = (-4..-1).map { first.plusDays(it) } + (0..3).map { first.plusDays(device.days + it) }
        val events = overlapping(wednesday) + hidden.map { timedEvent("hidden-$it", it, 1, 9, teal, title = "") }
        device.scene(CalendarViewMode.ThreeDay, *events).use { scene ->
            fun play(view: CalendarViewMode, frames: Int) {
                scene.state = scene.state.copy(selectedView = view)
                repeat(frames) { frame ->
                    scene.frame().use { assertNull(it.boundsOf(teal), "${device.name}: a hidden day shows in frame $frame to $view") }
                }
            }
            play(CalendarViewMode.Day, 60)
            play(CalendarViewMode.ThreeDay, 60)
            // Turned around on its way.
            play(CalendarViewMode.Day, 14)
            play(CalendarViewMode.ThreeDay, 60)
        }
    }

    /** On the way back to several days, the cards of a day that comes into sight still move together, not before. */
    @Test
    fun theCardsOfAComingDayMoveInSight() = onEachDevice { device ->
        // Only a week leads back to days before the one that is open.
        if (device.days != 7) return@onEachDevice
        val cards = arrayOf(timedEvent("long", wednesday, 1, 8, pink, title = ""), timedEvent("short", wednesday, 3, 5, teal, title = ""))
        device.scene(CalendarViewMode.Day, *cards).use { scene ->
            scene.state = scene.state.copy(selectedDate = wednesday.plusDays(1))
            scene.settle().close()
            scene.state = scene.state.copy(selectedView = CalendarViewMode.ThreeDay)
            // How far the second card reaches out beside the first one.
            val beside = List(60) { scene.frame().use { frame ->
                val long = frame.boundsOf(pink)
                val short = frame.boundsOf(teal)
                if (long == null || short == null) null else short.right - long.right
            } }.filterNotNull()
            assertTrue(beside.first() > beside.last() + 20, "${device.name}: the cards are in place before they are in sight: $beside")
            assertTrue(beside.zipWithNext().all { (a, b) -> b <= a + 2 }, "${device.name}: the cards don't move together: $beside")
        }
    }

    /** With the same pictures as in a view that has been open all along, and with what a sync brought meanwhile. */
    @Test
    fun aSwipeRightAfterASwitchFindsTheDaysReady() = onEachDevice { device ->
        val old = (-7..14).flatMap { overlapping(wednesday.plusDays(it)).toList() }.toTypedArray()
        val new = old.map { it.copy(title = "New ${it.title}", endsAtMillis = it.endsAtMillis + 3_600_000L) }
        for ((from, to) in listOf(CalendarViewMode.ThreeDay to CalendarViewMode.Day, CalendarViewMode.Day to CalendarViewMode.ThreeDay)) {
            for (direction in listOf(-1, 1)) device.scene(from, *old).use { switched ->
                device.scene(to, *new.toTypedArray()).use { steady ->
                    switched.state = switched.state.copy(selectedView = to)
                    switched.settle(12).close()
                    switched.state = switched.state.copy(events = new)
                    switched.settle(24).close()
                    steady.settle(36).close()
                    val y = device.height * 0.92f
                    fun both(frame: String, act: TimelineScene.() -> Unit) {
                        switched.act()
                        steady.act()
                        switched.frame().use { a -> steady.frame().use { b ->
                            assertTrue(a.distanceTo(b) <= 2, "${device.name}: the days differ after a switch from $from to $to, in frame $frame of a swipe by $direction")
                        } }
                    }
                    val start = Offset(device.width / 2f, y)
                    // Whole pixels: a part of one may be rounded up or down, depending on where the pager started.
                    val stepPx = direction * (device.width * 0.045f).toInt().toFloat()
                    both("0") { press(start) }
                    repeat(8) { step -> both("${step + 1}") { move(start + Offset(stepPx * (step + 1), 0f)) } }
                    for (scene in listOf(switched, steady)) {
                        scene.release(start + Offset(stepPx * 8, 0f))
                        scene.settle().close()
                    }
                    both("at rest") {}
                }
            }
        }
    }

    /**
     * The month opens out of the day, or the day out of the month, and a switch is still running or has just ended.
     * Once the switch is over, everything is where it would be without one.
     */
    @Test
    fun theMonthTransitionWorksDuringAndRightAfterASwitch() = onEachDevice { device ->
        // Drawing the month takes long, so one moment on each of two devices has to do.
        val between = when (device.name) {
            "tablet" -> 10
            "phone" -> SwitchFrames - 2
            else -> return@onEachDevice
        }
        val events = (-7..14).flatMap { overlapping(wednesday.plusDays(it)).toList() }.toTypedArray()
        device.scene(CalendarViewMode.ThreeDay, *events).use { switched -> device.scene(CalendarViewMode.Day, *events).use { steady ->
            fun both(view: CalendarViewMode, frames: Int, compareFrom: Int) {
                for (scene in listOf(switched, steady)) scene.state = scene.state.copy(selectedView = view)
                for (frame in 0 until frames) {
                    if (frame < compareFrom || frame % 4 != 0) { switched.render(); steady.render(); continue }
                    switched.frame().use { a -> steady.frame().use { b ->
                        assertTrue(a.distanceTo(b) <= 2, "${device.name}: frame $frame to $view differs, $between frames after the start of a switch")
                    } }
                }
            }
            both(CalendarViewMode.Day, between, compareFrom = between)
            both(CalendarViewMode.Month, 40, compareFrom = SwitchFrames - between)
            both(CalendarViewMode.Day, 40, compareFrom = 0)
        } }
        // The other way round: the days start to move while the day still opens out of the month.
        device.scene(CalendarViewMode.Month, *events).use { switched -> device.scene(CalendarViewMode.ThreeDay, *events).use { steady ->
            switched.state = switched.state.copy(selectedView = CalendarViewMode.Day)
            repeat(between) { switched.render() }
            switched.state = switched.state.copy(selectedView = CalendarViewMode.ThreeDay)
            repeat(SwitchFrames * 2) { switched.render() }
            switched.frame().use { a -> steady.frame().use { b ->
                assertTrue(a.distanceTo(b) <= 2, "${device.name}: the days differ after a switch, $between frames after the day opened out of the month")
            } }
        } }
    }

    @Test
    fun theDaysCannotBeMovedDuringASwitch() = onEachDevice { device ->
        device.scene(CalendarViewMode.ThreeDay, *overlapping(wednesday)).use { dragged ->
            device.scene(CalendarViewMode.ThreeDay, *overlapping(wednesday)).use { left ->
                for (scene in listOf(dragged, left)) {
                    scene.state = scene.state.copy(selectedView = CalendarViewMode.Day)
                    scene.settle(6).close()
                }
                val start = Offset(device.width * 0.6f, device.height * 0.92f)
                dragged.press(start)
                repeat(45) { frame ->
                    if (frame < 12) dragged.move(start - Offset(device.width * 0.03f * frame, 0f))
                    if (frame == 12) dragged.release(start - Offset(device.width * 0.36f, 0f))
                    dragged.frame().use { a -> left.frame().use { b ->
                        assertTrue(a.distanceTo(b) <= 2, "${device.name}: a drag moves the days in frame $frame of the switch")
                    } }
                }
            }
        }
    }

    /** A date that was clicked keeps the focus, and Compose brings what has it back into sight. Not here. */
    @Test
    fun theFocusDoesNotTakeTheDaysBack() = onEachDevice { device ->
        val first = if (device.days == 7) LocalDate(2026, 11, 2) else wednesday
        for (away in 1 until device.days) device.scene(CalendarViewMode.ThreeDay).use { scene ->
            // The first day opens, and the way back leads to the same days.
            scene.click(Offset(60f, 20f))
            scene.settle().close()
            assertEquals(CalendarViewMode.Day to first, scene.state.selectedView to scene.state.selectedDate, "${device.name}: no date to click")
            scene.state = scene.state.copy(selectedView = CalendarViewMode.ThreeDay)
            scene.settle().close()
            // Another day opens, but not by a click on its date: that would take the focus along.
            val chosen = first.plusDays(away)
            scene.state = scene.state.copy(selectedView = CalendarViewMode.Day, selectedDate = chosen)
            scene.settle(120).close()
            assertEquals(CalendarViewMode.Day to chosen, scene.state.selectedView to scene.state.selectedDate, device.name)
        }
    }

    /** The texts of a card are drawn without an element of their own, and have to look as if they had one. */
    @Test
    fun theTextsOfACardLookLikeAColumnOfTexts() {
        val lines = listOf("Lunch with Max" to 1, "Phone call with the landlord" to 2, "Room 2.14, main building" to 3)
        fun picture(width: Int, height: Int, content: @Composable () -> Unit): Bitmap {
            val scene = ImageComposeScene(320, 120) { KgsCalendarTheme(darkTheme = false) {
                Box(Modifier.fillMaxSize().background(Color(teal))) { Box(Modifier.width(width.dp).height(height.dp)) { content() } }
            } }
            return Bitmap.makeFromImage(scene.render()).also { scene.close() }
        }
        val edge = { from: Float, to: Float ->
            Brush.horizontalGradient(
                0f to Color.Black, 0.55f to Color.Black.copy(alpha = 0.95f), 0.78f to Color.Black.copy(alpha = 0.65f),
                0.92f to Color.Black.copy(alpha = 0.22f), 1f to Color.Transparent, startX = from, endX = to,
            )
        }
        for (color in listOf(Color.White, Color(0xFF1C1A18))) for (shadow in listOf(null, Shadow(Color.Black, Offset(0f, 1f), 3.2f))) {
            for (width in 20..300 step 20) for (height in listOf(20, 41, 58, 70, 110)) {
                val drawn = picture(width, height) {
                    val texts = lines.map { (text, maxLines) -> CardText(text, color, 12.sp, 13.sp, LocalAppFontFamily.current, maxLines = maxLines, shadow = shadow) }
                    Box(Modifier.fillMaxSize().cardTexts(rememberCardTextMeasurer(), texts, start = 6.dp, top = 3.dp, fadeBottom = true))
                }
                val composed = picture(width, height) {
                    Column(Modifier.fillMaxSize().then(rememberBottomEdgeFade()).padding(start = 6.dp, top = 3.dp)) {
                        for ((text, maxLines) in lines) Text(
                            text, color = color, fontSize = 12.sp, lineHeight = 13.sp, maxLines = maxLines, softWrap = maxLines > 1,
                            style = TextStyle(shadow = shadow, fontFamily = LocalAppFontFamily.current),
                            modifier = Modifier.fillMaxWidth().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
                                drawContent()
                                val from = size.width - 22.dp.toPx().coerceAtMost(size.width)
                                drawRect(edge(from, size.width), Offset(from, 0f), Size(size.width - from, size.height), blendMode = BlendMode.DstIn)
                            },
                        )
                    }
                }
                drawn.use { composed.use { assertTrue(drawn.differenceTo(composed) < 0.35, "Different by ${drawn.differenceTo(composed)} at $width x $height") } }
            }
        }
    }

    /**
     * The mean difference of a colour channel in the area of the card. Skia smooths letters a trace differently
     * where they fade by their own colour, so single pixels may well differ.
     */
    private fun Bitmap.differenceTo(other: Bitmap): Double {
        val info = ImageInfo.makeN32Premul(width, height)
        val a = assertNotNull(readPixels(info))
        val b = assertNotNull(other.readPixels(info))
        return a.indices.sumOf { abs((a[it].toInt() and 255) - (b[it].toInt() and 255)).toLong() } / a.size.toDouble()
    }

    /** The largest difference of a colour channel. Drawing by way of another picture rounds each colour a little. */
    private fun Bitmap.distanceTo(other: Bitmap): Int {
        val info = ImageInfo.makeN32Premul(width, height)
        val a = assertNotNull(readPixels(info))
        val b = assertNotNull(other.readPixels(info))
        assertEquals(a.size, b.size)
        var most = 0
        for (i in a.indices) most = maxOf(most, abs((a[i].toInt() and 255) - (b[i].toInt() and 255)))
        return most
    }
}
