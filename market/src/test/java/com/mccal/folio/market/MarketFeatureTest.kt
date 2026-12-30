package com.mccal.folio.market

import org.junit.Assert.assertTrue
import org.junit.Test

/** Who sees the Market: since 0.7.0-beta.10 everyone, on any build, with or without a supporter's code. */
class MarketFeatureTest {
    @Test fun `Folio Dev shows the Market`() {
        assertTrue(MarketFeature.isEnabled("com.mccal.folio.dev"))
    }

    @Test fun `the signed release shows it to everyone from 0_7_0 beta 10`() {
        assertTrue(MarketFeature.RELEASED)
        assertTrue(MarketFeature.isEnabled("com.mccal.folio"))
        assertTrue(MarketFeature.isEnabled("com.mccal.folio", hasEarlyCode = false))
    }

    @Test fun `a supporter's code still opens it`() {
        assertTrue(MarketFeature.isEnabled("com.mccal.folio", hasEarlyCode = true))
    }
}
