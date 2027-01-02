package com.kgs.calendar.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.view.View
import android.view.ViewGroup
import android.view.animation.Transformation
import android.widget.BaseAdapter
import android.widget.ListView
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.ViewFlipper
import androidx.test.core.app.ApplicationProvider
import com.kgs.calendar.R
import com.kgs.calendar.data.settings.AppColorMode
import com.kgs.calendar.data.settings.AppThemeMode
import com.kgs.calendar.widget.bitmap.dayTimelineBitmap
import com.kgs.calendar.widget.model.WidgetDayGridRow
import com.kgs.calendar.widget.model.WidgetDayItem
import com.kgs.calendar.widget.model.WidgetDayTimeline
import com.kgs.calendar.widget.model.WidgetSize
import com.kgs.calendar.ui.layout.TimelineLane
import com.kgs.calendar.widget.model.WidgetDayTimedItem
import com.kgs.calendar.widget.model.layoutWidgetDayTimedItems
import com.kgs.calendar.widget.model.WidgetDayTimedLayout
import com.kgs.calendar.widget.model.WidgetListRow
import com.kgs.calendar.widget.render.bindAllDay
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
    fun allListWidgetsCenterTheSameCircleOnTheWholeTextBlock() {
        val palette = WidgetPalette.from(context, AppThemeMode.KgsBlue, AppColorMode.Light)
        for (kind in listOf(KgsWidgetKind.Tasks, KgsWidgetKind.Agenda, KgsWidgetKind.Multi)) {
            for (width in listOf(220, 320, 360, 540)) {
                for (row in listOf(task, task.copy(meta = ""), task.copy(title = "Review the revised project schedule ".repeat(4)))) {
                    val view = row.toRemoteViews(context, context.packageName, palette, kind, 42, width)
                        .apply(context, FrameLayout(context)) as ViewGroup
                    view.measure(View.MeasureSpec.makeMeasureSpec(context.dpToPx(width), View.MeasureSpec.EXACTLY), 0)
                    view.layout(0, 0, view.measuredWidth, view.measuredHeight)
                    assertAligned(view, sidebar = true)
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
            if (android.os.Build.VERSION.SDK_INT >= 31) assertAligned(view, sidebar = true)
            val title = view.findViewById<TextView>(R.id.widget_native_title)
            assertTrue("$kind title width: ${title.width}", title.width >= context.dpToPx(26))
        }
    }

    @Test
    @Config(sdk = [26, 30, 31, 34], qualifiers = "xhdpi")
    fun taskControlKeepsItsSizeAndStateWhenTheLauncherReusesARow() {
        val palette = WidgetPalette.from(context, AppThemeMode.KgsBlue, AppColorMode.Light)
        val parent = FrameLayout(context)
        for (kind in listOf(KgsWidgetKind.Tasks, KgsWidgetKind.Agenda, KgsWidgetKind.Multi)) {
            fun views(glyph: String) = task.copy(statusGlyph = glyph, completed = glyph == "✓")
                .toRemoteViews(context, context.packageName, palette, kind, 42, 320)
            val root = views("○").apply(context, parent)
            for (glyph in listOf("◐", "×", "✓", "○")) {
                views(glyph).reapply(context, root)
                val button = root.findViewById<View>(R.id.widget_task_status)
                assertEquals(View.GONE, root.findViewById<View>(R.id.widget_native_status).visibility)
                assertEquals(View.VISIBLE, button.visibility)
                val icon = if (android.os.Build.VERSION.SDK_INT >= 31) {
                    assertEquals(glyph == "✓", (button as CheckBox).isChecked)
                    (button.buttonDrawable as InsetDrawable).drawable!!
                } else {
                    (button as android.widget.ImageView).drawable
                }
                assertEquals(context.dpToPx(20), icon.intrinsicHeight)
                assertEquals(context.dpToPx(20), icon.intrinsicWidth)
            }
            task.copy(taskResourceHref = null, eventResourceHref = "/event")
                .toRemoteViews(context, context.packageName, palette, kind, 42, 320).reapply(context, root)
            assertEquals(View.GONE, root.findViewById<View>(R.id.widget_task_status).visibility)
            views("○").reapply(context, root)
            assertEquals(View.VISIBLE, root.findViewById<View>(R.id.widget_task_status).visibility)
        }
    }

    @Test
    @Config(sdk = [31, 34], qualifiers = "xhdpi")
    fun dayCheckboxUsesTheStatusOfTheNewOccurrenceOnRebind() {
        val palette = WidgetPalette.from(context, AppThemeMode.KgsBlue, AppColorMode.Light)
        fun view(glyph: String): android.widget.RemoteViews {
            val item = WidgetDayItem(task.title, "", task.color, glyph == "✓", true, "task",
                taskResourceHref = "/demo", statusGlyph = glyph)
            val items = listOf(WidgetDayTimedItem(item, 540, 600))
            return WidgetDayGridRow(day, 9, timedItems = layoutWidgetDayTimedItems(items, 46f, 540, 600, 1f))
                .toRemoteViews(context, context.packageName, palette, 320f)
        }
        val root = view("○").apply(context, FrameLayout(context))
        for (glyph in listOf("◐", "✓", "○")) {
            view(glyph).reapply(context, root)
            val box = root.findViewById<CheckBox>(R.id.widget_native_status)
            assertEquals(glyph == "✓", box.isChecked)
            assertEquals(context.dpToPx(15), requireNotNull(box.buttonDrawable).intrinsicHeight)
            assertEquals(View.GONE, root.findViewById<View>(R.id.widget_task_status).visibility)
        }
    }

    @Test
    fun widgetNestsOnlyBelowVisibleContentAndPreservesTapOrder() {
        val parent = WidgetDayItem("Meeting", "", task.color, false, false, "e")
        val child = WidgetDayItem("Call", "", task.color, false, true, "t", taskResourceHref = "/t")
        val items = listOf(WidgetDayTimedItem(child, 600, 630), WidgetDayTimedItem(parent, 540, 660))
        fun layout(first: Int, scale: Float = 46f) = layoutWidgetDayTimedItems(items, scale, first, 660, 1f)
        val rows = layout(540)
        val targets = WidgetDayGridRow(day, 9, 2, timedItems = rows).timedTouchTargets(320f)
        assertEquals(listOf(parent, child), targets.map { it.item })
        // The meeting continues below the call: the call keeps the left edge and leaves the
        // meeting's right edge in view, as in the app.
        assertEquals(targets[0].leftDp, targets[1].leftDp, 0.001f)
        assertTrue(targets[1].leftDp + targets[1].widthDp < targets[0].leftDp + targets[0].widthDp)
        // The clipped meeting title starts again at 10:00. Both titles now need columns.
        assertEquals(listOf(2, 2), layout(600).map { it.column.count })
        val close = items.map { if (it.item.isTask) it.copy(startMinute = 570) else it }
        assertEquals(listOf(2, 2), layoutWidgetDayTimedItems(close, 23f, 540, 660, 1f).map { it.column.count })
        assertEquals(listOf(0, 1), layoutWidgetDayTimedItems(close, 92f, 540, 660, 1f).map { it.column.depth })
    }

    @Test
    fun simultaneousEventsFillTheirLanesAndFadeLongTextAtTheTop() {
        val palette = WidgetPalette.from(context, AppThemeMode.KgsBlue, AppColorMode.Light)
        val items = (0..1).map { lane ->
            val event = WidgetDayItem("Long event name ".repeat(8), "9:00", task.color, false, false, "e$lane")
            WidgetDayTimedLayout(event, 1f, 90f, TimelineLane(lane, 2))
        }
        val row = WidgetDayGridRow(day, hour = 9, hourCount = 2, timedItems = items)
        val root = row.toRemoteViews(context, context.packageName, palette, 360f)
            .apply(context, FrameLayout(context)) as ViewGroup
        root.measure(View.MeasureSpec.makeMeasureSpec(context.dpToPx(360), View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(context.dpToPx(92), View.MeasureSpec.EXACTLY))
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
        val overlay = root.findViewById<ViewGroup>(R.id.widget_day_hour_overlay)
        val cards = (0..1).map { index ->
            val card = overlay.getChildAt(index).findViewById<ViewGroup>(R.id.widget_native_card)
            val title = card.findViewById<TextView>(R.id.widget_day_card_title)
            val titleBounds = Rect(0, 0, title.width, title.height)
            card.offsetDescendantRectToMyCoords(title, titleBounds)
            assertTrue("Title at $titleBounds", titleBounds.top in 0..context.dpToPx(5))
            assertTrue(title.isHorizontalFadingEdgeEnabled)
            assertEquals(1, title.lineCount)
            assertEquals(0, title.layout.getEllipsisCount(0))
            assertTrue(title.layout.getLineWidth(0) > title.width)
            Rect(0, 0, card.width, card.height).also { overlay.offsetDescendantRectToMyCoords(card, it) }
        }
        assertEquals(context.dpToPx(1), cards.last().left - cards.first().right)
    }

    @Test
    fun dayCardsKeepTheCircleOnTheTitleWithAndWithoutLocation() {
        val palette = WidgetPalette.from(context, AppThemeMode.KgsBlue, AppColorMode.Dark)
        val item = WidgetDayItem(task.title, task.meta, task.color, false, true, "task", location = "Studio", taskResourceHref = "/demo")
        for (width in listOf(96, 320, 540)) {
            for (duration in listOf(30, 60, 120)) {
                val items = listOf(WidgetDayTimedItem(item, 540, 540 + duration))
                val row = WidgetDayGridRow(day, hour = 9, hourCount = 2,
                    timedItems = layoutWidgetDayTimedItems(items, 46f, 540, 660, 1f))
                val view = row.toRemoteViews(context, context.packageName, palette, width.toFloat())
                    .apply(context, FrameLayout(context)) as ViewGroup
                view.measure(View.MeasureSpec.makeMeasureSpec(context.dpToPx(width), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(context.dpToPx(92), View.MeasureSpec.EXACTLY))
                view.layout(0, 0, view.measuredWidth, view.measuredHeight)
                assertAligned(view)
                val meta = view.findViewById<TextView>(R.id.widget_native_meta)
                assertEquals(if (duration == 30) View.GONE else View.VISIBLE, meta.visibility)
                if (duration > 30) assertEquals("Studio", meta.text.toString())
            }
        }
    }

    @Test
    @Config(sdk = [30, 34], qualifiers = "xhdpi")
    fun listPlacesMixedCardsCloseTogetherWhileLeavingRoomForMotion() {
        val palette = WidgetPalette.from(context, AppThemeMode.KgsBlue, AppColorMode.Light)
        for ((kind, layout) in listOf(
            KgsWidgetKind.Tasks to R.layout.widget_calendar_tasks,
            KgsWidgetKind.Agenda to R.layout.widget_calendar,
            KgsWidgetKind.Multi to R.layout.widget_calendar_multi,
        )) {
            val list = View.inflate(context, layout, null).findViewById<ListView>(R.id.widget_list)
            val rows = listOf(1, 2, null, null, 3, 1).map { task.copy(priority = it, priorityMotionEnabled = true) }
            list.adapter = object : BaseAdapter() {
                override fun getCount() = rows.size
                override fun getItem(position: Int) = rows[position]
                override fun getItemId(position: Int) = position.toLong()
                override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
                    rows[position].toRemoteViews(context, context.packageName, palette, kind, 42, 360)
                        .apply(context, parent)
            }
            val spec = View.MeasureSpec.makeMeasureSpec(context.dpToPx(360), View.MeasureSpec.EXACTLY)
            list.measure(spec, spec)
            list.layout(0, 0, list.measuredWidth, list.measuredHeight)
            assertTrue("$kind children", list.childCount >= 4)
            val bounds = (0 until list.childCount).map {
                val body = list.getChildAt(it).findViewById<View>(R.id.widget_native_card)
                Rect(0, 0, body.width, body.height).also { rect -> list.offsetDescendantRectToMyCoords(body, rect) }
            }
            for ((before, after) in bounds.zipWithNext()) {
                val gap = after.top - before.bottom
                assertTrue("$kind gap $gap: $bounds", gap in context.dpToPx(5)..context.dpToPx(8))
            }
        }
    }

    @Test
    fun mixedPrioritiesShareOneGapAndAlignedEdges() {
        val palette = WidgetPalette.from(context, AppThemeMode.KgsBlue, AppColorMode.Light)
        val rows = (1..9).map { task.copy(priority = it, priorityMotionEnabled = true) } +
            listOf(task.copy(priority = null, meta = ""), task.copy(priority = 1, completed = true))
        for (kind in listOf(KgsWidgetKind.Tasks, KgsWidgetKind.Agenda, KgsWidgetKind.Multi)) {
            for (width in listOf(160, 360, 540)) {
                val edges = rows.map { row ->
                    val views = row.toRemoteViews(context, context.packageName, palette, kind, 42, width)
                    val root = views.apply(context, FrameLayout(context)) as ViewGroup
                    root.measure(View.MeasureSpec.makeMeasureSpec(context.dpToPx(width), View.MeasureSpec.EXACTLY), 0)
                    root.layout(0, 0, root.measuredWidth, root.measuredHeight)
                    val body = root.findViewById<View>(R.id.widget_native_card)
                    val bounds = Rect(0, 0, body.width, body.height)
                    root.offsetDescendantRectToMyCoords(body, bounds)
                    listOf(bounds.left, bounds.top, root.width - bounds.right, root.height - bounds.bottom)
                }
                assertEquals("$kind, ${width}dp: $edges", 1, edges.distinct().size)
            }
        }
    }

    @Test
    fun priorityPeaksFitTheRowAtEveryWidthAndCadence() {
        val palette = WidgetPalette.from(context, AppThemeMode.KgsBlue, AppColorMode.Light)
        for (kind in listOf(KgsWidgetKind.Tasks, KgsWidgetKind.Agenda, KgsWidgetKind.Multi)) {
            for (priority in 1..8) for (identity in 0L..1L) {
                val row = task.copy(
                    stableId = identity, priority = priority, priorityMotionEnabled = true,
                    title = if (identity == 0L) task.title else "A long task title that wraps ".repeat(3),
                )
                // The same adapter may be measured in both orientations without a provider update.
                val views = row.toRemoteViews(context, context.packageName, palette, kind, 42)
                val root = views.apply(context, FrameLayout(context)) as ViewGroup
                for (width in listOf(160, 360, 540, 920)) {
                    root.measure(View.MeasureSpec.makeMeasureSpec(context.dpToPx(width), View.MeasureSpec.EXACTLY), 0)
                    root.layout(0, 0, root.measuredWidth, root.measuredHeight)
                    assertPeakFits(root, "$kind, P$priority, $identity, ${width}dp")
                }
            }
        }
    }

    @Test
    @Config(sdk = [31, 34], qualifiers = "xhdpi")
    fun dayPriorityPeaksFitShortTallAndAllDayLanes() {
        val palette = WidgetPalette.from(context, AppThemeMode.KgsBlue, AppColorMode.Dark)
        for (priority in listOf(1, 2, 5)) for (width in listOf(96, 360, 540)) {
            val item = WidgetDayItem(task.title, task.meta, task.color, false, true, "task", priority = priority)
            for (duration in listOf(0, 30, 60, 180)) {
                val views = if (duration == 0) {
                    android.widget.RemoteViews(context.packageName, R.layout.widget_day_calendar).also {
                        it.setViewVisibility(R.id.widget_day_all_day_section, View.VISIBLE)
                        WidgetDayGridRow(day, null, allDayItems = listOf(item))
                            .bindAllDay(it, context, context.packageName, palette, width.toFloat(), 42)
                    }
                } else {
                    val items = listOf(WidgetDayTimedItem(item, 540, 540 + duration))
                    WidgetDayGridRow(day, 9, hourCount = 3,
                        timedItems = layoutWidgetDayTimedItems(items, 46f, 540, 720, 1f))
                        .toRemoteViews(context, context.packageName, palette, width.toFloat())
                }
                val root = views.apply(context, FrameLayout(context)) as ViewGroup
                root.measure(View.MeasureSpec.makeMeasureSpec(context.dpToPx(width), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(context.dpToPx(240), View.MeasureSpec.EXACTLY))
                root.layout(0, 0, root.measuredWidth, root.measuredHeight)
                val row = root.findViewById<ViewGroup>(R.id.widget_native_row)
                assertPeakFits(row, "Day, P$priority, ${duration}min, ${width}dp")
                assertAligned(row)
            }
        }
    }

    private fun assertPeakFits(row: ViewGroup, label: String) {
        for (id in listOf(R.id.widget_native_glow, R.id.widget_native_card)) {
            val child = requireNotNull(row.findViewById<View>(id)) { label }
            val flipper = child.parent as ViewFlipper
            val animation = flipper.inAnimation
            val origin = Rect(0, 0, child.width, child.height)
            row.offsetDescendantRectToMyCoords(child, origin)
            assertTrue(label, child.width > 0 && child.height > 0)
            for (step in 0..4) {
                val time = flipper.flipInterval * step / 8L
                animation.reset()
                animation.initialize(child.width, child.height, flipper.width, flipper.height)
                animation.startTime = 0L
                val frame = Transformation()
                animation.getTransformation(time, frame)
                val bounds = RectF(0f, 0f, child.width.toFloat(), child.height.toFloat())
                frame.matrix.mapRect(bounds)
                bounds.offset(origin.left.toFloat(), origin.top.toFloat())
                if (step == 4) assertTrue("$label did not pulse",
                    bounds.width() > child.width && bounds.height() > child.height)
                assertTrue("$label ${context.resources.getResourceEntryName(id)} at $time ms: $bounds in ${row.width}x${row.height}",
                    bounds.left >= -0.5f && bounds.right <= row.width + 0.5f &&
                        bounds.top >= -0.5f && bounds.bottom <= row.height + 0.5f)
            }
        }
    }

    private fun assertAligned(root: ViewGroup, sidebar: Boolean = false) {
        val output = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(output))
        val status = root.findViewById<CheckBox>(if (sidebar) R.id.widget_task_status else R.id.widget_native_status)
        assertEquals(View.VISIBLE, status.visibility)
        val title = listOf(R.id.widget_native_title, R.id.widget_day_card_title)
            .map { root.findViewById<TextView>(it) }.single { it.visibility == View.VISIBLE }
        val meta = root.findViewById<TextView>(R.id.widget_native_meta)
        val density = context.resources.displayMetrics.density
        if (sidebar) assertEquals(13f, title.textSize / density, 0.3f)
        else {
            val body = root.findViewById<View>(R.id.widget_native_content).height / density
            val expected = if (body >= 36f) 12f else 10.8f + 1.2f * ((body - 18f) / 18f).coerceIn(0f, 1f)
            assertEquals(expected, title.textSize / density, 0.3f)
        }
        assertEquals(11f, meta.textSize / density, 0.3f)
        val circle = Rect(requireNotNull((status.buttonDrawable as InsetDrawable).drawable).bounds)
        assertEquals(context.dpToPx(if (sidebar) 20 else 15), circle.width())
        assertTrue(status.width > circle.width())
        root.offsetDescendantRectToMyCoords(status, circle)
        val firstLine = Rect()
        title.getLineBounds(0, firstLine)
        root.offsetDescendantRectToMyCoords(title, firstLine)
        if (sidebar) {
            val labels = root.findViewById<View>(R.id.widget_native_labels)
            val block = Rect(0, labels.paddingTop, labels.width, labels.height - labels.paddingBottom)
            root.offsetDescendantRectToMyCoords(labels, block)
            assertEquals(block.exactCenterY(), circle.exactCenterY(), 1f)
            assertEquals(context.dpToPx(30), status.width)
            assertEquals(context.dpToPx(11), block.left - circle.right)
            assertEquals(context.dpToPx(7), labels.paddingTop)
            assertEquals(context.dpToPx(7), labels.paddingBottom)
        } else {
            assertEquals(firstLine.exactCenterY(), circle.exactCenterY(), density * 2f)
        }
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

    /** The hours show in a gap around a card in front, and a card keeps its own shape without one. */
    @Test
    @Config(sdk = [31, 34], qualifiers = "xhdpi")
    fun aCoveredDayCardIsCutAwayAlongTheCardInFront() {
        val palette = WidgetPalette.from(context, AppThemeMode.KgsBlue, AppColorMode.Light)
        val pink = 0xffd81b60.toInt()
        val teal = 0xff00897b.toInt()
        fun timed(title: String, color: Int, start: Int, end: Int) =
            WidgetDayTimedItem(WidgetDayItem(title, "", color, false, false, title), start, end)
        val back = timed("", pink, 0, 1440)
        fun views(vararg items: WidgetDayTimedItem) =
            WidgetDayGridRow(day, 0, hourCount = 24, timedItems = layoutWidgetDayTimedItems(items.toList(), 46f, 0, 1440, 1f))
                .toRemoteViews(context, context.packageName, palette, 320f)
        fun draw(root: View): Bitmap {
            repeat(2) {
                root.measure(View.MeasureSpec.makeMeasureSpec(context.dpToPx(320), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(context.dpToPx(24 * 46), View.MeasureSpec.EXACTLY))
                root.layout(0, 0, root.measuredWidth, root.measuredHeight)
            }
            return Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888).also { root.draw(Canvas(it)) }
        }
        val covered = views(back, timed(" ", teal, 600, 720))
        // Stored as bytes on Android 12: a bitmap of this size would be refused there.
        val parcel = android.os.Parcel.obtain()
        covered.writeToParcel(parcel, 0)
        assertTrue("Row size: ${parcel.dataSize()}", parcel.dataSize() < 40_000)
        parcel.recycle()

        val hours = draw(views().apply(context, FrameLayout(context)))
        val root = covered.apply(context, FrameLayout(context))
        val image = draw(root)
        val x = image.width / 2
        val y = (0 until image.height).first { image.getPixel(x, it) == teal }
        assertEquals(hours.getPixel(x, y - 2), image.getPixel(x, y - 2))
        assertEquals(pink, image.getPixel(x, y - 6))
        val right = (x until image.width).first { image.getPixel(it, y + 40) != teal }
        assertEquals(hours.getPixel(right + 1, y + 40), image.getPixel(right + 1, y + 40))
        assertEquals(pink, image.getPixel(right + 6, y + 40))
        // The gap follows the round corner.
        assertEquals(pink, image.getPixel(right - 1, y))

        views(back).reapply(context, root)
        val whole = draw(root)
        assertEquals(pink, whole.getPixel(x, y - 2))
        assertEquals(pink, whole.getPixel(x, y + 40))
    }

    @Test
    @Config(sdk = [30], qualifiers = "xhdpi")
    fun theDayPictureCutsACoveredCardAwayAsWell() {
        val palette = WidgetPalette.from(context, AppThemeMode.KgsBlue, AppColorMode.Light)
        val pink = 0xffd81b60.toInt()
        val teal = 0xff00897b.toInt()
        fun timed(title: String, color: Int, start: Int, end: Int) =
            WidgetDayTimedItem(WidgetDayItem(title, "", color, false, false, title), start, end)
        fun draw(vararg items: WidgetDayTimedItem) = dayTimelineBitmap(
            context, com.kgs.calendar.data.TEST_ZONE, WidgetSize(320, 700), palette,
            WidgetDayTimeline(day, emptyList(), items.toList()), 8,
        )
        val hours = draw()
        val image = draw(timed("", pink, 0, 1440), timed(" ", teal, 600, 720))
        val x = image.width / 2
        val y = (0 until image.height).first { image.getPixel(x, it) == teal }
        assertEquals(hours.getPixel(x, y - 2), image.getPixel(x, y - 2))
        assertEquals(pink, image.getPixel(x, y - 6))
    }
}
