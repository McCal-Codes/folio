package com.mccal.folio

import org.junit.Assert.assertEquals
import org.junit.Test

/** A Home page pane gets the same geometry on Home and in the App Library, so a swipe there does not recompose every page. */
class PagePaneGeometryTest {
    // The Fold cover screen, in dp, with the Side Bar dock and the status rail.
    private fun cover(inLibrary: Boolean, railControls: Int) =
        homeGeometry(412f, 670f, LayoutPreset(), labels = true, statusHeight = 160f, inLibrary = inLibrary, railControls = railControls, homeRailControls = 0)

    @Test fun libraryAndHomeGiveTheSamePaneGeometry() {
        assertEquals(cover(inLibrary = false, railControls = 0).forPagePane(), cover(inLibrary = true, railControls = 1).forPagePane())
    }

    @Test fun everythingAPaneReadsIsKept() {
        val home = cover(inLibrary = false, railControls = 0)
        val pane = home.forPagePane()
        assertEquals(home.copy(dockTop = 0f, dockHeight = 0f, dockRowHeight = 0f, dockIcon = 0f, dockPitch = 0f, dockShownSlots = 0), pane)
        assertEquals(home.gridWidth, pane.gridWidth)
        assertEquals(home.contentTop, pane.contentTop)
        assertEquals(home.rowHeight, pane.rowHeight)
        assertEquals(home.iconSize, pane.iconSize)
    }
}
