package com.mccal.folio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Which surface owns an open app menu: a hold in the App Library must not lift the same app's icon on Home or in the dock. */
class HomeLiftedMenuTest {
    @Test fun `a library hold of an app that is also docked lifts nothing on Home`() =
        assertNull(homeLiftedMenuId(menu = "chrome", libraryMenu = "chrome"))

    @Test fun `a library hold of an app that is not on Home lifts nothing on Home`() =
        assertNull(homeLiftedMenuId(menu = "youtube", libraryMenu = "youtube"))

    @Test fun `a Home hold lifts its icon`() = assertEquals("maps", homeLiftedMenuId(menu = "maps", libraryMenu = null))

    @Test fun `a dock hold lifts its icon`() = assertEquals("chrome", homeLiftedMenuId(menu = "chrome", libraryMenu = null))

    @Test fun `a stale library id for another app does not stop a Home hold`() =
        assertEquals("maps", homeLiftedMenuId(menu = "maps", libraryMenu = "chrome"))

    @Test fun `nothing open lifts nothing`() = assertNull(homeLiftedMenuId(menu = null, libraryMenu = null))
}
