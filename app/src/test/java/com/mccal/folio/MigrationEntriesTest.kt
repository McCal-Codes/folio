package com.mccal.folio

import com.mccal.folio.market.BuiltInSource
import com.mccal.folio.market.Capability
import com.mccal.folio.market.InstallResult
import com.mccal.folio.market.InstalledStore
import com.mccal.folio.market.MemoryStore
import com.mccal.folio.market.PackageInstaller
import com.mccal.folio.market.PackageArchive
import com.mccal.folio.market.PackageKind
import com.mccal.folio.market.Section
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The eight tweaks that moved from Settings into the Market as packages (Cabinet, Harborline, Roll Call, Palette,
 * Afterglow, Flipbook, Duet, StandBy 2). Each is two things at once: a package built into the APK, and a Tweak Library
 * entry whose "installed" mark lives in the saved settings. An upgrade must keep what the person chose for each one:
 * whether it is on, its per-screen overrides and options, and above all a removal.
 */
class MigrationEntriesTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "CHANGELOG.md").exists() }
    private val sourceDir = File(root, "docs/sdk/source")
    private val bundled = BuiltInSource(
        read = { path -> File(sourceDir, path.removePrefix(BuiltInSource.ROOT + "/")).takeIf { it.isFile }?.readBytes() },
        list = { path -> File(sourceDir, path.removePrefix(BuiltInSource.ROOT + "/")).list()?.sorted().orEmpty() },
    )

    /** Package id to the Tweak Library entry it turns on. */
    private val eight = linkedMapOf(
        "com.mccal.folio.cabinet" to "appPanels",
        "com.mccal.folio.harborline" to "dockMagnify",
        "com.mccal.folio.roll-call" to "notificationAppRow",
        "com.mccal.folio.palette" to "tintNotifications",
        "com.mccal.folio.colored-albums" to "tintMedia", // Afterglow
        "com.mccal.folio.flipbook" to "pageEffects",
        "com.mccal.folio.duet" to DUET_ID,
        "com.mccal.folio.standby-2" to STANDBY2_ID,
    )

    /** Turns one tweak's main switch on, the worst case for a removal: the switch was left on when it was taken out. */
    private fun LauncherState.switchedOn(id: String): LauncherState = when (id) {
        "appPanels" -> copy(appPanels = true)
        "dockMagnify" -> copy(dockMagnify = true)
        "notificationAppRow" -> copy(notificationAppRow = true)
        "tintNotifications" -> copy(tintNotifications = true)
        "tintMedia" -> copy(tintMedia = true)
        "pageEffects" -> withPageEffect(PageEffect.CUBE)
        DUET_ID -> copy(foldEffect = true)
        STANDBY2_ID -> copy(standBy2 = true)
        else -> error("not one of the eight: $id")
    }

    private fun roundTrip(state: LauncherState) = decodeLauncherState(encodeLauncherState(state).toString(), legacyRaw = null)

    @Test fun `every bundled tweak package is one of the eight entries, and every entry has its package`() {
        val index = requireNotNull(bundled.index())
        val tweaks = index.packages.filter { it.manifest?.section == Section.TWEAKS }.map { it.id }.toSet()
        assertEquals(eight.keys, tweaks)
        // Root tools (0.7.1) is in the Tweak Library before its package is bundled: that waits on its artwork in folio-tweaks.
        assertEquals("the Tweak Library has exactly these eight, and Root tools", eight.values.toSet() + ROOT_TOOLS_ID, TweakFeatures.map { it.id }.toSet())
        for ((packageId, tweakId) in eight) {
            val files = requireNotNull(bundled.filesFor(packageId)) { "$packageId isn't bundled" }
            val manifest = JSONObject(files.getValue(PackageArchive.MANIFEST).decodeToString())
            assertTrue("$packageId is a tweak bundle", PackageKind.TWEAK_BUNDLE.id in manifest.getJSONArray("kind").let { a -> (0 until a.length()).map(a::getString) })
            val bundle = JSONObject(files.getValue("tweaks.json").decodeToString()).getJSONArray("tweaks")
            assertEquals("$packageId turns on one tweak", 1, bundle.length())
            assertEquals(packageId, tweakId, bundle.getJSONObject(0).getString("id"))
        }
    }

    // Reported separately on purpose: all eight are in the APK, but a fresh install turns on only the one that was
    // built in and on before it became a tweak.
    @Test fun `a fresh install has all eight bundled and only Duet on by default`() {
        val fresh = decodeLauncherState("{}", legacyRaw = null)
        assertEquals(eight.size, eight.keys.count { bundled.filesFor(it) != null })
        assertEquals(setOf(DUET_ID), fresh.installedTweaks)
    }

    @Test fun `a tweak the person removed stays removed through a save and an upgrade, for each of the eight`() {
        for (removed in eight.values) {
            var state = LauncherState(installedTweaks = eight.values.toSet() - removed).switchedOn(removed)
            // Twice, as two upgrades in a row would read it.
            state = roundTrip(roundTrip(state))
            assertFalse("$removed came back", removed in state.installedTweaks)
            assertEquals("the other seven stay", eight.values.toSet() - removed, state.installedTweaks)
        }
    }

    @Test fun `with every tweak removed, nothing comes back on its own`() {
        val state = roundTrip(eight.values.fold(LauncherState(installedTweaks = emptySet())) { s, id -> s.switchedOn(id) })
        assertTrue("${state.installedTweaks}", state.installedTweaks.isEmpty())
    }

    @Test fun `switches, per-screen overrides and options survive a save and an upgrade`() {
        val scopes = FeatureScopes.set(
            FeatureScopes.set(emptyMap(), "appPanels", FolioScreen.COVER, ScopeValue.OFF),
            "tintMedia", FolioScreen.INNER, ScopeValue.ON,
        )
        val start = LauncherState(
            installedTweaks = eight.values.toSet(),
            // Installed but switched off: off is a choice, not a removal.
            appPanels = false, dockMagnify = true, notificationAppRow = false, tintNotifications = true, tintMedia = false,
            foldEffect = false, standBy2 = true,
            featureScopes = scopes,
            tweakOptions = mapOf("dockMagnify" to mapOf("amount" to "strong")),
        )
        val back = roundTrip(start)
        assertEquals(start.installedTweaks, back.installedTweaks)
        assertEquals(scopes, back.featureScopes)
        assertEquals(start.tweakOptions, back.tweakOptions)
        for (feature in TweakFeatures) assertEquals(feature.id, feature.get(start), feature.get(back))
    }

    /** Changes only what a tweak package asks of the launcher. */
    private class Launcher : MarketLauncher {
        override var state = LauncherState(installedTweaks = emptySet())
            private set
        override fun installTweak(feature: TweakFeature) { state = state.copy(installedTweaks = state.installedTweaks + feature.id) }
        override fun removeTweak(feature: TweakFeature) { state = state.copy(installedTweaks = state.installedTweaks - feature.id) }
        override fun setFeatureScope(id: String, screen: FolioScreen, value: ScopeValue) = Unit
        override fun applyTheme(theme: FolioTheme) = Unit
        override fun applyArtBackground(art: Artwork, bytes: ByteArray, sha256: String) = ""
        override fun restoreArtBackground(artId: String, snapshot: String) = Unit
    }

    /** Installs each of the eight on a fresh phone whose gates are [open], and says what each came to. */
    private fun installAll(open: (FeatureGate) -> Boolean): Map<String, InstallResult> {
        val launcher = Launcher()
        val installer = PackageInstaller(InstalledStore(MemoryStore()), MarketHost(launcher, open))
        return eight.keys.associateWith { installer.installBuiltIn(requireNotNull(bundled.filesFor(it))) }
    }

    // Written against the gates' state, not today's values: StandBy 2 opened in beta 8 on its own, and the
    // Market itself (MarketFeature.RELEASED) in beta 10. Both sides must hold.
    @Test fun `with every gate open, all eight install`() {
        val results = installAll { true }
        for ((id, result) in results) assertTrue("$id: $result", result is InstallResult.Installed)
    }

    @Test fun `with StandBy 2's gate shut, StandBy 2 is refused as needing a newer Folio and the other seven install`() {
        val results = installAll { gate -> gate != FeatureGate.STANDBY_2 }
        assertEquals(InstallResult.NeedsNewerFolio(listOf(Capability.STANDBY_2.id)), results.getValue("com.mccal.folio.standby-2"))
        for ((id, result) in results - "com.mccal.folio.standby-2") assertTrue("$id: $result", result is InstallResult.Installed)
    }

    @Test fun `the gates as this build has them decide, the same way`() {
        val results = installAll { it.open }
        val standBy = results.getValue("com.mccal.folio.standby-2")
        if (FeatureGate.STANDBY_2.open) assertTrue("$standBy", standBy is InstallResult.Installed)
        else assertTrue("$standBy", standBy is InstallResult.NeedsNewerFolio)
        assertTrue(results.getValue("com.mccal.folio.flipbook").let { (it is InstallResult.Installed) == FeatureGate.PAGE_EFFECTS.open })
    }
}
