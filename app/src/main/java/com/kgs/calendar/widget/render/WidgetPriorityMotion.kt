package com.kgs.calendar.widget.render

import android.content.Context
import android.os.Build
import android.util.TypedValue
import com.kgs.calendar.R
import kotlin.math.ceil
import kotlin.math.floor

// Keep these in sync with both cadences of widget_p*_glow. The centered LinearLayout
// weightSum in each layout reserves the X scale against the actual launcher width.
// Y needs separate handling for wrap-content collections and fixed time slots.
internal enum class WidgetPriorityMotion(val scaleY: Float, val liftDp: Float) {
    Highest(1.26f, 1.9f),
    High(1.19f, 1.45f),
    Normal(1.10f, 0.8f);

    fun listGutters(context: Context, sidebar: Boolean): Pair<Int, Int> {
        val metrics = context.resources.displayMetrics
        fun sp(value: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, metrics)
        // Two title lines plus an optional time, with line spacing and the label padding.
        // Leave room for reflow on rotation without measuring each task in the provider.
        val height = if (sidebar) {
            2 * sp(16f) + sp(14f) + 15f * metrics.density
        } else {
            maxOf(38f * metrics.density, (2 * sp(12f) + sp(10f)) * 1.3f + 10f * metrics.density)
        }
        val (above, below) = gutters(height, metrics.density)
        if (sidebar) return maxOf(above, ceil(11 * metrics.density).toInt()) to
            maxOf(below, ceil(7 * metrics.density).toInt())
        return maxOf(above, context.resources.getDimensionPixelSize(R.dimen.widget_row_above)) to
            maxOf(below, context.resources.getDimensionPixelSize(R.dimen.widget_row_below))
    }

    // Fit the peak inside the original hit area. Keep the time grid and adjacent lanes fixed.
    fun dayGutters(heightPx: Int, density: Float): Pair<Int, Int> {
        var body = floor(heightPx / scaleY).toInt()
        while (body > 0) {
            val (above, below) = gutters(body.toFloat(), density)
            if (body + above + below <= heightPx) return above to (heightPx - body - above)
            body--
        }
        return 0 to 0
    }

    private fun gutters(height: Float, density: Float): Pair<Int, Int> {
        val spread = height * (scaleY - 1f) / 2f
        // Android 12 and earlier ignore dimension-valued translate deltas. Allow either
        // behaviour on 13. When applied, the scale also multiplies the upward translation.
        val lift = liftDp * density
        val above = spread + if (Build.VERSION.SDK_INT >= 33) lift * scaleY else 0f
        val below = spread - if (Build.VERSION.SDK_INT >= 34) lift else 0f
        // At rest every glow is already 1.04x tall, with no translation.
        return ceil(above).toInt() to ceil(maxOf(height * 0.02f, below)).toInt()
    }

    companion object {
        fun forLayout(layout: Int): WidgetPriorityMotion? = when (layout) {
            R.layout.widget_native_p1, R.layout.widget_native_p1_alt -> Highest
            R.layout.widget_native_p2, R.layout.widget_native_p2_alt -> High
            R.layout.widget_native_p3, R.layout.widget_native_p3_alt -> Normal
            else -> null
        }
    }
}
