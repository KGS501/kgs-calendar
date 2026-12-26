package com.kgs.calendar.ui

import android.app.Application
import android.content.ContextWrapper
import android.content.Intent
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.test.core.app.ApplicationProvider
import com.kgs.calendar.data.settings.SettingsStore
import com.kgs.calendar.time.*
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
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
            LocalDate(2026, 12, 24), emptySet(), ZoneId.systemDefault(), appLocaleOf(language),
        ))
        assertEquals("😶‍🌫️Maybe it's this app?", task("en").notes)
        assertEquals("Open-Source-Projekte unterstützen", task("de").title)
        assertEquals("😶‍🌫️Vielleicht diese App?", task("de").notes)
    }

    @Test fun appearsEveryYearOnTheCurrentDayFromThe24thToThe26th() {
        for (year in 2026..2028) {
            assertFalse(ChristmasSupport.visible(LocalDate(year, 11, 25)))
            assertFalse(ChristmasSupport.visible(LocalDate(year, 12, 23)))
            assertFalse(ChristmasSupport.visible(LocalDate(year, 12, 27)))
            assertFalse(ChristmasSupport.visible(LocalDate(year + 1, 1, 25)))
            for (zone in listOf("Pacific/Kiritimati", "Europe/Berlin", "America/Los_Angeles").map(ZoneId::of)) {
                for (day in 24..26) {
                    val today = LocalDate(year, 12, day)
                    val card = requireNotNull(ChristmasSupport.task(today, setOf(year - 1), zone))
                    assertEquals(today.atStartOfDay(zone).toInstant().toEpochMilli(), card.dueAtMillis)
                    assertEquals(year, ChristmasSupport.yearOf(card.resourceHref))
                    assertTrue(card.isChristmasSupport)
                    assertNull(ChristmasSupport.task(today, setOf(year), zone))
                }
            }
        }
    }

    @Test fun recognisesTheFirstReleasesCardAndNoRealTask() {
        assertEquals(2026, ChristmasSupport.yearOf("kgs-ui://christmas-2026/support"))
        assertTrue(ChristmasSupport.isCollection("kgs-ui://christmas-2026"))
        for (href in listOf("", "kgs-ui://christmas-2026", "kgs-ui://christmas-/support", "/dav/christmas-2026/support")) {
            assertNull(ChristmasSupport.yearOf(href))
        }
    }

    @Test fun aDismissalCountsForItsYearOnly() = runBlocking {
        assertEquals(emptySet<Int>(), settings.christmasSupportDismissedYears.first())
        settings.dismissChristmasSupport(2026)
        assertEquals(setOf(2026), settings.christmasSupportDismissedYears.first())
        settings.dismissChristmasSupport(2028)
        assertEquals(setOf(2026, 2028), settings.christmasSupportDismissedYears.first())
    }

    @Test fun aDismissalFromTheFirstReleaseStillHidesTheCardIn2026() = runBlocking {
        val store = PreferenceDataStoreFactory.create(scope = storeScope) { File(folder.root, "first.preferences_pb") }
        store.edit { it[booleanPreferencesKey("christmas_support_2026_dismissed")] = true }
        assertEquals(setOf(2026), SettingsStore(store).christmasSupportDismissedYears.first())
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
