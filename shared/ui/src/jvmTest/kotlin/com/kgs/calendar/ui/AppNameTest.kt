package com.kgs.calendar.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.kgs.calendar.data.settings.AppThemeMode
import com.kgs.calendar.ui.drawer.KgsWordmarkButton
import com.kgs.calendar.ui.theme.SharedCalendarTheme
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeSource

/** Where the app shows its icon or its name. With KGS_TEST_SHOTS set to a folder, the pictures are kept there. */
class AppNameTest {
    private class Ink(val left: Int, val top: Int, val right: Int, val bottom: Int)

    /** The part of the picture that is not background. */
    private fun ink(name: String, width: Int, height: Int, dark: Boolean, content: @Composable () -> Unit): Ink {
        val scene = ImageComposeScene(width, height, Density(1f)) { content() }
        return try {
            scene.render(0)
            val image = scene.render(100_000_000)
            System.getenv("KGS_TEST_SHOTS")?.let { File(it).mkdirs(); File(it, "$name-$dark.png").writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes) }
            val bitmap = Bitmap().apply { allocPixels(image.imageInfo); image.readPixels(this) }
            val background = bitmap.getColor(width - 1, height - 1)
            val points = (0 until height).flatMap { y -> (0 until width).filter { x -> bitmap.getColor(x, y) != background }.map { it to y } }
            Ink(points.minOf { it.first }, points.minOf { it.second }, points.maxOf { it.first } + 1, points.maxOf { it.second } + 1)
        } finally {
            scene.close()
        }
    }

    private fun name(room: Int, dark: Boolean) = ink("name-$room", 320, 60, dark) {
        SharedCalendarTheme(AppThemeMode.KgsBlue, dark) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                Box(Modifier.width(room.dp)) { KgsWordmarkButton(height = 18.dp) }
            }
        }
    }

    @Test
    fun theNameIsWholeInANarrowSidebarToo() {
        for (dark in listOf(false, true)) {
            name(300, dark).let {
                assertTrue(it.bottom - it.top in 17..18, "${it.top}..${it.bottom}")
                assertTrue(abs(it.right - it.left - 193) <= 1, "${it.left}..${it.right}")
            }
            // Smaller, in the same proportions up to a rounded pixel, and not cut off.
            name(120, dark).let {
                assertTrue(it.right - it.left in 117..120, "${it.left}..${it.right}")
                assertTrue(it.bottom - it.top in 11..12, "${it.top}..${it.bottom}")
            }
        }
    }

    /** Alone and in the very middle, where the system's startup screen has it. */
    @Test
    fun theLoadingScreenShowsOnlyTheIcon() {
        for (dark in listOf(false, true)) {
            // The app may have started long ago in another test, and the progress bar would be there too.
            val start = TimeSource.Monotonic.markNow() + 1.minutes
            val icon = ink("start", 400, 800, dark) {
                SharedCalendarTheme(AppThemeMode.KgsBlue, dark) { StartupCover(ready = false, leave = 0f, start = start) }
            }
            assertTrue(abs((icon.left + icon.right) / 2 - 200) <= 1, "${icon.left}..${icon.right}")
            assertTrue(icon.top > 340 && icon.bottom < 460, "${icon.top}..${icon.bottom}")
        }
    }
}
