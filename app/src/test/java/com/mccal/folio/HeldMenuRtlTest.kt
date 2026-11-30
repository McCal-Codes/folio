package com.mccal.folio

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Right-to-left: the app menu and an open App Library category are placed from screen pixels (the held icon's and the tile's
 * place, measured from the screen's left edge), so they must be drawn with an absolute offset. A layout-direction offset
 * mirrored them, and holding an icon on the right opened its menu on the left (30 Nov emulator pass, m2 and m3).
 */
class HeldMenuRtlTest {
    private val root = generateSequence(java.io.File("").absoluteFile) { it.parentFile }.first { java.io.File(it, "CHANGELOG.md").exists() }
    private fun source(name: String) = java.io.File(root, "app/src/main/java/com/mccal/folio/$name").readText()

    @Test fun `an icon on the right of the screen gets its menu on the right, whatever the layout direction`() {
        // A 1968 px wide unfolded screen, a 260 px menu, an icon centered at x = 1700: the menu's left edge is in screen pixels.
        val left = popupLeft(center = 1700f, width = 260f, window = 1968f, margin = 36f)
        assertTrue(left > 1968f / 2)
        assertTrue(left + 260f <= 1968f - 36f)
    }

    @Test fun `a tile on the right opens its card on the right half`() {
        val p = categoryCardPlacement(1500f, 300f, 1700f, 500f, 1968f, 2000f, 600f, 1100f, 700f, 48f, fold = 974f..994f)
        assertFalse(p.crossesFold)
        assertTrue(p.left >= 994f)
    }

    @Test fun `screen-pixel placements are drawn with absoluteOffset so right-to-left does not mirror them`() {
        val menu = source("AppContextMenu.kt")
        assertTrue(menu.contains("AppIcon(app, null, Modifier.absoluteOffset {"))
        assertTrue(menu.contains("Column(Modifier.absoluteOffset {"))
        assertTrue(menu.contains("contentAlignment = androidx.compose.ui.AbsoluteAlignment.TopLeft"))
        val card = source("LibraryCategories.kt")
        assertTrue(card.contains("contentAlignment = androidx.compose.ui.AbsoluteAlignment.TopLeft"))
        assertTrue(card.contains("Column(Modifier.absoluteOffset { androidx.compose.ui.unit.IntOffset(placement.left.toInt(), placement.top.toInt()) }"))
        assertFalse(card.contains("Modifier.offset { androidx.compose.ui.unit.IntOffset(placement.left"))
    }
}
