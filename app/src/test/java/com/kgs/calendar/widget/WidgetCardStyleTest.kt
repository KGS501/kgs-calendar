package com.kgs.calendar.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.kgs.calendar.R
import com.kgs.calendar.data.settings.AppColorMode
import com.kgs.calendar.data.settings.AppThemeMode
import com.kgs.calendar.widget.model.WidgetDayGridRow
import com.kgs.calendar.widget.model.WidgetDayItem
import com.kgs.calendar.widget.model.WidgetDayTimedLayout
import com.kgs.calendar.widget.model.WidgetListRow
import com.kgs.calendar.widget.render.toRemoteViews
import com.kgs.calendar.widget.theme.WidgetPalette
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "xhdpi")
class WidgetCardStyleTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val day = LocalDate(2026, 12, 14)
    private val task = WidgetListRow.task(
        title = "Call Alex", meta = "14:30", color = 0xff236452.toInt(), sortMillis = 0L,
        date = day, completed = false, taskResourceHref = "/demo", statusGlyph = "○",
        depth = 0, childCount = 0, continuationLevels = emptySet(), lastSibling = true,
        subtasksExpanded = false, priority = null, priorityMotionEnabled = false,
    )

    @Test
    fun circleTracksFirstLineWithShortAndWrappedTitles() {
        val palette = WidgetPalette.from(context, AppThemeMode.KgsBlue, AppColorMode.Light)
        for (kind in listOf(KgsWidgetKind.Tasks, KgsWidgetKind.Agenda, KgsWidgetKind.Multi)) {
            for (width in listOf(220, 320, 360, 540)) {
                for (row in listOf(task, task.copy(meta = ""), task.copy(title = "Review the revised project schedule ".repeat(4)))) {
                    val view = row.toRemoteViews(context, context.packageName, palette, kind, 42, width)
                        .apply(context, FrameLayout(context)) as ViewGroup
                    view.measure(View.MeasureSpec.makeMeasureSpec(context.dpToPx(width), View.MeasureSpec.EXACTLY), 0)
                    view.layout(0, 0, view.measuredWidth, view.measuredHeight)
                    assertAligned(view, 12f, 10f)
                    val title = view.findViewById<TextView>(R.id.widget_native_title)
                    assertEquals(if (row.title == task.title) 1 else 2, title.lineCount)
                }
            }
        }
    }

    @Test
    @Config(sdk = [30, 34], qualifiers = "xhdpi")
    fun minimumWidgetWidthsStillLeaveRoomForTheTaskTitle() {
        val palette = WidgetPalette.from(context, AppThemeMode.KgsBlue, AppColorMode.Light)
        for ((kind, width) in listOf(KgsWidgetKind.Tasks to 96, KgsWidgetKind.Agenda to 96, KgsWidgetKind.Multi to 110)) {
            val view = task.toRemoteViews(context, context.packageName, palette, kind, 42, width)
                .apply(context, FrameLayout(context)) as ViewGroup
            view.measure(View.MeasureSpec.makeMeasureSpec(context.dpToPx(width), View.MeasureSpec.EXACTLY), 0)
            view.layout(0, 0, view.measuredWidth, view.measuredHeight)
            if (android.os.Build.VERSION.SDK_INT >= 31) assertAligned(view, 12f, 10f)
            val title = view.findViewById<TextView>(R.id.widget_native_title)
            assertTrue("$kind title width: ${title.width}", title.width >= context.dpToPx(26))
        }
    }

    @Test
    fun dayCardsKeepTheCircleOnTheTitleWithAndWithoutTime() {
        val palette = WidgetPalette.from(context, AppThemeMode.KgsBlue, AppColorMode.Dark)
        val item = WidgetDayItem(task.title, task.meta, task.color, false, true, "task", taskResourceHref = "/demo")
        for (width in listOf(96, 320, 540)) {
            for (duration in listOf(30, 60, 120)) {
                val row = WidgetDayGridRow(day, hour = 9, hourCount = 2,
                    timedItems = listOf(WidgetDayTimedLayout(item, 540, 540 + duration, 0, 1)))
                val view = row.toRemoteViews(context, context.packageName, palette, width.toFloat())
                    .apply(context, FrameLayout(context)) as ViewGroup
                view.measure(View.MeasureSpec.makeMeasureSpec(context.dpToPx(width), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(context.dpToPx(92), View.MeasureSpec.EXACTLY))
                view.layout(0, 0, view.measuredWidth, view.measuredHeight)
                assertAligned(view, 11f, 9.5f)
            }
        }
    }

    private fun assertAligned(root: ViewGroup, titleSp: Float, metaSp: Float) {
        val output = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(output))
        val status = root.findViewById<CheckBox>(R.id.widget_native_status)
        val title = root.findViewById<TextView>(R.id.widget_native_title)
        val meta = root.findViewById<TextView>(R.id.widget_native_meta)
        val density = context.resources.displayMetrics.density
        assertEquals(titleSp, title.textSize / density, 0.3f)
        assertEquals(metaSp, meta.textSize / density, 0.3f)
        val circle = Rect(requireNotNull((status.buttonDrawable as InsetDrawable).drawable).bounds)
        assertEquals(context.dpToPx(16), circle.width())
        assertTrue(status.width > circle.width())
        root.offsetDescendantRectToMyCoords(status, circle)
        val firstLine = Rect()
        title.getLineBounds(0, firstLine)
        root.offsetDescendantRectToMyCoords(title, firstLine)
        assertEquals(firstLine.exactCenterY(), circle.exactCenterY(), density * 2f)
        assertTrue(circle.right < firstLine.left)
        output.recycle()
    }

    @Test
    fun recycledHourSlotsOnlySuppressTheLabelUnderTheClock() {
        val palette = WidgetPalette.from(context, AppThemeMode.KgsBlue, AppColorMode.Light)
        fun views(minute: Int?) = WidgetDayGridRow(day, hour = 9, hourCount = 2, nowMinute = minute)
            .toRemoteViews(context, context.packageName, palette, 320f)
        val root = views(540).apply(context, FrameLayout(context))
        val slots = root.findViewById<ViewGroup>(R.id.widget_day_slots)
        fun labels() = List(2) { slots.getChildAt(it).findViewById<TextView>(R.id.widget_day_hour_label).text.toString() }
        assertEquals(listOf("", "10:00"), labels())
        views(599).reapply(context, root)
        assertEquals(listOf("09:00", ""), labels())
        views(570).reapply(context, root)
        assertEquals(listOf("09:00", "10:00"), labels())
        views(null).reapply(context, root)
        assertEquals(listOf("09:00", "10:00"), labels())
    }

    @Test
    fun currentTimePillFollowsHostAndExplicitColorOverrides() {
        for (mode in AppColorMode.entries) {
            val palette = WidgetPalette.from(context, AppThemeMode.KgsFresh, mode)
            val live = WidgetDayGridRow(day, hour = 9, nowMinute = 570)
                .toRemoteViews(context, context.packageName, palette, 320f)
            val label = WidgetListRow.now(day, "09:30", 0L)
                .toRemoteViews(context, context.packageName, palette, KgsWidgetKind.Day, 42)
            for (night in listOf(false, true)) {
                RuntimeEnvironment.setQualifiers(if (night) "+night" else "+notnight")
                val dark = mode == AppColorMode.Dark || (mode == AppColorMode.Auto && night)
                for ((views, clockId, lineId) in listOf(
                    Triple(live, R.id.widget_day_live_clock, R.id.widget_day_live_line),
                    Triple(label, R.id.widget_day_now_time, R.id.widget_day_now_line),
                )) {
                    val root = views.apply(context, FrameLayout(context))
                    val clock = root.findViewById<TextView>(clockId)
                    val pill = clock.background as GradientDrawable
                    assertEquals(GradientDrawable.RECTANGLE, pill.shape)
                    assertEquals(clock.layoutParams.height / 2f, pill.cornerRadius, 0.5f)
                    assertEquals(if (dark) 0xDBFFFFFF.toInt() else 0xB81D1511.toInt(), pill.color?.defaultColor)
                    assertEquals(if (dark) 0xFF151515.toInt() else 0xFFFFFFFF.toInt(), clock.currentTextColor)
                    val line = root.findViewById<View>(lineId)
                    assertEquals(if (dark) 0x9EFFFFFF.toInt() else 0x851D1511.toInt(), (line.background as ColorDrawable).color)
                }
            }
        }
    }
}
