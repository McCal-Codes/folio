package com.mccal.folio

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** StandBy is drawn over the Home Screen. While it is up, no touch on it may reach what is behind it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w900dp-h420dp-land")
class StandByTouchTest {
    @get:Rule val compose = createComposeRule()
    private val reached = mutableListOf<String>()
    private var showing = false

    @OptIn(ExperimentalFoundationApi::class)
    private fun show(config: StandByEffectiveConfig) {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            Box(Modifier.fillMaxSize()) {
                // Stands in for Home: it answers a tap, a hold and a drag anywhere.
                Box(Modifier.fillMaxSize().pointerInput(Unit) { detectDragGestures { _, _ -> reached += "drag" } }
                    .combinedClickable(onLongClick = { reached += "hold" }) { reached += "tap" })
                // Robolectric's activity has no display to ask about the other screen.
                CompositionLocalProvider(LocalActivity provides null) {
                    StandByOverlay(StandByWay.CHARGING, ready = true, pose = null, blocked = false, status = DeviceStatus(),
                        onShowing = { showing = it }, config = config)
                }
            }
        }
        repeat(20) { compose.mainClock.advanceTimeBy(250) }
        assertTrue("StandBy is up", showing)
    }

    /** The middle, both halves' empty edges, and the corners. */
    private val spots = listOf(.5f to .5f, .02f to .5f, .98f to .97f, .5f to .03f, .5f to .97f, .03f to .03f, .25f to .9f, .75f to .9f)

    private fun touchEverywhere(after: () -> Unit = {}) = spots.forEach { (x, y) ->
        val at = { w: Int, h: Int -> Offset(w * x, h * y) }
        compose.onRoot().performTouchInput { longClick(at(width, height), durationMillis = 1_200) }
        compose.mainClock.advanceTimeBy(300)
        compose.onRoot().performTouchInput { swipe(at(width, height), Offset(width * .5f, height * .3f), 200) }
        compose.mainClock.advanceTimeBy(300)
        compose.onRoot().performTouchInput { click(at(width, height)) }
        compose.mainClock.advanceTimeBy(300)
        after()
    }

    @Test fun `holding, tapping or dragging on StandBy 2 never reaches Home`() {
        show(StandByEffectiveConfig(activePackage = true, tapEmptySpaceCloses = false))
        touchEverywhere()
        assertEquals(emptyList<String>(), reached)
        assertTrue("an empty spot doesn't close it", showing)
    }

    @Test fun `holding on the first StandBy never reaches Home`() {
        show(StandByEffectiveConfig.LEGACY_0_6_9)
        compose.onRoot().performTouchInput { down(Offset(width * .02f, height * .5f)); advanceEventTime(1_200) }
        compose.mainClock.advanceTimeBy(1_200)
        assertEquals(emptyList<String>(), reached)
    }
}
