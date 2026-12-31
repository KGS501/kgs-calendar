package com.kgs.calendar.data.remote

import com.kgs.calendar.data.normalizeServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import com.kgs.calendar.platform.HttpRequestBuilder
import com.kgs.calendar.platform.HttpResponse
import com.kgs.calendar.platform.HttpTransport
import com.kgs.calendar.platform.IOException
import com.kgs.calendar.platform.formBody
import com.kgs.calendar.platform.kgsPlatformName
import com.kgs.calendar.platform.resolveUri
import com.kgs.calendar.platform.toMediaType
import com.kgs.calendar.platform.toRequestBody
import com.kgs.calendar.platform.use
import kotlinx.coroutines.IO
import com.kgs.calendar.json.JSONException
import com.kgs.calendar.json.JSONObject

class NextcloudLoginFlowClient(
    private val transport: HttpTransport,
) {
    suspend fun start(serverUrl: String): LoginFlowStart = withContext(Dispatchers.IO) {
        val normalized = normalizeServer(serverUrl)
        val initialUrl = "$normalized/index.php/login/v2"
        executeStartRequest(initialUrl, normalized).use { response ->
            if (!response.isSuccessful) error("Login flow failed: HTTP ${response.code}")
            val json = parseJsonObject(response.bodyText())
            val poll = json.optJSONObject("poll") ?: json
            val pollEndpoint = poll.requireString("endpoint")
            val loginUrl = json.requireString("login")
            // Both the poll endpoint (which unlocks an app password) and the browser login URL
            // must stay on the entered server's origin (or its HTTPS upgrade), with HTTP(S) and no userinfo.
            requireApprovedDavOrigin(pollEndpoint, normalized, DavOrigins.None)
            requireApprovedDavOrigin(loginUrl, normalized, DavOrigins.None)
            if (canonicalOrigin(response.url)?.startsWith("https:") == true) {
                requireApprovedDavOrigin(pollEndpoint, response.url, DavOrigins.None)
                requireApprovedDavOrigin(loginUrl, response.url, DavOrigins.None)
            }
            LoginFlowStart(
                loginUrl = loginUrl,
                pollEndpoint = pollEndpoint,
                token = poll.requireString("token"),
                enteredServerUrl = normalized,
            )
        }
    }

    private suspend fun executeStartRequest(initialUrl: String, normalizedServer: String): HttpResponse {
        var currentUrl = initialUrl
        var method = "POST"
        repeat(MAX_REDIRECTS + 1) {
            requireApprovedDavOrigin(currentUrl, normalizedServer, DavOrigins.None)
            val builder = HttpRequestBuilder()
                .url(currentUrl)
                .header("User-Agent", USER_AGENT)
                .followRedirects(false)
            if (method == "POST") {
                builder.post(formBody().toRequestBody(FORM))
            } else {
                builder.get()
            }
            val response = transport.execute(builder.build())
            val location = response.header("Location")?.takeIf { it.isNotBlank() }
            if (response.code !in REDIRECT_STATUSES || location == null) return response
            val nextUrl = resolveUri(response.url, location)
            // Validate every redirect hop before following so start() cannot be redirected
            // off-origin or downgraded from HTTPS to plain HTTP.
            requireApprovedDavOrigin(nextUrl, normalizedServer, DavOrigins.None)
            if (canonicalOrigin(currentUrl)?.startsWith("https:") == true) {
                requireApprovedDavOrigin(nextUrl, currentUrl, DavOrigins.None)
            }
            currentUrl = nextUrl
            if (response.code == 303) method = "GET"
        }
        throw IOException("Too many redirects from $initialUrl")
    }

    suspend fun pollUntilComplete(
        pollEndpoint: String,
        token: String,
        maxAttempts: Int = 120,
        delayMillis: Long = 2_000,
    ): LoginFlowResult = withContext(Dispatchers.IO) {
        repeat(maxAttempts) {
            val result = pollOnce(pollEndpoint, token)
            if (result != null) return@withContext result
            delay(delayMillis)
        }
        error("Nextcloud login timed out before credentials were granted.")
    }

    suspend fun pollOnce(pollEndpoint: String, token: String): LoginFlowResult? = withContext(Dispatchers.IO) {
        requireApprovedDavOrigin(pollEndpoint, pollEndpoint, DavOrigins.None)
        val request = HttpRequestBuilder()
            .url(pollEndpoint)
            .post(formBody("token" to token).toRequestBody(FORM))
            .header("User-Agent", USER_AGENT)
            .followRedirects(false)
            .build()
        transport.execute(request).use { response ->
            if (response.code == 404) return@withContext null
            if (!response.isSuccessful) error("Login polling failed: HTTP ${response.code}")
            val json = parseJsonObject(response.bodyText())
            LoginFlowResult(
                serverUrl = normalizeServer(json.requireString("server")),
                loginName = json.requireString("loginName"),
                appPassword = json.requireString("appPassword"),
            )
        }
    }

    // A real JSON parser: Nextcloud escapes non-ASCII login names (e.g. "\u00e9") and tags.
    private fun parseJsonObject(body: String): JSONObject =
        try {
            JSONObject(body)
        } catch (error: JSONException) {
            throw IllegalStateException("Nextcloud returned an invalid login response.", error)
        }

    private fun JSONObject.requireString(key: String): String =
        optString(key).takeIf { has(key) && !isNull(key) && it.isNotEmpty() }
            ?: error("Missing '$key' in Nextcloud response.")

    companion object {
        val USER_AGENT = "KGS-Calendar-$kgsPlatformName/0.1"
        private val FORM = "application/x-www-form-urlencoded".toMediaType()
        private const val MAX_REDIRECTS = 10
        private val REDIRECT_STATUSES = setOf(300, 301, 302, 303, 307, 308)
    }
}
