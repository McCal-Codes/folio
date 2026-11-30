package com.mccal.folio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Home's text ink from Smart clock ink's measurement: hysteresis, a hold after each change, and no effect off Automatic. */
class SmartHomeInkTest {
    private val pale = .7f
    private val dark = .03f
    private val between = (HOME_INK_GO_DARK + HOME_INK_GO_LIGHT) / 2f

    @Test fun `a pale wallpaper brings dark ink`() {
        assertTrue(nextMeasuredHomeInk(null, fallbackDark = false, luminance = pale, now = 0L).dark)
    }

    @Test fun `a dark wallpaper brings white ink`() {
        assertFalse(nextMeasuredHomeInk(MeasuredHomeInk(dark = true), fallbackDark = false, luminance = dark, now = 0L).dark)
        assertFalse(nextMeasuredHomeInk(null, fallbackDark = true, luminance = dark, now = 0L).dark)
    }

    @Test fun `a value between the thresholds keeps the ink there is`() {
        assertTrue(nextMeasuredHomeInk(MeasuredHomeInk(dark = true, changedAt = 0L), false, between, now = 60_000L).dark)
        assertFalse(nextMeasuredHomeInk(MeasuredHomeInk(dark = false, changedAt = 0L), false, between, now = 60_000L).dark)
        // Before any measurement the fallback stands.
        assertFalse(nextMeasuredHomeInk(null, fallbackDark = false, luminance = between, now = 0L).dark)
        assertTrue(nextMeasuredHomeInk(null, fallbackDark = true, luminance = between, now = 0L).dark)
    }

    @Test fun `the thresholds sit on either side of where both inks tie`() {
        // White and dark ink hold the same contrast at about 0.19.
        assertTrue(HOME_INK_GO_LIGHT < .19f && .19f < HOME_INK_GO_DARK)
        assertEquals(.3f, HOME_INK_GO_DARK, 0f)
        assertEquals(.1f, HOME_INK_GO_LIGHT, 0f)
    }

    @Test fun `the hold time blocks a quick second change`() {
        val first = nextMeasuredHomeInk(null, fallbackDark = false, luminance = pale, now = 1_000L)
        assertEquals(MeasuredHomeInk(dark = true, changedAt = 1_000L), first)
        val tooSoon = nextMeasuredHomeInk(first, false, dark, now = 1_000L + HOME_INK_HOLD_MS - 1)
        assertEquals(first, tooSoon)
        val later = nextMeasuredHomeInk(first, false, dark, now = 1_000L + HOME_INK_HOLD_MS)
        assertEquals(MeasuredHomeInk(dark = false, changedAt = 1_000L + HOME_INK_HOLD_MS), later)
    }

    @Test fun `a measurement that keeps the ink does not restart the hold`() {
        val first = MeasuredHomeInk(dark = true, changedAt = 0L)
        assertEquals(first, nextMeasuredHomeInk(first, false, pale, now = 5_000L))
    }

    @Test fun `alternating readings never flip the ink faster than the hold`() {
        var ink: MeasuredHomeInk? = null
        var changes = 0
        var lastChange = Long.MIN_VALUE / 2
        for (step in 0 until 200) {
            val now = step * 2_000L // one picture every two seconds, the fastest Smart clock ink takes them
            val next = nextMeasuredHomeInk(ink, false, if (step % 2 == 0) pale else dark, now)
            if (ink != null && next.dark != ink.dark) {
                assertTrue(now - lastChange >= HOME_INK_HOLD_MS)
                lastChange = now; changes++
            }
            ink = next
        }
        assertTrue(changes > 0)
    }

    @Test fun `service off gives today's answer`() {
        // No measurement (the service is off, or Android's wallpaper is not behind Home) is exactly the old two-argument answer.
        for (setting in listOf("AUTO", "LIGHT", "DARK")) for (prefers in listOf(false, true))
            assertEquals(homeInkFor(setting, prefers), homeInkFor(setting, prefers, measuredDark = null))
        assertFalse(homeInkFor("AUTO", false, null).dark)
        assertTrue(homeInkFor("AUTO", true, null).dark)
    }

    @Test fun `Automatic follows the measurement`() {
        assertTrue(homeInkFor("AUTO", false, measuredDark = true).dark)
        assertFalse(homeInkFor("AUTO", true, measuredDark = false).dark)
    }

    @Test fun `Light and Dark ignore the measurement`() {
        assertFalse(homeInkFor("LIGHT", false, measuredDark = true).dark)
        assertTrue(homeInkFor("DARK", false, measuredDark = false).dark)
    }

    @Test fun `the blend follows the ink when not fading`() {
        assertEquals(HomeInk(dark = true).primary, HomeInk(dark = true, blend = 1f).primary)
        assertEquals(androidx.compose.ui.graphics.Color.White, HomeInk(dark = false).primary)
        assertEquals(FolioColors.SecondaryBackground, HomeInk(dark = true).primary)
    }

    @Test fun `the median ignores a minority of outliers`() {
        // Ten wallpaper tiles and three bright icon tiles: the wallpaper decides.
        assertEquals(.05f, median(List(10) { .05f } + List(3) { .9f })!!, 0f)
        assertEquals(null, median(emptyList()))
        assertEquals(.5f, median(listOf(0f, 1f))!!, 0f)
    }

    @Test fun `the tiles stay above the dock and inside the screen`() {
        assertTrue(HomeTextTiles.isNotEmpty())
        for (t in HomeTextTiles) assertTrue(t.left >= 0f && t.right <= 1f && t.top >= 0f && t.bottom <= .9f + 1e-4f)
    }
}
