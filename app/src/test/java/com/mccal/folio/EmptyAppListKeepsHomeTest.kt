package com.mccal.folio

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * An app list that comes back empty while Home holds apps must not clear Home: right after a restart or a system update
 * Android can answer before the package manager is ready, and the refresh used to remove every icon and save that.
 * A real uninstall and a removed profile still take their apps off Home.
 */
class EmptyAppListKeepsHomeTest {
    private val me = 10L
    private val work = 42L
    private val chrome = "com.android.chrome/.Main"
    private val maps = "com.maps/.Main"
    private val workMail = profileAppId("com.mail/.Main", work, me)
    private val saved = listOf(chrome, maps, workMail)

    /** What a refresh removes, given each answering profile's list, wired the way LauncherModel.refresh() wires it. */
    private fun removedAfterRefresh(listed: Map<Long, Set<String>>, confirmedRemoved: Set<Pair<Long, String>> = emptySet(),
        removedProfiles: Set<Long> = emptySet()): Set<String> {
        val heldBack = emptyListsToDistrust(listed.mapValues { it.value.size }, saved, me)
        val authoritative = listed.keys - heldBack + removedProfiles
        return removedAppIds(saved, listed.values.flatten().toSet(), authoritative, emptySet(), confirmedRemoved, me, removedProfiles)
    }

    @Test fun `an empty personal list removes nothing`() {
        assertEquals(emptySet<String>(), removedAfterRefresh(mapOf(me to emptySet(), work to setOf(workMail))))
    }

    @Test fun `an empty list for every profile removes nothing`() {
        assertEquals(emptySet<String>(), removedAfterRefresh(mapOf(me to emptySet(), work to emptySet())))
    }

    @Test fun `an empty work list keeps the work apps and still settles the personal ones`() {
        assertEquals(setOf(chrome), removedAfterRefresh(mapOf(me to setOf(maps), work to emptySet())))
    }

    @Test fun `a list with apps in it is still trusted`() {
        assertEquals(setOf(chrome), removedAfterRefresh(mapOf(me to setOf(maps), work to setOf(workMail))))
    }

    @Test fun `an uninstall Android reported still removes the app while the list is empty`() {
        assertEquals(setOf(chrome), removedAfterRefresh(mapOf(me to emptySet(), work to setOf(workMail)),
            confirmedRemoved = setOf(me to "com.android.chrome")))
    }

    @Test fun `a removed profile still takes its apps off Home`() {
        assertEquals(setOf(workMail), removedAfterRefresh(mapOf(me to setOf(chrome, maps)), removedProfiles = setOf(work)))
    }

    @Test fun `an empty list is trusted for a profile Home holds nothing from`() {
        assertEquals(emptySet<Long>(), emptyListsToDistrust(mapOf(77L to 0), saved, me))
    }

    @Test fun `folders do not count as apps Home holds`() {
        val folder = "folder:123e4567-e89b-12d3-a456-426614174000"
        assertEquals(emptySet<Long>(), emptyListsToDistrust(mapOf(me to 0), listOf(folder), me))
        assertEquals(setOf(me), emptyListsToDistrust(mapOf(me to 0), listOf(folder, chrome), me))
    }

    @Test fun `a profile that was not asked is not held back`() {
        // Quiet and locked profiles are never queried, so they have no count and are already left alone.
        assertEquals(emptySet<Long>(), emptyListsToDistrust(mapOf(me to 3), saved, me))
    }
}
