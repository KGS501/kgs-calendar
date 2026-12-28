package com.kgs.calendar.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.kgs.calendar.data.settings.AppThemeMode
import com.kgs.calendar.ui.theme.SharedCalendarTheme
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val ScreenDensity = 2f

class SegmentedControlLabelTest {
    private val selectors = listOf(
        listOf("Automatisch", "Hell", "Dunkel"),
        listOf("Montag", "Sonntag", "Samstag"),
        listOf("Monday", "Sunday", "Saturday"),
        listOf("Nie", "Datum", "Anzahl"),
    )

    /** What is seen of a label, the width its whole text has, and how much smaller it is drawn than it was laid out. */
    private class Label(val text: String, val seen: Rect, val width: Float, val scale: Float)

    private fun labels(options: List<String>, screen: Int, fontScale: Float, selected: String = options[0]): List<Label> {
        val scene = ImageComposeScene((screen * ScreenDensity).roundToInt(), 300, Density(ScreenDensity, fontScale)) {
            SharedCalendarTheme(AppThemeMode.KgsBlue, false) {
                // The margins of a settings page and of the row in it.
                Box(Modifier.padding(horizontal = 32.dp)) { DialogSegmentedControl(options, selected, { it }, {}) }
            }
        }
        fun all(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::all)
        return try {
            scene.render(0)
            scene.semanticsOwners.flatMap { all(it.unmergedRootSemanticsNode) }.mapNotNull { node ->
                val text = node.config.getOrElseNullable(SemanticsProperties.Text) { null }?.single()?.text
                    ?: return@mapNotNull null
                // The bounds are cut where the segment ends, so a label drawn beyond it would seem too narrow.
                val laidOut = mutableListOf<TextLayoutResult>()
                node.config[SemanticsActions.GetTextLayoutResult].action!!(laidOut)
                val width = laidOut.single().multiParagraph.maxIntrinsicWidth
                Label(text, node.boundsInRoot, width, node.boundsInRoot.height / node.size.height)
            }
        } finally {
            scene.close()
        }
    }

    @Test
    fun labelsAreNeverCutOffAndStayEquallyLarge() {
        for (options in selectors) for (screen in listOf(320, 360, 411)) for (fontScale in listOf(1f, 1.15f, 1.5f, 2f)) {
            val labels = labels(options, screen, fontScale)
            val case = "$options at $screen dp, text x$fontScale"
            assertEquals(options, labels.map { it.text }, case)
            val segment = ((screen - 64 - 8 - 4 * (options.size - 1)) / options.size - 16) * ScreenDensity
            for (label in labels) {
                assertTrue(label.seen.width <= segment + 1f, "$case: ${label.text} is ${label.seen.width} of $segment")
                assertEquals(label.width * label.scale, label.seen.width, 2f, "$case: ${label.text} is cut off")
                assertEquals(labels[0].scale, label.scale, 0.01f, "$case: ${label.text} has another size")
            }
        }
    }

    @Test
    fun labelsShrinkOnlyWhenOneDoesNotFit() {
        assertTrue(labels(listOf("Montag", "Sonntag", "Samstag"), 411, 1f).all { it.scale == 1f })
        assertTrue(labels(listOf("Montag", "Sonntag", "Samstag"), 320, 2f).all { it.scale < 0.9f })
    }

    @Test
    fun theChoiceDoesNotChangeTheSize() {
        val options = listOf("Automatisch", "Hell", "Dunkel")
        val scales = options.map { labels(options, 320, 1.5f, selected = it)[0].scale }
        assertTrue(scales.all { it < 1f && it == scales[0] }, "$scales")
    }
}
