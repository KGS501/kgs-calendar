package com.kgs.calendar.data

import android.Manifest
import android.app.Application
import android.provider.CalendarContract
import com.kgs.calendar.data.ical.RecurrenceOverrideCodec
import com.kgs.calendar.data.local.entity.AccountEntity
import com.kgs.calendar.data.local.entity.CollectionEntity
import com.kgs.calendar.data.local.entity.EventEntity
import com.kgs.calendar.data.local.entity.TrashedItemEntity
import com.kgs.calendar.data.provider.AndroidCalendarProviderClient
import com.kgs.calendar.data.recurrence.RecurrenceExpander
import com.kgs.calendar.data.trash.TrashRestoreResult
import com.kgs.calendar.domain.model.MutationAction
import com.kgs.calendar.domain.model.SourceType
import com.kgs.calendar.domain.trash.TrashOrigin
import com.kgs.calendar.domain.trash.TrashScope
import com.kgs.calendar.time.of
import com.kgs.calendar.time.plusDays
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import okhttp3.mockwebserver.MockResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** Dates deleted from a repeating event, alone or with every later one, and their way back. */
@RunWith(RobolectricTestRunner::class)
class SeriesPartTrashTest {
    private val harness = RepositoryHarness()
    private val repository = harness.repository
    private val expander = RecurrenceExpander(harness.zone)

    /** A Monday. */
    private val day = LocalDate.of(2026, 10, 12)

    @After
    fun tearDown() = harness.close()

    private suspend fun trash(): List<TrashedItemEntity> = harness.database.trashDao().all().sortedBy { it.occurrenceMillis }

    private fun at(days: Int, hour: Int = 10): Long = harness.millis(day.plusDays(days.toLong()), LocalTime(hour, 0))

    private suspend fun shown(event: EventEntity): List<Pair<Long, String>> =
        expander.expand(harness.event(event.resourceHref)!!, at(-400), at(800)).map { it.startsAtMillis to it.title }

    private suspend fun localSeries(rule: String = "FREQ=DAILY;COUNT=5", allDay: Boolean = false): EventEntity {
        repository.ensureLocalCalendar()
        repository.createEvent(
            eventPayload("Standup", day, if (allDay) null else LocalTime(10, 0), if (allDay) null else LocalTime(11, 0), allDay = allDay, recurrenceRule = rule),
        )
        return harness.eventsIn(LOCAL_COLLECTION).single()
    }

    private suspend fun restore(item: TrashedItemEntity) = repository.restoreTrashedItem(item.id)

    // --- Single dates ---------------------------------------------------------------------------

    @Test
    fun aDeletedDateIsListedAsItselfAndGoesBackIntoItsSeries() = runTest {
        val series = localSeries()
        repository.updateEventManualColor(series.uid, 0xFF336699.toInt())
        val before = shown(series)

        repository.deleteEventOccurrence(series.uid, at(2))

        assertEquals(before - (at(2) to "Standup"), shown(series))
        val item = trash().single()
        assertEquals(TrashScope.Single, item.scope)
        assertEquals("Standup", item.title)
        assertEquals(at(2), item.startMillis)
        assertEquals(at(2), item.occurrenceMillis)
        assertEquals(0xFF336699.toInt(), item.manualColor)
        val preview = repository.observeTrashedItemPreviews().first().single().event!!
        assertEquals(at(2), preview.startsAtMillis)
        assertEquals(at(2, 11), preview.endsAtMillis)
        assertNull(preview.recurrenceRule)
        assertFalse(preview.isRecurring)

        assertEquals(TrashRestoreResult.Restored(LOCAL_COLLECTION, "Lokal", inOriginalCalendar = true), restore(item))

        assertEquals(before, shown(series))
        assertNull(harness.event(series.resourceHref)!!.exDatesCsv)
        assertFalse(harness.resource(series.resourceHref)!!.rawIcs.contains("EXDATE"))
        assertEquals(1, harness.eventsIn(LOCAL_COLLECTION).size)
        assertTrue(trash().isEmpty())
    }

    @Test
    fun severalDeletedDatesAreSeparateItems() = runTest {
        val series = localSeries()
        listOf(0, 2, 3).forEach { repository.deleteEventOccurrence(series.uid, at(it)) }
        // A date that is already gone adds nothing.
        repository.deleteEventOccurrence(series.uid, at(2))

        assertEquals(listOf(at(0), at(2), at(3)), trash().map { it.startMillis })

        restore(trash()[1])

        assertEquals(listOf(at(1), at(2), at(4)), shown(series).map { it.first })
        assertEquals(listOf(at(0), at(3)), trash().map { it.startMillis })

        trash().forEach { restore(it) }

        assertEquals((0..4).map { at(it) }, shown(series).map { it.first })
    }

    @Test
    fun aDeletedAllDayDateGoesBack() = runTest {
        val series = localSeries("FREQ=WEEKLY;COUNT=4", allDay = true)
        val second = harness.startOfDay(day.plusDays(7))

        repository.deleteEventOccurrence(series.uid, second)

        val item = trash().single()
        assertFalse(item.hasTime)
        assertEquals(second, item.startMillis)
        assertEquals(3, shown(series).size)

        restore(item)

        assertEquals(4, shown(series).size)
    }

    @Test
    fun aChangedDateKeepsItsOwnTitleAndTime() = runTest {
        val series = localSeries()
        repository.updateEventOccurrence(series.uid, at(1), eventPayload("Retro", day.plusDays(1), LocalTime(15, 0), LocalTime(16, 0)))
        val before = shown(series)
        assertTrue(at(1, 15) to "Retro" in before)

        repository.deleteEventOccurrence(series.uid, at(1))

        val item = trash().single()
        assertEquals("Retro", item.title)
        assertEquals(at(1, 15), item.startMillis)
        assertEquals(at(1), item.occurrenceMillis)
        // Other apps would go on showing the changed date next to its EXDATE.
        assertFalse(harness.resource(series.resourceHref)!!.rawIcs.contains("RECURRENCE-ID"))
        assertEquals(before - (at(1, 15) to "Retro"), shown(series))

        restore(item)

        assertEquals(before, shown(series))
        assertTrue(harness.resource(series.resourceHref)!!.rawIcs.contains("RECURRENCE-ID"))
    }

    @Test
    fun aDateFollowsItsSeriesToANewTimeOfDay() = runTest {
        val series = localSeries()
        repository.deleteEventOccurrence(series.uid, at(2))
        repository.updateEvent(series.uid, eventPayload("Standup", day, LocalTime(8, 0), LocalTime(9, 0), recurrenceRule = "FREQ=DAILY;COUNT=5"))

        restore(trash().single())

        assertEquals((0..4).map { at(it, 8) }, shown(series).map { it.first })
        assertEquals(1, harness.eventsIn(LOCAL_COLLECTION).size)
    }

    @Test
    fun aDateThatNoLongerFitsItsSeriesBecomesASingleEvent() = runTest {
        val series = localSeries()
        repository.deleteEventOccurrence(series.uid, at(2))
        // Now only on Tuesdays; the deleted date was a Wednesday.
        repository.updateEvent(series.uid, eventPayload("Standup", day.plusDays(1), recurrenceRule = "FREQ=WEEKLY;COUNT=3"))
        val dates = shown(series)

        assertEquals(TrashRestoreResult.Restored(LOCAL_COLLECTION, "Lokal", inOriginalCalendar = true), restore(trash().single()))

        assertEquals(dates, shown(series))
        val single = harness.eventsIn(LOCAL_COLLECTION).single { it.resourceHref != series.resourceHref }
        assertNotEquals(series.uid, single.uid)
        assertEquals(at(2), single.startsAtMillis)
        assertFalse(single.isRecurring)
        assertTrue(trash().isEmpty())
    }

    @Test
    fun aDateOfADeletedSeriesBecomesASingleEventAndTheSeriesCanStillComeBack() = runTest {
        val series = localSeries()
        repository.deleteEventOccurrence(series.uid, at(2))
        repository.deleteEvent(series.uid)
        assertEquals(setOf(TrashScope.All, TrashScope.Single), trash().map { it.scope }.toSet())

        restore(trash().single { it.scope == TrashScope.Single })

        assertEquals(at(2), harness.eventsIn(LOCAL_COLLECTION).single().startsAtMillis)

        assertTrue(restore(trash().single()) is TrashRestoreResult.Restored)

        assertEquals(listOf(0, 1, 3, 4).map { at(it) }, shown(series).map { it.first })
        assertEquals(2, harness.eventsIn(LOCAL_COLLECTION).size)
    }

    @Test
    fun aDateGoesBackIntoItsSeriesAfterThatCameBackFromTheTrash() = runTest {
        val series = localSeries()
        repository.deleteEventOccurrence(series.uid, at(2))
        repository.deleteEvent(series.uid)
        restore(trash().single { it.scope == TrashScope.All })

        restore(trash().single())

        assertEquals((0..4).map { at(it) }, shown(series).map { it.first })
        assertEquals(1, harness.eventsIn(LOCAL_COLLECTION).size)
    }

    // --- This and following ---------------------------------------------------------------------

    @Test
    fun theRestOfASeriesIsOneItemAndComesBackWithItsChanges() = runTest {
        val series = localSeries("FREQ=DAILY;COUNT=6")
        repository.updateEventOccurrence(series.uid, at(4), eventPayload("Retro", day.plusDays(4), LocalTime(15, 0), LocalTime(16, 0)))
        repository.deleteEventOccurrence(series.uid, at(3))
        val before = shown(series)

        repository.deleteEventFollowing(series.uid, at(2))

        assertEquals(listOf(at(0), at(1)), shown(series).map { it.first })
        val item = trash().single { it.scope == TrashScope.Following }
        assertEquals(at(2), item.startMillis)
        val preview = repository.observeTrashedItemPreviews().first().single { it.item.id == item.id }.event!!
        assertEquals("FREQ=DAILY;COUNT=4", preview.recurrenceRule)
        assertEquals(
            listOf(at(2) to "Standup", at(4, 15) to "Retro", at(5) to "Standup"),
            expander.expand(preview, at(-1), at(100)).map { it.startsAtMillis to it.title },
        )

        assertTrue(restore(item) is TrashRestoreResult.Restored)

        assertEquals(before, shown(series))
        assertEquals("FREQ=DAILY;COUNT=6", harness.event(series.resourceHref)!!.recurrenceRule)
        assertEquals(1, harness.eventsIn(LOCAL_COLLECTION).size)

        // The date deleted before the cut still has its own way back.
        restore(trash().single())
        assertEquals(6, shown(series).size)
    }

    @Test
    fun theRestOfAnEndlessSeriesComesBack() = runTest {
        val series = localSeries("FREQ=WEEKLY;BYDAY=MO,TH;INTERVAL=2")
        val before = shown(series)
        val cut = before[5].first

        repository.deleteEventFollowing(series.uid, cut)
        val rest = repository.observeTrashedItemPreviews().first().single().event!!

        assertEquals(before.drop(5), expander.expand(rest, at(-400), at(800)).map { it.startsAtMillis to it.title })

        restore(trash().single())

        assertEquals(before, shown(series))
    }

    @Test
    fun theRestOfAChangedSeriesBecomesASeriesOfItsOwn() = runTest {
        val series = localSeries("FREQ=DAILY;COUNT=6")
        repository.deleteEventFollowing(series.uid, at(2))
        repository.updateEvent(series.uid, eventPayload("Standup", day, recurrenceRule = "FREQ=WEEKLY;COUNT=2"))

        restore(trash().single())

        assertEquals(listOf(at(0), at(7)), shown(series).map { it.first })
        val rest = harness.eventsIn(LOCAL_COLLECTION).single { it.resourceHref != series.resourceHref }
        assertEquals((2..5).map { at(it) }, shown(rest).map { it.first })
        assertNotEquals(series.uid, rest.uid)
    }

    @Test
    fun twoCutsComeBackInOrder() = runTest {
        val series = localSeries("FREQ=DAILY;COUNT=6")
        repository.deleteEventFollowing(series.uid, at(4))
        repository.deleteEventFollowing(series.uid, at(2))
        val (second, first) = trash()

        restore(second)
        assertEquals((0..3).map { at(it) }, shown(series).map { it.first })
        restore(first)
        assertEquals((0..5).map { at(it) }, shown(series).map { it.first })
    }

    @Test
    fun followingFromTheFirstDateTrashesTheWholeSeries() = runTest {
        val series = localSeries()

        repository.deleteEventFollowing(series.uid, at(0))

        assertEquals(TrashScope.All, trash().single().scope)
    }

    @Test
    fun editsThatReplaceDatesTrashNothing() = runTest {
        val series = localSeries()

        repository.updateEventOccurrence(series.uid, at(1), eventPayload("Changed", day.plusDays(1)))
        repository.updateEventFollowing(series.uid, at(3), eventPayload("Later", day.plusDays(3), recurrenceRule = "FREQ=DAILY;COUNT=2"))

        assertTrue(trash().isEmpty())
    }

    @Test
    fun emptyingAndExpiryCoverDatesToo() = runTest {
        val series = localSeries()
        repository.deleteEventOccurrence(series.uid, at(1))
        assertEquals(1, harness.components.trash.purgeExpired(trash().single().expiresAtMillis + 1))

        repository.deleteEventFollowing(series.uid, at(3))
        repository.emptyTrash()

        assertTrue(trash().isEmpty())
        assertEquals(listOf(at(0), at(2)), shown(series).map { it.first })
    }

    // --- CalDAV ---------------------------------------------------------------------------------

    private val server get() = harness.server
    private fun utc(date: Int, hour: Int = 8) = kotlin.time.Instant.parse("2026-10-${date.toString().padStart(2, '0')}T${hour.toString().padStart(2, '0')}:00:00Z").toEpochMilliseconds()

    /** Weekly from 5 October, 8:00 UTC; the second date is changed and carries data the app doesn't show. */
    private suspend fun remoteSeries(): String {
        val href = server.putRemote(
            server.eventsHref,
            "series.ics",
            SampleIcs.calendar(
                "BEGIN:VEVENT", "UID:remote-series", "DTSTAMP:20260901T000000Z", "DTSTART:20261005T080000Z", "DTEND:20261005T090000Z",
                "SUMMARY:Weekly", "RRULE:FREQ=WEEKLY;COUNT=4", "X-SERIES:kept", "END:VEVENT",
                "BEGIN:VEVENT", "UID:remote-series", "DTSTAMP:20260901T000000Z", "RECURRENCE-ID:20261012T080000Z", "DTSTART:20261012T120000Z",
                "DTEND:20261012T130000Z", "SUMMARY:Workshop", "ATTACH:https://example.test/slides.pdf", "END:VEVENT",
            ),
        )
        harness.addSyncedCalDavAccount()
        server.clearRequests()
        return href
    }

    @Test
    fun aDateRestoredBeforeTheUploadLeavesNoTraceOfTheDelete() = runTest {
        val href = remoteSeries()

        repository.deleteEventOccurrence("remote-series", utc(12))

        val item = trash().single()
        assertEquals("Workshop", item.title)
        assertTrue(item.rawIcs.unfoldedIcs().contains("ATTACH:https://example.test/slides.pdf"))
        assertFalse(harness.pendingMutations().single().payloadIcs!!.contains("RECURRENCE-ID"))

        restore(item)

        val queued = harness.pendingMutations().single()
        assertEquals(MutationAction.Put, queued.action)
        val payload = queued.payloadIcs!!.unfoldedIcs()
        assertFalse(payload.contains("EXDATE"))
        assertTrue(payload.contains("RECURRENCE-ID:20261012T080000Z"))
        assertTrue(payload.contains("SUMMARY:Workshop"))
        assertTrue(payload.contains("ATTACH:https://example.test/slides.pdf"))
        assertTrue(payload.contains("X-SERIES:kept"))

        repository.syncNow()

        assertTrue(harness.pendingMutations().isEmpty())
        val change = RecurrenceOverrideCodec.decodeEvents(harness.event(href)!!.recurrenceOverridesJson).single()
        assertEquals("Workshop", change.title)
        assertEquals(utc(12, 12), change.startsAtMillis)
    }

    @Test
    fun aRefreshOfTheNextcloudTrashBinKeepsDates() = runTest {
        server.trashBinEnabled = true
        val href = remoteSeries()
        repository.deleteEventOccurrence("remote-series", utc(19))
        repository.deleteEventFollowing("remote-series", utc(26))
        repository.syncNow()

        assertTrue(repository.refreshTrash())
        assertEquals(listOf(TrashScope.Single, TrashScope.Following), trash().map { it.scope })

        repository.deleteEvent("remote-series")
        repository.syncNow()

        val items = trash()
        assertEquals(3, items.size)
        assertEquals(TrashOrigin.ServerTrashBin, items.single { it.scope == TrashScope.All }.origin)

        // Back from the server's trash bin, the series takes its dates back.
        restore(items.single { it.scope == TrashScope.All })
        trash().forEach { assertTrue(restore(it) is TrashRestoreResult.Restored) }
        repository.syncNow()

        assertEquals(
            listOf(utc(5), utc(12, 12), utc(19), utc(26)),
            expander.expand(harness.event(href)!!, utc(1), utc(31)).map { it.startsAtMillis },
        )
        assertEquals(1, harness.eventsIn(server.eventsHref).size)
    }

    @Test
    fun aDateOfASeriesWhoseDeleteIsStillQueuedBecomesASingleEvent() = runTest {
        remoteSeries()
        repository.deleteEventOccurrence("remote-series", utc(12))
        repository.deleteEvent("remote-series")

        restore(trash().single { it.scope == TrashScope.Single })
        repository.syncNow()

        val single = harness.eventsIn(server.eventsHref).single()
        assertEquals("Workshop", single.title)
        assertEquals(utc(12, 12), single.startsAtMillis)
        assertTrue(harness.resource(single.resourceHref)!!.rawIcs.unfoldedIcs().contains("ATTACH:https://example.test/slides.pdf"))
    }

    @Test
    fun aDateTheSeriesHasAgainIsReported() = runTest {
        val href = remoteSeries()
        repository.deleteEventOccurrence("remote-series", utc(19))
        repository.syncNow()
        // Another device brings the date back.
        server.putRemote(server.eventsHref, "series.ics", SampleIcs.event("remote-series", "Weekly", rrule = "FREQ=WEEKLY;COUNT=4", sequence = 9))
        repository.syncNow()
        assertNull(harness.event(href)!!.exDatesCsv)

        assertEquals(TrashRestoreResult.AlreadyExists, restore(trash().single()))
    }

    @Test
    fun aDateFollowsItsSeriesToAnotherCalendar() = runTest {
        repository.ensureLocalCalendar()
        val series = localSeries()
        harness.addSyncedCalDavAccount()
        repository.deleteEventOccurrence(series.uid, at(1))
        repository.updateEvent(series.uid, eventPayload("Standup", day, collectionHref = server.eventsHref, recurrenceRule = "FREQ=DAILY;COUNT=5"))

        restore(trash().single())

        val moved = harness.eventsIn(server.eventsHref).single()
        assertEquals((0..4).map { at(it) }, shown(moved).map { it.first })
        assertTrue(harness.eventsIn(LOCAL_COLLECTION).isEmpty())
    }

    @Test
    fun aDateFollowsItsSeriesIntoTheCalendarItWasRestoredTo() = runTest {
        repository.ensureLocalCalendar()
        remoteSeries()
        repository.deleteEventOccurrence("remote-series", utc(19))
        repository.deleteEvent("remote-series")
        repository.syncNow()
        harness.database.collectionDao().delete(server.eventsHref)
        assertEquals(TrashRestoreResult.Restored(LOCAL_COLLECTION, "Lokal", inOriginalCalendar = false), restore(trash().single { it.scope == TrashScope.All }))

        restore(trash().single())

        val restored = harness.eventsIn(LOCAL_COLLECTION).single()
        assertEquals(
            listOf(utc(5), utc(12, 12), utc(19), utc(26)),
            expander.expand(restored, utc(1), utc(31)).map { it.startsAtMillis },
        )
    }

    @Test
    fun aDateStaysWithItsSeriesWhenTheMoveIsGivenUp() = runTest {
        val otherHref = "${server.homeHref}other/"
        server.addCollection(otherHref, "Other", setOf("VEVENT"))
        val href = remoteSeries()
        repository.deleteEventOccurrence("remote-series", utc(19))
        repository.syncNow()
        repository.updateEvent("remote-series", eventPayload("Weekly", LocalDate.of(2026, 10, 5), collectionHref = otherHref, recurrenceRule = "FREQ=WEEKLY;COUNT=4"))
        val destination = harness.eventsIn(otherHref).single().resourceHref
        server.respondNext("PUT", destination, times = 5) { MockResponse().setResponseCode(507) }
        runCatching { repository.syncNow() }
        repository.resolveConflictUsingServer(destination)
        repository.syncNow()

        restore(trash().single())

        assertEquals(
            listOf(utc(5), utc(12, 12), utc(19), utc(26)),
            expander.expand(harness.event(href)!!, utc(1), utc(31)).map { it.startsAtMillis },
        )
        assertTrue(harness.eventsIn(otherHref).isEmpty())
    }

    @Test
    fun aDateNeverGoesIntoTheSameSeriesInAnotherAccount() = runTest {
        val series = localSeries()
        repository.deleteEventOccurrence(series.uid, at(1))
        // The server has the same series, and it lacks that date too.
        val remote = server.putRemote(server.eventsHref, "same.ics", harness.resource(series.resourceHref)!!.rawIcs)
        repository.deleteEvent(series.uid)
        harness.addSyncedCalDavAccount()
        assertEquals(4, shown(harness.event(remote)!!).size)

        restore(trash().single { it.scope == TrashScope.Single })

        assertEquals(4, shown(harness.event(remote)!!).size)
        assertTrue(harness.pendingMutations().isEmpty())
        assertEquals(at(1), harness.eventsIn(LOCAL_COLLECTION).single().startsAtMillis)
    }

    // --- Device calendars -----------------------------------------------------------------------

    private suspend fun deviceSeries(): EventEntity {
        shadowOf(harness.context as Application).grantPermissions(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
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
        harness.database.collectionDao().upsertAll(
            listOf(
                CollectionEntity(
                    href = DEVICE_CALENDAR,
                    accountId = AndroidCalendarProviderClient.ANDROID_ACCOUNT_ID,
                    displayName = "Device",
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
        repository.createEvent(eventPayload("Standup", day, collectionHref = DEVICE_CALENDAR, recurrenceRule = "FREQ=DAILY;COUNT=5"))
        return harness.eventsIn(DEVICE_CALENDAR).single()
    }

    private fun EventEntity.providerId() = resourceHref.substringAfterLast('/').toLong()

    @Test
    fun aDeviceCalendarTakesADateBack() = runTest {
        val provider = FakeCalendarProvider.install()
        val series = deviceSeries()

        repository.deleteEventOccurrence(series.uid, at(1))
        assertEquals(2, provider.events.size)
        assertEquals(TrashScope.Single, trash().single().scope)

        assertTrue(restore(trash().single()) is TrashRestoreResult.Restored)

        assertEquals(setOf(series.providerId()), provider.events.keys)
        assertEquals(5, shown(series).size)
        assertTrue(trash().isEmpty())
    }

    @Test
    fun aDateThatADeviceCalendarHasSyncedComesBackAsAChangedDate() = runTest {
        val provider = FakeCalendarProvider.install()
        val series = deviceSeries()
        repository.deleteEventOccurrence(series.uid, at(1))
        val exceptionId = provider.events.keys.single { it != series.providerId() }
        provider.events.getValue(exceptionId).put(CalendarContract.Events._SYNC_ID, "server-7")

        restore(trash().single())

        val exception = provider.events.getValue(exceptionId)
        assertEquals("Standup", exception.getAsString(CalendarContract.Events.TITLE))
        assertEquals(CalendarContract.Events.STATUS_CONFIRMED, exception.getAsInteger(CalendarContract.Events.STATUS))
        assertEquals(at(1), exception.getAsLong(CalendarContract.Events.DTSTART))
        assertEquals(4, shown(series).size)
        assertEquals(at(1), harness.event("android-event-$exceptionId")!!.startsAtMillis)
    }

    @Test
    fun aDeviceCalendarTakesTheRestOfASeriesBack() = runTest {
        val provider = FakeCalendarProvider.install()
        val series = deviceSeries()

        repository.deleteEventFollowing(series.uid, at(2))
        assertEquals(2, shown(series).size)
        restore(trash().single())

        assertEquals("FREQ=DAILY;COUNT=5", provider.events.getValue(series.providerId()).getAsString(CalendarContract.Events.RRULE))
        assertEquals(5, shown(series).size)
        assertTrue(trash().isEmpty())
    }

    @Test
    fun datesFindADeviceSeriesThatCameBackUnderANewId() = runTest {
        val provider = FakeCalendarProvider.install()
        val series = deviceSeries()
        repository.deleteEventOccurrence(series.uid, at(1))
        repository.deleteEvent(series.uid)
        provider.events.clear()
        restore(trash().single { it.scope == TrashScope.All })
        val restored = harness.eventsIn(DEVICE_CALENDAR).single()
        assertNotEquals(series.uid, restored.uid)

        restore(trash().single())

        assertEquals(5, shown(restored).size)
        assertNull(provider.events.getValue(restored.providerId()).getAsString(CalendarContract.Events.EXDATE))
        assertEquals(1, harness.eventsIn(DEVICE_CALENDAR).size)
    }

    private companion object {
        const val DEVICE_CALENDAR = "${AndroidCalendarProviderClient.ANDROID_CALENDAR_PREFIX}7"
    }
}
