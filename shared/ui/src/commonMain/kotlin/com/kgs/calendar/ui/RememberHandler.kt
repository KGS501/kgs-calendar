package com.kgs.calendar.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState

/**
 * Always calls the latest [handler], but stays the same itself. A handler that goes by the state of the app is a new
 * one with every change of it, and everything that gets it would be composed anew.
 */
@Composable
internal fun <T> rememberHandler(handler: (T) -> Unit): (T) -> Unit {
    val current by rememberUpdatedState(handler)
    return remember { { value -> current(value) } }
}
