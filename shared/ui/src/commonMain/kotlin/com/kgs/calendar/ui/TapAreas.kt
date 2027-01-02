package com.kgs.calendar.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import com.kgs.calendar.ui.res.Res
import com.kgs.calendar.ui.res.stringResource

/** Keeps taps from what is behind. Unlike an empty click, it is no button to a screen reader. */
fun Modifier.blockTaps(): Modifier = pointerInput(Unit) { detectTapGestures {} }

/** The area beside something open, where a tap closes it. [named] is false where a button already says "Close". */
@Composable
fun Modifier.dismissArea(named: Boolean = true, onDismiss: () -> Unit): Modifier {
    val label = stringResource(Res.string.close)
    return clickable(interactionSource = null, indication = null, onClick = onDismiss)
        .semantics { if (named) contentDescription = label else hideFromAccessibility() }
}

/** For a text that is already in the name of the tap area behind it, so that a screen reader says it once. */
fun Modifier.namedByCard(): Modifier = semantics { hideFromAccessibility() }
