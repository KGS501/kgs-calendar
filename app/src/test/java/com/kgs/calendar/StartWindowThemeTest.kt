package com.kgs.calendar

import android.content.Context
import android.content.res.Resources
import android.util.TypedValue
import android.view.ContextThemeWrapper
import androidx.test.core.app.ApplicationProvider
import com.kgs.calendar.data.settings.AppColorMode
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class StartWindowThemeTest {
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
