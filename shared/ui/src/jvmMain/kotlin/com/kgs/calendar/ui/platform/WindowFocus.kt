package com.kgs.calendar.ui.platform

import java.awt.Window

/**
 * Gives the keyboard back to whatever inside this window had it last, e.g. a text field being edited.
 * [Window.requestFocus] would give it to the window itself: its content then hears no keys, neither
 * shortcuts nor Escape, until someone clicks into it. Where nothing had it yet, or the window is just
 * being activated, there is nothing to ask for: Windows and AWT then pass it to the content themselves.
 */
fun Window.focusContent() {
    mostRecentFocusOwner?.takeIf { it !== this }?.requestFocus()
}
