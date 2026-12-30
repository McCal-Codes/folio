package com.mccal.folio.market

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The app and folio-pkg answer the same about every markdown block in conformance/markdown-cases.json (0.7.0
 * checklist, line 9): a page folio-pkg passes must open on the phone, and one the phone refuses must fail folio-pkg.
 * The Python half is MarkdownParityTest in tools/test_folio_pkg.py; both read the same file.
 */
class MarkdownParityTest {
    private val cases = JSONObject(javaClass.getResource("/conformance/markdown-cases.json")!!.readText()).getJSONArray("cases")

    @Test fun `the app gives each case its expected answer`() {
        assertTrue("the shared list has its cases", cases.length() > 10)
        val wrong = (0 until cases.length()).map { cases.getJSONObject(it) }.mapNotNull { case ->
            val block = JSONObject().put("type", "markdown").put("text", case.get("text"))
            val page = JSONObject().put("format", 1).put("blocks", JSONArray().put(block)).toString()
            val result = Depiction.parse(page)
            val answer = if (result is ParseResult.Ok && result.ignored.isEmpty()) "accept" else "reject"
            if (answer == case.getString("expect")) null else "${case.getString("name")}: $answer ($result)".take(300)
        }
        assertEquals("cases the app answers differently from the list", emptyList<String>(), wrong)
    }
}
