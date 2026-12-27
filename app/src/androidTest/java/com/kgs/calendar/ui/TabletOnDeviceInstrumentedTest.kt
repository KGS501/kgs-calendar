package com.kgs.calendar.ui

import android.Manifest
import android.app.UiAutomation
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.SystemClock
import android.view.KeyEvent
import android.view.Surface
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.kgs.calendar.KgsCalendarApplication
import com.kgs.calendar.MainActivity
import com.kgs.calendar.R
import com.kgs.calendar.data.settings.TabletPanes
import com.kgs.calendar.domain.model.CalendarViewMode
import com.kgs.calendar.domain.model.EventEditPayload
import com.kgs.calendar.time.*
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.*
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * What only a real screen shows of the tablet layout: turning it, a smaller split-screen window, the
 * keyboard, the system bars and the back gesture. Runs on a tablet-sized device and is skipped on a phone.
 */
class TabletOnDeviceInstrumentedTest {
    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val automation: UiAutomation = InstrumentationRegistry.getInstrumentation().uiAutomation
    private lateinit var scenario: ActivityScenario<MainActivity>

    @Before
    fun prepare() {
        assumeTrue("needs a tablet", context.resources.configuration.smallestScreenWidthDp >= 600)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            automation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        val graph = KgsCalendarApplication.graph(context)
        runBlocking {
            graph.settingsStore.setWelcomeCompleted(true)
            graph.settingsStore.markExactAlarmPromptShown()
            graph.settingsStore.dismissWhatsNew()
            graph.repository.ensureLocalCalendar()
            graph.repository.createEvent(
                EventEditPayload(
                    title = EventTitle,
                    collectionHref = null,
                    date = LocalDate.now(),
                    startTime = LocalTime(10, 0),
                    endTime = LocalTime(12, 0),
                    allDay = false,
                    description = null,
                    location = null,
                    locationMapVerified = null,
                    manualColor = null,
                    recurrenceRule = null,
                    reminderMinutes = emptyList(),
                ),
            )
            graph.settingsStore.setSelectedView(CalendarViewMode.Day)
            // The columns as in a new installation, whatever an earlier test or a person left on the device.
            for (landscape in listOf(false, true)) {
                graph.settingsStore.setTabletPanes(landscape, TabletPanes(sidebarWidthDp = 296f, sidebarPinned = landscape, tasksWidthDp = 336f, tasksPinned = false))
            }
        }
        automation.setRotation(Surface.ROTATION_0)
        scenario = ActivityScenario.launch(MainActivity::class.java)
        turn(landscape = false)
    }

    @After
    fun restore() {
        originalSize?.let { shell("wm size $it") }
        automation.setRotation(UiAutomation.ROTATION_UNFREEZE)
        if (::scenario.isInitialized) scenario.close()
    }

    @Test
    fun columnsBelongToTheOrientationAndBackClosesADrawer() {
        named(context.getString(R.string.menu)).performClick()
        await("the sidebar") { exists(hasContentDescription(PinSidebar)) }
        shot("columns-portrait-drawer")
        back()
        await("the closed sidebar") { !exists(hasContentDescription(PinSidebar)) }
        assertEquals(Lifecycle.State.RESUMED, scenario.state)

        turn(landscape = true)
        // Sideways the sidebar starts as a column.
        await("the column") { exists(hasContentDescription(UnpinSidebar)) }
        named(context.getString(R.string.tasks)).performClick()
        await("the tasks") { exists(hasContentDescription(PinTasks)) }
        named(PinTasks).performClick()
        await("the tasks column") { exists(hasContentDescription(UnpinTasks)) }
        shot("columns-landscape-both")

        turn(landscape = false)
        assertTrue(!exists(hasContentDescription(UnpinTasks)) && !exists(hasContentDescription(UnpinSidebar)))
        shot("columns-portrait-again")
        turn(landscape = true)
        await("both columns again") { exists(hasContentDescription(UnpinTasks)) && exists(hasContentDescription(UnpinSidebar)) }
        named(UnpinTasks).performClick()
        await("the tasks put away") { !exists(hasContentDescription(UnpinTasks)) }
    }

    @Test
    fun aHalfTypedEventSurvivesTurningAndASmallWindow() {
        named(context.getString(R.string.create)).performClick()
        await("the choice") { exists(hasText(context.getString(R.string.event))) }
        first(hasText(context.getString(R.string.event))).performClick()
        await("the editor") { exists(hasSetTextAction()) }
        first(hasSetTextAction()).performClick()
        settle()
        first(hasSetTextAction()).performTextInput(Draft)
        await("the typed text") { exists(hasText(Draft)) }
        shot("editor-portrait")
        assertAboveKeyboard("portrait")

        turn(landscape = true)
        await("the text") { exists(hasText(Draft)) }
        first(hasText(Draft)).performClick()
        shot("editor-landscape")
        assertAboveKeyboard("landscape")

        turn(landscape = false)
        // As wide as a phone, like in a split screen: the phone layout takes the draft over.
        resize(widthDp = 420)
        await("the text in the small window") { exists(hasText(Draft)) }
        shot("editor-small")
        resize(widthDp = null)
        await("the text in the large window") { exists(hasText(Draft)) }
        shot("editor-large-again")
    }

    @Test
    fun anEventsWindowStaysOnTheTurnedScreenAndBackClosesIt() {
        turn(landscape = true)
        await("the event") { exists(hasText(EventTitle)) }
        shot("event-timeline")
        first(hasText(EventTitle)).performTouchInput { click() }
        await("its window") { exists(hasTestTag(KgsModalBottomSheetSurfaceTag)) }
        settle()
        shot("event-window-landscape")
        assertInsideScreen(window())
        turn(landscape = false)
        await("its window upright") { exists(hasTestTag(KgsModalBottomSheetSurfaceTag)) }
        settle()
        shot("event-window-portrait")
        assertInsideScreen(window())
        back()
        await("the closed window") { !exists(hasTestTag(KgsModalBottomSheetSurfaceTag)) }
        assertEquals(Lifecycle.State.RESUMED, scenario.state)
    }

    @Test
    fun theControlsStayClearOfTheSystemBars() {
        for (landscape in listOf(false, true)) {
            turn(landscape)
            val (top, bottom, height) = bars()
            val today = bounds(first(hasContentDescription(context.getString(R.string.today))))
            assertTrue("the toolbar is under the status bar: $today, $top", today.top >= top)
            val create = bounds(first(hasContentDescription(context.getString(R.string.create))))
            assertTrue("the create button is under the navigation bar: $create", create.bottom <= height - bottom)
            shot("bars-$landscape")
        }
    }

    private fun turn(landscape: Boolean) {
        automation.setRotation(if (landscape) Surface.ROTATION_90 else Surface.ROTATION_0)
        await("the turned screen") {
            var turned = false
            scenario.onActivity { turned = it.window.decorView.run { width > 0 && (width > height) == landscape } }
            turned && exists(hasContentDescription(context.getString(R.string.today)))
        }
        settle()
    }

    private var originalSize: String? = null

    /** Null brings the original size back. */
    private fun resize(widthDp: Int?) {
        val metrics = context.resources.displayMetrics
        if (originalSize == null) originalSize = shell("wm size").lines().last { "size" in it }.substringAfter(": ").trim()
        val height = originalSize!!.substringAfter('x')
        val size = widthDp?.let { "${(it * metrics.density).toInt()}x$height" } ?: originalSize!!
        shell("wm size $size")
        await("the resized screen") {
            var width = 0
            scenario.onActivity { width = it.window.decorView.width }
            width == size.substringBefore('x').toInt()
        }
        settle()
    }

    private fun shell(command: String): String =
        android.os.ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command))
            .use { it.readBytes().decodeToString().trim() }

    private fun back() {
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        settle()
    }

    private fun settle() {
        composeRule.waitForIdle()
        SystemClock.sleep(700)
        composeRule.waitForIdle()
    }

    private fun await(what: String, condition: () -> Boolean) {
        try {
            composeRule.waitUntil(timeoutMillis = 30_000, condition = condition)
        } catch (error: Throwable) {
            shot("missing")
            throw AssertionError("Waited in vain for $what", error)
        }
    }

    private fun exists(matcher: SemanticsMatcher) =
        composeRule.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()

    private fun first(matcher: SemanticsMatcher) = composeRule.onAllNodes(matcher).onFirst()

    private fun named(description: String) = first(hasContentDescription(description))

    private fun bounds(node: SemanticsNodeInteraction): Rect = node.fetchSemanticsNode().boundsInWindow

    private fun window(): Rect = bounds(first(hasTestTag(KgsModalBottomSheetSurfaceTag)))

    private fun assertInsideScreen(rect: Rect) {
        scenario.onActivity {
            val view = it.window.decorView
            assertTrue("$rect on ${view.width}x${view.height}", rect.left >= 0 && rect.top >= 0 && rect.right <= view.width && rect.bottom <= view.height)
        }
    }

    /** The heights of the status and navigation bar and of the window. */
    private fun bars(): Triple<Int, Int, Int> {
        var result = Triple(0, 0, 0)
        scenario.onActivity {
            val view = it.window.decorView
            val insets = ViewCompat.getRootWindowInsets(view)!!.getInsets(WindowInsetsCompat.Type.systemBars())
            result = Triple(insets.top, insets.bottom, view.height)
        }
        return result
    }

    private fun assertAboveKeyboard(where: String) {
        settle()
        var keyboard = 0
        var height = 0
        scenario.onActivity {
            val view = it.window.decorView
            height = view.height
            keyboard = ViewCompat.getRootWindowInsets(view)!!.getInsets(WindowInsetsCompat.Type.ime()).bottom
        }
        val field = composeRule.onAllNodes(hasText(Draft)).fetchSemanticsNodes()
            .first { it.config.getOrNull(SemanticsProperties.EditableText) != null }.boundsInWindow
        assertTrue("$where: the title $field is under the keyboard ($keyboard of $height)", field.bottom <= height - keyboard)
        android.util.Log.i("TabletOnDevice", "$where: keyboard $keyboard of $height, title $field")
    }

    /** Pictures for looking at, in the app's external files. */
    private fun shot(name: String) {
        SystemClock.sleep(500)
        val picture = automation.takeScreenshot() ?: return
        val folder = File(context.getExternalFilesDir(null), "shots").apply { mkdirs() }
        File(folder, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private companion object {
        const val EventTitle = "Tablet check"
        const val Draft = "Half typed"
        const val PinSidebar = "Keep the sidebar open beside the calendar"
        const val UnpinSidebar = "Close the sidebar"
        const val PinTasks = "Keep the tasks open beside the calendar"
        const val UnpinTasks = "Close the tasks pane"
    }
}
