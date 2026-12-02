package com.mccal.folio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** A scrolling list's top edge blurs its rows away instead of turning them see-through (the App Library first). */
class EdgeBlurTest {
    @Test fun `a list at its top is not blurred at all`() {
        for (i in 0..10) assertEquals(0f, edgeBlurLevel(i / 10f, amount = 0f), 0f)
    }

    @Test fun `rows are fully blurred near the edge and sharp where the band ends`() {
        assertEquals(1f, edgeBlurLevel(0f, amount = 1f), 0f)
        assertEquals(1f, edgeBlurLevel(EDGE_BLUR_FULL_PART, amount = 1f), 1e-4f)
        assertEquals(0f, edgeBlurLevel(1f, amount = 1f), 0f)
    }

    @Test fun `the blur only ever grows toward the edge`() {
        var last = 0f
        for (i in 20 downTo 0) {
            val level = edgeBlurLevel(i / 20f, amount = 1f)
            assertTrue("no step back at ${i / 20f}", level >= last)
            last = level
        }
    }

    @Test fun `it comes in with the scroll, not at once`() {
        assertEquals(.5f, edgeBlurLevel(0f, amount = .5f), 1e-4f)
        assertEquals(1f, edgeBlurLevel(0f, amount = 3f), 0f)
        assertEquals(0f, edgeBlurLevel(0f, amount = -1f), 0f)
    }

    @Test fun `rows fade only where they are already almost fully blurred`() {
        assertTrue(edgeBlurLevel(EDGE_BLUR_FADE_PART, amount = 1f) > .95f)
        assertTrue(EDGE_BLUR_FADE_PART < 1f)
    }

    @Test fun `the App Library's lists blur their top edge and fade none of it`() {
        val library = listOf("src/main/java/com/mccal/folio/AppLibrary.kt", "app/src/main/java/com/mccal/folio/AppLibrary.kt")
            .map(::File).first { it.exists() }.readText()
        assertEquals(4, Regex("""fadeTop = false\)\.topEdgeBlur\(""").findAll(library).count())
        assertFalse("a plain top fade is back in the App Library",
            Regex("""\.edgeFade\((listState|state), LIBRARY_FADE_DP\.dp\)""").containsMatchIn(library))
    }
}
