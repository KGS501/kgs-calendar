package com.kgs.calendar.widget.model

internal suspend fun <T> preparedWidgetValue(
    prepared: T?,
    load: suspend () -> T,
): T = prepared ?: load()
