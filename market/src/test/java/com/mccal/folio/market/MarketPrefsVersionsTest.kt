package com.mccal.folio.market

import org.junit.Assert.assertEquals
import org.junit.Test

class MarketPrefsVersionsTest {
    private fun v(text: String) = requireNotNull(DebVersion.parse(text))

    @Test fun `betas are off for every package until one is turned on, and the choice sticks and is forgotten on removal`() {
        val store = MemoryStore()
        val prefs = MarketPrefs(store)
        assertEquals(false, prefs.betasFor("dev.a"))
        assertEquals("a phone that never chose stores nothing", null, store.get("market:betas"))
        prefs.setBetasFor("dev.a", true)
        assertEquals(true, MarketPrefs(store).betasFor("dev.a"))
        assertEquals("only that package", false, MarketPrefs(store).betasFor("dev.b"))
        prefs.dropBetasExcept(setOf("dev.b"))
        assertEquals(false, prefs.betasFor("dev.a"))
        prefs.setBetasFor("dev.b", true)
        prefs.setBetasFor("dev.b", false)
        assertEquals(null, store.get("market:betas"))
    }

    @Test fun `the version gone back from is remembered, and only a newer note replaces it`() {
        val store = MemoryStore()
        val prefs = MarketPrefs(store)
        assertEquals(null, prefs.wentBackFrom("dev.a"))
        prefs.setWentBackFrom("dev.a", v("1.1"))
        prefs.setWentBackFrom("dev.a", v("1.0.2"))
        assertEquals(v("1.1"), MarketPrefs(store).wentBackFrom("dev.a"))
        prefs.setWentBackFrom("dev.a", v("1.2"))
        prefs.setWentBackFrom("dev.b", v("2.0"))
        assertEquals(v("1.2"), prefs.wentBackFrom("dev.a"))
        assertEquals(v("2.0"), prefs.wentBackFrom("dev.b"))
    }

    @Test fun `a damaged saved value reads as nothing`() {
        val store = MemoryStore()
        store.set("market:went-back", "garbage\n@1.0\ndev.a@not a version")
        assertEquals(null, MarketPrefs(store).wentBackFrom("dev.a"))
    }
}
