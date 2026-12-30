package com.mccal.folio

import android.content.Intent
import android.content.pm.PackageInstaller
import androidx.annotation.StringRes

/** What Android's installer told Folio about an install it was handed, boiled down to what Folio does next. */
internal enum class InstallOutcome { NEEDS_CONFIRM, SUCCESS, CANCELLED, UNVERIFIED, FAILED }

/**
 * Tapping Cancel on Android's install prompt is an answer, not a failure, so it gets its own outcome.
 *
 * Android's developer verification ends a blocked install with the same "aborted" status as Cancel, plus a reason
 * code ([verificationReason]). Read as Cancel, the Market went quiet and Software Update offered the same download
 * again and again, so an aborted install with a reason is [InstallOutcome.UNVERIFIED].
 */
internal fun installOutcome(status: Int, verificationReason: Int? = null): InstallOutcome = when (status) {
    PackageInstaller.STATUS_PENDING_USER_ACTION -> InstallOutcome.NEEDS_CONFIRM
    PackageInstaller.STATUS_SUCCESS -> InstallOutcome.SUCCESS
    PackageInstaller.STATUS_FAILURE_ABORTED ->
        if (verificationReason != null) InstallOutcome.UNVERIFIED else InstallOutcome.CANCELLED
    else -> InstallOutcome.FAILED
}

/**
 * The values of `PackageInstaller.EXTRA_DEVELOPER_VERIFICATION_FAILURE_REASON` and its reason codes, added in Android
 * 16's "36.1" SDK. Written out so the check also runs on older phones and in tests; the platform's own values were
 * read from the 37.0 SDK.
 */
internal const val VERIFICATION_FAILURE_REASON = "android.content.pm.extra.DEVELOPER_VERIFICATION_FAILURE_REASON"
internal const val VERIFICATION_REASON_UNKNOWN = 0
internal const val VERIFICATION_REASON_NETWORK_UNAVAILABLE = 1
internal const val VERIFICATION_REASON_DEVELOPER_BLOCKED = 2

/** Why developer verification stopped this install, or null when it didn't. */
internal fun verificationReason(intent: Intent): Int? =
    if (intent.hasExtra(VERIFICATION_FAILURE_REASON)) intent.getIntExtra(VERIFICATION_FAILURE_REASON, VERIFICATION_REASON_UNKNOWN)
    else null

/** What to tell the person when developer verification stopped an install. */
@StringRes
internal fun verificationMessage(reason: Int): Int = when (reason) {
    VERIFICATION_REASON_NETWORK_UNAVAILABLE -> R.string.android_couldn_t_check_who_made_it_offline
    VERIFICATION_REASON_DEVELOPER_BLOCKED -> R.string.android_blocked_it_developer_not_verified
    else -> R.string.android_couldn_t_check_who_made_it
}

/**
 * A link may add a supporter code but never replace one you hold, so a page offering a smaller code can't quietly take the
 * place of the one you paid for. A code that has run out holds nothing, though, so a fresh one is welcome.
 */
internal fun canRedeemFromLink(heldGroup: String?, heldStillValid: Boolean, codeGroup: String): Boolean =
    heldGroup == null || !heldStillValid || heldGroup == codeGroup
