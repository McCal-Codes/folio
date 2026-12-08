package com.mccal.folio

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import org.junit.Assert.assertTrue
import org.junit.Test

/** Small text keeps WCAG 1.4.3's 4.5:1 against the surface it sits on. */
class SmallTextContrastTest {
    private val surfaces = mapOf(
        "SecondaryBackground" to FolioColors.SecondaryBackground, "SheetSurface" to FolioColors.SheetSurface,
        "PopoverSurface" to FolioColors.PopoverSurface, "MenuSurface" to FolioColors.MenuSurface)

    private fun ratio(text: Color, surface: Color) = contrastRatio(text.compositeOver(surface).toArgb(), surface.toArgb())

    private fun assertReads(name: String, text: Color, on: Map<String, Color>) {
        for ((surfaceName, surface) in on) assertTrue("$name on $surfaceName is ${ratio(text, surface)}", ratio(text, surface) >= 4.5f)
    }

    @Test fun `palette labels read on every dark surface`() {
        assertReads("LabelVariant", FolioColors.LabelVariant, surfaces)
        assertReads("SecondaryLabelOnDark", FolioColors.SecondaryLabelOnDark, surfaces)
    }

    @Test fun `placeholders read on every dark surface`() = assertReads("PlaceholderLabel", FolioColors.PlaceholderLabel, surfaces)

    @Test fun `secondary text of Control Center and Notification Center reads`() {
        val glass = surfaces + ("SurfaceCard" to FolioColors.SurfaceCard)
        assertReads("SecondaryLabel", FolioColors.SecondaryLabel, glass)
    }

    @Test fun `the cover's swipe hint reads over the lightest wallpaper`() {
        val scrimmed = Color.Black.copy(alpha = .55f).compositeOver(Color.White)
        assertTrue(ratio(Color.White, scrimmed) >= 4.5f)
    }
}
