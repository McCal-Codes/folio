package com.mccal.folio

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.DpRect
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

/**
 * Where something is, in the dp of the whole screen. The usual call answers in the dp of the node itself, which StandBy scales, so
 * two of its answers can't be compared. These tests run at one pixel per dp.
 */
internal fun SemanticsNodeInteraction.placed(): DpRect = fetchSemanticsNode().run {
    DpRect(positionInRoot.x.dp, positionInRoot.y.dp, (positionInRoot.x + size.width).dp, (positionInRoot.y + size.height).dp)
}

/** A call in StandBy: who it is and large buttons, in the place of the cards beside the clock. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w900dp-h420dp-land")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StandByCallTest {
    @get:Rule val compose = createComposeRule()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val dev: Context = object : ContextWrapper(app) { override fun getPackageName() = "com.mccal.folio.dev" }

    @After fun quiet() {
        IslandTester.clear(dev)
        android.provider.Settings.Secure.putInt(app.contentResolver, "lock_screen_show_notifications", 1)
    }

    private fun show(locked: Boolean = false, posture: StandByPosture = StandByPosture.LANDSCAPE,
        config: StandByEffectiveConfig = StandByEffectiveConfig(activePackage = true, nightMode = StandByNightMode.NEVER), call: (Context) -> Unit = { IslandTester.incomingCall(it) }) {
        compose.mainClock.autoAdvance = false
        call(dev)
        compose.setContent {
            CompositionLocalProvider(LocalReduceMotion provides true) { StandByFace(DeviceStatus(battery = 83), posture, config = config, locked = locked) }
        }
        repeat(10) { compose.mainClock.advanceTimeBy(100) }
    }
    private fun calls() = compose.onAllNodesWithTag("standby-call")

    private fun allOnScreen() {
        val face = compose.onRoot().placed()
        val card = compose.onNodeWithTag("standby-call").placed()
        assertTrue("$card in $face", card.top >= 0.dp && card.bottom <= face.height && card.right <= face.width)
        for (button in listOf("Decline", "Accept")) {
            val bounds = compose.onNodeWithContentDescription(button).placed()
            assertTrue("$button is large: $bounds", bounds.width >= 64.dp && bounds.height >= 64.dp)
        }
    }

    @Test fun `a ringing call shows who it is and both buttons`() {
        show()
        compose.onNodeWithText("Alex Example").assertExists()
        compose.onNodeWithText("Incoming call").assertExists()
        allOnScreen()
    }

    @Test @Config(qualifiers = "w720dp-h700dp") fun `it fits on the flat half`() { show(posture = StandByPosture.TABLETOP); allOnScreen() }

    @Test @Config(qualifiers = "w412dp-h960dp") fun `it fits upright`() { show(posture = StandByPosture.PORTRAIT); allOnScreen() }

    @Test fun `what is beside the clock grows with its room, never shrinks, and stops at its largest`() {
        assertEquals(1f, standByRoomScale(300f, 200f))
        assertEquals(1f, standByRoomScale(450f, 372f))
        assertTrue(standByRoomScale(600f, 500f) > 1.2f)
        assertEquals(1f, standByRoomScale(900f, 300f))
        assertEquals(STANDBY_ROOM_MAX, standByRoomScale(1200f, 1200f))
    }

    @Test fun `a locked phone that hides notifications doesn't say who`() {
        android.provider.Settings.Secure.putInt(app.contentResolver, "lock_screen_show_notifications", 0)
        show(locked = true)
        compose.onAllNodesWithText("Alex Example").assertCountEquals(0)
        compose.onNodeWithText("Incoming call").assertExists()
        allOnScreen()
    }

    @Test fun `an answered call can be ended`() {
        show { IslandTester.ongoingCall(it) }
        compose.onNodeWithText("Alex Example").assertExists()
        compose.onNodeWithContentDescription("End").assertExists()
        compose.onAllNodesWithText("Incoming call").assertCountEquals(0)
    }

    @Test fun `StandBy without its package stays as it was`() {
        show(config = StandByEffectiveConfig.LEGACY_0_6_9)
        calls().assertCountEquals(0)
    }
}
