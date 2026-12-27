package com.kgs.calendar.data.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SettingsStoreWhatsNewTest {
    @get:Rule val folder = TemporaryFolder()
    private var scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private fun preferences() = PreferenceDataStoreFactory.create(scope = scope) {
        File(folder.root, "updates.preferences_pb")
    }

    @After fun close() = scope.cancel()

    @Test fun newInstallOnlySeesWelcome() = runBlocking {
        val store = SettingsStore(preferences())
        assertFalse(store.whatsNewPending.first())
        store.setWelcomeCompleted(true)
        assertFalse(store.whatsNewPending.first())
    }

    @Test fun existingInstallSeesHighlightsUntilDismissalAcrossRestarts() = runBlocking {
        val prefs = preferences()
        prefs.edit { it[booleanPreferencesKey("welcome_completed")] = true }
        val store = SettingsStore(prefs)
        assertTrue(store.whatsNewPending.first())
        prefs.edit { it[stringPreferencesKey("last_whats_new")] = "2.0" }
        assertTrue(store.whatsNewPending.first())
        // The V.2.1.0 previews showed these same highlights, the first one under a shorter marker.
        for (preview in listOf("2.1", "V.2.1.0")) {
            prefs.edit { it[stringPreferencesKey("last_whats_new")] = preview }
            assertFalse(store.whatsNewPending.first())
        }
        prefs.edit { it.remove(stringPreferencesKey("last_whats_new")) }
        store.dismissWhatsNew()
        assertFalse(store.whatsNewPending.first())

        scope.coroutineContext[Job]!!.cancelAndJoin()
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        assertFalse(SettingsStore(preferences()).whatsNewPending.first())
    }
}
