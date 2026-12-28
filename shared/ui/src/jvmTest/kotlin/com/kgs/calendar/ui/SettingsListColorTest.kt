package com.kgs.calendar.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ImageComposeScene
import com.kgs.calendar.data.settings.AppThemeMode
import com.kgs.calendar.ui.theme.SharedCalendarTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import org.jetbrains.skia.Bitmap

/** The colours of the settings' main list: the first row is open beside it, or the second. */
class SettingsListColorTest {
    private var dark by mutableStateOf(false)
    private var open by mutableStateOf(0)
    private var frame = 0

    private fun list(check: ImageComposeScene.() -> Unit) {
        val scene = ImageComposeScene(400, 160) {
            SharedCalendarTheme(AppThemeMode.KgsBlue, dark) {
                Column { repeat(2) { SettingsNavRow("Row", selected = open == it, onClick = {}) } }
            }
        }
        try {
            scene.check()
        } finally {
            scene.close()
        }
    }

    /** Makes a change that the very next frame shows; from outside the scene it could come a frame later. */
    private fun change(block: () -> Unit) {
        block()
        Snapshot.sendApplyNotifications()
    }

    /** What the two rows are filled with in the next frame, between their text and their arrow. */
    private fun ImageComposeScene.rows(): List<Int> {
        val image = render(frame++ * 16_000_000L)
        val bitmap = Bitmap().apply { allocPixels(image.imageInfo); image.readPixels(this) }
        return listOf(bitmap.getColor(200, 24), bitmap.getColor(200, 80))
    }

    private fun ImageComposeScene.settledRows() = (1..40).map { rows() }.last()

    @Test
    fun theListChangesBetweenLightAndDarkAtOnce() = list {
        val light = settledRows()
        change { dark = true }
        val first = rows()
        val settled = settledRows()
        assertNotEquals(light, settled)
        assertEquals(settled, first, "The rows were still on their way from light to dark")
        repeat(10) {
            change { dark = false }
            assertEquals(light, rows(), "The rows were still on their way from dark to light")
            change { dark = true }
            assertEquals(settled, rows(), "The rows were still on their way from light to dark")
        }
    }

    @Test
    fun theOpenRowFadesToTheNextOne() = list {
        val before = settledRows()
        change { open = 1 }
        val frames = (1..40).map { rows() }
        assertEquals(before.reversed(), frames.last())
        for (row in 0..1) {
            val shades = frames.map { it[row] }.distinct()
            assertTrue(shades.size > 4, "Row $row didn't fade: ${shades.size} shades")
        }
    }
}
