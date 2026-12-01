package com.mccal.folio

import com.mccal.folio.market.MarketPrefs
import com.mccal.folio.market.MemoryStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MarketGuideTest {
    @Test fun `a new Market shows the whole guide once, then never by itself`() {
        val prefs = MarketPrefs(MemoryStore())
        assertEquals(MarketGuideMode.FULL, MarketGuide.onOpen(prefs))
        assertEquals("four cards and the Featured question", 5, MarketGuideMode.FULL.steps)
        MarketGuide.finish(prefs)
        assertNull("seen once", MarketGuide.onOpen(prefs))
    }

    @Test fun `someone who saw the old welcome gets the cards once, without the style question`() {
        val prefs = MarketPrefs(MemoryStore())
        prefs.introductionSeen = true
        assertEquals(MarketGuideMode.CARDS, MarketGuide.onOpen(prefs))
        assertTrue(!MarketGuideMode.CARDS.asksStyle)
        assertEquals(4, MarketGuideMode.CARDS.steps)
        MarketGuide.finish(prefs)
        assertNull(MarketGuide.onOpen(prefs))
    }

    @Test fun `skipping from any card is remembered like finishing`() {
        val prefs = MarketPrefs(MemoryStore())
        // Skip calls the same finish as the last card's button; nothing else is written.
        MarketGuide.finish(prefs)
        assertTrue(prefs.introductionSeen && prefs.packageGuideSeen)
        assertNull(MarketGuide.onOpen(prefs))
    }

    @Test fun `opened again from Featured it is the cards, and closing it changes nothing`() {
        val prefs = MarketPrefs(MemoryStore())
        MarketGuide.finish(prefs)
        assertTrue(!MarketGuideMode.REOPENED.asksStyle)
        assertEquals(4, MarketGuideMode.REOPENED.steps)
        MarketGuide.finish(prefs)
        assertNull("a reopen never brings the guide back by itself", MarketGuide.onOpen(prefs))
    }

    @Test fun `Show the introduction again brings back the whole welcome`() {
        val prefs = MarketPrefs(MemoryStore())
        MarketGuide.finish(prefs)
        prefs.introductionSeen = false
        assertEquals(MarketGuideMode.FULL, MarketGuide.onOpen(prefs))
    }
}
