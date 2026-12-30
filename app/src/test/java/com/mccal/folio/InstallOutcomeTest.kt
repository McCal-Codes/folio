package com.mccal.folio

import android.content.pm.PackageInstaller
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InstallOutcomeTest {
    @Test fun cancellingTheAndroidPromptIsNotAFailure() {
        assertEquals(InstallOutcome.CANCELLED, installOutcome(PackageInstaller.STATUS_FAILURE_ABORTED))
    }

    @Test fun theOtherStatusesKeepTheirMeaning() {
        assertEquals(InstallOutcome.NEEDS_CONFIRM, installOutcome(PackageInstaller.STATUS_PENDING_USER_ACTION))
        assertEquals(InstallOutcome.SUCCESS, installOutcome(PackageInstaller.STATUS_SUCCESS))
        for (failure in listOf(PackageInstaller.STATUS_FAILURE, PackageInstaller.STATUS_FAILURE_BLOCKED, PackageInstaller.STATUS_FAILURE_CONFLICT,
            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE, PackageInstaller.STATUS_FAILURE_INVALID, PackageInstaller.STATUS_FAILURE_STORAGE)) {
            assertEquals(InstallOutcome.FAILED, installOutcome(failure))
        }
    }

    @Test fun anInstallDeveloperVerificationStoppedIsNotACancel() {
        for (reason in listOf(VERIFICATION_REASON_UNKNOWN, VERIFICATION_REASON_NETWORK_UNAVAILABLE, VERIFICATION_REASON_DEVELOPER_BLOCKED)) {
            assertEquals(InstallOutcome.UNVERIFIED, installOutcome(PackageInstaller.STATUS_FAILURE_ABORTED, reason))
        }
    }

    @Test fun aReasonOnlyChangesAnAbortedInstall() {
        assertEquals(InstallOutcome.SUCCESS, installOutcome(PackageInstaller.STATUS_SUCCESS, VERIFICATION_REASON_UNKNOWN))
        assertEquals(InstallOutcome.NEEDS_CONFIRM, installOutcome(PackageInstaller.STATUS_PENDING_USER_ACTION, VERIFICATION_REASON_UNKNOWN))
        assertEquals(InstallOutcome.FAILED, installOutcome(PackageInstaller.STATUS_FAILURE, VERIFICATION_REASON_DEVELOPER_BLOCKED))
    }

    /** Folio writes the values out so it runs on older phones; they must stay the platform's (compile-time constants). */
    @Test fun theVerificationValuesAreAndroids() {
        assertEquals(PackageInstaller.EXTRA_DEVELOPER_VERIFICATION_FAILURE_REASON, VERIFICATION_FAILURE_REASON)
        assertEquals(PackageInstaller.DEVELOPER_VERIFICATION_FAILED_REASON_UNKNOWN, VERIFICATION_REASON_UNKNOWN)
        assertEquals(PackageInstaller.DEVELOPER_VERIFICATION_FAILED_REASON_NETWORK_UNAVAILABLE, VERIFICATION_REASON_NETWORK_UNAVAILABLE)
        assertEquals(PackageInstaller.DEVELOPER_VERIFICATION_FAILED_REASON_DEVELOPER_BLOCKED, VERIFICATION_REASON_DEVELOPER_BLOCKED)
    }

    @Test fun eachReasonHasItsOwnWords() {
        val messages = listOf(VERIFICATION_REASON_UNKNOWN, VERIFICATION_REASON_NETWORK_UNAVAILABLE, VERIFICATION_REASON_DEVELOPER_BLOCKED)
            .map(::verificationMessage)
        assertEquals(3, messages.toSet().size)
        assertEquals(verificationMessage(VERIFICATION_REASON_UNKNOWN), verificationMessage(99))
    }

    @Test fun aLinkAddsACodeWhenNothingIsHeld() = assertTrue(canRedeemFromLink(null, false, "AAA"))
    @Test fun aLinkMaySayTheSameCodeAgain() = assertTrue(canRedeemFromLink("AAA", true, "AAA"))
    @Test fun aLinkCannotReplaceACodeThatStillWorks() = assertFalse(canRedeemFromLink("AAA", true, "BBB"))
    @Test fun aLinkCanReplaceACodeThatHasRunOut() = assertTrue(canRedeemFromLink("AAA", false, "BBB"))
}
