package com.kgs.calendar.ui.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsOwner
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import com.kgs.calendar.domain.model.CalendarViewMode
import com.kgs.calendar.ui.DesktopTooltipTag

/** The shortcuts' keys before any are changed in the settings. */
val DefaultDesktopShortcuts: Map<ShortcutAction, KeyBinding> = mapOf(
    ShortcutAction.NewEvent to KeyBinding(Key.N.keyCode, ctrl = true),
    ShortcutAction.NewTask to KeyBinding(Key.N.keyCode, ctrl = true, shift = true),
    ShortcutAction.Focus to KeyBinding(Key.F.keyCode, ctrl = true, shift = true),
    ShortcutAction.Search to KeyBinding(Key.F.keyCode, ctrl = true),
    ShortcutAction.Today to KeyBinding(Key.T.keyCode),
    ShortcutAction.Previous to KeyBinding(Key.PageUp.keyCode),
    ShortcutAction.Next to KeyBinding(Key.PageDown.keyCode),
    ShortcutAction.DayView to KeyBinding(Key.D.keyCode),
    ShortcutAction.MultiDayView to KeyBinding(Key.W.keyCode),
    ShortcutAction.MonthView to KeyBinding(Key.M.keyCode),
    ShortcutAction.YearView to KeyBinding(Key.Y.keyCode),
    ShortcutAction.AgendaView to KeyBinding(Key.A.keyCode),
    ShortcutAction.MoreDays to KeyBinding(Key.Plus.keyCode),
    ShortcutAction.FewerDays to KeyBinding(Key.Minus.keyCode),
    ShortcutAction.Tasks to KeyBinding(Key.T.keyCode, ctrl = true, shift = true),
    ShortcutAction.Refresh to KeyBinding(Key.F5.keyCode),
    ShortcutAction.Settings to KeyBinding(Key.Comma.keyCode, ctrl = true),
)

/** The arrows always move through the calendar, and Escape always goes back. */
val FixedDesktopKeys: Set<KeyBinding> =
    setOf(Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.DirectionDown, Key.Escape).mapTo(mutableSetOf()) { KeyBinding(it.keyCode) }

/** The number pad's plus and minus, and Shift+= for plus, as long as the actions are on their defaults. */
val ExtraDesktopKeys: Map<ShortcutAction, Set<KeyBinding>> = mapOf(
    ShortcutAction.MoreDays to setOf(KeyBinding(Key.NumPadAdd.keyCode), KeyBinding(Key.Equals.keyCode, shift = true)),
    ShortcutAction.FewerDays to setOf(KeyBinding(Key.NumPadSubtract.keyCode)),
)

private val ModifierKeys = setOf(
    Key.CtrlLeft, Key.CtrlRight, Key.ShiftLeft, Key.ShiftRight, Key.AltLeft, Key.AltRight,
    Key.MetaLeft, Key.MetaRight, Key.CapsLock,
)

/** A key as Windows names it, e.g. "Ctrl+Shift+N" or "Bild ab". */
fun desktopShortcutLabel(binding: KeyBinding): String = buildList {
    if (binding.ctrl) add(java.awt.event.KeyEvent.getKeyText(java.awt.event.KeyEvent.VK_CONTROL))
    if (binding.alt) add(java.awt.event.KeyEvent.getKeyText(java.awt.event.KeyEvent.VK_ALT))
    if (binding.shift) add(java.awt.event.KeyEvent.getKeyText(java.awt.event.KeyEvent.VK_SHIFT))
    val key = Key(binding.keyCode)
    add(
        when (key) {
            Key.Plus -> "+"
            Key.Minus -> "−"
            Key.Comma -> ","
            else -> java.awt.event.KeyEvent.getKeyText(key.nativeKeyCode)
        },
    )
}.joinToString("+")

fun isDesktopModifierKey(binding: KeyBinding): Boolean = Key(binding.keyCode) in ModifierKeys

/**
 * The window's keyboard shortcuts. The window passes key presses that no focused field used;
 * they act only while the calendar itself is shown, also beside a floating window, and leave the
 * keys that type to a text field in use. The keys of the main actions come from
 * [bindings] and can be changed in the settings; the arrows are fixed:
 * ← / → a day in the multi-day view (a range elsewhere), ↑ / ↓ a row in the month and year views.
 */
class DesktopShortcuts(val bindings: ShortcutBindings) {
    internal var shortcuts: CalendarShortcuts? = null
    internal var enabled: Boolean = false

    /** Whether the calendar is there and nothing covers it. */
    val calendarInFront: Boolean get() = shortcuts != null && enabled

    /** The text fields being typed in: one at most, but a new one can start before the old one has ended. */
    private var textInputs = 0
    private val typing: Boolean get() = textInputs > 0

    @OptIn(ExperimentalComposeUiApi::class)
    private val textInput = PlatformTextInputInterceptor { request, session ->
        textInputs++
        try {
            session.startInputMethod(request)
        } finally {
            textInputs--
        }
    }

    /** Shows [content] and notices when a text field in it is being typed in. */
    @OptIn(ExperimentalComposeUiApi::class)
    @Composable
    fun NoticeTyping(content: @Composable () -> Unit) = InterceptPlatformTextInput(textInput, content)

    fun handle(event: KeyEvent): Boolean {
        if (event.type != KeyEventType.KeyDown) return false
        val actions = shortcuts?.takeIf { enabled } ?: return false
        if (typing && event.belongsToTyping()) return false
        val plain = !event.isCtrlPressed && !event.isAltPressed && !event.isShiftPressed
        val fixed: (() -> Unit)? = when {
            plain && event.key == Key.DirectionLeft -> { { actions.nudge(-1) } }
            plain && event.key == Key.DirectionRight -> { { actions.nudge(1) } }
            plain && event.key == Key.DirectionUp -> { { actions.nudgeVertical(-1) } }
            plain && event.key == Key.DirectionDown -> { { actions.nudgeVertical(1) } }
            else -> null
        }
        val action = fixed ?: bindings.actionFor(KeyBinding.of(event))?.let { bound -> actionOf(bound, actions) }
            ?: return false
        action()
        return true
    }

    /**
     * For keys that reach the window without the calendar having seen them: nothing in it has the focus, or
     * a dialog or menu above it does, which is one more of [layers]. Those keep the shortcuts off.
     */
    fun handleOutsideCalendar(event: KeyEvent, layers: Collection<SemanticsOwner>): Boolean {
        val covered = layers.size > 1 && layers.count { !it.unmergedRootSemanticsNode.isTooltip() } > 1
        return !covered && handle(event)
    }

    private fun SemanticsNode.isTooltip(): Boolean =
        config.getOrNull(SemanticsProperties.TestTag) == DesktopTooltipTag || children.any { it.isTooltip() }

    /**
     * Runs [action] as its key would, from elsewhere (the tray icon's menu), also while a page covers
     * the calendar. False while there is no calendar to act on yet.
     */
    fun perform(action: ShortcutAction): Boolean {
        val actions = shortcuts ?: return false
        actionOf(action, actions)()
        return true
    }

    private fun actionOf(action: ShortcutAction, actions: CalendarShortcuts): () -> Unit = when (action) {
        ShortcutAction.NewEvent -> actions.newEvent
        ShortcutAction.NewTask -> actions.newTask
        ShortcutAction.Focus -> actions.focus
        ShortcutAction.Search -> actions.search
        ShortcutAction.Today -> actions.today
        ShortcutAction.Previous -> { { actions.step(-1) } }
        ShortcutAction.Next -> { { actions.step(1) } }
        ShortcutAction.DayView -> { { actions.selectView(CalendarViewMode.Day) } }
        ShortcutAction.MultiDayView -> { { actions.selectView(CalendarViewMode.ThreeDay) } }
        ShortcutAction.MonthView -> { { actions.selectView(CalendarViewMode.Month) } }
        ShortcutAction.YearView -> actions.yearView
        ShortcutAction.AgendaView -> { { actions.selectView(CalendarViewMode.Agenda) } }
        ShortcutAction.MoreDays -> { { actions.changeDayCount(1) } }
        ShortcutAction.FewerDays -> { { actions.changeDayCount(-1) } }
        ShortcutAction.Tasks -> actions.tasks
        ShortcutAction.Refresh -> actions.refresh
        ShortcutAction.Settings -> actions.settings
    }
}

/**
 * Whether a text field needs this key: it types a character or moves, selects or edits text. Text
 * fields don't use up the press itself of a character key, so its shortcut would run as well.
 */
internal fun KeyEvent.belongsToTyping(): Boolean = when {
    key in FunctionKeys -> false
    key in EditingKeys -> true
    // Ctrl+Alt is AltGr, which types characters.
    isCtrlPressed -> isAltPressed || key in EditingKeysWithCtrl
    isAltPressed -> key in NumberPadDigits
    else -> true
}

private val FunctionKeys = setOf(
    Key.F1, Key.F2, Key.F3, Key.F4, Key.F5, Key.F6, Key.F7, Key.F8, Key.F9, Key.F10, Key.F11, Key.F12,
)
private val EditingKeys = setOf(
    Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.DirectionDown, Key.MoveHome, Key.MoveEnd,
    Key.PageUp, Key.PageDown, Key.Backspace, Key.Delete, Key.Insert, Key.Enter, Key.NumPadEnter, Key.Tab, Key.Spacebar, Key.Escape,
)
private val EditingKeysWithCtrl = setOf(Key.A, Key.C, Key.V, Key.X, Key.Y, Key.Z)

/** Alt with these types a character by its number. */
private val NumberPadDigits = setOf(
    Key.NumPad0, Key.NumPad1, Key.NumPad2, Key.NumPad3, Key.NumPad4,
    Key.NumPad5, Key.NumPad6, Key.NumPad7, Key.NumPad8, Key.NumPad9,
)

val LocalDesktopShortcuts = staticCompositionLocalOf<DesktopShortcuts?> { null }

@Composable
internal actual fun ProvideCalendarShortcuts(shortcuts: CalendarShortcuts, enabled: Boolean) {
    val holder = LocalDesktopShortcuts.current ?: return
    SideEffect {
        holder.shortcuts = shortcuts
        holder.enabled = enabled
    }
    DisposableEffect(holder) {
        onDispose { holder.shortcuts = null }
    }
}
