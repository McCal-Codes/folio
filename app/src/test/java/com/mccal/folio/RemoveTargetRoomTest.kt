package com.mccal.folio

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The room each caller gives the edit-mode remove target ([JiggleRemoveButton]), with the target that room makes ([removeSpan]): it
 * never reaches past the room toward a neighbor, it is never under 24 dp, and it never reaches the item's middle.
 */
class RemoveTargetRoomTest {
    private fun assertFits(what: String, inset: Dp, room: Dp, item: Dp) {
        val span = removeSpan(inset, room, item)
        assertTrue("$what: stays in its $room of room (starts at ${span.start})", span.start >= -room - .01.dp)
        assertTrue("$what: at least 24 dp (${span.size})", span.size >= REMOVE_TARGET_MIN_DP.dp - .01.dp)
        assertTrue("$what: at most 48 dp (${span.size})", span.size <= FolioTouch.MIN.dp + .01.dp)
        assertTrue("$what: never past the item's middle unless the badge is (ends at ${span.end})",
            span.end <= maxOf(item / 2, inset + REMOVE_BADGE_DP.dp) + .01.dp)
    }

    @Test fun `with no room the target comes inward over the badge's corner instead of over the neighbor`() {
        assertEquals(RemoveSpan(0.dp, 24.dp), removeSpan(0.dp, 0.dp, 56.dp))
        // A widget's badge stands 6 dp out; with nothing free above, the target starts at the widget's edge and runs 24 dp in.
        assertEquals(RemoveSpan(0.dp, 24.dp), removeSpan((-6).dp, 0.dp, 150.dp))
        assertEquals("plenty of room: the full 48 dp, ending with the badge", RemoveSpan((-26).dp, 48.dp), removeSpan(0.dp, 80.dp, 56.dp))
    }

    @Test fun `Home icons, with any row gap the slider allows, labels or not, on a phone and the Fold's inner screen`() {
        for ((width, height) in listOf(411f to 891f, 832f to 750f, 704f to 932f)) for (labels in listOf(true, false)) for (gap in listOf(0f, 1f, 4f, 8f, 28f)) {
            val g = homeGeometry(width, height, LayoutPreset(rowGap = gap), labels, statusHeight = 40f)
            val room = homeIconRemoveRoom(g.cellWidth, g.iconSize, g.rowGap)
            assertTrue("never more than the row gap above", room.height <= g.rowGap.dp + .01.dp)
            assertFits("$width x $height, gap $gap, labels $labels, beside", 0.dp, room.width, g.iconSize.dp)
            assertFits("$width x $height, gap $gap, labels $labels, above", 0.dp, room.height, g.iconSize.dp)
        }
    }

    @Test fun `a Home widget's room is its own margin, less what a free offset moved it into, never more`() {
        fun room(movedX: Float, movedY: Float, rowGap: Float) =
            widgetRemoveRoom(WidgetFrame(x = 100f + WIDGET_SIDE_MARGIN + movedX, y = 300f + movedY, width = 150f, height = 150f), 100f, 300f, rowGap)
        assertEquals(WIDGET_SIDE_MARGIN.dp, room(0f, 0f, 8f).width)
        assertEquals(8.dp, room(0f, 0f, 8f).height)
        assertEquals("moved 3 dp left", 2.dp, room(-3f, 0f, 8f).width)
        assertEquals("moved past its margin", 0.dp, room(-12f, 0f, 8f).width)
        assertEquals("moved right: no more than its margin", WIDGET_SIDE_MARGIN.dp, room(20f, 0f, 8f).width)
        assertEquals("moved 6 dp up", 2.dp, room(0f, -6f, 8f).height)
        assertEquals("no row gap", 0.dp, room(0f, 0f, 0f).height)
        for (gap in listOf(0f, 4f, 8f, 28f)) for (moved in listOf(-12f, -3f, 0f, 20f)) {
            val r = room(moved, moved, gap)
            assertFits("widget, gap $gap, moved $moved, beside", (-6).dp, r.width, 150.dp)
            assertFits("widget, gap $gap, moved $moved, above", (-6).dp, r.height, 150.dp)
        }
    }

    @Test fun `Control Center controls, with the gap its grid leaves, at every size`() {
        for (width in listOf(360f, 411f, 600f, 832f)) for (size in listOf(56f, 66f, 80f)) {
            val grid = controlCenterGrid(width, null, 12, false, size)
            assertFits("$width wide, size $size, beside", (-7).dp, grid.gapDp.dp, grid.cellDp.dp)
            assertFits("$width wide, size $size, above", 0.dp, grid.gapDp.dp, grid.cellDp.dp)
        }
    }

    @Test fun `Today cards, with the gap between them, small and large, on a phone and the inner screen`() {
        for (maxWidth in listOf(360f, 411f, 832f)) {
            val columns = minOf(maxWidth - 32f, 390f)
            val small = (columns - TODAY_CARD_GAP_DP) / 2f
            assertFits("$maxWidth, small card", (-6).dp, TODAY_CARD_GAP_DP.dp, small.dp)
            assertFits("$maxWidth, wide card", (-6).dp, TODAY_CARD_GAP_DP.dp, columns.dp)
        }
    }
}
