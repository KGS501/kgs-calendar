package com.kgs.calendar

import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.InsetDrawable
import android.util.TypedValue
import android.view.ContextThemeWrapper
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.kgs.calendar.data.settings.AppColorMode
import com.kgs.calendar.data.settings.AppThemeMode
import com.kgs.calendar.data.settings.SettingsStore
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
class StartWindowThemeTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    @Config(sdk = [29, 34], qualifiers = "notnight")
    fun `start window is light while the system is light`() = assertStartWindow(R.style.Theme_KgsCalendar, light = true)

    @Test
    @Config(sdk = [29, 34], qualifiers = "night")
    fun `start window is dark while the system is dark`() = assertStartWindow(R.style.Theme_KgsCalendar, light = false)

    @Test
    @Config(sdk = [34], qualifiers = "night")
    fun `light setting wins over a dark system`() =
        assertStartWindow(AppColorMode.Light.startWindowTheme(), light = true)

    @Test
    @Config(sdk = [34], qualifiers = "notnight")
    fun `dark setting wins over a light system`() =
        assertStartWindow(AppColorMode.Dark.startWindowTheme(), light = false)

    @Test
    fun `automatic setting leaves the start window to the system`() =
        assertEquals(Resources.ID_NULL, AppColorMode.Auto.startWindowTheme())

    @Test
    @Config(sdk = [34], qualifiers = "sw411dp")
    fun `splash logo is as large as the loading screen's on a phone`() = assertSplashLogo(72f)

    @Test
    @Config(sdk = [34], qualifiers = "sw600dp")
    fun `splash logo is as large as the loading screen's on a small tablet`() = assertSplashLogo(90f)

    @Test
    @Config(sdk = [34], qualifiers = "sw800dp")
    fun `splash logo is as large as the loading screen's on a large tablet`() = assertSplashLogo(112f)

    @Test
    @Config(sdk = [34], qualifiers = "sw411dp-night")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `splash logo keeps its white blocks on a dark background`() {
        val bitmap = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888)
        context.getDrawable(R.drawable.kgs_splash_icon)!!.apply { setBounds(0, 0, 400, 400) }.draw(Canvas(bitmap))
        // The logo lies between 150 and 250.
        val blue = 0xFF2F5AEA.toInt()
        assertEquals(blue, bitmap.getPixel(200, 228))
        listOf(185 to 203, 200 to 203, 214 to 188, 214 to 217).forEach { (x, y) ->
            assertEquals("$x, $y", Color.WHITE, bitmap.getPixel(x, y))
        }
        // Between the pins, above the body.
        assertEquals(Color.TRANSPARENT, bitmap.getPixel(200, 165))
    }

    private fun assertSplashLogo(size: Float) {
        val icon = context.getDrawable(R.drawable.kgs_splash_icon) as InsetDrawable
        // Android draws the picture with 162 dp, and then shows it with 288 dp.
        icon.setBounds(0, 0, 1620, 1620)
        assertEquals(size, icon.drawable!!.bounds.width() * 288f / 1620f, 1f)
    }

    @Test
    fun `loading screen starts with the saved colours`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = SettingsStore(
                PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "settings.preferences_pb") },
            )
            assertEquals(AppThemeMode.KgsBlue to AppColorMode.Auto, store.startColors())
            runBlocking {
                store.setThemeMode(AppThemeMode.KgsWarm)
                store.setColorMode(AppColorMode.Dark)
            }
            assertEquals(AppThemeMode.KgsWarm to AppColorMode.Dark, store.startColors())
        } finally {
            scope.cancel()
        }
    }

    private fun assertStartWindow(theme: Int, light: Boolean) {
        val background = if (light) 0xFFEDF6FF.toInt() else 0xFF101923.toInt()
        val colors = mutableListOf(
            android.R.attr.windowBackground,
            android.R.attr.statusBarColor,
            android.R.attr.navigationBarColor,
        )
        if (android.os.Build.VERSION.SDK_INT >= 31) colors += android.R.attr.windowSplashScreenBackground
        colors.forEach { assertEquals(background, valueOf(theme, it)) }
        listOf(android.R.attr.windowLightStatusBar, android.R.attr.windowLightNavigationBar).forEach {
            assertEquals(light, valueOf(theme, it) != 0)
        }
    }

    private fun valueOf(theme: Int, attribute: Int): Int = TypedValue().also {
        ContextThemeWrapper(context, theme).theme.resolveAttribute(attribute, it, true)
    }.data
}
