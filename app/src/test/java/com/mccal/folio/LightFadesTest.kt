package com.mccal.folio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/** With Android's "Remove animations" on, a screen-sized light still never jumps between black and full, or between colors (WCAG 2.3.1). */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LightFadesTest {
    private object Removed : MotionDurationScale { override val scaleFactor: Float get() = 0f }

    @get:Rule val compose = createComposeRule(Removed)
    private lateinit var view: View
    private var on by mutableStateOf(true)
    private var lamp by mutableStateOf(TentLamp(Color.White))

    private fun brightness(): Int {
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(Canvas(bitmap)) }
        val at = bitmap.getPixel(view.width / 2, view.height / 2)
        return (android.graphics.Color.red(at) + android.graphics.Color.green(at) + android.graphics.Color.blue(at)) / 3
    }

    /** The brightness after each frame of the next second and a half. */
    private fun frames(): List<Int> = List(94) { compose.mainClock.advanceTimeByFrame(); compose.waitForIdle(); brightness() }

    private fun change(what: () -> Unit): List<Int> { compose.runOnUiThread(what); compose.waitForIdle(); return frames() }

    private fun steady(what: String, seen: List<Int>) {
        val most = seen.zipWithNext { a, b -> abs(a - b) }.max()
        assertTrue("$what jumped by $most of 255: $seen", most <= 30)
    }

    @Test fun `the light comes on, changes and goes out in steps too small to flash`() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            view = LocalView.current
            Box(Modifier.fillMaxSize().background(Color.Black)) { LightLayer(on) { TentLight(lamp, night = false, nightColor = Color.Red, reduceMotion = true) } }
        }
        val first = brightness()
        assertTrue("dark to begin with: $first", first <= 30)
        val coming = listOf(first) + frames()
        steady("coming on", coming)
        assertEquals("on in the end", 255, coming.last())
        val dimmed = change { lamp = TentLamp(Color.White, brightness = .4f) }
        steady("dimming", listOf(255) + dimmed)
        assertTrue("dimmer in the end", dimmed.last() < 160)
        steady("another color", listOf(dimmed.last()) + change { lamp = TentLamp(Color.Blue, brightness = 1f) })
        steady("the room going dark", listOf(brightness()) + change { lamp = TentLamp(Color.Blue, room = 0f) })
        val before = brightness()
        val going = change { on = false }
        steady("going out", listOf(before) + going)
        assertEquals("out in the end", 0, going.last())
    }
}
