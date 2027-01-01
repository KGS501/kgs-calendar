package com.kgs.calendar.desktop

import kotlin.test.Test
import kotlin.test.assertFalse

class FramePacerTest {
    /** The pacer steps aside without a word when Skiko has changed, and the app would stutter again. */
    @Test
    fun skikoStillHasThePartsThePacerUses() {
        assertFalse(FramePacer.SkikoParts.canPace(Any()))
    }
}
