package com.kgs.calendar.widget

import android.appwidget.AppWidgetHostView
import android.os.Build
import android.view.View
import android.widget.ListView
import android.widget.RemoteViews
import androidx.activity.ComponentActivity
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.kgs.calendar.R
import com.kgs.calendar.data.settings.AppColorMode
import com.kgs.calendar.data.settings.AppThemeMode
import com.kgs.calendar.time.ZoneId
import com.kgs.calendar.widget.model.PreparedDayWidgetRender
import com.kgs.calendar.widget.model.WidgetDayGridRow
import com.kgs.calendar.widget.model.WidgetDayTimeline
import com.kgs.calendar.widget.model.WidgetRenderSettings
import com.kgs.calendar.widget.model.WidgetSize
import com.kgs.calendar.widget.render.DayWidgetRenderer
import com.kgs.calendar.widget.theme.WidgetPalette
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** The launcher's own list keeps its place while the widget is redrawn. Robolectric has no such list. */
class DayWidgetScrollInstrumentedTest {
    @Test
    fun theHoursKeepTheirPlaceUntilTheWidgetGoesBackToToday() {
        assumeTrue("Earlier versions show a picture", Build.VERSION.SDK_INT >= 32)
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            lateinit var root: View
            lateinit var hours: ListView
            scenario.onActivity { activity ->
                val host = AppWidgetHostView(activity)
                root = render(startsAtTop = true).apply(activity, host)
                host.addView(root)
                activity.setContentView(host, android.view.ViewGroup.LayoutParams(activity.dpToPx(330), activity.dpToPx(400)))
                hours = root.findViewById(R.id.widget_list)
            }
            waitFor("the hours") { hours.childCount > 0 }

            scenario.onActivity { hours.setSelection(4) }
            waitFor("scrolled down") { hours.firstVisiblePosition == 4 }
            scenario.onActivity { render(startsAtTop = false).reapply(it, root) }
            Thread.sleep(1_000)
            scenario.onActivity { assertEquals("a refresh must not scroll", 4, hours.firstVisiblePosition) }

            scenario.onActivity { render(startsAtTop = true).reapply(it, root) }
            waitFor("back at the top") { hours.firstVisiblePosition == 0 && hours.getChildAt(0).top == hours.listPaddingTop }
        }
    }

    private fun render(startsAtTop: Boolean): RemoteViews {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val day = LocalDate(2027, 1, 1)
        return DayWidgetRenderer(context, ZoneId.of("Europe/Berlin")).renderDayWidget(
            PreparedDayWidgetRender(
                appWidgetId = 42, settings = WidgetRenderSettings(),
                palette = WidgetPalette.from(context, AppThemeMode.KgsBlue, AppColorMode.Dark),
                today = day, day = day, size = WidgetSize(330, 400), timeline = WidgetDayTimeline(day, emptyList(), emptyList()),
                gridRows = (0..23).map { WidgetDayGridRow(day, hour = it) },
                allDayExpanded = false, startsAtTop = startsAtTop,
            ),
        )
    }

    private fun waitFor(what: String, condition: () -> Boolean) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        var met = false
        val end = System.currentTimeMillis() + 10_000
        while (!met && System.currentTimeMillis() < end) {
            instrumentation.runOnMainSync { met = condition() }
            if (!met) Thread.sleep(50)
        }
        assertTrue(what, met)
    }
}
