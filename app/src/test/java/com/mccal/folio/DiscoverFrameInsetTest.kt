package com.mccal.folio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Google Discover's frame beside Home ends above Folio's page controls (and the bottom dock bar), never under them. */
class DiscoverFrameInsetTest {
    @Test fun neverLessThanTheFramesOwnEdge() {
        assertEquals(DISCOVER_FRAME_EDGE_DP, discoverFrameBottomInset(0f, 0f), 0f)
        assertEquals(DISCOVER_FRAME_EDGE_DP, discoverFrameBottomInset(10f, 0f), 0f)
    }

    @Test fun clearsTheStripWithAGap() {
        val strip = homeControlsSpace(isDefaultHome = true, measuredDp = 0f)
        val inset = discoverFrameBottomInset(strip, 0f)
        assertEquals(strip + DISCOVER_CONTROLS_GAP_DP, inset, 0f)
        assertTrue(inset > DISCOVER_FRAME_EDGE_DP)
    }

    @Test fun clearsThePreviewBarAndLargeText() {
        // Before Folio is the Home app the Preview bar sits above the strip; at 200% text the measured column is taller still.
        val measuredAt200 = 230f
        val controls = homeControlsSpace(isDefaultHome = false, measuredDp = measuredAt200)
        assertEquals(controls + DISCOVER_CONTROLS_GAP_DP, discoverFrameBottomInset(controls, 0f), 0f)
        assertTrue(discoverFrameBottomInset(controls, 0f) >= measuredAt200 + DISCOVER_CONTROLS_GAP_DP)
    }

    @Test fun clearsTheBottomDockBarToo() {
        val controls = homeControlsSpace(isDefaultHome = true, measuredDp = 54f)
        val dockBar = 72f + 8f
        assertEquals(controls + dockBar + DISCOVER_CONTROLS_GAP_DP, discoverFrameBottomInset(controls, dockBar), 0f)
    }

    @Test fun sideRailOutsideThePagerChangesNothing() {
        // Side rail dock: the pager already ends before the rail, so the frame keeps its 32 / 16 edges.
        assertEquals(132f to 1784f, discoverFrameEdges(100f, 1800f, 1830f, 1950f, 32f, 16f, 12f))
        assertEquals(132f to 1784f, discoverFrameEdges(100f, 1800f, 0f, 0f, 32f, 16f, 12f))
    }

    @Test fun bottomDockStopsShortOfTheRightColumn() {
        assertEquals(84f to 1758f, discoverFrameEdges(0f, 1968f, 1770f, 1930f, 84f, 42f, 12f))
    }

    @Test fun leftHandedOrRightToLeftStopsShortOfTheLeftColumn() {
        assertEquals(210f to 1926f, discoverFrameEdges(0f, 1968f, 38f, 198f, 84f, 42f, 12f))
    }

    @Test fun emptyStripWithSideRailLetsTheFrameReachItsOwnEdge() {
        val controls = homeControlsSpace(isDefaultHome = true, measuredDp = 54f)
        assertEquals(DISCOVER_FRAME_EDGE_DP, discoverFrameBottomInset(controls, 0f, stripEmpty = true), 0f)
    }

    @Test fun emptyStripNeverGoesUnderTheGestureBar() {
        val controls = homeControlsSpace(isDefaultHome = true, measuredDp = 54f)
        assertEquals(48f, discoverFrameBottomInset(controls, 0f, stripEmpty = true, gestureInsetDp = 48f), 0f)
        assertEquals(DISCOVER_FRAME_EDGE_DP, discoverFrameBottomInset(controls, 0f, stripEmpty = true, gestureInsetDp = 24f), 0f)
    }

    @Test fun emptyStripWithABottomDockBarStaysAboveTheBar() {
        val controls = homeControlsSpace(isDefaultHome = true, measuredDp = 54f)
        val dockBar = 80f
        assertEquals(controls + dockBar + DISCOVER_CONTROLS_GAP_DP, discoverFrameBottomInset(controls, dockBar, stripEmpty = true), 0f)
    }

    @Test fun backToHomeIconInTheStripKeepsTheFrameAboveIt() {
        val controls = homeControlsSpace(isDefaultHome = true, measuredDp = 54f)
        assertEquals(controls + DISCOVER_CONTROLS_GAP_DP, discoverFrameBottomInset(controls, 0f, stripEmpty = false), 0f)
    }

    @Test fun previewBarShowingKeepsTheFrameAboveIt() {
        val controls = homeControlsSpace(isDefaultHome = false, measuredDp = 130f)
        assertEquals(controls + DISCOVER_CONTROLS_GAP_DP, discoverFrameBottomInset(controls, 0f, stripEmpty = true, previewBar = true), 0f)
    }

    @Test fun negativeInputsAreIgnored() {
        assertEquals(DISCOVER_FRAME_EDGE_DP, discoverFrameBottomInset(-40f, -20f), 0f)
    }
}
