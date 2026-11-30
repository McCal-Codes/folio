package com.mccal.folio

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * A Home page that fits its pane must not scroll. The page's 8 dp of room under the last row used to be added even when the
 * rows already filled the pane, so a short upward drag on the unfolded right page scrolled it by those 8 dp (21 px on a Fold)
 * and it stayed there until Folio restarted, a step above the left page.
 */
class HomePageBottomRoomTest {
    private val room = 21 // 8 dp at density 420

    /** The page's scroll range: what the column measures past the pane. */
    private fun scrollRange(contentPx: Int, viewportPx: Int) =
        (contentPx + homePageBottomRoom(contentPx, viewportPx, room) - viewportPx).coerceAtLeast(0)

    @Test fun rowsThatFillThePaneExactlyDoNotScroll() {
        // Measured on the Fold: the rows end exactly at the pane's bottom, and the room made the page scroll by 21 px.
        assertEquals(0, scrollRange(contentPx = 1500, viewportPx = 1500))
    }

    @Test fun rowsThatAlmostFillThePaneDoNotScroll() {
        // Measured on the emulator: 6 px of slack, so the 21 px room overflowed by 15 px.
        assertEquals(0, scrollRange(contentPx = 1494, viewportPx = 1500))
        assertEquals(6, homePageBottomRoom(1494, 1500, room))
    }

    @Test fun pagesWithSpaceKeepTheirFullRoom() {
        assertEquals(room, homePageBottomRoom(1200, 1500, room))
        assertEquals(0, scrollRange(1200, 1500))
    }

    @Test fun pagesTallerThanTheirPaneStillScrollWithRoomAtTheEnd() {
        // A flip's cover: the page really is taller, so it scrolls and its last row still clears the edge fade.
        assertEquals(room, homePageBottomRoom(1800, 1500, room))
        assertEquals(300 + room, scrollRange(1800, 1500))
    }

    @Test fun beforeThePaneIsMeasuredTheFullRoomIsKept() {
        assertEquals(room, homePageBottomRoom(1500, 0, room))
    }
}
