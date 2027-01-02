package com.kgs.calendar

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.net.InetAddress

class WebcalSubscriptionInstrumentedTest {
    @Test
    fun webcalFeedLoadsOverHttpOnAndroid() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val graph = KgsCalendarApplication.graph(context)
        val repository = graph.repository
        val feed = """
            BEGIN:VCALENDAR
            VERSION:2.0
            PRODID:-//KGS//Webcal test//EN
            BEGIN:VEVENT
            UID:android-webcal-test
            DTSTAMP:20260928T000000Z
            DTSTART;VALUE=DATE:20261012
            DTEND;VALUE=DATE:20261013
            SUMMARY:HTTP subscription on Android
            END:VEVENT
            END:VCALENDAR
        """.trimIndent().replace("\n", "\r\n")
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setHeader("Content-Type", "text/calendar").setBody(feed))
            server.start(InetAddress.getByName("127.0.0.1"), 0)
            val url = "webcal://127.0.0.1:${server.port}/calendar.ics"
            withContext(Dispatchers.IO) {
                val account = repository.addReadOnlyCalendar(url, "Android webcal test")
                try {
                    assertEquals(url, account.serverUrl)
                    assertNull(account.syncError)
                    // Feed resource names include a generated suffix. Identify the
                    // imported event by its collection and the UID in the response.
                    val collection = graph.database.collectionDao().forAccount(account.id).single()
                    val event = graph.database.eventDao().forCollection(collection.href).single()
                    assertEquals("android-webcal-test", event.uid)
                    assertEquals("HTTP subscription on Android", event.title)
                } finally {
                    repository.deleteAccount(account.id)
                }
            }
        }
    }
}
