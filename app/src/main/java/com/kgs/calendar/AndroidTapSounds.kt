package com.kgs.calendar

import android.media.AudioManager
import android.view.SoundEffectConstants
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView

/** Observe taps only after the control consumed them. Leave scrolling, drags and holds silent. */
@Composable
internal fun AndroidTapSounds(content: @Composable () -> Unit) {
    val host = LocalView.current
    Box(Modifier.pointerInput(host) {
        val audio = host.context.getSystemService(AudioManager::class.java)
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Final)
            if (!down.isConsumed) return@awaitEachGesture
            val slop = viewConfiguration.touchSlop
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Final)
                val change = event.changes.singleOrNull() ?: break
                if (change.id != down.id || (change.position - down.position).getDistance() > slop ||
                    change.uptimeMillis - down.uptimeMillis >= viewConfiguration.longPressTimeoutMillis
                ) break
                if (!change.pressed) {
                    if (change.isConsumed && audio?.ringerMode == AudioManager.RINGER_MODE_NORMAL) {
                        host.playSoundEffect(SoundEffectConstants.CLICK)
                    }
                    break
                }
            }
        }
    }) { content() }
}
