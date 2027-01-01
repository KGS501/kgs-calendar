package com.kgs.calendar.data

import com.kgs.calendar.time.*
import kotlinx.datetime.*
import com.kgs.calendar.domain.model.SourceType
import com.kgs.calendar.domain.model.SyncState
import com.kgs.calendar.domain.source.ReadOnlyFeedStatus
import com.kgs.calendar.domain.source.readOnlyFeedStatus
import kotlinx.datetime.LocalDate
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ReadOnlyCalendarRepositoryTest {
    private val harness = RepositoryHarness()
    private val repository = harness.repository
    private val server = harness.server
    private val feedPath = "/feeds/holidays.ics"

    @After
    fun tearDown() = harness.close()

    private fun feed(vararg events: Pair<String, String>) = SampleIcs.calendar(
        *events.flatMap { (uid, summary) ->
            listOf(
                "BEGIN:VEVENT",
                "UID:$uid",
                "DTSTAMP:20260901T000000Z",
                "DTSTART;VALUE=DATE:20261003",
                "DTEND;VALUE=DATE:20261004",
                "SUMMARY:$summary",
                "END:VEVENT",
            )
        }.toTypedArray(),
    )

    private suspend fun subscribe(): String {
        server.setFeed(feedPath, feed("unity-day" to "Unity Day", "harvest" to "Harvest festival"))
        val account = repository.addReadOnlyCalendar(server.url(feedPath), "Holidays")
        return "readonly-${account.id}"
    }

    @Test
    fun malformedRefreshKeepsTheWholeLastGoodSnapshotUntilAValidFeedArrives() = runTest {
        val href = subscribe()
        val valid = feed("unity-day" to "Changed")
        val invalidFeeds = listOf(
            valid.replace("END:VEVENT", ""),
            valid.replace("UID:unity-day", "SUMMARY:No UID"),
            valid.replace("END:VCALENDAR", "BEGIN:VEVENT\r\nUID:broken\r\nEND:VEVENT\r\nEND:VCALENDAR"),
            valid.replace("END:VEVENT", "END:VTODO"),
        )
        for (invalid in invalidFeeds) {
            server.setFeed(feedPath, invalid)
            runCatching { repository.syncNow() }
            assertEquals(setOf("Unity Day", "Harvest festival"), harness.eventsIn(href).map { it.title }.toSet())
        }
        server.setFeed(feedPath, feed())
        repository.syncNow()
        assertTrue(harness.eventsIn(href).isEmpty())
    }

    @Test
    fun refreshOnlyWritesWhatIsNewInTheFeed() = runTest {
        val href = subscribe()
        repository.syncNow()
        val tables = arrayOf("collections", "events", "tasks", "calendar_resources")
        assertEquals(0, harness.writesDuring(*tables) { repository.syncNow() })

        val harvest = harness.eventsIn(href).single { it.title == "Harvest festival" }
        harness.database.eventDao().upsert(harvest.copy(manualColor = 0xFF123456.toInt()))
        server.setFeed(feedPath, feed("unity-day" to "Unity Day", "harvest" to "Harvest fair"))
        // The event, and its text as it is kept for copies.
        assertEquals(2, harness.writesDuring("events", "tasks", "calendar_resources") { repository.syncNow() })
        val changed = harness.eventsIn(href).single { it.uid == "harvest" }
        assertEquals("Harvest fair" to 0xFF123456.toInt(), changed.title to changed.manualColor)
        assertEquals(0, harness.writesDuring("events", "tasks", "calendar_resources") { repository.syncNow() })
    }

    @Test
    fun addReadOnlyCalendarImportsFeedIntoReadOnlyCollection() = runTest {
        server.setFeed(feedPath, feed("unity-day" to "Unity Day", "harvest" to "Harvest festival"))

        val account = repository.addReadOnlyCalendar(server.url(feedPath), "Holidays")

        assertTrue(account.id.startsWith("readonly-"))
        assertEquals(SourceType.ReadOnlyUrl, account.sourceType)
        assertEquals(server.url(feedPath), account.serverUrl)
        assertEquals("Read-only URL", account.username)
        val stored = harness.account(account.id)!!
        assertEquals(SyncState.Idle, stored.syncState)
        assertNotNull(stored.lastSyncAtMillis)
        // NOTE: current behaviour - the collection href repeats the prefix: "readonly-readonly-<uuid>".
        val collectionHref = "readonly-${account.id}"
        val collection = harness.collection(collectionHref)!!
        assertTrue(collection.readOnly)
        assertEquals(SourceType.ReadOnlyUrl, collection.sourceType)
        assertEquals("Holidays", collection.displayName)
        assertTrue(collection.supportsEvents)
        assertFalse(collection.supportsTasks)
        assertEquals(account.serverUrl, collection.externalId)
        val events = harness.eventsIn(collectionHref).sortedBy { it.title }
        assertEquals(listOf("Harvest festival", "Unity Day"), events.map { it.title })
        assertTrue(events.single { it.uid == "unity-day" }.resourceHref.startsWith("$collectionHref/unity-day-"))
        assertTrue(events.all { it.allDay })
        assertEquals(harness.startOfDay(LocalDate.of(2026, 10, 3)), events.first().startsAtMillis)
        assertTrue(harness.pendingMutations().isEmpty())
        val request = server.requests("GET").single()
        assertEquals("text/calendar, application/calendar+ics, text/plain, */*", request.header("Accept"))
    }

    @Test
    fun webcalSubscriptionLoadsFromHttpAndKeepsItsSchemeAcrossEdits() = runTest {
        server.setFeed(feedPath, feed("unity-day" to "Unity Day"))
        val webcalUrl = server.url(feedPath).replace("http://", "webcal://")
        val account = repository.addReadOnlyCalendar(webcalUrl, "Holidays")
        assertEquals(webcalUrl, harness.account(account.id)!!.serverUrl)
        assertEquals("Unity Day", harness.eventsIn("readonly-${account.id}").single().title)

        val editedPath = "/feeds/edited.ics"
        server.setFeed(editedPath, feed("unity-day" to "Edited feed"))
        val editedUrl = server.url(editedPath).replace("http://", "WEBCAL://")
        repository.updateAccount(account.id, "Holidays", " $editedUrl ", account.username, null)
        repository.syncNow()
        assertEquals(editedUrl.replace("WEBCAL", "webcal"), harness.account(account.id)!!.serverUrl)
        assertEquals("Edited feed", harness.eventsIn("readonly-${account.id}").single().title)
    }

    @Test
    fun invalidSubscriptionEditLeavesWorkingAccountUntouched() = runTest {
        val collectionHref = subscribe()
        val account = harness.account(collectionHref.removePrefix("readonly-"))!!
        expectFailure<IllegalArgumentException> {
            repository.updateAccount(account.id, "Broken", "ftp://example.com/feed", account.username, null)
        }
        assertEquals(account.serverUrl, harness.account(account.id)!!.serverUrl)
    }

    @Test
    fun writesToReadOnlyCalendarAreRefusedOrIgnored() = runTest {
        val collectionHref = subscribe()
        val event = harness.eventsIn(collectionHref).single { it.uid == "unity-day" }

        val editError = expectFailure<IllegalStateException> {
            repository.updateEvent(event.uid, eventPayload("Hacked", LocalDate.of(2026, 10, 3)))
        }
        assertEquals("Read-only calendars cannot be edited.", editError.message)
        val createError = expectFailure<IllegalStateException> {
            repository.createEvent(eventPayload("New", LocalDate.of(2026, 10, 3), collectionHref = collectionHref))
        }
        assertEquals("No writable event calendar has been synced yet.", createError.message)
        repository.deleteEvent(event.uid)
        repository.deleteEventOccurrence(event.uid, event.startsAtMillis)

        assertEquals("Unity Day", harness.event(event.resourceHref)!!.title)
        assertEquals(2, harness.eventsIn(collectionHref).size)
        assertTrue(harness.pendingMutations().isEmpty())
    }

    @Test
    fun createEventTargetingReadOnlyCalendarFallsBackToWritableCalendar() = runTest {
        val collectionHref = subscribe()
        repository.ensureLocalCalendar()

        repository.createEvent(eventPayload("Redirected", LocalDate.of(2026, 10, 3), collectionHref = collectionHref))

        assertEquals(listOf("Redirected"), harness.eventsIn(LOCAL_COLLECTION).map { it.title })
        assertEquals(2, harness.eventsIn(collectionHref).size)
    }

    @Test
    fun syncNowRefreshesFeedAndDropsRemovedEvents() = runTest {
        val collectionHref = subscribe()
        server.setFeed(feedPath, feed("unity-day" to "German Unity Day"))

        repository.syncNow()

        assertEquals(listOf("German Unity Day"), harness.eventsIn(collectionHref).map { it.title })
        assertEquals(null, harness.event("$collectionHref/harvest.ics"))
        assertEquals(null, harness.resource("$collectionHref/harvest.ics"))
    }

    @Test
    fun feedDownloadsLeaveTheCallingThread() = runTest {
        // The UI adds subscriptions from the main thread, where Android forbids network access.
        val requestThreads = CopyOnWriteArrayList<Thread>()
        val client = OkHttpClient.Builder()
            .addInterceptor { chain -> requestThreads += Thread.currentThread(); chain.proceed(chain.request()) }
            .build()
        RepositoryHarness(httpClient = client).use { local ->
            local.server.setFeed(feedPath, feed("unity-day" to "Unity Day"))
            val caller = Executors.newSingleThreadExecutor { Thread(it, "caller") }
            try {
                val callerThread = withContext(caller.asCoroutineDispatcher()) {
                    local.repository.addReadOnlyCalendar(local.server.url(feedPath), "Holidays")
                    Thread.currentThread()
                }

                assertTrue(requestThreads.isNotEmpty())
                assertTrue(requestThreads.none { it === callerThread })
            } finally {
                caller.shutdown()
            }
        }
    }

    @Test
    fun htmlResponseKeepsNewSubscriptionAsCalendarWithoutDataYet() = runTest {
        server.setFeed(feedPath, "<!DOCTYPE html><html><body>Login</body></html>", contentType = "text/html")

        val account = repository.addReadOnlyCalendar(server.url(feedPath), "Broken")

        assertEquals(SyncState.Error, account.syncState)
        assertEquals("Source \"Broken\": URL returned a web page instead of an iCalendar feed.", account.syncError)
        val collection = harness.collection("readonly-${account.id}")!!
        assertTrue(collection.supportsEvents)
        assertEquals("Broken", collection.displayName)
        assertEquals(ReadOnlyFeedStatus.NoDataYet, readOnlyFeedStatus(account, collection))
    }

    @Test
    fun unreachableSubscriptionStaysAndLoadsOnALaterSync() = runTest {
        val url = server.url(feedPath)

        val account = repository.addReadOnlyCalendar(url, "Later")

        assertEquals("Source \"Later\": URL returned HTTP 404", account.syncError)
        val collectionHref = "readonly-${account.id}"
        assertEquals(ReadOnlyFeedStatus.NoDataYet, readOnlyFeedStatus(account, harness.collection(collectionHref)!!))

        server.setFeed(feedPath, feed("unity-day" to "Unity Day"))
        repository.syncNow()

        val synced = harness.account(account.id)!!
        assertEquals(SyncState.Idle, synced.syncState)
        assertEquals(null, readOnlyFeedStatus(synced, harness.collection(collectionHref)!!))
        assertEquals(listOf("Unity Day"), harness.eventsIn(collectionHref).map { it.title })
    }

    @Test
    fun emptyFeedIsAnEmptyEventCalendarNamedAfterTheFeed() = runTest {
        server.setFeed(feedPath, SampleIcs.calendar("X-WR-CALNAME:School holidays"))

        val account = repository.addReadOnlyCalendar(server.url(feedPath), null)

        val collection = harness.collection("readonly-${account.id}")!!
        assertTrue(collection.supportsEvents)
        assertFalse(collection.supportsTasks)
        assertEquals("School holidays", collection.displayName)
        assertEquals("School holidays", collection.remoteDisplayName)
        assertEquals(ReadOnlyFeedStatus.Empty, readOnlyFeedStatus(harness.account(account.id), collection))
    }

    @Test
    fun failedReAddOfExistingSubscriptionKeepsAccountAndItsEvents() = runTest {
        val collectionHref = subscribe()
        val accountId = collectionHref.removePrefix("readonly-")
        server.setFeed(feedPath, "<!DOCTYPE html><html><body>Login</body></html>", contentType = "text/html")

        repository.addReadOnlyCalendar(server.url(feedPath), "Holidays")

        val account = harness.account(accountId)!!
        assertEquals(SyncState.Error, account.syncState)
        assertEquals("Source \"Holidays\": URL returned a web page instead of an iCalendar feed.", account.syncError)
        assertEquals(ReadOnlyFeedStatus.UpdateFailed, readOnlyFeedStatus(account, harness.collection(collectionHref)!!))
        assertNotNull(harness.collection(collectionHref))
        assertEquals(listOf("Harvest festival", "Unity Day"), harness.eventsIn(collectionHref).map { it.title }.sorted())
    }
}
