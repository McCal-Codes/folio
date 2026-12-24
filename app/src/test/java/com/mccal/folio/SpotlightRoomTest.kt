package com.mccal.folio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The steps Spotlight changes at as the keyboard takes room. Spotlight recomposes only when this value changes, so a keyboard
 * that leaves the same step (a Fold's cover screen with the keyboard up still has a regular phone's room) recomposes nothing.
 */
class SpotlightRoomTest {
    @Test
    fun `the same step for any height inside it is the same value`() {
        assertEquals(spotlightRoom(900f), spotlightRoom(480f))
        assertEquals(spotlightRoom(320f), spotlightRoom(900f))
        assertEquals(spotlightRoom(200f), spotlightRoom(171f))
    }

    @Test
    fun `a regular phone keeps the full chrome and the whole card`() {
        val room = spotlightRoom(480f)
        assertFalse(room.tight)
        assertFalse(room.inlineHit)
        assertEquals(SuggestionsShape.FULL, room.suggestions)
    }

    @Test
    fun `under the tight room the chrome shrinks but a hit still gets its row`() {
        val room = spotlightRoom(319f)
        assertTrue(room.tight)
        assertFalse(room.inlineHit)
        assertFalse(spotlightRoom(170f).inlineHit)
    }

    @Test
    fun `with almost no room the top hit rides in the field`() {
        val room = spotlightRoom(169f)
        assertTrue(room.tight)
        assertTrue(room.inlineHit)
        assertEquals(suggestionsShape(169f), room.suggestions)
    }
}
