package com.kgs.calendar.data

import com.kgs.calendar.time.*
import kotlinx.datetime.*
import com.kgs.calendar.data.account.CalendarSourceManager
import com.kgs.calendar.data.account.SourceImage
import com.kgs.calendar.data.account.SourceImageKeys
import com.kgs.calendar.data.local.entity.AccountEntity
import com.kgs.calendar.data.local.entity.CalendarResourceEntity
import com.kgs.calendar.data.local.entity.CollectionEntity
import com.kgs.calendar.data.local.entity.EventEntity
import com.kgs.calendar.data.local.entity.PendingMutationEntity
import com.kgs.calendar.data.local.entity.TaskEntity
import com.kgs.calendar.data.local.entity.TrashedItemEntity
import com.kgs.calendar.data.mutation.EventMutations
import com.kgs.calendar.data.mutation.TaskMutations
import com.kgs.calendar.data.query.CalendarQueries
import com.kgs.calendar.data.search.CalendarSearchMode
import com.kgs.calendar.data.sync.SyncConflictResolver
import com.kgs.calendar.data.sync.SyncOrchestrator
import com.kgs.calendar.data.sync.SyncRepairs
import com.kgs.calendar.data.trash.TrashBin
import com.kgs.calendar.data.trash.TrashRestoreResult
import com.kgs.calendar.data.trash.TrashedItemPreview
import com.kgs.calendar.domain.model.CalendarOccurrenceId
import com.kgs.calendar.domain.model.EventEditPayload
import com.kgs.calendar.domain.model.TaskEditPayload
import com.kgs.calendar.domain.source.CollectionVisibility
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime

/**
 * Facade over the calendar data components. It keeps the historical API for existing callers;
 * new code should depend on the specific component instead.
 */
class CalendarRepository(
    private val queries: CalendarQueries,
    private val eventMutations: EventMutations,
    private val taskMutations: TaskMutations,
    private val sources: CalendarSourceManager,
    private val syncOrchestrator: SyncOrchestrator,
    private val repairs: SyncRepairs,
    private val trash: TrashBin,
    private val conflicts: SyncConflictResolver,
) {
    fun observeAccount(): Flow<AccountEntity?> = queries.observeAccount()

    fun observeAccounts(): Flow<List<AccountEntity>> = queries.observeAccounts()

    fun observeCollections(): Flow<List<CollectionEntity>> = queries.observeCollections()

    fun observeEvents(startMillis: Long, endMillis: Long): Flow<List<EventEntity>> =
        queries.observeEvents(startMillis, endMillis)

    suspend fun eventsSnapshot(startMillis: Long, endMillis: Long): List<EventEntity> =
        queries.eventsSnapshot(startMillis, endMillis)

    fun searchEvents(
        query: String,
        mode: CalendarSearchMode,
        rangeStartMillis: Long,
        rangeEndMillis: Long,
    ): Flow<List<EventEntity>> = queries.searchEvents(query, mode, rangeStartMillis, rangeEndMillis)

    fun searchTasks(
        query: String,
        mode: CalendarSearchMode,
        rangeStartMillis: Long,
        rangeEndMillis: Long,
    ): Flow<List<TaskEntity>> = queries.searchTasks(query, mode, rangeStartMillis, rangeEndMillis)

    fun observeDatedTasks(startMillis: Long, endMillis: Long): Flow<List<TaskEntity>> =
        queries.observeDatedTasks(startMillis, endMillis)

    suspend fun datedTasksSnapshot(startMillis: Long, endMillis: Long): List<TaskEntity> =
        queries.datedTasksSnapshot(startMillis, endMillis)

    fun observeInboxTasks(): Flow<List<TaskEntity>> = queries.observeInboxTasks()

    fun observeScheduledOpenTasks(todayStartMillis: Flow<Long>): Flow<List<TaskEntity>> =
        queries.observeScheduledOpenTasks(todayStartMillis)

    fun observeMissedTaskOccurrences(todayStartMillis: Flow<Long>): Flow<List<TaskEntity>> =
        queries.observeMissedTaskOccurrences(todayStartMillis)

    suspend fun missedTaskOccurrencesSnapshot(todayStartMillis: Long): List<TaskEntity> =
        queries.missedTaskOccurrencesSnapshot(todayStartMillis)

    suspend fun inboxTasksSnapshot(): List<TaskEntity> = queries.inboxTasksSnapshot()

    suspend fun scheduledOpenTasksSnapshot(): List<TaskEntity> = queries.scheduledOpenTasksSnapshot()

    suspend fun allTasksSnapshot(): List<TaskEntity> = queries.allTasksSnapshot()

    suspend fun taskListSnapshot(todayStartMillis: Long): List<TaskEntity> = queries.taskListSnapshot(todayStartMillis)

    fun currentOpenTaskOccurrence(master: TaskEntity, todayStartMillis: Long): TaskEntity? =
        queries.currentOpenTaskOccurrence(master, todayStartMillis)

    fun observeCompletedTasks(): Flow<List<TaskEntity>> = queries.observeCompletedTasks()

    fun observePendingMutationCount(): Flow<Int> = queries.observePendingMutationCount()

    fun observePendingMutations(): Flow<List<PendingMutationEntity>> = queries.observePendingMutations()

    fun observeProblemResources(): Flow<List<CalendarResourceEntity>> = queries.observeProblemResources()

    fun observeProblemEvents(): Flow<List<EventEntity>> = queries.observeProblemEvents()

    fun observeProblemTasks(): Flow<List<TaskEntity>> = queries.observeProblemTasks()

    suspend fun startLoginFlow(serverUrl: String) = sources.startLoginFlow(serverUrl)

    suspend fun completeLoginFlow(
        pollEndpoint: String,
        token: String,
        expectedServerUrl: String? = null,
    ): AccountEntity = sources.completeLoginFlow(pollEndpoint, token, expectedServerUrl)

    suspend fun saveManualAccount(
        serverUrl: String,
        username: String,
        appPassword: String,
        approvedOrigins: Set<String> = emptySet(),
    ): AccountEntity = sources.saveManualAccount(serverUrl, username, appPassword, approvedOrigins)

    suspend fun approveAccountOrigin(accountId: String, origin: String) = sources.approveAccountOrigin(accountId, origin)

    fun credentialsReadable(): Boolean = sources.credentialsReadable()

    fun resetUnreadableCredentials() = sources.resetUnreadableCredentials()

    suspend fun addReadOnlyCalendar(url: String, displayName: String? = null): AccountEntity =
        sources.addReadOnlyCalendar(url, displayName)

    fun hasAndroidCalendarPermissions(): Boolean = sources.hasAndroidCalendarPermissions()

    suspend fun enableAndroidCalendars(includeDisabledProviderCalendars: Boolean = false): AccountEntity =
        sources.enableAndroidCalendars(includeDisabledProviderCalendars)

    suspend fun refreshAndroidCalendarsIfEnabled(
        removeStale: Boolean = false,
        includeDisabledProviderCalendars: Boolean = false,
    ) = sources.refreshAndroidCalendarsIfEnabled(removeStale, includeDisabledProviderCalendars)

    suspend fun hiddenOrNotSyncedAndroidCalendars(): List<String> = sources.hiddenOrNotSyncedAndroidCalendars()

    suspend fun isAndroidProviderEnabled(): Boolean = sources.isAndroidProviderEnabled()

    suspend fun shouldBlockInitialAndroidProviderRefresh(): Boolean = sources.shouldBlockInitialAndroidProviderRefresh()

    suspend fun ensureLocalCalendar() = sources.ensureLocalCalendar()

    suspend fun renameAccount(accountId: String, displayName: String) = sources.renameAccount(accountId, displayName)

    suspend fun updateAccount(accountId: String, displayName: String, serverUrl: String, username: String, appPassword: String?) =
        sources.updateAccount(accountId, displayName, serverUrl, username, appPassword)

    suspend fun deleteAccount(accountId: String, purgeRecentlyDeleted: Boolean = false) =
        sources.deleteAccount(accountId, purgeRecentlyDeleted)

    /** Images of sources (synced) and sidebar groups (picked by the user), by [SourceImageKeys] key. */
    fun observeSourceImages(): Flow<Map<String, SourceImage>> = sources.sourceImages.images

    /** Stores [bytes] as the image of [key]; false when they are not an image. */
    suspend fun saveSourceImage(key: String, bytes: ByteArray): Boolean =
        withContext(Dispatchers.IO) { sources.sourceImages.save(key, bytes) }

    suspend fun deleteSourceImage(key: String) = withContext(Dispatchers.IO) { sources.sourceImages.delete(key) }

    /** Moves the image of [from] to [to] unless [to] has one; [from] is removed either way. */
    suspend fun moveSourceImage(from: String, to: String) = withContext(Dispatchers.IO) { sources.sourceImages.move(from, to) }

    suspend fun reparseLocalResources() = repairs.reparseLocalResources()

    suspend fun reparseLocalTaskResources() = repairs.reparseLocalTaskResources()

    suspend fun syncNow(
        includeDisabledProviderCalendars: Boolean = false,
        forceFullCalDavRefresh: Boolean = false,
    ) = syncOrchestrator.syncNow(includeDisabledProviderCalendars, forceFullCalDavRefresh)

    /** Keeps this device's version of an item whose upload hit a conflict and uploads it. */
    suspend fun resolveConflictKeepingLocal(resourceHref: String) = conflicts.keepLocal(resourceHref)

    /** Drops this device's unsent change to an item whose upload hit a conflict for the server's version. */
    suspend fun resolveConflictUsingServer(resourceHref: String) = conflicts.useServer(resourceHref)

    /** Uploads every change still waiting in the outbox. */
    suspend fun pushAllPendingChanges() = syncOrchestrator.pushAllPendingChanges()

    suspend fun pushPendingChangesCreatedSince(startedAtMillis: Long) =
        syncOrchestrator.pushPendingChangesCreatedSince(startedAtMillis)

    suspend fun createEvent(payload: EventEditPayload) = eventMutations.createEvent(payload)

    suspend fun updateEventManualColor(uid: String, manualColor: Int?) = eventMutations.updateEventManualColor(uid, manualColor)

    suspend fun updateEvent(uid: String, payload: EventEditPayload) = eventMutations.updateEvent(uid, payload)

    suspend fun updateEventOccurrence(uid: String, occurrenceStartMillis: Long, payload: EventEditPayload) =
        eventMutations.updateEventOccurrence(uid, occurrenceStartMillis, payload)

    suspend fun updateEventFollowing(uid: String, occurrenceStartMillis: Long, payload: EventEditPayload) =
        eventMutations.updateEventFollowing(uid, occurrenceStartMillis, payload)

    suspend fun moveTimedEvent(uid: String, date: LocalDate, startTime: LocalTime, endTime: LocalTime) =
        eventMutations.moveTimedEvent(uid, date, startTime, endTime)

    suspend fun moveTimedEvent(uid: String, occurrenceStartMillis: Long, date: LocalDate, startTime: LocalTime, endTime: LocalTime) =
        eventMutations.moveTimedEvent(uid, occurrenceStartMillis, date, startTime, endTime)

    suspend fun moveAllDayEvent(uid: String, occurrenceStartMillis: Long, date: LocalDate) =
        eventMutations.moveAllDayEvent(uid, occurrenceStartMillis, date)

    suspend fun setEventParticipation(uid: String, attendeeEmails: List<String>, partstat: String) =
        eventMutations.setEventParticipation(uid, attendeeEmails, partstat)

    suspend fun copyEventTo(uid: String, collectionHref: String) = eventMutations.copyEventTo(uid, collectionHref)

    suspend fun createTask(payload: TaskEditPayload) = taskMutations.createTask(payload)

    suspend fun updateTaskManualColor(uid: String, manualColor: Int?) = taskMutations.updateTaskManualColor(uid, manualColor)

    suspend fun updateTask(uid: String, payload: TaskEditPayload) = taskMutations.updateTask(uid, payload)

    suspend fun updateTaskOccurrence(uid: String, occurrenceStartMillis: Long, payload: TaskEditPayload) =
        taskMutations.updateTaskOccurrence(uid, occurrenceStartMillis, payload)

    suspend fun updateTaskFollowing(uid: String, occurrenceStartMillis: Long, payload: TaskEditPayload) =
        taskMutations.updateTaskFollowing(uid, occurrenceStartMillis, payload)

    suspend fun setTaskCompleted(resourceHref: String, completed: Boolean) = taskMutations.setTaskCompleted(resourceHref, completed)

    suspend fun setTaskStatus(resourceHref: String, status: String) = taskMutations.setTaskStatus(resourceHref, status)

    suspend fun setTaskOccurrenceStatus(resourceHref: String, occurrenceStartMillis: Long, status: String) =
        taskMutations.setTaskOccurrenceStatus(resourceHref, occurrenceStartMillis, status)

    suspend fun setTaskPriority(uid: String, priority: Int) = taskMutations.setTaskPriority(uid, priority)

    suspend fun setTaskProgress(uid: String, progress: Int) = taskMutations.setTaskProgress(uid, progress)

    suspend fun moveTimedTask(uid: String, date: LocalDate, startTime: LocalTime, endTime: LocalTime) =
        taskMutations.moveTimedTask(uid, date, startTime, endTime)

    suspend fun moveTimedTask(uid: String, occurrenceStartMillis: Long, date: LocalDate, startTime: LocalTime, endTime: LocalTime) =
        taskMutations.moveTimedTask(uid, occurrenceStartMillis, date, startTime, endTime)

    suspend fun moveAllDayTask(uid: String, occurrenceStartMillis: Long, date: LocalDate) =
        taskMutations.moveAllDayTask(uid, occurrenceStartMillis, date)

    suspend fun copyTaskTo(uid: String, collectionHref: String) = taskMutations.copyTaskTo(uid, collectionHref)

    suspend fun deleteTask(uid: String, moveToTrash: Boolean = true) = taskMutations.deleteTask(uid, moveToTrash)

    suspend fun deleteEvent(uid: String, moveToTrash: Boolean = true) = eventMutations.deleteEvent(uid, moveToTrash)

    /** "Recently deleted": local snapshots and Nextcloud trash bin items in one list, newest delete first. */
    fun observeTrashedItems(): Flow<List<TrashedItemEntity>> = trash.observeItems()

    /** The same list with each item's event or task read back for display with the usual cards. */
    fun observeTrashedItemPreviews(): Flow<List<TrashedItemPreview>> = trash.observePreviews()

    suspend fun trashedItem(id: Long): TrashedItemEntity? = trash.item(id)

    /** Re-reads the Nextcloud trash bins, e.g. when the trash is opened; false if a server couldn't be reached. */
    suspend fun refreshTrash(): Boolean = trash.refresh()

    suspend fun restoreTrashedItem(id: Long): TrashRestoreResult = trash.restore(id)

    suspend fun deleteTrashedItemPermanently(id: Long) = trash.deletePermanently(id)

    suspend fun emptyTrash() = trash.empty()

    suspend fun purgeExpiredTrash() = trash.purgeExpired()

    suspend fun deleteEventOccurrence(uid: String, occurrenceStartMillis: Long) =
        eventMutations.deleteEventOccurrence(uid, occurrenceStartMillis)

    suspend fun deleteEventFollowing(uid: String, occurrenceStartMillis: Long) =
        eventMutations.deleteEventFollowing(uid, occurrenceStartMillis)

    suspend fun repairInvalidTaskSchedules() = repairs.repairInvalidTaskSchedules()

    suspend fun setCollectionEnabled(href: String, enabled: Boolean) = sources.setCollectionEnabled(href, enabled)

    suspend fun applyCollectionOrder(hrefs: List<String>) = sources.applyCollectionOrder(hrefs)

    suspend fun updateCollectionAppearance(href: String, displayName: String, customColor: Int?) =
        sources.updateCollectionAppearance(href, displayName, customColor)

    suspend fun updateCollectionAppearanceLocally(href: String, displayName: String, customColor: Int?) =
        sources.updateCollectionAppearanceLocally(href, displayName, customColor)

    suspend fun pushCollectionAppearance(href: String) = sources.pushCollectionAppearance(href)

    suspend fun createCalDavCalendar(
        accountId: String,
        displayName: String,
        color: Int?,
        supportsEvents: Boolean,
        supportsTasks: Boolean,
    ) = sources.createCalDavCalendar(accountId, displayName, color, supportsEvents, supportsTasks)

    suspend fun deleteCalDavCalendar(href: String) = sources.deleteCalDavCalendar(href)

    suspend fun reminderCandidates(
        visibility: CollectionVisibility = CollectionVisibility(),
    ): Pair<List<EventEntity>, List<TaskEntity>> = queries.reminderCandidates(visibility)

    suspend fun ownAddressesByCollection(): Map<String, Set<String>> = queries.ownAddressesByCollection()

    suspend fun isReminderStillVisible(occurrenceId: CalendarOccurrenceId, visibility: CollectionVisibility): Boolean? =
        queries.isReminderStillVisible(occurrenceId, visibility)

    suspend fun isReminderDeliverable(occurrenceId: CalendarOccurrenceId, visibility: CollectionVisibility): Boolean =
        queries.isReminderDeliverable(occurrenceId, visibility)

    suspend fun notificationCandidates(nowMillis: Long, windowEndMillis: Long): Pair<List<EventEntity>, List<TaskEntity>> =
        queries.notificationCandidates(nowMillis, windowEndMillis)

    fun expandEventReminders(master: EventEntity, fromMillis: Long, toMillis: Long): List<EventEntity> =
        queries.expandEventReminders(master, fromMillis, toMillis)

    fun expandEventReminderOccurrences(master: EventEntity, fromMillis: Long, toMillis: Long) =
        queries.expandEventReminderOccurrences(master, fromMillis, toMillis)

    fun expandTaskReminders(master: TaskEntity, fromMillis: Long, toMillis: Long): List<TaskEntity> =
        queries.expandTaskReminders(master, fromMillis, toMillis)

    fun expandTaskReminderOccurrences(master: TaskEntity, fromMillis: Long, toMillis: Long) =
        queries.expandTaskReminderOccurrences(master, fromMillis, toMillis)

    suspend fun eventByResource(resourceHref: String): EventEntity? = queries.eventByResource(resourceHref)

    suspend fun taskByResource(resourceHref: String): TaskEntity? = queries.taskByResource(resourceHref)
}
