package com.mccal.folio

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Teaching StandBy a stand: what is saved, what is refused, and when a taught stand starts StandBy. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class StandByStandsTest {
    @get:Rule val compose = createComposeRule()

    /** A charger that holds the phone upright, leaning back a little. */
    private val upright = StandAngle.of(.1f, 9.2f, 3.4f)!!

    private fun teach(saved: List<StandAngle> = emptyList(), untilMs: Long = 10_000, reading: (Long) -> Triple<Float, Float, Float>): StandLesson? {
        val teacher = StandTeacher(saved)
        for (t in 0..untilMs step 100) reading(t).let { (x, y, z) -> teacher.add(x, y, z, t) }?.let { return it }
        return null
    }

    private fun feed(tracker: StillnessTracker, x: Float, y: Float, z: Float, from: Long, to: Long, jitter: Float = 0f): MotionState {
        var state = MotionState()
        for ((i, t) in (from..to step 100).withIndex()) state = tracker.add(x + if (i % 2 == 0) jitter else -jitter, y, z, t)
        return state
    }

    @Test fun `an upright stand is saved once the phone has been let go`() {
        val lesson = teach { t -> if (t < 4_000) Triple(3f, 5f + t / 1000f, 2f) else Triple(.1f, 9.2f, 3.4f) }
        assertTrue("$lesson", lesson is StandLesson.Saved)
        assertTrue((lesson as StandLesson.Saved).stand.degreesTo(upright) < 1f)
    }

    @Test fun `the hand that tapped the button isn't the stand`() {
        assertNull(teach(untilMs = StandTeacher.HANDS_MS) { Triple(.1f, 9.2f, 3.4f) })
    }

    @Test fun `lying flat is refused, or StandBy would start on any table`() {
        assertEquals(StandLesson.TooFlat, teach { Triple(.2f, .3f, 9.8f) })
        assertEquals("face down too", StandLesson.TooFlat, teach { Triple(.2f, .3f, -9.8f) })
    }

    @Test fun `an angle that already works saves nothing`() {
        assertEquals("on its side", StandLesson.AlreadyWorks, teach { Triple(9.6f, .3f, 1.5f) })
        assertEquals("taught before", StandLesson.AlreadyWorks, teach(listOf(upright)) { Triple(.1f, 9.2f, 3.4f) })
    }

    @Test fun `a phone that never settles gives up`() {
        val lesson = teach(untilMs = 60_000) { t -> Triple(if (t / 100 % 2 == 0L) 2f else -2f, 9f, 2f) }
        assertEquals(StandLesson.NeverSettled, lesson)
    }

    @Test fun `a taught stand starts StandBy on a charger, and not without being taught`() {
        val ways = StandByWays(halfOpen = true, charging = true, tent = true)
        val before = feed(StillnessTracker(), .1f, 9.2f, 3.4f, 0, 3_000)
        assertNull(standByWay(ways, StandBySignals(plugged = true, sideways = before.sideways, still = before.still, onStand = before.onStand)))
        val after = feed(StillnessTracker(stands = listOf(upright)), .1f, 9.2f, 3.4f, 0, 3_000)
        assertEquals(StandByWay.CHARGING, standByWay(ways, StandBySignals(plugged = true, sideways = after.sideways, still = after.still, onStand = after.onStand)))
        assertNull("off the charger it stays off unless that is turned on",
            standByWay(ways, StandBySignals(plugged = false, still = true, onStand = true)))
    }

    @Test fun `a phone held upright to read isn't on the stand`() {
        assertFalse(feed(StillnessTracker(stands = listOf(upright)), .1f, 9.2f, 3.4f, 0, 5_000, jitter = .4f).onStand)
    }

    @Test fun `a tap doesn't end it, picking the phone up does`() {
        val tracker = StillnessTracker(stands = listOf(upright))
        assertTrue(feed(tracker, .1f, 9.2f, 3.4f, 0, 3_000).onStand)
        assertTrue("a tap", feed(tracker, .1f, 9.2f, 3.4f, 3_100, 3_600, jitter = 1f).onStand)
        assertFalse("picked up and laid back", feed(tracker, .1f, 5f, 8.4f, 3_700, 7_000).onStand)
    }

    @Test fun `stands survive being saved, and a bad backup adds nothing`() {
        val read = StandAngles.fromJson(JSONArray(StandAngles.toJson(listOf(upright)).toString()))
        assertEquals(1, read.size)
        assertTrue(read[0].degreesTo(upright) < 1f)
        assertTrue(StandAngles.fromJson(null).isEmpty())
        assertTrue(StandAngles.fromJson(JSONArray("""[[0,0,1],[0,0,0],[1,2],"x",null,[0,"y",0]]""")).isEmpty())
        assertEquals(StandAngles.MAX, StandAngles.fromJson(JSONArray(List(9) { listOf(0.0, 1.0, 0.0) }.map(::JSONArray))).size)
    }

    @Test fun `settings agrees with what starts it`() {
        val ways = StandByWays(halfOpen = false, charging = true, tent = true, offCharger = true)
        for (plugged in listOf(true, false)) for (onStand in listOf(true, false)) {
            val s = StandBySignals(plugged = plugged, still = true, onStand = onStand)
            assertEquals("$s", standByWay(ways, s) != null, standByReadiness(ways, s).any { it.ready })
        }
    }

    @Test fun `the card listens, can be canceled, and forgets a stand`() {
        var stands = listOf(upright)
        compose.setContent { StandByStandsCard(stands) { stands = it } }
        compose.onNodeWithTag("stand-teach").performClick()
        compose.onNodeWithTag("stand-listening").assertIsDisplayed()
        compose.onNodeWithTag("stand-cancel").performClick()
        compose.onNodeWithTag("stand-listening").assertDoesNotExist()
        compose.onNodeWithTag("stand-forget-0").performClick()
        assertTrue(stands.isEmpty())
    }
}
