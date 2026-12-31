package com.kgs.calendar.data.mutation

import com.kgs.calendar.time.*
import kotlinx.datetime.*
import com.kgs.calendar.domain.time.orDeviceZone
import com.kgs.calendar.data.LocalWriteSupport
import com.kgs.calendar.data.canCreateResources
import com.kgs.calendar.data.canDeleteResources
import com.kgs.calendar.data.ical.EventRecurrenceOverride
import com.kgs.calendar.data.ical.IcalCodec
import com.kgs.calendar.data.ical.RecurrenceOverrideCodec
import com.kgs.calendar.data.local.KgsDatabase
import com.kgs.calendar.data.local.entity.CalendarResourceEntity
import com.kgs.calendar.data.local.entity.CollectionEntity
import com.kgs.calendar.data.local.entity.EventEntity
import com.kgs.calendar.data.newResourceHref
import com.kgs.calendar.data.newUid
import com.kgs.calendar.data.provider.AndroidCalendarProviderClient
import com.kgs.calendar.data.provider.AndroidProviderWriteShield
import com.kgs.calendar.data.toMinutesList
import com.kgs.calendar.data.trash.TrashSnapshots
import com.kgs.calendar.data.withRecurrenceUntilBefore
import com.kgs.calendar.domain.event.endDateInclusive
import com.kgs.calendar.domain.event.hasRecurrence
import com.kgs.calendar.domain.model.ComponentType
import com.kgs.calendar.domain.model.EventEditPayload
import com.kgs.calendar.domain.model.MutationAction
import com.kgs.calendar.domain.model.ParticipantJson
import com.kgs.calendar.domain.model.SourceType
import com.kgs.calendar.domain.model.normalizedReminderOffsets
import com.kgs.calendar.domain.source.isAndroidProviderCollection
import com.kgs.calendar.domain.source.isLocalCollectionHref
import com.kgs.calendar.domain.source.isReadOnlyCollection
import com.kgs.calendar.domain.sync.PendingOccurrenceScope
import com.kgs.calendar.domain.time.toDate
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import com.kgs.calendar.time.ZoneId
import com.kgs.calendar.time.ChronoUnit

/** Local event edits, routed to the Android calendar provider or queued for CalDAV upload. */
class EventMutations internal constructor(
    private val database: KgsDatabase,
    private val localWrites: LocalWriteSupport,
    private val androidCalendarProviderClient: AndroidCalendarProviderClient,
    private val icalCodec: IcalCodec,
    private val androidWriteShield: AndroidProviderWriteShield,
    private val trashSnapshots: TrashSnapshots,
    private val fixedZoneId: ZoneId?,
) {
    private val zoneId: ZoneId get() = fixedZoneId.orDeviceZone()

    private suspend fun writableEventCollectionOrNull(requestedHref: String?): CollectionEntity? {
        if (requestedHref == null) {
            return database.collectionDao().eventCollections()
                .firstOrNull { !it.isReadOnlyCollection() && it.canCreateResources() }
        }
        val requested = database.collectionDao().get(requestedHref) ?: return null
        if (requested.sourceType == SourceType.ReadOnlyUrl) {
            // Subscribed URL feeds never accept writes; fall back only to the private on-device
            // local calendar so nothing is silently uploaded to a remote account.
            return database.collectionDao().eventCollections()
                .firstOrNull { it.sourceType == SourceType.Local && !it.isReadOnlyCollection() && it.canCreateResources() }
        }
        if (requested.isReadOnlyCollection() || !requested.canCreateResources()) return null
        if (requested.supportsEvents) return requested
        // Stay strictly within the same account if the caller passed a writable non-event collection
        // (e.g. a task list); never silently redirect across accounts.
        return database.collectionDao().eventCollections()
            .firstOrNull { it.accountId == requested.accountId && !it.isReadOnlyCollection() && it.canCreateResources() }
    }

    suspend fun createEvent(payload: EventEditPayload) {
        val collection = writableEventCollectionOrNull(payload.collectionHref)
            ?: error("No writable event calendar has been synced yet.")
        val uid = newUid()
        val resourceHref = collection.newResourceHref(uid)
        val (start, end) = payload.timeSpanMillis()
        val event = EventEntity(
            uid = uid,
            collectionHref = collection.href,
            resourceHref = resourceHref,
            title = payload.title.ifBlank { "Untitled event" },
            description = payload.description?.ifBlank { null },
            location = payload.location?.ifBlank { null },
            locationMapVerified = payload.location?.takeIf { it.isNotBlank() }?.let { payload.locationMapVerified },
            startsAtMillis = start,
            endsAtMillis = end,
            allDay = payload.allDay,
            recurrenceRule = payload.recurrenceRule?.ifBlank { null },
            isRecurring = !payload.recurrenceRule.isNullOrBlank(),
            timezoneId = if (payload.allDay) null else zoneId.id,
            remindersCsv = payload.reminderMinutes.normalizedReminderOffsets().takeIf { it.isNotEmpty() }?.joinToString(","),
            status = payload.status?.ifBlank { null },
            classification = payload.classification?.ifBlank { null },
            transparency = payload.transparency?.ifBlank { null },
            categories = payload.categories?.ifBlank { null },
            organizerJson = payload.organizerJson,
            attendeesJson = payload.attendeesJson,
            color = collection.color,
            manualColor = payload.manualColor,
        ).sanitizedFor(collection)
        if (collection.isAndroidProviderCollection()) {
            insertAndroidEvent(collection, event)
            return
        }
        val raw = icalCodec.serializeEvent(event)
        localWrites.writeTransaction {
            localWrites.upsertLocalResource(collection.href, resourceHref, null, ComponentType.Event, uid, raw)
            database.eventDao().upsert(event)
            localWrites.enqueuePut(collection.href, resourceHref, ComponentType.Event, raw, null)
        }
    }

    suspend fun updateEventManualColor(uid: String, manualColor: Int?): Unit = localWrites.writeTransaction {
        val existing = database.eventDao().get(uid) ?: return@writeTransaction
        database.eventDao().upsert(existing.copy(manualColor = manualColor))
    }

    suspend fun updateEvent(uid: String, payload: EventEditPayload) {
        val existingCollectionHref = database.eventDao().get(uid)?.collectionHref ?: return
        localWrites.localWriteUnit(existingCollectionHref, payload.collectionHref) { updateEventUnit(uid, payload) }
    }

    private suspend fun updateEventUnit(uid: String, payload: EventEditPayload) {
        val existing = database.eventDao().get(uid) ?: return
        val resource = database.resourceDao().get(existing.resourceHref)
        val existingCollection = database.collectionDao().get(existing.collectionHref)
            ?: error("Calendar not found.")
        if (existingCollection.isReadOnlyCollection()) error("Read-only calendars cannot be edited.")
        val targetCollection = payload.collectionHref?.let {
            database.collectionDao().get(it) ?: error("Calendar not found.")
        } ?: existingCollection
        if (targetCollection.isReadOnlyCollection()) error("Read-only calendars cannot be edited.")
        val moved = targetCollection.href != existing.collectionHref
        if (moved && !targetCollection.supportsEvents) error("This calendar cannot hold events.")
        if (moved && !existingCollection.canDeleteResources()) error("Items cannot be removed from this calendar.")
        if (moved && !targetCollection.canCreateResources()) error("Items cannot be added to this calendar.")
        val targetIsAndroid = targetCollection.isAndroidProviderCollection()
        val existingIsAndroid = existingCollection.isAndroidProviderCollection()
        val uidCollision = moved && !targetIsAndroid &&
            database.eventDao().byUidInCollection(targetCollection.href, existing.uid) != null
        val targetUid = if (uidCollision) newUid() else existing.uid
        val resourceHref = when {
            targetIsAndroid -> existing.resourceHref
            moved -> freeResourceHref(targetCollection, targetUid)
            else -> existing.resourceHref
        }
        val (start, end) = payload.timeSpanMillis()
        val updated = existing.withExceptionsFollowing(existing.copy(
            uid = targetUid,
            collectionHref = targetCollection.href,
            resourceHref = resourceHref,
            title = payload.title.ifBlank { "Untitled event" },
            description = payload.description?.ifBlank { null },
            location = payload.location?.ifBlank { null },
            locationMapVerified = payload.location?.takeIf { it.isNotBlank() }?.let { payload.locationMapVerified },
            startsAtMillis = start,
            endsAtMillis = end,
            allDay = payload.allDay,
            recurrenceRule = payload.recurrenceRule?.ifBlank { null },
            isRecurring = !payload.recurrenceRule.isNullOrBlank() || !existing.rDatesCsv.isNullOrBlank(),
            timezoneId = if (payload.allDay) null else existing.timedZoneId(),
            remindersCsv = payload.reminderMinutes.normalizedReminderOffsets().takeIf { it.isNotEmpty() }?.joinToString(","),
            status = payload.status?.ifBlank { null },
            classification = payload.classification?.ifBlank { null },
            transparency = payload.transparency?.ifBlank { null },
            categories = payload.categories?.ifBlank { null },
            organizerJson = payload.organizerJson,
            attendeesJson = payload.attendeesJson,
            color = targetCollection.color,
            manualColor = payload.manualColor,
            sequence = existing.sequence + 1,
        )).sanitizedFor(targetCollection)
        if (existingIsAndroid && targetIsAndroid) {
            val eventId = androidCalendarProviderClient.eventIdFromHref(existing.resourceHref)
                ?: error("Android event id is missing.")
            val androidUpdated = updated.copy(resourceHref = existing.resourceHref, uid = existing.uid)
            androidCalendarProviderClient.updateEvent(eventId, targetCollection.androidCalendarId(), androidUpdated, previous = existing)
            localWrites.writeTransaction {
                localWrites.upsertLocalResource(androidUpdated.collectionHref, androidUpdated.resourceHref, null, ComponentType.Event, androidUpdated.uid, "android-provider:$eventId")
                database.eventDao().upsert(androidUpdated)
            }
            androidWriteShield.markLocalWrite(androidUpdated.resourceHref)
            return
        }
        if (!existingIsAndroid && targetIsAndroid) {
            val eventId = androidCalendarProviderClient.insertEvent(targetCollection.androidCalendarId(), updated)
            val androidEvent = updated.copy(
                uid = "android-event-$eventId",
                resourceHref = androidCalendarProviderClient.eventHref(eventId),
            )
            localWrites.writeTransaction {
                localWrites.upsertLocalResource(androidEvent.collectionHref, androidEvent.resourceHref, null, ComponentType.Event, androidEvent.uid, "android-provider:$eventId")
                database.eventDao().upsert(androidEvent)
                removeMoveSource(existing, resource)
            }
            androidWriteShield.markLocalWrite(androidEvent.resourceHref)
            return
        }
        // The stored resource goes along, so a move keeps what the app doesn't show.
        val raw = icalCodec.serializeEvent(updated, originalRawIcs = resource?.rawIcs?.takeIf { it.contains("BEGIN:VCALENDAR", ignoreCase = true) })
        localWrites.writeTransaction {
            if (moved) {
                // The source goes only after the server has acknowledged the destination.
                database.eventDao().deleteByResource(existing.resourceHref)
                val putId = localWrites.enqueuePut(updated.collectionHref, updated.resourceHref, ComponentType.Event, raw, null)
                localWrites.upsertLocalResource(updated.collectionHref, updated.resourceHref, null, ComponentType.Event, updated.uid, raw)
                if (existingIsAndroid) {
                    // The provider can't take part in the queue. The snapshot keeps the event
                    // recoverable when the server later refuses its new copy.
                    trashSnapshots.recordEvent(existing, existingCollection, rawIcs = null)
                } else {
                    removeMoveSource(existing, resource, dependsOnMutationId = putId)
                }
            } else {
                localWrites.upsertLocalResource(updated.collectionHref, updated.resourceHref, resource?.etag, ComponentType.Event, updated.uid, raw)
                localWrites.enqueuePut(updated.collectionHref, updated.resourceHref, ComponentType.Event, raw, resource?.etag)
            }
            database.eventDao().upsert(updated)
        }
        if (existingIsAndroid) {
            // After the commit: a failure here leaves both copies instead of none.
            val eventId = androidCalendarProviderClient.eventIdFromHref(existing.resourceHref)
                ?: error("Android event id is missing.")
            androidCalendarProviderClient.deleteEvent(eventId)
            localWrites.writeTransaction { database.resourceDao().delete(existing.resourceHref) }
            androidWriteShield.markLocalDelete(existing.resourceHref)
        }
    }

    /**
     * Takes the moved [event]'s old copy out of the local rows. On a remote calendar its resource
     * stays until the queued DELETE is through: that is what the DELETE's precondition and a
     * cancelled move need. Everywhere else nothing is queued, and it goes right away.
     */
    private suspend fun removeMoveSource(event: EventEntity, resource: CalendarResourceEntity?, dependsOnMutationId: Long? = null) {
        database.eventDao().deleteByResource(event.resourceHref)
        localWrites.enqueueDelete(event.collectionHref, event.resourceHref, ComponentType.Event, resource?.etag, dependsOnMutationId)
        if (database.pendingMutationDao().forResource(event.resourceHref).none { it.action == MutationAction.Delete }) {
            database.resourceDao().delete(event.resourceHref)
        }
    }

    suspend fun updateEventOccurrence(uid: String, occurrenceStartMillis: Long, payload: EventEditPayload) {
        val existingCollectionHref = database.eventDao().get(uid)?.collectionHref ?: return
        localWrites.localWriteUnit(
            existingCollectionHref,
            payload.collectionHref,
            writableEventCollectionOrNull(payload.collectionHref)?.href,
        ) { updateEventOccurrenceUnit(uid, occurrenceStartMillis, payload) }
    }

    private suspend fun updateEventOccurrenceUnit(uid: String, occurrenceStartMillis: Long, payload: EventEditPayload) {
        val existing = database.eventDao().get(uid) ?: return
        if (!existing.hasRecurrence()) {
            updateEvent(uid, payload)
            return
        }
        val existingCollection = database.collectionDao().get(existing.collectionHref)
            ?: error("Calendar not found.")
        if (existingCollection.isReadOnlyCollection()) error("Read-only calendars cannot be edited.")
        val targetCollection = payload.collectionHref?.let {
            database.collectionDao().get(it) ?: error("Calendar not found.")
        } ?: existingCollection
        if (targetCollection.isReadOnlyCollection()) error("Read-only calendars cannot be edited.")
        if (targetCollection.href != existing.collectionHref && !targetCollection.supportsEvents) error("This calendar cannot hold events.")
        if (targetCollection.href != existing.collectionHref || targetCollection.isAndroidProviderCollection()) {
            if (!targetCollection.canCreateResources()) error("Items cannot be added to this calendar.")
            deleteEventOccurrence(uid, occurrenceStartMillis)
            createEvent(payload.copy(collectionHref = targetCollection.href, recurrenceRule = null))
            return
        }
        val resource = database.resourceDao().get(existing.resourceHref)
        val (start, end) = payload.timeSpanMillis()
        val replacement = existing.copy(
            title = payload.title.ifBlank { "Untitled event" },
            description = payload.description?.ifBlank { null },
            location = payload.location?.ifBlank { null },
            startsAtMillis = start,
            endsAtMillis = end,
            allDay = payload.allDay,
            recurrenceRule = null,
            isRecurring = false,
            remindersCsv = payload.reminderMinutes.normalizedReminderOffsets().takeIf { it.isNotEmpty() }?.joinToString(","),
            status = payload.status?.ifBlank { null },
            classification = payload.classification?.ifBlank { null },
            transparency = payload.transparency?.ifBlank { null },
            categories = payload.categories?.ifBlank { null },
            organizerJson = payload.organizerJson,
            attendeesJson = payload.attendeesJson,
            timezoneId = if (payload.allDay) null else existing.timedZoneId(),
            manualColor = payload.manualColor,
        )
        val exDates = existing.exDatesCsv
            ?.split(',')
            ?.mapNotNull { it.trim().toLongOrNull() }
            ?.filterNot { it == occurrenceStartMillis }
        val updated = existing.copy(
            exDatesCsv = exDates?.takeIf { it.isNotEmpty() }?.joinToString(","),
            recurrenceOverridesJson = RecurrenceOverrideCodec.upsertEvent(
                existing.recurrenceOverridesJson,
                EventRecurrenceOverride.fromEvent(occurrenceStartMillis, replacement),
            ),
            sequence = existing.sequence + 1,
        )
        val raw = icalCodec.serializeEvent(updated, resource?.rawIcs)
        localWrites.writeTransaction {
            localWrites.upsertLocalResource(updated.collectionHref, updated.resourceHref, resource?.etag, ComponentType.Event, updated.uid, raw)
            database.eventDao().upsert(updated)
            localWrites.enqueuePut(updated.collectionHref, updated.resourceHref, ComponentType.Event, raw, resource?.etag, PendingOccurrenceScope.single(occurrenceStartMillis))
        }
    }

    suspend fun updateEventFollowing(uid: String, occurrenceStartMillis: Long, payload: EventEditPayload) {
        val existingCollectionHref = database.eventDao().get(uid)?.collectionHref ?: return
        localWrites.localWriteUnit(
            existingCollectionHref,
            payload.collectionHref,
            writableEventCollectionOrNull(payload.collectionHref)?.href,
        ) {
            val existing = database.eventDao().get(uid) ?: return@localWriteUnit
            if (!existing.hasRecurrence() || occurrenceStartMillis <= existing.startsAtMillis) {
                updateEvent(uid, payload)
                return@localWriteUnit
            }
            val existingCollection = database.collectionDao().get(existing.collectionHref)
                ?: error("Calendar not found.")
            if (existingCollection.isReadOnlyCollection()) error("Read-only calendars cannot be edited.")
            val targetCollection = payload.collectionHref?.let {
                database.collectionDao().get(it) ?: error("Calendar not found.")
            } ?: existingCollection
            if (targetCollection.isReadOnlyCollection()) error("Read-only calendars cannot be edited.")
            if (!targetCollection.supportsEvents) error("This calendar cannot hold events.")
            if (!targetCollection.canCreateResources()) error("Items cannot be added to this calendar.")
            deleteEventFollowing(uid, occurrenceStartMillis)
            createEvent(payload.copy(collectionHref = targetCollection.href))
        }
    }

    suspend fun moveTimedEvent(uid: String, date: LocalDate, startTime: LocalTime, endTime: LocalTime) {
        val existing = database.eventDao().get(uid) ?: return
        moveTimedEvent(uid, existing.startsAtMillis, date, startTime, endTime)
    }

    suspend fun moveTimedEvent(uid: String, occurrenceStartMillis: Long, date: LocalDate, startTime: LocalTime, endTime: LocalTime) {
        val existing = database.eventDao().get(uid) ?: return
        val payload = EventEditPayload(
            title = existing.title,
            collectionHref = existing.collectionHref,
            date = date,
            endDate = date,
            startTime = startTime,
            endTime = endTime,
            allDay = false,
            description = existing.description,
            location = existing.location,
            locationMapVerified = existing.locationMapVerified,
            manualColor = existing.manualColor,
            recurrenceRule = if (existing.recurrenceRule.isNullOrBlank()) existing.recurrenceRule else null,
            reminderMinutes = existing.remindersCsv.toMinutesList(),
            status = existing.status,
            classification = existing.classification,
            transparency = existing.transparency,
            categories = existing.categories,
            organizerJson = existing.organizerJson,
            attendeesJson = existing.attendeesJson,
        )
        if (!existing.hasRecurrence()) {
            updateEvent(uid, payload)
        } else {
            updateEventOccurrence(uid, occurrenceStartMillis, payload)
        }
    }

    suspend fun moveAllDayEvent(uid: String, occurrenceStartMillis: Long, date: LocalDate) {
        val existing = database.eventDao().get(uid) ?: return
        val currentStart = existing.startsAtMillis.toDate()
        val currentEnd = existing.endDateInclusive().coerceAtLeast(currentStart)
        val spanDays = ChronoUnit.DAYS.between(currentStart, currentEnd).coerceAtLeast(0L)
        val payload = EventEditPayload(
            title = existing.title,
            collectionHref = existing.collectionHref,
            date = date,
            endDate = date.plusDays(spanDays),
            startTime = null,
            endTime = null,
            allDay = true,
            description = existing.description,
            location = existing.location,
            locationMapVerified = existing.locationMapVerified,
            manualColor = existing.manualColor,
            recurrenceRule = if (existing.recurrenceRule.isNullOrBlank()) existing.recurrenceRule else null,
            reminderMinutes = existing.remindersCsv.toMinutesList(),
            status = existing.status,
            classification = existing.classification,
            transparency = existing.transparency,
            categories = existing.categories,
            organizerJson = existing.organizerJson,
            attendeesJson = existing.attendeesJson,
        )
        if (!existing.hasRecurrence()) {
            updateEvent(uid, payload)
        } else {
            updateEventOccurrence(uid, occurrenceStartMillis, payload)
        }
    }

    suspend fun setEventParticipation(uid: String, attendeeEmails: List<String>, partstat: String): Unit = localWrites.writeTransaction {
        val existing = database.eventDao().get(uid) ?: return@writeTransaction
        if (localWrites.isReadOnlyCollectionHref(existing.collectionHref) || localWrites.isAndroidProviderCollectionHref(existing.collectionHref)) return@writeTransaction
        val resource = database.resourceDao().get(existing.resourceHref)
        val updatedAttendees = ParticipantJson.withPartstat(existing.attendeesJson, attendeeEmails, partstat)
            ?: return@writeTransaction
        // A reply leaves SEQUENCE alone: only the organizer revises an invitation (RFC 5546).
        val updated = existing.copy(attendeesJson = updatedAttendees)
        val raw = icalCodec.serializeEvent(updated, resource?.rawIcs)
        localWrites.upsertLocalResource(updated.collectionHref, updated.resourceHref, resource?.etag, ComponentType.Event, updated.uid, raw)
        database.eventDao().upsert(updated)
        localWrites.enqueuePut(updated.collectionHref, updated.resourceHref, ComponentType.Event, raw, resource?.etag)
    }

    suspend fun copyEventTo(uid: String, collectionHref: String) {
        val existing = database.eventDao().get(uid) ?: return
        val targetCollection = database.collectionDao().get(collectionHref) ?: return
        if (!targetCollection.supportsEvents || targetCollection.isReadOnlyCollection() || !targetCollection.canCreateResources()) return
        val newUid = newUid()
        val resourceHref = targetCollection.newResourceHref(newUid)
        val event = existing.copy(
            uid = newUid,
            collectionHref = targetCollection.href,
            resourceHref = resourceHref,
            color = targetCollection.color,
            syncError = null,
        ).sanitizedFor(targetCollection)
        if (targetCollection.isAndroidProviderCollection()) {
            insertAndroidEvent(targetCollection, event)
            return
        }
        val raw = icalCodec.serializeEvent(event)
        localWrites.writeTransaction {
            localWrites.upsertLocalResource(event.collectionHref, event.resourceHref, null, ComponentType.Event, event.uid, raw)
            database.eventDao().upsert(event)
            localWrites.enqueuePut(event.collectionHref, event.resourceHref, ComponentType.Event, raw, null)
        }
    }

    /**
     * Deletes the whole event. With [moveToTrash] (every user delete) a snapshot goes to "Recently
     * deleted" together with the local delete; conversions to a task pass false.
     */
    suspend fun deleteEvent(uid: String, moveToTrash: Boolean = true) {
        val collectionHref = database.eventDao().get(uid)?.collectionHref ?: return
        localWrites.localWriteUnit(collectionHref) { deleteEventUnit(uid, moveToTrash) }
    }

    private suspend fun deleteEventUnit(uid: String, moveToTrash: Boolean) {
        val event = database.eventDao().get(uid) ?: return
        val collection = database.collectionDao().get(event.collectionHref) ?: return
        if (collection.isReadOnlyCollection() || !collection.canDeleteResources()) return
        if (localWrites.isAndroidProviderCollectionHref(event.collectionHref)) {
            val eventId = androidCalendarProviderClient.eventIdFromHref(event.resourceHref) ?: return
            // The snapshot is stored before the provider call, which can't join a transaction,
            // and is dropped again if the provider refuses the delete.
            val trashId = if (moveToTrash) {
                localWrites.writeTransaction { trashSnapshots.recordEvent(event, collection, rawIcs = null, providerEventId = eventId) }
            } else {
                null
            }
            try {
                androidCalendarProviderClient.deleteEvent(eventId)
            } catch (error: Throwable) {
                trashId?.let { database.trashDao().delete(it) }
                throw error
            }
            localWrites.writeTransaction {
                database.eventDao().deleteByResource(event.resourceHref)
                database.resourceDao().delete(event.resourceHref)
            }
            androidWriteShield.markLocalDelete(event.resourceHref)
            return
        }
        val resource = database.resourceDao().get(event.resourceHref)
        if (moveToTrash) trashSnapshots.recordEvent(event, collection, resource?.rawIcs)
        if (event.collectionHref.isLocalCollectionHref()) {
            database.eventDao().deleteByResource(event.resourceHref)
            database.resourceDao().delete(event.resourceHref)
        } else {
            localWrites.enqueueDelete(event.collectionHref, event.resourceHref, ComponentType.Event, resource?.etag)
        }
    }

    /**
     * Deletes a single occurrence of a recurring event by adding its start to the master's
     * EXDATE set. The rest of the series is untouched. Falls back to deleting the whole event
     * when it isn't actually recurring.
     */
    suspend fun deleteEventOccurrence(uid: String, occurrenceStartMillis: Long) {
        val collectionHref = database.eventDao().get(uid)?.collectionHref ?: return
        localWrites.localWriteUnit(collectionHref) { deleteEventOccurrenceUnit(uid, occurrenceStartMillis) }
    }

    private suspend fun deleteEventOccurrenceUnit(uid: String, occurrenceStartMillis: Long) {
        val existing = database.eventDao().get(uid) ?: return
        if (!existing.hasRecurrence()) {
            deleteEvent(uid)
            return
        }
        if (localWrites.isReadOnlyCollectionHref(existing.collectionHref)) error("Read-only calendars cannot be edited.")
        val resource = database.resourceDao().get(existing.resourceHref)
        val exSet = existing.exDatesCsv
            ?.split(',')
            ?.mapNotNull { it.trim().toLongOrNull() }
            ?.toMutableSet()
            ?: mutableSetOf()
        exSet += occurrenceStartMillis
        val updated = existing.copy(
            exDatesCsv = exSet.sorted().joinToString(","),
            sequence = existing.sequence + 1,
        )
        if (localWrites.isAndroidProviderCollectionHref(existing.collectionHref)) {
            cancelAndroidEventOccurrence(updated, occurrenceStartMillis)
            return
        }
        val raw = icalCodec.serializeEvent(updated, resource?.rawIcs)
        localWrites.upsertLocalResource(updated.collectionHref, updated.resourceHref, resource?.etag, ComponentType.Event, updated.uid, raw)
        localWrites.enqueuePut(updated.collectionHref, updated.resourceHref, ComponentType.Event, raw, resource?.etag, PendingOccurrenceScope.single(occurrenceStartMillis))
        database.eventDao().upsert(updated)
    }

    /**
     * Deletes the given occurrence and every later one by capping the RRULE with an UNTIL just
     * before this occurrence (and stripping any COUNT). When the cut lands on or before the very
     * first occurrence, the whole event is removed instead.
     */
    suspend fun deleteEventFollowing(uid: String, occurrenceStartMillis: Long) {
        val collectionHref = database.eventDao().get(uid)?.collectionHref ?: return
        localWrites.localWriteUnit(collectionHref) { deleteEventFollowingUnit(uid, occurrenceStartMillis) }
    }

    private suspend fun deleteEventFollowingUnit(uid: String, occurrenceStartMillis: Long) {
        val existing = database.eventDao().get(uid) ?: return
        if (!existing.hasRecurrence() || occurrenceStartMillis <= existing.startsAtMillis) {
            deleteEvent(uid)
            return
        }
        if (localWrites.isReadOnlyCollectionHref(existing.collectionHref)) error("Read-only calendars cannot be edited.")
        val resource = database.resourceDao().get(existing.resourceHref)
        val newRule = existing.recurrenceRule?.withRecurrenceUntilBefore(occurrenceStartMillis, existing.allDay, zoneId)
        val keptEx = existing.exDatesCsv
            ?.split(',')
            ?.mapNotNull { it.trim().toLongOrNull() }
            ?.filter { it < occurrenceStartMillis }
        val keptRDates = existing.rDatesCsv
            ?.split(',')
            ?.mapNotNull { it.trim().toLongOrNull() }
            ?.filter { it < occurrenceStartMillis }
        val updated = existing.copy(
            recurrenceRule = newRule,
            isRecurring = !newRule.isNullOrBlank() || !keptRDates.isNullOrEmpty(),
            exDatesCsv = keptEx?.takeIf { it.isNotEmpty() }?.joinToString(","),
            rDatesCsv = keptRDates?.takeIf { it.isNotEmpty() }?.joinToString(","),
            recurrenceOverridesJson = RecurrenceOverrideCodec.encodeEvents(
                RecurrenceOverrideCodec.decodeEvents(existing.recurrenceOverridesJson)
                    .filter { it.recurrenceIdMillis < occurrenceStartMillis },
            ),
            sequence = existing.sequence + 1,
        )
        if (localWrites.isAndroidProviderCollectionHref(existing.collectionHref)) {
            persistAndroidEventUpdate(updated)
            return
        }
        val raw = icalCodec.serializeEvent(updated, resource?.rawIcs)
        localWrites.upsertLocalResource(updated.collectionHref, updated.resourceHref, resource?.etag, ComponentType.Event, updated.uid, raw)
        localWrites.enqueuePut(updated.collectionHref, updated.resourceHref, ComponentType.Event, raw, resource?.etag, PendingOccurrenceScope.following(occurrenceStartMillis))
        database.eventDao().upsert(updated)
    }

    /**
     * Inserts [event] into the device calendar [collection] and stores the local rows for the new
     * provider event. [inLocalTransaction] runs in the same transaction as those rows.
     */
    internal suspend fun insertAndroidEvent(
        collection: CollectionEntity,
        event: EventEntity,
        inLocalTransaction: suspend () -> Unit = {},
    ) {
        val sanitized = event.copy(collectionHref = collection.href, color = collection.color).sanitizedFor(collection)
        val eventId = androidCalendarProviderClient.insertEvent(collection.androidCalendarId(), sanitized)
        val androidEvent = sanitized.copy(
            uid = "android-event-$eventId",
            resourceHref = androidCalendarProviderClient.eventHref(eventId),
            syncError = null,
        )
        localWrites.writeTransaction {
            localWrites.upsertLocalResource(collection.href, androidEvent.resourceHref, null, ComponentType.Event, androidEvent.uid, "android-provider:$eventId")
            database.eventDao().upsert(androidEvent)
            inLocalTransaction()
        }
        androidWriteShield.markLocalWrite(androidEvent.resourceHref)
    }

    /**
     * Start and end of the edited event. An end that is missing or before the start becomes one
     * day for all-day events and one hour for timed ones.
     */
    private fun EventEditPayload.timeSpanMillis(): Pair<Long, Long> {
        val startTime = startTime ?: DEFAULT_START_TIME
        val start = if (allDay) {
            date.atStartOfDay(zoneId).toInstant().toEpochMilli()
        } else {
            date.atTime(startTime).atZone(zoneId).toInstant().toEpochMilli()
        }
        val endDate = endDate ?: date
        val end = if (allDay) {
            endDate.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
        } else {
            endDate.atTime(endTime ?: startTime.plusHours(1)).atZone(zoneId).toInstant().toEpochMilli()
        }
        val validEnd = when {
            end > start -> end
            allDay -> date.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
            // An item that takes up no time stays that way; one hour is only for a missing end.
            end == start && this.endTime != null -> end
            else -> start + HOUR_MILLIS
        }
        return start to validEnd
    }

    /**
     * When a whole series moves, its exclusions and changed occurrences move with it: each keeps its
     * distance in days from the series start and takes the new time of day, so they still match an
     * occurrence. A rule that picks its own days (BYDAY, ...) only follows a new time of day.
     * Occurrences that were moved on their own keep their times.
     */
    private fun EventEntity.withExceptionsFollowing(updated: EventEntity): EventEntity {
        if (recurrenceRule.isNullOrBlank() || recurrenceRule != updated.recurrenceRule) return updated
        if (startsAtMillis == updated.startsAtMillis && allDay == updated.allDay) return updated
        if (updated.exDatesCsv.isNullOrBlank() && updated.recurrenceOverridesJson.isNullOrBlank()) return updated
        val oldZone = seriesZone()
        val newZone = updated.seriesZone()
        val oldStart = Instant.ofEpochMilli(startsAtMillis).atZone(oldZone).toLocalDateTime()
        val newStart = Instant.ofEpochMilli(updated.startsAtMillis).atZone(newZone).toLocalDateTime()
        val dayShift = ChronoUnit.DAYS.between(oldStart.toLocalDate(), newStart.toLocalDate())
        val rulePicksDays = recurrenceRule.split(';').any { part ->
            part.substringBefore('=').trim().uppercase() in DAY_PICKING_RULE_PARTS
        }
        if (rulePicksDays && dayShift != 0L) return updated
        fun shifted(millis: Long): Long {
            val date = Instant.ofEpochMilli(millis).atZone(oldZone).toLocalDate().plusDays(dayShift)
            val moved = if (updated.allDay) date.atStartOfDay(newZone) else date.atTime(newStart.toLocalTime()).atZone(newZone)
            return moved.toInstant().toEpochMilli()
        }
        val oldDuration = endsAtMillis - startsAtMillis
        val newDuration = updated.endsAtMillis - updated.startsAtMillis
        val exDates = updated.exDatesCsv?.split(',')?.mapNotNull { it.trim().toLongOrNull() }?.map(::shifted)
        val overrides = RecurrenceOverrideCodec.decodeEvents(updated.recurrenceOverridesJson).map { override ->
            val recurrenceId = shifted(override.recurrenceIdMillis)
            val movedOnItsOwn = override.startsAtMillis != override.recurrenceIdMillis ||
                override.endsAtMillis - override.startsAtMillis != oldDuration ||
                override.allDay != allDay
            if (movedOnItsOwn) {
                override.copy(recurrenceIdMillis = recurrenceId)
            } else {
                override.copy(
                    recurrenceIdMillis = recurrenceId,
                    startsAtMillis = recurrenceId,
                    endsAtMillis = recurrenceId + newDuration,
                    allDay = updated.allDay,
                    timezoneId = updated.timezoneId,
                )
            }
        }
        return updated.copy(
            exDatesCsv = exDates?.distinct()?.sorted()?.takeIf { it.isNotEmpty() }?.joinToString(","),
            recurrenceOverridesJson = RecurrenceOverrideCodec.encodeEvents(overrides),
        )
    }

    /** The zone a series' local times are counted in: all-day and floating ones use the device's. */
    private fun EventEntity.seriesZone(): ZoneId =
        timezoneId.takeUnless { allDay }?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: zoneId

    /** A timed event keeps its zone, or stays floating; an all-day one becoming timed gets the device's. */
    private fun EventEntity.timedZoneId(): String? = if (allDay) zoneId.id else timezoneId

    private fun CollectionEntity.androidCalendarId(): Long =
        externalId?.toLongOrNull()
            ?: androidCalendarProviderClient.calendarIdFromHref(href)
            ?: error("Android calendar id is missing.")

    private fun EventEntity.sanitizedFor(collection: CollectionEntity): EventEntity =
        if (!collection.isAndroidProviderCollection()) {
            this
        } else {
            copy(
                categories = null,
                organizerJson = null,
                attendeesJson = null,
            )
        }

    private suspend fun persistAndroidEventUpdate(event: EventEntity) {
        val collection = database.collectionDao().get(event.collectionHref)
            ?: error("Android calendar not found.")
        val eventId = androidCalendarProviderClient.eventIdFromHref(event.resourceHref)
            ?: error("Android event id is missing.")
        val sanitized = event.sanitizedFor(collection)
        androidCalendarProviderClient.updateEvent(eventId, collection.androidCalendarId(), sanitized, previous = database.eventDao().get(event.uid))
        localWrites.writeTransaction {
            localWrites.upsertLocalResource(sanitized.collectionHref, sanitized.resourceHref, null, ComponentType.Event, sanitized.uid, "android-provider:$eventId")
            database.eventDao().upsert(sanitized)
        }
        androidWriteShield.markLocalWrite(sanitized.resourceHref)
    }

    private suspend fun cancelAndroidEventOccurrence(eventWithExDate: EventEntity, occurrenceStartMillis: Long) {
        val collection = database.collectionDao().get(eventWithExDate.collectionHref)
            ?: error("Android calendar not found.")
        val eventId = androidCalendarProviderClient.eventIdFromHref(eventWithExDate.resourceHref)
            ?: error("Android event id is missing.")
        val durationMillis = (eventWithExDate.endsAtMillis - eventWithExDate.startsAtMillis)
            .coerceAtLeast(60L * 60L * 1000L)
        androidCalendarProviderClient.cancelRecurringInstance(
            eventId = eventId,
            calendarId = collection.androidCalendarId(),
            occurrenceStartMillis = occurrenceStartMillis,
            occurrenceEndMillis = occurrenceStartMillis + durationMillis,
            allDay = eventWithExDate.allDay,
        )
        val sanitized = eventWithExDate.sanitizedFor(collection)
        localWrites.writeTransaction {
            localWrites.upsertLocalResource(sanitized.collectionHref, sanitized.resourceHref, null, ComponentType.Event, sanitized.uid, "android-provider:$eventId")
            database.eventDao().upsert(sanitized)
        }
        androidWriteShield.markLocalWrite(sanitized.resourceHref)
    }

    private suspend fun freeResourceHref(collection: CollectionEntity, uid: String): String {
        val preferred = collection.newResourceHref(uid)
        if (database.resourceDao().get(preferred) == null &&
            database.eventDao().byResource(preferred) == null &&
            database.taskDao().byResource(preferred) == null
        ) {
            return preferred
        }
        var candidate = collection.newResourceHref(newUid())
        while (database.resourceDao().get(candidate) != null ||
            database.eventDao().byResource(candidate) != null ||
            database.taskDao().byResource(candidate) != null
        ) {
            candidate = collection.newResourceHref(newUid())
        }
        return candidate
    }

    private companion object {
        val DAY_PICKING_RULE_PARTS = setOf("BYDAY", "BYMONTHDAY", "BYYEARDAY", "BYWEEKNO", "BYMONTH", "BYSETPOS")
        const val HOUR_MILLIS = 60L * 60L * 1000L
        val DEFAULT_START_TIME: LocalTime = LocalTime.of(9, 0)
    }
}
