package com.kgs.calendar.domain.task

import com.kgs.calendar.data.local.entity.TaskEntity

/**
 * Resolves RELATED-TO parents within [tasks]: a parent in the same collection wins, otherwise a
 * task whose UID is unique across [tasks].
 */
class TaskParentLookup(tasks: List<TaskEntity>) {
    private val byCollectionUid = tasks.associateBy { it.collectionHref to it.uid }
    private val globallyUniqueByUid = tasks.groupBy { it.uid }
        .filterValues { it.size == 1 }
        .mapValues { it.value.single() }
    private val cachedAcyclicRoots = HashMap<String, TaskEntity>()

    fun parentOf(task: TaskEntity): TaskEntity? {
        val parentUid = task.parentUid?.takeIf { it.isNotBlank() } ?: return null
        return byCollectionUid[task.collectionHref to parentUid] ?: globallyUniqueByUid[parentUid]
    }

    /** [task] followed by its ancestors, stopping before the first resource seen twice. */
    fun selfAndAncestors(task: TaskEntity): List<TaskEntity> {
        val chain = mutableListOf<TaskEntity>()
        val seen = mutableSetOf<String>()
        var cursor: TaskEntity? = task
        while (cursor != null && seen.add(cursor.resourceHref)) {
            chain += cursor
            cursor = parentOf(cursor)
        }
        return chain
    }

    /** The topmost ancestor of [task], or the last task before a parent cycle. */
    fun rootOf(task: TaskEntity): TaskEntity {
        cachedAcyclicRoots[task.resourceHref]?.let { return it }
        val path = mutableListOf<TaskEntity>()
        val seen = hashSetOf<String>()
        var cursor: TaskEntity? = task
        while (cursor != null) {
            cachedAcyclicRoots[cursor.resourceHref]?.let { knownRoot ->
                for (node in path) cachedAcyclicRoots[node.resourceHref] = knownRoot
                return knownRoot
            }
            if (!seen.add(cursor.resourceHref)) {
                // Hit a cycle: each starting node has its own "last task before cycle", so do not cache.
                return path.last()
            }
            path += cursor
            cursor = parentOf(cursor)
        }
        val root = path.last()
        for (node in path) cachedAcyclicRoots[node.resourceHref] = root
        return root
    }
}

/**
 * Parent of every task for a tree display, keyed by [identity]. Tasks whose ancestry loops back
 * on itself get no parent, so a cycle is shown as separate roots instead of disappearing.
 * [this] must already be distinct by [identity].
 */
fun <K> List<TaskEntity>.treeParents(identity: (TaskEntity) -> K): Map<K, TaskEntity?> {
    val lookup = TaskParentLookup(this)
    // 1 = visiting on current path, 2 = acyclic (reaches root), 3 = leads to a cycle
    val state = HashMap<K, Int>(size * 2)
    val directParent = HashMap<K, TaskEntity?>(size * 2)
    val path = ArrayList<K>()

    for (task in this) {
        val startKey = identity(task)
        if (startKey in state) continue
        path.clear()
        var cursor: TaskEntity? = task
        var outcome = 2
        while (cursor != null) {
            val key = identity(cursor)
            when (state[key]) {
                2 -> {
                    outcome = 2
                    break
                }
                1, 3 -> {
                    outcome = 3
                    break
                }
                else -> {
                    state[key] = 1
                    path.add(key)
                    val parent = lookup.parentOf(cursor)
                    directParent[key] = parent
                    cursor = parent
                }
            }
        }
        for (key in path) state[key] = outcome
    }

    val result = LinkedHashMap<K, TaskEntity?>(size * 2)
    for (task in this) {
        val key = identity(task)
        result[key] = if (state[key] == 2) directParent[key] else null
    }
    return result
}

/**
 * Applies "Show completed tasks" to subtasks: when [showCompleted] is off, subtasks that are done
 * or cancelled are left out, unless one of their own descendants is still shown, so open work keeps
 * its place in the tree. A parent whose subtasks are all left out then has no children at all.
 * Top-level tasks (no parent in this list) are never removed here; each surface filters those itself.
 */
fun List<TaskEntity>.withoutHiddenClosedSubtasks(showCompleted: Boolean): List<TaskEntity> {
    if (showCompleted || none { it.isInactive() }) return this
    val lookup = TaskParentLookup(this)
    val shownResourceHrefs = HashSet<String>(size * 2)
    for (task in this) {
        if (!task.isInactive() || lookup.parentOf(task) == null) {
            var cursor: TaskEntity? = task
            while (cursor != null && shownResourceHrefs.add(cursor.resourceHref)) {
                cursor = lookup.parentOf(cursor)
            }
        }
    }
    return filter { it.resourceHref in shownResourceHrefs }
}
