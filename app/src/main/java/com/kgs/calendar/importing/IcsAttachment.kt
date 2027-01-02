package com.kgs.calendar.importing

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.IntentCompat
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale

internal fun Intent.icsAttachmentUri(context: Context? = null): Uri? = when (action) {
    Intent.ACTION_VIEW -> data
    Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(this, Intent.EXTRA_STREAM, Uri::class.java)
        ?: clipData?.takeIf { it.itemCount == 1 }?.getItemAt(0)?.uri
    else -> null
}?.takeIf { uri ->
    when (uri.scheme?.lowercase(Locale.ROOT)) {
        ContentResolver.SCHEME_CONTENT -> true
        ContentResolver.SCHEME_FILE -> context == null || isAllowedExternalFileUri(context, uri)
        else -> false
    }
}

internal fun resolveAllowedExternalFile(context: Context, uri: Uri): File? {
    if (!uri.scheme.equals(ContentResolver.SCHEME_FILE, ignoreCase = true)) return null
    val host = uri.host
    if (!host.isNullOrEmpty() && !host.equals("localhost", ignoreCase = true)) return null
    val path = uri.path?.takeIf { it.isNotBlank() } ?: return null
    val canonical = runCatching { File(path).canonicalFile }.getOrNull() ?: return null
    if (!canonical.isFile) return null
    val canonicalPath = canonical.path
    if (canonicalPath == "/proc" || canonicalPath.startsWith("/proc/") ||
        canonicalPath == "/sys" || canonicalPath.startsWith("/sys/")
    ) {
        return null
    }
    val privateRoots = buildList {
        runCatching { context.dataDir?.canonicalFile }.getOrNull()?.let(::add)
        runCatching { context.filesDir?.parentFile?.canonicalFile }.getOrNull()?.let(::add)
        runCatching { context.filesDir?.canonicalFile }.getOrNull()?.let(::add)
        runCatching { context.cacheDir?.canonicalFile }.getOrNull()?.let(::add)
        runCatching { context.noBackupFilesDir?.canonicalFile }.getOrNull()?.let(::add)
        runCatching { context.codeCacheDir?.canonicalFile }.getOrNull()?.let(::add)
    }.distinct()
    val insidePrivateDir = privateRoots.any { root ->
        val rootPath = root.path
        canonicalPath == rootPath || canonicalPath.startsWith("$rootPath${File.separator}")
    }
    if (insidePrivateDir) return null
    return canonical.takeIf { it.canRead() }
}

internal fun isAllowedExternalFileUri(context: Context, uri: Uri): Boolean =
    resolveAllowedExternalFile(context, uri) != null

internal fun Context.readIcsAttachment(uri: Uri): String = when (uri.scheme?.lowercase(Locale.ROOT)) {
    ContentResolver.SCHEME_CONTENT -> contentResolver.readIcsAttachment(uri)
    ContentResolver.SCHEME_FILE -> {
        val file = requireNotNull(resolveAllowedExternalFile(this, uri)) { "Private or unreadable calendar file" }
        file.inputStream().use(::readBoundedIcsStream)
    }
    else -> throw IllegalArgumentException("Unsupported attachment URI scheme")
}

internal fun ContentResolver.readIcsAttachment(uri: Uri): String =
    requireNotNull(openInputStream(uri)).use(::readBoundedIcsStream)

private fun readBoundedIcsStream(input: java.io.InputStream): String {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val count = input.read(buffer)
        if (count < 0) break
        require(output.size() + count <= MAX_ICS_BYTES) { "Calendar file is too large" }
        output.write(buffer, 0, count)
    }
    return output.toString(Charsets.UTF_8.name())
}

private const val MAX_ICS_BYTES = 2 * 1024 * 1024
