package com.mccal.folio

import org.junit.Assert.assertEquals
import org.junit.Test

class WallpaperPreviewPagesTest {
    @Test fun `two panes show the page Home is on and the one after it`() {
        assertEquals(1 to 2, previewHomePages(current = 1, homePages = 4, twoPanes = true))
        assertEquals(0 to 1, previewHomePages(current = 0, homePages = 3, twoPanes = true))
    }

    @Test fun `the second pane is past the last page when Home shows the library there`() {
        assertEquals(2 to 3, previewHomePages(current = 2, homePages = 3, twoPanes = true))
    }

    @Test fun `one pane shows only the page Home is on`() {
        assertEquals(1 to null, previewHomePages(current = 1, homePages = 4, twoPanes = false))
    }

    @Test fun `a stale page is kept inside Home`() {
        assertEquals(2 to null, previewHomePages(current = 9, homePages = 3, twoPanes = false))
        assertEquals(0 to 1, previewHomePages(current = -1, homePages = 3, twoPanes = true))
    }
}
