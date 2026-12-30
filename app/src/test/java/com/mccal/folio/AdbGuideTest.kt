package com.mccal.folio

import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The adb guides copy their command, say "Copied" to a screen reader, and warn the makers that need one more step. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AdbGuideTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `Xiaomi, Redmi and POCO get the security settings note, other makers none`() {
        listOf("Xiaomi", "xiaomi", "Redmi", "POCO").forEach { assertEquals(R.string.adb_note_xiaomi, adbMakerNote(it)) }
        assertEquals(R.string.adb_note_xiaomi, adbMakerNote("Unknown", brand = "Redmi"))
        assertNull(adbMakerNote("samsung"))
    }

    @Test fun `copy puts the command on the clipboard and announces it`() {
        val command = "adb shell pm grant com.mccal.folio android.permission.WRITE_SECURE_SETTINGS"
        compose.setContent { AdbCommandExtras(command, "Copy command", "adb-copy") }
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("adb-copy").performClick()
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        compose.mainClock.advanceTimeBy(200)
        // Drawn invisibly on Android 13 and later, where the system shows its own confirmation, but spoken all the same.
        compose.onNodeWithTag("adb-copy-copied").assertTextEquals("Copied")
        val clip = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
            .getSystemService(android.content.ClipboardManager::class.java).primaryClip
        assertEquals(command, clip?.getItemAt(0)?.text?.toString())
        compose.mainClock.advanceTimeBy(2_500)
        compose.onNodeWithTag("adb-copy-copied").assertTextEquals("")
    }
}
