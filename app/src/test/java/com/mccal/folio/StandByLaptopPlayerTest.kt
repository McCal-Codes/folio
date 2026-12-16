package com.mccal.folio

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Leaning like a laptop, the half that lies flat is a large player: buttons to hit without looking. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w720dp-h700dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StandByLaptopPlayerTest {
    @get:Rule val compose = createComposeRule()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val dev: Context = object : ContextWrapper(app) { override fun getPackageName() = "com.mccal.folio.dev" }
    private var closed = 0

    @After fun quiet() = IslandTester.clear(dev)

    private fun play(posture: StandByPosture, player: StandByPlayerStyle = StandByPlayerStyle.CARD) {
        compose.mainClock.autoAdvance = false
        IslandTester.music(dev)
        compose.setContent {
            CompositionLocalProvider(LocalReduceMotion provides true) {
                StandByFace(DeviceStatus(battery = 83), posture, onDismiss = { closed++ },
                    config = StandByEffectiveConfig(activePackage = true, nightMode = StandByNightMode.NEVER, playerStyle = player, tapEmptySpaceCloses = false))
            }
        }
        repeat(20) { if (compose.onAllNodesWithContentDescription("Pause").fetchSemanticsNodes().isEmpty()) compose.mainClock.advanceTimeByFrame() }
    }
    private fun pressable(button: String) = compose.onNodeWithContentDescription(button).getUnclippedBoundsInRoot()

    private fun fits() {
        val face = compose.onRoot().getUnclippedBoundsInRoot()
        val (back, play, next) = listOf("Previous track", "Pause", "Next track").map(::pressable)
        assertTrue("Play is big: $play", play.width >= 88.dp && play.height >= 88.dp)
        assertTrue("skipping is big: $back $next", back.width >= 72.dp && next.width >= 72.dp)
        assertTrue("apart from each other: $back $play $next", back.right <= play.left && play.right <= next.left)
        val song = compose.onNodeWithText("Example Song", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("all of it is on the flat half: $song to $play in $face", song.top >= face.height / 2 && play.bottom <= face.height)
    }

    @Test fun `on a Fold the player fills the flat half`() { play(StandByPosture.TABLETOP); fits() }

    @Test @Config(qualifiers = "w412dp-h960dp") fun `it fits on a Flip`() { play(StandByPosture.TABLETOP); fits() }

    @Test @Config(qualifiers = "w900dp-h420dp-land") fun `elsewhere the player keeps its size`() {
        play(StandByPosture.LANDSCAPE)
        assertEquals(48.dp, pressable("Pause").width)
    }

    @Test fun `the one-line player stays one line`() {
        play(StandByPosture.TABLETOP, StandByPlayerStyle.COMPACT)
        assertEquals(48.dp, pressable("Pause").width)
    }

    @Test fun `setting the phone down presses nothing`() {
        play(StandByPosture.TABLETOP)
        compose.onNodeWithText("Example Song").performTouchInput { click() }
        compose.mainClock.advanceTimeBy(100)
        assertEquals("just set down", 0, closed)
        compose.mainClock.advanceTimeBy(SETTLE_MS)
        compose.onNodeWithText("Example Song").performTouchInput { click() }
        compose.mainClock.advanceTimeBy(100)
        assertEquals("a moment later", 1, closed)
    }
}
