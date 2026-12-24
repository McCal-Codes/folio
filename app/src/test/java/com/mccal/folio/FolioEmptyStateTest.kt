package com.mccal.folio

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.ActivityNotFoundException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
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

    private class Refusing : ContextWrapper(null) {
        override fun startActivity(intent: Intent) { throw ActivityNotFoundException() }
    }
    private class Accepting : ContextWrapper(null) {
        var started: Intent? = null
        override fun startActivity(intent: Intent) { started = intent }
    }

    @Test fun startOrExplainSaysSoWhenNoAppCanOpenTheLink() {
        var told = false
        assertFalse(startOrExplain(Refusing(), Intent(Intent.ACTION_VIEW), onMissing = { told = true }))
        assertTrue(told)
    }

    @Test fun startOrExplainStaysQuietWhenSomethingOpens() {
        val context = Accepting()
        var told = false
        assertTrue(startOrExplain(context, Intent(Intent.ACTION_VIEW), onMissing = { told = true }))
        assertFalse(told)
        assertTrue(context.started?.flags?.and(Intent.FLAG_ACTIVITY_NEW_TASK) != 0)
    }

    @Test fun marketAllUnreachableNeedsEverySourceToHaveFailedWithNothingCached() {
        assertFalse(marketAllUnreachable(emptyList()))
    }
}
