package com.kgs.calendar.widget.update

import com.kgs.calendar.widget.providerClass
import com.kgs.calendar.widget.isDebuggable
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import com.kgs.calendar.widget.KgsWidgetKind
import com.kgs.calendar.widget.WidgetDependencies
import com.kgs.calendar.widget.render.KgsWidgetRenderer
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume
import com.kgs.calendar.widget.WidgetLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

internal class OnceCompletion(private val onComplete: () -> Unit) {
    private val completed = AtomicBoolean(false)

    fun complete() {
        if (completed.compareAndSet(false, true)) {
            onComplete()
        }
    }
}

private class CompletionCountdown(
    count: Int,
    private val onComplete: () -> Unit,
) {
    private val remaining = AtomicInteger(count)

    fun completeOne() {
        if (remaining.decrementAndGet() == 0) {
            onComplete()
        }
    }
}

internal suspend fun awaitScheduledCompletions(
    count: Int,
    enqueue: (() -> Unit) -> Unit,
) {
    if (count <= 0) return
    suspendCancellableCoroutine { continuation ->
        val countdown = CompletionCountdown(count) {
            if (continuation.isActive) {
                continuation.resume(Unit)
            }
        }
        repeat(count) {
            enqueue(countdown::completeOne)
        }
    }
}

internal data class ScheduledWidgetWork(
    val kind: KgsWidgetKind,
    val id: Int,
    val cause: WidgetUpdateCause,
    val force: Boolean,
    val completions: List<(Boolean) -> Unit>,
    val renderer: KgsWidgetRenderer? = null,
    val queuedAt: Long = 0,
    val ticket: WidgetVersions.Ticket? = null,
    val interactive: Boolean = cause == WidgetUpdateCause.Interaction || cause == WidgetUpdateCause.Navigation,
) {
    // All commands mutate their navigation/expansion state before enqueueing. One full
    // render of the latest state therefore satisfies every merged request.
    fun merge(next: ScheduledWidgetWork): ScheduledWidgetWork {
        val newest = if (next.ticket?.current() == false && ticket?.current() == true) this else next
        return newest.copy(
            interactive = interactive || next.interactive,
            force = force || next.force,
            queuedAt = queuedAt,
            completions = completions + next.completions,
        )
    }

    fun complete(success: Boolean) = completions.forEach { it(success) }
}

private data class DebouncedWidgetWork(
    val job: Job,
    val completion: OnceCompletion,
)

internal class KgsWidgetUpdateScheduler(private val widgets: WidgetDependencies) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val refresh = WidgetRefresh(widgets, scope)
    val upgrade = WidgetUpgradeRecovery(widgets)
    val navigation = OrderedWidgetActions(scope) {
        android.util.Log.e(com.kgs.calendar.widget.TAG, "Widget navigation failed", it)
        refresh.retry()
    }
    val taskWrites = OrderedWidgetActions(scope)
    private val regularSlots = Semaphore(2)
    private val foreground = AtomicInteger()

    suspend fun awaitQuiet() {
        do {
            delay(350)
        } while (foreground.get() > 0 || regularSlots.availablePermits < 2)
    }

    private val pendingResizeJobs = mutableMapOf<String, DebouncedWidgetWork>()
    private val timings = java.util.concurrent.ConcurrentHashMap<Pair<KgsWidgetKind, WidgetUpdateCause>, WidgetPublishTimings>()
    private val latestJobs = mutableMapOf<String, Job>()
    private val widgetWorkQueue = LatestPendingSerialQueue<WidgetTarget, ScheduledWidgetWork>(
        scope = scope,
        onSuperseded = { it.complete(false) },
        mergePending = ScheduledWidgetWork::merge,
        onFailure = { error -> WidgetLog.d(widgets.appContext, "Widget update failed", error) },
    ) { work ->
        var success = false
        try {
            suspend fun render() = widgets.updater.update(
                work.kind, work.id, work.force, work.cause, requireNotNull(work.renderer), requireNotNull(work.ticket),
            )
            val result = if (work.interactive) {
                foreground.incrementAndGet()
                try { render() } finally { foreground.decrementAndGet() }
            } else render()
            success = result != PublishResult.Superseded
            if (widgets.appContext.isDebuggable) {
                val elapsed = android.os.SystemClock.elapsedRealtime() - work.queuedAt
                val distribution = if (result == PublishResult.Applied) {
                    timings.computeIfAbsent(work.kind to work.cause) { WidgetPublishTimings() }.record(elapsed)
                } else ""
                WidgetLog.d(widgets.appContext, "WidgetPerf ${work.kind} id=${work.id} cause=${work.cause} " +
                    "result=$result queuedToResultMs=$elapsed $distribution")
            }
        } catch (error: Exception) {
            if (error !is kotlinx.coroutines.CancellationException) {
                widgets.state.versions.changed(WidgetTarget(work.kind, work.id))
                refresh.retry()
            }
            throw error
        } finally {
            work.complete(success)
        }
    }

    fun update(
        kind: KgsWidgetKind,
        appWidgetIds: IntArray? = null,
        debounceMillis: Long = 0L,
        forceFullDayUpdate: Boolean = false,
        cause: WidgetUpdateCause = WidgetUpdateCause.Unknown,
        onCompletion: () -> Unit = {},
    ) {
        if (debounceMillis > 0L) {
            val debounceKey = "${kind.name}:${appWidgetIds?.sorted()?.joinToString(",") ?: "all"}"
            val completion = OnceCompletion(onCompletion)
            synchronized(pendingResizeJobs) {
                pendingResizeJobs.remove(debounceKey)?.let { previous ->
                    previous.job.cancel()
                    previous.completion.complete()
                }
                val job = scope.launch {
                    try {
                        delay(debounceMillis)
                        enqueueUpdates(
                            kind = kind,
                            appWidgetIds = appWidgetIds,
                            forceFullDayUpdate = forceFullDayUpdate,
                            cause = cause,
                            onCompletion = completion::complete,
                        )
                    } finally {
                        synchronized(pendingResizeJobs) {
                            if (pendingResizeJobs[debounceKey]?.job == coroutineContext[Job]) {
                                pendingResizeJobs.remove(debounceKey)
                            }
                        }
                    }
                }
                pendingResizeJobs[debounceKey] = DebouncedWidgetWork(job, completion)
            }
            return
        }
        enqueueUpdates(
            kind = kind,
            appWidgetIds = appWidgetIds,
            forceFullDayUpdate = forceFullDayUpdate,
            cause = cause,
            onCompletion = onCompletion,
        )
    }

    fun updateAll(cause: WidgetUpdateCause = WidgetUpdateCause.DataChange) {
        if (cause == WidgetUpdateCause.DataChange) {
            refresh.invalidate()
        } else {
            widgets.state.versions.invalidate(allWidgetKinds)
            scope.launch { updateAllAndAwait(cause) }
        }
    }

    suspend fun updateAndAwait(
        kind: KgsWidgetKind,
        ids: IntArray? = null,
        cause: WidgetUpdateCause,
        renderer: KgsWidgetRenderer = KgsWidgetRenderer(widgets, batch = true),
    ): Boolean {
        val result = kotlinx.coroutines.CompletableDeferred<Boolean>()
        val success = AtomicBoolean(true)
        enqueueUpdates(kind, ids, false, cause, { result.complete(success.get()) }, { success.set(false) }, renderer)
        return result.await()
    }

    suspend fun updateAllAndAwait(
        cause: WidgetUpdateCause = WidgetUpdateCause.DataChange,
        kinds: Set<KgsWidgetKind> = allWidgetKinds,
    ): Boolean = kotlinx.coroutines.coroutineScope {
        val renderer = KgsWidgetRenderer(widgets, batch = true)
        // Reserve capacity before entering the per-ID queue. A tap can jump ahead of
        // regular work waiting for a slot, even if both requests concern the same ID.
        kinds.flatMap { kind ->
            installedIds(kind).map { id ->
                async {
                    regularSlots.withPermit { updateAndAwait(kind, intArrayOf(id), cause, renderer) }
                }
            }
        }.awaitAll().all { it }
    }

    private fun installedIds(kind: KgsWidgetKind): IntArray =
        AppWidgetManager.getInstance(widgets.appContext)
            .getAppWidgetIds(ComponentName(widgets.appContext, kind.providerClass))

    private val presence = java.util.concurrent.ConcurrentHashMap<KgsWidgetKind, Boolean>()

    fun presenceChanged(kind: KgsWidgetKind) {
        presence.remove(kind)
    }

    fun installed(kind: KgsWidgetKind): Boolean = try {
        presence.computeIfAbsent(kind) { installedIds(it).isNotEmpty() }
    } catch (error: RuntimeException) {
        // Treat a transient system service failure as unknown. The normal publisher
        // will retry enumeration and keep the durable revision pending on failure.
        WidgetLog.d(widgets.appContext, "Widget presence check failed", error)
        true
    }

    fun forget(target: WidgetTarget) {
        synchronized(pendingResizeJobs) {
            pendingResizeJobs.remove("${target.kind.name}:${target.id}")?.let {
                it.job.cancel()
                it.completion.complete()
            }
        }
        widgetWorkQueue.cancel(target)
        widgets.state.versions.forget(target)
    }

    fun launch(block: suspend () -> Unit) {
        scope.launch { block() }
    }

    fun launchLatest(
        key: String,
        onCompletion: () -> Unit = {},
        block: suspend () -> Unit,
    ) {
        synchronized(latestJobs) {
            latestJobs.remove(key)?.cancel()
            val job = scope.launch { block() }
            latestJobs[key] = job
            job.invokeOnCompletion {
                onCompletion()
                synchronized(latestJobs) {
                    if (latestJobs[key] == job) {
                        latestJobs.remove(key)
                    }
                }
            }
        }
    }

    private fun enqueueUpdates(
        kind: KgsWidgetKind,
        appWidgetIds: IntArray?,
        forceFullDayUpdate: Boolean,
        cause: WidgetUpdateCause,
        onCompletion: () -> Unit,
        onFailure: () -> Unit = {},
        renderer: KgsWidgetRenderer = KgsWidgetRenderer(widgets, batch = true),
    ) {
        val ids = appWidgetIds ?: installedIds(kind)
        if (ids.isEmpty()) {
            onCompletion()
            return
        }
        val countdown = CompletionCountdown(ids.size, onCompletion)
        ids.forEach { appWidgetId ->
            val key = WidgetTarget(kind, appWidgetId)
            if (cause == WidgetUpdateCause.Interaction || cause == WidgetUpdateCause.Navigation ||
                cause == WidgetUpdateCause.Resize
            ) widgets.state.versions.changed(key)
            widgetWorkQueue.submit(
                key,
                ScheduledWidgetWork(
                    kind = kind,
                    id = appWidgetId,
                    queuedAt = android.os.SystemClock.elapsedRealtime(),
                    renderer = renderer,
                    ticket = widgets.state.versions.ticket(key, renderer.versions),
                    cause = cause,
                    force = forceFullDayUpdate || cause == WidgetUpdateCause.Manual ||
                        cause == WidgetUpdateCause.Unknown || cause == WidgetUpdateCause.Configuration,
                    completions = listOf { success ->
                        if (!success) onFailure()
                        countdown.completeOne()
                    },
                ),
            )
        }
    }
}
