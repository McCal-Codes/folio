package com.mccal.folio

import com.mccal.folio.duet.DuetClip
import com.mccal.folio.duet.DuetMotionMath
import com.mccal.folio.duet.DuetStyles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Duo Clip's curves, as measured from the 16 Nov 2026 Duo clip (see DuetClip). */
class DuetClipTest {
    private fun easeInOutSine(t: Float) = (-(Math.cos(Math.PI * t) - 1) / 2).toFloat()
    /** The strength FoldTransition drives the effect with at a given share of the fold. */
    private fun strength(progress: Float) = easeInOutSine(progress) * DuetClip.HOLD

    @Test fun `progress takes the ease back out, even for a fold that has only just begun`() {
        for (p in listOf(.005f, .02f, .1f, .25f, .5f, .75f, .99f)) assertEquals(p, DuetClip.progress(strength(p)), 1e-4f)
        assertEquals(0f, DuetClip.progress(0f), 1e-6f)
        assertEquals("past the held strength it stays closed, not NaN", 1f, DuetClip.progress(5f), 1e-6f)
        assertEquals(0f, DuetClip.progress(-1f), 1e-6f)
    }

    @Test fun `strength is the inverse of progress, so a fade can be timed in how far the fold has gone`() {
        for (i in 0..20) { val p = i / 20f; assertEquals(p, DuetClip.progress(DuetClip.strength(p)), 1e-4f) }
        assertEquals(0f, DuetClip.strength(0f), 0f)
        assertEquals("closed is the held strength", DuetClip.HOLD, DuetClip.strength(1f), 1e-6f)
        assertEquals(DuetClip.HOLD, DuetClip.strength(2f), 1e-6f)
    }

    @Test fun `the blur comes up to half within about 7 degrees, and is full by about 22 degrees`() {
        assertEquals(0f, DuetClip.blur(0f), 0f)
        assertEquals(0f, DuetClip.blur(DuetClip.BLUR_FROM), 0f)
        assertEquals(DuetClip.BLUR_JUMP, DuetClip.blur(DuetClip.BLUR_JUMP_AT), 1e-6f)
        assertEquals(1f, DuetClip.blur(DuetClip.BLUR_FULL_AT), 1e-6f)
        assertEquals(1f, DuetClip.blur(.9f), 0f)
        assertTrue("nearly half the blur is there by 6 degrees", DuetClip.blur(.033f) > .4f)
    }

    @Test fun `the shade starts at the outer edge and the hinge strip keeps its light longer`() {
        assertEquals(0f, DuetClip.shade(0f, 1f), 0f)
        assertTrue("a degree or two in, the shade has barely begun", DuetClip.shade(.01f, 1f) < .12f)
        val a = .19f
        assertTrue("outer edge is about four fifths dark at 34 degrees", DuetClip.shade(a, 1f) > .75f)
        assertTrue("the middle is about half dark", DuetClip.shade(a, .4f) in .3f..DuetClip.shade(a, 1f))
        assertEquals("the strip next to the hinge is untouched", 0f, DuetClip.shade(a, 0f), 0f)
        assertEquals(DuetClip.SHADE_PEAK, DuetClip.shade(1f, 0f), 1e-6f)
        assertEquals("closed, the whole half is black", DuetClip.SHADE_PEAK, DuetClip.shade(1f, .5f), 1e-6f)
    }

    @Test fun `the reflection shows only while the half is most of the way over, and fades toward the outer edge`() {
        assertEquals(0f, DuetClip.reflect(0f, 0f), 0f)
        assertEquals(0f, DuetClip.reflect(.1f, 0f), 0f)
        assertEquals("gone by the time it is nearly closed", 0f, DuetClip.reflect(.7f, 0f), 0f)
        assertEquals(DuetClip.REFLECT_PEAK, DuetClip.reflect(.37f, 0f), 1e-6f)
        assertTrue(DuetClip.reflect(.37f, .5f) < DuetClip.reflect(.37f, 0f))
        assertEquals("nothing at the outer edge", 0f, DuetClip.reflect(.37f, 1f), 1e-6f)
        // Opening starts where the Fold8 lights its panel (about 125 degrees), already inside the window.
        assertTrue(DuetClip.reflect(DuetClip.progress(DuetStyles.CLIP.startAt), 0f) > .3f)
    }

    @Test fun `the curves only ever rise with the fold`() {
        for (edge in listOf(0f, .12f, .4f, .8f, 1f)) {
            var blur = 0f; var shade = 0f
            for (i in 0..200) {
                val p = i / 200f
                assertTrue(DuetClip.blur(p) >= blur - 1e-6f); assertTrue(DuetClip.shade(p, edge) >= shade - 1e-6f)
                blur = DuetClip.blur(p); shade = DuetClip.shade(p, edge)
            }
        }
    }

    @Test fun `the opening frame, at the Fold8's panel, is fully blurred and the outer edge is dark`() {
        val start = DuetClip.progress(DuetStyles.CLIP.startAt)
        assertEquals("the Fold8's panel lights at 125 degrees, 30% folded", .30f, start, .02f)
        assertEquals(1f, DuetClip.blur(start), 0f)
        assertTrue(DuetClip.shade(start, 1f) > .85f)
        assertTrue("the hinge strip is still lit", DuetClip.shade(start, .05f) < .4f)
    }

    @Test fun `the cover keeps the first curves, and they are what a call without a tune gives`() {
        for (p in listOf(0f, .05f, .2f, .5f, 1f)) for (edge in listOf(0f, .3f, 1f)) {
            assertEquals(DuetClip.shade(p, edge), DuetClip.shade(p, edge, DuetClip.COVER), 0f)
            assertEquals(DuetClip.reflect(p, edge), DuetClip.reflect(p, edge, DuetClip.COVER), 0f)
        }
        assertEquals(DuetClip.blur(.05f), DuetClip.blur(.05f, DuetClip.COVER), 0f)
        assertEquals("closed, the cover is black", DuetClip.SHADE_PEAK, DuetClip.shade(1f, .5f, DuetClip.COVER), 1e-6f)
    }

    /** Light the open screen's folding half keeps in one tenth of the screen, [band] 0 at the outer edge, as a screen recording would show it. */
    private fun openLight(progress: Float, band: Int): Float {
        var sum = 0.0
        for (i in 0 until 24) {
            val edge = 1f - (band + (i + .5f) / 24f) / 5f
            sum += Math.pow(1.0 - DuetClip.lifted(DuetClip.shade(progress, edge, DuetClip.OPEN), edge), 2.2)
        }
        return (100.0 * sum / 24).toFloat()
    }

    @Test fun `the open screen dims at the pace of the Duo recording`() {
        // McCal's Duo screen recording, light kept % in the folding half's four outer tenths of the screen, 0.1, 0.3 and 0.5 s into a fold.
        // The fifth tenth is left out: the layer fades out across the hinge there, which only the shader draws.
        val duo = mapOf(100 to listOf(72f, 82f, 88f, 91f), 300 to listOf(44f, 61f, 70f, 77f), 500 to listOf(29f, 43f, 54f, 63f))
        for ((ms, bands) in duo) for ((band, want) in bands.withIndex())
            assertEquals("$ms ms, band $band", want, openLight(ms / 1300f, band), 10f)
    }

    @Test fun `the open screen is still dimming when the phone shuts, and nothing waits beside the hinge`() {
        assertTrue("the strip by the hinge has begun by half way", DuetClip.shade(.5f, 0f, DuetClip.OPEN) > .05f)
        assertTrue("half way, the outer edge still shows", DuetClip.shade(.5f, 1f, DuetClip.OPEN) in .45f..DuetClip.shade(.5f, 1f))
        assertTrue("at the shut the outer edge is dark but not yet black", DuetClip.shade(1f, 1f, DuetClip.OPEN) in .7f..(.9f))
        assertTrue(DuetClip.shade(.99f, .5f, DuetClip.OPEN) < DuetClip.shade(1f, .5f, DuetClip.OPEN))
        assertEquals("the blur takes twice as long", DuetClip.blur(.1f), DuetClip.blur(.2f, DuetClip.OPEN), 1e-6f)
        assertEquals(1f, DuetClip.blur(.25f, DuetClip.OPEN), 0f)
        assertTrue("the layer reaches further across the hinge", DuetClip.OPEN.soft > DuetClip.COVER.soft)
        for (edge in listOf(0f, .12f, .4f, .8f, 1f)) {
            var shade = 0f
            for (i in 0..200) { val s = DuetClip.shade(i / 200f, edge, DuetClip.OPEN); assertTrue(s >= shade - 1e-6f); shade = s }
        }
    }

    @Test fun `the open screen's first frame at the Fold8's panel is fully blurred, with two fifths of the shade at the outer edge`() {
        val start = DuetClip.progress(DuetStyles.CLIP.startAt)
        assertEquals(1f, DuetClip.blur(start, DuetClip.OPEN), 0f)
        assertEquals(.4f, DuetClip.shade(start, 1f, DuetClip.OPEN), .06f)
    }

    @Test fun `on the cover, Duo Clip's hinge is the screen's edge and the whole screen moves away from it`() {
        // Natural orientation: the cover's hinge edge is on the left, so the half moves after a hinge at 0.
        assertEquals(com.mccal.folio.FoldGeometry(false, 0f, true), com.mccal.folio.duet.clipCoverPanel(400f, 800f, com.mccal.folio.FoldGeometry(false, 123f, false)))
        // Rotated 180 degrees: the edge is on the right, so the half moves before a hinge at the far side.
        assertEquals(com.mccal.folio.FoldGeometry(false, 400f, false), com.mccal.folio.duet.clipCoverPanel(400f, 800f, com.mccal.folio.FoldGeometry(false, 123f, true)))
        // Top and bottom edges use the height.
        assertEquals(com.mccal.folio.FoldGeometry(true, 0f, true), com.mccal.folio.duet.clipCoverPanel(400f, 800f, com.mccal.folio.FoldGeometry(true, 5f, false)))
        assertEquals(com.mccal.folio.FoldGeometry(true, 800f, false), com.mccal.folio.duet.clipCoverPanel(400f, 800f, com.mccal.folio.FoldGeometry(true, 5f, true)))
    }

    @Test fun `the lift eases the shade near the hinge only, and never adds shade`() {
        assertEquals("no shade, no lift", 0f, DuetClip.lifted(0f, 0f), 0f)
        assertEquals("closed, the hinge edge keeps a little of its picture", DuetClip.SHADE_PEAK * (1f - DuetClip.LIFT_PEAK), DuetClip.lifted(DuetClip.SHADE_PEAK, 0f), 1e-6f)
        assertEquals("the outer edge is exactly as dark as before", DuetClip.SHADE_PEAK, DuetClip.lifted(DuetClip.SHADE_PEAK, 1f), 1e-6f)
        for (edge in listOf(0f, .1f, .3f, .6f, 1f)) for (s in listOf(0f, .2f, .6f, DuetClip.SHADE_PEAK)) {
            assertTrue(DuetClip.lifted(s, edge) <= s + 1e-6f)
            assertTrue(DuetClip.lifted(s, edge) >= 0f)
        }
        // Darker away from the hinge, so it still reads as depth, and a lower Intensity (less shade) lifts less in absolute terms.
        var last = -1f
        for (i in 0..20) { val v = DuetClip.lifted(DuetClip.SHADE_PEAK, i / 20f); assertTrue(v >= last - 1e-6f); last = v }
        assertTrue(DuetClip.lifted(.3f, 0f) < DuetClip.lifted(DuetClip.SHADE_PEAK, 0f))
        // Out-of-range edges are held to the half, not extrapolated.
        assertEquals(DuetClip.lifted(.5f, 0f), DuetClip.lifted(.5f, -3f), 0f)
        assertEquals(DuetClip.lifted(.5f, 1f), DuetClip.lifted(.5f, 9f), 0f)
    }

    @Test fun `the fades are longer than before, and keep their short length under Reduce Motion`() {
        assertEquals(520f, unfoldFadeMs(true), 0f)
        assertEquals(560f, coverFocusMs(true), 0f)
        assertTrue(unfoldFadeMs(false) > unfoldFadeMs(true))
        assertTrue(coverFocusMs(false) > coverFocusMs(true))
        // About what the Duo clip takes (just under a second), and not so long that Home stays frosted.
        assertTrue(unfoldFadeMs(false) in 800f..1100f)
        assertTrue(coverFocusMs(false) in 700f..1000f)
    }
}

class DuetMotionTest {
    @Test fun `small turns are ignored and large ones are bounded`() {
        assertEquals(0f, DuetMotionMath.deadZone(.02f), 0f)
        assertEquals(0f, DuetMotionMath.deadZone(Float.NaN), 0f)
        assertTrue(DuetMotionMath.deadZone(.5f) > .4f)
        assertEquals(-DuetMotionMath.deadZone(.3f), DuetMotionMath.deadZone(-.3f), 1e-6f)
        assertEquals(1f, DuetMotionMath.offset(Math.PI.toFloat() / 3f), 1e-4f)
        assertEquals(1f, DuetMotionMath.offset(2f), 1e-4f)
    }

    @Test fun `thirty degrees stretches the half about 1_41 times and no turn goes past 4`() {
        val thirty = DuetMotionMath.offset((Math.PI / 6).toFloat())
        assertEquals(1.414f, DuetMotionMath.gain(thirty), .005f)
        assertEquals(1f, DuetMotionMath.gain(0f), 0f)
        assertEquals(4f, DuetMotionMath.gain(10f), 1e-5f)
        assertEquals(.25f, DuetMotionMath.gain(-10f), 1e-5f)
    }

    @Test fun `smoothing follows the target and a zero time constant jumps to it`() {
        assertEquals(1f, DuetMotionMath.smooth(0f, 1f, 16f, 0f), 0f)
        val a = DuetMotionMath.smooth(0f, 1f, 16f, 90f)
        assertTrue(a > 0f && a < .25f)
        assertTrue(DuetMotionMath.smooth(a, 1f, 16f, 90f) > a)
    }

    @Test fun `the reference settles after 350 ms, or 120 once the hand is still`() {
        assertTrue(!DuetMotionMath.settled(100_000_000L, 100_000_000L))
        assertTrue(DuetMotionMath.settled(130_000_000L, 90_000_000L))
        assertTrue(!DuetMotionMath.settled(300_000_000L, 10_000_000L))
        assertTrue(DuetMotionMath.settled(350_000_000L, 0L))
    }

    @Test fun `rotating the display turns the axes and four quarter turns come back`() {
        assertEquals(2f to 3f, DuetMotionMath.rotate(2f, 3f, 0))
        var p = 2f to 3f
        repeat(4) { p = DuetMotionMath.rotate(p.first, p.second, 1) }
        assertEquals(2f to 3f, p)
        assertEquals(-2f to -3f, DuetMotionMath.rotate(2f, 3f, 2))
    }

    @Test fun `Duo Clip is the one new style that has a tilt response, on by default`() {
        assertEquals(1f, DuetStyles.CLIP.perspective, 0f)
        assertEquals(0f, DuetStyles.reducedMotion(DuetStyles.CLIP).perspective, 0f)
    }
}
