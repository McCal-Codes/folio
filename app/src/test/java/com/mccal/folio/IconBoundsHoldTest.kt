package com.mccal.folio

import android.graphics.Rect
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The App Library's menu opens at the icon that was held, also when the same app's dock icon reports its place afterward. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class IconBoundsHoldTest {
    private val tile = Rect(900, 500, 1000, 600)
    private val dock = Rect(2200, 800, 2330, 930)

    @After fun letGo() { IconBounds.hold(null) }

    @Test fun `the dock icon cannot move a held library icon's place`() {
        IconBounds.update("hold-test-a", tile)
        IconBounds.hold("hold-test-a")
        IconBounds.update("hold-test-a", dock)
        assertEquals(tile, IconBounds.of("hold-test-a"))
    }

    @Test fun `other icons still report while one is held`() {
        IconBounds.hold("hold-test-a")
        IconBounds.update("hold-test-b", dock)
        assertEquals(dock, IconBounds.of("hold-test-b"))
    }

    @Test fun `icons report again once the menu has closed`() {
        IconBounds.update("hold-test-c", tile)
        IconBounds.hold("hold-test-c")
        IconBounds.hold(null)
        IconBounds.update("hold-test-c", dock)
        assertEquals(dock, IconBounds.of("hold-test-c"))
    }
}
