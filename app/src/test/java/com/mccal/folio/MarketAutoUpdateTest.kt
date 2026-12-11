package com.mccal.folio

import com.mccal.folio.market.DebVersion
import com.mccal.folio.market.InstalledPackage.Origin
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarketAutoUpdateTest {
    private val old = DebVersion.parse("1.0.0")!!
    private val newer = DebVersion.parse("1.1.0")!!
    private fun candidate(
        origin: Origin = Origin.FOLIO_SOURCE, enabled: Boolean = true, installedSource: String? = "https://a/", listingSource: String = "https://a/",
        installed: DebVersion = old, listing: DebVersion = newer, revoked: Boolean = false, impostor: Boolean = false, needs: Boolean = false, installable: Boolean = true,
        standsIn: Boolean = false,
    ) = MarketAutoUpdate.isCandidate(origin, enabled, installedSource, installed, listingSource, listing, revoked, impostor, needs, installable, standsIn)

    @Test fun `a newer version from the source that installed it is a candidate`() {
        assertTrue(candidate())
    }

    @Test fun `a version that is not newer is not`() {
        assertFalse(candidate(listing = old))
        assertFalse(candidate(installed = newer, listing = old))
    }

    @Test fun `only the source that installed it can update it`() {
        assertFalse(candidate(listingSource = "https://b/"))
        assertFalse(candidate(installedSource = null))
    }

    @Test fun `a file, a package that is off, a pulled or clashing listing and one needing another are left alone`() {
        assertFalse(candidate(origin = Origin.FILE))
        assertFalse(candidate(enabled = false))
        assertFalse(candidate(revoked = true))
        assertFalse(candidate(impostor = true))
        assertFalse(candidate(needs = true))
    }

    // Beta 9: the eight tweaks built into Folio were installed from no source, and their updates come from folio-tweaks,
    // so the rule above never matched them and they never updated by themselves.
    @Test fun `a built-in package updates from Folio's own tweaks source's copy standing in for it`() {
        assertTrue(candidate(installedSource = null, listingSource = FIRST_PARTY_SOURCE, standsIn = true))
        assertTrue(candidate(installedSource = BUILT_IN_SOURCE_URL, listingSource = FIRST_PARTY_SOURCE, standsIn = true))
        // Only that copy: a package from a source still updates only from that source.
        assertFalse(candidate(installedSource = null, listingSource = FIRST_PARTY_SOURCE, standsIn = false))
        assertFalse(candidate(installedSource = "https://b/", listingSource = FIRST_PARTY_SOURCE, standsIn = true))
        // Every other check still applies to it.
        assertFalse(candidate(installedSource = null, standsIn = true, listing = old))
        assertFalse(candidate(installedSource = null, standsIn = true, revoked = true))
        assertFalse(candidate(installedSource = null, standsIn = true, impostor = true))
        assertFalse(candidate(installedSource = null, standsIn = true, needs = true))
        assertFalse(candidate(installedSource = null, standsIn = true, installable = false))
        assertFalse(candidate(installedSource = null, standsIn = true, enabled = false))
        assertFalse(candidate(installedSource = null, standsIn = true, origin = Origin.FILE))
    }

    @Test fun `a listing with no size or checksum is never installed by itself`() {
        assertFalse(candidate(installable = false))
    }
}
