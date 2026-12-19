package com.mccal.folio

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSensor
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

/** What StandBy 2 does once its own rules meet the rest of the phone: the charger, other apps, TalkBack, other languages. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StandByBehaviorsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `a slide brings back a light that turned itself off`() {
        val dimmer = TentDimmer(listOf(50, 100), 100) { }
        var lamp = TentLamp(Color.White)
        val config = StandByEffectiveConfig(activePackage = true)
        compose.mainClock.autoAdvance = false
        compose.setContent { lamp = rememberTentLamp(true, config, charging = false, dimmer = dimmer) }
        compose.mainClock.advanceTimeByFrame()
        assertTrue(lamp.lit)
        android.os.SystemClock.setCurrentTimeMillis(android.os.SystemClock.elapsedRealtime() + 31 * 60_000L)
        compose.mainClock.advanceTimeBy(2_500)
        assertFalse("Never, off the charger, is half an hour", lamp.lit)
        compose.runOnUiThread { dimmer.start(); dimmer.end(); androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications() }
        compose.mainClock.advanceTimeBy(1_500)
        assertEquals(1f, lamp.left)
    }

    @Test fun `a tent starts the light's time over, also when the lamp was on before it`() {
        val dimmer = TentDimmer(listOf(50, 100), 100) { }
        var lamp = TentLamp(Color.White)
        val tent = androidx.compose.runtime.mutableStateOf(false)
        val config = StandByEffectiveConfig(activePackage = true)
        compose.mainClock.autoAdvance = false
        compose.setContent { lamp = rememberTentLamp(true, config, charging = false, dimmer = dimmer, tent = tent.value) }
        compose.mainClock.advanceTimeByFrame()
        android.os.SystemClock.setCurrentTimeMillis(android.os.SystemClock.elapsedRealtime() + 28 * 60_000L)
        compose.mainClock.advanceTimeBy(2_500)
        assertTrue("fading by now: ${lamp.left}", lamp.left in .1f.. .6f)
        compose.runOnUiThread { tent.value = true; androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications() }
        compose.mainClock.advanceTimeBy(1_500)
        assertEquals(1f, lamp.left)
    }

    @Test fun `the room light sensor is off while another app is in front`() {
        val app = RuntimeEnvironment.getApplication()
        val sensors = shadowOf(app.getSystemService(android.hardware.SensorManager::class.java))
        sensors.addSensor(ShadowSensor.newInstance(android.hardware.Sensor.TYPE_LIGHT))
        val owner = object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry.createUnsafe(this)
        }
        owner.lifecycle.currentState = Lifecycle.State.RESUMED
        compose.setContent {
            androidx.compose.runtime.CompositionLocalProvider(LocalLifecycleOwner provides owner) { rememberRoomLightNight(enabled = true, initialNight = false) }
        }
        compose.waitForIdle()
        assertEquals(1, sensors.listeners.size)
        compose.runOnUiThread { owner.lifecycle.currentState = Lifecycle.State.CREATED }
        assertEquals(0, sensors.listeners.size)
        compose.runOnUiThread { owner.lifecycle.currentState = Lifecycle.State.RESUMED }
        assertEquals(1, sensors.listeners.size)
    }

    @Test fun `the alarm panel is a pane with the alarm's name`() {
        val alarm = RingingAlarm(key = "a", packageName = "clock", title = "Wake up", buttons = emptyList(), shownLocked = true)
        compose.setContent {
            Box(Modifier.size(400.dp).clickable { }) { StandByAlarmPanel(alarm, false, false, Color.White, Color.Gray, Color.Black, Modifier) {} }
        }
        compose.onNodeWithTag("standby-alarm").assert(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "Wake up"))
    }

    @Test fun `the second city is one with another time`() {
        val at = Instant.parse("2026-12-17T12:00:00Z")
        assertEquals("Asia/Tokyo", standByOtherCity(ZoneId.of("America/Chicago"), at).id)
        assertEquals("America/New_York", standByOtherCity(ZoneId.of("Asia/Tokyo"), at).id)
        assertEquals("Seoul has Tokyo's time", "America/New_York", standByOtherCity(ZoneId.of("Asia/Seoul"), at).id)
        assertEquals("New York", cityName(ZoneId.of("America/New_York")))
    }

    @Test fun `a day and a time follow the phone's language`() {
        val at = LocalDateTime.of(2026, 12, 15, 7, 30)
        val before = Locale.getDefault()
        try {
            Locale.setDefault(Locale.US)
            assertEquals("Tue 7:30 AM", dayAndTime(at, is24 = false).replace(' ', ' ').replace(",", ""))
            assertEquals("Tue 07:30", dayAndTime(at, is24 = true).replace(",", ""))
            Locale.setDefault(Locale.KOREA)
            assertTrue(dayAndTime(at, is24 = false), dayAndTime(at, is24 = false).let { it.indexOf("오전") in 0 until it.indexOf("7:30") })
        } finally {
            Locale.setDefault(before)
        }
    }
}
