package com.mccal.folio

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

/** StandBy at night stays readable: WCAG 1.4.3 asks 4.5:1 for small text and 3:1 for text as large as the clock. */
class StandByNightContrastTest {
    private fun luminance(argb: Long): Double {
        fun channel(c: Long) = (c / 255.0).let { if (it <= .03928) it / 12.92 else ((it + .055) / 1.055).pow(2.4) }
        return .2126 * channel(argb shr 16 and 0xFF) + .7152 * channel(argb shr 8 and 0xFF) + .0722 * channel(argb and 0xFF)
    }
    private fun contrast(a: Long, b: Long): Double {
        val (light, dark) = listOf(luminance(a), luminance(b)).sortedDescending()
        return (light + .05) / (dark + .05)
    }
    private val black = 0xFF000000L
    private val card = FolioColors.Value.StandByNightCard

    @Test fun `the big clock reads at its size`() {
        assertTrue(contrast(FolioColors.Value.StandByNight, black) >= 3.0)
    }

    @Test fun `small night text reads on black and on the night cards`() {
        for (text in listOf(FolioColors.Value.StandByNightText, FolioColors.Value.StandByNightSoft)) {
            assertTrue("%08X on black".format(text), contrast(text, black) >= 4.5)
            assertTrue("%08X on the night card".format(text), contrast(text, card) >= 4.5)
        }
    }

    @Test fun `the old dimmed night text didn't`() {
        // The clock's red at 75% over black, what the date and chips used before: 2.2:1.
        val old = 0xFF861C16L
        assertTrue(contrast(old, black) < 4.5)
    }

    private fun blendedLuminance(ink: Color, over: Color, alpha: Float): Float {
        fun ch(i: Color, o: Color, shift: Int) = alpha * ((i.toArgb() shr shift) and 0xFF) + (1 - alpha) * ((o.toArgb() shr shift) and 0xFF)
        return luminance(ch(ink, over, 16), ch(ink, over, 8), ch(ink, over, 0))
    }

    @Test fun `dimmed soft night text reaches 4_5 to 1 in every night palette`() {
        for (id in listOf("red", "amber", "blue")) {
            val palette = standByNightPalette(id)
            val alpha = standByNightTextAlpha(true, .5f)
            assertTrue("$id on black", contrastRatio(blendedLuminance(palette.soft, Color.Black, alpha), 0f) >= 4.5f)
            assertTrue("$id on its card", contrastRatio(blendedLuminance(palette.soft, palette.card, alpha), blendedLuminance(palette.card, palette.card, 1f)) >= 4.5f)
        }
    }

    @Test fun `the old soft red at point six was too dim`() {
        assertTrue(contrastRatio(blendedLuminance(standByNightPalette("red").soft, Color.Black, .6f), 0f) < 4.5f)
    }

    @Test fun `by day the dim is kept`() {
        assertEquals(.6f, standByNightTextAlpha(false, .6f), 0f)
    }

    @Test fun `today's number on the month card reads on every clock color and at night`() {
        val circles = STANDBY_CLOCK_COLORS.map { it.id to standByClockColor(it.id) } +
            listOf("red", "amber", "blue").map { "night $it" to standByNightPalette(it).text }
        for ((id, circle) in circles) {
            val ratio = contrastRatio(STANDBY_TODAY_TEXT.toArgb(), circle.toArgb())
            assertTrue("$id: $ratio", ratio >= 4.5f)
        }
        // White, what it was by day: 1.1:1 on the White clock and under 4.5:1 on the other five.
        assertTrue(STANDBY_CLOCK_COLORS.all { contrastRatio(Color.White.toArgb(), standByClockColor(it.id).toArgb()) < 4.5f })
    }

    @Test fun `the dock shake is two slow swings`() {
        assertEquals(listOf(-6f, 6f, 0f), DOCK_SHAKE_STEPS)
        assertTrue(DOCK_SHAKE_STEP_MS >= 120)
    }
}
