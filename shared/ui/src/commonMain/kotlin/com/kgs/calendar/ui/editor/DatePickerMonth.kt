package com.kgs.calendar.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerFormatter
import androidx.compose.material3.DatePickerState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kgs.calendar.time.*
import com.kgs.calendar.ui.desktop.shortLabel
import com.kgs.calendar.ui.desktop.weekdaysFrom
import com.kgs.calendar.ui.res.Res
import com.kgs.calendar.ui.res.stringResource
import com.kgs.calendar.ui.time.LocalCalendarTimeSnapshot
import kotlinx.coroutines.launch
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.time.Instant

/**
 * The day the app's weeks start on, for dialogs that are far from the calendar's state. Not static: the
 * whole app lies under it and would be composed anew at a change.
 */
internal val LocalFirstDayOfWeek = compositionLocalOf { DayOfWeek.MONDAY }

/**
 * The date picker's months to page through and its list of years, looking like Material's. That one starts its
 * weeks as the system's region does and can't be told otherwise; these start them on [firstDayOfWeek].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DatePickerMonths(state: DatePickerState, formatter: DatePickerFormatter, firstDayOfWeek: DayOfWeek) {
    val colors = DatePickerDefaults.colors()
    val years = state.yearRange
    val firstMonth = YearMonth(years.first, 1)
    fun page(month: YearMonth) = (month.year - years.first) * 12 + month.monthValue - 1
    val pager = rememberPagerState(initialPage = page(YearMonth.from(state.displayedMonthMillis.utcDate()))) { years.count() * 12 }
    val month = firstMonth.plusMonths(pager.currentPage)
    // The typed date and this one share the state, so it has to know which month is in view.
    LaunchedEffect(month) { state.displayedMonthMillis = month.atDay(1).utcMillis() }
    val scope = rememberCoroutineScope()
    var choosingYear by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        Row(Modifier.fillMaxWidth().height(MonthBarHeight), verticalAlignment = Alignment.CenterVertically) {
            val chooseYear = stringResource(Res.string.date_picker_choose_year)
            Box(Modifier.weight(1f)) {
                TextButton(onClick = { choosingYear = !choosingYear }) {
                    val turn by animateFloatAsState(if (choosingYear) 180f else 0f, label = "datePickerYearArrow")
                    Text(
                        formatter.formatMonthYear(month.atDay(1).utcMillis(), state.locale).orEmpty(),
                        color = colors.navigationContentColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Icon(Icons.Default.ArrowDropDown, chooseYear, Modifier.rotate(turn), tint = colors.navigationContentColor)
                }
            }
            if (!choosingYear) {
                IconButton(
                    onClick = { scope.launch { pager.animateScrollToPage(pager.targetPage - 1) } },
                    enabled = pager.canScrollBackward,
                ) {
                    Icon(Icons.Default.ChevronLeft, stringResource(Res.string.date_picker_previous_month), tint = colors.navigationContentColor)
                }
                IconButton(
                    onClick = { scope.launch { pager.animateScrollToPage(pager.targetPage + 1) } },
                    enabled = pager.canScrollForward,
                ) {
                    Icon(Icons.Default.ChevronRight, stringResource(Res.string.date_picker_next_month), tint = colors.navigationContentColor)
                }
            }
        }
        if (choosingYear) {
            Years(
                years = years,
                shown = month.year,
                onYear = { year ->
                    choosingYear = false
                    scope.launch { pager.scrollToPage(page(YearMonth(year, month.monthValue))) }
                },
            )
        } else {
            Weekdays(firstDayOfWeek, colors.weekdayContentColor)
            HorizontalPager(pager, Modifier.fillMaxWidth().height(DayCellHeight * 6)) { page ->
                Month(firstMonth.plusMonths(page), firstDayOfWeek, state, formatter)
            }
        }
    }
}

@Composable
private fun Weekdays(firstDayOfWeek: DayOfWeek, color: Color) {
    val locale = LocalAppLocale.current
    Row(Modifier.fillMaxWidth().height(DayCellHeight), verticalAlignment = Alignment.CenterVertically) {
        weekdaysFrom(firstDayOfWeek).forEach { day ->
            val name = day.getDisplayName(TextStyle.FULL_STANDALONE, locale)
            Box(Modifier.weight(1f).clearAndSetSemantics { contentDescription = name }, contentAlignment = Alignment.Center) {
                Text(day.shortLabel(locale, narrow = true), color = color, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Month(month: YearMonth, firstDayOfWeek: DayOfWeek, state: DatePickerState, formatter: DatePickerFormatter) {
    val today = LocalCalendarTimeSnapshot.current.today
    val selected = state.selectedDateMillis?.utcDate()
    val todayLabel = stringResource(Res.string.today)
    val start = month.atDay(1).with(TemporalAdjusters.previousOrSame(firstDayOfWeek))
    Column(Modifier.fillMaxWidth()) {
        for (week in 0 until 6) Row(Modifier.fillMaxWidth()) {
            for (day in 0 until 7) {
                val date = start.plusDays(week * 7L + day)
                Box(Modifier.weight(1f).height(DayCellHeight), contentAlignment = Alignment.Center) {
                    if (YearMonth.from(date) == month) {
                        val name = remember(date, formatter) {
                            formatter.formatDate(date.utcMillis(), state.locale, forContentDescription = true).orEmpty()
                        }
                        Choice(
                            text = date.dayOfMonth.toString(),
                            description = if (date == today) "$todayLabel, $name" else name,
                            selected = date == selected,
                            current = date == today,
                            onClick = { state.selectedDateMillis = date.utcMillis() },
                            modifier = Modifier.size(40.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Years(years: IntRange, shown: Int, onYear: (Int) -> Unit) {
    val currentYear = LocalCalendarTimeSnapshot.current.today.year
    // The year in view starts out in the middle.
    val grid = rememberLazyGridState(initialFirstVisibleItemIndex = (shown - years.first - 6).coerceAtLeast(0) / 3 * 3)
    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        state = grid,
        modifier = Modifier.fillMaxWidth().height(DayCellHeight * 7),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        items(years.toList(), key = { it }) { year ->
            Box(contentAlignment = Alignment.Center) {
                Choice(
                    text = year.toString(),
                    description = year.toString(),
                    selected = year == shown,
                    current = year == currentYear,
                    onClick = { onYear(year) },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(40.dp),
                )
            }
        }
    }
}

/** A day or a year: filled when it is chosen, outlined when it is the present one. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Choice(text: String, description: String, selected: Boolean, current: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = DatePickerDefaults.colors()
    Box(
        modifier
            .clip(CircleShape)
            .then(if (selected) Modifier.background(colors.selectedDayContainerColor) else Modifier)
            .then(if (current && !selected) Modifier.border(1.dp, colors.todayDateBorderColor, CircleShape) else Modifier)
            .selectable(selected = selected, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = when {
                selected -> colors.selectedDayContentColor
                current -> colors.todayContentColor
                else -> colors.dayContentColor
            },
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
            modifier = Modifier.clearAndSetSemantics { contentDescription = description },
        )
    }
}

private val MonthBarHeight = 56.dp
private val DayCellHeight = 48.dp

private fun Long.utcDate(): LocalDate = Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()

private fun LocalDate.utcMillis(): Long = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
