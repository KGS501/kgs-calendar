package com.kgs.calendar.widget.update

import android.app.AlarmManager
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.os.SystemClock
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.kgs.calendar.data.RepositoryHarness
import com.kgs.calendar.data.TEST_ZONE
import com.kgs.calendar.data.settings.SettingsStore
import com.kgs.calendar.widget.KgsWidgetKind
import com.kgs.calendar.widget.WidgetDependencies
import com.kgs.calendar.widget.model.MonthCommand
import com.kgs.calendar.widget.providerClass
import com.kgs.calendar.widget.update.WidgetReturnToToday.Companion.QUIET_MILLIS
import java.io.File
import java.time.Duration
import java.util.TimeZone
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowSystemClock

@RunWith(RobolectricTestRunner::class)
class WidgetReturnToTodayTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var harness: RepositoryHarness
    private lateinit var dataStoreScope: CoroutineScope
    private lateinit var widgets: WidgetDependencies
    private val context: Context get() = harness.context
    private val alarms get() = shadowOf(context.getSystemService(AlarmManager::class.java))
    private val defaultTimeZone = TimeZone.getDefault()

    private val month = WidgetTarget(KgsWidgetKind.Month, 1)
    private val multi = WidgetTarget(KgsWidgetKind.Multi, 2)
    private val day = WidgetTarget(KgsWidgetKind.Day, 3)
    private val untouched = WidgetTarget(KgsWidgetKind.Month, 4)

    @Before
    fun setUp() {
        TimeZone.setDefault(TimeZone.getTimeZone(TEST_ZONE.id))
        harness = RepositoryHarness()
        dataStoreScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        widgets = dependencies("settings")
        val manager = shadowOf(AppWidgetManager.getInstance(context))
        for (target in listOf(month, multi, day, untouched)) {
            manager.addBoundWidget(target.id, AppWidgetProviderInfo().apply { provider = ComponentName(context, target.kind.providerClass) })
        }
    }

    private fun dependencies(name: String) = WidgetDependencies(
        context,
        SettingsStore(PreferenceDataStoreFactory.create(scope = dataStoreScope) { File(tempFolder.root, "$name.preferences_pb") }),
        harness.components.queries,
    )

    @After
    fun tearDown() {
        dataStoreScope.cancel()
        harness.close()
        TimeZone.setDefault(defaultTimeZone)
    }

    /** As the widget providers do it: change, then tell. */
    private fun tap(change: () -> Unit) = runBlocking {
        val done = CompletableDeferred<Unit>()
        widgets.scheduler.navigation.submit {
            change()
            widgets.returnToToday.onTap()
            done.complete(Unit)
        }
        done.await()
    }

    private fun pageAway() {
        tap { widgets.state.month.apply(month.id, MonthCommand.Next) }
        tap { widgets.state.month.apply(multi.id, MonthCommand.Previous) }
        tap { widgets.state.day.offset(day.id, 2) }
        assertEquals(setOf(month.id, multi.id) to setOf(day.id), away())
    }

    private fun away(of: WidgetDependencies = widgets) = of.state.month.away() to of.state.day.away()

    private val nobody = emptySet<Int>() to emptySet<Int>()

    private fun pass(millis: Long) = ShadowSystemClock.advanceBy(Duration.ofMillis(millis))

    private fun screenReceivers(): List<BroadcastReceiver> = shadowOf(context.applicationContext as android.app.Application)
        .registeredReceivers.filter { it.intentFilter.hasAction(Intent.ACTION_SCREEN_OFF) }.map { it.broadcastReceiver }

    @Test
    fun openingTheAppTakesEveryPagedWidgetBackAtOnce() = runBlocking {
        pageAway()
        val revision = widgets.state.month.revision(month.id)

        assertEquals(listOf(month, multi, day), widgets.returnToToday.reset(evenWhilePaging = true))

        assertEquals(nobody, away())
        assertEquals("an older render must not win", revision + 1, widgets.state.month.revision(month.id))
        assertEquals(0L, widgets.state.month.revision(untouched.id))
        assertTrue("the hours start at the current time again", widgets.state.day.startsAtTop(day.id))
        assertNull(alarms.peekNextScheduledAlarm())
        assertEquals(emptyList<BroadcastReceiver>(), screenReceivers())
    }

    @Test
    fun theAlarmComesOnceNobodyPagesAnyMoreAndWakesNothing() = runBlocking {
        pageAway()
        val alarm = requireNotNull(alarms.peekNextScheduledAlarm())
        assertEquals(AlarmManager.ELAPSED_REALTIME, alarm.type)
        assertEquals(SystemClock.elapsedRealtime() + QUIET_MILLIS, alarm.triggerAtMs)
        assertEquals(WidgetReturnToToday.ACTION_RETURN_TO_TODAY, shadowOf(alarm.operation).savedIntent.action)

        pass(QUIET_MILLIS)
        widgets.returnToToday.now()
        assertEquals(nobody, away())
        assertNull(alarms.peekNextScheduledAlarm())
    }

    @Test
    fun nothingJumpsWhileSomeoneIsPaging() = runBlocking {
        pageAway()
        pass(QUIET_MILLIS - 1_000)
        tap { widgets.state.month.apply(month.id, MonthCommand.Next) }
        assertEquals("the time starts again", SystemClock.elapsedRealtime() + QUIET_MILLIS, alarms.peekNextScheduledAlarm()?.triggerAtMs)
        val paged = away() to widgets.state.month.snapshot(month.id)

        pass(1_000)
        widgets.returnToToday.now()
        // The day rollover in between, too.
        assertEquals(emptyList<WidgetTarget>(), widgets.returnToToday.reset())
        assertEquals(paged, away() to widgets.state.month.snapshot(month.id))
        assertTrue("it still comes later", alarms.peekNextScheduledAlarm() != null)

        pass(QUIET_MILLIS)
        widgets.returnToToday.now()
        assertEquals(nobody, away())
    }

    @Test
    fun turningTheScreenOffTakesThemBackButALateReportOfItDoesNot() = runBlocking {
        pageAway()
        val receiver = screenReceivers().single()
        val power = shadowOf(context.getSystemService(PowerManager::class.java))

        power.turnScreenOn(true)
        receiver.onReceive(context, Intent(Intent.ACTION_SCREEN_OFF))
        delay(200)
        assertFalse(away() == nobody)

        power.turnScreenOn(false)
        receiver.onReceive(context, Intent(Intent.ACTION_SCREEN_OFF))
        withTimeout(10_000) { while (away() != nobody || screenReceivers().isNotEmpty()) delay(10) }
    }

    @Test
    fun aProcessThatEndedStillTakesThemBack() = runBlocking {
        pageAway()
        val restarted = dependencies("restarted")
        restarted.returnToToday.onProcessStart()
        assertEquals(2, screenReceivers().size)
        // The alarm that was set before the process ended.
        restarted.returnToToday.now()
        assertEquals(nobody, away(restarted))
    }

    @Test
    fun nothingWaitsWhileEveryWidgetShowsToday() = runBlocking {
        widgets.returnToToday.onProcessStart()
        tap { widgets.state.month.apply(month.id, MonthCommand.Today) }
        tap {}
        assertNull(alarms.peekNextScheduledAlarm())

        tap { widgets.state.month.apply(month.id, MonthCommand.Next) }
        assertEquals(1, screenReceivers().size)
        tap { widgets.state.month.apply(month.id, MonthCommand.Previous) }
        assertNull(alarms.peekNextScheduledAlarm())
        assertEquals(emptyList<BroadcastReceiver>(), screenReceivers())

        val revision = widgets.state.month.revision(month.id)
        widgets.returnToToday.now(evenWhilePaging = true)
        assertEquals(revision, widgets.state.month.revision(month.id))
    }

    @Test
    fun aRemovedWidgetIsNotWaitedFor() = runBlocking {
        tap { widgets.state.month.apply(month.id, MonthCommand.Next) }
        widgets.state.month.clear(month.id)
        widgets.returnToToday.now()
        assertNull(alarms.peekNextScheduledAlarm())
        assertEquals(emptyList<BroadcastReceiver>(), screenReceivers())
    }
}
