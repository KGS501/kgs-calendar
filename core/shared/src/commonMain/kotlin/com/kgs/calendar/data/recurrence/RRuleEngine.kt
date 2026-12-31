package com.kgs.calendar.data.recurrence

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.number
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlinx.datetime.yearMonth
import kotlin.time.Instant

/**
 * A rule needs more work than a calendar view can spend. The series stays stored unchanged; callers
 * show its first occurrence instead of a partial list.
 */
internal class RecurrenceBudgetExceededException : IllegalStateException("This recurrence rule is too expensive to expand.")

/**
 * A complete RFC 5545 RRULE expander (all BYxxx parts, BYSETPOS, WKST, COUNT, UNTIL) on local
 * date-times, following the well-known dateutil algorithm. Used where ical4j isn't available (iOS),
 * and tested against ical4j on the JVM.
 */
internal class RRule private constructor(
    val freq: Freq,
    val interval: Int,
    val count: Int?,
    /** UNTIL as given: a date, a floating date-time, or (utc = true) a UTC date-time. */
    val untilDate: LocalDate?,
    val untilDateTime: LocalDateTime?,
    val untilIsUtc: Boolean,
    val bySecond: List<Int>,
    val byMinute: List<Int>,
    val byHour: List<Int>,
    val byDay: List<Pair<Int?, DayOfWeek>>,
    val byMonthDay: List<Int>,
    val byYearDay: List<Int>,
    val byWeekNo: List<Int>,
    val byMonth: List<Int>,
    val bySetPos: List<Int>,
    val weekStart: DayOfWeek,
    /** True when a BY* part was given but had no values in its RFC 5545 domain, so nothing can match. */
    private val impossible: Boolean = false,
) {
    enum class Freq { SECONDLY, MINUTELY, HOURLY, DAILY, WEEKLY, MONTHLY, YEARLY }

    companion object {
        /** Far beyond any calendar window a person looks at; hostile rules run into these. */
        const val DEFAULT_MAX_RESULTS = 20_000
        const val DEFAULT_WORK_BUDGET = 3_000_000L
        private const val MAX_PERIOD_CANDIDATES = 100_000L
        private val MAX_EPOCH_DAYS: Long = LocalDate(9_999, 12, 31).toEpochDays()
        private val MAX_EPOCH_SECONDS: Long = LocalDateTime(9_999, 12, 31, 23, 59, 59).toInstant(TimeZone.UTC).epochSeconds

        fun parse(rule: String): RRule {
            val parts = rule.removePrefix("RRULE:").split(';')
                .filter { it.contains('=') }
                .associate { it.substringBefore('=').trim().uppercase() to it.substringAfter('=').trim() }
            val freq = Freq.valueOf(requireNotNull(parts["FREQ"]) { "FREQ is required" }.uppercase())
            fun parseInts(key: String, min: Int, max: Int, allowZero: Boolean = true): Pair<List<Int>, Boolean> {
                val raw = parts[key]?.takeIf { it.isNotBlank() } ?: return emptyList<Int>() to false
                val result = LinkedHashSet<Int>()
                for (token in raw.splitToSequence(',')) {
                    val value = token.trim().removePrefix("+").toIntOrNull() ?: continue
                    if (value in min..max && (allowZero || value != 0)) {
                        result.add(value)
                    }
                }
                return result.toList() to result.isEmpty()
            }
            val until = parts["UNTIL"]
            var untilDate: LocalDate? = null
            var untilDateTime: LocalDateTime? = null
            var untilUtc = false
            if (until != null) {
                val digits = until.trim()
                if (digits.length >= 15 && digits[8] == 'T') {
                    untilDateTime = LocalDateTime(
                        digits.substring(0, 4).toInt(), digits.substring(4, 6).toInt(), digits.substring(6, 8).toInt(),
                        digits.substring(9, 11).toInt(), digits.substring(11, 13).toInt(), digits.substring(13, 15).toInt(),
                    )
                    untilUtc = digits.endsWith("Z", ignoreCase = true)
                } else if (digits.length >= 8) {
                    untilDate = LocalDate(digits.substring(0, 4).toInt(), digits.substring(4, 6).toInt(), digits.substring(6, 8).toInt())
                }
            }
            val (byDay, impossibleByDay) = run {
                val raw = parts["BYDAY"]?.takeIf { it.isNotBlank() }
                    ?: return@run emptyList<Pair<Int?, DayOfWeek>>() to false
                val result = LinkedHashSet<Pair<Int?, DayOfWeek>>()
                for (token in raw.splitToSequence(',')) {
                    val t = token.trim().uppercase()
                    if (t.length < 2) continue
                    val day = dayOf(t.takeLast(2)) ?: continue
                    val prefix = t.dropLast(2)
                    val n = if (prefix.isEmpty()) {
                        null
                    } else {
                        val parsed = prefix.removePrefix("+").toIntOrNull() ?: continue
                        if (parsed !in -53..53 || parsed == 0) continue
                        parsed
                    }
                    result.add(n to day)
                }
                result.toList() to result.isEmpty()
            }
            val (bySecond, impossibleBySecond) = parseInts("BYSECOND", 0, 59)
            val (byMinute, impossibleByMinute) = parseInts("BYMINUTE", 0, 59)
            val (byHour, impossibleByHour) = parseInts("BYHOUR", 0, 23)
            val (byMonthDay, impossibleByMonthDay) = parseInts("BYMONTHDAY", -31, 31, allowZero = false)
            val (byYearDay, impossibleByYearDay) = parseInts("BYYEARDAY", -366, 366, allowZero = false)
            val (byWeekNo, impossibleByWeekNo) = parseInts("BYWEEKNO", -53, 53, allowZero = false)
            val (byMonth, impossibleByMonth) = parseInts("BYMONTH", 1, 12)
            val (bySetPos, impossibleBySetPos) = parseInts("BYSETPOS", -366, 366, allowZero = false)
            val interval = parts["INTERVAL"]?.let { raw ->
                val parsed = raw.removePrefix("+").toLongOrNull() ?: throw IllegalArgumentException("Invalid INTERVAL: $raw")
                parsed.coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
            } ?: 1
            val count = parts["COUNT"]?.let { raw ->
                raw.removePrefix("+").toLongOrNull()?.coerceIn(0L, Int.MAX_VALUE.toLong())?.toInt()
            }
            val impossible = impossibleByDay || impossibleBySecond || impossibleByMinute || impossibleByHour ||
                impossibleByMonthDay || impossibleByYearDay || impossibleByWeekNo || impossibleByMonth || impossibleBySetPos
            return RRule(
                freq = freq,
                interval = interval,
                count = count,
                untilDate = untilDate,
                untilDateTime = untilDateTime,
                untilIsUtc = untilUtc,
                bySecond = bySecond,
                byMinute = byMinute,
                byHour = byHour,
                byDay = byDay,
                byMonthDay = byMonthDay,
                byYearDay = byYearDay,
                byWeekNo = byWeekNo,
                byMonth = byMonth,
                bySetPos = bySetPos,
                weekStart = parts["WKST"]?.let { dayOf(it.uppercase()) } ?: DayOfWeek.MONDAY,
                impossible = impossible,
            )
        }

        private fun dayOf(code: String): DayOfWeek? = when (code) {
            "MO" -> DayOfWeek.MONDAY
            "TU" -> DayOfWeek.TUESDAY
            "WE" -> DayOfWeek.WEDNESDAY
            "TH" -> DayOfWeek.THURSDAY
            "FR" -> DayOfWeek.FRIDAY
            "SA" -> DayOfWeek.SATURDAY
            "SU" -> DayOfWeek.SUNDAY
            else -> null
        }
    }

    /**
     * Occurrences (local date-times) from [start] on, in order, while they are before
     * [endExclusive]. [zone] resolves a UTC UNTIL; null treats UNTIL as local. Without a COUNT,
     * nothing before [searchFrom] matters and the periods up to it are skipped. Rules that need
     * more work than [workBudget] end in [RecurrenceBudgetExceededException], as does a window
     * with more than [maxResults] occurrences: a part of a series would look like the whole of it.
     */
    fun occurrences(
        start: LocalDateTime,
        endExclusive: LocalDateTime,
        zone: TimeZone?,
        maxResults: Int = DEFAULT_MAX_RESULTS,
        searchFrom: LocalDateTime? = null,
        workBudget: Long = DEFAULT_WORK_BUDGET,
    ): Sequence<LocalDateTime> = sequence {
        if (impossible) return@sequence
        val untilLocal: LocalDateTime? = when {
            untilDateTime != null && untilIsUtc && zone != null ->
                untilDateTime.toInstant(TimeZone.UTC).toLocalDateTime(zone)
            untilDateTime != null -> untilDateTime
            // A date UNTIL means the start of that day in the device's zone, as ical4j reads it
            // (inclusive for all-day items, which recur on dates).
            untilDate != null && zone != null ->
                LocalDateTime(untilDate, LocalTime(0, 0)).toInstant(TimeZone.currentSystemDefault()).toLocalDateTime(zone)
            untilDate != null -> LocalDateTime(untilDate, LocalTime(0, 0))
            else -> null
        }
        val defaults = Defaults(start)
        val budget = WorkBudget(workBudget)
        var emitted = 0
        var results = 0
        var periodStart = periodAnchor(start)
        if (count == null && searchFrom != null) periodStart = fastForwarded(periodStart, searchFrom)
        var emptyPeriods = 0
        while (true) {
            budget.spend(1)
            val candidates = candidatesFor(periodStart, defaults, budget)
            var any = false
            for (candidate in candidates) {
                if (candidate < start) continue
                if (untilLocal != null && candidate > untilLocal) return@sequence
                if (count != null && emitted >= count) return@sequence
                if (candidate >= endExclusive) return@sequence
                any = true
                emitted++
                if (searchFrom == null || candidate >= searchFrom) {
                    if (++results > maxResults) throw RecurrenceBudgetExceededException()
                    yield(candidate)
                }
            }
            // Past the window without any match for a long time: the rule can't match again here.
            emptyPeriods = if (any) 0 else emptyPeriods + 1
            if (emptyPeriods > 2_000 && periodStart.date > endExclusive.date) return@sequence
            if (periodStart.date.year > 9_000) return@sequence
            periodStart = advance(periodStart) ?: return@sequence
            if (periodStart >= endExclusive) return@sequence
            if (untilLocal != null && periodBeginsAfter(periodStart, untilLocal)) return@sequence
        }
    }

    private class WorkBudget(private var left: Long) {
        fun spend(units: Long) {
            left -= units
            if (left < 0) throw RecurrenceBudgetExceededException()
        }
    }

    /** The last period before [target] in the rule's INTERVAL grid. One period of margin stays for DST. */
    private fun fastForwarded(period: LocalDateTime, target: LocalDateTime): LocalDateTime {
        if (target <= period) return period
        val gapSeconds = target.toInstant(TimeZone.UTC).epochSeconds - period.toInstant(TimeZone.UTC).epochSeconds
        val stepSeconds = when (freq) {
            Freq.SECONDLY -> interval.toLong()
            Freq.MINUTELY -> interval.toLong() * 60L
            Freq.HOURLY -> interval.toLong() * 3_600L
            Freq.DAILY -> interval.toLong() * 86_400L
            Freq.WEEKLY -> interval.toLong() * 604_800L
            Freq.MONTHLY, Freq.YEARLY -> return period
        }
        val steps = gapSeconds / stepSeconds - 1
        return if (steps <= 0) period else plusSecondsOrNull(period, steps * stepSeconds) ?: period
    }

    private inner class Defaults(start: LocalDateTime) {
        val hasDayRule = byWeekNo.isNotEmpty() || byYearDay.isNotEmpty() || byMonthDay.isNotEmpty() || byDay.isNotEmpty()
        val months: List<Int> = if (byMonth.isNotEmpty()) byMonth else if (freq == Freq.YEARLY && !hasDayRule) listOf(start.month.number) else emptyList()
        val monthSet: Set<Int> = months.toHashSet()
        val monthDays: List<Int> = if (byMonthDay.isNotEmpty()) byMonthDay
        else if (!hasDayRule && (freq == Freq.YEARLY || freq == Freq.MONTHLY)) listOf(start.day) else emptyList()
        val monthDaySet: Set<Int> = monthDays.toHashSet()
        val byYearDaySet: Set<Int> = byYearDay.toHashSet()
        val byWeekNoSet: Set<Int> = byWeekNo.toHashSet()
        val weekDays: List<Pair<Int?, DayOfWeek>> = if (byDay.isNotEmpty()) byDay
        else if (!hasDayRule && freq == Freq.WEEKLY) listOf(null to start.dayOfWeek) else emptyList()
        val anyOrdinalDays: Set<DayOfWeek>
        val ordinalsByDay: Map<DayOfWeek, Set<Int>>
        init {
            val ignoreOrdinals = freq == Freq.WEEKLY || freq == Freq.DAILY || freq.ordinal < Freq.DAILY.ordinal
            val anySet = HashSet<DayOfWeek>()
            val ordMap = HashMap<DayOfWeek, MutableSet<Int>>()
            for ((n, day) in weekDays) {
                if (n == null || ignoreOrdinals) {
                    anySet.add(day)
                } else {
                    ordMap.getOrPut(day) { HashSet() }.add(n)
                }
            }
            anyOrdinalDays = anySet
            ordinalsByDay = ordMap
        }
        val byHourSet: Set<Int> = byHour.toHashSet()
        val byMinuteSet: Set<Int> = byMinute.toHashSet()
        val bySecondSet: Set<Int> = bySecond.toHashSet()
        val hours = if (byHour.isNotEmpty()) byHour.distinct().sorted() else listOf(start.hour)
        val minutes = if (byMinute.isNotEmpty()) byMinute.distinct().sorted() else listOf(start.minute)
        val seconds = if (bySecond.isNotEmpty()) bySecond.distinct().sorted() else listOf(start.second)
    }

    private fun periodAnchor(start: LocalDateTime): LocalDateTime = when (freq) {
        Freq.YEARLY -> LocalDateTime(start.year, 1, 1, 0, 0)
        Freq.MONTHLY -> LocalDateTime(start.year, start.month.number, 1, 0, 0)
        Freq.WEEKLY -> LocalDateTime(weekStartOf(start.date), LocalTime(0, 0))
        Freq.DAILY -> LocalDateTime(start.date, LocalTime(0, 0))
        Freq.HOURLY -> LocalDateTime(start.date, LocalTime(start.hour, 0))
        Freq.MINUTELY -> LocalDateTime(start.date, LocalTime(start.hour, start.minute))
        Freq.SECONDLY -> LocalDateTime(start.date, LocalTime(start.hour, start.minute, start.second))
    }

    private fun advance(period: LocalDateTime): LocalDateTime? = when (freq) {
        Freq.YEARLY -> {
            val nextYear = period.date.year.toLong() + interval.toLong()
            if (nextYear > 9_999L) null else LocalDateTime(period.date.plus(interval, DateTimeUnit.YEAR), period.time)
        }
        Freq.MONTHLY -> {
            val totalMonths = period.date.year.toLong() * 12L + (period.date.month.number - 1) + interval.toLong()
            if (totalMonths > 9_999L * 12L + 11L) null else LocalDateTime(period.date.plus(interval, DateTimeUnit.MONTH), period.time)
        }
        Freq.WEEKLY -> {
            val nextEpochDays = period.date.toEpochDays() + interval.toLong() * 7L
            if (nextEpochDays > MAX_EPOCH_DAYS) null else LocalDateTime(LocalDate.fromEpochDays(nextEpochDays), period.time)
        }
        Freq.DAILY -> {
            val nextEpochDays = period.date.toEpochDays() + interval.toLong()
            if (nextEpochDays > MAX_EPOCH_DAYS) null else LocalDateTime(LocalDate.fromEpochDays(nextEpochDays), period.time)
        }
        Freq.HOURLY -> plusSecondsOrNull(period, interval.toLong() * 3_600L)
        Freq.MINUTELY -> plusSecondsOrNull(period, interval.toLong() * 60L)
        Freq.SECONDLY -> plusSecondsOrNull(period, interval.toLong())
    }

    private fun plusSecondsOrNull(value: LocalDateTime, seconds: Long): LocalDateTime? {
        val base = value.toInstant(TimeZone.UTC).epochSeconds
        if (seconds > MAX_EPOCH_SECONDS - base) return null
        return Instant.fromEpochSeconds(base + seconds).toLocalDateTime(TimeZone.UTC)
    }

    private fun periodBeginsAfter(period: LocalDateTime, limit: LocalDateTime): Boolean = period > limit

    private fun weekStartOf(date: LocalDate): LocalDate {
        val back = ((date.dayOfWeek.isoDayNumber - weekStart.isoDayNumber) % 7 + 7) % 7
        return date.plus(-back, DateTimeUnit.DAY)
    }

    /** The occurrences of one period, sorted, after every BYxxx rule and BYSETPOS. */
    private fun candidatesFor(period: LocalDateTime, d: Defaults, budget: WorkBudget): List<LocalDateTime> {
        budget.spend(if (freq == Freq.YEARLY) 366 else if (freq == Freq.MONTHLY) 31 else if (freq == Freq.WEEKLY) 7 else 1)
        val days: List<LocalDate> = when (freq) {
            Freq.YEARLY -> datesBetween(LocalDate(period.year, 1, 1), LocalDate(period.year + 1, 1, 1))
            Freq.MONTHLY -> period.date.let { datesBetween(it, it.plus(1, DateTimeUnit.MONTH)) }
            Freq.WEEKLY -> datesBetween(period.date, period.date.plus(7, DateTimeUnit.DAY))
            else -> listOf(period.date)
        }.filter { dayMatches(it, d) }
        if (days.isEmpty()) return emptyList()
        val times: List<LocalTime> = when (freq) {
            Freq.HOURLY -> if (d.byHourSet.isNotEmpty() && period.hour !in d.byHourSet) {
                emptyList()
            } else {
                budget.spend(d.minutes.size.toLong() * d.seconds.size.toLong())
                combos(listOf(period.hour), d.minutes, d.seconds)
            }
            Freq.MINUTELY -> if ((d.byHourSet.isNotEmpty() && period.hour !in d.byHourSet) ||
                (d.byMinuteSet.isNotEmpty() && period.minute !in d.byMinuteSet)
            ) {
                emptyList()
            } else {
                budget.spend(d.seconds.size.toLong())
                combos(listOf(period.hour), listOf(period.minute), d.seconds)
            }
            Freq.SECONDLY -> if ((d.byHourSet.isNotEmpty() && period.hour !in d.byHourSet) ||
                (d.byMinuteSet.isNotEmpty() && period.minute !in d.byMinuteSet) ||
                (d.bySecondSet.isNotEmpty() && period.second !in d.bySecondSet)
            ) {
                emptyList()
            } else {
                listOf(period.time)
            }
            else -> {
                budget.spend(d.hours.size.toLong() * d.minutes.size.toLong() * d.seconds.size.toLong())
                combos(d.hours, d.minutes, d.seconds)
            }
        }
        if (times.isEmpty()) return emptyList()
        val totalCandidates = days.size.toLong() * times.size.toLong()
        if (bySetPos.isNotEmpty()) {
            // `days` and `times` are strictly ascending and distinct, so index directly into the
            // virtual Cartesian product without materializing millions of LocalDateTime objects.
            budget.spend(bySetPos.size.toLong())
            val timeCount = times.size.toLong()
            return bySetPos.mapNotNull { pos ->
                val idx = when {
                    pos > 0 -> pos.toLong() - 1L
                    pos < 0 -> totalCandidates + pos.toLong()
                    else -> -1L
                }
                if (idx !in 0L until totalCandidates) {
                    null
                } else {
                    LocalDateTime(days[(idx / timeCount).toInt()], times[(idx % timeCount).toInt()])
                }
            }.distinct().sorted()
        }
        if (totalCandidates > MAX_PERIOD_CANDIDATES) throw RecurrenceBudgetExceededException()
        budget.spend(totalCandidates)
        val all = ArrayList<LocalDateTime>(totalCandidates.toInt())
        for (day in days) {
            for (time in times) {
                all.add(LocalDateTime(day, time))
            }
        }
        return all
    }

    private fun combos(hours: List<Int>, minutes: List<Int>, seconds: List<Int>): List<LocalTime> {
        val result = ArrayList<LocalTime>(hours.size * minutes.size * seconds.size)
        for (h in hours) {
            if (h !in 0..23) continue
            for (m in minutes) {
                if (m !in 0..59) continue
                for (s in seconds) {
                    if (s !in 0..59) continue
                    result.add(LocalTime(h, m, s))
                }
            }
        }
        return result
    }

    private fun datesBetween(from: LocalDate, until: LocalDate): List<LocalDate> {
        val result = ArrayList<LocalDate>(366)
        var day = from
        while (day < until) {
            result += day
            day = day.plus(1, DateTimeUnit.DAY)
        }
        return result
    }

    private fun dayMatches(date: LocalDate, d: Defaults): Boolean {
        if (d.monthSet.isNotEmpty() && date.month.number !in d.monthSet) return false
        if (d.byWeekNoSet.isNotEmpty() && !weekNoMatches(date, d.byWeekNoSet)) return false
        if (d.byYearDaySet.isNotEmpty()) {
            val daysInYear = if (LocalDate(date.year, 12, 31).dayOfYear == 366) 366 else 365
            val dayOfYear = date.dayOfYear
            if (dayOfYear !in d.byYearDaySet && (dayOfYear - daysInYear - 1) !in d.byYearDaySet) return false
        }
        if (d.monthDaySet.isNotEmpty()) {
            val length = date.yearMonth.numberOfDays
            val day = date.day
            if (day !in d.monthDaySet && (day - length - 1) !in d.monthDaySet) return false
        }
        if (d.weekDays.isNotEmpty()) {
            val dow = date.dayOfWeek
            if (dow !in d.anyOrdinalDays) {
                val ordinals = d.ordinalsByDay[dow] ?: return false
                if (!nthMatchesAny(date, ordinals)) return false
            }
        }
        return true
    }

    /** BYDAY with an ordinal: within the month (MONTHLY, or YEARLY with BYMONTH) or the year. */
    private fun nthMatchesAny(date: LocalDate, ordinals: Set<Int>): Boolean {
        val withinMonth = freq == Freq.MONTHLY || (freq == Freq.YEARLY && byMonth.isNotEmpty())
        return if (withinMonth) {
            val first = (date.day - 1) / 7 + 1
            val last = (date.yearMonth.numberOfDays - date.day) / 7 + 1
            first in ordinals || -last in ordinals
        } else {
            val daysInYear = if (LocalDate(date.year, 12, 31).dayOfYear == 366) 366 else 365
            val first = (date.dayOfYear - 1) / 7 + 1
            val last = (daysInYear - date.dayOfYear) / 7 + 1
            first in ordinals || -last in ordinals
        }
    }

    /** ISO-style week numbers with [weekStart]; week 1 holds at least four days of the year. */
    private fun weekNoMatches(date: LocalDate, weekNoSet: Set<Int>): Boolean {
        val (weekYear, week) = weekOf(date)
        val weeksInYear = weeksIn(weekYear)
        return week in weekNoSet || (week - weeksInYear - 1) in weekNoSet
    }

    private fun firstWeekStart(year: Int): LocalDate {
        val jan4 = LocalDate(year, 1, 4)
        return weekStartOf(jan4)
    }

    private fun weekOf(date: LocalDate): Pair<Int, Int> {
        var year = date.year
        var first = firstWeekStart(year)
        if (date < first) {
            year -= 1
            first = firstWeekStart(year)
        } else {
            val next = firstWeekStart(year + 1)
            if (date >= next) {
                year += 1
                first = next
            }
        }
        val days = (date.toEpochDays() - first.toEpochDays()).toInt()
        return year to days / 7 + 1
    }

    private fun weeksIn(year: Int): Int =
        ((firstWeekStart(year + 1).toEpochDays() - firstWeekStart(year).toEpochDays()) / 7).toInt()
}
