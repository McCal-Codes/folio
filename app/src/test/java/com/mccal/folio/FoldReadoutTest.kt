package com.mccal.folio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The developer Fold page says what StandBy decides, and why, in plain words. */
class FoldReadoutTest {
    private val ways = StandByWays(halfOpen = true, charging = true, tent = true)

    @Test fun `it names the way StandBy would start`() {
        assertEquals("would start: half open", FoldReadout.decision(FoldReading(ways = ways, signals = StandBySignals(halfOpen = true))))
        val tent = StandBySignals(onCover = true, tentState = true, sideways = true, still = true)
        assertEquals("would start: tent", FoldReadout.decision(FoldReading(ways = ways, signals = tent)))
    }

    @Test fun `it names the one thing StandBy waits for`() {
        val unsettled = StandBySignals(onCover = true, tentState = true, sideways = true)
        assertEquals("waiting for still (tent)", FoldReadout.decision(FoldReading(ways = ways.copy(halfOpen = false), signals = unsettled)))
        assertEquals("every way is off", FoldReadout.decision(FoldReading()))
    }

    @Test fun `what the phone doesn't say is never a number`() {
        val rows = FoldReadout.rows(FoldReading()).toMap()
        assertEquals("not reported", rows["Hinge"])
        assertEquals("not reported", rows["Device state"])
        assertEquals("not reported", rows["Gravity x, y, z"])
    }

    @Test fun `the copied text has every row and the changes`() {
        val text = FoldReadout.text(FoldReading(hinge = 90f, deviceState = "TENT"), listOf("0:03  90°"))
        assertTrue(text, "Hinge: 90°" in text && "Device state: TENT" in text && text.endsWith("0:03  90°"))
    }

    @Test fun `a wandering motion sensor isn't a change`() {
        val a = FoldReading(hinge = 90f, gravity = Triple(1f, 2f, 3f))
        assertEquals(FoldReadout.change(a), FoldReadout.change(a.copy(gravity = Triple(1.2f, 2f, 3f))))
        assertFalse(FoldReadout.change(a) == FoldReadout.change(a.copy(hinge = 180f)))
    }

    @Test fun `the device state's name is read from what Android prints`() {
        assertEquals("TENT", DeviceStateTent.name("DeviceState{identifier=4, name='TENT', app_accessible=true}"))
        assertNull(DeviceStateTent.name("something else"))
        assertNull(DeviceStateTent.name(null))
    }
}
