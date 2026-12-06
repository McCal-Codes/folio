package com.mccal.folio

import com.mccal.folio.market.InstallResult
import com.mccal.folio.market.InstalledStore
import com.mccal.folio.market.MemoryStore
import com.mccal.folio.market.PackageChange
import com.mccal.folio.market.PackageInstaller
import com.mccal.folio.market.TweakBundle
import com.mccal.folio.market.TweakId
import com.mccal.folio.market.TweakSetting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * An update keeps what the person chose (tracker bugs A1 and A2, found by reading code on 4 Dec 2026). With the
 * first-party source on by default, every merge to Folio's tweaks source reaches every phone, so these are the net.
 */
class MarketUpdateKeepsChoicesTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "CHANGELOG.md").exists() }

    /** The launcher's state, changed the way [LauncherModel] changes it for the calls a package makes. */
    private class Launcher(start: LauncherState) : MarketLauncher {
        override var state = start
            private set
        override fun installTweak(feature: TweakFeature) { state = state.copy(installedTweaks = state.installedTweaks + feature.id) }
        override fun removeTweak(feature: TweakFeature) { state = state.copy(installedTweaks = state.installedTweaks - feature.id) }
        override fun setFeatureScope(id: String, screen: FolioScreen, value: ScopeValue) {
            state = state.copy(featureScopes = FeatureScopes.set(state.featureScopes, id, screen, value))
        }
        override fun applyTheme(theme: FolioTheme) = Unit
        override fun applyArtBackground(art: Artwork, bytes: ByteArray, sha256: String) = ""
        override fun restoreArtBackground(artId: String, snapshot: String) = Unit
        override fun setDuet(options: com.mccal.folio.duet.DuetOptions, intensity: Float) { state = state.copy(duet = options, foldIntensity = intensity) }
        // As LauncherModel.addPackagedEffect / removePackagedEffect.
        override fun addPageEffect(effect: PackagedPageEffect) { state = state.copy(packagedEffects = state.packagedEffects.filterNot { it.id == effect.id } + effect) }
        override fun removePageEffect(id: String) { state = state.withoutPackagedEffect(id) }
        fun choose(id: String) { state = state.withPackagedEffect(id) }
        // As LauncherModel.setPackagedEffect.
        override fun choosePageEffect(id: String) = choose(id)
    }

    /** The Tilt example at [version], with its lean changed so the update really is different. */
    private fun tilt(version: String, lean: String? = null): ByteArray {
        val dir = File(root, "docs/sdk/examples/page-effect-tilt")
        val manifest = File(dir, "manifest.json").readText().replace("\"version\": \"1.0.0\"", "\"version\": \"$version\"")
        var effect = File(dir, "effect.json").readText()
        if (lean != null) effect = effect.replace(Regex("\"maxRotation\"\\s*:\\s*[0-9.]+"), "\"maxRotation\": $lean")
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, text) in listOf("manifest.json" to manifest, "effect.json" to effect)) {
                zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()); zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    // A1: an update put the old effect back (removePageEffect, which also clears the choice) and added the new one
    // without choosing it, so Home quietly went back to Flipbook's built-in effect.
    @Test fun `A1 updating the page effect the person chose keeps it chosen`() {
        val launcher = Launcher(LauncherState(installedTweaks = setOf("pageEffects")).withPageEffect(PageEffect.CUBE))
        val installer = PackageInstaller(InstalledStore(MemoryStore()), MarketHost(launcher))
        val first = installer.install(tilt("1.0.0"))
        assertTrue("$first", first is InstallResult.Installed)
        launcher.choose("com.mccal.folio.effect.tilt")
        assertEquals("com.mccal.folio.effect.tilt", launcher.state.activePackagedEffect?.id)

        val update = installer.install(tilt("1.0.1", lean = "20"))
        assertTrue("$update", update is InstallResult.Installed)
        assertEquals("still the one Home draws", "com.mccal.folio.effect.tilt", launcher.state.activePackagedEffect?.id)
        assertEquals("with the new version's numbers", 1, launcher.state.packagedEffects.size)

        // Undo goes back to 1.0.0, still chosen; Remove takes it away and the choice with it.
        assertTrue(installer.undo(update as InstallResult.Installed))
        assertEquals("com.mccal.folio.effect.tilt", launcher.state.activePackagedEffect?.id)
        assertTrue(installer.remove("com.mccal.folio.effect.tilt"))
        assertEquals(null, launcher.state.activePackagedEffect)
    }

    @Test fun `A1 an effect update that wasn't chosen stays unchosen`() {
        val launcher = Launcher(LauncherState(installedTweaks = setOf("pageEffects")).withPageEffect(PageEffect.CUBE))
        val installer = PackageInstaller(InstalledStore(MemoryStore()), MarketHost(launcher))
        installer.install(tilt("1.0.0"))
        installer.install(tilt("1.0.1", lean = "20"))
        assertEquals(null, launcher.state.activePackagedEffect)
        assertEquals(PageEffect.CUBE, launcher.state.pageEffect)
    }

    private fun duet(vararg options: Pair<String, Any>) =
        PackageChange.Tweaks(TweakBundle(listOf(TweakSetting(TweakId.DUET, true, options = options.toMap()))))

    // A2: a preset update that names a Duet setting the old version didn't set took the new value over the person's.
    @Test fun `A2 a Duet update that newly names a setting the person changed keeps theirs`() {
        val launcher = Launcher(LauncherState(installedTweaks = setOf(DUET_ID)))
        val host = MarketHost(launcher)
        val first = duet("style" to "deep")
        val before = host.apply(first)
        // The person changes frost, which version 1 never set.
        launcher.setDuet(launcher.state.duet.copy(frost = .4f), launcher.state.foldIntensity)

        host.updateInPlace(first, before, duet("style" to "deep", "frost" to 1.3))

        assertEquals("the person's frost stays", .4f, launcher.state.duet.frost, 1e-4f)
    }

    @Test fun `A2 a setting the person never touched takes the update's new value`() {
        val launcher = Launcher(LauncherState(installedTweaks = setOf(DUET_ID)))
        val host = MarketHost(launcher)
        val first = duet("style" to "deep")
        val before = host.apply(first)

        host.updateInPlace(first, before, duet("style" to "deep", "frost" to 1.3))

        assertEquals(1.3f, launcher.state.duet.frost, 1e-4f)
    }

    /** The bundled Duet at [version], setting [options] (the shipped one sets none), as folio-tweaks publishes it. */
    private fun duetPackage(version: String, options: String? = null): Map<String, ByteArray> {
        val dir = File(root, "docs/sdk/source/packages/duet")
        val files = dir.listFiles()!!.filter { it.isFile }.associate { it.name to it.readBytes() }.toMutableMap()
        files["manifest.json"] = files.getValue("manifest.json").decodeToString()
            .replace(Regex("\"version\"\\s*:\\s*\"[^\"]+\""), "\"version\": \"$version\"").toByteArray()
        if (options != null) files["tweaks.json"] = files.getValue("tweaks.json").decodeToString()
            .replace("\"enabled\": true,", "\"enabled\": true, \"options\": $options,").toByteArray()
        return files
    }

    // WS-A's beta 8 update proof (folio-tweaks docs/beta8-update-proof.md): the person picks a style, leaves frost alone.
    @Test fun `A2 the beta 8 proof - a chosen style survives two preset updates, frost follows, Undo puts frost back`() {
        val launcher = Launcher(LauncherState())
        val installer = PackageInstaller(InstalledStore(MemoryStore()), MarketHost(launcher))
        assertTrue(installer.installBuiltIn(duetPackage("1.0.1")) is InstallResult.Installed)
        launcher.setDuet(launcher.state.duet.copy(style = "classic"), launcher.state.foldIntensity)

        val second = installer.installBuiltIn(duetPackage("1.1.0", """{"style": "deep", "frost": 1.6}"""))
        assertTrue("$second", second is InstallResult.Installed)
        assertEquals("classic", launcher.state.duet.style)
        assertEquals(1.6f, launcher.state.duet.frost, 1e-4f)

        assertTrue(installer.undo(second as InstallResult.Installed))
        assertEquals("classic", launcher.state.duet.style)
        assertEquals("Undo puts back what they had before 1.1.0", 1f, launcher.state.duet.frost, 1e-4f)

        assertTrue(installer.installBuiltIn(duetPackage("1.1.0", """{"style": "deep", "frost": 1.6}""")) is InstallResult.Installed)
        assertTrue(installer.installBuiltIn(duetPackage("1.2.0", """{"style": "subtle", "frost": 0.5}""")) is InstallResult.Installed)
        assertEquals("classic", launcher.state.duet.style)
        assertEquals(.5f, launcher.state.duet.frost, 1e-4f)
    }

    // Undo of Remove: removing clears a chosen effect and puts tweaks back as they were before the package, and
    // putting the package on again gave only its own settings, so Undo was not "as it was".
    @Test fun `Undo of removing the page effect the person chose makes it the chosen one again`() {
        val launcher = Launcher(LauncherState(installedTweaks = setOf("pageEffects")).withPageEffect(PageEffect.CUBE))
        val installer = PackageInstaller(InstalledStore(MemoryStore()), MarketHost(launcher))
        assertTrue(installer.install(tilt("1.0.0")) is InstallResult.Installed)
        launcher.choose("com.mccal.folio.effect.tilt")

        val removed = installer.removeKeeping("com.mccal.folio.effect.tilt")!!
        assertEquals("gone, and the choice with it", null, launcher.state.activePackagedEffect)

        assertTrue(installer.restoreRemoved(removed))
        assertEquals("com.mccal.folio.effect.tilt", launcher.state.activePackagedEffect?.id)
    }

    @Test fun `Undo of removing a page effect that wasn't chosen leaves the person's own choice`() {
        val launcher = Launcher(LauncherState(installedTweaks = setOf("pageEffects")).withPageEffect(PageEffect.CUBE))
        val installer = PackageInstaller(InstalledStore(MemoryStore()), MarketHost(launcher))
        assertTrue(installer.install(tilt("1.0.0")) is InstallResult.Installed)

        val removed = installer.removeKeeping("com.mccal.folio.effect.tilt")!!
        assertTrue(installer.restoreRemoved(removed))

        assertEquals(null, launcher.state.activePackagedEffect)
        assertEquals(PageEffect.CUBE, launcher.state.pageEffect)
        assertEquals("the effect is back on the phone", 1, launcher.state.packagedEffects.size)
    }

    @Test fun `Undo of removing Duet keeps the style the person picked over the package's`() {
        val launcher = Launcher(LauncherState())
        val store = InstalledStore(MemoryStore())
        val installer = PackageInstaller(store, MarketHost(launcher))
        assertTrue(installer.installBuiltIn(duetPackage("1.1.0", """{"style": "deep", "frost": 1.6}""")) is InstallResult.Installed)
        launcher.setDuet(launcher.state.duet.copy(style = "classic"), launcher.state.foldIntensity)
        val id = store.installed().single().id

        val removed = installer.removeKeeping(id)!!
        assertTrue(installer.restoreRemoved(removed))

        assertEquals("classic", launcher.state.duet.style)
        assertEquals("what the package set and they left alone", 1.6f, launcher.state.duet.frost, 1e-4f)
    }
}
