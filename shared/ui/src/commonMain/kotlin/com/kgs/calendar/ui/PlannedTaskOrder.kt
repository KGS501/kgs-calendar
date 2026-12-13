package com.kgs.calendar.ui

import com.kgs.calendar.data.local.entity.TaskEntity
import com.kgs.calendar.domain.task.statusSortRank

fun PlannedTaskSort.comparator(): Comparator<TaskEntity> {
    val byDate = compareBy<TaskEntity> { it.startAtMillis ?: it.dueAtMillis ?: Long.MAX_VALUE }
    val byPriority = compareBy<TaskEntity> { it.priority ?: 9 }
    return when (this) {
        PlannedTaskSort.Priority -> byPriority.then(byDate)
        PlannedTaskSort.Status -> compareBy<TaskEntity> { it.statusSortRank() }.then(byDate)
        PlannedTaskSort.Date -> byDate.then(byPriority)
    }.thenBy { it.title.lowercase() }
}
