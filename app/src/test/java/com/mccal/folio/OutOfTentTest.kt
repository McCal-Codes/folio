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
    private var over by mutableStateOf<Long?>(null)
    private var lit by mutableStateOf(false)
    private var inFront by mutableStateOf(true)
    private var closed by mutableStateOf(false)
    private var ready = false
    private var clock = 1_000_000L

    private fun start() {
        compose.mainClock.autoAdvance = false
        compose.setContent { ready = rememberOutOfTent(onCover, over, lit, inFront, closed, now = { clock }) }
        pass(100)
    }
    private fun pass(ms: Long) { clock += ms; compose.mainClock.advanceTimeBy(ms); compose.waitForIdle() }
    private fun then(ms: Long = 100, change: () -> Unit) { compose.runOnUiThread(change); compose.waitForIdle(); pass(50); pass(ms) }

    @Test fun `opened out of a tent, both screens are asked for at once and not forever`() {
        start()
        assertFalse("in the tent Android refuses", ready)
        then { over = clock; onCover = false }
        assertTrue(ready)
        pass(10_000)
        assertTrue("time to turn it and fold it back", ready)
        pass(6_000)
        assertFalse("it stayed open", ready)
    }

    @Test fun `home and android may speak in either order, and it ends all the same`() {
        start()
        then { onCover = false }
        assertFalse(ready)
        then { over = clock }
        assertTrue(ready)
        then(16_000) { }
        assertFalse("not left on", ready)
        then { onCover = true }; then { over = clock }; then(500) { onCover = false }
        assertTrue("the tent was over first", ready)
        then(16_000) { }
        assertFalse(ready)
    }

    @Test fun `a phone stood up locked counts once it is unlocked`() {
        inFront = false
        start()
        then(8_000) { over = clock; onCover = false }
        assertFalse("the lock screen can't have both", ready)
        then { inFront = true }
        assertTrue(ready)
    }

    @Test fun `a lit tent opened flat can be folded straight back`() {
        onCover = false
        start()
        then { lit = true }
        assertFalse(ready)
        then { lit = false }
        assertTrue(ready)
    }

    @Test fun `closed by hand in its tent, the light stays off until the phone is opened`() {
        onCover = false
        start()
        then { lit = true }
        then { lit = false; closed = true }
        assertFalse("it was just closed", ready)
        then { onCover = true }
        then { over = clock; onCover = false }
        assertTrue("opened out of the tent", ready)
    }

    @Test fun `an ordinary open does not turn the cover on`() {
        start()
        then { onCover = false }
        assertFalse(ready)
        then { onCover = true }; then(60_000) { over = clock }; then { onCover = false }
        assertFalse("the tent was a minute ago", ready)
    }

    @Test fun `shutting a lit tent is not opening it`() {
        onCover = false
        start()
        then { lit = true }
        then { lit = false; onCover = true }
        then { onCover = false }
        assertFalse(ready)
    }
}
