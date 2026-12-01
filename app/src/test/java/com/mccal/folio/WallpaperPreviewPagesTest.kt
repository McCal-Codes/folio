package com.mccal.folio

import org.junit.Assert.assertEquals
import org.junit.Test

class WallpaperPreviewPagesTest {
    @Test fun `on the first page the left pane is the leading page`() {
        assertEquals(LEADING_PAGE to 0, previewHomePages(current = 0, homePages = 4, twoPanes = true))
    }

    @Test fun `later pages pair with the one before them`() {
        assertEquals(1 to 2, previewHomePages(current = 2, homePages = 4, twoPanes = true))
        assertEquals(2 to 3, previewHomePages(current = 3, homePages = 4, twoPanes = true))
    }

    @Test fun `one pane shows only the page Home is on`() {
        assertEquals(null to 1, previewHomePages(current = 1, homePages = 4, twoPanes = false))
    }

    @Test fun `a stale page is kept inside Home`() {
        assertEquals(null to 2, previewHomePages(current = 9, homePages = 3, twoPanes = false))
        assertEquals(LEADING_PAGE to 0, previewHomePages(current = -1, homePages = 3, twoPanes = true))
        assertEquals(1 to 2, previewHomePages(current = 9, homePages = 3, twoPanes = true))
    }
}
