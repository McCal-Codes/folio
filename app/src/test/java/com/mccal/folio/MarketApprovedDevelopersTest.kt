package com.mccal.folio

import com.mccal.folio.market.ApprovedDevelopers
import com.mccal.folio.market.AuthorSignature
import com.mccal.folio.market.BuiltInSource
import com.mccal.folio.market.DebVersion
import com.mccal.folio.market.FileRef
import com.mccal.folio.market.IndexPackage
import com.mccal.folio.market.LocalizedText
import com.mccal.folio.market.PackageKind
import com.mccal.folio.market.RepoIndex
import com.mccal.folio.market.Source
import com.mccal.folio.market.SourceEntry
import com.mccal.folio.market.SourceSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.util.Base64

/**
 * Which build enforces the approved-developer list, what it holds, and how the store marks a listing before any
 * download (owner decision, 14 Dec 2026). The installer's own checks on the bytes are in the market module's
 * ApprovedDevelopersTest.
 */
class MarketApprovedDevelopersTest {
    private val folio = Source("folio://built-in/", name = "Folio", kind = Source.Kind.BUILT_IN)
    private val someone = Source("https://someone.example/folio/", name = "Someone else")
    private val strangerKey = Base64.getEncoder().encodeToString(
        KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair().public.encoded,
    )
    private val keydCert = "bad8e099557b70c690e71a3fffe13561c8662c20612047ce1e2559a1c14d8441"
    private val foldLiveCert = "77bf4f5e1c2f6725dc982df9d5a90914844f3466367e72066d9785f2866b06f8"
    private val shizukuCert = "268b5590e868fb08bae7e0ac413564cd1ff88f5ccff74af9dbd0dc918e30db30"
    private val shizukuPlusCert = "317c5ecad91285fc0f3cfd2c91775825d57541a6db253e94b15413264d055b80"

    private val builtIn: List<IndexPackage> = run {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "CHANGELOG.md").exists() }
        val dir = File(root, "docs/sdk/source")
        val prefix = BuiltInSource.ROOT + "/"
        requireNotNull(
            BuiltInSource(
                read = { path -> File(dir, path.removePrefix(prefix)).takeIf { it.isFile }?.readBytes() },
                list = { path -> File(dir, path.removePrefix(prefix)).list()?.sorted().orEmpty() },
            ).index(),
        ).packages
    }
    private val cabinet = builtIn.first { it.id == "com.mccal.folio.cabinet" }

    /** Cabinet under another id, as someone else's source lists it, signed by [key] (or nobody). */
    private fun theirs(id: String, key: String?) = cabinet.copy(
        id = id, url = "packages/$id.foliopkg", sha256 = "a".repeat(64), size = 1024,
        manifest = requireNotNull(cabinet.manifest).copy(id = id),
        signedBy = key?.let { AuthorSignature(it, "c2lnbmF0dXJl") },
    )

    /** An app listing ([PackageKind.EXTERNAL_APP]) signed with [certs]. */
    private fun app(vararg certs: String) = cabinet.copy(
        id = "dev.someone.app", url = "app.apk", sha256 = "a".repeat(64), size = 1024,
        manifest = requireNotNull(cabinet.manifest).copy(id = "dev.someone.app", kinds = setOf(PackageKind.EXTERNAL_APP)),
        signerSha256 = certs.toSet(),
    )

    private fun snapshot(source: Source, vararg packages: IndexPackage) = SourceSnapshot(
        url = source.url,
        entry = SourceEntry("0000000000000000", 1_789_000_000L, 14 * 86_400L, FileRef("index.json", "b".repeat(64), 10)),
        index = RepoIndex(LocalizedText.of("Someone"), null, null, null, emptyList(), packages.toList()),
        revocation = null,
        fetchedAt = 1_789_000_000L,
    )

    @Test fun `Folio Dev has no list, and every other build has the release list`() {
        assertNull(MarketApprovedDevelopers.forBuild("com.mccal.folio.dev"))
        assertEquals(MarketApprovedDevelopers.release, MarketApprovedDevelopers.forBuild("com.mccal.folio"))
    }

    @Test fun `the release list holds Folio Community Tweaks' key and the certificates of Keyd, Fold Live and Shizuku, and nothing else`() {
        val release = MarketApprovedDevelopers.release
        assertTrue(release.approvesKey(FIRST_PARTY_SOURCE_KEY))
        assertEquals(1, release.keys.size)
        assertEquals(setOf(keydCert, foldLiveCert, shizukuCert, shizukuPlusCert), release.appSigners)
    }

    @Test fun `a listing is marked by who signed it, and an app by its certificates`() {
        val release = MarketApprovedDevelopers.release
        assertTrue(MarketApprovedDevelopers.listed(release, theirs("dev.someone.a", FIRST_PARTY_SOURCE_KEY)))
        assertFalse(MarketApprovedDevelopers.listed(release, theirs("dev.someone.b", strangerKey)))
        assertFalse(MarketApprovedDevelopers.listed(release, theirs("dev.someone.c", key = null)))
        assertTrue(MarketApprovedDevelopers.listed(release, app(keydCert)))
        assertTrue(MarketApprovedDevelopers.listed(release, app(foldLiveCert)))
        assertTrue(MarketApprovedDevelopers.listed(release, app(shizukuCert)))
        assertTrue(MarketApprovedDevelopers.listed(release, app(shizukuPlusCert)))
        assertFalse(MarketApprovedDevelopers.listed(release, app("d".repeat(64))))
        assertFalse(MarketApprovedDevelopers.listed(release, app()))
        // An app is judged by its certificates, not an author key it happens to carry.
        assertFalse(MarketApprovedDevelopers.listed(release, app().copy(signedBy = AuthorSignature(FIRST_PARTY_SOURCE_KEY, "c2lnbmF0dXJl"))))
        // Folio Dev takes anything.
        assertTrue(MarketApprovedDevelopers.listed(null, theirs("dev.someone.c", key = null)))
    }

    @Test fun `an app Folio may install is not one it shares its Home picture with`() {
        assertEquals(listOf(FoldLiveAccess.FOLD_LIVE), FoldLiveAccess.TRUSTED)
        assertFalse(FoldLiveAccess.trusted("moe.shizuku.privileged.api", signedWith = { _, _ -> true }, signedLikeFolio = { false }))
    }

    @Test fun `the store marks unapproved listings unavailable, and never Folio's own`() {
        val release = MarketApprovedDevelopers.release
        val rows = mergeEntries(
            builtIn, folio, null,
            listOf(someone to snapshot(someone, theirs("dev.someone.signed", FIRST_PARTY_SOURCE_KEY), theirs("dev.someone.unsigned", key = null))),
            approved = { MarketApprovedDevelopers.listed(release, it) },
        )
        assertTrue(rows.filter { it.source.kind == Source.Kind.BUILT_IN }.none { it.notApproved })
        val unsigned = rows.single { it.entry.id == "dev.someone.unsigned" }
        assertTrue(unsigned.notApproved)
        assertTrue(unsigned.unavailable)
        assertFalse(rows.single { it.entry.id == "dev.someone.signed" }.notApproved)
        // Without the predicate (Folio Dev, and every older test) nothing is marked.
        assertTrue(mergeEntries(builtIn, folio, null, listOf(someone to snapshot(someone, theirs("dev.someone.unsigned", key = null)))).none { it.notApproved })
    }

    @Test fun `an unapproved copy from Folio's own source doesn't take the built-in package's place`() {
        val release = MarketApprovedDevelopers.release
        val tweaks = Source(FIRST_PARTY_SOURCE, name = "Folio Community Tweaks")
        val newer = requireNotNull(DebVersion.parse("9.0.0"))
        fun copy(key: String?) = cabinet.copy(
            version = newer, url = "packages/cabinet.foliopkg", sha256 = "a".repeat(64), size = 1024,
            manifest = requireNotNull(cabinet.manifest).copy(version = newer),
            signedBy = key?.let { AuthorSignature(it, "c2lnbmF0dXJl") },
        )
        fun rows(key: String?) = mergeEntries(
            builtIn, folio, null, listOf(tweaks to snapshot(tweaks, copy(key))),
            isFirstParty = { _, _ -> true }, approved = { MarketApprovedDevelopers.listed(release, it) },
        ).filter { it.entry.id == cabinet.id }
        val unsigned = rows(key = null).single()
        assertEquals(Source.Kind.BUILT_IN, unsigned.source.kind)
        assertFalse(unsigned.notApproved)
        val signed = rows(FIRST_PARTY_SOURCE_KEY).single()
        assertEquals(tweaks.url, signed.source.url)
        assertEquals(newer, signed.entry.version)
    }

    @Test fun `an app listing with nothing for Folio to download is only a link`() {
        assertTrue(MarketApprovedDevelopers.listed(MarketApprovedDevelopers.release, app().copy(url = null)))
    }

    @Test fun `an app's own certificates decide, every one of them`() {
        val release = MarketApprovedDevelopers.release
        fun archive(vararg signers: String) = ApkIdentity.Archive("dev.someone.app", 1, ApkIdentity.Signing(multiple = signers.size > 1, signers = signers.toSet()))
        assertTrue(MarketApkInstall.approved(release, archive(keydCert)))
        assertFalse(MarketApkInstall.approved(release, archive("d".repeat(64))))
        assertFalse(MarketApkInstall.approved(release, archive(keydCert, "d".repeat(64))))
        assertFalse(MarketApkInstall.approved(release, archive()))
        assertFalse(MarketApkInstall.approved(release, null))
        assertTrue(MarketApkInstall.approved(null, null))
    }
}
