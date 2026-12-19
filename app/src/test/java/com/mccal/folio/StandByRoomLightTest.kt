package com.mccal.folio

import android.app.Application
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.SensorEventBuilder
import org.robolectric.shadows.ShadowSensor

/** The tent light that follows the room: how far it goes, that its own glow can't drive it, and that a hand over the phone doesn't move it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StandByRoomLightTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `a dark room is the dimmest, a lit one is as set, and each doubling is the same step`() {
        assertEquals(0f, roomLevel(0f), 0f)
        assertEquals("the light's own glow counts as dark", 0f, roomLevel(3f), 0f)
        assertEquals(1f, roomLevel(ROOM_BRIGHT_LUX), 0f)
        assertEquals(1f, roomLevel(50_000f), 0f)
        assertEquals(roomLevel(40f) - roomLevel(20f), roomLevel(80f) - roomLevel(40f), .001f)
        assertEquals("as bright as it was set", 1f, roomDims(1f), .001f)
        assertTrue("still a light", roomDims(0f) > .2f)
    }

    /** The light adds to what the sensor reads, so from any start it has to settle, not climb to full in a dark room or swing back and forth. */
    @Test fun `the light's own glow settles`() {
        for (room in listOf(0f, 2f, 5f, 20f, 100f)) for (glow in listOf(3f, 10f, 40f, 200f)) {
            fun after(start: Float) = generateSequence(start) { level -> roomStep(room + glow * roomDims(level)) }.take(30).toList()
            val up = after(0f)
            val down = after(1f)
            assertEquals("room $room, glow $glow: ${up.takeLast(3)}", up[28], up[29], 0f)
            assertTrue("only ever one way: $up", up.zipWithNext().all { (a, b) -> b >= a })
            assertTrue("from bright, too: $down", down.zipWithNext().all { (a, b) -> b <= a })
        }
        assertEquals("the glow of a real Fold in a dark room changes nothing", 0f, roomStep(0f + 3f), 0f)
    }

    @Test fun `white light warms in the dark, and a color you picked stays`() {
        val dark = TentLamp(Color.White, room = 0f, warms = true)
        val shown = tentLightShown(dark, 0f, Color.Red)
        assertTrue("less blue than red: $shown", shown.blue < shown.red)
        val blue = tentLightShown(TentLamp(Color.Blue, room = 0f), 0f, Color.Red)
        assertEquals("no red in a blue light", 0f, blue.red, .05f)
        assertTrue("dimmer", blue.luminance() < tentLightShown(TentLamp(Color.Blue), 0f, Color.Red).luminance())
        fun warms(color: String, clock: String = "white") = tentLampOf(StandByEffectiveConfig(activePackage = true, saved = mapOf("tentColor" to color, "clockColor" to clock), clockColor = clock)).warms
        assertTrue(warms("white"))
        assertTrue(warms("warm"))
        assertTrue("a white clock's light is a lamp's", warms("clock"))
        assertFalse(warms("mint"))
    }

    @Test fun `the night look isn't dimmed a second time`() {
        val night = Color.Red
        assertEquals(tentLightShown(TentLamp(Color.White), 1f, night), tentLightShown(TentLamp(Color.White, room = 0f, warms = true), 1f, night))
        assertNotEquals(tentLightShown(TentLamp(Color.White), 0f, night), tentLightShown(TentLamp(Color.White, room = 0f), 0f, night))
    }

    @Test fun `it starts dark, fits the room, and a hand passing over changes nothing`() {
        val sensors = shadowOf(ApplicationProvider.getApplicationContext<Application>().getSystemService(SensorManager::class.java))
        val sensor = ShadowSensor.newInstance(Sensor.TYPE_LIGHT)
        sensors.addSensor(sensor)
        fun lux(value: Float) {
            val event: SensorEvent = SensorEventBuilder.newBuilder().setSensor(sensor).setValues(floatArrayOf(value)).setTimestamp(1).build()
            compose.runOnUiThread { sensors.sendSensorEventToListeners(event) }
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
        }
        var want by mutableStateOf(true)
        var step = -1f
        compose.mainClock.autoAdvance = false
        compose.setContent { step = rememberRoomStep(want) }
        compose.waitForIdle()
        assertEquals("before the sensor speaks", 0f, step, 0f)
        lux(500f)
        compose.mainClock.advanceTimeBy(50)
        compose.waitForIdle()
        assertEquals("the first reading counts at once", 1f, step, 0f)
        lux(0f)
        compose.mainClock.advanceTimeBy(700)
        lux(500f)
        compose.mainClock.advanceTimeBy(3_000)
        compose.waitForIdle()
        assertEquals("a hand", 1f, step, 0f)
        lux(0f)
        compose.mainClock.advanceTimeBy(3_000)
        compose.waitForIdle()
        assertEquals("the room went dark", 0f, step, 0f)
        lux(500f)
        compose.mainClock.advanceTimeBy(3_000)
        compose.runOnUiThread { want = false }
        compose.mainClock.advanceTimeBy(3_000)
        compose.waitForIdle()
        assertEquals("a light going out keeps its level", 1f, step, 0f)
        lux(0f)
        compose.mainClock.advanceTimeBy(3_000)
        compose.waitForIdle()
        assertEquals("and nothing listens any more", 1f, step, 0f)
    }
}
