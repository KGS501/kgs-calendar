package com.kgs.calendar.domain.time

import com.kgs.calendar.time.*
import kotlinx.datetime.*
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import com.kgs.calendar.time.ZoneId
import com.kgs.calendar.time.DateTimeFormatter

fun Long.toDate(zoneId: ZoneId = ZoneId.systemDefault()): LocalDate =
    Instant.fromEpochMilliseconds(this).toLocalDateTime(zoneId).date

fun Long.toTimeText(zoneId: ZoneId = ZoneId.systemDefault()): String =
    Instant.ofEpochMilli(this).atZone(zoneId).toLocalTime().format(DateTimeFormatter.ofPattern("HH:mm"))

/** Date and time in [locale]'s words, with the 24-hour clock the app uses everywhere ("Dec 27, 2026, 14:35"). */
fun Long.toDateTimeText(locale: AppLocale, zoneId: ZoneId = ZoneId.systemDefault()): String =
    "${toDate(zoneId).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale))}, ${toTimeText(zoneId)}"
