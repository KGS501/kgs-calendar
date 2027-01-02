package com.kgs.calendar.ui.platform

import android.graphics.Rect
import android.os.Build
import android.view.ViewTreeObserver
import android.view.WindowManager
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.window.DialogWindowProvider

@Composable
actual fun Modifier.dialogAboveKeyboard(): Modifier {
    val view = LocalView.current
    val window = (view.parent as? DialogWindowProvider)?.window ?: return this
    DisposableEffect(window) {
        @Suppress("DEPRECATION")
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        onDispose {}
    }
    // Before Android 12L, Compose measures a popup with the height of the display even if the keyboard has made its window lower.
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S_V2) return this
    var visibleHeight by remember(view) { mutableIntStateOf(0) }
    DisposableEffect(view) {
        val frame = Rect()
        val listener = ViewTreeObserver.OnGlobalLayoutListener {
            view.getWindowVisibleDisplayFrame(frame)
            visibleHeight = frame.height()
        }
        view.viewTreeObserver.addOnGlobalLayoutListener(listener)
        onDispose { view.viewTreeObserver.removeOnGlobalLayoutListener(listener) }
    }
    return heightIn(max = if (visibleHeight > 0) with(LocalDensity.current) { visibleHeight.toDp() } else Dp.Infinity)
}
