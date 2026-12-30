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
        // The badge (centered [inset] from the edge) is always in it; past the badge, never beyond the room.
        assertTrue("$what: stays in its $room of room (starts at ${span.start})", span.start >= minOf(-room, inset - (REMOVE_BADGE_DP / 2).dp) - .01.dp)
        assertTrue("$what: holds the badge", span.start <= inset - (REMOVE_BADGE_DP / 2).dp + .01.dp && span.end >= inset + (REMOVE_BADGE_DP / 2).dp - .01.dp)
        assertTrue("$what: at least 24 dp (${span.size})", span.size >= REMOVE_TARGET_MIN_DP.dp - .01.dp)
        assertTrue("$what: at most 48 dp (${span.size})", span.size <= FolioTouch.MIN.dp + .01.dp)
        assertTrue("$what: never past the item's middle unless the badge is (ends at ${span.end})",
            span.end <= maxOf(item / 2, inset + (REMOVE_BADGE_DP / 2).dp) + .01.dp)
    }

    @Test fun `with no room the target is the badge and comes inward over its inner side instead of over the neighbor`() {
        // The badge is centered on the corner, so it spans 11 dp either side of the edge; with nothing free, the target is that and 2 dp more in.
        assertEquals(RemoveSpan((-11).dp, 24.dp), removeSpan(0.dp, 0.dp, 56.dp))
        // Room smaller than the badge's own half adds nothing: the 8 dp row gap Duo spacing leaves at row gap 0.
        assertEquals(RemoveSpan((-11).dp, 24.dp), removeSpan(0.dp, 8.dp, 56.dp))
        // A widget's badge sits 5 dp in; with nothing free above, the target starts where the badge does and runs 24 dp.
        assertEquals(RemoveSpan((-6).dp, 24.dp), removeSpan(WIDGET_REMOVE_INSET_DP.dp, 0.dp, 150.dp))
        assertEquals("plenty of room: the full 48 dp, ending with the badge", RemoveSpan((-37).dp, 48.dp), removeSpan(0.dp, 80.dp, 56.dp))
    }

    @Test fun `a dock badge sits on the corner where its place has room, and never reaches the icon's middle`() {
        fun inset(width: Float, height: Float, horizontal: Boolean, icon: Float) =
            dockRemoveInset(androidx.compose.ui.unit.DpSize(width.dp, height.dp), horizontal, icon)
        assertEquals("the bottom bar: on the corner", androidx.compose.ui.unit.DpSize(0.dp, 0.dp), inset(11f, 14f, true, 52.8f))
        // The Side Bar: 10.3 dp to the dock's edge (in 2.7 for the shadow), 2.3 dp to the gap before the app above (down 6.4).
        val side = inset(10.3f, 2.3f, false, 47.3f)
        assertEquals(2.7f, side.width.value, .01f); assertEquals(6.4f, side.height.value, .01f)
        // What docks really leave: the Side Bar packs icons 0.5 to 8 dp apart and is 68 dp wide; the bar is the icon and 28 dp tall.
        for (horizontal in listOf(true, false)) for (icon in listOf(34f, 40f, 47f, 53f)) for (along in listOf(.3f, 2.5f, 4f, 11f))
            for (across in if (horizontal) listOf(14f) else listOf(7f, 10f, 14f)) {
            val room = if (horizontal) androidx.compose.ui.unit.DpSize(along.dp, across.dp) else androidx.compose.ui.unit.DpSize(across.dp, along.dp)
            val given = dockRemoveInset(room, horizontal, icon)
            val x = removeSpan(given.width, room.width, icon.dp)
            val y = removeSpan(given.height, room.height, icon.dp)
            val what = "$icon dp icon, $along along, $across across, horizontal $horizontal"
            assertTrue("$what: the middle is never in the target", x.end <= (icon / 2f).dp || y.end <= (icon / 2f).dp)
            val towardApp = if (horizontal) x else y
            assertTrue("$what: never over the next app (starts at ${towardApp.start})", towardApp.start >= (-2f * along).dp - .01.dp)
        }
    }

    @Test fun `Home icons, with any row gap the slider allows, labels or not, on a phone and the Fold's inner screen`() {
        for ((width, height) in listOf(411f to 891f, 832f to 750f, 704f to 932f)) for (labels in listOf(true, false)) for (gap in listOf(0f, 1f, 4f, 8f, 28f)) {
            val g = homeGeometry(width, height, LayoutPreset(rowGap = gap), labels, statusHeight = 40f)
            val room = homeIconRemoveRoom(g.cellWidth, g.iconSize, g.rowGap)
            assertTrue("never more than the lower half of the row gap above", room.height <= (g.rowGap / 2f).dp + .01.dp)
            assertFits("$width x $height, gap $gap, labels $labels, beside", 0.dp, room.width, g.iconSize.dp)
            assertFits("$width x $height, gap $gap, labels $labels, above", 0.dp, room.height, g.iconSize.dp)
        }
    }

    @Test fun `a Home widget's room is its own margin, less what a free offset moved it into, never more`() {
        fun room(movedX: Float, movedY: Float, rowGap: Float) =
            widgetRemoveRoom(WidgetFrame(x = 100f + WIDGET_SIDE_MARGIN + movedX, y = 300f + movedY, width = 150f, height = 150f), 100f, 300f, rowGap)
        assertEquals(WIDGET_SIDE_MARGIN.dp, room(0f, 0f, 8f).width)
        assertEquals("the lower half of the row gap", 4.dp, room(0f, 0f, 8f).height)
        assertEquals("moved 3 dp left", 2.dp, room(-3f, 0f, 8f).width)
        assertEquals("moved past its margin", 0.dp, room(-12f, 0f, 8f).width)
        assertEquals("moved right: no more than its margin", WIDGET_SIDE_MARGIN.dp, room(20f, 0f, 8f).width)
        assertEquals("moved 6 dp up", 2.dp, room(0f, -6f, 16f).height)
        assertEquals("no row gap", 0.dp, room(0f, 0f, 0f).height)
        for (gap in listOf(0f, 4f, 8f, 28f)) for (moved in listOf(-12f, -3f, 0f, 20f)) {
            val r = room(moved, moved, gap)
            assertFits("widget, gap $gap, moved $moved, beside", WIDGET_REMOVE_INSET_DP.dp, r.width, 150.dp)
            assertFits("widget, gap $gap, moved $moved, above", WIDGET_REMOVE_INSET_DP.dp, r.height, 150.dp)
        }
    }

    @Test fun `Control Center controls, with the gap its grid leaves, at every size`() {
        for (width in listOf(360f, 411f, 600f, 832f)) for (size in listOf(56f, 66f, 80f)) {
            val grid = controlCenterGrid(width, null, 12, false, size)
            assertFits("$width wide, size $size, beside", (REMOVE_BADGE_DP / 2 - 7).dp, grid.gapDp.dp, grid.cellDp.dp)
            assertFits("$width wide, size $size, above", (REMOVE_BADGE_DP / 2).dp, grid.gapDp.dp, grid.cellDp.dp)
        }
    }

    @Test fun `Today cards, with the gap between them, small and large, on a phone and the inner screen`() {
        for (maxWidth in listOf(360f, 411f, 832f)) {
            val columns = minOf(maxWidth - 32f, 390f)
            val small = (columns - TODAY_CARD_GAP_DP) / 2f
            assertFits("$maxWidth, small card", WIDGET_REMOVE_INSET_DP.dp, TODAY_CARD_GAP_DP.dp, small.dp)
            assertFits("$maxWidth, wide card", WIDGET_REMOVE_INSET_DP.dp, TODAY_CARD_GAP_DP.dp, columns.dp)
        }
    }
}
