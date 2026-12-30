package com.mccal.folio

import androidx.test.core.app.ApplicationProvider
import com.mccal.folio.market.CompatCheck
import com.mccal.folio.market.DebVersion
import com.mccal.folio.market.FileStore
import com.mccal.folio.market.InstalledPackage
import com.mccal.folio.market.InstalledStore
import com.mccal.folio.market.PackageChange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * The Market's side of the slot refusal: what the installed list reads for a row, what Try Again says when it is
 * refused, and the manifests Folio knows (its own shipped copy here) reaching the installer's check.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MarketSessionRefusalTest {
    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val session = MarketSession(context, object : MarketLauncher {
        override val state = LauncherState()
        override fun installTweak(feature: TweakFeature) = Unit
        override fun removeTweak(feature: TweakFeature) = Unit
        override fun setFeatureScope(id: String, screen: FolioScreen, value: ScopeValue) = Unit
        override fun applyTheme(theme: FolioTheme) = Unit
        override fun applyArtBackground(art: Artwork, bytes: ByteArray, sha256: String): String = ""
        override fun restoreArtBackground(artId: String, snapshot: String) = Unit
    })

    /** The same storage the session's installer writes, to set a phone up as a beta or a restore left it. */
    private val store = InstalledStore(FileStore(File(context.filesDir, "market")))

    private val id = "dev.example.dock"

    private fun off(id: String = this.id, version: String = "1.0", cause: InstalledPackage.OffCause? = InstalledPackage.OffCause.CRASH) =
        InstalledPackage(id, DebVersion.parse(version)!!, "Dock", InstalledPackage.Origin.FILE, null, 0, emptyList(), enabled = false, offCause = cause)

    private fun manifestText(slot: Boolean) = """{"format":1,"id":"$id","name":"Dock","version":"1.0","author":{"name":"Someone"},
        "minFolio":"0.6.6","section":"themes","kind":["theme"],"permissions":[],"requires":{"features":["theme"]}${if (slot) ""","slot":"theme"""" else ""}}"""

    @Test fun `a slot package's row is read off the list once, offers no Try Again, and Try Again says why`() {
        val record = off()
        assertTrue(store.put(record, listOf(PackageChange.Theme("\"dock\""))))
        store.keepManifest(id, manifestText(slot = true))
        // Before the list is read, nothing is known, so nothing offers to turn it on.
        assertFalse(session.canTryAgain(record))
        session.loadInstalled()
        assertEquals(listOf(CompatCheck.Slot(com.mccal.folio.market.Capability.THEME)), session.installedChecks(record))
        assertFalse(session.canTryAgain(record))
        assertFalse(session.enable(id))
        assertEquals(context.getString(R.string.compat_exclusive_slot), session.refusalText(id))
        assertFalse(store.find(id)!!.enabled)
    }

    @Test fun `a restored package nothing can check says it needs checking and offers no Try Again`() {
        val record = off(cause = InstalledPackage.OffCause.UNCHECKED)
        assertTrue(store.put(record, listOf(PackageChange.Theme("\"dock\""))))
        session.loadInstalled()
        assertTrue(session.installedChecks(record).isEmpty())
        assertFalse(session.canTryAgain(record))
        assertFalse(session.enable(id))
        assertEquals(context.getString(R.string.market_needs_check), session.refusalText(id))
    }

    @Test fun `Folio's shipped copy validates an unchecked package, which then keeps that manifest`() {
        val shipped = assertNotNullPkg(session.read("com.mccal.folio.theme.dark"))
        val record = off(shipped.id, shipped.version.text, InstalledPackage.OffCause.UNCHECKED)
        assertTrue(store.put(record, shipped.changes))
        assertNull(store.manifestOf(record))
        session.loadInstalled()
        assertTrue("the shipped copy is known, so it can be checked", session.canTryAgain(record))
        assertNull(session.refusalText(record.id))
        assertTrue(session.enable(record.id))
        val on = store.find(record.id)!!
        assertTrue(on.enabled)
        assertEquals(shipped.version, store.manifestOf(on)?.version)
    }

    private fun assertNotNullPkg(pkg: com.mccal.folio.market.FolioPackage?) = pkg.also { assertNotNull("Folio ships Dark", it) }!!
}
