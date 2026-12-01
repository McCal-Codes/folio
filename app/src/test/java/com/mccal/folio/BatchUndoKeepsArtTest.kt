package com.mccal.folio

import androidx.test.core.app.ApplicationProvider
import com.mccal.folio.market.DebVersion
import com.mccal.folio.market.DependencyPlan
import com.mccal.folio.market.FileStore
import com.mccal.folio.market.InstalledPackage
import com.mccal.folio.market.InstalledStore
import kotlinx.coroutines.runBlocking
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
 * A batch that removed a wallpaper package keeps its picture while the batch's Undo is offered (PR 703 review): the
 * record carries no picture, so pruning straight away left Undo with a wallpaper it could not show.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BatchUndoKeepsArtTest {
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
    private val store = InstalledStore(FileStore(File(context.filesDir, "market")))
    private val id = "com.example.waves"
    private val record = InstalledPackage(id, DebVersion.parse("1.0")!!, "Waves", InstalledPackage.Origin.FOLIO_SOURCE, null, 0, emptyList())

    private fun art() = BackgroundLibrary.artFile(context, id)

    @Test fun `a removed wallpaper keeps its picture while Undo is offered, and lets it go once Undo is gone`() = runBlocking {
        assertTrue(store.put(record, emptyList()))
        assertTrue(BackgroundLibrary.record(context, Artwork(id, "Waves", "An Artist", "CC0")))
        BackgroundLibrary.installedDir(context).mkdirs()
        art().writeBytes(byteArrayOf(1, 2, 3))
        val plan = DependencyPlan.Ready(emptyList(), removing = listOf(record))

        val done = session.runPlan(plan) {} as MarketSession.BatchEnd.Done
        assertNull(store.find(id))
        assertTrue("kept while the batch's Undo is offered", art().exists())
        assertNull("everything came back", session.undoBatch(done.undo))
        assertNotNull(store.find(id))
        assertTrue("Undo had the picture to put back", art().exists())

        // Again, and this time the Undo goes unused (replaced, dismissed, or the Market closed).
        session.runPlan(plan) {} as MarketSession.BatchEnd.Done
        assertTrue(art().exists())
        session.releaseKeptArt()
        assertFalse(art().exists())
    }
}
