package com.mccal.folio

import com.mccal.folio.market.DebVersion
import com.mccal.folio.market.Depiction
import com.mccal.folio.market.DepictionBlock
import com.mccal.folio.market.ChangelogEntry
import com.mccal.folio.market.IndexPackage
import com.mccal.folio.market.InstalledPackage
import com.mccal.folio.market.LocalizedText
import com.mccal.folio.market.MarketQueue
import com.mccal.folio.market.Source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Beta 9's Updates list: Update All (Sileo's Upgrade All, into the Review queue), what changed on each row, and Ignore
 * Updates (a hold per package, as apt-mark hold). All three read [offeredUpdates], the one list the notice reads too.
 */
class MarketUpdatesListTest {
    private val source = Source("https://someone.example/folio/", name = "Someone")
    private fun v(text: String) = requireNotNull(DebVersion.parse(text))

    private fun listing(id: String, version: String = "1.1.0") =
        MarketEntry(IndexPackage(id, v(version), "p/$id.foliopkg", "a".repeat(64), 1024, null, null), source)

    private val cabinet = listing("dev.a.cabinet")
    private val duet = listing("dev.a.duet")
    private val tilt = listing("dev.a.tilt")
    private val later = listing("dev.a.later")
    private val pulled = listing("dev.a.pulled").copy(revokedReason = "Breaks the dock")
    private val entries = listOf(cabinet, duet, tilt, later, pulled)
    private val offers = mapOf(
        cabinet to UpdateOffer.UPDATE, duet to UpdateOffer.UPDATE, tilt to UpdateOffer.UPDATE,
        later to UpdateOffer.NEEDS_NEWER_FOLIO, pulled to UpdateOffer.UPDATE,
    )

    private fun installedFrom(id: String, sourceUrl: String? = source.url, origin: InstalledPackage.Origin = InstalledPackage.Origin.FOLIO_SOURCE) =
        InstalledPackage(id, v("1.0.0"), id.substringAfterLast('.'), origin, sourceUrl, 0, emptyList())
    private val installedAll = entries.associate { it.id to installedFrom(it.id) }
    private fun offered(list: List<MarketEntry> = entries, held: Set<String> = emptySet(), installed: Map<String, InstalledPackage> = installedAll, builtInIds: Set<String> = emptySet()) =
        offeredUpdates(list, installed, held, builtInIds) { offers[it] ?: UpdateOffer.UPDATE }

    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "CHANGELOG.md").exists() }
    private fun app(name: String) = File(root, "app/src/main/java/com/mccal/folio/$name").readText()

    @Test fun `Update All counts the list, and leaves out held, refused and needs-newer-Folio updates`() {
        val offered = offered(held = setOf("dev.a.tilt"))
        assertEquals(listOf(cabinet, duet), offered)
        val changes = updateAllChanges(offered)
        assertEquals("the button's count is the list's", offered.size, changes.size)
        assertEquals(listOf("dev.a.cabinet", "dev.a.duet"), changes.map { it.id })
        assertTrue(changes.all { it.op == MarketQueue.Op.UPDATE })
        assertEquals(listOf(cabinet.listingKey, duet.listingKey), changes.map { it.listingKey })
        assertTrue("nothing offered, no button", updateAllChanges(offered(listOf(later, pulled))).isEmpty())
    }

    // Security review: Update All took the highest version of an id across every source, so a package from one source
    // could be "updated" to another source's package that only shares its id. An update now comes only from the
    // source the package was installed from, by the rule automatic updates use.
    @Test fun `an update is offered from the source the package came from`() {
        assertTrue(cabinet in offered())
        assertEquals(listOf(cabinet.listingKey), updateAllChanges(offered(listOf(cabinet))).map { it.listingKey })
        // Its address as recorded, with the host in another case or no trailing slash, still names the same source...
        assertTrue(cabinet in offered(installed = mapOf(cabinet.id to installedFrom(cabinet.id, "https://SomeOne.Example/folio"))))
        // ...but a path that differs only in case is another source on the same host.
        assertFalse(cabinet in offered(installed = mapOf(cabinet.id to installedFrom(cabinet.id, "https://someone.example/Folio/"))))
    }

    @Test fun `a higher version of the same id from another source is neither offered nor queued`() {
        val elsewhere = Source("https://other.example/", name = "Other")
        val other = MarketEntry(IndexPackage("dev.a.cabinet", v("9.0.0"), "p/c.foliopkg", "b".repeat(64), 1024, null, null), elsewhere)
        assertEquals(listOf(cabinet), offered(listOf(cabinet, other)).filter { it.id == "dev.a.cabinet" })
        assertEquals(listOf(cabinet.listingKey), updateAllChanges(offered(listOf(cabinet, other))).map { it.listingKey })
        assertTrue("alone, it is no update at all", offered(listOf(other)).isEmpty())
        // A listing whose id another source also uses is left out, even from the installing source.
        assertTrue(offered(listOf(cabinet.copy(clash = MarketEntry.Impostor.ANOTHER_SOURCE))).isEmpty())
        // A package opened from a file came from no source, so none offers it one.
        assertTrue(offered(listOf(cabinet), installed = mapOf(cabinet.id to installedFrom(cabinet.id, null, InstalledPackage.Origin.FILE))).isEmpty())
        // Not installed, nothing to update.
        assertTrue(offered(listOf(cabinet), installed = emptyMap()).isEmpty())
    }

    @Test fun `a built-in tweak is still offered from Folio's tweaks source, and only from there`() {
        val id = "com.mccal.folio.cabinet"
        val builtIn = setOf(id)
        val bundled = installedFrom(id, sourceUrl = null)
        fun at(where: Source) = MarketEntry(IndexPackage(id, v("1.0.1"), "p/c.foliopkg", "c".repeat(64), 1024, null, null), where)
        val tweaks = at(Source(FIRST_PARTY_SOURCE, name = "Folio Community Tweaks"))
        val folio = at(Source(BUILT_IN_SOURCE_URL, name = "Folio", kind = Source.Kind.BUILT_IN))
        for (record in listOf(bundled, installedFrom(id, BUILT_IN_SOURCE_URL))) {
            assertEquals(listOf(tweaks), offered(listOf(tweaks), installed = mapOf(id to record), builtInIds = builtIn))
            assertEquals("a newer Folio's own copy", listOf(folio), offered(listOf(folio), installed = mapOf(id to record), builtInIds = builtIn))
            assertTrue("anyone else's listing of it", offered(listOf(at(source)), installed = mapOf(id to record), builtInIds = builtIn).isEmpty())
        }
    }

    @Test fun `tapping Update All fills the queue with exactly those updates`() {
        val changes = updateAllChanges(offered())
        val queue = queueUpdateAll(MarketQueue(), changes)
        assertEquals(changes, queue.changes)
        // Something already queued for one of them is replaced, not doubled; anything else queued stays.
        val removal = MarketQueue.QueuedChange(MarketQueue.Op.REMOVE, "dev.a.other", "Other", "")
        val install = MarketQueue.QueuedChange(MarketQueue.Op.INSTALL, "dev.a.duet", "Duet", duet.listingKey)
        val mixed = queueUpdateAll(MarketQueue(listOf(removal, install)), changes)
        assertEquals(listOf(removal) + changes.filter { it.id == "dev.a.duet" } + changes.filter { it.id != "dev.a.duet" }, mixed.changes)
        // A full queue takes what fits and no more.
        val full = MarketQueue((1..MarketQueue.MAX).map { MarketQueue.QueuedChange(MarketQueue.Op.REMOVE, "dev.a.r$it", "R$it", "") })
        assertEquals(full, queueUpdateAll(full, changes))
    }

    @Test fun `a held package is out of the list, Update All, the notice and automatic updates, and back when unheld`() {
        assertFalse(cabinet in offered(held = setOf("dev.a.cabinet")))
        assertTrue("turning the switch off brings it straight back", cabinet in offered())
        // Each of them reads the one function, with the person's holds.
        val screen = app("MarketScreen.kt")
        assertTrue(screen.contains("val packageUpdates = offeredUpdates(entries, installed, held, builtInIds) { offers[it] }"))
        assertTrue(screen.contains("val updateAll = remember(packageUpdates) { updateAllChanges(packageUpdates) }"))
        assertTrue(app("MarketSession.kt").contains("offeredUpdates(entries, installed, prefs.heldUpdates, index()?.packages.orEmpty().map { it.id }.toSet()) { updateOffer(it, installed[it.id]) }"))
        assertTrue(app("MarketUpdateNotice.kt").contains("val packages = session.offeredUpdates(entries, installed)"))
        val auto = app("MarketAutoUpdate.kt")
        assertTrue(auto.contains("val held = session.prefs.heldUpdates"))
        assertTrue(auto.contains("session.installed().filter { it.id !in held }"))
    }

    @Test fun `removing a package by any route forgets its hold`() {
        val session = app("MarketSession.kt")
        val forgets = session.substringAfter("private fun forgetRemovedHolds() {").substringBefore("\n    }")
        assertTrue(forgets.contains("val ids = installed().map { it.id }.toSet()"))
        assertTrue("and its beta choice with it", forgets.contains("prefs.dropHoldsExcept(ids)") && forgets.contains("prefs.dropBetasExcept(ids)"))
        // Remove, Remove with Undo, and a batch's removals.
        assertEquals(3, Regex("""^\s+(if \(plan\.removing\.isNotEmpty\(\)\) )?forgetRemovedHolds\(\)$""", RegexOption.MULTILINE).findAll(session).count())
    }

    private fun page(vararg entries: Pair<String, String>) = Depiction(null, listOf(
        DepictionBlock.Changelog(entries.map { (version, notes) -> ChangelogEntry(v(version), "2026-12-01", LocalizedText.of(notes)) }),
    ))

    @Test fun `an Updates row quotes the first line of the offered version's changelog entry`() {
        val read = page("1.0.1" to "Fixes the dock.", "1.1.0" to "Waits while a video plays beside Home.\nAlso starts dim in a dark room.")
        assertEquals("Waits while a video plays beside Home.", updateChangelogLine(read, v("1.1.0")))
        assertEquals("Fixes the dock.", updateChangelogLine(read, v("1.0.1")))
        assertEquals("the same version however it is written", "Fixes the dock.", updateChangelogLine(read, v("1.0.01")))
        assertEquals("a blank first line is skipped", "Fixes it.", updateChangelogLine(page("2.0" to "\n  \nFixes it."), v("2.0")))
    }

    @Test fun `no entry for the offered version, or no page read, shows nothing extra`() {
        val read = page("1.0.1" to "Fixes the dock.")
        assertNull("not an older version's notes", updateChangelogLine(read, v("1.1.0")))
        assertNull(updateChangelogLine(null, v("1.1.0")))
        assertNull(updateChangelogLine(Depiction(null, emptyList()), v("1.1.0")))
        assertNull(updateChangelogLine(page("1.1.0" to "   "), v("1.1.0")))
    }

    @Test fun `a long changelog line is cut, and the row holds it to two lines`() {
        val long = "Waits while a video plays beside Home. ".repeat(10).trim()
        val line = requireNotNull(updateChangelogLine(page("1.1.0" to long), v("1.1.0")))
        assertEquals(UPDATE_CHANGELOG_MAX, line.length)
        assertTrue(line.endsWith("…"))
        assertTrue(long.startsWith(line.dropLast(1)))
        val screen = app("MarketScreen.kt")
        assertTrue(screen.contains("maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis"))
    }

    @Test fun `only a page already read is quoted, with no download of its own`() {
        MarketPagesRead.clear()
        assertNull(MarketPagesRead.get(source.url, "dev.a.cabinet", v("1.1.0")))
        val read = page("1.1.0" to "New.")
        MarketPagesRead.put(source.url, "dev.a.cabinet", v("1.1.0"), read)
        assertEquals(read, MarketPagesRead.get(source.url, "dev.a.cabinet", v("1.1.0")))
        assertNull("another version's page is not this one's", MarketPagesRead.get(source.url, "dev.a.cabinet", v("1.2.0")))
        MarketPagesRead.clear()
    }

    @Test fun `Update All, the row and the switch can be reached and are said aloud`() {
        val screen = app("MarketScreen.kt")
        // Update All: a 48 dp target that says what it does.
        assertTrue(screen.contains("modifier = Modifier.heightIn(min = FolioTouch.MIN.dp).testTag(\"update-all\")"))
        assertTrue(screen.contains(".semantics { contentDescription = said }"))
        // The row reads its name, both versions and what changed as one line.
        assertTrue(screen.contains("stringResource(R.string.update_row_description_changes, name, installed.version.text, entry.entry.version.text, changelog)"))
        // The hold is a switch (IosSwitch is toggleable with Role.Switch and a 48 dp minimum) with a name.
        assertTrue(screen.contains("IosSwitch(held, onHeld, Modifier.testTag(\"package-ignore-updates\").semantics { contentDescription = ignoreLabel })"))
        val controls = app("IosControls.kt")
        assertTrue(controls.contains("minimumInteractiveComponentSize()") && controls.contains("role = Role.Switch"))
    }
}
