package com.kgs.calendar.widget.update

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.kgs.calendar.KgsCalendarApplication
import com.kgs.calendar.widget.KgsWidgetKind
import com.kgs.calendar.widget.TAG
import com.kgs.calendar.widget.WidgetDependencies
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** The first change starts a render immediately. Changes during a render need just one more pass. */
internal class WidgetRefresh(private val widgets: WidgetDependencies, private val scope: CoroutineScope) {
    private val context = widgets.appContext
    private val revisions = WidgetRevisions(context)
    private val pending = mutableSetOf<KgsWidgetKind>()
    private val signals = Channel<Unit>(Channel.CONFLATED)
    private val changes = Channel<Unit>(Channel.CONFLATED)
    private val dirty = mutableSetOf<KgsWidgetKind>()
    private var recover = false

    init {
        scope.launch {
            for (signal in signals) {
                val (kinds, needsRecovery) = synchronized(pending) {
                    (pending.toSet() to recover).also { pending.clear(); recover = false }
                }
                val installed = kinds.filter(widgets.scheduler::installed)
                if (installed.isEmpty()) continue
                synchronized(dirty) { dirty.addAll(installed) }
                revisions.markDirty()
                changes.trySend(Unit)
                // A worker launching the app must not recursively enqueue another worker.
                if (needsRecovery) scheduleRecovery()
            }
        }
        scope.launch {
            for (change in changes) {
                try {
                    publishPending()
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    Log.w(TAG, "Widget refresh failed", error)
                    retry()
                }
            }
        }
    }

    fun invalidate(
        kinds: Set<KgsWidgetKind> = allWidgetKinds,
        startup: Boolean = false,
        dataChanged: Boolean = true,
    ) {
        if (kinds.isEmpty()) return
        if (dataChanged && KgsWidgetKind.Month in kinds) widgets.state.dataGeneration.increment()
        widgets.state.versions.invalidate(kinds)
        synchronized(pending) {
            pending.addAll(kinds)
            recover = recover || !startup
        }
        signals.trySend(Unit)
    }

    fun retry() {
        scope.launch {
            synchronized(dirty) { dirty.addAll(allWidgetKinds) }
            revisions.markDirty()
            scheduleRecovery()
        }
    }

    private var recoveryDue = 0L

    @Synchronized
    private fun scheduleRecovery() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now < recoveryDue) return
        val request = OneTimeWorkRequestBuilder<WidgetCatchUpWorker>()
            .setInitialDelay(10, TimeUnit.SECONDS).build()
        try {
            WorkManager.getInstance(context).enqueueUniqueWork("widget-catch-up", ExistingWorkPolicy.KEEP, request)
            recoveryDue = now + 9_000
        } catch (error: IllegalStateException) {
            Log.w(TAG, "Cannot schedule widget recovery. Revision remains pending.", error)
        }
    }

    suspend fun publishPending(): Boolean = revisions.publish {
        // A restarted worker has only the durable version. Recover every installed kind then.
        val kinds = synchronized(dirty) { dirty.toSet().also { dirty.clear() } }.ifEmpty { allWidgetKinds }
        var success = false
        try {
            success = widgets.scheduler.updateAllAndAwait(kinds = kinds)
            success
        } finally {
            if (!success) {
                synchronized(dirty) { dirty.addAll(kinds) }
                scheduleRecovery()
            }
        }
    }
}

internal class WidgetRevisions(context: Context) {
    private val prefs by lazy { context.getSharedPreferences("widget_refresh", Context.MODE_PRIVATE) }
    private val publishLock = Mutex()

    @Synchronized
    fun markDirty() {
        val requested = prefs.getLong("requested", 0) + 1
        if (!prefs.edit().putLong("requested", requested).commit()) Log.w(TAG, "Widget revision write failed")
    }

    suspend fun publish(apply: suspend () -> Boolean): Boolean = publishLock.withLock {
        val target = prefs.getLong("requested", 0)
        if (target == prefs.getLong("published", 0)) return true
        if (!apply()) return false
        // Never acknowledge writes received while this pass was in progress.
        prefs.edit().putLong("published", target).commit() && prefs.getLong("requested", 0) == target
    }
}

class WidgetCatchUpWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        val refresh = KgsCalendarApplication.graph(applicationContext).widgets.scheduler.refresh
        if (refresh.publishPending()) Result.success() else Result.retry()
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        Log.w(TAG, "Widget catch-up failed", error)
        Result.retry()
    }
}
