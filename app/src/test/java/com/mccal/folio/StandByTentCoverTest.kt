package com.mccal.folio

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** StandBy on the cover of a tent: which way it turns. */
class StandByTentCoverTest {
    @Test fun `a tent on the cover turns sideways however StandBy came on`() {
        // The tent's own path into StandBy (an open phone folded on) marks it as the laptop pose.
        assertTrue(standByTurnsSideways(active = true, shown = StandByWay.HALF_OPEN, upright = false, coverTent = true))
        assertTrue(standByTurnsSideways(active = true, shown = StandByWay.TENT, upright = false, coverTent = true))
        assertTrue(standByTurnsSideways(active = true, shown = StandByWay.CHARGING, upright = false, coverTent = true))
        assertFalse(standByTurnsSideways(active = true, shown = StandByWay.TENT, upright = true, coverTent = true))
        assertFalse(standByTurnsSideways(active = false, shown = StandByWay.TENT, upright = false, coverTent = true))
    }

    @Test fun `outside a tent the turn is as it was`() {
        assertFalse(standByTurnsSideways(active = true, shown = StandByWay.HALF_OPEN, upright = false, coverTent = false))
        assertTrue(standByTurnsSideways(active = true, shown = StandByWay.CHARGING, upright = false, coverTent = false))
        assertFalse(standByTurnsSideways(active = true, shown = StandByWay.CHARGING, upright = true, coverTent = false))
    }
}
