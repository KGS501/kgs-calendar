package com.kgs.calendar.desktop

import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.ptr.IntByReference
import java.io.File

/**
 * The app's icon for all of its windows, also the hidden ones Java and Compose make for themselves.
 * Those come with Java's mascot, which Windows shows wherever it lists one of them, such as among the
 * programs it is waiting for while shutting down.
 */
internal object WindowsIcon {
    private val icons: Pair<WinDef.HICON?, WinDef.HICON?> by lazy {
        // Only the packaged app has its own program file; elsewhere that would be Java's.
        val program = System.getProperty("jpackage.app-path")?.takeIf { File(it).isFile }
        val large = arrayOfNulls<WinDef.HICON>(1)
        val small = arrayOfNulls<WinDef.HICON>(1)
        if (program != null) runCatching { Shell.INSTANCE.ExtractIconExW(WString(program), 0, large, small, 1) }
        large[0] to small[0]
    }

    val large: WinDef.HICON? get() = icons.first

    /** Java's own icons, as its kinds of windows came with them. */
    private val javaIcons = mutableSetOf<Long>()

    /**
     * Replaces Java's icon on each kind of window the app has so far (new windows of a kind get it too),
     * and on those hidden windows that were also given it themselves.
     */
    @Synchronized
    fun applyToAllWindows() {
        val (large, small) = icons
        if (large == null) return
        runCatching {
            val ownProcess = Kernel32.INSTANCE.GetCurrentProcessId()
            User32.INSTANCE.EnumWindows({ window, _ ->
                val process = IntByReference()
                User32.INSTANCE.GetWindowThreadProcessId(window, process)
                // Windows' own kinds (such as the input method's window) are left alone.
                if (process.value == ownProcess && className(window).startsWith("SunAwt")) {
                    replaceClassIcon(window, GCLP_HICON, large)
                    replaceClassIcon(window, GCLP_HICONSM, small ?: large)
                    replaceOwnIcon(window, ICON_BIG, large)
                    replaceOwnIcon(window, ICON_SMALL, small ?: large)
                }
                true
            }, null)
        }.onFailure { println("KGS window icons unavailable: $it") }
    }

    private fun replaceClassIcon(window: WinDef.HWND, index: Int, icon: WinDef.HICON) {
        val previous = Pointer.nativeValue(WindowClass.INSTANCE.SetClassLongPtrW(window, index, icon.pointer))
        if (previous != 0L && previous != Pointer.nativeValue(icon.pointer)) javaIcons += previous
    }

    private fun replaceOwnIcon(window: WinDef.HWND, size: Long, icon: WinDef.HICON) {
        if (send(window, WM_GETICON, size, null) in javaIcons) send(window, WM_SETICON, size, icon.pointer)
    }

    /** Never waits for a window that is busy. */
    private fun send(window: WinDef.HWND, message: Int, first: Long, second: Pointer?): Long {
        val answer = WinDef.DWORDByReference()
        User32.INSTANCE.SendMessageTimeout(
            window, message, WinDef.WPARAM(first), WinDef.LPARAM(Pointer.nativeValue(second)),
            SMTO_ABORTIFHUNG, SEND_TIMEOUT_MS, answer,
        )
        return answer.value.toLong()
    }

    private fun className(window: WinDef.HWND): String {
        val name = CharArray(64)
        return String(name, 0, User32.INSTANCE.GetClassName(window, name, name.size))
    }

    @Suppress("FunctionName")
    private interface Shell : Library {
        fun ExtractIconExW(file: WString, index: Int, large: Array<WinDef.HICON?>, small: Array<WinDef.HICON?>, count: Int): Int

        companion object {
            val INSTANCE: Shell = Native.load("shell32", Shell::class.java)
        }
    }

    @Suppress("FunctionName")
    private interface WindowClass : Library {
        fun SetClassLongPtrW(window: WinDef.HWND, index: Int, value: Pointer): Pointer?

        companion object {
            val INSTANCE: WindowClass = Native.load("user32", WindowClass::class.java)
        }
    }

    private const val GCLP_HICON = -14
    private const val GCLP_HICONSM = -34
    private const val WM_GETICON = 0x007F
    private const val WM_SETICON = 0x0080
    private const val ICON_SMALL = 0L
    private const val ICON_BIG = 1L
    private const val SMTO_ABORTIFHUNG = 2
    private const val SEND_TIMEOUT_MS = 100
}
