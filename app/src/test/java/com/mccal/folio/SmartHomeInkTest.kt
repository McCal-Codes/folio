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

    /** Two readings [gap] apart, both [lum]. */
    private fun twice(start: MeasuredHomeInk?, fallbackDark: Boolean, lum: Float, at: Long, gap: Long = HOME_INK_CONFIRM_DELAY_MS) =
        nextMeasuredHomeInk(nextMeasuredHomeInk(start, fallbackDark, lum, at), fallbackDark, lum, at + gap)

    @Test fun `a pale wallpaper brings dark ink once confirmed`() {
        assertEquals(MeasuredHomeInk(dark = true, changedAt = 2_500L), twice(null, fallbackDark = false, lum = pale, at = 0L))
    }

    @Test fun `a dark wallpaper brings white ink once confirmed`() {
        assertFalse(twice(MeasuredHomeInk(dark = true), fallbackDark = false, lum = dark, at = 0L).dark)
        assertFalse(twice(null, fallbackDark = true, lum = dark, at = 0L).dark)
    }

    @Test fun `one reading alone never changes the ink`() {
        val once = nextMeasuredHomeInk(null, fallbackDark = false, luminance = pale, now = 0L)
        assertEquals(MeasuredHomeInk(dark = false, pendingAt = 0L), once)
        assertTrue(nextMeasuredHomeInk(MeasuredHomeInk(dark = true, changedAt = 0L), false, dark, now = 60_000L).dark)
    }

    @Test fun `a second reading too soon does not confirm`() {
        val soon = twice(null, fallbackDark = false, lum = pale, at = 0L, gap = HOME_INK_CONFIRM_GAP_MS - 1)
        assertFalse(soon.dark)
        assertEquals(0L, soon.pendingAt)
        // A third, far enough from the first, does.
        assertTrue(nextMeasuredHomeInk(soon, false, pale, now = HOME_INK_CONFIRM_GAP_MS).dark)
    }

    @Test fun `a disagreeing second reading cancels the change`() {
        val pending = nextMeasuredHomeInk(null, fallbackDark = false, luminance = pale, now = 0L)
        val cancelled = nextMeasuredHomeInk(pending, false, dark, now = 2_500L)
        assertEquals(MeasuredHomeInk(dark = false), cancelled)
        // A reading between the thresholds keeps the ink, so it cancels too.
        assertEquals(MeasuredHomeInk(dark = false), nextMeasuredHomeInk(pending, false, between, now = 2_500L))
        // And the next pale reading starts over rather than confirming.
        assertFalse(nextMeasuredHomeInk(cancelled, false, pale, now = 5_000L).dark)
    }

    @Test fun `a value between the thresholds keeps the ink there is`() {
        assertTrue(twice(MeasuredHomeInk(dark = true, changedAt = 0L), false, between, at = 60_000L).dark)
        assertFalse(twice(MeasuredHomeInk(dark = false, changedAt = 0L), false, between, at = 60_000L).dark)
        // Before any measurement the fallback stands.
        assertFalse(twice(null, fallbackDark = false, lum = between, at = 0L).dark)
        assertTrue(twice(null, fallbackDark = true, lum = between, at = 0L).dark)
    }

    @Test fun `the band keeps the kept ink readable`() {
        assertEquals(.27f, HOME_INK_GO_DARK, 0f)
        assertEquals(.15f, HOME_INK_GO_LIGHT, 0f)
        // Both inks tie at about 0.2, inside the band.
        assertTrue(HOME_INK_GO_LIGHT < .2f && .2f < HOME_INK_GO_DARK)
        // Anywhere in the band the ink that is kept still holds about 3.2:1: white up to GO_DARK, dark ink (about 0.012) down to GO_LIGHT.
        assertTrue(contrastRatio(1f, HOME_INK_GO_DARK) >= 3.2f)
        assertTrue(contrastRatio(.012f, HOME_INK_GO_LIGHT) >= 3.2f)
    }

    @Test fun `the hold time blocks a quick second change`() {
        val first = twice(null, fallbackDark = false, lum = pale, at = 0L)
        assertEquals(MeasuredHomeInk(dark = true, changedAt = 2_500L), first)
        val tooSoon = twice(first, false, dark, at = 3_000L) // confirmed at 5_500, inside the hold
        assertTrue(tooSoon.dark)
        assertEquals(3_000L, tooSoon.pendingAt)
        // Once the hold is over, an agreeing reading changes it.
        val later = nextMeasuredHomeInk(tooSoon, false, dark, now = 2_500L + HOME_INK_HOLD_MS)
        assertEquals(MeasuredHomeInk(dark = false, changedAt = 2_500L + HOME_INK_HOLD_MS), later)
    }

    @Test fun `a measurement that keeps the ink does not restart the hold`() {
        val first = MeasuredHomeInk(dark = true, changedAt = 0L)
        assertEquals(first, nextMeasuredHomeInk(first, false, pale, now = 5_000L))
    }

    @Test fun `alternating readings never change the ink`() {
        var ink: MeasuredHomeInk? = null
        for (step in 0 until 200) {
            ink = nextMeasuredHomeInk(ink, false, if (step % 2 == 0) pale else dark, step * 2_000L)
            assertFalse(ink.dark)
        }
    }

    @Test fun `changes never come faster than the hold`() {
        var ink: MeasuredHomeInk? = null
        var lastChange = Long.MIN_VALUE / 2
        var changes = 0
        for (step in 0 until 300) {
            val now = step * 2_000L // one picture every two seconds, the fastest Smart clock ink takes them
            val next = nextMeasuredHomeInk(ink, false, if ((step / 3) % 2 == 0) pale else dark, now)
            if (ink != null && next.dark != ink.dark) {
                assertTrue(now - lastChange >= HOME_INK_HOLD_MS)
                lastChange = now; changes++
            }
            ink = next
        }
        assertTrue(changes > 0)
    }

    @Test fun `the fade comes in even steps`() {
        assertEquals(0f, steppedBlend(0f), 0f)
        assertEquals(1f, steppedBlend(1f), 0f)
        val values = (0..1000).map { steppedBlend(it / 1000f) }
        assertEquals(HOME_INK_FADE_STEPS + 1, values.distinct().size)
        assertTrue(values.zipWithNext().all { (a, b) -> b >= a })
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
