package com.kgs.calendar.ui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.kgs.calendar.data.settings.AppColorMode
import com.kgs.calendar.data.settings.AppLanguageMode
import com.kgs.calendar.desktop.DesktopAppGraph
import com.kgs.calendar.desktop.seedDemoData
import com.kgs.calendar.domain.model.CalendarViewMode
import com.kgs.calendar.time.appLocaleOf
import com.kgs.calendar.ui.layout.LocalSideCutout
import com.kgs.calendar.ui.res.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import java.nio.file.Files
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private const val Width = 874
private const val Height = 402
private const val Cutout = 62

/** The arrow beside the month, with the space around it. */
private const val MonthArrow = 30f

/** Overdue cards pulse up to 0.9 % of their width beyond their place on each side, and shake by 1.6 dp. */
private fun pulse(bounds: Rect) = 2f + bounds.width * 0.01f

/** The whole app with demo data on a phone turned sideways, one dp per pixel, with its camera cutout left or right. */
class SidewaysPhoneTest {
    /** The three navigation buttons are opposite the camera, or on its side when the phone is turned the other way. */
    @Test
    fun nothingToReadOrTapIsUnderACutoutOrTheNavigationButtons() = everyScreenIsClear(left = 30, right = 48)

    @Test
    fun nothingToReadOrTapIsUnderACutoutOnTheLeft() = everyScreenIsClear(left = Cutout, right = 0)

    @Test
    fun nothingToReadOrTapIsUnderACutoutOnTheRight() = everyScreenIsClear(left = 0, right = Cutout)

    /** Half of a split screen is wider than high as well, but as narrow as an upright phone. */
    @Test
    fun theAllDayToggleHasItsOwnPlaceInTheEnglishToolbar() = theAllDayToggleHasItsOwnPlace(AppLanguageMode.English, labelledFrom = 640)

    /** The German label is longer: at 640 dp there is no room for it beside "September". */
    @Test
    fun theAllDayToggleHasItsOwnPlaceInTheGermanToolbar() = theAllDayToggleHasItsOwnPlace(AppLanguageMode.German, labelledFrom = 700)

    private fun theAllDayToggleHasItsOwnPlace(language: AppLanguageMode, labelledFrom: Int) {
        // From wide to narrow: the first one shows how wide the toggle is with its label.
        var labelled = 0f
        for ((width, fontScale) in listOf(874 to 1f, 700 to 1f, 640 to 1f, 520 to 1.3f, 411 to 1f, 360 to 1.15f, 320 to 1f)) {
            SidewaysPhone(width = width, height = 300, fontScale = fontScale, language = language).use { phone ->
                phone.select(CalendarViewMode.ThreeDay)
                // The toggle leaves room for the longest month, so it doesn't change from month to month.
                phone.select(LocalDate(2026, 9, 16))
                phone.settle()
                phone.shot("toolbar-$language-$width")
                val toggle = phone.whereTag("landscapeTimelineCompactToggle")
                val month = phone.whereTag("calendar-toolbar-month", textInside = true)
                assertTrue(month.right <= toggle.left, "$width dp: the toggle $toggle covers the month $month")
                val search = phone.where(Res.string.search)
                assertTrue(toggle.right <= search.left, "$width dp: the toggle $toggle covers the search $search")
                assertEquals(width >= labelledFrom, toggle.width > 60f, "$width dp: $toggle")
                if (labelled == 0f) labelled = toggle.width
                if (width < labelledFrom) {
                    // An icon only where the label, in the middle, would reach the month's arrow or the buttons.
                    val left = (width - labelled) / 2
                    assertTrue(
                        left < month.right + MonthArrow || width - left > search.left,
                        "$width dp: the label, $labelled wide, would fit between $month and $search",
                    )
                }
                phone.tap(toggle.center)
                phone.settle()
                phone.where(Res.string.show_timeline_all_day_section)
            }
        }
    }

    /** A screen reader stops at everything that can be tapped, so it needs something to say there. */
    @Test
    fun everythingToTapHasAName() = SidewaysPhone(width = 411, height = 900).use { phone ->
        with(phone) {
            for (view in CalendarViewMode.entries) {
                select(view)
                settle()
                checkNames("$view")
            }
            tap(where(Res.string.menu).center)
            settle()
            checkNames("sidebar")
            // A calendar's checkbox is called like the calendar, so it can be told apart from the others.
            assertTrue("Lokal" in toggleNames(), "${toggleNames()}")
            tap(Offset(400f, 880f))
            settle()
            tap(where(Res.string.tasks).center)
            settle()
            checkNames("tasks")
            tap(Offset(10f, 880f))
            settle()
            tap(where(Res.string.create).center)
            settle()
            checkNames("create menu")
            tap(whereText(Res.string.event).center)
            settle()
            checkNames("editor")
            tap(where(Res.string.close).center)
            settle()
            assertTrue(hasTag("calendar-toolbar-month"))
            tap(where(Res.string.menu).center)
            settle()
            tap(whereText(Res.string.app_settings).center)
            settle()
            checkNames("settings")
            assertFalse(hasTag("calendar-toolbar-month"), "The calendar is still there under the settings")
        }
    }

    private fun everyScreenIsClear(left: Int, right: Int) = SidewaysPhone(left, right).use { phone ->
        with(phone) {
            for (view in CalendarViewMode.entries) {
                select(view)
                settle(); check("$view")
            }
            select(CalendarViewMode.ThreeDay)
            settle()
            // The space is there once, and only on the cutout's side: the icon keeps its 13 dp inside its button.
            val menu = where(Res.string.menu)
            assertEquals(left + 13f, menu.left, 1f)
            tap(menu.center)
            settle(); check("sidebar")
            tap(Offset(Width / 2f + 100f, Height - 20f))
            settle()
            tap(where(Res.string.tasks).center)
            settle(); check("tasks")
            tap(Offset(Width / 2f - 100f, Height - 20f))
            settle()
            tap(where(Res.string.create).center)
            settle(); check("create menu")
            tap(whereText(Res.string.event).center)
            settle(); check("editor")
            tap(where(Res.string.close).center)
            settle()
            tap(where(Res.string.search).center)
            settle(); check("search")
            tap(where(Res.string.back).center)
            settle()
            tap(where(Res.string.menu).center)
            settle()
            tap(whereText(Res.string.app_settings).center)
            settle(); check("settings")
        }
    }
}

private class SidewaysPhone(
    private val left: Int = 0,
    private val right: Int = 0,
    private val width: Int = Width,
    private val height: Int = Height,
    fontScale: Float = 1f,
    /** Set in the app, so a test doesn't depend on the language of the computer it runs on. */
    private val language: AppLanguageMode = AppLanguageMode.English,
) : AutoCloseable {
    private val folder = Files.createTempDirectory("kgs-phone").toFile()
    private val graph = DesktopAppGraph(folder)
    private val viewModel: CalendarViewModel
    private lateinit var scene: ImageComposeScene
    private var time = 0L
    private val owner = object : LifecycleOwner {
        override val lifecycle = LifecycleRegistry.createUnsafe(this)
    }

    init {
        runBlocking {
            seedDemoData(graph.repository)
            graph.settingsStore.setColorMode(AppColorMode.Light)
            graph.settingsStore.setLanguageMode(language)
            graph.settingsStore.setWelcomeCompleted(true)
            graph.settingsStore.dismissWhatsNew()
        }
        viewModel = graph.createViewModel()
        ui {
            (owner.lifecycle as LifecycleRegistry).currentState = Lifecycle.State.RESUMED
            // On the UI thread, as in the apps. By default, coroutines go on where their delay ended, and the pulse would lock up with a frame.
            scene = ImageComposeScene(width, height, Density(1f, fontScale), coroutineContext = Dispatchers.Main.immediate) {
                CompositionLocalProvider(
                    LocalLifecycleOwner provides owner,
                    LocalSideCutout provides WindowInsets(left = left, right = right),
                ) { KgsCalendarApp(viewModel) }
            }
        }
        val end = System.nanoTime() + 20_000_000_000
        while (!ui { viewModel.uiState.value.initialDataLoaded }) {
            check(System.nanoTime() < end) { "Timed out until the calendar is loaded" }
            Thread.sleep(20)
        }
        repeat(2) { settle() }
    }

    private fun <T> ui(block: () -> T): T {
        var result: Result<T>? = null
        SwingUtilities.invokeAndWait { result = runCatching(block) }
        return result!!.getOrThrow()
    }

    private fun render(stepMillis: Int) = scene.render(time.also { time += stepMillis * 1_000_000L })

    /** Lets every animation end and the data it asked for arrive. */
    fun settle() {
        repeat(16) { ui { render(50).close() } }
        Thread.sleep(120)
        repeat(8) { ui { render(50).close() } }
    }

    fun select(view: CalendarViewMode) = ui { viewModel.selectView(view) }

    fun select(date: LocalDate) = ui { viewModel.selectDate(date) }

    fun tap(at: Offset) {
        for (type in listOf(PointerEventType.Press, PointerEventType.Release)) {
            ui { scene.sendPointerEvent(type, at, timeMillis = time / 1_000_000, type = PointerType.Touch) }
            repeat(2) { ui { render(16).close() } }
        }
    }

    fun where(label: StringResource): Rect = find(label) { it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() }

    fun whereText(label: StringResource): Rect =
        find(label) { node -> node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } }

    fun whereTag(tag: String, textInside: Boolean = false): Rect = ui {
        val tagged = nodes().last { it.config.getOrNull(SemanticsProperties.TestTag) == tag && it.onScreen() }
        val node = if (textInside) all(tagged).last { SemanticsProperties.Text in it.config } else tagged
        node.boundsInRoot
    }

    /** Whether a screen reader finds it. */
    fun hasTag(tag: String): Boolean = ui { merged().any { it.config.getOrNull(SemanticsProperties.TestTag) == tag } }

    /** The topmost node with this name on the screen. */
    private fun find(label: StringResource, names: (SemanticsNode) -> List<String>): Rect {
        val name = label.text(appLocaleOf(checkNotNull(language.localeTag)))
        val found = ui { nodes().lastOrNull { name in names(it) && it.onScreen() }?.boundsInRoot }
        if (found == null) shot("missing")
        return assertNotNull(found, "\"$name\" is not on the screen")
    }

    /** Every text and every named control on the screen is beside the cutout. */
    fun check(screen: String) {
        shot("cutout-${if (left > 0) "left" else "right"}-$screen")
        val covered = ui {
            // The dimmed area beside something open is meant to reach under the cutout.
            nodes().filter { it.onScreen() && it.boundsInRoot.width < width }.mapNotNull { node ->
                val name = node.config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }
                    ?: node.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString()
                    ?: return@mapNotNull null
                val bounds = node.boundsInRoot
                "$name $bounds".takeIf { name.isNotBlank() && (bounds.left < left - pulse(bounds) || bounds.right > width - right + pulse(bounds)) }
            }
        }
        assertEquals(emptyList(), covered, "Under the cutout: $screen")
    }

    fun checkNames(screen: String) {
        shot("names-$screen")
        val unnamed = ui {
            merged().filter { node ->
                val name = node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() +
                    node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
                node.onScreen() && node.canBeTapped() && SemanticsProperties.EditableText !in node.config && name.all(String::isBlank)
            }.map { "${it.boundsInRoot}" }
        }
        assertEquals(emptyList(), unnamed, "Without a name: $screen")
    }

    fun toggleNames(): List<String> = ui {
        merged().filter { SemanticsProperties.ToggleableState in it.config }.flatMap { it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() }
    }

    private fun SemanticsNode.canBeTapped() = SemanticsProperties.HideFromAccessibility !in config &&
        (SemanticsActions.OnClick in config || SemanticsProperties.ToggleableState in config)

    /** The nodes as a screen reader gets them: a row with its texts is one. */
    @OptIn(ExperimentalComposeUiApi::class)
    private fun merged(): List<SemanticsNode> = scene.semanticsOwners.flatMap { all(it.rootSemanticsNode) }

    /** A closed drawer stays composed without being placed. */
    private fun SemanticsNode.onScreen() = layoutInfo.isPlaced && boundsInRoot.let { !it.isEmpty && it.center.x in 0f..width.toFloat() && it.center.y in 0f..height.toFloat() }

    @OptIn(ExperimentalComposeUiApi::class)
    private fun nodes(): List<SemanticsNode> = scene.semanticsOwners.flatMap { all(it.unmergedRootSemanticsNode) }

    private fun all(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::all)

    /** Pictures for looking at, only when a folder for them is given. */
    fun shot(name: String) {
        val folder = System.getenv("KGS_TEST_SHOTS")?.let(::File) ?: return
        folder.mkdirs()
        ui { render(16).use { image -> File(folder, "$name.png").writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes) } }
    }

    override fun close() {
        ui { scene.close() }
        folder.deleteRecursively()
    }
}
