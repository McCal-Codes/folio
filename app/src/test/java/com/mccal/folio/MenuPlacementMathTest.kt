package com.mccal.folio

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The placement of the Discover card's section menu as plain arithmetic: where its corner goes and how tall it may be, for a wide label,
 * a narrow one, a control near the right edge and one near the bottom. The window is 1080 by 2000 px with the 8 dp margin at 3 px a dp.
 */
class MenuPlacementMathTest {
    private val window = IntSize(1080, 2000)
    private val margin = 24
    private val menu = IntSize(780, 900)
    private fun place(anchor: IntRect, size: IntSize = menu, direction: LayoutDirection = LayoutDirection.Ltr) =
        menuPlacement(anchor, window, size, margin, direction)

    @Test fun `the menu starts where its control starts and hangs under it, whatever the label's width`() {
        val narrow = IntRect(100, 200, 260, 332)
        val wide = IntRect(100, 200, 640, 332)
        assertEquals(IntOffset(100, 332), place(narrow))
        assertEquals("a longer label does not move the menu", place(narrow), place(wide))
    }

    @Test fun `near the end edge the menu is shifted back to the margin, not flipped to the label's other edge`() {
        val narrow = IntRect(900, 200, 1000, 332)
        val wide = IntRect(900, 200, 1056, 332)
        assertEquals(IntOffset(window.width - margin - menu.width, 332), place(narrow))
        assertEquals("the same place for either label", place(narrow), place(wide))
    }

    @Test fun `near the bottom the menu opens over its control instead`() {
        val anchor = IntRect(100, 1800, 260, 1932)
        assertEquals(IntOffset(100, 1800 - menu.height), place(anchor))
    }

    @Test fun `a menu that fits neither above nor below stays inside the top and bottom margins`() {
        val tall = IntSize(780, 1900)
        val at = place(IntRect(100, 1000, 260, 1132), tall)
        assertEquals(window.height - margin - tall.height, at.y)
        assertTrue(at.y >= margin)
        val taller = IntSize(780, 1990)
        assertEquals("never above the top margin", margin, place(IntRect(100, 1000, 260, 1132), taller).y)
    }

    @Test fun `in a right-to-left layout the menu's right edge is on the control's right edge`() {
        assertEquals(IntOffset(980 - menu.width, 332), place(IntRect(860, 200, 980, 332), direction = LayoutDirection.Rtl))
        assertEquals("pushed back to the left margin when it would pass it", margin,
            place(IntRect(100, 200, 300, 332), direction = LayoutDirection.Rtl).x)
    }

    @Test fun `a menu wider than the window sits on the left margin`() {
        assertEquals(margin, place(IntRect(500, 200, 600, 332), IntSize(1200, 400)).x)
    }

    @Test fun `the menu may be as tall as the room under or over its control, and no more than half the window`() {
        assertEquals("half the window", 1000, menuRoom(IntRect(100, 100, 260, 200), window, margin))
        assertEquals("the room over a control near the bottom", 1000, menuRoom(IntRect(100, 1800, 260, 1900), window, margin))
        val small = IntSize(1080, 600)
        assertEquals("the larger side when the window is short", 600 - margin - 300, menuRoom(IntRect(100, 168, 260, 300), small, margin))
        assertEquals("half the window with no anchor yet", 1000, menuRoom(null, window, margin))
        assertEquals(0, menuRoom(IntRect(0, 0, 10, 10), IntSize(100, 10), margin))
    }

    @Test fun `a menu capped to its room always fits on one side`() {
        for (top in listOf(0, 100, 600, 1000, 1500, 1900)) {
            val anchor = IntRect(100, top, 260, top + 132)
            val room = menuRoom(anchor, window, margin)
            val at = place(anchor, IntSize(780, room))
            assertTrue("at $top the menu (${room} tall) is inside the window", at.y >= margin && at.y + room <= window.height - margin)
            assertTrue("and clear of its control", at.y + room <= anchor.top || at.y >= anchor.bottom)
        }
    }
}
