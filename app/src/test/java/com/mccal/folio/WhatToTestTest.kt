package com.mccal.folio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class WhatToTestTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "CHANGELOG.md").exists() }

    @Test fun `the list that ships parses, has a release, distinct ids and steps for every item`() {
        val list = assertNotNull(WhatToTest.parse(File(root, "app/src/main/assets/what-to-test.json").readText())).let { WhatToTest.parse(File(root, "app/src/main/assets/what-to-test.json").readText())!! }
        assertTrue(list.release.contains("beta"))
        assertEquals(list.items.size, list.items.map { it.id }.toSet().size)
        assertTrue(list.items.all { it.steps.isNotEmpty() && it.title.length <= 40 })
        assertEquals("the new setup is the optional item", 1, list.items.count { it.action == "setup" })
    }

    @Test fun `the list that ships fits on the page, so no item is left off without a word`() {
        // Read past the page's own cut: the other tests go through parse, which stops at the cap and so cannot see what it drops.
        val items = org.json.JSONObject(File(root, "app/src/main/assets/what-to-test.json").readText()).getJSONArray("items")
        assertTrue("what-to-test.json has ${items.length()} items and the page shows ${WhatToTest.MAX_ITEMS}: cut the list to this beta's items",
            items.length() <= WhatToTest.MAX_ITEMS)
        val long = (0 until items.length()).map { items.getJSONObject(it).getString("title") }.filter { it.length > 40 }
        assertEquals("titles over 40 characters", emptyList<String>(), long)
    }

    @Test fun `the public checklist holds nothing a gated feature needs`() {
        val list = WhatToTest.parse(File(root, "app/src/main/assets/what-to-test.json").readText())!!
        val gated = list.items.filter { it.where.startsWith("Beta supporters and Folio Dev only") }
        assertEquals("gated items belong in docs/dev-notes.md, not the checklist every tester sees: ${gated.map { it.id }}", emptyList<String>(), gated.map { it.id })
    }

    @Test fun `a bad item is skipped and a bad file is refused`() {
        val list = WhatToTest.parse("""{"release":"0.6.9-beta.1","items":[
            {"id":"a","title":"A","steps":["one"]},
            {"id":"b","title":"B","steps":[]},
            {"title":"no id","steps":["x"]},
            {"id":"a","title":"A again","steps":["x"]}]}""")
        assertEquals(listOf("a"), list?.items?.map { it.id })
        assertNull(WhatToTest.parse("not json"))
        assertNull(WhatToTest.parse("""{"items":[{"id":"a","title":"A","steps":["x"]}]}"""))
        assertNull(WhatToTest.parse("""{"release":"r","items":[]}"""))
    }

    @Test fun `answers are counted and only a beta or Folio Dev sees the list`() {
        val list = TestList("r", listOf(TestItem("a", "A", "", listOf("x")), TestItem("b", "B", "", listOf("x")), TestItem("c", "C", "", listOf("x"))))
        assertEquals(2, WhatToTest.answered(list, mapOf("a" to WhatToTest.Result.OK, "c" to WhatToTest.Result.SKIP, "gone" to WhatToTest.Result.BAD)))
        assertTrue(WhatToTest.available("0.6.9-beta.1", "com.mccal.folio"))
        assertTrue(WhatToTest.available("0.6.8", "com.mccal.folio.dev"))
        assertTrue(!WhatToTest.available("0.6.8", "com.mccal.folio"))
    }

    @Test fun `a list shows only for its own build or the next beta, so it never goes stale (REL-48)`() {
        assertTrue(WhatToTest.fresh("0.7.1-beta.1", "0.7.1-beta.1"))
        assertTrue(WhatToTest.fresh("0.7.1-beta.1", "0.7.1-beta.1+1425"))
        assertTrue("prepared ahead for the next beta", WhatToTest.fresh("0.7.1-beta.2", "0.7.1-beta.1+1425"))
        assertTrue(!WhatToTest.fresh("0.7.0-beta.10", "0.7.1-beta.1+1425"))
        assertTrue(!WhatToTest.fresh("0.7.0-beta.10", "0.7.0"))
        assertTrue(!WhatToTest.fresh("0.7.1-beta.3", "0.7.1-beta.1"))
    }
}
