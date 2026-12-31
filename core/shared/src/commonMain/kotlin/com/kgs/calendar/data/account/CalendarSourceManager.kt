package com.kgs.calendar.data.account

import com.kgs.calendar.data.DEFAULT_COLORS
import com.kgs.calendar.data.LOCAL_ACCOUNT_ID
import com.kgs.calendar.data.LOCAL_COLLECTION_PREFIX
import com.kgs.calendar.data.LocalWriteSupport
import com.kgs.calendar.data.READ_ONLY_PREFIX
import com.kgs.calendar.data.READ_ONLY_USERNAME
import com.kgs.calendar.data.accountId
import com.kgs.calendar.data.canWriteProperties
import com.kgs.calendar.data.local.KgsDatabase
import com.kgs.calendar.data.local.entity.AccountEntity
import com.kgs.calendar.data.local.entity.CollectionEntity
import com.kgs.calendar.data.normalizeReadOnlyCalendarUrl
import com.kgs.calendar.data.normalizeServer
import com.kgs.calendar.data.provider.AndroidCalendarProviderClient
import com.kgs.calendar.data.findCause
import com.kgs.calendar.data.remote.CalDavHttpClient
import com.kgs.calendar.data.remote.CalDavOriginApprovalRequired
import com.kgs.calendar.data.remote.CalDavOriginNotApprovedException
import com.kgs.calendar.data.remote.DavOrigins
import com.kgs.calendar.data.remote.canonicalOrigin
import com.kgs.calendar.data.remote.NextcloudLoginFlowClient
import com.kgs.calendar.data.remote.requireApprovedDavOrigin
import com.kgs.calendar.data.resolvedAutomaticColor
import com.kgs.calendar.data.secure.CredentialsStore
import com.kgs.calendar.data.secure.StoredCredentials
import com.kgs.calendar.data.sync.AndroidProviderSyncEngine
import com.kgs.calendar.data.sync.ReadOnlyUrlSyncEngine
import com.kgs.calendar.data.sync.RemoteSyncLock
import com.kgs.calendar.domain.model.SourceType
import com.kgs.calendar.domain.source.isAndroidProviderAccount
import com.kgs.calendar.domain.trash.TrashOrigin
import com.kgs.calendar.platform.nameUuidFromBytes
import kotlin.coroutines.cancellation.CancellationException

/**
 * Calendar sources and their collections: login flow, CalDAV/read-only/Android/local accounts,
 * collection visibility, order and appearance, and creating or deleting CalDAV calendars.
 */
class CalendarSourceManager internal constructor(
    private val database: KgsDatabase,
    private val credentialsStore: CredentialsStore,
    private val loginFlowClient: NextcloudLoginFlowClient,
    private val calDavClient: CalDavHttpClient,
    private val androidCalendarProviderClient: AndroidCalendarProviderClient,
    private val localWrites: LocalWriteSupport,
    private val readOnlyUrlSyncEngine: ReadOnlyUrlSyncEngine,
    private val androidProviderSyncEngine: AndroidProviderSyncEngine,
    private val remoteSyncLock: RemoteSyncLock = RemoteSyncLock(),
    /** Images of sources and sidebar groups. */
    val sourceImages: SourceImageStore = SourceImageStore.None,
) {
    suspend fun startLoginFlow(serverUrl: String) = loginFlowClient.start(serverUrl)

    suspend fun completeLoginFlow(
        pollEndpoint: String,
        token: String,
        expectedServerUrl: String? = null,
    ): AccountEntity {
        val result = loginFlowClient.pollUntilComplete(pollEndpoint, token)
        val expectedBase = expectedServerUrl?.takeIf { it.isNotBlank() }?.let(::normalizeServer) ?: pollEndpoint
        try {
            requireApprovedDavOrigin(result.serverUrl, expectedBase, DavOrigins.None)
            if (canonicalOrigin(pollEndpoint)?.startsWith("https:") == true) {
                requireApprovedDavOrigin(result.serverUrl, pollEndpoint, DavOrigins.None)
            }
        } catch (refused: CalDavOriginNotApprovedException) {
            if (refused.isDowngrade || !refused.approvable) throw refused
            throw CalDavOriginApprovalRequired(
                origin = refused.origin,
                serverUrl = result.serverUrl,
                username = result.loginName,
                appPassword = result.appPassword,
                approved = emptySet(),
            )
        }
        return saveAccount(result.serverUrl, result.loginName, result.appPassword)
    }

    suspend fun saveManualAccount(
        serverUrl: String,
        username: String,
        appPassword: String,
        approvedOrigins: Set<String> = emptySet(),
    ): AccountEntity = saveAccount(normalizeServer(serverUrl), username.trim(), appPassword, approvedOrigins)

    /** Lets the account send its login to [origin], which its server named and the user reviewed. */
    suspend fun approveAccountOrigin(accountId: String, origin: String) {
        val credentials = credentialsStore.get(accountId) ?: error("CalDAV credentials are missing.")
        val canonical = canonicalOrigin(origin) ?: error("Not a server address: $origin")
        // Plain HTTP stays out of reach of an account set up over HTTPS, whoever asks.
        require(!(credentials.serverUrl.startsWith("https:", ignoreCase = true) && canonical.startsWith("http:"))) {
            "An HTTPS account can't be moved to an unencrypted address."
        }
        credentialsStore.save(accountId, credentials.copy(origins = credentials.origins.copy(approved = credentials.origins.approved + canonical)))
    }

    fun credentialsReadable(): Boolean = credentialsStore.isReadable()

    fun resetUnreadableCredentials() = credentialsStore.resetUnreadable()

    suspend fun addReadOnlyCalendar(url: String, displayName: String? = null): AccountEntity {
        val normalizedUrl = normalizeReadOnlyCalendarUrl(url)
        val account = AccountEntity(
            id = readOnlyAccountId(normalizedUrl),
            serverUrl = normalizedUrl,
            username = READ_ONLY_USERNAME,
            displayName = displayName?.ifBlank { null } ?: normalizedUrl.substringAfter("://").substringBefore('/'),
            lastSyncAtMillis = null,
            sourceType = SourceType.ReadOnlyUrl,
        )
        val existing = database.accountDao().get(account.id)
        val stored = existing?.copy(displayName = displayName?.ifBlank { null } ?: existing.displayName) ?: account
        database.accountDao().upsert(stored)
        readOnlyUrlSyncEngine.ensureCollection(stored)
        // Many feeds answer slowly or fail at first. The calendar stays: the sync records the error
        // on the source, the UI shows that it provides no data yet, and later syncs retry.
        try {
            readOnlyUrlSyncEngine.sync(stored)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            // Already stored as the source's sync error.
        }
        return database.accountDao().get(stored.id) ?: stored
    }

    fun hasAndroidCalendarPermissions(): Boolean =
        androidCalendarProviderClient.hasCalendarPermissions()

    suspend fun enableAndroidCalendars(includeDisabledProviderCalendars: Boolean = false): AccountEntity {
        if (!androidCalendarProviderClient.hasCalendarPermissions()) {
            error("Android calendar permission is required.")
        }
        val existing = database.accountDao().get(AndroidCalendarProviderClient.ANDROID_ACCOUNT_ID)
        val account = existing?.copy(
            serverUrl = AndroidCalendarProviderClient.ANDROID_ACCOUNT_SERVER_URL,
            username = AndroidCalendarProviderClient.ANDROID_ACCOUNT_USERNAME,
            displayName = existing.displayName ?: deviceCalendarsDisplayName(),
            sourceType = SourceType.AndroidProvider,
        ) ?: AccountEntity(
            id = AndroidCalendarProviderClient.ANDROID_ACCOUNT_ID,
            serverUrl = AndroidCalendarProviderClient.ANDROID_ACCOUNT_SERVER_URL,
            username = AndroidCalendarProviderClient.ANDROID_ACCOUNT_USERNAME,
            displayName = deviceCalendarsDisplayName(),
            lastSyncAtMillis = null,
            sourceType = SourceType.AndroidProvider,
        )
        database.accountDao().upsert(account)
        androidProviderSyncEngine.sync(account, removeStale = true, includeDisabledProviderCalendars = includeDisabledProviderCalendars)
        return account
    }

    suspend fun refreshAndroidCalendarsIfEnabled(
        removeStale: Boolean = false,
        includeDisabledProviderCalendars: Boolean = false,
    ) {
        val account = database.accountDao().get(AndroidCalendarProviderClient.ANDROID_ACCOUNT_ID) ?: return
        if (androidCalendarProviderClient.hasCalendarPermissions()) {
            androidProviderSyncEngine.sync(
                account = account,
                removeStale = removeStale,
                includeDisabledProviderCalendars = includeDisabledProviderCalendars,
            )
        }
    }

    suspend fun hiddenOrNotSyncedAndroidCalendars(): List<String> {
        if (!androidCalendarProviderClient.hasCalendarPermissions()) return emptyList()
        return androidCalendarProviderClient.listHiddenOrNotSyncedCalendars()
            .map { calendar ->
                val account = calendar.accountName?.takeIf { it.isNotBlank() }
                if (account == null) calendar.displayName else "${calendar.displayName} ($account)"
            }
            .distinct()
    }

    suspend fun isAndroidProviderEnabled(): Boolean =
        database.accountDao().get(AndroidCalendarProviderClient.ANDROID_ACCOUNT_ID) != null

    suspend fun shouldBlockInitialAndroidProviderRefresh(): Boolean {
        val account = database.accountDao().get(AndroidCalendarProviderClient.ANDROID_ACCOUNT_ID) ?: return false
        if (!androidCalendarProviderClient.hasCalendarPermissions()) return false
        if (account.lastSyncAtMillis != null) return false
        return database.eventDao().countForCollectionSource(SourceType.AndroidProvider) == 0
    }

    suspend fun ensureLocalCalendar(): Unit = localWrites.writeTransaction {
        val account = database.accountDao().get(LOCAL_ACCOUNT_ID) ?: AccountEntity(
            id = LOCAL_ACCOUNT_ID,
            serverUrl = LOCAL_SERVER_URL,
            username = LOCAL_USERNAME,
            displayName = "Local calendar",
            lastSyncAtMillis = null,
            sourceType = SourceType.Local,
        )
        database.accountDao().upsert(account)

        val existingCollection = database.collectionDao().get(LOCAL_COLLECTION_HREF)
        val automaticColor = existingCollection?.automaticColor
            ?: existingCollection?.color
            ?: DEFAULT_COLORS.first()
        database.collectionDao().upsertAll(
            listOf(
                CollectionEntity(
                    href = LOCAL_COLLECTION_HREF,
                    accountId = LOCAL_ACCOUNT_ID,
                    displayName = existingCollection?.displayName ?: "Lokal",
                    color = existingCollection?.customColor ?: automaticColor,
                    supportsEvents = true,
                    supportsTasks = true,
                    syncToken = null,
                    ctag = null,
                    isEnabled = existingCollection?.isEnabled ?: true,
                    sortOrder = existingCollection?.sortOrder ?: -10_000,
                    readOnly = false,
                    remoteDisplayName = existingCollection?.remoteDisplayName,
                    customDisplayName = existingCollection?.customDisplayName,
                    automaticColor = automaticColor,
                    customColor = existingCollection?.customColor,
                    sourceType = SourceType.Local,
                    externalId = LOCAL_COLLECTION_HREF,
                ),
            ),
        )
    }

    suspend fun renameAccount(accountId: String, displayName: String) {
        database.accountDao().updateDisplayName(accountId, displayName.trim().ifBlank { "Calendar source" })
    }

    suspend fun updateAccount(accountId: String, displayName: String, serverUrl: String, username: String, appPassword: String?) =
        remoteSyncLock.withLock { updateAccountLocked(accountId, displayName, serverUrl, username, appPassword) }

    private suspend fun updateAccountLocked(accountId: String, displayName: String, serverUrl: String, username: String, appPassword: String?) {
        val existing = database.accountDao().get(accountId) ?: return
        if (existing.isAndroidProviderAccount()) {
            database.accountDao().upsert(existing.copy(displayName = displayName.trim().ifBlank { existing.displayName ?: deviceCalendarsDisplayName() }))
            return
        }
        val normalizedServer = if (existing.username == READ_ONLY_USERNAME) normalizeReadOnlyCalendarUrl(serverUrl) else normalizeServer(serverUrl)
        val normalizedUsername = username.trim().ifBlank { existing.username }
        val normalizedDisplayName = displayName.trim().ifBlank { existing.displayName ?: existing.username }
        val password = appPassword?.takeIf { it.isNotBlank() } ?: credentialsStore.get(accountId)?.appPassword
        localWrites.writeTransaction {
            if (existing.sourceType == SourceType.CalDav &&
                (normalizedServer != existing.serverUrl || normalizedUsername != existing.username)) {
                check(database.pendingMutationDao().allForAccount(accountId).isEmpty()) {
                    "Sync or move pending changes before changing the server or login. You can add the new server as a separate account."
                }
                // Cached absolute hrefs belong to the old account binding. Never send the new
                // credentials to them, or treat that server's cursors as valid on the new server.
                database.collectionDao().forAccount(accountId).forEach { database.collectionDao().delete(it.href) }
                database.trashDao().deleteForAccount(accountId, TrashOrigin.ServerTrashBin)
            }
            database.accountDao().upsert(
                existing.copy(
                    displayName = normalizedDisplayName,
                    serverUrl = normalizedServer,
                    username = normalizedUsername,
                    principalUrl = if (normalizedServer == existing.serverUrl && normalizedUsername == existing.username) existing.principalUrl else null,
                    calendarHomeUrl = if (normalizedServer == existing.serverUrl && normalizedUsername == existing.username) existing.calendarHomeUrl else null,
                    capabilitiesJson = if (normalizedServer == existing.serverUrl && normalizedUsername == existing.username) existing.capabilitiesJson else null,
                ),
            )
        }
        if (existing.username != READ_ONLY_USERNAME && password != null) {
            // A different server or login starts over with what it may reach.
            val kept = credentialsStore.get(accountId)?.origins?.takeIf {
                normalizedServer == existing.serverUrl && normalizedUsername == existing.username
            }
            credentialsStore.save(accountId, StoredCredentials(normalizedServer, normalizedUsername, password, kept ?: DavOrigins.None))
        }
    }

    /**
     * Removes the source. Its server trash bin can't be reached any more, so those cached items go.
     * The local snapshots of its items in "Recently deleted" stay until they expire, so a removal
     * can't take away the way back, unless [purgeRecentlyDeleted] asks for them to go as well.
     */
    suspend fun deleteAccount(accountId: String, purgeRecentlyDeleted: Boolean = false) {
        sourceImages.delete(SourceImageKeys.account(accountId))
        sourceImages.delete(SourceImageKeys.accountCustom(accountId))
        credentialsStore.clear(accountId)
        localWrites.writeTransaction {
            database.accountDao().delete(accountId)
            database.trashDao().deleteForAccount(accountId, TrashOrigin.ServerTrashBin)
            if (purgeRecentlyDeleted) database.trashDao().deleteForAccount(accountId, TrashOrigin.LocalSnapshot)
        }
    }

    suspend fun setCollectionEnabled(href: String, enabled: Boolean) {
        database.collectionDao().updateEnabled(href, enabled)
    }

    /**
     * Persists a new manual ordering of all collections. Caller supplies the hrefs
     * in the order they should appear; we write the index as sortOrder for each.
     */
    suspend fun applyCollectionOrder(hrefs: List<String>): Unit = localWrites.writeTransaction {
        hrefs.forEachIndexed { index, href ->
            database.collectionDao().updateSortOrder(href, index)
        }
    }

    suspend fun updateCollectionAppearance(href: String, displayName: String, customColor: Int?) {
        updateCollectionAppearanceLocally(href, displayName, customColor)
        pushCollectionAppearance(href)
    }

    /** Saves a calendar's name and color on this device; [pushCollectionAppearance] sends them on. */
    suspend fun updateCollectionAppearanceLocally(href: String, displayName: String, customColor: Int?) {
        val collection = database.collectionDao().get(href) ?: return
        val normalizedName = displayName.trim().ifBlank { collection.remoteDisplayName ?: "Calendar" }
        val customDisplayName = normalizedName.takeUnless { it == collection.remoteDisplayName }
        val effectiveColor = customColor ?: collection.resolvedAutomaticColor()
        localWrites.writeTransaction {
            database.collectionDao().updateAppearance(href, normalizedName, customDisplayName, effectiveColor, customColor)
            database.eventDao().updateColorForCollection(href, effectiveColor)
            database.taskDao().updateColorForCollection(href, effectiveColor)
        }
    }

    /**
     * Sends a CalDAV calendar's name and color, as saved on this device, to its server so other
     * apps show them too. Calendars the account may not change are left alone.
     */
    suspend fun pushCollectionAppearance(href: String) {
        val collection = database.collectionDao().get(href) ?: return
        if (collection.sourceType != SourceType.CalDav || !collection.canWriteProperties()) return
        if (database.accountDao().get(collection.accountId) == null) return
        val credentials = credentialsStore.get(collection.accountId) ?: return
        calDavClient.updateCalendarProperties(
            serverUrl = credentials.serverUrl,
            collectionHref = collection.href,
            username = credentials.username,
            appPassword = credentials.appPassword,
            displayName = collection.displayName,
            color = collection.color,
            origins = credentials.origins,
        )
    }

    suspend fun createCalDavCalendar(
        accountId: String,
        displayName: String,
        color: Int?,
        supportsEvents: Boolean,
        supportsTasks: Boolean,
    ) {
        require(supportsEvents || supportsTasks) { "Choose events, tasks, or both." }
        val account = database.accountDao().get(accountId) ?: error("Calendar source not found.")
        require(account.sourceType == SourceType.CalDav) { "This source is not a CalDAV account." }
        val credentials = credentialsStore.get(accountId) ?: error("CalDAV credentials are missing.")
        val discovery = calDavClient.discoverAccount(
            serverUrl = credentials.serverUrl,
            username = credentials.username,
            appPassword = credentials.appPassword,
            origins = credentials.origins,
        )
        calDavClient.createCalendar(
            discovery = discovery,
            username = credentials.username,
            appPassword = credentials.appPassword,
            displayName = displayName.trim().ifBlank { "New calendar" },
            color = color,
            supportsEvents = supportsEvents,
            supportsTasks = supportsTasks,
            origins = credentials.origins,
        )
    }

    suspend fun deleteCalDavCalendar(href: String) {
        val collection = database.collectionDao().get(href) ?: return
        require(collection.sourceType == SourceType.CalDav) { "Only CalDAV calendars can be removed from the server." }
        val credentials = credentialsStore.get(collection.accountId) ?: error("CalDAV credentials are missing.")
        calDavClient.deleteCalendar(
            serverUrl = credentials.serverUrl,
            collectionHref = collection.href,
            username = credentials.username,
            appPassword = credentials.appPassword,
            origins = credentials.origins,
        )
        localWrites.writeTransaction {
            database.pendingMutationDao().deleteForCollection(collection.href)
            database.collectionDao().delete(collection.href)
        }
    }

    private suspend fun saveAccount(
        serverUrl: String,
        username: String,
        appPassword: String,
        approvedOrigins: Set<String> = emptySet(),
    ): AccountEntity {
        val normalizedServer = normalizeServer(serverUrl)
        val normalizedUsername = username.trim()
        val origins = DavOrigins(approved = approvedOrigins)
        val validation = runCatching {
            val discovery = calDavClient.discoverAccount(
                serverUrl = normalizedServer,
                username = normalizedUsername,
                appPassword = appPassword,
                origins = origins,
            )
            val collections = calDavClient.discoverCollections(
                discovery = discovery,
                username = normalizedUsername,
                appPassword = appPassword,
                origins = origins,
            )
            require(collections.isNotEmpty()) { "No CalDAV calendars or task lists were found for this account." }
            discovery
        }.getOrElse { error ->
            if (error is CancellationException) throw error
            error.findCause<CalDavOriginNotApprovedException>()?.let { refused ->
                if (refused.isDowngrade || !refused.approvable) throw refused
                throw CalDavOriginApprovalRequired(refused.origin, normalizedServer, normalizedUsername, appPassword, approvedOrigins)
            }
            throw IllegalStateException(
                "Could not verify this CalDAV login. Check the server URL, username, and password/app password.",
                error,
            )
        }
        val accounts = database.accountDao().getAll()
        val existing = accounts.firstOrNull { it.serverUrl == normalizedServer && it.username == normalizedUsername }
        val remoteAccounts = accounts.filterNot { it.id == LOCAL_ACCOUNT_ID }
        val accountId = existing?.id ?: if (remoteAccounts.isEmpty()) AccountEntity.PRIMARY_ID else accountId(normalizedServer, normalizedUsername)
        val account = AccountEntity(
            id = accountId,
            serverUrl = normalizedServer,
            username = normalizedUsername,
            displayName = normalizedUsername,
            lastSyncAtMillis = existing?.lastSyncAtMillis,
            sourceType = SourceType.CalDav,
            principalUrl = validation.principalUrl,
            calendarHomeUrl = validation.calendarHomeUrl,
            capabilitiesJson = validation.toCapabilitiesJson(),
        )
        val credentials = StoredCredentials(account.serverUrl, normalizedUsername, appPassword, origins)
            .withDiscoveredDavOrigin(validation.calendarHomeUrl)
        credentialsStore.save(account.id, credentials)
        if (account.id == AccountEntity.PRIMARY_ID) credentialsStore.save(credentials)
        database.accountDao().upsert(account)
        return account
    }

    private fun readOnlyAccountId(url: String): String =
        READ_ONLY_PREFIX + nameUuidFromBytes(url.encodeToByteArray())

    private companion object {
        const val LOCAL_USERNAME = "Local device"
        const val LOCAL_SERVER_URL = "local://device"
        const val LOCAL_COLLECTION_HREF = "${LOCAL_COLLECTION_PREFIX}kgs-calendar/default"
    }
}

/** The stored name of the device-calendar source; the UI shows a translated one. */
private fun deviceCalendarsDisplayName(): String =
    if (com.kgs.calendar.platform.kgsPlatformName == "iOS") "iPhone calendars" else "Android device calendars"
