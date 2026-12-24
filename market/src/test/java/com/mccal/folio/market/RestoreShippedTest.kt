package com.mccal.folio.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * A Layout Backup made before this release holds a package Folio ships at an older version (Cabinet 1.0.0 from beta 7,
 * while beta 8 ships a newer one). Restoring it puts Folio's own shipped copy on in its place, keeping the person's on
 * or off, and never applies the backup's own changes. Found by workstream D on candidate 7e64ef6e: before this, the
 * record came back as a file, turned off.
 */
class RestoreShippedTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "CHANGELOG.md").exists() }
    private val dir = File(root, "docs/sdk/source/packages/cabinet")
    private val offReason = "Folio couldn't put this one back."

    /** Records what goes on; can move tweak changes in place, as the launcher does. */
    private class Host(val inPlace: Boolean = false) : PackageHost {
        override val capabilities: Set<Capability> = Capability.entries.toSet()
        override fun hasTweak(id: String) = true
        val applied = mutableListOf<PackageChange>()
        val moved = mutableListOf<Pair<PackageChange, PackageChange>>()
        override fun apply(change: PackageChange): String = "before".also { applied += change }
        override fun restore(change: PackageChange, snapshot: String) = Unit
        override fun canUpdateInPlace(old: PackageChange, new: PackageChange) = inPlace && old is PackageChange.Tweaks && new is PackageChange.Tweaks
        override fun updateInPlace(old: PackageChange, snapshot: String, new: PackageChange): String = snapshot.also { moved += old to new }
    }

    private val bundledVersion: DebVersion =
        (PackageManifest.parse(File(dir, "manifest.json").readText()) as ParseResult.Ok).value.version

    /** [bundledVersion] with its last part moved by [by]: an older or a newer copy, whatever the APK carries. */
    private fun shifted(by: Int): String = bundledVersion.text.split('.').let { p ->
        (p.dropLast(1) + ((p.last().toIntOrNull() ?: 0) + by).coerceAtLeast(0).toString()).joinToString(".")
    }

    /** Cabinet at [version]; [coverOff] makes its changes different from the shipped copy's. */
    private fun cabinet(version: String, coverOff: Boolean = false): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for (file in dir.listFiles().orEmpty().filter { it.isFile }) {
                var text = file.readText().replace(Regex("\"version\"\\s*:\\s*\"${Regex.escape(bundledVersion.text)}\""), "\"version\": \"$version\"")
                if (coverOff && file.name == "tweaks.json") text = text.replace("\"cover\": true", "\"cover\": false")
                zip.putNextEntry(ZipEntry(file.name)); zip.write(text.toByteArray()); zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun pkg(bytes: ByteArray, installer: PackageInstaller) = (installer.read(bytes) as PackageInstaller.ReadResult.Ok).pkg

    /** A backup from another phone holding Cabinet at [version], on or [off]. */
    private fun backup(version: String, coverOff: Boolean, off: Boolean = false): String {
        val there = InstalledStore(MemoryStore())
        val installer = PackageInstaller(there, Host())
        assertTrue(installer.install(cabinet(version, coverOff), origin = InstalledPackage.Origin.FOLIO_SOURCE) is InstallResult.Installed)
        if (off) installer.disable("com.mccal.folio.cabinet", "it crashed twice")
        return there.export()
    }

    private fun shippingAt(shipped: FolioPackage) = object : PackageInstaller.RestoreChecks {
        override fun builtIn(id: String) = shipped.takeIf { it.id == id }
    }

    private class Phone(host: Host = Host()) {
        val host = host
        val store = InstalledStore(MemoryStore())
        val installer = PackageInstaller(store, host)
    }

    @Test fun `an older version Folio ships goes back on as Folio's own copy, never the backup's changes`() {
        val phone = Phone()
        val shipped = pkg(cabinet(shifted(1)), phone.installer)
        val restored = phone.installer.restoreBackup(backup(bundledVersion.text, coverOff = true), offReason, shippingAt(shipped)) {}!!
        assertEquals(listOf("com.mccal.folio.cabinet"), restored.on.map { it.id })
        val record = phone.store.find("com.mccal.folio.cabinet")!!
        assertTrue(record.enabled)
        assertEquals(shipped.version, record.version)
        assertEquals(InstalledPackage.Origin.FOLIO_SOURCE, record.origin)
        assertEquals("the shipped copy's changes went on, and only those", shipped.changes, phone.host.applied)
        assertEquals(shipped.changes, phone.store.changesFor(record.id, record.version))
    }

    @Test fun `with a launcher that moves tweaks in place, it moves from the older version so the person's settings stay`() {
        val phone = Phone(Host(inPlace = true))
        val shipped = pkg(cabinet(shifted(1)), phone.installer)
        val older = pkg(cabinet(bundledVersion.text, coverOff = true), phone.installer)
        phone.installer.restoreBackup(backup(bundledVersion.text, coverOff = true), offReason, shippingAt(shipped)) {}!!
        assertTrue(phone.store.find("com.mccal.folio.cabinet")!!.enabled)
        assertEquals("moved, not applied over the person's restored settings", listOf(older.changes.single() to shipped.changes.single()), phone.host.moved)
        assertTrue(phone.host.applied.isEmpty())
    }

    @Test fun `an older version that was off comes back off, as Folio's copy, with nothing applied`() {
        val phone = Phone()
        val shipped = pkg(cabinet(shifted(1)), phone.installer)
        val restored = phone.installer.restoreBackup(backup(bundledVersion.text, coverOff = true, off = true), offReason, shippingAt(shipped)) {}!!
        assertEquals(listOf("com.mccal.folio.cabinet"), restored.off.map { it.id })
        val record = phone.store.find("com.mccal.folio.cabinet")!!
        assertFalse(record.enabled)
        assertEquals("it crashed twice", record.disabledReason)
        assertEquals(shipped.version, record.version)
        assertTrue(phone.host.applied.isEmpty())
        // Try Again puts the shipped copy on.
        assertTrue(phone.installer.enable("com.mccal.folio.cabinet"))
        assertEquals(shipped.changes, phone.host.applied)
    }

    @Test fun `a newer version than Folio ships stays off, as a file, with nothing applied`() {
        val phone = Phone()
        val shipped = pkg(cabinet(bundledVersion.text), phone.installer)
        val restored = phone.installer.restoreBackup(backup(shifted(2), coverOff = false), offReason, shippingAt(shipped)) {}!!
        assertEquals(listOf("com.mccal.folio.cabinet"), restored.failed.map { it.id })
        val record = phone.store.find("com.mccal.folio.cabinet")!!
        assertFalse(record.enabled)
        assertEquals(InstalledPackage.Origin.FILE, record.origin)
        assertEquals(DebVersion.parse(shifted(2)), record.version)
        assertTrue(phone.host.applied.isEmpty())
    }

    @Test fun `the same version with other changes is still not Folio's`() {
        val phone = Phone()
        val shipped = pkg(cabinet(bundledVersion.text), phone.installer)
        val restored = phone.installer.restoreBackup(backup(bundledVersion.text, coverOff = true), offReason, shippingAt(shipped)) {}!!
        assertEquals(listOf("com.mccal.folio.cabinet"), restored.failed.map { it.id })
        assertEquals(InstalledPackage.Origin.FILE, phone.store.find("com.mccal.folio.cabinet")!!.origin)
        assertTrue(phone.host.applied.isEmpty())
    }
}
