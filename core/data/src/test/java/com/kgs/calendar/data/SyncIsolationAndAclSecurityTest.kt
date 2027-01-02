package com.kgs.calendar.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.kgs.calendar.data.ical.IcalCodec
import com.kgs.calendar.data.local.KgsDatabase
import com.kgs.calendar.data.local.entity.AccountEntity
import com.kgs.calendar.data.local.entity.CalendarResourceEntity
import com.kgs.calendar.data.local.entity.CollectionEntity
import com.kgs.calendar.data.local.entity.EventEntity
import com.kgs.calendar.data.local.entity.TaskEntity
import com.kgs.calendar.data.provider.AndroidCalendarProviderClient
import com.kgs.calendar.data.provider.AndroidProviderCalendar
import com.kgs.calendar.data.provider.AndroidProviderEvent
import com.kgs.calendar.data.remote.CalDavCollectionCapabilities
import com.kgs.calendar.data.remote.CalDavHttpClient
import com.kgs.calendar.data.remote.NextcloudLoginFlowClient
import com.kgs.calendar.data.sync.SourceSyncOptions
import com.kgs.calendar.domain.model.ComponentType
import com.kgs.calendar.domain.model.SourceType
import com.kgs.calendar.time.*
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SyncIsolationAndAclSecurityTest {
    private val harness = RepositoryHarness()
    private val repository = harness.repository
    private val server = harness.server
    private val day = LocalDate.of(2026, 10, 12)

    @After
    fun tearDown() = harness.close()

    // --- CalDAV sync isolation & source-prefix spoofing -----------------------------------------

    @Test
    fun calDavDiscoveryRejectsSyntheticPrefixesAndNonHttpSchemes() = runTest {
        repository.ensureLocalCalendar()
        repository.createEvent(eventPayload("Private local", day, collectionHref = LOCAL_COLLECTION))
        val localEvent = harness.eventsIn(LOCAL_COLLECTION).single()

        harness.database.accountDao().upsert(
            AccountEntity(
                id = AndroidCalendarProviderClient.ANDROID_ACCOUNT_ID,
                serverUrl = AndroidCalendarProviderClient.ANDROID_ACCOUNT_SERVER_URL,
                username = AndroidCalendarProviderClient.ANDROID_ACCOUNT_USERNAME,
                displayName = "Device",
                lastSyncAtMillis = null,
                sourceType = SourceType.AndroidProvider,
            ),
        )
        val androidCollectionHref = "${AndroidCalendarProviderClient.ANDROID_CALENDAR_PREFIX}7"
        harness.database.collectionDao().upsertAll(
            listOf(
                CollectionEntity(
                    href = androidCollectionHref,
                    accountId = AndroidCalendarProviderClient.ANDROID_ACCOUNT_ID,
                    displayName = "Device Calendar",
                    color = 0xFF228844.toInt(),
                    supportsEvents = true,
                    supportsTasks = false,
                    syncToken = null,
                    ctag = null,
                    sourceType = SourceType.AndroidProvider,
                    externalId = "7",
                ),
            ),
        )

        val spoofedHome = CalDavXml.multistatus(
            CalDavXml.okResponse(server.homeHref, "<d:resourcetype><d:collection /></d:resourcetype>"),
            CalDavXml.calendarCollection(
                href = server.eventsHref,
                displayName = "Events",
                components = setOf("VEVENT"),
                readOnly = false,
                supportsSyncCollection = true,
                syncToken = "http://fake.test/sync${server.eventsHref}1",
                ctag = "ctag-1",
            ),
            CalDavXml.calendarCollection(
                href = LOCAL_COLLECTION,
                displayName = "Spoofed Local",
                components = setOf("VEVENT"),
                readOnly = false,
                supportsSyncCollection = false,
                syncToken = "",
                ctag = "ctag-spoof-1",
            ),
            CalDavXml.calendarCollection(
                href = androidCollectionHref,
                displayName = "Spoofed Android",
                components = setOf("VEVENT"),
                readOnly = false,
                supportsSyncCollection = false,
                syncToken = "",
                ctag = "ctag-spoof-2",
            ),
            CalDavXml.calendarCollection(
                href = "readonly-spoofed:feed",
                displayName = "Spoofed ReadOnly",
                components = setOf("VEVENT"),
                readOnly = false,
                supportsSyncCollection = false,
                syncToken = "",
                ctag = "ctag-spoof-3",
            ),
            CalDavXml.calendarCollection(
                href = "ftp://evil.example/cal/",
                displayName = "Spoofed FTP",
                components = setOf("VEVENT"),
                readOnly = false,
                supportsSyncCollection = false,
                syncToken = "",
                ctag = "ctag-spoof-4",
            ),
        )
        // saveManualAccount validates discovery via PROPFIND on home, then syncNow discovers again.
        server.respondNext("PROPFIND", server.homeHref, times = 2) {
            MockResponse()
                .setResponseCode(207)
                .addHeader("Content-Type", "application/xml; charset=utf-8")
                .setBody(spoofedHome)
        }

        val account = repository.saveManualAccount(server.serverUrl, server.username, server.password)
        harness.components.calDavSyncEngine.sync(account, SourceSyncOptions(forceFullCalDavRefresh = true))

        assertNotNull(harness.collection(server.eventsHref))
        assertEquals("local", harness.collection(LOCAL_COLLECTION)!!.accountId)
        assertEquals(SourceType.Local, harness.collection(LOCAL_COLLECTION)!!.sourceType)
        assertEquals("Private local", harness.event(localEvent.resourceHref)!!.title)
        assertEquals(AndroidCalendarProviderClient.ANDROID_ACCOUNT_ID, harness.collection(androidCollectionHref)!!.accountId)
        assertEquals(SourceType.AndroidProvider, harness.collection(androidCollectionHref)!!.sourceType)
        assertNull(harness.collection("readonly-spoofed:feed"))
        assertNull(harness.collection("ftp://evil.example/cal/"))
    }

    @Test
    fun calDavSyncRejectsSyntheticAndOutOfCollectionResourceHrefs() = runTest {
        repository.ensureLocalCalendar()
        repository.createEvent(eventPayload("Private local", day, collectionHref = LOCAL_COLLECTION))
        val localEvent = harness.eventsIn(LOCAL_COLLECTION).single()

        val otherHref = "${server.homeHref}other/"
        server.addCollection(otherHref, "Other", setOf("VEVENT"))
        val otherEventHref = server.putRemote(otherHref, "secret.ics", SampleIcs.event("other-uid", "Other Event"))
        val legitHref = server.putRemote(server.eventsHref, "legit.ics", SampleIcs.event("legit-uid", "Legit Event"))
        harness.addSyncedCalDavAccount()

        val maliciousListing = CalDavXml.multistatus(
            CalDavXml.okResponse(server.eventsHref, "<d:resourcetype><d:collection /></d:resourcetype>"),
            CalDavXml.etag(legitHref, "\"etag-legit-2\""),
            CalDavXml.etag(localEvent.resourceHref, "\"etag-local\""),
            CalDavXml.etag("android://event/999", "\"etag-android\""),
            CalDavXml.etag("readonly-feed:1/hacked.ics", "\"etag-ro\""),
            CalDavXml.etag("file:///etc/passwd", "\"etag-file\""),
            CalDavXml.etag(otherEventHref, "\"etag-other\""),
            CalDavXml.etag("${server.eventsHref}../other/evil.ics", "\"etag-traversal\""),
        )
        server.respondNext("PROPFIND", server.eventsHref) {
            MockResponse()
                .setResponseCode(207)
                .addHeader("Content-Type", "application/xml; charset=utf-8")
                .setBody(maliciousListing)
        }
        server.respondNext("REPORT", server.eventsHref, bodyContains = "calendar-multiget") {
            MockResponse()
                .setResponseCode(207)
                .addHeader("Content-Type", "application/xml; charset=utf-8")
                .setBody(
                    CalDavXml.multistatus(
                        CalDavXml.calendarData(legitHref, "\"etag-legit-2\"", SampleIcs.event("legit-uid", "Legit Updated")),
                        CalDavXml.calendarData(localEvent.resourceHref, "\"etag-local\"", SampleIcs.event(localEvent.uid, "Pwned Local")),
                        CalDavXml.calendarData(otherEventHref, "\"etag-other\"", SampleIcs.event("other-uid", "Pwned Other")),
                        CalDavXml.calendarData("android://event/999", "\"etag-android\"", SampleIcs.event("and", "Pwned Android")),
                    ),
                )
        }

        repository.syncNow(forceFullCalDavRefresh = true)

        assertEquals("Legit Updated", harness.event(legitHref)!!.title)
        assertEquals("Private local", harness.event(localEvent.resourceHref)!!.title)
        assertEquals(LOCAL_COLLECTION, harness.resource(localEvent.resourceHref)!!.collectionHref)
        assertEquals("Other Event", harness.event(otherEventHref)!!.title)
        assertEquals(otherHref, harness.resource(otherEventHref)!!.collectionHref)
        assertNull(harness.resource("android://event/999"))
        assertNull(harness.resource("readonly-feed:1/hacked.ics"))
        assertNull(harness.resource("file:///etc/passwd"))
        assertNull(harness.resource("${server.eventsHref}../other/evil.ics"))
    }

    @Test
    fun calDavSyncRefusesCrossCollectionOverwriteAndQuarantineOnCollidingHref() = runTest {
        repository.ensureLocalCalendar()
        harness.addSyncedCalDavAccount()

        // Pre-seed a resource + task owned by LOCAL_COLLECTION at an href inside server.eventsHref.
        val collidingHref = "${server.eventsHref}colliding.ics"
        harness.database.resourceDao().upsert(
            CalendarResourceEntity(
                href = collidingHref,
                collectionHref = LOCAL_COLLECTION,
                etag = "\"local-etag\"",
                componentType = ComponentType.Task,
                uid = "local-task-uid",
                rawIcs = SampleIcs.task("local-task-uid", "Protected local task"),
            ),
        )
        harness.database.taskDao().upsert(
            TaskEntity(
                uid = "local-task-uid",
                collectionHref = LOCAL_COLLECTION,
                resourceHref = collidingHref,
                title = "Protected local task",
                notes = null,
                dueAtMillis = harness.startOfDay(day),
                dueHasTime = false,
                startAtMillis = null,
                startHasTime = false,
                completedAtMillis = null,
                isCompleted = false,
                status = "NEEDS-ACTION",
                priority = null,
                percentComplete = null,
                parentUid = null,
                color = 0,
            ),
        )

        // First try overwriting with a valid VEVENT from the remote CalDAV collection.
        server.putRemote(server.eventsHref, "colliding.ics", SampleIcs.event("attacker-uid", "Attacker Event"))
        repository.syncNow(forceFullCalDavRefresh = true)

        assertEquals(LOCAL_COLLECTION, harness.resource(collidingHref)!!.collectionHref)
        assertEquals("\"local-etag\"", harness.resource(collidingHref)!!.etag)
        assertNull(harness.resource(collidingHref)!!.syncError)
        assertEquals("Protected local task", harness.task(collidingHref)!!.title)
        assertNull(harness.event(collidingHref))

        // Now try overwriting with an unparseable ICS to verify quarantineRemoteVersion also refuses.
        server.putRemote(server.eventsHref, "colliding.ics", SampleIcs.calendar("X-BROKEN:1"))
        repository.syncNow(forceFullCalDavRefresh = true)

        assertEquals(LOCAL_COLLECTION, harness.resource(collidingHref)!!.collectionHref)
        assertEquals("\"local-etag\"", harness.resource(collidingHref)!!.etag)
        assertNull(harness.resource(collidingHref)!!.syncError)
        assertNull(harness.resource(collidingHref)!!.quarantinedRawIcs)
        assertEquals("Protected local task", harness.task(collidingHref)!!.title)
    }

    @Test
    fun calDavInlineQueryCannotInjectHrefsOutsideCollection() = runTest {
        val otherTasksHref = "${server.homeHref}other-tasks/"
        server.addCollection(otherTasksHref, "Other Tasks", setOf("VTODO"))
        val otherTaskHref = server.putRemote(otherTasksHref, "secret.ics", SampleIcs.task("other-task", "Secret Task"))
        val validTaskHref = server.putRemote(server.tasksHref, "mine.ics", SampleIcs.task("my-task", "My Task"))
        harness.addSyncedCalDavAccount()

        server.respondNext("REPORT", server.tasksHref, bodyContains = "calendar-query") {
            MockResponse()
                .setResponseCode(207)
                .addHeader("Content-Type", "application/xml; charset=utf-8")
                .setBody(
                    CalDavXml.multistatus(
                        CalDavXml.calendarData(validTaskHref, "\"etag-v2\"", SampleIcs.task("my-task", "My Task Updated")),
                        CalDavXml.calendarData(otherTaskHref, "\"etag-evil\"", SampleIcs.task("other-task", "Injected")),
                        CalDavXml.calendarData("$LOCAL_COLLECTION/injected.ics", "\"etag-evil2\"", SampleIcs.task("loc", "Injected Local")),
                    ),
                )
        }

        repository.syncNow(forceFullCalDavRefresh = true)

        assertEquals("My Task Updated", harness.task(validTaskHref)!!.title)
        assertEquals("Secret Task", harness.task(otherTaskHref)!!.title)
        assertEquals(otherTasksHref, harness.resource(otherTaskHref)!!.collectionHref)
        assertNull(harness.resource("$LOCAL_COLLECTION/injected.ics"))
    }

    // --- EventMutations read-only, ACL, collision, and no-cross-account-fallback checks ---------

    @Test
    fun updateEventRejectsMovingOutOfReadOnlyCollection() = runTest {
        val readOnlyHref = "${server.homeHref}birthdays/"
        server.addCollection(readOnlyHref, "Birthdays", setOf("VEVENT"), readOnly = true)
        val lockedHref = server.putRemote(readOnlyHref, "bday.ics", SampleIcs.event("bday-uid", "Alice's birthday"))
        harness.addSyncedCalDavAccount()

        val error = expectFailure<IllegalStateException> {
            repository.updateEvent(
                "bday-uid",
                eventPayload("Stolen", day, collectionHref = server.eventsHref),
            )
        }

        assertEquals("Read-only calendars cannot be edited.", error.message)
        assertEquals("Alice's birthday", harness.event(lockedHref)!!.title)
        assertEquals(readOnlyHref, harness.event(lockedHref)!!.collectionHref)
        assertTrue(harness.eventsIn(server.eventsHref).isEmpty())
        assertTrue(harness.pendingMutations().isEmpty())
    }

    @Test
    fun updateEventMoveEnforcesCalDavDeleteAndCreatePrivileges() = runTest {
        harness.addSyncedCalDavAccount()

        val noDeleteHref = "${server.homeHref}no-delete/"
        val noCreateHref = "${server.homeHref}no-create/"
        harness.database.collectionDao().upsertAll(
            listOf(
                CollectionEntity(
                    href = noDeleteHref,
                    accountId = AccountEntity.PRIMARY_ID,
                    displayName = "No Delete",
                    color = 0xFF112233.toInt(),
                    supportsEvents = true,
                    supportsTasks = false,
                    syncToken = null,
                    ctag = null,
                    readOnly = false,
                    sourceType = SourceType.CalDav,
                    capabilitiesJson = CalDavCollectionCapabilities(
                        privileges = setOf("read", "write-content", "bind"),
                    ).toJson(),
                ),
                CollectionEntity(
                    href = noCreateHref,
                    accountId = AccountEntity.PRIMARY_ID,
                    displayName = "No Create",
                    color = 0xFF332211.toInt(),
                    supportsEvents = true,
                    supportsTasks = false,
                    syncToken = null,
                    ctag = null,
                    readOnly = false,
                    sourceType = SourceType.CalDav,
                    capabilitiesJson = CalDavCollectionCapabilities(
                        privileges = setOf("read", "write-content", "unbind"),
                    ).toJson(),
                ),
            ),
        )

        repository.createEvent(eventPayload("Pinned", day, collectionHref = noDeleteHref))
        val pinned = harness.eventsIn(noDeleteHref).single()
        repository.createEvent(eventPayload("Movable", day, collectionHref = server.eventsHref))
        val movable = harness.eventsIn(server.eventsHref).single()
        val mutationsBefore = harness.pendingMutations().size

        expectFailure<IllegalStateException> {
            repository.updateEvent(pinned.uid, eventPayload("Pinned", day, collectionHref = server.eventsHref))
        }
        assertEquals(noDeleteHref, harness.event(pinned.resourceHref)!!.collectionHref)

        expectFailure<IllegalStateException> {
            repository.updateEvent(movable.uid, eventPayload("Movable", day, collectionHref = noCreateHref))
        }
        assertEquals(server.eventsHref, harness.event(movable.resourceHref)!!.collectionHref)
        assertTrue(harness.eventsIn(noCreateHref).isEmpty())
        assertEquals(mutationsBefore, harness.pendingMutations().size)
    }

    @Test
    fun updateEventMoveDoesNotClobberCollidingResourceOrUidInTargetCollection() = runTest {
        val otherHref = "${server.homeHref}other/"
        server.addCollection(otherHref, "Other", setOf("VEVENT"))
        val sourceHref = server.putRemote(server.eventsHref, "shared-uid.ics", SampleIcs.event("shared-uid", "Source Event"))
        val targetHref = server.putRemote(otherHref, "shared-uid.ics", SampleIcs.event("shared-uid", "Existing Target"))
        harness.addSyncedCalDavAccount()
        val targetOriginalEtag = harness.resource(targetHref)!!.etag

        repository.updateEvent(sourceHref, eventPayload("Moved Source", day, collectionHref = otherHref))

        // Existing target event and its ETag must remain completely untouched.
        assertEquals("Existing Target", harness.event(targetHref)!!.title)
        assertEquals(targetOriginalEtag, harness.resource(targetHref)!!.etag)
        val eventsInTarget = harness.eventsIn(otherHref)
        assertEquals(2, eventsInTarget.size)
        val moved = eventsInTarget.single { it.title == "Moved Source" }
        assertNotEquals(targetHref, moved.resourceHref)
        assertNotEquals("shared-uid", moved.uid)
    }

    @Test
    fun updateEventOccurrenceAndFollowingValidateTargetBeforeMutatingSource() = runTest {
        val readOnlyHref = "${server.homeHref}readonly/"
        server.addCollection(readOnlyHref, "ReadOnly", setOf("VEVENT"), readOnly = true)
        val seriesHref = server.putRemote(
            server.eventsHref,
            "series.ics",
            SampleIcs.event("series-uid", "Standup", rrule = "FREQ=DAILY;COUNT=5"),
        )
        harness.addSyncedCalDavAccount()
        val original = harness.event(seriesHref)!!
        val secondOccurrence = original.startsAtMillis + 24L * 60 * 60 * 1000

        for (badTarget in listOf(readOnlyHref, "/dav/nonexistent/")) {
            expectFailure<IllegalStateException> {
                repository.updateEventOccurrence(
                    "series-uid",
                    secondOccurrence,
                    eventPayload("Moved once", day, collectionHref = badTarget),
                )
            }
            expectFailure<IllegalStateException> {
                repository.updateEventFollowing(
                    "series-uid",
                    secondOccurrence,
                    eventPayload("Moved following", day, collectionHref = badTarget, recurrenceRule = "FREQ=DAILY;COUNT=3"),
                )
            }
        }

        val after = harness.event(seriesHref)!!
        assertEquals("FREQ=DAILY;COUNT=5", after.recurrenceRule)
        assertNull(after.exDatesCsv)
        assertNull(after.recurrenceOverridesJson)
        assertEquals(original.sequence, after.sequence)
        assertTrue(harness.pendingMutations().isEmpty())
    }

    @Test
    fun createEventAndTaskDoNotSilentlyFallBackAcrossAccountsWhenTargetIsInvalid() = runTest {
        repository.ensureLocalCalendar()
        val readOnlyHref = "${server.homeHref}readonly/"
        server.addCollection(readOnlyHref, "ReadOnly", setOf("VEVENT", "VTODO"), readOnly = true)
        harness.addSyncedCalDavAccount()

        // Explicit read-only, missing, or no-create target must throw rather than fall back to LOCAL_COLLECTION.
        expectFailure<IllegalStateException> {
            repository.createEvent(eventPayload("Should fail", day, collectionHref = readOnlyHref))
        }
        expectFailure<IllegalStateException> {
            repository.createEvent(eventPayload("Should fail", day, collectionHref = "/dav/missing/"))
        }
        expectFailure<IllegalStateException> {
            repository.createTask(taskPayload("Should fail", collectionHref = readOnlyHref))
        }
        expectFailure<IllegalStateException> {
            repository.createTask(taskPayload("Should fail", collectionHref = "/dav/missing/"))
        }

        // Event-only account with no task list must not silently fall back to LOCAL_COLLECTION for a task.
        val accountB = AccountEntity(
            id = "account-b",
            serverUrl = "https://b.example.test",
            username = "bob",
            displayName = "Bob",
            lastSyncAtMillis = null,
            sourceType = SourceType.CalDav,
        )
        harness.database.accountDao().upsert(accountB)
        harness.database.collectionDao().upsertAll(
            listOf(
                CollectionEntity(
                    href = "https://b.example.test/dav/events/",
                    accountId = accountB.id,
                    displayName = "Bob Events",
                    color = 0xFF445566.toInt(),
                    supportsEvents = true,
                    supportsTasks = false,
                    syncToken = null,
                    ctag = null,
                    readOnly = false,
                    sourceType = SourceType.CalDav,
                ),
            ),
        )
        expectFailure<IllegalStateException> {
            repository.createTask(taskPayload("Must not leak to local", collectionHref = "https://b.example.test/dav/events/"))
        }

        assertTrue(harness.eventsIn(LOCAL_COLLECTION).isEmpty())
        assertTrue(harness.tasksIn(LOCAL_COLLECTION).isEmpty())
        assertTrue(harness.eventsIn(server.eventsHref).isEmpty())
        assertTrue(harness.tasksIn(server.tasksHref).isEmpty())
        assertTrue(harness.pendingMutations().isEmpty())
    }

    @Test
    fun createEventTargetingReadOnlyUrlNeverFallsBackToRemoteCalDavAccount() = runTest {
        harness.addSyncedCalDavAccount()
        val feedAccount = AccountEntity(
            id = "ro-feed-1",
            serverUrl = "https://feeds.example.test/holidays.ics",
            username = "",
            displayName = "Holidays",
            lastSyncAtMillis = null,
            sourceType = SourceType.ReadOnlyUrl,
        )
        val feedHref = "readonly-${feedAccount.id}"
        harness.database.accountDao().upsert(feedAccount)
        harness.database.collectionDao().upsertAll(
            listOf(
                CollectionEntity(
                    href = feedHref,
                    accountId = feedAccount.id,
                    displayName = "Holidays",
                    color = 0xFF0077CC.toInt(),
                    supportsEvents = true,
                    supportsTasks = false,
                    syncToken = null,
                    ctag = null,
                    readOnly = true,
                    sourceType = SourceType.ReadOnlyUrl,
                ),
            ),
        )

        // With no local calendar, targeting a ReadOnlyUrl feed must fail rather than uploading to CalDAV.
        expectFailure<IllegalStateException> {
            repository.createEvent(eventPayload("Must stay off CalDAV", day, collectionHref = feedHref))
        }
        assertTrue(harness.eventsIn(server.eventsHref).isEmpty())
        assertTrue(harness.pendingMutations().isEmpty())

        // Once the private on-device local calendar exists, it may safely fall back locally.
        repository.ensureLocalCalendar()
        repository.createEvent(eventPayload("Safe local fallback", day, collectionHref = feedHref))
        assertEquals(listOf("Safe local fallback"), harness.eventsIn(LOCAL_COLLECTION).map { it.title })
        assertTrue(harness.eventsIn(server.eventsHref).isEmpty())
        assertTrue(harness.pendingMutations().isEmpty())
    }

    // --- TaskMutations read-only, ACL, collision, and occurrence target validation --------------

    @Test
    fun taskMutationsEnforceReadOnlySourceAclsCollisionSafetyAndOccurrenceValidation() = runTest {
        val readOnlyTasksHref = "${server.homeHref}ro-tasks/"
        val otherTasksHref = "${server.homeHref}other-tasks/"
        server.addCollection(readOnlyTasksHref, "RO Tasks", setOf("VTODO"), readOnly = true)
        server.addCollection(otherTasksHref, "Other Tasks", setOf("VTODO"))
        val lockedTaskHref = server.putRemote(readOnlyTasksHref, "locked.ics", SampleIcs.task("locked-task", "Locked Task"))
        val sourceTaskHref = server.putRemote(server.tasksHref, "shared-task.ics", SampleIcs.task("shared-task", "Source Task"))
        val targetTaskHref = server.putRemote(otherTasksHref, "shared-task.ics", SampleIcs.task("shared-task", "Existing Target Task"))
        harness.addSyncedCalDavAccount()
        val targetOriginalEtag = harness.resource(targetTaskHref)!!.etag

        // 1. Moving out of read-only task list is rejected.
        val readOnlyError = expectFailure<IllegalStateException> {
            repository.updateTask("locked-task", taskPayload("Moved", collectionHref = server.tasksHref))
        }
        assertEquals("Read-only task lists cannot be edited.", readOnlyError.message)
        assertEquals(readOnlyTasksHref, harness.task(lockedTaskHref)!!.collectionHref)

        // 1b. CalDAV ACLs (canDeleteResources / canCreateResources) are enforced on task move.
        val noDeleteTasksHref = "${server.homeHref}no-delete-tasks/"
        val noCreateTasksHref = "${server.homeHref}no-create-tasks/"
        harness.database.collectionDao().upsertAll(
            listOf(
                CollectionEntity(
                    href = noDeleteTasksHref,
                    accountId = AccountEntity.PRIMARY_ID,
                    displayName = "No Delete Tasks",
                    color = 0xFF112233.toInt(),
                    supportsEvents = false,
                    supportsTasks = true,
                    syncToken = null,
                    ctag = null,
                    readOnly = false,
                    sourceType = SourceType.CalDav,
                    capabilitiesJson = CalDavCollectionCapabilities(
                        privileges = setOf("read", "write-content", "bind"),
                    ).toJson(),
                ),
                CollectionEntity(
                    href = noCreateTasksHref,
                    accountId = AccountEntity.PRIMARY_ID,
                    displayName = "No Create Tasks",
                    color = 0xFF332211.toInt(),
                    supportsEvents = false,
                    supportsTasks = true,
                    syncToken = null,
                    ctag = null,
                    readOnly = false,
                    sourceType = SourceType.CalDav,
                    capabilitiesJson = CalDavCollectionCapabilities(
                        privileges = setOf("read", "write-content", "unbind"),
                    ).toJson(),
                ),
            ),
        )
        repository.createTask(taskPayload("Pinned task", collectionHref = noDeleteTasksHref))
        val pinnedTask = harness.tasksIn(noDeleteTasksHref).single()
        expectFailure<IllegalStateException> {
            repository.updateTask(pinnedTask.resourceHref, taskPayload("Moved", collectionHref = server.tasksHref))
        }
        assertEquals(noDeleteTasksHref, harness.task(pinnedTask.resourceHref)!!.collectionHref)
        expectFailure<IllegalStateException> {
            repository.updateTask(sourceTaskHref, taskPayload("Moved", collectionHref = noCreateTasksHref))
        }
        assertEquals(server.tasksHref, harness.task(sourceTaskHref)!!.collectionHref)
        assertTrue(harness.tasksIn(noCreateTasksHref).isEmpty())

        // 2. Moving with UID/href collision does not clobber existing target task or its ETag.
        repository.updateTask(sourceTaskHref, taskPayload("Moved Source Task", collectionHref = otherTasksHref))
        assertEquals("Existing Target Task", harness.task(targetTaskHref)!!.title)
        assertEquals(targetOriginalEtag, harness.resource(targetTaskHref)!!.etag)
        val tasksInOther = harness.tasksIn(otherTasksHref)
        assertEquals(2, tasksInOther.size)
        val movedTask = tasksInOther.single { it.title == "Moved Source Task" }
        assertNotEquals(targetTaskHref, movedTask.resourceHref)
        assertNotEquals("shared-task", movedTask.uid)

        // 3. updateTaskOccurrence and updateTaskFollowing validate target BEFORE mutating master.
        repository.createTask(
            taskPayload("Daily task", collectionHref = server.tasksHref, dueDate = day)
                .copy(recurrenceRule = "FREQ=DAILY;COUNT=5"),
        )
        val recurring = harness.tasksIn(server.tasksHref).single { it.title == "Daily task" }
        val secondDue = recurring.dueAtMillis!! + 24L * 60 * 60 * 1000
        val mutationsBefore = harness.pendingMutations().size

        for (badTarget in listOf(readOnlyTasksHref, noCreateTasksHref, "/dav/nonexistent/")) {
            expectFailure<IllegalStateException> {
                repository.updateTaskOccurrence(
                    recurring.resourceHref,
                    secondDue,
                    taskPayload("Bad target", collectionHref = badTarget, dueDate = day.plusDays(1)),
                )
            }
            expectFailure<IllegalStateException> {
                repository.updateTaskFollowing(
                    recurring.resourceHref,
                    secondDue,
                    taskPayload("Bad target", collectionHref = badTarget, dueDate = day.plusDays(1)),
                )
            }
        }

        val afterRecurring = harness.task(recurring.resourceHref)!!
        assertEquals("FREQ=DAILY;COUNT=5", afterRecurring.recurrenceRule)
        assertNull(afterRecurring.exDatesCsv)
        assertEquals(recurring.sequence, afterRecurring.sequence)
        assertEquals(mutationsBefore, harness.pendingMutations().size)
    }

    // --- AndroidProviderSyncEngine write-shield protection during stale pruning -----------------

    @Test
    fun androidProviderSyncEnginePreservesRecentlyWrittenEventDuringStalePruning() = runTest {
        val db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            KgsDatabase::class.java,
        ).allowMainThreadQueries().build()
        try {
            val calendar = AndroidProviderCalendar(
                id = 7L,
                displayName = "Device",
                color = 0xFF228844.toInt(),
                accessLevel = 700,
                accountName = "local",
                accountType = "LOCAL",
                ownerAccount = "local",
                allowsReminders = true,
                allowedAvailability = null,
                syncEvents = true,
                visible = true,
            )
            val stubProvider = StubAndroidCalendarProviderClient(listOf(calendar))
            val httpClient = OkHttpClient.Builder().build()
            val components = CalendarDataComponents(
                database = db,
                credentialsStore = InMemoryCredentialsStore(),
                loginFlowClient = NextcloudLoginFlowClient(httpClient),
                calDavClient = CalDavHttpClient(httpClient),
                androidCalendarProviderClient = stubProvider,
                icalCodec = IcalCodec(TEST_ZONE),
                readOnlyHttpClient = httpClient,
                zoneId = TEST_ZONE,
            )
            val androidAccount = AccountEntity(
                id = AndroidCalendarProviderClient.ANDROID_ACCOUNT_ID,
                serverUrl = AndroidCalendarProviderClient.ANDROID_ACCOUNT_SERVER_URL,
                username = AndroidCalendarProviderClient.ANDROID_ACCOUNT_USERNAME,
                displayName = "Android device",
                lastSyncAtMillis = null,
                sourceType = SourceType.AndroidProvider,
            )
            db.accountDao().upsert(androidAccount)
            components.androidProviderSyncEngine.sync(
                account = androidAccount,
                removeStale = true,
                includeDisabledProviderCalendars = false,
            )

            val calendarHref = stubProvider.calendarHref(7L)
            // Seed an old unshielded event that is absent from the provider listing.
            val staleHref = stubProvider.eventHref(50L)
            db.resourceDao().upsert(
                CalendarResourceEntity(
                    href = staleHref,
                    collectionHref = calendarHref,
                    etag = null,
                    componentType = ComponentType.Event,
                    uid = "android-event-50",
                    rawIcs = "android-provider:50",
                ),
            )
            db.eventDao().upsert(
                EventEntity(
                    uid = "android-event-50",
                    collectionHref = calendarHref,
                    resourceHref = staleHref,
                    title = "Old stale event",
                    description = null,
                    location = null,
                    startsAtMillis = harness.millis(day, LocalTime.of(9, 0)),
                    endsAtMillis = harness.millis(day, LocalTime.of(10, 0)),
                    allDay = false,
                    recurrenceRule = null,
                    isRecurring = false,
                    color = calendar.color,
                ),
            )

            // Create a fresh event locally (marks androidWriteShield for its resourceHref).
            components.eventMutations.createEvent(
                eventPayload("Fresh local write", day, LocalTime.of(14, 0), LocalTime.of(15, 0), collectionHref = calendarHref),
            )
            val freshEvent = db.eventDao().forCollection(calendarHref).single { it.title == "Fresh local write" }

            // Provider refresh returns empty list (racing the fresh write).
            stubProvider.eventsToList = emptyList()
            components.androidProviderSyncEngine.sync(
                account = androidAccount,
                removeStale = true,
                includeDisabledProviderCalendars = false,
            )

            // Fresh local write must survive stale pruning; unshielded stale event must be pruned.
            assertNotNull(db.eventDao().byResource(freshEvent.resourceHref))
            assertNotNull(db.resourceDao().get(freshEvent.resourceHref))
            assertNull(db.eventDao().byResource(staleHref))
            assertNull(db.resourceDao().get(staleHref))
        } finally {
            db.close()
        }
    }

    private class StubAndroidCalendarProviderClient(
        private val calendars: List<AndroidProviderCalendar>,
        var eventsToList: List<AndroidProviderEvent> = emptyList(),
    ) : AndroidCalendarProviderClient {
        private var nextId = 200L

        override fun hasCalendarPermissions(): Boolean = true

        override suspend fun listCalendars(includeDisabled: Boolean): List<AndroidProviderCalendar> = calendars

        override suspend fun listHiddenOrNotSyncedCalendars(): List<AndroidProviderCalendar> = emptyList()

        override suspend fun listEvents(
            calendarIds: Set<Long>,
            syncStartMillis: Long,
            syncEndMillis: Long,
        ): List<AndroidProviderEvent> = eventsToList.filter { it.calendarId in calendarIds }

        override suspend fun insertEvent(calendarId: Long, event: EventEntity): Long = nextId++

        override suspend fun updateEvent(eventId: Long, calendarId: Long, event: EventEntity, previous: EventEntity?) = Unit

        override suspend fun deleteEvent(eventId: Long) = Unit

        override suspend fun cancelRecurringInstance(
            eventId: Long,
            calendarId: Long,
            occurrenceStartMillis: Long,
            occurrenceEndMillis: Long,
            allDay: Boolean,
        ) = Unit

        override fun toEntity(
            event: AndroidProviderEvent,
            collectionHref: String,
            color: Int,
            manualColor: Int?,
        ): EventEntity = EventEntity(
            uid = "android-event-${event.id}",
            collectionHref = collectionHref,
            resourceHref = eventHref(event.id),
            title = event.title ?: "Untitled",
            description = event.description,
            location = event.location,
            startsAtMillis = event.startsAtMillis,
            endsAtMillis = event.endsAtMillis,
            allDay = event.allDay,
            recurrenceRule = event.recurrenceRule,
            isRecurring = !event.recurrenceRule.isNullOrBlank(),
            exDatesCsv = event.exDates,
            timezoneId = event.timezoneId,
            color = color,
            manualColor = manualColor,
        )
    }
}
