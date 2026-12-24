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

    @Test fun `a phone turned on its side gets both screens ready before it is a tent`() {
        assertTrue("open flat and tipping away, the hinge still says open", tentMayCome(-9.6f, -1.5f, 180f))
        assertTrue("the other way round", tentMayCome(9.6f, -1.5f, 180f))
        assertTrue("half open on its side, still facing up", tentMayCome(-9f, 2.5f, 90f))
        assertFalse("open flat and being looked at", tentMayCome(-7f, 6.5f, 180f))
        assertFalse("held upright, being put away", tentMayCome(.4f, 2f, 90f))
        assertFalse("lying on its back", tentMayCome(-1f, 9.7f, 180f))
        assertFalse("shut: Android has the inside off", tentMayCome(-9f, -2f, 0f))
        assertFalse("the hinge hasn't spoken", tentMayCome(-9f, 1f, null))
    }

    @Test fun `the hinge jumps from open to shut, and both screens were asked for before it did`() {
        val turn = TentTurn()
        assertTrue("turned over while open", turn.add(-9.4f, .3f, -2f, 180f, 0).near)
        assertTrue("still wanted as it lands", turn.add(-8.5f, .2f, -4.9f, 0f, 600).near)
        assertTrue(turn.add(-8.5f, .2f, -4.9f, 0f, 800).down)
    }

    @Test fun `turning a tent from upright to its side keeps the light`() {
        val turn = TentTurn()
        var at = 0L
        fun read(x: Float, y: Float, z: Float, hinge: Float? = 90f, times: Int = 10): TableSide { var last = TableSide(); repeat(times) { at += 60; last = turn.add(x, y, z, hinge, at) }; return last }
        assertTrue("upright", read(.2f, 8.5f, -4.9f).down)
        assertTrue("on its face on the way over", read(1f, 1f, -9.7f).down)
        assertTrue("on its side", read(-8.5f, .2f, -4.9f).down)
        assertFalse("but a laptop pose that stays is no tent", read(0f, 9.2f, 3.4f, times = 60).down)
    }

    @Test fun `read lying down, an open phone doesn't keep the cover on`() {
        val turn = TentTurn()
        var at = 0L
        fun read(seconds: Int, x: Float, z: Float, hinge: Float): TableSide { var last = TableSide(); repeat(seconds * 10) { at += 100; last = turn.add(x, .2f, z, hinge, at) }; return last }
        assertTrue("it may be a tent", read(5, -9.6f, -1f, 180f).near)
        assertFalse("it wasn't", read(60, -9.6f, -1f, 180f).near)
        assertTrue("folding after all", read(1, -9.6f, -1f, 90f).near)
        assertFalse("turned back", read(5, 0f, 9.6f, 180f).near)
        assertTrue("and on its side again", read(1, -9.6f, -1f, 180f).near)
    }

    @Test fun `opened flat, the light ends at once`() {
        val turn = TentTurn()
        repeat(10) { turn.add(-8.5f, .2f, -4.9f, 90f, it * 60L) }
        val open = turn.add(-8.5f, .2f, -4.9f, 178f, 660L)
        assertFalse(open.down)
        assertFalse(open.bent)
    }

    @Test fun `back in its tent the light comes on sooner, and never in a moving hand`() {
        fun litAfter(soon: Boolean, upFor: Long = 0, x: (Long) -> Float = { -9.4f }): Long? {
            val down = TentSetDown()
            return (0L..4_000L step 60).firstOrNull { down.add(x(it), -.1f, -2.8f, upFor + it, soon) }
        }
        assertTrue("${litAfter(soon = true)}", litAfter(soon = true)!! in 700L..900L)
        assertTrue("${litAfter(soon = false)}", litAfter(soon = false)!! >= 2_000L)
        assertEquals("a phone that has been on for weeks keeps the same time", litAfter(soon = true), litAfter(soon = true, upFor = 27 * 86_400_000L))
        assertEquals("a phone being shut or carried", null, litAfter(soon = true) { at -> if (at / 300 % 2 == 0L) -9.4f else -7f })
    }

    @Test fun `an open phone on Home is watched for a tent, and nothing else is`() {
        val ways = StandByWays(halfOpen = true, charging = false, tent = false)
        fun watches(wanted: Boolean = true, w: StandByWays = ways, home: Boolean = true, onCover: Boolean = false, held: Boolean = false, charging: Boolean = false, battery: Int = 60) =
            tentLightWatches(wanted, w, home, onCover, held, charging, battery)
        assertTrue(watches())
        assertFalse("switched off", watches(wanted = false))
        assertFalse("another app is in front", watches(home = false))
        assertFalse("the cover can't ask for both screens", watches(onCover = true))
        assertFalse("closed by hand, or Settings is open", watches(held = true))
        assertFalse("too little power", watches(battery = 19))
        val charger = StandByWays(halfOpen = false, charging = true, tent = false)
        assertFalse("StandBy is for the charger only", watches(w = charger))
        assertTrue(watches(w = charger, charging = true))
        assertFalse("StandBy is off", watches(w = StandByWays(halfOpen = false, charging = false, tent = false), charging = true))
    }

    @Test fun `the lamp button switches the light off and on, and a slide or the next tent brings it back`() {
        val dimmer = TentDimmer(listOf(20, 40, 60, 80, 100), 60) { }
        dimmer.press()
        assertTrue(dimmer.off)
        dimmer.lit = false // as StandBy says while it is out
        val slides = dimmer.slides
        dimmer.press()
        assertFalse(dimmer.off)
        assertEquals("its time starts over", slides + 1, dimmer.slides)
        dimmer.lit = true; dimmer.press(); dimmer.start()
        assertFalse(dimmer.off)
        dimmer.end(); dimmer.press(); dimmer.reset()
        assertFalse(dimmer.off)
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
        val colors = TweakOptions.of(STANDBY2_ID).filterIsInstance<TweakOption.Choice>().single { it.id == "tentColor" }.choices.map { it.first } - setOf("clock", TENT_ALBUM)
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

    @Test fun `Never ends after half an hour without a charger`() {
        assertEquals(30, tentLightMinutes(0, charging = false))
        assertEquals("on the charger it stays", 0, tentLightMinutes(0, charging = true))
        assertEquals("a time you picked is kept", 120, tentLightMinutes(120, charging = false))
    }

    @Test fun `the sunrise lights it before an alarm, also as it fades out`() {
        val out = TentLamp(Color.White, left = 0f, sunrise = 1f)
        assertTrue(out.lit)
        assertEquals(FolioColors.StandBySunrise, tentLightShown(out, 1f, Color.Red))
    }

    @Test fun `the light takes the album's color, and the clock's when there is none`() {
        assertEquals(Color.Blue, tentLightColor(TENT_ALBUM, clock = "mint", album = Color.Blue))
        assertEquals(FolioColors.StandByMint, tentLightColor(TENT_ALBUM, clock = "mint"))
        assertEquals("another setting doesn't follow the music", FolioColors.StandByCoral, tentLightColor("coral", clock = "mint", album = Color.Blue))
    }

    /** Pixels of an album cover: how many of each color. */
    private fun cover(vararg parts: Pair<Int, Long>) = parts.flatMap { (n, color) -> List(n) { color.toInt() } }.toIntArray()

    @Test fun `an album gives its main color, bright enough for a light`() {
        val navy = albumLight(cover(700 to 0xFF101060, 200 to 0xFFFFFFFF, 100 to 0xFFE02020))!!
        assertTrue("blue leads: $navy", navy.blue > navy.red && navy.blue > navy.green)
        assertTrue("too dark to light a table: $navy", navy.blue > .7f)
        val mostlyBlack = albumLight(cover(900 to 0xFF050505, 100 to 0xFFE02020))!!
        assertTrue("red on black is red: $mostlyBlack", mostlyBlack.red > .7f && mostlyBlack.red > mostlyBlack.blue * 1.5f)
        assertEquals("black and white", null, albumLight(cover(500 to 0xFF101010, 300 to 0xFF808080, 200 to 0xFFF5F5F5)))
        assertEquals("no picture", null, albumLight(IntArray(0)))
    }

    @Test fun `sliding stops at the brightness steps and saves once`() {
        val saved = mutableListOf<Int>()
        val dimmer = TentDimmer(listOf(20, 40, 60, 80, 100), 60) { saved += it }
        dimmer.start()
        assertFalse("a small slip changes nothing", dimmer.slide(.05f))
        assertTrue(dimmer.slide(.15f))
        assertEquals(80, dimmer.percent)
        dimmer.slide(5f)
        assertEquals("the top", 100, dimmer.percent)
        dimmer.slide(-5f)
        assertEquals("never out", 20, dimmer.percent)
        assertTrue("not while the finger is down", saved.isEmpty())
        dimmer.end()
        assertEquals(listOf(20), saved)
        dimmer.start(); dimmer.slide(.15f); dimmer.slide(0f); dimmer.end()
        assertEquals("back where it was", listOf(20), saved)
    }
}
