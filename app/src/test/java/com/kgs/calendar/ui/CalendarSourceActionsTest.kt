package com.kgs.calendar.ui

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.kgs.calendar.data.RepositoryHarness
import com.kgs.calendar.data.settings.SettingsStore
import com.kgs.calendar.domain.model.SourceType
import com.kgs.calendar.domain.source.ReadOnlyFeedStatus
import com.kgs.calendar.domain.source.readOnlyFeedStatus
import com.kgs.calendar.sync.SourceCalendarMutationCoordinator
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CalendarSourceActionsTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val harness = RepositoryHarness()
    private val dataStoreScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val transient = CalendarTransientState()

    @After
    fun tearDown() = runBlocking {
        dataStoreScope.coroutineContext.job.cancelAndJoin()
        harness.close()
    }

    @Test
    fun failedReadOnlySubscriptionStaysAsSourceWithoutDataYet() = runTest {
        val feedPath = "/feeds/login.ics"
        harness.server.setFeed(feedPath, "<!DOCTYPE html><html><body>Login</body></html>", contentType = "text/html")

        coroutineScope { actions(this).addReadOnlyCalendar(harness.server.url(feedPath)) }

        // The source is saved even if the feed has no data. Problems shows the reason.
        assertEquals("string-read_only_added_no_data", transient.message.value)
        val account = harness.database.accountDao().getAll().single { it.sourceType == SourceType.ReadOnlyUrl }
        assertTrue(account.syncError!!.endsWith("URL returned a web page instead of an iCalendar feed."))
        val collection = harness.database.collectionDao().forAccount(account.id).single()
        assertEquals(ReadOnlyFeedStatus.NoDataYet, readOnlyFeedStatus(account, collection))
    }

    @Test
    fun deletedLocalCalendarStaysGoneUntilItIsAddedAgain() = runTest {
        harness.repository.ensureLocalCalendar()
        val localHref = harness.database.collectionDao().forAccount(UiLocalAccountId).single().href

        // Each action launches work in its supplied scope. Join that work before
        // reading either store so a new collector cannot race a write in progress.
        coroutineScope { actions(this).deleteLocalCalendar() }
        assertTrue(settingsStore.localCalendarRemoved.first())
        assertNull(harness.database.accountDao().get(UiLocalAccountId))
        assertNull(harness.database.collectionDao().get(localHref))

        coroutineScope { actions(this).addLocalCalendar() }
        assertFalse(settingsStore.localCalendarRemoved.first())
        assertEquals(UiLocalAccountId, harness.database.collectionDao().get(localHref)!!.accountId)
    }

    private val settingsStore by lazy {
        SettingsStore(
            PreferenceDataStoreFactory.create(scope = dataStoreScope) {
                File(tempFolder.root, "settings.preferences_pb")
            },
        )
    }

    private fun actions(scope: CoroutineScope) = CalendarSourceActions(
        scope = scope,
        repository = harness.repository,
        settingsStore = settingsStore,
        sourceCalendarMutationCoordinator = SourceCalendarMutationCoordinator(
            includeDisabledProviderCalendars = { false },
            fullRefresh = {},
            reconcileLocalState = {},
        ),
        reminderRescheduler = ReminderRescheduler {},
        appLifecycleSignals = object : AppLifecycleSignals {
            override val processForegroundedAt = emptyFlow<Long>()

            override fun registerAndroidCalendarObserverIfPermitted() = Unit
        },
        strings = UiStrings { "string-$it" },
        transient = transient,
    )
}
