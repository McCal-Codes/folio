package com.mccal.folio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FoldLiveAccessTest {
    private val release = FoldLiveAccess.TRUSTED.single { it.packageName == "org.foldlive" }
    private val otherKey = ByteArray(32) { 7 }

    /** Android's answer for an app signed with [certificate]. */
    private fun signed(certificate: ByteArray): (String, ByteArray) -> Boolean = { _, asked -> asked.contentEquals(certificate) }

    @Test fun theListedPackageWithItsKeyIsAllowed() {
        assertTrue(FoldLiveAccess.trusted("org.foldlive", signed(release.certificate)) { false })
    }

    @Test fun theRightPackageWithAnotherKeyIsRefused() {
        assertFalse(FoldLiveAccess.trusted("org.foldlive", signed(otherKey)) { false })
    }

    @Test fun anotherPackageWithTheRightKeyIsRefused() {
        assertFalse(FoldLiveAccess.trusted("org.example.copy", signed(release.certificate)) { false })
    }

    @Test fun anUnknownAppIsRefusedEvenWhenSignedLikeFolio() {
        assertFalse(FoldLiveAccess.trusted("org.example.app", signed(otherKey)) { true })
    }

    @Test fun aFoldLiveBuiltWithFoliosOwnKeyIsAllowed() {
        assertTrue(FoldLiveAccess.trusted("org.foldlive.test", signed(otherKey)) { true })
        assertFalse(FoldLiveAccess.trusted("org.foldlive.test", signed(otherKey)) { false })
    }

    @Test fun nothingIsSharedUnlessFoldLiveIsTheChosenAnimation() {
        assertTrue(FoldLiveAccess.shares(liveChosen = true, duetOn = false))
        assertFalse(FoldLiveAccess.shares(liveChosen = false, duetOn = false))
        assertFalse(FoldLiveAccess.shares(liveChosen = true, duetOn = true))
        assertFalse(FoldLiveAccess.shares(liveChosen = false, duetOn = true))
    }

    @Test fun theListedCertificateIsAWholeSha256() {
        FoldLiveAccess.TRUSTED.forEach { assertEquals(32, it.certificate.size) }
        assertArrayEquals(byteArrayOf(0x77, 0xBF.toByte()), release.certificate.copyOf(2))
    }
}
