package com.mccal.folio.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarketPrefsTest {
    @Test fun `the carousel is the default, and a choice sticks`() {
        val prefs = MarketPrefs(MemoryStore())
        assertEquals(FeaturedStyle.CAROUSEL, prefs.featuredStyle)
        assertTrue(!prefs.introductionSeen)
        assertTrue("the package guide has its own flag, so the older welcome does not count", !prefs.packageGuideSeen)
        prefs.featuredStyle = FeaturedStyle.CALM
        prefs.introductionSeen = true
        assertEquals(FeaturedStyle.CALM, prefs.featuredStyle)
        assertTrue(prefs.introductionSeen)
    }

    @Test fun `an unreadable value falls back to the carousel rather than failing`() {
        val store = MemoryStore()
        store.set("market:featured-style", "hologram")
        assertEquals(FeaturedStyle.CAROUSEL, MarketPrefs(store).featuredStyle)
    }

    @Test fun `the choice survives a restart`() {
        val dir = java.nio.file.Files.createTempDirectory("folio-prefs").toFile().also { it.deleteOnExit() }
        MarketPrefs(FileStore(dir)).featuredStyle = FeaturedStyle.CALM
        assertEquals(FeaturedStyle.CALM, MarketPrefs(FileStore(dir)).featuredStyle)
        assertTrue("the choice is written to a file", dir.isDirectory && dir.list()!!.isNotEmpty())
    }

    @Test fun `the Market looks as it always did until someone picks another look, and the pick sticks`() {
        val store = MemoryStore()
        val prefs = MarketPrefs(store)
        assertEquals(MarketLook.CLASSIC, prefs.look)
        prefs.look = MarketLook.SILEO
        assertEquals(MarketLook.SILEO, MarketPrefs(store).look)
        // Classic is stored as nothing, so going back to it leaves the phone exactly as one that never chose.
        prefs.look = MarketLook.CLASSIC
        assertEquals(null, store.get("market:look"))
        val dir = java.nio.file.Files.createTempDirectory("folio-look").toFile().also { it.deleteOnExit() }
        MarketPrefs(FileStore(dir)).look = MarketLook.MATERIAL
        assertEquals("the look survives a restart", MarketLook.MATERIAL, MarketPrefs(FileStore(dir)).look)
    }

    @Test fun `pages open beside the list until someone turns full-screen pages on, and off leaves no trace`() {
        val store = MemoryStore()
        assertTrue("off by default", !MarketPrefs(store).fullScreenPages)
        MarketPrefs(store).fullScreenPages = true
        assertTrue("the choice sticks", MarketPrefs(store).fullScreenPages)
        MarketPrefs(store).fullScreenPages = false
        assertEquals(null, store.get("market:full-screen-pages"))
    }

    @Test fun `a look this Folio doesn't know reads as Classic`() {
        val store = MemoryStore()
        store.set("market:look", "hologram")
        assertEquals(MarketLook.CLASSIC, MarketPrefs(store).look)
        assertEquals(listOf("classic", "sileo", "ios", "material"), MarketLook.entries.map { it.id })
    }

    @Test fun `nothing goes online by itself until someone says so`() {
        val prefs = MarketPrefs(MemoryStore())
        assertTrue("background refresh starts off", !prefs.backgroundRefresh)
        assertTrue("so do automatic updates", !prefs.autoUpdatePackages)
        assertTrue("and update notices", !prefs.notifyUpdates)
        assertTrue("when it is turned on it waits for Wi-Fi, never spending mobile data", prefs.refreshOnWifiOnly)
        prefs.backgroundRefresh = true
        prefs.refreshOnWifiOnly = false
        assertTrue(prefs.backgroundRefresh && !prefs.refreshOnWifiOnly)
        prefs.backgroundRefresh = false
        assertTrue(!prefs.backgroundRefresh)
    }

    @Test fun `the first-use question is asked once`() {
        val store = MemoryStore()
        assertTrue(!MarketPrefs(store).updatesQuestionSeen)
        MarketPrefs(store).updatesQuestionSeen = true
        assertTrue("remembered, so it is never asked again", MarketPrefs(store).updatesQuestionSeen)
        assertTrue("and answering it turns nothing on by itself", !MarketPrefs(store).backgroundRefresh)
    }
}

class SkippedUpdatesTest {
    @Test fun `an update you undid is remembered and cleared when emptied`() {
        val prefs = MarketPrefs(MemoryStore())
        org.junit.Assert.assertTrue(prefs.skippedUpdates.isEmpty())
        prefs.skippedUpdates = setOf("a@1.1.0", "b@2.0.0")
        org.junit.Assert.assertEquals(setOf("a@1.1.0", "b@2.0.0"), prefs.skippedUpdates)
        prefs.skippedUpdates = emptySet()
        org.junit.Assert.assertTrue(prefs.skippedUpdates.isEmpty())
    }

    // Ignore Updates (beta 9): a hold per package, as apt-mark hold. Off by default, and nothing else changes with it.
    @Test fun `a hold sticks until turned off, and removing the package forgets it`() {
        val store = MemoryStore()
        val prefs = MarketPrefs(store)
        assertTrue(prefs.heldUpdates.isEmpty())
        prefs.setHeld("dev.a.cabinet", true)
        prefs.setHeld("dev.a.duet", true)
        assertTrue(MarketPrefs(store).isHeld("dev.a.cabinet"))
        prefs.setHeld("dev.a.cabinet", false)
        assertEquals(setOf("dev.a.duet"), MarketPrefs(store).heldUpdates)
        prefs.dropHoldsExcept(setOf("dev.a.cabinet"))
        assertTrue("dev.a.duet was removed, so its hold goes with it", prefs.heldUpdates.isEmpty())
        assertEquals("nothing is left behind once no hold is set", null, store.get("market:held-updates"))
        assertTrue(!prefs.autoUpdatePackages)
    }
}
