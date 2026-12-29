package com.mccal.folio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where a released notification swipe goes: a flick counts, and a card with nothing behind it does not slide. */
class NotificationSwipeTest {
    private val width = 1000f
    private val reveal = 400f

    @Test fun `a slow short drag closes and a slow drag past half the buttons holds them open`() {
        assertEquals(SwipeTarget.CLOSED, swipeTarget(-100f, 0f, width, reveal, true))
        assertEquals(SwipeTarget.REVEAL, swipeTarget(-250f, 0f, width, reveal, true))
    }

    @Test fun `a drag past 55 percent of the width clears`() {
        assertEquals(SwipeTarget.CLEAR, swipeTarget(-600f, 0f, width, reveal, true))
        assertEquals(SwipeTarget.REVEAL, swipeTarget(-600f, 0f, width, reveal, false))
    }

    @Test fun `a fast flick left clears even when the finger stopped short of the line`() {
        assertEquals(SwipeTarget.CLEAR, swipeTarget(-250f, -3000f, width, reveal, true))
    }

    @Test fun `a fast flick on a card that cannot be cleared opens the buttons instead`() {
        assertEquals(SwipeTarget.REVEAL, swipeTarget(-80f, -3000f, width, reveal, false))
    }

    @Test fun `a flick to the right never clears`() {
        assertEquals(SwipeTarget.CLOSED, swipeTarget(-150f, 3000f, width, reveal, true))
    }

    @Test fun `over another app only a card that can be cleared swipes`() {
        assertFalse(swipeEnabled(overApps = true, clearable = false))
        assertTrue(swipeEnabled(overApps = true, clearable = true))
        assertTrue(swipeEnabled(overApps = false, clearable = false))
    }

    @Test fun `a card's text shows four lines, two in a stack or beside the pane, and all of it once opened`() {
        assertEquals(4, notificationTextLines(extraCount = 0, besidePane = false, expanded = false))
        assertEquals(Int.MAX_VALUE, notificationTextLines(extraCount = 0, besidePane = false, expanded = true))
        assertEquals(2, notificationTextLines(extraCount = 2, besidePane = false, expanded = false))
        assertEquals(2, notificationTextLines(extraCount = 0, besidePane = true, expanded = false))
    }
}
