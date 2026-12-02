package com.mccal.folio

import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * One change at a time: a batch asked for while something else holds the slot is refused, and says so by returning
 * false, which the store turns into "Something else is installing" rather than closing the sheet on nothing (PR 703 review).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MarketWorkBusyTest {
    @Test fun `a batch asked for while another runs is refused, and the slot frees when it ends`() {
        val hold = CompletableDeferred<Unit>()
        try {
            assertTrue(MarketWork.batch("dev.test.first", "failed") { hold.await(); MarketSession.BatchEnd.NotDone("first") })
            assertTrue(MarketWork.busy)
            assertFalse("the second Confirm must not run", MarketWork.batch("dev.test.second", "failed") { error("must not run") })
            assertFalse("nor a single Get", MarketWork.install("dev.test.third", "Third", "failed") { error("must not run") })
        } finally {
            hold.complete(Unit)
            shadowOf(android.os.Looper.getMainLooper()).idle()
            MarketWork.takenBatch()
        }
        assertFalse(MarketWork.busy)
    }
}
