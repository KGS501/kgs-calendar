package com.kgs.calendar.widget

import com.kgs.calendar.time.*
import kotlinx.datetime.*
import com.kgs.calendar.widget.model.MonthCommand
import com.kgs.calendar.widget.model.MonthNavSnapshot
import com.kgs.calendar.widget.model.MonthNavStorage
import com.kgs.calendar.widget.model.MonthNavSynchronizationDomain
import com.kgs.calendar.widget.model.WidgetMonthNavigation
import com.kgs.calendar.widget.model.WidgetMonthPage
import com.kgs.calendar.widget.model.monthCacheWindow
import com.kgs.calendar.widget.model.preparedWidgetValue
import com.kgs.calendar.widget.update.WidgetVersions
import com.kgs.calendar.widget.update.WidgetTarget
import kotlinx.coroutines.test.runTest
import com.kgs.calendar.widget.update.OnceCompletion
import java.time.Clock
import kotlin.time.Instant
import kotlinx.datetime.YearMonth
import com.kgs.calendar.time.ZoneOffset
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetMonthNavigationTest {
    private val widgetId = 42
    private val clock = Clock.fixed(java.time.Instant.parse("2026-01-15T12:00:00Z"), java.time.ZoneOffset.UTC)
    private val storage = InMemoryMonthNavStorage()
    private val coordinator = WidgetMonthNavigation(storage, clock)

    @Test
    fun staleRenderCannotOverwriteLatestTap() {
        val february = coordinator.navigate(widgetId, MonthCommand.Next)
        val march = coordinator.navigate(widgetId, MonthCommand.Next)

        assertFalse(coordinator.isCurrent(february))
        assertTrue(coordinator.isCurrent(march))
        assertEquals(YearMonth.of(2026, 3), march.month)
        assertEquals(2L, march.revision)
    }

    @Test
    fun fullRefreshApplyIsRejectedAfterNewerCachedNavigationCommits() {
        val refreshTarget = coordinator.navigate(widgetId, MonthCommand.Next)
        val refreshReady = CountDownLatch(1)
        val releaseRefresh = CountDownLatch(1)
        var refreshApplied = false
        val executor = Executors.newSingleThreadExecutor()

        try {
            val refreshResult = executor.submit<Boolean> {
                refreshReady.countDown()
                assertTrue(releaseRefresh.await(5, TimeUnit.SECONDS))
                coordinator.applyIfRevisionCurrent(widgetId, refreshTarget.revision) {
                    refreshApplied = true
                }
            }
            assertTrue(refreshReady.await(5, TimeUnit.SECONDS))

            val cachedNavigation = coordinator.navigate(widgetId, MonthCommand.Next)
            releaseRefresh.countDown()

            assertFalse(refreshResult.get(5, TimeUnit.SECONDS))
            assertFalse(refreshApplied)
            assertTrue(coordinator.isCurrent(cachedNavigation))
        } finally {
            releaseRefresh.countDown()
            executor.shutdownNow()
        }
    }

    @Test
    fun newerNavigationCannotCommitDuringCurrentApply() {
        val current = coordinator.navigate(widgetId, MonthCommand.Next)
        val applyEntered = CountDownLatch(1)
        val releaseApply = CountDownLatch(1)
        val navigationStarted = CountDownLatch(1)
        val navigationCommitted = CountDownLatch(1)
        val order = Collections.synchronizedList(mutableListOf<String>())
        val executor = Executors.newFixedThreadPool(2)

        try {
            val applyResult = executor.submit<Boolean> {
                coordinator.applyIfCurrent(current) {
                    applyEntered.countDown()
                    assertTrue(releaseApply.await(5, TimeUnit.SECONDS))
                    order += "apply"
                }
            }
            assertTrue(applyEntered.await(5, TimeUnit.SECONDS))

            val navigationResult = executor.submit<MonthNavSnapshot> {
                navigationStarted.countDown()
                coordinator.navigate(widgetId, MonthCommand.Next).also {
                    order += "navigate"
                    navigationCommitted.countDown()
                }
            }
            assertTrue(navigationStarted.await(5, TimeUnit.SECONDS))
            assertFalse(navigationCommitted.await(200, TimeUnit.MILLISECONDS))

            releaseApply.countDown()

            assertTrue(applyResult.get(5, TimeUnit.SECONDS))
            assertEquals(2L, navigationResult.get(5, TimeUnit.SECONDS).revision)
            assertEquals(listOf("apply", "navigate"), order)
        } finally {
            releaseApply.countDown()
            executor.shutdownNow()
        }
    }

    @Test
    fun applyForOneWidgetDoesNotBlockNavigationForAnotherWidget() {
        val firstWidget = coordinator.navigate(widgetId, MonthCommand.Next)
        val applyEntered = CountDownLatch(1)
        val releaseApply = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(2)

        try {
            val applyResult = executor.submit<Boolean> {
                coordinator.applyIfCurrent(firstWidget) {
                    applyEntered.countDown()
                    assertTrue(releaseApply.await(5, TimeUnit.SECONDS))
                }
            }
            assertTrue(applyEntered.await(5, TimeUnit.SECONDS))

            val otherWidget = executor.submit<MonthNavSnapshot> {
                coordinator.navigate(widgetId + 1, MonthCommand.Next)
            }.get(1, TimeUnit.SECONDS)

            assertEquals(widgetId + 1, otherWidget.widgetId)
            releaseApply.countDown()
            assertTrue(applyResult.get(5, TimeUnit.SECONDS))
        } finally {
            releaseApply.countDown()
            executor.shutdownNow()
        }
    }

    @Test
    fun sameWidgetIsSerializedAcrossStorageInstances() {
        val snapshots = mutableMapOf<Int, MonthNavSnapshot>()
        val synchronization = MonthNavSynchronizationDomain()
        val firstCoordinator = WidgetMonthNavigation(
            InMemoryMonthNavStorage(snapshots, synchronization),
            clock,
        )
        val secondCoordinator = WidgetMonthNavigation(
            InMemoryMonthNavStorage(snapshots, synchronization),
            clock,
        )
        val current = firstCoordinator.navigate(widgetId, MonthCommand.Next)
        val applyEntered = CountDownLatch(1)
        val releaseApply = CountDownLatch(1)
        val navigationCommitted = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(2)

        try {
            val applyResult = executor.submit<Boolean> {
                firstCoordinator.applyIfCurrent(current) {
                    applyEntered.countDown()
                    assertTrue(releaseApply.await(5, TimeUnit.SECONDS))
                }
            }
            assertTrue(applyEntered.await(5, TimeUnit.SECONDS))

            val navigationResult = executor.submit<MonthNavSnapshot> {
                secondCoordinator.navigate(widgetId, MonthCommand.Next).also {
                    navigationCommitted.countDown()
                }
            }
            assertFalse(navigationCommitted.await(200, TimeUnit.MILLISECONDS))

            releaseApply.countDown()
            assertTrue(applyResult.get(5, TimeUnit.SECONDS))
            assertEquals(2L, navigationResult.get(5, TimeUnit.SECONDS).revision)
        } finally {
            releaseApply.countDown()
            executor.shutdownNow()
        }
    }

    @Test
    fun broadcastCompletionFinishesExactlyOnceWhenJobCompletes() {
        val finishes = AtomicInteger()
        val completion = OnceCompletion(finishes::incrementAndGet)

        assertEquals(0, finishes.get())
        completion.complete()
        completion.complete()

        assertEquals(1, finishes.get())
    }

    @Test
    fun oppositeTapUsesCurrentTargetNotLastRenderedMonth() {
        coordinator.navigate(widgetId, MonthCommand.Next)
        val target = coordinator.navigate(widgetId, MonthCommand.Previous)

        assertEquals(java.time.YearMonth.now(clock).let { YearMonth(it.year, it.monthValue) }, target.month)
        assertEquals(-1, target.direction)
    }

    @Test
    fun todaySupersedesPendingNavigationWithoutChangingPageSlot() {
        val next = coordinator.navigate(widgetId, MonthCommand.Next)
        val today = coordinator.navigate(widgetId, MonthCommand.Today)

        assertEquals(java.time.YearMonth.now(clock).let { YearMonth(it.year, it.monthValue) }, today.month)
        assertEquals(next.page, today.page)
        assertEquals(0, today.direction)
        assertFalse(coordinator.isCurrent(next))
        assertTrue(coordinator.isCurrent(today))
    }

    @Test
    fun cachedTargetUsesCompletePageImmediately() = runTest {
        val cached = page(YearMonth.of(2026, 2))
        assertTrue(preparedWidgetValue(cached) { error("Repeated load") } === cached)
    }

    @Test
    fun cacheMissLoadsTheRequestedPage() = runTest {
        val month = YearMonth.of(2026, 2)
        val result = preparedWidgetValue<WidgetMonthPage>(null) { page(month) }
        assertEquals(month, result.month)
    }

    @Test
    fun dataChurnRejectsRenderEvenWhenNavigationIsCurrent() {
        val versions = WidgetVersions()
        val target = WidgetTarget(KgsWidgetKind.Month, widgetId)
        val february = coordinator.navigate(widgetId, MonthCommand.Next)
        val ticket = versions.ticket(target, versions.snapshot())
        versions.invalidate(setOf(target.kind))
        assertTrue(coordinator.isCurrent(february))
        assertFalse(ticket.current())
    }

    @Test
    fun eventChangesAllowAnUnrelatedTasksRenderToFinish() {
        val versions = WidgetVersions()
        val tasks = WidgetTarget(KgsWidgetKind.Tasks, widgetId)
        val ticket = versions.ticket(tasks, versions.snapshot())
        versions.invalidate(com.kgs.calendar.widget.update.widgetsAffectedBy(setOf("events")))
        assertTrue(ticket.current())
    }

    @Test
    fun deletingAndReusingAnIdRejectsTheOldRender() {
        val versions = WidgetVersions()
        val target = WidgetTarget(KgsWidgetKind.Month, widgetId)
        val old = versions.ticket(target, versions.snapshot())
        versions.forget(target)
        val replacement = versions.ticket(target, versions.snapshot())
        assertFalse(old.current())
        assertTrue(replacement.current())
    }

    @Test
    fun warmWindowPrefersNearbyMonthsAndLimitsSpeculativeWork() {
        val center = YearMonth.of(2026, 7)
        val months = monthCacheWindow(center)

        assertEquals(
            listOf(center, center.plusMonths(1), center.minusMonths(1), center.plusMonths(2), center.minusMonths(2)),
            months,
        )
    }

    private fun page(month: YearMonth): WidgetMonthPage = WidgetMonthPage(month, 5, emptyList())

    private class InMemoryMonthNavStorage(
        private val snapshots: MutableMap<Int, MonthNavSnapshot> = mutableMapOf(),
        private val synchronization: MonthNavSynchronizationDomain = MonthNavSynchronizationDomain(),
    ) : MonthNavStorage {

        override fun update(
            widgetId: Int,
            transform: (MonthNavSnapshot?) -> MonthNavSnapshot,
        ): MonthNavSnapshot = synchronization.withWidgetLock(widgetId) {
            transform(snapshots[widgetId]).also { snapshots[widgetId] = it }
        }

        override fun read(widgetId: Int): MonthNavSnapshot? =
            synchronization.withWidgetLock(widgetId) { snapshots[widgetId] }

        override fun applyIfCurrent(
            snapshot: MonthNavSnapshot,
            block: () -> Unit,
        ): Boolean = synchronization.withWidgetLock(snapshot.widgetId) {
            if (snapshots[snapshot.widgetId]?.revision != snapshot.revision) {
                false
            } else {
                block()
                true
            }
        }

        override fun applyIfRevisionCurrent(
            widgetId: Int,
            revision: Long,
            block: () -> Unit,
        ): Boolean = synchronization.withWidgetLock(widgetId) {
            if (snapshots[widgetId]?.revision != revision) {
                false
            } else {
                block()
                true
            }
        }
    }
}
