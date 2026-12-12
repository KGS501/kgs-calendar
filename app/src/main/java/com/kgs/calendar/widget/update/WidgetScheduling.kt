package com.kgs.calendar.widget.update

import com.kgs.calendar.widget.KgsWidgetKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

internal data class WidgetTarget(val kind: KgsWidgetKind, val id: Int)

internal val allWidgetKinds = KgsWidgetKind.entries.toSet()

internal fun widgetsAffectedBy(tables: Set<String>): Set<KgsWidgetKind> =
    if (tables.isNotEmpty() && tables.all { it.equals("events", ignoreCase = true) }) {
        allWidgetKinds - KgsWidgetKind.Tasks
    } else allWidgetKinds

/** Captured before any batch reads. A later edit invalidates only the affected kinds. */
internal class WidgetVersions {
    private val versions = KgsWidgetKind.entries.associateWith { 0L }.toMutableMap()
    private val local = mutableMapOf<WidgetTarget, Long>()
    private val applied = mutableMapOf<WidgetTarget, Pair<Long, Long>>()
    private var serial = 0L

    @Synchronized fun snapshot() = versions.toMap()

    @Synchronized fun invalidate(kinds: Set<KgsWidgetKind>) {
        kinds.forEach { versions[it] = ++serial }
    }

    @Synchronized fun changed(target: WidgetTarget) {
        local[target] = ++serial
    }

    @Synchronized fun forget(target: WidgetTarget) {
        local.remove(target)
        applied.remove(target)
    }

    @Synchronized fun ticket(target: WidgetTarget, batch: Map<KgsWidgetKind, Long>): Ticket {
        val token = batch.getValue(target.kind) to local.getOrPut(target) { ++serial }
        return Ticket(target, token)
    }

    inner class Ticket internal constructor(private val target: WidgetTarget, private val token: Pair<Long, Long>) {
        fun current(): Boolean = synchronized(this@WidgetVersions) {
            versions[target.kind] == token.first && local[target] == token.second
        }

        fun alreadyApplied(): Boolean = synchronized(this@WidgetVersions) { applied[target] == token }

        fun markApplied() = synchronized(this@WidgetVersions) {
            if (current()) applied[target] = token
        }
    }
}

/** Reserve the position synchronously on broadcast receipt. Only the local write is ordered.
 * A slow render, upload or reminder pass must never hold up the next write. */
internal class OrderedWidgetActions(
    private val scope: CoroutineScope,
    private val onFailure: (Exception) -> Unit = { throw it },
) {
    private var tail = CompletableDeferred(Unit)

    @Synchronized
    fun submit(block: suspend (release: () -> Unit) -> Unit) {
        val prior = tail
        val done = CompletableDeferred<Unit>()
        tail = done
        scope.launch {
            prior.await()
            try {
                block { done.complete(Unit) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                onFailure(error)
            } finally {
                done.complete(Unit)
            }
        }
    }
}
