package com.mccal.folio.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** One Confirm, one Undo: a batch goes on whole or not at all, and comes back off whole. */
class PackageBatchTest {
    /** A launcher whose state is a stack of what's applied, so "put back exactly" can be checked. */
    private class Host : PackageHost {
        override val capabilities = Capability.entries.toSet()
        override fun hasTweak(id: String) = true
        var state = "home"
        var failOn: String? = null
        override fun apply(change: PackageChange): String {
            val theme = (change as PackageChange.Theme).json
            if (failOn != null && theme.contains(failOn!!)) error("the launcher refused that change")
            return state.also { state = "$state+$theme" }
        }
        override fun restore(change: PackageChange, snapshot: String) { state = snapshot }
    }

    private lateinit var host: Host
    private lateinit var store: InstalledStore
    private lateinit var installer: PackageInstaller
    private lateinit var batch: PackageBatch

    @Before fun setUp() {
        host = Host()
        store = InstalledStore(MemoryStore())
        installer = PackageInstaller(store, host, clock = { 1_789_000_000L })
        batch = PackageBatch(installer)
    }

    private fun pkg(id: String, version: String = "1.0", depends: List<String> = emptyList()): ByteArray {
        val manifest = """{"format":1,"id":"$id","name":"${id.substringAfterLast('.')}","version":"$version",
            "author":{"name":"Someone"},"minFolio":"0.6.6","section":"themes","kind":["theme"],"permissions":[],
            "depends":${depends.joinToString(",", "[", "]") { "\"$it\"" }},"requires":{"features":["theme"]}}"""
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, bytes) in mapOf("manifest.json" to manifest.toByteArray(), "theme.json" to "\"${id.substringAfterLast('.')}@$version\"".toByteArray())) {
                zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun staged(bytes: ByteArray): PackageInstaller.Staged {
        val result = installer.stage(bytes, expected = null, origin = InstalledPackage.Origin.FILE)
        assertTrue("$result", result is PackageInstaller.StageResult.Ok)
        return (result as PackageInstaller.StageResult.Ok).staged
    }

    private fun install(bytes: ByteArray) = PackageBatch.Step.Install(staged(bytes))

    private fun finished(outcome: PackageBatch.Outcome): PackageBatch.Outcome.Finished {
        assertTrue("$outcome", outcome is PackageBatch.Outcome.Finished)
        return outcome as PackageBatch.Outcome.Finished
    }

    private fun installNow(bytes: ByteArray) =
        assertTrue(installer.install(bytes, origin = InstalledPackage.Origin.FILE) is InstallResult.Installed)

    @Test fun `staging checks the bytes and changes nothing`() {
        staged(pkg("dev.a.base"))
        assertEquals("home", host.state)
        assertTrue(store.installed().isEmpty())
        val broken = installer.stage("not a zip".toByteArray(), expected = null)
        assertTrue(broken is PackageInstaller.StageResult.Stop)
    }

    @Test fun `a package and its dependency go on in one batch, dependency first`() {
        val outcome = batch.run(listOf(install(pkg("dev.a.base")), install(pkg("dev.a.target", depends = listOf("dev.a.base")))))
        assertTrue("$outcome", outcome is PackageBatch.Outcome.Finished)
        assertEquals(setOf("dev.a.base", "dev.a.target"), store.installed().map { it.id }.toSet())
        assertEquals("home+\"base@1.0\"+\"target@1.0\"", host.state)
    }

    @Test fun `when one step fails, the steps before it come back off and the failure is named`() {
        host.failOn = "target"
        val events = mutableListOf<String>()
        val outcome = batch.run(
            listOf(install(pkg("dev.a.base")), install(pkg("dev.a.target", depends = listOf("dev.a.base")))),
            onEvent = { e ->
                events += when (e) {
                    is PackageBatch.Event.Starting -> "${e.index} of ${e.total} ${e.name}"
                    is PackageBatch.Event.Applied -> "on ${e.done.name}"
                    is PackageBatch.Event.Stopped -> "stopped ${e.name}"
                    PackageBatch.Event.PuttingBack -> "putting back"
                    is PackageBatch.Event.PutBack -> "back ${e.done.name} ${e.back}"
                }
            },
        )
        val rolled = outcome as PackageBatch.Outcome.RolledBack
        assertEquals("target", rolled.failed)
        assertTrue(rolled.notBack.isEmpty())
        assertTrue(store.installed().isEmpty())
        assertEquals("home", host.state)
        // Every line the console shows comes from one of these, in the order it happened.
        assertEquals(listOf("1 of 2 base", "on base", "2 of 2 target", "stopped target", "putting back", "back base true"), events)
    }

    @Test fun `out of order, the installer still refuses a package before its dependency, and the batch rolls back`() {
        val outcome = batch.run(listOf(install(pkg("dev.a.other")), install(pkg("dev.a.target", depends = listOf("dev.a.base")))))
        val rolled = outcome as PackageBatch.Outcome.RolledBack
        assertEquals(InstallResult.Reason.DEPENDS, (rolled.why as InstallResult.Failed).reason)
        assertTrue(store.installed().isEmpty())
        assertEquals("home", host.state)
    }

    @Test fun `one Undo takes the whole batch back, removals included`() {
        installNow(pkg("dev.a.old"))
        installNow(pkg("dev.a.kept", "1.0"))
        val before = store.installed().associate { it.id to it.version.toString() }
        val outcome = finished(batch.run(listOf(
            PackageBatch.Step.Remove("dev.a.old", "old"),
            install(pkg("dev.a.kept", "2.0")),
            install(pkg("dev.a.new")),
        )))
        assertEquals(mapOf("dev.a.kept" to "2.0", "dev.a.new" to "1.0"), store.installed().associate { it.id to it.version.toString() })
        assertEquals(3, outcome.done.size)

        assertTrue(batch.undo(outcome).isEmpty())
        assertEquals(before, store.installed().associate { it.id to it.version.toString() })
        assertTrue(store.installed().all { it.enabled })
        // Both are on Home again: the removed one went back on, the updated one is its old version.
        assertTrue(host.state.contains("old@1.0"))
        assertTrue(host.state.contains("kept@1.0"))
        assertTrue(!host.state.contains("new@1.0") && !host.state.contains("kept@2.0"))
    }

    @Test fun `a removal that fails rolls the batch back`() {
        val outcome = batch.run(listOf(install(pkg("dev.a.new")), PackageBatch.Step.Remove("dev.a.missing", "missing")))
        assertEquals("missing", (outcome as PackageBatch.Outcome.RolledBack).failed)
        assertNull(store.find("dev.a.new"))
    }

    @Test fun `a removed package that can't go back on is named, never skipped`() {
        installNow(pkg("dev.a.old"))
        val outcome = finished(batch.run(listOf(PackageBatch.Step.Remove("dev.a.old", "old"))))
        host.failOn = "old"
        assertEquals(listOf("old"), batch.undo(outcome))
        // Still listed, turned off, so it can be removed or tried again.
        assertEquals(false, store.find("dev.a.old")?.enabled)
    }

    @Test fun `a batch that goes through tells each step once, and puts nothing back`() {
        val events = mutableListOf<PackageBatch.Event>()
        finished(batch.run(listOf(install(pkg("dev.a.one")), install(pkg("dev.a.two"))), onEvent = { events += it }))
        assertEquals(2, events.count { it is PackageBatch.Event.Starting })
        assertEquals(2, events.count { it is PackageBatch.Event.Applied })
        assertTrue(events.none { it is PackageBatch.Event.PuttingBack || it is PackageBatch.Event.PutBack })
    }

    /** What Android ending the process looks like from inside: the batch stops between steps and never ends. */
    private class Killed : RuntimeException("process ended")

    private fun runUntilKilled(steps: List<PackageBatch.Step>, killedAt: Int) {
        try {
            batch.run(steps, onEvent = { if (it is PackageBatch.Event.Starting && it.index == killedAt) throw Killed() })
            throw AssertionError("the batch should have been cut short")
        } catch (_: Killed) {
        }
    }

    /** The next start: a new installer over the same list and the same Home. */
    private fun nextStart() = PackageInstaller(store, host, clock = { 1_789_000_000L })

    @Test fun `a batch cut short by the process ending is taken back at the next start`() {
        runUntilKilled(listOf(install(pkg("dev.a.one")), install(pkg("dev.a.two")), install(pkg("dev.a.three"))), killedAt = 3)
        assertEquals(setOf("dev.a.one", "dev.a.two"), store.installed().map { it.id }.toSet())

        val recovered = nextStart().recoverInterruptedBatch()
        assertEquals(listOf("two", "one"), recovered?.putBack)
        assertTrue(recovered!!.notBack.isEmpty())
        assertTrue(store.installed().isEmpty())
        assertEquals("home", host.state)
        // Once only: the journal is gone.
        assertNull(nextStart().recoverInterruptedBatch())
    }

    @Test fun `after a cut short batch an update goes back to its old version and a removal comes back`() {
        installNow(pkg("dev.a.kept", "1.0"))
        installNow(pkg("dev.a.old"))
        runUntilKilled(listOf(PackageBatch.Step.Remove("dev.a.old", "old"), install(pkg("dev.a.kept", "2.0")), install(pkg("dev.a.new"))), killedAt = 3)
        assertNull(store.find("dev.a.old"))

        assertTrue(nextStart().recoverInterruptedBatch()!!.notBack.isEmpty())
        assertEquals(mapOf("dev.a.kept" to "1.0", "dev.a.old" to "1.0"), store.installed().associate { it.id to it.version.toString() })
        assertTrue(store.installed().all { it.enabled })
        assertTrue(host.state.contains("kept@1.0") && host.state.contains("old@1.0") && !host.state.contains("kept@2.0"))
    }

    @Test fun `a batch that ended, either way, leaves nothing to recover, and one still running is left alone`() {
        finished(batch.run(listOf(install(pkg("dev.a.one")))))
        assertNull(nextStart().recoverInterruptedBatch())
        host.failOn = "two"
        batch.run(listOf(install(pkg("dev.a.two"))))
        assertNull(nextStart().recoverInterruptedBatch())
        host.failOn = null

        var whileRunning: PackageInstaller.InterruptedBatch? = PackageInstaller.InterruptedBatch(emptyList(), emptyList())
        finished(batch.run(listOf(install(pkg("dev.a.three")), install(pkg("dev.a.four"))), onEvent = {
            if (it is PackageBatch.Event.Starting && it.index == 2) whileRunning = nextStart().recoverInterruptedBatch()
        }))
        assertNull("a fold mid-batch must not take back a batch that is still going", whileRunning)
        assertEquals(setOf("dev.a.one", "dev.a.three", "dev.a.four"), store.installed().map { it.id }.toSet())
    }
}
