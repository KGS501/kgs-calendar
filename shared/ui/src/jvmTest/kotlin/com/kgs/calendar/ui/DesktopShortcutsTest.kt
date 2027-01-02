@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.kgs.calendar.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.window.Dialog
import com.kgs.calendar.ui.desktop.CalendarChrome
import com.kgs.calendar.ui.desktop.LocalCalendarChrome
import com.kgs.calendar.ui.platform.CalendarShortcuts
import com.kgs.calendar.ui.platform.DefaultDesktopShortcuts
import com.kgs.calendar.ui.platform.DesktopShortcuts
import com.kgs.calendar.ui.platform.LocalDesktopShortcuts
import com.kgs.calendar.ui.platform.ProvideCalendarShortcuts
import com.kgs.calendar.ui.platform.ShortcutBindings
import com.kgs.calendar.ui.platform.belongsToTyping
import com.kgs.calendar.ui.platform.desktopShortcutLabel
import com.kgs.calendar.ui.platform.isDesktopModifierKey
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DesktopShortcutsTest {
    private val done = mutableListOf<String>()
    private val shortcuts = DesktopShortcuts(ShortcutBindings(DefaultDesktopShortcuts, label = ::desktopShortcutLabel, isModifierOnly = ::isDesktopModifierKey))
    private val actions = CalendarShortcuts(
        newEvent = { done += "event" }, newTask = {}, search = { done += "search" }, focus = {}, tasks = {}, menu = {}, settings = {},
        today = { done += "today" }, step = { done += "step $it" }, nudge = { done += "nudge $it" }, nudgeVertical = {},
        selectView = { done += it.name }, yearView = {}, changeDayCount = {}, refresh = { done += "refresh" },
    )
    private val title = FocusRequester()
    private lateinit var focus: FocusManager
    private var text by mutableStateOf("")
    private var dialog by mutableStateOf(false)
    private var time = 0L

    /** As in the app: the calendar's keys, a text field beside it, and the window behind both. */
    private fun scene(test: ImageComposeScene.() -> Unit) {
        val scene = ImageComposeScene(400, 300) {
        CompositionLocalProvider(LocalDesktopShortcuts provides shortcuts, LocalCalendarChrome provides CalendarChrome.Desktop) {
            shortcuts.NoticeTyping {
                Box(Modifier.fillMaxSize().onKeyEvent(shortcuts::handle)) {
                    focus = LocalFocusManager.current
                    ProvideCalendarShortcuts(actions, enabled = true)
                    Column { BasicTextField(text, { text = it }, Modifier.focusRequester(title)) }
                    if (dialog) Dialog(onDismissRequest = {}) { Box(Modifier.fillMaxSize()) }
                }
            }
        }
        }
        try {
            scene.frames()
            scene.test()
        } finally {
            scene.close()
        }
    }

    private fun ImageComposeScene.frames() = repeat(4) {
        time += 16_000_000
        render(time)
    }

    private fun ImageComposeScene.press(key: Key, ctrl: Boolean = false) {
        val event = event(key, ctrl)
        if (!sendKeyEvent(event)) shortcuts.handleOutsideCalendar(event, semanticsOwners)
        frames()
    }

    private fun event(key: Key, ctrl: Boolean = false, alt: Boolean = false) =
        KeyEvent(key, KeyEventType.KeyDown, isCtrlPressed = ctrl, isAltPressed = alt)

    @Test
    fun keysWorkWithoutFocusAndLeaveTypingAlone() = scene {
        press(Key.T)
        assertEquals(listOf("today"), done)
        title.requestFocus()
        frames()
        done.clear()
        for (key in listOf(Key.T, Key.D, Key.PageDown, Key.DirectionRight, Key.Minus)) press(key)
        press(Key.A, ctrl = true)
        assertEquals(emptyList(), done)
        press(Key.N, ctrl = true)
        press(Key.F5)
        assertEquals(listOf("event", "refresh"), done)
        done.clear()
        focus.clearFocus()
        frames()
        press(Key.T)
        press(Key.PageDown)
        assertEquals(listOf("today", "step 1"), done)
    }

    @Test
    fun aDialogKeepsThemOff() = scene {
        dialog = true
        frames()
        press(Key.T)
        press(Key.N, ctrl = true)
        assertEquals(emptyList(), done)
        dialog = false
        frames()
        press(Key.T)
        assertEquals(listOf("today"), done)
    }

    @Test
    fun altGrTypesAndFunctionKeysDoNot() {
        assertTrue(event(Key.E, ctrl = true, alt = true).belongsToTyping())
        assertTrue(event(Key.Z, ctrl = true).belongsToTyping())
        assertTrue(event(Key.Backspace, ctrl = true).belongsToTyping())
        assertFalse(event(Key.F, ctrl = true).belongsToTyping())
        assertFalse(event(Key.F5).belongsToTyping())
    }
}
