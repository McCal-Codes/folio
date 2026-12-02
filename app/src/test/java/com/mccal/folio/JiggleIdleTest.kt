package com.mccal.folio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The edit wiggle runs only while someone can see it, and picks up where it stopped. */
class JiggleIdleTest {
    @Test fun `wiggle runs while editing a visible Home`() {
        assertTrue(homeEditAnimates(editing = true, reduceMotion = false, homeHidden = false))
    }

    @Test fun `wiggle stops under a full-screen page`() {
        assertFalse(homeEditAnimates(editing = true, reduceMotion = false, homeHidden = true))
    }

    @Test fun `no wiggle outside edit mode or with Reduce Motion`() {
        assertFalse(homeEditAnimates(editing = false, reduceMotion = false, homeHidden = false))
        assertFalse(homeEditAnimates(editing = true, reduceMotion = true, homeHidden = false))
        assertFalse(homeEditAnimates(editing = false, reduceMotion = true, homeHidden = true))
    }

    @Test fun `Home counts as hidden only while a page covers it and no slider peek shows it`() {
        assertTrue(homeHiddenByPage(pageCovers = true, peeking = false))
        assertFalse(homeHiddenByPage(pageCovers = true, peeking = true))
        assertFalse(homeHiddenByPage(pageCovers = false, peeking = false))
    }

    @Test fun `phase advances with time and wraps around`() {
        val ms = 1_000_000L
        assertEquals(.5f, advanceJigglePhase(0f, JIGGLE_PERIOD_MS / 2 * ms), 1e-4f)
        assertEquals(.25f, advanceJigglePhase(.75f, JIGGLE_PERIOD_MS / 2 * ms), 1e-4f)
        assertEquals(.25f, advanceJigglePhase(.25f, JIGGLE_PERIOD_MS * ms), 1e-4f)
    }

    @Test fun `phase holds where it was when no time passes or animations are off`() {
        assertEquals(.4f, advanceJigglePhase(.4f, 0L), 0f)
        assertEquals(.4f, advanceJigglePhase(.4f, 16 * 1_000_000L, scale = 0f), 0f)
    }

    @Test fun `slower animation scale slows the wiggle`() {
        assertEquals(.25f, advanceJigglePhase(0f, JIGGLE_PERIOD_MS / 2 * 1_000_000L, scale = 2f), 1e-4f)
    }
}
