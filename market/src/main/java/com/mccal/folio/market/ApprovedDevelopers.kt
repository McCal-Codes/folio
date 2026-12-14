package com.mccal.folio.market

import java.util.Base64

/**
 * The developers a release Folio installs packages from (beta 10).
 *
 * An author signature ([AuthorSignature]) says who wrote a package. On its own, anyone can make a key and sign, and
 * the first signed copy of a name wins it. This list narrows that to the developers the owner has approved: a
 * `.foliopkg` must carry a signature that verifies, by one of [keys], and an app must be signed only by certificates
 * in [appSigners]. Anything else, unsigned work included, is refused, whichever way it arrived: from a source, as an
 * update, in a batch, or as a file someone shared.
 *
 * Folio Dev passes no list ([PackageInstaller]'s `developers` is null), so developers can still try unsigned work on
 * their own phone. Packages that ship inside Folio are not checked: they are part of the APK, which is itself signed.
 */
class ApprovedDevelopers(keys: Collection<String>, appSigners: Collection<String> = emptyList()) {
    /** Approved author keys, as base64 of their encoded public key, normalized. */
    val keys: Set<String> = keys.mapNotNull(::normalizedKey).toSet()

    /** Approved app signing certificates, SHA-256 lowercase hex, the form a listing's `signerSha256` uses. */
    val appSigners: Set<String> = appSigners.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()

    /** Whether [keyBase64] is an approved author key. Two spellings of one key are the same key. */
    fun approvesKey(keyBase64: String?): Boolean = keyBase64 != null && normalizedKey(keyBase64)?.let { it in keys } == true

    /**
     * Whether an app signed by [signers] is from an approved developer: at least one certificate, and every one of them
     * approved, so a second signer can't ride along on an approved one.
     */
    fun approvesApp(signers: Set<String>): Boolean =
        signers.isNotEmpty() && signers.all { it.trim().lowercase() in appSigners }

    companion object {
        /** What a refusal says, in the installer's own words; the app shows its own translated line for the same case. */
        const val REFUSAL = "Only packages from developers Folio has approved can be installed. Developers can try theirs in Folio Dev."

        private fun normalizedKey(keyBase64: String): String? = runCatching {
            Base64.getEncoder().encodeToString(Base64.getDecoder().decode(keyBase64.trim()))
        }.getOrNull()?.takeIf { it.isNotEmpty() }
    }
}
