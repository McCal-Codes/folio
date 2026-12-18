package com.mccal.folio

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A phone stood up from shut lights its inside once it is opened flat and folded back, however it was held. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OutOfTentTest {
    @get:Rule val compose = createComposeRule()
    private var onCover by mutableStateOf(true)
    private var tent by mutableStateOf(false)
    private var ready = false

    private fun start() {
        compose.mainClock.autoAdvance = false
        compose.setContent { ready = rememberOutOfTent(onCover, tent) }
        pass(100)
    }
    private fun pass(ms: Long) { compose.mainClock.advanceTimeBy(ms); compose.waitForIdle() }
    private fun pose(cover: Boolean, asTent: Boolean, ms: Long = 100) { compose.runOnUiThread { onCover = cover; tent = asTent }; compose.waitForIdle(); pass(50); pass(ms) }

    @Test fun `opened out of a tent, both screens are asked for at once and not forever`() {
        start()
        pose(cover = true, asTent = true, ms = 5_000)
        assertFalse("in the tent Android refuses", ready)
        pose(cover = false, asTent = false)
        assertTrue(ready)
        pass(10_000)
        assertTrue("time to turn it and fold it back", ready)
        pass(6_000)
        assertFalse("it stayed open", ready)
    }

    @Test fun `android may call the tent over before home is on the inner screen`() {
        start()
        pose(cover = true, asTent = true)
        pose(cover = true, asTent = false, ms = 500)
        pose(cover = false, asTent = false)
        assertTrue(ready)
    }

    @Test fun `an ordinary open does not turn the cover on`() {
        start()
        pose(cover = false, asTent = false)
        assertFalse(ready)
        pose(cover = true, asTent = true)
        pose(cover = true, asTent = false, ms = 60_000)
        pose(cover = false, asTent = false)
        assertFalse("the tent was a minute ago", ready)
    }
}
