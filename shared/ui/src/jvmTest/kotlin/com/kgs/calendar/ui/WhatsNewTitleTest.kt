package com.kgs.calendar.ui

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import com.kgs.calendar.data.settings.SettingsStore
import com.kgs.calendar.ui.theme.KgsCalendarTheme
import java.awt.EventQueue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalComposeUiApi::class)
class WhatsNewTitleTest {
    /** The top of the app's name and of the release, which both have to be in one line. */
    private fun tops(width: Int, fontScale: Float): Pair<Float, Float> {
        val scene = ImageComposeScene(width, 200, Density(1f, fontScale)) { KgsCalendarTheme(darkTheme = false) { ReleaseName(Color.Black) } }
        try {
            scene.render().close()
            fun all(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::all)
            val texts = scene.semanticsOwners.flatMap { all(it.unmergedRootSemanticsNode) }.filter { it.config.getOrNull(SemanticsProperties.Text) != null }
            assertEquals(listOf("KGS Calendar", SettingsStore.WHATS_NEW_RELEASE), texts.map { it.config[SemanticsProperties.Text].single().text })
            for (text in texts) {
                val layouts = mutableListOf<TextLayoutResult>()
                text.config[SemanticsActions.GetTextLayoutResult].action!!(layouts)
                assertEquals(1, layouts.single().lineCount, "${layouts.single().layoutInput.text} is broken at $width and font scale $fontScale")
            }
            return texts[0].boundsInRoot.top to texts[1].boundsInRoot.top
        } finally {
            scene.close()
        }
    }

    @Test
    fun theReleaseIsNeverBroken() {
        EventQueue.invokeAndWait {
            for (fontScale in listOf(1f, 1.15f, 1.3f)) for (width in 130..300 step 5) tops(width, fontScale)
            val (name, release) = tops(300, 1f)
            assertEquals(name, release, "there is room for both in one line")
            val (above, below) = tops(130, 1.3f)
            assertTrue(below > above, "the release is not on a line of its own")
        }
    }
}
