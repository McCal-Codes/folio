package com.mccal.folio

import com.mccal.folio.market.BuiltInSource
import com.mccal.folio.market.DebVersion
import com.mccal.folio.market.FileRef
import com.mccal.folio.market.FolioRelation
import com.mccal.folio.market.FolioVersion
import com.mccal.folio.market.IncompatiblePackage
import com.mccal.folio.market.IndexPackage
import com.mccal.folio.market.RepoIndex
import com.mccal.folio.market.RevocationList
import com.mccal.folio.market.RevokedPackage
import com.mccal.folio.market.RevokedSource
import com.mccal.folio.market.Source
import com.mccal.folio.market.SourceEntry
import com.mccal.folio.market.SourceKey
import com.mccal.folio.market.SourceSnapshot
import com.mccal.folio.market.stopsGet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.util.Base64

/**
 * Folio's own tweaks source (folio-tweaks) and the packages built into Folio: a copy of a built-in package from that
 * source, signed with the key Folio ships, is an update to it rather than a claim on its name. Every other source
 * using a built-in id is still an impostor.
 */
class FirstPartySourceTest {
    private val now = 1_789_000_000L
    private val on069 = FolioVersion(0, 6, 9)
    private val folio = Source("folio://built-in/", name = "Folio", kind = Source.Kind.BUILT_IN)
    private val tweaks = Source(FIRST_PARTY_SOURCE, name = "Folio Community Tweaks")
    private val someone = Source("https://someone.example/folio/", name = "Someone else")
    private val firstPartyKey = requireNotNull(SourceKey.parse(FIRST_PARTY_SOURCE_KEY))
    private val otherKey = requireNotNull(
        SourceKey.parse(
            Base64.getEncoder().encodeToString(
                KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair().public.encoded,
            ),
        ),
    )

    /**
     * Folio's own index, read straight from docs/sdk/source, which is what the build copies into the app. The bundled
     * Cabinet moves on with folio-tweaks, so these tests compare against it at 1.0.0 whatever it says.
     */
    private val builtIn: List<IndexPackage> = run {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "CHANGELOG.md").exists() }
        val dir = File(root, "docs/sdk/source")
        val prefix = BuiltInSource.ROOT + "/"
        val source = BuiltInSource(
            read = { path -> File(dir, path.removePrefix(prefix)).takeIf { it.isFile }?.readBytes() },
            list = { path -> File(dir, path.removePrefix(prefix)).list()?.sorted().orEmpty() },
        )
        val first = requireNotNull(DebVersion.parse("1.0.0"))
        requireNotNull(source.index()).packages.map {
            if (it.id != "com.mccal.folio.cabinet") it
            else it.copy(version = first, manifest = requireNotNull(it.manifest).copy(version = first))
        }
    }
    private val cabinet = builtIn.first { it.id == "com.mccal.folio.cabinet" }

    /** Cabinet as a source lists it: [version], downloadable, and with [minFolio] in its manifest. */
    private fun listed(version: String, minFolio: FolioVersion = FolioVersion(0, 6, 6), installable: Boolean = true): IndexPackage {
        val v = requireNotNull(DebVersion.parse(version))
        return cabinet.copy(
            version = v,
            url = if (installable) "packages/com.mccal.folio.cabinet.foliopkg" else null,
            sha256 = if (installable) "a".repeat(64) else null,
            size = if (installable) 1024 else null,
            manifest = requireNotNull(cabinet.manifest).copy(version = v, minFolio = minFolio),
        )
    }

    private fun snapshot(
        source: Source,
        vararg packages: IndexPackage,
        revocation: RevocationList? = null,
        signedWith: String = "7028F4F54A35A055",
    ) = SourceSnapshot(
        url = source.url,
        entry = SourceEntry(signedWith, now, 14 * 86_400L, FileRef("index.json", "b".repeat(64), 10)),
        index = RepoIndex(com.mccal.folio.market.LocalizedText.of("Folio Community Tweaks"), null, null, null, emptyList(), packages.toList()),
        revocation = revocation,
        fetchedAt = now,
    )

    /** What the store lists, with folio-tweaks counted as first-party exactly when [pinned] is the key Folio ships. */
    private fun merge(vararg from: Pair<Source, SourceSnapshot>, pinned: SourceKey? = firstPartyKey, folioList: RevocationList? = null) =
        mergeEntries(builtIn, folio, folioList, from.toList(), folio = on069, isFirstParty = { source, snapshot -> isFirstParty(source.url, pinned, snapshot.entry.keyId) })

    private fun cabinets(entries: List<MarketEntry>) = entries.filter { it.id == cabinet.id }

    @Test fun `the key built into Folio is folio-tweaks' published key`() {
        // Read from https://mccal-codes.github.io/folio-tweaks/key.pub on 12 Oct 2026; entry.json names this key id.
        assertEquals("7028F4F54A35A055", firstPartyKey.keyId)
        assertEquals(FIRST_PARTY_SOURCE, com.mccal.folio.market.normalizeSourceUrl(FIRST_PARTY_SOURCE))
    }

    @Test fun `only that address with that key is first-party`() {
        assertTrue(isFirstParty(FIRST_PARTY_SOURCE, firstPartyKey, firstPartyKey.keyId))
        // The same address however it was typed in: a GitHub repository address is its Pages site.
        assertTrue(isFirstParty("github.com/McCal-Codes/folio-tweaks", firstPartyKey, firstPartyKey.keyId))
        assertTrue(isFirstParty("https://mccal-codes.github.io/folio-tweaks", firstPartyKey, firstPartyKey.keyId))
        // Another key at that address, no key pinned yet, or Folio's key somewhere else: not first-party.
        assertFalse(isFirstParty(FIRST_PARTY_SOURCE, otherKey, otherKey.keyId))
        assertFalse(isFirstParty(FIRST_PARTY_SOURCE, null, firstPartyKey.keyId))
        assertFalse(isFirstParty(someone.url, firstPartyKey, firstPartyKey.keyId))
        assertFalse(isFirstParty(SUPPORTER_SOURCE, firstPartyKey, firstPartyKey.keyId))
        // Folio's key pinned now, but the copy Folio holds was signed with another key: not first-party.
        assertFalse(isFirstParty(FIRST_PARTY_SOURCE, firstPartyKey, otherKey.keyId))
        assertFalse(isFirstParty(FIRST_PARTY_SOURCE, firstPartyKey, null))
    }

    @Test fun `a newer copy from folio-tweaks is an update to the built-in package, listed once`() {
        val newer = listed("1.0.1")
        val merged = merge(tweaks to snapshot(tweaks, newer))

        val row = cabinets(merged).single()
        assertEquals(tweaks, row.source)
        assertEquals(newer.version, row.entry.version)
        assertNull("not an impostor", row.clash)
        assertFalse(row.unavailable)
        // It keeps the built-in package's place in the list.
        assertEquals(builtIn.indexOfFirst { it.id == cabinet.id }, merged.indexOf(row))
        assertEquals(builtIn.size, merged.size)
    }

    @Test fun `only folio-tweaks' copy standing in for a built-in package counts as that package's source for automatic updates`() {
        val ids = builtIn.map { it.id }.toSet()
        val standing = cabinets(merge(tweaks to snapshot(tweaks, listed("1.0.1")))).single()
        assertTrue(MarketAutoUpdate.standsInForBuiltIn(standing, ids))
        // The built-in listing itself, an impostor beside it, and folio-tweaks under another key do not.
        val rows = cabinets(merge(tweaks to snapshot(tweaks, listed("1.0.1")), someone to snapshot(someone, listed("9.0.0"))))
        assertFalse(MarketAutoUpdate.standsInForBuiltIn(rows.last(), ids))
        assertFalse(MarketAutoUpdate.standsInForBuiltIn(cabinets(merge(tweaks to snapshot(tweaks, listed("1.0.0")))).single(), ids))
        cabinets(merge(tweaks to snapshot(tweaks, listed("1.0.1")), pinned = otherKey)).forEach { assertFalse(MarketAutoUpdate.standsInForBuiltIn(it, ids)) }
        // A package of folio-tweaks' own that isn't built in updates from folio-tweaks like any source's.
        val tilt = listed("1.0.0").let { it.copy(id = "com.mccal.folio.effect.tilt", manifest = it.manifest?.copy(id = "com.mccal.folio.effect.tilt")) }
        assertFalse(MarketAutoUpdate.standsInForBuiltIn(merge(tweaks to snapshot(tweaks, tilt)).single { it.id == tilt.id }, ids))
    }

    // The Updates list read only UpdateOffer.UPDATE, and the notice also dropped pulled and clashing listings, so the two
    // could disagree. Both now read isUpdate.
    @Test fun `the Updates list and the notice share one rule, and a pulled or impostor listing is no update`() {
        val newer = listed("1.0.1")
        val fine = MarketEntry(newer, tweaks)
        assertTrue(isUpdate(fine, UpdateOffer.UPDATE))
        assertFalse(isUpdate(fine, UpdateOffer.NONE))
        assertFalse(isUpdate(fine, UpdateOffer.NEEDS_NEWER_FOLIO))
        assertFalse(isUpdate(fine, UpdateOffer.CANNOT))
        assertFalse(isUpdate(fine, null))
        assertFalse("pulled", isUpdate(fine.copy(revokedReason = "Breaks the dock"), UpdateOffer.UPDATE))
        assertFalse("broken on this Folio", isUpdate(fine.copy(incompatibleReason = "Opens off screen"), UpdateOffer.UPDATE))
        assertFalse("claims a built-in id", isUpdate(fine.copy(clash = MarketEntry.Impostor.BUILT_IN), UpdateOffer.UPDATE))
        assertFalse("needs another", isUpdate(MarketEntry(newer.copy(needs = listOf("a newer Folio")), tweaks), UpdateOffer.UPDATE))
        // Two sources listing one id are both offered: which one the person meant is theirs to say.
        assertTrue(isUpdate(fine.copy(clash = MarketEntry.Impostor.ANOTHER_SOURCE), UpdateOffer.UPDATE))
        // The list and the notice both ask it, rather than each keeping its own copy of the rule.
        val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "CHANGELOG.md").exists() }
        val app = File(root, "app/src/main/java/com/mccal/folio")
        assertTrue(File(app, "MarketCompat.kt").readText().contains("fromInstalledSource(entry, from, builtInIds) && isUpdate(entry, offerOf(entry))"))
        assertTrue(File(app, "MarketScreen.kt").readText().contains("offeredUpdates(entries, installed, held, builtInIds) { offers[it] }"))
        assertTrue(File(app, "MarketUpdateNotice.kt").readText().contains("session.offeredUpdates(entries, installed)"))
    }

    @Test fun `the same version, or an older one, leaves the built-in package in place`() {
        for (version in listOf("1.0.0", "0.9.0")) {
            val row = cabinets(merge(tweaks to snapshot(tweaks, listed(version)))).single()
            assertEquals(version, folio, row.source)
            assertNull(row.clash)
        }
    }

    @Test fun `a copy its source pulled leaves the built-in package in place`() {
        val newer = listed("1.0.1")
        val pulled = RevocationList(now, listOf(RevokedPackage(cabinet.id, listOf("1.0.1"), "Breaks the dock")), emptyList())
        assertEquals(folio, cabinets(merge(tweaks to snapshot(tweaks, newer, revocation = pulled))).single().source)
        // Folio's own list pulls it too.
        assertEquals(folio, cabinets(merge(tweaks to snapshot(tweaks, newer), folioList = pulled)).single().source)
    }

    @Test fun `a copy its source marks broken on this Folio leaves the built-in package in place`() {
        val newer = listed("1.0.1")
        val broken = IncompatiblePackage(cabinet.id, listOf("1.0.1"), requireNotNull(FolioRelation.parse("(<< 0.7)")), "The panel opens off screen")
        val list = RevocationList(now, emptyList(), emptyList(), listOf(broken))
        assertEquals(folio, cabinets(merge(tweaks to snapshot(tweaks, newer, revocation = list))).single().source)
    }

    @Test fun `a copy that needs a newer Folio leaves the built-in package in place`() {
        assertEquals(folio, cabinets(merge(tweaks to snapshot(tweaks, listed("1.0.1", minFolio = FolioVersion(0, 7, 0))))).single().source)
        // Needing exactly this Folio is fine.
        assertEquals(tweaks, cabinets(merge(tweaks to snapshot(tweaks, listed("1.0.1", minFolio = on069)))).single().source)
        // A manifest this Folio can't read at all is the same as needing a newer one.
        val unreadable = listed("1.0.1").copy(manifest = null, needs = listOf("a newer Folio"))
        assertEquals(folio, cabinets(merge(tweaks to snapshot(tweaks, unreadable))).single().source)
    }

    /** What the Market checks with on a phone: this build's capabilities and its version as the package com.mccal.folio. */
    private fun worksOn(folioName: String, capabilities: Set<com.mccal.folio.market.Capability> = com.mccal.folio.market.Capability.entries.toSet()): (com.mccal.folio.market.PackageManifest) -> Boolean = { manifest ->
        val context = com.mccal.folio.market.CompatContext(capabilities, on069, emptyList(), { true }, folioPackage = com.mccal.folio.market.FolioCore.version(folioName))
        !com.mccal.folio.market.PackageCompatibility.verdict(manifest, context).stopsGet
    }

    private fun mergeOn(folioName: String, vararg from: Pair<Source, SourceSnapshot>, capabilities: Set<com.mccal.folio.market.Capability> = com.mccal.folio.market.Capability.entries.toSet()) =
        mergeEntries(builtIn, folio, null, from.toList(), folio = on069, worksHere = worksOn(folioName, capabilities),
            isFirstParty = { source, snapshot -> isFirstParty(source.url, firstPartyKey, snapshot.entry.keyId) })

    // Beta 9: the stand-in check read only minFolio, so a copy needing a newer Folio another way hid the working
    // built-in package behind one that can't install.
    @Test fun `a copy that depends on a newer Folio leaves the built-in package in place`() {
        val needsBeta9 = listed("1.0.1").let { it.copy(manifest = it.manifest!!.copy(depends = listOf(com.mccal.folio.market.PackageRelation.parse("com.mccal.folio (>= 0.7.0~beta.9)")!!))) }
        assertEquals(folio, cabinets(mergeOn("0.7.0-beta.8", tweaks to snapshot(tweaks, needsBeta9))).single().source)
        assertEquals(tweaks, cabinets(mergeOn("0.7.0-beta.9", tweaks to snapshot(tweaks, needsBeta9))).single().source)
    }

    @Test fun `a copy needing a capability this build lacks leaves the built-in package in place`() {
        val needsMore = listed("1.0.1").let { it.copy(manifest = it.manifest!!.copy(requiredFeatures = it.manifest!!.requiredFeatures + com.mccal.folio.market.Capability.LINK_HOME_SNAPSHOT)) }
        val without = com.mccal.folio.market.Capability.entries.toSet() - com.mccal.folio.market.Capability.LINK_HOME_SNAPSHOT
        assertEquals(folio, cabinets(mergeOn("0.7.0-beta.9", tweaks to snapshot(tweaks, needsMore), capabilities = without)).single().source)
        assertEquals(tweaks, cabinets(mergeOn("0.7.0-beta.9", tweaks to snapshot(tweaks, needsMore))).single().source)
    }

    @Test fun `no source can list a package as Folio itself`() {
        for (id in com.mccal.folio.market.FolioCore.RESERVED) {
            val claim = listed("9.0.0").let { it.copy(id = id, manifest = it.manifest?.copy(id = id)) }
            val row = merge(someone to snapshot(someone, claim)).single { it.id == id }
            assertEquals(id, MarketEntry.Impostor.BUILT_IN, row.clash)
            // Folio's own tweaks source doesn't get to either: its copy is dropped, not listed.
            assertTrue(id, merge(tweaks to snapshot(tweaks, claim)).none { it.id == id })
        }
    }

    @Test fun `a copy that can't be downloaded leaves the built-in package in place`() {
        assertEquals(folio, cabinets(merge(tweaks to snapshot(tweaks, listed("1.0.1", installable = false)))).single().source)
    }

    @Test fun `folio-tweaks pinned with another key is an impostor like any other source`() {
        val rows = cabinets(merge(tweaks to snapshot(tweaks, listed("1.0.1")), pinned = otherKey))
        assertEquals(2, rows.size)
        assertEquals(folio, rows.first().source)
        assertEquals(MarketEntry.Impostor.BUILT_IN, rows.last().clash)
    }

    @Test fun `another source with a built-in id is still an impostor, beside an update from folio-tweaks`() {
        val rows = cabinets(merge(tweaks to snapshot(tweaks, listed("1.0.1")), someone to snapshot(someone, listed("9.0.0"))))
        assertEquals(listOf(tweaks, someone), rows.map { it.source })
        assertNull(rows.first().clash)
        assertEquals(MarketEntry.Impostor.BUILT_IN, rows.last().clash)
    }

    @Test fun `a package of folio-tweaks' own that isn't built in is listed like any source's`() {
        val tilt = listed("1.0.0").let { it.copy(id = "com.mccal.folio.effect.tilt", manifest = it.manifest?.copy(id = "com.mccal.folio.effect.tilt")) }
        val row = merge(tweaks to snapshot(tweaks, tilt)).single { it.id == tilt.id }
        assertEquals(tweaks, row.source)
        assertNull(row.clash)
    }

    @Test fun `without a first-party source, nothing changes`() {
        val rows = cabinets(mergeEntries(builtIn, folio, null, listOf(tweaks to snapshot(tweaks, listed("1.0.1"))), folio = on069))
        assertEquals(listOf(folio, tweaks), rows.map { it.source })
        assertEquals(MarketEntry.Impostor.BUILT_IN, rows.last().clash)
    }

    @Test fun `a copy signed under another key stays an impostor after re-pinning to Folio's key`() {
        // PR #370 review: first-party status follows the key that signed the cached snapshot, not only the pin.
        val newer = listed("1.0.1")
        val row = merge(tweaks to snapshot(tweaks, newer, signedWith = otherKey.keyId), pinned = firstPartyKey)
        val cabinetsListed = cabinets(row)
        assertTrue(cabinetsListed.any { it.source == folio })
        assertTrue(cabinetsListed.filter { it.source == tweaks }.all { it.clash == MarketEntry.Impostor.BUILT_IN })
    }

    @Test fun `a source Folio pulled as a whole is not first-party and nothing from it installs`() {
        // PR #370 review: a source-level revocation must stop the first-party copy replacing the built-in one.
        val newer = listed("1.0.1")
        val pulledSource = RevocationList(now, emptyList(), listOf(RevokedSource(FIRST_PARTY_SOURCE, "Key leaked")))
        val merged = merge(tweaks to snapshot(tweaks, newer), folioList = pulledSource)
        val cabinetsListed = cabinets(merged)
        assertTrue(cabinetsListed.any { it.source == folio })
        assertTrue(cabinetsListed.filter { it.source == tweaks }.all { it.revokedReason == "Key leaked" })
    }

    @Test fun `every package from a pulled source carries its reason`() {
        val other = cabinet.copy(id = "com.example.other")
        val pulledSource = RevocationList(now, emptyList(), listOf(RevokedSource(someone.url, "Malware")))
        val row = merge(someone to snapshot(someone, other, signedWith = otherKey.keyId), folioList = pulledSource)
            .single { it.id == "com.example.other" }
        assertEquals("Malware", row.revokedReason)
    }

    @Test fun `a pulled source can't make an honest listing look contested`() {
        val shared = cabinet.copy(id = "com.example.shared")
        val honest = Source("https://honest.example/folio/", name = "Honest")
        val pulledSource = RevocationList(now, emptyList(), listOf(RevokedSource(someone.url, "Malware")))
        val merged = merge(
            honest to snapshot(honest, shared, signedWith = otherKey.keyId),
            someone to snapshot(someone, shared, signedWith = otherKey.keyId),
            folioList = pulledSource,
        )
        assertNull(merged.single { it.id == shared.id && it.source == honest }.clash)
    }
}
