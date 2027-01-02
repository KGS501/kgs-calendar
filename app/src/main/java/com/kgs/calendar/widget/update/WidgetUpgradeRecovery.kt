package com.kgs.calendar.widget.update

import android.content.Context
import android.os.Build
import android.util.Log
import androidx.core.content.pm.PackageInfoCompat
import com.kgs.calendar.widget.KgsWidgetKind
import com.kgs.calendar.widget.TAG
import com.kgs.calendar.widget.WidgetDependencies
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Pushes one forced render of every installed widget per installed build.
 *
 * Android asks providers for new RemoteViews after an app update, but some launchers keep the
 * previous build's views, or drop them without asking again. The widget then stays empty until
 * it is placed again. RemoteViewsCompatService (Android 11 and older) also discards its stored
 * list rows whenever the app version or the Android build changes. Neither case may depend on
 * the system broadcast arriving.
 */
internal class WidgetUpgradeRecovery(private val widgets: WidgetDependencies) {
    private val context = widgets.appContext
    private val prefs by lazy { context.getSharedPreferences("widget_refresh", Context.MODE_PRIVATE) }
    private val lock = Mutex()

    /** Returns true when a render was needed. A failed render keeps the stamp, so the next start tries again. */
    suspend fun renderIfBuildChanged(): Boolean = lock.withLock {
        val stamp = buildStamp() ?: return@withLock false
        if (prefs.getString(KEY_RENDERED_BUILD, null) == stamp) return@withLock false
        val scheduler = widgets.scheduler
        KgsWidgetKind.entries.forEach(scheduler::presenceChanged)
        if (KgsWidgetKind.entries.none(scheduler::installed)) {
            prefs.edit().putString(KEY_RENDERED_BUILD, stamp).apply()
            return@withLock false
        }
        val success = try {
            widgets.state.versions.invalidate(allWidgetKinds)
            // Configuration forces a full RemoteViews publish even when the content is unchanged.
            scheduler.updateAllAndAwait(WidgetUpdateCause.Configuration)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.w(TAG, "Widget render after app update failed", error)
            false
        }
        if (success) {
            prefs.edit().putString(KEY_RENDERED_BUILD, stamp).apply()
        } else {
            // A newer change superseded part of the pass. The regular publisher renders it,
            // and the unchanged stamp forces another full pass on the next process start.
            scheduler.refresh.retry()
        }
        true
    }

    private fun buildStamp(): String? = try {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        // lastUpdateTime also covers reinstalling the same version code.
        "${PackageInfoCompat.getLongVersionCode(info)}:${info.lastUpdateTime}:${Build.VERSION.SDK_INT}:${Build.VERSION.INCREMENTAL}"
    } catch (error: Exception) {
        Log.w(TAG, "Cannot read the installed app version for widget recovery", error)
        null
    }

    private companion object {
        const val KEY_RENDERED_BUILD = "rendered_build"
    }
}
