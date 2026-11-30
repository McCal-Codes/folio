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

    @Test fun `half height grows to fit the header and a row at large text, but never past full`() {
        val full = pickerFullHeight(cover.second, statusDp)
        // 200% text on the cover: a tall header and a tall first row no longer fit in 55%.
        val fit = pickerMinHalfHeight(handleDp = 48f, headerDp = 300f, firstRowDp = 180f, bottomInsetDp = 24f)
        assertEquals(552f, fit, 0f)
        assertEquals(552f, pickerHalfHeight(cover.second, full, fit), 0f)
        assertEquals(full, pickerHalfHeight(cover.second, full, 900f), 0f)
    }

    @Test fun `minimum half height adds its parts`() {
        assertEquals(48f + 150f + 200f + 0f, pickerMinHalfHeight(48f, 150f, 200f, 0f), 0f)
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
