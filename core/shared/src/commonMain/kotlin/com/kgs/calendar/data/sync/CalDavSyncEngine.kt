package com.kgs.calendar.data.sync

import com.kgs.calendar.time.*
import kotlinx.datetime.*
import com.kgs.calendar.domain.time.orDeviceZone
import com.kgs.calendar.platform.DatabaseException
import com.kgs.calendar.data.DEFAULT_COLORS
import com.kgs.calendar.data.LOCAL_COLLECTION_PREFIX
import com.kgs.calendar.data.LocalWriteSupport
import com.kgs.calendar.data.READ_ONLY_PREFIX
import com.kgs.calendar.data.account.SourceImageKeys
import com.kgs.calendar.data.account.SourceImageStore
import com.kgs.calendar.data.ical.IcalCodec
import com.kgs.calendar.data.ical.ParsedCalendarComponent
import com.kgs.calendar.data.isCalDavScheduleInbox
import com.kgs.calendar.data.local.KgsDatabase
import com.kgs.calendar.data.local.entity.AccountEntity
import com.kgs.calendar.data.local.entity.CalendarResourceEntity
import com.kgs.calendar.data.local.entity.CollectionEntity
import com.kgs.calendar.data.local.entity.withValidIcalSchedule
import com.kgs.calendar.data.normalizedIcsText
import com.kgs.calendar.data.remote.CalDavCollectionCapabilities
import com.kgs.calendar.data.remote.CalDavHttpClient
import com.kgs.calendar.data.remote.CalDavTrashBinSupport
import com.kgs.calendar.data.remote.RemoteCollection
import com.kgs.calendar.data.remote.RemoteResource
import com.kgs.calendar.data.remote.RemoteResourceData
import com.kgs.calendar.data.remote.isTransientFailure
import com.kgs.calendar.data.remote.isConnectionFailure
import com.kgs.calendar.data.remote.HttpStatusException
import com.kgs.calendar.data.remote.isOnlySyncConflicts
import com.kgs.calendar.data.secure.CredentialsStore
import com.kgs.calendar.data.secure.StoredCredentials
import com.kgs.calendar.domain.model.ComponentType
import com.kgs.calendar.domain.model.MutationAction
import com.kgs.calendar.json.JSONObject
import com.kgs.calendar.platform.parseUri
import com.kgs.calendar.platform.resolveUri
import com.kgs.calendar.platform.toHttpUrlOrNull
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import com.kgs.calendar.time.ZoneId
import com.kgs.calendar.domain.model.SourceType
import com.kgs.calendar.domain.model.SyncState

/** Two-way CalDAV sync of one account: ETag repair, upload of queued changes, discovery and collection pulls. */
class CalDavSyncEngine internal constructor(
    private val database: KgsDatabase,
    private val credentialsStore: CredentialsStore,
    private val calDavClient: CalDavHttpClient,
    private val icalCodec: IcalCodec,
    private val localWrites: LocalWriteSupport,
    private val uploader: PendingMutationUploader,
    private val fixedZoneId: ZoneId?,
    private val sourceImages: SourceImageStore = SourceImageStore.None,
    private val reconciliationGuard: RemoteReconciliationGuard? = null,
) : CalendarSourceSyncEngine {
    private val zoneId: ZoneId get() = fixedZoneId.orDeviceZone()

    /** Every account the other engines don't claim is a CalDAV account, so this engine must be asked last. */
    override fun handles(account: AccountEntity): Boolean = true

    override suspend fun sync(account: AccountEntity, options: SourceSyncOptions): Boolean {
        val credentials = credentialsStore.get(account.id) ?: error("Missing account credentials. Reconnect this calendar account.")
        database.accountDao().updateSyncState(SyncState.Syncing, null, account.lastSyncAtMillis, account.id)
        repairMissingCalDavEtags(credentials, account.id)
        // A rejected upload stays queued and marked on its resource; it must not keep remote changes away.
        val uploadFailure = try {
            uploader.pushPending(credentials, account.id)
            null
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            if (error.isConnectionFailure()) throw error
            PendingUploadException(error)
        }
        try {
            pullAccount(account, credentials, options)
        } catch (pullError: Throwable) {
            uploadFailure?.let(pullError::addSuppressed)
            throw pullError
        }
        // A conflict is shown on its item, where the user settles it; it does not fail the source.
        uploadFailure?.takeUnless { it.isOnlySyncConflicts() }?.let { throw it }
        database.accountDao().updateSyncState(SyncState.Idle, null, nowMillis(), account.id)
        refreshNextcloudAvatar(account, credentials)
        return true
    }

    /** The Nextcloud user's picture as the source image, checked once a day; failures are ignored. */
    private suspend fun refreshNextcloudAvatar(account: AccountEntity, credentials: StoredCredentials) {
        val calendarHome = database.accountDao().get(account.id)?.calendarHomeUrl ?: account.calendarHomeUrl
        if (calendarHome?.contains(NEXTCLOUD_DAV_PATH) != true) return
        val key = SourceImageKeys.account(account.id)
        val now = nowMillis()
        if (!sourceImages.isRefreshDue(key, now, AVATAR_REFRESH_INTERVAL_MILLIS)) return
        try {
            val avatar = calDavClient.fetchNextcloudAvatar(credentials.serverUrl, credentials.username, credentials.appPassword, origins = credentials.origins)
                ?: return
            // The generated letter avatar adds nothing to the initial the app already shows.
            if (avatar.isCustom) sourceImages.save(key, avatar.bytes) else sourceImages.delete(key)
            sourceImages.markChecked(key, now)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            // The picture is decoration; the next sync tries again.
        }
    }

    /**
     * Pulls one stored calendar without discovery, e.g. right after an item was restored on the
     * server. It goes incremental when the calendar supports sync-collection and lists all ETags
     * otherwise. Returns false when the calendar isn't a synced CalDAV calendar or has no login.
     */
    internal suspend fun syncStoredCollection(collectionHref: String): Boolean {
        val collection = database.collectionDao().get(collectionHref)
            ?.takeIf { it.sourceType == SourceType.CalDav && it.isEnabled && it.href.isAllowedCalDavHref() }
            ?: return false
        val credentials = credentialsStore.get(collection.accountId) ?: return false
        val supportsSyncCollection = collection.capabilitiesJson
            ?.let { runCatching { JSONObject(it).optBoolean("supportsSyncCollection", false) }.getOrNull() } == true
        val stored = RemoteCollection(
            href = collection.href,
            displayName = collection.remoteDisplayName ?: collection.displayName,
            color = collection.sourceColor,
            supportsEvents = collection.supportsEvents,
            supportsTasks = collection.supportsTasks,
            syncToken = collection.syncToken,
            // No ctag: this pull must not be skipped as unchanged. The next full sync stores a fresh one.
            ctag = null,
            readOnly = collection.readOnly,
            capabilities = CalDavCollectionCapabilities(
                supportedReports = if (supportsSyncCollection) setOf("sync-collection") else emptySet(),
            ),
        )
        syncCollection(credentials, collection, stored)
        return true
    }

    /**
     * Settles a conflict in favour of the server: downloads the item and, only once its version is
     * here and readable, replaces the local one and drops the queued changes [expectedMutationIds]
     * in one transaction. When the server no longer has the item, the local one goes instead. Any
     * failure leaves the queue and the local item as they were. Needed besides the normal pull
     * because an incremental sync wouldn't list a version that arrived while the change was queued.
     */
    internal suspend fun replaceWithServerVersion(collectionHref: String, resourceHref: String, expectedMutationIds: Set<Long>) {
        if (!collectionHref.isAllowedCalDavHref() || !resourceHref.isAllowedCalDavHref()) {
            error("Invalid calendar resource.")
        }
        val collection = database.collectionDao().get(collectionHref) ?: error("Calendar not found.")
        val existingBeforeFetch = database.resourceDao().get(resourceHref)
        if (existingBeforeFetch != null && existingBeforeFetch.collectionHref != collection.href) {
            error("Resource belongs to another calendar.")
        }
        val credentials = credentialsStore.get(collection.accountId) ?: error("Missing account credentials. Reconnect this calendar account.")
        val remote = try {
            calDavClient.getResourceWithEtag(credentials.serverUrl, resourceHref, credentials.username, credentials.appPassword, credentials.origins)
        } catch (error: HttpStatusException) {
            if (error.statusCode != 404 && error.statusCode != 410) throw error
            localWrites.writeTransaction {
                if (!ownsOrCanClaimResource(collection.href, resourceHref)) return@writeTransaction
                dropQueuedChanges(resourceHref, expectedMutationIds)
                database.eventDao().deleteByResource(resourceHref)
                database.taskDao().deleteByResource(resourceHref)
                database.resourceDao().delete(resourceHref)
            }
            return
        }
        val outcome = parsedDownload(remote.calendarData, collection, resourceHref, remote.etag)
        if (outcome is DownloadOutcome.Failed) throw outcome.error
        check((outcome as DownloadOutcome.Parsed).parsed != null) { "The server's version of this item can't be read." }
        localWrites.writeTransaction {
            dropQueuedChanges(resourceHref, expectedMutationIds)
            val download = RemoteCalDavDownload(
                remote = RemoteResource(resourceHref, remote.etag),
                localHref = resourceHref,
                etag = remote.etag,
                outcome = outcome,
            )
            applyRemoteCalDavDownload(collection, download)
        }
    }

    /** Runs in the transaction replacing the item, so a change queued meanwhile survives the attempt. */
    private suspend fun dropQueuedChanges(resourceHref: String, expectedMutationIds: Set<Long>) {
        val queued = database.pendingMutationDao().forResource(resourceHref)
        check(queued.map { it.id }.toSet() == expectedMutationIds) { "This item changed again. Review it and try once more." }
        queued.forEach { database.pendingMutationDao().delete(it) }
    }

    private suspend fun pullAccount(account: AccountEntity, credentials: StoredCredentials, options: SourceSyncOptions) {
        val discovery = calDavClient.discoverAccount(
            serverUrl = credentials.serverUrl,
            username = credentials.username,
            appPassword = credentials.appPassword,
            origins = credentials.origins,
        )
        val credentials = credentials.withDiscoveredDavOrigin(discovery.calendarHomeUrl)
            .also { if (it != credentials) credentialsStore.save(account.id, it) }
        database.accountDao().updateCalDavDiscovery(
            id = account.id,
            principalUrl = discovery.principalUrl,
            calendarHomeUrl = discovery.calendarHomeUrl,
            // The trash bin check is not part of discovery; keep it until it is due again.
            capabilitiesJson = CalDavTrashBinSupport.carryOver(
                previousJson = database.accountDao().get(account.id)?.capabilitiesJson ?: account.capabilitiesJson,
                into = discovery.toCapabilitiesJson(),
            ),
        )
        val discoveredCollections = calDavClient.discoverCollections(
            discovery = discovery,
            username = credentials.username,
            appPassword = credentials.appPassword,
            origins = credentials.origins,
        )
        val previousCollectionsByHref = database.collectionDao().forAccount(account.id).associateBy { it.href }
        val previousByPath = previousCollectionsByHref.values.associateBy { it.href.davHrefKey() }
        val remoteCollections = discoveredCollections
            .filter { it.href.isAllowedCalDavHref() }
            .mapNotNull { remote ->
                val owned = previousByPath[remote.href.davHrefKey()]
                val taken = database.collectionDao().get(remote.href)?.accountId?.let { it != account.id } == true
                val href = owned?.href ?: if (taken) resolveUri(credentials.origins.davOrigin ?: credentials.serverUrl, remote.href) else remote.href
                if (!href.isAllowedCalDavHref()) return@mapNotNull null
                check(database.collectionDao().get(href)?.accountId?.let { it != account.id } != true) {
                    "This calendar is already connected through another account."
                }
                remote.copy(href = href)
            }
        val collectionEntities = remoteCollections.mapIndexed { index, remote ->
            val existing = previousCollectionsByHref[remote.href]
            val automaticColor = remote.color
                ?: existing?.automaticColor
                ?: existing?.color?.takeIf { existing.customColor == null }
                ?: DEFAULT_COLORS[index % DEFAULT_COLORS.size]
            CollectionEntity(
                href = remote.href,
                accountId = account.id,
                displayName = existing?.customDisplayName ?: remote.displayName,
                color = existing?.customColor ?: automaticColor,
                supportsEvents = remote.supportsEvents,
                supportsTasks = remote.supportsTasks,
                // These are local cursors. Advancing them before a successful sync can
                // permanently skip changes returned with the advertised server token.
                syncToken = existing?.syncToken,
                ctag = existing?.ctag,
                isEnabled = existing?.isEnabled ?: true,
                sortOrder = existing?.sortOrder ?: index,
                readOnly = remote.readOnly,
                remoteDisplayName = remote.displayName,
                customDisplayName = existing?.customDisplayName,
                automaticColor = automaticColor,
                sourceColor = remote.color,
                customColor = existing?.customColor,
                sourceType = SourceType.CalDav,
                externalId = remote.href,
                capabilitiesJson = JSONObject(remote.capabilities.toJson())
                    .put(RECONCILIATION_VERSION_KEY, existing?.reconciliationVersion() ?: 0).toString(),
            )
        }
        localWrites.writeTransaction {
            database.collectionDao().upsertAll(collectionEntities.filter { it != previousCollectionsByHref[it.href] })
            collectionEntities.forEach { collection ->
                database.eventDao().updateColorForCollection(collection.href, collection.color)
                database.taskDao().updateColorForCollection(collection.href, collection.color)
            }
            localWrites.removeStaleRemoteCollections(account.id, collectionEntities.map { it.href }.toSet(), reconciliationGuard)
        }
        var firstCollectionError: Throwable? = null
        collectionEntities
            .filter { it.isEnabled }
            .forEach { collection ->
                val remote = remoteCollections.firstOrNull { it.href.davHrefKey() == collection.href.davHrefKey() }
                try {
                    syncCollection(credentials, collection, remote, forceFullRefresh = options.forceFullCalDavRefresh)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Throwable) {
                    if (error.isConnectionFailure()) throw error
                    if (firstCollectionError == null) firstCollectionError = error else firstCollectionError!!.addSuppressed(error)
                }
            }
        firstCollectionError?.let { throw it }
    }

    /** Pulls [collection], following a truncated sync-collection answer page by page. */
    private suspend fun syncCollection(
        credentials: StoredCredentials,
        collection: CollectionEntity,
        discovered: RemoteCollection?,
        forceFullRefresh: Boolean = false,
    ) {
        var current = collection
        var forceFull = forceFullRefresh
        repeat(MAX_SYNC_COLLECTION_PAGES) {
            // Each page commits with its token, so the next sync resumes after the page budget.
            val nextToken = syncCollectionPage(credentials, current, discovered, forceFull) ?: return
            current = database.collectionDao().get(collection.href) ?: current.copy(syncToken = nextToken)
            forceFull = false
        }
    }

    /** One pull. Returns the token to continue from when the server truncated its answer. */
    private suspend fun syncCollectionPage(
        credentials: StoredCredentials,
        collection: CollectionEntity,
        discovered: RemoteCollection?,
        forceFullRefresh: Boolean,
    ): String? {
        if (!collection.href.isAllowedCalDavHref()) return null
        val davBaseUrl = credentials.origins.davOrigin ?: credentials.serverUrl
        val localResources = database.resourceDao().statesIn(collection.href)
        val reconcileFull = forceFullRefresh || (collection.reconciliationVersion() < RECONCILIATION_VERSION &&
            (collection.syncToken != null || collection.ctag != null || localResources.isNotEmpty()))
        val localByKey = localResources.associateBy { it.href.davHrefKey() }
        val pendingMutations = database.pendingMutationDao().allForAccount(collection.accountId)
            .filter { it.collectionHref == collection.href }
        val pendingDeletes = pendingMutations
            .asSequence()
            .filter { it.action == MutationAction.Delete }
            .map { it.resourceHref.davHrefKey() }
            .toSet()
        val pendingPuts = pendingMutations
            .asSequence()
            .filter { it.action == MutationAction.Put }
            .map { it.resourceHref.davHrefKey() }
            .toSet()

        val incremental = if (
            !reconcileFull &&
            collection.syncToken != null &&
            discovered?.capabilities?.supportsSyncCollection == true
        ) {
            calDavClient.syncCollection(
                serverUrl = credentials.serverUrl,
                collectionHref = collection.href,
                previousSyncToken = collection.syncToken,
                username = credentials.username,
                appPassword = credentials.appPassword,
                origins = credentials.origins,
            )
        } else {
            null
        }

        if (
            !reconcileFull &&
            incremental == null &&
            // An invalid sync token requires a full listing even if the ctag is unchanged.
            !(collection.syncToken != null && discovered?.capabilities?.supportsSyncCollection == true) &&
            collection.ctag != null &&
            discovered?.ctag != null &&
            collection.ctag == discovered.ctag &&
            localResources.none { it.syncError != null }
        ) {
            return null
        }

        val queriedResources = if (
            incremental == null &&
            reconcileFull &&
            (collection.supportsTasks || collection.isCalDavScheduleInbox()) &&
            collection.sourceType == SourceType.CalDav
        ) {
            try {
                calDavClient.queryResources(
                    serverUrl = credentials.serverUrl,
                    collectionHref = collection.href,
                    componentName = ComponentType.Task.value,
                    username = credentials.username,
                    appPassword = credentials.appPassword,
                    origins = credentials.origins,
                ).filter { it.href.isWithinCollectionHref(collection.href, davBaseUrl) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                if (error.preventsBatchFallback()) throw error
                emptyList()
            }
        } else {
            emptyList()
        }
        val listedResources = (incremental?.changedResources ?: calDavClient.listResources(
            collectionHref = collection.href,
            serverUrl = credentials.serverUrl,
            username = credentials.username,
            appPassword = credentials.appPassword,
            origins = credentials.origins,
        )).filter { it.href.isWithinCollectionHref(collection.href, davBaseUrl) }
        // An incremental sync lists nothing new for a version quarantined earlier; ask for it again.
        val retriedQuarantined = if (incremental != null) {
            localResources.filter { it.quarantinedEtag != null && it.href !in incremental.deletedHrefs }
                .map { RemoteResource(it.href, it.quarantinedEtag) }
        } else {
            emptyList()
        }
        val remoteResources = (listedResources + retriedQuarantined + queriedResources.map { RemoteResource(it.href, it.etag) })
            .filter { it.href.isWithinCollectionHref(collection.href, davBaseUrl) }
            .map { remote ->
                if (parseUri(collection.href).isAbsolute) remote.copy(href = resolveUri(collection.href, remote.href)) else remote
            }
            .filter { it.href.isAllowedCalDavHref() && it.href.isWithinCollectionHref(collection.href, davBaseUrl) }
            .distinctBy { it.href.davHrefKey() }
        val remoteByKey = remoteResources.associateBy { it.href.davHrefKey() }
        val changedResources = remoteResources.filter { remote ->
            val key = remote.href.davHrefKey()
            if (key in pendingDeletes || !shouldApplyRemoteCalDavState(key, pendingPuts)) return@filter false
            val local = localByKey[key]
            // After the upgrade reconciliation, unchanged ETags avoid downloading our own uploads.
            reconcileFull || local == null || local.etag == null || local.syncError != null || remote.etag == null || local.etag != remote.etag
        }
        val queriedByHref = queriedResources.associateBy { it.href.davHrefKey() }
        val multigetByHref = changedResources
            .filterNot { it.href.davHrefKey() in queriedByHref }
            .chunked(RESOURCE_MULTIGET_BATCH_SIZE)
            .mapSideBySide(PARALLEL_DOWNLOADS) { batch ->
                // Unsupported batch reports may fall back to GET; outages must not fan out.
                try {
                    calDavClient.multigetResources(
                        serverUrl = credentials.serverUrl,
                        collectionHref = collection.href,
                        hrefs = batch.map { it.href },
                        username = credentials.username,
                        appPassword = credentials.appPassword,
                        origins = credentials.origins,
                    ).filter { it.href.isWithinCollectionHref(collection.href, davBaseUrl) }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Throwable) {
                    if (error.preventsBatchFallback()) throw error
                    emptyList()
                }
            }
            .flatten()
            .associateBy { it.href.davHrefKey() }
        val fetchedByHref = multigetByHref + queriedByHref

        val downloads = changedResources.mapNotNull { remote ->
            val local = localByKey[remote.href.davHrefKey()]
            val fetched = fetchedByHref[remote.href.davHrefKey()]
            if (!reconcileFull && local != null && local.syncError == null && fetched?.etag != null && fetched.etag == local.etag) return@mapNotNull null
            val localHref = local?.href ?: remote.href
            if (!localHref.isAllowedCalDavHref()) return@mapNotNull null
            val outcome = downloadOutcome(credentials, collection, remote.href, localHref, fetched)
            RemoteCalDavDownload(remote, localHref, fetched?.etag ?: remote.etag, outcome)
        }
        val deletedKeys = incremental?.deletedHrefs
            ?.filter { it.isWithinCollectionHref(collection.href, davBaseUrl) }
            ?.map { it.davHrefKey() }
            ?.toSet()
            ?: localByKey.keys.minus(remoteByKey.keys)

        // Everything above talks to the server; the batch and the sync markers that cover it are stored atomically.
        val inferredDeletes = incremental == null
        localWrites.writeTransaction {
            downloads.forEach { download -> applyRemoteCalDavDownload(collection, download) }
            val removable = deletedKeys.mapNotNull(localByKey::get).filter { deletedResource ->
                shouldApplyRemoteCalDavState(deletedResource.href.davHrefKey(), pendingPuts) &&
                    database.pendingMutationDao().forResource(deletedResource.href).none { it.action == MutationAction.Put }
            }
            // A listing that merely lacks items proves less than a tombstone from the server.
            if (inferredDeletes) {
                reconciliationGuard?.beforeRemoving(
                    collection, removable.mapNotNull { database.resourceDao().get(it.href) }, totalResources = localResources.size,
                )
            }
            removable.forEach { deletedResource ->
                val deletedHref = deletedResource.href
                if (!ownsOrCanClaimResource(collection.href, deletedHref)) return@forEach
                // The server has confirmed the absence a queued DELETE was after.
                database.pendingMutationDao().deleteForResource(deletedHref)
                database.eventDao().deleteByResource(deletedHref)
                database.taskDao().deleteByResource(deletedHref)
                database.resourceDao().delete(deletedHref)
            }
            // A resource that could not be downloaded for now is only listed again while the old markers stand.
            if (downloads.none { (it.outcome as? DownloadOutcome.Failed)?.retryable == true }) {
                database.collectionDao().updateCapabilitiesJson(
                    collection.href,
                    JSONObject(collection.capabilitiesJson ?: "{}")
                        .put(RECONCILIATION_VERSION_KEY, RECONCILIATION_VERSION).toString(),
                )
                database.collectionDao().updateSyncMarkers(
                    href = collection.href,
                    syncToken = incremental?.syncToken ?: discovered?.syncToken,
                    ctag = if (incremental?.truncated == true) collection.ctag else discovered?.ctag,
                )
            }
        }
        val failures = downloads.mapNotNull { (it.outcome as? DownloadOutcome.Failed)?.takeIf { it.retryable }?.error }
        failures.firstOrNull()?.let { first ->
            failures.drop(1).filter { it !== first }.forEach(first::addSuppressed)
            throw first
        }
        return incremental?.takeIf { it.truncated }?.syncToken
    }

    /** Falls back to a plain GET for resources the batch requests did not return. */
    private suspend fun downloadOutcome(
        credentials: StoredCredentials,
        collection: CollectionEntity,
        remoteHref: String,
        localHref: String,
        fetched: RemoteResourceData?,
    ): DownloadOutcome {
        val response = fetched ?: try {
            calDavClient.getResourceWithEtag(credentials.serverUrl, remoteHref, credentials.username, credentials.appPassword, credentials.origins)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            if (error.isConnectionFailure()) throw error
            return DownloadOutcome.Failed(error, retryable = error.isRetryableFetchFailure())
        }
        return parsedDownload(response.calendarData, collection, localHref, response.etag)
    }

    private fun parsedDownload(raw: String, collection: CollectionEntity, localHref: String, etag: String? = null): DownloadOutcome =
        try {
            DownloadOutcome.Parsed(raw, icalCodec.parse(raw, collection.href, localHref, collection.color), etag)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            DownloadOutcome.Failed(error, retryable = false)
        }

    private suspend fun applyRemoteCalDavDownload(collection: CollectionEntity, download: RemoteCalDavDownload) {
        val localHref = download.localHref
        if (!localHref.isAllowedCalDavHref()) return
        if (!ownsOrCanClaimResource(collection.href, localHref)) return
        // A local edit queued while this batch was downloading wins; the push path reconciles it with the server.
        if (database.pendingMutationDao().forResource(localHref).isNotEmpty()) return
        // A temporary fetch failure says nothing about the cached item's validity. Keep both its
        // body and matching ETag intact; the held collection cursor and account error trigger retry.
        if ((download.outcome as? DownloadOutcome.Failed)?.retryable == true) return
        val raw = (download.outcome as? DownloadOutcome.Parsed)?.raw
        val effectiveEtag = (download.outcome as? DownloadOutcome.Parsed)?.etag ?: download.remote.etag
        try {
            val parsed = when (val outcome = download.outcome) {
                is DownloadOutcome.Parsed -> outcome.parsed
                is DownloadOutcome.Failed -> throw outcome.error
            }
            if (parsed == null) {
                quarantineRemoteVersion(
                    collectionHref = collection.href,
                    resourceHref = localHref,
                    etag = effectiveEtag,
                    remoteRawIcs = raw,
                    error = "Import failed: no supported VEVENT or VTODO component was found.",
                )
                return
            }
            localWrites.upsertLocalResource(collection.href, localHref, effectiveEtag, parsed.componentType, parsed.uid, raw.orEmpty())
            parsed.event?.let {
                val existingEvent = database.eventDao().byResource(localHref)
                database.eventDao().upsert(it.copy(manualColor = it.manualColor ?: existingEvent?.manualColor))
                database.taskDao().deleteByResource(localHref)
            }
            parsed.task?.let {
                val mergedTask = it.copy(manualColor = database.taskDao().byResource(localHref)?.manualColor)
                    .withValidIcalSchedule()
                if (mergedTask != it) {
                    localWrites.upsertLocalResource(collection.href, localHref, effectiveEtag, parsed.componentType, parsed.uid, icalCodec.serializeTask(mergedTask))
                }
                database.taskDao().upsert(mergedTask)
                database.eventDao().deleteByResource(localHref)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: DatabaseException) {
            // A failed write must abort the whole batch instead of committing it as an import error.
            throw error
        } catch (error: Throwable) {
            quarantineRemoteVersion(
                collectionHref = collection.href,
                resourceHref = localHref,
                etag = effectiveEtag,
                remoteRawIcs = raw,
                error = "Import failed: ${error.message ?: error::class.simpleName}",
            )
        }
    }

    /**
     * Fills in the ETag of resources whose upload returned none. The body is fetched with it: when it
     * no longer matches our local copy, another client changed the resource after our upload, so it is
     * applied like any other remote change instead of being marked as already held.
     */
    private suspend fun repairMissingCalDavEtags(credentials: StoredCredentials, accountId: String) {
        database.collectionDao().forAccount(accountId)
            .filter { it.sourceType == SourceType.CalDav && it.isEnabled && it.href.isAllowedCalDavHref() }
            .forEach { collection ->
                database.resourceDao().missingEtagForCollection(collection.href)
                    .forEach { resource ->
                        if (!resource.href.isAllowedCalDavHref()) return@forEach
                        // A remote ETag cannot become the base of an unsent local edit.
                        if (database.pendingMutationDao().forResource(resource.href).isNotEmpty()) return@forEach
                        val fetched = try {
                            calDavClient.getResourceWithEtag(
                                serverUrl = credentials.serverUrl,
                                href = resource.href,
                                username = credentials.username,
                                appPassword = credentials.appPassword,
                                origins = credentials.origins,
                            )
                        } catch (error: CancellationException) {
                            throw error
                        } catch (error: Throwable) {
                            if (error.isTransientFailure()) throw error
                            return@forEach
                        }
                        val etag = fetched.etag ?: return@forEach
                        val holdsFetchedContent = fetched.calendarData.normalizedIcsText() == resource.rawIcs.normalizedIcsText()
                        if (holdsFetchedContent) {
                            localWrites.writeTransaction {
                                if (database.pendingMutationDao().forResource(resource.href).isEmpty()) {
                                    database.resourceDao().markSynced(resource.href, etag)
                                }
                            }
                            return@forEach
                        }
                        val download = RemoteCalDavDownload(
                            remote = RemoteResource(resource.href, etag),
                            localHref = resource.href,
                            etag = etag,
                            outcome = parsedDownload(fetched.calendarData, collection, resource.href, etag),
                        )
                        localWrites.writeTransaction { applyRemoteCalDavDownload(collection, download) }
                    }
            }
    }

    /**
     * Keeps a remote version this app can't read. A known item stays at its last good version, with
     * that body and ETag still paired, so editing it can't pass If-Match and overwrite what the
     * server has now. An unknown item has nothing to show; its row just holds the remote payload.
     */
    private suspend fun quarantineRemoteVersion(
        collectionHref: String,
        resourceHref: String,
        etag: String?,
        remoteRawIcs: String?,
        error: String,
    ) {
        if (!resourceHref.isAllowedCalDavHref()) return
        if (!ownsOrCanClaimResource(collectionHref, resourceHref)) return
        val message = error.take(MAX_SYNC_ERROR_LENGTH)
        val existing = database.resourceDao().get(resourceHref)
        if (existing != null) {
            database.resourceDao().upsert(
                existing.copy(
                    syncError = message,
                    quarantinedEtag = etag ?: existing.quarantinedEtag,
                    quarantinedRawIcs = remoteRawIcs ?: existing.quarantinedRawIcs,
                ),
            )
            return
        }
        val raw = remoteRawIcs?.takeIf { it.isNotBlank() } ?: return
        database.resourceDao().upsert(
            CalendarResourceEntity(
                href = resourceHref,
                collectionHref = collectionHref,
                etag = etag,
                componentType = raw.inferComponentType() ?: ComponentType.Unknown,
                uid = raw.inferUid() ?: resourceHref.substringAfterLast('/').ifBlank { resourceHref },
                rawIcs = raw,
                syncError = message,
                quarantinedEtag = etag,
                quarantinedRawIcs = raw,
            ),
        )
    }

    /** Confirms [resourceHref] is not owned by a different collection before any upsert or delete. */
    private suspend fun ownsOrCanClaimResource(collectionHref: String, resourceHref: String): Boolean {
        val existingGlobal = database.resourceDao().get(resourceHref)
        if (existingGlobal != null && existingGlobal.collectionHref != collectionHref) return false
        val existingEvent = database.eventDao().byResource(resourceHref)
        if (existingEvent != null && existingEvent.collectionHref != collectionHref) return false
        val existingTask = database.taskDao().byResource(resourceHref)
        if (existingTask != null && existingTask.collectionHref != collectionHref) return false
        return true
    }

    private fun CollectionEntity.reconciliationVersion(): Int =
        runCatching { JSONObject(capabilitiesJson ?: "{}").optInt(RECONCILIATION_VERSION_KEY, 0) }.getOrDefault(0)

    private companion object {
        const val RECONCILIATION_VERSION_KEY = "kgsReconciliationVersion"
        const val RECONCILIATION_VERSION = 1
        const val RESOURCE_MULTIGET_BATCH_SIZE = 50

        /** How many batches are asked for at once: a first sync is mostly waiting for the server. */
        const val PARALLEL_DOWNLOADS = 4
        const val MAX_SYNC_COLLECTION_PAGES = 50
        const val MAX_SYNC_ERROR_LENGTH = 500
        const val NEXTCLOUD_DAV_PATH = "/remote.php/dav/"
        const val AVATAR_REFRESH_INTERVAL_MILLIS = 24L * 60L * 60L * 1000L
    }
}

/**
 * Like [map], with up to [limit] items at once after the first. That one goes alone, so a server that can't
 * be reached is only asked once. Any failure stops the others and is thrown.
 */
private suspend fun <T, R> List<T>.mapSideBySide(limit: Int, transform: suspend (T) -> R): List<R> {
    val first = transform(firstOrNull() ?: return emptyList())
    val free = Semaphore(limit)
    return listOf(first) + coroutineScope { drop(1).map { async { free.withPermit { transform(it) } } }.awaitAll() }
}

private const val ANDROID_SCHEME_PREFIX = "android://"

private fun String.isAllowedCalDavHref(): Boolean {
    val candidate = trim()
    if (candidate.isEmpty()) return false
    if (candidate.startsWith(READ_ONLY_PREFIX, ignoreCase = true)) return false
    if (candidate.startsWith(LOCAL_COLLECTION_PREFIX, ignoreCase = true)) return false
    if (candidate.startsWith(ANDROID_SCHEME_PREFIX, ignoreCase = true)) return false
    val parsed = runCatching { parseUri(candidate) }.getOrNull() ?: return false
    val scheme = parsed.scheme
    if (scheme != null && !scheme.equals("http", ignoreCase = true) && !scheme.equals("https", ignoreCase = true)) {
        return false
    }
    if (scheme == null && parsed.authority != null) return false
    return true
}

private fun String.isWithinCollectionHref(collectionHref: String, baseUrl: String): Boolean {
    if (!isAllowedCalDavHref() || !collectionHref.isAllowedCalDavHref()) return false
    val candidate = trim()
    val rawCandidatePath = runCatching { parseUri(candidate).rawPath }.getOrNull() ?: return false
    if (rawCandidatePath.split('/').any { it == ".." }) return false
    val normalizedBase = if (baseUrl.endsWith('/')) baseUrl else "$baseUrl/"
    val rawCollectionUrl = if (parseUri(collectionHref).isAbsolute) {
        collectionHref
    } else {
        resolveUri(normalizedBase, collectionHref)
    }
    val collectionUrl = if (rawCollectionUrl.endsWith('/')) rawCollectionUrl else "$rawCollectionUrl/"
    val collectionUri = runCatching { parseUri(collectionUrl).resolve(".") }.getOrNull() ?: return false
    val resolvedRemote = runCatching { collectionUri.resolve(candidate) }.getOrNull() ?: return false
    val collectionHttp = collectionUri.toString().toHttpUrlOrNull() ?: return false
    val remoteHttp = resolvedRemote.toString().toHttpUrlOrNull() ?: return false
    if (remoteHttp.username.isNotEmpty() || remoteHttp.password.isNotEmpty()) return false
    if (remoteHttp.scheme != collectionHttp.scheme || remoteHttp.host != collectionHttp.host || remoteHttp.port != collectionHttp.port) {
        return false
    }
    val decodedRemotePath = resolvedRemote.path
    if ('\\' in decodedRemotePath || decodedRemotePath.split('/').any { it == "." || it == ".." }) {
        return false
    }
    val collectionPrefix = collectionUri.path.trimEnd('/') + "/"
    if (!decodedRemotePath.startsWith(collectionPrefix)) return false
    val remainder = decodedRemotePath.removePrefix(collectionPrefix)
    return remainder.isNotEmpty() && !remainder.endsWith('/')
}

private fun String.davHrefKey(): String =
    runCatching {
        parseUri(this).path
    }.getOrDefault(this).trimEnd('/')

private fun String.inferComponentType(): ComponentType? =
    when {
        contains("BEGIN:VEVENT", ignoreCase = true) -> ComponentType.Event
        contains("BEGIN:VTODO", ignoreCase = true) -> ComponentType.Task
        else -> null
    }

private fun String.inferUid(): String? {
    val normalized = replace("\r\n", "\n").replace('\r', '\n')
    val lines = normalized.lines()
    val unfolded = buildList {
        val current = StringBuilder()
        for (line in lines) {
            if (line.startsWith(" ") || line.startsWith("\t")) {
                current.append(line.drop(1))
            } else {
                if (current.isNotEmpty()) add(current.toString())
                current.clear()
                current.append(line)
            }
        }
        if (current.isNotEmpty()) add(current.toString())
    }
    return unfolded.firstOrNull { it.startsWith("UID", ignoreCase = true) }
        ?.substringAfter(':', "")
        ?.trim()
        ?.takeIf { it.isNotBlank() }
}

private class RemoteCalDavDownload(
    val remote: RemoteResource,
    val localHref: String,
    val etag: String?,
    val outcome: DownloadOutcome,
)

/** The final result of downloading and parsing one resource. */
private sealed interface DownloadOutcome {
    class Parsed(val raw: String, val parsed: ParsedCalendarComponent?, val etag: String?) : DownloadOutcome

    /** [retryable] failures may succeed unchanged later; the others (bad data, gone) will not. */
    class Failed(val error: Throwable, val retryable: Boolean) : DownloadOutcome
}

/**
 * Network trouble, timeouts, server errors, rate limits and missing access can all clear up without
 * the resource changing. Unlike a whole account sync, a single resource denied with 401/403 is retried.
 */
fun Throwable.isRetryableFetchFailure(): Boolean = isTransientFailure(alsoTransientStatuses = FETCH_ACCESS_STATUSES)

private val FETCH_ACCESS_STATUSES = setOf(401, 403)

/** Rejected queued uploads of an account, reported only after its pull has run. */
internal class PendingUploadException(cause: Throwable) :
    Exception("Upload failed: ${cause.message ?: cause::class.simpleName}", cause)

fun shouldApplyRemoteCalDavState(
    resourceKey: String,
    pendingPutResourceKeys: Set<String>,
): Boolean = resourceKey !in pendingPutResourceKeys

/** 501 means the server does not implement this REPORT; normal GET/listing remains usable. */
private fun Throwable.preventsBatchFallback(): Boolean =
    isTransientFailure() && (this as? HttpStatusException)?.statusCode != 501
