package com.mccal.folio

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class NewsInkTest {
    private val white = Color.White
    private val charcoal = Color(0xFF1C1C1E)
    private val paleWallpaper = 0xFFEDEDED.toInt()
    private val darkWallpaper = 0xFF101820.toInt()
    private val midWallpaper = 0xFF808080.toInt()

    private fun ratio(ink: HomeInk, glass: Color, alpha: Float, wallpaper: Int): Float {
        val behind = glass.copy(alpha = alpha).compositeOver(Color(wallpaper))
        return contrastRatio(ink.primary.luminance(), behind.luminance())
    }

    @Test fun whiteInkOnPaleWallpaperSwitchesToDarkAndReachesFourPointFive() {
        val picked = newsInkFor(HomeInk(dark = false, automatic = true), white, .26f, paleWallpaper)
        assertTrue(picked.dark)
        assertTrue(ratio(picked, white, .26f, paleWallpaper) >= NEWS_INK_MIN_CONTRAST)
    }

    @Test fun darkInkOnDarkWallpaperSwitchesToWhite() {
        val picked = newsInkFor(HomeInk(dark = true, automatic = true), charcoal, .26f, darkWallpaper)
        assertEquals(false, picked.dark)
        assertTrue(ratio(picked, charcoal, .26f, darkWallpaper) >= NEWS_INK_MIN_CONTRAST)
    }

    @Test fun inkThatAlreadyReadsIsKept() {
        val dark = HomeInk(dark = true, automatic = true)
        assertSame(dark, newsInkFor(dark, white, .26f, paleWallpaper))
        val light = HomeInk(dark = false, automatic = true)
        assertSame(light, newsInkFor(light, charcoal, .26f, darkWallpaper))
    }

    @Test fun aHandPickedTextColorIsNeverOverridden() {
        val lightPicked = HomeInk(dark = false, automatic = false)
        assertSame(lightPicked, newsInkFor(lightPicked, white, .26f, paleWallpaper))
        val darkPicked = HomeInk(dark = true, automatic = false)
        assertSame(darkPicked, newsInkFor(darkPicked, charcoal, .26f, darkWallpaper))
    }

    @Test fun withNoWallpaperColorHomesInkStands() {
        val light = HomeInk(dark = false, automatic = true)
        assertSame(light, newsInkFor(light, white, .26f, null))
    }

    @Test fun whenNeitherInkReachesTheTargetHomesInkStands() {
        val light = HomeInk(dark = false, automatic = true)
        assertSame(light, newsInkFor(light, white, 0f, midWallpaper))
        val dark = HomeInk(dark = true, automatic = true)
        assertSame(dark, newsInkFor(dark, white, 0f, midWallpaper))
    }

    @Test fun solidGlassIsMeasuredAsItIs() {
        // Reduce Transparency: near-solid charcoal glass under white ink reads even over a pale wallpaper, so nothing changes.
        val light = HomeInk(dark = false, automatic = true)
        assertSame(light, newsInkFor(light, charcoal, .95f, paleWallpaper))
    }

    @Test fun theChoiceDependsOnlyOnItsInputs() {
        val a = newsInkFor(HomeInk(dark = false, automatic = true), white, .26f, paleWallpaper)
        val b = newsInkFor(HomeInk(dark = false, automatic = true), white, .26f, paleWallpaper)
        assertEquals(a, b)
    }
}
