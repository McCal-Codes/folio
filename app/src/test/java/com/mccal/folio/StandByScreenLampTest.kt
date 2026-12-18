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
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Outside a tent the lamp button makes the inner screen the light, and never the cover. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w933dp-h704dp-land")
class StandByScreenLampTest {
    @get:Rule val compose = createComposeRule()
    private val signals = mutableStateOf(StandBySignals(halfOpen = true))

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val dev: Context = object : ContextWrapper(app) { override fun getPackageName() = "com.mccal.folio.dev" }

    @After fun quiet() = IslandTester.clear(dev)

    private fun wait(quarters: Int = 8) { compose.waitForIdle(); repeat(quarters) { compose.mainClock.advanceTimeBy(250) } }

    private fun show(way: StandByWay = StandByWay.HALF_OPEN, folds: Boolean = true) {
        app.getSharedPreferences("folio", 0).edit().apply { if (folds) putFloat("fold_open_ms", 300f) else remove("fold_open_ms") }.commit()
        compose.mainClock.autoAdvance = false
        compose.setContent {
            // Robolectric's activity has no display to ask about the other screen.
            CompositionLocalProvider(LocalActivity provides null) {
                StandByOverlay(way, ready = true, pose = null, blocked = false, status = DeviceStatus(charging = true),
                    config = StandByEffectiveConfig(activePackage = true, nightMode = StandByNightMode.NEVER, tapEmptySpaceCloses = false), signals = signals.value)
            }
        }
        wait(20)
    }

    private fun lamps() = compose.onAllNodesWithTag("standby-screen-lamp")

    @Test fun `the lamp button lights this screen, and a tap brings the clock back`() {
        show()
        lamps().assertCountEquals(0)
        compose.onNodeWithTag("standby-tent-lamp").performClick()
        wait()
        compose.onNodeWithTag("standby-screen-lamp").assertIsDisplayed()
        // The clock under the light is not there for a screen reader.
        compose.onAllNodesWithTag("standby-tent-lamp").assertCountEquals(0)
        compose.onAllNodesWithTag("standby-tent-how").assertCountEquals(0)

        compose.onNodeWithTag("standby-screen-lamp").performClick()
        wait()
        lamps().assertCountEquals(0)
        compose.onNodeWithTag("standby-tent-lamp").assertIsDisplayed()
        // And on again with the next press.
        compose.onNodeWithTag("standby-tent-lamp").performClick()
        wait()
        compose.onNodeWithTag("standby-screen-lamp").assertIsDisplayed()
    }

    @Test fun `the light ends when StandBy goes to the cover`() {
        show()
        compose.onNodeWithTag("standby-tent-lamp").performClick()
        wait()
        compose.onNodeWithTag("standby-screen-lamp").assertIsDisplayed()
        compose.runOnUiThread { signals.value = StandBySignals(onCover = true, tentState = true, sideways = true, still = true) }
        wait()
        lamps().assertCountEquals(0)
    }

    @Test fun `a ringing call takes the light's place, with its buttons there to press and to hear`() {
        show()
        compose.onNodeWithTag("standby-tent-lamp").performClick()
        wait()
        compose.onNodeWithTag("standby-screen-lamp").assertIsDisplayed()
        compose.runOnUiThread { IslandTester.incomingCall(dev) }
        wait()
        lamps().assertCountEquals(0)
        compose.onNodeWithContentDescription("Accept").assertExists() // english-only
        compose.onNodeWithContentDescription("Decline").assertExists() // english-only
    }

    @Test @Config(qualifiers = "w900dp-h420dp-land")
    fun `in a tent on the cover the button says why there is no light, and lights nothing`() {
        signals.value = StandBySignals(onCover = true, tentState = true, sideways = true, still = true)
        show(StandByWay.TENT)
        compose.onNodeWithTag("standby-tent-lamp").performClick()
        wait(2)
        lamps().assertCountEquals(0)
        compose.onNodeWithTag("standby-tent-how").assertIsDisplayed()
    }

    @Test @Config(qualifiers = "w900dp-h420dp-land")
    fun `on the cover on a charger there is no lamp button`() {
        signals.value = StandBySignals(onCover = true, plugged = true, sideways = true, still = true)
        show(StandByWay.CHARGING)
        compose.onAllNodesWithTag("standby-tent-lamp").assertCountEquals(0)
    }

    @Test fun `a phone that never folds has no lamp button, as it has no light settings`() {
        show(StandByWay.CHARGING, folds = false)
        compose.onAllNodesWithTag("standby-tent-lamp").assertCountEquals(0)
    }
}
