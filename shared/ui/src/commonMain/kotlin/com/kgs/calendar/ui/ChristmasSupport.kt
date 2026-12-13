package com.kgs.calendar.ui

import com.kgs.calendar.data.local.entity.TaskEntity
import com.kgs.calendar.time.*
import com.kgs.calendar.ui.res.Res
import kotlinx.datetime.LocalDate

/**
 * A one-off presentation item. It has no calendar, resource, mutation or notification
 * in storage. The current local date gates it even when viewing December in advance.
 */
object ChristmasSupport {
    const val Collection = "kgs-ui://christmas-2026"
    const val Resource = "$Collection/support"
    val date = LocalDate(2026, 12, 24)
    private val endExclusive = date.plusDays(2)

    fun visible(today: LocalDate): Boolean = today >= date && today < endExclusive

    fun task(today: LocalDate, dismissed: Boolean, zone: ZoneId, locale: AppLocale = defaultAppLocale()): TaskEntity? {
        if (dismissed || !visible(today)) return null
        return TaskEntity(
            uid = Resource,
            resourceHref = Resource,
            collectionHref = Collection,
            title = Res.string.christmas_task_title.text(locale),
            notes = Res.string.christmas_task_note.text(locale),
            url = SponsorProjectUrl,
            dueAtMillis = date.atStartOfDay(zone).toInstant().toEpochMilli(),
            dueHasTime = false,
            startAtMillis = null,
            startHasTime = false,
            completedAtMillis = null,
            isCompleted = false,
            priority = null,
            color = 0xFF245849.toInt(),
        )
    }
}

val TaskEntity.isChristmasSupport: Boolean
    get() = resourceHref == ChristmasSupport.Resource && collectionHref == ChristmasSupport.Collection

fun List<TaskEntity>.withChristmasSupport(
    item: TaskEntity?,
    start: Long = Long.MIN_VALUE,
    end: Long = Long.MAX_VALUE,
): List<TaskEntity> {
    val date = item?.dueAtMillis ?: return this
    if (date < start || date >= end) return this
    return this + item
}
