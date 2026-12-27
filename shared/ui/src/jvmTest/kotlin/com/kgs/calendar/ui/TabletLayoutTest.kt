package com.kgs.calendar.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.kgs.calendar.data.settings.AppColorMode
import com.kgs.calendar.data.settings.TabletPanes
import com.kgs.calendar.desktop.DesktopAppGraph
import com.kgs.calendar.desktop.seedDemoData
import com.kgs.calendar.domain.model.CalendarViewMode
import com.kgs.calendar.time.defaultAppLocale
import com.kgs.calendar.ui.desktop.CalendarChrome
import com.kgs.calendar.ui.desktop.LocalCalendarChrome
import com.kgs.calendar.ui.desktop.LocalPaneLayout
import com.kgs.calendar.ui.desktop.PaneLayoutPreferences
import com.kgs.calendar.ui.res.*
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import java.nio.file.Files
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The whole app with demo data on a tablet's touch screen, one dp per pixel, driven by taps and swipes. */
class TabletLayoutTest {
    @Test
    fun sidewaysTheColumnsPinAndUnpin() = tablet(1280, 800) {
        shot("landscape-start")
        // The sidebar is open from the start; its pin puts it away.
        tap(Res.string.tablet_unpin_sidebar)
        frames(6); shot("landscape-sidebar-leaving")
        settle()
        assertEquals(false, panes(landscape = true).sidebarPinned)
        shot("landscape-sidebar-away")
        // Its button slides it in over the calendar, and the pin makes it a column again.
        tap(Res.string.menu)
        frames(5); shot("landscape-sidebar-entering")
        settle(); shot("landscape-sidebar-drawer")
        tap(Res.string.tablet_pin_sidebar)
        frames(1)
        val pin = where(Res.string.tablet_unpin_sidebar)
        frames(8); shot("landscape-sidebar-docking")
        assertEquals(pin, where(Res.string.tablet_unpin_sidebar), "the sidebar moved while it became a column")
        settle(); shot("landscape-sidebar-pinned")
        assertEquals(true, panes(landscape = true).sidebarPinned)
        // The tasks do the same from the other side.
        tap(Res.string.tasks)
        settle(); shot("landscape-tasks-drawer")
        tap(Res.string.desktop_pin_tasks)
        frames(8); shot("landscape-tasks-docking")
        settle(); shot("landscape-both-pinned")
        panes(landscape = true).let { assertTrue(it.sidebarPinned && it.tasksPinned, "$it") }
        // The grip makes the tasks wider, and the width is kept.
        swipe(from = Offset(936f, 400f), to = Offset(896f, 400f))
        assertEquals(376f, panes(landscape = true).tasksWidthDp, 12f)
        settle(); shot("landscape-tasks-wider")
        assertEquals(null, savedPanes(landscape = false))
    }

    @Test
    fun uprightOneColumnTakesTheOthersPlace() = tablet(800, 1280) {
        shot("portrait-start")
        tap(Res.string.menu)
        settle(); shot("portrait-sidebar-drawer")
        // A tap beside the drawer closes it, a swipe to its edge as well; neither pins it.
        tap(700f, 700f)
        settle(); shot("portrait-sidebar-closed")
        assertEquals(null, savedPanes(landscape = false))
        tap(Res.string.menu)
        settle()
        tap(Res.string.tablet_pin_sidebar)
        settle(); shot("portrait-sidebar-pinned")
        assertEquals(true, panes(landscape = false).sidebarPinned)
        tap(Res.string.tasks)
        settle(); shot("portrait-tasks-over-sidebar")
        tap(Res.string.desktop_pin_tasks)
        frames(8); shot("portrait-tasks-docking")
        settle(); shot("portrait-tasks-pinned")
        // The narrow toolbar's buttons don't cover each other.
        val buttons = listOf(Res.string.menu, Res.string.today, Res.string.search).map(::where).sortedBy { it.left }
        buttons.zipWithNext { a, b -> assertTrue(a.right <= b.left, "$a covers $b") }
        panes(landscape = false).let { assertTrue(it.tasksPinned && !it.sidebarPinned, "$it") }
    }

    @Test
    fun aSwipePutsTheDrawerAway() = tablet(800, 1280) {
        tap(Res.string.tasks)
        settle()
        swipe(from = Offset(560f, 900f), to = Offset(600f, 900f))
        settle(); shot("portrait-short-swipe")
        swipe(from = Offset(560f, 900f), to = Offset(720f, 900f))
        settle(); shot("portrait-long-swipe")
    }

    @Test
    fun theViewsFillTheTablet() = tablet(1280, 800) {
        for (view in CalendarViewMode.entries) {
            select(view)
            settle(); shot("landscape-view-$view")
        }
        dark()
        select(CalendarViewMode.Month)
        settle(); shot("landscape-month-dark")
    }

    @Test
    fun anEventOpensInAFloatingWindow() = tablet(1280, 800) {
        // The agenda shows some of these on every day of the week.
        select(CalendarViewMode.Agenda)
        settle()
        tapText("Birthday: Lisa", "Team stand-up", "Laundry day", "Grandma visiting", "Design review", "Lunch with Max")
        settle(); shot("event-window")
        val opened = assertNotNull(window(), "no window opened")
        assertTrue(opened.width in 300f..520f && opened.left > 0f && opened.right < 1280f && opened.top > 0f, "$opened")
        // Its handle moves it with the finger, and it stays where it is put.
        val handle = Offset(opened.center.x, opened.top + 10f)
        val target = if (opened.center.x > 640f) -160f else 160f
        swipe(from = handle, to = handle + Offset(target, 0f))
        settle(); shot("event-window-moved")
        assertEquals(opened.left + target, assertNotNull(window()).left, 3f)
        // A tap beside it closes it.
        tap(if (target < 0) 1262f else 18f, 780f)
        settle(); shot("event-window-closed")
        assertEquals(null, window())
    }

    private fun tablet(width: Int, height: Int, test: Tablet.() -> Unit) {
        Tablet(width, height).use { it.test() }
    }
}

/** With [chrome] Desktop it is a window on Windows instead. Without [demo] the calendar is empty. */
internal class Tablet(
    private var width: Int,
    private var height: Int,
    private val chrome: CalendarChrome = CalendarChrome.Mobile,
    demo: Boolean = true,
) : AutoCloseable {
    private val folder = Files.createTempDirectory("kgs-tablet").toFile()
    private val graph = DesktopAppGraph(folder)
    val viewModel: CalendarViewModel
    private lateinit var scene: ImageComposeScene
    private var time = 0L
    // Its own, so that no test finds the columns another one pinned.
    private val panes = PaneLayoutPreferences()
    private val info = object : WindowInfo {
        override val isWindowFocused = true
        override var containerSize by mutableStateOf(IntSize(width, height))
    }
    private val owner = object : LifecycleOwner {
        override val lifecycle = LifecycleRegistry.createUnsafe(this)
    }

    init {
        runBlocking {
            if (demo) seedDemoData(graph.repository)
            graph.settingsStore.setColorMode(AppColorMode.Light)
            graph.settingsStore.setWelcomeCompleted(true)
            graph.settingsStore.dismissWhatsNew()
        }
        viewModel = graph.createViewModel()
        ui {
            (owner.lifecycle as LifecycleRegistry).currentState = Lifecycle.State.RESUMED
            scene = ImageComposeScene(width, height) {
                CompositionLocalProvider(
                    LocalLifecycleOwner provides owner, LocalCalendarChrome provides chrome, LocalWindowInfo provides info,
                    LocalPaneLayout provides panes,
                ) { KgsCalendarApp(viewModel) }
            }
        }
        until("the calendar is loaded") { viewModel.uiState.value.initialDataLoaded && viewModel.tabletPanes.value != null }
        repeat(2) { settle() }
    }

    fun <T> ui(block: () -> T): T {
        var result: Result<T>? = null
        SwingUtilities.invokeAndWait { result = runCatching(block) }
        return result!!.getOrThrow()
    }

    private fun until(what: String, condition: () -> Boolean) {
        val end = System.nanoTime() + 20_000_000_000
        while (!ui(condition)) {
            check(System.nanoTime() < end) { "Timed out until $what" }
            Thread.sleep(20)
        }
    }

    private fun render(stepMillis: Int = 16) = scene.render(time.also { time += stepMillis * 1_000_000L })

    fun frames(count: Int, stepMillis: Int = 16) = repeat(count) { ui { render(stepMillis).close() } }

    /** Lets every animation end and the data it asked for arrive. */
    fun settle() {
        frames(16, stepMillis = 50)
        Thread.sleep(120)
        frames(8, stepMillis = 50)
    }

    private fun touch(type: PointerEventType, at: Offset) =
        ui { scene.sendPointerEvent(type, at, timeMillis = time / 1_000_000, type = PointerType.Touch) }

    fun press(at: Offset) = touch(PointerEventType.Press, at)
    fun moveTo(at: Offset) = touch(PointerEventType.Move, at)
    fun release(at: Offset) = touch(PointerEventType.Release, at)

    /** Turns or folds the screen. */
    fun resize(width: Int, height: Int) {
        this.width = width
        this.height = height
        ui {
            info.containerSize = IntSize(width, height)
            scene.constraints = Constraints.fixed(width, height)
        }
    }

    fun tap(x: Float, y: Float) {
        touch(PointerEventType.Press, Offset(x, y))
        frames(2)
        touch(PointerEventType.Release, Offset(x, y))
    }

    fun tap(label: StringResource) = where(label).center.let { tap(it.x, it.y) }

    /** The topmost control with this name. */
    fun where(label: StringResource): Rect {
        val name = label.text(defaultAppLocale())
        return find("the control \"$name\"") { it.has(SemanticsProperties.ContentDescription) { names -> name in names } }
    }

    /** Taps the first of the titles that is on the screen. */
    fun tapText(vararg titles: String) = find("one of ${titles.toList()}") {
        it.has(SemanticsProperties.Text) { texts -> texts.any { text -> text.text in titles } }
    }.center.let { tap(it.x, it.y) }

    /** Where the floating window is, or null without one. */
    fun window(): Rect? = tagged(KgsModalBottomSheetSurfaceTag)

    fun tagged(tag: String): Rect? = ui { nodes().firstOrNull { it.has(SemanticsProperties.TestTag) { name -> name == tag } }?.boundsInRoot }

    /** How far the selected day is from the timeline's first column. */
    fun offsetOfSelectedDay(): Int? = ui { nodes().firstNotNullOfOrNull { it.config.getOrNull(TimelineSelectedDayOffsetPxSemanticsKey) } }

    private fun find(what: String, matches: (SemanticsNode) -> Boolean): Rect {
        // The drawers are drawn after what they cover.
        val bounds = ui { nodes().filter(matches).map { it.boundsInRoot }.lastOrNull { !it.isEmpty && it.center.x in 0f..width.toFloat() && it.center.y in 0f..height - 60f } }
        if (bounds == null) shot("missing")
        return assertNotNull(bounds, "$what is not on the screen")
    }

    private fun <T> SemanticsNode.has(key: SemanticsPropertyKey<T>, matches: (T) -> Boolean) = config.getOrNull(key)?.let(matches) == true

    @OptIn(ExperimentalComposeUiApi::class)
    private fun nodes(): List<SemanticsNode> = scene.semanticsOwners.flatMap { owner ->
        fun all(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::all)
        all(owner.unmergedRootSemanticsNode)
    }

    fun swipe(from: Offset, to: Offset) {
        touch(PointerEventType.Press, from)
        for (step in 1..12) {
            frames(1)
            touch(PointerEventType.Move, from + (to - from) * (step / 12f))
        }
        frames(1)
        touch(PointerEventType.Release, to)
    }

    fun select(view: CalendarViewMode) = ui { viewModel.selectView(view) }

    fun dark() = runBlocking { graph.settingsStore.setColorMode(AppColorMode.Dark) }

    fun savedPanes(landscape: Boolean): TabletPanes? {
        Thread.sleep(150)
        return ui { viewModel.tabletPanes.value }?.let { if (landscape) it.landscape else it.portrait }
    }

    fun panes(landscape: Boolean): TabletPanes = assertNotNull(savedPanes(landscape), "nothing was saved")

    /** Pictures for looking at, only when a folder for them is given. */
    fun shot(name: String) {
        val folder = System.getenv("KGS_TEST_SHOTS")?.let(::File) ?: return
        folder.mkdirs()
        ui { render().use { image -> File(folder, "$name.png").writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes) } }
    }

    override fun close() {
        ui { scene.close() }
        folder.deleteRecursively()
    }
}
