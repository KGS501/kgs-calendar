package com.kgs.calendar.security

import android.app.Application
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ApplicationProvider
import com.kgs.calendar.data.settings.SettingsStore
import com.kgs.calendar.data.settings.inSafeRange
import com.kgs.calendar.domain.model.CalendarOccurrenceId
import com.kgs.calendar.importing.icsAttachmentUri
import com.kgs.calendar.importing.isAllowedExternalFileUri
import com.kgs.calendar.importing.readIcsAttachment
import com.kgs.calendar.navigation.CalendarLaunchAction
import com.kgs.calendar.navigation.CalendarLaunchResolver
import com.kgs.calendar.navigation.CalendarLaunchTarget
import com.kgs.calendar.readBoundedBytes
import com.kgs.calendar.reminder.MAX_REMINDER_BODY_CHARS
import com.kgs.calendar.reminder.ReminderAlarmPlan
import com.kgs.calendar.reminder.ReminderNotificationKey
import com.kgs.calendar.reminder.ReminderScheduler
import com.kgs.calendar.reminder.reminderNotificationText
import com.kgs.calendar.reminder.selectCappedReminderPlans
import com.kgs.calendar.time.now
import com.kgs.calendar.ui.platform.openMapQuery
import com.kgs.calendar.ui.platform.openUrl
import com.kgs.calendar.ui.platform.tryOpenUrl
import com.kgs.calendar.widget.EXTRA_WIDGET_KIND
import com.kgs.calendar.widget.KgsAgendaWidgetProvider
import com.kgs.calendar.widget.KgsDayWidgetProvider
import com.kgs.calendar.widget.KgsMonthWidgetProvider
import com.kgs.calendar.widget.KgsTasksWidgetProvider
import com.kgs.calendar.widget.KgsWidgetActionReceiver
import com.kgs.calendar.widget.KgsWidgetKind
import com.kgs.calendar.widget.KgsWidgetProvider
import com.kgs.calendar.widget.data.MAX_WIDGET_TEXT_CHARS
import com.kgs.calendar.widget.data.truncateForWidget
import com.kgs.calendar.widget.render.WidgetPendingIntents
import com.kgs.calendar.widget.render.allDayTogglePendingIntent
import com.kgs.calendar.widget.resolveWidgetNavigationAction
import com.kgs.calendar.widget.state.WidgetStateStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream

@RunWith(RobolectricTestRunner::class)
class AndroidSecurityHardeningTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val storeScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val app: Application
        get() = ApplicationProvider.getApplicationContext()

    @After
    fun tearDown() {
        storeScope.cancel()
        app.getSharedPreferences("kgs_widget_state", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun androidOpenUrlAllowsOnlyHttpAndHttpsWhileMapQueriesStillUseGeo() = runBlocking {
        val launched = mutableListOf<Intent>()
        val recorder = object : ContextWrapper(app) {
            override fun startActivity(intent: Intent) {
                launched += intent
            }
        }

        val blocked = listOf(
            "file:///etc/passwd",
            "content://com.kgs.calendar.widget.images/day_1/test.png",
            "intent:#Intent;action=android.intent.action.MAIN;end",
            "tel:+4912345678",
            "javascript:alert(1)",
            "geo:52.52,13.405",
            "https://",
            "   ",
        )
        for (url in blocked) {
            assertFalse("Expected $url to be rejected by tryOpenUrl", recorder.tryOpenUrl(url))
            recorder.openUrl(url)
        }
        assertTrue("Blocked URLs must not start activities, got $launched", launched.isEmpty())

        assertTrue(recorder.tryOpenUrl("https://example.com/calendar"))
        recorder.openUrl("http://localhost:8080/dav")
        assertEquals(
            listOf("https://example.com/calendar", "http://localhost:8080/dav"),
            launched.map { it.dataString },
        )

        launched.clear()
        recorder.openMapQuery("Berlin")
        assertEquals(1, launched.size)
        assertEquals("geo", launched.single().data?.scheme)
    }

    @Test
    fun icsAttachmentRejectsAppPrivatePathsAndTraversal() {
        app.filesDir.mkdirs()
        val privatePrefsDir = File(app.filesDir.parentFile, "shared_prefs").apply { mkdirs() }
        val privateFile = File(privatePrefsDir, "kgs_secure_credentials.xml").apply {
            writeText("<map/>")
        }
        val traversalUri = Uri.parse(
            "file://${app.filesDir.absolutePath}/../shared_prefs/${privateFile.name}",
        )
        val externalFile = File.createTempFile("kgs-security-external", ".ics").apply {
            writeText("BEGIN:VCALENDAR")
        }
        try {
            assertFalse(isAllowedExternalFileUri(app, Uri.fromFile(privateFile)))
            assertFalse(isAllowedExternalFileUri(app, traversalUri))
            assertNull(Intent(Intent.ACTION_VIEW, Uri.fromFile(privateFile)).icsAttachmentUri(app))
            assertNull(Intent(Intent.ACTION_VIEW, traversalUri).icsAttachmentUri(app))

            val rejected = runCatching { app.readIcsAttachment(Uri.fromFile(privateFile)) }.isFailure
            assertTrue("Expected reading private file URI to fail", rejected)

            val externalUri = Uri.fromFile(externalFile)
            assertTrue(isAllowedExternalFileUri(app, externalUri))
            assertEquals("BEGIN:VCALENDAR", app.readIcsAttachment(externalUri))
        } finally {
            privateFile.delete()
            externalFile.delete()
        }
    }

    @Test
    fun settingsStoreRejectsCorruptedOrOutOfRangeDates() = runBlocking {
        val dataStore = PreferenceDataStoreFactory.create(scope = storeScope) {
            File(folder.root, "settings-dates.preferences_pb")
        }
        dataStore.edit { it[stringPreferencesKey("selected_date")] = "+999999999-12-31" }
        val store = SettingsStore(dataStore)
        val before = LocalDate.now()
        val loaded = store.selectedDate.first()
        assertNotNull(loaded.inSafeRange())
        assertTrue(loaded == before || loaded == LocalDate.now())

        val validDate = LocalDate(2026, 7, 9)
        store.setSelectedDate(validDate)
        assertEquals(validDate, store.selectedDate.first())

        store.setSelectedDate(LocalDate(9999, 12, 31))
        assertEquals(validDate, store.selectedDate.first())
    }

    @Test
    fun launchResolverRejectsExtremeRecurrenceTimestampsWithoutOverflow() = runTest {
        var expanded = false
        val resolver = CalendarLaunchResolver(
            eventByResource = { null },
            taskByResource = { null },
            expandEvents = { _, _, _ ->
                expanded = true
                emptyList()
            },
            expandTasks = { _, _, _ ->
                expanded = true
                emptyList()
            },
            zoneId = TimeZone.UTC,
        )
        for (extreme in listOf(Long.MAX_VALUE, Long.MIN_VALUE, Long.MAX_VALUE - 500L, Long.MIN_VALUE + 500L)) {
            assertNull(
                resolver.resolve(
                    CalendarLaunchTarget(
                        action = CalendarLaunchAction.OpenOccurrence,
                        occurrence = CalendarOccurrenceId.Event("events/1.ics", extreme),
                    ),
                ),
            )
            assertNull(
                resolver.resolve(
                    CalendarLaunchTarget(
                        action = CalendarLaunchAction.OpenOccurrence,
                        occurrence = CalendarOccurrenceId.Task("tasks/1.ics", extreme),
                    ),
                ),
            )
        }
        assertFalse(expanded)
    }

    @Test
    fun reminderAlarmCapPrioritizesSoonestAndNeverExceedsQuota() {
        fun plan(code: Int, triggerAt: Long) = ReminderAlarmPlan(
            occurrenceId = CalendarOccurrenceId.Event("events/$code.ics", triggerAt),
            triggerAtMillis = triggerAt,
            reminderOffsetMinutes = 0,
            alarmRequestCode = code,
            notificationKey = ReminderNotificationKey("event:$code", code),
            title = "Event $code",
            body = "Body $code",
        )

        val missed = (0 until 120).map { idx -> plan(idx, 1_000_000L - idx * 1_000L) }
        val active = (120 until 450).map { idx -> plan(idx, 2_000_000L + (450 - idx) * 1_000L) }
        val capped = selectCappedReminderPlans(missedPlans = missed, activePlans = active)

        assertEquals(ReminderScheduler.MAX_SCHEDULED_ALARMS, capped.missed.size + capped.active.size)
        assertEquals(120, capped.missed.size)
        assertEquals(80, capped.active.size)
        assertEquals(capped.missed.sortedBy { it.triggerAtMillis }, capped.missed)
        assertEquals(capped.active.sortedBy { it.triggerAtMillis }, capped.active)
        assertEquals(active.minOf { it.triggerAtMillis }, capped.active.first().triggerAtMillis)
        assertTrue(capped.active.last().triggerAtMillis < active.maxOf { it.triggerAtMillis })

        val truncated = ("<b>" + "Long note ".repeat(20_000) + "</b>").reminderNotificationText()
        assertNotNull(truncated)
        assertTrue(truncated!!.length <= MAX_REMINDER_BODY_CHARS)
    }

    @Test
    fun internalWidgetActionsRouteToNonExportedReceiverAndAreIgnoredByExportedProviders() {
        val receiverInfo = app.packageManager.getReceiverInfo(
            ComponentName(app, KgsWidgetActionReceiver::class.java),
            0,
        )
        assertFalse("KgsWidgetActionReceiver must not be exported", receiverInfo.exported)

        val intents = WidgetPendingIntents(app)
        val pendingIntents = listOf(
            intents.monthNavigationPendingIntent(11, previous = true, weeks = null, targetKind = KgsWidgetKind.Month) to KgsWidgetKind.Month,
            intents.monthNavigationPendingIntent(12, previous = false, weeks = 2, targetKind = KgsWidgetKind.Multi) to KgsWidgetKind.Multi,
            intents.monthTodayPendingIntent(13, targetKind = KgsWidgetKind.Month) to KgsWidgetKind.Month,
            intents.dayNavigationPendingIntent(14, previous = true) to KgsWidgetKind.Day,
            intents.dayTodayPendingIntent(15) to KgsWidgetKind.Day,
            allDayTogglePendingIntent(app, 16) to KgsWidgetKind.Day,
            intents.tasksSortPendingIntent(17) to KgsWidgetKind.Tasks,
            intents.refreshPendingIntent(KgsWidgetKind.Agenda, 18) to KgsWidgetKind.Agenda,
        )
        for ((pending, expectedKind) in pendingIntents) {
            val saved = shadowOf(pending).savedIntent
            assertEquals(KgsWidgetActionReceiver::class.java.name, saved.component?.className)
            assertEquals(expectedKind.name, saved.getStringExtra(EXTRA_WIDGET_KIND))
        }

        val state = WidgetStateStore(app)
        val fallbackDay = LocalDate(2030, 1, 1)
        KgsMonthWidgetProvider().onReceive(
            app,
            Intent(KgsWidgetProvider.ACTION_MONTH_NEXT).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 21),
        )
        assertNull(state.month.snapshot(21))

        KgsDayWidgetProvider().onReceive(
            app,
            Intent(KgsWidgetProvider.ACTION_DAY_NEXT).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 22),
        )
        KgsDayWidgetProvider().onReceive(
            app,
            Intent(KgsWidgetProvider.ACTION_DAY_TOGGLE_ALL_DAY).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 22),
        )
        assertEquals(fallbackDay, state.day.day(22, fallback = fallbackDay))
        assertFalse(state.day.isAllDayExpanded(22))

        KgsTasksWidgetProvider().onReceive(
            app,
            Intent(KgsWidgetProvider.ACTION_TASKS_SORT_NEXT).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 23),
        )
        KgsAgendaWidgetProvider().onReceive(
            app,
            Intent(KgsWidgetProvider.ACTION_REFRESH).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 24),
        )

        val monthNav = resolveWidgetNavigationAction(
            shadowOf(intents.monthNavigationPendingIntent(31, previous = false, weeks = null)).savedIntent,
        )
        assertNotNull(monthNav)
        assertEquals(KgsWidgetKind.Month, monthNav!!.kind)
        monthNav.apply(state)
        assertNotNull(state.month.snapshot(31))

        val allDayToggle = resolveWidgetNavigationAction(
            shadowOf(allDayTogglePendingIntent(app, 32)).savedIntent,
        )
        assertNotNull(allDayToggle)
        assertEquals(KgsWidgetKind.Day, allDayToggle!!.kind)
        allDayToggle.apply(state)
        assertTrue(state.day.isAllDayExpanded(32))
    }

    @Test
    fun widgetTextTruncationAndStreamingImageReadCapEnforceBounds() {
        val giant = "W".repeat(10_000).truncateForWidget()
        assertEquals(MAX_WIDGET_TEXT_CHARS, giant.length)
        assertTrue(giant.endsWith("…"))
        assertEquals("Normal title", "Normal title".truncateForWidget())

        val okBytes = ByteArray(1024) { (it % 127).toByte() }
        assertArrayEquals(okBytes, readBoundedBytes(ByteArrayInputStream(okBytes), maxBytes = 1024))

        var bytesRead = 0
        val endlessStream = object : InputStream() {
            override fun read(): Int {
                bytesRead++
                return 0x42
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                bytesRead += len
                b.fill(0x42, off, off + len)
                return len
            }
        }
        assertNull(readBoundedBytes(endlessStream, maxBytes = 1024))
        assertTrue("Streaming reader must abort immediately past cap, read $bytesRead bytes", bytesRead <= 1024 + 8 * 1024)
    }
}
