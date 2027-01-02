package com.kgs.calendar.desktop

import com.kgs.calendar.ui.platform.WindowsPackage
import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.Tlhelp32
import com.sun.jna.platform.win32.WinBase
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.platform.win32.WinNT
import com.sun.jna.ptr.IntByReference
import java.io.File
import java.util.Base64
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Makes way for an update, or for uninstalling. Windows' installer can't replace or remove the app's
 * files while it runs, and it doesn't manage to close it (an app in the notification area has no
 * window to ask). So the app watches for Windows Installer working on KGS Calendar itself, a package
 * of it or (as Settings > Apps does) its installed product: then it quits ([onUpdate]) and starts again
 * once the installer is done (or was cancelled), in its new version; not after uninstalling.
 *
 * A package is told by the upgrade code inside it, not by its name: a download can be called anything
 * (GitHub turns the spaces into dots), and if the app stays open the update fails on its locked files.
 */
object UpdateWatcher {
    @Volatile private var started = false

    fun start(onUpdate: () -> Unit) {
        // The Store updates its package itself, and the app's files aren't in the way there.
        if (started || !System.getProperty("os.name").orEmpty().startsWith("Windows") || WindowsPackage.isStoreApp) return
        started = true
        thread(name = "kgs-update-watch", isDaemon = true) {
            while (true) {
                Thread.sleep(POLL_MS)
                val installer = runCatching { findInstaller() }.getOrNull() ?: continue
                restartAfter(installer)
                onUpdate()
                return@thread
            }
        }
    }

    /** A Windows Installer process (msiexec) working on KGS Calendar, if there is one. */
    private fun findInstaller(): ProcessHandle? {
        val systemRoot = System.getenv("SystemRoot")?.takeIf { it.isNotBlank() } ?: return null
        val installers = processesNamed("msiexec.exe")
            .filter { isSystemMsiExec(it.info().command().orElse(""), systemRoot) }
        if (installers.isEmpty()) return null
        val products = installedProducts()
        return installers.firstOrNull { process ->
            val commandLine = commandLine(process.pid()) ?: return@firstOrNull false
            products.any { commandLine.contains(it, ignoreCase = true) } ||
                PackagePath.findAll(commandLine).any { isOurPackage(it.groupValues[1] + it.groupValues[2]) }
        }
    }

    /**
     * The processes whose file has this name, wherever it is. This is repeated as long as the app runs, and a
     * list with the names in it takes a fraction of the time that asking each process for its path does.
     */
    private fun processesNamed(name: String): List<ProcessHandle> {
        val snapshot = Kernel32.INSTANCE.CreateToolhelp32Snapshot(Tlhelp32.TH32CS_SNAPPROCESS, WinDef.DWORD(0))
        if (snapshot == WinBase.INVALID_HANDLE_VALUE) return emptyList()
        try {
            val entry = Tlhelp32.PROCESSENTRY32.ByReference()
            return buildList {
                var found = Kernel32.INSTANCE.Process32First(snapshot, entry)
                while (found) {
                    if (Native.toString(entry.szExeFile).equals(name, ignoreCase = true)) {
                        ProcessHandle.of(entry.th32ProcessID.toLong()).ifPresent(::add)
                    }
                    found = Kernel32.INSTANCE.Process32Next(snapshot, entry)
                }
            }
        } finally {
            Kernel32.INSTANCE.CloseHandle(snapshot)
        }
    }

    /** True only when [command] resolves to `%SystemRoot%\System32\msiexec.exe` or `%SystemRoot%\SysWOW64\msiexec.exe`. */
    internal fun isSystemMsiExec(command: String, systemRoot: String): Boolean {
        val normalizedCommand = normalizeWindowsPath(command) ?: return false
        val normalizedRoot = normalizeWindowsPath(systemRoot.trim())?.trimEnd('\\') ?: return false
        return normalizedCommand == "$normalizedRoot\\system32\\msiexec.exe" ||
            normalizedCommand == "$normalizedRoot\\syswow64\\msiexec.exe"
    }

    /**
     * Rejects UNC (`\\...`, `//...`), NT/device namespace (`\??\`, `\\?\`), URL (`http://`, `https://`,
     * `file://`, `smb://`), and alternate data stream paths so inspecting another process's command line
     * cannot trigger outbound SMB/HTTP connections via `MsiOpenDatabaseW`.
     */
    internal fun isSafeLocalMsiPath(path: String): Boolean {
        val trimmed = path.trim()
        if (trimmed.isEmpty() || trimmed.any { it.isISOControl() }) return false
        if (!trimmed.endsWith(".msi", ignoreCase = true)) return false
        if (trimmed.startsWith("\\") || trimmed.startsWith("/")) return false
        if ("://" in trimmed) return false
        val hasDrivePrefix = trimmed.length >= 3 &&
            trimmed[0].isLetter() &&
            trimmed[1] == ':' &&
            (trimmed[2] == '\\' || trimmed[2] == '/')
        if (hasDrivePrefix) {
            return trimmed.indexOf(':', startIndex = 2) == -1
        }
        return ':' !in trimmed
    }

    /**
     * Builds the PowerShell waiter script that restarts [appPath] after [installerPid] exits.
     * [appPath] is passed via UTF-8 Base64 so ASCII quotes, Unicode smart quotes, `$`, backticks,
     * and spaces cannot break out of PowerShell string delimiters.
     */
    internal fun buildRestartWaiterScript(installerPid: Long, appPath: String): String {
        val appBase64 = Base64.getEncoder().encodeToString(appPath.toByteArray(Charsets.UTF_8))
        return "\$app = [System.Text.Encoding]::UTF8.GetString([System.Convert]::FromBase64String('$appBase64')); " +
            "Wait-Process -Id $installerPid -ErrorAction SilentlyContinue; " +
            "Start-Sleep -Seconds 2; " +
            "if (Test-Path -LiteralPath \$app) { Start-Process -FilePath \$app }"
    }

    internal fun buildWmiLaunchScript(powerShellPath: String, encodedWaiterCommand: String): String {
        val powerShellBase64 = Base64.getEncoder().encodeToString(powerShellPath.toByteArray(Charsets.UTF_8))
        return "\$ps = [System.Text.Encoding]::UTF8.GetString([System.Convert]::FromBase64String('$powerShellBase64')); " +
            "\$cmd = '\"{0}\" -NoProfile -NonInteractive -WindowStyle Hidden -EncodedCommand {1}' -f \$ps, '$encodedWaiterCommand'; " +
            "Invoke-CimMethod -ClassName Win32_Process -MethodName Create -Arguments @{ CommandLine = \$cmd } | Out-Null"
    }

    internal fun resolvePowerShellExecutable(systemRoot: String? = System.getenv("SystemRoot")): File? {
        val root = systemRoot?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return File(root, "System32/WindowsPowerShell/v1.0/powershell.exe").takeIf { it.isFile }
    }

    private fun normalizeWindowsPath(raw: String): String? {
        if (raw.isEmpty() || raw.any { it.isISOControl() }) return null
        val unified = raw.replace('/', '\\')
        if (unified.startsWith("\\\\")) return null
        if (unified.length < 3 || !unified[0].isLetter() || unified[1] != ':' || unified[2] != '\\') return null
        val drive = unified.substring(0, 2).lowercase(Locale.ROOT)
        val segments = ArrayDeque<String>()
        for (segment in unified.substring(3).split('\\')) {
            when (segment) {
                "", "." -> continue
                ".." -> {
                    if (segments.isEmpty()) return null
                    segments.removeLast()
                }
                else -> segments.addLast(segment.lowercase(Locale.ROOT))
            }
        }
        return buildString {
            append(drive)
            append('\\')
            append(segments.joinToString("\\"))
        }
    }

    /** Going by the name only where the package can't be read, such as a path relative to the installer. */
    private fun isOurPackage(path: String): Boolean {
        val trimmed = path.trim()
        if (!isSafeLocalMsiPath(trimmed)) return false
        return runCatching { upgradeCodeOf(trimmed) }.getOrNull()?.equals(UPGRADE_CODE, ignoreCase = true)
            ?: trimmed.contains("kgs calendar", ignoreCase = true)
    }

    /** The upgrade code in the package at [path], or null if it can't be read. */
    private fun upgradeCodeOf(path: String): String? {
        val database = IntByReference()
        if (Msi.INSTANCE.MsiOpenDatabaseW(WString(path), null, database) != 0) return null
        val view = IntByReference()
        val record = IntByReference()
        try {
            if (Msi.INSTANCE.MsiDatabaseOpenViewW(database.value, WString(UPGRADE_CODE_QUERY), view) != 0) return null
            if (Msi.INSTANCE.MsiViewExecute(view.value, 0) != 0 || Msi.INSTANCE.MsiViewFetch(view.value, record) != 0) return null
            val value = CharArray(GUID_LENGTH + 1)
            val length = IntByReference(value.size)
            if (Msi.INSTANCE.MsiRecordGetStringW(record.value, 1, value, length) != 0) return null
            return String(value, 0, length.value)
        } finally {
            listOf(record.value, view.value, database.value).filter { it != 0 }.forEach(Msi.INSTANCE::MsiCloseHandle)
        }
    }

    /** The product codes (lower case, in braces) of the installed KGS Calendar, from its fixed upgrade code. */
    private fun installedProducts(): List<String> = runCatching {
        buildList {
            var index = 0
            while (true) {
                val code = CharArray(39)
                if (Msi.INSTANCE.MsiEnumRelatedProductsW(WString(UPGRADE_CODE), 0, index++, code) != 0) break
                add(String(code, 0, 38).lowercase())
            }
        }
    }.getOrDefault(emptyList())

    /**
     * Starts the app again once [installer] has ended. The app runs inside its launcher's job, which
     * ends every process started from it when the app quits; Windows' own process service (WMI)
     * starts the waiting helper outside of it. Returns once the helper runs.
     */
    private fun restartAfter(installer: ProcessHandle) {
        val app = System.getProperty("jpackage.app-path")?.takeIf { File(it).isFile } ?: return
        val powerShell = resolvePowerShellExecutable()?.absolutePath ?: return
        val waiter = buildRestartWaiterScript(installer.pid(), app)
        val encodedWaiter = Base64.getEncoder().encodeToString(waiter.toByteArray(Charsets.UTF_16LE))
        val launch = buildWmiLaunchScript(powerShell, encodedWaiter)
        val encodedLaunch = Base64.getEncoder().encodeToString(launch.toByteArray(Charsets.UTF_16LE))
        runCatching {
            ProcessBuilder(powerShell, "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden", "-EncodedCommand", encodedLaunch)
                .redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .start()
                .waitFor(HELPER_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        }
    }

    /** The command line of another process of this user (Windows 8.1 and later), or null. */
    private fun commandLine(pid: Long): String? {
        val handle = Kernel32.INSTANCE.OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, false, pid.toInt()) ?: return null
        try {
            val buffer = Memory(BUFFER_SIZE.toLong())
            val needed = IntByReference()
            if (NtDll.INSTANCE.NtQueryInformationProcess(handle, PROCESS_COMMAND_LINE_INFORMATION, buffer, BUFFER_SIZE, needed) != 0) return null
            // A UNICODE_STRING: its length in bytes, then (aligned) the pointer to the characters.
            val length = buffer.getShort(0).toInt() and 0xFFFF
            val characters = buffer.getPointer(Native.POINTER_SIZE.toLong()) ?: return null
            return String(characters.getCharArray(0, length / 2))
        } finally {
            Kernel32.INSTANCE.CloseHandle(handle)
        }
    }

    @Suppress("FunctionName")
    private interface Msi : Library {
        fun MsiEnumRelatedProductsW(upgradeCode: WString, reserved: Int, index: Int, productCode: CharArray): Int

        fun MsiOpenDatabaseW(path: WString, persist: Pointer?, database: IntByReference): Int

        fun MsiDatabaseOpenViewW(database: Int, query: WString, view: IntByReference): Int

        fun MsiViewExecute(view: Int, record: Int): Int

        fun MsiViewFetch(view: Int, record: IntByReference): Int

        fun MsiRecordGetStringW(record: Int, field: Int, value: CharArray, length: IntByReference): Int

        fun MsiCloseHandle(handle: Int): Int

        companion object {
            val INSTANCE: Msi = Native.load("msi", Msi::class.java)
        }
    }

    @Suppress("FunctionName")
    private interface NtDll : Library {
        fun NtQueryInformationProcess(process: WinNT.HANDLE, informationClass: Int, information: Memory, length: Int, returnLength: IntByReference): Int

        companion object {
            val INSTANCE: NtDll = Native.load("ntdll", NtDll::class.java)
        }
    }

    /** The installer's upgrade code (desktopApp/build.gradle.kts), the same for every version. */
    private const val UPGRADE_CODE = "{E37AE039-A4F6-46A7-A7FD-14F524E68795}"
    private const val UPGRADE_CODE_QUERY = "SELECT Value FROM Property WHERE Property='UpgradeCode'"
    private const val GUID_LENGTH = 38

    /** A package in msiexec's command line, quoted or without spaces. */
    private val PackagePath = Regex("""\"([^"]+\.msi)\"|(?<![^\s])([^\s"]+\.msi)""", RegexOption.IGNORE_CASE)

    private const val POLL_MS = 2_500L
    private const val HELPER_TIMEOUT_SECONDS = 15L
    private const val BUFFER_SIZE = 8192
    private const val PROCESS_QUERY_LIMITED_INFORMATION = 0x1000
    private const val PROCESS_COMMAND_LINE_INFORMATION = 60
}
