package com.mccal.folio

import androidx.test.core.app.ApplicationProvider
import com.mccal.folio.market.InstallResult
import com.mccal.folio.market.Source
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * The release rule through the session the store uses (beta 10 review): tests run as Folio Dev, which has no list, so
 * this one passes the release list to show the session hands it to the installer and checks listings with it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MarketApprovedSessionTest {
    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "CHANGELOG.md").exists() }

    private class NoopLauncher : MarketLauncher {
        override var state = LauncherState()
        override fun installTweak(feature: TweakFeature) = Unit
        override fun removeTweak(feature: TweakFeature) = Unit
        override fun setFeatureScope(id: String, screen: FolioScreen, value: ScopeValue) = Unit
        override fun applyTheme(theme: FolioTheme) = Unit
        override fun applyArtBackground(art: Artwork, bytes: ByteArray, sha256: String): String = ""
        override fun restoreArtBackground(artId: String, snapshot: String) = Unit
    }

    private fun session(developers: com.mccal.folio.market.ApprovedDevelopers?) =
        MarketSession(context, NoopLauncher(), Dispatchers.Unconfined, developers)

    /** Cabinet under someone else's id, unsigned, as a `.foliopkg` a person might be sent. */
    private fun unsignedFile(): ByteArray {
        val dir = File(root, "docs/sdk/source/packages/cabinet")
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for (name in listOf("manifest.json", "depiction.json", "tweaks.json")) {
                val text = File(dir, name).readText().replace("com.mccal.folio.cabinet", "dev.someone.cabinet")
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun refused(result: InstallResult) =
        assertTrue("expected a refusal for an unapproved developer, got $result", result is InstallResult.Failed && result.reason == InstallResult.Reason.UNAPPROVED)

    @Test fun `a release session refuses an unsigned file, and Folio Dev installs it`() = runBlocking {
        refused(session(MarketApprovedDevelopers.release).installFile(unsignedFile()))
        val dev = session(null).installFile(unsignedFile())
        assertTrue("$dev", dev is InstallResult.Installed)
    }

    @Test fun `a listing marked not approved is refused before anything downloads`() = runBlocking {
        val listing = requireNotNull(session(null).index()).packages.first()
        val entry = MarketEntry(listing.copy(id = "dev.someone.thing"), Source("https://someone.example/folio/", name = "Someone"), notApproved = true)
        refused(session(MarketApprovedDevelopers.release).get(entry))
    }

    @Test fun `the store's listings and the app installer are checked with the same list`() {
        val app = File(root, "app/src/main/java/com/mccal/folio")
        val session = File(app, "MarketSession.kt").readText()
        assertTrue("approved = { MarketApprovedDevelopers.listed(developers, it) }" in session)
        assertTrue("        developers = developers,\n" in session)
        val apk = File(app, "MarketApkInstall.kt").readText()
        val gate = apk.indexOf("if (!approved(developers, archive))")
        assertTrue("the app installer checks certificates before either branch", gate in 0 until apk.indexOf("val silent = if (update == null)"))
    }
}
