package com.mccal.folio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CategoryCardPlacementTest {
    private fun place(tileLeft: Float, tileTop: Float, areaW: Float = 400f, areaH: Float = 800f, cardH: Float = 300f,
        maxW: Float = 560f, minW: Float = 290f, fold: ClosedFloatingPointRange<Float>? = null) =
        categoryCardPlacement(tileLeft, tileTop, tileLeft + 100f, tileTop + 100f, areaW, areaH, cardH, maxW, minW, 16f, fold)

    @Test fun `on the cover it is centered on its tile and kept on screen`() {
        val p = place(150f, 350f)
        assertEquals(368f, p.width, 0f)
        assertEquals(16f, p.left, 0f) // wider than the room left and right of the tile, so it fills between the margins
        assertEquals(250f, p.top, 0f) // centered on the tile's middle (400)
        assertFalse(p.crossesFold)
    }

    @Test fun `a tile near the bottom keeps the card above the margin`() {
        assertEquals(800f - 16f - 300f, place(150f, 690f).top, 0f)
        assertEquals(16f, place(150f, 0f).top, 0f)
    }

    @Test fun `a card taller than the screen starts at the top margin`() {
        assertEquals(16f, place(150f, 300f, cardH = 900f).top, 0f)
    }

    @Test fun `unfolded, it stays in the tile's half when it fits`() {
        val fold = 440f..460f
        val right = place(700f, 300f, areaW = 900f, fold = fold)
        assertFalse(right.crossesFold)
        assertTrue(right.left >= 460f + 16f)
        assertTrue(right.left + right.width <= 900f - 16f)
        val left = place(50f, 300f, areaW = 900f, fold = fold)
        assertTrue(left.left >= 16f && left.left + left.width <= 440f - 16f)
    }

    @Test fun `when a half is too narrow it crosses, centered on the fold`() {
        val fold = 290f..310f
        val p = place(400f, 300f, areaW = 600f, minW = 300f, fold = fold)
        assertTrue(p.crossesFold)
        assertEquals(300f, p.left + p.width / 2, .01f)
        assertTrue(p.left >= 16f && p.left + p.width <= 600f - 16f)
    }

    @Test fun `the card is never wider than its most or the room`() {
        assertEquals(560f, place(400f, 300f, areaW = 1200f).width, 0f)
        assertEquals(0f, place(0f, 0f, areaW = 20f).width, 0f)
    }
}
