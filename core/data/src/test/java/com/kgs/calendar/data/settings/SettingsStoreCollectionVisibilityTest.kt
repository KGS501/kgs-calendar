package com.kgs.calendar.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferencesSerializer
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.kgs.calendar.data.local.entity.CollectionEntity
import com.kgs.calendar.domain.source.CategorySync
import com.kgs.calendar.domain.source.CollectionVisibility
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okio.FileSystem
import okio.Path.Companion.toPath
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SettingsStoreCollectionVisibilityTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val scopes = mutableListOf<CoroutineScope>()

    @After
    fun tearDown() {
        scopes.forEach { it.cancel() }
    }

    @Test
    fun focusAndSidebarPreferencesSurviveRestartWithoutChangingReminderVisibility() = runBlocking {
        val file = File(tempFolder.root, "settings.preferences_pb")
        val (firstScope, firstStore) = store(file)
        val order = listOf("group:home", "calendar:personal", "calendar:birthdays")
        firstStore.setCollectionHiddenInViews("work", hidden = true)
        firstStore.configureFocus(setOf("personal"), activate = true)
        firstStore.setSidebarOrder(order)
        firstStore.setPriorityLabels(true)
        firstStore.setHideCreate(true)
        firstScope.coroutineContext[Job]!!.cancelAndJoin()
        scopes.remove(firstScope)

        val (_, reopened) = store(file)
        val expected = ViewOptions(
            focusCalendars = setOf("personal"), focused = true,
            priorityLabels = true, hideCreateOutsideAgenda = true, sidebarOrder = order,
        )
        assertEquals(expected, reopened.viewOptions.first())
        assertEquals(CollectionVisibility(hiddenCollectionHrefs = setOf("work")), reopened.collectionVisibility.first())
        reopened.toggleFocus()
        assertEquals(expected.copy(focused = false), reopened.viewOptions.first())
        reopened.configureFocus(emptySet(), activate = true)
        reopened.toggleFocus()
        assertEquals(false, reopened.viewOptions.first().focused)
    }

    @Test
    fun tabletColumnsAreKeptPerOrientation() = runBlocking {
        val file = File(tempFolder.root, "settings.preferences_pb")
        val (firstScope, firstStore) = store(file)
        assertEquals(TabletPaneLayouts(), firstStore.tabletPanes.first())
        val landscape = TabletPanes(sidebarWidthDp = 312.5f, sidebarPinned = true, tasksWidthDp = 360f, tasksPinned = true)
        firstStore.setTabletPanes(landscape = true, landscape)
        assertEquals(TabletPaneLayouts(landscape = landscape), firstStore.tabletPanes.first())
        val portrait = TabletPanes(sidebarWidthDp = 248f, sidebarPinned = false, tasksWidthDp = 300f, tasksPinned = false)
        firstStore.setTabletPanes(landscape = false, portrait)
        firstScope.coroutineContext[Job]!!.cancelAndJoin()
        scopes.remove(firstScope)

        assertEquals(TabletPaneLayouts(portrait, landscape), store(file).second.tabletPanes.first())
    }

    @Test
    fun unreadableTabletColumnsFallBackToTheDefaults() {
        for (value in listOf(null, "", "1;2", "NaN;true;300.0;true", "300.0;yes;300.0;true")) {
            assertEquals(null, TabletPanes.decode(value))
        }
    }

    @Test
    fun hiddenItemTypesRoundTripAcrossStoreInstances() = runBlocking {
        val file = File(tempFolder.root, "settings.preferences_pb")
        val (firstScope, firstStore) = store(file)
        firstStore.setCollectionHiddenInViews("hidden", hidden = true)
        firstStore.setCollectionEventsHidden("shared", hidden = true)
        firstStore.setCollectionTasksHidden("team", hidden = true)
        firstStore.setCollectionTasksHidden("other", hidden = true)
        firstStore.setCollectionTasksHidden("other", hidden = false)
        // Wait until the first DataStore has released the file before opening it again.
        firstScope.coroutineContext[Job]!!.cancelAndJoin()
        scopes.remove(firstScope)

        val (_, reopened) = store(file)

        assertEquals(
            CollectionVisibility(
                hiddenCollectionHrefs = setOf("hidden"),
                eventsHiddenIn = setOf("shared"),
                tasksHiddenIn = setOf("team"),
            ),
            reopened.collectionVisibility.first(),
        )
        assertEquals(setOf("hidden"), reopened.hiddenCollectionHrefs.first())
    }

    @Test
    fun settingsWrittenBeforeTypeHidingOnlyHideWholeCalendars() = runBlocking {
        val file = File(tempFolder.root, "legacy.preferences_pb")
        val (_, store, dataStore) = storeWithDataStore(file)
        dataStore.edit { it[stringSetPreferencesKey("hidden_collection_hrefs")] = setOf("old") }

        assertEquals(
            CollectionVisibility(hiddenCollectionHrefs = setOf("old")),
            store.collectionVisibility.first(),
        )
        assertEquals(setOf("old"), store.hiddenCollectionHrefs.first())
    }

    @Test
    fun hidingATypeDoesNotChangeTheWholeCalendarSetting() = runBlocking {
        val (_, store) = store(File(tempFolder.root, "independent.preferences_pb"))
        store.setCollectionTasksHidden("shared", hidden = true)
        store.setCollectionEventsHidden("team", hidden = true)
        store.setCollectionEventsHidden("team", hidden = false)

        val visibility = store.collectionVisibility.first()
        assertEquals(emptySet<String>(), store.hiddenCollectionHrefs.first())
        assertEquals(emptySet<String>(), visibility.eventsHiddenIn)
        assertEquals(setOf("shared"), visibility.tasksHiddenIn)
    }

    @Test
    fun hidingTheLastVisibleItemTypeHidesTheWholeCalendar() = runBlocking {
        val (_, store) = store(File(tempFolder.root, "both.preferences_pb"))
        store.setCollectionTasksHidden("shared", hidden = true)
        store.setCollectionEventsHidden("shared", hidden = true)

        assertEquals(
            CollectionVisibility(hiddenCollectionHrefs = setOf("shared")),
            store.collectionVisibility.first(),
        )

        store.setCollectionHiddenInViews("shared", hidden = false)
        assertEquals(CollectionVisibility(), store.collectionVisibility.first())
    }

    @Test
    fun onlyCategoryChoicesThatDifferFromTheDefaultAreStored() = runBlocking {
        val (_, store, dataStore) = storeWithDataStore(File(tempFolder.root, "categories.preferences_pb"))
        val own = collection("own", readOnly = false)
        val shared = collection("shared", readOnly = true)

        store.setCategorySync(own, synced = false)
        store.setCategorySync(shared, synced = true)
        assertEquals(CategorySync(enabledIn = setOf("shared"), disabledIn = setOf("own")), store.categorySync.first())

        store.setCategorySync(own, synced = true)
        store.setCategorySync(shared, synced = false)
        assertEquals(CategorySync(), store.categorySync.first())
        assertEquals(emptyMap<Preferences.Key<*>, Any>(), dataStore.data.first().asMap())
    }

    private fun collection(href: String, readOnly: Boolean) = CollectionEntity(
        href = href,
        accountId = "account",
        displayName = href,
        color = 0,
        supportsEvents = true,
        supportsTasks = true,
        syncToken = null,
        ctag = null,
        readOnly = readOnly,
    )

    private fun store(file: File): Pair<CoroutineScope, SettingsStore> =
        storeWithDataStore(file).let { (scope, store, _) -> scope to store }

    private fun storeWithDataStore(file: File): Triple<CoroutineScope, SettingsStore, DataStore<Preferences>> {
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob()).also(scopes::add)
        // The Android storage backend uses File.renameTo, which cannot replace
        // existing files on a Windows test host. Okio uses an atomic NIO move.
        val dataStore = PreferenceDataStoreFactory.create(
            storage = OkioStorage(FileSystem.SYSTEM, PreferencesSerializer) { file.absolutePath.toPath() },
            scope = scope,
        )
        return Triple(scope, SettingsStore(dataStore), dataStore)
    }
}
