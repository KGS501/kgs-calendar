package com.kgs.calendar.widget.update

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class WidgetRevisionsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun failedPublisherLeavesWorkForTheNextProcess() = runTest {
        val first = WidgetRevisions(context)
        first.markDirty()
        assertFalse(first.publish { false })
        var retried = false
        assertTrue(WidgetRevisions(context).publish { retried = true; true })
        assertTrue(retried)
        assertTrue(WidgetRevisions(context).publish { error("Already up to date") })
    }

    @Test
    fun editDuringPublishNeedsAnotherPass() = runTest {
        val revisions = WidgetRevisions(context)
        revisions.markDirty()
        assertFalse(revisions.publish {
            revisions.markDirty()
            true
        })
        var applied = false
        assertTrue(revisions.publish { applied = true; true })
        assertTrue(applied)
    }
}
