package com.mccal.folio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** On Discover the bottom strip gives way to exactly one Back to Home control. */
class DiscoverStripTest {
    @Test fun otherPagesKeepTheStrip() {
        assertEquals(DiscoverStrip.NORMAL, discoverStrip(onDiscover = false, railHasBack = true))
        assertEquals(DiscoverStrip.NORMAL, discoverStrip(onDiscover = false, railHasBack = false))
    }

    @Test fun discoverWithTheRailControlShowsNothing() {
        assertEquals(DiscoverStrip.EMPTY, discoverStrip(onDiscover = true, railHasBack = true))
    }

    @Test fun discoverWithoutTheRailControlShowsOneIcon() {
        assertEquals(DiscoverStrip.HOME, discoverStrip(onDiscover = true, railHasBack = false))
    }

    @Test fun exactlyOneControlWhicheverLayout() {
        for (inLibrary in listOf(false, true)) for (dragging in listOf(false, true)) for (editing in listOf(false, true))
            for (editOnRail in listOf(false, true)) for (expanded in listOf(false, true)) {
                val rail = railShowsBackToHome(inLibrary, dragging, editing, editOnRail, expanded)
                val strip = discoverStrip(onDiscover = true, railHasBack = rail) == DiscoverStrip.HOME
                assertTrue("rail=$rail strip=$strip", rail != strip)
            }
    }

    @Test fun railDropsItWhileEditingOrDragging() {
        assertTrue(railShowsBackToHome(inLibrary = false, dragging = false, editing = false, editOnRail = false, expanded = false))
        assertFalse(railShowsBackToHome(inLibrary = false, dragging = true, editing = false, editOnRail = false, expanded = false))
        assertFalse(railShowsBackToHome(inLibrary = false, dragging = false, editing = true, editOnRail = true, expanded = false))
        assertFalse(railShowsBackToHome(inLibrary = false, dragging = false, editing = true, editOnRail = false, expanded = true))
        assertTrue(railShowsBackToHome(inLibrary = false, dragging = false, editing = true, editOnRail = false, expanded = false))
    }
}
