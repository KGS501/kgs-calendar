package com.kgs.calendar.ui.platform

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key

/** The calendar's actions that a key can be set for, in the order the settings list them. */
enum class ShortcutAction {
    NewEvent,
    NewTask,
    Search,
    Focus,
    Today,
    Previous,
    Next,
    DayView,
    MultiDayView,
    MonthView,
    YearView,
    AgendaView,
    MoreDays,
    FewerDays,
    Tasks,
    Refresh,
    Settings,
}

/** A key with the modifiers held with it, e.g. Ctrl+N. [keyCode] is a Compose key code. */
data class KeyBinding(
    val keyCode: Long,
    val ctrl: Boolean = false,
    val shift: Boolean = false,
    val alt: Boolean = false,
) {
    companion object {
        fun of(event: KeyEvent): KeyBinding =
            KeyBinding(event.key.keyCode, ctrl = event.isCtrlPressed, shift = event.isShiftPressed, alt = event.isAltPressed)
    }
}

/**
 * The keys set for the shortcuts: the platform's defaults, changed in the settings. Setting a key never
 * changes another action's: [ShortcutEdits] keeps a key that is taken waiting until the user decides.
 */
class ShortcutBindings(
    val defaults: Map<ShortcutAction, KeyBinding>,
    initial: Map<ShortcutAction, KeyBinding?> = emptyMap(),
    /** How a key reads on this platform, e.g. "Ctrl+Shift+N". */
    val label: (KeyBinding) -> String,
    /** Whether [KeyBinding] is only a modifier (Ctrl, Shift, …), which can't be a shortcut alone. */
    val isModifierOnly: (KeyBinding) -> Boolean,
    /** Keys that always do the same and can't be set for an action, such as the arrows. */
    val fixed: Set<KeyBinding> = emptySet(),
    /** Further keys an action has while it is on its default, such as the number pad's plus. */
    val defaultExtras: Map<ShortcutAction, Set<KeyBinding>> = emptyMap(),
    private val onChanged: (Map<ShortcutAction, KeyBinding?>) -> Unit = {},
) {
    var bindings: Map<ShortcutAction, KeyBinding?> by mutableStateOf(ShortcutAction.entries.associateWith { action ->
        if (action in initial) initial[action] else defaults[action]
    })
        private set

    /** What [binding] does. Should saved settings have it twice, the one the user set counts. */
    fun actionFor(binding: KeyBinding): ShortcutAction? {
        if (binding in fixed) return null
        val holders = bindings.keys.filter { binding in keysOf(it, bindings[it]) }
        return holders.firstOrNull { bindings[it] == binding && bindings[it] != defaults[it] }
            ?: holders.firstOrNull { bindings[it] == binding }
            ?: holders.firstOrNull()
    }

    /** All keys that [action] answers to when it is set to [binding]. */
    internal fun keysOf(action: ShortcutAction, binding: KeyBinding?): Set<KeyBinding> = when (binding) {
        null -> emptySet()
        defaults[action] -> defaultExtras[action].orEmpty() + binding
        else -> setOf(binding)
    }

    internal fun change(changes: Map<ShortcutAction, KeyBinding?>) {
        val changed = bindings + changes
        if (changed == bindings) return
        bindings = changed
        onChanged(bindings)
    }

    val isDefault: Boolean get() = ShortcutAction.entries.all { bindings[it] == defaults[it] }
}

/**
 * One visit to the shortcuts page. A key that already belongs to another action (or to the calendar
 * itself) waits here and does nothing yet: the page shows both, and the key is set as soon as nothing
 * else has it any more. Leaving the page forgets the keys still waiting.
 */
@Stable
class ShortcutEdits(private val bindings: ShortcutBindings) {
    /** The keys chosen for an action that aren't free yet. */
    var waiting: Map<ShortcutAction, KeyBinding> by mutableStateOf(emptyMap())
        private set

    /** What stands in the way of an action's key. */
    data class Conflict(val actions: List<ShortcutAction>, val fixed: Boolean)

    /** The key shown for [action]: the one chosen on this visit, even while it waits. */
    fun shown(action: ShortcutAction): KeyBinding? = waiting[action] ?: bindings.bindings[action]

    /** Who else has or wants the keys shown for [action], or null if they are its own. */
    fun conflict(action: ShortcutAction): Conflict? {
        val keys = bindings.keysOf(action, shown(action))
        val others = ShortcutAction.entries.filter { other ->
            other != action && keys.any { it in bindings.keysOf(other, shown(other)) || it in bindings.keysOf(other, bindings.bindings[other]) }
        }
        val fixed = keys.any { it in bindings.fixed }
        return if (others.isEmpty() && !fixed) null else Conflict(others, fixed)
    }

    /** Sets [binding] for [action] (null for no key), or has it wait while something else has it. */
    fun choose(action: ShortcutAction, binding: KeyBinding?) {
        when (binding) {
            null -> {
                waiting = waiting - action
                bindings.change(mapOf(action to null))
            }
            bindings.bindings[action] -> waiting = waiting - action
            else -> waiting = waiting + (action to binding)
        }
        settle()
    }

    /** Forgets the key waiting for [action], which keeps the one it has. */
    fun keepCurrent(action: ShortcutAction) {
        waiting = waiting - action
        settle()
    }

    fun canReset(action: ShortcutAction): Boolean = bindings.defaults[action].let { it != null && it != shown(action) }

    fun reset(action: ShortcutAction) {
        bindings.defaults[action]?.let { choose(action, it) }
    }

    val canResetAll: Boolean get() = waiting.isNotEmpty() || !bindings.isDefault

    fun resetAll() {
        waiting = emptyMap()
        bindings.change(ShortcutAction.entries.associateWith { bindings.defaults[it] })
    }

    /** Sets the waiting keys that nothing else has any more, also those that only swap places. */
    private fun settle() {
        var ready = waiting
        while (ready.isNotEmpty()) {
            val target = bindings.bindings + ready
            val free = ready.filter { (action, binding) ->
                bindings.keysOf(action, binding).none { key ->
                    key in bindings.fixed || target.any { (other, set) -> other != action && key in bindings.keysOf(other, set) }
                }
            }
            if (free.size == ready.size) break
            ready = free
        }
        if (ready.isEmpty()) return
        waiting = waiting - ready.keys
        bindings.change(ready)
    }
}

/** The settable shortcuts where the platform has a keyboard to use them (the desktop); null elsewhere. */
val LocalShortcutBindings = staticCompositionLocalOf<ShortcutBindings?> { null }
