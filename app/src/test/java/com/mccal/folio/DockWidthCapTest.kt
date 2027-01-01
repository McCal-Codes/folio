package com.mccal.folio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unfolded with the fold at the center, a 650 to 679 dp window gives each Home page half its width. Beside the widest
 * Dock › Width the grid would stay at its 192 dp floor and run past the pager (which ends the dock's width and 28 dp
 * before the window's edge), cutting off the right page's last column. There the Side Bar is only as wide as the page allows.
 */
class DockWidthCapTest {
    /** The inner screen at a larger Screen zoom: 650 x 491 dp, judged at the phone's own density (841 dp wide). */
    private val zoomed = 841f / 650f

    private fun geometry(width: Float, height: Float, dock: Float, classScale: Float = zoomed) =
        homeGeometry(width, height, LayoutPreset(dockWidth = dock), true, statusHeight = 160f, classScale = classScale, foldAtCenter = true)

    /** Where the right page's grid ends, and where the pager ends (LauncherScreen's pagerWidth). */
    private fun rightGridEnd(g: HomeGeometry) = g.homeWidth + 16f + g.gridWidth
    private fun pagerEnd(width: Float, g: HomeGeometry) = width - g.dockWidth - 28f

    @Test fun `a 650 dp window with the widest dock cuts nothing off`() {
        val g = geometry(650f, 491f, MAX_DOCK_WIDTH)
        assertTrue(g.expanded)
        assertTrue("grid ${g.gridWidth}", g.gridWidth >= MIN_HOME_GRID)
        assertTrue("grid ends at ${rightGridEnd(g)}, pager at ${pagerEnd(650f, g)}", rightGridEnd(g) <= pagerEnd(650f, g) + .01f)
        assertEquals(325f - DOCK_GRID_MARGIN - MIN_HOME_GRID, g.dockWidth, .01f)
    }

    @Test fun `every window from 650 to 679 dp fits, whatever the dock's width`() {
        for (w in 650..679) for (dock in listOf(MIN_DOCK_WIDTH, 68f, 90f, MAX_DOCK_WIDTH)) {
            val g = geometry(w.toFloat(), 491f, dock)
            assertTrue("$w dp, dock $dock", rightGridEnd(g) <= pagerEnd(w.toFloat(), g) + .01f)
        }
    }

    @Test fun `the dock's apps keep their size, and fit the narrower Side Bar`() {
        val capped = geometry(650f, 491f, MAX_DOCK_WIDTH)
        assertEquals(dockIconSize(capped.iconSize), capped.dockIcon, .01f)
        // Dock › Size at its largest, which is what widens the dock to begin with.
        val big = homeGeometry(650f, 491f, LayoutPreset(dockWidth = MAX_DOCK_WIDTH, dockSize = MAX_DOCK_SIZE), true, statusHeight = 160f,
            classScale = zoomed, foldAtCenter = true)
        assertTrue("icon ${big.dockIcon} in ${big.dockWidth}", big.dockIcon <= big.dockWidth - 12f)
    }

    @Test fun `680 dp and wider, and the default dock, keep Dock › Width as set`() {
        for (w in 680..1200 step 20) for (dock in listOf(68f, MAX_DOCK_WIDTH))
            assertEquals("$w dp, dock $dock", dock, geometry(w.toFloat(), 491f, dock).dockWidth, 0f)
        assertEquals(68f, geometry(650f, 491f, 68f).dockWidth, 0f)
        // The cover and the fold-free inner screen are never capped.
        assertEquals(MAX_DOCK_WIDTH, homeGeometry(411f, 891f, LayoutPreset(dockWidth = MAX_DOCK_WIDTH), true).dockWidth, 0f)
        assertEquals(MAX_DOCK_WIDTH, homeGeometry(841f, 701f, LayoutPreset(dockWidth = MAX_DOCK_WIDTH), true).dockWidth, 0f)
    }
}
