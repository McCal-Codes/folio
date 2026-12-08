package com.mccal.folio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FolioEmptyStateTest {
    @Test fun libraryEmptyTellsFailedFromEmpty() {
        assertEquals(LibraryEmpty.LOADING, libraryEmptyKind(true, null, 0))
        assertEquals(LibraryEmpty.FAILED, libraryEmptyKind(false, "x", 0))
        assertEquals(LibraryEmpty.NONE, libraryEmptyKind(false, null, 0))
        assertEquals(LibraryEmpty.NONE, libraryEmptyKind(false, "x", 3))
    }

    @Test fun notificationClockIsCappedAtLargeText() {
        assertTrue(cappedTextSize(NOTIFICATION_CLOCK_SP.toFloat(), 2f) * 2f <= NOTIFICATION_CLOCK_SP * CHROME_TEXT_CAP + .01f)
    }
}
