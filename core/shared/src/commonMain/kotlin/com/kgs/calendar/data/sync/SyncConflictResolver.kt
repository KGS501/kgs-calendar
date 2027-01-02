package com.kgs.calendar.data.sync

import com.kgs.calendar.data.local.KgsDatabase
import com.kgs.calendar.data.remote.CalDavHttpClient
import com.kgs.calendar.data.remote.HttpStatusException
import com.kgs.calendar.data.remote.isOnlySyncConflicts
import com.kgs.calendar.data.secure.CredentialsStore

/**
 * Settles an item whose upload the server refused because another device changed it first. The
 * user keeps either this device's version, which then replaces the server's, or the server's,
 * which replaces this device's unsent change.
 */
class SyncConflictResolver internal constructor(
    private val database: KgsDatabase,
    private val credentialsStore: CredentialsStore,
    private val calDavClient: CalDavHttpClient,
    private val uploader: PendingMutationUploader,
    private val engine: CalDavSyncEngine,
    private val remoteSyncLock: RemoteSyncLock,
) {
    /** Uploads this device's change over the server's current version of [resourceHref]. */
    suspend fun keepLocal(resourceHref: String) = remoteSyncLock.withLock {
        val pending = database.pendingMutationDao().forResource(resourceHref)
        // Nothing of ours is waiting any more (an earlier attempt got through, or the change was
        // dropped): the only thing left to settle is the stale conflict, so take the server's version.
        val accountId = pending.firstOrNull()?.accountId ?: return@withLock replaceWithServer(resourceHref)
        val credentials = credentialsStore.get(accountId) ?: error("Missing account credentials. Reconnect this calendar account.")
        // Another device can save again between reading its version and our upload. One more
        // round covers that race instead of handing the same conflict straight back to the user.
        repeat(2) { attempt ->
            // The version this change now replaces; none when another device deleted the item.
            val serverEtag = try {
                calDavClient.getResourceWithEtag(credentials.serverUrl, resourceHref, credentials.username, credentials.appPassword, credentials.origins).etag
            } catch (error: HttpStatusException) {
                if (error.statusCode != 404 && error.statusCode != 410) throw error
                null
            }
            database.resourceDao().markSynced(resourceHref, serverEtag)
            database.pendingMutationDao().forResource(resourceHref).forEach { database.pendingMutationDao().updateBaseEtag(it.id, serverEtag) }
            try {
                uploader.pushPendingMutations(credentials, database.pendingMutationDao().forResource(resourceHref))
                return@withLock
            } catch (error: Throwable) {
                if (error is kotlinx.coroutines.CancellationException || attempt == 1 || !error.isOnlySyncConflicts()) throw error
            }
        }
    }

    /** Drops this device's unsent change to [resourceHref] and loads the server's version. */
    suspend fun useServer(resourceHref: String) = remoteSyncLock.withLock { replaceWithServer(resourceHref) }

    private suspend fun replaceWithServer(resourceHref: String) {
        val pending = database.pendingMutationDao().forResource(resourceHref)
        val collectionHref = pending.firstOrNull()?.collectionHref
            ?: database.resourceDao().get(resourceHref)?.collectionHref
            ?: return
        // Nothing changes until the server's version is here and readable: until then the queued
        // change stays, so a failed attempt can be repeated or settled the other way.
        engine.replaceWithServerVersion(collectionHref, resourceHref, pending.map { it.id }.toSet())
    }
}