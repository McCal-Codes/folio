package com.mccal.folio

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Home with no apps on the cover screen (28 Nov 2026, a Fold8 on Android 17 with live Discover on). Discover's host sits
 * beside Home in a region Home measures. The phone was folded with Home out of sight, so the region handed over was still
 * the inner screen's (84,180 to 2154,1725 on a 2448 x 1848 screen). That does not fit the 1248 x 1972 cover screen, Window
 * Extensions dropped it and let the host fill the task, and Android stopped Home underneath: wallpaper, no icons, no dock.
 * Home could not put it right, because measuring happens only while Home shows.
 */
class DiscoverHostEmbeddingTest {
    @Test fun aRegionMeasuredOnTheInnerScreenDoesNotFitTheCoverScreen() {
        assertFalse(discoverViewportFits(84, 180, 2154, 1725, parentWidth = 1248, parentHeight = 1972))
    }

    @Test fun theSameRegionFitsTheScreenItWasMeasuredOn() {
        assertTrue(discoverViewportFits(84, 180, 2154, 1725, parentWidth = 2448, parentHeight = 1848))
    }

    @Test fun aRegionMeasuredOnTheCoverScreenFitsIt() {
        assertTrue(discoverViewportFits(84, 180, 954, 1850, parentWidth = 1248, parentHeight = 1972))
    }

    @Test fun aRegionTouchingTheEdgesStillFits() {
        assertTrue(discoverViewportFits(0, 0, 1248, 1972, parentWidth = 1248, parentHeight = 1972))
    }

    @Test fun aRegionPastAnyEdgeDoesNotFit() {
        assertFalse(discoverViewportFits(-1, 0, 100, 100, parentWidth = 1248, parentHeight = 1972))
        assertFalse(discoverViewportFits(0, -1, 100, 100, parentWidth = 1248, parentHeight = 1972))
        assertFalse(discoverViewportFits(0, 0, 1249, 100, parentWidth = 1248, parentHeight = 1972))
        assertFalse(discoverViewportFits(0, 0, 100, 1973, parentWidth = 1248, parentHeight = 1972))
    }

    @Test fun anEmptyRegionDoesNotFit() {
        assertFalse(discoverViewportFits(10, 10, 10, 200, parentWidth = 1248, parentHeight = 1972))
        assertFalse(discoverViewportFits(10, 10, 200, 10, parentWidth = 1248, parentHeight = 1972))
    }

    /** Each try hides Home for a moment, so a host that keeps covering Home gets one more try and then stays away. */
    @Test fun aHostThatKeepsCoveringHomeIsNotStartedAThirdTime() {
        assertTrue(discoverHostMayRetryEmbedding(0))
        assertTrue(discoverHostMayRetryEmbedding(1))
        assertFalse(discoverHostMayRetryEmbedding(2))
        assertFalse(discoverHostMayRetryEmbedding(5))
    }
}
