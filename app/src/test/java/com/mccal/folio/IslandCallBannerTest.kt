package com.mccal.folio

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A ringing call's card and Android's own call pop-up never sit on top of each other (PR 862 follow-up). */
class IslandCallBannerTest {
    private fun call(incoming: Boolean, systemBanner: Boolean) =
        IslandActivity.Call("com.phone", "Sam", null, null, "k", incoming = incoming, systemBanner = systemBanner)

    @Test fun `a ringing call opens the card by itself when Android shows no pop-up`() =
        assertTrue(call(incoming = true, systemBanner = false).opensByItself)

    @Test fun `a ringing call stays a pill while Android shows its own pop-up`() =
        assertFalse(call(incoming = true, systemBanner = true).opensByItself)

    @Test fun `a call in progress never opens the card by itself`() =
        assertFalse(call(incoming = false, systemBanner = false).opensByItself)
}
