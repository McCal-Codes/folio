package com.mccal.folio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderSizingTest {
    // The cover screen (about 475 x 751 dp): its card ceiling is 560 dp. The unfolded inner screen (932 x 704 dp): 558 dp left under the title.
    private fun cover(count: Int, fontScale: Float = 1f, handMade: FolderSize? = null, columns: Int = 0) =
        FolderSizing.card(count, handMade, 475f, fontScale, regular = false, maxHeight = 560f, columnSetting = columns)

    private fun unfolded(count: Int, fontScale: Float = 1f, handMade: FolderSize? = null, columns: Int = 0) =
        FolderSizing.card(count, handMade, 932f, fontScale, regular = true, maxHeight = 558f, columnSetting = columns)

    private fun assertCard(card: FolderCard, w: Float, h: Float, columns: Int) {
        assertEquals(w, card.width, .01f); assertEquals(h, card.height, .01f); assertEquals(columns, card.columns)
    }

    @Test fun coverFitsItsApps() {
        assertCard(cover(1), 208f, 168f, 1)
        assertCard(cover(2), 216f, 168f, 2)
        assertCard(cover(4), 216f, 294f, 2)
        assertCard(cover(9), 308f, 420f, 3)
        assertCard(cover(16), 400f, 546f, 4)
    }

    @Test fun unfoldedFitsItsApps() {
        assertCard(unfolded(2), 216f, 168f, 2)
        assertCard(unfolded(4), 216f, 294f, 2)
        assertCard(unfolded(9), 308f, 420f, 3)
        // Four rows of four would be 546 dp, past the 504 dp default: the card gets wider instead of taller.
        assertCard(unfolded(16), 584f, 420f, 6)
    }

    @Test fun manyAppsStopAtTheOldDefaultAndScroll() {
        val c = cover(40)
        assertEquals(4, c.columns); assertEquals(560f, c.height, .01f); assertTrue(c.width <= 408.5f)
        val u = unfolded(40)
        assertEquals(6, u.columns); assertEquals(558f * 560f / 620f, u.height, .01f); assertEquals(584f, u.width, .01f)
    }

    @Test fun neverPastTheOldDefaultOrTheScreen() {
        for (n in listOf(0, 1, 2, 4, 9, 16, 40, 200)) {
            val c = cover(n); val u = unfolded(n)
            assertTrue(c.width <= 475f * .86f + .01f && c.height <= 560f)
            assertTrue(u.width <= 640f && u.height <= 558f * 560f / 620f + .01f)
        }
    }

    @Test fun growsWithAppsAndShrinksWhenTheyLeave() {
        val sizes = (1..16).map { cover(it) }
        for (i in 1 until sizes.size) {
            assertTrue(sizes[i].width >= sizes[i - 1].width)
            assertTrue(sizes[i].height >= sizes[i - 1].height)
        }
        // Size depends only on how many apps are in it now, so apps leaving give the smaller size back.
        assertEquals(cover(4), FolderSizing.card(4, null, 475f, 1f, false, 560f))
        assertTrue(cover(3).height < cover(9).height)
    }

    @Test fun largeTextMakesRowsTallerAndKeepsTheHeaderWide() {
        val big = cover(2, fontScale = 2f)
        // The title (eight characters at 56 sp) and the 48 dp buttons either side: 320 dp, wider than two icons need.
        assertEquals(FolderSizing.minWidth(2f), big.width, .01f)
        assertEquals(320f, big.width, .01f)
        assertTrue(big.height > cover(2).height)
        // 2 lines of 32 dp each.
        assertEquals(168f + 2 * 16f, big.height, .01f)
        val big4 = unfolded(4, fontScale = 2f)
        assertEquals(2 * 148f + 10f + 12f + 40f, big4.height, .01f)
        assertTrue(big4.width >= FolderSizing.minWidth(2f))
        // Never so narrow that the header clips, for any count.
        for (n in listOf(1, 2, 4, 9)) assertTrue(cover(n, 2f).width >= 320f && unfolded(n, 2f).width >= 320f)
    }

    @Test fun aWorkAppAddsALabelLine() {
        val plain = FolderSizing.card(4, null, 475f, 1f, false, 560f)
        val work = FolderSizing.card(4, null, 475f, 1f, false, 560f, profileLine = true)
        assertEquals(plain.height + 2 * 16f, work.height, .01f)
    }

    @Test fun theColumnsSettingIsAnUpperBound() {
        assertEquals(2, cover(16, columns = 2).columns)
        assertEquals(1, cover(16, columns = 1).columns)
        assertEquals(3, unfolded(40, columns = 3).columns)
        // Fewer apps than columns: only the columns it needs.
        assertEquals(2, cover(2, columns = 4).columns)
    }

    @Test fun aHandMadeSizeWins() {
        val mine = FolderSize(350f, 300f)
        for (n in listOf(1, 2, 16, 40)) {
            assertCard(cover(n, handMade = mine), 350f, 300f, 0)
            assertCard(unfolded(n, handMade = mine), 350f, 300f, 0)
        }
        // Still held to the hinge-safe ceilings and the old floors, as before.
        assertCard(cover(4, handMade = FolderSize(900f, 900f)), 520f, 560f, 0)
        assertCard(unfolded(4, handMade = FolderSize(900f, 900f)), 640f, 558f, 0)
        assertCard(cover(4, handMade = FolderSize(10f, 10f)), 280f, 220f, 0)
    }
}
