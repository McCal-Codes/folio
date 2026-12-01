package com.mccal.folio

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Dual-screen fold: the parts that can be checked without a Fold. Whether a phone lights its cover during a fold is a hardware
 * question the probe answers (DualScreenFold.kt); these hold the rules that keep the fold as it was whenever it does not.
 */
class DualScreenFoldTest {
    @After fun free() {
        RearPresentation.release(RearPresentation.Holder.FOLD)
        RearPresentation.release(RearPresentation.Holder.STANDBY)
    }

    @Test fun `the option and the probe are off until asked`() {
        assertEquals(DualFoldOptions(on = false, probe = false), DualFoldOptions())
    }

    @Test fun `Home carries on from the preview only when the preview was really on the cover`() {
        assertEquals(.3f, dualFoldSeed(becameVisible = true, drewThisFold = true, lastDrawnM = .3f, msSinceEnded = null)!!, 0f)
        assertNull("the window never became visible", dualFoldSeed(false, true, .3f, null))
        assertNull("no frame was drawn in this fold", dualFoldSeed(true, false, .3f, null))
        assertNull("nothing drawn yet", dualFoldSeed(true, true, -1f, null))
        assertEquals("never stronger than the cover's own start", 1f, dualFoldSeed(true, true, 1.4f, null)!!, 0f)
    }

    @Test fun `a session Android ended just before the switch still hands over, an old one does not`() {
        assertEquals(.1f, dualFoldSeed(true, true, .1f, msSinceEnded = 120L)!!, 0f)
        assertNull(dualFoldSeed(true, true, .1f, msSinceEnded = SEED_AFTER_END_MS + 1))
        assertNull("never started", dualFoldSeed(true, true, .1f, msSinceEnded = Long.MAX_VALUE))
    }

    @Test fun `a seeded cover joins its usual fade where it already looks the same`() {
        for (byProgress in listOf(false, true)) for (seed in listOf(.05f, .2f, .5f, .8f)) {
            val start = coverFocusStartFor(seed, byProgress)
            assertTrue("inside the fade", start in 0f..1f)
            assertEquals("the fade is at the seed there (byProgress=$byProgress)", seed, coverFocusM(start, byProgress), .002f)
        }
    }

    @Test fun `a full strength seed plays the whole fade and a clean one plays none`() {
        for (byProgress in listOf(false, true)) {
            assertEquals(0f, coverFocusStartFor(1f, byProgress), 0f)
            assertEquals(1f, coverFocusStartFor(0f, byProgress), 0f)
        }
    }

    @Test fun `the cover's fade only falls, so the join is the one place`() {
        for (byProgress in listOf(false, true)) {
            var last = coverFocusM(0f, byProgress)
            for (i in 1..100) { val now = coverFocusM(i / 100f, byProgress); assertTrue(now <= last + 1e-6f); last = now }
            assertEquals(0f, coverFocusM(1f, byProgress), 1e-4f)
        }
    }

    @Test fun `the cover is full while more than half open and clean at closed`() {
        assertEquals(1f, coverBuildAtAngle(estimatedClosingAngle(0f)), 0f)
        assertEquals(1f, coverBuildAtAngle(estimatedClosingAngle(.5f)), 0f)
        assertEquals(0f, coverBuildAtAngle(estimatedClosingAngle(1f)), 0f)
        // Between the steps it only clears, never comes back.
        var last = 1f
        for (i in 50..100) { val now = coverBuildAtAngle(estimatedClosingAngle(i / 100f)); assertTrue(now <= last); last = now }
    }

    @Test fun `an estimate outside the fold stays inside the hinge's range`() {
        assertEquals(180f, estimatedClosingAngle(-1f), 0f)
        assertEquals(0f, estimatedClosingAngle(3f), 0f)
    }

    @Test fun `the fold never takes the rear screen from StandBy`() {
        assertTrue(RearPresentation.claim(RearPresentation.Holder.STANDBY))
        assertFalse(RearPresentation.claim(RearPresentation.Holder.FOLD))
        assertEquals(RearPresentation.Holder.STANDBY, RearPresentation.current)
    }

    @Test fun `StandBy asking ends the fold's session`() {
        var revoked = 0
        assertTrue(RearPresentation.claim(RearPresentation.Holder.FOLD) { revoked++ })
        assertTrue(RearPresentation.claim(RearPresentation.Holder.STANDBY))
        assertEquals(1, revoked)
        assertEquals(RearPresentation.Holder.STANDBY, RearPresentation.current)
    }

    @Test fun `a release by someone who does not hold the screen changes nothing`() {
        assertTrue(RearPresentation.claim(RearPresentation.Holder.STANDBY))
        RearPresentation.release(RearPresentation.Holder.FOLD)
        assertEquals(RearPresentation.Holder.STANDBY, RearPresentation.current)
        RearPresentation.release(RearPresentation.Holder.STANDBY)
        assertNull(RearPresentation.current)
        assertTrue(RearPresentation.claim(RearPresentation.Holder.FOLD))
    }

    @Test fun `the phone's answer reads the same whatever the library calls it`() {
        assertEquals(RearAreaStatus.NO_AREA, RearAreaStatus.of(false, null))
        assertEquals(RearAreaStatus.UNSUPPORTED, RearAreaStatus.of(true, null))
        assertEquals(RearAreaStatus.UNSUPPORTED, RearAreaStatus.of(true, "UNSUPPORTED"))
        assertEquals(RearAreaStatus.UNAVAILABLE, RearAreaStatus.of(true, "UNAVAILABLE"))
        assertEquals(RearAreaStatus.AVAILABLE, RearAreaStatus.of(true, "AVAILABLE"))
        assertEquals(RearAreaStatus.ACTIVE, RearAreaStatus.of(true, "ACTIVE"))
    }
}
