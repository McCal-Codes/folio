package com.mccal.folio

import com.mccal.folio.market.CompatCheck
import com.mccal.folio.market.DebVersion
import com.mccal.folio.market.FileRef
import com.mccal.folio.market.FolioVersion
import com.mccal.folio.market.IndexPackage
import com.mccal.folio.market.InstalledPackage
import com.mccal.folio.market.LocalizedText
import com.mccal.folio.market.RepoIndex
import com.mccal.folio.market.Source
import com.mccal.folio.market.SourceEntry
import com.mccal.folio.market.SourceSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Beta 10's tweak pages: one row per package whatever versions a source lists, and updates that wait for a newer Folio. */
class MarketVersionPagesTest {
    private val folio = Source("folio://built-in/", name = "Folio", kind = Source.Kind.BUILT_IN)
    private val source = Source("https://someone.example/folio/", name = "Someone")
    private fun v(text: String) = requireNotNull(DebVersion.parse(text))
    private fun listing(id: String, version: String) = IndexPackage(id, v(version), "p/$id-$version.foliopkg", "a".repeat(64), 1024, null, null)
    private fun snapshot(vararg packages: IndexPackage) = SourceSnapshot(
        url = source.url,
        entry = SourceEntry("7028F4F54A35A055", 1_789_000_000L, 14 * 86_400L, FileRef("index.json", "b".repeat(64), 10)),
        index = RepoIndex(LocalizedText.of("Someone"), null, null, null, emptyList(), packages.toList()),
        revocation = null,
        fetchedAt = 1_789_000_000L,
    )

    private fun merged(betas: Boolean, vararg packages: IndexPackage) =
        mergeEntries(emptyList(), folio, null, listOf(source to snapshot(*packages)), betaFor = { betas })

    @Test fun `a source listing several versions is one row, the newest, with betas only when asked for`() {
        val all = arrayOf(listing("dev.a.x", "1.0"), listing("dev.a.x", "1.2~beta1"), listing("dev.a.x", "1.1"))
        val off = merged(false, *all)
        assertEquals(listOf("1.1"), off.map { it.entry.version.text })
        assertNull("several versions of one package are not a name clash", off.single().clash)
        assertEquals(listOf("1.2~beta1"), merged(true, *all).map { it.entry.version.text })
    }

    @Test fun `a package with only a beta is still listed`() {
        assertEquals(listOf("1.0~beta2"), merged(false, listing("dev.a.x", "1.0~beta1"), listing("dev.a.x", "1.0~beta2")).map { it.entry.version.text })
    }

    @Test fun `two sources using one id are still a clash, and one source is not`() {
        val other = Source("https://other.example/", name = "Other")
        val both = mergeEntries(emptyList(), folio, null, listOf(source to snapshot(listing("dev.a.x", "1.0"), listing("dev.a.x", "1.1")), other to snapshot(listing("dev.a.x", "2.0"))))
        assertTrue(both.all { it.clash == MarketEntry.Impostor.ANOTHER_SOURCE })
        assertEquals(2, both.size)
    }

    private fun entry(id: String, version: String) = MarketEntry(listing(id, version), source)
    private fun installed(id: String, sourceUrl: String? = source.url) =
        InstalledPackage(id, v("1.0"), id.substringAfterLast('.'), InstalledPackage.Origin.FOLIO_SOURCE, sourceUrl, 0, emptyList())

    private val fine = entry("dev.a.fine", "1.1")
    private val later = entry("dev.a.later", "1.2")
    private val pulled = entry("dev.a.pulled", "1.2").copy(revokedReason = "Breaks the dock")
    private val held = entry("dev.a.held", "1.2")
    private val entries = listOf(fine, later, pulled, held)
    private val installedAll = entries.associate { it.id to installed(it.id) }
    private val offers = mapOf(fine to UpdateOffer.UPDATE, later to UpdateOffer.NEEDS_NEWER_FOLIO, pulled to UpdateOffer.NEEDS_NEWER_FOLIO, held to UpdateOffer.NEEDS_NEWER_FOLIO)

    @Test fun `an update that needs a newer Folio waits apart, and Update All skips it`() {
        val waiting = waitingForFolio(entries, installedAll, setOf("dev.a.held"), emptySet()) { offers[it] }
        assertEquals("not pulled, not ignored, not an update it could put on", listOf(later), waiting)
        val updates = offeredUpdates(entries, installedAll, setOf("dev.a.held"), emptySet()) { offers[it] }
        assertEquals(listOf(fine), updates)
        assertEquals(listOf("dev.a.fine"), updateAllChanges(updates).map { it.id })
        assertTrue("an entry is never in both lists", updates.none { it in waiting })
    }

    @Test fun `waiting needs the package to be installed from this source, once, as its newest`() {
        assertTrue(waitingForFolio(listOf(later), emptyMap(), emptySet(), emptySet()) { offers[it] }.isEmpty())
        val elsewhere = mapOf(later.id to installed(later.id, "https://another.example/"))
        assertTrue(waitingForFolio(listOf(later), elsewhere, emptySet(), emptySet()) { offers[it] }.isEmpty())
        val newer = entry("dev.a.later", "1.3")
        val both = waitingForFolio(listOf(later, newer), installedAll, emptySet(), emptySet()) { UpdateOffer.NEEDS_NEWER_FOLIO }
        assertEquals(listOf(newer), both)
    }

    @Test fun `the Folio a version waits for comes from the checks Get is refused on, and is null when they do not say`() {
        val release = CompatCheck.Release(FolioVersion(0, 7, 1), FolioVersion(0, 7, 0))
        assertEquals("0.7.1", folioNeeded(listOf(release)))
        assertNull("a check that passes says nothing", folioNeeded(listOf(CompatCheck.Release(FolioVersion(0, 6, 0), FolioVersion(0, 7, 0)))))
        assertNull(folioNeeded(emptyList()))
    }

    @Test fun `a changelog line is the notes for exactly that version, or nothing`() {
        assertNull(updateChangelogLine(null, v("1.1")))
    }
}
