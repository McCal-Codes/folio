package com.mccal.folio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A name too long for its place slides by a couple of times and then rests. One that slid forever (an island notice, a paused song's
 * title) kept Home redrawing 60 times a second for as long as it showed, seen on a Galaxy Z Fold on 17 Dec 2026.
 */
class MarqueeRestsTest {
    private val root = generateSequence(java.io.File("").absoluteFile) { it.parentFile }.first { java.io.File(it, "CHANGELOG.md").exists() }

    @Test fun `every marquee says how many times it slides, and none slides forever`() {
        val files = java.io.File(root, "app/src/main/java/com/mccal/folio").listFiles { f -> f.extension == "kt" }!!.toList()
        val calls = files.flatMap { file ->
            Regex("""basicMarquee\(([^)]*)\)""").findAll(file.readText()).map { "${file.name}: ${it.value}" }.toList()
        }
        assertTrue("no marquees found", calls.isNotEmpty())
        assertEquals("marquees that slide forever or by Compose's default", emptyList<String>(),
            calls.filterNot { "iterations = FolioMotion.MARQUEE_PASSES" in it })
    }
}
