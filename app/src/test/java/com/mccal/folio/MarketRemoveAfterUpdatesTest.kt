package com.mccal.folio

import com.mccal.folio.market.InstallResult
import com.mccal.folio.market.InstalledStore
import com.mccal.folio.market.MemoryStore
import com.mccal.folio.market.PackageBatch
import com.mccal.folio.market.PackageInstaller
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Beta 9 QA (11 Dec 2026): StandBy 2 installed as 1.0.1, updated to 1.1.0 and 1.1.2, then removed through the queue,
 * left StandBy 2 on with its options. Removing a tweak package has to turn its feature off and drop its options, however
 * many updates came between, and Undo has to put it back.
 */
class MarketRemoveAfterUpdatesTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "CHANGELOG.md").exists() }

    /** The launcher's state, changed the way [LauncherModel] changes it for the calls a package makes. */
    private class Launcher(start: LauncherState = LauncherState()) : MarketLauncher {
        override var state = start
        override fun installTweak(feature: TweakFeature) {
            state = state.copy(installedTweaks = state.installedTweaks + feature.id, standBy2 = state.standBy2 || feature.id == STANDBY2_ID)
        }
        override fun removeTweak(feature: TweakFeature) {
            state = state.copy(
                installedTweaks = state.installedTweaks - feature.id,
                standBy2 = state.standBy2 && feature.id != STANDBY2_ID,
                featureScopes = state.featureScopes - feature.id,
                tweakOptions = state.tweakOptions - feature.id,
            )
        }
        override fun setTweakOptions(id: String, options: Map<String, String>) {
            state = state.copy(tweakOptions = TweakOptions.replace(state.tweakOptions, id, options))
        }
        override fun setFeatureScope(id: String, screen: FolioScreen, value: ScopeValue) {
            state = state.copy(featureScopes = FeatureScopes.set(state.featureScopes, id, screen, value))
        }
        override fun applyTheme(theme: FolioTheme) = Unit
        override fun applyArtBackground(art: Artwork, bytes: ByteArray, sha256: String) = ""
        override fun restoreArtBackground(artId: String, snapshot: String) = Unit

        /** The person picking a night mode in StandBy 2's settings. */
        fun pickNightMode() { setTweakOptions(STANDBY2_ID, mapOf("nightMode" to "room")) }
        val standBy2On get() = STANDBY2_ID in state.installedTweaks || state.standBy2
    }

    /** StandBy 2 as Folio ships it, under [id] at [version]. */
    private fun standBy2(id: String, version: String): Map<String, ByteArray> {
        val dir = File(root, "docs/sdk/source/packages/standby-2")
        val files = dir.listFiles()!!.filter { it.isFile }.associate { it.name to it.readBytes() }.toMutableMap()
        files["manifest.json"] = files.getValue("manifest.json").decodeToString()
            .replace(Regex("\"id\"\\s*:\\s*\"[^\"]+\""), "\"id\": \"$id\"")
            .replace(Regex("\"version\"\\s*:\\s*\"[^\"]+\""), "\"version\": \"$version\"").toByteArray()
        return files
    }

    private val dryRun = "dev.dryrun.standby-2"
    private val shipped = "com.mccal.folio.standby-2"

    private fun PackageInstaller.queue(vararg steps: PackageBatch.Step): PackageBatch.Outcome = PackageBatch(this).run(steps.toList())
    private fun PackageInstaller.get(id: String, version: String) =
        PackageBatch.Step.Install((stageBuiltIn(standBy2(id, version)) as PackageInstaller.StageResult.Ok).staged)

    private fun assertOff(launcher: Launcher, why: String) {
        assertFalse("$why: StandBy 2 is off", launcher.standBy2On)
        assertEquals("$why: its options are gone", null, launcher.state.tweakOptions[STANDBY2_ID])
    }

    @Test fun `install, two updates and a queued removal turn StandBy 2 off and drop its options`() {
        val launcher = Launcher()
        val installer = PackageInstaller(InstalledStore(MemoryStore()), MarketHost(launcher))
        assertTrue(installer.queue(installer.get(dryRun, "1.0.1")) is PackageBatch.Outcome.Finished)
        assertTrue(launcher.standBy2On)
        launcher.pickNightMode()
        assertTrue(installer.queue(installer.get(dryRun, "1.1.0")) is PackageBatch.Outcome.Finished)
        assertTrue(installer.queue(installer.get(dryRun, "1.1.2")) is PackageBatch.Outcome.Finished)
        assertTrue(launcher.standBy2On)

        val removed = installer.queue(PackageBatch.Step.Remove(dryRun, "StandBy 2")) as PackageBatch.Outcome.Finished
        assertOff(launcher, "removed after two updates")

        // Undo puts it back on with the person's night mode.
        assertTrue(PackageBatch(installer).undo(removed).isEmpty())
        assertTrue(launcher.standBy2On)
        assertEquals("room", launcher.state.tweakOptions[STANDBY2_ID]?.get("nightMode"))
    }

    @Test fun `the same with single installs and Remove`() {
        val launcher = Launcher()
        val installer = PackageInstaller(InstalledStore(MemoryStore()), MarketHost(launcher))
        for (v in listOf("1.0.1", "1.1.0", "1.1.2")) {
            assertTrue(installer.installBuiltIn(standBy2(dryRun, v)) is InstallResult.Installed)
            launcher.pickNightMode()
        }
        assertTrue(installer.remove(dryRun))
        assertOff(launcher, "removed after two updates")
    }

    // The QA phone had StandBy 2 from a second source as well. Two packages claiming one tweak: whichever goes first,
    // removing both must leave it off.
    @Test fun `two sources, the first removed before the second is updated and removed`() {
        val launcher = Launcher()
        val installer = PackageInstaller(InstalledStore(MemoryStore()), MarketHost(launcher))
        assertTrue(installer.installBuiltIn(standBy2(shipped, "1.0.1")) is InstallResult.Installed)
        assertTrue(installer.installBuiltIn(standBy2(dryRun, "1.0.1")) is InstallResult.Installed)
        launcher.pickNightMode()
        assertTrue(installer.queue(PackageBatch.Step.Remove(shipped, "StandBy 2")) is PackageBatch.Outcome.Finished)
        assertTrue("the second package still has it on", launcher.standBy2On)
        assertTrue(installer.queue(installer.get(dryRun, "1.1.0")) is PackageBatch.Outcome.Finished)
        assertTrue(installer.queue(installer.get(dryRun, "1.1.2")) is PackageBatch.Outcome.Finished)
        assertTrue(launcher.standBy2On)
        assertTrue(installer.queue(PackageBatch.Step.Remove(dryRun, "StandBy 2")) is PackageBatch.Outcome.Finished)
        assertOff(launcher, "both removed")
    }

    @Test fun `two sources, Undo of removing the first, then both removed`() {
        val launcher = Launcher()
        val installer = PackageInstaller(InstalledStore(MemoryStore()), MarketHost(launcher))
        assertTrue(installer.installBuiltIn(standBy2(shipped, "1.0.1")) is InstallResult.Installed)
        assertTrue(installer.installBuiltIn(standBy2(dryRun, "1.0.1")) is InstallResult.Installed)
        val removed = installer.queue(PackageBatch.Step.Remove(shipped, "StandBy 2")) as PackageBatch.Outcome.Finished
        assertTrue(PackageBatch(installer).undo(removed).isEmpty())
        assertTrue(launcher.standBy2On)
        assertTrue(installer.remove(dryRun))
        assertTrue("the first package is back and still has it on", launcher.standBy2On)
        assertTrue(installer.remove(shipped))
        assertOff(launcher, "both removed")
    }

    @Test fun `two sources, the second removed first`() {
        val launcher = Launcher()
        val installer = PackageInstaller(InstalledStore(MemoryStore()), MarketHost(launcher))
        assertTrue(installer.installBuiltIn(standBy2(shipped, "1.0.1")) is InstallResult.Installed)
        assertTrue(installer.installBuiltIn(standBy2(dryRun, "1.0.1")) is InstallResult.Installed)
        assertTrue(installer.remove(dryRun))
        assertTrue("the first package still has it on", launcher.standBy2On)
        assertTrue(installer.remove(shipped))
        assertOff(launcher, "both removed")
    }

    @Test fun `a person who had StandBy 2 before any package keeps it when the package goes`() {
        val launcher = Launcher(LauncherState(installedTweaks = setOf(STANDBY2_ID), standBy2 = true))
        launcher.pickNightMode()
        val installer = PackageInstaller(InstalledStore(MemoryStore()), MarketHost(launcher))
        for (v in listOf("1.0.1", "1.1.0", "1.1.2")) assertTrue(installer.installBuiltIn(standBy2(dryRun, v)) is InstallResult.Installed)
        assertTrue(installer.remove(dryRun))
        assertTrue(launcher.standBy2On)
        assertEquals("room", launcher.state.tweakOptions[STANDBY2_ID]?.get("nightMode"))
    }
}
