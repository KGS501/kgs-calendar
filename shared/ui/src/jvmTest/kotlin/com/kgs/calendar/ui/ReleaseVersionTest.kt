package com.kgs.calendar.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class ReleaseVersionTest {
    @Test
    fun theAppShowsTheReleaseWithoutTheTestBuildsNumber() {
        assertEquals("V.2.1.1", releaseVersion("V.2.1.1-3"))
        assertEquals("V.2.1.1", releaseVersion("V.2.1.1-3-debug"))
        assertEquals("V.2.1.1", releaseVersion("V.2.1.1"))
        assertEquals("V.2.1.1", releaseVersion("2.1.1"))
        assertEquals("", releaseVersion(""))
    }
}
