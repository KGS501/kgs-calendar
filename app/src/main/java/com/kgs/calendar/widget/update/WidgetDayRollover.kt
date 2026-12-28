package com.kgs.calendar.widget.update

import com.kgs.calendar.time.*
import kotlinx.datetime.*
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.kgs.calendar.widget.KgsWidgetRefreshReceiver
import com.kgs.calendar.time.ZonedDateTime

/**
 * Wakes the widgets shortly after local midnight so "today" moves on even when no data changes.
 * The alarm is not a wakeup alarm: a sleeping device gets it as soon as it wakes, which is when a
 * home screen can be seen again. Scheduling replaces the pending alarm, so it is safe to repeat.
 */
internal object WidgetDayRollover {
    const val ACTION_DAY_ROLLOVER = "com.kgs.calendar.widget.DAY_ROLLOVER"

    /** A little past midnight, so the renderer's LocalDate.now() is already the new day. */
    private const val ROLLOVER_DELAY_MILLIS = 5_000L

    fun cancel(context: Context) {
        context.getSystemService(AlarmManager::class.java)?.cancel(pendingIntent(context.applicationContext))
    }

    fun schedule(context: Context, now: ZonedDateTime = ZonedDateTime.now()) {
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        alarmManager.setQuietly(AlarmManager.RTC, nextRolloverAtMillis(now), pendingIntent(context.applicationContext), whileIdle = true)
    }

    internal fun nextRolloverAtMillis(now: ZonedDateTime): Long =
        now.toLocalDate()
            .plusDays(1)
            .atStartOfDay(now.zone)
            .toInstant()
            .toEpochMilli() + ROLLOVER_DELAY_MILLIS

    private fun pendingIntent(context: Context): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, KgsWidgetRefreshReceiver::class.java).setAction(ACTION_DAY_ROLLOVER),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
}

private const val WINDOW_MILLIS = 10L * 60L * 1000L

/**
 * On time where that is allowed, else within ten minutes. With a [type] that does not wake the device.
 * [whileIdle] uses up an allowance that the reminders need too.
 */
internal fun AlarmManager.setQuietly(type: Int, at: Long, operation: PendingIntent, whileIdle: Boolean = false) {
    if (android.os.Build.VERSION.SDK_INT < 31 || canScheduleExactAlarms()) {
        try {
            if (whileIdle) setExactAndAllowWhileIdle(type, at, operation) else setExact(type, at, operation)
            return
        } catch (_: SecurityException) {
            // Permission can be revoked between checking and scheduling.
        }
    }
    // set() may be deferred by up to an hour on Android 12+; 10 minutes is the shortest
    // window an inexact alarm gets.
    runCatching { setWindow(type, at, WINDOW_MILLIS, operation) }
}
