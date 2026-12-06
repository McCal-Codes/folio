package com.mccal.folio

import com.mccal.folio.market.BuiltInSource
import com.mccal.folio.market.HttpClient
import com.mccal.folio.market.HttpResult
import com.mccal.folio.market.MarketPrefs
import com.mccal.folio.market.MemoryStore
import com.mccal.folio.market.RepoClient
import com.mccal.folio.market.Source
import com.mccal.folio.market.SourceKey
import com.mccal.folio.market.SourceList
import com.mccal.folio.market.SourceStore
import com.mccal.folio.market.normalizeSourceUrl
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.util.Base64

/**
 * Owner decision D2 (4 Dec 2026): Folio's own tweaks source is added for everyone with the Market open, so built-in
 * tweaks get their updates between releases. Once, pinned to the key Folio ships, never again after a removal, and
 * with no network the bundled tweaks are exactly as they were.
 */
class FirstPartySourceOfferTest {
    /** Nothing answers, like a phone with no network. */
    private object Offline : HttpClient {
        override fun get(url: String, maxBytes: Int, etag: String?): HttpResult = HttpResult.Failed("offline", null)
    }

    private val store = MemoryStore()
    private val prefs = MarketPrefs(store)
    private val sources = MarketSources(
        client = RepoClient(Offline, SourceStore(store)) { 1_789_000_000L },
        list = SourceList(store),
        http = Offline,
        io = kotlinx.coroutines.Dispatchers.Unconfined,
    )
    private val firstParty = normalizeSourceUrl(FIRST_PARTY_SOURCE)

    @Test fun `it is added once, pinned to the key Folio ships`() = runTest {
        assertTrue(MarketAccess.offerFirstPartySource(sources, prefs))
        val added = sources.sources().single()
        assertEquals(firstParty, added.url)
        assertEquals(Source.Kind.RECOMMENDED, added.kind)
        assertEquals(SourceKey.parse(FIRST_PARTY_SOURCE_KEY), SourceStore(store).state(firstParty).pinnedKey)
        assertFalse("a second open adds nothing", MarketAccess.offerFirstPartySource(sources, prefs))
        assertEquals(1, sources.sources().size)
    }

    @Test fun `a person who removes it does not get it back`() = runTest {
        MarketAccess.offerDefaultSources(sources, prefs)
        sources.forget(FIRST_PARTY_SOURCE)
        assertFalse(sources.has(FIRST_PARTY_SOURCE))
        MarketAccess.offerDefaultSources(sources, prefs)
        assertFalse("still gone after the next open", sources.has(FIRST_PARTY_SOURCE))
    }

    @Test fun `a copy the person added themselves is left as it is`() = runTest {
        sources.trust(FIRST_PARTY_SOURCE, requireNotNull(SourceKey.parse(FIRST_PARTY_SOURCE_KEY)), Source.Kind.ADDED)
        assertFalse(MarketAccess.offerFirstPartySource(sources, prefs))
        assertEquals(Source.Kind.ADDED, sources.sources().single().kind)
        assertTrue(prefs.firstPartySourceOffered)
    }

    @Test fun `Keyd's and Folio's own sources are both offered`() = runTest {
        MarketAccess.offerDefaultSources(sources, prefs)
        assertEquals(setOf(firstParty, normalizeSourceUrl(SUPPORTER_SOURCE)), sources.sources().map { it.url }.toSet())
    }

    // The pin is what refuses a host answering with another key: RepoClient checks every list against it, and a list
    // signed with anything else is never cached. Even a copy that somehow was is not Folio's own.
    @Test fun `a list signed with another key is never Folio's own`() = runTest {
        MarketAccess.offerFirstPartySource(sources, prefs)
        val pinned = SourceStore(store).state(firstParty).pinnedKey
        val other = SourceKey.parse(Base64.getEncoder().encodeToString(
            KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair().public.encoded,
        ))!!
        assertTrue(isFirstParty(FIRST_PARTY_SOURCE, pinned, pinned!!.keyId))
        assertFalse(isFirstParty(FIRST_PARTY_SOURCE, pinned, other.keyId))
        assertFalse(isFirstParty(FIRST_PARTY_SOURCE, other, other.keyId))
    }

    @Test fun `offline, the bundled tweaks are listed and installable exactly as before`() = runTest {
        MarketAccess.offerDefaultSources(sources, prefs)
        val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "CHANGELOG.md").exists() }
        val dir = File(root, "docs/sdk/source")
        val bundled = BuiltInSource(read = { path -> File(dir, path.removePrefix(BuiltInSource.ROOT + "/")).takeIf { it.isFile }?.readBytes() })
        val builtIn = Source("folio://built-in/", name = "Folio", kind = Source.Kind.BUILT_IN)
        val index = requireNotNull(bundled.index())
        val entries = mergeEntries(
            builtIn = index.packages, builtInSource = builtIn, revocations = null,
            fromSources = sources.cached().mapNotNull { s -> s.snapshot?.let { s.source to it } },
            isFirstParty = { source, snapshot -> isFirstParty(source.url, SourceStore(store).state(source.url).pinnedKey, snapshot.entry.keyId) },
        )
        assertEquals(index.packages.map { it.id }.toSet(), entries.map { it.id }.toSet())
        assertTrue("every listing is Folio's own, nothing pulled or refused", entries.all { it.source.kind == Source.Kind.BUILT_IN && !it.unavailable && it.clash == null })
    }
}
