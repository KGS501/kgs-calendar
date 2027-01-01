package com.kgs.calendar.sync

import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.kgs.calendar.KgsCalendarApplication
import com.kgs.calendar.data.FakeCalDavServer
import com.kgs.calendar.data.SampleIcs
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.MockResponse
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Uses the real Application outbox observer, WorkManager and foreground lifecycle against local HTTP. */
@RunWith(AndroidJUnit4::class)
class AutomaticSyncInstrumentedTest {
    @Test fun intervalPreferenceAutomaticallyUpdatesTheScheduledJob() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<KgsCalendarApplication>()
        val store = app.appGraph.settingsStore
        val original = store.syncIntervalMinutes.first()
        try {
            store.setSyncIntervalMinutes(60)
            withTimeout(30_000) {
                while (WorkManager.getInstance(app).getWorkInfosForUniqueWork("kgs_periodic_sync").get()
                        .singleOrNull()?.periodicityInfo?.repeatIntervalMillis != 3_600_000L) delay(250)
            }
        } finally {
            store.setSyncIntervalMinutes(original)
        }
    }

    @Test fun uploadsRetryAndForegroundDownloadsRunWithoutManualSync() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<KgsCalendarApplication>()
        val graph = app.appGraph
        val prefs = app.getSharedPreferences("kgs_sync_worker", 0)
        val lastSyncKey = "last_sync_activity_at"
        val originalLastSync = prefs.getLong(lastSyncKey, 0L)
        val server = FakeCalDavServer(username = "sync-regression")
        server.start()
        var accountId: String? = null
        try {
            val href = server.putRemote(server.tasksHref, "task.ics", SampleIcs.task("auto-sync-regression", "Before"))
            val account = graph.repository.saveManualAccount(server.serverUrl, server.username, server.password)
            accountId = account.id
            graph.repository.syncNow()
            server.clearRequests()
            server.respondNext("PUT", href) { MockResponse().setResponseCode(503) }
            // Deliberately bypass all UI upload helpers: the committed outbox must schedule recovery itself.
            graph.repository.setTaskStatus(href, "COMPLETED")
            withTimeout(120_000) {
                while (server.requests("PUT").size < 2 || graph.database.pendingMutationDao().allForAccount(account.id).isNotEmpty()) delay(250)
            }
            assertTrue(server.stored(href)!!.ics.contains("STATUS:COMPLETED"))
            assertTrue(server.requests("PUT").size >= 2)

            // A previous or periodic sync can already have set the timestamp. Wait for
            // the foreground work started by this launch before changing the server.
            val workManager = WorkManager.getInstance(app)
            fun foregroundWork() = workManager.getWorkInfosForUniqueWork("kgs_foreground_sync").get()
            val previousIds = foregroundWork().map { it.id }.toSet()
            prefs.edit().remove(lastSyncKey).commit()
            // Exercise the real process lifecycle without the app's first-run prompts.
            ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
                scenario.onActivity { it.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
                withTimeout(120_000) {
                    while (foregroundWork().none { it.id !in previousIds && it.state == WorkInfo.State.SUCCEEDED }) {
                        delay(250)
                    }
                }
                assertEquals(Lifecycle.State.RESUMED, scenario.state)
                server.putRemote(server.tasksHref, "task.ics", SampleIcs.task("auto-sync-regression", "Changed on server"))
                // The worker records completion after the timer starts. Make the next
                // foreground tick eligible without waiting through an extra interval.
                prefs.edit().remove(lastSyncKey).commit()
                withTimeout(150_000) {
                    while (graph.database.taskDao().byResource(href)?.title != "Changed on server") delay(250)
                }
                assertEquals("Changed on server", graph.database.taskDao().byResource(href)!!.title)
            }
        } finally {
            if (originalLastSync == 0L) prefs.edit().remove(lastSyncKey).commit()
            else prefs.edit().putLong(lastSyncKey, originalLastSync).commit()
            accountId?.let { graph.repository.deleteAccount(it) }
            server.close()
        }
    }
}
