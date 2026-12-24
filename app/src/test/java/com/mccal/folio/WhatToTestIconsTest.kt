package com.mccal.folio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Every What to Test item gets a real icon, not the fallback star, and What's New's first sheet stays at Apple's four entries. */
class WhatToTestIconsTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "CHANGELOG.md").exists() }

    @Test fun `no What to Test item falls back to the star`() {
        val list = WhatToTest.parse(File(root, "app/src/main/assets/what-to-test.json").readText())!!
        val stars = list.items.filter { WhatsNew.symbol(it.title).second == FolioColors.Value.Yellow }.map { it.title }
        assertTrue("These items have no icon of their own: $stars", stars.isEmpty())
    }

    @Test fun `words inside other words do not pick the icon`() {
        assertEquals(WhatsNew.symbol("Folders"), WhatsNew.symbol("Folders blur Home"))
        assertEquals(WhatsNew.symbol("Discover"), WhatsNew.symbol("Swipe to Discover"))
        assertTrue(WhatsNew.symbol("Swipe to Discover") != WhatsNew.symbol("Cover screen"))
        assertEquals(WhatsNew.symbol("Six more wallpapers"), WhatsNew.symbol("Full-screen wallpaper preview"))
        assertTrue(WhatsNew.symbol("Six more wallpapers").second != FolioColors.Value.Yellow)
    }

    @Test fun `a feature a release leads with gets its own icon`() {
        val star = FolioColors.Value.Yellow
        listOf("A backup brings back your whole setup", "Import from Nova Launcher", "Stories on Home", "Change an app's category",
            "Liquid Glass", "Edit Liquid Glass on Home").forEach {
            assertTrue("$it falls back to the star", WhatsNew.symbol(it).second != star)
        }
        // "backup" wins over "setup" in the same title, and the short words match whole words only.
        assertTrue(WhatsNew.symbol("A backup brings back your whole setup") != WhatsNew.symbol("Setup"))
        assertTrue(WhatsNew.symbol("An important thing") != WhatsNew.symbol("Import from Nova Launcher"))
        assertEquals(star, WhatsNew.symbol("What's newsworthy").second)
        // A Discover line keeps Discover's icon even when it mentions news.
        assertEquals(WhatsNew.symbol("Discover"), WhatsNew.symbol("Discover news sources and pictures"))
    }

    @Test fun `the first What's New sheet shows four features`() {
        assertEquals(4, FEATURES_SHOWN)
    }

    @Test fun `a feature on the sheet is its first sentence`() {
        assertEquals("Type \"dark\" and it lists settings.", WhatsNew.firstSentence("Type \"dark\" and it lists settings. It follows the same switch."))
        assertEquals("One sentence only", WhatsNew.firstSentence("One sentence only"))
        assertEquals("Version 0.7.0 is here.", WhatsNew.firstSentence("Version 0.7.0 is here. More below."))
    }
}
