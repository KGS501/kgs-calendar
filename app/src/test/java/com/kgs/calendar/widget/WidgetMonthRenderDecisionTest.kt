package com.kgs.calendar.widget

import com.kgs.calendar.widget.model.multiWidgetRenderSignature
import com.kgs.calendar.widget.model.shouldBuildWidgetRemoteViews
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetMonthRenderDecisionTest {
    @Test
    fun matchingCompleteSignatureSkipsRemoteViewsBuild() {
        assertFalse(
            shouldBuildWidgetRemoteViews("same") { candidate -> candidate == "same" },
        )
    }

    @Test
    fun changedCompleteSignatureBuildsRemoteViews() {
        assertTrue(
            shouldBuildWidgetRemoteViews("new") { candidate -> candidate == "old" },
        )
    }

    @Test
    fun skeletonWithoutSignatureAlwaysBuildsRemoteViews() {
        assertTrue(
            shouldBuildWidgetRemoteViews(null) { true },
        )
    }

    @Test
    fun multiSignatureCombinesMonthCollectionAndPanelGeometry() {
        val baseline = multiWidgetRenderSignature(
            collectionSignature = "agenda-a",
            monthSignature = "month-a",
            monthPanelHeightDp = 200,
            agendaPanelHeightDp = 300,
        )

        assertTrue(
            baseline == multiWidgetRenderSignature("agenda-a", "month-a", 200, 300),
        )
        assertFalse(
            baseline == multiWidgetRenderSignature("agenda-b", "month-a", 200, 300),
        )
        assertFalse(
            baseline == multiWidgetRenderSignature("agenda-a", "month-b", 200, 300),
        )
        assertFalse(
            baseline == multiWidgetRenderSignature("agenda-a", "month-a", 201, 299),
        )
    }
}
