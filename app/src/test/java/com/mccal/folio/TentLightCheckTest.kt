package com.mccal.folio

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Folio Dev's record of why the tent's light came on or didn't. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TentLightCheckTest {
    @After fun clear() { TentLightLog.on = false; TentLightLog.lines.clear(); TentLightLog.needs.value = emptyList() }

    @Test fun `only Folio Dev keeps a record, newest first, and not without end`() {
        TentLightLog.add("in Folio itself")
        assertTrue(TentLightLog.lines.isEmpty())
        TentLightLog.on = true
        repeat(100) { TentLightLog.add("step $it") }
        assertEquals(60, TentLightLog.lines.size)
        assertTrue(TentLightLog.lines.first().endsWith("step 99"))
    }

    @Test fun `what is missing is named`() {
        val off = StandByWays(halfOpen = false, charging = false, tent = false)
        fun missing(package2: Boolean = true, light: Boolean = true, ways: StandByWays = off.copy(tent = true), charging: Boolean = false, battery: Int = 80, home: Boolean = true, rival: Boolean = false) =
            tentLightNeeds(package2, light, ways, charging, battery, home, rival).count { !it.second }
        assertEquals(0, missing())
        assertEquals(1, missing(package2 = false))
        assertEquals(1, missing(light = false))
        assertEquals(1, missing(ways = off))
        assertEquals("charging is a way only on the charger", 1, missing(ways = off.copy(charging = true)))
        assertEquals(0, missing(ways = off.copy(charging = true), charging = true))
        assertEquals(1, missing(battery = 5))
        assertEquals(1, missing(home = false))
        assertEquals("another app wants the same screen", 1, missing(rival = true))
    }

    @Test fun `the copied record says what is missing above the steps`() {
        TentLightLog.on = true
        TentLightLog.needs.value = listOf("This app is the Home app" to false) // english-only
        TentLightLog.add("Both screens came on") // english-only
        val text = TentLightLog.text()
        assertTrue(text.startsWith("NO   This app is the Home app"))
        assertTrue(text.trimEnd().endsWith("Both screens came on"))
        assertFalse(text.contains("yes"))
    }

    @Test fun `a line of the record says what StandBy saw and why it isn't watching`() {
        val lit = TentLightMoment(onCover = false, active = true, watching = false, blocked = false, dismissed = false,
            table = TableSide(down = true, near = true), fromTent = true, bothOn = true, lit = true)
        assertEquals("Inner, StandBy on, may be a tent, just out of a tent, inside faces down, both screens on, LIGHT ON", lit.words(homeInFront = true, locked = false))
        val off = TentLightMoment(onCover = false, active = false, watching = false, blocked = false, dismissed = false, table = TableSide(), fromTent = false, bothOn = false, lit = false)
        assertEquals("Inner, StandBy off, not watching (the phone is locked)", off.words(homeInFront = false, locked = true))
        assertEquals("Inner, StandBy off, not watching (another app or window is in front)", off.words(homeInFront = false, locked = false))
        assertEquals("Inner, StandBy off, watching", off.copy(watching = true).words(homeInFront = true, locked = false))
    }
}
