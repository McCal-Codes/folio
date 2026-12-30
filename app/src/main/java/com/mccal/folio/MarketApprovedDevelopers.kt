package com.mccal.folio

import com.mccal.folio.market.ApprovedDevelopers
import com.mccal.folio.market.IndexPackage
import com.mccal.folio.market.MarketFeature
import com.mccal.folio.market.PackageKind

/**
 * The developers a release Folio installs packages from (owner decision, 14 Dec 2026, beta 10).
 *
 * The list ships in the APK, so the APK's own signature covers it, and approving a new developer takes a Folio release.
 * Folio Dev has no list: developers try unsigned work there, on their own phone.
 */
internal object MarketApprovedDevelopers {
    /** Author keys a `.foliopkg` may be signed with. */
    private val keys = listOf(
        // Folio Community Tweaks (McCal-Codes/folio-tweaks): its publishing workflow signs every package with the
        // source's own key, the one Folio already ships to recognise that source.
        FIRST_PARTY_SOURCE_KEY,
    )

    /** App signing certificates, SHA-256 lowercase hex, an app package may be signed with. */
    private val appSigners = listOf(
        // Keyd (McCal-Codes/folio-keyd), as its signed source lists it (signerSha256), read 14 Dec 2026.
        "bad8e099557b70c690e71a3fffe13561c8662c20612047ce1e2559a1c14d8441",
        // Fold Live (3n1r0pia/fold-live), which Folio Community Tweaks lists from its GitHub releases (owner, 15 Dec 2026).
        // The one certificate Folio already shares its Home picture with; read from the 1.2.1 APK.
        FoldLiveAccess.FOLD_LIVE.certificateSha256.lowercase(),
        // Shizuku (RikkaApps/Shizuku), which Fold Live needs and Folio Community Tweaks lists from its GitHub releases
        // (owner, 15 Dec 2026). Read from the 13.6.0 APK. Being here lets Folio install it and nothing more.
        "268b5590e868fb08bae7e0ac413564cd1ff88f5ccff74af9dbd0dc918e30db30",
        // Shizuku+ (thejaustin/ShizukuPlus), a Shizuku of its own that Fold Live also works with, listed the same way (owner,
        // 27 Dec 2026). Read from the 13.7.0.r3601 APK; its Compat Hub is signed with the same certificate.
        "317c5ecad91285fc0f3cfd2c91775825d57541a6db253e94b15413264d055b80",
    )

    /** The release list. */
    val release = ApprovedDevelopers(keys, appSigners)

    /** The list this build enforces: none for Folio Dev, [release] for every other build. */
    fun forBuild(packageName: String): ApprovedDevelopers? = if (MarketFeature.isDevBuild(packageName)) null else release

    /**
     * Whether [entry] looks like an approved developer's, from what its listing says, so the store can say so before a
     * download. The installer checks the real signature on the bytes either way; this is only the early answer.
     */
    fun listed(developers: ApprovedDevelopers?, entry: IndexPackage): Boolean = when {
        developers == null -> true
        // An app is checked by the certificates Android will verify; its listing names them, and the APK must match.
        // One with no APK for Folio to download only links to a store, so there is nothing of Folio's to approve.
        entry.manifest?.kinds.orEmpty().contains(PackageKind.EXTERNAL_APP) -> entry.url == null || developers.approvesApp(entry.signerSha256)
        else -> developers.approvesKey(entry.signedBy?.keyBase64)
    }
}
