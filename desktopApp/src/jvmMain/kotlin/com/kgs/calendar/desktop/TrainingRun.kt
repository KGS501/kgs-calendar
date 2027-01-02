package com.kgs.calendar.desktop

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import com.kgs.calendar.ui.platform.DesktopShortcuts
import com.kgs.calendar.ui.platform.ShortcutAction
import java.awt.Component
import java.awt.Toolkit
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import java.awt.event.MouseEvent
import java.awt.event.MouseWheelEvent
import javax.swing.SwingUtilities
import kotlinx.coroutines.delay

/**
 * Goes through the app once like someone using it, when its package is built (`--training`, with the made-up
 * items of `--demo`): Java notes which classes that takes and which code runs often, and every start of the
 * packaged app begins with that knowledge (see the start cache in build.gradle.kts). What isn't done here
 * still works, only not as quickly the first time.
 *
 * It only helps with items on the screen, so it always comes back to today, where the made-up ones are, and
 * fails, and the build with it, when they can't be found or something covers the calendar.
 */
@OptIn(ExperimentalComposeUiApi::class)
internal class TrainingRun(private val window: ComposeWindow, private val shortcuts: DesktopShortcuts) {
    suspend fun start() {
        delay(SettleMs)
        repeat(ROUNDS) { round() }
    }

    private suspend fun round() {
        perform(ShortcutAction.Today)
        perform(ShortcutAction.MultiDayView)
        check(shortcuts.calendarInFront) { "something covers the calendar" }
        place(EVERYDAY_ITEM, hours = true)
        repeat(3) { perform(ShortcutAction.Next) }
        repeat(6) { perform(ShortcutAction.Previous, wait = 130) }
        perform(ShortcutAction.Today)
        scroll(12)
        scroll(-12)
        hover()
        repeat(2) {
            perform(ShortcutAction.DayView)
            perform(ShortcutAction.MultiDayView)
        }
        perform(ShortcutAction.MoreDays)
        perform(ShortcutAction.FewerDays)

        perform(ShortcutAction.MonthView)
        place(EVERYDAY_ITEM)
        hover()
        scroll(10)
        scroll(-10)
        perform(ShortcutAction.YearView)
        hover()
        perform(ShortcutAction.Next)
        perform(ShortcutAction.Previous)
        perform(ShortcutAction.Today)
        perform(ShortcutAction.MonthView)
        perform(ShortcutAction.AgendaView)
        scroll(25)
        scroll(-10)
        // The other views show the day that the agenda was scrolled to.
        perform(ShortcutAction.Today)
        perform(ShortcutAction.MultiDayView)

        // The task pane stays beside the calendar until it is asked for again.
        perform(ShortcutAction.Tasks)
        scroll(8, across = 0.9f)
        perform(ShortcutAction.Tasks)
        perform(ShortcutAction.Search)
        type(SEARCHED)
        place(FOUND_ITEM)
        scroll(6)
        goBack()
        goBack()

        // An item's window, a new item's editor beside the calendar, a menu, the settings.
        repeat(2) {
            click(place(EVERYDAY_ITEM, hours = true))
            goBack()
            goBack()
        }
        for (down in listOf(0.5f, 0.65f)) {
            click(at(0.5f, down))
            goBack()
            goBack()
        }
        perform(ShortcutAction.NewEvent, wait = 900)
        type("Lunch")
        goBack()
        goBack()
        perform(ShortcutAction.NewTask, wait = 900)
        goBack()
        goBack()
        click(place(EVERYDAY_ITEM, hours = true), MouseEvent.BUTTON3)
        goBack()
        perform(ShortcutAction.Settings, wait = 900)
        scroll(6)
        goBack()
        goBack()
        perform(ShortcutAction.MultiDayView)
    }

    private suspend fun perform(action: ShortcutAction, wait: Long = 650) {
        shortcuts.perform(action)
        delay(wait)
    }

    private suspend fun goBack() {
        window.pressEscape()
        delay(350)
    }

    private suspend fun scroll(notches: Int, across: Float = 0.6f) {
        val (target, x, y) = at(across, 0.6f)
        post(MouseEvent(target, MouseEvent.MOUSE_MOVED, now(), 0, x, y, 0, false))
        repeat(kotlin.math.abs(notches)) {
            val turn = if (notches > 0) 1 else -1
            post(MouseWheelEvent(target, MouseEvent.MOUSE_WHEEL, now(), 0, x, y, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, turn))
            delay(40)
        }
        delay(400)
    }

    /** Moves the mouse across the calendar, over its items. */
    private suspend fun hover() {
        for (step in 0..24) {
            val (target, x, y) = at(0.25f + 0.65f * step / 24, 0.35f + 0.3f * (step % 7) / 6)
            post(MouseEvent(target, MouseEvent.MOUSE_MOVED, now(), 0, x, y, 0, false))
            delay(30)
        }
    }

    private suspend fun click(place: Triple<Component, Int, Int>, button: Int = MouseEvent.BUTTON1) {
        val (target, x, y) = place
        val held = InputEvent.getMaskForButton(button)
        val menu = button == MouseEvent.BUTTON3
        post(MouseEvent(target, MouseEvent.MOUSE_MOVED, now(), 0, x, y, 0, false))
        post(MouseEvent(target, MouseEvent.MOUSE_PRESSED, now(), held, x, y, 1, false, button))
        delay(40)
        post(MouseEvent(target, MouseEvent.MOUSE_RELEASED, now(), 0, x, y, 1, menu, button))
        delay(800)
    }

    private suspend fun type(text: String) {
        for (letter in text) {
            // Typed letters only reach what has the focus, which is the window's own if it is in front.
            val target = window.mostRecentFocusOwner ?: return
            post(KeyEvent(target, KeyEvent.KEY_TYPED, now(), 0, KeyEvent.VK_UNDEFINED, letter))
            delay(70)
        }
        delay(600)
    }

    private fun at(across: Float, down: Float): Triple<Component, Int, Int> {
        val content = window.contentPane
        return at((content.width * across).toInt(), (content.height * down).toInt())
    }

    private fun at(x: Int, y: Int): Triple<Component, Int, Int> {
        val content = window.contentPane
        val target = checkNotNull(SwingUtilities.getDeepestComponentAt(content, x, y)) { "the window is gone" }
        val point = SwingUtilities.convertPoint(content, x, y, target)
        return Triple(target, point.x, point.y)
    }

    /** The middle of an item on the screen that is called [title]. In the views with hours it can be at another time of day. */
    private suspend fun place(title: String, hours: Boolean = false): Triple<Component, Int, Int> {
        repeat(10) {
            find(title)?.let { return it }
            delay(100)
        }
        if (hours) {
            scroll(-30)
            repeat(15) {
                find(title)?.let { return it }
                scroll(2)
            }
        }
        error("no \"$title\" on the screen")
    }

    private fun find(title: String): Triple<Component, Int, Int>? {
        val scale = window.graphicsConfiguration.defaultTransform.scaleX
        val content = window.contentPane
        return window.semanticsOwners.flatMap { owner -> owner.unmergedRootSemanticsNode.named(title) }.map { it.boundsInWindow }
            // The toolbar and the sidebar are beside the calendar.
            .firstOrNull { it.width > 8 && it.height > 8 && it.center.x / scale > content.width * 0.2 && it.center.y / scale > 90 }
            ?.let { at((it.center.x / scale).toInt(), (it.center.y / scale).toInt()) }
    }

    private fun SemanticsNode.named(title: String): List<SemanticsNode> =
        (if (config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == title }) listOf(this) else emptyList()) + children.flatMap { it.named(title) }

    private fun post(event: java.awt.AWTEvent) = Toolkit.getDefaultToolkit().systemEventQueue.postEvent(event)

    private fun now() = System.currentTimeMillis()

    private companion object {
        const val SettleMs = 2_500L
        const val ROUNDS = 2

        // Made-up items (see seedDemoData): one on every weekday, and one of every week.
        const val EVERYDAY_ITEM = "Team stand-up"
        const val SEARCHED = "plan"
        const val FOUND_ITEM = "Planning"
    }
}
