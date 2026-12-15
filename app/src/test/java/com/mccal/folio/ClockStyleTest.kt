package com.mccal.folio

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClockStyleTest {
    private fun region(mean: Float, p15: Float = mean, p85: Float = mean) = RegionStats(mean, p15, p85, 128f, 128f, 128f)
    private fun sample(under: RegionStats, suggestions: List<Int> = emptyList()) = ClockInkSample(under, under, suggestions)

    @Test fun `contrast of white on black is 21 to 1 and is symmetric`() {
        assertEquals(21f, contrastRatio(1f, 0f), .01f)
        assertEquals(contrastRatio(1f, .2f), contrastRatio(.2f, 1f), 0f)
    }

    @Test fun `without a picture the clock keeps the whole wallpaper ink, and White stays white`() {
        assertEquals(Color.White, resolveClockInk(BigClockStyle(), null, fallbackDark = false).color)
        assertEquals(FolioColors.SecondaryBackground, resolveClockInk(BigClockStyle(), null, fallbackDark = true).color)
        assertEquals(Color.White, resolveClockInk(BigClockStyle(mode = "WHITE"), null, fallbackDark = true).color)
    }

    @Test fun `automatic picks dark ink over a pale picture and white over a dark one`() {
        assertEquals(FolioColors.SecondaryBackground, resolveClockInk(BigClockStyle(), sample(region(.85f)), fallbackDark = false).color)
        assertEquals(Color.White, resolveClockInk(BigClockStyle(), sample(region(.02f)), fallbackDark = true).color)
    }

    @Test fun `a busy middle-grey picture gets white ink on a soft shade instead of failing`() {
        val busy = region(mean = .2f, p15 = .02f, p85 = .6f)
        val result = resolveClockInk(BigClockStyle(), sample(busy), fallbackDark = false)
        assertEquals(Color.White, result.color)
        assertTrue(result.shade)
    }

    @Test fun `white over a pale picture is shaded, not left unreadable`() {
        val pale = sample(region(.9f))
        val white = resolveClockInk(BigClockStyle(mode = "WHITE"), pale, fallbackDark = false)
        assertEquals(Color.White, white.color)
        assertTrue(white.shade)
        assertFalse(resolveClockInk(BigClockStyle(mode = "WHITE"), sample(region(.02f)), fallbackDark = false).shade)
    }

    @Test fun `custom only offers colors that hold AA under the clock, and falls back to automatic with none`() {
        val darkSky = sample(region(.02f), listOf(0xFFFFE066.toInt(), 0xFF101820.toInt()))
        assertEquals(listOf(0xFFFFE066.toInt()), darkSky.readableSuggestions())
        assertEquals(Color(0xFFFFE066.toInt()), resolveClockInk(BigClockStyle(mode = "CUSTOM"), darkSky, false).color)
        val none = sample(region(.02f), emptyList())
        assertEquals(Color.White, resolveClockInk(BigClockStyle(mode = "CUSTOM", customIndex = 3), none, false).color)
    }

    @Test fun `the default style is exactly what the clock always drew`() {
        val d = BigClockStyle()
        assertEquals("AUTO", d.mode); assertEquals(600, d.weight); assertEquals(1f, d.size, 0f)
        assertEquals("SANS", d.face); assertEquals("SOFT", d.shadow); assertEquals("LONG", d.date)
        assertTrue(d.showNext); assertEquals("CENTER", d.align)
        assertFalse(d.stacked); assertEquals("SYSTEM", d.hours)
        // An untouched clock must read exactly as it always did, and main never showed AM or PM beside the time.
        assertFalse(d.ampm)
    }

    @Test fun `every look is a distinct combination, and Tinted is the only one that needs a picture`() {
        val keys = ClockLooks.map { listOf(it.mode, it.weight, it.face, it.shadow, it.stacked) }
        assertEquals(keys.size, keys.toSet().size)
        assertEquals(listOf("tinted"), ClockLooks.filter { it.mode == "WALLPAPER" }.map { it.id })
    }

    @Test fun `a picture wider or taller than the window is center-cropped the way Home draws it`() {
        // A wide picture in a tall window loses its left and right; a tall one loses its top and bottom; a match loses nothing.
        assertEquals(CropRect(350, 0, 300, 800), centerCropRect(1000, 800, 300f / 800f))
        assertEquals(CropRect(0, 100, 600, 800), centerCropRect(600, 1000, 600f / 800f))
        assertEquals(CropRect(0, 0, 600, 800), centerCropRect(600, 800, 600f / 800f))
        assertEquals(CropRect(0, 0, 600, 800), centerCropRect(600, 800, 0f))
        assertEquals(CropRect(0, 0, 600, 800), centerCropRect(600, 800, Float.NaN))
    }

    private fun own(color: Long) = BigClockStyle(mode = "COLOR", color = color)
    private val brightRegion = region(mean = .8f, p15 = .7f, p85 = .9f)
    private val darkRegion = region(.02f)
    private fun inkLum(color: Long) = region(0f).let { luminance(((color shr 16) and 0xFF).toFloat(), ((color shr 8) and 0xFF).toFloat(), (color and 0xFF).toFloat()) }

    @Test fun `COLOR draws the picked color, with no halo when it already reads`() {
        val yellow = 0xFFFFE066L
        val result = resolveClockInk(own(yellow), sample(darkRegion), fallbackDark = false)
        assertEquals(Color(yellow.toInt()), result.color)
        assertFalse(result.shade)
    }

    @Test fun `a light COLOR over a bright picture gets the halo and a higher ratio`() {
        val cream = 0xFFFFF4C2L
        val plain = contrastRatio(inkLum(cream), brightRegion.p85)
        val result = resolveClockInk(own(cream), sample(brightRegion), fallbackDark = false)
        assertEquals(Color(cream.toInt()), result.color)
        assertTrue(result.shade)
        assertTrue(result.ratio > plain)
    }

    @Test fun `a dark COLOR over a dark picture is drawn as picked with no halo`() {
        val navy = 0xFF101830L
        val result = resolveClockInk(own(navy), sample(darkRegion), fallbackDark = false)
        assertEquals(Color(navy.toInt()), result.color)
        assertFalse(result.shade)
    }

    @Test fun `a dark COLOR over a bright picture is drawn as picked and never given the dark halo`() {
        val result = resolveClockInk(own(0xFF202020L), sample(brightRegion), fallbackDark = false)
        assertEquals(Color(0xFF202020.toInt()), result.color)
        assertFalse(result.shade)
    }

    @Test fun `COLOR on a picture that can't be measured shades a light color only`() {
        val unmeasured = ClockInkSample(region(.4f), region(.4f), emptyList(), estimated = true)
        assertTrue(resolveClockInk(own(0xFFFFFFC0L), unmeasured, fallbackDark = false).shade)
        assertFalse(resolveClockInk(own(0xFF202040L), unmeasured, fallbackDark = false).shade)
        assertEquals(Color(0xFF202040.toInt()), resolveClockInk(own(0xFF202040L), unmeasured, fallbackDark = true).color)
    }

    @Test fun `COLOR with no sample yet draws the picked color, not white`() {
        val result = resolveClockInk(own(0xFFFF8800L), null, fallbackDark = true)
        assertEquals(Color(0xFFFF8800.toInt()), result.color)
        assertFalse(result.shade)
    }

    @Test fun `readsWell says whether a color holds 4_5 to 1, or null when it can't be measured`() {
        assertEquals(true, sample(darkRegion).readsWell(0xFFFFFFFF.toInt()))
        assertEquals(false, sample(brightRegion).readsWell(0xFFFFFFFF.toInt()))
        assertEquals(true, sample(brightRegion).readsWell(0xFF101010.toInt()))
        assertEquals(null, ClockInkSample(region(.4f), region(.4f), emptyList(), estimated = true).readsWell(0xFFFFFFFF.toInt()))
        val smart = ClockInkSample(region(.4f), region(.4f), emptyList(), estimated = true, measuredUnder = darkRegion)
        assertEquals(true, smart.readsWell(0xFFFFFFFF.toInt()))
    }

    @Test fun `the style JSON round trips mode COLOR and its color, and an older style decodes with the default`() {
        val state = LauncherState(loading = false, bigClockStyles = mapOf(3 to own(0xFF33AA77L), 4 to BigClockStyle(weight = 300)))
        val json = encodeLauncherState(state)
        val back = decodeLauncherState(json.toString(), legacyRaw = null)
        assertEquals(own(0xFF33AA77L), back.bigClockStyles[3])
        // A style saved before the color key existed: the same object without it.
        json.getJSONObject("bigClockStyles").getJSONObject("4").remove("color")
        val old = decodeLauncherState(json.toString(), legacyRaw = null).bigClockStyles[4]
        assertEquals(BigClockStyle(weight = 300), old)
        assertEquals(FolioColors.Value.White, old!!.color)
        // A color written without its alpha is read back opaque, never see-through.
        json.getJSONObject("bigClockStyles").getJSONObject("3").put("color", 0x33AA77L)
        assertEquals(0xFF33AA77L, decodeLauncherState(json.toString(), legacyRaw = null).bigClockStyles[3]!!.color)
    }

    @Test fun `choosing Custom on the default color starts from the color shown`() {
        val seeded = BigClockStyle().withCustomColor(Color(0xFF336699))
        assertEquals("COLOR", seeded.mode)
        assertEquals(0xFF336699L, seeded.color)
    }

    @Test fun `choosing Custom keeps a color already picked`() {
        val picked = BigClockStyle(color = 0xFFAA2200L).withCustomColor(Color(0xFF336699))
        assertEquals("COLOR", picked.mode)
        assertEquals(0xFFAA2200L, picked.color)
    }
}
