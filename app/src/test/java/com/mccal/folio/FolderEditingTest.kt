package com.mccal.folio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderEditingTest {
    private val folderId = "folder:123e4567-e89b-12d3-a456-426614174000"

    @Test fun createFolderUsesTargetCellWithoutMovingUnrelatedApps() {
        val before = HomeLayout(listOf("personal", "other", "work"), listOf(null, "dock", null, null))
        val next = createFolder(before, FolderEntry(folderId, "Daily", emptyList()), "personal", "work", 0)
        assertEquals(listOf(folderId, "other"), next.slots)
        assertEquals(listOf("personal", "work"), next.folder(folderId)?.appIds)
        assertEquals(before.dock, next.dock)
    }

    @Test fun createFolderRejectsWidgetCollisionAndNestedFolder() {
        val widget = WidgetPlacement(7, 100, 0, 0, 0, 2, 2)
        val before = HomeLayout(listOf("a", "b"), emptyList(), listOf(widget))
        assertSame(before, createFolder(before, FolderEntry(folderId, "Group", emptyList()), "a", "b", 0))
        assertSame(before, createFolder(before, FolderEntry(folderId, "Group", emptyList()), folderId, "b", 2))
    }

    @Test fun addingFromDockTransfersShortcutAndPreventsDuplicateMembership() {
        val folder = FolderEntry(folderId, "Group", listOf("a", "b"))
        val before = HomeLayout(listOf(folderId), listOf("work", null), folders = listOf(folder))
        val next = addAppToFolder(before, folderId, "work")
        assertEquals(listOf(null, null), next.dock)
        assertEquals(listOf("a", "b", "work"), next.folder(folderId)?.appIds)
        assertSame(next, addAppToFolder(next, folderId, "work"))
    }

    @Test fun extractingFromTwoItemFolderDissolvesAtSameCell() {
        val work = profileAppId("com.same/.Main", 42, 10)
        val before = HomeLayout(listOf(null, folderId), listOf(null, null), folders = listOf(
            FolderEntry(folderId, "Pair", listOf("personal", work))))
        val next = removeAppFromFolder(before, folderId, work, DropTarget.Dock(0))
        assertEquals(listOf(null, "personal"), next.slots)
        assertEquals(listOf(work, null), next.dock)
        assertTrue(next.folders.isEmpty())
    }

    /** The neighbors used to stay still while an app was carried out of a folder, then jump when it was let go. */
    @Test fun carryingAnAppOutOfAFolderPreviewsWhatTheDropCommits() {
        val before = HomeLayout(listOf("x", "y", folderId), listOf("d", null, null, null), folders = listOf(
            FolderEntry(folderId, "Three", listOf("a", "b", "c"))))
        val over = carriedLayout(before, "a", folderId, DropTarget.Home(0), MAX_APP_ROWS, STANDARD_DOCK_SLOTS)
        assertEquals(listOf("a", "x", "y", folderId), over.slots)
        assertEquals(listOf("b", "c"), over.folder(folderId)?.appIds)
        for (target in listOf(DropTarget.Home(0), DropTarget.Home(1), DropTarget.Home(7), DropTarget.Dock(0), DropTarget.Dock(1)))
            assertEquals("$target", removeAppFromFolder(before, folderId, "a", target, MAX_APP_ROWS, STANDARD_DOCK_SLOTS),
                carriedLayout(before, "a", folderId, target, MAX_APP_ROWS, STANDARD_DOCK_SLOTS))
        // Over the folder it came from, nothing moves: letting go there puts it back.
        assertSame(before, carriedLayout(before, "a", folderId, DropTarget.Home(2), MAX_APP_ROWS, STANDARD_DOCK_SLOTS))
    }

    @Test fun anAppFromAFolderReachesEveryDockPlaceThisWindowHas() {
        val before = HomeLayout(listOf(folderId), listOf("1", "2", "3", "4"), folders = listOf(
            FolderEntry(folderId, "Three", listOf("a", "b", "c"))))
        val roomy = STANDARD_DOCK_SLOTS + 1
        assertEquals(dropApp(HomeLayout(emptyList(), before.dock), "a", DropTarget.Dock(4), dockCapacity = roomy).dock,
            removeAppFromFolder(before, folderId, "a", DropTarget.Dock(4), dockCapacity = roomy).dock)
        assertTrue("a" in removeAppFromFolder(before, folderId, "a", DropTarget.Dock(4), dockCapacity = roomy).dock)
    }

    @Test fun movingChildBetweenFoldersDissolvesSourceAndKeepsOneUniqueMembership() {
        val secondId = "folder:123e4567-e89b-12d3-a456-426614174001"
        val before = HomeLayout(listOf(folderId, secondId), emptyList(), folders = listOf(
            FolderEntry(folderId, "First", listOf("a", "moving")),
            FolderEntry(secondId, "Second", listOf("b", "c"))))
        val next = addAppToFolder(before, secondId, "moving", 1)
        assertEquals(listOf("a", secondId), next.slots)
        assertEquals(listOf("b", "moving", "c"), next.folder(secondId)?.appIds)
        assertEquals(1, next.folders.sumOf { folder -> folder.appIds.count("moving"::equals) })
    }

    @Test fun simultaneousRemovalCannotResurrectLastDissolvedChild() {
        val before = HomeLayout(listOf("outside", folderId), listOf("dock", null), folders = listOf(
            FolderEntry(folderId, "Pair", listOf("removed-a", "removed-b"))))
        val next = reconcileFolders(before, setOf("removed-a", "removed-b"))
        assertEquals(listOf("outside"), next.slots)
        assertEquals(listOf("dock", null), next.dock)
        assertTrue(next.folders.isEmpty())
    }

    @Test fun rejectedExtractionFromFullDockPreservesEveryFolderChild() {
        val folder = FolderEntry(folderId, "Pair", listOf("a", "b"))
        val before = HomeLayout(listOf(folderId), listOf("d0", "d1", "d2", "d3", "d4", "d5"), folders = listOf(folder))
        assertSame(before, removeAppFromFolder(before, folderId, "b", DropTarget.Dock(0)))
        assertEquals(setOf("a", "b", "d0", "d1", "d2", "d3", "d4", "d5"),
            (before.folders.flatMap { it.appIds } + before.dock.filterNotNull()).toSet())
    }

    @Test fun folderEditSnapshotsRoundTripWithoutChangingWidgetsOrGaps() {
        val widget = WidgetPlacement(9, 99, 0, 2, 2, 2, 2)
        val before = HomeLayout(listOf("a", null, "b", null, "other"), listOf(null, "dock"), listOf(widget))
        val after = createFolder(before, FolderEntry(folderId, "Group", emptyList()), "a", "b", 0)
        assertEquals(before, before.copy())
        assertEquals(widget, after.widgetPlacements.single())
        assertEquals("other", after.slots[4])
    }
    @Test fun aFolderKeepsTakingAppsPastTwo() {
        // Reported: only two apps could be put in a folder. The model must accept any number, from Home or anywhere.
        var layout = HomeLayout(listOf(folderId, "c", "d"), listOf(null), folders = listOf(FolderEntry(folderId, "Group", listOf("a", "b"))))
        layout = addAppToFolder(layout, folderId, "c")
        layout = addAppToFolder(layout, folderId, "d")
        layout = addAppToFolder(layout, folderId, "e")
        assertEquals(listOf("a", "b", "c", "d", "e"), layout.folder(folderId)?.appIds)
        assertEquals(listOf(folderId), layout.slots.filterNotNull())
    }

    @Test fun addingSeveralAppsTakesEachFromHomeAndTheDockInOrder() {
        val folder = FolderEntry(folderId, "Group", listOf("a"))
        val before = HomeLayout(listOf(folderId, "b", null, "c"), listOf("d", null), folders = listOf(folder))
        val next = addAppsToFolder(before, folderId, listOf("b", "d", "c"))
        assertEquals(listOf("a", "b", "d", "c"), next.folder(folderId)?.appIds)
        assertEquals("emptied cells at the end are trimmed", listOf(folderId), next.slots)
        assertEquals(listOf(null, null), next.dock)
    }

    @Test fun addingSeveralAppsSkipsRepeatsMembersAndReservedIds() {
        val folder = FolderEntry(folderId, "Group", listOf("a", "b"))
        val before = HomeLayout(listOf(folderId, "c"), emptyList(), folders = listOf(folder))
        val next = addAppsToFolder(before, folderId, listOf("a", "c", "c", "", folderId))
        assertEquals(listOf("a", "b", "c"), next.folder(folderId)?.appIds)
        assertSame(before, addAppsToFolder(before, "folder:missing", listOf("c")))
        assertSame(before, addAppsToFolder(before, folderId, listOf("a", "b")))
    }

    @Test fun addingAppsFromAFolderThatThenDissolvesPromotesNothingTwice() {
        val other = "folder:223e4567-e89b-12d3-a456-426614174000"
        val before = HomeLayout(listOf(folderId, other), emptyList(), folders = listOf(
            FolderEntry(folderId, "Target", listOf("t1", "t2")), FolderEntry(other, "Pair", listOf("x", "y"))))
        // Taking both of the pair's apps dissolves it: the first promotes the second into its cell, the second is then taken from Home.
        val next = addAppsToFolder(before, folderId, listOf("x", "y"))
        assertEquals(listOf("t1", "t2", "x", "y"), next.folder(folderId)?.appIds)
        assertEquals(null, next.folder(other))
        assertEquals(listOf(folderId), next.slots)
    }

    private val fullPage = List(HOME_CELLS) { "app$it" }

    @Test fun newFolderCellTakesTheFirstFreeCellOnThePreferredPage() {
        val layout = HomeLayout(listOf("a", null, "b"), emptyList())
        assertEquals(1, newFolderCell(layout, "x", "y", 0, listOf(0), emptySet()) { true })
    }

    @Test fun newFolderCellSkipsCoveredAndHiddenCells() {
        val layout = HomeLayout(emptyList(), emptyList())
        assertEquals(3, newFolderCell(layout, "x", "y", 0, listOf(0), setOf(0, 1)) { it != 2 })
    }

    @Test fun newFolderCellMovesOnWhenThePreferredPageIsFull() {
        val layout = HomeLayout(fullPage + listOf("c", null), emptyList())
        assertEquals(HOME_CELLS + 1, newFolderCell(layout, "x", "y", 0, listOf(0, 1), emptySet()) { true })
    }

    @Test fun newFolderCellCanUseTheCellOfEitherApp() {
        val layout = HomeLayout(fullPage.toMutableList().apply { this[5] = "y" }, emptyList())
        assertEquals(5, newFolderCell(layout, "x", "y", 0, listOf(0), emptySet()) { true })
    }

    @Test fun aFullHomeGetsTheFolderOnANewPageInsteadOfNothing() {
        // Long-pressed in the dock, second app only in the App Library, every Home cell taken: this used to do nothing.
        val layout = HomeLayout(fullPage, listOf("x", null, null, null))
        val target = newFolderCell(layout, "x", "y", 0, listOf(0), emptySet()) { true }
        assertEquals(HOME_CELLS, target)
        val next = createFolder(layout, FolderEntry(folderId, "Folder", emptyList()), "x", "y", target)
        assertEquals(folderId, next.slotAt(target))
        assertEquals(listOf("x", "y"), next.folder(folderId)?.appIds)
        assertEquals(listOf(null, null, null, null), next.dock)
        assertEquals(2, next.pageCount)
    }

    @Test fun createFolderOffersOnlyAppsThatCanJoinANewFolder() {
        // An app already in a folder used to be listed under New folder with…, and picking it did nothing.
        val layout = HomeLayout(listOf(folderId), emptyList(), folders = listOf(FolderEntry(folderId, "Folder", listOf("a", "b"))))
        assertEquals(false, canStartFolderWith(layout, "a"))
        assertSame(layout, createFolder(layout, FolderEntry("folder:223e4567-e89b-12d3-a456-426614174000", "New", emptyList()), "x", "a", 1))
        assertEquals(true, canStartFolderWith(layout, "x"))
    }
    @Test fun aDockThatCanGrowTakesAnAppCarriedOutOfAFolder() {
        // Beta 9 on the dev Fold and the emulator: a dock of four apps that could still grow said "Dock full" for an app carried out of a
        // folder, opened no gap, and the drop then landed anyway. The warning only looked for an empty place, not for room to grow.
        val layout = HomeLayout(listOf(folderId), listOf("a", "b", "c", "d"), folders = listOf(FolderEntry(folderId, "Folder", listOf("x", "y", "z"))))
        assertEquals(null, carriedDockRefusal(layout, "x", folderId, capacity = 6))
        assertEquals(listOf("a", "b", "c", "d", "x"), carriedLayout(layout, "x", folderId, DropTarget.Dock(4), MAX_APP_ROWS, 6).dock)
        assertEquals("the preview opens a gap where it lands", listOf("a", "x", "b", "c", "d"),
            carriedLayout(layout, "x", folderId, DropTarget.Dock(1), MAX_APP_ROWS, 6).dock)
        // A dock already at its most really is full, and the drop agrees.
        assertEquals(DockRefusal.Full, carriedDockRefusal(layout, "x", folderId, capacity = 4))
        assertSame(layout, carriedLayout(layout, "x", folderId, DropTarget.Dock(1), MAX_APP_ROWS, 4))
    }

    @Test fun dockFullAndTheDropAlwaysAgree() {
        val docks = listOf(listOf("a", "b", "c", "d"), listOf("a", null, "c", "d"), listOf("a", "b", "c", "d", "e", "f"),
            listOf("a", "b", "c", "d", "e"), listOf(null, null, null, null))
        for (dock in docks) for (capacity in 4..7) for (fromFolder in listOf(true, false)) {
            val layout = HomeLayout(listOf(folderId, if (fromFolder) null else "x"), dock,
                folders = listOf(FolderEntry(folderId, "Folder", if (fromFolder) listOf("x", "y", "z") else listOf("y", "z"))))
            val source = if (fromFolder) folderId else null
            val refused = carriedDockRefusal(layout, "x", source, capacity) != null
            val lands = (0..dock.size).any { carriedLayout(layout, "x", source, DropTarget.Dock(it), MAX_APP_ROWS, capacity) != layout }
            assertEquals("dock $dock, capacity $capacity, from a folder: $fromFolder", !refused, lands)
        }
    }
}
