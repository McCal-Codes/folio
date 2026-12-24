package com.mccal.folio

import com.mccal.folio.market.Capability
import com.mccal.folio.market.CompatCheck
import com.mccal.folio.market.DebVersion
import com.mccal.folio.market.FolioVersion
import com.mccal.folio.market.PackageKind
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * "Update" versus "Requires a newer Folio": a newer listing of something installed is offered as an update only when
 * this Folio can put it on. The Installed tab, the package page, the update notice and automatic updates all read it.
 */
class UpdateOfferTest {
    private fun v(text: String) = DebVersion.parse(text)!!
    private val here = FolioVersion(0, 7, 0)

    @Test fun `nothing installed, or nothing newer, is no offer`() {
        assertEquals(UpdateOffer.NONE, updateOffer(null, v("1.0.1"), emptyList()))
        assertEquals(UpdateOffer.NONE, updateOffer(v("1.0.1"), v("1.0.1"), emptyList()))
        // The bundled 1.0.0 beside an installed 1.0.1 is never offered, as an update or anything else.
        assertEquals(UpdateOffer.NONE, updateOffer(v("1.0.1"), v("1.0.0"), emptyList()))
    }

    @Test fun `a newer version this Folio can put on is an update`() {
        assertEquals(UpdateOffer.UPDATE, updateOffer(v("1.0.0"), v("1.0.1"), listOf(CompatCheck.Release(here, here))))
    }

    @Test fun `a newer version with a later minFolio needs a newer Folio, not an update`() {
        val checks = listOf(CompatCheck.Release(FolioVersion(0, 7, 1), here))
        assertEquals(UpdateOffer.NEEDS_NEWER_FOLIO, updateOffer(v("1.0.0"), v("1.1.0"), checks))
    }

    @Test fun `a newer version asking for an effect this Folio can't draw needs a newer Folio`() {
        assertEquals(UpdateOffer.NEEDS_NEWER_FOLIO, updateOffer(v("1.0.0"), v("1.1.0"), listOf(CompatCheck.Features(listOf(Capability.PAGE_EFFECT_CHANNELS)))))
        assertEquals(UpdateOffer.NEEDS_NEWER_FOLIO, updateOffer(v("1.0.0"), v("1.1.0"), listOf(CompatCheck.Kinds(listOf(PackageKind.SETTINGS_SCHEMA)))))
    }

    @Test fun `a newer version stopped for another reason is not called an update either`() {
        // A script is never coming, whatever Folio; this Android is too old.
        assertEquals(UpdateOffer.CANNOT, updateOffer(v("1.0.0"), v("1.1.0"), listOf(CompatCheck.Kinds(listOf(PackageKind.SCRIPT)))))
        assertEquals(UpdateOffer.CANNOT, updateOffer(v("1.0.0"), v("1.1.0"), listOf(CompatCheck.Android(min = 36, max = null, have = 33))))
    }
}

/** A package only advertises an effect this phone can show: a shut gate takes its capability out of the host. */
class MarketHostGatesTest {
    @Test fun `every gated capability follows the same gate as its Tweak Library entry`() {
        for (feature in TweakFeatures.filter { it.gate != null }) {
            val gated = MarketHost.ALL.filter { MarketHost.gateFor(it) == feature.gate }
            assertEquals("${feature.id} has its capability behind ${feature.gate}", true, gated.isNotEmpty())
        }
    }

    @Test fun `with StandBy 2 shut, its capability is gone and the others stay`() {
        val host = MarketHost(object : MarketLauncher {
            override val state = LauncherState()
            override fun installTweak(feature: TweakFeature) = Unit
            override fun removeTweak(feature: TweakFeature) = Unit
            override fun setFeatureScope(id: String, screen: FolioScreen, value: ScopeValue) = Unit
            override fun applyTheme(theme: FolioTheme) = Unit
            override fun applyArtBackground(art: Artwork, bytes: ByteArray, sha256: String) = ""
            override fun restoreArtBackground(artId: String, snapshot: String) = Unit
        }) { gate -> gate != FeatureGate.STANDBY_2 }
        assertEquals(MarketHost.ALL - Capability.STANDBY_2 - Capability.STANDBY_2_QUIET_START, host.capabilities)
    }
}
