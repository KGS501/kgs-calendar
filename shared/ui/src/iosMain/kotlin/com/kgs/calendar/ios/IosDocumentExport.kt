package com.kgs.calendar.ios

import com.kgs.calendar.time.nowMillis
import com.kgs.calendar.ui.platform.topViewController
import platform.Foundation.NSDate
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileModificationDate
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.timeIntervalSince1970
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.darwin.NSObject

/** Offers a written export to Files (or any app that takes it), like Android's "Save to" picker. */
object IosDocumentExport {
    private const val STALE_EXPORT_MAX_AGE_MILLIS = 60L * 60L * 1000L
    private val activeDelegates = mutableSetOf<ExportPickerDelegate>()

    fun offer(path: String) {
        val cleanupTarget = exportCleanupTarget(path)
        cleanupStaleExports(exceptEntryPath = cleanupTarget)
        val presenter = topViewController()
        if (presenter == null) {
            NSFileManager.defaultManager.removeItemAtPath(cleanupTarget, null)
            return
        }
        val url = NSURL.fileURLWithPath(path)
        val picker = UIDocumentPickerViewController(forExportingURLs = listOf(url), asCopy = true)
        val delegate = ExportPickerDelegate(cleanupTarget) { finished -> activeDelegates.remove(finished) }
        activeDelegates += delegate
        picker.delegate = delegate
        presenter.presentViewController(picker, animated = true, completion = null)
    }

    private fun exportCleanupTarget(path: String): String {
        val exportsRoot = NSTemporaryDirectory() + "exports/"
        if (!path.startsWith(exportsRoot)) return path
        val relative = path.removePrefix(exportsRoot)
        val subdir = relative.substringBefore('/', "")
        return if (subdir.isNotEmpty() && '/' in relative) exportsRoot + subdir else path
    }

    private fun cleanupStaleExports(exceptEntryPath: String) {
        val files = NSFileManager.defaultManager
        val directory = NSTemporaryDirectory() + "exports/"
        val cutoffMillis = nowMillis() - STALE_EXPORT_MAX_AGE_MILLIS
        val names = files.contentsOfDirectoryAtPath(directory, null)?.filterIsInstance<String>() ?: return
        for (name in names) {
            val entryPath = directory + name
            if (entryPath == exceptEntryPath) continue
            val modifiedMillis = (files.attributesOfItemAtPath(entryPath, null)?.get(NSFileModificationDate) as? NSDate)
                ?.timeIntervalSince1970?.times(1000)?.toLong() ?: continue
            if (modifiedMillis < cutoffMillis) {
                files.removeItemAtPath(entryPath, null)
            }
        }
    }

    private class ExportPickerDelegate(
        private val path: String,
        private val onFinish: (ExportPickerDelegate) -> Unit,
    ) : NSObject(), UIDocumentPickerDelegateProtocol {
        private var cleanedUp = false

        private fun finish() {
            if (cleanedUp) return
            cleanedUp = true
            NSFileManager.defaultManager.removeItemAtPath(path, null)
            onFinish(this)
        }

        override fun documentPicker(
            controller: UIDocumentPickerViewController,
            didPickDocumentsAtURLs: List<*>,
        ) {
            finish()
        }

        override fun documentPicker(
            controller: UIDocumentPickerViewController,
            didPickDocumentAtURL: NSURL,
        ) {
            finish()
        }

        override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) {
            finish()
        }
    }
}
