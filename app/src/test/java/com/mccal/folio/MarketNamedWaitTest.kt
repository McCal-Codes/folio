package com.mccal.folio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlinx.coroutines.CompletableDeferred
import com.mccal.folio.market.InstallResult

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

/** Only an install that goes to a source waits on one: a built-in package or a file starts as Applying and never says it waits for a source. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MarketInstallStartTest {
    private fun startAndFinish(connects: Boolean): MarketProgress.Phase? {
        val hold = CompletableDeferred<Unit>()
        try {
            assertEquals(true, MarketWork.install("dev.test.start", "Start", "failed", connects = connects) { hold.await(); InstallResult.Failed(InstallResult.Reason.APPLY, "x") })
            return MarketWork.progress?.phase
        } finally {
            hold.complete(Unit)
            shadowOf(android.os.Looper.getMainLooper()).idle()
            MarketWork.taken()
        }
    }

    @Test fun `an install that is not a download starts as applying and never waits for a source`() {
        assertEquals(MarketProgress.Phase.APPLYING, startAndFinish(connects = false))
    }

    @Test fun `an install from a source starts by waiting for it`() {
        assertEquals(MarketProgress.Phase.CONNECTING, startAndFinish(connects = true))
    }
}
