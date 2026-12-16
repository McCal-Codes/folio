package com.mccal.folio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.hardware.Sensor
import android.hardware.SensorManager
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.SensorEventBuilder
import org.robolectric.shadows.ShadowSensor
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration
import android.graphics.Color as AndroidColor

/** Close belongs to StandBy's face: it takes the night color, dims with it and moves with the burn-in shift. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w900dp-h420dp-land")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StandByCloseButtonTest {
    @get:Rule val compose = createComposeRule()
    private lateinit var view: View
    private var shift by mutableStateOf(0.dp)
    private var closed = 0

    private fun show(config: StandByEffectiveConfig) = compose.setContent {
        view = LocalView.current
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            StandByFace(
                status = DeviceStatus(battery = 83, charging = true),
                posture = StandByPosture.LANDSCAPE,
                modifier = Modifier.fillMaxSize().offset(shift, shift),
                config = config,
                onDismiss = { closed++ },
            )
        }
    }

    private fun day() = StandByEffectiveConfig(activePackage = true, nightMode = StandByNightMode.NEVER, tapEmptySpaceCloses = false)

    /** Shows the face in a dark room, so it is night whatever time the tests run. */
    private fun showAtNight(brightness: Int) {
        val context: Context = ApplicationProvider.getApplicationContext()
        val sensors = shadowOf(context.getSystemService(SensorManager::class.java))
        val light = ShadowSensor.newInstance(Sensor.TYPE_LIGHT)
        sensors.addSensor(light)
        show(day().copy(nightMode = StandByNightMode.ROOM_LIGHT, nightBrightnessPercent = brightness))
        compose.waitForIdle()
        // Dark, and still dark after the wait that keeps a passing shadow from turning the face red.
        repeat(2) {
            sensors.sendSensorEventToListeners(SensorEventBuilder.newBuilder().setSensor(light).setValues(floatArrayOf(0f)).build())
            ShadowSystemClock.advanceBy(Duration.ofMinutes(1))
        }
        compose.waitForIdle()
    }

    private fun close() = compose.onNodeWithContentDescription("Close StandBy")

    /** The brightest pixel of the drawn button. */
    private fun brightest(): Int {
        val bounds = close().fetchSemanticsNode().boundsInRoot
        val drawn = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnIdle { view.draw(Canvas(drawn)) }
        return (bounds.top.toInt() until bounds.bottom.toInt())
            .flatMap { y -> (bounds.left.toInt() until bounds.right.toInt()).map { x -> drawn.getPixel(x, y) } }
            .maxBy { AndroidColor.red(it) + AndroidColor.green(it) + AndroidColor.blue(it) }
    }

    @Test fun `the clock can be edited at night, and the night look comes back after`() {
        showAtNight(brightness = 60)
        val before = brightest()
        assertTrue("red before", AndroidColor.red(before) > AndroidColor.blue(before) + 40)
        compose.onRoot().performTouchInput { longClick(Offset(width * .25f, height * .5f)) }
        compose.waitForIdle()
        compose.onNodeWithText("Done").assertExists()
        compose.onNodeWithText("Cancel").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Done").assertDoesNotExist()
        assertEquals(before, brightest())
    }

    @Test fun `by day it is the soft white it always was, and it closes`() {
        show(day())
        val pixel = brightest()
        assertEquals(AndroidColor.red(pixel), AndroidColor.blue(pixel))
        assertTrue("red ${AndroidColor.red(pixel)}", AndroidColor.red(pixel) in 140..165) // white at 60%
        close().performClick()
        assertEquals(1, closed)
    }

    @Test fun `at night it is the night red, dimmed with the face`() {
        showAtNight(brightness = 60)
        val pixel = brightest()
        val red = AndroidColor.red(standByNightPalette("red").soft.toArgb())
        assertTrue("blue ${AndroidColor.blue(pixel)} in a red button", AndroidColor.blue(pixel) < AndroidColor.red(pixel) * .6f)
        assertEquals(red * .6f, AndroidColor.red(pixel).toFloat(), 12f)
    }

    @Test fun `at zero brightness the first touch wakes the face instead of closing it`() {
        showAtNight(brightness = 0)
        close().assertDoesNotExist()
        compose.onRoot().performTouchInput { click(Offset(width - 40f, 40f)) }
        assertEquals(0, closed)
        close().assertExists()
    }

    @Test fun `it moves with the burn-in shift`() {
        show(day())
        val before = close().getUnclippedBoundsInRoot()
        shift = 6.dp
        compose.waitForIdle()
        val after = close().getUnclippedBoundsInRoot()
        assertEquals(6f, (after.left - before.left).value, .6f)
        assertEquals(6f, (after.top - before.top).value, .6f)
    }
}
