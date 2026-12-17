package com.novatv.app

import com.novatv.app.player.calculateSeekTarget
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackSeekMathTest {
    @Test fun rewindNeverGoesBelowZero() {
        assertEquals(0L, calculateSeekTarget(3_000L, -10_000L, 90_000L))
    }

    @Test fun fastForwardNeverExceedsKnownDuration() {
        assertEquals(90_000L, calculateSeekTarget(85_000L, 10_000L, 90_000L))
    }

    @Test fun unknownDurationStillPreventsNegativeSeek() {
        assertEquals(0L, calculateSeekTarget(2_000L, -5_000L, 0L))
    }

    @Test fun unknownDurationAllowsForwardSeek() {
        assertEquals(15_000L, calculateSeekTarget(5_000L, 10_000L, 0L))
    }
}
