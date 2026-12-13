package com.kgs.calendar.ui

import android.app.Application
import android.content.ContextWrapper
import android.content.Intent
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.kgs.calendar.data.settings.SettingsStore
import com.kgs.calendar.time.ZoneId
import com.kgs.calendar.time.appLocaleOf
import com.kgs.calendar.time.systemDefault
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ChristmasSupportTest {
    @get:Rule val folder = TemporaryFolder()
    private val storeScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val settings by lazy {
        SettingsStore(PreferenceDataStoreFactory.create(scope = storeScope) {
            File(folder.root, "support.preferences_pb")
        })
    }

    private val launches = mutableListOf<String>()
    private val browser = object : ContextWrapper(ApplicationProvider.getApplicationContext<Application>()) {
        override fun startActivity(intent: Intent) {
            assertEquals(Intent.ACTION_VIEW, intent.action)
            launches += intent.dataString.orEmpty()
        }
    }

    @After fun tearDown() = storeScope.cancel()

    @Test fun localizedChristmasCopy() {
        fun task(language: String) = requireNotNull(ChristmasSupport.task(
            ChristmasSupport.date, false, ZoneId.systemDefault(), appLocaleOf(language),
        ))
        assertEquals("😶‍🌫️Maybe it's this app?", task("en").notes)
        assertEquals("Open-Source-Projekte unterstützen", task("de").title)
        assertEquals("😶‍🌫️Vielleicht diese App?", task("de").notes)
    }

    @Test fun greetingOpensOnceEvenWithRapidTapsAndAfterRestart() = runBlocking {
        val links = SponsorLinks(this, settings)
        val first = links.open(browser, onlyIfNew = true)
        val second = links.open(browser, onlyIfNew = true)
        first.join()
        second.join()
        assertTrue(settings.sponsorsOpened.first())
        SponsorLinks(this, settings).open(browser, onlyIfNew = true).join()
        assertEquals(listOf(SponsorProjectUrl), launches)
    }

    @Test fun previousExplicitVisitSuppressesGreetingButManualVisitsRemainAvailable() = runBlocking {
        SponsorLinks(this, settings).open(browser, onlyIfNew = false).join()
        val links = SponsorLinks(this, settings)
        links.open(browser, onlyIfNew = true).join()
        assertEquals(listOf(SponsorProjectUrl), launches)
        links.open(browser, onlyIfNew = false).join()
        assertEquals(listOf(SponsorProjectUrl, SponsorProjectUrl), launches)
    }

    @Test fun missingBrowserDoesNotCountAsAVisit() = runBlocking {
        val unavailable = object : ContextWrapper(browser) {
            override fun startActivity(intent: Intent) = throw android.content.ActivityNotFoundException()
        }
        val links = SponsorLinks(this, settings)
        links.open(unavailable, onlyIfNew = false).join()
        assertFalse(settings.sponsorsOpened.first())
        links.open(browser, onlyIfNew = true).join()
        assertEquals(listOf(SponsorProjectUrl), launches)
    }
}
