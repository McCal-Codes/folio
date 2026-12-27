package com.mccal.folio

import org.junit.Assert.assertEquals
import org.junit.Test

/** StandBy on any phone: the laptop pose with a fold, the tent with a hinge sensor, the charger's once its gate is open. */
class StandByPhonesTest {
    @Test fun `a phone without a fold is offered charging on its side only`() {
        assertEquals(listOf(StandByWay.CHARGING), standByWaysOffered(folds = false, hinge = false, chargingOpen = true))
    }

    @Test fun `a fold is offered all three, in Settings order`() {
        assertEquals(listOf(StandByWay.HALF_OPEN, StandByWay.CHARGING, StandByWay.TENT), standByWaysOffered(folds = true, hinge = true, chargingOpen = true))
    }

    @Test fun `before the gate opens, a fold keeps the laptop pose and a phone without one has nothing to show`() {
        assertEquals(listOf(StandByWay.HALF_OPEN), standByWaysOffered(folds = true, hinge = true, chargingOpen = false))
        assertEquals(emptyList<StandByWay>(), standByWaysOffered(folds = false, hinge = false, chargingOpen = false))
    }

    @Test fun `a fold without a hinge sensor keeps the laptop pose and charging, but not the tent`() {
        assertEquals(listOf(StandByWay.HALF_OPEN, StandByWay.CHARGING), standByWaysOffered(folds = true, hinge = false, chargingOpen = true))
    }
}
