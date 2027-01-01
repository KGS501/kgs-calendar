package com.kgs.calendar.ui

/** About the time between two letters, so that a word typed in one go is one search. */
const val SEARCH_TYPING_DEBOUNCE_MILLIS = 120L

fun searchTypingDelayMillis(query: String): Long =
    if (query.isBlank()) 0L else SEARCH_TYPING_DEBOUNCE_MILLIS
