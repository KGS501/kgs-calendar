package com.kgs.calendar.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.roundToIntRect
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import kotlinx.coroutines.delay

internal class DesktopTooltips {
    class Target(val label: String, val coordinates: LayoutCoordinates, val preferAbove: Boolean)
    var target by mutableStateOf<Target?>(null)
}

internal val LocalDesktopTooltips = staticCompositionLocalOf<DesktopTooltips?> { null }

internal fun Modifier.desktopTooltip(label: String, preferAbove: Boolean = false): Modifier = composed {
    val tips = LocalDesktopTooltips.current ?: return@composed Modifier
    if (label.isBlank()) return@composed Modifier
    val holder = remember { arrayOfNulls<LayoutCoordinates>(1) }
    fun clear() {
        if (tips.target?.coordinates === holder[0]) tips.target = null
    }
    DisposableEffect(tips, label) { onDispose { clear() } }
    Modifier.onGloballyPositioned { holder[0] = it }.pointerInput(tips, label, preferAbove) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                when (event.type) {
                    PointerEventType.Enter -> if (event.changes.any { it.type == PointerType.Mouse && !it.pressed }) {
                        holder[0]?.let { tips.target = DesktopTooltips.Target(label, it, preferAbove) }
                    }
                    PointerEventType.Exit, PointerEventType.Press, PointerEventType.Scroll -> clear()
                }
            }
        }
    }
}

internal fun tooltipPosition(
    anchor: IntRect, window: IntSize, tip: IntSize, gap: Int, preferAbove: Boolean = false,
): IntOffset {
    val x = anchor.center.x - tip.width / 2
    val below = anchor.bottom + gap
    val above = anchor.top - gap - tip.height
    val y = if ((preferAbove && above >= 0) || below + tip.height > window.height) above else below
    return IntOffset(x.coerceIn(0, (window.width - tip.width).coerceAtLeast(0)),
        y.coerceIn(0, (window.height - tip.height).coerceAtLeast(0)))
}

internal const val DesktopTooltipTag = "desktopTooltip"

// One non-focusable popup for the window. It never participates in button layout.
@Composable
internal fun DesktopTooltipHost(tips: DesktopTooltips) {
    val target = tips.target ?: return
    val focused = LocalWindowInfo.current.isWindowFocused
    var visible by remember(target) { mutableStateOf(false) }
    LaunchedEffect(target, focused) {
        if (!focused) {
            tips.target = null
            return@LaunchedEffect
        }
        delay(3000)
        visible = true
    }
    if (!visible || !focused || !target.coordinates.isAttached) return
    val anchor = target.coordinates.boundsInWindow().roundToIntRect()
    val gap = with(LocalDensity.current) { 4.dp.roundToPx() }
    val provider = remember(anchor, gap, target.preferAbove) {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize,
            ) = tooltipPosition(anchor, windowSize, popupContentSize, gap, target.preferAbove)
        }
    }
    Popup(popupPositionProvider = provider) {
        Surface(
            modifier = Modifier.testTag(DesktopTooltipTag).padding(6.dp).widthIn(max = 260.dp),
            color = MaterialTheme.colorScheme.inverseSurface,
            contentColor = MaterialTheme.colorScheme.inverseOnSurface,
            shape = RoundedCornerShape(10.dp),
            shadowElevation = 4.dp,
        ) {
            Text(target.label, Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                fontSize = 12.sp, lineHeight = 16.sp)
        }
    }
}
