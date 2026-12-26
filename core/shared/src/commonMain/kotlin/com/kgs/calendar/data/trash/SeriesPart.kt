package com.kgs.calendar.data.trash

import com.kgs.calendar.data.ical.EventRecurrenceOverride
import com.kgs.calendar.data.ical.RecurrenceOverrideCodec
import com.kgs.calendar.data.local.entity.EventEntity
import com.kgs.calendar.data.recurrence.RecurrenceExpander
import com.kgs.calendar.domain.trash.TrashScope
import com.kgs.calendar.json.JSONObject
import com.kgs.calendar.time.atZone
import com.kgs.calendar.time.toLocalDate
import kotlin.math.abs
import kotlin.time.Instant

/**
 * What a part of a series in "Recently deleted" needs to go back into the series, stored next to its
 * event ([com.kgs.calendar.data.local.entity.TrashedItemEntity.seriesJson]).
 */
internal data class SeriesPart(
    /** The changes to dates that went away with the part: the date's own, or those from the cut on. */
    val changes: List<EventRecurrenceOverride> = emptyList(),
    /** For [TrashScope.Following]: the series' start and rule when it was cut, and the rule the cut left. */
    val seriesStartMillis: Long? = null,
    val rule: String? = null,
    val cutRule: String? = null,
    /** For [TrashScope.Following]: the EXDATEs and RDATEs from the cut on. */
    val exDates: List<Long> = emptyList(),
    val rDates: List<Long> = emptyList(),
) {
    fun encode(): String = JSONObject()
        .put("changes", RecurrenceOverrideCodec.encodeEvents(changes) ?: JSONObject.NULL)
        .put("seriesStartMillis", seriesStartMillis ?: JSONObject.NULL)
        .put("rule", rule ?: JSONObject.NULL)
        .put("cutRule", cutRule ?: JSONObject.NULL)
        .put("exDates", exDates.toMillisCsv() ?: JSONObject.NULL)
        .put("rDates", rDates.toMillisCsv() ?: JSONObject.NULL)
        .toString()

    companion object {
        fun decode(value: String?): SeriesPart = runCatching {
            val json = JSONObject(value ?: return SeriesPart())
            fun text(name: String): String? = if (json.isNull(name)) null else json.optString(name).takeIf { it.isNotBlank() }
            SeriesPart(
                changes = RecurrenceOverrideCodec.decodeEvents(text("changes")),
                seriesStartMillis = if (json.isNull("seriesStartMillis")) null else json.optLong("seriesStartMillis"),
                rule = text("rule"),
                cutRule = text("cutRule"),
                exDates = text("exDates").toMillisList(),
                rDates = text("rDates").toMillisList(),
            )
        }.getOrDefault(SeriesPart())
    }
}

/** The outcome of putting a part back into its series as it is now. */
internal sealed interface SeriesRejoin {
    /** [series] with the part back in it; [recurrenceIdMillis] is where the part starts. */
    data class Fits(val series: EventEntity, val recurrenceIdMillis: Long) : SeriesRejoin

    /** The series already has these dates. */
    data object AlreadyThere : SeriesRejoin

    /** The series changed, so it has no place for these dates any more. */
    data object NoPlace : SeriesRejoin
}

/** The date [recurrenceIdMillis] as an event of its own, with the changes it had. */
internal fun RecurrenceExpander.detachedOccurrence(series: EventEntity, recurrenceIdMillis: Long): EventEntity =
    occurrenceAt(series, recurrenceIdMillis).copy(
        recurrenceRule = null,
        isRecurring = false,
        exDatesCsv = null,
        rDatesCsv = null,
        recurrenceOverridesJson = null,
    )

/** The dates of [series] from [cutMillis] on, as a series of its own. */
internal fun RecurrenceExpander.restOfSeries(series: EventEntity, cutMillis: Long): EventEntity {
    val byRule = series.copy(exDatesCsv = null, rDatesCsv = null, recurrenceOverridesJson = null)
    val rDates = series.rDatesCsv.toMillisList().filter { it >= cutMillis }
    // The rule counts from its own dates: an added date (RDATE) must not become its start.
    val ruleStart = if (series.recurrenceRule.isNullOrBlank()) null else {
        originalStarts(byRule, cutMillis, cutMillis).firstOrNull()
            ?: originalStarts(byRule, cutMillis, cutMillis + FIRST_DATE_SEARCH_MILLIS).firstOrNull()
    }
    val start = ruleStart ?: rDates.minOrNull() ?: cutMillis
    val rule = series.recurrenceRule?.takeIf { ruleStart != null }?.let { value ->
        val before by lazy { originalStarts(byRule, series.startsAtMillis, ruleStart!! - 1).size }
        value.split(';').joinToString(";") { part ->
            if (part.substringBefore('=').trim().equals("COUNT", ignoreCase = true)) {
                "COUNT=${((part.substringAfter('=').trim().toIntOrNull() ?: 1) - before).coerceAtLeast(1)}"
            } else {
                part
            }
        }
    }
    val overrides = RecurrenceOverrideCodec.decodeEvents(series.recurrenceOverridesJson)
    val own = overrides.filter { it.recurrenceIdMillis >= cutMillis }
    // A change "from here on" made before the cut still applies to what follows it.
    val inherited = overrides.filter { it.thisAndFuture && it.recurrenceIdMillis < cutMillis }
        .takeIf { own.none { change -> change.recurrenceIdMillis == start } && it.isNotEmpty() }
        ?.let { EventRecurrenceOverride.fromEvent(start, occurrenceAt(series, start), thisAndFuture = true) }
    val addedDates = rDates.filterNot { it == start }
    val plain = occurrenceAt(series.copy(recurrenceOverridesJson = null), start)
    return plain.copy(
        recurrenceRule = rule,
        isRecurring = rule != null || addedDates.isNotEmpty(),
        exDatesCsv = series.exDatesCsv.toMillisList().filter { it >= cutMillis }.toMillisCsv(),
        rDatesCsv = addedDates.toMillisCsv(),
        recurrenceOverridesJson = RecurrenceOverrideCodec.encodeEvents(own + listOfNotNull(inherited)),
    )
}

/** Puts the deleted date [occurrenceMillis] back into [series]. */
internal fun RecurrenceExpander.withDateRestored(series: EventEntity, occurrenceMillis: Long, part: SeriesPart): SeriesRejoin {
    val excluded = series.exDatesCsv.toMillisList()
    val zone = zoneOfSeries(series)
    fun day(millis: Long) = Instant.fromEpochMilliseconds(millis).atZone(zone).toLocalDate()
    val nearby = (occurrenceMillis - NEARBY_MILLIS)..(occurrenceMillis + NEARBY_MILLIS)
    val current = originalStarts(series, nearby.first, nearby.last)
    if (occurrenceMillis in current) return SeriesRejoin.AlreadyThere
    // When the series got another time of day, or the device another zone, its excluded dates moved along.
    val exDate = occurrenceMillis.takeIf { it in excluded }
        ?: excluded.filter { if (series.allDay) abs(it - occurrenceMillis) <= ZONE_CHANGE_MILLIS else day(it) == day(occurrenceMillis) }
            .minByOrNull { abs(it - occurrenceMillis) }
        ?: return SeriesRejoin.NoPlace
    val restored = series.copy(
        exDatesCsv = excluded.filterNot { it == exDate }.toMillisCsv(),
        sequence = series.sequence + 1,
    )
    val recurrenceId = originalStarts(restored, nearby.first, nearby.last)
        .filterNot { it in current }
        .minByOrNull { abs(it - exDate) }
        ?: return SeriesRejoin.NoPlace
    val change = part.changes.firstOrNull() ?: return SeriesRejoin.Fits(restored, recurrenceId)
    return SeriesRejoin.Fits(
        series = restored.copy(
            recurrenceOverridesJson = RecurrenceOverrideCodec.upsertEvent(
                restored.recurrenceOverridesJson,
                change.copy(recurrenceIdMillis = recurrenceId),
            ),
        ),
        recurrenceIdMillis = recurrenceId,
    )
}

/**
 * Lets [series] go on from [cutMillis] as it did before it was cut there. That needs the start and
 * the rule the cut left: with others, the old rule would bring back different dates.
 */
internal fun withRestRestored(series: EventEntity, cutMillis: Long, part: SeriesPart): SeriesRejoin {
    val start = part.seriesStartMillis ?: return SeriesRejoin.NoPlace
    val sameStart = if (series.allDay) abs(series.startsAtMillis - start) <= ZONE_CHANGE_MILLIS else series.startsAtMillis == start
    if (!sameStart) return SeriesRejoin.NoPlace
    if (!sameRule(series.recurrenceRule, part.cutRule)) {
        return if (sameRule(series.recurrenceRule, part.rule)) SeriesRejoin.AlreadyThere else SeriesRejoin.NoPlace
    }
    val rDates = (series.rDatesCsv.toMillisList() + part.rDates).distinct().sorted()
    val changes = RecurrenceOverrideCodec.decodeEvents(series.recurrenceOverridesJson)
    val present = changes.map { it.recurrenceIdMillis }.toSet()
    return SeriesRejoin.Fits(
        series = series.copy(
            recurrenceRule = part.rule,
            isRecurring = !part.rule.isNullOrBlank() || rDates.isNotEmpty(),
            exDatesCsv = (series.exDatesCsv.toMillisList() + part.exDates).distinct().sorted().toMillisCsv(),
            rDatesCsv = rDates.toMillisCsv(),
            recurrenceOverridesJson = RecurrenceOverrideCodec.encodeEvents(changes + part.changes.filterNot { it.recurrenceIdMillis in present }),
            sequence = series.sequence + 1,
        ),
        recurrenceIdMillis = cutMillis,
    )
}

/** Whether two RRULEs mean the same: servers and system calendars may order or spell them differently. */
private fun sameRule(first: String?, second: String?): Boolean {
    if (first.isNullOrBlank() || second.isNullOrBlank()) return first.isNullOrBlank() && second.isNullOrBlank()
    fun parts(rule: String): Map<String, String> = rule.uppercase().split(';')
        .mapNotNull { part -> part.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0].trim() to it[1].trim() } }
        .filterNot { (name, value) -> (name == "INTERVAL" && value == "1") || (name == "WKST" && value == "MO") }
        .toMap()
    val a = parts(first)
    val b = parts(second)
    if (a - "UNTIL" != b - "UNTIL") return false
    val untilA = a["UNTIL"]
    val untilB = b["UNTIL"]
    if (untilA == null || untilB == null) return untilA == untilB
    return if (untilA.length == untilB.length) untilA == untilB else untilA.take(8) == untilB.take(8)
}

internal fun String?.toMillisList(): List<Long> = this?.split(',')?.mapNotNull { it.trim().toLongOrNull() }.orEmpty()

internal fun List<Long>.toMillisCsv(): String? = takeIf { it.isNotEmpty() }?.joinToString(",")

private const val HOUR_MILLIS = 60L * 60L * 1000L

/** Two time zones are at most this far apart in practice; all-day dates start at the device's midnight. */
private const val ZONE_CHANGE_MILLIS = 14L * HOUR_MILLIS
private const val NEARBY_MILLIS = 36L * HOUR_MILLIS

/** The rule's next date after an added one; anything rarer than this is left to the added dates. */
private const val FIRST_DATE_SEARCH_MILLIS = 5L * 366L * 24L * HOUR_MILLIS
