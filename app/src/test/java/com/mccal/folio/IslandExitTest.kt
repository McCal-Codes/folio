package com.mccal.folio

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The island shrinks back into the camera when its last content goes, for as long as its speed needs, and never holds on to what it must hide. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class IslandExitTest {
    @get:Rule val rule = createComposeRule()
    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val timer = IslandActivity.Timer("com.android.clock", "Timer", null, 0L, countDown = false, key = "t")
    private var activity by mutableStateOf<IslandActivity?>(timer)

    @After fun tearDown() { PrivateRecording.setEnabled(context, false); PrivateRecording.report(false) }

    private fun show(reduceMotion: Boolean = false) {
        rule.mainClock.autoAdvance = false
        rule.setContent { CompositionLocalProvider(LocalReduceMotion provides reduceMotion) { CutoutIsland(activity) {} } }
        pass(2_000)
        count(1)
    }
    /**
     * Compose's clock and Android's main looper together: the island's effects are posted to the looper. State they write is announced by
     * hand, because after many other tests in the same process Compose's own announcer can be left on a looper that no longer runs.
     */
    private fun pass(ms: Long) {
        var left = ms
        while (left > 0) { val step = minOf(16L, left); androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications(); rule.mainClock.advanceTimeBy(step); org.robolectric.shadows.ShadowLooper.idleMainLooper(step, java.util.concurrent.TimeUnit.MILLISECONDS); left -= step }
        rule.mainClock.advanceTimeByFrame(); org.robolectric.shadows.ShadowLooper.idleMainLooper()
    }
    private fun count(n: Int) { rule.onAllNodesWithTag("cutout-island").assertCountEquals(n) }
    private fun leave() { activity = null; pass(32) }

    @Test fun `it stays while it shrinks and is gone after`() {
        show(); leave()
        pass(400); count(1)
        pass(400); count(0)
    }

    @Test fun `something new on the way out keeps it up`() {
        show(); leave()
        pass(400)
        activity = timer.copy(key = "u")
        pass(2_000); count(1)
    }

    @Test fun `Reduce Motion does not hold it`() {
        show(reduceMotion = true); leave()
        pass(100); count(0)
    }

    @Test fun `a recording that starts on the way out takes it down at once`() {
        PrivateRecording.setEnabled(context, true)
        show(); leave(); count(1)
        PrivateRecording.report(true)
        pass(100); count(0)
    }

    @Test fun `the wait is as long as the fade at every speed`() {
        assertEquals(600L, IslandStyle.exitMs(1f))
        IslandSpeed.entries.map { IslandStyle.speedMultiplier(it, 1f) }.forEach { speed ->
            val fade = IslandStyle.exitFade(exiting = true, reduceMotion = false, multiplier = speed) as androidx.compose.animation.core.TweenSpec<Float>
            assertEquals("speed $speed", (fade.delay + fade.durationMillis).toLong(), IslandStyle.exitMs(speed))
        }
        assertTrue(IslandStyle.exitMs(FolioMotion.ISLAND_SLOWER) > IslandStyle.exitMs(1f))
    }

    @Test fun `coming back is not held up by the way out`() {
        val back = IslandStyle.exitFade(exiting = false, reduceMotion = false, multiplier = 1f) as androidx.compose.animation.core.TweenSpec<Float>
        assertEquals(0, back.delay)
    }
}
