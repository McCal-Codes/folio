package com.mccal.folio

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Spotlight blurs Home with the same one picture as the panels (PNL-8): taken when it opens, kept while it or a panel is open, and dropped only
 * once the close has settled. Blurring Home's live layer every frame cost about 13 ms of GPU per frame on the open screen.
 */
class SpotlightBackdropTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "CHANGELOG.md").exists() }
    private fun source(name: String) = File(root, "app/src/main/java/com/mccal/folio/$name").readText()

    @Test fun `Spotlight takes the picture as a panel does`() {
        assertTrue(homeBackdropOpen(panelOpen = false, spotlightOpen = true))
        assertTrue(homeBackdropOpen(panelOpen = true, spotlightOpen = false))
        assertFalse(homeBackdropOpen(panelOpen = false, spotlightOpen = false))
    }

    @Test fun `going between a panel and Spotlight is one session`() {
        // openSpotlight closes the panel and opens Spotlight in one step: the key stays true, so the picture is not taken again.
        assertTrue(homeBackdropOpen(panelOpen = true, spotlightOpen = false) == homeBackdropOpen(panelOpen = false, spotlightOpen = true))
    }

    @Test fun `the picture stays while Spotlight is open or still closing`() {
        assertFalse("open, even at the start of its spring", homeBackdropSettled(progress = 0f, panelOpen = false, spotlightOpen = true))
        assertFalse("closing: the picture is still under the scrim", homeBackdropSettled(progress = .5f, panelOpen = false, spotlightOpen = false))
        assertFalse(homeBackdropSettled(progress = 0f, panelOpen = true, spotlightOpen = false))
        assertTrue("settled shut", homeBackdropSettled(progress = .02f, panelOpen = false, spotlightOpen = false))
        assertTrue(homeBackdropSettled(progress = 0f, panelOpen = false, spotlightOpen = false))
    }

    @Test fun `Spotlight draws the shared picture under its scrim and Home gets it`() {
        val spotlight = source("Spotlight.kt")
        assertTrue(spotlight.contains("ShadeBackdropPicture(LocalShadeBackdropImage.current, LocalShadeBackdropPending.current)"))
        val main = source("MainActivity.kt")
        val provider = main.indexOf("LocalShadeBackdropImage provides panelBackdrop")
        val overlay = main.indexOf("SpotlightOverlay(spotlightVisible.value")
        assertTrue("the picture is provided around Spotlight too", provider in 0 until overlay)
        assertTrue(main.contains("homeBackdropOpen(topPanel.value != null, spotlightVisible.value)"))
        assertTrue(main.contains("homeBackdropSettled(overlayProgress, topPanel.value != null, spotlightVisible.value)"))
    }
}
