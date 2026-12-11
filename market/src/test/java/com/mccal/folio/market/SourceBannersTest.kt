package com.mccal.folio.market

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * A source's banner carousel (`banners` in index.json, 0.7.0 beta 9). It rides in the signed index, so it is read with
 * the list; and it is read leniently, so a broken banner never costs the source its packages.
 */
class SourceBannersTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "CHANGELOG.md").exists() }
    private val folioIndex = File(root, "docs/sdk/source/index.json").readText()

    /** Folio's own index with its `banners` replaced by [banners], or taken out when it is null. */
    private fun index(banners: Any?): String = JSONObject(folioIndex).apply {
        remove("banners")
        if (banners != null) put("banners", banners)
    }.toString()

    private fun read(text: String): Pair<RepoIndex, List<String>> {
        val result = RepoIndex.parse(text)
        assertTrue("the index itself is always read: $result", result is ParseResult.Ok)
        result as ParseResult.Ok
        return result.value to result.ignored
    }

    private fun banner(image: String = "assets/heroes/cabinet.webp", title: Any? = "Cabinet", pkg: String? = "com.mccal.folio.cabinet", url: String? = null) =
        JSONObject().apply {
            put("image", image)
            if (title != null) put("title", title)
            if (pkg != null) put("package", pkg)
            if (url != null) put("url", url)
        }

    @Test fun `Folio's own index has banners for its tweaks, and every one points at a package it lists`() {
        val (index, skipped) = read(folioIndex)
        assertEquals(emptyList<String>(), skipped)
        assertNotNull(index.banners)
        val banners = index.banners!!
        assertTrue(banners.items.size >= 8)
        val ids = index.packages.map { it.id }.toSet()
        banners.items.forEach { assertTrue(it.packageId, it.packageId in ids) }
        assertEquals(2f, banners.aspect!!, 0.001f)
    }

    @Test fun `a valid carousel reads every field`() {
        val (index, skipped) = read(index(JSONObject()
            .put("itemSize", JSONObject().put("width", 263).put("height", 148))
            .put("cornerRadius", 10)
            .put("items", JSONArray()
                .put(banner())
                .put(banner(title = JSONObject().put("en", "Read the guide").put("de", "Lies die Anleitung"), pkg = null, url = "https://example.com/guide")))))
        assertEquals(emptyList<String>(), skipped)
        val banners = index.banners!!
        assertEquals(263, banners.itemWidth)
        assertEquals(148, banners.itemHeight)
        assertEquals(10, banners.cornerRadius)
        assertEquals(listOf("com.mccal.folio.cabinet", null), banners.items.map { it.packageId })
        assertEquals("https://example.com/guide", banners.items[1].url)
        assertEquals("Read the guide", banners.items[1].title.english)
    }

    @Test fun `no banners is no carousel, and nothing is skipped`() {
        val (index, skipped) = read(index(null))
        assertNull(index.banners)
        assertEquals(emptyList<String>(), skipped)
    }

    @Test fun `a broken banner is left out and said, and the rest of the carousel stays`() {
        val (index, skipped) = read(index(JSONObject().put("items", JSONArray()
            .put(banner(image = "/etc/passwd"))                              // not a path on the source
            .put(banner(title = null))                                       // no words for TalkBack
            .put(banner(url = "https://example.com"))                        // a package and a link
            .put(banner(pkg = null))                                         // neither
            .put(banner(pkg = null, url = "http://example.com"))             // not https
            .put(banner().put("sparkle", true))                              // a field from a newer Folio: kept, and said
            .put(banner(image = "assets/heroes/duet.webp", pkg = "com.mccal.folio.duet")))))
        assertEquals(listOf("com.mccal.folio.cabinet", "com.mccal.folio.duet"), index.banners!!.items.map { it.packageId })
        assertEquals(6, skipped.size)
        assertTrue(skipped.toString(), skipped.all { it.startsWith("banners") })
        assertEquals("every package is still there", JSONObject(folioIndex).getJSONArray("packages").length(), index.packages.size)
    }

    @Test fun `a carousel that can't be read at all is no carousel, and the index is still read`() {
        for (broken in listOf<Any>(
            "banners",                                                                           // not an object
            JSONArray().put(banner()),                                                           // Sileo's list, without the object
            JSONObject(),                                                                        // no items
            JSONObject().put("items", JSONArray()),                                              // an empty list
            JSONObject().put("items", JSONArray().put("assets/a.webp")),                         // an item that isn't an object
            JSONObject().put("items", JSONArray().put(banner())).put("cornerRadius", 400),       // out of range
            JSONObject().put("items", JSONArray().put(banner())).put("itemSize", "{263, 148}"),  // Sileo's spelling
            JSONObject().put("items", JSONArray().put(banner())).put("itemSize", JSONObject().put("width", 263)),
            JSONObject().put("items", JSONArray().apply { repeat(SourceBanners.MAX_ITEMS + 1) { put(banner()) } }),
            JSONObject().put("items", JSONArray().put(banner(title = null))),                    // its only banner is broken
        )) {
            val (index, skipped) = read(index(broken))
            assertNull(broken.toString(), index.banners)
            assertTrue(broken.toString(), skipped.isNotEmpty())
        }
    }

    @Test fun `an older Folio's reader would skip the field rather than refuse the index`() {
        // What beta 8 does with a field it doesn't know, and why a source can add banners without breaking it.
        val p = Problems()
        Fields(JSONObject(folioIndex), "", p, setOf("\$schema", "format", "name", "description", "icon", "issuesUrl", "featured", "packages"))
        assertEquals(listOf("banners"), p.ignored)
        assertEquals(emptyList<String>(), p.errors)
    }
}
