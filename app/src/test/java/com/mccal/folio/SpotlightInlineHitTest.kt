package com.mccal.folio

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * When Spotlight's top hit rides in the field instead of a row of its own. A phone held sideways (411 dp tall, a 261 dp
 * keyboard) leaves about 150 dp above the keys: a row fits there, though a fixed 170 dp limit moved the hit into the field and
 * left an empty band. A flip's cover screen (about 112 dp) still has no room for a row.
 */
class SpotlightInlineHitTest {
    @Test
    fun `a phone held sideways keeps the top hit in a row`() {
        assertTrue(150f >= inlineTopHitNeededDp(1f))
    }

    @Test
    fun `a flip cover screen puts the top hit in the field`() {
        assertFalse(112f >= inlineTopHitNeededDp(1f))
    }

    @Test
    fun `larger text needs more room for the row`() {
        assertTrue(inlineTopHitNeededDp(2f) > inlineTopHitNeededDp(1f))
        assertFalse(150f >= inlineTopHitNeededDp(2f))
    }
}
