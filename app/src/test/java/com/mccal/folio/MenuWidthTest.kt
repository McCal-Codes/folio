package com.mccal.folio

import org.junit.Assert.assertEquals
import org.junit.Test

/** A floating menu is as wide as its longest label needs, from its usual width up to the window less its margins. */
class MenuWidthTest {
    @Test fun `short labels keep the usual width`() =
        assertEquals(250f, menuWidth(needed = 180f, usual = 250f, window = 932f, margin = 12f), 0f)

    @Test fun `a longer label widens the menu to fit it on one line`() =
        assertEquals(268f, menuWidth(needed = 268f, usual = 250f, window = 932f, margin = 12f), 0f)

    @Test fun `the menu stops at the window less a margin each side, where labels wrap`() =
        assertEquals(475f - 28f, menuWidth(needed = 900f, usual = 260f, window = 475f, margin = 14f), 0f)

    @Test fun `a window narrower than the usual width gives the menu the window's room, without throwing`() {
        val range = menuWidthRange(usual = 260f, window = 270f, margin = 14f)
        assertEquals(242f, range.start, 0f)
        assertEquals(242f, range.endInclusive, 0f)
        assertEquals(242f, menuWidth(needed = 100f, usual = 260f, window = 270f, margin = 14f), 0f)
    }

    @Test fun `a measured wider menu is still placed on screen over its icon`() {
        // A 520 px menu held from an icon at the right edge of a 1080 px cover screen stays inside the margin.
        val left = popupLeft(center = 1000f, width = 520f, window = 1080f, margin = 36f)
        assertEquals(1080f - 36f - 520f, left, 0f)
    }
}
