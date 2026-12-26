package com.kgs.calendar.ui

import com.kgs.calendar.data.local.entity.TaskEntity
import com.kgs.calendar.time.*
import com.kgs.calendar.ui.res.Res
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month

/**
 * A presentation item shown every year from 24 to 26 December, always on the current day. It has no
 * calendar, resource, mutation or notification in storage. The current local date gates it even when
 * viewing December in advance. Its hrefs name the year, so that dismissing it counts for that year only,
 * also when an outdated widget still shows last year's card.
 */
object ChristmasSupport {
    private const val CollectionPrefix = "kgs-ui://christmas-"
    private const val ResourceSuffix = "/support"
    private val days = 24..26

    fun visible(today: LocalDate): Boolean = today.month == Month.DECEMBER && today.day in days

    fun collection(year: Int): String = "$CollectionPrefix$year"

    fun resource(year: Int): String = collection(year) + ResourceSuffix

    fun isCollection(href: String): Boolean = href.startsWith(CollectionPrefix)

    /** The year whose card [resourceHref] is, or null for every real task. */
    fun yearOf(resourceHref: String): Int? =
        if (!isCollection(resourceHref) || !resourceHref.endsWith(ResourceSuffix)) null
        else resourceHref.removePrefix(CollectionPrefix).removeSuffix(ResourceSuffix).toIntOrNull()

    fun task(today: LocalDate, dismissedYears: Set<Int>, zone: ZoneId, locale: AppLocale = defaultAppLocale()): TaskEntity? {
        if (!visible(today) || today.year in dismissedYears) return null
        val resource = resource(today.year)
        return TaskEntity(
            uid = resource,
            resourceHref = resource,
            collectionHref = collection(today.year),
            title = Res.string.christmas_task_title.text(locale),
            notes = Res.string.christmas_task_note.text(locale),
            url = SponsorProjectUrl,
            dueAtMillis = today.atStartOfDay(zone).toInstant().toEpochMilli(),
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
    get() = ChristmasSupport.yearOf(resourceHref) != null

fun List<TaskEntity>.withChristmasSupport(
    item: TaskEntity?,
    start: Long = Long.MIN_VALUE,
    end: Long = Long.MAX_VALUE,
): List<TaskEntity> {
    val date = item?.dueAtMillis ?: return this
    if (date < start || date >= end) return this
    return this + item
}
