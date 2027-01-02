package com.kgs.calendar.widget

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.text.Spanned
import android.text.style.StrikethroughSpan
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.kgs.calendar.R
import com.kgs.calendar.data.settings.AppColorMode
import com.kgs.calendar.data.settings.AppThemeMode
import com.kgs.calendar.widget.model.WidgetDayGridRow
import com.kgs.calendar.widget.model.WidgetDayItem
import com.kgs.calendar.widget.model.WidgetDayTimedItem
import com.kgs.calendar.widget.model.WidgetListRow
import com.kgs.calendar.widget.model.layoutWidgetDayTimedItems
import com.kgs.calendar.widget.render.toRemoteViews
import com.kgs.calendar.widget.theme.WIDGET_CANCELLED_IMAGE_ALPHA
import com.kgs.calendar.widget.theme.WidgetEventLook
import com.kgs.calendar.widget.theme.WidgetPalette
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Widgets show an event's STATUS like the app: tentative dashed and see-through, cancelled struck through. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "xhdpi")
class WidgetEventStatusStyleTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val day = LocalDate(2026, 12, 14)
    private val color = 0xFF236452.toInt()

    private fun event(status: String?) = WidgetListRow.item(
        title = "Planning", meta = "09:00 - 10:00", color = color, sortMillis = 0L, date = day,
        completed = false, allDaySort = 1, launchKind = KgsWidgetKind.Agenda, stableKey = "event:/e",
        eventResourceHref = "/e", eventStatus = status,
    )

    private fun View.background(): ImageView = findViewById(R.id.widget_native_bg)
    private fun View.title(id: Int = R.id.widget_native_title): TextView = findViewById(id)
    private fun TextView.struck(): Boolean =
        (text as? Spanned)?.getSpans(0, text.length, StrikethroughSpan::class.java)?.isNotEmpty() == true
    private fun ImageView.fillAlpha(): Int = ((drawable as GradientDrawable).color!!.defaultColor ushr 24)

    @Test
    fun statusIsParsedLikeTheApp() {
        assertEquals(WidgetEventLook.Tentative, WidgetEventLook.of("tentative"))
        assertEquals(WidgetEventLook.Cancelled, WidgetEventLook.of("CANCELLED"))
        assertEquals(WidgetEventLook.Normal, WidgetEventLook.of("CONFIRMED"))
        assertEquals(WidgetEventLook.Normal, WidgetEventLook.of(null))
    }

    @Test
    @Config(sdk = [26, 30, 34], qualifiers = "xhdpi")
    fun listRowsShowTentativeAndCancelledEventsAndResetWhenRecycled() {
        val palette = WidgetPalette.from(context, AppThemeMode.KgsBlue, AppColorMode.Light)
        for (kind in listOf(KgsWidgetKind.Agenda, KgsWidgetKind.Multi)) {
            fun views(status: String?) = event(status).toRemoteViews(context, context.packageName, palette, kind, 42)
            val root = views(null).apply(context, FrameLayout(context))
            assertEquals(255, root.background().fillAlpha())

            views("TENTATIVE").reapply(context, root)
            assertEquals("$kind: tentative cards have no fill", 0, root.background().fillAlpha())
            assertEquals(255, root.background().imageAlpha)
            assertEquals(palette.text, root.title().currentTextColor)
            assertFalse(root.title().struck())

            views("CANCELLED").reapply(context, root)
            assertEquals(WIDGET_CANCELLED_IMAGE_ALPHA, root.background().imageAlpha)
            assertTrue("$kind: cancelled title is struck through", root.title().struck())
            assertEquals(138, root.title().currentTextColor ushr 24)

            views(null).reapply(context, root)
            assertEquals(255, root.background().imageAlpha)
            assertFalse(root.title().struck())
            assertEquals(255, root.background().fillAlpha())
        }
    }

    @Test
    fun cancelledTasksAreFadedAndStruckThroughWithoutPulse() {
        val palette = WidgetPalette.from(context, AppThemeMode.KgsBlue, AppColorMode.Light)
        val task = WidgetListRow.task(
            title = "Call Alex", meta = "14:30", color = color, sortMillis = 0L,
            date = day, completed = false, taskResourceHref = "/t", statusGlyph = "×",
            depth = 0, childCount = 0, continuationLevels = emptySet(), lastSibling = true,
            subtasksExpanded = false, priority = 1, priorityMotionEnabled = true,
        )
        val root = task.toRemoteViews(context, context.packageName, palette, KgsWidgetKind.Tasks, 42)
            .apply(context, FrameLayout(context))
        assertTrue(root.title().struck())
        assertEquals(View.GONE, root.findViewById<View?>(R.id.widget_native_glow)?.visibility ?: View.GONE)
    }

    @Test
    @Config(sdk = [31, 34], qualifiers = "xhdpi")
    fun dayCardsShowTentativeAndCancelledEvents() {
        val palette = WidgetPalette.from(context, AppThemeMode.KgsBlue, AppColorMode.Light)
        fun root(status: String): View {
            val item = WidgetDayItem("Planning", "", color, false, false, "event:$status", eventStatus = status)
            val items = listOf(WidgetDayTimedItem(item, 540, 600))
            return WidgetDayGridRow(day, 9, timedItems = layoutWidgetDayTimedItems(items, 46f, 540, 600, 1f))
                .toRemoteViews(context, context.packageName, palette, 320f)
                .apply(context, FrameLayout(context))
        }
        val tentative = root("TENTATIVE")
        assertEquals(0, tentative.background().fillAlpha())
        assertEquals(palette.text, tentative.title(R.id.widget_day_card_title).currentTextColor)
        assertTrue(tentative.findViewById<View>(R.id.widget_native_labels).contentDescription.contains(context.getString(R.string.tentative)))

        val cancelled = root("CANCELLED")
        assertEquals(WIDGET_CANCELLED_IMAGE_ALPHA, cancelled.background().imageAlpha)
        assertTrue(cancelled.title(R.id.widget_day_card_title).struck())
    }
}
