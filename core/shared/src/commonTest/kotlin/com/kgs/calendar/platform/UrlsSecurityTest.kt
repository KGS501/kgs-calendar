package com.kgs.calendar.platform

import com.kgs.calendar.data.local.entity.CollectionEntity
import com.kgs.calendar.data.remote.CalDavOriginNotApprovedException
import com.kgs.calendar.data.remote.DavOrigins
import com.kgs.calendar.data.remote.LoginFlowResult
import com.kgs.calendar.data.remote.LoginFlowStart
import com.kgs.calendar.data.remote.canonicalOrigin
import com.kgs.calendar.data.remote.requireApprovedDavOrigin
import com.kgs.calendar.data.secure.StoredCredentials
import com.kgs.calendar.domain.model.SourceType
import com.kgs.calendar.domain.source.publicCalendarUrl
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UrlsSecurityTest {
    @Test
    fun percentEncodedUserInfoRoundTripsWithoutAlteringHost() {
        val cases = listOf(
            "https://good.com%2F@evil.com/dav/" to "good.com/",
            "https://good.com%3F@evil.com/dav/" to "good.com?",
            "https://good.com%23@evil.com/dav/" to "good.com#",
            "https://good.com%40@evil.com/dav/" to "good.com@",
            "https://good.com%3A443@evil.com/dav/" to "good.com:443",
            "https://good.com%5C@evil.com/dav/" to "good.com\\",
            "https://good.com%252F@evil.com/dav/" to "good.com%2F",
            "https://good.com%20@evil.com/dav/" to "good.com ",
        )
        for ((url, expectedUser) in cases) {
            val parts = assertNotNull(url.toHttpUrlOrNull(), "Expected to parse $url")
            assertEquals("evil.com", parts.host, "Host mismatch for $url")
            assertEquals(expectedUser, parts.username, "Decoded username mismatch for $url")

            val serialized = parts.toString()
            assertEquals(url, serialized, "Round-trip serialization broke for $url")

            val reparsed = assertNotNull(serialized.toHttpUrlOrNull(), "Reparse failed for $serialized")
            assertEquals("evil.com", reparsed.host, "Reparsed host changed for $url")
            assertEquals("evil.com", parseUri(serialized).host, "ParsedUri host changed for $url")
            assertEquals("https://evil.com:443", canonicalOrigin(url), "canonicalOrigin confused userinfo with host for $url")
        }
    }

    @Test
    fun percentEncodedPasswordRoundTripsWithoutAlteringHost() {
        val url = "https://alice:p%2F%3F%23%40%3A%5C@evil.com/dav/"
        val parts = assertNotNull(url.toHttpUrlOrNull())
        assertEquals("evil.com", parts.host)
        assertEquals("alice", parts.username)
        assertEquals("p/?#@:\\", parts.password)
        assertEquals(url, parts.toString())
        assertEquals("https://evil.com:443", canonicalOrigin(url))
    }

    @Test
    fun malformedOrAmbiguousAuthoritiesAreRejected() {
        val invalid = listOf(
            "https://good.com\\@evil.com/",
            "https://good.com\\evil.com/",
            "https://[::1/dav/",
            "https://[::1]evil.com/",
            "https://[]/dav/",
            "https://[not-ipv6]/dav/",
            "https://good.com\r\n@evil.com/",
            "https://evil.com/\u0000",
            "https://evil.com\t/dav/",
            "https://good.com%2f.evil.com/",
            "https://evil.com:80:443/",
            "https://evil.com:+443/",
            "https://evil.com:0/",
            "https://evil.com:70000/",
        )
        for (url in invalid) {
            assertNull(url.toHttpUrlOrNull(), "Expected $url to be rejected")
        }
    }

    @Test
    fun validIpv6OriginPreservesBrackets() {
        val parts = assertNotNull("https://[::1]:8443/dav/".toHttpUrlOrNull())
        assertEquals("::1", parts.host)
        assertEquals(8443, parts.port)
        assertEquals("https://[::1]:8443/dav/", parts.toString())
        assertEquals("https://[::1]:8443", canonicalOrigin("https://[::1]:8443/dav/"))
        assertEquals("https://[::1]:443", canonicalOrigin("https://[::1]/dav/"))
    }

    @Test
    fun requireApprovedDavOriginRejectsEmbeddedUserInfo() {
        val attacks = listOf(
            "https://user:pass@good.com/cal/",
            "https://user@good.com/cal/",
            "https://@good.com/cal/",
            "https://good.com%2F@evil.com/cal/",
            "https://good.com%3F@evil.com/cal/",
            "https://good.com%23@evil.com/cal/",
            "https://good.com%40@evil.com/cal/",
            "https://good.com\\@evil.com/cal/",
        )
        for (target in attacks) {
            val error = assertFailsWith<CalDavOriginNotApprovedException>(
                message = "Expected requireApprovedDavOrigin to reject $target",
            ) {
                requireApprovedDavOrigin(target, "https://good.com", DavOrigins.None)
            }
            assertFalse(error.approvable, "Embedded userinfo URL should not be approvable: $target")
        }
    }

    @Test
    fun requireApprovedDavOriginAllowsAtSignInPath() {
        requireApprovedDavOrigin(
            "https://good.com/remote.php/dav/calendars/alice@good.com/work/",
            "https://good.com",
            DavOrigins.None,
        )
    }

    @Test
    fun secretsAreRedactedInToString() {
        val creds = StoredCredentials("https://cloud.example", "alice", "super-secret-app-password")
        assertFalse("super-secret-app-password" in creds.toString())
        assertTrue("[REDACTED]" in creds.toString())

        val start = LoginFlowStart(
            loginUrl = "https://cloud.example/login",
            pollEndpoint = "https://cloud.example/poll",
            token = "secret-poll-token",
            enteredServerUrl = "https://cloud.example",
        )
        assertFalse("secret-poll-token" in start.toString())
        assertTrue("[REDACTED]" in start.toString())

        val result = LoginFlowResult(
            serverUrl = "https://cloud.example",
            loginName = "alice",
            appPassword = "another-secret-password",
        )
        assertFalse("another-secret-password" in result.toString())
        assertTrue("[REDACTED]" in result.toString())
    }

    @Test
    fun publicCalendarUrlSuppressesEmbeddedCredentials() {
        fun collection(type: SourceType, externalId: String? = null, capabilitiesJson: String? = null) = CollectionEntity(
            href = "/cal/",
            accountId = "acc",
            displayName = "Calendar",
            color = 0,
            supportsEvents = true,
            supportsTasks = false,
            syncToken = null,
            ctag = null,
            sourceType = type,
            externalId = externalId,
            capabilitiesJson = capabilitiesJson,
        )

        assertNull(collection(SourceType.ReadOnlyUrl, "https://user:pass@example.test/cal.ics").publicCalendarUrl())
        assertNull(collection(SourceType.ReadOnlyUrl, "http://user@example.test/cal.ics").publicCalendarUrl())
        assertNull(collection(SourceType.ReadOnlyUrl, "https://@example.test/cal.ics").publicCalendarUrl())
        assertNull(collection(SourceType.ReadOnlyUrl, "webcal://user:pass@example.test/cal.ics").publicCalendarUrl())
        assertNull(collection(SourceType.ReadOnlyUrl, "webcals://user:pass@example.test/cal.ics").publicCalendarUrl())
        assertNull(
            collection(
                SourceType.CalDav,
                capabilitiesJson = """{"publicUrl":"https://user:pass@cloud.example/apps/calendar/p/TOKEN"}""",
            ).publicCalendarUrl(),
        )
        assertEquals(
            "https://example.test/cal.ics",
            collection(SourceType.ReadOnlyUrl, "https://example.test/cal.ics").publicCalendarUrl(),
        )
        assertEquals(
            "webcal://example.test/cal.ics",
            collection(SourceType.ReadOnlyUrl, "webcal://example.test/cal.ics").publicCalendarUrl(),
        )
    }
}
