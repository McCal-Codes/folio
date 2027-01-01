package com.mccal.folio.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * The installer, against a real package: `docs/sdk/source/packages/cabinet` packed into a `.foliopkg` the way the
 * publishing tool will. Covers T6 (no code), T7 (zip attacks) and T9 (Safe Mode), plus undo and remove.
 */
class PackageInstallerTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "CHANGELOG.md").exists() }
    private val cabinetDir = File(root, "docs/sdk/source/packages/cabinet")
    private lateinit var host: FakeHost
    private lateinit var store: InstalledStore
    private lateinit var installer: PackageInstaller
    private var now = 1_789_000_000L

    /** Stands in for the launcher: remembers what was applied, and can be told to fail. */
    private class FakeHost(
        override val capabilities: Set<Capability> = Capability.entries.toSet(),
        val tweaks: Set<String>? = null,
    ) : PackageHost {
        // Null means every tweak is here, which is what the tests that aren't about add-ons want.
        override fun hasTweak(id: String) = tweaks?.contains(id) ?: true
        val applied = mutableListOf<PackageChange>()
        val restored = mutableListOf<PackageChange>()
        var failOn: ((PackageChange) -> Boolean)? = null
        /** Throws an Error, which the installer's `catch (Exception)` does not catch: what a killed process looks like. */
        var dieOn: ((PackageChange) -> Boolean)? = null
        var whileApplying: (() -> Unit)? = null
        /** Throws an Error after the change has taken effect and before the installer notes its snapshot: a kill at the worst moment. */
        var dieAfter: ((PackageChange) -> Boolean)? = null
        var state = "tweaks off"

        override fun snapshotBefore(change: PackageChange): String = state

        override fun apply(change: PackageChange): String {
            if (failOn?.invoke(change) == true) error("the launcher refused that change")
            if (dieOn?.invoke(change) == true) throw AssertionError("the process died here")
            whileApplying?.invoke()
            applied += change
            val before = state
            state = "applied ${describe(change)}"
            if (dieAfter?.invoke(change) == true) throw AssertionError("the process died here, after the change")
            return before
        }

        override fun restore(change: PackageChange, snapshot: String) {
            restored += change
            state = snapshot
        }

        /** True lets tweak changes move in place on an update, the way MarketHost does; off, the old way is tested. */
        var inPlace = false
        /** Each move in place: the change it came from, the snapshot it carried, and the change it went to. */
        val moved = mutableListOf<Triple<PackageChange, String, PackageChange>>()

        override fun canUpdateInPlace(old: PackageChange, new: PackageChange) =
            inPlace && old is PackageChange.Tweaks && new is PackageChange.Tweaks

        // Leaves [state] alone: what the person set stays, which is the point.
        override fun updateInPlace(old: PackageChange, snapshot: String, new: PackageChange): String {
            if (failOn?.invoke(new) == true) error("the launcher refused that change")
            if (dieOn?.invoke(new) == true) throw AssertionError("the process died here")
            moved += Triple(old, snapshot, new)
            return snapshot
        }

        private fun describe(change: PackageChange) = when (change) {
            is PackageChange.Tweaks -> change.bundle.tweaks.joinToString { it.id.id }
            is PackageChange.Theme -> "theme"
            is PackageChange.Layout -> "layout"
            is PackageChange.Wallpaper -> change.path
            is PackageChange.IconPack -> change.packageName
            is PackageChange.PageEffect -> "pageEffect:" + change.id
        }
    }

    /** A wallpaper package built from the shipped example's manifest, with whatever images the test wants. */
    private fun wallpaperPackage(images: Map<String, ByteArray>, depiction: String? = null): ByteArray {
        val manifest = File(root, "docs/sdk/examples/wallpaper-wooded-hilly-landscape/manifest.json").readBytes()
        val files = LinkedHashMap<String, ByteArray>()
        files["manifest.json"] = manifest
        if (depiction != null) files["depiction.json"] = depiction.toByteArray()
        files.putAll(images)
        return zip(files)
    }

    private fun wallpaperPath(bytes: ByteArray): String {
        val read = installer.read(bytes)
        assertTrue("$read", read is PackageInstaller.ReadResult.Ok)
        return ((read as PackageInstaller.ReadResult.Ok).pkg.changes.single() as PackageChange.Wallpaper).path
    }

    /** A package of [kind] with nothing else in it, or with an app store listing for externalApp. */
    private fun kindPackage(kind: String): ByteArray {
        val via = if (kind == "externalApp") ""","via":[{"store":"playStore","id":"com.example.app"}]""" else ""
        val manifest = """{"format":1,"id":"dev.example.test.${kind.lowercase()}","name":"Example","version":"1.0","author":{"name":"Example"},
            "minFolio":"0.6.6","section":"tweaks","kind":["$kind"],"permissions":[]$via}"""
        return zip(mapOf("manifest.json" to manifest.toByteArray()))
    }

    // Before 0.6.8 a kind Folio reads but doesn't act on installed as a record with no changes, under a label saying
    // it ran a script. A script is code and stays reserved (ADR 0004), so these are refused like any newer package.
    @Test fun `a script or settings-page package is refused as needing a newer Folio, and nothing is installed`() {
        for (kind in listOf("script", "settingsSchema")) {
            assertEquals(PackageInstaller.ReadResult.NeedsNewerFolio(listOf(kind)), installer.read(kindPackage(kind)))
            assertEquals(InstallResult.NeedsNewerFolio(listOf(kind)), installer.install(kindPackage(kind), origin = InstalledPackage.Origin.FILE))
        }
        assertTrue(store.installed().none { it.id.startsWith("dev.example.test.") })
    }

    // An app listing is offered by its source through Android; opened as a file it would install as nothing.
    @Test fun `an app listing opened as a file is refused`() {
        val result = installer.install(kindPackage("externalApp"), origin = InstalledPackage.Origin.FILE)
        // The manifest itself is fine; it's the channel that's wrong, and the message says so.
        assertTrue("$result", result is InstallResult.Failed && result.reason == InstallResult.Reason.MANIFEST && "through Android" in result.message)
        assertTrue(store.installed().none { it.id == "dev.example.test.externalapp" })
    }

    /** A page effect package from the shipped example, with its effect.json replaced when a test wants. */
    private fun effectPackage(effect: String? = File(root, "docs/sdk/examples/page-effect-tilt/effect.json").readText()): ByteArray {
        val files = LinkedHashMap<String, ByteArray>()
        files["manifest.json"] = File(root, "docs/sdk/examples/page-effect-tilt/manifest.json").readBytes()
        if (effect != null) files["effect.json"] = effect.toByteArray()
        return zip(files)
    }

    @Test fun `a page effect package reads as its four numbers, named after the package`() {
        val read = installer.read(effectPackage())
        assertTrue("$read", read is PackageInstaller.ReadResult.Ok)
        val effect = (read as PackageInstaller.ReadResult.Ok).pkg.changes.single() as PackageChange.PageEffect
        assertEquals(PackageChange.PageEffect("com.mccal.folio.effect.tilt", "Tilt", 18f, "center", .08f, 3.5f), effect)
        assertEquals(setOf(Capability.PAGE_EFFECTS), effect.capabilities)
    }

    // Channels are a capability of their own (format 0.7.0): a Folio that can't draw them says it needs a newer one,
    // even for a package that forgot to list it, instead of drawing only the four v1 numbers.
    @Test fun `a page effect with channels needs a Folio that draws them`() {
        val curved = """{"maxRotation":0,"pivot":"center","shrink":0.1,"cameraWidths":3,
            "channels":{"translateY":{"keys":[{"at":1,"value":0.1}]}}}"""
        val older = PackageInstaller(store, FakeHost(capabilities = Capability.entries.toSet() - Capability.PAGE_EFFECT_CHANNELS), clock = { now })
        assertEquals(InstallResult.NeedsNewerFolio(listOf("tweaks.pageEffects.channels")),
            older.install(effectPackage(curved), origin = InstalledPackage.Origin.FILE))
        assertTrue(store.installed().none { it.id == "com.mccal.folio.effect.tilt" })
        val read = installer.read(effectPackage(curved))
        val effect = (read as PackageInstaller.ReadResult.Ok).pkg.changes.single() as PackageChange.PageEffect
        assertEquals(setOf(Capability.PAGE_EFFECTS, Capability.PAGE_EFFECT_CHANNELS), effect.capabilities)
        assertTrue(installer.install(effectPackage(curved), origin = InstalledPackage.Origin.FILE) is InstallResult.Installed)
    }

    // Icons are a capability of their own too: a Folio without them would turn the page and leave the icons still.
    @Test fun `a page effect with icons needs a Folio that moves them`() {
        val spinning = """{"maxRotation":0,"pivot":"center","shrink":0.1,"cameraWidths":3,
            "icons":{"rotationZ":{"keys":[{"at":1,"value":360}],"ease":"inOut"}}}"""
        val older = PackageInstaller(store, FakeHost(capabilities = Capability.entries.toSet() - Capability.PAGE_EFFECT_ICONS), clock = { now })
        assertEquals(InstallResult.NeedsNewerFolio(listOf("tweaks.pageEffects.icons")),
            older.install(effectPackage(spinning), origin = InstalledPackage.Origin.FILE))
        assertTrue(store.installed().none { it.id == "com.mccal.folio.effect.tilt" })
        val read = installer.read(effectPackage(spinning))
        val effect = (read as PackageInstaller.ReadResult.Ok).pkg.changes.single() as PackageChange.PageEffect
        assertEquals(setOf(Capability.PAGE_EFFECTS, Capability.PAGE_EFFECT_ICONS), effect.capabilities)
        assertTrue(installer.install(effectPackage(spinning), origin = InstalledPackage.Origin.FILE) is InstallResult.Installed)
    }

    // StandBy 2 1.1.0 needs beta 9's StandBy (it waits for a video, starts dim in the dark), which `minFolio` can't
    // name. It requires tweaks.standby2.quietStart instead: a build without it says it needs a newer Folio and keeps
    // what it has, and a build from before the id existed can't read the manifest at all, which says the same.
    @Test fun `a package requiring StandBy's quiet start needs a Folio that has it`() {
        val quiet = mapOf("\"tweaks.appPanels\"" to "\"tweaks.appPanels\", \"tweaks.standby2.quietStart\"")
        val older = PackageInstaller(store, FakeHost(capabilities = Capability.entries.toSet() - Capability.STANDBY_2_QUIET_START), clock = { now })
        assertEquals(InstallResult.NeedsNewerFolio(listOf("tweaks.standby2.quietStart")), older.install(pack(replace = quiet), origin = InstalledPackage.Origin.FILE))
        assertTrue(store.installed().isEmpty())
        val unknown = mapOf("\"tweaks.appPanels\"" to "\"tweaks.appPanels\", \"tweaks.standby2.someLaterThing\"")
        assertTrue(installer.read(pack(replace = unknown)) is PackageInstaller.ReadResult.NeedsNewerFolio)
        assertTrue(installer.install(pack(replace = quiet), origin = InstalledPackage.Origin.FILE) is InstallResult.Installed)
    }

    // Folio as a package (beta 9): a `depends` on com.mccal.folio is met by this build's version or refused as needing
    // a newer Folio, before anything is applied, and never as "install it first".
    @Test fun `a package that depends on a newer Folio is refused as needing one, and this one installs it`() {
        val needsBeta9 = mapOf("\"requires\": {" to "\"depends\": [\"com.mccal.folio (>= 0.7.0~beta.9)\"],\n  \"requires\": {")
        val beta8 = PackageInstaller(store, FakeHost(), clock = { now }, folioPackage = FolioCore.version("0.7.0-beta.8"))
        assertEquals(InstallResult.NeedsNewerFolio(listOf("Folio 0.7.0 beta 9")), beta8.install(pack(replace = needsBeta9), origin = InstalledPackage.Origin.FILE))
        assertTrue(store.installed().isEmpty())
        val beta9 = PackageInstaller(store, FakeHost(), clock = { now }, folioPackage = FolioCore.version("0.7.0-beta.9"))
        assertTrue(beta9.install(pack(replace = needsBeta9), origin = InstalledPackage.Origin.FILE) is InstallResult.Installed)
    }

    @Test fun `an effect that breaks the format is refused, icons with no curve included`() {
        val broken = installer.read(effectPackage("""{"maxRotation":0,"pivot":"center","shrink":0.1,"cameraWidths":3,
            "channels":{"scale":{"keys":[{"at":0.8,"value":0.9},{"at":0.4,"value":0.8}]}}}"""))
        assertTrue("$broken", broken is PackageInstaller.ReadResult.Failed && "effect.json" in broken.message)
        val icons = installer.read(effectPackage("""{"maxRotation":0,"pivot":"center","shrink":0.1,"cameraWidths":3,"icons":{}}"""))
        assertTrue("$icons", icons is PackageInstaller.ReadResult.Failed && "icons needs at least one curve" in icons.message)
    }

    // A page effect is an add-on to Flipbook (PackageKind.hostTweak), like a script for jailbreak Cylinder: without
    // the tweak it would sit on the phone doing nothing, so it isn't applied and the Market offers the tweak instead.
    @Test fun `a page effect needs Flipbook on the phone, however Flipbook got there`() {
        val without = PackageInstaller(store, FakeHost(tweaks = emptySet()), clock = { now })
        assertEquals(InstallResult.NeedsHost(listOf("pageEffects")), without.install(effectPackage(), origin = InstalledPackage.Origin.FILE))
        assertTrue(store.installed().none { it.id == "com.mccal.folio.effect.tilt" })
        val with = PackageInstaller(store, FakeHost(tweaks = setOf("pageEffects")), clock = { now })
        assertTrue(with.install(effectPackage(), origin = InstalledPackage.Origin.FILE) is InstallResult.Installed)
    }

    // Flipbook can be removed after an effect is on. Try Again mustn't turn the effect back on without it, the same as
    // Get won't put one on: it would sit there doing nothing.
    @Test fun `an effect isn't turned back on while Flipbook is gone`() {
        val tilt = "com.mccal.folio.effect.tilt"
        val with = PackageInstaller(store, FakeHost(tweaks = setOf("pageEffects")), clock = { now })
        assertTrue(with.install(effectPackage(), origin = InstalledPackage.Origin.FILE) is InstallResult.Installed)
        assertTrue(with.disable(tilt, "Folio stopped twice just after this package changed."))
        val gone = FakeHost(tweaks = emptySet())
        val without = PackageInstaller(store, gone, clock = { now })
        assertEquals(listOf("pageEffects"), without.missingHosts(tilt))
        assertFalse(without.enable(tilt))
        assertTrue("nothing was applied", gone.applied.isEmpty())
        assertFalse(store.find(tilt)!!.enabled)
        // With Flipbook back, it goes back on.
        assertEquals(emptyList<String>(), with.missingHosts(tilt))
        assertTrue(with.enable(tilt))
    }

    @Test fun `a restored backup leaves an effect off while Flipbook is gone`() {
        val tilt = "com.mccal.folio.effect.tilt"
        val with = PackageInstaller(store, FakeHost(tweaks = setOf("pageEffects")), clock = { now })
        assertTrue(with.install(effectPackage(), origin = InstalledPackage.Origin.FILE) is InstallResult.Installed)
        val backup = store.export()
        val without = PackageInstaller(store, FakeHost(tweaks = emptySet()), clock = { now })
        val restored = without.restoreBackup(backup, "Folio couldn't put this back on.") {}!!
        assertEquals(listOf(tilt), restored.failed.map { it.id })
        assertFalse(store.find(tilt)!!.enabled)
    }

    @Test fun `a page effect package without a usable effect json is refused`() {
        listOf(null, "not json", """{"maxRotation":18,"pivot":"sideways","shrink":0,"cameraWidths":3}""",
            """{"maxRotation":"a lot","pivot":"center","shrink":0,"cameraWidths":3}""").forEach { effect ->
            val read = installer.read(effectPackage(effect))
            assertTrue("$effect -> $read", read is PackageInstaller.ReadResult.Failed)
        }
    }

    @Test fun `the wallpaper is the image the page does not spend, not the first one in the zip`() {
        // The hero is listed first and is tiny; the wallpaper is second and large. Zip order used to decide.
        val page = """{"format":1,"blocks":[{"type":"hero","image":"assets/hero.png"},{"type":"screenshots","images":["assets/shot.png"]}]}"""
        val bytes = wallpaperPackage(
            linkedMapOf("assets/hero.png" to ByteArray(300), "assets/shot.png" to ByteArray(200), "assets/picture.webp" to ByteArray(9000)),
            depiction = page,
        )
        assertEquals("assets/picture.webp", wallpaperPath(bytes))
    }

    @Test fun `with no page to spend them, the largest image is the wallpaper`() {
        val bytes = wallpaperPackage(linkedMapOf("assets/small.png" to ByteArray(100), "assets/big.jpg" to ByteArray(5000)))
        assertEquals("assets/big.jpg", wallpaperPath(bytes))
    }

    @Test fun `a wallpaper package whose only images the page spends has no wallpaper`() {
        val page = """{"format":1,"blocks":[{"type":"hero","image":"assets/hero.png"}]}"""
        val read = installer.read(wallpaperPackage(linkedMapOf("assets/hero.png" to ByteArray(300)), depiction = page))
        assertTrue("$read", read is PackageInstaller.ReadResult.Failed)
    }

    @Before fun setUp() {
        host = FakeHost()
        store = InstalledStore(MemoryStore())
        installer = PackageInstaller(store, host, clock = { now })
    }

    /** The bundled package moves on with folio-tweaks; these tests start from 1.0.0 whatever it says. */
    private fun atFirstVersion(manifest: String) =
        manifest.replace(Regex("\"version\": \"[0-9.]+\""), "\"version\": \"1.0.0\"")

    /** Packs files into a `.foliopkg`, starting from the real Cabinet package. */
    private fun pack(extra: Map<String, ByteArray> = emptyMap(), replace: Map<String, String> = emptyMap(), omit: Set<String> = emptySet()): ByteArray {
        val files = LinkedHashMap<String, ByteArray>()
        for (name in listOf("manifest.json", "depiction.json", "tweaks.json")) {
            if (name in omit) continue
            var text = File(cabinetDir, name).readText()
            if (name == "manifest.json") text = atFirstVersion(text)
            replace.forEach { (from, to) -> text = text.replace(from, to) }
            files[name] = text.toByteArray()
        }
        files += extra
        return zip(files)
    }

    private fun zip(files: Map<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, bytes) in files) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun installed(result: InstallResult): InstallResult.Installed {
        assertTrue("expected an install, got $result", result is InstallResult.Installed)
        return result as InstallResult.Installed
    }

    private fun failure(result: InstallResult): InstallResult.Failed {
        assertTrue("expected a failure, got $result", result is InstallResult.Failed)
        return result as InstallResult.Failed
    }

    @Test fun `a package turned off keeps what turned it off, and putting it back on clears it`() {
        installer.install(pack())
        assertTrue(installer.disable("com.mccal.folio.cabinet", "Its source pulled it: Malware", InstalledPackage.OffCause.PULLED))
        val off = requireNotNull(store.find("com.mccal.folio.cabinet"))
        assertEquals(false, off.enabled)
        assertEquals(InstalledPackage.OffCause.PULLED, off.offCause)
        // It survives being read back, the way a restart reads it.
        assertEquals(InstalledPackage.OffCause.PULLED, InstalledStore(store.keyValue).find("com.mccal.folio.cabinet")?.offCause)
        assertTrue(installer.enable("com.mccal.folio.cabinet"))
        assertNull(store.find("com.mccal.folio.cabinet")?.offCause)
        // Turned off with no cause given (a record from before causes were kept) reads as no cause.
        assertTrue(installer.disable("com.mccal.folio.cabinet", "Folio stopped twice"))
        assertNull(store.find("com.mccal.folio.cabinet")?.offCause)
    }

    @Test fun `installs the real Cabinet package and records what it changed`() {
        val result = installed(installer.install(pack()))
        assertEquals("com.mccal.folio.cabinet", result.installed.id)
        assertEquals("Cabinet", result.installed.name)
        assertEquals(DebVersion.parse("1.0.0"), result.installed.version)
        assertNull(result.replaced)
        assertEquals(emptyList<String>(), result.notes)
        val change = host.applied.single() as PackageChange.Tweaks
        assertEquals(listOf(TweakId.APP_PANELS), change.bundle.tweaks.map { it.id })
        assertTrue(change.bundle.tweaks.single().enabled)
        assertEquals("applied appPanels", host.state)
        assertEquals(listOf("com.mccal.folio.cabinet"), store.installed().map { it.id })
    }

    @Test fun `reading a package doesn't change anything`() {
        val read = installer.read(pack())
        assertTrue(read is PackageInstaller.ReadResult.Ok)
        val pkg = (read as PackageInstaller.ReadResult.Ok).pkg
        assertEquals("Cabinet", pkg.manifest.name.english)
        assertEquals(8, pkg.depiction?.blocks?.size)
        assertTrue(host.applied.isEmpty() && store.installed().isEmpty())
    }

    // Beta 9 QA: a source listing a version this Folio can't read left the installed package's row showing its bare id.
    @Test fun `the installed version's manifest is kept for the store to show, and goes with the package`() {
        val record = installed(installer.install(pack())).installed
        assertEquals("Cabinet", store.manifestOf(record)?.name?.english)
        assertNull("only for the version on the phone", store.manifestOf(record.copy(version = DebVersion.parse("9.9")!!)))
        assertTrue(installer.remove("com.mccal.folio.cabinet"))
        assertNull(store.manifestOf(record))
    }

    @Test fun `remove puts back what the package replaced`() {
        installer.install(pack())
        assertTrue(installer.remove("com.mccal.folio.cabinet"))
        assertEquals(1, host.restored.size)
        assertEquals("tweaks off", host.state)
        assertTrue(store.installed().isEmpty())
        assertTrue("removing something that isn't there is not an error", !installer.remove("com.mccal.folio.cabinet"))
    }

    @Test fun `an update keeps the previous version until Undo is dismissed`() {
        installed(installer.install(pack()))
        now += 60
        val update = installed(installer.install(pack(replace = mapOf("\"version\": \"1.0.0\"" to "\"version\": \"1.1.0\""))))
        assertEquals(DebVersion.parse("1.1.0"), update.installed.version)
        assertEquals(DebVersion.parse("1.0.0"), update.replaced?.version)
        // Undo goes back to what was there before.
        assertTrue(installer.undo(update))
        assertEquals(DebVersion.parse("1.0.0"), store.find("com.mccal.folio.cabinet")?.version)
        assertEquals("applied appPanels", host.state)
    }

    @Test fun `updating a package that Safe Mode turned off brings it back on, once`() {
        installer.install(pack())
        installer.disable("com.mccal.folio.cabinet", "crashed")
        assertEquals("nothing of it is on Home", "tweaks off", host.state)
        val undone = host.restored.size

        val update = installed(installer.install(pack(replace = mapOf("\"version\": \"1.0.0\"" to "\"version\": \"1.1.0\""))))
        // The old version's changes were already off; undoing them again would put back what Home looked like
        // before it, over whatever the user has done since.
        assertEquals(undone, host.restored.size)
        assertEquals("applied appPanels", host.state)
        val now = store.find("com.mccal.folio.cabinet")!!
        assertTrue("a new version is the fix you hoped for, so it comes back on", now.enabled)
        assertNull(now.disabledReason)

        // And Undo puts the old one back the way it was: off, with nothing of it on Home.
        assertTrue(installer.undo(update))
        val back = store.find("com.mccal.folio.cabinet")!!
        assertEquals(DebVersion.parse("1.0.0"), back.version)
        assertTrue("still off", !back.enabled)
        assertEquals("tweaks off", host.state)
    }

    @Test fun `Undo with nothing recorded for the previous version keeps the one that works`() {
        installed(installer.install(pack()))
        now += 60
        val update = installed(installer.install(pack(replace = mapOf("\"version\": \"1.0.0\"" to "\"version\": \"1.1.0\""))))
        // A previous version Folio has no record of: undoing to it is impossible, so the new one has to stay put
        // rather than both coming off.
        val unknown = update.copy(replaced = update.replaced!!.copy(version = DebVersion.parse("0.9.0")!!))
        assertFalse(installer.undo(unknown))
        assertEquals(DebVersion.parse("1.1.0"), store.find("com.mccal.folio.cabinet")?.version)
        assertEquals("applied appPanels", host.state)
    }

    @Test fun `a download that doesn't match the source is refused before anything is opened`() {
        val bytes = pack()
        val entry = index(sha256 = "0".repeat(64), size = bytes.size)
        assertEquals(InstallResult.Reason.HASH, failure(installer.install(bytes, entry)).reason)
        assertEquals(InstallResult.Reason.SIZE, failure(installer.install(bytes, index(sha256Hex(bytes), bytes.size + 1))).reason)
        // Right hash, but the file inside says something else.
        val other = index(sha256Hex(bytes), bytes.size, id = "dev.example.other")
        assertEquals(InstallResult.Reason.MISMATCH, failure(installer.install(bytes, other)).reason)
        assertTrue(host.applied.isEmpty())
    }

    @Test fun `a package that isn't what its listing described is refused`() {
        val bytes = pack()
        val real = (installer.read(bytes) as PackageInstaller.ReadResult.Ok).pkg.manifest
        // A mirror describing it as something milder than it is: what was shown is what must be applied.
        val listed = index(sha256Hex(bytes), bytes.size).copy(manifest = real.copy(permissions = emptySet()))
        assertEquals(InstallResult.Reason.MISMATCH, failure(installer.install(bytes, listed)).reason)
        assertTrue(host.applied.isEmpty())
        assertTrue(installer.install(bytes, index(sha256Hex(bytes), bytes.size).copy(manifest = real)) is InstallResult.Installed)
    }

    @Test fun `a package needing a capability this Folio lacks is not applied`() {
        val limited = PackageInstaller(store, FakeHost(capabilities = setOf(Capability.THEME)), clock = { now })
        val result = limited.install(pack())
        assertTrue("$result", result is InstallResult.NeedsNewerFolio)
        assertEquals(listOf("tweaks.appPanels"), (result as InstallResult.NeedsNewerFolio).missing)
    }

    @Test fun `when applying fails, everything already applied goes back`() {
        // Two changes: the theme applies, the tweaks fail.
        val twoKinds = pack(
            extra = mapOf("theme.json" to """{"folioTheme":1,"name":"Test"}""".toByteArray()),
            replace = mapOf("\"kind\": [\n    \"tweakBundle\"\n  ]" to "\"kind\": [\n    \"theme\",\n    \"tweakBundle\"\n  ]"),
        )
        host.failOn = { it is PackageChange.Tweaks }
        val failed = failure(installer.install(twoKinds))
        assertEquals(InstallResult.Reason.APPLY, failed.reason)
        assertEquals(1, host.applied.size)
        assertEquals(1, host.restored.size)
        assertEquals("tweaks off", host.state)
        assertTrue("nothing is recorded as installed", store.installed().isEmpty())
    }

    @Test fun `an update that fails leaves the version that was working in place`() {
        installer.install(pack())
        assertEquals("applied appPanels", host.state)
        // Only the new version's change fails; putting the old one back still works.
        var attempts = 0
        host.failOn = { attempts++ == 0 }
        val failed = failure(installer.install(pack(replace = mapOf("\"version\": \"1.0.0\"" to "\"version\": \"1.1.0\""))))
        assertEquals(InstallResult.Reason.APPLY, failed.reason)
        // The old version is still installed and still applied.
        assertEquals(DebVersion.parse("1.0.0"), store.find("com.mccal.folio.cabinet")?.version)
        host.failOn = null
        assertEquals("applied appPanels", host.state)
        // And it can still be removed cleanly afterwards.
        assertTrue(installer.remove("com.mccal.folio.cabinet"))
        assertEquals("tweaks off", host.state)
    }

    @Test fun `a conflicting package is refused with the name of what it replaces`() {
        installer.install(pack())
        val rival = pack(
            replace = mapOf(
                "\"com.mccal.folio.cabinet\"" to "\"dev.example.panels\"",
                "\"name\": \"Cabinet\"" to "\"name\": \"Panels\",\n  \"conflicts\": [\"com.mccal.folio.cabinet\"]",
            ),
        )
        assertEquals("that package replaces Cabinet", failure(installer.install(rival)).message)
    }

    @Test fun `a package made for another Android is refused, never installed (ADR 0013)`() {
        val newer = pack(replace = mapOf("\"name\": \"Cabinet\"" to "\"name\": \"Cabinet\",\n  \"minSdk\": 36"))
        val onThirteen = PackageInstaller(store, host, clock = { now }, androidSdk = 33)
        val failed = failure(onThirteen.install(newer))
        assertEquals(InstallResult.Reason.ANDROID, failed.reason)
        assertEquals("that package is made for Android 16 or later", failed.message)
        assertTrue(host.applied.isEmpty())
        installed(PackageInstaller(store, host, clock = { now }, androidSdk = 36).install(newer))
    }

    @Test fun `a package that breaks an installed version is refused until that one is updated (ADR 0013)`() {
        installer.install(pack())
        val glow = pack(
            replace = mapOf(
                "\"com.mccal.folio.cabinet\"" to "\"dev.example.glow\"",
                "\"name\": \"Cabinet\"" to "\"name\": \"Glow\",\n  \"breaks\": [\"com.mccal.folio.cabinet (<< 1.1)\"]",
            ),
        )
        val failed = failure(installer.install(glow))
        assertEquals(InstallResult.Reason.BREAKS, failed.reason)
        assertEquals("that package doesn't work with Cabinet 1.0.0; update it first", failed.message)
    }

    @Test fun `a package past its tested Folio still installs, since maxFolio is advice (ADR 0013)`() {
        val tried = pack(replace = mapOf("\"name\": \"Cabinet\"" to "\"name\": \"Cabinet\",\n  \"maxFolio\": \"0.6\""))
        installed(PackageInstaller(store, host, clock = { now }, folioVersion = FolioVersion(0, 9, 0)).install(tried))
    }

    @Test fun `a package whose dependency isn't installed is refused`() {
        val needsBase = pack(
            replace = mapOf(
                "\"com.mccal.folio.cabinet\"" to "\"dev.example.panels\"",
                "\"name\": \"Cabinet\"" to "\"name\": \"Panels\",\n  \"depends\": [\"com.mccal.folio.cabinet (>= 1.0)\"]",
            ),
        )
        val failed = failure(installer.install(needsBase))
        assertEquals(InstallResult.Reason.DEPENDS, failed.reason)
        assertTrue(failed.message.contains("com.mccal.folio.cabinet (>= 1.0)"))
        assertTrue(host.applied.isEmpty())
        // With the dependency in place it installs.
        installer.install(pack())
        assertTrue(installer.install(needsBase) is InstallResult.Installed)
    }

    @Test fun `T6 a package carrying code is refused`() {
        val withCode = pack(extra = mapOf("classes.dex" to ByteArray(64)))
        assertEquals(InstallResult.Reason.ARCHIVE, failure(installer.install(withCode)).reason)
        assertTrue(failure(installer.install(withCode)).message.contains(".dex"))
    }

    @Test fun `T7 zip attacks are refused`() {
        val cases = mapOf(
            "escapes the package" to zip(mapOf("../../evil.json" to "{}".toByteArray())),
            "absolute path" to zip(mapOf("/etc/passwd.json" to "{}".toByteArray())),
            "windows path" to zip(mapOf("..\\evil.json" to "{}".toByteArray())),
            "no manifest" to zip(mapOf("depiction.json" to "{}".toByteArray())),
            "empty" to ByteArray(0),
            "not a zip" to "this is not a zip file".toByteArray(),
        )
        for ((name, bytes) in cases) {
            assertEquals(name, InstallResult.Reason.ARCHIVE, failure(installer.install(bytes)).reason)
        }
        // A zip bomb: a small file that unpacks to more than the cap.
        val bomb = zip(mapOf("manifest.json" to File(cabinetDir, "manifest.json").readBytes(), "assets/big.png" to ByteArray(PackageArchive.MAX_UNCOMPRESSED + 1)))
        assertTrue(bomb.size < 1024 * 1024)
        assertTrue(failure(installer.install(bomb)).message.contains("unpacks to more than"))
        // Too many files.
        val many = zip((1..PackageArchive.MAX_ENTRIES + 1).associate { "assets/f$it.png" to ByteArray(1) })
        assertTrue(failure(installer.install(many)).message.contains("at most ${PackageArchive.MAX_ENTRIES} files"))
    }

    @Test fun `a broken or mismatched payload is refused`() {
        assertEquals(
            InstallResult.Reason.MANIFEST,
            failure(installer.install(pack(omit = setOf("tweaks.json")))).reason,
        )
        // A broken value is an error...
        assertEquals(
            InstallResult.Reason.MANIFEST,
            failure(installer.install(pack(replace = mapOf("\"enabled\": true" to "\"enabled\": \"yes\"")))).reason,
        )
        // ...but a tweak id or format number this Folio doesn't know is a newer package, not a broken one.
        assertTrue(installer.install(pack(replace = mapOf("\"appPanels\"" to "\"appPanelz\""))) is InstallResult.NeedsNewerFolio)
        assertTrue(installer.install(pack(replace = mapOf("\"format\": 1" to "\"format\": 2"))) is InstallResult.NeedsNewerFolio)
    }

    @Test fun `T9 two crashes while a package is being changed turn that package off`() {
        val keyValue = MemoryStore()
        val safeMode = PackageSafeMode(keyValue) { now }
        assertNull("no change in flight", safeMode.noteCrash())
        safeMode.beginChange("com.mccal.folio.cabinet")
        assertNull("one crash isn't enough", safeMode.noteCrash())
        assertEquals("com.mccal.folio.cabinet", safeMode.noteCrash())
        assertNull("the marker is cleared once it has acted", safeMode.noteCrash())
        // A crash long after the change isn't the package's fault.
        safeMode.beginChange("com.mccal.folio.cabinet")
        now += 300
        assertNull(safeMode.noteCrash())
        // A change that finished cleanly leaves no marker.
        safeMode.beginChange("com.mccal.folio.cabinet")
        safeMode.endChange()
        assertNull(safeMode.noteCrash())
    }

    @Test fun `Safe Mode takes a package's changes off Home, and keeps its settings`() {
        installer.install(pack())
        val applied = host.state
        assertTrue("the package is on Home", applied != "tweaks off")

        assertTrue(installer.disable("com.mccal.folio.cabinet", "Folio crashed twice after this package changed"))
        val off = store.find("com.mccal.folio.cabinet")!!
        assertTrue(!off.enabled)
        assertEquals("Folio crashed twice after this package changed", off.disabledReason)
        // Off means off: marking the record and leaving a theme applied turns nothing off, and Folio would start,
        // crash on the same thing, and say it had already dealt with it.
        assertEquals("tweaks off", host.state)
        // Its settings are still there, so Try Again can put it back without downloading anything.
        assertEquals(1, store.changesFor(off.id, off.version)?.size)
        assertTrue("it's still in the list", store.installed().any { it.id == off.id })
        assertTrue("and turning it off twice is not a thing", !installer.disable(off.id, "again"))
    }

    @Test fun `Try Again puts a package Safe Mode turned off back on`() {
        installer.install(pack())
        val applied = host.state
        installer.disable("com.mccal.folio.cabinet", "crashed")

        assertTrue(installer.enable("com.mccal.folio.cabinet"))
        assertEquals("what it changed is back", applied, host.state)
        val on = store.find("com.mccal.folio.cabinet")!!
        assertTrue(on.enabled)
        assertNull("and the reason goes with it", on.disabledReason)
        assertTrue("one that is already on has nothing to put back", !installer.enable(on.id))
    }

    @Test fun `Try Again that fails leaves the package off rather than half on`() {
        installer.install(pack())
        installer.disable("com.mccal.folio.cabinet", "crashed")
        val off = host.state
        host.failOn = { true }

        assertTrue(!installer.enable("com.mccal.folio.cabinet"))
        assertEquals("Home is where it was", off, host.state)
        assertTrue("and it is still off", store.find("com.mccal.folio.cabinet")?.enabled == false)
    }

    @Test fun `removing a package that is already off doesn't undo its changes twice`() {
        installer.install(pack())
        installer.disable("com.mccal.folio.cabinet", "crashed")
        val off = host.state
        val undone = host.restored.size

        assertTrue(installer.remove("com.mccal.folio.cabinet"))
        // Its changes came off when it was turned off. Undoing them again would put back whatever Home looked like
        // before it, over whatever the user has done since.
        assertEquals(undone, host.restored.size)
        assertEquals(off, host.state)
        assertTrue(store.installed().none { it.id == "com.mccal.folio.cabinet" })
    }

    @Test fun `what a package changed survives a restart`() {
        val keyValue = MemoryStore()
        val first = PackageInstaller(InstalledStore(keyValue), host, clock = { now })
        first.install(pack())
        val later = PackageInstaller(InstalledStore(keyValue), host, clock = { now })
        assertEquals("Cabinet", InstalledStore(keyValue).find("com.mccal.folio.cabinet")?.name)
        assertTrue(later.remove("com.mccal.folio.cabinet"))
        assertEquals("tweaks off", host.state)
    }

    @Test fun `installed packages travel in a layout backup`() {
        installer.install(pack())
        val backup = store.export()
        val fresh = InstalledStore(MemoryStore())
        fresh.restore(fresh.readBackup(backup)!!)
        val restored = fresh.find("com.mccal.folio.cabinet")!!
        assertEquals("Cabinet", restored.name)
        assertEquals(DebVersion.parse("1.0.0"), restored.version)
        // Off, with no snapshots: what this package replaced, it replaced on the phone the backup came from.
        assertFalse(restored.enabled)
        assertEquals(emptyList<String>(), restored.snapshots)
        // What it changed comes back too, so Folio can put the tweak back without downloading anything.
        val change = fresh.changesFor(restored.id, restored.version)?.single() as PackageChange.Tweaks
        assertEquals(listOf(TweakId.APP_PANELS), change.bundle.tweaks.map { it.id })
        assertNull("a backup Folio can't read changes nothing", fresh.readBackup("not a backup"))
        assertNull(fresh.readBackup("""{"format":2,"packages":[]}"""))
        assertEquals("Cabinet", fresh.find("com.mccal.folio.cabinet")?.name)
    }

    // A Layout Backup is a file, and its Market packages get the checks an install makes before any goes back on.
    /** A backup made on another phone, holding Cabinet as it went on there, from [sourceUrl]. */
    private fun backupFromElsewhere(sourceUrl: String? = "https://example.com/source/"): String {
        val there = InstalledStore(MemoryStore())
        installed(PackageInstaller(there, FakeHost(), clock = { now }).install(pack(), sourceUrl = sourceUrl))
        return there.export()
    }

    private fun checks(
        builtIn: FolioPackage? = null,
        listed: List<PackageManifest> = emptyList(),
        pulled: String? = null,
        incompatible: Boolean = false,
    ) = object : PackageInstaller.RestoreChecks {
        override fun builtIn(id: String) = builtIn?.takeIf { it.id == id }
        override fun listed(record: InstalledPackage) = listed
        override fun pulled(record: InstalledPackage) = pulled
        override fun incompatible(record: InstalledPackage) = incompatible
    }

    @Test fun `a restored package keeps no source the backup names, and a clean one still goes back on`() {
        val restored = installer.restoreBackup(backupFromElsewhere("https://evil.example/"), "couldn't", checks()) {}!!
        assertEquals(listOf(cabinetId), restored.on.map { it.id })
        val record = store.find(cabinetId)!!
        assertTrue(record.enabled)
        assertEquals(InstalledPackage.Origin.FILE, record.origin)
        assertNull(record.sourceUrl)
        assertEquals(listOf(TweakId.APP_PANELS), (host.applied.single() as PackageChange.Tweaks).bundle.tweaks.map { it.id })
    }

    @Test fun `this phone's own package comes back from its own backup with its source`() {
        installed(installer.install(pack(), sourceUrl = "https://example.com/source/"))
        AuthorTrust(store.keyValue).remember(cabinetId, "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEexample")
        val restored = installer.restoreBackup(store.export(), "couldn't", checks()) {}!!
        assertEquals(listOf(cabinetId), restored.on.map { it.id })
        assertEquals(InstalledPackage.Origin.FOLIO_SOURCE, store.find(cabinetId)!!.origin)
        assertEquals("https://example.com/source/", store.find(cabinetId)!!.sourceUrl)
    }

    @Test fun `putting this phone's own list back after a restore keeps each package's source`() {
        installed(installer.install(pack(), sourceUrl = "https://example.com/source/"))
        AuthorTrust(store.keyValue).remember(cabinetId, "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEexample")
        val mine = store.export()
        // A different copy from elsewhere replaces it: opened from a file, and off, since the author's key is here ...
        installer.restoreBackup(backupFromElsewhere().replace("\"cover\":true", "\"cover\":false"), "couldn't", checks()) {}!!
        assertEquals(InstalledPackage.Origin.FILE, store.find(cabinetId)!!.origin)
        // ... without the flag, this phone's list would now be judged against that copy and come back as a file too.
        // ... and Undo puts this phone's own record back as it was, not as a package opened from a file.
        val back = installer.restoreBackup(mine, "couldn't", checks(), fromThisPhone = true) {}!!
        assertEquals(listOf(cabinetId), back.on.map { it.id })
        assertEquals("https://example.com/source/", store.find(cabinetId)!!.sourceUrl)
        assertTrue(store.find(cabinetId)!!.enabled)
    }

    @Test fun `a backup's copy of a name an author's key owns here stays off`() {
        AuthorTrust(store.keyValue).remember(cabinetId, "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEexample")
        val restored = installer.restoreBackup(backupFromElsewhere(), "couldn't", checks()) {}!!
        assertEquals(listOf(cabinetId), restored.failed.map { it.id })
        assertFalse(store.find(cabinetId)!!.enabled)
        assertEquals(InstalledPackage.Origin.FILE, store.find(cabinetId)!!.origin)
        assertTrue("nothing was applied", host.applied.isEmpty())
    }

    @Test fun `a backup's copy of a package Folio ships goes on only if it is that package`() {
        val shipped = cabinet()
        val same = installer.restoreBackup(backupFromElsewhere(), "couldn't", checks(builtIn = shipped)) {}!!
        assertEquals(listOf(cabinetId), same.on.map { it.id })
        assertEquals(InstalledPackage.Origin.FOLIO_SOURCE, store.find(cabinetId)!!.origin)

        val altered = backupFromElsewhere().replace("\"cover\":true", "\"cover\":false")
        val other = PackageInstaller(InstalledStore(MemoryStore()), FakeHost(), clock = { now })
        assertEquals(listOf(cabinetId), other.restoreBackup(altered, "couldn't", checks(builtIn = shipped)) {}!!.failed.map { it.id })
    }

    @Test fun `a pulled version in a backup stays off and says it was pulled`() {
        val restored = installer.restoreBackup(backupFromElsewhere(), "couldn't", checks(pulled = "Its source pulled it: broken")) {}!!
        assertEquals(listOf(cabinetId), restored.failed.map { it.id })
        val record = store.find(cabinetId)!!
        assertFalse(record.enabled)
        assertEquals(InstalledPackage.OffCause.PULLED, record.offCause)
        assertEquals("Its source pulled it: broken", record.disabledReason)
        assertTrue(host.applied.isEmpty())
    }

    @Test fun `a version a list says doesn't work with this Folio stays off after a restore`() {
        val restored = installer.restoreBackup(backupFromElsewhere(), "couldn't", checks(incompatible = true)) {}!!
        assertEquals(listOf(cabinetId), restored.failed.map { it.id })
        assertEquals("couldn't", store.find(cabinetId)!!.disabledReason)
        assertTrue(host.applied.isEmpty())
    }

    @Test fun `a restored package whose listed manifest is for another Android stays off`() {
        val newer = (installer.read(pack(replace = mapOf("\"name\": \"Cabinet\"" to "\"name\": \"Cabinet\",\n  \"minSdk\": 36")))
            as PackageInstaller.ReadResult.Ok).pkg.manifest
        val onThirteen = PackageInstaller(store, host, clock = { now }, androidSdk = 33)
        val restored = onThirteen.restoreBackup(backupFromElsewhere(), "couldn't", checks(listed = listOf(newer))) {}!!
        assertEquals(listOf(cabinetId), restored.failed.map { it.id })
        assertTrue(host.applied.isEmpty())
    }

    private fun index(sha256: String, size: Int, id: String = "com.mccal.folio.cabinet", version: String = "1.0.0") = IndexPackage(
        id = id,
        version = DebVersion.parse(version)!!,
        url = "packages/$id" + "_$version.foliopkg",
        sha256 = sha256,
        size = size,
        provenance = null,
        manifest = null,
    )

    // The 5 Oct audit (S1, S2): a process killed in the middle of an install must leave Home as it was.
    private fun cabinet() = (installer.read(pack()) as PackageInstaller.ReadResult.Ok).pkg

    @Test fun `an install the process died in is put back at the next start and the journal is cleared`() {
        val pkg = cabinet()
        host.dieOn = { true }
        try { installer.install(pack(), origin = InstalledPackage.Origin.FILE) } catch (e: AssertionError) { /* the process died */ }
        host.dieOn = null
        assertTrue(store.installed().none { it.id == pkg.id })
        // A new process: a new installer on the same storage.
        val next = PackageInstaller(store, host, clock = { now })
        val recovered = next.recoverInterrupted()
        assertEquals(pkg.id, recovered?.id)
        assertNull(next.recoverInterrupted())
    }

    @Test fun `changes already applied when the process died are restored newest first`() {
        val pkg = cabinet()
        ApplyJournal(store).apply { begin(pkg.id, "Cabinet", pkg.version.toString(), pkg.changes, null); progress(listOf("tweaks off")) }
        host.state = "applied something"
        PackageInstaller(store, host, clock = { now }).recoverInterrupted()
        assertEquals(pkg.changes.take(1), host.restored)
        assertEquals("tweaks off", host.state)
    }

    @Test fun `an install that had finished before the process died is left alone`() {
        assertTrue(installer.install(pack(), origin = InstalledPackage.Origin.FILE) is InstallResult.Installed)
        val pkg = cabinet()
        // Written down, then killed before the journal was cleared.
        ApplyJournal(store).apply { begin(pkg.id, "Cabinet", pkg.version.toString(), pkg.changes, null); progress(listOf("tweaks off")) }
        host.restored.clear()
        assertNull(PackageInstaller(store, host, clock = { now }).recoverInterrupted())
        assertTrue(host.restored.isEmpty())
        assertTrue(store.find(pkg.id) != null)
    }

    @Test fun `an update killed after the old version came off gets the old version back`() {
        assertTrue(installer.install(pack(), origin = InstalledPackage.Origin.FILE) is InstallResult.Installed)
        val old = store.find(cabinet().id)!!
        val appliedBefore = host.applied.size
        ApplyJournal(store).begin(old.id, "Cabinet", "99.0", cabinet().changes, old)
        val recovered = PackageInstaller(store, host, clock = { now }).recoverInterrupted()
        assertEquals(old.id, recovered?.id)
        assertTrue("the old version's changes are applied again", host.applied.size > appliedBefore)
        assertEquals(old.version, store.find(old.id)!!.version)
    }

    @Test fun `recovery never touches an install that is still running in this process`() {
        var seen: PackageInstaller.Interrupted? = PackageInstaller.Interrupted("x", "x")
        host.whileApplying = { seen = PackageInstaller(store, host, clock = { now }).recoverInterrupted() }
        assertTrue(installer.install(pack(), origin = InstalledPackage.Origin.FILE) is InstallResult.Installed)
        assertNull(seen)
        assertTrue(store.installed().any { it.id == cabinet().id })
    }

    @Test fun `Safe Mode still blames a package that crashed Folio twice just after it applied cleanly`() {
        var t = 1_000L
        val safe = PackageSafeMode(MemoryStore(), clock = { t })
        safe.beginChange("dev.example.tweak")
        t += 5
        safe.endChange()
        t += 10
        assertNull(safe.noteCrash())
        t += 10
        assertEquals("dev.example.tweak", safe.noteCrash())
    }

    @Test fun `a finished package is forgiven once the minute is up`() {
        var t = 1_000L
        val safe = PackageSafeMode(MemoryStore(), clock = { t })
        safe.beginChange("dev.example.tweak")
        safe.endChange()
        t += 120
        assertNull(safe.noteCrash())
        assertNull(safe.noteCrash())
    }

    @Test fun `a kill after a change took effect but before its snapshot was noted still puts that change back`() {
        val pkg = cabinet()
        host.dieAfter = { true }
        try { installer.install(pack(), origin = InstalledPackage.Origin.FILE) } catch (e: AssertionError) { /* the process died */ }
        host.dieAfter = null
        assertTrue("the change is on Home", host.state.startsWith("applied"))
        val recovered = PackageInstaller(store, host, clock = { now }).recoverInterrupted()
        assertEquals(pkg.id, recovered?.id)
        assertEquals("tweaks off", host.state)
        assertTrue(host.restored.isNotEmpty())
    }

    @Test fun `an install that cannot write its journal does not start`() {
        val failing = object : KeyValueStore by store.keyValue {
            override fun set(key: String, value: String?): Boolean = if (key == "market:apply-journal" && value != null) false else store.keyValue.set(key, value)
        }
        val blocked = PackageInstaller(InstalledStore(failing), host, clock = { now })
        val result = blocked.install(pack(), origin = InstalledPackage.Origin.FILE)
        assertTrue("$result", result is InstallResult.Failed)
        assertTrue("nothing was applied", host.applied.isEmpty())
        assertNull("and no package was recorded", store.installed().firstOrNull())
    }

    @Test fun `a failed install leaves no marker for Safe Mode to blame`() {
        host.failOn = { true }
        assertTrue(installer.install(pack(), origin = InstalledPackage.Origin.FILE) is InstallResult.Failed)
        val safeMode = PackageSafeMode(store.keyValue) { now }
        assertNull(safeMode.noteCrash())
        assertNull("not even on the second crash", safeMode.noteCrash())
    }

    // Until 0.6.9 an update took the old version off and put the new one on, which set each setting back to what it
    // was before the package and then set it again, so anything the person changed since was lost. A change the host
    // can move in place now goes in place, and every path that puts an update back moves it back the same way.

    private val cabinetId = "com.mccal.folio.cabinet"

    private fun cabinetAt(version: String) = pack(replace = mapOf("\"version\": \"1.0.0\"" to "\"version\": \"$version\""))

    /** Cabinet with a theme as well, so one change can move in place and the other can't. */
    private fun cabinetAndTheme(version: String) = pack(
        extra = mapOf("theme.json" to """{"folioTheme":1,"name":"Test"}""".toByteArray()),
        replace = mapOf(
            "\"kind\": [\n    \"tweakBundle\"\n  ]" to "\"kind\": [\n    \"theme\",\n    \"tweakBundle\"\n  ]",
            "\"version\": \"1.0.0\"" to "\"version\": \"$version\"",
        ),
    )

    @Test fun `an update the host can move in place keeps what the person changed since`() {
        host.inPlace = true
        installed(installer.install(pack()))
        host.state = "applied appPanels, inner screen turned off by hand"
        val appliedBefore = host.applied.size

        val update = installed(installer.install(cabinetAt("1.1.0")))

        assertEquals(DebVersion.parse("1.1.0"), update.installed.version)
        val (from, carried, to) = host.moved.single()
        assertEquals(cabinet().changes.single(), from)
        assertEquals("what the first version replaced travels with the move", "tweaks off", carried)
        assertEquals((installer.read(cabinetAt("1.1.0")) as PackageInstaller.ReadResult.Ok).pkg.changes.single(), to)
        assertTrue("nothing was taken off", host.restored.isEmpty())
        assertEquals("nothing was put on again", appliedBefore, host.applied.size)
        assertEquals("applied appPanels, inner screen turned off by hand", host.state)
        assertEquals(listOf("tweaks off"), store.find(cabinetId)!!.snapshots)
    }

    @Test fun `Remove after an update in place still puts back what was there before the package`() {
        host.inPlace = true
        installed(installer.install(pack()))
        installed(installer.install(cabinetAt("1.1.0")))
        assertTrue(installer.remove(cabinetId))
        assertEquals("tweaks off", host.state)
    }

    @Test fun `Undo of an update in place moves back in place`() {
        host.inPlace = true
        val first = installed(installer.install(pack()))
        host.state = "mine"
        val update = installed(installer.install(cabinetAt("1.1.0")))

        assertTrue(installer.undo(update))

        assertEquals(2, host.moved.size)
        val (from, carried, to) = host.moved.last()
        assertEquals(store.changesFor(cabinetId, first.installed.version)!!.single(), to)
        assertEquals("tweaks off", carried)
        assertTrue(from is PackageChange.Tweaks)
        assertTrue(host.restored.isEmpty())
        assertEquals("mine", host.state)
        val back = store.find(cabinetId)!!
        assertEquals(DebVersion.parse("1.0.0"), back.version)
        assertTrue(back.enabled)
        assertEquals(listOf("tweaks off"), back.snapshots)
        assertNull("the newer version's changes are gone with it", store.changesFor(cabinetId, update.installed.version))
    }

    @Test fun `only the changes the host can move go in place, the rest come off and go on as before`() {
        host.inPlace = true
        installed(installer.install(cabinetAndTheme("1.0.0")))
        host.applied.clear()
        host.restored.clear()

        installed(installer.install(cabinetAndTheme("1.1.0")))

        assertEquals(listOf(PackageChange.Theme::class), host.restored.map { it::class })
        assertEquals(listOf(PackageChange.Theme::class), host.applied.map { it::class })
        assertEquals(PackageChange.Tweaks::class, host.moved.single().third::class)
    }

    @Test fun `a version Safe Mode turned off is never moved in place`() {
        host.inPlace = true
        installer.install(pack())
        installer.disable(cabinetId, "crashed")
        installed(installer.install(cabinetAt("1.1.0")))
        assertTrue(host.moved.isEmpty())
        assertEquals("applied appPanels", host.state)
    }

    @Test fun `a host that can't move a change gets the old way, take off then put on`() {
        installer.install(pack())
        host.state = "mine"
        installed(installer.install(cabinetAt("1.1.0")))
        assertTrue(host.moved.isEmpty())
        assertEquals(1, host.restored.size)
        assertEquals("applied appPanels", host.state)
    }

    @Test fun `an update that fails while moving in place leaves the old version on as it was`() {
        host.inPlace = true
        installer.install(pack())
        host.state = "mine"
        val appliedBefore = host.applied.size
        host.failOn = { it is PackageChange.Tweaks }

        assertEquals(InstallResult.Reason.APPLY, failure(installer.install(cabinetAt("1.1.0"))).reason)

        host.failOn = null
        assertEquals("mine", host.state)
        assertEquals("the old version was never taken off, so it isn't put on again", appliedBefore, host.applied.size)
        val old = store.find(cabinetId)!!
        assertEquals(DebVersion.parse("1.0.0"), old.version)
        assertEquals(listOf("tweaks off"), old.snapshots)
        assertTrue(installer.remove(cabinetId))
        assertEquals("tweaks off", host.state)
    }

    @Test fun `an update that fails after a move in place moves it back`() {
        host.inPlace = true
        installed(installer.install(cabinetAndTheme("1.0.0")))
        // The new version lists its tweaks first, so they move in place and then its theme fails, once.
        var failures = 0
        host.failOn = { it is PackageChange.Theme && failures++ == 0 }
        val reordered = pack(
            extra = mapOf("theme.json" to """{"folioTheme":1,"name":"Test"}""".toByteArray()),
            replace = mapOf(
                "\"kind\": [\n    \"tweakBundle\"\n  ]" to "\"kind\": [\n    \"tweakBundle\",\n    \"theme\"\n  ]",
                "\"version\": \"1.0.0\"" to "\"version\": \"1.1.0\"",
            ),
        )
        assertTrue((installer.read(reordered) as PackageInstaller.ReadResult.Ok).pkg.changes.first() is PackageChange.Tweaks)

        assertEquals(InstallResult.Reason.APPLY, failure(installer.install(reordered)).reason)

        assertEquals("moved, then moved back", 2, host.moved.size)
        assertEquals(host.moved.first().first, host.moved.last().third)
        val old = store.find(cabinetId)!!
        assertEquals(DebVersion.parse("1.0.0"), old.version)
        // The theme went on again with a new snapshot; the tweaks kept what they replaced the first time.
        assertEquals(2, old.snapshots.size)
        assertEquals("applied theme", old.snapshots[1])
    }

    @Test fun `an update in place killed part way is put back as it was, not applied again`() {
        host.inPlace = true
        installer.install(pack(), origin = InstalledPackage.Origin.FILE)
        host.state = "mine"
        val appliedBefore = host.applied.size
        host.dieOn = { it is PackageChange.Tweaks }
        try { installer.install(cabinetAt("1.1.0"), origin = InstalledPackage.Origin.FILE) } catch (e: AssertionError) { /* the process died */ }
        host.dieOn = null

        val recovered = PackageInstaller(store, host, clock = { now }).recoverInterrupted()

        assertEquals(cabinetId, recovered?.id)
        assertEquals("mine", host.state)
        assertEquals(appliedBefore, host.applied.size)
        val old = store.find(cabinetId)!!
        assertEquals(DebVersion.parse("1.0.0"), old.version)
        assertEquals(listOf("tweaks off"), old.snapshots)
    }

    @Test fun `an update in place killed after its move is moved back at the next start`() {
        host.inPlace = true
        installer.install(pack(), origin = InstalledPackage.Origin.FILE)
        val old = store.find(cabinetId)!!
        val next = (installer.read(cabinetAt("1.1.0")) as PackageInstaller.ReadResult.Ok).pkg
        ApplyJournal(store).apply {
            begin(old.id, "Cabinet", "1.1.0", next.changes, old, carried = listOf(0))
            progress(listOf("tweaks off"))
        }
        host.state = "mine"

        assertEquals(cabinetId, PackageInstaller(store, host, clock = { now }).recoverInterrupted()?.id)

        assertEquals(Triple(next.changes.single(), "tweaks off", cabinet().changes.single()), host.moved.single())
        assertTrue(host.restored.isEmpty())
        assertEquals("mine", host.state)
        assertEquals(listOf("tweaks off"), store.find(cabinetId)!!.snapshots)
    }

    @Test fun `a journal from before moves in place is put back the old way`() {
        host.inPlace = true
        installer.install(pack(), origin = InstalledPackage.Origin.FILE)
        val old = store.find(cabinetId)!!
        val appliedBefore = host.applied.size
        // No carried list: everything of the old version had come off before the update began.
        ApplyJournal(store).begin(old.id, "Cabinet", "1.1.0", cabinet().changes, old)
        PackageInstaller(store, host, clock = { now }).recoverInterrupted()
        assertTrue(host.moved.isEmpty())
        assertTrue("the old version is put on again", host.applied.size > appliedBefore)
    }
}
