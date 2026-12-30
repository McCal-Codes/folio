package com.mccal.folio.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Folio 0.7.0 refuses a package that declares an exclusive `slot`, because nothing switches packages in a slot yet. The
 * refusal is one check ([CompatCheck.Slot]) and every way a package goes on meets it: Get from a source, a file, an
 * update in place, a batch, Folio's own packages, a backup and a plan. A package a beta already installed stays, with
 * its settings, and says why it is refused.
 */
class ExclusiveSlotTest {
    /** A launcher whose state is a stack of what's applied, so "nothing changed" can be checked. */
    private class Host : PackageHost {
        override val capabilities = Capability.entries.toSet()
        override fun hasTweak(id: String) = true
        var state = "home"
        /** A change whose apply fails (an exception), or ends the process (an error nothing catches), by its JSON. */
        var failOn: String? = null
        var dieOn: String? = null
        override fun apply(change: PackageChange): String {
            val json = (change as PackageChange.Theme).json
            if (json == failOn) throw IllegalStateException("couldn't apply $json")
            if (json == dieOn) throw AssertionError("the process died")
            return state.also { state = "$state+$json" }
        }
        override fun restore(change: PackageChange, snapshot: String) { state = snapshot }
    }

    private val id = "dev.example.dock"

    private fun manifestText(version: String, slot: Boolean, packageId: String = id) = """{"format":1,"id":"$packageId","name":"Dock","version":"$version",
        "author":{"name":"Someone"},"minFolio":"0.7.0","section":"themes","kind":["theme"],"permissions":[],
        "requires":{"features":["theme"]}${if (slot) ""","slot":"theme"""" else ""}}"""

    private fun files(version: String = "1.0", slot: Boolean = true, packageId: String = id, theme: String = "dock") =
        mapOf("manifest.json" to manifestText(version, slot, packageId).toByteArray(), "theme.json" to "\"$theme\"".toByteArray())

    private fun pkg(version: String = "1.0", slot: Boolean = true, theme: String = "dock"): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip -> files(version, slot, theme = theme).forEach { (name, bytes) -> zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry() } }
        return out.toByteArray()
    }

    private fun manifest(version: String = "1.0", slot: Boolean = true) = (PackageManifest.parse(manifestText(version, slot)) as ParseResult.Ok).value

    private class Phone {
        val host = Host()
        val store = InstalledStore(MemoryStore())
        val installer = PackageInstaller(store, host, authors = AuthorTrust(MemoryStore()), folioVersion = FolioVersion(0, 7, 0))
    }

    private fun refused(result: InstallResult) {
        assertTrue("$result", result is InstallResult.Failed && result.reason == InstallResult.Reason.SLOT)
        assertEquals(PackageCompatibility.SLOT_REFUSED, (result as InstallResult.Failed).message)
    }

    @Test fun `the one check blocks a slot, first among what the phone can't change after Android`() {
        val context = CompatContext(Capability.entries.toSet(), FolioVersion(0, 7, 0), emptyList())
        val verdict = PackageCompatibility.verdict(manifest(), context) as CompatVerdict.CannotInstall
        assertEquals(CompatReason.EXCLUSIVE_SLOT, verdict.reason)
        assertEquals(CompatCheck.Slot(Capability.THEME), verdict.cause)
        assertTrue("nothing on the page fixes it, so Get is off", verdict.stopsGet)
        assertEquals(CompatVerdict.Works, PackageCompatibility.verdict(manifest(slot = false), context))
    }

    @Test fun `a file someone opened is refused, and nothing changes`() {
        val phone = Phone()
        refused(phone.installer.install(pkg(), origin = InstalledPackage.Origin.FILE))
        assertTrue(phone.store.installed().isEmpty())
        assertEquals("home", phone.host.state)
    }

    @Test fun `Get from a source is refused, with the index entry checked first`() {
        val phone = Phone()
        val bytes = pkg()
        val listed = IndexPackage(id, DebVersion.parse("1.0")!!, "p/dock.foliopkg", sha256Hex(bytes), bytes.size, null, manifest())
        refused(phone.installer.install(bytes, expected = listed, sourceUrl = "https://community.example/"))
        assertTrue(phone.store.installed().isEmpty())
    }

    @Test fun `a package Folio ships is refused too`() {
        val phone = Phone()
        refused(phone.installer.installBuiltIn(files()))
        val staged = phone.installer.stageBuiltIn(files()) as PackageInstaller.StageResult.Ok
        refused(phone.installer.applyStaged(staged.staged))
        assertTrue(phone.store.installed().isEmpty())
    }

    @Test fun `a batch stops at it and puts back what went before`() {
        val phone = Phone()
        // Another package first, so there is something for the batch to put back.
        val first = (phone.installer.stageBuiltIn(files(slot = false, packageId = "dev.example.first")) as PackageInstaller.StageResult.Ok).staged
        val slotted = (phone.installer.stage(pkg(), expected = null, origin = InstalledPackage.Origin.FILE) as PackageInstaller.StageResult.Ok).staged
        val outcome = PackageBatch(phone.installer).run(listOf(PackageBatch.Step.Install(first), PackageBatch.Step.Install(slotted)))
        assertTrue("$outcome", outcome is PackageBatch.Outcome.RolledBack)
        refused((outcome as PackageBatch.Outcome.RolledBack).why)
        assertTrue("the first package came back off", phone.store.installed().isEmpty())
        assertEquals("home", phone.host.state)
    }

    @Test fun `an update that adds a slot is refused, in place or not, and the version on the phone keeps its settings`() {
        val phone = Phone()
        assertTrue(phone.installer.install(pkg(slot = false), origin = InstalledPackage.Origin.FILE) is InstallResult.Installed)
        val before = phone.store.find(id)!!
        refused(phone.installer.updateKeepingSettings(pkg("1.1"), origin = InstalledPackage.Origin.FILE))
        refused(phone.installer.install(pkg("1.1"), origin = InstalledPackage.Origin.FILE))
        assertEquals(before, phone.store.find(id))
        assertEquals("home+\"dock\"", phone.host.state)
    }

    @Test fun `a slot package a beta already installed stays, with its settings, says it is refused, and only a slot-free update goes on`() {
        val phone = Phone()
        assertTrue(phone.installer.install(pkg(slot = false), origin = InstalledPackage.Origin.FILE) is InstallResult.Installed)
        // What a beta from before the refusal left behind: the same record, with the manifest it kept declaring a slot.
        phone.store.keepManifest(id, manifestText("1.0", slot = true))
        val record = phone.store.find(id)!!
        val changes = phone.store.changesFor(id, record.version)
        val kept = phone.store.manifestOf(record)
        assertNotNull(kept)
        assertEquals(listOf(CompatCheck.Slot(Capability.THEME)), PackageCompatibility.installedRefusals(kept))
        assertEquals(CompatReason.EXCLUSIVE_SLOT, (PackageCompatibility.verdict(PackageCompatibility.installedRefusals(kept)) as CompatVerdict.CannotInstall).reason)
        // A newer version that still declares a slot is refused every way; nothing about the one on the phone moves.
        refused(phone.installer.updateKeepingSettings(pkg("1.1"), origin = InstalledPackage.Origin.FILE))
        refused(phone.installer.install(pkg("1.1"), origin = InstalledPackage.Origin.FILE))
        assertEquals(record, phone.store.find(id))
        assertEquals(changes, phone.store.changesFor(id, record.version))
        assertTrue(phone.store.find(id)!!.enabled)
        assertEquals("home+\"dock\"", phone.host.state)
        // One that drops the slot is an ordinary update, and then nothing is refused.
        assertTrue(phone.installer.updateKeepingSettings(pkg("1.2", slot = false), origin = InstalledPackage.Origin.FILE) is InstallResult.Installed)
        assertTrue(PackageCompatibility.installedRefusals(phone.store.manifestOf(phone.store.find(id)!!)).isEmpty())
    }

    /** A phone with Dock 1.0 on it as a beta from before the refusal left it: the record, and a kept manifest with a slot. */
    private fun betaPhone(): Phone {
        val phone = Phone()
        assertTrue(phone.installer.install(pkg(slot = false), origin = InstalledPackage.Origin.FILE) is InstallResult.Installed)
        phone.store.keepManifest(id, manifestText("1.0", slot = true))
        return phone
    }

    /** It is in the list, off, with its changes kept and nothing of it on Home. */
    private fun keptOff(phone: Phone) {
        val record = phone.store.find(id)
        assertNotNull("still in the list, so it can be removed", record)
        assertTrue("off", !record!!.enabled)
        assertEquals("its settings are kept", 1, phone.store.changesFor(id, record.version)?.size)
        assertEquals("home", phone.host.state)
        assertEquals(listOf(CompatCheck.Slot(Capability.THEME)), PackageCompatibility.installedRefusals(phone.store.manifestOf(record)))
    }

    @Test fun `Try Again never puts a slot package back on, and keeps it with its settings`() {
        val phone = betaPhone()
        assertTrue(phone.installer.disable(id, "it crashed"))
        val changes = phone.store.changesFor(id, phone.store.find(id)!!.version)
        assertTrue("refused", !phone.installer.enable(id))
        keptOff(phone)
        assertEquals(changes, phone.store.changesFor(id, phone.store.find(id)!!.version))
    }

    @Test fun `undoing a removal puts a slot package back in the list, off`() {
        val phone = betaPhone()
        val removed = phone.installer.removeKeeping(id)!!
        assertTrue("back in the list but not on", !phone.installer.restoreRemoved(removed))
        keptOff(phone)
    }

    @Test fun `a batch cut short puts a removed slot package back in the list, off`() {
        val phone = betaPhone()
        assertTrue(phone.installer.batchBegin())
        assertTrue(phone.installer.batchWillRemove(id))
        assertNotNull(phone.installer.removeKeeping(id))
        // The process ends here (the flag saying a batch is running goes with it); the next start takes the batch back.
        phone.installer.batchAbandoned()
        val next = PackageInstaller(phone.store, phone.host, authors = AuthorTrust(MemoryStore()), folioVersion = FolioVersion(0, 7, 0))
        assertEquals(listOf("Dock"), next.recoverInterruptedBatch()!!.notBack)
        keptOff(phone)
    }

    @Test fun `restoring this phone's own backup keeps a slot package off`() {
        val phone = betaPhone()
        val backup = phone.store.export()
        for (fromThisPhone in listOf(false, true)) {
            val restored = phone.installer.restoreBackup(backup, "off", fromThisPhone = fromThisPhone) {}!!
            assertEquals(listOf(id), restored.failed.map { it.id })
            keptOff(phone)
        }
    }

    @Test fun `Undo of an update puts the slot version back off, with its settings, as Undo Remove does`() {
        val phone = betaPhone()
        val result = phone.installer.install(pkg(version = "1.1", slot = false), origin = InstalledPackage.Origin.FILE)
        assertTrue("a version without the slot may replace it", result is InstallResult.Installed)
        assertTrue(phone.installer.undo(result as InstallResult.Installed))
        assertEquals("1.0", phone.store.find(id)!!.version.toString())
        keptOff(phone)
        assertTrue("and Try Again still won't put it on", !phone.installer.enable(id))
    }

    /**
     * A phone as it really was before Folio kept manifests (#797): Dock 1.0 on, no manifest kept with it, and only what
     * Folio itself knows (a list it trusts, or its own shipped copy) says the version declares a slot.
     */
    private fun preKeptPhone(): Phone {
        val phone = Phone()
        assertTrue(phone.installer.install(pkg(slot = false), origin = InstalledPackage.Origin.FILE) is InstallResult.Installed)
        phone.store.keepManifest(id, null)
        phone.installer.knownManifests = { record -> if (record.id == id && record.version.text == "1.0") listOf(manifest(slot = true)) else emptyList() }
        return phone
    }

    /** It is in the list, off, its changes kept and nothing of it on Home, refused from what Folio knows. */
    private fun knownOff(phone: Phone) {
        val record = phone.store.find(id)
        assertNotNull("still in the list, so it can be removed", record)
        assertTrue("off", !record!!.enabled)
        assertEquals("its settings are kept", 1, phone.store.changesFor(id, record.version)?.size)
        assertEquals("home", phone.host.state)
        assertTrue("no manifest was kept", phone.store.manifestOf(record) == null)
        assertEquals(listOf(CompatCheck.Slot(Capability.THEME)), phone.installer.refusedOnPhone(record))
    }

    @Test fun `with no kept manifest, Try Again refuses a version a trusted list or Folio's copy says has a slot`() {
        val phone = preKeptPhone()
        assertTrue(phone.installer.disable(id, "it crashed"))
        assertTrue(!phone.installer.enable(id))
        knownOff(phone)
    }

    @Test fun `with no kept manifest, Undo Remove leaves a known slot version off`() {
        val phone = preKeptPhone()
        assertTrue(!phone.installer.restoreRemoved(phone.installer.removeKeeping(id)!!))
        knownOff(phone)
    }

    @Test fun `with no kept manifest, a batch cut short leaves a known slot version off`() {
        val phone = preKeptPhone()
        assertTrue(phone.installer.batchBegin())
        assertTrue(phone.installer.batchWillRemove(id))
        assertNotNull(phone.installer.removeKeeping(id))
        phone.installer.batchAbandoned()
        val next = PackageInstaller(phone.store, phone.host, authors = AuthorTrust(MemoryStore()), folioVersion = FolioVersion(0, 7, 0))
        next.knownManifests = phone.installer.knownManifests
        assertEquals(listOf("Dock"), next.recoverInterruptedBatch()!!.notBack)
        knownOff(phone)
    }

    @Test fun `with no kept manifest, Undo of an update leaves a known slot version off`() {
        val phone = preKeptPhone()
        val result = phone.installer.install(pkg(version = "1.1", slot = false), origin = InstalledPackage.Origin.FILE) as InstallResult.Installed
        assertTrue(phone.installer.undo(result))
        assertEquals("1.0", phone.store.find(id)!!.version.toString())
        knownOff(phone)
    }

    @Test fun `Undo of an update that kept the settings leaves a known slot version off`() {
        val phone = preKeptPhone()
        // Same changes, so the update goes in without touching Home.
        val result = phone.installer.updateKeepingSettings(pkg(version = "1.1", slot = false), origin = InstalledPackage.Origin.FILE)
        assertTrue("$result", result is InstallResult.Installed)
        assertTrue(phone.installer.undoUpdateInPlace(id, DebVersion.parse("1.0")!!, DebVersion.parse("1.1")!!))
        assertEquals("1.0", phone.store.find(id)!!.version.toString())
        knownOff(phone)
    }

    @Test fun `with no kept manifest, a restore leaves a known slot version off`() {
        val phone = preKeptPhone()
        val backup = phone.store.export()
        val restored = phone.installer.restoreBackup(backup, "off", object : PackageInstaller.RestoreChecks {
            override fun listed(record: InstalledPackage) = listOf(manifest(slot = true))
        }) {}!!
        assertEquals(listOf(id), restored.failed.map { it.id })
        knownOff(phone)
    }

    @Test fun `an edited backup manifest can't stand in for a trusted listing that declares a slot`() {
        val old = Phone()
        assertTrue(old.installer.install(pkg(slot = false), origin = InstalledPackage.Origin.FILE) is InstallResult.Installed)
        // The backup carries a manifest without the slot; the list Folio trusts says this version has one.
        val backup = old.store.export()
        assertTrue(backup.contains("manifests"))
        val phone = Phone()
        phone.installer.knownManifests = { listOf(manifest(slot = true)) }
        val restored = phone.installer.restoreBackup(backup, "off", object : PackageInstaller.RestoreChecks {
            override fun listed(record: InstalledPackage) = listOf(manifest(slot = true))
        }) {}!!
        assertEquals(listOf(id), restored.failed.map { it.id })
        val record = phone.store.find(id)!!
        assertTrue("the backup's copy isn't kept for a listed version", phone.store.manifestOf(record) == null)
        assertTrue(!phone.installer.enable(id))
        assertEquals("home", phone.host.state)

        // And with nothing refused at all, the listed version goes on and still keeps none of the backup's manifest:
        // what the backup says is never held as this version's, whatever the outcome.
        val plain = Phone()
        val on = plain.installer.restoreBackup(backup, "off", object : PackageInstaller.RestoreChecks {
            override fun listed(record: InstalledPackage) = listOf(manifest(slot = false))
        }) {}!!
        assertEquals(listOf(id), on.on.map { it.id })
        assertEquals(null, plain.store.keptManifestText(id))
    }

    @Test fun `Folio's shipped copy vouches for a restored version over the backup's manifest`() {
        val old = Phone()
        assertTrue(old.installer.install(pkg(slot = false), origin = InstalledPackage.Origin.FILE) is InstallResult.Installed)
        val backup = old.store.export()
        for (slot in listOf(true, false)) {
            val phone = Phone()
            val ships = (phone.installer.read(pkg(slot = slot)) as PackageInstaller.ReadResult.Ok).pkg
            phone.installer.knownManifests = { listOf(ships.manifest) }
            val restored = phone.installer.restoreBackup(backup, "off", object : PackageInstaller.RestoreChecks {
                override fun builtIn(id: String) = ships.takeIf { it.id == id }
            }) {}!!
            if (slot) {
                assertEquals("the shipped copy's slot holds it off", listOf(id), restored.failed.map { it.id })
                assertEquals("home", phone.host.state)
            } else {
                assertEquals(listOf(id), restored.on.map { it.id })
            }
            assertEquals("the backup's copy isn't kept for a version Folio ships", null, phone.store.keptManifestText(id))
        }
    }

    @Test fun `a lookup that fails keeps Try Again refused, with the package off and its settings kept`() {
        val phone = preKeptPhone()
        assertTrue(phone.installer.disable(id, "it crashed"))
        phone.installer.knownManifests = { error("the lists couldn't be read") }
        assertTrue("Try Again", !phone.installer.enable(id))
        val record = phone.store.find(id)!!
        assertTrue(!record.enabled)
        assertEquals("its settings are kept", 1, phone.store.changesFor(id, record.version)?.size)
        assertEquals("home", phone.host.state)
        // Not a slot: it needs checking, which is what the Market says for it.
        assertTrue(!phone.installer.canCheck(record))
        assertTrue(phone.installer.refusedOnPhone(record).isEmpty())
        // Undo Remove of one that was on, too.
        val on = preKeptPhone()
        on.installer.knownManifests = { error("the lists couldn't be read") }
        assertTrue(!on.installer.restoreRemoved(on.installer.removeKeeping(id)!!))
        assertTrue(!on.store.find(id)!!.enabled)
        assertEquals("home", on.host.state)
    }

    @Test fun `an update that fails part way puts an old version that was on back on, as it was`() {
        val phone = Phone()
        assertTrue(phone.installer.install(pkg(slot = false), origin = InstalledPackage.Origin.FILE) is InstallResult.Installed)
        phone.host.failOn = "\"dock2\""
        assertTrue(phone.installer.install(pkg(version = "1.1", slot = false, theme = "dock2"), origin = InstalledPackage.Origin.FILE) is InstallResult.Failed)
        val record = phone.store.find(id)!!
        assertEquals("1.0", record.version.toString())
        assertTrue(record.enabled)
        assertEquals("home+\"dock\"", phone.host.state)
    }

    @Test fun `an update that fails part way never turns on an old version that was off`() {
        val phone = Phone()
        assertTrue(phone.installer.install(pkg(slot = false), origin = InstalledPackage.Origin.FILE) is InstallResult.Installed)
        assertTrue(phone.installer.disable(id, "it crashed"))
        phone.host.failOn = "\"dock2\""
        phone.installer.install(pkg(version = "1.1", slot = false, theme = "dock2"), origin = InstalledPackage.Origin.FILE)
        val record = phone.store.find(id)!!
        assertEquals("1.0", record.version.toString())
        assertTrue("still off", !record.enabled)
        assertEquals("home", phone.host.state)
    }

    @Test fun `an update the process died in is put back at the next start as it was, on or off`() {
        for (wasOn in listOf(true, false)) {
            val phone = Phone()
            assertTrue(phone.installer.install(pkg(slot = false), origin = InstalledPackage.Origin.FILE) is InstallResult.Installed)
            if (!wasOn) assertTrue(phone.installer.disable(id, "it crashed"))
            val before = phone.host.state
            phone.host.dieOn = "\"dock2\""
            try { phone.installer.install(pkg(version = "1.1", slot = false, theme = "dock2"), origin = InstalledPackage.Origin.FILE) } catch (e: AssertionError) { /* the process died */ }
            phone.host.dieOn = null
            PackageInstaller(phone.store, phone.host, authors = AuthorTrust(MemoryStore()), folioVersion = FolioVersion(0, 7, 0)).recoverInterrupted()
            val record = phone.store.find(id)!!
            assertEquals("wasOn=$wasOn", "1.0", record.version.toString())
            assertEquals("wasOn=$wasOn", wasOn, record.enabled)
            assertEquals("wasOn=$wasOn", before, phone.host.state)
        }
    }

    @Test fun `an unchecked package keeps the manifest it was checked against once it goes on`() {
        val old = Phone()
        assertTrue(old.installer.install(pkg(slot = false), origin = InstalledPackage.Origin.FILE) is InstallResult.Installed)
        val bare = org.json.JSONObject(old.store.export()).apply { remove("manifests") }.toString()
        val phone = Phone()
        phone.installer.restoreBackup(bare, "off") {}
        assertTrue(phone.installer.enable(id, manifest(slot = false), manifestText("1.0", slot = false)))
        val record = phone.store.find(id)!!
        assertTrue(record.enabled)
        assertEquals("1.0", phone.store.manifestOf(record)?.version?.toString())
    }

    @Test fun `a restored package with no manifest to check stays off with its settings, and Try Again won't turn it on`() {
        val old = Phone()
        assertTrue(old.installer.install(pkg(slot = false), origin = InstalledPackage.Origin.FILE) is InstallResult.Installed)
        val bare = org.json.JSONObject(old.store.export()).apply { remove("manifests") }.toString()
        val phone = Phone()
        phone.installer.restoreBackup(bare, "off") {}
        val record = phone.store.find(id)
        assertNotNull("in the list, so it can be removed", record)
        assertTrue("off until it can be checked", !record!!.enabled)
        assertEquals("its settings are kept", 1, phone.store.changesFor(id, record.version)?.size)
        assertTrue(!phone.installer.enable(id))
        assertEquals("home", phone.host.state)
    }

    @Test fun `a restored package with no manifest to check stays off until one is found, then the same check decides`() {
        val old = Phone()
        assertTrue(old.installer.install(pkg(slot = false), origin = InstalledPackage.Origin.FILE) is InstallResult.Installed)
        // A backup from before backups carried manifests, and no list or Folio copy that has this one.
        val bare = org.json.JSONObject(old.store.export()).apply { remove("manifests") }.toString()

        val phone = Phone()
        val restored = phone.installer.restoreBackup(bare, "off", uncheckedReason = "check first") {}!!
        assertEquals(listOf(id), restored.failed.map { it.id })
        val record = phone.store.find(id)!!
        assertEquals(InstalledPackage.OffCause.UNCHECKED, record.offCause)
        assertEquals("check first", record.disabledReason)
        assertEquals("its settings are kept", 1, phone.store.changesFor(id, record.version)?.size)
        assertEquals("home", phone.host.state)

        assertTrue("Try Again with nothing to check it against", !phone.installer.enable(id))
        assertTrue("a manifest for another version doesn't count", !phone.installer.enable(id, manifest(version = "2.0", slot = false)))
        assertTrue("found, and it declares a slot", !phone.installer.enable(id, manifest(slot = true)))
        assertEquals("home", phone.host.state)
        assertTrue("found, and it passes", phone.installer.enable(id, manifest(slot = false)))
        assertEquals("home+\"dock\"", phone.host.state)
    }

    @Test fun `a restored package with no manifest goes on when it is installed again, by the same check`() {
        val old = Phone()
        assertTrue(old.installer.install(pkg(slot = false), origin = InstalledPackage.Origin.FILE) is InstallResult.Installed)
        val bare = org.json.JSONObject(old.store.export()).apply { remove("manifests") }.toString()
        val phone = Phone()
        phone.installer.restoreBackup(bare, "off") {}
        refused(phone.installer.install(pkg(version = "1.1", slot = true), origin = InstalledPackage.Origin.FILE))
        assertEquals(InstalledPackage.OffCause.UNCHECKED, phone.store.find(id)!!.offCause)
        assertTrue(phone.installer.install(pkg(version = "1.1", slot = false), origin = InstalledPackage.Origin.FILE) is InstallResult.Installed)
        assertTrue(phone.store.find(id)!!.enabled)
    }

    @Test fun `a backup puts a slot package back off, whether a list or Folio itself has its manifest`() {
        val old = Phone()
        assertTrue(old.installer.install(pkg(slot = false), origin = InstalledPackage.Origin.FILE) is InstallResult.Installed)
        val backup = old.store.export()

        val listed = Phone()
        val fromList = listed.installer.restoreBackup(backup, "off", object : PackageInstaller.RestoreChecks {
            override fun listed(record: InstalledPackage) = listOf(manifest())
        }) {}!!
        assertEquals(listOf(id), fromList.failed.map { it.id })
        assertEquals("home", listed.host.state)
        assertTrue("still in the list, so it can be removed", listed.store.find(id) != null)

        val shipped = Phone()
        val ships = (shipped.installer.read(pkg()) as PackageInstaller.ReadResult.Ok).pkg
        val fromFolio = shipped.installer.restoreBackup(backup, "off", object : PackageInstaller.RestoreChecks {
            override fun builtIn(id: String) = ships.takeIf { it.id == id }
        }) {}!!
        assertEquals(listOf(id), fromFolio.failed.map { it.id })
        assertEquals("home", shipped.host.state)

        // Without a slot anywhere, the same backup goes back on.
        val plain = Phone()
        assertEquals(listOf(id), plain.installer.restoreBackup(backup, "off", object : PackageInstaller.RestoreChecks {
            override fun listed(record: InstalledPackage) = listOf(manifest(slot = false))
        }) {}!!.on.map { it.id })
    }

    @Test fun `a plan refuses a slot, as a target or as a dependency`() {
        fun listing(m: PackageManifest) = PlanListing(
            IndexPackage(m.id, m.version, "p/${m.id}.foliopkg", "ab".repeat(32), 100, null, m), "https://community.example/", "community", Source.Kind.ADDED,
        )
        val context = CompatContext(Capability.entries.toSet(), null, emptyList(), { true })
        val target = listing(manifest())
        val problem = (DependencyPlan.resolve(target, listOf(target), context) as DependencyPlan.Blocked).problems.single() as PlanProblem.CannotInstall
        assertEquals(CompatReason.EXCLUSIVE_SLOT, problem.verdict.reason)

        val needs = (PackageManifest.parse("""{"format":1,"id":"dev.example.needs","name":"Needs","version":"1.0","author":{"name":"Someone"},
            "minFolio":"0.7.0","section":"themes","kind":["theme"],"permissions":[],"depends":["$id"],"requires":{"features":["theme"]}}""") as ParseResult.Ok).value
        val viaDependency = DependencyPlan.resolve(listing(needs), listOf(target, listing(needs)), context) as DependencyPlan.Blocked
        assertTrue("${viaDependency.problems}", viaDependency.problems.any { it is PlanProblem.CannotInstall && it.verdict.reason == CompatReason.EXCLUSIVE_SLOT })
    }
}
