package com.kgs.calendar.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerKeyboardModifiers
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.kgs.calendar.data.local.entity.TaskEntity
import com.kgs.calendar.domain.event.selectionKey
import com.kgs.calendar.ui.platform.onSecondaryClick
import com.kgs.calendar.ui.theme.KgsCalendarTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

/**
 * The right-click modifiers add themselves once and keep the modifiers before them as they are.
 * They once added the card's whole chain a second time, so every timeline card had two drag
 * detectors that called each other's drag off: the card stopped following the finger.
 */
@OptIn(ExperimentalComposeUiApi::class)
class ItemContextMenuModifierTest {
    private val task = TaskEntity(
        uid = "t",
        collectionHref = "/tasks/",
        resourceHref = "/tasks/t.ics",
        title = "t",
        notes = null,
        dueAtMillis = null,
        startAtMillis = null,
        completedAtMillis = null,
        isCompleted = false,
        status = "NEEDS-ACTION",
        priority = null,
        color = 0,
    )

    /** The card's own element plus the one the right-click modifier adds; three when doubled. */
    private fun Modifier.elementCount(): Int = foldIn(0) { count, _ -> count + 1 }

    private fun scene(menu: ItemContextMenuState, content: @Composable () -> Unit) = ImageComposeScene(200, 100) {
        KgsCalendarTheme(darkTheme = false) { CompositionLocalProvider(LocalItemContextMenu provides menu, content = content) }
    }

    @Test
    fun itemContextMenuKeepsTheCardModifiersOnce() {
        var count = 0
        scene(ItemContextMenuState()) { count = Modifier.testTag("card").itemContextMenu(task).elementCount() }.close()
        assertEquals(2, count)
    }

    @Test
    fun aCardIsSelectedAndOpensItsMenu() {
        val menu = ItemContextMenuState()
        val shown = mutableStateOf(true)
        val scene = scene(menu) { if (shown.value) Box(Modifier.size(100.dp, 50.dp).itemContextMenu(task)) }
        try {
            var time = 0L
            fun settle() = repeat(30) { scene.render(time).close(); time += 16_000_000 }
            fun click(button: PointerButton, keys: PointerKeyboardModifiers = PointerKeyboardModifiers()) {
                val at = Offset(40f, 20f)
                val pressed = PointerButtons(isPrimaryPressed = button == PointerButton.Primary, isSecondaryPressed = button == PointerButton.Secondary)
                scene.sendPointerEvent(PointerEventType.Press, at, buttons = pressed, keyboardModifiers = keys, button = button)
                scene.sendPointerEvent(PointerEventType.Release, at, buttons = PointerButtons(), keyboardModifiers = keys, button = button)
                settle()
            }
            settle()
            assertEquals(Rect(0f, 0f, 100f, 50f), menu.anchors.whereIs(task.selectionKey))
            val plain = scene.render(time).use { it.peekPixels()!!.getColor(1, 25) }

            click(PointerButton.Primary)
            assertEquals(emptySet(), menu.selection.items.keys)
            click(PointerButton.Primary, PointerKeyboardModifiers(isCtrlPressed = true))
            assertEquals(setOf(task.selectionKey), menu.selection.items.keys.toSet())
            assertNotEquals(plain, scene.render(time).use { it.peekPixels()!!.getColor(1, 25) }, "no ring around the selected card")
            click(PointerButton.Primary, PointerKeyboardModifiers(isCtrlPressed = true))
            assertEquals(emptySet(), menu.selection.items.keys)
            assertEquals(plain, scene.render(time).use { it.peekPixels()!!.getColor(1, 25) }, "the ring stays")

            assertNull(menu.request)
            click(PointerButton.Secondary)
            assertEquals(ItemContextMenuRequest(DetailSheet.Task(task), Offset(40f, 20f)), menu.request)

            shown.value = false
            settle()
            assertNull(menu.anchors.whereIs(task.selectionKey))
        } finally {
            scene.close()
        }
    }

    @Test
    fun onSecondaryClickKeepsTheModifiersBeforeItOnce() {
        val card = Modifier.testTag("card")
        val withClick = card.onSecondaryClick { }
        assertEquals(2, withClick.elementCount())
    }

    @Test
    fun aDisabledSecondaryClickChangesNothing() {
        val card = Modifier.testTag("card")
        assertEquals(card, card.onSecondaryClick(enabled = false) { })
    }
}
