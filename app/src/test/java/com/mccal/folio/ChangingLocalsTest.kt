package com.mccal.folio

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A static composition local rebuilds everything under it when its value changes, not only what reads it. MainActivity
 * provides these over all of Home and they change while Home is open (something opens over it, a badge, a recent app, an
 * install), so as static locals each change cost a full rebuild of Home: about 40 ms on the inner screen. They stay dynamic.
 * A value that only changes with a setting (a look, a size) may stay static.
 */
class ChangingLocalsTest {
    private val changing = mapOf(
        "LocalHomeCovered" to LocalHomeCovered,
        "LocalRecentPackages" to LocalRecentPackages,
        "LocalNewApps" to LocalNewApps,
        "LocalIconsAreDark" to LocalIconsAreDark,
        "LocalSwappedApps" to LocalSwappedApps,
        "LocalBadgeCounts" to LocalBadgeCounts,
        "LocalBadgeDots" to LocalBadgeDots,
        "LocalAppIconStyles" to LocalAppIconStyles,
        "LocalStackedApps" to LocalStackedApps,
    )

    @Test fun `locals that change while Home is open are not static`() {
        for ((name, local) in changing) {
            assertTrue("$name must be a compositionLocalOf, not a staticCompositionLocalOf", // english-only
                "Static" !in local::class.java.simpleName)
        }
    }

    @Test fun `the check can tell a static local apart`() {
        assertTrue("Static" in androidx.compose.runtime.staticCompositionLocalOf { 0 }::class.java.simpleName)
    }
}
