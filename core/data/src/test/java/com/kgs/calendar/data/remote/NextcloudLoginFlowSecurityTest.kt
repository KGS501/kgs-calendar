package com.kgs.calendar.data.remote

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.kgs.calendar.data.CalDavXml
import com.kgs.calendar.data.CalendarDataComponents
import com.kgs.calendar.data.InMemoryCredentialsStore
import com.kgs.calendar.data.TEST_ZONE
import com.kgs.calendar.data.ical.IcalCodec
import com.kgs.calendar.data.local.KgsDatabase
import com.kgs.calendar.data.provider.AndroidCalendarProviderClient
import com.kgs.calendar.platform.HttpRequest
import com.kgs.calendar.platform.HttpResponse
import com.kgs.calendar.platform.HttpTransport
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

class NextcloudLoginFlowSecurityTest {
    private lateinit var entered: MockWebServer
    private lateinit var other: MockWebServer
    private lateinit var client: NextcloudLoginFlowClient

    private val enteredUrl get() = entered.url("/").toString().trimEnd('/')
    private val otherUrl get() = other.url("/").toString().trimEnd('/')

    @Before
    fun setUp() {
        entered = MockWebServer().apply { start() }
        other = MockWebServer().apply { start() }
        client = NextcloudLoginFlowClient(OkHttpClient())
    }

    @After
    fun tearDown() {
        entered.shutdown()
        other.shutdown()
    }

    private fun jsonBody(login: String, endpoint: String, token: String = "tok") =
        """{"poll":{"token":"$token","endpoint":"$endpoint"},"login":"$login"}"""

    @Test
    fun startRejectsNonHttpLoginUrls() {
        val maliciousLogins = listOf(
            "file:///etc/passwd",
            "ms-msdt:/id PCWDiagnostic",
            "javascript:alert(1)",
            "intent://evil/#Intent;end",
            "android://calendar/1",
        )
        for (badLogin in maliciousLogins) {
            entered.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody(jsonBody(login = badLogin, endpoint = "$enteredUrl/poll")),
            )
            val error = assertThrows(CalDavOriginNotApprovedException::class.java) {
                runBlocking { client.start(enteredUrl) }
            }
            assertFalse("Expected non-HTTP loginUrl $badLogin to be unapprovable", error.approvable)
        }
    }

    @Test
    fun startRejectsCrossOriginLoginUrl() {
        entered.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(jsonBody(login = "$otherUrl/login", endpoint = "$enteredUrl/poll")),
        )

        assertThrows(CalDavOriginNotApprovedException::class.java) {
            runBlocking { client.start(enteredUrl) }
        }
        assertEquals(0, other.requestCount)
    }

    @Test
    fun startRejectsLoginUrlWithEmbeddedUserInfo() {
        val transport = ScriptedTransport { request ->
            HttpResponse(
                code = 200,
                headers = listOf("Content-Type" to "application/json"),
                body = jsonBody(
                    login = "https://user:pass@cloud.example/login",
                    endpoint = "https://cloud.example/poll",
                ).encodeToByteArray(),
                url = request.url,
            )
        }
        val fakeClient = NextcloudLoginFlowClient(transport)

        val error = assertThrows(CalDavOriginNotApprovedException::class.java) {
            runBlocking { fakeClient.start("https://cloud.example") }
        }
        assertFalse(error.approvable)
    }

    @Test
    fun startRejectsCrossOriginRedirectWithoutContactingTarget() {
        entered.enqueue(
            MockResponse()
                .setResponseCode(302)
                .setHeader("Location", "$otherUrl/index.php/login/v2"),
        )

        assertThrows(CalDavOriginNotApprovedException::class.java) {
            runBlocking { client.start(enteredUrl) }
        }
        assertEquals(0, other.requestCount)
    }

    @Test
    fun startRejectsHttpsToHttpDowngradeRedirect() {
        val transport = ScriptedTransport { request ->
            if (request.url == "https://cloud.example/index.php/login/v2") {
                HttpResponse(
                    code = 301,
                    headers = listOf("Location" to "http://cloud.example/index.php/login/v2"),
                    body = ByteArray(0),
                    url = request.url,
                )
            } else {
                error("Unexpected request to ${request.url}")
            }
        }
        val fakeClient = NextcloudLoginFlowClient(transport)

        val error = assertThrows(CalDavOriginNotApprovedException::class.java) {
            runBlocking { fakeClient.start("https://cloud.example") }
        }
        assertTrue(error.isDowngrade)
        assertEquals(listOf("https://cloud.example/index.php/login/v2"), transport.requestedUrls)
    }

    @Test
    fun startAllowsSameOriginRedirectAndHttpToHttpsUpgrade() = runTest {
        entered.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/index.php/login/v2" -> MockResponse()
                    .setResponseCode(301)
                    .setHeader("Location", "/nextcloud/index.php/login/v2")
                "/nextcloud/index.php/login/v2" -> MockResponse()
                    .setResponseCode(200)
                    .setBody(jsonBody(login = "$enteredUrl/nextcloud/login", endpoint = "$enteredUrl/nextcloud/poll"))
                else -> MockResponse().setResponseCode(404)
            }
        }

        val started = client.start(enteredUrl)
        assertEquals("$enteredUrl/nextcloud/login", started.loginUrl)
        assertEquals("$enteredUrl/nextcloud/poll", started.pollEndpoint)
        assertEquals(enteredUrl, started.enteredServerUrl)

        val upgradeTransport = ScriptedTransport { request ->
            when (request.url) {
                "http://cloud.example/index.php/login/v2" -> HttpResponse(
                    code = 301,
                    headers = listOf("Location" to "https://cloud.example/index.php/login/v2"),
                    body = ByteArray(0),
                    url = request.url,
                )
                "https://cloud.example/index.php/login/v2" -> HttpResponse(
                    code = 200,
                    headers = listOf("Content-Type" to "application/json"),
                    body = jsonBody(
                        login = "https://cloud.example/login/flow",
                        endpoint = "https://cloud.example/login/poll",
                    ).encodeToByteArray(),
                    url = request.url,
                )
                else -> error("Unexpected request: ${request.url}")
            }
        }

        val upgraded = NextcloudLoginFlowClient(upgradeTransport).start("http://cloud.example")
        assertEquals("https://cloud.example/login/flow", upgraded.loginUrl)
        assertEquals("https://cloud.example/login/poll", upgraded.pollEndpoint)
        assertEquals("http://cloud.example", upgraded.enteredServerUrl)
    }

    @Test
    fun startRejectsHttpPollEndpointAfterHttpsUpgrade() {
        val transport = ScriptedTransport { request ->
            when (request.url) {
                "http://cloud.example/index.php/login/v2" -> HttpResponse(
                    code = 301,
                    headers = listOf("Location" to "https://cloud.example/index.php/login/v2"),
                    body = ByteArray(0),
                    url = request.url,
                )
                "https://cloud.example/index.php/login/v2" -> HttpResponse(
                    code = 200,
                    headers = listOf("Content-Type" to "application/json"),
                    body = jsonBody(
                        login = "https://cloud.example/login/flow",
                        endpoint = "http://cloud.example/login/poll",
                    ).encodeToByteArray(),
                    url = request.url,
                )
                else -> error("Unexpected request: ${request.url}")
            }
        }

        val error = assertThrows(CalDavOriginNotApprovedException::class.java) {
            runBlocking { NextcloudLoginFlowClient(transport).start("http://cloud.example") }
        }
        assertTrue(error.isDowngrade)
    }
}

@RunWith(RobolectricTestRunner::class)
class NextcloudLoginFlowCompletionSecurityTest {
    private lateinit var database: KgsDatabase

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, KgsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun componentsWith(transport: HttpTransport): CalendarDataComponents {
        val context: Context = ApplicationProvider.getApplicationContext()
        return CalendarDataComponents(
            database = database,
            credentialsStore = InMemoryCredentialsStore(),
            loginFlowClient = NextcloudLoginFlowClient(transport),
            calDavClient = CalDavHttpClient(transport),
            androidCalendarProviderClient = AndroidCalendarProviderClient(context, TEST_ZONE),
            icalCodec = IcalCodec(TEST_ZONE),
            readOnlyHttpClient = transport,
            zoneId = TEST_ZONE,
        )
    }

    @Test
    fun completeLoginFlowRefusesHttpsToHttpDowngradeWithoutSendingPassword() {
        val transport = ScriptedTransport { request ->
            if (request.url == "https://cloud.example/login/v2/poll") {
                HttpResponse(
                    code = 200,
                    headers = listOf("Content-Type" to "application/json"),
                    body = """{"server":"http://cloud.example","loginName":"alice","appPassword":"s3cret"}""".encodeToByteArray(),
                    url = request.url,
                )
            } else {
                error("Credentials must never be sent to downgraded URL: ${request.url}")
            }
        }
        val components = componentsWith(transport)

        val error = assertThrows(CalDavOriginNotApprovedException::class.java) {
            runBlocking {
                components.sources.completeLoginFlow(
                    pollEndpoint = "https://cloud.example/login/v2/poll",
                    token = "tok",
                    expectedServerUrl = "https://cloud.example",
                )
            }
        }
        assertTrue(error.isDowngrade)
        assertEquals(listOf("https://cloud.example/login/v2/poll"), transport.requestedUrls)
    }

    @Test
    fun completeLoginFlowRequiresApprovalForCrossOriginServerUrlWithoutSendingPassword() {
        val transport = ScriptedTransport { request ->
            if (request.url == "https://cloud.example/login/v2/poll") {
                HttpResponse(
                    code = 200,
                    headers = listOf("Content-Type" to "application/json"),
                    body = """{"server":"https://evil.example","loginName":"alice","appPassword":"s3cret"}""".encodeToByteArray(),
                    url = request.url,
                )
            } else {
                error("Credentials must never be sent to unapproved origin: ${request.url}")
            }
        }
        val components = componentsWith(transport)

        val approval = assertThrows(CalDavOriginApprovalRequired::class.java) {
            runBlocking {
                components.sources.completeLoginFlow(
                    pollEndpoint = "https://cloud.example/login/v2/poll",
                    token = "tok",
                    expectedServerUrl = "https://cloud.example",
                )
            }
        }
        assertEquals("https://evil.example:443", approval.origin)
        assertEquals("https://evil.example", approval.serverUrl)
        assertEquals("alice", approval.username)
        assertEquals("s3cret", approval.appPassword)
        assertEquals(listOf("https://cloud.example/login/v2/poll"), transport.requestedUrls)
    }

    @Test
    fun completeLoginFlowRefusesDowngradeFromHttpsPollEndpointEvenWhenEnteredWasHttp() {
        val transport = ScriptedTransport { request ->
            if (request.url == "https://cloud.example/login/v2/poll") {
                HttpResponse(
                    code = 200,
                    headers = listOf("Content-Type" to "application/json"),
                    body = """{"server":"http://cloud.example","loginName":"alice","appPassword":"s3cret"}""".encodeToByteArray(),
                    url = request.url,
                )
            } else {
                error("Unexpected request: ${request.url}")
            }
        }
        val components = componentsWith(transport)

        val error = assertThrows(CalDavOriginNotApprovedException::class.java) {
            runBlocking {
                components.sources.completeLoginFlow(
                    pollEndpoint = "https://cloud.example/login/v2/poll",
                    token = "tok",
                    expectedServerUrl = "http://cloud.example",
                )
            }
        }
        assertTrue(error.isDowngrade)
        assertEquals(listOf("https://cloud.example/login/v2/poll"), transport.requestedUrls)
    }

    @Test
    fun completeLoginFlowSucceedsForSameOriginResultServerUrl() = runTest {
        val transport = ScriptedTransport { request ->
            when {
                request.url == "https://cloud.example/login/v2/poll" -> HttpResponse(
                    code = 200,
                    headers = listOf("Content-Type" to "application/json"),
                    body = """{"server":"https://cloud.example/nextcloud","loginName":"alice","appPassword":"s3cret"}""".encodeToByteArray(),
                    url = request.url,
                )
                request.method == "OPTIONS" -> HttpResponse(
                    code = 200,
                    headers = listOf("DAV" to "1, 3, calendar-access"),
                    body = ByteArray(0),
                    url = request.url,
                )
                request.url == "https://cloud.example/nextcloud" -> HttpResponse(
                    code = 207,
                    headers = listOf("Content-Type" to "application/xml"),
                    body = CalDavXml.serviceRoot("/nextcloud/", "/nextcloud/principals/alice/").encodeToByteArray(),
                    url = request.url,
                )
                request.url == "https://cloud.example/nextcloud/principals/alice/" -> HttpResponse(
                    code = 207,
                    headers = listOf("Content-Type" to "application/xml"),
                    body = CalDavXml.principal("/nextcloud/principals/alice/", "/nextcloud/calendars/alice/", "alice@cloud.example").encodeToByteArray(),
                    url = request.url,
                )
                request.url == "https://cloud.example/nextcloud/calendars/alice/" -> HttpResponse(
                    code = 207,
                    headers = listOf("Content-Type" to "application/xml"),
                    body = CalDavXml.multistatus(
                        CalDavXml.calendarCollection(
                            href = "/nextcloud/calendars/alice/work/",
                            displayName = "Work",
                            components = setOf("VEVENT"),
                            readOnly = false,
                            supportsSyncCollection = true,
                            syncToken = "tok-1",
                            ctag = "ctag-1",
                        ),
                    ).encodeToByteArray(),
                    url = request.url,
                )
                else -> HttpResponse(404, emptyList(), ByteArray(0), request.url)
            }
        }
        val components = componentsWith(transport)

        val account = components.sources.completeLoginFlow(
            pollEndpoint = "https://cloud.example/login/v2/poll",
            token = "tok",
            expectedServerUrl = "https://cloud.example",
        )
        assertEquals("https://cloud.example/nextcloud", account.serverUrl)
        assertEquals("alice", account.username)
    }
}

private class ScriptedTransport(
    private val handler: (HttpRequest) -> HttpResponse,
) : HttpTransport {
    val requestedUrls = mutableListOf<String>()

    override suspend fun execute(request: HttpRequest): HttpResponse {
        requestedUrls += request.url
        return handler(request)
    }
}
