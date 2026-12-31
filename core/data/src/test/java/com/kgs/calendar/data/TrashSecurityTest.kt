package com.kgs.calendar.data

import com.kgs.calendar.data.local.entity.AccountEntity
import com.kgs.calendar.data.local.entity.TrashedItemEntity
import com.kgs.calendar.data.provider.AndroidCalendarProviderClient
import com.kgs.calendar.data.trash.TrashRestoreResult
import com.kgs.calendar.domain.model.ComponentType
import com.kgs.calendar.domain.model.SourceType
import com.kgs.calendar.domain.trash.TrashOrigin
import com.kgs.calendar.time.*
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import okhttp3.mockwebserver.MockResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
class TrashSecurityTest {
    private val harness = RepositoryHarness()
    private val repository = harness.repository
    private val server = harness.server
    private val day = LocalDate.of(2026, 10, 12)

    @After
    fun tearDown() = harness.close()

    private suspend fun trash(): List<TrashedItemEntity> = harness.database.trashDao().all()

    private fun recentDeletedAtIso(): String =
        java.time.Instant.ofEpochMilli(nowMillis() - 60_000L)
            .atOffset(java.time.ZoneOffset.UTC)
            .format(java.time.format.DateTimeFormatter.ISO_OFFSET_DATE_TIME)

    // --- TrashBin cross-account & local-to-remote isolation -------------------------------------

    @Test
    fun restoreRefusesLocalToRemoteLeakWhenLocalCalendarIsRemoved() = runTest {
        harness.addSyncedCalDavAccount()
        repository.ensureLocalCalendar()
        repository.createEvent(eventPayload("Private journal", day, collectionHref = LOCAL_COLLECTION))
        repository.deleteEvent(harness.eventsIn(LOCAL_COLLECTION).single().uid)
        harness.database.collectionDao().delete(LOCAL_COLLECTION)
        val item = trash().single()

        expectFailure<IllegalStateException> {
            repository.restoreTrashedItem(item.id)
        }

        assertTrue(harness.eventsIn(server.eventsHref).isEmpty())
        assertTrue(harness.pendingMutations().isEmpty())
        assertEquals(listOf(item.id), trash().map { it.id })
    }

    @Test
    fun restoreRefusesCrossAccountLeakBetweenCalDavAccounts() = runTest {
        val eventHref = server.putRemote(server.eventsHref, "secret.ics", SampleIcs.event("secret-uid", "Secret Work"))
        harness.addSyncedCalDavAccount()
        repository.deleteEvent("secret-uid")
        repository.syncNow()

        FakeCalDavServer(username = "bob", password = "other-password").use { secondServer ->
            secondServer.start()
            val secondAccount = repository.saveManualAccount(secondServer.serverUrl, secondServer.username, secondServer.password)
            repository.syncNow()
            val secondEventsCollection = harness.database.collectionDao().forAccount(secondAccount.id).single { it.supportsEvents }

            // Remove original account completely while keeping local snapshot.
            repository.deleteAccount(AccountEntity.PRIMARY_ID)
            val item = trash().single()

            expectFailure<IllegalStateException> {
                repository.restoreTrashedItem(item.id)
            }

            assertTrue(harness.eventsIn(secondEventsCollection.href).isEmpty())
            assertTrue(harness.pendingMutations().isEmpty())
            assertEquals(listOf(item.id), trash().map { it.id })
            assertEquals(eventHref, item.resourceHref)
        }
    }

    @Test
    fun restoreRefusesAndroidToRemoteLeakWhenDeviceCalendarIsUnavailable() = runTest {
        harness.addSyncedCalDavAccount()
        val itemId = harness.database.trashDao().insert(
            TrashedItemEntity(
                componentType = ComponentType.Event,
                uid = "android-event-77",
                collectionHref = "${AndroidCalendarProviderClient.ANDROID_CALENDAR_PREFIX}7",
                accountId = AndroidCalendarProviderClient.ANDROID_ACCOUNT_ID,
                sourceType = SourceType.AndroidProvider,
                resourceHref = "${AndroidCalendarProviderClient.ANDROID_EVENT_PREFIX_FOR_MAPPING}77",
                providerEventId = 77L,
                rawIcs = SampleIcs.event("android-event-77", "Device Private"),
                title = "Device Private",
                startMillis = harness.startOfDay(day),
                hasTime = false,
                collectionName = "Device",
                collectionColor = 0,
                deletedAtMillis = nowMillis(),
            ),
        )

        expectFailure<IllegalStateException> {
            repository.restoreTrashedItem(itemId)
        }

        assertTrue(harness.eventsIn(server.eventsHref).isEmpty())
        assertTrue(harness.pendingMutations().isEmpty())
        assertEquals(listOf(itemId), trash().map { it.id })
    }

    @Test
    fun restoreRequiresMatchingAccountIdEvenWhenCollectionHrefMatches() = runTest {
        harness.addSyncedCalDavAccount()
        val foreignItemId = harness.database.trashDao().insert(
            TrashedItemEntity(
                componentType = ComponentType.Event,
                uid = "foreign-uid",
                collectionHref = server.eventsHref,
                accountId = "removed-other-account",
                sourceType = SourceType.CalDav,
                resourceHref = "${server.eventsHref}foreign.ics",
                rawIcs = SampleIcs.event("foreign-uid", "Foreign Event"),
                title = "Foreign Event",
                startMillis = harness.startOfDay(day),
                hasTime = false,
                collectionName = "Events",
                collectionColor = 0,
                deletedAtMillis = nowMillis(),
            ),
        )

        expectFailure<IllegalStateException> {
            repository.restoreTrashedItem(foreignItemId)
        }

        assertTrue(harness.eventsIn(server.eventsHref).isEmpty())
        assertTrue(harness.pendingMutations().isEmpty())
        assertEquals(listOf(foreignItemId), trash().map { it.id })
    }

    @Test
    fun restoreStillFallsBackToAnotherWritableCalendarInSameAccount() = runTest {
        val workHref = "${server.homeHref}work/"
        server.addCollection(workHref, "Work", setOf("VEVENT"))
        server.putRemote(server.eventsHref, "kickoff.ics", SampleIcs.event("remote-event", "Kickoff"))
        harness.addSyncedCalDavAccount()
        repository.deleteEvent("remote-event")
        repository.syncNow()
        harness.database.collectionDao().delete(server.eventsHref)

        val result = repository.restoreTrashedItem(trash().single().id)

        assertEquals(TrashRestoreResult.Restored(workHref, "Work", inOriginalCalendar = false), result)
        assertEquals("Kickoff", harness.eventsIn(workHref).single().title)
    }

    // --- ServerTrashBin calendarUri validation, chunked delete, and fallback GET cap ------------

    @Test
    fun serverTrashBinRejectsMalformedAndTraversalCalendarUris() = runTest {
        server.trashBinEnabled = true
        harness.addSyncedCalDavAccount()
        val deletedAt = recentDeletedAtIso()

        val responses = listOf(
            "../otheruser/personal" to "traversal-1",
            "a/b" to "slash-1",
            "a\\b" to "backslash-1",
            LOCAL_COLLECTION to "colon-1",
            ".." to "dotdot-1",
            "." to "dot-1",
            "   " to "blank-1",
            "%2e%2e" to "encoded-dotdot-1",
            "events" to "valid-event",
        ).mapIndexed { idx, (uri, uid) ->
            CalDavXml.trashedObject(
                href = "${server.trashObjectsHref}obj-$idx.ics",
                etag = "\"e-$idx\"",
                ics = SampleIcs.event(uid, "Title $uid"),
                deletedAt = deletedAt,
                calendarUri = uri,
            )
        }
        server.respondNext("REPORT", "/trashbin/objects/") {
            MockResponse()
                .setResponseCode(207)
                .addHeader("Content-Type", "application/xml; charset=utf-8")
                .setBody(CalDavXml.multistatus(*responses.toTypedArray()))
        }

        assertTrue(repository.refreshTrash())

        val stored = trash()
        assertEquals(1, stored.size)
        assertEquals("valid-event", stored.single().uid)
        assertEquals(server.eventsHref, stored.single().collectionHref)
    }

    @Test
    fun serverTrashBinChunksStaleDeletionBeyondSqliteVariableLimit() = runTest {
        server.trashBinEnabled = true
        harness.addSyncedCalDavAccount()
        val now = nowMillis()
        val dao = harness.database.trashDao()
        repeat(1_200) { index ->
            dao.insert(
                TrashedItemEntity(
                    componentType = ComponentType.Event,
                    uid = "stale-$index",
                    collectionHref = server.eventsHref,
                    accountId = AccountEntity.PRIMARY_ID,
                    sourceType = SourceType.CalDav,
                    resourceHref = "${server.eventsHref}stale-$index.ics",
                    rawIcs = SampleIcs.event("stale-$index", "Stale $index"),
                    title = "Stale $index",
                    startMillis = null,
                    hasTime = false,
                    collectionName = "Events",
                    collectionColor = 0,
                    deletedAtMillis = now - 60_000L,
                    origin = TrashOrigin.ServerTrashBin,
                    serverHref = "${server.trashObjectsHref}stale-$index.ics",
                    expiresAtMillis = now + 86_400_000L,
                ),
            )
        }
        assertEquals(1_200, trash().size)

        // Server trash bin is empty, so all 1,200 cached rows must be pruned in chunks.
        assertTrue(repository.refreshTrash())
        assertTrue(trash().isEmpty())
    }

    @Test
    fun serverTrashBinCapsPerItemFallbackGetRequests() = runTest {
        server.trashBinEnabled = true
        harness.addSyncedCalDavAccount()
        val deletedAt = recentDeletedAtIso()
        val bodylessObjects = (1..75).map { index ->
            CalDavXml.okResponse(
                href = "${server.trashObjectsHref}bodyless-$index.ics",
                props = "<d:getetag>\"etag-$index\"</d:getetag>" +
                    "<nc:deleted-at>$deletedAt</nc:deleted-at>" +
                    "<nc:calendar-uri>events</nc:calendar-uri>",
            )
        }
        server.respondNext("REPORT", "/trashbin/objects/") {
            MockResponse()
                .setResponseCode(207)
                .addHeader("Content-Type", "application/xml; charset=utf-8")
                .setBody(CalDavXml.multistatus(*bodylessObjects.toTypedArray()))
        }
        val fetchedCounter = AtomicInteger(0)
        server.respondNext("GET", "/trashbin/objects/", times = 100) {
            val n = fetchedCounter.incrementAndGet()
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "text/calendar; charset=utf-8")
                .setBody(SampleIcs.event("fallback-$n", "Fetched $n"))
        }
        server.clearRequests()

        assertTrue(repository.refreshTrash())

        val fallbackGets = server.requests("GET").count { it.path.startsWith(server.trashObjectsHref) }
        assertEquals(50, fallbackGets)
        assertEquals(50, trash().size)

        // A second refresh reuses the 50 cached rows without re-fetching them and fetches the remaining 25.
        server.respondNext("REPORT", "/trashbin/objects/") {
            MockResponse()
                .setResponseCode(207)
                .addHeader("Content-Type", "application/xml; charset=utf-8")
                .setBody(CalDavXml.multistatus(*bodylessObjects.toTypedArray()))
        }
        server.clearRequests()
        assertTrue(repository.refreshTrash())
        val secondPassGets = server.requests("GET").count { it.path.startsWith(server.trashObjectsHref) }
        assertEquals(25, secondPassGets)
        assertEquals(75, trash().size)
    }

    @Test
    fun serverTrashBinRejectsHrefsOutsideTrashObjectsCollection() = runTest {
        server.trashBinEnabled = true
        val liveEventHref = server.putRemote(server.eventsHref, "live.ics", SampleIcs.event("live-uid", "Live Event"))
        harness.addSyncedCalDavAccount()
        val deletedAt = recentDeletedAtIso()

        server.respondNext("REPORT", "/trashbin/objects/") {
            MockResponse()
                .setResponseCode(207)
                .addHeader("Content-Type", "application/xml; charset=utf-8")
                .setBody(
                    CalDavXml.multistatus(
                        CalDavXml.trashedObject(
                            href = liveEventHref,
                            etag = "\"live\"",
                            ics = SampleIcs.event("live-uid", "Live Event"),
                            deletedAt = deletedAt,
                            calendarUri = "events",
                        ),
                        CalDavXml.trashedObject(
                            href = "${server.trashObjectsHref}real.ics",
                            etag = "\"real\"",
                            ics = SampleIcs.event("real-trashed", "Real Trashed"),
                            deletedAt = deletedAt,
                            calendarUri = "events",
                        ),
                    ),
                )
        }

        assertTrue(repository.refreshTrash())
        val stored = trash()
        assertEquals(1, stored.size)
        assertEquals("real-trashed", stored.single().uid)
    }
}
