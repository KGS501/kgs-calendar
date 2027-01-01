package com.kgs.calendar.desktop

import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.platform.win32.WinUser
import java.awt.Window
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.LockSupport
import kotlin.concurrent.thread
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Tells when the monitor that shows [window] starts on a new picture. It follows the window to other
 * monitors, and only runs while it is asked.
 */
internal class RefreshClock(private val window: Window) : AutoCloseable {
    /** When the monitor last started on a picture, in [System.nanoTime]. */
    @Volatile private var lastRefresh = System.nanoTime() - LongAgo

    /** False while the monitor doesn't tell, e.g. because it is off. */
    @Volatile private var ticking = true
    @Volatile private var neededAt = System.nanoTime()
    @Volatile private var windowHandle: WinDef.HWND? = null
    @Volatile private var closed = false

    /** True from before the runner goes to sleep until it is awake again. */
    @Volatile private var resting = false

    /** Completed by the next refresh. */
    private val nextRefresh = AtomicReference(CompletableDeferred<Unit>())

    private val runner = thread(name = "kgs-refresh-clock", isDaemon = true, priority = Thread.MAX_PRIORITY, block = ::run)

    /** Called before each frame, on the window's thread. */
    fun keepRunning() {
        if (windowHandle == null && window.isDisplayable) windowHandle = WinDef.HWND(Native.getWindowPointer(window))
        neededAt = System.nanoTime()
        if (resting) LockSupport.unpark(runner)
    }

    private fun isNeeded() = windowHandle != null && System.nanoTime() - neededAt <= KeepRunningNanos

    /** How long ago the monitor started on the picture it shows; zero if that isn't known. */
    fun sinceRefresh(): Long = (System.nanoTime() - lastRefresh).takeIf { it in 0..KnownForNanos } ?: 0L

    /**
     * Returns once the monitor has started on another picture after [start]: at once, if it already has.
     * While it doesn't tell (it is off, the lid is closed, a remote desktop), that is taken to happen 60 times a second,
     * or animations would draw as many frames as they can, for nobody.
     */
    suspend fun awaitRefreshAfter(start: Long) {
        val refresh = nextRefresh.get()
        if (ticking) {
            if (lastRefresh > start) return
            if (withTimeoutOrNull(LongestWaitMs) { refresh.await() } == null) ticking = false
        } else {
            val left = UntoldRefreshNanos - (System.nanoTime() - start)
            if (left > 0) delay(left / 1_000_000)
        }
    }

    override fun close() {
        closed = true
        LockSupport.unpark(runner)
    }

    private fun run() {
        var monitor: Monitor? = null
        var checkedAt = 0L
        try {
            while (!closed) {
                if (!isNeeded()) {
                    resting = true
                    // Asked again: a frame that came just before this wouldn't have woken it.
                    if (!isNeeded() && !closed) LockSupport.parkNanos(this, RestNanos)
                    resting = false
                    continue
                }
                val now = System.nanoTime()
                if (monitor == null || now - checkedAt > CheckMonitorNanos) {
                    checkedAt = now
                    val shownOn = User32.INSTANCE.MonitorFromWindow(windowHandle, WinUser.MONITOR_DEFAULTTONEAREST)
                    if (shownOn != monitor?.handle) {
                        monitor?.close()
                        monitor = Monitor.open(shownOn)
                    }
                }
                if (monitor?.awaitRefresh() == true) {
                    lastRefresh = System.nanoTime()
                    ticking = true
                } else {
                    // The display may have been changed, or the graphics driver restarted.
                    ticking = false
                    monitor?.close()
                    monitor = null
                }
                nextRefresh.getAndSet(CompletableDeferred()).complete(Unit)
                if (!ticking) LockSupport.parkNanos(this, RetryNanos)
            }
        } catch (failure: Throwable) {
            println("KGS refresh clock stopped: $failure")
        } finally {
            ticking = false
            closed = true
            nextRefresh.get().complete(Unit)
            monitor?.close()
        }
    }

    /** A monitor, as the graphics kernel knows it. */
    private class Monitor(val handle: WinUser.HMONITOR, private val adapter: Int, source: Int) {
        // D3DKMT_WAITFORVERTICALBLANKEVENT: hAdapter, hDevice, VidPnSourceId.
        private val wait = Memory(12).apply {
            setInt(0, adapter)
            setInt(4, 0)
            setInt(8, source)
        }

        fun awaitRefresh(): Boolean = api.D3DKMTWaitForVerticalBlankEvent(wait) == 0

        fun close() {
            api.D3DKMTCloseAdapter(Memory(4).apply { setInt(0, adapter) })
        }

        companion object {
            fun open(handle: WinUser.HMONITOR): Monitor? {
                val info = WinUser.MONITORINFOEX()
                if (!User32.INSTANCE.GetMonitorInfo(handle, info).booleanValue()) return null
                val name = Native.toString(info.szDevice)
                val context = api.CreateDCW(WString(name), WString(name), null, null) ?: return null
                try {
                    // D3DKMT_OPENADAPTERFROMHDC: hDc, hAdapter, AdapterLuid, VidPnSourceId.
                    val opened = Memory(24)
                    opened.clear()
                    opened.setPointer(0, context)
                    if (api.D3DKMTOpenAdapterFromHdc(opened) != 0) return null
                    return Monitor(handle, adapter = opened.getInt(8), source = opened.getInt(20))
                } finally {
                    api.DeleteDC(context)
                }
            }
        }
    }

    @Suppress("FunctionName")
    private interface Gdi : Library {
        fun CreateDCW(driver: WString, device: WString, port: WString?, mode: Pointer?): Pointer?
        fun DeleteDC(context: Pointer): Boolean
        fun D3DKMTOpenAdapterFromHdc(arguments: Pointer): Int
        fun D3DKMTWaitForVerticalBlankEvent(arguments: Pointer): Int
        fun D3DKMTCloseAdapter(arguments: Pointer): Int
    }

    companion object {
        val isAvailable: Boolean get() = System.getProperty("os.name").startsWith("Windows")

        private val api: Gdi by lazy { Native.load("gdi32", Gdi::class.java) }

        /** More than the slowest monitors take for a picture (24 a second). */
        private const val LongestWaitMs = 50L
        private const val UntoldRefreshNanos = 16_700_000L
        private const val KnownForNanos = 50_000_000L
        private const val KeepRunningNanos = 500_000_000L
        private const val CheckMonitorNanos = 250_000_000L
        private const val RestNanos = 10_000_000_000L
        private const val RetryNanos = 2_000_000_000L
        private const val LongAgo = 3_600_000_000_000L
    }
}
