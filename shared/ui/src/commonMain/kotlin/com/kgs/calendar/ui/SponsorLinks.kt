package com.kgs.calendar.ui

import com.kgs.calendar.data.settings.SettingsStore
import com.kgs.calendar.ui.platform.PlatformContext
import com.kgs.calendar.ui.platform.tryOpenUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

const val SponsorProjectUrl = "https://github.com/sponsors/KGS501"

/** Settings and the seasonal sheet share one local record of successful browser launches. */
class SponsorLinks(private val scope: CoroutineScope, private val settings: SettingsStore) {
    val opened = settings.sponsorsOpened
    private val lock = Mutex()
    private var openedThisSession = false

    fun open(context: PlatformContext, onlyIfNew: Boolean) = scope.launch {
        // Keep the check, launch and write in order even if the user immediately comes back.
        lock.withLock {
            try {
                if (onlyIfNew && (openedThisSession || opened.first())) return@withLock
                if (context.tryOpenUrl(SponsorProjectUrl)) {
                    openedThisSession = true
                    settings.markSponsorsOpened()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // A failed preference read must never trigger an unsolicited browser launch.
            }
        }
    }
}
