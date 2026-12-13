package com.kgs.calendar

import android.media.AudioManager
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.SoundEffectConstants
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class AndroidTapSoundsTest {
    @Test
    fun onlyShortConsumedTapsInNormalModeRequestSystemClicks() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        val audio = requireNotNull(activity.getSystemService(AudioManager::class.java))
        val originalMode = audio.ringerMode
        val sounds = mutableListOf<Int>()
        val recordingView = object : View(activity) {
            override fun playSoundEffect(soundConstant: Int) { sounds.add(soundConstant) }
        }
        var clicks = 0
        try {
            activity.setContent {
                CompositionLocalProvider(LocalView provides recordingView) {
                    AndroidTapSounds {
                        Box(Modifier.fillMaxSize().clickable { clicks++ })
                    }
                }
            }
            shadowOf(Looper.getMainLooper()).idle()
            val root = requireNotNull(activity.findViewById<View>(android.R.id.content))
            fun gesture(duration: Long = 40L, distance: Float = 0f) {
                val start = SystemClock.uptimeMillis()
                fun send(action: Int, elapsed: Long, dx: Float) {
                    val event = MotionEvent.obtain(start, start + elapsed, action, root.width / 2f + dx, root.height / 2f, 0)
                    root.dispatchTouchEvent(event)
                    event.recycle()
                }
                send(MotionEvent.ACTION_DOWN, 0, 0f)
                if (distance > 0) send(MotionEvent.ACTION_MOVE, duration / 2, distance)
                send(MotionEvent.ACTION_UP, duration, distance)
            }
            audio.ringerMode = AudioManager.RINGER_MODE_NORMAL
            gesture()
            assertEquals(1, clicks)
            assertEquals(listOf(SoundEffectConstants.CLICK), sounds)
            gesture(duration = 1000)
            gesture(distance = 120f)
            audio.ringerMode = AudioManager.RINGER_MODE_VIBRATE
            gesture()
            audio.ringerMode = AudioManager.RINGER_MODE_SILENT
            gesture()
            assertEquals(listOf(SoundEffectConstants.CLICK), sounds)
        } finally {
            audio.ringerMode = originalMode
            controller.pause().stop().destroy()
        }
    }
}
