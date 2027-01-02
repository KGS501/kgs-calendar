package com.kgs.calendar.data.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SettingsStoreLandscapeTimelineTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val scopes = mutableListOf<CoroutineScope>()

    @After
    fun tearDown() = runBlocking {
        scopes.forEach { it.coroutineContext[Job]!!.cancelAndJoin() }
    }

    @Test
    fun landscapeAllDayVisibilitySurvivesReopeningInBothStates() = runBlocking {
        val file = File(tempFolder.root, "landscape.preferences_pb")
        val (firstScope, firstStore) = store(file)
        assertEquals(false, firstStore.landscapeTimelineCompact.first())

        firstStore.setLandscapeTimelineCompact(true)
        // Wait until the first DataStore has released the file before opening it again.
        firstScope.coroutineContext[Job]!!.cancelAndJoin()
        scopes.remove(firstScope)

        val (secondScope, reopened) = store(file)
        assertEquals(true, reopened.landscapeTimelineCompact.first())
        reopened.setLandscapeTimelineCompact(false)
        secondScope.coroutineContext[Job]!!.cancelAndJoin()
        scopes.remove(secondScope)
        val (_, reopenedAgain) = store(file)
        assertEquals(false, reopenedAgain.landscapeTimelineCompact.first())
    }

    @Test
    fun weekSettingsRoundTripWithoutChangingEachOther() = runBlocking {
        val (_, store) = store(File(tempFolder.root, "week.preferences_pb"))
        store.setWeekViewEnabled(true)
        store.setFullWeekSwipeEnabled(false)
        store.setShowCalendarWeeks(true)
        assertTrue(store.weekViewEnabled.first())
        assertFalse(store.fullWeekSwipeEnabled.first())
        assertTrue(store.showCalendarWeeks.first())

        store.setWeekViewEnabled(false)
        store.setShowCalendarWeeks(false)
        assertFalse(store.weekViewEnabled.first())
        assertFalse(store.fullWeekSwipeEnabled.first())
        assertFalse(store.showCalendarWeeks.first())
    }

    @Test
    fun portraitAndLandscapeTimelineZoomRoundTripWithoutChangingEachOther() = runBlocking {
        val (_, store) = store(File(tempFolder.root, "zoom.preferences_pb"))
        store.setPortraitTimelineHourHeightDp(72f)
        store.setLandscapeTimelineHourHeightDp(34f)
        assertEquals(72f, store.portraitTimelineHourHeightDp.first(), 0.01f)
        assertEquals(34f, store.landscapeTimelineHourHeightDp.first(), 0.01f)

        store.setLandscapeTimelineHourHeightDp(51f)
        assertEquals(72f, store.portraitTimelineHourHeightDp.first(), 0.01f)
        assertEquals(51f, store.landscapeTimelineHourHeightDp.first(), 0.01f)
    }

    private fun store(file: File): Pair<CoroutineScope, SettingsStore> {
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob()).also(scopes::add)
        return scope to SettingsStore(PreferenceDataStoreFactory.create(scope = scope) { file })
    }
}
