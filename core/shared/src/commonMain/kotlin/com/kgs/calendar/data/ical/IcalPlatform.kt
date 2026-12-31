package com.kgs.calendar.data.ical

import com.kgs.calendar.data.recurrence.RRule
import com.kgs.calendar.time.ZoneId
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.UtcOffset
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/**
 * The iCalendar work that Android has always done with ical4j. Android and the JVM keep ical4j;
 * iOS uses [CommonIcal], which the JVM tests compare with ical4j.
 */
internal expect object IcalPlatform {
    /** Throws when [text] isn't a well-formed iCalendar object. */
    fun validateCalendar(text: String)

    /** UTC offsets in seconds of the `VTIMEZONE` [block] at each of [samplesMillis]; null if unreadable. */
    fun vtimezoneOffsetsSeconds(block: String, samplesMillis: List<Long>): List<Int>?

    /** A `VTIMEZONE` component for the IANA zone [zoneId], or null. */
    fun vtimezoneText(zoneId: String): String?

    /**
     * Start instants (epoch millis) of [rule] for an item starting at [seedMillis] in [zone], from
     * [searchStartMillis] up to [rangeEndMillis]. All-day items recur by date: their starts are
     * the dates' midnights in [zone]. Null when the rule can't be read.
     */
    fun recurrenceStarts(
        rule: String,
        allDay: Boolean,
        seedMillis: Long,
        zone: ZoneId,
        searchStartMillis: Long,
        rangeEndMillis: Long,
    ): List<Long>?
}

/** Pure-Kotlin iCalendar helpers used on platforms without ical4j. */
internal object CommonIcal {
    fun validateCalendar(text: String) {
        val lines = unfold(text)
        require(lines.firstOrNull().equals("BEGIN:VCALENDAR", ignoreCase = true)) { "Missing BEGIN:VCALENDAR" }
        val stack = ArrayDeque<String>()
        for (line in lines) {
            val name = line.substringBefore(':').substringBefore(';')
            require(name.isNotEmpty() && line.contains(':') && name.all { it.isLetterOrDigit() || it == '-' }) {
                "Invalid content line: $line"
            }
            when {
                name.equals("BEGIN", ignoreCase = true) -> stack.addLast(line.substringAfter(':').uppercase())
                name.equals("END", ignoreCase = true) -> {
                    require(stack.removeLastOrNull() == line.substringAfter(':').uppercase()) { "Unbalanced END:${line.substringAfter(':')}" }
                }
            }
        }
        require(stack.isEmpty()) { "Unterminated component" }
    }

    fun recurrenceStarts(
        rule: String,
        allDay: Boolean,
        seedMillis: Long,
        zone: TimeZone,
        searchStartMillis: Long,
        rangeEndMillis: Long,
    ): List<Long>? = runCatching {
        val recur = RRule.parse(rule)
        val seed = Instant.fromEpochMilliseconds(seedMillis).toLocalDateTime(zone)
        if (allDay) {
            val start = LocalDateTime(seed.date, LocalTime(0, 0))
            val end = LocalDateTime(Instant.fromEpochMilliseconds(rangeEndMillis).toLocalDateTime(zone).date, LocalTime(0, 0))
                .let { LocalDateTime(it.date.plusDaysSafe(2), it.time) }
            val searchStart = Instant.fromEpochMilliseconds(searchStartMillis).toLocalDateTime(zone).date
            recur.occurrences(start, end, null, searchFrom = LocalDateTime(searchStart, LocalTime(0, 0)))
                .map { it.date.atStartOfDayIn(zone).toEpochMilliseconds() }
                .toList()
        } else {
            // As ical4j's getDates, the period end is inclusive.
            val end = Instant.fromEpochMilliseconds(rangeEndMillis + 1000).toLocalDateTime(zone)
            val searchFrom = Instant.fromEpochMilliseconds(searchStartMillis).toLocalDateTime(zone)
            recur.occurrences(seed, end, zone, searchFrom = LocalDateTime(searchFrom.date.plusDaysSafe(-1), searchFrom.time))
                .map { it.toInstant(zone).toEpochMilliseconds() }
                .filter { it >= searchStartMillis && it <= rangeEndMillis }
                .toList()
        }
    }.getOrNull()

    private const val MAX_VTIMEZONE_OBSERVANCES = 32
    private const val MAX_VTIMEZONE_ONSETS_PER_OBSERVANCE = 1_000
    private const val MAX_VTIMEZONE_TOTAL_ONSETS = 4_000
    // Outlook VTIMEZONE rules start in year 1601 (~430 years * 366 days ~= 160k work units).
    private const val VTIMEZONE_RRULE_WORK_BUDGET = 500_000L

    /**
     * Offsets of a `VTIMEZONE` from its STANDARD/DAYLIGHT observances: at any instant the latest
     * onset before it decides (onsets are DTSTART, RDATEs and RRULE dates in TZOFFSETFROM time).
     */
    fun vtimezoneOffsetsSeconds(block: String, samplesMillis: List<Long>): List<Int>? = runCatching {
        val lines = unfold(block)
        data class Observance(val onsets: List<Long>, val offsetTo: Int)
        val observances = mutableListOf<Observance>()
        var totalOnsets = 0
        var current: MutableMap<String, MutableList<String>>? = null
        for (line in lines) {
            val upper = line.uppercase()
            when {
                upper == "BEGIN:STANDARD" || upper == "BEGIN:DAYLIGHT" -> {
                    require(observances.size < MAX_VTIMEZONE_OBSERVANCES) { "Too many VTIMEZONE observances" }
                    current = mutableMapOf()
                }
                upper == "END:STANDARD" || upper == "END:DAYLIGHT" -> {
                    val props = current ?: continue
                    current = null
                    val from = parseOffset(props["TZOFFSETFROM"]?.firstOrNull()) ?: continue
                    val to = parseOffset(props["TZOFFSETTO"]?.firstOrNull()) ?: continue
                    val start = props["DTSTART"]?.firstOrNull()?.let(::parseLocal) ?: continue
                    val fromOffset = UtcOffset(seconds = from)
                    val onsets = mutableListOf(start.toInstant(fromOffset).toEpochMilliseconds())
                    val last = (samplesMillis.maxOrNull() ?: 0L) + 400L * 86_400_000L
                    props["RRULE"]?.firstOrNull()?.let { rule ->
                        val endLocal = Instant.fromEpochMilliseconds(last).toLocalDateTime(TimeZone.UTC)
                        RRule.parse(rule).occurrences(
                            start = start,
                            endExclusive = endLocal,
                            zone = TimeZone.UTC,
                            maxResults = MAX_VTIMEZONE_ONSETS_PER_OBSERVANCE,
                            workBudget = VTIMEZONE_RRULE_WORK_BUDGET,
                        ).forEach { onsets += it.toInstant(fromOffset).toEpochMilliseconds() }
                    }
                    props["RDATE"]?.flatMap { it.split(',') }?.mapNotNull(::parseLocal)?.forEach {
                        require(onsets.size < MAX_VTIMEZONE_ONSETS_PER_OBSERVANCE) { "Too many VTIMEZONE RDATEs" }
                        onsets += it.toInstant(fromOffset).toEpochMilliseconds()
                    }
                    val sortedOnsets = onsets.distinct().sorted()
                    totalOnsets += sortedOnsets.size
                    require(totalOnsets <= MAX_VTIMEZONE_TOTAL_ONSETS) { "Too many VTIMEZONE onsets" }
                    observances += Observance(sortedOnsets, to)
                }
                current != null -> {
                    val name = line.substringBefore(':').substringBefore(';').uppercase()
                    current.getOrPut(name) { mutableListOf() } += line.substringAfter(':').trim()
                }
            }
        }
        require(observances.isNotEmpty())
        val earliestOffset = observances.minBy { it.onsets.first() }.offsetTo
        samplesMillis.map { sample ->
            var bestOnset = Long.MIN_VALUE
            var bestOffset: Int? = null
            for (o in observances) {
                val idx = lastIndexAtOrBefore(o.onsets, sample)
                if (idx >= 0) {
                    val onset = o.onsets[idx]
                    if (bestOffset == null || onset > bestOnset) {
                        bestOnset = onset
                        bestOffset = o.offsetTo
                    }
                }
            }
            bestOffset ?: earliestOffset
        }
    }.getOrNull()

    private fun lastIndexAtOrBefore(sorted: List<Long>, target: Long): Int {
        var lo = 0
        var hi = sorted.size - 1
        var ans = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (sorted[mid] <= target) {
                ans = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return ans
    }

    private fun parseOffset(value: String?): Int? {
        val v = value?.trim() ?: return null
        val match = Regex("""^([+-])(\d{2})(\d{2})(\d{2})?$""").find(v) ?: return null
        val sign = if (match.groupValues[1] == "-") -1 else 1
        val (h, m) = match.groupValues[2].toInt() to match.groupValues[3].toInt()
        val s = match.groupValues[4].ifEmpty { "0" }.toInt()
        return sign * (h * 3600 + m * 60 + s)
    }

    private fun parseLocal(value: String): LocalDateTime? {
        val v = value.trim().removeSuffix("Z")
        return runCatching {
            if (v.length >= 15 && v[8] == 'T') {
                LocalDateTime(v.substring(0, 4).toInt(), v.substring(4, 6).toInt(), v.substring(6, 8).toInt(),
                    v.substring(9, 11).toInt(), v.substring(11, 13).toInt(), v.substring(13, 15).toInt())
            } else {
                LocalDateTime(LocalDate(v.substring(0, 4).toInt(), v.substring(4, 6).toInt(), v.substring(6, 8).toInt()), LocalTime(0, 0))
            }
        }.getOrNull()
    }

    fun unfold(text: String): List<String> {
        val result = mutableListOf<String>()
        var current: StringBuilder? = null
        val cleaned = text.removePrefix("\uFEFF")
        var start = 0
        while (start < cleaned.length) {
            var end = start
            while (end < cleaned.length && cleaned[end] != '\n' && cleaned[end] != '\r') end++
            val line = cleaned.substring(start, end)
            start = if (end < cleaned.length && cleaned[end] == '\r' && end + 1 < cleaned.length && cleaned[end + 1] == '\n') {
                end + 2
            } else {
                end + 1
            }
            if ((line.startsWith(' ') || line.startsWith('\t')) && current != null) {
                current.append(line, 1, line.length)
            } else if (line.isNotBlank()) {
                current?.let { result += it.toString() }
                current = StringBuilder(line)
            }
        }
        current?.let { result += it.toString() }
        return result
    }

    private fun LocalDate.plusDaysSafe(days: Int): LocalDate =
        LocalDate.fromEpochDays(toEpochDays() + days)
}
