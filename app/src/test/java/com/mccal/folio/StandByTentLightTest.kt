package com.mccal.folio

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** When StandBy's two screens trade places, and how bright the light is. The tent's reading is a Fold8's, 16 Dec 2026. */
class StandByTentLightTest {
    private fun down(x: Float, y: Float, z: Float, hinge: Float? = 90f, before: Boolean = false) = insideFacesDown(before, x, y, z, hinge)

    @Test fun `a tent has its inside facing the table`() {
        assertTrue(down(-8.54f, .21f, -4.93f))
        assertTrue("the other way round", down(8.54f, .21f, -4.93f))
        assertTrue("a narrow tent reads 0 on the hinge", down(-9.6f, .2f, -1.9f, hinge = 0f))
        assertTrue("a Flip's tent stands upright", down(.2f, 8.5f, -4.9f))
        assertTrue("a phone whose hinge hasn't spoken yet", down(-8.54f, .21f, -4.93f, hinge = null))
    }

    @Test fun `a laptop, a book, a flat phone and one on its face are not tents`() {
        assertFalse("laptop", down(0f, 9.2f, 3.4f))
        assertFalse("laptop on its flat half", down(0f, .3f, 9.8f))
        assertFalse("book", down(.2f, 9.8f, -.3f))
        assertFalse("on its face", down(.1f, .1f, -9.8f))
        assertFalse("opened flat and held overhead", down(-8.54f, .21f, -4.93f, hinge = 180f))
    }

    @Test fun `a tent near upright doesn't go back and forth`() {
        assertFalse(down(-9.7f, .2f, -1f))
        assertTrue(down(-9.7f, .2f, -1f, before = true))
        assertFalse(down(-9.7f, .2f, 0f, before = true))
    }

    @Test fun `the light holds the screen while there is power for it`() {
        assertTrue(tentLightHoldsScreen(charging = true, battery = 5))
        assertTrue(tentLightHoldsScreen(charging = false, battery = 20))
        assertFalse(tentLightHoldsScreen(charging = false, battery = 19))
    }

    @Test fun `the light matches the clock, warm for white, or wears the color you pick`() {
        assertEquals(FolioColors.StandByMint, tentLightColor("clock", clock = "mint"))
        assertEquals(tentLightColor("warm", "mint"), tentLightColor("clock", clock = "white"))
        assertEquals("white itself can still be picked", FolioColors.StandByWhite, tentLightColor("white", clock = "mint"))
        val colors = TweakOptions.of(STANDBY2_ID).filterIsInstance<TweakOption.Choice>().single { it.id == "tentColor" }.choices.map { it.first } - "clock"
        assertEquals("every choice is a color of its own", colors.size, colors.map { tentLightColor(it, "white") }.toSet().size)
    }

    @Test fun `it is dim at night in every night color, and less bright when set so`() {
        val lamp = TentLamp(FolioColors.StandByMint)
        for (name in listOf("red", "amber", "blue")) {
            val night = standByNightPalette(name).clock
            assertTrue(name, tentLightShown(lamp, nightness = 1f, night).luminance() < night.luminance())
            assertNotEquals(Color.Black, tentLightShown(lamp, nightness = 1f, night))
        }
        assertTrue(tentLightShown(lamp.copy(brightness = .4f), 0f, Color.Red).luminance() < tentLightShown(lamp, 0f, Color.Red).luminance())
    }

    @Test fun `it fades over its last five minutes and then goes out`() {
        fun left(minutes: Double, after: Int) = tentLightLeft((minutes * 60_000).toLong(), after)
        assertEquals("never", 1f, left(600.0, after = 0), 0f)
        assertEquals(1f, left(10.0, after = 15), 0f)
        assertEquals(.5f, left(12.5, after = 15), .001f)
        assertEquals(0f, left(15.0, after = 15), 0f)
        assertFalse(TentLamp(Color.White, left = 0f).lit)
        assertEquals(Color.Black, tentLightShown(TentLamp(Color.White, left = 0f), 0f, Color.Red))
    }

    @Test fun `the sunrise lights it before an alarm, also as it fades out`() {
        val out = TentLamp(Color.White, left = 0f, sunrise = 1f)
        assertTrue(out.lit)
        assertEquals(FolioColors.StandBySunrise, tentLightShown(out, 1f, Color.Red))
    }
}
