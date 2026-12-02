package com.mccal.folio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Labels that break only between words at any text size ([wordFitScale], [columnsForLabels], [stackRowControls], [tileLabelSlot]). */
class WordFitTest {
    @Test fun `words split only on spaces`() {
        assertEquals(listOf("Productivity", "&", "Finance"), labelWords(" Productivity  & Finance "))
        assertEquals(emptyList<String>(), labelWords("   "))
    }

    @Test fun `a word that fits keeps the full size`() {
        assertEquals(1f, wordFitScale(80f, 100f, .5f), 0f)
        assertEquals(1f, wordFitScale(0f, 100f, .5f), 0f)
    }

    @Test fun `a word wider than its line shrinks the type until it fits, never below the floor`() {
        assertEquals(.8f, wordFitScale(125f, 100f, .5f), 1e-6f)
        // 200% text: the floor is the normal size (1 / 2), so it never shrinks past the phone's normal labels.
        assertEquals(.5f, wordFitScale(400f, 100f, .5f), 0f)
    }

    @Test fun `normal text keeps the open category's columns`() {
        // 300 px of room, 84 px cells, labels need 60 + 4: three columns, as before.
        assertEquals(3, columnsForLabels(300f, 84f, 60f, 4f, 2, 6))
        assertEquals(6, columnsForLabels(1000f, 84f, 60f, 4f, 2, 6))
    }

    @Test fun `large text gets fewer columns so labels keep a gap`() {
        // "Settings" 130 px wide at 200%: two columns of 150, not three that would make labels touch.
        assertEquals(2, columnsForLabels(300f, 84f, 130f, 4f, 2, 6))
        // Never fewer than the minimum.
        assertEquals(2, columnsForLabels(100f, 84f, 300f, 4f, 2, 6))
    }

    @Test fun `controls move under a name whose widest word does not fit beside them`() {
        assertTrue(stackRowControls(longestWord = 150f, lines = 2, room = 120f))
        assertTrue(stackRowControls(longestWord = 100f, lines = 3, room = 120f))
        assertFalse(stackRowControls(longestWord = 100f, lines = 2, room = 120f))
    }

    @Test fun `a one-line label sits where it always did and a two-line one starts on the same line`() {
        // Normal text: 15 dp lines in a 48 dp slot. One line is centered (top 16.5), two lines start there too and still fit.
        val (top, height) = tileLabelSlot(15f, 48f)
        assertEquals(16.5f, top, 1e-6f)
        assertEquals(48f, height, 1e-6f)
        // 200% text: 30 dp lines. The slot grows so two lines fit below the shared first line.
        val (bigTop, bigHeight) = tileLabelSlot(30f, 48f)
        assertEquals(9f, bigTop, 1e-6f)
        assertEquals(69f, bigHeight, 1e-6f)
    }
}
