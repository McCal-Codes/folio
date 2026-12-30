package com.mccal.folio

import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Folio Dev's StandBy pause takes StandBy down by itself, even while its way in is still there (as the tent's lamp keeps it
 * up with no way in), and StandBy comes back the usual way once the pause ends.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w900dp-h420dp-land")
class StandByPauseOverlayTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `a pause takes StandBy down however it is held up, and it comes back after`() {
        val paused = mutableStateOf(false)
        val way = mutableStateOf<StandByWay?>(StandByWay.CHARGING)
        var showing = false
        compose.mainClock.autoAdvance = false
        compose.setContent {
            // Robolectric's activity has no display to ask about the other screen.
            CompositionLocalProvider(LocalActivity provides null) {
                StandByOverlay(way.value, ready = true, pose = null, blocked = false, status = DeviceStatus(),
                    onShowing = { showing = it }, paused = paused.value)
            }
        }
        repeat(20) { compose.mainClock.advanceTimeBy(250) }
        assertTrue("StandBy is up", showing)
        compose.mainClock.autoAdvance = true

        compose.runOnUiThread { paused.value = true } // its way in and readiness are left as they are: the pause alone takes it down
        compose.waitForIdle()
        repeat(8) { compose.mainClock.advanceTimeBy(250) }
        assertFalse("the pause takes StandBy down", showing)

        // As MainActivity does: while paused StandBy has no way in, and the way comes back when the pause ends.
        compose.runOnUiThread { way.value = null }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(250)
        compose.runOnUiThread { paused.value = false; way.value = StandByWay.CHARGING }
        compose.waitForIdle()
        repeat(20) { compose.mainClock.advanceTimeBy(250) }
        assertTrue("StandBy comes back once the pause ends", showing)
    }
}
