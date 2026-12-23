package com.mccal.folio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A step that waits says what it waits for and, past a few seconds, for how long: never a bare spinner, never a guess. */
class MarketNamedWaitTest {
    private fun connecting(waitedMs: Long) = MarketProgress(MarketProgress.Phase.CONNECTING, startedAt = 10_000, now = 10_000 + waitedMs)

    @Test fun `a start under three seconds says nothing yet`() {
        assertNull(connecting(2_999).wording)
    }

    @Test fun `waiting for the source counts whole seconds from three`() {
        assertEquals(MarketProgress.Wording.WaitingForSource(3), connecting(3_000).wording)
        assertEquals(MarketProgress.Wording.WaitingForSource(12), connecting(12_900).wording)
    }

    @Test fun `the same progress read at a later clock counts on`() {
        assertEquals(MarketProgress.Wording.WaitingForSource(7), connecting(0).at(17_000).wording)
    }

    @Test fun `a download of unknown size says downloading with the seconds, and a known one keeps its estimate`() {
        val unknown = MarketProgress(MarketProgress.Phase.DOWNLOADING, bytes = 500, total = -1, startedAt = 10_000, now = 25_000)
        assertEquals(MarketProgress.Wording.Downloading(15), unknown.wording)
        val known = MarketProgress(MarketProgress.Phase.DOWNLOADING, bytes = 500, total = 1_000, startedAt = 10_000, now = 11_000)
        assertEquals(MarketProgress.Wording.NearlyDone, known.wording)
    }

    @Test fun `applying keeps its own words`() {
        assertEquals(MarketProgress.Wording.Applying, MarketProgress(MarketProgress.Phase.APPLYING, startedAt = 1, now = 90_000).wording)
    }
}
