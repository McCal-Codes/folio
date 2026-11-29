package com.mccal.folio

import com.mccal.folio.LibraryCategory.*
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Runs on Robolectric because the A to Z headings use Android's ICU pinyin. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LibraryOrganizerTest {
    private data class App(val pkg: String, val label: String, val builtIn: LibraryCategory)

    private val apps = listOf(
        App("s1", "Signal", SOCIAL), App("s2", "Discord", SOCIAL), App("s3", "Reddit", SOCIAL), App("s4", "Threads", SOCIAL),
        App("g1", "Chess", GAMES), App("g2", "Wordle", GAMES), App("g3", "Minecraft", GAMES),
        App("t1", "Maps", TRAVEL), App("t2", "Uber", TRAVEL),
        App("o1", "Zeta", OTHER),
    )

    private fun tiles(o: LibraryOrganization = LibraryOrganization(), list: List<App> = apps) =
        LibraryOrganizer.tiles(list, { LibraryOrganizer.resolve(it.pkg, o) { _ -> it.builtIn } }, { it.label }, o, { it.name })

    private fun keys(o: LibraryOrganization = LibraryOrganization()) = tiles(o).map { it.first }

    @Test fun `an override wins over the built-in category`() {
        val o = LibraryOrganization(overrides = mapOf("t1" to SOCIAL))
        assertEquals(SOCIAL, LibraryOrganizer.resolve("t1", o) { TRAVEL })
        assertEquals(TRAVEL, LibraryOrganizer.resolve("t2", o) { TRAVEL })
    }

    @Test fun `most apps first, small categories fold into Other, Other last`() {
        assertEquals(listOf(SOCIAL, GAMES, OTHER), keys())
        assertEquals(listOf("Maps", "Uber", "Zeta"), tiles().last().second.map { it.label })
    }

    @Test fun `a renamed, placed or chosen category does not fold`() {
        assertTrue(TRAVEL in keys(LibraryOrganizer.withName(LibraryOrganization(), TRAVEL, "Trips")))
        assertTrue(TRAVEL in keys(LibraryOrganizer.withOrder(LibraryOrganization(), listOf(TRAVEL))))
        val moved = LibraryOrganizer.withCategory(LibraryOrganization(), "o1", SHOPPING, OTHER)
        assertEquals(listOf("Zeta"), tiles(moved).first { it.first == SHOPPING }.second.map { it.label })
    }

    @Test fun `hidden categories are left out`() {
        assertEquals(listOf(SOCIAL, OTHER), keys(LibraryOrganizer.withHidden(LibraryOrganization(), GAMES, true)))
    }

    @Test fun `A to Z sorts by the shown name and keeps Other last`() {
        val o = LibraryOrganizer.withName(LibraryOrganization(sort = LibrarySort.A_TO_Z), SOCIAL, "Alpha")
        assertEquals(listOf(SOCIAL, GAMES, OTHER), keys(o))
        assertEquals(listOf(GAMES, SOCIAL, OTHER), keys(LibraryOrganization(sort = LibrarySort.A_TO_Z)))
    }

    @Test fun `custom order follows the places given`() {
        val o = LibraryOrganizer.withOrder(LibraryOrganization(), listOf(GAMES, OTHER, SOCIAL))
        assertEquals(LibrarySort.CUSTOM, o.sort)
        assertEquals(listOf(GAMES, SOCIAL, OTHER), keys(o))
        assertNull(o.prefs(OTHER).position)
    }

    @Test fun `choosing the built-in category or Suggestions clears an override`() {
        val moved = LibraryOrganizer.withCategory(LibraryOrganization(), "t1", SOCIAL, TRAVEL)
        assertEquals(SOCIAL, moved.overrides["t1"])
        assertTrue(LibraryOrganizer.withCategory(moved, "t1", TRAVEL, TRAVEL).isDefault)
        assertTrue(LibraryOrganizer.withCategory(moved, "t1", SUGGESTIONS, TRAVEL).isDefault)
        assertFalse(SUGGESTIONS in LibraryOrganizer.choosable)
    }

    @Test fun `a category back at its defaults has no entry`() {
        val named = LibraryOrganizer.withName(LibraryOrganization(), GAMES, "  Play  ")
        assertEquals("Play", named.prefs(GAMES).name)
        assertTrue(LibraryOrganizer.withName(named, GAMES, " ").isDefault)
        assertTrue(LibraryOrganizer.withHidden(LibraryOrganizer.withHidden(LibraryOrganization(), GAMES, true), GAMES, false).isDefault)
    }

    @Test fun `recently added is newest first, up to eight, last thirty days only`() {
        val day = 24L * 60 * 60 * 1000
        val now = 100 * day
        val times = (1..12).associate { "a$it" to now - it * day } + mapOf("old" to now - 31 * day, "future" to now + day, "unknown" to null)
        val picked = LibraryOrganizer.recentlyAdded(times.keys.toList(), { times[it] }, now)
        assertEquals((1..8).map { "a$it" }, picked)
        assertTrue(LibraryOrganizer.recentlyAdded(listOf("old"), { times[it] }, now).isEmpty())
    }

    @Test fun `index sections list each heading once with its first position`() {
        assertEquals(listOf("#" to 0, "A" to 1, "B" to 3), LibraryOrganizer.indexSections(listOf("1Password", "Apple", "art", "Bank")))
        assertTrue(LibraryOrganizer.indexSections(emptyList()).isEmpty())
    }

    @Test fun `saves and loads, dropping what it does not know`() {
        val o = LibraryOrganization(overrides = mapOf("t1" to SOCIAL), categories = mapOf(GAMES to LibraryCategoryPrefs("Play", true, 2)), sort = LibrarySort.CUSTOM)
        assertEquals(o, LibraryOrganizer.fromJson(JSONObject(LibraryOrganizer.toJson(o).toString())))
        assertEquals(0, LibraryOrganizer.toJson(LibraryOrganization()).length())
        val odd = JSONObject("""{"overrides":{"x":"NEWER","y":"SUGGESTIONS"},"categories":{"NEWER":{"hidden":true}},"sort":"NEWER"}""")
        assertTrue(LibraryOrganizer.fromJson(odd).isDefault)
        assertTrue(LibraryOrganizer.fromJson(null).isDefault)
    }

    @Test fun `only an arranged library writes schema 12, and the first such save keeps the schema 11 file`() {
        assertEquals(9, stateSchemaFor(LauncherState()))
        val arranged = LauncherState(libraryOrganization = LibraryOrganization(sort = LibrarySort.A_TO_Z))
        assertEquals(12, stateSchemaFor(arranged))
        assertEquals(12, STATE_SCHEMA)
        assertTrue(v11BackupNeeded(sourceSchema = 11, writtenSchema = 12, hasBackup = false))
        assertFalse(v11BackupNeeded(11, 12, hasBackup = true))
        assertFalse(v11BackupNeeded(12, 12, hasBackup = false))
        assertFalse(v11BackupNeeded(11, 11, hasBackup = false))
    }

    @Test fun `an older save loads with today's library and a newer one keeps its arrangement`() {
        assertTrue(decodeLauncherState(LayoutLoadTest().schema8Fixture().toString(), legacyRaw = null).libraryOrganization.isDefault)
        val o = LibraryOrganization(overrides = mapOf("t1" to SOCIAL))
        val saved = LayoutLoadTest().schema8Fixture().put(LIBRARY_ORGANIZATION_KEY, LibraryOrganizer.toJson(o))
        assertEquals(o, decodeLauncherState(saved.toString(), legacyRaw = null).libraryOrganization)
    }
}
