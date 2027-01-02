package com.kgs.calendar.reminder

import com.kgs.calendar.time.*
import kotlinx.datetime.*
import java.util.Locale
import com.kgs.calendar.ui.time.dayMonthFormatter
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.os.Build
import android.text.Html
import com.kgs.calendar.KgsCalendarApplication
import com.kgs.calendar.R
import com.kgs.calendar.data.ical.RecurrenceOverrideCodec
import com.kgs.calendar.data.local.entity.EventEntity
import com.kgs.calendar.data.local.entity.TaskEntity
import com.kgs.calendar.domain.event.remindsUser
import com.kgs.calendar.domain.model.CalendarOccurrenceId
import com.kgs.calendar.domain.model.isSupportedReminderOffset
import com.kgs.calendar.domain.task.isOpen
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import com.kgs.calendar.time.ZoneId
import com.kgs.calendar.time.DateTimeFormatter

/**
 * Schedules local notifications for event/task reminders via AlarmManager.
 *
 * Strategy: on each call we cancel everything we previously scheduled (request codes are
 * persisted) and re-schedule all reminders that fall within the next [WINDOW_DAYS] days.
 * This keeps things consistent after edits/sync without needing to diff individual alarms.
 */
object ReminderScheduler {
    const val CHANNEL_ID = "kgs_reminders"
    private const val PREFS = "kgs_reminder_alarms"
    private const val KEY_CODES = "scheduled_codes"
    private const val KEY_ACTIVE_TASK_CODES_PREFIX = "active_task_codes:"
    private const val WINDOW_DAYS = 21L
    internal const val MAX_SCHEDULED_ALARMS = 200
    private const val MAX_SNOOZED_ALARMS = 50
    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    private val rescheduleMutex = Mutex()

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                manager.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        context.getString(R.string.reminder_channel_name),
                        NotificationManager.IMPORTANCE_HIGH,
                    ).apply { description = context.getString(R.string.reminder_channel_description) },
                )
            }
        }
    }

    /**
     * Reschedules all reminders. Safe to call repeatedly (e.g. after every sync); concurrent
     * callers are serialized so their cancel/replace passes cannot interleave.
     */
    suspend fun reschedule(context: Context) = rescheduleMutex.withLock {
        rescheduleLocked(context)
    }

    private suspend fun rescheduleLocked(context: Context) {
        ensureChannel(context)
        val graph = KgsCalendarApplication.graph(context)
        val queries = graph.calendarQueries
        // Hidden calendars, and hidden events or tasks of a calendar, never notify.
        val visibility = graph.settingsStore.collectionVisibility.first()
        val (events, tasks) = queries.reminderCandidates(visibility)
        // What was finished or removed elsewhere since its notification came up takes it down now.
        graph.reminderRegistry.dismissEnded { queries.isReminderDeliverable(it, visibility) }
        val now = nowMillis()
        val windowEnd = now + WINDOW_DAYS * 24 * 60 * 60 * 1000
        // Recent occurrences are planned too, to catch up reminders whose alarm never went off.
        val planFrom = now - MissedReminders.GRACE_MILLIS
        val ownAddresses = queries.ownAddressesByCollection()
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        cancelLegacySchedules(context, alarmManager)
        val planner = ReminderPlanner()
        val plans = mutableListOf<ReminderAlarmPlan>()

        events.forEach { master ->
            // Any single occurrence can have reminders of its own, or none.
            val allOffsets = master.remindersCsv.minutes() +
                RecurrenceOverrideCodec.decodeEvents(master.recurrenceOverridesJson).flatMap { it.remindersCsv.minutes() }
            if (allOffsets.isEmpty()) return@forEach
            val addresses = ownAddresses[master.collectionHref].orEmpty()
            queries.expandEventReminderOccurrences(master, planFrom, windowEnd + allOffsets.leadMillis()).forEach { occurrence ->
                val event = occurrence.item
                val offsets = event.remindersCsv.minutes()
                // Cancelled events and invitations the user declined stay quiet.
                if (offsets.isEmpty() || !event.remindsUser(addresses)) return@forEach
                val reminderOccurrence = ReminderOccurrence(
                    occurrenceId = occurrence.occurrenceId,
                    startAtMillis = event.startsAtMillis,
                    endAtMillis = event.endsAtMillis,
                    defaultAnchorAtMillis = event.startsAtMillis,
                    title = event.title.truncateNotificationText(MAX_REMINDER_TITLE_CHARS),
                    body = null,
                    notifyUntilMillis = event.endsAtMillis,
                    repeats = master.repeats(),
                )
                plans += planner.plan(reminderOccurrence, offsets).map { plan ->
                    plan.copy(body = eventNotificationBody(event, plan.triggerAtMillis))
                }
            }
        }

        tasks.forEach { master ->
            val allOffsets = master.remindersCsv.minutes() +
                RecurrenceOverrideCodec.decodeTasks(master.recurrenceOverridesJson).flatMap { it.remindersCsv.minutes() }
            if (allOffsets.isEmpty()) return@forEach
            queries.expandTaskReminderOccurrences(master, planFrom, windowEnd + allOffsets.leadMillis()).forEach { occurrence ->
                val task = occurrence.item
                val offsets = task.remindersCsv.minutes()
                // The list keeps finished occurrences for the calendar; they don't remind anyone.
                if (offsets.isEmpty() || !task.isOpen()) return@forEach
                val reminderOccurrence = ReminderOccurrence(
                    occurrenceId = occurrence.occurrenceId,
                    startAtMillis = task.startAtMillis,
                    endAtMillis = task.dueAtMillis,
                    defaultAnchorAtMillis = task.dueAtMillis ?: task.startAtMillis,
                    title = (task.title.takeIf { it.isNotBlank() } ?: context.getString(R.string.untitled_task))
                        .truncateNotificationText(MAX_REMINDER_TITLE_CHARS),
                    body = null,
                    repeats = master.repeats(),
                )
                plans += planner.plan(reminderOccurrence, offsets).map { plan ->
                    plan.copy(body = taskNotificationBody(task, plan.triggerAtMillis))
                }
            }
        }

        val registry = graph.reminderRegistry
        val delivered = registry.deliveredCodes()
        val missedPlans = if (delivered == null) {
            // First run with tracking: what is already due counts as shown, rather than notifying it all again.
            registry.markDelivered(plans.filter { it.triggerAtMillis < now }.map { it.alarmRequestCode }, now)
            emptyList()
        } else {
            MissedReminders.select(plans, delivered, now).distinctBy { it.alarmRequestCode }
        }
        val activePlans = plans
            .filter { it.triggerAtMillis in now..windowEnd }
            .distinctBy { it.alarmRequestCode }
            .filterNot { plan -> missedPlans.any { it.alarmRequestCode == plan.alarmRequestCode } }
        val capped = selectCappedReminderPlans(
            missedPlans = missedPlans,
            activePlans = activePlans,
            maxAlarms = MAX_SCHEDULED_ALARMS,
        )
        registry.replaceAllScheduled(
            (capped.active + capped.missed).map { ScheduledReminderRecord(it.alarmRequestCode, it.occurrenceId, it.notificationKey) },
        )
        capped.active.forEach { plan ->
            runCatching {
                scheduleExactCompat(alarmManager, plan.triggerAtMillis, ReminderIntents.alarmPendingIntent(context, plan))
            }
        }
        // Missed reminders are shown now; the receiver records them as shown.
        capped.missed.forEach { plan ->
            runCatching {
                scheduleExactCompat(alarmManager, now, ReminderIntents.alarmPendingIntent(context, plan))
            }
        }
        // Snoozed reminders are set again, e.g. after a restart cleared their alarms.
        registry.pendingSnoozed(now)
            .sortedBy { it.triggerAtMillis }
            .take(MAX_SNOOZED_ALARMS)
            .forEach { record ->
                val occurrence = record.occurrenceId()
                if (occurrence != null && !queries.isReminderDeliverable(occurrence, visibility)) {
                    registry.cancelSnoozed(record.alarmRequestCode)
                } else {
                    runCatching {
                        scheduleExactCompat(alarmManager, maxOf(record.triggerAtMillis, now), ReminderIntents.snoozedAlarmPendingIntent(context, record))
                    }
                }
            }
    }

    fun scheduleSnoozed(context: Context, record: SnoozedReminder) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        runCatching {
            scheduleExactCompat(alarmManager, record.triggerAtMillis, ReminderIntents.snoozedAlarmPendingIntent(context, record))
        }
    }

    /**
     * Last check before a due alarm posts its notification: false when the item is gone, finished
     * or cancelled, or its calendar was hidden or deactivated, since the alarm was planned.
     */
    suspend fun isStillVisible(context: Context, occurrenceId: CalendarOccurrenceId): Boolean {
        val graph = KgsCalendarApplication.graph(context)
        val visibility = graph.settingsStore.collectionVisibility.first()
        return graph.calendarQueries.isReminderDeliverable(occurrenceId, visibility)
    }

    /**
     * How far past the alarm window occurrences must be expanded: a reminder [offset] minutes before
     * an occurrence after the window can still be due inside it (offsets go up to 30 days).
     */
    private fun List<Int>.leadMillis(): Long = (maxOrNull() ?: 0).coerceAtLeast(0) * 60_000L

    private fun String?.minutes(): List<Int> =
        this?.split(',')?.mapNotNull { it.trim().toIntOrNull() }?.filter { it.isSupportedReminderOffset() }.orEmpty()

    private fun cancelLegacySchedules(context: Context, alarmManager: AlarmManager) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val codes = prefs.getStringSet(KEY_CODES, emptySet()).orEmpty().mapNotNull(String::toIntOrNull)
        codes.forEach { code ->
            PendingIntent.getBroadcast(
                context,
                code,
                android.content.Intent(context, ReminderReceiver::class.java),
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
            )?.let(alarmManager::cancel)
        }
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        prefs.all
            .filterKeys { it.startsWith(KEY_ACTIVE_TASK_CODES_PREFIX) }
            .values
            .filterIsInstance<Set<*>>()
            .flatMap { it.mapNotNull { value -> value.toString().toIntOrNull() } }
            .forEach { notificationId -> notificationManager.cancel(notificationId) }
        prefs.edit().clear().apply()
    }

    private fun scheduleExactCompat(alarmManager: AlarmManager, triggerAt: Long, pi: PendingIntent) {
        val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager.canScheduleExactAlarms()
        } else {
            true
        }
        runCatching {
            if (canExact) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            } else {
                alarmManager.setWindow(AlarmManager.RTC_WAKEUP, triggerAt, 60_000L, pi)
            }
        }.onFailure {
            // Exact alarm permission may be revoked at runtime — fall back to inexact.
            runCatching { alarmManager.setWindow(AlarmManager.RTC_WAKEUP, triggerAt, 60_000L, pi) }
        }
    }

    private fun eventNotificationBody(event: EventEntity, triggerAt: Long): String? {
        val start = event.startsAtMillis.localDateTime()
        val end = event.endsAtMillis.localDateTime()
        val date = start.toLocalDate().takeUnless { triggerAt.isSameLocalDate(it) }?.format(dayMonthFormatter(Locale.getDefault(), weekday = "EEE"))
        val time = if (event.allDay) null else "${start.format(timeFormatter)} - ${end.format(timeFormatter)}"
        return notificationBody(listOfNotNull(date, time).joinToString(" | "), event.description.reminderNotificationText())
    }

    private fun taskNotificationBody(task: TaskEntity, triggerAt: Long): String? {
        val start = task.startAtMillis?.localDateTime()
        val due = task.dueAtMillis?.localDateTime()
        val taskDate = start?.toLocalDate() ?: due?.toLocalDate()
        val date = taskDate?.takeUnless { triggerAt.isSameLocalDate(it) }?.format(dayMonthFormatter(Locale.getDefault(), weekday = "EEE"))
        val time = when {
            start != null && task.startHasTime && due != null && task.dueHasTime ->
                "${start.format(timeFormatter)} - ${due.format(timeFormatter)}"
            start != null && task.startHasTime -> start.format(timeFormatter)
            due != null && task.dueHasTime -> due.format(timeFormatter)
            else -> null
        }
        return notificationBody(listOfNotNull(date, time).joinToString(" | "), task.notes.reminderNotificationText())
    }

    private fun notificationBody(schedule: String, notes: String?): String? =
        listOf(schedule, notes.orEmpty())
            .filter { it.isNotBlank() }
            .joinToString("\n")
            .takeIf { it.isNotBlank() }
            ?.truncateNotificationText(MAX_REMINDER_BODY_CHARS)

    private fun Long.localDateTime() =
        Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault()).toLocalDateTime()

    private fun Long.isSameLocalDate(date: LocalDate): Boolean =
        Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault()).toLocalDate() == date
}

internal data class CappedReminderPlans(
    val missed: List<ReminderAlarmPlan>,
    val active: List<ReminderAlarmPlan>,
)

/**
 * Selects at most [maxAlarms] soonest reminder plans so AlarmManager never hits Android's 500-alarm per-UID cap.
 */
internal fun selectCappedReminderPlans(
    missedPlans: List<ReminderAlarmPlan>,
    activePlans: List<ReminderAlarmPlan>,
    maxAlarms: Int = ReminderScheduler.MAX_SCHEDULED_ALARMS,
): CappedReminderPlans {
    val limit = maxAlarms.coerceAtLeast(0)
    val cappedMissed = missedPlans
        .distinctBy { it.alarmRequestCode }
        .sortedBy { it.triggerAtMillis }
        .take(limit)
    val missedCodes = cappedMissed.mapTo(mutableSetOf()) { it.alarmRequestCode }
    val remaining = (limit - cappedMissed.size).coerceAtLeast(0)
    val cappedActive = activePlans
        .distinctBy { it.alarmRequestCode }
        .filterNot { it.alarmRequestCode in missedCodes }
        .sortedBy { it.triggerAtMillis }
        .take(remaining)
    return CappedReminderPlans(missed = cappedMissed, active = cappedActive)
}

/** Plain text of event/task notes for a notification; HTML (also as a data URL) is flattened. */
internal fun String?.reminderNotificationText(): String? {
    val raw = this?.trim()?.takeIf { it.isNotBlank() } ?: return null
    val boundedRaw = raw.take(MAX_RAW_REMINDER_NOTE_CHARS)
    val htmlPayload = when {
        boundedRaw.startsWith("data:text/html", ignoreCase = true) && "," in boundedRaw -> boundedRaw.substringAfter(',')
        boundedRaw.startsWith("text/html,", ignoreCase = true) -> boundedRaw.substringAfter(',')
        else -> null
    }
    // Only a data-URL payload is percent-encoded; plain notes keep their "+" and "%" characters.
    val decoded = (
        htmlPayload
            ?.let { payload -> runCatching { java.net.URLDecoder.decode(payload, Charsets.UTF_8.name()) }.getOrDefault(payload) }
            ?: boundedRaw
        ).take(MAX_RAW_REMINDER_NOTE_CHARS)
    val plain = if ('<' in decoded && '>' in decoded) {
        Html.fromHtml(decoded, Html.FROM_HTML_MODE_LEGACY).toString()
    } else {
        decoded
    }
    return plain
        .replace(Regex("[\\t\\x0B\\f\\r]+"), " ")
        .replace(Regex("\\n{3,}"), "\n\n")
        .trim()
        .takeIf { it.isNotBlank() }
        ?.truncateNotificationText(MAX_REMINDER_BODY_CHARS)
}

private fun String.truncateNotificationText(maxChars: Int): String {
    if (length <= maxChars) return this
    var end = (maxChars - 1).coerceAtLeast(0)
    if (end > 0 && this[end - 1].isHighSurrogate()) end--
    return substring(0, end).trimEnd() + "…"
}
