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
import kotlinx.datetime.DayOfWeek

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

    /** The app's setting counts, whatever the language and the system say. */
    @Test
    fun theWeekStartsAsInTheSettings() {
        val names = listOf("Montag", "Dienstag", "Mittwoch", "Donnerstag", "Freitag", "Samstag", "Sonntag")
        for (first in listOf(DayOfWeek.MONDAY, DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)) Picker(757, 1f, first).use { picker ->
            picker.shot("date-picker-$first")
            val start = first.ordinal
            assertEquals(names.drop(start) + names.take(start), names.sortedBy { picker.where(it, exact = true).left }, "$first")
            // Every day is below its weekday.
            for ((day, weekday) in listOf(1 to "Sonntag", 7 to "Samstag", 27 to "Freitag", 30 to "Montag")) {
                assertEquals(picker.where(weekday, exact = true).center.x, picker.where("$weekday, $day. November 2026", exact = true).center.x, 1f, "$first: $day.")
            }
        }
    }

    @Test
    fun aDayAMonthAndAYearCanBeChosen() = Picker(757, 1f).use { picker ->
        picker.tap(" 5. November 2026")
        assertTrue("5. Nov. 2026" in picker.texts(), "${picker.texts()}")
        picker.tap("Nächster Monat")
        assertTrue("Dezember 2026" in picker.texts(), "${picker.texts()}")
        picker.tap("Voriger Monat")
        picker.tap("Jahr wählen")
        picker.shot("date-picker-years")
        picker.tap("2028")
        assertTrue("November 2028" in picker.texts(), "${picker.texts()}")
        picker.tap(" 9. November 2028")
        // Typing starts with the same day, and the month is still there afterwards.
        picker.tap("Datum eintippen")
        picker.shot("date-picker-typing")
        assertTrue("9. Nov. 2028" in picker.texts(), "${picker.texts()}")
        picker.tap("Übernehmen")
        assertEquals("2028-11-09", picker.chosen)
    }

    @Test
    fun aLowWindowLeavesOutTheHeader() {
        assertEquals(DatePickerHeader.Full, datePickerHeader(512.dp, fontScale = 1f))
        assertEquals(DatePickerHeader.Date, datePickerHeader(500.dp, fontScale = 1f))
        assertEquals(DatePickerHeader.None, datePickerHeader(440.dp, fontScale = 1f))
    }
}

@OptIn(ExperimentalComposeUiApi::class)
private class Picker(height: Int, fontScale: Float, firstDayOfWeek: DayOfWeek = DayOfWeek.MONDAY) : AutoCloseable {
    private var time = 0L
    var chosen: String? = null
        private set
    private val scene: ImageComposeScene = ui {
        ImageComposeScene(420, height, Density(1f, fontScale)) {
            CompositionLocalProvider(LocalAppLocale provides appLocaleOf("de"), LocalFirstDayOfWeek provides firstDayOfWeek) {
                MaterialTheme {
                    Box(Modifier.fillMaxSize()) { DatePickerField(ChosenDate, onValueChange = { chosen = it }, label = "Beginn") }
                }
            }
        }
    }

    init {
        settle()
        tap(Offset(60f, 25f))
    }

    private fun tap(at: Offset) = listOf(PointerEventType.Press, PointerEventType.Release).forEach { type ->
        ui { scene.sendPointerEvent(type, at, timeMillis = time / 1_000_000, type = PointerType.Touch) }
        settle()
    }

    fun tap(text: String) = tap(where(text).center)

    private fun settle() = repeat(12) { ui { scene.render(time.also { time += 50_000_000L }).close() } }

    /** The topmost element whose text or description contains this, or is this. */
    fun where(text: String, exact: Boolean = false): Rect = assertNotNull(
        ui { nodes().filter { node -> node.labels().any { if (exact) it == text else text in it } }.map { it.boundsInRoot }.filter { !it.isEmpty }.minByOrNull { it.top } },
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
