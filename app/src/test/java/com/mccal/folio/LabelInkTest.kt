package com.mccal.folio

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LabelInkTest {
    /** A flat patch of the picture at relative luminance [l]. */
    private fun flat(l: Float) = RegionStats(l, l, l, 128f, 128f, 128f)
    private val paleSky = flat(.85f)
    private val darkGround = flat(.02f)
    /** Bright and dark mixed in one label's patch: neither ink reaches 4.5:1. */
    private val mixed = RegionStats(.4f, .02f, .9f, 128f, 128f, 128f)

    private fun worst(dark: Boolean, r: RegionStats) = worstCase(labelInkLuminance(dark), r)

    @Test fun homeInkIsKeptWhenItReachesTheTarget() {
        assertFalse(preferredLabelDark(homeDark = false, region = darkGround))
        assertTrue(preferredLabelDark(homeDark = true, region = paleSky))
    }

    @Test fun theOtherInkIsUsedWhenHomesFallsShortAndTheOtherIsBetter() {
        // White ink over pale sky is under 2:1; dark ink is far better.
        assertTrue(worst(false, paleSky) < 2f)
        assertTrue(preferredLabelDark(homeDark = false, region = paleSky))
        assertFalse(preferredLabelDark(homeDark = true, region = darkGround))
    }

    @Test fun anInkThatCannotBeBeatenStays() {
        val choice = nextLabelInk(null, homeDark = false, automatic = true, region = mixed, now = 0L)
        assertEquals(worst(choice.dark, mixed) >= worst(!choice.dark, mixed), true)
    }

    @Test fun noHaloWhenTheInkAlreadyReadsWell() {
        assertEquals(0f, labelHalo(false, darkGround), 0f)
        assertEquals(0f, labelHalo(true, paleSky), 0f)
    }

    @Test fun haloIsClampedBetweenTheClocksSoftestAndTheLabelCap() {
        listOf(mixed, flat(.5f), flat(.35f), RegionStats(.5f, .3f, 1f, 0f, 0f, 0f)).forEach { r ->
            listOf(false, true).forEach { dark ->
                val h = labelHalo(dark, r)
                if (h != 0f) assertTrue("$h", h >= CLOCK_SHADE_MIN && h <= LABEL_SHADE_MAX)
            }
        }
        assertTrue(LABEL_SHADE_MAX < CLOCK_SHADE_MAX)
        assertTrue(labelHalo(false, flat(.6f)) > 0f)
        assertTrue(labelHalo(false, flat(1f)) > labelHalo(false, flat(.6f)))
    }

    @Test fun aHandPickedInkNeverFlipsButGainsTheHalo() {
        val light = nextLabelInk(null, homeDark = false, automatic = false, region = paleSky, now = 0L)
        assertFalse(light.dark)
        assertTrue(light.halo > 0f)
        val dark = nextLabelInk(light, homeDark = true, automatic = false, region = darkGround, now = 1_000_000L)
        assertTrue(dark.dark)
        assertTrue(dark.halo > 0f)
        // Over any patch, at any time, the ink is exactly the setting.
        for (l in 0..100) listOf(false, true).forEach { home ->
            assertEquals(home, nextLabelInk(null, home, false, flat(l / 100f), 0L).dark)
        }
    }

    @Test fun haloShadowGrowsWithTheHalo() {
        val plain = HomeInk(dark = false).labelShadow
        val strong = HomeInk(dark = false, halo = LABEL_SHADE_MAX).labelShadow
        assertTrue(strong.color.alpha > plain.color.alpha)
        assertTrue(strong.blurRadius > plain.blurRadius)
        assertEquals(plain, HomeInk(dark = false, halo = 0f).labelShadow)
    }

    @Test fun betweenThreeAndFourPointFiveTheKeptInkStays() {
        // White ink at about 3.5:1 over a flat patch where dark ink would be better.
        val l = 1.05f / 3.5f - .05f
        val region = flat(l)
        val white = LabelInkChoice(dark = false, halo = 0f)
        assertTrue(worst(false, region) in LABEL_INK_FLIP_BELOW..LABEL_INK_MIN_CONTRAST)
        assertTrue(worst(true, region) > worst(false, region))
        assertFalse(nextLabelInk(white, homeDark = false, automatic = true, region = region, now = 1_000_000L).dark)
        // But the first choice, with nothing to keep, takes the better ink.
        assertTrue(nextLabelInk(null, homeDark = false, automatic = true, region = region, now = 0L).dark)
    }

    @Test fun aSweepOfBrightnessNeverFlipsBetweenThreeAndFourPointFive() {
        var choice: LabelInkChoice? = null
        var now = 0L
        var flips = 0
        // Up and down the whole range, one step a second, a few times over.
        val sweep = (0..100) + (100 downTo 0) + (0..100) + (100 downTo 0)
        for (step in sweep) {
            val region = flat(step / 100f)
            val before = choice
            now += 1_000L
            choice = nextLabelInk(choice, homeDark = false, automatic = true, region = region, now = now)
            if (before != null && before.dark != choice.dark) {
                flips++
                assertTrue("flipped at ${step / 100f} holding ${worst(before.dark, region)}:1", worst(before.dark, region) < LABEL_INK_FLIP_BELOW)
            }
        }
        assertTrue(flips > 0)
    }

    @Test fun aLabelNeverFlipsTwiceWithinTheHold() {
        var choice = nextLabelInk(null, false, true, darkGround, 0L)
        var now = 0L
        val flipTimes = mutableListOf<Long>()
        // Alternate a very bright and a very dark patch every second, as a flickering source would.
        repeat(200) { n ->
            now += 1_000L
            val before = choice
            choice = nextLabelInk(choice, false, true, if (n % 2 == 0) flat(1f) else flat(0f), now)
            if (before.dark != choice.dark) flipTimes += now
        }
        assertTrue(flipTimes.isNotEmpty())
        flipTimes.zipWithNext().forEach { (a, b) -> assertTrue(b - a >= HOME_INK_HOLD_MS) }
    }

    @Test fun cacheKeysChangeWithThePhotoTheWindowAndTheGridButNotAPixelNudge() {
        val boxes = listOf(Rect(.1025f, .5025f, .3525f, .5325f), Rect(.3525f, .5025f, .6025f, .5325f))
        val key = labelGridKey("a#1", .46f, boxes)
        assertEquals(key, labelGridKey("a#1", .46f, boxes.map { it.translate(.001f, .001f) }))
        assertNotEquals(key, labelGridKey("a#2", .46f, boxes))
        assertNotEquals(key, labelGridKey("b#1", .46f, boxes))
        assertNotEquals(key, labelGridKey("a#1", .75f, boxes))
        assertNotEquals(key, labelGridKey("a#1", .46f, boxes.map { it.translate(0f, .05f) }))
        assertNotEquals(key, labelGridKey("a#1", .46f, boxes.take(1)))
    }

    @Test fun cacheKeepsTheLastFewGridsAndNoMore() {
        LabelRegionCache.clear()
        val keys = (1..6).map { labelGridKey("p#$it", .5f, listOf(Rect(0f, 0f, 1f, 1f))) }
        keys.forEach { LabelRegionCache.put(it, listOf(flat(.5f))) }
        assertEquals(null, LabelRegionCache.get(keys[0]))
        assertEquals(listOf(flat(.5f)), LabelRegionCache.get(keys[5]))
        LabelRegionCache.clear()
    }

    @Test fun boxesRunRowByRowAndStayInTheWindow() {
        val boxes = labelBoxes(4, 2, { c, _ -> c * 80f }, { r -> r * 100f }, 80f, 20f, 100f, 60f, 14f, 400f, 800f)
        assertEquals(8, boxes.size)
        assertTrue(boxes[1].left > boxes[0].left)
        assertTrue(boxes[4].top > boxes[0].top)
        assertTrue(boxes.all { it.left in 0f..1f && it.right in 0f..1f && it.top in 0f..1f && it.bottom in 0f..1f && it.right > it.left && it.bottom > it.top })
        assertEquals(emptyList<Rect>(), labelBoxes(4, 2, { c, _ -> c * 80f }, { r -> r * 100f }, 80f, 0f, 0f, 60f, 14f, 0f, 800f))
    }

    @Test fun statsForAnOldGridAreNeverUsedForANewOne() {
        val boxes = listOf(Rect(0f, .1f, .25f, .12f))
        val old = labelGridKey("a#1", .46f, boxes)
        val folded = labelGridKey("a#1", .75f, boxes)
        val result = LabelRegionResult(old, boxes, listOf(flat(.5f)))
        assertEquals(result, matchingLabelRegions(result, old))
        assertEquals(null, matchingLabelRegions(result, folded))
        assertEquals(null, matchingLabelRegions(result, null))
        assertEquals(null, matchingLabelRegions(null, old))
    }

    @Test fun theGridTopIsTakenInTheSameStepsAsTheBoxes() {
        // Under a 200th of the window is the same grid, so a slow drift does not start the work again each frame.
        assertEquals(quantizedGridTop(100f, 800f), quantizedGridTop(101f, 800f))
        assertNotEquals(quantizedGridTop(100f, 800f), quantizedGridTop(108f, 800f))
        assertEquals(0, quantizedGridTop(100f, 0f))
    }

    @Test fun aGridOnTheRightPaneIsReadOnTheRight() {
        // Unfolded, Home's page can be the right pane (a dev Fold, beta 10 RC): its labels read the right half of the photo, where
        // they are drawn, not a guess at the left pane.
        val boxes = labelBoxes(4, 1, { c, _ -> c * 80f }, { 0f }, 80f, 500f, 100f, 60f, 14f, 932f, 700f)
        assertTrue(boxes.all { it.left > .5f })
        assertEquals(500f / 932f, boxes.first().left, .001f)
    }

    @Test fun aPageBesideTheOneShownIsPending() {
        assertEquals(emptyList<Rect>(), labelBoxes(4, 1, { c, _ -> c * 80f }, { 0f }, 80f, 932f, 100f, 60f, 14f, 932f, 700f))
        assertEquals(emptyList<Rect>(), labelBoxes(4, 1, { c, _ -> c * 80f }, { 0f }, 80f, -400f, 100f, 60f, 14f, 932f, 700f))
    }

    @Test fun aPageSwipedAcrossIsANewGrid() {
        assertEquals(quantizedGridCorner(400f, 100f, 932f, 700f), quantizedGridCorner(401f, 100f, 932f, 700f))
        assertNotEquals(quantizedGridCorner(500f, 100f, 932f, 700f), quantizedGridCorner(40f, 100f, 932f, 700f))
    }

    @Test fun theDimFadingInGivesFewRegionsNotOnePerFrame() {
        val frames = (0..18).map { quantizedShade(.3f * it / 18f) }.distinct()
        assertTrue(frames.size <= 7)
        assertEquals(0f, quantizedShade(0f))
        assertEquals(.3f, quantizedShade(.3f), .0001f)
        assertEquals(1f, quantizedShade(1.4f))
    }
}
