package com.mccal.folio

import androidx.compose.ui.test.junit4.ComposeContentTestRule
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/**
 * With `mainClock.autoAdvance = false`, moves Compose's clock and Robolectric's main looper on together, a frame at a time, then lets
 * the UI settle. Advancing the clock alone leaves effects and coroutines that Compose posts to the main looper unrun, so a tap or a
 * LaunchedEffect seems to do nothing (the island's exit and What to Test's reveal both tripped on this in beta 10).
 */
internal fun ComposeContentTestRule.pass(ms: Long) {
    var left = ms
    while (left > 0) {
        val step = minOf(16L, left)
        mainClock.advanceTimeBy(step)
        ShadowLooper.idleMainLooper(step, TimeUnit.MILLISECONDS)
        left -= step
    }
    waitForIdle()
}

/**
 * [pass]es a frame at a time until [done] holds, for at most [maxMs], and returns how long that took. A tap reaches the screen a
 * frame or two later depending on the machine (CI is slower than a desktop), so a test that checks a moment mid-animation waits
 * for the change to start instead of counting frames, then checks how far along it is.
 */
internal fun ComposeContentTestRule.passUntil(maxMs: Long, done: () -> Boolean): Long {
    var spent = 0L
    while (!done()) {
        check(spent < maxMs) { "Still waiting after $maxMs ms" }
        pass(16)
        spent += 16
    }
    return spent
}
