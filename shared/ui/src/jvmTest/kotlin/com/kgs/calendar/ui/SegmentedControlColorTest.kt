package com.kgs.calendar.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import com.kgs.calendar.data.settings.AppThemeMode
import com.kgs.calendar.ui.theme.SharedCalendarTheme
import com.kgs.calendar.ui.theme.calendarColorScheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import org.jetbrains.skia.Bitmap

private const val TypeSwitchY = 149

class SegmentedControlColorTest {
    /** Before Android 12 there are no wallpaper colours to follow. */
    @Test
    fun withoutDynamicColorsTheSystemThemeStillFollowsTheDarkMode() {
        assertTrue(calendarColorScheme(AppThemeMode.SystemDynamic, true).background.isDark())
        assertFalse(calendarColorScheme(AppThemeMode.SystemDynamic, false).background.isDark())
    }

    private val ownThemes = AppThemeMode.entries - AppThemeMode.SystemDynamic

    private fun <T> render(theme: AppThemeMode, dark: Boolean, dynamicPrimary: Color? = null, read: (Bitmap) -> T): T {
        val base = calendarColorScheme(AppThemeMode.KgsBlue, dark)
        val dynamic = dynamicPrimary?.let { base.copy(primary = it, onPrimary = Color.White) }
        val scene = ImageComposeScene(400, 200) {
            SharedCalendarTheme(theme, dark, dynamicColors = dynamic) {
                Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
                    Box(Modifier.width(400.dp).height(80.dp), contentAlignment = Alignment.TopStart) {
                        DialogSegmentedControl(listOf("Dark", "Light"), "Dark", { it }, {})
                    }
                    Box(Modifier.height(48.dp)) { Switch(checked = true, onCheckedChange = null) }
                    EditorTypeSwitch(eventSelected = true, onSelectEvent = {}, onSelectTask = {})
                }
            }
        }
        return try {
            scene.render(0)
            val image = scene.render(1_000_000_000)
            read(Bitmap().apply { allocPixels(image.imageInfo); image.readPixels(this) })
        } finally {
            scene.close()
        }
    }

    // Beside the label of the left segment, and left of the thumb on the switch's track.
    private fun Bitmap.segment() = getColor(30, 24)
    private fun Bitmap.switchTrack() = getColor(10, 96)

    // Left of the label "Event" on the editors' event/task switch.
    private fun Bitmap.typePill() = getColor(34, TypeSwitchY)

    @Test
    fun darkSelectionHasTheColorOfASwitchThatIsOnInEveryTheme() {
        for (theme in ownThemes) render(theme, dark = true) {
            assertEquals(it.switchTrack(), it.segment(), "$theme")
            assertEquals(it.switchTrack(), it.typePill(), "$theme")
            assertEquals(calendarColorScheme(theme, true).primary.toArgb(), it.segment(), "$theme")
        }
        val accent = Color(0xFF7A5CC0)
        render(AppThemeMode.SystemDynamic, dark = true, dynamicPrimary = accent) {
            assertEquals(accent.toArgb(), it.segment())
            assertEquals(it.switchTrack(), it.segment())
            assertEquals(it.switchTrack(), it.typePill())
        }
    }

    @Test
    fun lightSelectionStaysThePlainSurface() {
        for (theme in ownThemes) render(theme, dark = false) {
            assertEquals(calendarColorScheme(theme, false).surface.toArgb(), it.segment(), "$theme")
            assertEquals(calendarColorScheme(theme, false).surface.toArgb(), it.typePill(), "$theme")
            assertNotEquals(it.switchTrack(), it.segment(), "$theme")
        }
    }

    @Test
    fun theEditorsPillSlidesInTheSwitchColor() {
        var event by mutableStateOf(true)
        val pill = calendarColorScheme(AppThemeMode.KgsBlue, true).primary.toArgb()
        val scene = ImageComposeScene(400, 60) {
            SharedCalendarTheme(AppThemeMode.KgsBlue, true) {
                EditorTypeSwitch(eventSelected = event, onSelectEvent = {}, onSelectTask = {})
            }
        }
        fun pillLeft(frame: Int): Int {
            val image = scene.render(frame * 16_000_000L)
            val bitmap = Bitmap().apply { allocPixels(image.imageInfo); image.readPixels(this) }
            return (0 until 400).first { bitmap.getColor(it, 21) == pill }
        }
        try {
            val start = pillLeft(0)
            event = false
            val lefts = (1..60).map(::pillLeft)
            assertEquals(lefts.sorted(), lefts)
            assertTrue(lefts.last() > start + 30, "$start $lefts")
            assertTrue(lefts.distinct().size > 5, "No animation: $lefts")
        } finally {
            scene.close()
        }
    }

    @Test
    fun selectedTextIsReadableOnEveryAccent() {
        for (theme in ownThemes) {
            val colors = calendarColorScheme(theme, true)
            assertEquals(colors.onPrimary, colors.primary.readableContent(colors.onPrimary), "$theme")
        }
        for (red in 0..255 step 15) for (green in 0..255 step 15) for (blue in 0..255 step 15) {
            val accent = Color(red, green, blue)
            for (preferred in listOf(Color.White, Color(0xFF1C1A18))) {
                assertTrue(contrastRatio(accent, accent.readableContent(preferred)) >= 4.5f, "$accent")
            }
        }
    }
}
