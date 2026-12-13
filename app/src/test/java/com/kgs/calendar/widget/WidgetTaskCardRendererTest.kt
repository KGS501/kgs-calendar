package com.kgs.calendar.widget

import com.kgs.calendar.R
import com.kgs.calendar.widget.render.nativeCardLayout
import org.junit.Assert.assertEquals
import org.junit.Test

class WidgetTaskCardRendererTest {
    @Test
    fun priorityMotionIsOptionalAndNeverAnimatesNormalRows() {
        assertEquals(R.layout.widget_native_p1, nativeCardLayout(1, true))
        assertEquals(R.layout.widget_native_p2, nativeCardLayout(2, true))
        assertEquals(R.layout.widget_native_p1_alt, nativeCardLayout(1, true, 1))
        assertEquals(R.layout.widget_native_p2_alt, nativeCardLayout(4, true, 1))
        assertEquals(R.layout.widget_native_p3, nativeCardLayout(5, true, 2))
        assertEquals(R.layout.widget_native_p3_alt, nativeCardLayout(8, true, 1))
        assertEquals(R.layout.widget_native_static, nativeCardLayout(null, true))
        assertEquals(R.layout.widget_native_static, nativeCardLayout(9, true))
        assertEquals(R.layout.widget_native_static, nativeCardLayout(1, false))
    }
}
