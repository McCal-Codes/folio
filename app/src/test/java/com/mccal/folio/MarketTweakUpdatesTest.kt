package com.mccal.folio

import com.mccal.folio.market.DebVersion
import com.mccal.folio.market.InstallResult
import com.mccal.folio.market.InstalledStore
import com.mccal.folio.market.MemoryStore
import com.mccal.folio.market.PackageInstaller
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Any built-in tweak's settings can be updated from the Market, not only Duet's, and a tweak turned on in Settings counts as
 * installed there. Run on Folio's own packages, the way folio-tweaks would publish a new version of them.
 */
class MarketTweakUpdatesTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "CHANGELOG.md").exists() }

    /** The launcher's state, changed the way [LauncherModel] changes it for the calls a package makes. */
    private class Launcher(start: LauncherState = LauncherState()) : MarketLauncher {
        override var state = start
            private set
        override fun installTweak(feature: TweakFeature) { state = state.copy(installedTweaks = state.installedTweaks + feature.id) }
        override fun removeTweak(feature: TweakFeature) {
            state = state.copy(installedTweaks = state.installedTweaks - feature.id, featureScopes = state.featureScopes - feature.id,
                tweakOptions = state.tweakOptions - feature.id)
        }
        override fun setFeatureScope(id: String, screen: FolioScreen, value: ScopeValue) {
            state = state.copy(featureScopes = FeatureScopes.set(state.featureScopes, id, screen, value))
        }
        override fun setTweakOptions(id: String, options: Map<String, String>) {
            state = state.copy(tweakOptions = TweakOptions.replace(state.tweakOptions, id, options))
        }
        override fun applyTheme(theme: FolioTheme) = Unit
        override fun applyArtBackground(art: Artwork, bytes: ByteArray, sha256: String) = ""
        override fun restoreArtBackground(artId: String, snapshot: String) = Unit

        /** A backup's settings going on. */
        fun put(all: LauncherState) { state = all }

        /** What a tap in the tweak's own Settings page does. */
        fun pick(tweak: String, option: String, value: String) { state = state.copy(tweakOptions = TweakOptions.set(state.tweakOptions, tweak, option, value)) }
        fun read(option: String, tweak: String = STANDBY2_ID) = TweakOptions.value(state.tweakOptions, tweak, option)
    }

    private val launcher = Launcher()
    private val store = InstalledStore(MemoryStore())
    private val installer = PackageInstaller(store, MarketHost(launcher))
    private val standBy = "com.mccal.folio.standby-2"
    private val feature = TweakFeatures.first { it.id == STANDBY2_ID }

    /** One of Folio's own packages at [version], with [options] (the shipped ones set none). */
    private fun files(folder: String, version: String, options: String? = null): Map<String, ByteArray> {
        val out = File(root, "docs/sdk/source/packages/$folder").listFiles()!!.filter { it.isFile }.associate { it.name to it.readBytes() }.toMutableMap()
        out["manifest.json"] = out.getValue("manifest.json").decodeToString()
            .replace(Regex("\"version\"\\s*:\\s*\"[^\"]+\""), "\"version\": \"$version\"").toByteArray()
        if (options != null) out["tweaks.json"] = out.getValue("tweaks.json").decodeToString()
            .replace("\"enabled\": true,", "\"enabled\": true, \"options\": $options,").toByteArray()
        return out
    }

    private fun install(folder: String, version: String, options: String? = null): InstallResult.Installed {
        val result = installer.installBuiltIn(files(folder, version, options))
        assertTrue("$result", result is InstallResult.Installed)
        return result as InstallResult.Installed
    }

    private val shipped by lazy {
        listOf("standby-2", "harborline", "palette").associate { folder ->
            val all = files(folder, "9.0.0")
            org.json.JSONObject(all.getValue("manifest.json").decodeToString()).getString("id") to all
        }
    }

    @Test fun `an update changes a setting left alone and keeps one the person chose`() {
        install("standby-2", "9.0.0")
        launcher.pick(STANDBY2_ID, "clock", "neon")

        install("standby-2", "9.1.0", """{"clock": "flip", "upNext": false, "tent.clock": "bold"}""")

        assertEquals("the person's clock", "neon", launcher.read("clock"))
        assertEquals("off", launcher.read("upNext"))
        assertEquals("bold", launcher.state.tweakOptions.getValue(STANDBY2_ID)["tent.clock"])
    }

    @Test fun `the next update moves on from the last one, and a dropped setting goes back`() {
        install("standby-2", "9.0.0", """{"clock": "flip", "player": "compact"}""")
        install("standby-2", "9.1.0", """{"clock": "stack"}""")
        assertEquals("stack", launcher.read("clock"))
        assertEquals("as Folio has it", "card", launcher.read("player"))

        launcher.pick(STANDBY2_ID, "clock", "thin")
        install("standby-2", "9.2.0", """{"clock": "words"}""")
        assertEquals("picking Folio's own clock is a choice too", "thin", launcher.read("clock"))
    }

    @Test fun `Undo of an update and Remove put the settings back`() {
        install("harborline", "9.0.0")
        val update = install("harborline", "9.1.0", """{"amount": "strong", "tick": false}""")
        assertEquals("strong", launcher.read("amount", "dockMagnify"))
        assertTrue(installer.undo(update))
        assertEquals("standard", launcher.read("amount", "dockMagnify"))
        assertEquals("on", launcher.read("tick", "dockMagnify"))

        install("harborline", "9.1.0", """{"amount": "strong"}""")
        assertTrue(installer.remove(update.installed.id))
        assertEquals(emptyMap<String, Map<String, String>>(), launcher.state.tweakOptions)
    }

    @Test fun `a setting or value this Folio doesn't have is skipped`() {
        install("standby-2", "9.0.0", """{"clock": "hologram", "sparkle": "on", "upNext": false}""")
        assertEquals(mapOf(STANDBY2_ID to mapOf("upNext" to "off")), launcher.state.tweakOptions)
    }

    @Test fun `a tweak turned on in Settings is listed, updates, and keeps its settings`() {
        launcher.installTweak(feature)
        launcher.pick(STANDBY2_ID, "clock", "nixie")
        val before = launcher.state

        assertTrue("it would be written down", installer.followHome(shipped, write = false))
        assertNull("looking writes nothing", store.find(standBy))
        assertTrue(installer.followHome(shipped))
        assertEquals("Home is left alone", before, launcher.state)
        assertEquals(listOf(standBy), store.installed().map { it.id })
        assertEquals(DebVersion.parse("9.0.0"), store.find(standBy)!!.version)
        assertFalse("once is enough", installer.followHome(shipped))

        install("standby-2", "9.1.0", """{"clock": "flip", "nightColor": "amber"}""")
        assertEquals("nixie", launcher.read("clock"))
        assertEquals("amber", launcher.read("nightColor"))
        assertTrue(installer.remove(standBy))
        assertFalse("Remove does what Remove in Settings does", STANDBY2_ID in launcher.state.installedTweaks)
    }

    @Test fun `one taken off in Settings leaves the list, and one from the Market stays`() {
        install("palette", "9.0.0")
        launcher.installTweak(feature)
        installer.followHome(shipped)
        assertEquals(2, store.installed().size)

        launcher.removeTweak(feature)
        launcher.removeTweak(TweakFeatures.first { it.id == "tintNotifications" })
        assertTrue(installer.followHome(shipped))
        assertNull(store.find(standBy))
        assertEquals("its page still offers to add the tweak back", 1, store.installed().size)
    }

    // A restore puts the person's settings on first, then the packages. The package's own must not go over them.
    @Test fun `restoring a backup keeps the settings it brought, and Remove still takes the tweak off`() {
        install("standby-2", "9.0.0", """{"clock": "flip", "player": "compact"}""")
        launcher.pick(STANDBY2_ID, "clock", "neon")
        val backup = store.export()
        val then = launcher.state

        val restored = installer.restoreBackup(backup, "off") { launcher.put(then) }!!

        assertEquals(listOf(standBy), restored.on.map { it.id })
        assertEquals(then, launcher.state)
        assertTrue(installer.remove(standBy))
        assertFalse(STANDBY2_ID in launcher.state.installedTweaks)
    }

    @Test fun `a backup without settings leaves a tweak turned on in Settings as it is`() {
        val backup = store.export()
        launcher.installTweak(feature)
        launcher.pick(STANDBY2_ID, "clock", "nixie")
        installer.followHome(shipped)
        val before = launcher.state
        installer.restoreBackup(backup, "off") {}
        assertEquals(before, launcher.state)
    }

    // The table authors read. A setting added to a tweak's page without a line here would be one nobody knows to send.
    @Test fun `the SDK page lists every setting and value a package can set`() {
        val page = File(root, "docs/sdk/format-v1.md").readText().substringAfter("The other tweaks (Folio 0.7.0 beta 10)").substringBefore("```json")
        val missing = TweakFeatures.filter { it.id != DUET_ID }.flatMap { tweak ->
            TweakOptions.of(tweak.id).flatMap { option -> listOf(option.id) + ((option as? TweakOption.Choice)?.choices?.map { it.first }.orEmpty()) }
                .ifEmpty { return@flatMap emptyList() } + tweak.id
        }.distinct().filter { "`$it`" !in page }
        assertEquals("not in docs/sdk/format-v1.md", emptyList<String>(), missing)
    }
}
