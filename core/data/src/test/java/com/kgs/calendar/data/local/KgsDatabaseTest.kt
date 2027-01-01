package com.kgs.calendar.data.local

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.kgs.calendar.data.local.entity.AccountEntity
import com.kgs.calendar.data.local.entity.CollectionEntity
import com.kgs.calendar.data.local.entity.PendingMutationEntity
import com.kgs.calendar.data.local.entity.TaskEntity
import com.kgs.calendar.domain.model.ComponentType
import com.kgs.calendar.domain.model.MutationAction
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class KgsDatabaseTest {
    private lateinit var database: KgsDatabase

    @Before
    fun setUp() = runBlocking {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            KgsDatabase::class.java,
        ).build()
        database.accountDao().upsert(
            AccountEntity(serverUrl = "https://nextcloud.test", username = "fromb", displayName = "fromb", lastSyncAtMillis = null),
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun resourceLookupKeepsDuplicateUidsInSeparateCollections() = runBlocking {
        val firstCollection = "/remote.php/dav/calendars/fromb/work/"
        val secondCollection = "/remote.php/dav/calendars/fromb/home/"
        database.collectionDao().upsertAll(
            listOf(
                CollectionEntity(firstCollection, AccountEntity.PRIMARY_ID, "Work", 0xff176b5d.toInt(), false, true, null, null),
                CollectionEntity(secondCollection, AccountEntity.PRIMARY_ID, "Home", 0xff3267a8.toInt(), false, true, null, null),
            ),
        )
        val firstHref = "${firstCollection}same-uid.ics"
        val secondHref = "${secondCollection}same-uid.ics"
        val first = TaskEntity(
            "same-uid", firstCollection, firstHref, "Work task", null,
            dueAtMillis = null, startAtMillis = null, completedAtMillis = null,
            isCompleted = false, priority = null, color = 0xff176b5d.toInt(),
        )
        val second = first.copy(collectionHref = secondCollection, resourceHref = secondHref, title = "Home task")
        database.taskDao().upsert(first)
        database.taskDao().upsert(second)

        database.taskDao().upsert(database.taskDao().byResource(secondHref)!!.copy(status = "COMPLETED", isCompleted = true))

        assertEquals(null, database.taskDao().byResource(firstHref)!!.status)
        assertEquals("COMPLETED", database.taskDao().byResource(secondHref)!!.status)
    }

    @Test
    fun latestPendingEditCanBeRebasedAfterEarlierUploadCompletes() = runBlocking {
        val resourceHref = "/remote.php/dav/calendars/fromb/work/event.ics"
        val edit = PendingMutationEntity(
            accountId = AccountEntity.PRIMARY_ID,
            collectionHref = "/remote.php/dav/calendars/fromb/work/",
            resourceHref = resourceHref,
            componentType = ComponentType.Event,
            action = MutationAction.Put,
            payloadIcs = "first",
            baseEtag = "etag-1",
            createdAtMillis = 1L,
        )
        val firstId = database.pendingMutationDao().insert(edit)
        val latestId = database.pendingMutationDao().insert(edit.copy(payloadIcs = "latest", createdAtMillis = 2L))

        val latest = database.pendingMutationDao().latestForResourceAndAction(resourceHref, MutationAction.Put)!!
        assertEquals(latestId, latest.id)
        database.pendingMutationDao().updateBaseEtag(latest.id, "etag-2")

        val mutationsById = database.pendingMutationDao().all().associateBy { it.id }
        assertEquals("etag-1", mutationsById.getValue(firstId).baseEtag)
        assertEquals("etag-2", mutationsById.getValue(latestId).baseEtag)
    }

    @Test
    fun reminderQueryExcludesCancelledTasks() = runBlocking {
        val collectionHref = "/remote.php/dav/calendars/fromb/tasks/"
        database.collectionDao().upsertAll(
            listOf(CollectionEntity(collectionHref, AccountEntity.PRIMARY_ID, "Tasks", 0xff176b5d.toInt(), false, true, null, null)),
        )
        val active = TaskEntity(
            uid = "active",
            collectionHref = collectionHref,
            resourceHref = "${collectionHref}active.ics",
            title = "Active",
            notes = null,
            dueAtMillis = 2_000_000L,
            startAtMillis = null,
            completedAtMillis = null,
            isCompleted = false,
            status = "NEEDS-ACTION",
            priority = null,
            remindersCsv = "10",
            color = 0xff176b5d.toInt(),
        )
        database.taskDao().upsert(active)
        database.taskDao().upsert(
            active.copy(uid = "cancelled", resourceHref = "${collectionHref}cancelled.ics", status = "CANCELLED"),
        )

        assertEquals(listOf("active"), database.taskDao().withReminders().map { it.uid })
    }
}
