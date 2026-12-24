package com.mccal.folio.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * The copy of a package built into Folio can be older than one a source delivered since. That was live on 4 Dec 2026:
 * the APK carried Cabinet and Harborline 1.0.0 while Folio's tweaks source published 1.0.1. The tests work from
 * whatever version the APK carries and deliver one patch above it, so they hold as the bundled versions rise. No
 * path that applies a package may put the bundled 1.0.0 over an installed 1.0.1, and nothing puts back a package the
 * person removed.
 */
class NoDowngradeTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "CHANGELOG.md").exists() }
    private val sourceDir = File(root, "docs/sdk/source")
    private val firstParty = "https://mccal-codes.github.io/folio-tweaks/"

    /** The bundled source, read from the repository the way the app reads it from assets. */
    private val bundled = BuiltInSource(
        read = { path -> File(sourceDir, path.removePrefix(BuiltInSource.ROOT + "/")).takeIf { it.isFile }?.readBytes() },
        list = { path -> File(sourceDir, path.removePrefix(BuiltInSource.ROOT + "/")).list()?.sorted().orEmpty() },
    )

    /** Remembers each change applied; the state string is what Home "shows". */
    private class Host : PackageHost {
        override val capabilities: Set<Capability> = Capability.entries.toSet()
        override fun hasTweak(id: String) = true
        val applied = mutableListOf<PackageChange>()
        var state = "before"
        override fun snapshotBefore(change: PackageChange) = state
        override fun apply(change: PackageChange): String = state.also { applied += change; state = "after ${applied.size}" }
        override fun restore(change: PackageChange, snapshot: String) { state = snapshot }
    }

    private lateinit var host: Host
    private lateinit var store: InstalledStore
    private lateinit var installer: PackageInstaller

    @Before fun setUp() {
        host = Host()
        store = InstalledStore(MemoryStore())
        installer = PackageInstaller(store, host, clock = { 1_789_000_000L })
    }

    /** A bundled package's files, as the APK ships them, at the version the manifest names. */
    private fun bundledFiles(id: String) = requireNotNull(bundled.filesFor(id)) { "$id is not in docs/sdk/source" }

    /** The version the APK carries for [id]. */
    private fun bundledVersion(id: String): DebVersion =
        (PackageManifest.parse(bundledFiles(id).getValue(PackageArchive.MANIFEST).decodeToString()) as ParseResult.Ok).value.version

    /** One patch above what the APK carries: what a source delivers as the update (1.0.1 over 1.0.0 today). */
    private fun newer(id: String): String = bundledVersion(id).text.split('.').let { p ->
        (p.dropLast(1) + ((p.last().toIntOrNull() ?: 0) + 1).toString()).joinToString(".")
    }

    /** The same package as a source would deliver it at [version]: the bundled files with the version changed. */
    private fun delivered(id: String, version: String): ByteArray {
        val bundled = bundledVersion(id).text
        val files = bundledFiles(id).mapValues { (name, bytes) ->
            if (name == PackageArchive.MANIFEST) bytes.decodeToString().replace(Regex("\"version\"\\s*:\\s*\"${Regex.escape(bundled)}\""), "\"version\": \"$version\"").toByteArray() else bytes
        }
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip -> files.forEach { (name, bytes) -> zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry() } }
        return out.toByteArray()
    }

    private fun installFromSource(id: String, version: String): InstalledPackage {
        val result = installer.install(delivered(id, version), origin = InstalledPackage.Origin.FOLIO_SOURCE, sourceUrl = firstParty)
        assertTrue("$result", result is InstallResult.Installed)
        return (result as InstallResult.Installed).installed
    }

    private val bundledPair = listOf("com.mccal.folio.cabinet", "com.mccal.folio.harborline")

    @Test fun `Get on the bundled copy never puts it over a newer installed version`() {
        for (id in bundledPair) {
            val before = installFromSource(id, newer(id))
            val applied = host.applied.size
            val result = installer.installBuiltIn(bundledFiles(id))
            assertTrue("$id: $result", result is InstallResult.Failed && result.reason == InstallResult.Reason.DOWNGRADE)
            assertEquals("$id stays at the newer version, from its source", before, store.find(id))
            assertEquals("$id: nothing touched Home", applied, host.applied.size)
        }
    }

    @Test fun `a batch holding the bundled copy stops and puts nothing back over the newer version`() {
        val id = "com.mccal.folio.cabinet"
        val before = installFromSource(id, newer(id))
        val staged = (installer.stageBuiltIn(bundledFiles(id)) as PackageInstaller.StageResult.Ok).staged
        val outcome = PackageBatch(installer).run(listOf(PackageBatch.Step.Install(staged)))
        assertTrue("$outcome", outcome is PackageBatch.Outcome.RolledBack)
        val why = (outcome as PackageBatch.Outcome.RolledBack).why
        assertTrue("$why", why is InstallResult.Failed && why.reason == InstallResult.Reason.DOWNGRADE)
        assertEquals(before, store.find(id))
        // The batch journal is closed, so the next start has nothing to take back.
        assertNull(PackageInstaller(store, host).recoverInterruptedBatch())
    }

    @Test fun `an automatic update never moves a package backwards either`() {
        val id = "com.mccal.folio.cabinet"
        val before = installFromSource(id, newer(id))
        val result = installer.updateKeepingSettings(delivered(id, bundledVersion(id).text), origin = InstalledPackage.Origin.FOLIO_SOURCE, sourceUrl = firstParty)
        assertTrue("$result", result is InstallResult.Failed && result.reason == InstallResult.Reason.DOWNGRADE)
        assertEquals(before, store.find(id))
    }

    @Test fun `the same version again and a newer version still go on`() {
        val id = "com.mccal.folio.cabinet"
        assertTrue(installer.installBuiltIn(bundledFiles(id)) is InstallResult.Installed)
        assertTrue("the bundled copy again", installer.installBuiltIn(bundledFiles(id)) is InstallResult.Installed)
        val update = installer.install(delivered(id, newer(id)), origin = InstalledPackage.Origin.FOLIO_SOURCE, sourceUrl = firstParty)
        assertTrue("$update", update is InstallResult.Installed)
        assertEquals(DebVersion.parse(newer(id)), store.find(id)?.version)
    }

    @Test fun `Undo of an update still goes back to the version it replaced`() {
        val id = "com.mccal.folio.cabinet"
        installer.installBuiltIn(bundledFiles(id))
        val update = installer.install(delivered(id, newer(id)), origin = InstalledPackage.Origin.FOLIO_SOURCE, sourceUrl = firstParty) as InstallResult.Installed
        assertTrue(installer.undo(update))
        assertEquals("Undo is the person's own step back, not a silent downgrade", bundledVersion(id), store.find(id)?.version)
    }

    @Test fun `a package the person removed stays removed across a restart and recovery`() {
        for (id in bundled.packages().keys.filter { it.startsWith("com.mccal.folio.") && !it.contains(".theme.") }) {
            assertTrue("$id", installer.installBuiltIn(bundledFiles(id)) is InstallResult.Installed)
            assertTrue(installer.remove(id))
        }
        // The next start: a new installer on the same storage runs both recoveries, and neither brings anything back.
        val next = PackageInstaller(store, host)
        assertNull(next.recoverInterrupted())
        assertNull(next.recoverInterruptedBatch())
        assertTrue(store.installed().isEmpty())
    }
}
