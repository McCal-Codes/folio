package com.mccal.folio

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.DayOfWeek
import java.util.Locale

/** StandBy 2 uses the room it has: a larger clock on a larger screen, and nothing lost when the phone is turned. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w720dp-h800dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StandByFitsScreenTest {
    @get:Rule val compose = createComposeRule()
    private var posture by mutableStateOf(StandByPosture.TABLETOP)

    private var standBy2 by mutableStateOf(true)

    private fun show() = compose.setContent {
        CompositionLocalProvider(LocalReduceMotion provides true) {
            StandByFace(DeviceStatus(battery = 83), posture,
                config = StandByEffectiveConfig(activePackage = standBy2, clockLook = StandByClockLook.BOLD, nightMode = StandByNightMode.NEVER))
        }
    }
    /** The clock, which says the time in one piece, and only once. */
    private fun clockWidth() = compose.onNode(SemanticsMatcher("says the time") { node ->
        node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { Regex("""\d{1,2}:\d{2}.*""", RegexOption.DOT_MATCHES_ALL).matches(it) }
    }).getUnclippedBoundsInRoot().let { it.right - it.left }

    @Test fun `the clock's size follows the room, never below what it was`() {
        assertEquals("half of an outside screen", 1f, standByClockScale(450f, 420f))
        assertEquals("a Flip's cover", 1f, standByClockScale(360f, 180f))
        assertTrue(standByClockScale(720f, 330f) > 1.5f)
        assertEquals(STANDBY_CLOCK_MAX, standByClockScale(2000f, 2000f))
    }

    @Test fun `the clock is larger on the open screen, and the first StandBy keeps its own`() {
        show()
        val large = clockWidth()
        standBy2 = false
        compose.waitForIdle()
        assertTrue("$large against ${clockWidth()}", large > clockWidth() * 1.4f)
    }

    @Test fun `turning the phone keeps the clock that was picked, for the posture it was picked in`() {
        show()
        compose.onRoot().performTouchInput { longClick(Offset(width * .5f, height * .22f)) }
        compose.waitForIdle()
        compose.onNodeWithText("Thin").performClick()
        compose.waitForIdle()
        posture = StandByPosture.PORTRAIT
        compose.waitForIdle()
        compose.onNodeWithText("Done").assertExists()
        posture = StandByPosture.TABLETOP
        compose.waitForIdle()
        compose.onNodeWithText("Thin").assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))
    }

    @Test fun `without access to the calendar, the cards say nothing about events`() {
        show()
        compose.onNodeWithText("No upcoming events").assertDoesNotExist()
        compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "1 of 2")).performClick()
        compose.waitForIdle()
        compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "2 of 2")).assertExists()
    }

    @Test fun `a month is shown only where a whole one fits`() {
        assertEquals(StandByCard.entries, standByCards(calendar = true, height = 364f))
        assertEquals(listOf(StandByCard.UP_NEXT, StandByCard.VITALS), standByCards(calendar = true, height = 158f))
        assertEquals(listOf(StandByCard.VITALS), standByCards(calendar = false, height = 158f))
        // Each of the two switches takes away only its own cards.
        assertEquals(listOf(StandByCard.MONTH, StandByCard.VITALS), standByCards(calendar = false, height = 364f))
        assertEquals(listOf(StandByCard.UP_NEXT), standByCards(calendar = true, height = 364f, info = false))
        assertTrue(standByCards(calendar = false, height = 364f, info = false).isEmpty())
    }

    @Test fun `a week starts on the day the region starts it`() {
        assertEquals(DayOfWeek.SUNDAY, standByWeek(Locale.US).first())
        assertEquals(DayOfWeek.MONDAY, standByWeek(Locale.GERMANY).first())
        assertEquals(DayOfWeek.entries.toSet(), standByWeek(Locale.US).toSet())
    }
}
