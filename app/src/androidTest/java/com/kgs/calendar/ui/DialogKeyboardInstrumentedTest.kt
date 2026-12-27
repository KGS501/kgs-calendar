package com.kgs.calendar.ui

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.UiAutomation
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.Surface
import android.view.accessibility.AccessibilityWindowInfo
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.kgs.calendar.MainActivity
import com.kgs.calendar.R
import com.kgs.calendar.ui.sources.NewCalendarGroupDialog
import com.kgs.calendar.ui.theme.KgsCalendarTheme
import java.io.File
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** On a phone held sideways, a popup's field and buttons stay above the keyboard. How a window makes room for it differs between Android versions. */
class DialogKeyboardInstrumentedTest {
    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val automation: UiAutomation = InstrumentationRegistry.getInstrumentation().uiAutomation
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var scenario: ActivityScenario<MainActivity>
    private var hardKeyboardSetting = "null"

    @Before
    fun prepare() {
        // The app asks for it when it starts, and that would cover the popup.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            automation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        hardKeyboardSetting = shell("settings get secure show_ime_with_hard_keyboard")
        shell("settings put secure show_ime_with_hard_keyboard 1")
        automation.serviceInfo = automation.serviceInfo.apply { flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS }
        automation.setRotation(Surface.ROTATION_90)
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    @After
    fun restore() {
        automation.setRotation(UiAutomation.ROTATION_UNFREEZE)
        shell(if (hardKeyboardSetting == "null") "settings delete secure show_ime_with_hard_keyboard" else "settings put secure show_ime_with_hard_keyboard $hardKeyboardSetting")
        if (::scenario.isInitialized) scenario.close()
    }

    @Test
    fun aNewGroupIsNamedAndCreatedAboveTheKeyboard() = check("group", R.string.create) { NewCalendarGroupDialog(onCreate = {}, onDismiss = {}) }

    @Test
    fun anAccountsAddressIsSavedAboveTheKeyboard() = check("server", R.string.save) {
        AccountFieldDialog(AccountFieldEdit(AccountField.ServerUrl, "https://cloud.example.com"), onDismiss = {}, onSave = {})
    }

    private fun check(name: String, button: Int, dialog: @Composable () -> Unit) {
        scenario.onActivity { it.setContent { KgsCalendarTheme { dialog() } } }
        composeRule.waitUntil(20_000) { composeRule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty() }
        composeRule.onAllNodes(hasSetTextAction()).onFirst().performClick()
        composeRule.waitUntil(20_000) { keyboard() != null }
        SystemClock.sleep(1_000)
        composeRule.waitForIdle()
        shot("dialog-keyboard-$name")
        val keyboard = checkNotNull(keyboard())
        assumeTrue("the keyboard floats or is off", keyboard.height() > 100)
        val field = onScreen(hasSetTextAction())
        val save = onScreen(hasText(context.getString(button)))
        assertTrue("$name: the field $field is under the keyboard $keyboard", field.bottom <= keyboard.top)
        assertTrue("$name: the button $save is under the keyboard $keyboard", save.bottom <= keyboard.top)
        assertTrue("$name: $field covers $save", field.bottom <= save.top)
    }

    private fun keyboard(): Rect? = automation.windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
        ?.let { window -> Rect().also(window::getBoundsInScreen) }?.takeIf { !it.isEmpty }

    private fun onScreen(matcher: SemanticsMatcher): Rect = composeRule.onAllNodes(matcher).onFirst().fetchSemanticsNode().let {
        val at = it.positionOnScreen
        Rect(at.x.toInt(), at.y.toInt(), at.x.toInt() + it.size.width, at.y.toInt() + it.size.height)
    }

    private fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command)).use { it.readBytes().decodeToString().trim() }

    /** Pictures for looking at, in the app's external files. */
    private fun shot(name: String) {
        val picture = automation.takeScreenshot() ?: return
        val folder = File(context.getExternalFilesDir(null), "shots").apply { mkdirs() }
        File(folder, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
