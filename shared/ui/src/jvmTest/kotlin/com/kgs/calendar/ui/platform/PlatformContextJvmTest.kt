package com.kgs.calendar.ui.platform

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class PlatformContextJvmTest {
    @Test
    fun acceptsValidHttpAndHttpsUrls() {
        val valid = listOf(
            "https://example.com",
            "http://example.com:8080/path?a=1&b=2#section",
            "  https://www.openstreetmap.org/?mlat=52.52&mlon=13.405#map=16/52.52/13.405  ",
            "HTTP://LOCALHOST:8080/cal",
            "HtTpS://[2001:db8::1]:8443/dav/",
            "https://de.wikipedia.org/wiki/M\u00fcnchen",
        )
        for (url in valid) {
            val uri = validatedExternalHttpUri(url)
            assertNotNull(uri, "Expected valid URI for: $url")
            assertEquals(url.trim(), uri.toString())
        }

        // IDN (Unicode) and internal underscore hostnames must remain usable for desktop browser login.
        val idnUri = validatedExternalHttpUri("https://m\u00fcnchen.de/nextcloud#login")
        assertNotNull(idnUri)
        assertEquals("xn--mnchen-3ya.de", idnUri.host)
        assertEquals("login", idnUri.fragment)

        val underscoreUri = validatedExternalHttpUri("https://nextcloud_home.local:8443/login")
        assertNotNull(underscoreUri)
        assertEquals("https://nextcloud_home.local:8443/login", underscoreUri.toString())
    }

    @Test
    fun rejectsNonHttpSchemesAndUncPaths() {
        val disallowed = listOf(
            "file:///C:/Windows/System32/calc.exe",
            "file://attacker/share/payload.exe",
            "smb://attacker/share/payload.exe",
            "\\\\attacker\\share\\payload.exe",
            "//attacker/share/payload.exe",
            "ms-msdt:/id%20PCWDiagnostic",
            "search-ms:query=calendar",
            "javascript:alert(1)",
            "data:text/html,hello",
            "mailto:user@example.com",
            "kgs-calendar://open",
            "ftp://example.com/calendar.ics",
        )
        for (url in disallowed) {
            assertNull(validatedExternalHttpUri(url), "Expected rejection for: $url")
        }
    }

    @Test
    fun rejectsMalformedOpaqueHostlessAndControlCharacterUrls() {
        val invalid = listOf(
            "",
            "   ",
            "https:example.com",
            "http:///etc/passwd",
            "https://",
            "https://:443/path",
            "https://user@/path",
            "https://example.com:0/path",
            "https://example.com:99999/path",
            "https://example.com/path with spaces",
            "https://example.com/a\r\nb",
            "https://example.com/a\tb",
            "https://example.com/a\u0000b",
            "https://evil.com\\@good.com",
        )
        for (url in invalid) {
            assertNull(validatedExternalHttpUri(url), "Expected rejection for: $url")
        }
    }

    @Test
    fun resolveWindowsRundll32RequiresWindowsAndExistingSystemBinary() {
        val fakeRoot = Files.createTempDirectory("kgs-winroot").toFile()
        try {
            assertNull(resolveWindowsRundll32(osName = "Windows 11", systemRoot = fakeRoot.absolutePath))
            assertNull(resolveWindowsRundll32(osName = "Windows 11", systemRoot = null))
            assertNull(resolveWindowsRundll32(osName = "Windows 11", systemRoot = "   "))

            val system32 = File(fakeRoot, "System32").apply { mkdirs() }
            val rundll32 = File(system32, "rundll32.exe").apply { writeText("") }

            assertNull(resolveWindowsRundll32(osName = "Linux", systemRoot = fakeRoot.absolutePath))
            assertNull(resolveWindowsRundll32(osName = "Mac OS X", systemRoot = fakeRoot.absolutePath))

            val resolved = resolveWindowsRundll32(osName = "Windows 11", systemRoot = fakeRoot.absolutePath)
            assertEquals(rundll32.absolutePath, resolved?.absolutePath)
        } finally {
            fakeRoot.deleteRecursively()
        }
    }
}
