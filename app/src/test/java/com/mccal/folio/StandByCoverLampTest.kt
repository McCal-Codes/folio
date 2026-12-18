package com.mccal.folio

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A phone shut first and then stood up as a tent: its inside stays off, so the lamp button makes the cover the light. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w900dp-h420dp-land")
class StandByCoverLampTest {
    @get:Rule val compose = createComposeRule()
    private val signals = mutableStateOf(StandBySignals(onCover = true, tentState = true, sideways = true, still = true))

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val dev: Context = object : ContextWrapper(app) { override fun getPackageName() = "com.mccal.folio.dev" }

    @After fun quiet() = IslandTester.clear(dev)

    private fun wait(quarters: Int = 8) { compose.waitForIdle(); repeat(quarters) { compose.mainClock.advanceTimeBy(250) } }

    private fun show() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            // Robolectric's activity has no display to ask about the other screen.
            CompositionLocalProvider(LocalActivity provides null) {
                StandByOverlay(StandByWay.TENT, ready = true, pose = null, blocked = false, status = DeviceStatus(charging = true),
                    config = StandByEffectiveConfig(activePackage = true, nightMode = StandByNightMode.NEVER, tapEmptySpaceCloses = false), signals = signals.value)
            }
        }
        wait(20)
    }

    private fun lamps() = compose.onAllNodesWithTag("standby-cover-lamp")

    @Test fun `the lamp button lights the cover, and a tap brings the clock back`() {
        show()
        lamps().assertCountEquals(0)
        compose.onNodeWithTag("standby-tent-lamp").performClick()
        wait()
        compose.onNodeWithTag("standby-cover-lamp").assertIsDisplayed()
        // The clock under the light is not there for a screen reader.
        compose.onAllNodesWithTag("standby-tent-lamp").assertCountEquals(0)
        compose.onAllNodesWithTag("standby-tent-how").assertCountEquals(0)

        compose.onNodeWithTag("standby-cover-lamp").performClick()
        wait()
        lamps().assertCountEquals(0)
        compose.onNodeWithTag("standby-tent-lamp").assertIsDisplayed()
        // And on again with the next press.
        compose.onNodeWithTag("standby-tent-lamp").performClick()
        wait()
        compose.onNodeWithTag("standby-cover-lamp").assertIsDisplayed()
    }

    @Test fun `the light ends with the tent`() {
        show()
        compose.onNodeWithTag("standby-tent-lamp").performClick()
        wait()
        compose.onNodeWithTag("standby-cover-lamp").assertIsDisplayed()
        compose.runOnUiThread { signals.value = signals.value.copy(tentState = false) }
        wait()
        lamps().assertCountEquals(0)
    }

    @Test fun `a ringing call takes the light's place, with its buttons there to press and to hear`() {
        show()
        compose.onNodeWithTag("standby-tent-lamp").performClick()
        wait()
        compose.onNodeWithTag("standby-cover-lamp").assertIsDisplayed()
        compose.runOnUiThread { IslandTester.incomingCall(dev) }
        wait()
        lamps().assertCountEquals(0)
        compose.onNodeWithContentDescription("Accept").assertExists() // english-only
        compose.onNodeWithContentDescription("Decline").assertExists() // english-only
    }

    @Test fun `only StandBy in a tent on the cover offers it, and not while the inside is lit`() {
        fun offered(up: Boolean = true, cover: Boolean = true, tent: Boolean = true, wanted: Boolean = true, inner: Boolean = false) = coverLampOffered(up, cover, tent, wanted, inner)
        assertTrue(offered())
        assertFalse(offered(up = false))
        assertFalse(offered(cover = false))
        assertFalse(offered(tent = false))
        assertFalse(offered(wanted = false))
        assertFalse(offered(inner = true))
    }
}
