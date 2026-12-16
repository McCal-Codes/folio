package com.mccal.folio

import android.view.WindowManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** StandBy goes above Android's alarm pop-up only while it is the screen in front and something rings. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StandByCoverTest {
    @get:Rule val compose = createComposeRule()

    private var active by mutableStateOf(true)
    private var resumed by mutableStateOf(true)
    private var ringing by mutableStateOf(false)
    private var onTop = false

    private fun watch() {
        compose.mainClock.autoAdvance = false
        compose.setContent { onTop = rememberStandByOnTop(active, resumed, ringing) }
        // The first look holds it for nothing: settle past the linger.
        compose.mainClock.advanceTimeBy(STANDBY_COVER_LINGER_MS + 100)
    }
    private fun settle(ms: Long = 50) { compose.waitForIdle(); compose.mainClock.advanceTimeBy(ms) }

    @Test fun `nothing is drawn on top until an alarm rings`() {
        watch()
        assertFalse(onTop)
        ringing = true; settle()
        assertTrue(onTop)
    }

    @Test fun `it stays a moment after the alarm while the pop-up slides away, then goes`() {
        watch()
        ringing = true; settle()
        ringing = false; settle(STANDBY_COVER_LINGER_MS / 2)
        assertTrue(onTop)
        settle(STANDBY_COVER_LINGER_MS)
        assertFalse(onTop)
    }

    @Test fun `never over another app, and gone at once when StandBy is closed`() {
        watch()
        ringing = true; settle()
        resumed = false; settle()
        assertFalse(onTop)
        resumed = true; settle()
        assertTrue(onTop)
        active = false; settle()
        assertFalse(onTop)
    }

    private var alarm by mutableStateOf<String?>(null)
    private val pressed = mutableStateOf<String?>(null)
    private fun watchPresses() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            val ignored = rememberAlarmIgnored(alarm, pressed)
            onTop = rememberStandByOnTop(true, true, alarm != null && !ignored)
        }
        compose.mainClock.advanceTimeBy(STANDBY_COVER_LINGER_MS + 100)
    }
    private val uncovered = ALARM_ANSWER_MS + STANDBY_COVER_LINGER_MS + 200

    @Test fun `an alarm that rings on after its button was pressed gets its own pop-up back, until it ends`() {
        watchPresses()
        alarm = "a"; settle(uncovered)
        assertTrue("nothing pressed yet", onTop)
        pressed.value = "a"; settle(ALARM_ANSWER_MS / 2)
        assertTrue("time to answer", onTop)
        settle(uncovered)
        assertFalse(onTop)
        alarm = null; settle()
        assertFalse("not back over the pop-up as it leaves", onTop)
        alarm = "b"; settle()
        assertTrue("the next alarm starts afresh", onTop)
    }

    @Test fun `a snoozed alarm ringing again under the same key isn't taken for one that ignored Snooze`() {
        watchPresses()
        alarm = "a"; settle()
        pressed.value = "a"; settle(ALARM_ANSWER_MS / 3)
        alarm = null; settle()
        alarm = "a"; settle(uncovered)
        assertTrue(onTop)
    }

    @Test fun `without the gestures service nothing is drawn and the pop-up shows`() {
        assertNull(SystemShadeAccessibilityService.drawOnTop { error("no view is made") })
    }

    @Test fun `the window takes touches but not Back`() {
        val flags = standByOnTopParams().flags
        assertEquals(0, flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
        assertTrue(flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE != 0)
    }
}
