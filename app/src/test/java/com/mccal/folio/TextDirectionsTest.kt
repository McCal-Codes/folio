package com.mccal.folio

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** English text in a right-to-left layout keeps its own order and sits at the layout's start; number pairs keep theirs. */
class TextDirectionsTest {
    @Test fun `every theme style takes its direction from its content`() {
        val t = Typography().followingContent(LayoutDirection.Rtl)
        listOf(t.displayLarge, t.headlineSmall, t.titleMedium, t.bodyLarge, t.bodySmall, t.labelLarge, t.labelSmall)
            .forEach { assertEquals(TextDirection.Content, it.textDirection) }
    }

    @Test fun `right to left aligns text to the right, the layout's start edge`() =
        assertEquals(TextAlign.Right, TextStyle().followingContent(LayoutDirection.Rtl).textAlign)

    @Test fun `left to right aligns text to the left, as before`() =
        assertEquals(TextAlign.Left, TextStyle().followingContent(LayoutDirection.Ltr).textAlign)

    @Test fun `a style's own alignment is kept`() =
        assertEquals(TextAlign.Center, TextStyle(textAlign = TextAlign.Center).followingContent(LayoutDirection.Rtl).textAlign)

    @Test fun `the page indicator reads current then total, wrapped in left-to-right marks`() {
        val label = pageOfPages(1, 20)
        assertEquals("‎1 / 20‎", label)
        assertEquals("1 / 20", label.filter { it != '‎' })
    }

    @Test fun `a widget size reads width then height`() {
        val label = spanSize(4, 1)
        assertTrue(label.startsWith("‎") && label.endsWith("‎"))
        assertEquals("4 × 1", label.trim('‎'))
    }
}
