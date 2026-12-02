package com.mccal.folio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomePagesPruneTest {
    private val noSide = PageSide(emptyMap(), emptySet(), emptyList())

    /** [pages] Home pages with an app on each page listed in [withApps]; the others are empty. */
    private fun layout(pages: Int, withApps: Set<Int>, widgets: List<WidgetPlacement> = emptyList()): HomeLayout {
        val slots = MutableList<String?>(pages * HOME_CELLS) { null }
        withApps.forEach { slots[homeCellIndex(it, 3)] = "app$it" }
        return HomeLayout(normalizeHomeSlots(slots), listOf("dock", null, null, null), widgetPlacements = widgets,
            leadingSlots = List(HOME_CELLS) { if (it == 0) "lead" else null }, minPages = pages)
    }

    @Test fun `trailing empty pages are dropped`() {
        val prune = HomePages.pruneEmptyPages(layout(4, setOf(0, 1)), noSide)!!
        assertEquals(2, prune.layout.pageCount)
        assertEquals(listOf(0, 1), prune.kept)
        assertEquals("app1", prune.layout.slots[homeCellIndex(1, 3)])
    }

    @Test fun `an empty page in the middle goes and later pages move down with everything on them`() {
        val widget = WidgetPlacement(7, CLOCK_WIDGET, 2, 0, 0, 2, 2)
        val lead = WidgetPlacement(8, DATE_WIDGET, -1, 0, 0, 2, 2)
        val prune = HomePages.pruneEmptyPages(layout(3, setOf(0, 2), listOf(widget, lead)), noSide)!!
        assertEquals(2, prune.layout.pageCount)
        assertEquals("app0", prune.layout.slots[homeCellIndex(0, 3)])
        assertEquals("app2", prune.layout.slots[homeCellIndex(1, 3)])
        // The widget follows its page; the unfolded-only page's widget, the leading cells and the dock stay.
        assertEquals(listOf(7 to 1, 8 to -1), prune.layout.widgetPlacements.map { it.slot to it.page })
        assertEquals("lead", prune.layout.leadingSlots[0])
        assertEquals(listOf("dock", null, null, null), prune.layout.dock)
        // The dropped page's screen lands on the nearest page left, the earlier one on a tie.
        assertEquals(listOf(0, 0, 1), (0..2).map(prune::follow))
    }

    @Test fun `the only page is never dropped`() {
        assertNull(HomePages.pruneEmptyPages(layout(1, emptySet()), noSide))
        val prune = HomePages.pruneEmptyPages(layout(3, emptySet()), noSide)!!
        assertEquals(1, prune.layout.pageCount)
        assertEquals(listOf(0), prune.kept)
    }

    @Test fun `a page with only a widget is not empty`() {
        val widget = WidgetPlacement(1, CLOCK_WIDGET, 1, 0, 0, 2, 2)
        val base = layout(3, setOf(0), listOf(widget))
        assertFalse(HomePages.isEmptyPage(base, 1))
        val prune = HomePages.pruneEmptyPages(base, noSide)!!
        assertEquals(2, prune.layout.pageCount)
        assertEquals(1, prune.layout.widgetPlacements.single().page)
    }

    @Test fun `a page with only a folder is not empty`() {
        val folder = FolderEntry("folder:work", "Work", listOf("a", "b")) // english-only
        val slots = MutableList<String?>(2 * HOME_CELLS) { null }.apply { this[homeCellIndex(1, 0)] = folder.id }
        val base = HomeLayout(slots, emptyList(), folders = listOf(folder), minPages = 3)
        assertTrue(HomePages.isEmptyPage(base, 0))
        assertFalse(HomePages.isEmptyPage(base, 1))
        val prune = HomePages.pruneEmptyPages(base, noSide)!!
        assertEquals(listOf(1), prune.kept)
        assertEquals(folder.id, prune.layout.slots[homeCellIndex(0, 0)])
        assertEquals(listOf(folder), prune.layout.folders)
    }

    @Test fun `hidden pages follow their page and an empty hidden page goes`() {
        // Pages 0, 2 and 3 have apps; 1 is empty. Page 3 is hidden with content and stays hidden as page 2.
        val prune = HomePages.pruneEmptyPages(layout(4, setOf(0, 2, 3)), noSide.copy(hiddenPages = setOf(1, 3)))!!
        assertEquals(setOf(2), prune.side.hiddenPages)
        assertEquals(3, prune.layout.pageCount)
    }

    @Test fun `page looks and Focus pages follow their page`() {
        val big = PageStyle(iconScale = 1.2f)
        val small = PageStyle(iconScale = 0.8f)
        val focus = FocusMode("work", "Work", 0xFF000000, homePage = 2, pages = setOf(1, 2)) // english-only
        val side = PageSide(mapOf(1 to small, 2 to big), emptySet(), listOf(focus))
        val prune = HomePages.pruneEmptyPages(layout(3, setOf(0, 2)), side)!!
        assertEquals(mapOf(1 to big), prune.side.pageStyles)
        assertEquals(setOf(1), prune.side.focusModes.single().pages)
        assertEquals(1, prune.side.focusModes.single().homePage)
    }

    @Test fun `nothing to drop changes nothing`() {
        assertNull(HomePages.pruneEmptyPages(layout(3, setOf(0, 1, 2)), noSide))
    }

    @Test fun `the screen follows a dropped page to the nearest page left as drawn`() {
        val prune = HomePages.pruneEmptyPages(layout(4, setOf(0, 3)), noSide)!!
        // Drawn before: all four. After: the two left. The screen on old page 2 goes to old page 3, now page 1.
        assertEquals(1, HomePages.followPrunedIndex(2, listOf(0, 1, 2, 3), prune, listOf(0, 1)))
        assertEquals(0, HomePages.followPrunedIndex(1, listOf(0, 1, 2, 3), prune, listOf(0, 1)))
        assertEquals(1, HomePages.followPrunedIndex(3, listOf(0, 1, 2, 3), prune, listOf(0, 1)))
    }
}
