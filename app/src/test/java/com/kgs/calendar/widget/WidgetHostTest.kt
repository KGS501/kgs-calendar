package com.kgs.calendar.widget

import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.ListView
import android.widget.RemoteViews
import android.widget.TextClock
import android.widget.TextView
import android.widget.ViewAnimator
import android.widget.ViewFlipper
import androidx.test.core.app.ApplicationProvider
import com.kgs.calendar.R
import com.kgs.calendar.data.settings.AppColorMode
import com.kgs.calendar.data.settings.AppThemeMode
import com.kgs.calendar.time.ZoneId
import com.kgs.calendar.widget.model.BitmapDayHours
import com.kgs.calendar.widget.model.PreparedDayWidgetRender
import com.kgs.calendar.widget.model.WidgetDayTimeline
import com.kgs.calendar.widget.model.WidgetListRow
import com.kgs.calendar.widget.model.WidgetRenderSettings
import com.kgs.calendar.widget.model.bitmapDayHours
import com.kgs.calendar.widget.render.DayWidgetRenderer
import com.kgs.calendar.widget.model.WidgetDayGridRow
import com.kgs.calendar.widget.model.WidgetSize
import com.kgs.calendar.widget.render.bindDirectCollectionItems
import com.kgs.calendar.widget.render.toRemoteViews
import com.kgs.calendar.widget.render.widgetBackground
import com.kgs.calendar.widget.render.widgetTextColor
import com.kgs.calendar.widget.theme.WidgetPalette
import java.io.File
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadow.api.Shadow
import org.robolectric.util.ReflectionHelpers.ClassParameter

@RunWith(RobolectricTestRunner::class)
class WidgetHostTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val row = WidgetListRow.task(
        title = "Review report", meta = "Today · 14:30", color = 0xff2563a8.toInt(),
        sortMillis = 0L, date = LocalDate(2026, 12, 12), completed = false,
        taskResourceHref = "/demo", statusGlyph = "○", depth = 0, childCount = 0,
        continuationLevels = emptySet(), lastSibling = true, subtasksExpanded = false,
        priority = 1, priorityMotionEnabled = true, launchKind = KgsWidgetKind.Agenda,
    )

    @Config(sdk = [26, 30, 31, 34])
    @Test
    fun scrollingListAndStatusControlUseCompatibleLayouts() {
        val palette = WidgetPalette.from(context, AppThemeMode.KgsBlue, AppColorMode.Auto)
        val shell = RemoteViews(context.packageName, R.layout.widget_calendar)
        shell.bindDirectCollectionItems(context, context.packageName, palette, listOf(row), KgsWidgetKind.Agenda, 42)
        val host = FrameLayout(context)
        val card = row.toRemoteViews(context, context.packageName, palette, KgsWidgetKind.Agenda, 42).apply(context, host)
        val status = card.findViewById<View>(R.id.widget_task_status)
        assertEquals(Build.VERSION.SDK_INT >= 31, status is CheckBox)
        assertEquals("Review report", card.findViewById<TextView>(R.id.widget_native_title).text.toString())
        val parent = if (Build.VERSION.SDK_INT >= 32) AppWidgetHostView(context) else host
        val root = shell.apply(context, parent)
        assertTrue(root.findViewById<View>(R.id.widget_subtitle) is TextClock)
        assertEquals(context.resources.getDimensionPixelSize(R.dimen.widget_row_overlap),
            root.findViewById<ListView>(R.id.widget_list).dividerHeight)
        if (Build.VERSION.SDK_INT >= 32) {
            val adapter = root.findViewById<ListView>(R.id.widget_list).adapter
            assertEquals(1, adapter.count)
            assertEquals(row.stableId, adapter.getItemId(0))
        }
    }

    @Test
    @Config(sdk = [26, 30, 31, 34])
    fun flipperReplaysMotionOnTheSameCardAndCheckbox() {
        val layouts = listOf(
            R.layout.widget_native_p1, R.layout.widget_native_p1_alt,
            R.layout.widget_native_p2, R.layout.widget_native_p2_alt,
            R.layout.widget_native_p3, R.layout.widget_native_p3_alt,
        )
        for (layout in layouts) {
            val rowView = RemoteViews(context.packageName, layout).apply(context, FrameLayout(context))
            val card = rowView.findViewById<View>(R.id.widget_native_card)
            val status = card.findViewById<View>(R.id.widget_task_status)
            val flipper = card.parent as ViewFlipper
            assertEquals(1, flipper.childCount)
            assertNotNull(flipper.inAnimation)
            val animations = (flipper.inAnimation as android.view.animation.AnimationSet).animations
            val shake = animations.filterIsInstance<android.view.animation.TranslateAnimation>()
                .singleOrNull { it.repeatCount > 1 }
            val highest = layout == R.layout.widget_native_p1 || layout == R.layout.widget_native_p1_alt
            assertEquals(highest, shake != null)
            if (shake != null) {
                val transform = android.view.animation.Transformation()
                val values = FloatArray(9)
                shake.initialize(300, 38, 300, 38)
                shake.startTime = 0L
                shake.getTransformation(0, transform)
                transform.matrix.getValues(values)
                assertEquals(-1.6f, values[android.graphics.Matrix.MTRANS_X], 0.01f)
                shake.getTransformation(shake.duration, transform)
                transform.matrix.getValues(values)
                assertEquals(1.6f, values[android.graphics.Matrix.MTRANS_X], 0.01f)
                shake.reset()
            }
            val glow = rowView.findViewById<View>(R.id.widget_native_glow).parent as ViewFlipper
            assertNotNull(glow.inAnimation)
            if (Build.VERSION.SDK_INT >= 30) assertEquals(flipper.flipInterval, glow.flipInterval)
            repeat(2) {
                card.clearAnimation()
                // The default Robolectric shadow only changes visibility. Dispatch the
                // same index as showNext() directly to Android's wrapping and animation code.
                Shadow.directlyOn<Void, ViewAnimator>(
                    flipper, ViewAnimator::class.java, "setDisplayedChild",
                    ClassParameter.from(Int::class.javaPrimitiveType!!, flipper.displayedChild + 1),
                )
                assertSame(card, flipper.currentView)
                assertSame(status, flipper.currentView.findViewById<View>(R.id.widget_task_status))
                assertSame(flipper.inAnimation, card.animation)
            }
        }
    }

    @Test
    @Config(sdk = [26, 30], qualifiers = "xhdpi")
    fun dayBitmapKeepsItsProportionsWhenTheLauncherReportsTheWrongSize() {
        for ((height, actualHeight) in listOf(112 to 130, 193 to 193, 193 to 230, 420 to 380)) {
            val size = WidgetSize(330, height)
            val day = row.date!!
            val views = DayWidgetRenderer(context, ZoneId.of("Europe/Berlin")).renderDayWidget(
                PreparedDayWidgetRender(
                    appWidgetId = 42, settings = WidgetRenderSettings(),
                    palette = WidgetPalette.from(context, AppThemeMode.KgsBlue, AppColorMode.Dark),
                    today = day, day = day, size = size,
                    timeline = WidgetDayTimeline(day, emptyList(), emptyList()),
                    gridRows = emptyList(), allDayExpanded = false,
                ),
            )
            val root = views.apply(context, FrameLayout(context))
            val exact = View.MeasureSpec.EXACTLY
            root.measure(
                View.MeasureSpec.makeMeasureSpec(context.dpToPx(350), exact),
                View.MeasureSpec.makeMeasureSpec(context.dpToPx(actualHeight), exact),
            )
            root.layout(0, 0, root.measuredWidth, root.measuredHeight)
            val art = root.findViewById<android.widget.ImageView>(R.id.widget_day_timeline_art)
            val viewport = art.parent as View
            assertEquals(View.GONE, root.findViewById<View>(R.id.widget_day_list_viewport).visibility)
            // Header 38 + padding 12 + gap 6 above.
            assertEquals(context.dpToPx(actualHeight - 56), viewport.height)
            assertEquals(viewport.width, art.width)
            val drawable = art.drawable
            assertEquals(drawable.intrinsicHeight.toFloat() / drawable.intrinsicWidth, art.height.toFloat() / art.width, 0.01f)
        }
    }

    @Test
    fun multiWidgetSplitsItsHeightEquallyBeforeAndroid12() {
        val settings = WidgetRenderSettings(multiWidgetMonthPercent = 70)
        assertEquals(50, settings.multiMonthPercent(sdk = 30))
        assertEquals(70, settings.multiMonthPercent(sdk = 31))
    }

    @Test
    fun shortDayBitmapShowsLegibleHoursFromTheConfiguredStart() {
        assertEquals(BitmapDayHours(0, 24, 5f), bitmapDayHours(120f, firstVisibleHour = 8))
        assertEquals(BitmapDayHours(8, 10, 14f), bitmapDayHours(70f, firstVisibleHour = 8))
        assertEquals(BitmapDayHours(19, 5, 14f), bitmapDayHours(70f, firstVisibleHour = 23))
        assertEquals(8, bitmapDayHours(-10f, firstVisibleHour = 8).first)
    }

    @Test
    fun dayWidgetBeforeAndroid12GetsItsOwnLandscapeSize() {
        fun options(maxWidth: Int, minHeight: Int) = Bundle().apply {
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 300)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, maxWidth)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, minHeight)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 200)
        }
        assertEquals(WidgetSize(500, 120), WidgetSize.landscape(options(500, 120), KgsWidgetKind.Day))
        assertEquals(null, WidgetSize.landscape(options(300, 200), KgsWidgetKind.Day))
        assertEquals(null, WidgetSize.landscape(Bundle(), KgsWidgetKind.Day))
    }

    @Test
    @Config(sdk = [31, 34])
    fun recyclingDayRowsReplacesHourLabelsAndHidesThePreviousClock() {
        val palette = WidgetPalette.from(context, AppThemeMode.KgsBlue, AppColorMode.Auto)
        val current = WidgetDayGridRow(row.date, hour = 9, hourCount = 2, nowMinute = 9 * 60 + 15)
        fun views(value: WidgetDayGridRow) = value.toRemoteViews(context, context.packageName, palette, 320f)
        val host = FrameLayout(context)
        val view = views(current).apply(context, host)
        val slots = view.findViewById<android.widget.LinearLayout>(R.id.widget_day_slots)
        assertEquals(2, slots.childCount)
        val exact = View.MeasureSpec.EXACTLY
        view.measure(View.MeasureSpec.makeMeasureSpec(320, exact), View.MeasureSpec.makeMeasureSpec(100, exact))
        view.layout(0, 0, 320, 100)
        assertEquals(50, slots.getChildAt(0).height)
        assertEquals(50, slots.getChildAt(1).top)
        assertEquals("10:00", slots.getChildAt(1).findViewById<TextView>(R.id.widget_day_hour_label).text.toString())
        assertTrue(view.findViewById<View>(R.id.widget_day_live_clock) is TextClock)
        assertEquals(View.VISIBLE, view.findViewById<View>(R.id.widget_day_now_overlay).visibility)
        views(current.copy(hour = 11, hourCount = 1, nowMinute = null)).reapply(context, view)
        assertEquals(1, slots.childCount)
        assertEquals("11:00", slots.findViewById<TextView>(R.id.widget_day_hour_label).text.toString())
        assertEquals(View.GONE, view.findViewById<View>(R.id.widget_day_now_overlay).visibility)
    }

    @Test
    fun hostSizesWinOverForegroundOrientation() {
        val options = Bundle().apply {
            putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, arrayListOf(SizeF(520f, 200f), SizeF(230f, 460f)))
        }
        val expected = listOf(WidgetSize(230, 460), WidgetSize(520, 200))
        for (kind in listOf(KgsWidgetKind.Month, KgsWidgetKind.Multi, KgsWidgetKind.Day)) {
            assertEquals(expected, WidgetSize.variants(options, kind))
        }
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    fun samePayloadResolvesLightAndDarkAndKeepsRoundedCornersTransparent() {
        val palette = WidgetPalette.from(context, AppThemeMode.KgsBlue, AppColorMode.Auto)
        val views = row.copy(priority = null).toRemoteViews(context, context.packageName, palette, KgsWidgetKind.Agenda, 42)
        val shell = RemoteViews(context.packageName, R.layout.widget_calendar)
        shell.widgetBackground(R.id.widget_root, palette, palette.rootBackgroundRes)
        shell.widgetTextColor(R.id.widget_title, palette, palette.text)
        for (mode in listOf("notnight", "night")) {
            RuntimeEnvironment.setQualifiers("+$mode")
            val resolved = WidgetPalette.from(context, AppThemeMode.KgsBlue, AppColorMode.Auto)
            val root = shell.apply(context, FrameLayout(context))
            assertEquals(resolved.text, root.findViewById<TextView>(R.id.widget_title).currentTextColor)
            for (width in listOf(220, 360, 540)) {
                val card = views.apply(context, FrameLayout(context))
                assertEquals(resolved.text, card.findViewById<TextView>(R.id.widget_native_date).currentTextColor)
                card.measure(View.MeasureSpec.makeMeasureSpec(context.dpToPx(width), View.MeasureSpec.EXACTLY), 0)
                card.layout(0, 0, card.measuredWidth, card.measuredHeight)
                val image = Bitmap.createBitmap(card.width, card.height, Bitmap.Config.ARGB_8888)
                card.draw(Canvas(image))
                assertEquals(0, image.getPixel(0, 0))
                // The shared halo inset grows with the launcher width. Test the actual
                // rounded card corner and fill, independently of the surrounding gutter.
                val body = card.findViewById<View>(R.id.widget_native_card)
                val bounds = Rect(0, 0, body.width, body.height)
                (card as ViewGroup).offsetDescendantRectToMyCoords(body, bounds)
                assertEquals(0, image.getPixel(bounds.right - 1, bounds.top))
                assertEquals(row.color, image.getPixel(bounds.right - context.dpToPx(3), bounds.centerY()))
                val output = File("build/reports/widget-screenshots/$mode-$width.png")
                requireNotNull(output.parentFile).mkdirs()
                output.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
                image.recycle()
            }
        }
    }
}
