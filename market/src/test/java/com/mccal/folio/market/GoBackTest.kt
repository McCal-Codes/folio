package com.mccal.folio.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Going back to an older version of an installed package: the install path's checks, no silent downgrade anywhere else. */
class GoBackTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "CHANGELOG.md").exists() }
    private val bundled = BuiltInSource(
        read = { path -> File(File(root, "docs/sdk/source"), path.removePrefix(BuiltInSource.ROOT + "/")).takeIf { it.isFile }?.readBytes() },
        list = { path -> File(File(root, "docs/sdk/source"), path.removePrefix(BuiltInSource.ROOT + "/")).list()?.sorted().orEmpty() },
    )
    private val id = "com.mccal.folio.cabinet"
    private val source = "https://mccal-codes.github.io/folio-tweaks/"

    private class Host : PackageHost {
        override val capabilities: Set<Capability> = Capability.entries.toSet()
        override fun hasTweak(id: String) = true
        var state = "before"
        var n = 0
        override fun snapshotBefore(change: PackageChange) = state
        override fun apply(change: PackageChange): String = state.also { state = "after ${++n}" }
        override fun restore(change: PackageChange, snapshot: String) { state = snapshot }
    }

    private lateinit var store: InstalledStore
    private lateinit var installer: PackageInstaller

    @Before fun setUp() {
        store = InstalledStore(MemoryStore())
        installer = PackageInstaller(store, Host(), clock = { 1_789_000_000L })
    }

    private val files = requireNotNull(bundled.filesFor(id))
    private val bundledVersion =
        (PackageManifest.parse(files.getValue(PackageArchive.MANIFEST).decodeToString()) as ParseResult.Ok).value.version

    private fun delivered(version: String): ByteArray {
        val changed = files.mapValues { (name, bytes) ->
            if (name == PackageArchive.MANIFEST) bytes.decodeToString()
                .replace(Regex("\"version\"\\s*:\\s*\"${Regex.escape(bundledVersion.text)}\""), "\"version\": \"$version\"").toByteArray() else bytes
        }
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip -> changed.forEach { (name, bytes) -> zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry() } }
        return out.toByteArray()
    }

    private fun install(version: String) =
        installer.install(delivered(version), origin = InstalledPackage.Origin.FOLIO_SOURCE, sourceUrl = source)
    private fun goBack(version: String, expected: IndexPackage? = null) =
        installer.goBack(delivered(version), expected, InstalledPackage.Origin.FOLIO_SOURCE, source)

    @Test fun `going back puts the older version on and Undo puts the newer one back`() {
        install("9.0.0")
        val result = goBack("8.0.0")
        assertTrue("$result", result is InstallResult.Installed)
        assertEquals(DebVersion.parse("8.0.0"), store.find(id)?.version)
        assertTrue(installer.undo(result as InstallResult.Installed))
        assertEquals(DebVersion.parse("9.0.0"), store.find(id)?.version)
    }

    @Test fun `going back is refused for the same version, a newer one, or a package that is not installed`() {
        assertTrue("not installed", goBack("8.0.0") is InstallResult.Failed)
        install("9.0.0")
        assertTrue("same", goBack("9.0.0") is InstallResult.Failed)
        assertTrue("newer", goBack("10.0.0") is InstallResult.Failed)
        assertEquals(DebVersion.parse("9.0.0"), store.find(id)?.version)
    }

    @Test fun `going back checks the download like an install does`() {
        install("9.0.0")
        val bytes = delivered("8.0.0")
        val wrong = IndexPackage(id, DebVersion.parse("8.0.0")!!, "p.foliopkg", "0".repeat(64), bytes.size, null, null)
        val result = installer.goBack(bytes, wrong, InstalledPackage.Origin.FOLIO_SOURCE, source)
        assertTrue("$result", result is InstallResult.Failed && result.reason == InstallResult.Reason.HASH)
        assertEquals(DebVersion.parse("9.0.0"), store.find(id)?.version)
    }

    @Test fun `an ordinary install still never goes backwards`() {
        install("9.0.0")
        val result = install("8.0.0")
        assertTrue("$result", result is InstallResult.Failed && result.reason == InstallResult.Reason.DOWNGRADE)
    }
}
