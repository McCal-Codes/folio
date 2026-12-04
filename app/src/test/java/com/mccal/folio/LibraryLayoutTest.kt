package com.mccal.folio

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
        assertEquals(0, indexSectionAt(0f, 270f, 27))
        assertEquals(26, indexSectionAt(270f, 270f, 27))
        assertEquals(26, indexSectionAt(999f, 270f, 27))
        assertEquals(0, indexSectionAt(-5f, 270f, 27))
        assertEquals(13, indexSectionAt(135f, 270f, 27))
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

    @Test fun `result columns follow the width and the fold`() {
        val split = LibrarySplit(400f, 16f, 400f)
        assertEquals(1, resultColumns(380f, 260f, null, folded = false))
        assertEquals(2, resultColumns(820f, 260f, split, folded = true))
        assertEquals(3, resultColumns(820f, 260f, split, folded = false))
        assertEquals(2, resultColumns(620f, 260f, split, folded = false))
    }
}
