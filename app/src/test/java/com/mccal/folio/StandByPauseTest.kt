package com.mccal.folio

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Folio Dev's StandBy pause: it ends at its time, a long one is capped, and 0 ends it at once. */
class StandByPauseTest {
    @After fun done() = StandByPause.pauseFor(0, now = 0L)

    @Test fun `a pause holds StandBy off until its time`() {
        StandByPause.pauseFor(10, now = 1_000L)
        assertTrue(StandByPause.paused(now = 1_000L))
        assertTrue(StandByPause.paused(now = 1_000L + 10 * 60_000L - 1))
        assertFalse(StandByPause.paused(now = 1_000L + 10 * 60_000L))
    }

    @Test fun `a forgotten pause can't last the day`() {
        StandByPause.pauseFor(24 * 60, now = 0L)
        assertEquals(StandByPause.MAX_MINUTES * 60_000L, StandByPause.until.longValue)
    }

    @Test fun `zero or less ends a pause`() {
        StandByPause.pauseFor(10, now = 0L)
        StandByPause.pauseFor(0, now = 0L)
        assertFalse(StandByPause.paused(now = 0L))
        StandByPause.pauseFor(10, now = 0L)
        StandByPause.pauseFor(-1, now = 0L)
        assertFalse(StandByPause.paused(now = 0L))
    }

    @Test fun `nothing is paused by default`() = assertFalse(StandByPause.paused(now = 0L))
}
