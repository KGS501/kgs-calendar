package com.kgs.calendar.ui

import com.kgs.calendar.time.*
import kotlinx.datetime.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import com.kgs.calendar.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kgs.calendar.ui.res.Res
import com.kgs.calendar.domain.model.CalendarViewMode
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import com.kgs.calendar.time.ChronoUnit

data class CalendarInformationChrome(
    val yearStripItemsHaveBorders: Boolean,
    val agendaStickyHeaderAlpha: Float,
)

val calendarInformationChrome = CalendarInformationChrome(
    yearStripItemsHaveBorders = false,
    agendaStickyHeaderAlpha = 1f,
)

data class AgendaChronologyRenderingPolicy(
    val renderValuesInsideListRows: Boolean,
    val renderValuesInChronologyLayer: Boolean,
)

val agendaChronologyRenderingPolicy = AgendaChronologyRenderingPolicy(
    renderValuesInsideListRows = false,
    renderValuesInChronologyLayer = true,
)

data class MonthOverviewSelectionPlan(
    val selectedDate: LocalDate,
    val agendaScrollTargetDate: LocalDate?,
)

fun monthOverviewSelectionPlan(
    month: YearMonth,
    selectedView: CalendarViewMode,
): MonthOverviewSelectionPlan = MonthOverviewSelectionPlan(
    selectedDate = month.atDay(1),
    agendaScrollTargetDate = month.atDay(1).takeIf { selectedView == CalendarViewMode.Agenda },
)

data class AgendaChronologyPresentation(
    /** The least width of the date column; see [rememberAgendaMeasures]. */
    val eventGutterMinWidth: androidx.compose.ui.unit.Dp,
    val topHeaderHeight: androidx.compose.ui.unit.Dp,
    val dateStackHeight: androidx.compose.ui.unit.Dp,
    val datePushGap: androidx.compose.ui.unit.Dp,
    val dateLineHeightSp: Float,
    val dateHorizontalPadding: androidx.compose.ui.unit.Dp,
    val dateVerticalPadding: androidx.compose.ui.unit.Dp,
    /** From the start of the month to the year, where there is room. */
    val monthLaneWidth: androidx.compose.ui.unit.Dp,
    val informationFontSizeSp: Float,
    val weekFontSizeSp: Float,
)

val agendaChronologyPresentation = AgendaChronologyPresentation(
    eventGutterMinWidth = 38.dp,
    topHeaderHeight = 28.dp,
    dateStackHeight = 44.dp,
    datePushGap = 6.dp,
    dateLineHeightSp = 20f,
    dateHorizontalPadding = 5.dp,
    dateVerticalPadding = 2.dp,
    monthLaneWidth = 120.dp,
    informationFontSizeSp = 18f,
    weekFontSizeSp = 18f,
)

/** How much room the dates of the agenda and the search results need in this language, font and text size. */
data class AgendaMeasures(
    /** The date column beside the cards, with room beside the widest weekday. */
    val dateWidth: Dp,
    /** The widest month, year and week number. */
    val monthWidth: Dp,
    val yearWidth: Dp,
    val weekWidth: Dp,
    /** One line of the header with the month. */
    val headerLineHeight: Dp,
) {
    /** The header, and the gap for it between two months. */
    val headerHeight: Dp get() = headerLineHeight + agendaChronologyPresentation.topHeaderHeight - AgendaHeaderLineHeight
}

private val AgendaHeaderLineHeight = 22.dp

val LocalAgendaMeasures = staticCompositionLocalOf {
    AgendaMeasures(
        dateWidth = agendaChronologyPresentation.eventGutterMinWidth,
        monthWidth = 100.dp,
        yearWidth = 50.dp,
        weekWidth = 60.dp,
        headerLineHeight = AgendaHeaderLineHeight,
    )
}

@Composable
fun rememberAgendaMeasures(): AgendaMeasures {
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val density = LocalDensity.current
    val locale = LocalAppLocale.current
    val weeks = listOf(38, 44, 50).map { stringResource(Res.string.calendar_week_label, it) }
    val style = LocalTextStyle.current.copy(
        fontSize = agendaChronologyPresentation.informationFontSizeSp.sp,
        fontWeight = FontWeight.SemiBold,
    )
    return remember(measurer, density, locale, style, weeks) {
        fun widest(texts: List<String>): Dp =
            with(density) { texts.maxOf { measurer.measure(it, style, maxLines = 1).size.width }.toDp() }
        val monday = LocalDate(2026, 1, 5)
        AgendaMeasures(
            dateWidth = (widest((0L..6L).map { monday.plusDays(it).agendaWeekday(locale) }) + agendaChronologyPresentation.dateHorizontalPadding * 2)
                .coerceAtLeast(agendaChronologyPresentation.eventGutterMinWidth),
            monthWidth = widest((0L..11L).map { LocalDate(2026, 1, 1).plusMonths(it).agendaMonth(locale) }),
            yearWidth = widest(('0'..'9').map { digit -> digit.toString().repeat(4) }),
            weekWidth = widest(weeks),
            headerLineHeight = with(density) { AgendaHeaderLineHeight.value.sp.toDp() }.coerceAtLeast(AgendaHeaderLineHeight),
        )
    }
}

/** Where the month, the year and the week number stand above the cards. */
data class AgendaHeaderColumns(
    val monthWidth: Dp,
    val yearWidth: Dp,
    /** Below 1 where they don't fit side by side otherwise. */
    val textScale: Float,
)

/** On a narrow screen the gap after the month shrinks first, and only then the text; nothing is cut. */
fun agendaHeaderColumns(measures: AgendaMeasures, availableWidth: Dp, showCalendarWeeks: Boolean): AgendaHeaderColumns {
    val gap = AgendaHeaderColumnGap
    val week = if (showCalendarWeeks) measures.weekWidth else 0.dp
    val gaps = if (showCalendarWeeks) gap * 2 else gap
    val textWidth = measures.monthWidth + measures.yearWidth + week
    val free = availableWidth - gaps - textWidth
    if (free < 0.dp) {
        val scale = ((availableWidth - gaps) / textWidth).coerceAtLeast(0.1f)
        // The letters get a little less than their columns, as their widths don't shrink evenly.
        return AgendaHeaderColumns(measures.monthWidth * scale, measures.yearWidth * scale, textScale = scale * 0.98f)
    }
    val monthWidth = maxOf(agendaChronologyPresentation.monthLaneWidth, measures.monthWidth + gap)
    return AgendaHeaderColumns(minOf(monthWidth, measures.monthWidth + free), measures.yearWidth, textScale = 1f)
}

val AgendaHeaderColumnGap = 5.dp

fun LocalDate.agendaMonth(locale: AppLocale): String =
    format(DateTimeFormatter.ofPattern("MMMM", locale))

fun LocalDate.agendaWeekday(locale: AppLocale): String =
    format(DateTimeFormatter.ofPattern("EEE", locale)).replace(".", "")

fun resolvedAgendaDateStackHeight(fontScale: Float): androidx.compose.ui.unit.Dp =
    agendaChronologyPresentation.dateStackHeight +
        (
            agendaChronologyPresentation.dateLineHeightSp * 2f *
                (fontScale.coerceAtLeast(0.5f) - 1f)
            ).dp

fun resolvedAgendaDatePushDistance(fontScale: Float): androidx.compose.ui.unit.Dp =
    resolvedAgendaDateStackHeight(fontScale) + agendaChronologyPresentation.datePushGap

data class MonthCalendarWeekRow(
    val weekStart: LocalDate,
    val weekNumber: Int,
)

fun monthCalendarWeekRows(
    month: YearMonth,
    firstDayOfWeek: DayOfWeek,
): List<MonthCalendarWeekRow> {
    val firstWeekStart = month.atDay(1).startOfCalendarWeek(firstDayOfWeek)
    val coveredDays = ChronoUnit.DAYS.between(firstWeekStart, month.atEndOfMonth()).toInt() + 1
    val rowCount = ((coveredDays + 6) / 7).coerceAtLeast(5)
    return (0 until rowCount).map { row ->
        val weekStart = firstWeekStart.plusWeeks(row.toLong())
        MonthCalendarWeekRow(
            weekStart = weekStart,
            weekNumber = weekStart.calendarWeekNumber(firstDayOfWeek),
        )
    }
}

fun agendaDayGroupKey(date: LocalDate): String = date.toString()

fun agendaBoundaryKey(date: LocalDate): String = "agenda-boundary-$date"

data class AgendaVisibleHeaderItem(
    val key: Any,
    val offset: Int,
    val lazyIndex: Int,
)

data class AgendaHeaderSignal(
    val lazyIndex: Int,
    val key: Any,
    val date: LocalDate,
)

data class AgendaHeaderSignals(
    val days: List<AgendaHeaderSignal>,
    val months: List<AgendaHeaderSignal>,
    val years: List<AgendaHeaderSignal>,
    val weeks: List<AgendaHeaderSignal>,
)

data class AgendaStickyPushPlacement(
    val outgoingOffset: Int,
    val incomingOffset: Int,
)

fun agendaStickyPushPlacement(
    incomingNaturalOffset: Int,
    elementHeight: Int,
): AgendaStickyPushPlacement = AgendaStickyPushPlacement(
    outgoingOffset = minOf(0, incomingNaturalOffset - elementHeight),
    incomingOffset = incomingNaturalOffset,
)

data class AgendaStickyFieldElement(
    val key: Any,
    val date: LocalDate,
    val offset: Int,
)

data class AgendaStickyFieldViewport(
    val elements: List<AgendaStickyFieldElement>,
)

data class AgendaStickyHeaderViewport(
    val day: AgendaStickyFieldViewport,
    val month: AgendaStickyFieldViewport,
    val year: AgendaStickyFieldViewport,
    val week: AgendaStickyFieldViewport,
)

private fun agendaSignalNaturalOffset(
    signal: AgendaHeaderSignal,
    visibleItemsByKey: Map<Any, AgendaVisibleHeaderItem>,
    firstVisibleItemIndex: Int,
    viewportStartOffset: Int,
    contentTopInset: Int,
): Int {
    val visibleOffset = visibleItemsByKey[signal.key]?.offset
    return when {
        visibleOffset != null -> agendaOverlayNaturalOffset(
            lazyItemOffset = visibleOffset,
            viewportStartOffset = viewportStartOffset,
            contentTopInset = contentTopInset,
        )
        signal.lazyIndex < firstVisibleItemIndex -> Int.MIN_VALUE
        else -> Int.MAX_VALUE
    }
}

fun agendaOverlayNaturalOffset(
    lazyItemOffset: Int,
    viewportStartOffset: Int,
    contentTopInset: Int,
): Int = lazyItemOffset - viewportStartOffset + contentTopInset

private fun agendaStickyFieldViewport(
    signals: List<AgendaHeaderSignal>,
    visibleItemsByKey: Map<Any, AgendaVisibleHeaderItem>,
    firstVisibleItemIndex: Int,
    lastVisibleItemIndex: Int,
    viewportStartOffset: Int,
    contentTopInset: Int,
    elementHeight: Int,
    pinInset: Int = 0,
): AgendaStickyFieldViewport {
    if (signals.isEmpty()) {
        return AgendaStickyFieldViewport(emptyList())
    }
    // The date sits beside the month band. Pin it as its first card reaches the
    // bottom of that band, then blend back to the row position over one date stack.
    fun offsetOf(signal: AgendaHeaderSignal): Int {
        val y = agendaSignalNaturalOffset(
            signal, visibleItemsByKey, firstVisibleItemIndex, viewportStartOffset, contentTopInset,
        )
        if (pinInset == 0 || y >= pinInset + elementHeight) return y
        if (y <= pinInset) return 0
        return y - pinInset * (pinInset + elementHeight - y) / elementHeight
    }
    var low = 0
    var high = signals.size
    while (low < high) {
        val middle = (low + high) ushr 1
        if (signals[middle].lazyIndex < firstVisibleItemIndex) {
            low = middle + 1
        } else {
            high = middle
        }
    }
    val firstVisibleSignalIndex = low
    var crossedIndex = firstVisibleSignalIndex - 1
    var visibleSignalEndExclusive = firstVisibleSignalIndex
    while (
        visibleSignalEndExclusive < signals.size &&
        signals[visibleSignalEndExclusive].lazyIndex <= lastVisibleItemIndex
    ) {
        val signal = signals[visibleSignalEndExclusive]
        if (offsetOf(signal) <= 0) {
            crossedIndex = visibleSignalEndExclusive
        }
        visibleSignalEndExclusive++
    }
    return AgendaStickyFieldViewport(
        elements = buildList {
            if (crossedIndex >= 0) {
                val current = signals[crossedIndex]
                val incomingOffset = signals.getOrNull(crossedIndex + 1)?.let(::offsetOf) ?: Int.MAX_VALUE
                add(
                    AgendaStickyFieldElement(
                        key = current.key,
                        date = current.date,
                        offset = agendaStickyPushPlacement(
                            incomingNaturalOffset = incomingOffset,
                            elementHeight = elementHeight,
                        ).outgoingOffset,
                    ),
                )
            }
            val firstNaturalIndex = maxOf(crossedIndex + 1, firstVisibleSignalIndex)
            for (index in firstNaturalIndex until visibleSignalEndExclusive) {
                val signal = signals[index]
                if (signal.key !in visibleItemsByKey) continue
                add(
                    AgendaStickyFieldElement(
                        key = signal.key,
                        date = signal.date,
                        offset = offsetOf(signal),
                    ),
                )
            }
        },
    )
}

fun agendaStickyHeaderViewport(
    signals: AgendaHeaderSignals,
    visibleItems: List<AgendaVisibleHeaderItem>,
    firstVisibleItemIndex: Int,
    viewportStartOffset: Int = 0,
    informationContentTopInset: Int,
    dayElementHeight: Int,
    informationElementHeight: Int,
    dayPinInset: Int = 0,
): AgendaStickyHeaderViewport {
    val visibleItemsByKey = visibleItems.associateBy(AgendaVisibleHeaderItem::key)
    val lastVisibleItemIndex = visibleItems.maxOfOrNull(AgendaVisibleHeaderItem::lazyIndex)
        ?: firstVisibleItemIndex
    return AgendaStickyHeaderViewport(
        day = agendaStickyFieldViewport(
            signals = signals.days,
            visibleItemsByKey = visibleItemsByKey,
            firstVisibleItemIndex = firstVisibleItemIndex,
            lastVisibleItemIndex = lastVisibleItemIndex,
            viewportStartOffset = viewportStartOffset,
            contentTopInset = 0,
            elementHeight = dayElementHeight,
            pinInset = dayPinInset,
        ),
        month = agendaStickyFieldViewport(
            signals = signals.months,
            visibleItemsByKey = visibleItemsByKey,
            firstVisibleItemIndex = firstVisibleItemIndex,
            lastVisibleItemIndex = lastVisibleItemIndex,
            viewportStartOffset = viewportStartOffset,
            contentTopInset = informationContentTopInset,
            elementHeight = informationElementHeight,
        ),
        year = agendaStickyFieldViewport(
            signals = signals.years,
            visibleItemsByKey = visibleItemsByKey,
            firstVisibleItemIndex = firstVisibleItemIndex,
            lastVisibleItemIndex = lastVisibleItemIndex,
            viewportStartOffset = viewportStartOffset,
            contentTopInset = informationContentTopInset,
            elementHeight = informationElementHeight,
        ),
        week = agendaStickyFieldViewport(
            signals = signals.weeks,
            visibleItemsByKey = visibleItemsByKey,
            firstVisibleItemIndex = firstVisibleItemIndex,
            lastVisibleItemIndex = lastVisibleItemIndex,
            viewportStartOffset = viewportStartOffset,
            contentTopInset = informationContentTopInset,
            elementHeight = informationElementHeight,
        ),
    )
}

data class AgendaBoundaryChanges(
    val monthChanged: Boolean,
    val yearChanged: Boolean,
    val weekChanged: Boolean,
) {
    val hasAnyChange: Boolean
        get() = monthChanged || yearChanged || weekChanged

    fun hasVisibleChange(showCalendarWeeks: Boolean): Boolean =
        monthChanged || yearChanged || (showCalendarWeeks && weekChanged)
}

fun agendaBoundaryChanges(
    previousDate: LocalDate?,
    date: LocalDate,
    firstDayOfWeek: DayOfWeek,
): AgendaBoundaryChanges = AgendaBoundaryChanges(
    monthChanged = previousDate == null || YearMonth.from(previousDate) != YearMonth.from(date),
    yearChanged = previousDate == null || previousDate.year != date.year,
    weekChanged = previousDate == null ||
        previousDate.startOfCalendarWeek(firstDayOfWeek) != date.startOfCalendarWeek(firstDayOfWeek),
)

@Composable
fun CalendarWeekNumberPill(
    weekNumber: Int,
    modifier: Modifier = Modifier,
    muted: Boolean = false,
    backgroundColor: Color = MaterialTheme.colorScheme.surfaceVariant,
) {
    Box(
        modifier = modifier
            .width(30.dp)
            .height(22.dp)
            .alpha(if (muted) 0.58f else 1f)
            .clip(RoundedCornerShape(11.dp))
            .background(backgroundColor),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = weekNumber.toString(),
            color = WarmInk,
            fontSize = 11.sp,
            lineHeight = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
fun CalendarWeekLabelSpacer(
    weekNumber: Int,
    modifier: Modifier = Modifier,
) {
    Text(
        text = stringResource(Res.string.calendar_week_label, weekNumber),
        modifier = modifier,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 14.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
    )
}
