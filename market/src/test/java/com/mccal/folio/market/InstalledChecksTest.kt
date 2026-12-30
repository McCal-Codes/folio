package com.mccal.folio.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a list row reads about an installed version is for that id at that version, from the newest read only. */
class InstalledChecksTest {
    private val slot = InstalledChecks.Status.Known(listOf(CompatCheck.Slot(Capability.THEME)), checkable = true)
    private val fine = InstalledChecks.Status.Known(emptyList(), checkable = true)

    private fun record(id: String, version: String) =
        InstalledPackage(id, DebVersion.parse(version)!!, id, InstalledPackage.Origin.FILE, null, installedAt = 0, snapshots = emptyList())

    @Test fun `nothing is known before a read, so nothing may offer to turn it on`() {
        assertEquals(InstalledChecks.Status.Pending, InstalledChecks().status(record("dev.example.dock", "1.0")))
    }

    @Test fun `an update while a check is in flight drops the old result`() {
        val checks = InstalledChecks()
        val v1 = record("dev.example.dock", "1.0")
        val v2 = record("dev.example.dock", "1.1")
        val first = checks.begin()
        // The package is updated and the list read again before the first read finishes.
        val second = checks.begin()
        assertTrue(checks.commit(second, mapOf(v2.id to (v2.version to fine))))
        assertFalse("too late: a newer read was already kept", checks.commit(first, mapOf(v1.id to (v1.version to slot))))
        assertEquals(fine, checks.status(v2))
        assertEquals("the old version's answer is gone", InstalledChecks.Status.Pending, checks.status(v1))
    }

    @Test fun `an answer for another version or another package is never applied`() {
        val checks = InstalledChecks()
        val v1 = record("dev.example.dock", "1.0")
        checks.commit(checks.begin(), mapOf(v1.id to (v1.version to slot)))
        assertEquals(slot, checks.status(v1))
        assertEquals(InstalledChecks.Status.Pending, checks.status(record("dev.example.dock", "1.1")))
        assertEquals(InstalledChecks.Status.Pending, checks.status(record("dev.example.other", "1.0")))
    }
}
