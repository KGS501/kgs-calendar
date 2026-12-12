package com.kgs.calendar.widget.update

import com.kgs.calendar.widget.KgsWidgetKind
import com.kgs.calendar.widget.data.ReadCache
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetSchedulingTest {
    @Test
    fun dataEditsInvalidateEveryAffectedWidgetAndNavigationIsLocal() {
        val versions = WidgetVersions()
        val snapshot = versions.snapshot()
        for (kind in KgsWidgetKind.entries) {
            val widget = WidgetTarget(kind, 1)
            val a = versions.ticket(widget, snapshot)
            val b = versions.ticket(WidgetTarget(kind, 2), snapshot)
            a.markApplied()
            assertTrue(a.alreadyApplied())
            versions.changed(widget)
            assertFalse(a.current())
            assertTrue(b.current())
            val latest = versions.ticket(widget, versions.snapshot())
            assertFalse(latest.alreadyApplied())
            versions.invalidate(setOf(kind))
            assertFalse(latest.current())
            assertFalse(b.current())
            latest.markApplied()
            assertFalse(versions.ticket(widget, versions.snapshot()).alreadyApplied())
        }
    }

    @Test
    fun repeatedTapsPersistInReceiptOrderWhileFirstRenderIsStillBlocked() = runTest {
        val actions = OrderedWidgetActions(this)
        val finishRender = CompletableDeferred<Unit>()
        val writes = mutableListOf<Int>()
        val lastWrite = CompletableDeferred<Unit>()
        repeat(15) { index ->
            actions.submit { release ->
                writes += index
                release()
                if (index == 0) finishRender.await()
                if (index == 14) lastWrite.complete(Unit)
            }
        }
        lastWrite.await()
        assertEquals((0..14).toList(), writes)
        finishRender.complete(Unit)
    }

    @Test
    fun concurrentIdenticalReadsShareWorkAndDifferentRangesDoNotBlock() = runTest {
        val cache = ReadCache<String, Int>()
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val first = async { cache.get("day") { started.complete(Unit); release.await(); 1 } }
        started.await()
        val duplicate = async { cache.get("day") { error("Repeated read") } }
        assertEquals(2, cache.get("month") { 2 })
        release.complete(Unit)
        assertEquals(1, first.await())
        assertEquals(1, duplicate.await())
    }

    @Test
    fun deletingTheReadOwnerLetsAnotherWidgetRetry() = runTest {
        val cache = ReadCache<String, Int>()
        val started = CompletableDeferred<Unit>()
        val owner = async {
            cache.get("day") {
                started.complete(Unit)
                kotlinx.coroutines.awaitCancellation()
            }
        }
        started.await()
        val peer = async(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            cache.get("day") { 42 }
        }
        owner.cancel()
        assertEquals(42, peer.await())
    }

    @Test
    fun staleBackgroundRequestCannotReplaceQueuedInteraction() {
        val versions = WidgetVersions()
        val widget = WidgetTarget(KgsWidgetKind.Day, 4)
        val oldBatch = versions.snapshot()
        versions.invalidate(setOf(widget.kind))
        val tap = ScheduledWidgetWork(
            widget.kind, widget.id, WidgetUpdateCause.Interaction, false, emptyList(),
            ticket = versions.ticket(widget, versions.snapshot()),
        )
        val old = ScheduledWidgetWork(
            widget.kind, widget.id, WidgetUpdateCause.DataChange, false, emptyList(),
            ticket = versions.ticket(widget, oldBatch),
        )
        for (merged in listOf(tap.merge(old), old.merge(tap))) {
            assertTrue(merged.interactive)
            assertTrue(requireNotNull(merged.ticket).current())
            assertEquals(WidgetUpdateCause.Interaction, merged.cause)
        }
    }

    @Test
    fun failureDoesNotPoisonTheBatch() = runTest {
        val cache = ReadCache<String, Int>()
        assertTrue(runCatching { cache.get("range") { error("Transient failure") } }.isFailure)
        assertEquals(42, cache.get("range") { 42 })
    }
}
