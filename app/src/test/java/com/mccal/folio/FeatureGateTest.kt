package com.mccal.folio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The cost of holding a feature behind a gate instead of a branch is that a gate is a branch you have to remember to
 * open (docs/adr/0007-release-trains.md). This is the part that remembers for you: when the release a gate was meant
 * to open in arrives, the build fails until someone either opens it or says out loud that it is waiting longer.
 */
class FeatureGateTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "CHANGELOG.md").exists() }

    private val buildFile = File(root, "app/build.gradle.kts").readText()

    private val version = Regex("""^val folioVersion = "([^"]+)"""", RegexOption.MULTILINE).find(buildFile)!!.groupValues[1]

    /** The release candidate's mark beside the version (REL-49). */
    private val releaseCandidate = Regex("""^val folioReleaseCandidate = (true|false)$""", RegexOption.MULTILINE)
        .find(buildFile)!!.groupValues[1].toBoolean()

    @Test fun `no gate is still shut in the release it was meant to open in`() {
        for (gate in FeatureGate.closed()) {
            assertTrue(
                "The '${gate.key}' gate was meant to open in ${gate.opensIn} and this build is $version. " +
                    "Open it where FeatureGate says it is decided, give the feature a changelog line, or move " +
                    "opensIn further out and say why in the same pull request.",
                SoftwareUpdate.isNewer(gate.opensIn, version),
            )
        }
    }

    @Test fun `a release candidate has every gate for its release open`() {
        // On 25 Dec 2026 Weather was found shut by the 0.7.0 bump itself, too late to try it (0.7.0 retrospective, L2).
        if (!releaseCandidate) return
        val release = version.substringBefore('-')
        assertTrue("This build is $version, a stable, and still marked as a release candidate. Set folioReleaseCandidate " +
            "back to false in the stable's bump (REL-49).", version.contains('-'))
        val shut = FeatureGate.closed().filter { it.opensIn == release }.map { it.key }
        assertEquals(
            "This build is $version, the release candidate for $release, so the stable ships this app unchanged (REL-4b). " +
                "Open these gates now, or move opensIn further out and say why in the same pull request.",
            emptyList<String>(), shut,
        )
    }

    @Test fun `every gate says when it was shut and where it is going`() {
        assertEquals("gate keys have to be unique", FeatureGate.entries.size, FeatureGate.entries.map { it.key }.toSet().size)
        for (gate in FeatureGate.entries) {
            assertTrue("${gate.key}: closedSince should be YYYY-MM-DD, was '${gate.closedSince}'",
                Regex("""^\d{4}-\d{2}-\d{2}$""").matches(gate.closedSince))
            assertTrue("${gate.key}: opensIn should be a version, was '${gate.opensIn}'",
                Regex("""^\d+\.\d+\.\d+$""").matches(gate.opensIn))
            assertTrue("${gate.key}: opensIn ${gate.opensIn} should be a release Folio has not passed",
                gate.open || SoftwareUpdate.isNewer(gate.opensIn, version))
        }
    }

    @Test fun `Simple Mode is a preview held until Simple Mode v1`() {
        val gate = FeatureGate.SIMPLE_MODE
        assertEquals("simpleMode", gate.key)
        assertEquals("0.7.2", gate.opensIn)
        assertTrue("shut for everyone but Folio Dev and beta supporters", !gate.open)
    }

    @Test fun `the Advanced island opens one release after Adjust island on its own gate`() {
        assertEquals("0.7.0", FeatureGate.ISLAND_ADVANCED.opensIn)
        assertEquals("0.6.9", FeatureGate.ISLAND_ADJUST.opensIn)
        assertTrue("it is a gate of its own, not Adjust island's", FeatureGate.ISLAND_ADVANCED != FeatureGate.ISLAND_ADJUST)
    }

    @Test fun `Private While Recording is held back for a later release on a gate of its own`() {
        assertEquals("0.7.0", FeatureGate.PRIVATE_RECORDING.opensIn)
        assertTrue("it is not Adjust island's or the island style's gate",
            FeatureGate.PRIVATE_RECORDING != FeatureGate.ISLAND_ADJUST && FeatureGate.PRIVATE_RECORDING != FeatureGate.ISLAND_ADVANCED)
    }

    @Test fun `the Control Center editor opens with the 0_7_0 release on a gate of its own`() {
        assertEquals("0.7.0", FeatureGate.CC_EDITOR.opensIn)
        assertTrue(FeatureGate.CC_EDITOR != FeatureGate.CC_REORDER)
    }

    @Test fun `the two-pane Control Center editor opens with 0_7_0 on a gate of its own`() {
        assertEquals("0.7.0", FeatureGate.CC_TWO_PANE.opensIn)
        assertTrue(FeatureGate.CC_TWO_PANE != FeatureGate.CC_EDITOR)
    }

    @Test fun `moving controls in Control Center opens with this release on a gate of its own`() {
        assertEquals("0.6.9", FeatureGate.CC_REORDER.opensIn)
        assertTrue("it is not the deeper Control Center settings' gate", FeatureGate.CC_REORDER != FeatureGate.CC_PAGES_DEDUPE)
    }

    @Test fun `the switch between the panels opens with this release on a gate of its own`() {
        assertEquals("0.6.9", FeatureGate.PANEL_SWITCH.opensIn)
        assertTrue("it is not the reorder gate", FeatureGate.PANEL_SWITCH != FeatureGate.CC_REORDER)
    }

    @Test fun `the full-screen wallpaper preview opens with this release on a gate of its own`() {
        assertEquals("0.6.9", FeatureGate.WALLPAPER_PREVIEW.opensIn)
        assertTrue("it is not the panel switch gate", FeatureGate.WALLPAPER_PREVIEW != FeatureGate.PANEL_SWITCH)
    }

    @Test fun `the Crackgate joke opens with this release on a gate of its own`() {
        assertEquals("0.6.9", FeatureGate.CRACKGATE.opensIn)
        assertTrue("it is not the reorder gate", FeatureGate.CRACKGATE != FeatureGate.CC_REORDER)
    }

    @Test fun `StandBy 2 belongs to 0_7_0 on a gate of its own`() {
        assertEquals("0.7.0", FeatureGate.STANDBY_2.opensIn)
        assertTrue("it is not StandBy's charger gate", FeatureGate.STANDBY_2 != FeatureGate.STANDBY_CHARGING)
    }

    @Test fun `every 0_7_0 gate is open from beta 10, the release candidate`() {
        // StandBy 2 and the App Library revamp opened in beta 8; the rest and the Market in beta 10 (McCal, 14 Dec 2026).
        // Weather was meant for 0.7.0 and moved to 0.7.1 in the 0.7.0 bump, still waiting for the owner to try it.
        val release = FeatureGate.entries.filter { it.opensIn == "0.7.0" }
        assertTrue("the Market is among them", FeatureGate.MARKET in release)
        assertEquals("every 0.7.0 gate is open", emptyList<FeatureGate>(), release.filter { !it.open })
        assertEquals("Weather waits for 0.7.1", "0.7.1", FeatureGate.WEATHER_WIDGET.opensIn)
        assertTrue("later releases still wait", FeatureGate.entries.filter { SoftwareUpdate.isNewer(it.opensIn, "0.7.0") }.none { it.open })
    }

    @Test fun `the Market is the gate it used to be`() {
        // The behaviour this replaced: released, or a .dev build, or a supporter code with the beta scope.
        val market = FeatureGate.MARKET
        assertEquals("the gate reads MarketFeature for whether it has shipped", com.mccal.folio.market.MarketFeature.RELEASED, market.open)
        assertTrue("Folio Dev sees it", com.mccal.folio.market.MarketFeature.isDevBuild("com.mccal.folio.dev"))
        assertTrue("a plain build does not, on its own", !com.mccal.folio.market.MarketFeature.isDevBuild("com.mccal.folio"))
    }

    @Test fun `a gate opens for everyone once shipped, for Folio Dev always, and for a supporter unless it is Folio Dev only`() {
        val yes = { true }; val no = { false }
        assertTrue("shipped", FeatureGate.opensFor(open = true, devBuild = false, devOnly = false, supporter = no))
        assertTrue("shipped wins over Folio Dev only", FeatureGate.opensFor(open = true, devBuild = false, devOnly = true, supporter = no))
        assertTrue("Folio Dev", FeatureGate.opensFor(open = false, devBuild = true, devOnly = true, supporter = no))
        assertTrue("a supporter", FeatureGate.opensFor(open = false, devBuild = false, devOnly = false, supporter = yes))
        assertFalse("a supporter, Folio Dev only", FeatureGate.opensFor(open = false, devBuild = false, devOnly = true, supporter = yes))
        assertFalse("nobody", FeatureGate.opensFor(open = false, devBuild = false, devOnly = false, supporter = no))
    }

    @Test fun `only the Weather widget is held to Folio Dev today, and Dual-screen fold is still not open to everyone`() {
        // Dual-screen fold was Folio Dev only on 1 Dec 2026; with Home moved to the cover first, supporters on the beta may turn it on.
        // Weather is free and open source: Folio Dev only until the owner has tried it, then opened to everyone with OPEN_WEATHER.
        assertEquals(listOf(FeatureGate.WEATHER_WIDGET), FeatureGate.entries.filter { it.devOnly })
        assertFalse(FeatureGate.DUAL_SCREEN_FOLD.open)
    }
}
