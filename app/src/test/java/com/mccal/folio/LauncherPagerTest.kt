package com.mccal.folio

import org.junit.Assert.assertEquals
import org.junit.Test

class LauncherPagerTest {
    @Test fun `Today View appearing moves the pager one page so Home page 2 stays Home page 2`() {
        // Native page 2 with no left page is Home page 2; with a left page it is page 3 of 5.
        assertEquals(3, nativePageAfterFirstHomeChange(currentNativePage = 2, oldFirstHome = 0, newFirstHome = 1, nativePageCount = 5))
    }

    @Test fun `the left page going away moves the pager back one page`() {
        assertEquals(1, nativePageAfterFirstHomeChange(currentNativePage = 2, oldFirstHome = 1, newFirstHome = 0, nativePageCount = 4))
    }

    @Test fun `standing on the left page when it goes away stays on the first page`() {
        assertEquals(0, nativePageAfterFirstHomeChange(currentNativePage = 0, oldFirstHome = 1, newFirstHome = 0, nativePageCount = 4))
    }

    @Test fun `no change keeps the page and the result is never outside the pager`() {
        assertEquals(2, nativePageAfterFirstHomeChange(2, 1, 1, 5))
        assertEquals(3, nativePageAfterFirstHomeChange(currentNativePage = 9, oldFirstHome = 0, newFirstHome = 1, nativePageCount = 4))
        assertEquals(0, nativePageAfterFirstHomeChange(currentNativePage = 0, oldFirstHome = 0, newFirstHome = 0, nativePageCount = 0))
    }

    /** No bands (every window but a flip's cover): a slot is its page, as before. */
    @Test fun `without bands slots and pages are the same`() {
        val bands = HomeBands()
        for (slot in -1..5) {
            assertEquals(slot, bands.pageOf(slot))
            assertEquals(slot, bands.slotOf(slot))
            assertEquals(HomeBand.ALL, bands.bandOf(slot))
        }
        assertEquals(3, bands.homeSlots(3))
        assertEquals(2.25f, bands.positionOf(2.25f))
    }

    /** Page 0 (widgets) and page 2 split; page 1 has only apps: slots W0 A0 A1 W2 A2, then the library. */
    @Test fun `a page using its widget rows takes two slots on a widget-page window`() {
        val bands = HomeBands(listOf(true, false, true))
        assertEquals(5, bands.homeSlots(3))
        assertEquals(listOf(0, 0, 1, 2, 2, 3), (0..5).map(bands::pageOf))
        assertEquals(listOf(HomeBand.WIDGETS, HomeBand.APPS, HomeBand.APPS, HomeBand.WIDGETS, HomeBand.APPS, HomeBand.ALL), (0..5).map(bands::bandOf))
        // A page is reached on its app rows; its widget rows are the slot before.
        assertEquals(listOf(1, 2, 4, 5), (0..3).map { bands.slotOf(it) })
        assertEquals(listOf(0, 2, 3), (0..2).map { bands.slotOf(it, widgets = true) })
        // Discover stays where it was.
        assertEquals(-1, bands.pageOf(-1)); assertEquals(-1, bands.slotOf(-1)); assertEquals(HomeBand.ALL, bands.bandOf(-1))
        // Turning from a page's widget rows to its app rows stays on that page for the page dots.
        assertEquals(0f, bands.positionOf(0.5f))
        assertEquals(1.5f, bands.positionOf(2.5f))
    }

    @Test fun `a change of bands keeps the page and its widget rows`() {
        val none = HomeBands()
        val split = HomeBands(listOf(true, false, true))
        // Folding to the cover on page 2 lands on its app rows; unfolding from its widget rows lands on page 2.
        assertEquals(4, slotAfterBandsChange(2, none, split))
        assertEquals(2, slotAfterBandsChange(3, split, none))
        // A widget added to page 1's first rows: page 2's widget rows stay its widget rows.
        assertEquals(4, slotAfterBandsChange(3, split, HomeBands(listOf(true, true, true))))
        // The library follows the pages.
        assertEquals(5, slotAfterBandsChange(3, none, split))
    }

    @Test fun `widget rows are used by a widget or anything in the first two rows`() {
        val slots = MutableList<String?>(3 * HOME_CELLS) { null }
        slots[homeCellIndex(1, 9)] = "app.on.row.two"
        slots[homeCellIndex(2, 7)] = "app.on.row.one"
        val widgets = listOf(WidgetPlacement(0, CLOCK_WIDGET, 0, 0, 0, 2, 2), WidgetPlacement(1, 7, 1, 0, 2, 2, 2))
        assertEquals(listOf(true, false, true), (0..2).map { widgetRowsUsed(it, slots, widgets) })
    }
}
