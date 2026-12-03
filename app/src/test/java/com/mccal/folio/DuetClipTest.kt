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
    private fun openLight(progress: Float, band: Int, doneAt: Float = DuetClip.DONE_AT_ANGLE): Float {
        var sum = 0.0
        for (i in 0 until 24) {
            val edge = 1f - (band + (i + .5f) / 24f) / 5f
            sum += Math.pow(1.0 - DuetClip.shade(progress, edge, DuetClip.OPEN, doneAt), 2.2)
        }
        return (100.0 * sum / 24).toFloat()
    }

    /** How far the fold has gone at [degrees] of hinge, as FoldTransition reads a real angle. */
    private fun progressAt(degrees: Float) = ((HingeTracker.FLAT_ENTER_DEG - degrees) / (HingeTracker.FLAT_ENTER_DEG - HingeTracker.CLOSED_ENTER_DEG)).coerceIn(0f, 1f)

    @Test fun `the open screen dims at the pace of the Duo recording`() {
        // McCal's Duo screen recording, second fold: light kept % in the folding half's four outer tenths of the screen, every 0.1 s from
        // 0.12 s in, the last row being the picture it is held at. A steady hand is assumed, flat to 20 degrees in 0.9 s. The first row
        // (0.02 s) is left out: Folio reads the first 5 degrees as flat. So is the fifth tenth: the layer fades out across the hinge
        // there, which only the shader draws.
        val duo = listOf(listOf(60f, 73f, 80f, 84f), listOf(44f, 61f, 70f, 75f), listOf(34f, 51f, 61f, 68f), listOf(26f, 40f, 50f, 59f),
            listOf(19f, 29f, 39f, 49f), listOf(10f, 21f, 29f, 39f), listOf(6f, 16f, 23f, 33f), listOf(3f, 11f, 17f, 26f), listOf(1f, 7f, 12f, 20f))
        for ((row, bands) in duo.withIndex()) {
            val ms = 120f + 100f * row
            val degrees = 180f - 160f * ms / DuetClip.DUO_FOLD_MS
            for ((band, want) in bands.withIndex()) assertEquals("$ms ms, band $band", want, openLight(progressAt(degrees), band), 7f)
        }
    }

    @Test fun `the open screen levels off near the shut and holds that picture`() {
        assertEquals("20 degrees from shut, as a share of the fold a real angle gives", DuetClip.DONE_AT_ANGLE, progressAt(CLIP_DONE_DEG), .001f)
        for (edge in listOf(0f, .1f, .3f, .5f, .7f, .9f, 1f)) {
            val end = DuetClip.endShade(edge)
            assertEquals(end, DuetClip.shade(DuetClip.DONE_AT_ANGLE, edge, DuetClip.OPEN), 1e-6f)
            assertEquals(end, DuetClip.shade(.96f, edge, DuetClip.OPEN), 1e-6f)
            assertEquals(end, DuetClip.shade(1f, edge, DuetClip.OPEN), 1e-6f)
            assertTrue("still on its way half way shut", DuetClip.shade(.5f, edge, DuetClip.OPEN) < end * .8f)
            assertTrue("and a little before the end", DuetClip.shade(.85f, edge, DuetClip.OPEN) < end)
        }
        for ((edge, shade) in DuetClip.END) assertEquals(shade, DuetClip.endShade(edge), 1e-6f)
        assertEquals("out of range, the ends", DuetClip.endShade(0f), DuetClip.endShade(-2f), 0f)
        assertEquals(DuetClip.endShade(1f), DuetClip.endShade(7f), 0f)
        // The held picture, as the recording shows it: 1% of the light at the outer edge, 7, 12 and 20 further in.
        for ((band, want) in listOf(1f, 7f, 12f, 20f).withIndex()) assertEquals(want, openLight(1f, band), 2f)
        assertTrue("the strip beside the hinge keeps most of its light", Math.pow(1.0 - DuetClip.endShade(0f), 2.2) > .4)
        assertEquals("flat, nothing", 0f, DuetClip.shade(0f, 1f, DuetClip.OPEN), 0f)
        assertTrue("nothing waits beside the hinge", DuetClip.shade(.25f, 0f, DuetClip.OPEN) > .05f)
        assertEquals("no reflection", 0f, DuetClip.reflect(.15f, 0f, DuetClip.OPEN), 0f)
        assertEquals("half the blur at once", DuetClip.BLUR_JUMP, DuetClip.blur(DuetClip.HELD_JUMP_BY * DuetClip.DONE_AT_ANGLE, DuetClip.OPEN), 1e-6f)
        assertEquals("all of it before the dark is done", 1f, DuetClip.blur(.5f, DuetClip.OPEN), 0f)
        assertEquals(1f, DuetClip.blur(1f, DuetClip.OPEN), 0f)
        assertTrue("the layer reaches further across the hinge", DuetClip.OPEN.soft > DuetClip.COVER.soft)
        for (edge in listOf(0f, .12f, .4f, .8f, 1f)) {
            var shade = 0f; var blur = 0f
            for (i in 0..200) {
                val s = DuetClip.shade(i / 200f, edge, DuetClip.OPEN); assertTrue(s >= shade - 1e-6f); shade = s
                val b = DuetClip.blur(i / 200f, DuetClip.OPEN); assertTrue(b >= blur - 1e-6f); blur = b
            }
        }
    }

    @Test fun `a hinge that reports steps has the end picture up by half the learned time to shut, sooner for a slow hand`() {
        assertEquals(DuetClip.DONE_AT_ANGLE, DuetClip.doneAt(continuous = true, closeMs = 650f), 0f)
        assertEquals(DuetClip.DONE_AT_ANGLE, DuetClip.doneAt(continuous = true, closeMs = 1800f), 0f)
        // The Fold8's own folds, 0.8 to 1.0 s from the halfway step to the shut one: the Duo's 0.9 s would be cut off, so half the time.
        for (ms in listOf(0f, 650f, 800f, 968f, 1300f, 1800f)) assertEquals("$ms ms", DuetClip.STEPPED_DONE_SHARE, DuetClip.doneAt(continuous = false, closeMs = ms), 1e-6f)
        assertEquals("a very slow hand gets the Duo's own length, then the hold", .3f, DuetClip.doneAt(continuous = false, closeMs = 3000f), 1e-6f)
        // Reached at that share of the fold, and the same picture whichever hinge got there.
        val done = DuetClip.doneAt(continuous = false, closeMs = 3000f)
        assertEquals(DuetClip.endShade(.5f), DuetClip.shade(done, .5f, DuetClip.OPEN, done), 1e-6f)
        assertTrue(DuetClip.shade(done - .05f, .5f, DuetClip.OPEN, done) < DuetClip.endShade(.5f))
        assertEquals(1f, DuetClip.blur(done, DuetClip.OPEN, done), 0f)
    }

    @Test fun `the open screen's first frame at the Fold8's panel is part of the way to the end picture`() {
        val start = DuetClip.progress(DuetStyles.CLIP.startAt)
        // With a real angle the panel lights a third of the way to the end picture: most of the blur, under half the outer edge's shade.
        assertEquals(.89f, DuetClip.blur(start, DuetClip.OPEN), .04f)
        assertEquals(.44f, DuetClip.shade(start, 1f, DuetClip.OPEN), .04f)
        // With steps the timed fold gets there in half its time, so the panel lights 60% of the way: fully blurred, two thirds of the shade.
        val stepped = DuetClip.doneAt(continuous = false, closeMs = 968f)
        assertEquals(1f, DuetClip.blur(start, DuetClip.OPEN, stepped), 0f)
        assertEquals(.64f, DuetClip.shade(start, 1f, DuetClip.OPEN, stepped), .04f)
    }

    @Test fun `the shader's end picture is the sum Kotlin works out`() {
        // The shader cannot run in a unit test, so its generated expression is read back: a first shade, then rise * clamp((e - from) / width, 0, 1) terms.
        val source = com.mccal.folio.duet.DuetShader.END_SHADE
        val terms = Regex("""([0-9.Ee-]+) \* clamp\(\(e - ([0-9.Ee-]+)\) / ([0-9.Ee-]+), 0\.0, 1\.0\)""").findAll(source).toList()
        assertEquals(DuetClip.END.size - 1, terms.size)
        for (i in 0..40) {
            val e = i / 40f
            var sum = source.substringBefore(" + ").toFloat()
            for (term in terms) { val (rise, from, width) = term.destructured; sum += rise.toFloat() * ((e - from.toFloat()) / width.toFloat()).coerceIn(0f, 1f) }
            assertEquals(DuetClip.endShade(e), sum, 1e-5f)
        }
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
