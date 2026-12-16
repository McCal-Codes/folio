package com.mccal.folio

import android.app.Application
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.SensorEventBuilder
import org.robolectric.shadows.ShadowSensor

/** Folding runs an action once the phone is left open, closed or half open, and never for passing through. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FoldEventsTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val sensors = shadowOf(app.getSystemService(SensorManager::class.java))
    private val hinge: Sensor = ShadowSensor.newInstance(Sensor.TYPE_HINGE_ANGLE)
    private val heard = mutableListOf<FoldState>()
    private val events by lazy { FoldEvents(app) { heard += it } }

    @Before fun listen() { sensors.addSensor(hinge); events.start() }
    @After fun stop() = events.stop()

    private fun hingeAt(vararg angles: Float) = angles.forEach {
        sensors.sendSensorEventToListeners(SensorEventBuilder.newBuilder().setSensor(hinge).setValues(floatArrayOf(it)).setTimestamp(System.nanoTime()).build())
    }
    private fun listening() = sensors.listeners.any { it is FoldEvents }
    private fun rest(ms: Long = FoldEvents.REST_MS) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    @Test fun `how the phone already was is not news`() {
        hingeAt(180f); rest()
        assertEquals(emptyList<FoldState>(), heard)
    }

    @Test fun `an old reading handed over first is not a fold`() {
        hingeAt(180f, 90f); rest()
        assertEquals(emptyList<FoldState>(), heard)
    }

    @Test fun `opening past halfway counts as opened only`() {
        hingeAt(0f); rest()
        hingeAt(90f); rest(300); hingeAt(180f); rest()
        assertEquals(listOf(FoldState.UNFOLDED), heard)
    }

    @Test fun `left half open, then closed`() {
        hingeAt(180f); rest()
        hingeAt(140f, 110f, 95f); rest()
        hingeAt(60f, 0f); rest()
        assertEquals(listOf(FoldState.TENT, FoldState.COVER), heard)
    }

    @Test fun `bending it and letting it back is nothing`() {
        hingeAt(180f); rest()
        hingeAt(150f); rest(300); hingeAt(180f); rest()
        assertEquals(emptyList<FoldState>(), heard)
    }

    @Test fun `the hinge is read only while a fold event has an action`() {
        events.stop()
        IslandEvents.acquire(app)
        try {
            assertFalse("none picked", listening())
            IslandEvents.foldActionsChanged(any = true)
            assertTrue("one picked", listening())
            IslandEvents.foldActionsChanged(any = false)
            assertFalse("cleared", listening())
        } finally { IslandEvents.release() }
    }

    @Test fun `nothing comes after it stops listening`() {
        hingeAt(180f); rest()
        hingeAt(0f); events.stop(); rest()
        assertEquals(emptyList<FoldState>(), heard)
    }
}
