package com.mccal.folio

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A finger on the cover's clock moves the light under the tent, and a tap beside it and a hold still do what they did. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w752dp-h475dp-land")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StandByTentSlideTest {
    @get:Rule val compose = createComposeRule()

    private val saved = mutableListOf<Int>()
    private val dimmer = TentDimmer(listOf(20, 40, 60, 80, 100), 100) { saved += it }
    private var closed = 0

    private fun show(light: Boolean = true) = compose.setContent {
        CompositionLocalProvider(LocalReduceMotion provides true, LocalTentDimmer provides dimmer.takeIf { light }) {
            Box(Modifier.fillMaxSize().clickable { closed++ }) {
                StandByFace(DeviceStatus(battery = 83, charging = true), StandByPosture.TENT, config = StandByEffectiveConfig(activePackage = true, nightMode = StandByNightMode.NEVER, tapEmptySpaceCloses = false))
            }
        }
    }

    private fun TouchInjectionScope.clock() = Offset(width * .25f, height * .5f)
    private fun slide(share: Float) = compose.onRoot().performTouchInput {
        down(clock())
        repeat(20) { moveBy(Offset(0f, -height * share / 20)) }
        up()
    }

    @Test fun slidingDownDimsAndUpBrightens() {
        show()
        slide(-.35f)
        compose.runOnIdle { assertEquals(listOf(60), saved) }
        slide(.35f)
        compose.runOnIdle {
            assertEquals(listOf(60, 100), saved)
            assertEquals("sliding isn't a tap", 0, closed)
        }
    }

    @Test fun itSaysHowBrightForAMoment() {
        show()
        compose.mainClock.autoAdvance = false
        slide(-.35f)
        // Twice: the redraw for where the finger stopped comes after the one for where it started.
        repeat(2) { compose.waitForIdle(); compose.mainClock.advanceTimeBy(150) }
        compose.onNodeWithText("60%").assertExists()
        compose.mainClock.advanceTimeBy(3_000)
        compose.onNodeWithText("60%").assertDoesNotExist()
    }

    @Test fun aTapBesideTheClockStillClosesAndAHoldStillEdits() {
        show()
        compose.onRoot().performTouchInput { click(Offset(width * .75f, height * .98f)) }
        compose.runOnIdle { assertEquals(1, closed) }
        compose.onRoot().performTouchInput { longClick(clock()) }
        compose.onNodeWithText("Done").assertExists()
        assertEquals(emptyList<Int>(), saved)
    }

    @Test fun withoutTheLightThereIsNothingToSlide() {
        show(light = false)
        slide(-.35f)
        compose.runOnIdle { assertEquals(100, dimmer.percent) }
    }

    @Test fun aScreenReaderCanSetIt() {
        show()
        val node = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))
        node.performSemanticsAction(SemanticsActions.SetProgress) { it(1f) }
        compose.runOnIdle { assertEquals(listOf(40), saved) }
        node.assert(SemanticsMatcher("says 40%") { "40%" in it.config[SemanticsProperties.StateDescription] })
    }

    @Test fun theLampButtonSwitchesTheLightOrSaysHowToGetIt() {
        val lit = mutableStateOf(true)
        lateinit var view: android.view.View
        fun picture(name: String) = System.getProperty("folio.clipsDir")?.let { dir ->
            val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            compose.runOnIdle { view.draw(Canvas(picture)) }
            File(dir, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        compose.setContent {
            view = LocalView.current
            CompositionLocalProvider(LocalReduceMotion provides true, LocalTentDimmer provides dimmer.takeIf { lit.value }) {
                StandByFace(DeviceStatus(battery = 83, charging = true), StandByPosture.TENT, Modifier.fillMaxSize(), onDismiss = { closed++ },
                    config = StandByEffectiveConfig(activePackage = true, nightMode = StandByNightMode.NEVER, tapEmptySpaceCloses = false))
            }
        }
        val lamp = compose.onNodeWithTag("standby-tent-lamp")
        lamp.assertIsOn().performClick()
        compose.runOnIdle { assertTrue(dimmer.off); dimmer.lit = false }
        lamp.assertIsOff()
        picture("tent-lamp-off")
        compose.runOnIdle { lit.value = false }
        compose.onNodeWithTag("standby-tent-how").assertDoesNotExist()
        compose.mainClock.autoAdvance = false
        lamp.performClick()
        repeat(2) { compose.waitForIdle(); compose.mainClock.advanceTimeBy(300) }
        compose.onNodeWithTag("standby-tent-how").assertExists()
        picture("tent-lamp-how")
        compose.mainClock.advanceTimeBy(8_000)
        compose.onNodeWithTag("standby-tent-how").assertDoesNotExist()
        assertEquals("the button isn't Close", 0, closed)
    }
}
