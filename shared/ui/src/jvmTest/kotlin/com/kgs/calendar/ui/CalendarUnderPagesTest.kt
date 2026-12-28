package com.kgs.calendar.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.kgs.calendar.ui.shell.CalendarShellUiState
import com.kgs.calendar.ui.shell.CalendarUnderPages
import com.kgs.calendar.ui.shell.HiddenCalendarCalmMillis
import com.kgs.calendar.ui.shell.calmWhileHidden
import com.kgs.calendar.ui.shell.initialEditorSchedule
import kotlinx.datetime.LocalDate
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals

/** A page over the whole window takes the calendar out of what screen readers and the Tab key reach. */
@OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
class CalendarUnderPagesTest {
    private val shell = CalendarShellUiState(initialEditorSchedule(LocalDate(2026, 9, 23)), 0)

    private val pages: Map<String, Pair<() -> Unit, () -> Unit>> = mapOf(
        "settings" to Pair(
            { shell.openSettings(SettingsDestination.Main); shell.settingsSettled = true },
            { shell.closeSettings() },
        ),
        "problems" to Pair({ shell.openProblems() }, { shell.closeProblems() }),
        "trash" to Pair({ shell.openTrash() }, { shell.closeTrash() }),
        "completed tasks" to Pair({ shell.openCompletedTasks() }, { shell.closeCompletedTasks() }),
    )

    @Test
    fun screenReadersFindTheCalendarOnlyWhileNoPageCoversIt() = scene {
        for ((page, change) in pages) {
            assertEquals(listOf("calendar", "day", "page"), tags(), "before $page")
            change.first()
            frame()
            assertEquals(listOf("page"), tags(), "under $page")
            change.second()
            frame()
            assertEquals(listOf("calendar", "day", "page"), tags(), "when $page starts to leave")
        }
    }

    @Test
    fun theTabKeyStaysOutOfTheCoveredCalendar() = scene {
        assertEquals(setOf("calendar", "day", "page"), reachedByTab())
        for ((page, change) in pages) {
            change.first()
            frame()
            assertEquals(setOf("page"), reachedByTab(), "under $page")
            change.second()
            frame()
            assertEquals(setOf("calendar", "day", "page"), reachedByTab(), "after $page")
        }
    }

    /** Changing what nobody sees held up the control that was tapped, and leaving must not show the old state. */
    @Test
    fun theHiddenCalendarChangesOnlyOnceItIsCalmAndIsUpToDateWhenThePageLeaves() {
        var latest by mutableStateOf("Monday")
        var hidden by mutableStateOf(false)
        val drawn = mutableListOf<String>()
        inScene({ Text(calmWhileHidden(latest, hidden).also { if (drawn.lastOrNull() != it) drawn += it }) }) {
            fun change(block: () -> Unit) {
                block()
                Snapshot.sendApplyNotifications()
                frame()
            }
            change { latest = "Sunday" }
            assertEquals(listOf("Monday", "Sunday"), drawn, "seen, it changes at once")
            change { hidden = true }
            change { latest = "Saturday" }
            assertEquals(listOf("Monday", "Sunday"), drawn, "hidden, it waits")
            Thread.sleep(HiddenCalendarCalmMillis + 300)
            change {}
            assertEquals(listOf("Monday", "Sunday", "Saturday"), drawn, "calm, it catches up")
            change { latest = "Monday" }
            change { hidden = false }
            assertEquals(listOf("Monday", "Sunday", "Saturday", "Monday"), drawn, "when the page starts to leave")
        }
    }

    private var time = 0L

    private fun scene(test: ImageComposeScene.() -> Unit) = inScene(
        {
            Column {
                CalendarUnderPages(shell) {
                    Box(Modifier.size(90.dp).testTag("calendar").clickable {}) { Box(Modifier.size(40.dp).testTag("day").clickable {}) }
                }
            }
            Box(Modifier.size(20.dp).testTag("page").clickable {})
        },
        test,
    )

    private fun inScene(content: @Composable () -> Unit, test: ImageComposeScene.() -> Unit) = SwingUtilities.invokeAndWait {
        val scene = ImageComposeScene(200, 200, Density(1f)) { content() }
        try {
            scene.frame()
            scene.test()
        } finally {
            scene.close()
        }
    }

    private fun ImageComposeScene.frame() = render(time.also { time += 16_000_000 }).close()

    private fun ImageComposeScene.tags(): List<String> = nodes().mapNotNull { it.config.getOrNull(SemanticsProperties.TestTag) }

    private fun ImageComposeScene.reachedByTab(): Set<String> = buildSet {
        repeat(6) {
            sendKeyEvent(KeyEvent(Key.Tab, KeyEventType.KeyDown))
            frame()
            // Also those a screen reader doesn't get: the focus must not be in the calendar unnoticed.
            semanticsOwners.flatMap { all(it.unmergedRootSemanticsNode) }.filter { it.config.getOrNull(SemanticsProperties.Focused) == true }
                .forEach { node -> node.config.getOrNull(SemanticsProperties.TestTag)?.let(::add) }
        }
    }

    /** The nodes as a screen reader gets them; the unmerged ones still contain cleared content. */
    private fun ImageComposeScene.nodes(): List<SemanticsNode> = semanticsOwners.flatMap { all(it.rootSemanticsNode) }

    private fun all(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::all)
}
