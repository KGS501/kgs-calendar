package com.kgs.calendar.ui.platform

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Keeps a popup in the space above the keyboard. Call it inside the dialog, for its content. Only
 * Android needs it: there, the window of a popup is pushed up as it is, with its buttons behind the keyboard.
 */
@Composable
expect fun Modifier.dialogAboveKeyboard(): Modifier
