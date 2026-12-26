package com.kgs.calendar.ui.platform

import com.kgs.calendar.ui.platform.ShortcutAction.DayView
import com.kgs.calendar.ui.platform.ShortcutAction.MonthView
import com.kgs.calendar.ui.platform.ShortcutAction.MoreDays
import com.kgs.calendar.ui.platform.ShortcutAction.Today
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ShortcutEditsTest {
    private val d = KeyBinding(1)
    private val m = KeyBinding(2)
    private val plus = KeyBinding(3)
    private val numberPadPlus = KeyBinding(4)
    private val arrow = KeyBinding(5)
    private val free = KeyBinding(6)
    private val saves = mutableListOf<Map<ShortcutAction, KeyBinding?>>()

    private fun bindings(initial: Map<ShortcutAction, KeyBinding?> = emptyMap()) = ShortcutBindings(
        defaults = mapOf(DayView to d, MonthView to m, MoreDays to plus),
        initial = initial,
        label = { it.keyCode.toString() },
        isModifierOnly = { false },
        fixed = setOf(arrow),
        defaultExtras = mapOf(MoreDays to setOf(numberPadPlus)),
        onChanged = { saves += it },
    )

    @Test
    fun aTakenKeyWaitsAndLeavesTheOtherActionAlone() {
        val bindings = bindings()
        val edits = ShortcutEdits(bindings)
        edits.choose(DayView, m)
        assertEquals(m, edits.shown(DayView))
        assertEquals(listOf(MonthView), edits.conflict(DayView)?.actions)
        assertEquals(listOf(DayView), edits.conflict(MonthView)?.actions)
        assertEquals(MonthView, bindings.actionFor(m))
        assertEquals(DayView, bindings.actionFor(d))
        // Leaving the page now: nothing was changed or saved.
        assertTrue(saves.isEmpty())
    }

    @Test
    fun changingEitherOfTheTwoSettlesIt() {
        val bindings = bindings()
        val edits = ShortcutEdits(bindings)
        edits.choose(DayView, m)
        edits.choose(MonthView, free)
        assertEquals(DayView, bindings.actionFor(m))
        assertEquals(MonthView, bindings.actionFor(free))
        assertTrue(edits.waiting.isEmpty())
        assertNull(edits.conflict(DayView))

        val other = ShortcutEdits(bindings())
        other.choose(DayView, m)
        other.choose(DayView, free)
        assertEquals(free, other.shown(DayView))
        assertNull(other.conflict(MonthView))
    }

    @Test
    fun removingOrResettingTheOtherFreesTheKey() {
        val bindings = bindings(mapOf(MonthView to free))
        val edits = ShortcutEdits(bindings)
        edits.choose(DayView, free)
        assertTrue(edits.canReset(MonthView))
        edits.reset(MonthView)
        assertEquals(DayView, bindings.actionFor(free))
        assertEquals(MonthView, bindings.actionFor(m))
        edits.choose(Today, m)
        edits.choose(MonthView, null)
        assertEquals(Today, bindings.actionFor(m))
        assertNull(bindings.bindings[MonthView])
    }

    @Test
    fun aDefaultThatIsTakenWaitsLikeAnyOtherKey() {
        val bindings = bindings(mapOf(DayView to free, Today to d))
        val edits = ShortcutEdits(bindings)
        edits.reset(DayView)
        assertEquals(listOf(Today), edits.conflict(DayView)?.actions)
        assertEquals(Today, bindings.actionFor(d))
        assertEquals(DayView, bindings.actionFor(free))
        edits.keepCurrent(DayView)
        assertNull(edits.conflict(Today))
        assertTrue(saves.isEmpty())
    }

    @Test
    fun twoActionsCanSwapTheirKeys() {
        val bindings = bindings()
        val edits = ShortcutEdits(bindings)
        edits.choose(DayView, m)
        edits.choose(MonthView, d)
        assertEquals(DayView, bindings.actionFor(m))
        assertEquals(MonthView, bindings.actionFor(d))
        assertEquals(1, saves.size)
    }

    @Test
    fun twoWaitingForTheSameKeyKeepWaiting() {
        val bindings = bindings()
        val edits = ShortcutEdits(bindings)
        edits.choose(DayView, m)
        edits.choose(Today, m)
        edits.choose(MonthView, free)
        assertEquals(setOf(DayView, Today), edits.waiting.keys)
        assertNull(bindings.actionFor(m))
        edits.keepCurrent(Today)
        assertEquals(DayView, bindings.actionFor(m))
    }

    @Test
    fun fixedKeysAndTheNumberPadAreTakenToo() {
        val bindings = bindings()
        val edits = ShortcutEdits(bindings)
        edits.choose(DayView, arrow)
        assertEquals(true, edits.conflict(DayView)?.fixed)
        assertEquals(d, bindings.bindings[DayView])
        edits.choose(DayView, numberPadPlus)
        assertEquals(listOf(MoreDays), edits.conflict(DayView)?.actions)
        assertEquals(MoreDays, bindings.actionFor(numberPadPlus))
        // Off its default, the action has no use for the number pad any more.
        edits.choose(MoreDays, free)
        assertEquals(DayView, bindings.actionFor(numberPadPlus))
    }

    @Test
    fun savedSettingsWithTheSameKeyTwiceShowBothAndKeepTheOneTheUserSet() {
        val bindings = bindings(mapOf(Today to d))
        assertEquals(Today, bindings.actionFor(d))
        val edits = ShortcutEdits(bindings)
        assertEquals(listOf(Today), edits.conflict(DayView)?.actions)
        assertEquals(listOf(DayView), edits.conflict(Today)?.actions)
        assertTrue(edits.waiting.isEmpty())
    }

    @Test
    fun restoringAllDefaultsForgetsWaitingKeys() {
        val bindings = bindings(mapOf(Today to free))
        val edits = ShortcutEdits(bindings)
        edits.choose(DayView, m)
        assertTrue(edits.canResetAll)
        edits.resetAll()
        assertTrue(bindings.isDefault && edits.waiting.isEmpty())
    }
}
