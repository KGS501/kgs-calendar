package com.kgs.calendar.security

import com.kgs.calendar.data.account.AwtSquareImageEncoder
import com.kgs.calendar.data.export.CalendarExport
import com.kgs.calendar.data.ical.IcalCodec
import com.kgs.calendar.data.ical.IcalPlatform
import com.kgs.calendar.data.ical.IcsEventReader
import com.kgs.calendar.data.local.buildDesktopKgsDatabase
import com.kgs.calendar.data.local.entity.AccountEntity
import com.kgs.calendar.data.local.entity.CollectionEntity
import com.kgs.calendar.domain.model.SourceType
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.file.Files
import java.util.zip.CRC32
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class JvmImageAndTimezoneSecurityTest {
    @Test
    fun awtEncoderRejectsPngWithAbsurdDimensionsWithoutOom() {
        val bombPng = pngHeaderOnly(width = 65_535, height = 65_535)

        // Confirm ImageIO recognizes our crafted PNG and reads the 65535x65535 dimensions.
        ImageIO.createImageInputStream(ByteArrayInputStream(bombPng)).use { input ->
            val reader = ImageIO.getImageReaders(input).next()
            try {
                reader.setInput(input, true, true)
                assertEquals(65_535, reader.getWidth(0))
                assertEquals(65_535, reader.getHeight(0))
            } finally {
                reader.dispose()
            }
        }

        // Encoder must reject before attempting to allocate a 17 GB BufferedImage.
        assertNull(AwtSquareImageEncoder.encodeSquarePng(bombPng, 256))
    }

    @Test
    fun awtEncoderDownsamplesValidAndLargePngSafely() {
        val rectBytes = solidPng(600, 300)
        val encodedRect = assertNotNull(AwtSquareImageEncoder.encodeSquarePng(rectBytes, 128))
        val decodedRect = assertNotNull(ImageIO.read(ByteArrayInputStream(encodedRect)))
        assertEquals(128, decodedRect.width)
        assertEquals(128, decodedRect.height)

        // 2400x2400 = 5.76M pixels (> 4M MAX_DECODED_PIXELS), must subsample cleanly.
        val largeBytes = solidPng(2_400, 2_400)
        val encodedLarge = assertNotNull(AwtSquareImageEncoder.encodeSquarePng(largeBytes, 256))
        val decodedLarge = assertNotNull(ImageIO.read(ByteArrayInputStream(encodedLarge)))
        assertEquals(256, decodedLarge.width)
        assertEquals(256, decodedLarge.height)
    }

    @Test
    fun vtimezoneHostileSecondlyRruleTerminatesCleanly() {
        val hostile = """
            BEGIN:VTIMEZONE
            TZID:Hostile/Zone
            BEGIN:STANDARD
            DTSTART:19700101T000000
            TZOFFSETFROM:+0000
            TZOFFSETTO:+0100
            RRULE:FREQ=SECONDLY
            END:STANDARD
            END:VTIMEZONE
        """.trimIndent()
        val samples = listOf(
            LocalDateTime(2026, 1, 15, 12, 0).toInstant(TimeZone.UTC).toEpochMilliseconds(),
            LocalDateTime(2026, 7, 15, 12, 0).toInstant(TimeZone.UTC).toEpochMilliseconds(),
        )

        val startMs = System.currentTimeMillis()
        val offsets = IcalPlatform.vtimezoneOffsetsSeconds(hostile, samples)
        val elapsedMs = System.currentTimeMillis() - startMs

        assertNull(offsets, "Hostile FREQ=SECONDLY VTIMEZONE must exceed budget and return null")
        assertTrue(elapsedMs < 5_000L, "Hostile VTIMEZONE took too long: ${elapsedMs}ms")
    }

    @Test
    fun vtimezoneValidDefinitionReturnsExpectedOffsets() {
        val berlin = """
            BEGIN:VTIMEZONE
            TZID:Test/Berlin
            BEGIN:STANDARD
            DTSTART:19701025T030000
            TZOFFSETFROM:+0200
            TZOFFSETTO:+0100
            RRULE:FREQ=YEARLY;BYMONTH=10;BYDAY=-1SU
            END:STANDARD
            BEGIN:DAYLIGHT
            DTSTART:19700329T020000
            TZOFFSETFROM:+0100
            TZOFFSETTO:+0200
            RRULE:FREQ=YEARLY;BYMONTH=3;BYDAY=-1SU
            END:DAYLIGHT
            END:VTIMEZONE
        """.trimIndent()
        val samples = listOf(
            LocalDateTime(2026, 1, 15, 12, 0).toInstant(TimeZone.UTC).toEpochMilliseconds(),
            LocalDateTime(2026, 7, 15, 12, 0).toInstant(TimeZone.UTC).toEpochMilliseconds(),
        )

        assertEquals(listOf(3600, 7200), IcalPlatform.vtimezoneOffsetsSeconds(berlin, samples))
    }

    @Test
    fun calendarExportEscapesCrAndLfInExportedCalName() = runBlocking {
        val tempDir = Files.createTempDirectory("kgs-export-sec").toFile()
        val dbFile = tempDir.resolve("test.db")
        val db = buildDesktopKgsDatabase(dbFile)
        try {
            db.accountDao().upsert(
                AccountEntity(
                    id = "local",
                    serverUrl = "local://calendar",
                    username = "local",
                    displayName = "Local",
                    lastSyncAtMillis = null,
                    sourceType = SourceType.Local,
                ),
            )
            db.collectionDao().upsertAll(
                listOf(
                    CollectionEntity(
                        href = "local://cal/",
                        accountId = "local",
                        displayName = "Team\r\nX-INJECTED:evil\rLine",
                        color = 0xFF176B5D.toInt(),
                        supportsEvents = true,
                        supportsTasks = false,
                        syncToken = null,
                        ctag = null,
                        sourceType = SourceType.Local,
                    ),
                ),
            )
            val exported = CalendarExport(db, IcalCodec(TimeZone.UTC)).export(listOf("local://cal/"))
            val unfolded = IcsEventReader.unfoldedLines(exported.rawIcs)
            assertTrue(unfolded.contains("""X-WR-CALNAME:Team\nX-INJECTED:evil\nLine"""))
            assertFalse(unfolded.any { it.startsWith("X-INJECTED:") })
        } finally {
            db.close()
            tempDir.deleteRecursively()
        }
    }

    private fun solidPng(width: Int, height: Int): ByteArray {
        val image = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
        val g = image.createGraphics()
        try {
            g.color = Color.BLUE
            g.fillRect(0, 0, width, height)
        } finally {
            g.dispose()
        }
        return ByteArrayOutputStream().use { out ->
            ImageIO.write(image, "png", out)
            out.toByteArray()
        }
    }

    private fun pngHeaderOnly(width: Int, height: Int): ByteArray {
        val out = ByteArrayOutputStream()
        // PNG signature
        out.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
        // IHDR chunk
        val ihdr = ByteArrayOutputStream().apply {
            DataOutputStream(this).apply {
                writeInt(width)
                writeInt(height)
                writeByte(8) // bit depth
                writeByte(6) // RGBA
                writeByte(0) // compression
                writeByte(0) // filter
                writeByte(0) // interlace
            }
        }.toByteArray()
        writePngChunk(out, "IHDR", ihdr)
        writePngChunk(out, "IEND", ByteArray(0))
        return out.toByteArray()
    }

    private fun writePngChunk(out: ByteArrayOutputStream, type: String, data: ByteArray) {
        val typeBytes = type.toByteArray(Charsets.US_ASCII)
        val crc = CRC32().apply {
            update(typeBytes)
            update(data)
        }
        DataOutputStream(out).apply {
            writeInt(data.size)
            write(typeBytes)
            write(data)
            writeInt(crc.value.toInt())
        }
    }
}
