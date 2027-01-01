package com.mccal.folio

import com.mccal.folio.market.PackageChange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A page effect from a package lands in the picker's list clamped, survives a restart, and leaves on restore. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PackagedPageEffectTest {
    @Test fun `a package's numbers are clamped when the effect is recorded`() {
        val effect = PackagedPageEffect.of("dev.example.wild", "Wild", 400f, "center", 2f, .2f)
        assertEquals(PageEffectSpec.MAX_ROTATION, effect.spec.maxRotation, 0f)
        assertEquals(PageEffectSpec.MAX_SHRINK, effect.spec.shrink, 0f)
        assertEquals(PageEffectSpec.MIN_CAMERA, effect.spec.cameraWidths, 0f)
        assertEquals(PageEffectSpec.Pivot.CENTER, effect.spec.pivot)
    }

    @Test fun `a recorded effect survives a save and a load`() {
        val tilt = PackagedPageEffect.of("com.mccal.folio.effect.tilt", "Tilt", 18f, "center", .08f, 3.5f)
        assertEquals(tilt, PackagedPageEffect.from(tilt.toJson()))
        assertEquals(null, PackagedPageEffect.from(org.json.JSONObject().put("name", "no id")))
    }

    @Test fun `the host adds an effect on apply and removes it on restore`() {
        val added = mutableListOf<PackagedPageEffect>(); val removed = mutableListOf<String>()
        val launcher = object : MarketLauncher {
            override val state = LauncherState()
            override fun installTweak(feature: TweakFeature) = Unit
            override fun removeTweak(feature: TweakFeature) = Unit
            override fun setFeatureScope(id: String, screen: FolioScreen, value: ScopeValue) = Unit
            override fun applyTheme(theme: FolioTheme) = Unit
            override fun applyArtBackground(art: Artwork, bytes: ByteArray, sha256: String) = ""
            override fun restoreArtBackground(artId: String, snapshot: String) = Unit
            override fun addPageEffect(effect: PackagedPageEffect) { added += effect }
            override fun removePageEffect(id: String) { removed += id }
        }
        val host = MarketHost(launcher)
        val change = PackageChange.PageEffect("com.mccal.folio.effect.tilt", "Tilt", 18f, "center", .08f, 3.5f)
        val snapshot = host.apply(change)
        assertEquals(listOf("Tilt"), added.map { it.name })
        host.restore(change, snapshot)
        assertEquals(listOf("com.mccal.folio.effect.tilt"), removed)
        assertTrue("nothing is chosen for the user", launcher.state.pageEffect == PageEffect.NONE)
    }

    // The market module checks the channels' shape and hands them over as text; the app clamps and bakes them.
    @Test fun `the host hands a package's channels to the engine`() {
        val added = mutableListOf<PackagedPageEffect>()
        val launcher = object : MarketLauncher {
            override val state = LauncherState()
            override fun installTweak(feature: TweakFeature) = Unit
            override fun removeTweak(feature: TweakFeature) = Unit
            override fun setFeatureScope(id: String, screen: FolioScreen, value: ScopeValue) = Unit
            override fun applyTheme(theme: FolioTheme) = Unit
            override fun applyArtBackground(art: Artwork, bytes: ByteArray, sha256: String) = ""
            override fun restoreArtBackground(artId: String, snapshot: String) = Unit
            override fun addPageEffect(effect: PackagedPageEffect) { added += effect }
            override fun removePageEffect(id: String) = Unit
        }
        val channels = """{"translateY":{"keys":[{"at":1,"value":0.9}],"ease":"linear"},"pivotY":1.3}"""
        MarketHost(launcher).apply(PackageChange.PageEffect("dev.example.stairs", "Stairs", 0f, "center", .1f, 3f, channels))
        val spec = added.single().spec
        assertEquals("clamped to a quarter page", .25f, spec.translateY(1f), 1e-6f)
        assertEquals(1.3f, spec.pivotY, 1e-6f)
        // Icons are handed over the same way, and clamped by the app.
        val icons = """{"rotationZ":{"keys":[{"at":1,"value":7200}],"ease":"inOut"},"stagger":0.4}"""
        MarketHost(launcher).apply(PackageChange.PageEffect("dev.example.spin", "Spin", 0f, "center", .1f, 3f, icons = icons))
        val spin = added.last().spec.icons!!
        assertEquals("clamped to a full turn either way", 360f, spin.rotationZ!!.last(), 1e-4f)
        assertEquals(.4f, spin.stagger, 1e-6f)
        // A v1 change still makes a v1 effect.
        MarketHost(launcher).apply(PackageChange.PageEffect("com.mccal.folio.effect.tilt", "Tilt", 18f, "center", .08f, 3.5f))
        assertEquals(null, added.last().spec.channels)
        assertEquals(null, added.last().spec.icons)
    }

    private val tilt = PackagedPageEffect.of("com.mccal.folio.effect.tilt", "Tilt", 18f, "center", .08f, 3.5f)
    private val installed = LauncherState(packagedEffects = listOf(tilt))

    @Test fun `choosing a packaged effect draws it, and turns effects on if they were off`() {
        val chosen = installed.withPackagedEffect(tilt.id)
        assertEquals(tilt.spec, chosen.pageEffectSpec())
        assertTrue(chosen.pageEffect != PageEffect.NONE)
        assertEquals("an id nobody installed changes nothing", installed, installed.withPackagedEffect("dev.nobody"))
    }

    @Test fun `Flipbook's switch turns a packaged effect off and brings it back`() {
        val chosen = installed.withPackagedEffect(tilt.id)
        assertEquals(null, chosen.withPageEffectOn(false).pageEffectSpec())
        assertEquals(tilt.spec, chosen.withPageEffectOn(false).withPageEffectOn(true).pageEffectSpec())
    }

    @Test fun `choosing a built-in sets the packaged one aside`() {
        val back = installed.withPackagedEffect(tilt.id).withPageEffect(PageEffect.CAROUSEL)
        assertEquals(PageEffect.CAROUSEL.spec, back.pageEffectSpec())
        assertEquals(null, back.packagedEffectId)
    }

    @Test fun `removing the chosen package falls back to the built-in choice`() {
        val gone = installed.withPageEffect(PageEffect.CUBE).withPackagedEffect(tilt.id).withoutPackagedEffect(tilt.id)
        assertEquals(PageEffect.CUBE.spec, gone.pageEffectSpec())
        assertTrue(gone.packagedEffects.isEmpty())
    }

    // One rule for the checkmark on Flipbook's page and for what Home draws (pageEffectSpec).
    @Test fun `the packaged effect in use is none while effects are off or its package is gone`() {
        val tilt = PackagedPageEffect.of("com.mccal.folio.effect.tilt", "Tilt", 18f, "center", .08f, 3.5f)
        val on = LauncherState(pageEffect = PageEffect.CUBE, packagedEffects = listOf(tilt), packagedEffectId = tilt.id)
        assertEquals(tilt, on.activePackagedEffect)
        assertEquals(tilt.spec, on.pageEffectSpec())
        assertEquals(null, on.copy(pageEffect = PageEffect.NONE).activePackagedEffect)
        assertEquals(null, on.copy(packagedEffects = emptyList()).activePackagedEffect)
        assertEquals(PageEffect.CUBE.spec, on.copy(packagedEffects = emptyList()).pageEffectSpec())
    }
}
