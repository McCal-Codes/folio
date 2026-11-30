package com.mccal.folio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Widgets sheet's sizes and settling (FeatureGate.WIDGET_SHEET), on the Fold8's cover (about 475 x 751 dp) and unfolded (932 x 704 dp). */
class PickerSheetTest {
    private val cover = 475f to 751f
    private val unfolded = 932f to 704f
    private val statusDp = 40f

    @Test fun `full height reaches from below the status area to the bottom`() {
        assertEquals(711f, pickerFullHeight(cover.second, statusDp), 0f)
        assertEquals(664f, pickerFullHeight(unfolded.second, statusDp), 0f)
        assertEquals(0f, pickerFullHeight(30f, statusDp), 0f)
    }

    @Test fun `half height is 55 percent of the screen when the content fits`() {
        val full = pickerFullHeight(cover.second, statusDp)
        assertEquals(cover.second * .55f, pickerHalfHeight(cover.second, full, minFitDp = 300f), .01f)
        assertEquals(unfolded.second * .55f, pickerHalfHeight(unfolded.second, pickerFullHeight(unfolded.second, statusDp), 0f), .01f)
    }

    @Test fun `half height grows past 55 percent when the content needs it, but never past full`() {
        val full = pickerFullHeight(cover.second, statusDp)
        assertEquals(full, pickerHalfHeight(cover.second, full, 900f), 0f)
    }

    @Test fun `minimum half height is the header, the first heading and a peek of the first card`() {
        assertEquals(48f + 150f + 37f + PICKER_ROW_GAP_DP + PICKER_PEEK_DP + 24f, pickerMinHalfHeight(48f, 150f, 37f, 24f), 0f)
    }

    /*
     * The Fold8's real windows. The header and heading heights are what the picker's layout adds up to (title row 6 + 48, destination chip
     * 8 + text + 16, search row 24 + 20 + text, the cover's app chips, the heading 12 + text); on the phone they are measured, not assumed.
     * Status area 36 dp unfolded and 40 dp on the cover, gesture bar 24 dp.
     */
    private fun heights(window: Pair<Float, Float>, status: Float, header: Float, heading: Float): Pair<Float, Float> {
        val full = pickerFullHeight(window.second, status)
        return pickerHalfHeight(window.second, full, pickerMinHalfHeight(48f, header, heading, 24f)) to full
    }

    @Test fun `unfolded at 1x and 2x text has two clearly different heights`() {
        val (half1, full1) = heights(unfolded, 36f, header = 162f, heading = 37f)
        assertEquals(704f * .55f, half1, .01f) // 381 dp of content fits in 55%
        assertEquals(668f, full1, 0f)
        assertTrue(pickerHasTwoHeights(half1, full1))
        val (half2, full2) = heights(unfolded, 36f, header = 230f, heading = 62f)
        assertEquals(474f, half2, .01f)
        assertTrue(pickerHasTwoHeights(half2, full2))
    }

    @Test fun `cover at 1x and 2x text has two heights, the half grown to fit`() {
        val (half1, full1) = heights(cover, statusDp, header = 252f, heading = 37f)
        assertEquals(471f, half1, .01f)
        assertEquals(711f, full1, 0f)
        assertTrue(pickerHasTwoHeights(half1, full1))
        val (half2, full2) = heights(cover, statusDp, header = 355f, heading = 62f)
        assertEquals(599f, half2, .01f)
        assertTrue(pickerHasTwoHeights(half2, full2))
    }

    @Test fun `half and full under 96 dp apart are one height`() {
        assertFalse(pickerHasTwoHeights(650f, 711f))
        assertFalse(pickerHasTwoHeights(711f, 711f))
        assertTrue(pickerHasTwoHeights(711f - PICKER_MIN_HEIGHT_STEP_DP, 711f))
        // A short window at 2x text: the content needs nearly all of it.
        val (half, full) = heights(932f to 500f, 36f, header = 230f, heading = 62f)
        assertFalse(pickerHasTwoHeights(half, full))
    }

    @Test fun `the gallery keeps two cards across beside the app list in the unfolded sheet`() {
        // The sheet's row is 621 less 18 each side; the gallery starts 12 dp past the crease, at 305 dp.
        assertEquals(2, pickerGalleryColumns(585f - 305f, PICKER_SHEET_CARD_MIN_DP))
        assertEquals(2, pickerGalleryColumns(585f - PICKER_LIST_DP, PICKER_SHEET_CARD_MIN_DP)) // no crease
        // The cover sheet and the old full-screen picker keep their counts.
        assertEquals(2, pickerGalleryColumns(475f - 36f, PICKER_CARD_MIN_DP))
        assertEquals(3, pickerGalleryColumns(932f - 36f - PICKER_LIST_DP, PICKER_CARD_MIN_DP))
        assertEquals(1, pickerGalleryColumns(100f, PICKER_CARD_MIN_DP))
    }

    @Test fun `a slow release settles on the nearer height`() {
        assertTrue(pickerSettlesFull(heightDp = 600f, velocityDpPerS = 0f, halfDp = 413f, fullDp = 711f))
        assertFalse(pickerSettlesFull(heightDp = 500f, velocityDpPerS = 0f, halfDp = 413f, fullDp = 711f))
        assertFalse(pickerSettlesFull(heightDp = 300f, velocityDpPerS = 100f, halfDp = 413f, fullDp = 711f))
        assertTrue(pickerSettlesFull(heightDp = 562f, velocityDpPerS = 0f, halfDp = 413f, fullDp = 711f)) // exactly between goes full
    }

    @Test fun `a fast flick goes the way it was thrown`() {
        assertTrue(pickerSettlesFull(heightDp = 430f, velocityDpPerS = PICKER_FLICK_DP_PER_S + 1f, halfDp = 413f, fullDp = 711f))
        assertFalse(pickerSettlesFull(heightDp = 700f, velocityDpPerS = -(PICKER_FLICK_DP_PER_S + 1f), halfDp = 413f, fullDp = 711f))
        // Just under the flick speed it is still the nearer height.
        assertFalse(pickerSettlesFull(heightDp = 430f, velocityDpPerS = PICKER_FLICK_DP_PER_S - 1f, halfDp = 413f, fullDp = 711f))
    }

    @Test fun `a drag stops a little below half and at full`() {
        val range = pickerDragRange(400f, 700f)
        assertEquals(280f, range.start, .01f)
        assertEquals(700f, range.endInclusive, 0f)
    }

    @Test fun `the cover screen gets the full width`() {
        assertEquals(PickerSheetFrame(0f, 475f), pickerSheetFrame(cover.first))
    }

    @Test fun `the unfolded screen gets a centered sheet two thirds of the width`() {
        val frame = pickerSheetFrame(unfolded.first)
        assertEquals(621f, frame.widthDp, 0f)
        assertEquals((932f - 621f) / 2f, frame.xDp, 0f)
        assertEquals(unfolded.first, frame.xDp * 2 + frame.widthDp, 0f)
        assertTrue(frame.widthDp >= PICKER_LIST_MIN_DP) // the app list still stands beside the gallery
    }

    @Test fun `the app list ends a margin before the crease and the gallery starts a margin after`() {
        // The unfolded sheet's row: 621 dp less 18 dp each side, with the crease 293 dp from its start.
        val split = pickerHingeSplit(585f, listOf(293f..293f))
        assertNotNull(split)
        assertEquals(293f - PICKER_HINGE_MARGIN_DP, split!!.listDp, 0f)
        assertEquals(293f + PICKER_HINGE_MARGIN_DP, split.galleryStartDp, 0f)
    }

    @Test fun `no crease, or one that leaves no room, keeps the usual list`() {
        assertNull(pickerHingeSplit(585f, emptyList()))
        assertNull(pickerHingeSplit(585f, listOf(100f..100f))) // the list would be too narrow
        assertNull(pickerHingeSplit(585f, listOf(500f..500f))) // the gallery would be too narrow
        assertNull(pickerHingeSplit(585f, listOf(0f..0f, 585f..585f))) // at the edges, not inside
    }
}
