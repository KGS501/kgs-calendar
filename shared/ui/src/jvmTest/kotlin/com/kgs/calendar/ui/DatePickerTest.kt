package com.kgs.calendar.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.kgs.calendar.time.appLocaleOf
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** November 2026 starts on a Sunday, so its first day is in the first week, as in every month. */
private const val ChosenDate = "2026-11-27"

class DatePickerTest {
    /** The month needs its whole height; with less, its first week moved up onto the weekdays. */
    @Test
    fun theFirstWeekStaysBelowTheWeekdays() {
        for (fontScale in listOf(1f, 1.3f, 1.5f)) for (height in listOf(900, 757, 600, 560, 520, 480, 380)) {
            Picker(height, fontScale).use { picker ->
                picker.shot("date-picker-$height-$fontScale")
                val weekday = picker.where("Sonntag")
                val firstWeek = picker.where(" 1. November 2026").top
                assertTrue(weekday.bottom <= firstWeek + 1f, "$height dp at $fontScale: the first week at $firstWeek covers $weekday")
            }
        }
    }

    @Test
    fun itSpeaksTheAppsLanguage() = Picker(900, 1f).use { picker ->
        val texts = picker.texts()
        assertTrue("Datum wählen" in texts, "$texts")
        assertTrue("27. Nov. 2026" in texts, "$texts")
        assertTrue("November 2026" in texts, "$texts")
    }

    @Test
    fun aLowWindowLeavesOutTheHeader() {
        assertEquals(DatePickerHeader.Full, datePickerHeader(512.dp, fontScale = 1f))
        assertEquals(DatePickerHeader.Date, datePickerHeader(500.dp, fontScale = 1f))
        assertEquals(DatePickerHeader.None, datePickerHeader(440.dp, fontScale = 1f))
    }
}

@OptIn(ExperimentalComposeUiApi::class)
private class Picker(height: Int, fontScale: Float) : AutoCloseable {
    private var time = 0L
    private val scene: ImageComposeScene = ui {
        ImageComposeScene(420, height, Density(1f, fontScale)) {
            CompositionLocalProvider(LocalAppLocale provides appLocaleOf("de")) {
                MaterialTheme {
                    Box(Modifier.fillMaxSize()) { DatePickerField(ChosenDate, onValueChange = {}, label = "Beginn") }
                }
            }
        }
    }

    init {
        settle()
        for (type in listOf(PointerEventType.Press, PointerEventType.Release)) {
            ui { scene.sendPointerEvent(type, Offset(60f, 25f), timeMillis = time / 1_000_000, type = PointerType.Touch) }
            settle()
        }
    }

    private fun settle() = repeat(12) { ui { scene.render(time.also { time += 50_000_000L }).close() } }

    /** The topmost element whose text or description contains this. */
    fun where(text: String): Rect = assertNotNull(
        ui { nodes().filter { node -> node.labels().any { text in it } }.map { it.boundsInRoot }.filter { !it.isEmpty }.minByOrNull { it.top } },
        "\"$text\" is not in ${ui { nodes().flatMap { it.labels() } }}",
    )

    fun texts(): List<String> = ui { nodes().flatMap { node -> node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } } }

    fun shot(name: String) {
        val folder = System.getenv("KGS_TEST_SHOTS") ?: return
        val png = ui { scene.render(time).use { it.encodeToData(EncodedImageFormat.PNG)!!.bytes } }
        File(folder).apply { mkdirs() }.resolve("$name.png").writeBytes(png)
    }

    private fun SemanticsNode.labels(): List<String> =
        config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()

    private fun nodes(): List<SemanticsNode> = scene.semanticsOwners.flatMap { owner ->
        fun all(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::all)
        all(owner.unmergedRootSemanticsNode)
    }

    override fun close() = ui { scene.close() }

    private fun <T> ui(action: () -> T): T {
        var result: Result<T>? = null
        SwingUtilities.invokeAndWait { result = runCatching(action) }
        return result!!.getOrThrow()
    }
}
