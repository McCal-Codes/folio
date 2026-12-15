package com.mccal.folio

import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextDecoration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Markdown subset `format-v1.md` promises a package's page, and the promise that nothing else is touched. */
class MarketTextTest {

    // Beta 9 QA: a failed checksum showed "that download doesn't match the source's checksum" as a banner.
    @Test fun `a reason said on its own line starts with a capital`() {
        assertEquals("That download doesn't match the source's checksum", MarketText.standalone("that download doesn't match the source's checksum"))
        assertEquals("Folio couldn't apply that package", MarketText.standalone("Folio couldn't apply that package"))
    }

    // Beta 9 QA: an update whose checksum failed left the old version on, and the row showed the success check anyway.
    @Test fun `the done check is for a version going on, not for one that stayed`() {
        assertTrue("a first install", installSucceeded(null, "1.0"))
        assertTrue("an update", installSucceeded("1.0", "1.1"))
        assertTrue("a failed update leaves the old version", !installSucceeded("1.0", "1.0"))
        assertTrue("a failed install leaves nothing", !installSucceeded(null, null))
    }

    private fun para(text: String) = MarketText.Block.Para(text)
    private fun item(text: String, marker: String = "•", level: Int = 0) = MarketText.Block.Item(marker, level, text)
    private fun page(source: String) = MarketText.inline(source, page = true)

    @Test fun `a blank line starts a new paragraph, and wrapped lines join back up`() {
        assertEquals(
            listOf(para("One line wrapped by the author."), para("A second paragraph.")),
            MarketText.blocks("One line\nwrapped by the author.\n\nA second paragraph."),
        )
    }

    @Test fun `each list line is its own bullet, with or without a blank line before the list`() {
        val expected = listOf(para("What it does:"), item("One thing"), item("Another thing"))
        assertEquals(expected, MarketText.blocks("What it does:\n\n- One thing\n- Another thing"))
        assertEquals(expected, MarketText.blocks("What it does:\n* One thing\n+ Another thing"))
        assertEquals(listOf(item("One thing that wraps"), item("Two")), MarketText.blocks("- One thing\n  that wraps\n- Two"))
    }

    @Test fun `numbered and indented lists keep their numbers and levels`() {
        assertEquals(
            listOf(item("Open it", "1."), item("the cover", level = 1), item("Turn it on", "2.")),
            MarketText.blocks("1. Open it\n  - the cover\n2) Turn it on"),
        )
        assertEquals("a wrapped number is not a list", listOf(para("It sold 12. That is all")), MarketText.blocks("It sold\n12. That is all"))
    }

    @Test fun `headings and lines`() {
        assertEquals(
            listOf(MarketText.Block.Heading(1, "Setup"), para("Words."), MarketText.Block.Line, MarketText.Block.Heading(3, "More")),
            MarketText.blocks("# Setup\nWords.\n\n---\n### More"),
        )
        assertEquals("a hashtag is not a heading", listOf(para("#folio")), MarketText.blocks("#folio"))
    }

    @Test fun `quotes hold blocks of their own, and a spoiler is not a quote`() {
        assertEquals(
            listOf(MarketText.Block.Quote(listOf(para("Said once"), MarketText.Block.Quote(listOf(para("before")))))),
            MarketText.blocks("> Said\n> once\n> > before"),
        )
        assertEquals(listOf(para(">!hidden!<")), MarketText.blocks(">!hidden!<"))
        assertTrue("too deep stays as typed", MarketText.blocks(">".repeat(30) + " deep").toString().contains("> deep"))
    }

    @Test fun `code keeps its lines, and a fence nobody closed stays as typed`() {
        assertEquals(listOf(MarketText.Block.Code("  a **b**\n\nc")), MarketText.blocks("```json\n  a **b**\n\nc\n```"))
        assertEquals(listOf(para("``` a")), MarketText.blocks("```\na"))
    }

    @Test fun `a table needs its line of dashes, and never loses a cell`() {
        val table = MarketText.blocks("| Screen | Works |\n|:--|--:|\n| Cover | yes \\| no |\n| Inner |").single() as MarketText.Block.Table
        assertEquals(listOf(MarketText.Align.START, MarketText.Align.END), table.align)
        assertEquals(listOf(listOf("Screen", "Works"), listOf("Cover", "yes | no"), listOf("Inner", "")), table.rows)
        assertEquals("no dashes", listOf(para("a | b c | d")), MarketText.blocks("a | b\nc | d"))
        assertTrue("an extra cell", MarketText.blocks("|a|b|\n|-|-|\n|1|2|3|").none { it is MarketText.Block.Table })
        assertEquals("the words after it are still there", para("After."), MarketText.blocks("|a|b|\n|-|-|\n|1|2|\nAfter.").last())
    }

    @Test fun `a page can strike, raise, escape and show code`() {
        val text = page("~~old~~ new^(1) `a*b` \\*plain\\*")
        assertEquals("old new1 a*b *plain*", text.text)
        assertEquals(1, text.spanStyles.count { it.item.textDecoration == TextDecoration.LineThrough })
        assertEquals(1, text.spanStyles.count { it.item.baselineShift == BaselineShift.Superscript })
        assertEquals(1, text.spanStyles.count { it.item.fontFamily == FontFamily.Monospace })
        // What's New and Tips go through the same reader, and their words are not a page's.
        assertEquals("~~old~~ \\* ^(1)", MarketText.inline("~~old~~ \\* ^(1)").text)
    }

    @Test fun `an escaped marker does not end the emphasis around it`() {
        for ((typed, shown) in listOf("*a\\*b*" to "a*b", "**a\\***" to "a*", "~~a\\~~b~~" to "a~~b", "*a\\\\*" to "a\\")) {
            val text = page(typed)
            assertEquals(shown, text.text)
            val style = text.spanStyles.single()
            assertEquals(typed, 0 to shown.length, style.start to style.end)
        }
    }

    @Test fun `markers on a page hug their words`() {
        for (plain in listOf("2 * 3 * 4", "snake_case_name", "a_b and c_d", "* *")) {
            assertEquals(plain, page(plain).text)
            assertTrue(plain, page(plain).spanStyles.isEmpty())
        }
    }

    @Test fun `a bare https address is a link, without the sentence's full stop`() {
        val source = "See https://folio.mccal.dev/a_(b). Not http://example.com, though."
        val text = page(source)
        assertEquals(source, text.text)
        assertEquals("https://folio.mccal.dev/a_(b)", (text.getLinkAnnotations(0, text.length).single().item as LinkAnnotation.Url).url)
    }

    @Test(timeout = 10_000) fun `the longest awkward pages are still read quickly`() {
        val most = com.mccal.folio.market.Depiction.MAX_MARKDOWN
        for (piece in listOf("*", "_a", "**a *", "[", "`", "> ", "|", "|-", "~~a ", "^(", "- ", "#", "https://", "\\", "```\n", "a|b\n-|-\n", "1. ")) {
            MarketText.blocks(piece.repeat(most / piece.length)).forEach { if (it is MarketText.Block.Para) page(it.text) }
        }
    }

    @Test fun `bold and italic are styles, not characters`() {
        val text = MarketText.inline("Warm icons for **2,400** apps, *mostly*.")
        assertEquals("Warm icons for 2,400 apps, mostly.", text.text)
        val bold = text.spanStyles.single { it.item.fontWeight == FontWeight.SemiBold }
        assertEquals("2,400", text.text.substring(bold.start, bold.end))
        val italic = text.spanStyles.single { it.item.fontStyle == FontStyle.Italic }
        assertEquals("mostly", text.text.substring(italic.start, italic.end))
    }

    @Test fun `words between backticks are shown without the backticks`() {
        assertEquals("reads a .novabackup file", MarketText.inline("reads a `.novabackup` file").text)
        assertEquals("markers inside are not read", "use *args here", MarketText.inline("use `*args` here").text)
        assertTrue(MarketText.inline("use `*args` here").spanStyles.isEmpty())
        assertEquals("one backtick alone stays", "a ` on its own", MarketText.inline("a ` on its own").text)
        assertEquals("an empty pair stays", "an `` empty pair", MarketText.inline("an `` empty pair").text)
    }

    @Test fun `a marker with nothing to close it stays as it was typed`() {
        assertEquals("2 * 3 is 6", MarketText.inline("2 * 3 is 6").text)
        assertEquals("**almost bold", MarketText.inline("**almost bold").text)
        assertTrue(MarketText.inline("2 * 3 is 6").spanStyles.isEmpty())
    }

    @Test fun `a link becomes a link`() {
        val text = MarketText.inline("Read the [guide](https://folio.mccal.dev/guide) first.")
        assertEquals("Read the guide first.", text.text)
        val link = text.getLinkAnnotations(0, text.length).single()
        assertEquals("https://folio.mccal.dev/guide", (link.item as LinkAnnotation.Url).url)
        assertEquals("guide", text.text.substring(link.start, link.end))
    }

    @Test fun `anything but https is left as text`() {
        for (url in listOf("http://example.com", "javascript:alert(1)", "folio://package/x", "/etc/passwd")) {
            val text = MarketText.inline("Open [this]($url) now.")
            assertEquals("Open [this]($url) now.", text.text)
            assertTrue("$url should not be a link", text.getLinkAnnotations(0, text.length).isEmpty())
        }
    }

    @Test fun `no images, no html`() {
        val source = "![shot](x.png)\n\n![shot](https://example.com/x.png)\n\n<b>bold</b> & <script>x</script>"
        val words = MarketText.blocks(source).map { page((it as MarketText.Block.Para).text) }
        assertEquals("![shot](x.png)", words[0].text)
        assertEquals("the address is a link to tap, never a picture Folio loads", "!shot", words[1].text)
        assertEquals("<b>bold</b> & <script>x</script>", words[2].text)
    }

    @Test fun `the real pages read as plain paragraphs`() {
        // Folio's own packages are written without markers, so nothing in them should be reinterpreted.
        val cabinet = "Flick up on an app icon and a small panel opens over the Home screen - above the icon " +
            "where there is room for it.\n\nThe gesture only claims a clear upward flick."
        val blocks = MarketText.blocks(cabinet)
        assertEquals(2, blocks.size)
        assertTrue(blocks.all { it is MarketText.Block.Para && page(it.text).spanStyles.isEmpty() })
    }
}
