package com.kgs.calendar.domain.source

import com.kgs.calendar.data.LOCAL_COLLECTION_PREFIX
import com.kgs.calendar.data.LOCAL_ACCOUNT_ID
import com.kgs.calendar.data.READ_ONLY_PREFIX
import com.kgs.calendar.data.local.entity.AccountEntity
import com.kgs.calendar.data.local.entity.CollectionEntity
import com.kgs.calendar.data.provider.AndroidCalendarProviderClient
import com.kgs.calendar.data.remote.hasUrlUserInfo
import com.kgs.calendar.domain.model.SourceType
import com.kgs.calendar.json.JSONObject
import com.kgs.calendar.platform.parseUri
import com.kgs.calendar.platform.toHttpUrlOrNull

fun String.isLocalCollectionHref(): Boolean = startsWith(LOCAL_COLLECTION_PREFIX)

fun AccountEntity.isLocalAccount(): Boolean = id == LOCAL_ACCOUNT_ID

fun String.isReadOnlyCollectionHref(): Boolean = startsWith(READ_ONLY_PREFIX)

fun CollectionEntity.isReadOnlyCollection(): Boolean = readOnly || href.isReadOnlyCollectionHref()

fun CollectionEntity.isAndroidProviderCollection(): Boolean =
    sourceType == SourceType.AndroidProvider || href.startsWith(AndroidCalendarProviderClient.ANDROID_CALENDAR_PREFIX)

fun AccountEntity.isAndroidProviderAccount(): Boolean =
    sourceType == SourceType.AndroidProvider || id == AndroidCalendarProviderClient.ANDROID_ACCOUNT_ID

/**
 * The read-only address others can subscribe to this calendar at: a feed's own URL, or the address a
 * CalDAV server publishes it at. Null when it has none, uses an unsupported scheme, or contains
 * embedded credentials; publishing stays the server's business.
 */
fun CollectionEntity.publicCalendarUrl(): String? {
    val url = when (sourceType) {
        SourceType.ReadOnlyUrl -> externalId
        SourceType.CalDav -> capabilitiesJson
            ?.let { runCatching { JSONObject(it).optString("publicUrl") }.getOrNull() }
        else -> null
    }?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    if (PUBLIC_URL_SCHEMES.none { scheme -> url.startsWith(scheme, ignoreCase = true) }) return null
    val transportUrl = when {
        url.startsWith("webcal://", ignoreCase = true) -> "http://${url.substringAfter("://")}"
        url.startsWith("webcals://", ignoreCase = true) -> "https://${url.substringAfter("://")}"
        else -> url
    }
    if (parseUri(transportUrl).userInfo != null || hasUrlUserInfo(transportUrl)) return null
    val parts = transportUrl.toHttpUrlOrNull() ?: return null
    if (parts.username.isNotEmpty() || parts.password.isNotEmpty()) return null
    return url
}

private val PUBLIC_URL_SCHEMES = listOf("https://", "http://", "webcal://", "webcals://")
