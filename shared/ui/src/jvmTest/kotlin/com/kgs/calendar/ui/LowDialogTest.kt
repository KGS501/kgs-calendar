package com.kgs.calendar.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.kgs.calendar.time.appLocaleOf
import com.kgs.calendar.ui.sources.NewCalendarGroupDialog
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Popups in the space a phone held sideways has left above its keyboard, one dp per pixel. */
class LowDialogTest {
    private val dialogs: Map<String, @Composable () -> Unit> = mapOf(
        "group" to { NewCalendarGroupDialog(onCreate = {}, onDismiss = {}) },
        "calendar" to { CreateServerCalendarDialog(onDismiss = {}, onCreate = { _, _, _ -> }) },
        "password" to { AccountFieldDialog(AccountFieldEdit(AccountField.Password, ""), onDismiss = {}, onSave = {}) },
    )

    /** 194 dp are left on an iPhone 17, and less on small Android phones. */
    @Test
    fun aFieldStaysVisibleWhileTyping() {
        for ((name, dialog) in dialogs) for (height in listOf(900, 402, 260, 194, 150, 136)) for (fontScale in listOf(1f, 1.3f)) {
            // Most of a field, which is 56 dp high, so that its text can be read. With large text, the lowest of these windows have no room for a whole field.
            if (fontScale > 1f && height < 194) continue
            LowWindow(height, fontScale, dialog).use { window ->
                window.focusField()
                window.shot("dialog-$name-$height-$fontScale")
                val field = window.field()
                assertTrue(field.height >= 48f, "$name, $height dp at $fontScale: only ${field.height} dp of the field are visible")
                val button = window.where(if (name == "password") "Save" else "Create")
                assertTrue(button.bottom <= height && button.top >= field.bottom - 1f, "$name, $height dp at $fontScale: $button, field $field")
                assertEquals(height >= 180, window.has(TITLES.getValue(name)), "$name, $height dp: title")
            }
        }
    }

    /** A keyboard with a number row, as for passwords, leaves 97 dp on a common Android phone. */
    @Test
    fun theFieldHasTheLowestWindowsForItself() {
        for ((name, dialog) in dialogs) for (height in listOf(119, 97)) LowWindow(height, 1f, dialog).use { window ->
            val button = if (name == "password") "Save" else "Create"
            assertTrue(window.has(button), "$name, $height dp: no button before typing")
            window.focusField()
            window.shot("dialog-$name-$height")
            // The text and all around it; a field that was scrolled to before the buttons left may lack some of its edge.
            assertTrue(window.field().height >= 44f, "$name, $height dp: only ${window.field().height} dp of the field are visible")
            assertFalse(window.has(button), "$name, $height dp: the button takes the field's room")
        }
    }

    @Test
    fun aNumberInTheRepeatPopupCanBeReached() = LowWindow(194, 1f, { RecurrenceDialog("FREQ=WEEKLY;COUNT=5", onDismiss = {}, onSave = {}) }).use { window ->
        window.shot("dialog-repeat")
        assertTrue(window.scrolls(), "The popup doesn't scroll")
    }

    @Test
    fun onlyLowWindowsGiveUpSpacing() {
        assertEquals(1f, dialogRoom(402.dp))
        assertEquals(0f, dialogRoom(194.dp))
    }

    private companion object {
        val TITLES = mapOf("group" to "New group", "calendar" to "Create server calendar", "password" to "Change password")
    }
}

@OptIn(ExperimentalComposeUiApi::class)
private class LowWindow(height: Int, fontScale: Float, content: @Composable () -> Unit) : AutoCloseable {
    private var time = 0L
    private val scene: ImageComposeScene = ui {
        ImageComposeScene(750, height, Density(1f, fontScale)) {
            CompositionLocalProvider(LocalAppLocale provides appLocaleOf("en")) {
                MaterialTheme { Box(Modifier.fillMaxSize()) { content() } }
            }
        }
    }

    init {
        settle()
    }

    private fun settle() = repeat(12) { ui { scene.render(time.also { time += 50_000_000L }).close() } }

    fun focusField() {
        ui { fieldNode()?.config?.getOrNull(SemanticsActions.RequestFocus)?.action?.invoke() }
        settle()
    }

    /** The visible part of the text field. */
    fun field(): Rect = assertNotNull(ui { fieldNode()?.boundsInRoot })

    private fun fieldNode(): SemanticsNode? = nodes().firstOrNull { SemanticsActions.SetText in it.config }

    fun has(text: String): Boolean = ui { nodes().any { node -> node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == text } } }

    fun where(text: String): Rect = assertNotNull(
        ui { nodes().lastOrNull { node -> node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == text } }?.boundsInRoot },
        "\"$text\" is not on the screen",
    )

    fun scrolls(): Boolean = ui { nodes().any { node -> (node.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)?.maxValue?.invoke() ?: 0f) > 0f } }

    private fun nodes(): List<SemanticsNode> = scene.semanticsOwners.flatMap { all(it.unmergedRootSemanticsNode) }

    private fun all(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::all)

    fun shot(name: String) {
        val folder = System.getenv("KGS_TEST_SHOTS")?.let(::File) ?: return
        folder.mkdirs()
        ui { scene.render(time).use { image -> File(folder, "$name.png").writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes) } }
    }

    override fun close() = ui { scene.close() }

    private fun <T> ui(block: () -> T): T {
        var result: Result<T>? = null
        SwingUtilities.invokeAndWait { result = runCatching(block) }
        return result!!.getOrThrow()
    }
}
