package com.mccal.folio

import com.mccal.folio.market.Capability
import com.mccal.folio.market.PackageAccess
import com.mccal.folio.market.TweakId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Root tools (0.7.1): the gate rule every root entry point asks, and the migration that keeps current root users working. */
class RootToolsTest {
    @Test fun `with the gate shut root runs as before, installed or not`() {
        assertTrue(RootTools.active(gateOpen = false, installed = false))
        assertTrue(RootTools.active(gateOpen = false, installed = true))
    }

    @Test fun `with the gate open root runs only while Root tools is installed`() {
        assertFalse(RootTools.active(gateOpen = true, installed = false))
        assertTrue(RootTools.active(gateOpen = true, installed = true))
    }

    @Test fun `any one of the three root features counts as in use`() {
        assertFalse(RootTools.inUse(useInFold = false, allowRootGrant = false, airPodsOnCard = false))
        assertTrue(RootTools.inUse(useInFold = true, allowRootGrant = false, airPodsOnCard = false))
        assertTrue(RootTools.inUse(useInFold = false, allowRootGrant = true, airPodsOnCard = false))
        assertTrue(RootTools.inUse(useInFold = false, allowRootGrant = false, airPodsOnCard = true))
    }

    @Test fun `someone using root gets Root tools, with everything else kept`() {
        val before = LauncherState(installedTweaks = setOf(DUET_ID, STANDBY2_ID), foldEffect = true, standBy2 = true,
            tweakOptions = mapOf("dockMagnify" to mapOf("amount" to "strong")))
        val after = before.withRootToolsMigrated(inUse = true)
        assertEquals(setOf(DUET_ID, STANDBY2_ID, ROOT_TOOLS_ID), after.installedTweaks)
        assertEquals(before.copy(installedTweaks = after.installedTweaks), after)
    }

    @Test fun `nobody using root gets nothing`() {
        val before = LauncherState(installedTweaks = setOf(DUET_ID))
        assertSame(before, before.withRootToolsMigrated(inUse = false))
    }

    @Test fun `the migration is idempotent, also through a save and a start`() {
        val once = LauncherState(installedTweaks = setOf(DUET_ID)).withRootToolsMigrated(inUse = true)
        assertSame(once, once.withRootToolsMigrated(inUse = true))
        val reloaded = decodeLauncherState(encodeLauncherState(once).toString(), legacyRaw = null).withRootToolsMigrated(inUse = true)
        assertEquals(once.installedTweaks, reloaded.installedTweaks)
    }

    @Test fun `a removed Root tools stays removed once its switches are off`() {
        // Removing it turns the three off (RootTools.turnOff), so the next start finds nothing in use.
        val removed = LauncherState(installedTweaks = setOf(DUET_ID))
        val reloaded = decodeLauncherState(encodeLauncherState(removed).toString(), legacyRaw = null).withRootToolsMigrated(inUse = false)
        assertFalse(ROOT_TOOLS_ID in reloaded.installedTweaks)
    }

    @Test fun `Root tools is wired from the Market to the Tweak Library behind its gate`() {
        assertEquals(TweakId.ROOT_TOOLS, TweakId.from(ROOT_TOOLS_ID))
        assertEquals(Capability.ROOT_TOOLS, TweakId.ROOT_TOOLS.capability)
        assertEquals(PackageAccess.STANDARD, Capability.ROOT_TOOLS.needs)
        assertEquals(Capability.ROOT_TOOLS, Capability.from("tweaks.rootTools"))
        assertTrue(Capability.ROOT_TOOLS in MarketHost.ALL)
        assertEquals(FeatureGate.ROOT_TOOLS, MarketHost.gateFor(Capability.ROOT_TOOLS))
        val feature = TweakFeatures.single { it.id == ROOT_TOOLS_ID }
        assertEquals(FeatureGate.ROOT_TOOLS, feature.gate)
        assertEquals("0.7.1", FeatureGate.ROOT_TOOLS.opensIn)
        // Installed is on: there is no switch apart from Get and Remove.
        assertFalse(feature.get(LauncherState(installedTweaks = emptySet())))
        assertTrue(feature.get(LauncherState(installedTweaks = setOf(ROOT_TOOLS_ID))))
    }
}
