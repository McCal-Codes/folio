package com.mccal.folio

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * When Liquid Glass draws. Its clear fill and its rim replace an element's usual glass, so the cases where it must stand
 * down matter more than the one where it shows: each of them otherwise leaves text on the bare wallpaper.
 */
class LiquidGlassTest {
    @Test fun `it is off until someone turns it on`() {
        assertFalse("an update must not change how Home looks by itself", LiquidGlassTuning.enabled)
    }

    @Test fun `it shows with the switch on, Android 13 and Folio's own background`() {
        assertTrue(liquidGlassShows(sdk = 33, switchOn = true, solidGlass = false, hasPicture = true))
        assertTrue(liquidGlassShows(sdk = 36, switchOn = true, solidGlass = false, hasPicture = true))
    }

    @Test fun `the switch off leaves every element as it was`() {
        assertFalse(liquidGlassShows(sdk = 36, switchOn = false, solidGlass = false, hasPicture = true))
    }

    @Test fun `Android 12 has no shader for it`() {
        assertFalse(liquidGlassShows(sdk = 31, switchOn = true, solidGlass = false, hasPicture = true))
        assertFalse(liquidGlassShows(sdk = 32, switchOn = true, solidGlass = false, hasPicture = true))
    }

    @Test fun `Reduce Transparency keeps solid surfaces`() {
        assertFalse(liquidGlassShows(sdk = 36, switchOn = true, solidGlass = true, hasPicture = true))
    }

    @Test fun `the system wallpaper gives it nothing to bend, so the usual glass stays`() {
        assertFalse(liquidGlassShows(sdk = 36, switchOn = true, solidGlass = false, hasPicture = false))
    }

    /** The fill and the rim must use one test: a clear fill with no rim is the failure this guards. */
    @Test fun `the fill and the rim ask the same question`() {
        val root = generateSequence(java.io.File("").absoluteFile) { it.parentFile }.first { java.io.File(it, "CHANGELOG.md").exists() }
        val source = java.io.File(root, "app/src/main/java/com/mccal/folio/LiquidGlassRim.kt").readText()
        val fill = source.substringAfter("internal fun liquidGlassFill(").substringBefore("/**")
        val rim = source.substringAfter("internal fun Modifier.liquidGlassRim(").substringBefore("produceState")
        assertTrue("liquidGlassFill decides by liquidGlassOn()", "liquidGlassOn()" in fill)
        assertTrue("liquidGlassRim decides by liquidGlassOn()", "liquidGlassOn()" in rim)
    }
}
