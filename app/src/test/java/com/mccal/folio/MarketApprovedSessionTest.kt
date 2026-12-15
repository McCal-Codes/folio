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

    private fun key(pair: java.security.KeyPair) = java.util.Base64.getEncoder().encodeToString(pair.public.encoded)

    /** [unsignedFile]'s files with a `signature.json` by [pair], the way a developer signs a file they share. */
    private fun signedFile(pair: java.security.KeyPair): ByteArray {
        val files = java.util.zip.ZipInputStream(unsignedFile().inputStream()).use { zip ->
            generateSequence { zip.nextEntry }.associate { it.name to zip.readBytes() }
        }
        val version = requireNotNull(com.mccal.folio.market.DebVersion.parse(
            Regex("\"version\": \"([^\"]+)\"").find(files.getValue("manifest.json").decodeToString())!!.groupValues[1]))
        val payload = com.mccal.folio.market.AuthorSignature.filesPayload("dev.someone.cabinet", version, files)
        val signature = java.util.Base64.getEncoder().encodeToString(
            java.security.Signature.getInstance(com.mccal.folio.market.SourceKey.ALGORITHM).run {
                initSign(pair.private); update(payload.toByteArray()); sign()
            },
        )
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, bytes) in files + (com.mccal.folio.market.AuthorSignature.FILE to """{"key": "${key(pair)}", "signature": "$signature"}""".toByteArray())) {
                zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun newKeyPair() = java.security.KeyPairGenerator.getInstance("EC")
        .apply { initialize(java.security.spec.ECGenParameterSpec("secp256r1")) }.generateKeyPair()

    @Test fun `the file sheet knows before Get whether this build takes a file`() = runBlocking {
        val approved = newKeyPair()
        val stranger = newKeyPair()
        val release = session(com.mccal.folio.market.ApprovedDevelopers(listOf(key(approved))))
        fun pkg(bytes: ByteArray) = (release.read(bytes) as com.mccal.folio.market.PackageInstaller.ReadResult.Ok).pkg
        assertTrue(release.approvedFile(pkg(signedFile(approved))))
        org.junit.Assert.assertFalse(release.approvedFile(pkg(unsignedFile())))
        org.junit.Assert.assertFalse(release.approvedFile(pkg(signedFile(stranger))))
        // Folio Dev takes anything, as its install does.
        assertTrue(session(null).approvedFile(pkg(unsignedFile())))
        // And the sheet agrees with the install it would start.
        assertTrue(release.installFile(signedFile(approved)) is InstallResult.Installed)
    }

    @Test fun `the store offers Get Again for a held package, and the file sheet turns Get off up front`() {
        val screen = File(root, "app/src/main/java/com/mccal/folio/MarketScreen.kt").readText()
        assertTrue("installed.offCause == com.mccal.folio.market.InstalledPackage.OffCause.UNAPPROVED && !external ->\n                MarketActionButton(R.string.get_again, name, onGet)" in screen)
        assertTrue("GetAgainButton(name, onGet" in screen)
        assertTrue("value = withContext(session.io) { session.approvedFile(pkg) }" in screen)
        assertTrue("blocked = if (approvedFile == false)" in screen)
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
