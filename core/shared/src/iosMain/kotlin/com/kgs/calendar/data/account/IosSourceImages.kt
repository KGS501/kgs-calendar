package com.kgs.calendar.data.account

import com.kgs.calendar.platform.toByteArray
import com.kgs.calendar.platform.toNSData
import kotlinx.cinterop.LongVar
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.CoreFoundation.CFDataCreate
import platform.CoreFoundation.CFDataRef
import platform.CoreFoundation.CFDictionaryAddValue
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFDictionaryGetValue
import platform.CoreFoundation.CFDictionaryRef
import platform.CoreFoundation.CFGetTypeID
import platform.CoreFoundation.CFMutableDictionaryRef
import platform.CoreFoundation.CFNumberCreate
import platform.CoreFoundation.CFNumberGetTypeID
import platform.CoreFoundation.CFNumberGetValue
import platform.CoreFoundation.CFNumberRef
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFStringRef
import platform.CoreFoundation.kCFBooleanTrue
import platform.CoreFoundation.kCFNumberSInt64Type
import platform.CoreFoundation.kCFTypeDictionaryKeyCallBacks
import platform.CoreFoundation.kCFTypeDictionaryValueCallBacks
import platform.CoreGraphics.CGImageRelease
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.Foundation.NSDate
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileModificationDate
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.timeIntervalSince1970
import platform.Foundation.writeToFile
import platform.ImageIO.CGImageSourceCopyPropertiesAtIndex
import platform.ImageIO.CGImageSourceCreateThumbnailAtIndex
import platform.ImageIO.CGImageSourceCreateWithData
import platform.ImageIO.CGImageSourceRef
import platform.ImageIO.kCGImagePropertyPixelHeight
import platform.ImageIO.kCGImagePropertyPixelWidth
import platform.ImageIO.kCGImageSourceCreateThumbnailFromImageAlways
import platform.ImageIO.kCGImageSourceCreateThumbnailWithTransform
import platform.ImageIO.kCGImageSourceShouldCacheImmediately
import platform.ImageIO.kCGImageSourceThumbnailMaxPixelSize
import platform.UIKit.UIGraphicsImageRenderer
import platform.UIKit.UIGraphicsImageRendererFormat
import platform.UIKit.UIImage
import platform.UIKit.UIImagePNGRepresentation
import kotlin.math.sqrt

/** Source images as files in [directory] (an absolute path). */
class IosSourceImageFiles(private val directory: String) : SourceImageFiles {
    private val files = NSFileManager.defaultManager

    private fun ensureDirectory() {
        files.createDirectoryAtPath(directory, withIntermediateDirectories = true, attributes = null, error = null)
    }

    override fun list(): List<Pair<String, Long>> =
        (files.contentsOfDirectoryAtPath(directory, null) as? List<*>).orEmpty().mapNotNull { name ->
            val text = name as? String ?: return@mapNotNull null
            text to (lastModified(text) ?: 0L)
        }

    override fun pathOf(name: String): String = "$directory/$name"

    override fun writeReplacing(name: String, bytes: ByteArray): Boolean {
        ensureDirectory()
        return bytes.toNSData().writeToFile(pathOf(name), atomically = true)
    }

    override fun rename(from: String, to: String): Boolean =
        files.moveItemAtPath(pathOf(from), toPath = pathOf(to), error = null)

    override fun delete(name: String) {
        files.removeItemAtPath(pathOf(name), null)
    }

    override fun lastModified(name: String): Long? {
        val attributes = files.attributesOfItemAtPath(pathOf(name), null) ?: return null
        val date = attributes[NSFileModificationDate] as? NSDate ?: return null
        return (date.timeIntervalSince1970 * 1000).toLong()
    }

    override fun touch(name: String, millis: Long) {
        ensureDirectory()
        val path = pathOf(name)
        if (!files.fileExistsAtPath(path)) files.createFileAtPath(path, contents = null, attributes = null)
        files.setAttributes(mapOf(NSFileModificationDate to NSDate.dateWithTimeIntervalSince1970(millis / 1000.0)), ofItemAtPath = path, error = null)
    }
}

/** Center-crop and scale with UIKit, then PNG. */
object UIKitSquareImageEncoder : SquareImageEncoder {
    private const val MAX_DIMENSION_PX = 16_384L
    /** Reject huge compressed PNGs before inflation even when thumbnailing (~64 MP max). */
    private const val MAX_SOURCE_PIXELS = 64_000_000L
    /** About 16 MB at four bytes per pixel, plenty for a 256 px avatar. */
    private const val MAX_DECODED_PIXELS = 4_000_000L

    override fun encodeSquarePng(bytes: ByteArray, maxSizePx: Int): ByteArray? {
        if (bytes.isEmpty() || maxSizePx <= 0) return null
        val image = decodeBounded(bytes, maxSizePx) ?: return null
        val (width, height) = image.size.useContents { width to height }
        if (width <= 0 || height <= 0) return null
        val scale = image.scale
        val side = minOf(width, height)
        val target = minOf(side * scale, maxSizePx.toDouble())
        val format = UIGraphicsImageRendererFormat.defaultFormat()
        format.scale = 1.0
        val renderer = UIGraphicsImageRenderer(size = CGSizeMake(target, target), format = format)
        val output = renderer.imageWithActions { _ ->
            val drawScale = target / side
            image.drawInRect(CGRectMake(-(width - side) / 2 * drawScale, -(height - side) / 2 * drawScale, width * drawScale, height * drawScale))
        }
        return UIImagePNGRepresentation(output)?.toByteArray()
    }

    /**
     * Reads image dimensions through ImageIO before decoding and creates a bounded thumbnail,
     * so decompression bombs with absurd pixel dimensions cannot exhaust memory.
     */
    private fun decodeBounded(bytes: ByteArray, maxSizePx: Int): UIImage? {
        val dataRef: CFDataRef = bytes.usePinned { pinned ->
            CFDataCreate(null, pinned.addressOf(0).reinterpret<UByteVar>(), bytes.size.toLong())
        } ?: return null
        try {
            val source: CGImageSourceRef = CGImageSourceCreateWithData(dataRef, null) ?: return null
            try {
                val props: CFDictionaryRef = CGImageSourceCopyPropertiesAtIndex(source, 0uL, null) ?: return null
                val width: Long
                val height: Long
                try {
                    width = cfDictionaryLong(props, kCGImagePropertyPixelWidth) ?: return null
                    height = cfDictionaryLong(props, kCGImagePropertyPixelHeight) ?: return null
                } finally {
                    CFRelease(props)
                }
                if (width <= 0L || height <= 0L || width > MAX_DIMENSION_PX || height > MAX_DIMENSION_PX) {
                    return null
                }
                if (width * height > MAX_SOURCE_PIXELS) {
                    return null
                }
                val longest = maxOf(width, height)
                val shortest = minOf(width, height)
                val maxPx = maxSizePx.toLong()
                val desiredLongest = if (shortest <= maxPx) {
                    longest
                } else {
                    ((maxPx.toDouble() * longest.toDouble()) / shortest.toDouble())
                        .toLong()
                        .coerceIn(1L, longest)
                }
                val maxAllowedLongest = sqrt(MAX_DECODED_PIXELS.toDouble() * longest.toDouble() / shortest.toDouble())
                    .toLong()
                    .coerceAtLeast(1L)
                val targetMaxPixelSize = minOf(desiredLongest, maxAllowedLongest).coerceAtLeast(1L)
                val options: CFMutableDictionaryRef = CFDictionaryCreateMutable(
                    null,
                    4,
                    kCFTypeDictionaryKeyCallBacks.ptr,
                    kCFTypeDictionaryValueCallBacks.ptr,
                ) ?: return null
                try {
                    CFDictionaryAddValue(options, kCGImageSourceCreateThumbnailFromImageAlways, kCFBooleanTrue)
                    CFDictionaryAddValue(options, kCGImageSourceCreateThumbnailWithTransform, kCFBooleanTrue)
                    CFDictionaryAddValue(options, kCGImageSourceShouldCacheImmediately, kCFBooleanTrue)
                    val maxSizeNumber = memScoped {
                        val sizeVar = alloc<LongVar>().apply { value = targetMaxPixelSize }
                        CFNumberCreate(null, kCFNumberSInt64Type, sizeVar.ptr)
                    } ?: return null
                    try {
                        CFDictionaryAddValue(options, kCGImageSourceThumbnailMaxPixelSize, maxSizeNumber)
                    } finally {
                        CFRelease(maxSizeNumber)
                    }
                    val cgImage = CGImageSourceCreateThumbnailAtIndex(source, 0uL, options) ?: return null
                    try {
                        return UIImage.imageWithCGImage(cgImage)
                    } finally {
                        CGImageRelease(cgImage)
                    }
                } finally {
                    CFRelease(options)
                }
            } finally {
                CFRelease(source)
            }
        } finally {
            CFRelease(dataRef)
        }
    }

    private fun cfDictionaryLong(dict: CFDictionaryRef, key: CFStringRef?): Long? {
        if (key == null) return null
        val raw = CFDictionaryGetValue(dict, key) ?: return null
        if (CFGetTypeID(raw) != CFNumberGetTypeID()) return null
        val number: CFNumberRef = raw.reinterpret()
        return memScoped {
            val out = alloc<LongVar>()
            if (CFNumberGetValue(number, kCFNumberSInt64Type, out.ptr)) out.value else null
        }
    }
}
