package com.kgs.calendar.widget.update

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.kgs.calendar.widget.KgsWidgetKind
import com.kgs.calendar.widget.KgsWidgetRefreshReceiver
import com.kgs.calendar.widget.WidgetDependencies
import com.kgs.calendar.widget.model.MonthCommand
import kotlinx.coroutines.CompletableDeferred

/**
 * Takes widgets that were paged to another month, week or day back to today once nobody pages any more: when the app
 * opens, when the screen turns off, on a new day, and otherwise [QUIET_MILLIS] after the last tap on a widget.
 *
 * Android tells nobody but a running app that the screen turned off, and an app in the background only later or never.
 * So the alarm is what can be relied on. It wakes neither the device nor, while no widget is paged away, the app.
 */
internal class WidgetReturnToToday(private val widgets: WidgetDependencies) {
    private val context = widgets.appContext
    private val state = widgets.state
    private var screen: BroadcastReceiver? = null

    @Volatile
    private var lastTap: Long? = null

    /** After each tap on a widget: whoever still pages has the time from the start again. */
    @Synchronized
    fun onTap() {
        lastTap = SystemClock.elapsedRealtime()
        if (isAnyAway()) waitForQuiet() else stopWaiting()
    }

    /** The process may have ended while a widget was paged away. */
    @Synchronized
    fun onProcessStart() {
        if (isAnyAway()) waitForQuiet()
    }

    /** Shows today in every widget that was paged away. Unless [evenWhilePaging], a tap just now keeps them as they are. */
    suspend fun now(evenWhilePaging: Boolean = false) {
        reset(evenWhilePaging).groupBy({ it.kind }, { it.id }).forEach { (kind, ids) ->
            widgets.scheduler.updateAndAwait(kind, ids.toIntArray(), WidgetUpdateCause.Navigation)
        }
    }

    /** The same without drawing them, for a caller that draws every widget anyway. */
    suspend fun reset(evenWhilePaging: Boolean = false): List<WidgetTarget> {
        if (stopIfNobodyIsAway()) return emptyList()
        val reset = CompletableDeferred<List<WidgetTarget>>()
        // In line with the taps, so that one of them can't be lost.
        widgets.scheduler.navigation.submit {
            try {
                reset.complete(if (evenWhilePaging || !isPaging()) resetInOrder() else emptyList())
            } finally {
                reset.complete(emptyList())
            }
        }
        return reset.await()
    }

    private fun resetInOrder(): List<WidgetTarget> {
        val months = state.month.away().onEach { state.month.apply(it, MonthCommand.Today) }
        val days = state.day.away().onEach(state.day::resetToToday)
        stopWaiting()
        return listOf(KgsWidgetKind.Month to months, KgsWidgetKind.Multi to months, KgsWidgetKind.Day to days)
            .flatMap { (kind, away) ->
                if (away.isEmpty()) emptyList()
                else widgets.scheduler.installedIds(kind).filter { it in away }.map { WidgetTarget(kind, it) }
            }
    }

    /** Also after a widget was removed from the home screen. */
    @Synchronized
    private fun stopIfNobodyIsAway(): Boolean = !isAnyAway().also { if (!it) stopWaiting() }

    private fun isAnyAway() = state.month.away().isNotEmpty() || state.day.away().isNotEmpty()

    private fun isPaging() = lastTap?.let { SystemClock.elapsedRealtime() - it < QUIET_MILLIS } ?: false

    @Synchronized
    private fun waitForQuiet() {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val at = SystemClock.elapsedRealtime() + QUIET_MILLIS
        alarms?.setQuietly(AlarmManager.ELAPSED_REALTIME, at, pendingIntent())
        if (screen != null) return
        screen = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                // An app in the background can get this much later, for example with the next tap on a widget.
                if (context.getSystemService(PowerManager::class.java)?.isInteractive != false) return
                val pending = goAsync()
                widgets.scheduler.launch {
                    try {
                        now(evenWhilePaging = true)
                    } finally {
                        pending?.finish()
                    }
                }
            }
        }.also {
            ContextCompat.registerReceiver(context, it, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED)
        }
    }

    @Synchronized
    private fun stopWaiting() {
        val registered = screen ?: return
        context.unregisterReceiver(registered)
        screen = null
        context.getSystemService(AlarmManager::class.java)?.cancel(pendingIntent())
    }

    private fun pendingIntent(): PendingIntent = PendingIntent.getBroadcast(
        context,
        1,
        Intent(context, KgsWidgetRefreshReceiver::class.java).setAction(ACTION_RETURN_TO_TODAY),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        const val ACTION_RETURN_TO_TODAY = "com.kgs.calendar.widget.RETURN_TO_TODAY"
        const val QUIET_MILLIS = 5L * 60L * 1000L
    }
}
