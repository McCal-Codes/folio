package com.mccal.folio.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A listing keeps its manifest as the list wrote it, for Folio to keep once it checks an installed package against it. */
class IndexManifestTextTest {
    private val manifest = """{"format":1,"id":"dev.example.dock","name":"Dock","version":"1.0","author":{"name":"E"},
        "minFolio":"0.6.6","section":"themes","kind":["theme"],"permissions":[],"requires":{"features":["theme"]}}"""

    private fun index(entry: String) = """{"format":1,"name":"E","packages":[{"id":"dev.example.dock","version":"1.0",
        "url":"https://example.com/x","sha256":"${"a".repeat(64)}","size":10$entry}]}"""

    private fun only(text: String): IndexPackage = ((RepoIndex.parse(text) as ParseResult.Ok).value).packages.single()

    @Test fun `a readable manifest is kept as text that reads back to the same manifest`() {
        val listing = only(index(""","manifest":$manifest"""))
        val text = listing.manifestText!!
        assertEquals(listing.manifest, (PackageManifest.parse(text) as ParseResult.Ok).value)
    }

    @Test fun `no manifest, or one this Folio can't read, keeps no text`() {
        assertTrue("a listing needs its manifest", RepoIndex.parse(index("")) is ParseResult.Invalid)
        // A newer format: listed as needing a newer Folio, with nothing to keep.
        val newer = only(index(""","manifest":${manifest.replace("\"format\":1", "\"format\":2")}"""))
        assertNull(newer.manifest)
        assertNull(newer.manifestText)
    }

    @Test fun `a malformed manifest refuses the list rather than keeping its text`() {
        assertTrue(RepoIndex.parse(index(""","manifest":${manifest.replace("\"name\":\"Dock\",", "")}""")) is ParseResult.Invalid)
    }

    @Test fun `a manifest over its own size limit refuses the list, even inside the list's larger one`() {
        val big = manifest.replace("\"name\":\"Dock\"", "\"name\":\"Dock\",\"x\":\"${"y".repeat(PackageManifest.MAX_CHARS)}\"")
        val text = index(""","manifest":$big""")
        assertTrue("still within the list's own cap", text.length < RepoIndex.MAX_CHARS)
        assertTrue(RepoIndex.parse(text) is ParseResult.Invalid)
    }
}
