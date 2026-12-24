package com.mccal.folio

import com.mccal.folio.market.FolioCore
import com.mccal.folio.market.FolioVersion
import com.mccal.folio.market.HttpClient
import com.mccal.folio.market.HttpResult
import com.mccal.folio.market.IndexPackage
import com.mccal.folio.market.InstallResult
import com.mccal.folio.market.InstalledPackage
import com.mccal.folio.market.PackageInstaller
import com.mccal.folio.market.PackageManifest
import com.mccal.folio.market.PackageVersions
import com.mccal.folio.market.RefreshResult
import com.mccal.folio.market.RepoClient
import com.mccal.folio.market.RevocationList
import com.mccal.folio.market.Source
import com.mccal.folio.market.SourceKey
import com.mccal.folio.market.SourceList
import com.mccal.folio.market.SourceSnapshot
import com.mccal.folio.market.normalizeSourceUrl
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** A package in the store, with the source it came from. */
internal data class MarketEntry(
    val entry: IndexPackage,
    val source: Source,
    /** Why this package is turned off, from a revocation list. Null when it's fine. */
    val revokedReason: String? = null,
    /** True when the source that offers it isn't signed (a local one, during development). */
    val unsigned: Boolean = false,
    /**
     * Another source claiming the same package id.
     *
     * An id is the package's identity - settings, updates and Undo all hang off it - so two sources using one id
     * are two different things wearing the same name. Folio never picks a winner quietly: [Impostor.BUILT_IN] can't
     * be installed at all, and anything else is shown with both sources named.
     */
    val clash: Impostor? = null,
    /**
     * Why this version doesn't work with this Folio, from its own source's `incompatible` list (ADR 0013). Null when
     * nothing says so. Unlike a revocation, it can pass: a later version, or another Folio, may be fine.
     */
    val incompatibleReason: String? = null,
    /**
     * The manifest of the version on the phone, when this listing's own couldn't be read (a version that needs a newer
     * Folio), so the row and page still show its name, icon and author rather than the bare id. Only for show: nothing
     * is installed or checked from it.
     */
    val installedCopy: PackageManifest? = null,
    /** The installed version's name, for a package installed before Folio kept its manifest. */
    val installedName: String? = null,
    /**
     * True when no approved developer signed this listing ([MarketApprovedDevelopers]), so a release Folio won't
     * install it. Always false in Folio Dev and for Folio's own packages.
     */
    val notApproved: Boolean = false,
) {
    /** What the store shows about it: the listing's manifest, or [installedCopy]. */
    val shown: PackageManifest? get() = entry.manifest ?: installedCopy

    /**
     * This listing, not just its id: two sources can list one id, and a sheet that looked the id back up got whichever
     * source came first rather than the row that was tapped.
     */
    val listingKey: String get() = listingKey(source.url, entry.id)

    /** Whether nothing may install this listing, update included: pulled by its source, or known not to work here. */
    val unavailable: Boolean get() = revokedReason != null || incompatibleReason != null || notApproved

    enum class Impostor {
        /** It claims an id that belongs to a package inside Folio. There's no honest reason to do that. */
        BUILT_IN,

        /** Two sources the user added offer the same id. Which one they meant is theirs to say. */
        ANOTHER_SOURCE,
    }

    val id: String get() = entry.id
    val name: String get() = shown?.name?.english ?: installedName ?: entry.id
}

/**
 * The listings from Folio's own tweaks source ([FIRST_PARTY_SOURCE]) that should stand in for a package built into
 * Folio, by id. One does only when it is newer than the built-in copy and nothing stops it on this phone: its source
 * and Folio haven't pulled it, its source doesn't mark it broken on this Folio, it can be downloaded, and it doesn't
 * need a newer Folio. The newest such listing wins.
 */
private fun firstPartyUpdates(
    builtIn: List<IndexPackage>,
    revocations: RevocationList?,
    fromSources: List<Pair<Source, SourceSnapshot>>,
    folio: FolioVersion?,
    isFirstParty: (Source, SourceSnapshot) -> Boolean,
    worksHere: ((PackageManifest) -> Boolean)?,
    approved: (IndexPackage) -> Boolean = { true },
    betaFor: (String) -> Boolean = { false },
): Map<String, Pair<Source, IndexPackage>> {
    val versions = builtIn.associate { it.id to it.version }
    return fromSources.filter { (source, snapshot) -> isFirstParty(source, snapshot) }.flatMap { (source, snapshot) ->
        snapshot.index.packages.filter { entry ->
            val current = versions[entry.id] ?: return@filter false
            entry.version > current && (betaFor(entry.id) || !PackageVersions.isBeta(entry.version)) &&
                snapshot.revokedReason(entry) == null && revocations?.reasonFor(entry.id, entry.version) == null &&
                (folio == null || snapshot.revocation?.incompatibleReason(entry.id, entry.version, folio) == null) &&
                entry.installable &&
                // A copy no approved developer signed can't be got, so it mustn't take the place of Folio's own.
                approved(entry) &&
                entry.manifest.let { it != null && (folio == null || it.minFolio <= folio) && (worksHere == null || worksHere(it)) }
        }.map { entry -> entry.id to (source to entry) }
    }.groupBy({ it.first }, { it.second }).mapValues { (_, offers) -> offers.maxBy { it.second.version } }
}

/** The [MarketEntry.listingKey] of package [id] as the source at [sourceUrl] lists it. */
internal fun listingKey(sourceUrl: String, id: String): String = sourceUrl + "\n" + id

/**
 * The listing [key] opens: the row that was tapped when [key] is a [MarketEntry.listingKey], or the first with that id
 * when it is a plain id (a shared link, Featured) or its source no longer lists it.
 */
internal fun List<MarketEntry>.listingFor(key: String): MarketEntry? =
    firstOrNull { it.listingKey == key } ?: key.substringAfterLast('\n').let { id -> firstOrNull { it.id == id } }

/**
 * Every package the store can show, from Folio's own index and from each source the user added.
 *
 * A package id is its identity - settings, updates and Undo all hang off it - so the same id from two places is two
 * different things wearing one name. Nothing is hidden and nothing is silently preferred: both are listed, and each
 * says who else is using the name. [MarketEntry.Impostor.BUILT_IN] is the one that can't be installed, because a
 * source claiming a name that belongs to a package inside Folio is claiming to be it.
 *
 * The one exception is Folio's own tweaks source, which [isFirstParty] recognizes by its address and the key built
 * into Folio. Its copy of a built-in package is the same package from the same author, so it is that package's update
 * rather than a claim on its name: a newer copy that nothing stops takes the built-in package's place in the list, and
 * otherwise the built-in package stays and the copy isn't listed, since it would only offer the same package again.
 */
internal fun mergeEntries(
    builtIn: List<IndexPackage>,
    builtInSource: Source,
    revocations: RevocationList?,
    fromSources: List<Pair<Source, SourceSnapshot>>,
    /** This build's release, for `incompatible` entries. Null says nothing about them, which only a test does. */
    folio: FolioVersion? = null,
    /**
     * Whether a source is Folio's own tweaks source: its address, pinned with the key Folio ships, and this snapshot
     * signed with that key ([isFirstParty]).
     */
    isFirstParty: (Source, SourceSnapshot) -> Boolean = { _, _ -> false },
    /**
     * Whether a first-party copy works on this phone, by the same compatibility answer Get reads (capabilities,
     * `depends` on Folio, Android, conflicts). Null checks only `minFolio`, which only a test does.
     */
    worksHere: ((PackageManifest) -> Boolean)? = null,
    /** Whether a source's listing is an approved developer's ([MarketApprovedDevelopers.listed]). Folio's own always are. */
    approved: (IndexPackage) -> Boolean = { true },
    /**
     * Whether the person turned on "Get betas" for a package ([MarketPrefs.betasFor]). A source may list several versions
     * of one package; the row stands for the newest, leaving `~beta` versions out unless this says yes
     * ([PackageVersions.head]). The older ones are for the package page's Versions list ([MarketSession.versionRows]).
     */
    betaFor: (String) -> Boolean = { false },
): List<MarketEntry> = buildList {
    // Folio's own ids are reserved like a built-in package's: a source listing `com.mccal.folio` is claiming to be Folio.
    val builtInIds = builtIn.map { it.id }.toSet() + FolioCore.RESERVED
    // A source Folio's own list has pulled as a whole speaks for nothing: none of its packages can be installed, and it
    // can never stand in for a built-in package, whatever key it was signed with.
    fun pulledSource(source: Source) = revocations?.reasonForSource(source.url)
    val firstParty: (Source, SourceSnapshot) -> Boolean = { source, snapshot ->
        pulledSource(source) == null && isFirstParty(source, snapshot)
    }
    // A source speaks only for its own packages here (ADR 0013): Folio's list for Folio's, each source's for its own.
    fun incompatible(list: RevocationList?, entry: IndexPackage) = folio?.let { list?.incompatibleReason(entry.id, entry.version, it) }
    val updates = firstPartyUpdates(builtIn, revocations, fromSources, folio, firstParty, worksHere, approved, betaFor)
    builtIn.forEach {
        val update = updates[it.id]
        if (update != null) {
            add(MarketEntry(update.second, update.first, notApproved = !approved(update.second)))
        } else {
            add(MarketEntry(it, builtInSource, revocations?.reasonFor(it.id, it.version), incompatibleReason = incompatible(revocations, it)))
        }
    }

    // A pulled source doesn't count toward a name clash: it can't make an honest listing look contested.
    val seen = fromSources.filter { (source, _) -> pulledSource(source) == null }
        .flatMap { (_, snapshot) -> snapshot.index.packages.map { it.id }.distinct() }
        .groupingBy { it }.eachCount()

    for ((source, snapshot) in fromSources) {
        val unsigned = source.kind == Source.Kind.LOCAL_DEV
        // Folio's own copy of a built-in package already has its place above, as the update or not at all.
        val isOwn = firstParty(source, snapshot)
        val sourceReason = pulledSource(source)
        // One row per package: a source listing several versions stands for it with the newest ([betaFor]).
        snapshot.index.packages.groupBy { it.id }.values.mapNotNull { same -> PackageVersions.head(same, betaFor(same.first().id)) { it.version } }.forEach { entry ->
            if (isOwn && entry.id in builtInIds) return@forEach
            val reason = snapshot.revokedReason(entry) ?: revocations?.reasonFor(entry.id, entry.version) ?: sourceReason
            val clash = when {
                entry.id in builtInIds -> MarketEntry.Impostor.BUILT_IN
                (seen[entry.id] ?: 0) > 1 -> MarketEntry.Impostor.ANOTHER_SOURCE
                else -> null
            }
            add(MarketEntry(entry, source, reason, unsigned, clash, incompatible(snapshot.revocation, entry), notApproved = !approved(entry)))
        }
    }
}

/**
 * Why the version of [installed] that is on the phone has been pulled, or null when it hasn't. Folio's own list rules
 * everywhere, as it does for listings. Then the source it came from speaks for it; a package installed from a file has
 * no source, so any source's list counts, the same check a file install gets. A package built into Folio answers to
 * Folio's list alone.
 */
internal fun pulledReason(installed: InstalledPackage, folio: RevocationList?, cached: List<SourceStatus>): String? {
    folio?.reasonFor(installed.id, installed.version)?.let { return it }
    return sourceListsFor(installed, cached).firstNotNullOfOrNull { it.reasonFor(installed.id, installed.version) }
}

/**
 * Why the version of [installed] that is on the phone doesn't work with [version] of Folio (ADR 0013), or null. A list
 * speaks only for its own packages here, as it does for listings: Folio's for a package built into Folio, its source's
 * for one from a source, and any source's for one from a file, the same check a file install gets.
 */
internal fun incompatibleReason(installed: InstalledPackage, folio: RevocationList?, cached: List<SourceStatus>, version: FolioVersion?): String? {
    val v = version ?: return null
    val builtIn = installed.origin == InstalledPackage.Origin.FOLIO_SOURCE && installed.sourceUrl == null
    val lists = if (builtIn) listOfNotNull(folio) else sourceListsFor(installed, cached)
    return lists.firstNotNullOfOrNull { it.incompatibleReason(installed.id, installed.version, v) }
}

/** The sources that speak for [installed]: its own source, every source for one from a file, or none. */
internal fun sourcesFor(installed: InstalledPackage, cached: List<SourceStatus>): List<SourceStatus> {
    val from = installed.sourceUrl?.trimEnd('/')
    return when {
        installed.origin == InstalledPackage.Origin.FILE -> cached
        from != null -> cached.filter { it.source.url.trimEnd('/').equals(from, ignoreCase = true) }
        else -> emptyList()
    }
}

/** The source lists that speak for [installed] (see [sourcesFor]). */
private fun sourceListsFor(installed: InstalledPackage, cached: List<SourceStatus>): List<RevocationList> =
    sourcesFor(installed, cached).mapNotNull { it.snapshot?.revocation }

/** What happened the last time Folio asked a source for its list. */
internal data class SourceStatus(
    val source: Source,
    val snapshot: SourceSnapshot? = null,
    val failure: RefreshResult.Failed? = null,
    val refreshing: Boolean = false,
) {
    val packages: List<IndexPackage> get() = snapshot?.index?.packages.orEmpty()
}

/**
 * The sources the user added, and the packages they offer.
 *
 * Every network call happens off the main thread and through [RepoClient], so the signature, rollback, freshness and
 * hash checks are the same ones the tests cover. A source that fails keeps its last good list.
 */
internal class MarketSources(
    private val client: RepoClient,
    private val list: SourceList,
    private val http: HttpClient,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    /**
     * The revocation list Folio ships with. A source listed there is refused before Folio calls it at all, which is
     * the only way to disown a source that has been taken over between releases.
     */
    private val knownRevocations: () -> RevocationList? = { null },
    /** The words for an install that cannot start (a string resource), so they follow the phone's language. */
    private val text: (Int) -> String = { "" },
) {
    fun sources(): List<Source> = list.added()

    private companion object {
        val refreshing = kotlinx.coroutines.sync.Mutex()
    }

    /** The cached list for each source, without asking the network. */
    fun cached(): List<SourceStatus> = sources().map { source ->
        SourceStatus(source, client.cachedSnapshot(source.url))
    }

    /** Reads a source's key so its fingerprint can be shown before anything is trusted. */
    suspend fun inspect(url: String): RefreshResult = withContext(io) {
        val base = normalizeSourceUrl(url)
        if (base.startsWith("http://")) return@withContext client.refreshLocalDev(base)
        client.readKey(base)
    }

    /** Pins a key the user has confirmed, adds the source, and reads its list. */
    suspend fun trust(url: String, key: SourceKey, kind: Source.Kind = Source.Kind.ADDED): RefreshResult = withContext(io) {
        val base = normalizeSourceUrl(url)
        client.trust(base, key)
        list.add(Source(base, kind = kind, addedAt = System.currentTimeMillis() / 1000))
        refresh(base, force = true)
    }

    /**
     * Adds a source from a restored backup without trusting anything: no key is pinned, so the first time it is opened
     * the Market reads its key and shows the fingerprint for the person to confirm, as when they add one by hand.
     * Returns false when it is already here or isn't https.
     */
    fun addUnconfirmed(url: String, name: String?): Boolean {
        val base = normalizeSourceUrl(url)
        if (!base.startsWith("https://") || has(base)) return false
        return list.add(Source(base, name = name, kind = Source.Kind.ADDED, addedAt = System.currentTimeMillis() / 1000))
    }

    /** True when this source is already in the list, whoever put it there. */
    fun has(url: String): Boolean = sources().any { it.url == normalizeSourceUrl(url) }

    /** Adds a local source for development. Unsigned, so only Folio Dev can use it at all. */
    suspend fun addLocalDev(url: String): RefreshResult = withContext(io) {
        val base = normalizeSourceUrl(url)
        val result = client.refreshLocalDev(base)
        if (result is RefreshResult.Updated) {
            list.add(Source(base, kind = Source.Kind.LOCAL_DEV, addedAt = System.currentTimeMillis() / 1000))
            list.rename(base, result.snapshot.index.name.english)
        }
        result
    }

    // One refresh at a time in this process: the Market's check on opening, a Refresh tap and the daily job can
    // otherwise ask the same source at once and save its state over each other.
    suspend fun refresh(url: String, force: Boolean): RefreshResult = refreshing.withLock { refreshNow(url, force) }

    private suspend fun refreshNow(url: String, force: Boolean): RefreshResult = withContext(io) {
        // One spelling for the rest of this function. RepoClient and SourceList each normalize again at their own
        // door, so this changes nothing today; it's here so the lookup and the writes can't drift apart later.
        val base = normalizeSourceUrl(url)
        val source = sources().firstOrNull { it.url == base }
        val result = if (source?.kind == Source.Kind.LOCAL_DEV) client.refreshLocalDev(base)
        else client.refresh(base, force, knownRevocations())
        val name = (result as? RefreshResult.Updated)?.snapshot?.index?.name?.english
            ?: (result as? RefreshResult.Unchanged)?.snapshot?.index?.name?.english
        name?.let { list.rename(base, it) }
        result
    }

    /** Asks every source, one at a time so a slow one doesn't hold the others up in parallel connections. */
    suspend fun refreshAll(force: Boolean): Map<String, RefreshResult> = withContext(io) {
        sources().associate { it.url to refresh(it.url, force) }
    }

    /**
     * The check when the Market opens: every source whose list is due, under the same every-six-hours limit as the
     * daily job (never `force`). A source still waiting for the person to confirm its key, and a local development
     * one, are left for a Refresh tap. A source that can't be reached keeps the list it had ([RefreshResult.Failed.cached]).
     */
    suspend fun refreshDue(): Map<String, RefreshResult> = withContext(io) {
        sources().filter { it.kind != Source.Kind.LOCAL_DEV && client.isPinned(it.url) }.associate { it.url to refresh(it.url, force = false) }
    }

    fun forget(url: String) {
        client.forget(url)
        list.remove(url)
    }

    /**
     * Downloads a package and installs it: size and checksum are checked against the index entry before anything is
     * opened, and [PackageInstaller] does the rest.
     */
    /**
     * Fetches a file a source listed, with no opinion about what it is: an APK the Market installs goes through
     * the same client, the same byte cap and the same rules as everything else. [maxBytes] is what the index
     * promised, so a source can't grow a download after the fact.
     */
    /**
     * True when this source's signed list is past its `maxAge` (T3). It can still be browsed offline, but nothing is
     * installed from it: a host that simply stops answering would otherwise keep a frozen list, and every revocation
     * it never delivered, installable for ever.
     */
    fun isStale(source: Source): Boolean = stale(source)

    private fun stale(source: Source): Boolean {
        if (source.kind == Source.Kind.BUILT_IN || source.kind == Source.Kind.LOCAL_DEV) return false
        return client.isStale(source.url)
    }

    suspend fun fetch(source: Source, url: String, maxBytes: Int, onProgress: (Long, Long) -> Unit): ByteArray? =
        withContext(io) {
            if (stale(source)) return@withContext null
            val full = if (url.startsWith("https://")) url else source.url + url
            (http.get(full, maxBytes, onProgress) as? HttpResult.Body)?.bytes
        }

    /**
     * Downloads a listing's bytes without applying anything, for staging an update: null when the list is too old, there
     * is nowhere to download from, the download fails, or it is not the size and checksum the source promised.
     */
    suspend fun fetchPackage(entry: IndexPackage, source: Source): ByteArray? = withContext(io) {
        if (stale(source)) return@withContext null
        // A checksum is required too: staging and installing on its own with nothing to check against is not allowed.
        if (entry.sha256 == null) return@withContext null
        val url = entry.url ?: return@withContext null
        val size = entry.size ?: return@withContext null
        val full = if (url.startsWith("https://")) url else source.url + url
        (http.get(full, size, { _, _ -> }) as? HttpResult.Body)?.bytes?.takeIf { entry.matches(it) }
    }

    suspend fun download(
        entry: IndexPackage,
        source: Source,
        installer: PackageInstaller,
        /** Bytes so far and the length the source declared, for the ring in the Get button. */
        onProgress: (Long, Long) -> Unit = { _, _ -> },
        onApplying: () -> Unit = {},
        /** Going back to an older version of what is installed: the same download and checks, through [PackageInstaller.goBack]. */
        goingBack: Boolean = false,
    ): InstallResult = withContext(io) {
        if (stale(source)) {
            return@withContext InstallResult.Failed(InstallResult.Reason.ARCHIVE, text(R.string.install_list_too_old))
        }
        val url = entry.url ?: return@withContext InstallResult.Failed(InstallResult.Reason.ARCHIVE, text(R.string.install_nowhere_to_download))
        val size = entry.size ?: return@withContext InstallResult.Failed(InstallResult.Reason.SIZE, text(R.string.install_size_unknown))
        val full = if (url.startsWith("https://")) url else source.url + url
        when (val result = http.get(full, size, onProgress)) {
            is HttpResult.Body -> {
                onApplying()
                val origin = com.mccal.folio.market.InstalledPackage.Origin.FOLIO_SOURCE
                if (goingBack) installer.goBack(result.bytes, expected = entry, origin = origin, sourceUrl = source.url)
                else installer.install(result.bytes, expected = entry, origin = origin, sourceUrl = source.url)
            }
            is HttpResult.TooLarge -> InstallResult.Failed(InstallResult.Reason.SIZE, text(R.string.install_bigger_than_said))
            is HttpResult.NotModified -> InstallResult.Failed(InstallResult.Reason.ARCHIVE, text(R.string.install_source_answered_oddly))
            is HttpResult.Failed -> InstallResult.Failed(InstallResult.Reason.ARCHIVE, result.message)
        }
    }
}
