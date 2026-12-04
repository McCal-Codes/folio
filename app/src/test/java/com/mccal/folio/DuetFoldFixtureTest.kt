package com.mccal.folio

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Recorded folds played through Duet's timeline, the way hingewave (MIT) keeps its motion honest with fixture files.
 * The readings are a Galaxy Z Fold8's public hinge sensor: 0, 90 and 180 only, about 200 ms apart.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DuetFoldFixtureTest {
    private fun timeline(expanded: Boolean) = FoldTimeline(ApplicationProvider.getApplicationContext()).also {
        it.stayAwake = false
        it.expanded = expanded
    }

    /** Plays (ms, degrees) readings; returns the effect strength sampled every 10 ms across [until] ms. */
    private fun FoldTimeline.play(readings: List<Pair<Long, Float>>, until: Long, at: (Long) -> Unit = {}): List<Float> {
        val out = mutableListOf<Float>()
        var next = 0
        for (t in 0L..until step 10L) {
            while (next < readings.size && readings[next].first <= t) { onAngle(readings[next].second, readings[next].first * 1_000_000L, readings[next].first); next++ }
            at(t)
            out += targetM(t)
        }
        return out
    }

    @Test fun `closing on the open screen builds the effect and marks the fold as closing`() {
        val fold = timeline(expanded = true)
        val m = fold.play(listOf(0L to 180f, 200L to 90f, 400L to 90f, 600L to 0f), until = 600)
        assertFalse("folding is not opening", fold.opening)
        val built = m.drop(20) // after the 90° step at 200 ms
        assertTrue("the effect builds while folding: $built", built.zipWithNext().all { (a, b) -> b >= a - 1e-4f })
        assertTrue("and gets strong before closed", built.last() > .5f)
        assertTrue("never beyond full", m.all { it in 0f..1f })
    }

    @Test fun `opening lands on the open screen and clears in a little under a second`() {
        val fold = timeline(expanded = false)
        fold.play(listOf(0L to 0f, 200L to 90f), until = 200)
        assertTrue("starting to open from the cover counts as opening", fold.opening)
        fold.expanded = true
        fold.onDisplaySwitched(300)
        assertEquals("the new panel starts fully frosted", 1f, fold.targetM(300), 1e-4f)
        fold.onPanelLit(350)
        val clearing = (350L..1300L step 10L).map { fold.targetM(it) }
        assertTrue("it only ever clears: $clearing", clearing.zipWithNext().all { (a, b) -> b <= a + 1e-4f })
        assertTrue("still frosted half a second in", clearing[50] > .1f)
        assertEquals("clear by 900 ms after the panel lights", 0f, clearing.last(), 1e-4f)
        assertTrue(fold.opening)
    }

    @Test fun `with Reduce Motion on, opening clears in about half a second as before`() {
        val fold = timeline(expanded = false).also { it.reduceMotion = true }
        fold.play(listOf(0L to 0f, 200L to 90f), until = 200)
        fold.expanded = true
        fold.onDisplaySwitched(300)
        fold.onPanelLit(350)
        val clearing = (350L..900L step 10L).map { fold.targetM(it) }
        assertTrue("it only ever clears: $clearing", clearing.zipWithNext().all { (a, b) -> b <= a + 1e-4f })
        assertEquals("clear by 520 ms after the panel lights", 0f, clearing.last(), 1e-4f)
    }

    @Test fun `only a hitch someone sees is held back, not a normal frame or a pause`() {
        assertEquals("a 120 Hz frame", 0L, stallToAbsorb(8f))
        assertEquals("a long but normal frame", 0L, stallToAbsorb(FRAME_STEP_MAX_MS))
        assertEquals("the Fold8's hitch after the screen lights", 95L, stallToAbsorb(120f))
        assertEquals("the screen off: nobody watched, so nothing waits", 0L, stallToAbsorb(STALL_ABSORB_MAX_MS + 1f))
    }

    @Test fun `a hitch after the open screen lights freezes the fade instead of skipping it`() {
        fun lit() = timeline(expanded = false).also { it.expanded = true; it.onDisplaySwitched(300); it.onPanelLit(350) }
        val smooth = lit()
        val hitched = lit()
        // A 120 ms frame from 425 to 545: the fade picks up where it froze, 25 ms on, not 120.
        hitched.targetM(425)
        hitched.absorbStall(stallToAbsorb(120f))
        assertEquals(smooth.targetM(450), hitched.targetM(545), 1e-4f)
        // And it still clears, only later by the time held back.
        assertEquals(0f, hitched.targetM(350 + unfoldFadeMs(false).toLong() + 95), 1e-4f)
    }

    @Test fun `a hitch after the cover lights freezes its focus too`() {
        fun lit() = timeline(expanded = true).also { it.expanded = false; it.onDisplaySwitched(300); it.onPanelLit(350) }
        val smooth = lit()
        val hitched = lit()
        hitched.targetM(425)
        hitched.absorbStall(stallToAbsorb(120f))
        assertEquals(smooth.targetM(450), hitched.targetM(545), 1e-4f)
    }

    /** Duo Clip's blur share on screen for a strength, as the shader works it out. */
    private fun clipBlur(m: Float) = com.mccal.folio.duet.DuetClip.blur(com.mccal.folio.duet.DuetClip.progress(m))

    /** How long, in ms, the blur takes to go between 98% and 2% of full, sampling every 8 ms (a 120 Hz frame); and its biggest step in one frame. */
    private fun blurChange(samples: List<Float>): Pair<Int, Float> {
        val blur = samples.map(::clipBlur)
        val changing = blur.count { it in .02f..0.98f }
        return changing * 8 to blur.zipWithNext().maxOf { (a, b) -> kotlin.math.abs(a - b) }
    }

    private fun coverLit(byProgress: Boolean) = timeline(expanded = true).also {
        it.coverByProgress = byProgress; it.expanded = false; it.onDisplaySwitched(300); it.onPanelLit(350)
    }

    @Test fun `with Duo Clip the cover's blur lets go over a fifth of a second, not a few frames`() {
        val fade = coverFocusMs(false).toLong()
        val old = coverLit(byProgress = false).let { f -> (350L..350L + fade step 8L).map { f.targetM(it) } }
        val new = coverLit(byProgress = true).let { f -> (350L..350L + fade step 8L).map { f.targetM(it) } }
        val (oldMs, oldStep) = blurChange(old)
        val (newMs, newStep) = blurChange(new)
        assertTrue("before: the blur cleared in about $oldMs ms", oldMs < 100)
        assertTrue("now it takes $newMs ms", newMs >= 150)
        assertTrue("and never moves by a tenth in one frame (biggest step $newStep, was $oldStep)", newStep < .1f && newStep < oldStep)
        assertTrue("it only ever clears: $new", new.zipWithNext().all { (a, b) -> b <= a + 1e-5f })
        assertEquals("the cover starts closed and dark", 1f, com.mccal.folio.duet.DuetClip.progress(new.first()), 1e-4f)
        assertEquals("and is clear when the fade ends", 0f, new.last(), 1e-6f)
    }

    @Test fun `with Duo Clip the effect is let go only once nothing shows, not with half its blur left`() {
        assertTrue("the old letting-go point still showed ${clipBlur(.003f)} of the blur", clipBlur(.003f) > .3f)
        assertTrue("now ${clipBlur(settleBelow(true))}", clipBlur(settleBelow(true)) < .01f)
        assertEquals("other styles keep theirs", .003f, settleBelow(false), 0f)
    }

    @Test fun `with Duo Clip the cover's blur comes in over several frames as it opens`() {
        fun opening(byProgress: Boolean) = timeline(expanded = false).also { it.coverByProgress = byProgress }
            .let { f -> f.play(listOf(0L to 0f, 200L to 90f), until = 200); (200L..500L step 8L).map { f.targetM(it) } }
        val (oldMs, _) = blurChange(opening(byProgress = false))
        val (newMs, newStep) = blurChange(opening(byProgress = true))
        assertTrue("before: sharp to full in $oldMs ms", oldMs <= 32)
        assertTrue("now over $newMs ms, biggest step $newStep", newMs >= 40 && newStep < .3f)
    }

    @Test fun `opening back up before closing counts as opening again`() {
        val fold = timeline(expanded = true)
        fold.play(listOf(0L to 180f, 200L to 90f, 400L to 180f), until = 400)
        assertTrue(fold.opening)
    }

    @Test fun `a display switch wakes the idle loop at once`() {
        val fold = timeline(expanded = false)
        assertFalse(fold.wake.tryReceive().isSuccess)
        fold.expanded = true
        fold.onDisplaySwitched(0)
        assertTrue(fold.wake.tryReceive().isSuccess)
    }

    /** A hinge sweep every [stepMs]: straight from [from] to [to] degrees over [ms], starting at [startMs]. */
    private fun sweep(startMs: Long, from: Float, to: Float, ms: Long, stepMs: Long = 20): List<Pair<Long, Float>> =
        (0..(ms / stepMs)).map { i -> val f = i * stepMs / ms.toFloat(); (startMs + i * stepMs) to (from + (to - from) * f) }

    /** Closing halfway and opening back up, on a continuous angle (the root feed), is one smooth motion, not a reset. */
    @Test fun `closing halfway and opening again follows the hinge both ways with no snap`() {
        val fold = timeline(expanded = true)
        val closing = sweep(0, 180f, 70f, 1_100)
        val opening = sweep(1_120, 70f, 180f, 1_100)
        val m = fold.play(closing + opening, until = 2_400)
        val steps = m.zipWithNext { a, b -> kotlin.math.abs(b - a) }
        assertTrue("no jump anywhere (largest ${steps.max()}): $m", steps.all { it < .09f })
        val peakAt = m.indices.maxByOrNull { m[it] }!!
        assertTrue("it built while closing: ${m.max()}", m.max() > .5f)
        assertTrue("and it eases back down while opening, not all at once", m.drop(peakAt).zipWithNext().count { (a, b) -> b < a } > 20)
        assertEquals("clear once flat again", 0f, m.last(), 1e-4f)
        assertTrue(fold.opening)
    }

    @Test fun `the effect on the way back up matches the effect at the same angle on the way down`() {
        val fold = timeline(expanded = true)
        var down = -1f; var up = -1f
        val readings = sweep(0, 180f, 80f, 1_000) + sweep(1_020, 80f, 180f, 1_000)
        fold.play(readings, until = 2_050) { t ->
            // Sample at 130 degrees on each leg: 180 - 100 * (t / 1000) on the way down, 80 + 100 * ((t - 1020) / 1000) on the way up.
            if (t == 500L) down = fold.targetM(t)
            if (t == 1_520L) up = fold.targetM(t)
        }
        assertTrue("both legs measured ($down, $up)", down > 0f && up > 0f)
        assertEquals("the same angle gives nearly the same strength", down, up, .12f)
    }

    /** Opening from shut on a continuous angle, 100 degrees a second (or [fastFrom110], degrees a second, once past 110), with the open screen lit at 110 degrees. */
    private fun openByHand(fold: FoldTimeline, stopAt: Float = 180f, until: Long = 2_000, fastFrom110: Float = 100f, at: (Long) -> Unit = {}): List<Float> {
        val seen = mutableListOf<Float>()
        val readings = if (fastFrom110 == 100f) sweep(0, 0f, stopAt, (stopAt * 10).toLong())
            else sweep(0, 0f, 110f, 1_100) + sweep(1_120, 110f, stopAt, ((stopAt - 110f) / fastFrom110 * 1_000).toLong())
        fold.play(readings, until = until) { t ->
            if (t == 1_050L) { fold.expanded = true; fold.onDisplaySwitched(t) }
            if (t == 1_100L) fold.onPanelLit(t)
            if (t >= 1_100L) seen += fold.targetM(t)
            at(t)
        }
        return seen
    }

    @Test fun `with a real hinge angle, opening plays the fold backward and follows the hand`() {
        // The same angle on the way down, to compare with.
        val down = timeline(expanded = true)
        var down130 = -1f
        down.play(sweep(0, 180f, 80f, 1_000), until = 1_000) { t -> if (t == 500L) down130 = down.targetM(t) }
        val fold = timeline(expanded = false)
        var up130 = -1f
        val seen = openByHand(fold) { t -> if (t == 1_300L) up130 = fold.targetM(t) }
        assertTrue("it starts where the fold was at that angle, not clear: ${seen.first()}", seen.first() > .2f)
        assertTrue("it only ever clears: $seen", seen.zipWithNext().all { (a, b) -> b <= a + 1e-4f })
        assertTrue("it is still clearing half a second after the panel lit, because the hand is still opening", seen[50] > 0f)
        assertEquals("130 degrees looks as it did on the way down ($down130, $up130)", down130, up130, .12f)
        assertEquals("clear once flat", 0f, seen.last(), 1e-4f)
        assertTrue(fold.opening)
    }

    @Test fun `opening and stopping part way lets the open screen clear gently, never leaving Home blurred`() {
        val fold = timeline(expanded = false)
        val seen = openByHand(fold, stopAt = 130f, until = 3_000)
        assertTrue("held at 130 degrees it keeps the fold's picture for a moment: ${seen[30]}", seen[30] > .05f)
        assertEquals("then lets go", 0f, seen.last(), 1e-4f)
        val letGo = seen.drop(110).zipWithNext().filter { (a, b) -> b < a }
        assertTrue("over many frames, so it is a fade and not a snap: ${letGo.size}", letGo.size > 15)
        assertTrue("with no step bigger than a few hundredths", seen.zipWithNext().all { (a, b) -> a - b < .03f })
    }

    @Test fun `a hand that opens faster than the fold can clear still shows it clearing`() {
        val fold = timeline(expanded = false)
        // 700 degrees a second from 110: flat a tenth of a second after the open screen lights.
        val seen = openByHand(fold, fastFrom110 = 700f, until = 2_400)
        assertTrue("the fold's picture is there when the screen lights: ${seen.first()}", seen.first() > .2f)
        assertTrue("it is still clearing a quarter of a second later, with the hinge long flat: ${seen[25]}", seen[25] > .02f)
        assertTrue("it only ever clears", seen.zipWithNext().all { (a, b) -> b <= a + 1e-4f })
        assertTrue("with no step bigger than a few hundredths", seen.zipWithNext().all { (a, b) -> a - b < .03f })
        assertEquals("and it is clear well within a second: ${seen.filterIndexed { i, _ -> i % 5 == 0 }}", 0f, seen[90], 1e-4f)
    }

    @Test fun `a held frame does not use up the opening`() {
        val fold = timeline(expanded = false)
        var before = -1f; var after = -1f
        openByHand(fold, fastFrom110 = 700f, until = 2_400) { t ->
            if (t == 1_300L) { before = fold.targetM(t); fold.absorbStall(350) }
            if (t == 1_310L) after = fold.targetM(t)
        }
        assertTrue("clearing, with the hinge already flat ($before)", before > .02f)
        assertTrue("a 350 ms hitch leaves it where it was, not gone ($before, $after)", after > before - .02f)
    }

    @Test fun `a fold from flat starts from nothing, with no jump on its first frames`() {
        val fold = timeline(expanded = true)
        val m = fold.play(sweep(0, 180f, 40f, 1_400), until = 1_400)
        val first = m.indexOfFirst { it > 0f }
        assertTrue("it does start", first > 0)
        assertTrue("its first frame is almost nothing: ${m[first]}", m[first] < .004f)
        assertTrue("and the next few follow the hand, no step up: ${m.subList(first, first + 8)}", m.subList(first, first + 8).zipWithNext().all { (a, b) -> b - a < .01f })
        // 20 degrees from shut is where Duo Clip's open screen reaches its end picture, measured from where this fold began.
        val near = timeline(expanded = true)
        val held = near.play(sweep(0, 180f, 20f, 1_600), until = 2_000).last()
        // The glide comes to rest on the last reading, so this is close.
        assertEquals("20 degrees from shut is the end picture", 1f, com.mccal.folio.duet.DuetClip.progress(held) / near.clipDoneAt, .05f)
        assertTrue("the share is a little under the whole fold: ${near.clipDoneAt}", near.clipDoneAt in .85f..(.95f))
        val half = timeline(expanded = true)
        val mid = half.play(sweep(0, 180f, 90f, 900), until = 1_300).last()
        assertTrue("half way shut it is about half way there", com.mccal.folio.duet.DuetClip.progress(mid) / half.clipDoneAt in .4f..(.6f))
    }

    @Test fun `with Reduce Motion on, opening with a real hinge angle keeps its short timed fade`() {
        val fold = timeline(expanded = false).also { it.reduceMotion = true }
        val seen = openByHand(fold, stopAt = 130f, until = 1_800)
        assertEquals("clear well within a second of the panel lighting, hand still or not", 0f, seen[65], 1e-4f)
    }

    /** Seen on a Fold8 with a real hinge angle (3 Dec 2026): two of eight quick reopens were read as a new fold, and the cover was asked to light while the phone was opening. */
    @Test fun `opening again straight after shutting is not taken for a new fold`() {
        val fold = timeline(expanded = true)
        var folds = 0
        fold.onClosingStarted = { folds++ }
        // Shut in 0.9 s, shut for 0.3 s, then opened again at once: the hinge never rests long enough for the old reference to be dropped.
        val readings = sweep(0, 180f, 0f, 900) + sweep(1_200, 0f, 180f, 1_800)
        fold.play(readings, until = 3_100) { t ->
            if (t == 1_000L) { fold.expanded = false; fold.onDisplaySwitched(t) }
            if (t == 2_100L) { fold.expanded = true; fold.onDisplaySwitched(t) }   // Home reaches the open screen at 90 degrees
            if (t == 2_400L) fold.onPanelLit(t)
        }
        assertEquals("one fold, the real one", 1, folds)
        assertTrue(fold.opening)
    }

    /** A Fold8's angle sensor reports every 40 ms while it moves; its screen draws every 8. The fold must not move in the sensor's steps. */
    @Test fun `between hinge readings the fold glides, it does not step with them`() {
        val fold = timeline(expanded = true)
        // 100 degrees a second with a reading every 40 ms, sampled every 10 ms as the screen would draw it.
        val m = fold.play(sweep(0, 180f, 60f, 1_200, stepMs = 40), until = 1_200)
        val progress = m.map { com.mccal.folio.duet.DuetClip.progress(it) }
        // The steady middle of the fold, well clear of its start and of half way.
        val steps = progress.subList(40, 100).zipWithNext { a, b -> b - a }
        val usual = steps.sorted()[steps.size / 2]
        assertTrue("it is moving: $usual", usual > .003f)
        assertTrue("every frame moves it, none stalls: ${steps.min()}", steps.min() > usual * .5f)
        assertTrue("and none rushes: ${steps.max()}", steps.max() < usual * 1.6f)
        // When the hinge stops, the fold comes to rest on the last reading, not short of it.
        val rest = timeline(expanded = true)
        val held = rest.play(sweep(0, 180f, 100f, 800, stepMs = 40), until = 1_200).last()
        val there = (HingeTracker.FLAT_ENTER_DEG - 100f) / (HingeTracker.FLAT_ENTER_DEG - HingeTracker.CLOSED_ENTER_DEG)
        assertEquals("at rest on the hinge's own angle", there, com.mccal.folio.duet.DuetClip.progress(held), .06f)
    }

    @Test fun `the cover's preview is let down to dark before the phone shuts, so Android's dark gap is not a blink`() {
        assertEquals(1f, previewLetDown(180f), 0f); assertEquals(1f, previewLetDown(PREVIEW_FALL_FROM_DEG), 0f)
        assertEquals(0f, previewLetDown(PREVIEW_DARK_DEG), 0f); assertEquals(0f, previewLetDown(0f), 0f)
        var last = 1f
        for (a in 60 downTo 10) { val v = previewLetDown(a.toFloat()); assertTrue(v <= last + 1e-6f); last = v }
        // A whole fold on a real hinge angle, 100 degrees a second: the cover lights, is brightest past half way, and is dark at the shut.
        val fold = timeline(expanded = true)
        val light = mutableListOf<Float>()
        fold.play(sweep(0, 180f, 0f, 1_800), until = 1_800) { t -> light += fold.coverPreviewLight(t) ?: 0f }
        assertTrue("it lights with the fold: ${light[60]}", light[60] > .3f)
        assertTrue("brightest past half way: ${light.max()}", light.max() > .6f && light.indexOf(light.max()) in 90..135)
        assertTrue("dark by the time the phone is nearly shut: ${light[168]}", light[168] <= .06f)
        assertTrue("it goes down as a fade, never faster than the light's own cap", light.zipWithNext().all { (a, b) -> a - b <= .03f })
    }

    @Test fun `closing again after reopening carries straight on`() {
        val fold = timeline(expanded = true)
        val readings = sweep(0, 180f, 90f, 800) + sweep(820, 90f, 150f, 600) + sweep(1_440, 150f, 40f, 900)
        val m = fold.play(readings, until = 2_400)
        val steps = m.zipWithNext { a, b -> kotlin.math.abs(b - a) }
        assertTrue("no jump (largest ${steps.max()})", steps.all { it < .09f })
        assertTrue("strong again by 40 degrees: ${m.last()}", m.last() > .6f)
    }

    @Test fun `holding it part way lets go gently, with a slower follow, not a snap`() {
        val fold = timeline(expanded = true)
        val closing = sweep(0, 180f, 100f, 700)
        fold.play(closing, until = 700)
        assertEquals("quick while following the hand", 28f, fold.followMs, 1e-3f)
        // held still for well over STALL_MS
        val held = (710L..2_000L step 10L).map { fold.targetM(it) }
        assertEquals("then it lets go", 0f, held.last(), 1e-4f)
        assertTrue("with a soft release: ${fold.followMs}", fold.followMs > 100f)
    }

    @Test fun `a new fold goes back to quick tracking after a release`() {
        val fold = timeline(expanded = true)
        fold.play(sweep(0, 180f, 100f, 700), until = 2_000)
        assertTrue(fold.followMs > 100f)
        fold.onAngle(180f, 3_000_000_000L, 3_000L)
        fold.onAngle(120f, 3_100_000_000L, 3_100L)
        assertEquals("quick again", 28f, fold.followMs, 1e-3f)
    }

    // The cover opening, as traced on the Fold8 on 7 Oct 2026: the old curve was already 31% at 14 degrees and popped in within two frames.
    @Test fun `the cover builds from nothing as it leaves closed`() {
        // The shader eases the ramp once (smoothstep), so what shows at an angle is shaderEase(coverBuildAtAngle(angle)).
        fun shaderEase(x: Float) = x * x * (3f - 2f * x)
        assertEquals(0f, coverBuildAtAngle(0f), 1e-6f)
        assertEquals(0f, coverBuildAtAngle(5f), 1e-6f)
        assertTrue("barely anything shows at 14 degrees (was .31): ${shaderEase(coverBuildAtAngle(14f))}", shaderEase(coverBuildAtAngle(14f)) < .05f)
        assertTrue("and it is a straight ramp, so the shader's single ease is the only one: ${coverBuildAtAngle(47.5f)}", kotlin.math.abs(coverBuildAtAngle(47.5f) - .5f) < 1e-3f)
    }

    @Test fun `the cover never hits suddenly and is full by the handoff`() {
        val curve = (0..96).map { coverBuildAtAngle(it.toFloat()) }
        assertTrue("only ever grows", curve.zipWithNext().all { (a, b) -> b >= a - 1e-6f })
        assertTrue("no degree adds more than 4%: ${curve.zipWithNext { a, b -> b - a }.max()}", curve.zipWithNext { a, b -> b - a }.max() < .04f)
        assertEquals("full at 90 degrees, the handoff", 1f, coverBuildAtAngle(90f), 1e-6f)
        assertEquals(1f, coverBuildAtAngle(96f), 1e-6f)
        assertTrue("about half way up at the middle of the range: ${coverBuildAtAngle(48f)}", coverBuildAtAngle(48f) in 0.4f..0.6f)
    }

    @Test fun `on a continuous angle the cover follows the hinge up to the handoff without a jump`() {
        val fold = timeline(expanded = false)
        // Closed, then a slow open: the first few in-between readings teach the timeline the angle is continuous.
        val readings = listOf(0L to 0f) + sweep(100, 3f, 96f, 1_000, stepMs = 20)
        val m = fold.play(readings, until = 1_200)
        val tail = m.drop(25) // after it has learned the angle is continuous
        val steps = tail.zipWithNext { a, b -> kotlin.math.abs(b - a) }
        assertTrue("no jump (largest ${steps.max()})", steps.all { it < .06f })
        assertTrue("it only grows while opening", tail.zipWithNext().all { (a, b) -> b >= a - 1e-4f })
        assertTrue("and is full at the handoff: ${m.last()}", m.last() > .97f)
    }

    @Test fun `when only steps are known the cover eases in and out over a short time`() {
        val fold = timeline(expanded = false)
        fold.play(listOf(0L to 0f), until = 50)
        fold.onAngle(90f, 100_000_000L, 100L)
        val m = (100L..500L step 10L).map { fold.targetM(it) }
        assertTrue("starts gently: ${m[1]}", m[1] < .08f)
        assertTrue("only grows", m.zipWithNext().all { (a, b) -> b >= a - 1e-4f })
        assertEquals("full by 300 ms", 1f, m.last(), 1e-3f)
    }

    // Traced 7 Oct 2026: real openings average 300 deg/s, and the cover effect used to step 16 to 31% in a single frame at flick speeds.
    @Test fun `a flick open builds over a visible moment and never steps by a fifth in a frame`() {
        val fold = timeline(expanded = false)
        val m = fold.play(listOf(0L to 0f) + sweep(100, 3f, 112f, 230), until = 700)
        val tail = m.drop(8) // past the first few readings, which are what teach the timeline the angle is continuous
        val steps = tail.zipWithNext { a, b -> b - a }
        assertTrue("no step over 6.5% in 10 ms (largest ${steps.max()})", steps.all { it < .065f })
        assertTrue("it still gets there: ${m.last()}", m.last() > .95f)
    }

    @Test fun `a slow open is not held back by the limit`() {
        val fold = timeline(expanded = false)
        val m = fold.play(listOf(0L to 0f) + sweep(100, 3f, 96f, 1_400), until = 1_500)
        // At 66 degrees a second the curve is the limit, not the rise rate: every sample is the curve itself (within the filter's few degrees).
        val late = m[110]
        assertTrue("near the curve at 70 degrees: $late vs ${coverBuildAtAngle(70f)}", kotlin.math.abs(late - coverBuildAtAngle(70f)) < .12f)
    }

    @Test fun `going back down the cover follows the hand at once`() {
        val fold = timeline(expanded = false)
        val up = sweep(100, 3f, 70f, 300); val down = sweep(420, 70f, 25f, 200)
        val m = fold.play(listOf(0L to 0f) + up + down, until = 700)
        val peak = m.maxOrNull()!!
        val drops = m.drop(m.indexOf(peak)).zipWithNext { a, b -> b - a }
        assertTrue("it falls without being limited, and is well down by the end: ${m.last()} from $peak", m.last() < peak - .3f)
        assertTrue("never rises again on the way back", drops.all { it <= .02f })
    }

    @Test fun `the cover angle trails the hand by only a few degrees`() {
        val fold = timeline(expanded = false)
        fold.play(listOf(0L to 0f) + sweep(100, 3f, 110f, 360), until = 460)
        val lag = 110f - fold.coverAngle!!
        assertTrue("about 7 degrees at 300 deg/s, was about 21: $lag", lag in 0f..12f)
    }

    @Test fun `the hinge light is faint, peaks half way, and is gone at the handoff`() {
        assertEquals(0f, coverLightAlpha(0f, reduceMotion = false), 1e-6f)
        assertEquals(0f, coverLightAlpha(1f, reduceMotion = false), 1e-3f)
        assertEquals(.14f, coverLightAlpha(.5f, reduceMotion = false), 1e-3f)
        assertTrue("never brighter than 14%", (0..100).all { coverLightAlpha(it / 100f, false) <= .1401f })
        assertEquals("none under Reduce Motion", 0f, coverLightAlpha(.5f, reduceMotion = true), 1e-6f)
    }

    @Test fun `fold times saved as zero or nonsense do not reach the shader as NaN`() {
        ApplicationProvider.getApplicationContext<android.content.Context>().getSharedPreferences("folio", 0).edit()
            .putFloat("fold_close_ms", 0f).putFloat("fold_open_ms", Float.NaN).commit()
        val fold = timeline(expanded = true)
        val m = fold.play(listOf(0L to 180f, 200L to 90f, 400L to 90f, 600L to 0f), until = 800)
        assertTrue("every strength is a number: $m", m.all { it.isFinite() })
        assertTrue("and the fold still builds", m.max() > .5f)
    }

    @Test fun `a stepped fold that stalls lets go gently, not with the quick follow`() {
        val fold = timeline(expanded = true)
        fold.play(listOf(0L to 180f, 200L to 90f), until = 3_000)
        assertEquals("the effect has let go", 0f, fold.targetM(3_000), 1e-4f)
        assertTrue("with a soft release: ${fold.followMs}", fold.followMs > 100f)
    }

    @Test fun `a stepped fold closed for too long lets go gently`() {
        val fold = timeline(expanded = true)
        fold.play(listOf(0L to 180f, 200L to 90f, 400L to 0f), until = 400 + 1_900)
        assertEquals("the effect has let go", 0f, fold.targetM(2_400), 1e-4f)
        assertTrue("with a soft release: ${fold.followMs}", fold.followMs > 100f)
    }

    @Test fun `a stepped fold opened back up lets go gently`() {
        val fold = timeline(expanded = true)
        fold.play(listOf(0L to 180f, 200L to 90f, 400L to 180f), until = 600)
        assertEquals("the effect has let go", 0f, fold.targetM(600), 1e-4f)
        assertTrue("with a soft release: ${fold.followMs}", fold.followMs > 100f)
    }

    @Test fun `a stepped fold begun during the opening fade takes over at once and does not pop in later`() {
        val fold = timeline(expanded = false)
        val readings = listOf(0L to 0f, 200L to 90f, 650L to 180f, 700L to 90f)
        val m = fold.play(readings, until = 1_800) { t ->
            if (t == 300L) { fold.expanded = true; fold.onDisplaySwitched(t) }
            if (t == 350L) fold.onPanelLit(t)
        }
        // Samples are every 10 ms from t = 0; the second 90 reads at 700 ms.
        val after = m.drop(70 + 1)
        assertTrue("the fold starts from near nothing, not the fade's value: ${after.first()}", after.first() < .05f)
        assertTrue("it rises with the fold's own curve, never by more than .05 in 10 ms: $after", after.zipWithNext().all { (a, b) -> b - a <= .05f })
        assertTrue("and the fold is well under way later on: ${after.last()}", after.last() > .5f)
    }

    @Test fun `the cover's preview light glides between hinge readings, it does not step with them`() {
        val fold = timeline(expanded = true)
        val light = mutableListOf<Float>()
        fold.play(sweep(0, 180f, 60f, 1_200, stepMs = 40), until = 1_200) { t -> fold.coverPreviewLight(t)?.let { light += it } }
        // The steady middle of the fold, clear of its start and of the rise limit's early catch-up.
        val steps = light.subList(40, 100).zipWithNext { a, b -> b - a }
        val usual = steps.sorted()[steps.size / 2]
        assertTrue("it is moving: $usual", usual > 0f)
        assertTrue("every frame moves it, none repeats: ${steps.min()}", steps.min() > 0f)
        assertTrue("and none steps by more than twice the usual: ${steps.max()} against $usual", steps.max() <= usual * 2f)
    }

    @Test fun `a held frame freezes the fold that follows the hand instead of jumping it ahead`() {
        val fold = timeline(expanded = true)
        // A fast hand (300 degrees a second). The last reading is at 280 ms, so the glide is a quarter of the way to the next; an 80 ms frame must not carry it all the way.
        val readings = sweep(0, 180f, 0f, 600, stepMs = 40).filter { it.first <= 280L }
        fold.play(readings, until = 290)
        val before = fold.targetM(290)
        fold.absorbStall(80)
        val after = fold.targetM(370)
        assertTrue("it moved on at most a little, not by the 80 ms: $before to $after", kotlin.math.abs(after - before) <= .02f)
    }

    @Test fun `the light sits on the cover's hinge edge in every rotation`() {
        fun edge(rotation: Int) = coverHingeEdge(foldGeometry(rotation, null, 100f, 200f))
        assertEquals(CoverEdge.LEFT, edge(android.view.Surface.ROTATION_0))
        assertEquals(CoverEdge.BOTTOM, edge(android.view.Surface.ROTATION_90))
        assertEquals(CoverEdge.RIGHT, edge(android.view.Surface.ROTATION_180))
        assertEquals(CoverEdge.TOP, edge(android.view.Surface.ROTATION_270))
    }
}
