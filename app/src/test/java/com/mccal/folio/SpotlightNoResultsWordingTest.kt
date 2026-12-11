package com.mccal.folio

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Beta 9 QA: with nothing found, Spotlight said "Try the web search below" under the web search chips. The chips are
 * the item before the no-results lines in Spotlight's one list, so the words point up in every language.
 */
class SpotlightNoResultsWordingTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "CHANGELOG.md").exists() }

    @Test fun `the web search is drawn above the no-results lines, and they say so`() {
        val spotlight = File(root, "app/src/main/java/com/mccal/folio/Spotlight.kt").readText()
        val web = spotlight.indexOf("item(\"web\")")
        val none = spotlight.indexOf("item(\"none\")")
        assertTrue("both items are in the list", web > 0 && none > 0)
        assertTrue("the web search comes first", web < none)
        assertTrue("one list, not drawn upside down", "reverseLayout" !in spotlight)

        val res = File(root, "app/src/main/res")
        val line = Regex("<string name=\"no_results_try_web\">([^<]*)</string>")
        val said = res.listFiles()!!.filter { it.name.startsWith("values") }
            .mapNotNull { dir -> File(dir, "strings.xml").takeIf { it.isFile }?.readText()?.let { line.find(it)?.groupValues?.get(1) }?.let { dir.name to it } }
        assertTrue(said.isNotEmpty())
        val below = listOf("below", "아래", "下方")
        for ((dir, text) in said) assertTrue("$dir: $text", below.none { it in text })
    }
}
