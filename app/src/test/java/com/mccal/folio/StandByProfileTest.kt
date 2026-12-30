package com.mccal.folio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Each posture's own clock ([StandByProfiles]), and how it lives with the tweak's one clock for all of them. */
class StandByProfileTest {
    private val tent = StandByPosture.TENT
    private val book = StandByPosture.BOOK

    private fun saved(vararg picks: Pair<String, String>, from: Map<String, Map<String, String>> = emptyMap()) =
        TweakOptions.change(from, STANDBY2_ID, picks.toMap())
    private fun Map<String, Map<String, String>>.style(posture: StandByPosture) = StandByProfiles.style(
        this[STANDBY2_ID].orEmpty(), posture,
        StandByClockLook.valueOf(TweakOptions.value(this, STANDBY2_ID, "clock").uppercase()), TweakOptions.value(this, STANDBY2_ID, "clockColor"),
    )

    @Test fun `a posture nobody edited follows the tweak's clock and color`() {
        val options = saved("clock" to "bold", "clockColor" to "mint")
        for (posture in StandByPosture.entries) assertEquals(StandByStyle(StandByClockLook.BOLD, "mint"), options.style(posture))
    }

    @Test fun `a clock picked in a tent stays in the tent`() {
        val options = saved(StandByProfiles.pickClock(tent, StandByClockLook.NIXIE))
        assertEquals(StandByClockLook.NIXIE, options.style(tent).clock)
        assertEquals(StandByClockLook.THIN, options.style(book).clock)
    }

    @Test fun `trying another clock and coming back loses nothing`() {
        val bold = StandByClockLook.BOLD
        val first = saved(
            StandByProfiles.pickClock(tent, bold), StandByProfiles.pickColor(tent, bold, "coral"),
            StandByProfiles.pickFont(tent, bold, StandByFont.SERIF), StandByProfiles.pickSize(tent, bold, 120),
        )
        val away = saved(StandByProfiles.pickClock(tent, StandByClockLook.FLIP), from = first)
        assertEquals(StandByStyle(StandByClockLook.FLIP, "white"), away.style(tent))
        val back = saved(StandByProfiles.pickClock(tent, bold), from = away)
        assertEquals(StandByStyle(bold, "coral", StandByFont.SERIF, 120), back.style(tent))
    }

    @Test fun `a posture's clock is kept even when it matches the tweak's default`() {
        val options = saved(StandByProfiles.pickClock(tent, StandByClockLook.THIN))
        assertEquals("thin", options[STANDBY2_ID]?.get("tent.clock"))
    }

    @Test fun `a clock chosen in Settings reaches a posture that was edited, and leaves its colors`() {
        val nixie = StandByClockLook.NIXIE
        val edited = saved(StandByProfiles.pickClock(tent, nixie), StandByProfiles.pickColor(tent, StandByClockLook.BOLD, "coral"))
        val after = TweakOptions.set(edited, STANDBY2_ID, "clock", "bold")
        assertEquals(StandByStyle(StandByClockLook.BOLD, "coral"), after.style(tent))
        assertEquals("white", TweakOptions.set(after, STANDBY2_ID, "clockColor", "white").style(tent).color)
    }

    @Test fun `sizes go in steps and stop at both ends`() {
        fun size(percent: Int) = StandByProfiles.pickSize(tent, StandByClockLook.THIN, percent).second
        assertEquals(listOf("60", "60", "100", "110", "140"), listOf(10, 64, 96, 105, 900).map(::size))
    }

    @Test fun `a name or a value this build doesn't know is dropped, the rest stays`() {
        val known = mapOf("tent.clock" to "bold", "tent.bold.size" to "120", "book.thin.font" to "mono", "clock" to "flip")
        val unknown = mapOf("tent.clock2" to "bold", "stand.clock" to "bold", "tent.p2.clock" to "bold", "tent.bold.size" to "121",
            "tent.sundial.color" to "white", "book.clock" to "sundial", "tent.bold.color" to "#FFFFFF", "." to "x", "tent." to "bold")
        assertEquals(known, TweakOptions.replace(emptyMap(), STANDBY2_ID, known)[STANDBY2_ID])
        assertNull(TweakOptions.replace(emptyMap(), STANDBY2_ID, unknown)[STANDBY2_ID])
        assertNull("only StandBy 2 has postures", TweakOptions.replace(emptyMap(), "dockMagnify", known)["dockMagnify"])
    }

    // --- tents and Flip phones ---

    private val ways = StandByWays(halfOpen = true, charging = true, tent = true)

    @Test fun `a tent on its charger is still a tent`() {
        val tentOnPower = StandByPostureSignals(widthDp = 840f, heightDp = 390f, way = StandByWay.CHARGING, tentState = true)
        assertEquals(StandByPosture.TENT, resolveStandByPosture(tentOnPower))
        assertEquals("lying on its side, not a tent", StandByPosture.LANDSCAPE, resolveStandByPosture(tentOnPower.copy(tentState = false, hingeHalfway = true)))
    }

    @Test fun `a Flip stands as a tent upright, and a Fold only on its side`() {
        val upright = StandBySignals(still = true, onCover = true, tentState = true, sideways = false)
        assertNull(standByWay(ways, upright))
        assertEquals(StandByWay.TENT, standByWay(ways, upright.copy(flip = true)))
    }

    @Test fun `a half-open Flip is never taken for a tent`() {
        // Its inside screen is phone-sized, so size alone reads it as a cover screen.
        val inside = StandBySignals(halfOpen = true, hingeHalfway = true, onCover = true, sideways = true, still = true, flip = true)
        assertEquals(StandByWay.HALF_OPEN, standByWay(ways, inside))
        assertNull("the half-open switch is off", standByWay(ways.copy(halfOpen = false, charging = false), inside))
    }

    @Test fun `a Flip's own shapes`() {
        fun flip(w: Int, h: Int, crease: Boolean? = null, tent: Boolean? = null) = resolveStandByPosture(
            StandByPostureSignals(w.toFloat(), h.toFloat(), hingeHalfway = true, halfOpenVerticalCrease = crease, tentState = tent, flip = true))
        assertEquals("laptop, over Home", StandByPosture.TABLETOP, flip(412, 1004, crease = false))
        assertEquals("on its side, over Home", StandByPosture.BOOK, flip(1004, 412, crease = true))
        assertEquals("laptop, screen saver", StandByPosture.TABLETOP, flip(412, 1004))
        assertEquals("on its side, screen saver", StandByPosture.BOOK, flip(1004, 412))
        assertEquals("tent, cover screen a little taller than wide", StandByPosture.TENT, flip(360, 374))
        assertEquals("tent, as the phone calls it", StandByPosture.TENT, flip(424, 384, tent = true))
    }

    @Test fun `the Fold's shapes are as they were`() {
        assertEquals(StandByPosture.TENT, resolveStandByPosture(StandByPostureSignals(840f, 390f, hingeHalfway = true)))
        assertEquals(StandByPosture.PORTRAIT, resolveStandByPosture(StandByPostureSignals(411f, 840f, hingeHalfway = true)))
        assertFalse(StandByPostureSignals(1f, 1f).flip)
        assertTrue(StandByPosture.entries.map { it.label }.toSet().size == StandByPosture.entries.size)
    }
}
