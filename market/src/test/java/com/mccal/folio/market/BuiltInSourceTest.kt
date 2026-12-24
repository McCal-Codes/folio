package com.mccal.folio.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The built-in source, read straight from `docs/sdk/source` — the same files the build copies into the app's assets.
 * If a package there stops parsing, or an image a page points at goes missing, this fails before anyone sees it.
 */
class BuiltInSourceTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "CHANGELOG.md").exists() }
    private val sourceDir = File(root, "docs/sdk/source")

    /** Stands in for the app's assets: `market/source/...` maps onto the folder in the repository. */
    private val source = BuiltInSource(
        read = { path -> File(sourceDir, path.removePrefix(BuiltInSource.ROOT + "/")).takeIf { it.isFile }?.readBytes() },
        list = { path -> File(sourceDir, path.removePrefix(BuiltInSource.ROOT + "/")).list()?.sorted().orEmpty() },
    )

    @Test fun `the bundled index lists every package Folio ships`() {
        val index = requireNotNull(source.index()) { "the bundled index is missing" }
        assertEquals("Folio", index.name.english)
        assertEquals(15, index.packages.size)
        assertTrue("every package can be read", index.packages.all { it.manifest != null && it.needs.isEmpty() })
        assertEquals(8, index.packages.count { it.manifest?.section == Section.TWEAKS })
        assertEquals(4, index.packages.count { it.manifest?.section == Section.THEMES })
        assertEquals(3, index.packages.count { it.manifest?.section == Section.APPS })
        // Built-in packages have nothing to download.
        assertTrue(index.packages.none { it.installable })
    }

    @Test fun `every package's files are there, and its id matches its manifest`() {
        val packages = source.packages()
        assertEquals(15, packages.size)
        assertEquals(source.index()!!.packages.map { it.id }.toSet(), packages.keys)
        for ((id, files) in packages) {
            assertTrue("$id has a manifest", PackageArchive.MANIFEST in files)
            assertTrue("$id has a page", "depiction.json" in files)
            val manifest = (PackageManifest.parse(files.getValue(PackageArchive.MANIFEST).decodeToString()) as ParseResult.Ok).value
            assertEquals(id, manifest.id)
            // A tweak package carries the bundle it applies.
            if (manifest.kinds.contains(PackageKind.TWEAK_BUNDLE)) assertTrue("$id has tweaks.json", "tweaks.json" in files)
        }
    }

    // 0.7.0 checklist, line 6: an update the Market offers has to install, and the installer refuses a package whose
    // version differs from its listing. The pin is what folio-tweaks says it shipped.
    @Test fun `every package has one version in its listing, its manifest, its page's newest change and the pin`() {
        val listed = source.index()!!.packages.associateBy { it.id }
        val pinned = org.json.JSONObject(File(root, "docs/sdk/tweaks.pin.json").readText()).getJSONObject("packages")
        for ((id, files) in source.packages()) {
            val manifest = (PackageManifest.parse(files.getValue(PackageArchive.MANIFEST).decodeToString()) as ParseResult.Ok).value
            val version = manifest.version.toString()
            val listing = listed.getValue(id)
            assertEquals("$id: the index's version", version, listing.version.toString())
            assertEquals("$id: the index's copy of the manifest", version, listing.manifest?.version.toString())
            val page = (Depiction.parse(files.getValue("depiction.json").decodeToString()) as ParseResult.Ok).value
            page.blocks.filterIsInstance<DepictionBlock.Changelog>().firstOrNull()?.let { log ->
                assertEquals("$id: the newest change on its page", version, log.entries.first().version.toString())
                assertEquals("$id: its page lists changes newest first", log.entries.map { it.version }.sortedDescending(), log.entries.map { it.version })
            }
            if (pinned.has(id)) assertEquals("$id: the version folio-tweaks shipped", version, pinned.getString(id))
        }
        assertEquals("every tweak is pinned", 8, pinned.length())
    }

    @Test fun `every image the source points at exists`() {
        val index = source.index()!!
        val wanted = buildList {
            index.icon?.let(::add)
            index.featured.mapNotNull { it.image }.forEach(::add)
            index.packages.mapNotNull { it.manifest?.icon }.forEach(::add)
            for (files in source.packages().values) {
                val page = files["depiction.json"]?.decodeToString()?.let { Depiction.parse(it) as? ParseResult.Ok }?.value ?: continue
                for (block in page.blocks) when (block) {
                    is DepictionBlock.Hero -> add(block.image)
                    is DepictionBlock.Screenshots -> addAll(block.images)
                    else -> Unit
                }
            }
        }
        assertTrue("the source points at some images", wanted.isNotEmpty())
        for (path in wanted) assertNotNull("missing image: $path", source.asset(path))
    }

    @Test fun `a featured app is an apps listing that only points at its store`() = listOf("com.bunsoootchi.performatively", "dev.farrigo.dotto", "com.oxprobabillity.glassdash").forEach { app ->
        val index = requireNotNull(source.index())
        val manifest = requireNotNull(index.packages.single { it.id == app }.manifest)
        assertEquals(Section.APPS, manifest.section)
        assertEquals(setOf(PackageKind.EXTERNAL_APP), manifest.kinds)
        // Nothing to apply, and the one place it installs from is Google Play, under its own package name.
        assertTrue(manifest.permissions.isEmpty())
        assertEquals(
            listOf(ExternalSource(ExternalSource.Store.PLAY_STORE, app, null)),
            manifest.via,
        )
    }

    @Test fun `a featured banner with a picture points at one that exists, and only packages Folio ships`() {
        val index = requireNotNull(source.index())
        val shipped = index.packages.map { it.id }.toSet()
        assertTrue("every banner is for a package in this index", index.featured.all { it.packageId in shipped })
        val perf = index.featured.single { it.packageId == "com.bunsoootchi.performatively" }
        assertEquals("assets/performatively-banner.webp", perf.image)
        assertNotNull(source.asset(perf.image!!))
        // A themed banner keeps its colors and words: only an app's own banner is a picture.
        assertEquals(listOf("com.bunsoootchi.performatively", "dev.farrigo.dotto", "com.oxprobabillity.glassdash"), index.featured.filter { it.image != null }.map { it.packageId })
    }

    @Test fun `every tweak's page opens on a picture, and no page says colour`() {
        for ((id, files) in source.packages()) {
            val manifest = (PackageManifest.parse(files.getValue(PackageArchive.MANIFEST).decodeToString()) as ParseResult.Ok).value
            val text = files.getValue("depiction.json").decodeToString()
            val page = (Depiction.parse(text) as ParseResult.Ok).value
            if (manifest.section == Section.TWEAKS) {
                assertTrue("$id opens on a hero", page.blocks.first() is DepictionBlock.Hero)
            }
            assertTrue("$id says colour", !text.contains("colour", ignoreCase = true))
        }
    }

    @Test fun `a built-in package installs without a download`() {
        val host = object : PackageHost {
            override val capabilities = Capability.entries.toSet()
            val applied = mutableListOf<PackageChange>()
            override fun apply(change: PackageChange): String = "before".also { applied += change }
            override fun restore(change: PackageChange, snapshot: String) = Unit
        }
        val installer = PackageInstaller(InstalledStore(MemoryStore()), host)
        val files = requireNotNull(source.filesFor("com.mccal.folio.cabinet"))
        val result = installer.installBuiltIn(files)
        assertTrue("$result", result is InstallResult.Installed)
        assertEquals("Cabinet", (result as InstallResult.Installed).installed.name)
        assertEquals(InstalledPackage.Origin.FOLIO_SOURCE, result.installed.origin)
        assertEquals(listOf(TweakId.APP_PANELS), (host.applied.single() as PackageChange.Tweaks).bundle.tweaks.map { it.id })
    }

    @Test fun `the bundled revocation list is empty, and paths that climb out are refused`() {
        val revocations = requireNotNull(source.revocations())
        assertTrue(revocations.packages.isEmpty())
        assertNull(source.asset("../../../etc/passwd"))
        assertNull(source.asset("/etc/passwd"))
    }
}
