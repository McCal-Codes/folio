package com.mccal.folio

import org.junit.Assert.assertEquals
import org.junit.Test

/** The widget picker grows back out over Home's padding so it reaches the screen's edges. */
class PickerBleedTest {
    @Test fun `grows by the insets on both axes`() {
        val bleed = PickerBleed(left = 0, top = 95, right = 0, bottom = 40)
        assertEquals(2448, bleed.width(2448))
        assertEquals(1848, bleed.height(1713))
    }

    @Test fun `side strips grow the width`() {
        assertEquals(1000, PickerBleed(30, 0, 20, 0).width(950))
    }

    @Test fun `no insets leaves the size alone`() {
        assertEquals(500, PickerBleed.NONE.width(500))
        assertEquals(800, PickerBleed.NONE.height(800))
    }
}
