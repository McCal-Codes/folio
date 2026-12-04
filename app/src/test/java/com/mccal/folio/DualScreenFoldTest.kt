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

    @Test fun `the cover lights with the open screen unless Home moving first is asked for`() {
        assertFalse(DualFoldOptions().coverFirst)
        assertFalse(DualFoldOptions(on = true).coverFirst)
        assertTrue("its own stored setting", DualFoldOptions.KEY_COVER_FIRST != DualFoldOptions.KEY_ON && DualFoldOptions.KEY_COVER_FIRST != DualFoldOptions.KEY_PROBE)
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

    // The preview's light. On 1 Dec 2026 the lit cover sat 97% dark until about 38 degrees from shut and then reached full light in a
    // few frames ("it goes black then real bright before it closes"). These hold what replaced that: an even rise and a cap on every step.
    private val styles = with(com.mccal.folio.duet.DuetStyles) { listOf(CLIP, IPHONE, DUO, DEEP, SUBTLE, MINIMAL, CLASSIC, reducedMotion(CLIP)) }

    @Test fun `a fold counts from flat to closed in a straight line`() {
        assertEquals(0f, foldFraction(180f), 0f)
        assertEquals(0f, foldFraction(HingeTracker.FLAT_ENTER_DEG), 0f)
        assertEquals(.5f, foldFraction(90f), 1e-4f)
        assertEquals(1f, foldFraction(HingeTracker.CLOSED_ENTER_DEG), 0f)
        assertEquals(1f, foldFraction(0f), 0f)
    }

    @Test fun `the preview's light rises by the same amount for every part of the fold`() {
        assertEquals(PREVIEW_LIGHT_START, previewLightAt(0f), 0f)
        assertEquals(1f, previewLightAt(1f), 0f)
        val step = previewLightAt(.1f) - previewLightAt(0f)
        for (i in 1..9) assertEquals("from ${i / 10f}", step, previewLightAt((i + 1) / 10f) - previewLightAt(i / 10f), 1e-5f)
    }

    @Test fun `the lit cover is never held dark while the phone is still mostly open`() {
        // Half way closed it already shows well over half its light; the old curve showed 3% here.
        assertTrue(previewLightAt(foldFraction(90f)) > .55f)
        assertTrue(previewLightAt(foldFraction(135f)) > .35f)
        // And the last two degrees add almost nothing; the old curve added 28% there.
        assertTrue(previewLightAt(foldFraction(5f)) - previewLightAt(foldFraction(7f)) < .02f)
    }

    @Test fun `one frame moves the light by no more than the cap, whatever is asked`() {
        for (frame in listOf(4.17f, 8.33f, 16.67f)) {
            val most = PREVIEW_LIGHT_PER_S * frame / 1000f
            assertEquals("up", most, previewLightStep(0f, 1f, frame), 1e-5f)
            assertEquals("down", 1f - most, previewLightStep(1f, 0f, frame), 1e-5f)
            assertEquals("a small ask is met", .5f + most / 2f, previewLightStep(.5f, .5f + most / 2f, frame), 1e-6f)
        }
        // A frame the phone held up for 300 ms is not made up for in one step.
        assertEquals(PREVIEW_LIGHT_PER_S * PREVIEW_STEP_MAX_MS / 1000f, previewLightStep(0f, 1f, 300f), 1e-5f)
        assertTrue("at most 8% of the cover's light in a single frame", previewLightStep(0f, 1f, 300f) <= .08f)
        assertEquals("time running backwards moves nothing", .4f, previewLightStep(.4f, 1f, -5f), 0f)
    }

    /** Plays one fold frame by frame the way [FoldTimeline.coverPreviewLight] does, with a hinge that may report closed early. Returns each frame's light. */
    private fun play(foldMs: Float, frameMs: Float, closedReadAt: Float = 2f, reopenAt: Float = 2f): List<Float> {
        val light = PreviewLight(); val shown = mutableListOf<Float>()
        var t = 0f
        while (t < foldMs * 1.2f) {
            val part = t / foldMs
            val target = if (part >= reopenAt) null else previewLightAt(foldFraction(if (part >= closedReadAt) 0f else estimatedClosingAngle(part)))
            shown += light.step(t.toLong(), target) ?: break
            t += frameMs
        }
        return shown
    }

    @Test fun `no fold, fast or slow, steps the light by more than the cap`() {
        for (foldMs in listOf(250f, 780f, 1287f, 1800f)) for (frameMs in listOf(8.33f, 16.67f, 33.3f)) for (closedReadAt in listOf(2f, .3f, .6f)) {
            val shown = play(foldMs, frameMs, closedReadAt)
            // The clock is in whole milliseconds, as the phone's is, so a frame can count one more than its share.
            val most = PREVIEW_LIGHT_PER_S * minOf(frameMs + 1f, PREVIEW_STEP_MAX_MS) / 1000f + 1e-4f
            assertEquals("starts from the dark cover", 0f, shown.first(), 0f)
            shown.zipWithNext().forEachIndexed { i, (a, b) ->
                assertTrue("fold $foldMs ms, frame $frameMs ms, closed read at $closedReadAt: frame $i went $a to $b", b - a <= most)
                assertTrue("and it only rises while the phone closes", b >= a - 1e-6f)
            }
        }
    }

    @Test fun `an ordinary fold ends at full light and reaches it evenly`() {
        val shown = play(foldMs = 780f, frameMs = 8.33f)
        assertEquals(1f, shown.last(), 1e-3f)
        // From a quarter of the way in, the light is the straight line itself: the cap is only there for the surprises.
        val quarter = shown.size / 5
        for (i in quarter until (shown.size * .8f).toInt()) {
            val part = (i * 8.33f).toLong() / 780f
            assertEquals("frame $i", previewLightAt(foldFraction(estimatedClosingAngle(part))), shown[i], .012f)
        }
    }

    @Test fun `a hinge that reads closed early still takes the light up gradually`() {
        // Closed is read a third of the way in: the target jumps to full, the light climbs at the cap and no faster.
        val shown = play(foldMs = 780f, frameMs = 8.33f, closedReadAt = .33f)
        val jumpAt = shown.indexOfFirst { it > previewLightAt(foldFraction(estimatedClosingAngle(.33f))) + .01f }
        val full = shown.indexOfFirst { it >= .999f }
        assertTrue("found the climb", jumpAt > 0 && full > jumpAt)
        val climbedMs = (full - jumpAt) * 8.33f
        val rose = 1f - shown[jumpAt]
        assertTrue("$rose of the light took $climbedMs ms", climbedMs >= rose / PREVIEW_LIGHT_PER_S * 1000f * .95f)
    }

    @Test fun `a fold that is abandoned lets the light down, it does not cut it`() {
        val light = PreviewLight()
        var now = 0L
        while (now < 400) { light.step(now, previewLightAt(.6f)); now += 8 }
        val up = light.light
        assertTrue(up > .5f)
        val down = mutableListOf(up)
        while (true) { down += light.step(now, null) ?: break; now += 8 }
        down.zipWithNext().forEach { (a, b) -> assertTrue(a - b <= PREVIEW_LIGHT_PER_S * 8f / 1000f + 1e-5f) }
        assertTrue("it took its time: ${down.size} frames", down.size * 8f >= up / PREVIEW_LIGHT_PER_S * 1000f * .9f)
        assertFalse("and then nothing shows", light.showing)
        assertNull("no fold, nothing showing: nothing to draw", light.step(now + 8, null))
    }

    @Test fun `the next fold starts from the dark cover again`() {
        val light = PreviewLight()
        light.step(0, 1f); light.step(200, 1f)
        assertTrue(light.showing)
        light.reset()
        assertEquals(0f, light.step(5_000, 1f)!!, 0f)
    }

    @Test fun `more strength never means more light, in any style`() {
        for (style in styles) {
            assertEquals("${style.id}: untouched at no strength", 1f, coverLightAt(0f, style), 1e-6f)
            var last = 1f
            for (i in 1..100) { val now = coverLightAt(i / 100f, style); assertTrue("${style.id} at ${i / 100f}", now <= last + 1e-6f); last = now }
        }
    }

    @Test fun `the strength asked for shows the light that was wanted`() {
        for (style in styles) {
            val darkest = coverLightAt(PREVIEW_MAX_STRENGTH, style)
            for (i in 0..50) {
                val light = i / 50f
                val shows = coverLightAt(coverStrengthForLight(light, style), style)
                // Darker than the style can go gives the darkest it has; everything else is met.
                assertEquals("${style.id} at $light", maxOf(light, darkest), shows, .004f)
            }
        }
    }

    @Test fun `as the light rises the strength only falls, and it ends at none`() {
        for (style in styles) for (intensity in listOf(.5f, 1f, 1.5f)) {
            var last = PREVIEW_MAX_STRENGTH
            for (i in 0..100) {
                val now = coverPreviewStrength(i / 100f, style, intensity)
                assertTrue("${style.id} x$intensity at ${i / 100f}: $now after $last", now <= last + 1e-4f)
                last = now
            }
            assertEquals("${style.id}: clean at full light, where Home takes over", 0f, coverPreviewStrength(1f, style, intensity), 1e-4f)
        }
    }

    @Test fun `a style with its darkening turned off still clears evenly`() {
        val flat = com.mccal.folio.duet.DuetStyles.CLIP.copy(darkening = 0f)
        assertEquals(1f, coverLightAt(1f, flat), 1e-6f)
        assertEquals(PREVIEW_MAX_STRENGTH, coverStrengthForLight(0f, flat), 0f)
        assertEquals(PREVIEW_MAX_STRENGTH / 2f, coverStrengthForLight(.5f, flat), 1e-5f)
        assertEquals(0f, coverStrengthForLight(1f, flat), 0f)
    }

    @Test fun `the light the cover really shows never steps either`() {
        // The whole chain for Duo Clip, the default: timeline light, the strength for it, and the shader's shade for that strength.
        val style = com.mccal.folio.duet.DuetStyles.CLIP
        for (closedReadAt in listOf(2f, .4f)) {
            val shown = play(foldMs = 780f, frameMs = 8.33f, closedReadAt = closedReadAt).map { coverLightAt(coverPreviewStrength(it, style, 1f), style) }
            val most = PREVIEW_LIGHT_PER_S * 9.33f / 1000f + .006f
            shown.zipWithNext().forEachIndexed { i, (a, b) -> assertTrue("frame $i went $a to $b", kotlin.math.abs(b - a) <= most) }
            assertEquals(1f, shown.last(), .01f)
        }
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

    @Test fun `cover first asks for Home once, after the open screen has played its fold out`() {
        assertEquals(TransferStep.REQUEST, transferStep(closing = true, ready = true, expanded = true, active = false, spent = false))
        // The open screen is still folding to dark: asking now would cut it off, since Android turns that screen off at the move.
        assertEquals(TransferStep.NONE, transferStep(closing = true, ready = false, expanded = true, active = false, spent = false))
        // Already asked, or already refused in this fold: not again.
        assertEquals(TransferStep.NONE, transferStep(closing = true, ready = true, expanded = true, active = true, spent = false))
        assertEquals(TransferStep.NONE, transferStep(closing = true, ready = true, expanded = true, active = false, spent = true))
        // Nothing is folding.
        assertEquals(TransferStep.NONE, transferStep(closing = false, ready = true, expanded = true, active = false, spent = false))
    }

    @Test fun `cover first gives Home back when the fold ends on the open screen`() {
        for (ready in listOf(true, false)) {
            assertEquals(TransferStep.END, transferStep(closing = false, ready = ready, expanded = true, active = true, spent = false))
            assertEquals(TransferStep.END, transferStep(closing = false, ready = ready, expanded = true, active = true, spent = true))
        }
    }

    @Test fun `cover first never ends itself once Home is on the cover`() {
        for (closing in listOf(true, false)) for (ready in listOf(true, false)) for (active in listOf(true, false)) for (spent in listOf(true, false))
            assertEquals(TransferStep.NONE, transferStep(closing, ready, expanded = false, active = active, spent = spent))
    }

    @Test fun `the open screen's lead is most of the fold, and still leaves Home time to reach the cover`() {
        assertEquals(COVER_FIRST_LEAD_MIN_MS, coverFirstLeadMs(250f), 0f)
        assertEquals(650f * COVER_FIRST_LEAD_PART, coverFirstLeadMs(650f), .01f)
        assertEquals(1_200f * COVER_FIRST_LEAD_PART, coverFirstLeadMs(1_200f), .01f)
        assertEquals(COVER_FIRST_LEAD_MAX_MS, coverFirstLeadMs(5_000f), 0f)
        // Home takes about 150 ms to arrive once asked for (measured on a Fold8), and should be there as a fold of the learned length ends.
        for (close in listOf(650f, 900f, 1_200f, 1_800f)) assertTrue("lead leaves room at $close ms", coverFirstLeadMs(close) + 150f <= close)
    }

    @Test fun `the open screen dims to black evenly, at the Duo's pace, and is black before Home is asked across`() {
        val lead = coverFirstLeadMs(1_200f)
        assertEquals(0f, coverFirstBlackout(0f, lead), 0f)
        var last = 0f
        var since = 0f
        while (since <= lead) {
            val black = coverFirstBlackout(since, lead)
            assertTrue("never lets go during the fold", black >= last)
            // At 120 Hz no frame moves the black by more than a small step: a dim, not a cut.
            assertTrue("no jump at $since ms", black - last < .02f)
            last = black
            since += 8f
        }
        // Half way through, about a quarter of the light is left (the Duo's recording shows 26 to 39 percent there).
        val halfLight = Math.pow(1.0 - coverFirstBlackout(lead / 2f, lead), 2.2)
        assertTrue("light half way is $halfLight", halfLight in .15..0.4)
        assertEquals("black before Home is asked across", 1f, coverFirstBlackout(lead, lead), 0f)
        assertTrue(coverFirstBlackout(lead, lead) >= COVER_FIRST_BLACK_ENOUGH)
        assertEquals(1f, coverFirstBlackout(lead * 5f, lead), 0f)
        assertEquals(1f, coverFirstBlackout(10f, 0f), 0f)
    }

    @Test fun `the cover-first angle is shut when shut, the sensor's when it is continuous, and timed when it steps`() {
        assertEquals(0f, coverFirstAngle(shut = true, continuous = true, visual = 77f, sinceCloseStartMs = 100f, predictedCloseMs = 650f), 0f)
        assertEquals(77f, coverFirstAngle(shut = false, continuous = true, visual = 77f, sinceCloseStartMs = 100f, predictedCloseMs = 650f), 0f)
        assertEquals(90f, coverFirstAngle(shut = false, continuous = false, visual = 90f, sinceCloseStartMs = 325f, predictedCloseMs = 650f), .01f)
        // A stepped fold that runs past its learned length reads as shut, never below it, and a nonsense length cannot divide by zero.
        assertEquals(0f, coverFirstAngle(shut = false, continuous = false, visual = 90f, sinceCloseStartMs = 5_000f, predictedCloseMs = 650f), 0f)
        assertEquals(0f, coverFirstAngle(shut = false, continuous = false, visual = null, sinceCloseStartMs = 10f, predictedCloseMs = 0f), 0f)
    }

    @Test fun `the cover's light on a cover-first fold rises evenly to clean and only then is it done`() {
        val light = PreviewLight()
        var now = 1_000L
        var last = 0f
        var shown = 0f
        // A 650 ms stepped fold, drawn at 120 Hz, Home arriving on the cover 300 ms in.
        while (now < 1_000L + 1_400L) {
            val since = (now - 1_000L + 300L).toFloat()
            val shut = since >= 650f
            val angle = coverFirstAngle(shut, continuous = false, visual = null, sinceCloseStartMs = since, predictedCloseMs = 650f)
            shown = light.step(now, previewLightAt(foldFraction(angle))) ?: 0f
            assertTrue("the light never falls during the fold", shown >= last - 1e-4f)
            assertTrue("and never moves faster than the cap", shown - last <= PREVIEW_LIGHT_PER_S * PREVIEW_STEP_MAX_MS / 1000f + 1e-4f)
            assertFalse("not done while the phone is open", !shut && coverFirstDone(shut, shown))
            last = shown
            now += 8L
        }
        assertTrue("clean once the phone has been shut a moment", coverFirstDone(true, shown))
    }

    @Test fun `a hinge that comes back up gives the fold up, a wobble does not`() {
        assertFalse(coverFirstReopened(value = 95f, lowest = 90f))
        assertTrue(coverFirstReopened(value = 180f, lowest = 90f))
        assertTrue(coverFirstReopened(value = 60f + COVER_FIRST_REOPEN_DEG, lowest = 60f))
        assertFalse(coverFirstReopened(value = 40f, lowest = 60f))
    }
}
