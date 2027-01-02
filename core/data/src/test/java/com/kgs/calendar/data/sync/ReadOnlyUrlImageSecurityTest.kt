package com.kgs.calendar.data.sync

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.kgs.calendar.data.CalendarDataComponents
import com.kgs.calendar.data.InMemoryCredentialsStore
import com.kgs.calendar.data.RepositoryHarness
import com.kgs.calendar.data.SampleIcs
import com.kgs.calendar.data.TEST_ZONE
import com.kgs.calendar.data.account.SourceImageKeys
import com.kgs.calendar.data.account.SourceImageStore
import com.kgs.calendar.data.ical.IcalCodec
import com.kgs.calendar.data.local.KgsDatabase
import com.kgs.calendar.data.local.entity.CollectionEntity
import com.kgs.calendar.data.provider.AndroidCalendarProviderClient
import com.kgs.calendar.data.remote.CalDavHttpClient
import com.kgs.calendar.data.remote.NextcloudLoginFlowClient
import com.kgs.calendar.domain.model.SourceType
import com.kgs.calendar.domain.source.publicCalendarUrl
import com.kgs.calendar.platform.HttpRequest
import com.kgs.calendar.platform.HttpResponse
import com.kgs.calendar.platform.HttpTransport
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReadOnlyUrlImageSecurityTest {
    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var feedServer: MockWebServer
    private lateinit var otherServer: MockWebServer

    @Before
    fun setUp() {
        feedServer = MockWebServer().apply { start() }
        otherServer = MockWebServer().apply { start() }
    }

    @After
    fun tearDown() {
        feedServer.shutdown()
        otherServer.shutdown()
    }

    private fun pngBytes(): ByteArray {
        val bitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
        return ByteArrayOutputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
            it.toByteArray()
        }
    }

    private fun feedWithImage(imageUrl: String) = SampleIcs.calendar(
        "IMAGE;VALUE=URI:$imageUrl",
        "BEGIN:VEVENT",
        "UID:evt-1",
        "DTSTAMP:20260901T000000Z",
        "DTSTART;VALUE=DATE:20261003",
        "DTEND;VALUE=DATE:20261004",
        "SUMMARY:Holiday",
        "END:VEVENT",
    )

    @Test
    fun allowsSameOriginFeedImageWithImageContentType() = runTest {
        val imageUrl = feedServer.url("/logo.png").toString()
        val png = pngBytes()
        feedServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/feed.ics" -> MockResponse()
                    .setHeader("Content-Type", "text/calendar; charset=utf-8")
                    .setBody(feedWithImage(imageUrl))
                "/logo.png" -> MockResponse()
                    .setHeader("Content-Type", "image/png")
                    .setBody(Buffer().write(png))
                else -> MockResponse().setResponseCode(404)
            }
        }

        RepositoryHarness(sourceImageDirectory = folder.newFolder()).use { harness ->
            val account = harness.repository.addReadOnlyCalendar(feedServer.url("/feed.ics").toString(), "Feed")
            assertTrue(SourceImageKeys.account(account.id) in harness.components.sourceImages.images.value)
        }
    }

    @Test
    fun allowsSameOriginRedirectForFeedImage() = runTest {
        val imageUrl = feedServer.url("/logo.png").toString()
        val png = pngBytes()
        feedServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/feed.ics" -> MockResponse()
                    .setHeader("Content-Type", "text/calendar; charset=utf-8")
                    .setBody(feedWithImage(imageUrl))
                "/logo.png" -> MockResponse()
                    .setResponseCode(302)
                    .setHeader("Location", "/assets/logo.png")
                "/assets/logo.png" -> MockResponse()
                    .setHeader("Content-Type", "image/png")
                    .setBody(Buffer().write(png))
                else -> MockResponse().setResponseCode(404)
            }
        }

        RepositoryHarness(sourceImageDirectory = folder.newFolder()).use { harness ->
            val account = harness.repository.addReadOnlyCalendar(feedServer.url("/feed.ics").toString(), "Feed")
            assertTrue(SourceImageKeys.account(account.id) in harness.components.sourceImages.images.value)
        }
    }

    @Test
    fun refusesCrossOriginFeedImageWithoutContactingOtherOrigin() = runTest {
        val crossOriginImageUrl = otherServer.url("/tracker.png").toString()
        val png = pngBytes()
        feedServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/feed.ics" -> MockResponse()
                    .setHeader("Content-Type", "text/calendar; charset=utf-8")
                    .setBody(feedWithImage(crossOriginImageUrl))
                else -> MockResponse().setResponseCode(404)
            }
        }
        otherServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = MockResponse()
                .setHeader("Content-Type", "image/png")
                .setBody(Buffer().write(png))
        }

        RepositoryHarness(sourceImageDirectory = folder.newFolder()).use { harness ->
            val account = harness.repository.addReadOnlyCalendar(feedServer.url("/feed.ics").toString(), "Feed")
            assertEquals(0, otherServer.requestCount)
            assertFalse(SourceImageKeys.account(account.id) in harness.components.sourceImages.images.value)
        }
    }

    @Test
    fun refusesSameOriginRedirectToCrossOriginImage() = runTest {
        val imageUrl = feedServer.url("/logo.png").toString()
        val otherImageUrl = otherServer.url("/secret.png").toString()
        val png = pngBytes()
        feedServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/feed.ics" -> MockResponse()
                    .setHeader("Content-Type", "text/calendar; charset=utf-8")
                    .setBody(feedWithImage(imageUrl))
                "/logo.png" -> MockResponse()
                    .setResponseCode(302)
                    .setHeader("Location", otherImageUrl)
                else -> MockResponse().setResponseCode(404)
            }
        }
        otherServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = MockResponse()
                .setHeader("Content-Type", "image/png")
                .setBody(Buffer().write(png))
        }

        RepositoryHarness(sourceImageDirectory = folder.newFolder()).use { harness ->
            val account = harness.repository.addReadOnlyCalendar(feedServer.url("/feed.ics").toString(), "Feed")
            assertEquals(0, otherServer.requestCount)
            assertFalse(SourceImageKeys.account(account.id) in harness.components.sourceImages.images.value)
        }
    }

    @Test
    fun refusesNonImageContentTypeForFeedImage() = runTest {
        val imageUrl = feedServer.url("/logo.png").toString()
        val png = pngBytes()
        feedServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/feed.ics" -> MockResponse()
                    .setHeader("Content-Type", "text/calendar; charset=utf-8")
                    .setBody(feedWithImage(imageUrl))
                "/logo.png" -> MockResponse()
                    .setHeader("Content-Type", "text/html")
                    .setBody(Buffer().write(png))
                else -> MockResponse().setResponseCode(404)
            }
        }

        RepositoryHarness(sourceImageDirectory = folder.newFolder()).use { harness ->
            val account = harness.repository.addReadOnlyCalendar(feedServer.url("/feed.ics").toString(), "Feed")
            assertFalse(SourceImageKeys.account(account.id) in harness.components.sourceImages.images.value)
        }
    }

    @Test
    fun refusesHttpsToHttpDowngradeAndAllowsHttpToHttpsUpgradeForFeedImage() = runTest {
        val png = pngBytes()
        val requestedUrls = mutableListOf<String>()
        val transport = object : HttpTransport {
            override suspend fun execute(request: HttpRequest): HttpResponse {
                requestedUrls += request.url
                return when (request.url) {
                    "https://feeds.example/downgrade.ics" -> HttpResponse(
                        code = 200,
                        headers = listOf("Content-Type" to "text/calendar; charset=utf-8"),
                        body = feedWithImage("http://feeds.example/logo.png").encodeToByteArray(),
                        url = request.url,
                    )
                    "http://feeds.example/upgrade.ics" -> HttpResponse(
                        code = 200,
                        headers = listOf("Content-Type" to "text/calendar; charset=utf-8"),
                        body = feedWithImage("https://feeds.example/logo.png").encodeToByteArray(),
                        url = request.url,
                    )
                    "https://feeds.example/logo.png" -> HttpResponse(
                        code = 200,
                        headers = listOf("Content-Type" to "image/png"),
                        body = png,
                        url = request.url,
                    )
                    else -> HttpResponse(404, emptyList(), ByteArray(0), request.url)
                }
            }
        }

        val context: Context = ApplicationProvider.getApplicationContext()
        val database = Room.inMemoryDatabaseBuilder(context, KgsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val components = CalendarDataComponents(
                database = database,
                credentialsStore = InMemoryCredentialsStore(),
                loginFlowClient = NextcloudLoginFlowClient(transport),
                calDavClient = CalDavHttpClient(transport),
                androidCalendarProviderClient = AndroidCalendarProviderClient(context, TEST_ZONE),
                icalCodec = IcalCodec(TEST_ZONE),
                readOnlyHttpClient = transport,
                zoneId = TEST_ZONE,
                sourceImages = SourceImageStore(folder.newFolder()),
            )

            val downgraded = components.sources.addReadOnlyCalendar("https://feeds.example/downgrade.ics", "HTTPS Feed")
            assertFalse("http://feeds.example/logo.png" in requestedUrls)
            assertFalse(SourceImageKeys.account(downgraded.id) in components.sourceImages.images.value)

            val upgraded = components.sources.addReadOnlyCalendar("http://feeds.example/upgrade.ics", "HTTP Feed")
            assertTrue("https://feeds.example/logo.png" in requestedUrls)
            assertTrue(SourceImageKeys.account(upgraded.id) in components.sourceImages.images.value)
        } finally {
            database.close()
        }
    }

    @Test
    fun publicCalendarUrlSuppressesEmbeddedCredentials() {
        fun collection(type: SourceType, externalId: String? = null, capabilitiesJson: String? = null) = CollectionEntity(
            href = "/c/",
            accountId = "a",
            displayName = "Calendar",
            color = 0,
            supportsEvents = true,
            supportsTasks = false,
            syncToken = null,
            ctag = null,
            sourceType = type,
            externalId = externalId,
            capabilitiesJson = capabilitiesJson,
        )

        assertNull(collection(SourceType.ReadOnlyUrl, "https://user:secret@example.test/cal.ics").publicCalendarUrl())
        assertNull(collection(SourceType.ReadOnlyUrl, "webcal://user:secret@example.test/cal.ics").publicCalendarUrl())
        assertNull(collection(SourceType.CalDav, capabilitiesJson = """{"publicUrl":"https://user:secret@cloud.example/p/1"}""").publicCalendarUrl())
        assertEquals("https://example.test/cal.ics", collection(SourceType.ReadOnlyUrl, "https://example.test/cal.ics").publicCalendarUrl())
    }
}
