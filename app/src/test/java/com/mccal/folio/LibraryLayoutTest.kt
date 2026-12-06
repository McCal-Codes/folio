package com.mccal.folio

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryLayoutTest {
    private val az = ('A'..'Z').map { it.toString() } + "#"

    private fun shown(marks: List<IndexMark>) = marks.joinToString("") { if (it is IndexMark.Letter) it.text else "." }

    @Test fun `every letter shows when they fit`() {
        val marks = indexMarks(az, 27)
        assertEquals(27, marks.size)
        assertTrue(marks.all { it is IndexMark.Letter })
        assertEquals(26, (marks.last() as IndexMark.Letter).section)
    }

    @Test fun `too many letters become a reduced set from first to last with dots between`() {
        val marks = indexMarks(az, 13)
        assertTrue(marks.size <= 13)
        assertEquals("A", (marks.first() as IndexMark.Letter).text)
        assertEquals("#", (marks.last() as IndexMark.Letter).text)
        marks.forEachIndexed { i, m -> assertEquals(i % 2 == 1, m is IndexMark.Dot) }
        assertEquals("A.C.G.J.M.O.R.U.W.Z.#".length, shown(indexMarks(az, 21)).length)
    }

    @Test fun `very little room keeps the first letter, nothing keeps nothing`() {
        assertEquals("A", shown(indexMarks(az, 1)))
        assertEquals("A.#", shown(indexMarks(az, 3)))
        assertTrue(indexMarks(az, 0).isEmpty())
        assertTrue(indexMarks(emptyList(), 10).isEmpty())
    }

    @Test fun `a touch maps to a section along the whole strip`() {
        val all = indexMarks(az, 27)
        assertEquals(0, indexSectionAt(0f, 270f, 27, all))
        assertEquals(26, indexSectionAt(270f, 270f, 27, all))
        assertEquals(26, indexSectionAt(999f, 270f, 27, all))
        assertEquals(0, indexSectionAt(-5f, 270f, 27, all))
        assertEquals(13, indexSectionAt(135f, 270f, 27, all))
        assertEquals(0, indexSectionAt(10f, 0f, 27, all))
    }

    /** What a touch in the middle of each drawn mark answers, on a strip with 10 per mark. */
    private fun middles(marks: List<IndexMark>, count: Int = az.size) =
        marks.indices.map { indexSectionAt(it * 10f + 5f, marks.size * 10f, count, marks) }

    @Test fun `on a compressed rail the dot between L and N is M`() {
        val marks = indexMarks(az, 25)
        assertEquals("A.C.E.H.J.L.N.P.R.U.W.Y.#", shown(marks))
        val l = shown(marks).indexOf('L')
        val height = marks.size * 10f
        fun letter(y: Float) = az[indexSectionAt(y, height, az.size, marks)]
        assertEquals("L", letter(l * 10f + 9.9f))
        assertEquals("M", letter((l + 1) * 10f + .1f))
        assertEquals("M", letter((l + 1) * 10f + 9.9f))
        assertEquals("N", letter((l + 2) * 10f + .1f))
    }

    @Test fun `every shown letter answers where it is drawn, however compressed`() {
        for (slots in 3 until az.size) {
            val marks = indexMarks(az, slots)
            middles(marks).forEachIndexed { i, section ->
                val mark = marks[i]
                if (mark is IndexMark.Letter) assertEquals("$slots slots, ${shown(marks)}", mark.section, section)
            }
        }
    }

    @Test fun `scrubbing down any rail reaches every section in order`() {
        for (slots in 1..az.size) {
            val marks = indexMarks(az, slots)
            val height = marks.size * 40f
            val path = (0..(height * 4).toInt()).map { indexSectionAt(it / 4f, height, az.size, marks) }
            assertEquals("$slots slots, ${shown(marks)}", az.indices.toList(), path.distinct())
            assertEquals("$slots slots goes down only", path.sorted(), path)
        }
    }

    @Test fun `a section is marked at its letter, or at the dot that stands for it`() {
        val marks = indexMarks(az, 25)
        val l = shown(marks).indexOf('L')
        assertEquals(l, indexMarkFor(marks, az.indexOf("L")))
        assertEquals(l + 1, indexMarkFor(marks, az.indexOf("M")))
        assertEquals(l + 2, indexMarkFor(marks, az.indexOf("N")))
        assertEquals(0, indexMarkFor(marks, 0))
        assertEquals(marks.lastIndex, indexMarkFor(marks, az.lastIndex))
        assertEquals("one letter marks whatever is current", 0, indexMarkFor(indexMarks(az, 1), 20))
        assertEquals(-1, indexMarkFor(emptyList(), 3))
    }

    @Test fun `the current section is the one at the top, or the one picked once the list is at its end`() {
        val starts = listOf(1, 5, 9, 12, 14)
        assertEquals(0, currentIndexSection(starts, 0, -1, canScrollForward = true))
        assertEquals(2, currentIndexSection(starts, 10, -1, canScrollForward = true))
        assertEquals("the last section cannot reach the top", 4, currentIndexSection(starts, 10, 4, canScrollForward = false))
        assertEquals("scrolled back up, the top speaks again", 2, currentIndexSection(starts, 10, 4, canScrollForward = true))
        assertEquals("never behind the top", 3, currentIndexSection(starts, 12, 1, canScrollForward = false))
        assertEquals("a pick from a longer index", 2, currentIndexSection(starts, 10, 9, canScrollForward = false))
    }

    @Test fun `the list ends where the keyboard starts`() {
        // A cover window 1972 tall, the library ending 1900 down, a keyboard 700 tall: the last 628 are under the keys.
        assertEquals(628f, keyboardCoverPx(1900f, 1972, 700), 0f)
        assertEquals("no keyboard, nothing covered", 0f, keyboardCoverPx(1900f, 1972, 0), 0f)
        assertEquals("a list that ends above the keyboard keeps its height", 0f, keyboardCoverPx(1200f, 1972, 700), 0f)
        assertEquals("never more than the list has", 300f, keyboardCoverPx(300f, 400, 4000), 0f)
        assertEquals("before the list is placed", 0f, keyboardCoverPx(0f, 1972, 700), 0f)
    }

    @Test fun `the index counts only the rows that are drawn above A to Z`() {
        assertEquals("nothing downloading: A to Z starts the list", 0, libraryLeadRows(workPaused = false, editing = false, searching = false, downloading = false))
        assertEquals(1, libraryLeadRows(workPaused = false, editing = false, searching = false, downloading = true))
        assertEquals("the web search row", 1, libraryLeadRows(workPaused = false, editing = false, searching = true, downloading = false))
        assertEquals("searching shows the web row, not Downloading", 1, libraryLeadRows(workPaused = false, editing = false, searching = true, downloading = true))
        assertEquals(2, libraryLeadRows(workPaused = true, editing = false, searching = true, downloading = false))
        assertEquals("choosing Home apps has neither row", 0, libraryLeadRows(workPaused = false, editing = true, searching = true, downloading = true))
    }

    @Test fun `a narrow library is one list`() {
        assertNull(librarySplit(380f, minPane = 300f, gap = 16f))
    }

    @Test fun `a wide library splits on the fold when both sides fit`() {
        val s = librarySplit(820f, 300f, 16f, foldStart = 400f, foldEnd = 420f)!!
        assertEquals(LibrarySplit(400f, 20f, 400f), s)
        // The library is not centered on the fold: the sides follow the real fold.
        assertEquals(LibrarySplit(360f, 20f, 440f), librarySplit(820f, 300f, 16f, 360f, 380f))
    }

    @Test fun `on the fold each pane keeps a gutter clear of the hinge`() {
        val s = librarySplit(820f, 300f, 16f, foldStart = 400f, foldEnd = 420f, foldGutter = 12f)!!
        assertEquals(LibrarySplit(388f, 44f, 388f), s)
        assertTrue(s.start <= 400f - 12f && s.start + s.gap >= 420f + 12f)
        // A gutter that leaves a side too narrow falls back to the even split.
        assertEquals(LibrarySplit(402f, 16f, 402f), librarySplit(820f, 300f, 16f, foldStart = 305f, foldEnd = 325f, foldGutter = 12f))
    }

    @Test fun `with no fold, or one too close to an edge, it splits evenly`() {
        assertEquals(LibrarySplit(402f, 16f, 402f), librarySplit(820f, 300f, 16f))
        assertEquals(LibrarySplit(402f, 16f, 402f), librarySplit(820f, 300f, 16f, foldStart = 100f, foldEnd = 120f))
    }

    private fun reads(text: Color, on: Color) =
        contrastRatio(text.luminance(), on.luminance()) >= FolioIsland.TEXT_MIN_CONTRAST

    /** [appearance] as Home hands it down with Reduce Transparency on: nearly solid glass, light under dark Home ink and dark under white. */
    private fun solid(appearance: DuoPalette) = listOf(FolioColors.LightBackground, FolioColors.SecondaryBackground)
        .map { appearance.copy(glass = tintedGlass(it, 0xFF3366CC.toInt(), .14f)) }

    @Test fun `the panel's ink and the marker's letter read with Reduce Transparency off and on`() {
        for (appearance in listOf(LightDuoPalette, DarkDuoPalette)) for (home in listOf(appearance) + solid(appearance)) {
            val panel = libraryPanelPalette(home)
            val marker = indexMarkerColors(panel.ink, panel.glass)
            assertTrue("panel ink on $home", reads(panel.ink, panel.glass))
            assertTrue("marker letter on $home", reads(marker.letter, marker.fill))
            assertEquals(panel.ink, marker.fill)
            assertEquals("the letter chips follow the ink", panel.ink == DarkDuoPalette.ink, panel.dark)
        }
    }

    @Test fun `with Reduce Transparency off the panel and the marker keep their colors`() {
        for (appearance in listOf(LightDuoPalette, DarkDuoPalette)) {
            assertEquals(appearance, libraryPanelPalette(appearance))
            assertEquals(IndexMarkerColors(appearance.ink, appearance.glass), indexMarkerColors(appearance.ink, appearance.glass))
        }
    }

    /** The panel as it reaches the screen over a light and a dark backdrop, plain and under the faint light across its top. */
    private fun drawn(glass: Color, solid: Boolean) = listOf(Color.White, Color.Black).flatMap { behind ->
        val panel = libraryPanelColor(glass, solid).compositeOver(behind)
        listOf(panel, LibraryPanelSheen.compositeOver(panel))
    }

    @Test fun `with Reduce Transparency on the panel's text reads on the panel as drawn`() {
        for (appearance in listOf(LightDuoPalette, DarkDuoPalette)) for (home in solid(appearance)) {
            val panel = libraryPanelPalette(home)
            for (surface in drawn(panel.glass, solid = true)) {
                // Full ink, then the quieter category line under a result and the web search heading.
                for (alpha in listOf(1f, .78f, .75f)) assertTrue("ink at $alpha on $surface", reads(panel.ink.copy(alpha = alpha).compositeOver(surface), surface))
            }
        }
    }

    @Test fun `with Reduce Transparency on the search field's placeholder and icons read on the field as drawn`() {
        val ratios = mutableListOf<Pair<String, Double>>()
        for (appearance in listOf(LightDuoPalette, DarkDuoPalette)) for (home in solid(appearance)) {
            val panel = libraryPanelPalette(home)
            for (surface in drawn(panel.glass, solid = true)) {
                val field = panel.ink.copy(alpha = SEARCH_FIELD_ALPHA).compositeOver(surface)
                val hint = panel.ink.copy(alpha = SEARCH_HINT_ALPHA).compositeOver(field)
                ratios += "${if (panel.dark) "dark" else "light"} ink on $surface" to contrastRatio(hint.luminance(), field.luminance()).toDouble()
            }
        }
        println("search hint worst %.2f:1 of ${ratios.size}".format(ratios.minOf { it.second }))
        val low = ratios.filter { it.second < FolioIsland.TEXT_MIN_CONTRAST }
        assertTrue("placeholder under ${FolioIsland.TEXT_MIN_CONTRAST}:1 in ${low.size} of ${ratios.size} (worst %.2f:1): $low".format(ratios.minOf { it.second }), low.isEmpty())
    }

    /** The default wallpaper's solid glass, read back from the screen: more tinted than the cases above, which pass where it did not. */
    @Test fun `the search field's placeholder reads on the default wallpaper's solid glass`() {
        val panel = libraryPanelPalette(DarkDuoPalette.copy(glass = Color(0xFF2B3A3D)))
        for (surface in drawn(panel.glass, solid = true)) {
            val field = panel.ink.copy(alpha = SEARCH_FIELD_ALPHA).compositeOver(surface)
            assertTrue("placeholder on $field", reads(panel.ink.copy(alpha = SEARCH_HINT_ALPHA).compositeOver(field), field))
        }
    }

    @Test fun `the panel is as solid as its glass with Reduce Transparency on, and as thin as before with it off`() {
        for (appearance in listOf(LightDuoPalette, DarkDuoPalette)) {
            for (home in solid(appearance)) assertEquals(home.glass, libraryPanelColor(home.glass, solid = true))
            assertEquals(appearance.glass.copy(alpha = .48f), libraryPanelColor(appearance.glass, solid = false))
        }
    }

    @Test fun `the marker's letter still reads where the glass matches the pill`() {
        for (appearance in listOf(LightDuoPalette, DarkDuoPalette)) for (home in solid(appearance)) {
            val marker = indexMarkerColors(appearance.ink, home.glass)
            assertTrue("marker letter on $home", reads(marker.letter, marker.fill))
        }
    }

    @Test fun `result columns follow the width and the fold`() {
        val split = LibrarySplit(400f, 16f, 400f)
        assertEquals(1, resultColumns(380f, 260f, null, folded = false))
        assertEquals(2, resultColumns(820f, 260f, split, folded = true))
        assertEquals(3, resultColumns(820f, 260f, split, folded = false))
        assertEquals(2, resultColumns(620f, 260f, split, folded = false))
    }
}
