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
        override fun apply(change: PackageChange): String = state.also { state = "$state+${(change as PackageChange.Theme).json}" }
        override fun restore(change: PackageChange, snapshot: String) { state = snapshot }
    }

    private val id = "dev.example.dock"

    private fun manifestText(version: String, slot: Boolean, packageId: String = id) = """{"format":1,"id":"$packageId","name":"Dock","version":"$version",
        "author":{"name":"Someone"},"minFolio":"0.7.0","section":"themes","kind":["theme"],"permissions":[],
        "requires":{"features":["theme"]}${if (slot) ""","slot":"theme"""" else ""}}"""

    private fun files(version: String = "1.0", slot: Boolean = true, packageId: String = id) =
        mapOf("manifest.json" to manifestText(version, slot, packageId).toByteArray(), "theme.json" to "\"dock\"".toByteArray())

    private fun pkg(version: String = "1.0", slot: Boolean = true): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip -> files(version, slot).forEach { (name, bytes) -> zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry() } }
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
