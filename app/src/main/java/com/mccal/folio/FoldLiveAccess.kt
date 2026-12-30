// SPDX-License-Identifier: MIT
package com.mccal.folio

import android.content.Context
import android.content.pm.PackageManager
import android.os.Process

/** An app Folio trusts by its package name and the SHA-256 of the certificate it is signed with. */
internal data class TrustedApp(val packageName: String, val certificateSha256: String) {
    val certificate: ByteArray get() = certificateSha256.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}

/**
 * Who may read Folio's Home pictures ([HomeSnapshotProvider]).
 *
 * Fold Live is a separate app signed with its own key, so a signature permission would refuse it on every official Folio.
 * It is let in by a short list of package name and certificate instead. A build signed with the same key as this Folio
 * (someone building both) is let in too, as the signature permission did before.
 */
internal object FoldLiveAccess {
    /** Fold Live by 3n1r0pia, as its GitHub releases are signed. The Market installs it by the same certificate. */
    val FOLD_LIVE = TrustedApp("org.foldlive", "77BF4F5E1C2F6725DC982DF9D5A90914844F3466367E72066D9785F2866B06F8")

    val TRUSTED = listOf(FOLD_LIVE)

    /** The rule alone, apart from Android, for [packageName] as Android reports it for the caller. */
    fun trusted(
        packageName: String,
        signedWith: (String, ByteArray) -> Boolean,
        signedLikeFolio: (String) -> Boolean,
    ): Boolean = TRUSTED.any { it.packageName == packageName && signedWith(packageName, it.certificate) } ||
        (packageName in DuoFoldLiveLink.PACKAGES && signedLikeFolio(packageName))

    /** Nothing is shared unless the person picked Fold Live as what animates the fold. */
    fun shares(liveChosen: Boolean, duetOn: Boolean): Boolean = liveChosen && !duetOn

    /** Whether the installed [packageName] may read the pictures. Blocking: call it off the main thread. */
    fun mayRead(context: Context, packageName: String): Boolean = trusted(
        packageName,
        signedWith = { name, certificate ->
            runCatching { context.packageManager.hasSigningCertificate(name, certificate, PackageManager.CERT_INPUT_SHA256) }.getOrDefault(false)
        },
        signedLikeFolio = { name -> context.packageManager.checkSignatures(context.packageName, name) == PackageManager.SIGNATURE_MATCH },
    )

    /** Whether the app calling with [uid] may read: Folio itself, or an app on the list. Never a name the caller passes in. */
    fun callerAllowed(context: Context, uid: Int): Boolean =
        uid == Process.myUid() || context.packageManager.getPackagesForUid(uid).orEmpty().any { mayRead(context, it) }
}
