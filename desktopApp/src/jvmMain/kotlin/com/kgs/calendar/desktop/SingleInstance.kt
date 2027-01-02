package com.kgs.calendar.desktop

import com.sun.jna.Library
import com.sun.jna.Native
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.channels.Channels
import java.nio.channels.FileLock
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.PosixFilePermissions
import java.security.MessageDigest
import java.util.Properties
import java.util.UUID
import kotlin.concurrent.thread

/**
 * One app per profile. The first start holds a lock in the profile's folder and listens on the local
 * machine; a later start (the Start menu, a shortcut) finds it there, asks it to show its window and
 * ends, instead of opening a second copy of the calendar next to it.
 */
class SingleInstance private constructor(
    // Held for as long as the app runs; the system releases it when the app ends, however it ends.
    @Suppress("unused") private val lock: FileLock?,
    private val server: ServerSocket?,
    private val token: String,
) {
    /** Calls [onShow] (on its own thread) whenever another start asks this app to show itself. */
    fun listen(onShow: () -> Unit) {
        val server = server ?: return
        val expected = "$token show".toByteArray(Charsets.UTF_8)
        thread(name = "kgs-instance", isDaemon = true) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: continue
                runCatching {
                    socket.use {
                        it.soTimeout = 2_000
                        val request = readBoundedLine(it.getInputStream()) ?: return@use
                        if (token.isNotEmpty() && MessageDigest.isEqual(request.toByteArray(Charsets.UTF_8), expected)) {
                            it.getOutputStream().write("ok\n".toByteArray(Charsets.UTF_8))
                            onShow()
                        }
                    }
                }
            }
        }
    }

    companion object {
        /**
         * This start's claim to the profile in [dataDir], or null when another app already has it and
         * was asked to show itself, so this one should end. Without a lock or a port to listen on, or
         * when the other app doesn't answer, this one starts anyway rather than not at all.
         */
        fun claim(dataDir: File): SingleInstance? {
            val lockFile = File(dataDir, "instance.lock")
            val infoFile = File(dataDir, "instance.properties")
            DataLocation.ensurePrivateDirectory(dataDir)
            val channel = runCatching { RandomAccessFile(lockFile, "rw").channel }.getOrNull() ?: return unguarded()
            val lock = runCatching { channel.tryLock() }.getOrNull()
            if (lock != null) {
                val server = runCatching { ServerSocket(0, 8, InetAddress.getLoopbackAddress()) }.getOrNull()
                    ?: return SingleInstance(lock, null, "")
                val token = UUID.randomUUID().toString()
                val info = Properties().apply {
                    this["port"] = server.localPort.toString()
                    this["token"] = token
                    this["pid"] = ProcessHandle.current().pid().toString()
                }
                runCatching {
                    writeOwnerOnlyProperties(infoFile, info)
                }
                return SingleInstance(lock, server, token)
            }
            runCatching { channel.close() }
            // Another app holds the profile. It says how to reach it right after taking the lock, so a
            // moment's patience covers two starts in quick succession.
            repeat(HANDOVER_ATTEMPTS) {
                if (askToShow(infoFile)) return null
                Thread.sleep(HANDOVER_RETRY_MS)
            }
            return unguarded()
        }

        private fun unguarded() = SingleInstance(null, null, "")

        internal fun readBoundedLine(input: InputStream, maxBytes: Int = MAX_LINE_BYTES): String? {
            val buffer = ByteArray(maxBytes)
            var count = 0
            while (count < maxBytes) {
                val byte = input.read()
                if (byte == -1) {
                    return if (count == 0) null else String(buffer, 0, count, Charsets.UTF_8)
                }
                if (byte == '\n'.code) {
                    val length = if (count > 0 && buffer[count - 1] == '\r'.code.toByte()) count - 1 else count
                    return String(buffer, 0, length, Charsets.UTF_8)
                }
                buffer[count++] = byte.toByte()
            }
            return null
        }

        internal fun isValidPort(port: Int): Boolean = port in MIN_INSTANCE_PORT..MAX_INSTANCE_PORT

        internal fun isValidToken(token: String): Boolean = token.length == UUID_LENGTH && UuidRegex.matches(token)

        private fun askToShow(infoFile: File): Boolean = runCatching {
            val info = Properties().apply { infoFile.inputStream().use(::load) }
            val port = info.getProperty("port")?.toIntOrNull() ?: return false
            val token = info.getProperty("token") ?: return false
            if (!isValidPort(port) || !isValidToken(token)) return false
            // The running app may then bring its window to the front: Windows lets only the program
            // the user just started (this one) hand the foreground on.
            info.getProperty("pid")?.toIntOrNull()?.takeIf { it > 0 }?.let(::allowForeground)
            Socket().use { socket ->
                socket.connect(InetSocketAddress(InetAddress.getLoopbackAddress(), port), 1_000)
                socket.soTimeout = 3_000
                socket.getOutputStream().write("$token show\n".toByteArray(Charsets.UTF_8))
                readBoundedLine(socket.getInputStream()) == "ok"
            }
        }.getOrDefault(false)

        private fun writeOwnerOnlyProperties(file: File, info: Properties) {
            val isWindows = System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true)
            val path = file.toPath()
            if (!isWindows && "posix" in path.fileSystem.supportedFileAttributeViews()) {
                val options = setOf(
                    StandardOpenOption.CREATE,
                    StandardOpenOption.WRITE,
                    StandardOpenOption.TRUNCATE_EXISTING,
                )
                Files.newByteChannel(path, options, PosixFilePermissions.asFileAttribute(OwnerOnlyFilePermissions)).use { channel ->
                    Files.setPosixFilePermissions(path, OwnerOnlyFilePermissions)
                    Channels.newOutputStream(channel).use { info.store(it, null) }
                }
            } else {
                file.outputStream().use { info.store(it, null) }
            }
        }

        @Suppress("FunctionName")
        private interface User32 : Library {
            fun AllowSetForegroundWindow(processId: Int): Boolean
        }

        private fun allowForeground(pid: Int) {
            runCatching { Native.load("user32", User32::class.java).AllowSetForegroundWindow(pid) }
        }

        private const val HANDOVER_ATTEMPTS = 10
        private const val HANDOVER_RETRY_MS = 200L
        private const val MAX_LINE_BYTES = 128
        private const val MIN_INSTANCE_PORT = 1024
        private const val MAX_INSTANCE_PORT = 65535
        private const val UUID_LENGTH = 36
        private val UuidRegex = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
        private val OwnerOnlyFilePermissions = PosixFilePermissions.fromString("rw-------")
    }
}
