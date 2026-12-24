package com.mccal.folio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StarterAppsTest {
    private fun phone(vararg packages: String) = packages.mapIndexed { i, pkg -> "id$i" to pkg }

    @Test fun onePerJobInOrder() {
        val installed = phone("com.google.android.apps.maps", "com.google.android.dialer", "com.android.chrome", "com.google.android.apps.messaging")
        // Order follows the groups (dialer, messages, camera, browser, ... maps), not the order the phone lists them.
        assertEquals(listOf("id1", "id3", "id2", "id0"), starterAppIds(installed))
    }

    @Test fun theFirstInstalledAppOfAJobWins() {
        val installed = phone("com.samsung.android.dialer", "com.google.android.dialer")
        // Both are dialers; the group lists Google's first, so that one is ticked and Samsung's is not.
        assertEquals(listOf("id1"), starterAppIds(installed))
    }

    @Test fun aPhoneWithNoneOfThemGetsNothingTicked() {
        assertTrue(starterAppIds(phone("com.example.notes", "org.other.game")).isEmpty())
    }

    @Test fun atMostEightAreTicked() {
        val everything = STARTER_APP_GROUPS.map { it.first() }
        assertEquals(8, starterAppIds(everything.mapIndexed { i, pkg -> "id$i" to pkg }).size)
        assertEquals(3, starterAppIds(everything.mapIndexed { i, pkg -> "id$i" to pkg }, max = 3).size)
    }

    @Test fun twoCopiesOfOneAppKeepTheFirstId() {
        // A work-profile clone shares the package name; the first entry in the list is the one used.
        assertEquals(listOf("personal"), starterAppIds(listOf("personal" to "com.android.chrome", "work" to "com.android.chrome")))
    }

    @Test fun rowsFillFourAcross() {
        assertEquals(0, homeRowsFor(0))
        assertEquals(1, homeRowsFor(1))
        assertEquals(1, homeRowsFor(4))
        assertEquals(2, homeRowsFor(5))
        assertEquals(2, homeRowsFor(8))
        assertEquals(3, homeRowsFor(9))
    }

    @Test fun `the rest of the rows are filled with the phone's other apps`() {
        val others = listOf("a", "b", "c", "d", "e", "f")
        assertEquals(listOf("x", "y", "a", "b", "c"), fillHomePicks(listOf("x", "y"), listOf("a", "x", "b", "c", "d"), 5))
        assertEquals(listOf("x", "y"), fillHomePicks(listOf("x", "y"), others, 0))
        assertEquals(listOf("x", "y"), fillHomePicks(listOf("x", "y"), others, 2))
        assertEquals(listOf("x", "a", "b", "c", "d", "e", "f"), fillHomePicks(listOf("x"), others, 40))
    }

    // ---- Setup's starting Home: nothing the Dock already holds (D, 4 Dec: Phone, Messages and Chrome were in both) ----

    /** A fresh Samsung-style phone: the first refresh's Dock is Phone, Chrome, Messages and Spotify (LauncherModel.initialDock). */
    private val fresh = listOf("phone" to "com.samsung.android.dialer", "messages" to "com.samsung.android.messaging",
        "camera" to "com.sec.android.app.camera", "chrome" to "com.android.chrome", "photos" to "com.google.android.apps.photos",
        "maps" to "com.google.android.apps.maps", "calendar" to "com.samsung.android.calendar", "settings" to "com.android.settings",
        "youtube" to "com.google.android.youtube", "gmail" to "com.google.android.gm", "spotify" to "com.spotify.music",
        "clock" to "com.sec.android.app.clockpackage", "notes" to "com.samsung.android.app.notes", "folio" to "com.mccal.folio.dev")
    private val freshDock = setOf("phone", "chrome", "messages", "spotify")

    @Test fun `a fresh setup seeds no app in both the dock and home`() {
        for (rows in listOf(0, BASE_APP_ROWS, MAX_APP_ROWS)) {
            val picks = starterHomePicks(fresh, freshDock, rows)
            assertEquals("rows $rows", emptyList<String>(), picks.filter { it in freshDock })
            val home = homeSlotsForPicks(emptyList(), fresh.map { it.first }, picks.toSet(), emptySet(), MAX_APP_ROWS, firstRun = true)
            assertEquals("rows $rows", emptyList<String>(), home.filter { it in freshDock })
            // No holes where the Dock's apps would have gone: every pick lands, packed from the first cell.
            assertEquals("rows $rows", picks.toSet(), home.filterNotNull().toSet())
            assertEquals("rows $rows", home.filterNotNull(), home)
        }
    }

    @Test fun `the dock's apps leave room for the next jobs and the phone's other apps`() {
        // Seven jobs are left once Phone, Messages and Chrome are in the Dock; taller rows add the phone's other apps, not the Dock's.
        assertEquals(listOf("camera", "photos", "maps", "calendar", "settings", "youtube", "gmail"), starterHomePicks(fresh, freshDock, 0))
        assertEquals(listOf("camera", "photos", "maps", "calendar", "settings", "youtube", "gmail", "clock", "notes"),
            starterHomePicks(fresh, freshDock, BASE_APP_ROWS).take(9))
        assertEquals(STARTER_APP_MAX, starterHomePicks(fresh, emptySet(), 0).size)
    }

    @Test fun `an app the person picks that is not in the dock still lands`() {
        val picks = starterHomePicks(fresh, freshDock, 0).toSet() - "youtube" + "spotify" + "clock"
        val home = homeSlotsForPicks(emptyList(), fresh.map { it.first }, picks, emptySet(), MAX_APP_ROWS, firstRun = true)
        assertTrue("clock" in home)
        assertTrue("youtube" !in home)
        // A Dock app the person ticks themselves is their choice, and lands too.
        assertTrue("spotify" in home)
    }

    @Test fun `a taller screen fits at least as many rows as a shorter one`() {
        assertTrue(estimatedHomeRows(412f, 900f) >= estimatedHomeRows(412f, 700f))
        assertTrue(estimatedHomeRows(412f, 700f) >= BASE_APP_ROWS)
    }
}
