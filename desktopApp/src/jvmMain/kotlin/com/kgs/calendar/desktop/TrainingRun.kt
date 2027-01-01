package com.kgs.calendar.desktop

import com.kgs.calendar.ui.platform.DesktopShortcuts
import com.kgs.calendar.ui.platform.ShortcutAction
import java.awt.Component
import java.awt.Toolkit
import java.awt.Window
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import java.awt.event.MouseEvent
import java.awt.event.MouseWheelEvent
import javax.swing.RootPaneContainer
import javax.swing.SwingUtilities
import kotlinx.coroutines.delay

/**
 * Goes through the app once like someone using it, when its package is built (`--training`, with the made-up
 * items of `--demo`): Java notes which classes that takes and which code runs often, and every start of the
 * packaged app begins with that knowledge (see the start cache in build.gradle.kts). What isn't done here
 * still works, only not as quickly the first time.
 */
internal class TrainingRun(private val window: Window, private val shortcuts: DesktopShortcuts) {
    suspend fun start() {
        delay(SettleMs)
        repeat(ROUNDS) { round() }
    }

    private suspend fun round() {
        perform(ShortcutAction.MultiDayView)
        repeat(3) { perform(ShortcutAction.Next) }
        repeat(6) { perform(ShortcutAction.Previous, wait = 130) }
        scroll(12)
        scroll(-12)
        repeat(2) {
            perform(ShortcutAction.DayView)
            perform(ShortcutAction.MultiDayView)
        }
        perform(ShortcutAction.MoreDays)
        perform(ShortcutAction.FewerDays)
        perform(ShortcutAction.Today)

        perform(ShortcutAction.MonthView)
        scroll(10)
        scroll(-10)
        perform(ShortcutAction.YearView)
        perform(ShortcutAction.Next)
        perform(ShortcutAction.Previous)
        perform(ShortcutAction.MonthView)
        perform(ShortcutAction.AgendaView)
        scroll(25)
        scroll(-10)
        perform(ShortcutAction.MultiDayView)

        // The task pane stays beside the calendar until it is asked for again.
        perform(ShortcutAction.Tasks)
        scroll(8, across = 0.9f)
        perform(ShortcutAction.Tasks)
        perform(ShortcutAction.Search)
        type("meeting")
        scroll(6)
        goBack()
        goBack()

        // An item's window, a new item's editor beside the calendar, a menu, the settings.
        for (down in listOf(0.35f, 0.5f, 0.65f)) {
            click(0.5f, down)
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
        click(0.6f, 0.5f, MouseEvent.BUTTON3)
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
        val (target, x, y) = at(across, 0.6f) ?: return
        post(MouseEvent(target, MouseEvent.MOUSE_MOVED, now(), 0, x, y, 0, false))
        repeat(kotlin.math.abs(notches)) {
            val turn = if (notches > 0) 1 else -1
            post(MouseWheelEvent(target, MouseEvent.MOUSE_WHEEL, now(), 0, x, y, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, turn))
            delay(40)
        }
        delay(400)
    }

    private suspend fun click(across: Float, down: Float, button: Int = MouseEvent.BUTTON1) {
        val (target, x, y) = at(across, down) ?: return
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

    private fun at(across: Float, down: Float): Triple<Component, Int, Int>? {
        val content = (window as? RootPaneContainer)?.contentPane ?: return null
        val x = (content.width * across).toInt()
        val y = (content.height * down).toInt()
        val target = SwingUtilities.getDeepestComponentAt(content, x, y) ?: return null
        val point = SwingUtilities.convertPoint(content, x, y, target)
        return Triple(target, point.x, point.y)
    }

    private fun post(event: java.awt.AWTEvent) = Toolkit.getDefaultToolkit().systemEventQueue.postEvent(event)

    private fun now() = System.currentTimeMillis()

    private companion object {
        const val SettleMs = 2_500L
        const val ROUNDS = 2
    }
}
