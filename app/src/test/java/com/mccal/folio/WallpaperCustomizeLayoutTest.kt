package com.mccal.folio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where the wallpaper preview's color panel goes and how much of Home it leaves, on the Fold8's two screens (dp). */
class WallpaperCustomizeLayoutTest {
    // The Fold8's inner and cover screens, less the room the name, credit, toggle and buttons always keep (176 + 44).
    private val innerWidth = 932f; private val innerHeight = 704f - 220f
    private val coverWidth = 475f; private val coverHeight = 751f - 220f
    private val panel = WALLPAPER_TWEAK_PANEL_DP + FolioSpace.SMALL.toFloat()

    @Test fun `the open inner screen puts the panel at the side and the cover screen at the bottom`() {
        assertTrue(previewIsOpen(932f, 704f))
        assertFalse(previewIsOpen(475f, 751f))
    }

    @Test fun `with the panel at the side the inner screen's Home stays well over half its size`() {
        val scale = customizeHomeScale(innerWidth, innerHeight, 2, TWEAK_SIDE_ROOM_DP.toFloat(), 0f, 1f)
        assertTrue("Home drawn at $scale of its size", scale > .85f)
        // The old layout kept 268 dp more under Home for the panel, which left it under half its size.
        val old = customizeHomeScale(innerWidth, innerHeight, 2, 0f, 268f, 1f)
        assertTrue(old < .5f && scale > old)
    }

    @Test fun `the tighter bottom panel leaves the cover screen's Home more room than before`() {
        val scale = customizeHomeScale(coverWidth, coverHeight, 1, 0f, panel, 1f)
        val old = customizeHomeScale(coverWidth, coverHeight, 1, 0f, 268f, 1f)
        assertTrue("now $scale, before $old", scale > old)
    }

    @Test fun `Home is full size when Customize is closed and never passes either end`() {
        assertEquals(1f, customizeHomeScale(innerWidth, innerHeight, 2, TWEAK_SIDE_ROOM_DP.toFloat(), 0f, 0f), 0f)
        val open = customizeHomeScale(coverWidth, coverHeight, 1, 0f, panel, 1f)
        // A spring that passes its target a little must not shrink Home past where it settles, or grow it past full size.
        assertEquals(open, customizeHomeScale(coverWidth, coverHeight, 1, 0f, panel, 1.05f), 0f)
        assertEquals(1f, customizeHomeScale(coverWidth, coverHeight, 1, 0f, panel, -.05f), 0f)
        val half = customizeHomeScale(coverWidth, coverHeight, 1, 0f, panel, .5f)
        assertEquals((1f + open) / 2f, half, 1e-5f)
    }

    @Test fun `room the panel does not take away never makes Home bigger`() {
        // A wide, short area is limited by its height, so taking a little width costs nothing; it must not come out above 1.
        assertEquals(1f, customizeHomeScale(2000f, 400f, 2, 100f, 0f, 1f), 0f)
        assertEquals(1f, customizeHomeScale(0f, 0f, 1, 0f, 0f, 1f), 0f)
    }

    @Test fun `Reset colors moves under the dots in the side panel and stays beside them in the cover's bottom panel`() {
        // Five 48 dp dots with 4 dp gaps, an 8 dp gap and a 100 dp Reset colors (measured on the Fold8).
        val dots = 5 * 48 + 4 * FolioSpace.TINY
        val inside = 2 * FolioSpace.MEDIUM
        assertFalse(presetRowFits(dots, 100, FolioSpace.SMALL, WALLPAPER_TWEAK_SIDE_MAX_WIDTH_DP - inside))
        assertTrue(presetRowFits(dots, 100, FolioSpace.SMALL, 475 - 2 * FolioSpace.XXL - inside))
        // A long translation moves it under them on the cover too.
        assertFalse(presetRowFits(dots, 200, FolioSpace.SMALL, 475 - 2 * FolioSpace.XXL - inside))
    }

    @Test fun `pages fit by whichever side runs out first`() {
        assertEquals(400f, homeFitHeight(2000f, 400f, 2), 0f)
        assertEquals(720f, homeFitHeight(420f, 2000f, 1), 1e-3f)
    }
}
