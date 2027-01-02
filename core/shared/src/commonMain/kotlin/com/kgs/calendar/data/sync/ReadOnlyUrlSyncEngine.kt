package com.kgs.calendar.data.sync

import com.kgs.calendar.time.*
import kotlinx.datetime.*
import com.kgs.calendar.data.DEFAULT_COLORS
import com.kgs.calendar.data.LocalWriteSupport
import com.kgs.calendar.data.READ_ONLY_PREFIX
import com.kgs.calendar.data.describeSyncError
import com.kgs.calendar.data.account.SourceImageKeys
import com.kgs.calendar.data.account.SourceImageStore
import com.kgs.calendar.data.ical.IcalCodec
import com.kgs.calendar.data.ical.IcsCalendarProperties
import com.kgs.calendar.data.ical.ParsedCalendarComponent
import com.kgs.calendar.data.local.KgsDatabase
import com.kgs.calendar.data.local.entity.AccountEntity
import com.kgs.calendar.data.local.entity.CollectionEntity
import com.kgs.calendar.data.readOnlyCalendarTransportUrl
import com.kgs.calendar.data.looksLikeHtmlResponse
import com.kgs.calendar.data.remote.DavOrigins
import com.kgs.calendar.data.remote.HttpStatusException
import com.kgs.calendar.data.remote.MAX_FEED_RESPONSE_BYTES
import com.kgs.calendar.data.remote.canonicalOrigin
import com.kgs.calendar.data.remote.requireApprovedDavOrigin
import com.kgs.calendar.domain.model.SourceType
import com.kgs.calendar.domain.model.SyncState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import com.kgs.calendar.platform.HttpRequest
import com.kgs.calendar.platform.HttpRequestBuilder
import com.kgs.calendar.platform.HttpTransport
import com.kgs.calendar.platform.resolveUri
import com.kgs.calendar.platform.use
import com.kgs.calendar.json.JSONObject
import kotlin.math.abs
import kotlin.coroutines.cancellation.CancellationException

/** Downloads read-only iCalendar URL subscriptions into a single read-only collection each. */
class ReadOnlyUrlSyncEngine internal constructor(
    private val database: KgsDatabase,
    private val localWrites: LocalWriteSupport,
    private val icalCodec: IcalCodec,
    private val readOnlyHttpClient: HttpTransport,
    private val sourceImages: SourceImageStore = SourceImageStore.None,
    /** Budget of each feed or image download; a body may trickle in slowly enough to pass every read timeout. */
    private val downloadTimeoutMillis: Long = HttpRequest.DEFAULT_TOTAL_TIMEOUT_MILLIS,
) : CalendarSourceSyncEngine {
    override fun handles(account: AccountEntity): Boolean = account.id.startsWith(READ_ONLY_PREFIX)

    override suspend fun sync(account: AccountEntity, options: SourceSyncOptions): Boolean {
        sync(account)
        return true
    }

    /**
     * Creates the feed's calendar before its first download, so a URL that is slow or failing
     * still shows up (with its sync state) instead of not appearing anywhere.
     */
    suspend fun ensureCollection(account: AccountEntity) {
        val collectionHref = collectionHref(account)
        if (database.collectionDao().get(collectionHref) != null) return
        val color = DEFAULT_COLORS[abs(account.id.hashCode() % DEFAULT_COLORS.size)]
        database.collectionDao().upsertAll(
            listOf(
                CollectionEntity(
                    href = collectionHref,
                    accountId = account.id,
                    displayName = account.displayName ?: "Read-only calendar",
                    color = color,
                    supportsEvents = true,
                    supportsTasks = false,
                    syncToken = null,
                    ctag = null,
                    sortOrder = database.collectionDao().forAccount(account.id).size,
                    readOnly = true,
                    automaticColor = color,
                    sourceType = SourceType.ReadOnlyUrl,
                    externalId = null,
                ),
            ),
        )
    }

    // OkHttp's execute() blocks: callers include the UI's add flow on the main thread, where Android
    // refuses network access, so the whole sync runs on the IO dispatcher.
    suspend fun sync(account: AccountEntity): Unit = withContext(Dispatchers.IO) { syncOnIo(account) }

    private suspend fun syncOnIo(account: AccountEntity) {
        database.accountDao().updateSyncState(SyncState.Syncing, null, account.lastSyncAtMillis, account.id)
        val collectionHref = collectionHref(account)
        val existing = database.collectionDao().get(collectionHref)
        if (existing?.isEnabled == false) {
            database.accountDao().updateSyncState(SyncState.Idle, null, account.lastSyncAtMillis, account.id)
            return
        }
        try {
            var contentType: String? = null
            val response = readOnlyHttpClient.execute(
                HttpRequestBuilder()
                    .url(readOnlyCalendarTransportUrl(account.serverUrl))
                    .header("Accept", READ_ONLY_CALENDAR_ACCEPT)
                    .totalTimeoutMillis(downloadTimeoutMillis)
                    .apply {
                        // A cache from before the current resource keys is fetched again in full.
                        if (existing?.externalId == account.serverUrl && existing.hasCurrentFeedKeys()) {
                            existing.ctag?.let { header("If-None-Match", it) }
                            existing.syncToken?.let { header("If-Modified-Since", it) }
                        }
                    }
                    .get()
                    .maxResponseBytes(MAX_FEED_RESPONSE_BYTES)
                    .build(),
            )
            val feedEtag = response.header("ETag")
            val feedLastModified = response.header("Last-Modified")
            val raw = response.use { body ->
                if (body.code == 304 && existing?.externalId == account.serverUrl && existing.hasCurrentFeedKeys()) {
                    database.accountDao().updateSyncState(SyncState.Idle, null, nowMillis(), account.id)
                    return
                }
                if (!body.isSuccessful) throw HttpStatusException(body.code, "URL returned HTTP ${body.code}")
                contentType = body.header("Content-Type")
                body.bodyText()
            }
            if (raw.looksLikeHtmlResponse(contentType)) {
                error("URL returned a web page instead of an iCalendar feed.")
            }
            require(raw.contains("BEGIN:VCALENDAR", ignoreCase = true) && raw.contains("END:VCALENDAR", ignoreCase = true)) {
                "URL returned an invalid iCalendar feed."
            }
            val fallbackColor = DEFAULT_COLORS[abs(account.id.hashCode() % DEFAULT_COLORS.size)]
            val automaticColor = existing?.automaticColor
                ?: existing?.color?.takeIf { existing.customColor == null }
                ?: fallbackColor
            val color = existing?.customColor ?: automaticColor
            // Parsing doesn't suspend; these checks let a stopped sync end inside a large feed.
            val job = currentCoroutineContext()[Job]
            val parsed = icalCodec.parseAll(
                rawIcs = raw,
                collectionHref = collectionHref,
                resourceHrefPrefix = collectionHref.trimEnd('/'),
                collectionColor = color,
                requireCompleteFeed = true,
                checkpoint = { job?.ensureActive() },
            )
            val feedProperties = IcsCalendarProperties.parse(raw)
            val collection = CollectionEntity(
                href = collectionHref,
                accountId = account.id,
                displayName = existing?.customDisplayName ?: feedProperties.name ?: account.displayName ?: "Read-only calendar",
                color = color,
                // A feed without items yet is still an (empty) event calendar, not a calendar of nothing.
                supportsEvents = parsed.any { it.event != null } || parsed.none { it.task != null },
                supportsTasks = parsed.any { it.task != null },
                // Read-only feeds use the existing cursor fields for HTTP cache validators.
                syncToken = feedLastModified,
                ctag = feedEtag,
                isEnabled = existing?.isEnabled ?: true,
                sortOrder = existing?.sortOrder ?: 0,
                readOnly = true,
                remoteDisplayName = feedProperties.name,
                customDisplayName = existing?.customDisplayName,
                automaticColor = automaticColor,
                sourceColor = existing?.sourceColor,
                customColor = existing?.customColor,
                sourceType = SourceType.ReadOnlyUrl,
                externalId = account.serverUrl,
                capabilitiesJson = JSONObject(existing?.capabilitiesJson ?: "{}")
                    .put(FEED_ITEM_COUNT_KEY, parsed.size)
                    .put(FEED_KEY_VERSION_KEY, FEED_KEY_VERSION)
                    .toString(),
            )
            // A feed comes as a whole, however little of it is new. What is here already stays untouched:
            // writing thousands of items takes long, and everything on the screen would be built again.
            val states = database.resourceDao().statesIn(collectionHref).associateBy { it.href }
            val events = database.eventDao().forCollection(collectionHref).associateBy { it.resourceHref }
            val tasks = database.taskDao().forCollection(collectionHref).associateBy { it.resourceHref }
            fun isHere(component: ParsedCalendarComponent, href: String): Boolean {
                val event = events[href]
                val task = tasks[href]
                return states[href]?.let { it.syncError == null } == true &&
                    component.event?.copy(manualColor = event?.manualColor) == event &&
                    component.task?.copy(manualColor = task?.manualColor) == task
            }
            val refreshedResourceHrefs = parsed.mapNotNullTo(mutableSetOf()) { it.event?.resourceHref ?: it.task?.resourceHref }
            val changed = parsed.mapNotNull { component ->
                job?.ensureActive()
                val resourceHref = component.event?.resourceHref ?: component.task?.resourceHref ?: return@mapNotNull null
                if (isHere(component, resourceHref)) return@mapNotNull null
                val rawComponent = when {
                    component.event != null -> icalCodec.serializeEvent(component.event)
                    component.task != null -> icalCodec.serializeTask(component.task)
                    else -> raw
                }
                Triple(resourceHref, component, rawComponent)
            }
            localWrites.writeTransaction {
                if (collection != existing) database.collectionDao().upsertAll(listOf(collection))
                changed.forEach { (resourceHref, component, rawComponent) ->
                    localWrites.upsertLocalResource(collection.href, resourceHref, null, component.componentType, component.uid, rawComponent)
                    component.event?.let {
                        val current = database.eventDao().byResource(resourceHref)
                            ?: database.eventDao().byUidInCollection(collection.href, it.uid)
                        database.eventDao().upsert(it.copy(manualColor = current?.manualColor))
                    }
                    component.task?.let {
                        val current = database.taskDao().byResource(resourceHref)
                            ?: database.taskDao().byUidInCollection(collection.href, it.uid)
                        database.taskDao().upsert(it.copy(manualColor = current?.manualColor))
                    }
                }
                database.resourceDao().statesIn(collection.href)
                    .filterNot { it.href in refreshedResourceHrefs }
                    .forEach { stale ->
                        database.eventDao().deleteByResource(stale.href)
                        database.taskDao().deleteByResource(stale.href)
                        database.resourceDao().delete(stale.href)
                    }
                if (existing?.color != collection.color) {
                    database.eventDao().updateColorForCollection(collection.href, collection.color)
                    database.taskDao().updateColorForCollection(collection.href, collection.color)
                }
                database.accountDao().updateSyncState(SyncState.Idle, null, nowMillis(), account.id)
            }
            refreshFeedImage(account, feedProperties)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            val syncError = account.describeSyncError(error)
            database.accountDao().updateSyncState(SyncState.Error, syncError, account.lastSyncAtMillis, account.id)
            throw IllegalStateException(syncError, error)
        }
    }

    /** The feed's IMAGE as the source image, checked once a day; a missing image never fails the sync. */
    private suspend fun refreshFeedImage(account: AccountEntity, properties: IcsCalendarProperties) {
        val key = SourceImageKeys.account(account.id)
        val now = nowMillis()
        if (!sourceImages.isRefreshDue(key, now, IMAGE_REFRESH_INTERVAL_MILLIS)) return
        runCatching {
            val feedTransportUrl = readOnlyCalendarTransportUrl(account.serverUrl)
            val bytes = properties.imageBytes ?: properties.imageUrl?.let { downloadImage(it, feedTransportUrl) }
            when {
                // A rejected image leaves the previous one in place.
                bytes != null -> sourceImages.save(key, bytes)
                properties.imageUrl == null -> sourceImages.delete(key)
            }
            sourceImages.markChecked(key, now)
        }.onFailure { if (it is CancellationException) throw it }
    }

    private fun CollectionEntity.hasCurrentFeedKeys(): Boolean =
        runCatching { JSONObject(capabilitiesJson ?: "{}").optInt(FEED_KEY_VERSION_KEY, 0) }.getOrDefault(0) >= FEED_KEY_VERSION

    private suspend fun downloadImage(url: String, feedServerUrl: String): ByteArray? {
        var currentUrl = url
        repeat(MAX_IMAGE_REDIRECTS + 1) {
            if (!isAllowedFeedImageUrl(currentUrl, feedServerUrl)) return null
            val response = runCatching {
                readOnlyHttpClient.execute(
                    HttpRequestBuilder()
                        .url(currentUrl)
                        .get()
                        .followRedirects(false)
                        .maxResponseBytes(MAX_IMAGE_BYTES.toLong())
                        .totalTimeoutMillis(downloadTimeoutMillis)
                        .build(),
                )
            }.onFailure { if (it is CancellationException) throw it }.getOrNull() ?: return null
            val location = response.header("Location")?.takeIf { it.isNotBlank() }
            if (response.code in IMAGE_REDIRECT_STATUSES && location != null) {
                val nextUrl = resolveUri(response.url, location)
                if (!isAllowedFeedImageUrl(nextUrl, feedServerUrl)) return null
                if (canonicalOrigin(currentUrl)?.startsWith("https:") == true &&
                    !isAllowedFeedImageUrl(nextUrl, currentUrl)
                ) {
                    return null
                }
                currentUrl = nextUrl
                return@repeat
            }
            if (!response.isSuccessful) return null
            val contentType = response.header("Content-Type").orEmpty()
            if (!contentType.startsWith("image/", ignoreCase = true)) return null
            return response.body.takeIf { it.isNotEmpty() && it.size <= MAX_IMAGE_BYTES }
        }
        return null
    }

    private fun isAllowedFeedImageUrl(targetUrl: String, baseUrl: String): Boolean =
        runCatching { requireApprovedDavOrigin(targetUrl, baseUrl, DavOrigins.None) }.isSuccess

    internal companion object {
        private const val READ_ONLY_CALENDAR_ACCEPT = "text/calendar, application/calendar+ics, text/plain, */*"
        private const val IMAGE_REFRESH_INTERVAL_MILLIS = 24L * 60L * 60L * 1000L
        private const val MAX_IMAGE_BYTES = 2 * 1024 * 1024
        private const val MAX_IMAGE_REDIRECTS = 5
        private val IMAGE_REDIRECT_STATUSES = setOf(300, 301, 302, 303, 307, 308)

        /** How many events and tasks the feed held at its last successful download (in capabilitiesJson). */
        const val FEED_ITEM_COUNT_KEY = "feedItemCount"

        /** Which key scheme the cached rows use; a change makes the next sync reload the feed. */
        private const val FEED_KEY_VERSION_KEY = "feedKeyVersion"
        private const val FEED_KEY_VERSION = 2

        fun collectionHref(account: AccountEntity): String = "$READ_ONLY_PREFIX${account.id}"
    }
}
