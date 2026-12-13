package com.mccal.folio

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The dock holds four apps until asked for more, up to six, and nothing that was written for four changes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DockSlotsTest {
    private val blank = LauncherState(homeSlots = List(HOME_CELLS) { null }, widgetPlacements = emptyList(), loading = false)

    @Test fun `a dock is four places until it is made bigger`() {
        assertEquals(4, LauncherState().dock.size)
        assertEquals(4, decodeLauncherState("{}", legacyRaw = null).dock.size)
        assertEquals(4, decodeLauncherState("""{"dock":["a","b"]}""", legacyRaw = null).dock.size)
        assertEquals(listOf("a", "b", null, null), decodeLauncherState("""{"dock":["a","b"]}""", legacyRaw = null).dock)
    }

    @Test fun `a saved dock keeps up to nine places, and a damaged one is held to that`() {
        assertEquals(listOf("a", "b", "c", "d", "e"), decodeLauncherState("""{"dock":["a","b","c","d","e",null]}""", legacyRaw = null).dock)
        assertEquals("a dock left with empty places from the old selector closes", 4, decodeLauncherState("""{"dock":["a",null,null,null,null,null]}""", legacyRaw = null).dock.size)
        assertEquals(9, decodeLauncherState(JSONObject().put("dock", org.json.JSONArray(List(40) { "x$it" })).toString(), legacyRaw = null).dock.size)
    }

    private fun layout(dock: List<String?>, home: List<String?> = emptyList()) = HomeLayout(home, dock)

    @Test fun `an empty end of the dock closes, down to four places`() {
        assertEquals(listOf("a", null, null, null), trimmedDock(listOf("a", null, null, null, null, null)))
        assertEquals(listOf("a", null, "b", null), trimmedDock(listOf("a", null, "b", null, null)))
        assertEquals(listOf("a", "b", "c", "d", "e"), trimmedDock(listOf("a", "b", "c", "d", "e", null)))
        assertEquals("a dock of four or fewer is left as it is", listOf("a", null), trimmedDock(listOf("a", null)))
        assertEquals(listOf(null, null, null, null), trimmedDock(List(6) { null }))
        assertEquals("never more than nine", 9, trimmedDock(List(11) { "x$it" }).size)
    }

    @Test fun `a full dock opens one place for an app dragged to its end, up to six`() {
        val full = layout(listOf("a", "b", "c", "d"), home = listOf("e", "f"))
        val five = dropApp(full, "e", DropTarget.Dock(4))
        assertEquals(listOf("a", "b", "c", "d", "e"), five.dock)
        assertEquals("the app left Home", listOf(null, "f"), five.slots)
        val six = dropApp(five, "f", DropTarget.Dock(5))
        assertEquals(listOf("a", "b", "c", "d", "e", "f"), six.dock)
        // At six there is no open place, and no room to push into: the drop is refused.
        val seven = layout(six.dock, home = listOf("g"))
        assertEquals(seven, dropApp(seven, "g", DropTarget.Dock(6)))
        assertEquals(seven, dropApp(seven, "g", DropTarget.Dock(2)))
    }

    @Test fun `a tall window takes more dock places than six, a short one keeps six`() {
        val preset = LayoutPreset()
        assertEquals("a short window keeps today's six", 6, dockCapacity(640f, preset.iconSize))
        assertEquals("700 dp takes seven", 7, dockCapacity(700f, preset.iconSize))
        assertEquals("740 dp takes eight", 8, dockCapacity(740f, preset.iconSize))
        assertEquals("780 dp takes nine, the most", 9, dockCapacity(780f, preset.iconSize))
        assertEquals("a very tall window takes nine, the most", 9, dockCapacity(1000f, preset.iconSize))
        assertEquals("a trifold-sized window (about 790 dp tall) fits nine", 9, dockCapacity(792f, preset.iconSize))
        assertEquals("never more than is stored", MAX_DOCK_SLOTS, dockCapacity(5000f, preset.iconSize))
        assertTrue("more height never means fewer places", (500..1100 step 20).map { dockCapacity(it.toFloat(), preset.iconSize) }.zipWithNext().all { (a, b) -> b >= a })
    }

    @Test fun `a tall window's dock grows past six, and a short one still refuses`() {
        val six = layout(listOf("a", "b", "c", "d", "e", "f"), home = listOf("g", "h", "i"))
        assertEquals("six is full where the window is short", six, dropApp(six, "g", DropTarget.Dock(6)))
        val seven = dropApp(six, "g", DropTarget.Dock(6), dockCapacity = 8)
        assertEquals(listOf("a", "b", "c", "d", "e", "f", "g"), seven.dock)
        val eight = dropApp(seven, "h", DropTarget.Dock(7), dockCapacity = 8)
        assertEquals(8, eight.dock.size)
        assertEquals("eight is the most", eight, dropApp(eight, "i", DropTarget.Dock(8), dockCapacity = 8))
        assertTrue(canPlaceInDock(six, "g", capacity = 7))
        assertFalse(canPlaceInDock(six, "g"))
        assertEquals(DockRefusal.Full, dockRefusal(six, "g"))
        assertNull(dockRefusal(six, "g", capacity = 7))
    }

    @Test fun `dropping onto an app in a full dock makes room instead of turning it away`() {
        val full = layout(listOf("a", "b", "c", "d"), home = listOf("e"))
        assertEquals(listOf("a", "e", "b", "c", "d"), dropApp(full, "e", DropTarget.Dock(1)).dock)
    }

    @Test fun `with room in the dock nothing grows, and taking an app out closes the extra place`() {
        val roomy = layout(listOf("a", null, "c", "d"), home = listOf("e"))
        assertEquals(listOf("a", "e", "c", "d"), dropApp(roomy, "e", DropTarget.Dock(1)).dock)
        val five = layout(listOf("a", "b", "c", "d", "e"))
        val after = dropApp(five, "e", DropTarget.Home(0))
        assertEquals(4, trimmedDock(after.dock).size)
        assertEquals(null, trimmedDock(after.dock).getOrNull(4))
    }

    @Test fun `an app uninstalled from the middle of a grown dock closes its place too`() {
        // Review of beta 9's fix: moves closed the place, but an app uninstalled (or gone when an Undo or a saved layout brings the dock
        // back) still left a "+" in the middle of a grown dock. The same rule now, one app after another; a dock of four keeps its place.
        val six = listOf("phone", "chrome", "health", "messages", "spotify", "maps")
        assertEquals(listOf("phone", "messages", "spotify", "maps"), dockWithoutAll(six) { it == "chrome" || it == "health" })
        assertEquals("never under four places", listOf(null, null, "spotify", "maps"),
            dockWithoutAll(six) { it in setOf("phone", "chrome", "health", "messages") })
        assertEquals(listOf("phone", null, "messages", "spotify"), dockWithoutAll(listOf("phone", "chrome", "messages", "spotify")) { it == "chrome" })
        assertEquals("nothing gone, nothing changes", six, dockWithoutAll(six) { false })
    }

    @Test fun `an app taken out of the middle of a grown dock closes its place instead of leaving a plus`() {
        // Beta 9 on the dev Fold: an app dropped into a full dock grew it to five; carried back out to Home, it left an empty "+" in the
        // middle of the dock, still there after Done. A grown dock closes up; a dock of four keeps its empty place for the next app.
        val five = layout(listOf("phone", "chrome", "health", "messages", "spotify"), home = listOf("a"))
        assertEquals(listOf("phone", "chrome", "messages", "spotify"), dropApp(five, "health", DropTarget.Home(3)).dock)
        assertEquals("taken off Home with Remove", listOf("phone", "chrome", "messages", "spotify"), removePlacement(five, DropTarget.Dock(2)).dock)
        val folderId = "folder:123e4567-e89b-12d3-a456-426614174000"
        val withFolder = five.copy(slots = listOf(folderId), folders = listOf(FolderEntry(folderId, "Folder", listOf("x", "y"))))
        assertEquals("dropped into a folder", listOf("phone", "chrome", "messages", "spotify"), addAppToFolder(withFolder, folderId, "health").dock)
        val four = layout(listOf("phone", "chrome", "messages", "spotify"))
        assertEquals(listOf("phone", null, "messages", "spotify"), dropApp(four, "chrome", DropTarget.Home(0)).dock)
        assertEquals(listOf("phone", null, "messages", "spotify"), removePlacement(four, DropTarget.Dock(1)).dock)
        // Never under four places, and a place left empty earlier stays where it is.
        assertEquals(listOf("a", null, "c", null), dockWithout(listOf("a", null, "c", "d", null), "d"))
        assertEquals(listOf("a", null, "c", "d"), dockWithout(listOf("a", null, "c", "d", "e"), "e"))
    }

    @Test fun `reordering inside the dock never changes its size`() {
        val five = layout(listOf("a", "b", "c", "d", "e"))
        assertEquals(listOf("a", "b", "e", "c", "d"), dropApp(five, "e", DropTarget.Dock(2)).dock)
    }

    @Test fun `a backup of a four place dock is exactly what it was, and a bigger one is read back`() {
        val four = encodeLayoutBackup(blank.copy(dock = List(4) { null }), emptyList(), "phone")
        assertEquals(4, JSONObject(four).getJSONArray("dock").length())
        assertEquals(4, decodeLayoutBackup(four, emptyList(), emptyList(), "phone").layout.dock.size)

        val six = encodeLayoutBackup(blank.copy(dock = List(6) { null }), emptyList(), "phone")
        assertEquals(6, JSONObject(six).getJSONArray("dock").length())
        assertEquals(6, decodeLayoutBackup(six, emptyList(), emptyList(), "phone").layout.dock.size)
    }

    @Test fun `a backup with a dock of a size nobody makes is refused`() {
        for (size in listOf(3, 10)) {
            val raw = JSONObject(encodeLayoutBackup(blank, emptyList(), "phone")).put("dock", org.json.JSONArray(List(size) { JSONObject.NULL })).toString()
            val refused = runCatching { decodeLayoutBackup(raw, emptyList(), emptyList(), "phone") }.isFailure
            assertTrue("$size places", refused)
        }
    }

    @Test fun `a backup of a dock with seven, eight or nine places is restored`() {
        for (size in listOf(7, 8, 9)) {
            val raw = JSONObject(encodeLayoutBackup(blank, emptyList(), "phone")).put("dock", org.json.JSONArray(List(size) { JSONObject.NULL })).toString()
            assertEquals(size, decodeLayoutBackup(raw, emptyList(), emptyList(), "phone").layout.dock.size)
        }
    }

    @Test fun `more places make a taller dock and a wider bar, and four are exactly as before`() {
        val preset = LayoutPreset()
        val four = homeGeometry(704f, 932f, preset, true, statusHeight = 160f)
        assertEquals(four, homeGeometry(704f, 932f, preset, true, statusHeight = 160f, dockSlots = 4))
        val six = homeGeometry(704f, 932f, preset, true, statusHeight = 160f, dockSlots = 6)
        assertTrue(six.dockHeight >= 6 * 48f + 16f - .01f || six.dockHeight >= four.dockHeight)
        assertTrue(six.dockRowHeight >= 48f)
        // The side rail on a cover screen has to hold six 48 dp targets, or scroll.
        val cover = homeGeometry(475f, 751f, preset, true, statusHeight = 160f, dockSlots = 6)
        assertTrue(cover.dockRowHeight >= 48f)
        assertFalse(cover.dockHeight.isNaN())
    }

    @Test fun `a bottom bar with more apps than fit is held to the room it has`() {
        val phone = homeGeometry(360f, 780f, LayoutPreset(dockPlacement = DockPlacement.BOTTOM), true, statusHeight = 160f, dockSlots = 6)
        assertTrue(phone.horizontalDock)
        assertTrue(phone.dockBarRoom in 1f..360f)
        assertTrue("six apps need more than the room here, so the bar scrolls", 6 * phone.dockPitch + 16f > phone.dockBarRoom)
        val roomy = homeGeometry(704f, 932f, LayoutPreset(), true, statusHeight = 160f, dockSlots = 6)
        assertTrue("on the upright inner screen it all fits", 6 * roomy.dockPitch + 16f <= roomy.dockBarRoom + .5f)
    }
}
