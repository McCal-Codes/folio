package com.mccal.folio

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

import android.content.Context
import com.mccal.folio.market.BuiltInSource
import com.mccal.folio.market.FileStore
import com.mccal.folio.market.FolioPackage
import com.mccal.folio.market.FolioVersion
import com.mccal.folio.market.IndexPackage
import com.mccal.folio.market.AutoUpdate
import com.mccal.folio.market.AutoUpdateLog
import com.mccal.folio.market.InstallResult
import com.mccal.folio.market.InstalledPackage
import com.mccal.folio.market.InstalledStore
import com.mccal.folio.market.MarketFeature
import com.mccal.folio.market.RepoClient
import com.mccal.folio.market.Source
import com.mccal.folio.market.SourceKey
import com.mccal.folio.market.SourceList
import com.mccal.folio.market.SourceStore
import com.mccal.folio.market.UrlHttpClient
import com.mccal.folio.market.normalizeSourceUrl
import com.mccal.folio.market.stopsGet
import com.mccal.folio.market.AuthorTrust
import com.mccal.folio.market.MarketPrefs
import com.mccal.folio.market.PackageInstaller
import com.mccal.folio.market.PackageSafeMode
import com.mccal.folio.market.PackageVersions
import com.mccal.folio.market.RepoIndex
import java.io.File

private typealias EarlyAuthor = AuthorTrust.Result

/**
 * Everything the Market needs on the phone, wired together: the packages Folio ships (read from assets), what's
 * installed (a folder under `filesDir`), and the installer that applies them through [MarketHost].
 *
 * Sources over the network come in Phase 6; until then the only source is Folio's own, which needs no network at all.
 */
internal class MarketSession(
    context: Context,
    private val launcher: MarketLauncher,
    /** Where reading, unpacking and applying happen. A test replaces it so it doesn't have to wait on a thread. */
    internal val io: CoroutineDispatcher = Dispatchers.IO,
    /**
     * The developers this build installs from: a release Folio's list, none in Folio Dev ([MarketApprovedDevelopers]).
     * Tests run as Folio Dev, so one that checks the release rule passes the list.
     */
    private val developers: com.mccal.folio.market.ApprovedDevelopers? = MarketApprovedDevelopers.forBuild(context.packageName),
) {
    private val appContext = context.applicationContext

    val source = BuiltInSource(
        read = { path -> runCatching { appContext.assets.open(path).use { it.readBytes() } }.getOrNull() },
        list = { path -> runCatching { appContext.assets.list(path)?.toList().orEmpty() }.getOrDefault(emptyList()) },
    )

    private val files = FileStore(File(appContext.filesDir, "market"))

    /** How Featured looks, and whether the introduction has been seen. */
    val prefs = MarketPrefs(files)

    /** The last few automatic updates, so a silent update leaves a trail and can be undone. */
    val autoUpdates = AutoUpdateLog(files)

    private val store = InstalledStore(files)
    private val safeMode = PackageSafeMode(files)
    /** What the installer asks about the launcher; the screen asks the same thing before Get. */
    private val host = MarketHost(launcher) { gate -> gate.isOpen(appContext) }
    private val folioVersion = FolioVersion.fromAppVersion(WhatsNew.currentVersion(context))
    /** This build as the package `com.mccal.folio`, prerelease included, for a `depends` on Folio ([com.mccal.folio.market.FolioCore]). */
    private val folioPackage = com.mccal.folio.market.FolioCore.version(WhatsNew.currentVersion(context))
    private val installer = PackageInstaller(
        store, host, safeMode, folioVersion = folioVersion, androidSdk = android.os.Build.VERSION.SDK_INT, folioPackage = folioPackage,
        developers = developers,
    )

    /** The screens this phone has: both on a foldable, and unknown otherwise, when a package says nothing about them. */
    private val deviceScreens: Set<com.mccal.folio.market.Screen>? =
        if ((appContext.getSystemService(android.hardware.SensorManager::class.java))?.getDefaultSensor(android.hardware.Sensor.TYPE_HINGE_ANGLE) != null)
            setOf(com.mccal.folio.market.Screen.COVER, com.mccal.folio.market.Screen.INNER) else null

    /** Whether [manifest] works here: the answer the installer refuses on, asked before anything is downloaded. */
    fun compatibility(
        manifest: com.mccal.folio.market.PackageManifest,
        changes: List<com.mccal.folio.market.PackageChange> = emptyList(),
    ): List<com.mccal.folio.market.CompatCheck> =
        com.mccal.folio.market.PackageCompatibility.check(
            manifest, com.mccal.folio.market.CompatContext(
                host.capabilities, folioVersion, store.installed(), host::hasTweak, deviceScreens, androidSdk = android.os.Build.VERSION.SDK_INT,
                folioPackage = folioPackage,
            ),
            changes,
        )

    /** What [loadInstalled] read about each installed version, for rows to ask without touching the disk. */
    private val installedRead = com.mccal.folio.market.InstalledChecks()

    /** The tweaks that were on when [followTweaks] last ran, so it only looks again once one is turned on or off. */
    private var followed: Set<String>? = null

    /**
     * Tweaks turned on in Settings count as installed here, so they get updates like the ones that came from the Market
     * ([PackageInstaller.followHome]). Not in Safe Mode, and it waits its turn while a package is going on: skipped, a tweak
     * changed at that moment would look wrong until the next one changed. Returns whether it looked, so the list is worth reading again.
     */
    suspend fun followTweaks(): Boolean {
        val on = launcher.state.installedTweaks
        if (on == followed || SafeMode.isOn(appContext)) return false
        // Forgotten until it is done: one cut off part way by the next change has to be looked at again.
        followed = null
        return caught("Market: tweaks turned on in Settings") {
            val shipped = source.packages()
            var changed: Boolean? = null
            // The one-at-a-time slot is only taken when there is something to write down.
            while (changed == null) {
                changed = if (!synchronized(RESTORE) { installer.followHome(shipped, write = false) }) false
                else MarketWork.exclusive("tweaks") { synchronized(RESTORE) { installer.followHome(shipped) } }
                if (changed == null) kotlinx.coroutines.delay(FOLLOW_AGAIN_MS)
            }
            followed = on
        }.isSuccess
    }

    /**
     * The installed list for the screen, read off the main thread, with what [installedStatus] answers from: each
     * package's manifest (kept at install, or else on a list Folio trusts) is read here, once per read of the list,
     * rather than by every row as it scrolls.
     */
    fun loadInstalled(): List<InstalledPackage> {
        val read = installedRead.begin()
        // The source lists once for the whole list, not once per package.
        val cached = sources.cached()
        return store.installed().also { all ->
            installedRead.commit(read, all.associate { record ->
                // Every manifest known for this version, as the installer weighs them ([PackageInstaller.refusedOnPhone]).
                // One whose lookup fails can't be checked, so it offers no Try Again, as the installer refuses one.
                val known = runCatching { knownManifests(record, cached) }.getOrNull()
                val manifests = listOfNotNull(store.manifestOf(record)) + known.orEmpty()
                record.id to (record.version to com.mccal.folio.market.InstalledChecks.Status.Known(
                    manifests.flatMap(com.mccal.folio.market.PackageCompatibility::installedRefusals).distinct(),
                    checkable = manifests.isNotEmpty(), readFailed = known == null,
                ))
            })
        }
    }

    /**
     * What is known about the version of [installed] on the phone ([loadInstalled], in memory): pending until it has
     * been read for exactly that id and version. Reads no files, so a row may ask it while it draws.
     */
    fun installedStatus(installed: InstalledPackage): com.mccal.folio.market.InstalledChecks.Status = installedRead.status(installed)

    /**
     * What this Folio refuses about the version of [installed] on the phone, though it stays installed: an exclusive
     * `slot` a beta took before slots were refused. Empty while that is still being read, or when nothing is refused.
     */
    fun installedChecks(installed: InstalledPackage): List<com.mccal.folio.market.CompatCheck> =
        (installedStatus(installed) as? com.mccal.folio.market.InstalledChecks.Status.Known)?.refused.orEmpty()

    /**
     * Whether [installed], turned off, may offer Try Again: only once it has been read, when nothing is refused, and for
     * one a backup brought back unchecked, when a manifest to check it with has been found.
     */
    fun canTryAgain(installed: InstalledPackage): Boolean {
        val status = installedStatus(installed) as? com.mccal.folio.market.InstalledChecks.Status.Known ?: return false
        return !status.readFailed && status.refused.isEmpty() && (installed.offCause != InstalledPackage.OffCause.UNCHECKED || status.checkable)
    }

    /** Whether what Folio knows about [installed] couldn't be read, so it needs checking before it can go on. */
    fun needsCheck(installed: InstalledPackage): Boolean =
        (installedStatus(installed) as? com.mccal.folio.market.InstalledChecks.Status.Known)?.readFailed == true

    /**
     * Why [id] couldn't go back on, when it is a refusal Folio has words for, or null: a slot, or a package a backup
     * brought back with nothing yet to check it against. Reads its manifest.
     */
    fun refusalText(id: String): String? {
        val record = store.find(id) ?: return null
        // What Folio knows couldn't be read: it stays off until it can be checked, and says so (not that it has a slot).
        if (!installer.canCheck(record)) return appContext.getString(R.string.market_needs_check)
        if (installer.refusedOnPhone(record).any { it is com.mccal.folio.market.CompatCheck.Slot }) return appContext.getString(R.string.compat_exclusive_slot)
        if (record.offCause == InstalledPackage.OffCause.UNCHECKED && knownManifests(record).isEmpty()) return appContext.getString(R.string.market_needs_check)
        return null
    }

    /**
     * The manifests Folio itself knows for the version of [record] on the phone, besides the one kept with it: those
     * the lists that speak for it carry ([sourcesFor]), and Folio's own shipped copy. The installer asks the same
     * ([PackageInstaller.knownManifests]), so the store and Try Again weigh the same manifests.
     */
    private fun knownManifests(record: InstalledPackage, cached: List<SourceStatus> = sources.cached()): List<com.mccal.folio.market.PackageManifest> =
        knownListings(record, cached).mapNotNull { it.first } + listOfNotNull(shippedManifest(record)?.first)

    /** What the lists that speak for [record] carry for its version: each manifest, with the text the list wrote. */
    private fun knownListings(record: InstalledPackage, cached: List<SourceStatus>): List<Pair<com.mccal.folio.market.PackageManifest?, String?>> =
        sourcesFor(record, cached).flatMap { it.packages }
            .filter { it.id == record.id && it.version == record.version && it.manifest != null }.map { it.manifest to it.manifestText }

    /** Folio's own shipped copy of [record]'s version, when it ships that one, with its manifest's text. */
    private fun shippedManifest(record: InstalledPackage): Pair<com.mccal.folio.market.PackageManifest, String?>? =
        read(record.id)?.takeIf { it.version == record.version }?.let { it.manifest to it.files[com.mccal.folio.market.PackageArchive.MANIFEST]?.decodeToString() }

    init {
        installer.knownManifests = { record -> knownManifests(record) }
    }

    /** Whether this build can read an unsigned source served from the phone: Folio Dev only. */
    val localDevAllowed = MarketFeature.isDevBuild(appContext.packageName)

    /** Sources the user added. Folio Dev can also point at a source served from the phone (unsigned, localhost only). */
    val sources = MarketSources(
        client = RepoClient(
            // Folio Dev, and only Folio Dev, may read a source served off this phone in the clear.
            http = UrlHttpClient(allowLocalhost = localDevAllowed),
            store = SourceStore(files),
            allowLocalDev = localDevAllowed,
        ),
        list = SourceList(files),
        http = UrlHttpClient(allowLocalhost = localDevAllowed),
        io = io,
        knownRevocations = { source.revocations() },
        text = appContext::getString,
    )

    private companion object {
        /**
         * Packages a finished batch removed whose wallpaper art stays on disk while that batch's Undo is offered. Kept
         * for the process, because Home's session prunes too.
         */
        @Volatile var artKept: Set<String> = emptySet()

        /** Held while a backup's packages go back and while [followTweaks] reads the list. Both can run in two sessions at once. */
        val RESTORE = Any()
        const val FOLLOW_AGAIN_MS = 250L
    }

    /** The package list, or null when the bundled files are unreadable, which only a broken build can cause. */
    fun index(): RepoIndex? = source.index()

    /** Folio's own source, as a [Source], so built-in packages carry a source like any other. */
    val builtIn = Source("folio://built-in/", name = appContext.getString(R.string.folio), kind = Source.Kind.BUILT_IN)

    /** The key each source was trusted with, the same store [sources] pins them in. */
    private val sourceKeys = SourceStore(files)

    /**
     * Every package the store can show: Folio's own first, then each source the user added, from its cached list.
     * Revoked packages keep their place with the reason, so nothing disappears without an explanation.
     */
    fun entries(): List<MarketEntry> = mergeEntries(
        builtIn = index()?.packages.orEmpty(),
        builtInSource = builtIn,
        // Folio's own revocation list rules everywhere: it can pull one of Folio's packages, and it can pull a
        // package offered by a source that hasn't admitted it yet.
        revocations = source.revocations(),
        fromSources = sources.cached().mapNotNull { status -> status.snapshot?.let { status.source to it } },
        folio = folioVersion,
        // The key the source is trusted with now AND the key that signed the copy Folio has: a snapshot accepted under
        // another key stays someone else's even after the source is re-pinned to Folio's key.
        isFirstParty = { source, snapshot -> isFirstParty(source.url, sourceKeys.state(source.url).pinnedKey, snapshot.entry.keyId) },
        approved = { MarketApprovedDevelopers.listed(developers, it) },
        // The whole compatibility answer, not only minFolio: a copy needing a capability, a Folio beta (`depends` on
        // Folio) or anything else this phone lacks leaves the working built-in package listed.
        worksHere = { manifest -> !com.mccal.folio.market.PackageCompatibility.verdict(compatibility(manifest)).stopsGet },
        betaFor = prefs::betasFor,
    ).let(::withInstalledCopies)

    /**
     * A listing this Folio can't read (it needs a newer Folio) of a package that is installed from that same listing's
     * source shows the installed version's manifest instead of the bare id (beta 9 QA).
     */
    private fun withInstalledCopies(entries: List<MarketEntry>): List<MarketEntry> {
        if (entries.none { it.entry.manifest == null }) return entries
        val installed = store.installed().associateBy { it.id }
        return entries.map { entry ->
            val record = installed[entry.id]?.takeIf { entry.entry.manifest == null } ?: return@map entry
            val from = record.sourceUrl
            val same = if (from == null) entry.source.kind == Source.Kind.BUILT_IN else com.mccal.folio.market.sameSource(from, entry.source.url)
            if (!same) entry else entry.copy(installedCopy = store.manifestOf(record) ?: installedManifest(record), installedName = record.name)
        }
    }

    /**
     * Downloads and installs a package. A package the source has pulled is refused here as well as in the store, so
     * there is no screen that can install one, and reading, unpacking and applying always happen off the main thread.
     */
    suspend fun get(entry: MarketEntry): InstallResult = fetch(entry).also { Diagnostics.marketGot(entry.entry.id, it) }

    private suspend fun fetch(entry: MarketEntry): InstallResult = when {
        entry.revokedReason != null ->
            InstallResult.Failed(
                InstallResult.Reason.REVOKED,
                appContext.getString(R.string.text_1_s_was_pulled_by_its_source_2_s, entry.name, entry.revokedReason),
            )
        entry.incompatibleReason != null -> incompatible(entry.name, entry.incompatibleReason)
        entry.notApproved -> notApproved(entry.name)
        // A source claiming an id that belongs to a package inside Folio is claiming to be that package.
        entry.clash == MarketEntry.Impostor.BUILT_IN -> InstallResult.Failed(
            InstallResult.Reason.MISMATCH,
            appContext.getString(R.string.text_1_s_offers_this_under_a_name, entry.source.label),
        )
        entry.source.kind == Source.Kind.BUILT_IN -> withContext(io) { get(entry.entry) }
        else -> sources.download(
            entry.entry, entry.source, installer,
            onProgress = { bytes, total -> MarketWork.downloaded(bytes, total) },
            onApplying = { MarketWork.applying() },
        )
    }

    /** The refusal for a listing no approved developer signed ([MarketApprovedDevelopers]), worded the same everywhere. */
    private fun notApproved(name: String) = InstallResult.Failed(
        InstallResult.Reason.UNAPPROVED,
        appContext.getString(R.string.text_1_s_isn_t_from_an_approved_developer, name),
    )

    /** The refusal for a version its source says doesn't work with this Folio (ADR 0013), worded the same everywhere. */
    private fun incompatible(name: String, reason: String) = InstallResult.Failed(
        InstallResult.Reason.INCOMPATIBLE,
        appContext.getString(R.string.text_1_s_doesn_t_work_with_folio_2_s_3_s, name, folioVersion?.toString().orEmpty(), reason),
    )

    fun installed(): List<InstalledPackage> = store.installed()

    /** A listing's bytes, downloaded and checked against what the source promised, with nothing applied (staging an update). */
    suspend fun fetchBytes(entry: MarketEntry): ByteArray? = sources.fetchPackage(entry.entry, entry.source)

    /** Whether [bytes] would update [installed] without changing any setting the old version applied (see [PackageInstaller.changesUnchanged]). */
    fun updateKeepsSettings(bytes: ByteArray, installed: InstalledPackage): Boolean = installer.changesUnchanged(bytes, installed)

    /**
     * Installs bytes staged earlier, with every check a normal install makes (size, checksum, author, compatibility)
     * and one more: the source's list must still be fresh, since staging can be days older than this moment and a list
     * that has gone stale is browse-only. The update goes in without touching Home ([PackageInstaller.updateKeepingSettings]),
     * so a setting changed since the install keeps its value.
     */
    suspend fun installStaged(entry: MarketEntry, bytes: ByteArray): InstallResult = withContext(io) {
        if (entry.revokedReason != null || entry.clash != null) return@withContext InstallResult.Failed(InstallResult.Reason.REVOKED, "that listing can't be installed")
        entry.incompatibleReason?.let { return@withContext incompatible(entry.name, it) }
        if (entry.notApproved) return@withContext notApproved(entry.name)
        if (sources.isStale(entry.source)) return@withContext InstallResult.Failed(InstallResult.Reason.ARCHIVE, "that source's list is too old to install from, so refresh it first")
        installer.updateKeepingSettings(bytes, expected = entry.entry, origin = InstalledPackage.Origin.FOLIO_SOURCE, sourceUrl = entry.source.url)
    }

    fun installed(id: String): InstalledPackage? = store.find(id)

    /** Puts back the version an automatic update replaced, if it is still the one installed. Home is not touched. */
    suspend fun undoAutoUpdate(update: AutoUpdate): Boolean = withContext(io) {
        installer.undoUpdateInPlace(update.id, update.from, update.to).also {
            if (it) {
                autoUpdates.markUndone(update.id, update.to)
                // A version the person undid is not installed by itself again; a newer one still is.
                prefs.skippedUpdates = prefs.skippedUpdates + "${update.id}@${update.to}"
            }
        }
    }

    /** The page and payload for a package, without applying anything: what the package page shows. */
    fun read(id: String): FolioPackage? {
        val files = source.filesFor(id) ?: return null
        return (installer.readFiles(files) as? PackageInstaller.ReadResult.Ok)?.pkg
    }

    /**
     * The page a built-in listing wrote, read as words and pictures only. [read] can't give it for an app of its own:
     * that is not a package Folio applies, so the installer turns it away, and its page came up empty.
     */
    fun depictionOf(id: String): com.mccal.folio.market.Depiction? =
        source.filesFor(id)?.get("depiction.json")?.decodeToString()
            ?.let { (com.mccal.folio.market.Depiction.parse(it) as? com.mccal.folio.market.ParseResult.Ok)?.value }

    fun get(entry: IndexPackage): InstallResult {
        val files = source.filesFor(entry.id) ?: return InstallResult.Failed(InstallResult.Reason.ARCHIVE, appContext.getString(R.string.folio_couldn_t_find_that_package))
        return installer.installBuiltIn(files)
    }

    /** Who signed a package that arrived as a file, for the confirm sheet. Checks nothing else. */
    fun authorOf(pkg: FolioPackage): EarlyAuthor = AuthorTrust(files).checkFiles(pkg.id, pkg.version, pkg.files)

    /**
     * Whether this build would take [pkg] as far as who signed it goes, for the sheet to say so before Get rather than
     * after: always in Folio Dev, and otherwise only when an approved developer's signature over these files verifies.
     * The install checks again on the bytes it applies; this only decides what the sheet offers.
     */
    fun approvedFile(pkg: FolioPackage): Boolean {
        val developers = developers ?: return true
        val signature = com.mccal.folio.market.AuthorSignature.fromFiles(pkg.files) ?: return false
        return signature.verifiesFiles(pkg.id, pkg.version, pkg.files) && developers.approvesKey(signature.keyBase64)
    }

    /**
     * Adds tweak [id] the way Settings' Tweak Library does, for an add-on whose host is missing while the host's own
     * listing already counts as installed (its tweak was removed in Settings). False when there's no such tweak.
     */
    fun addTweak(id: String): Boolean {
        val tweak = TweakFeatures.firstOrNull { it.id == id } ?: return false
        launcher.installTweak(tweak)
        return true
    }

    /** Reads a `.foliopkg` someone opened, without applying it: the confirm sheet shows what's inside. */
    fun read(bytes: ByteArray): PackageInstaller.ReadResult = installer.read(bytes)

    /** Installs a file someone opened. It's recorded as coming from a file, not from a source. */
    suspend fun installFile(bytes: ByteArray): InstallResult =
        installFromFile(bytes).also { Diagnostics.marketGot((it as? InstallResult.Installed)?.installed?.id, it) }

    private suspend fun installFromFile(bytes: ByteArray): InstallResult = withContext(io) {
        // A file gets the same two refusals a source's listing does, before its signature can pin a key to the id.
        val pkg = (installer.read(bytes) as? PackageInstaller.ReadResult.Ok)?.pkg
        if (pkg != null) {
            if (source.filesFor(pkg.id) != null) return@withContext InstallResult.Failed(
                InstallResult.Reason.MISMATCH, appContext.getString(R.string.that_file_uses_a_name_that_belongs),
            )
            val revoked = sources.cached().firstNotNullOfOrNull { it.snapshot?.revocation?.reasonFor(pkg.id, pkg.version) }
            if (revoked != null) return@withContext InstallResult.Failed(
                // The same words as a pulled package from a source's list, so the two refusals read alike.
                InstallResult.Reason.REVOKED,
                appContext.getString(R.string.text_1_s_was_pulled_by_its_source_2_s, pkg.manifest.name.english, revoked),
            )
            // And a version a source says doesn't work with this Folio, the same way (ADR 0013).
            val broken = folioVersion?.let { folio ->
                sources.cached().firstNotNullOfOrNull { it.snapshot?.revocation?.incompatibleReason(pkg.id, pkg.version, folio) }
            }
            if (broken != null) return@withContext incompatible(pkg.manifest.name.english, broken)
        }
        installer.install(bytes, origin = InstalledPackage.Origin.FILE)
    }

    fun remove(id: String): Boolean = installer.remove(id).also {
        Diagnostics.marketRemoved(id, it)
        if (it) pruneArt()
        forgetRemovedHolds()
    }

    /** A removed package's Ignore Updates goes with it: got again, it starts without one. */
    private fun forgetRemovedHolds() {
        val ids = installed().map { it.id }.toSet()
        prefs.dropHoldsExcept(ids)
        prefs.dropBetasExcept(ids)
    }

    /**
     * Remove that Undo can take back: the record and what it changed are kept, and a removed wallpaper keeps its
     * picture until the Undo is used or gone ([releaseKeptArt]). Null when nothing was removed. A record whose changes
     * Folio no longer has can't be put back, so it is removed the plain way and offers no Undo.
     */
    fun removeKeeping(id: String): com.mccal.folio.market.PackageInstaller.Removed? {
        val removed = installer.removeKeeping(id)
        if (removed == null) {
            remove(id)
            return null
        }
        Diagnostics.marketRemoved(id, true)
        artKept = artKept + id
        pruneArt()
        forgetRemovedHolds()
        return removed
    }

    /** Undo of [removeKeeping]: the package back as it was, on again if it was on. */
    fun undoRemove(removed: com.mccal.folio.market.PackageInstaller.Removed): Boolean =
        installer.restoreRemoved(removed).also {
            Diagnostics.marketUndone(removed.record.id, it)
            artKept = artKept - removed.record.id
            pruneArt()
        }

    /**
     * Clears wallpaper art whose package has gone.
     *
     * The host deliberately leaves a picture on disk when a package's changes are put back, because Undo, Safe Mode
     * and Remove all go through that one path and only the last means gone. The installed list is what tells them
     * apart, and it is known here rather than there.
     */
    private fun pruneArt() {
        Diagnostics.artPruned(BackgroundLibrary.prune(appContext, store.installed().map { it.id }.toSet() + artKept))
    }

    /**
     * The Undo a finished batch offered is gone (replaced, dismissed, or the Market closed), so the pictures of the
     * wallpapers it removed can go too.
     */
    fun releaseKeptArt() {
        if (artKept.isEmpty()) return
        artKept = emptySet()
        pruneArt()
    }

    // Undo removes through the installer directly, past remove() above, so it prunes for itself.
    fun undo(result: InstallResult.Installed): Boolean = installer.undo(result).also {
        Diagnostics.marketUndone(result.installed.id, it)
        if (it) pruneArt()
    }

    /**
     * Called as Home starts: if the last process died part way through an install, what it had applied is put back.
     * Returns the package that did not finish, so Home can say so.
     */
    fun recoverInterrupted(): PackageInstaller.Interrupted? = installer.recoverInterrupted()?.also {
        Diagnostics.event("Market: put back an install that did not finish: ${it.id}")
    }

    /**
     * Called right after [recoverInterrupted]: if the last process died part way through a batch, the steps of it that
     * had gone through are taken back, so a queue is all or nothing even then. What to say, or null when there was none.
     */
    fun recoverInterruptedBatch(): String? {
        val batch = installer.recoverInterruptedBatch() ?: return null
        Diagnostics.event("Market: put back a batch that did not finish (${batch.putBack.size} back, ${batch.notBack.size} not back)")
        pruneArt()
        if (batch.putBack.isEmpty() && batch.notBack.isEmpty()) return null
        val said = appContext.getString(R.string.market_batch_put_back_after_stop)
        return if (batch.notBack.isEmpty()) said else said + ". " + notBack(batch.notBack)
    }

    /**
     * Called when Folio starts after a crash: if a package was being applied, it's turned off rather than left to
     * break Home again. Returns the package that was turned off, so the store can explain itself.
     */
    fun noteCrash(): InstalledPackage? {
        val id = safeMode.noteCrash() ?: return null
        val off = installer.disable(id, appContext.getString(R.string.folio_stopped_twice_just_after_this_package), InstalledPackage.OffCause.CRASH)
        Diagnostics.marketTurnedOff(id, off, bySafeMode = true)
        return store.find(id)
    }

    /** Turns a package off the way Safe Mode does: its changes come off Home and its record stays. */
    fun disable(id: String, reason: String): Boolean =
        installer.disable(id, reason).also { Diagnostics.marketTurnedOff(id, it, bySafeMode = false) }

    /**
     * Try Again, after Safe Mode turned a package off: its changes go back on. Never for one its source pulled: that
     * one stays off until it's removed, or a later version that isn't pulled replaces it.
     */
    fun enable(id: String): Boolean {
        val record = store.find(id)
        val pulled = record?.let { pulledReason(it, source.revocations(), sources.cached()) } != null
        // One a backup brought back unchecked goes on only with a manifest Folio trusts, checked as an install is, and
        // then keeps that manifest.
        val found = record?.takeIf { it.offCause == InstalledPackage.OffCause.UNCHECKED }?.let { r ->
            shippedManifest(r) ?: knownListings(r, sources.cached()).firstOrNull()?.let { (m, text) -> m?.let { it to text } }
        }
        return (!pulled && installer.enable(id, found?.first, found?.second)).also { Diagnostics.marketTurnedOn(id, it) }
    }

    /** Why the version of [installed] on the phone was pulled, by Folio's list or its own source's, or null. */
    fun pulledReason(installed: InstalledPackage): String? = pulledReason(installed, source.revocations(), sources.cached())

    /**
     * Turns off every installed package whose version was pulled, the way Safe Mode does: its changes come off Home,
     * its record and settings stay, and Remove still works. Needs a real Home to take the changes off, so it runs as
     * Home starts and after a source is refreshed by hand, never from the background refresh. Returns what it turned off.
     */
    fun turnOffPulled(): List<InstalledPackage> = store.installed().filter { it.enabled }.mapNotNull { installed ->
        val reason = pulledReason(installed) ?: return@mapNotNull null
        val off = installer.disable(installed.id, appContext.getString(R.string.its_source_pulled_it_1_s, reason), InstalledPackage.OffCause.PULLED)
        Diagnostics.marketTurnedOff(installed.id, off, bySafeMode = false)
        if (off) store.find(installed.id) else null
    }

    /** Whether tweak [id] is on this phone, asked the way the installer asks before putting an add-on on. */
    fun hasTweak(id: String): Boolean = host.hasTweak(id)

    /** The tweaks package [id] is an add-on to that this phone hasn't got, so it can't go back on yet. */
    fun missingHosts(id: String): List<String> = installer.missingHosts(id)

    /** What a layout backup carries about packages, or null when this phone has none to carry. */
    fun exportPackages(): String? = store.installed().takeIf { it.isNotEmpty() }?.let { store.export() }

    /** Every package this phone has, even none, so a restore's Undo can put exactly this list back. */
    fun exportPackagesForUndo(): String = store.export()

    /**
     * The sources a person added by hand, for a backup: address and name only. Folio's own, the supporter source (it comes
     * with a code) and the recommended one (Folio adds it for everyone) are left out, and no key or pin ever is.
     */
    fun exportSources(): List<SetupSource> = sources.sources().filter { it.kind == Source.Kind.ADDED && it.url.startsWith("https://") }
        .map { SetupSource(it.url, it.name) }

    /** Adds a backup's sources that this phone doesn't have, unconfirmed; returns the ones it added, for Undo. */
    fun restoreSources(list: List<SetupSource>): List<String> = list.filter { sources.addUnconfirmed(it.url, it.name) }.map { it.url }

    /** Takes out sources a restore added (Undo); any the person has trusted since are left alone. */
    fun forgetRestoredSources(urls: List<String>) {
        val pinned = urls.filter { sourceKeys.state(normalizeSourceUrl(it)).pinnedKey != null }
        (urls - pinned.toSet()).forEach(sources::forget)
    }

    /** How many packages a backup carries, for the restore sheet to say so before anything is touched. */
    fun countPackages(text: String?): Int = text?.let { store.readBackup(it)?.records?.size } ?: 0

    /**
     * Puts a backup's packages back, with the launcher's own restore run in the middle - see
     * [PackageInstaller.restoreBackup] for why the order matters. [putLayoutBack] always runs, including when there
     * are no packages to put back or Folio can't read the ones there are; null is returned in both of those cases.
     */
    fun restorePackages(text: String?, offReason: String, fromThisPhone: Boolean = false, putLayoutBack: () -> Unit): PackageInstaller.Restore? {
        if (text == null) {
            putLayoutBack()
            return null
        }
        // The restore removes this phone's packages through the installer itself, past remove() above, so it prunes
        // for itself too: a wallpaper the backup doesn't carry would otherwise stay in the Installed grid.
        // The tweaks come back with the layout, before their packages do: [followTweaks] waits until both are there.
        return synchronized(RESTORE) {
            installer.restoreBackup(
                text, offReason, restoreChecks, fromThisPhone = fromThisPhone,
                uncheckedReason = appContext.getString(R.string.market_needs_check),
                unapprovedReason = appContext.getString(R.string.not_approved_after_restore), putLayoutBack = putLayoutBack,
            )
        }.also(Diagnostics::marketRestored).also { pruneArt() }
    }

    /** What a restore asks instead of taking the backup's word: Folio's own packages and the lists its sources signed. */
    private val restoreChecks = object : PackageInstaller.RestoreChecks {
        override fun builtIn(id: String): FolioPackage? = read(id)

        // Only the sources that speak for the record, as for its lists: another source listing the same version can't hold it off.
        override fun listed(record: InstalledPackage) = knownListings(record, sources.cached()).mapNotNull { it.first }

        override fun pulled(record: InstalledPackage) =
            pulledReason(record)?.let { appContext.getString(R.string.its_source_pulled_it_1_s, it) }

        override fun incompatible(record: InstalledPackage) =
            incompatibleReason(record, source.revocations(), sources.cached(), folioVersion) != null
    }

    /**
     * Every listing the store shows, as the screen last read it ([entries]). The dependency planner picks from these,
     * so a package's missing dependencies only ever come from sources the person already has. The screen sets it each
     * time it reads the list; reading it again here would parse every source for every row.
     */
    @Volatile var known: List<MarketEntry> = emptyList()

    /** [known] as the planner sees them: why each can't be installed, if anything stops it, in the store's own words. */
    private fun planListings(): List<com.mccal.folio.market.PlanListing> = known.map { entry ->
        com.mccal.folio.market.PlanListing(
            listing = entry.entry,
            sourceUrl = entry.source.url,
            sourceLabel = entry.source.label,
            sourceKind = entry.source.kind,
            unavailable = entry.revokedReason ?: entry.incompatibleReason
                ?: appContext.getString(R.string.not_from_an_approved_developer).takeIf { entry.notApproved }
                ?: appContext.getString(R.string.text_1_s_offers_this_under_a_name, entry.source.label).takeIf { entry.clash == MarketEntry.Impostor.BUILT_IN }
                ?: appContext.getString(R.string.market_list_too_old).takeIf { sources.isStale(entry.source) },
        )
    }

    private fun planContext() = com.mccal.folio.market.CompatContext(
        host.capabilities, folioVersion, store.installed(), host::hasTweak, deviceScreens, androidSdk = android.os.Build.VERSION.SDK_INT,
        folioPackage = folioPackage,
    )

    /** The manifest of an installed version, from a list Folio trusts, so what is already on can say what it conflicts with. */
    private fun installedManifest(record: InstalledPackage): com.mccal.folio.market.PackageManifest? =
        restoreChecks.listed(record).firstOrNull()
            ?: known.firstOrNull { it.source.kind == Source.Kind.BUILT_IN && it.id == record.id && it.entry.version == record.version }?.entry?.manifest

    /**
     * What it takes to put [targets] on and take [removing] off together: the dependencies the person's own sources
     * can fill, in order, or why it can't be done. Changes nothing.
     */
    fun plan(targets: List<MarketEntry>, removing: Set<String> = emptySet()): com.mccal.folio.market.DependencyPlan {
        val listings = planListings()
        val picked = targets.map { target -> target to listings.firstOrNull { it.key == target.listingKey } }
        // A listing the screen holds but the last read no longer has (its source was refreshed or forgotten meanwhile).
        val gone = picked.filter { it.second == null }.map { (target, _) ->
            com.mccal.folio.market.PlanProblem.Unavailable(
                com.mccal.folio.market.PackageRelation(target.id, null, null), target.name, appContext.getString(R.string.market_not_listed_any_more),
            )
        }
        if (gone.isNotEmpty()) return com.mccal.folio.market.DependencyPlan.Blocked(gone)
        return com.mccal.folio.market.DependencyPlan.resolveAll(picked.mapNotNull { it.second }, listings, planContext(), removing, ::installedManifest)
    }

    /**
     * The plan for a confirmed queue: its installs and updates together, and its removals checked against what stays.
     * A queued listing the store no longer has blocks it, by name. A removal of something already gone is dropped.
     */
    fun planQueue(
        queue: com.mccal.folio.market.MarketQueue,
        byKey: Map<String, MarketEntry>,
        installedIds: Set<String>,
    ): com.mccal.folio.market.DependencyPlan {
        val picked = queue.installs + queue.updates
        val gone = picked.filter { byKey[it.listingKey] == null }.map {
            com.mccal.folio.market.PlanProblem.Unavailable(
                com.mccal.folio.market.PackageRelation(it.id, null, null), it.name, appContext.getString(R.string.market_not_listed_any_more),
            )
        }
        if (gone.isNotEmpty()) return com.mccal.folio.market.DependencyPlan.Blocked(gone)
        return plan(picked.map { byKey.getValue(it.listingKey) }, queue.removals.map { it.id }.filter { it in installedIds }.toSet())
    }

    /**
     * [compatibility] for a listing someone may Get: a dependency the Market can add for them no longer stops Get,
     * since the sheet says it comes too ("Also installs"). Only for listings; a file someone opened installs alone.
     */
    fun listingCompatibility(manifest: com.mccal.folio.market.PackageManifest): List<com.mccal.folio.market.CompatCheck> {
        val checks = compatibility(manifest)
        val needs = checks.filterIsInstance<com.mccal.folio.market.CompatCheck.Needs>().firstOrNull()?.takeIf { it.missing.isNotEmpty() }
            ?: return checks
        val target = known.firstOrNull { it.entry.manifest === manifest } ?: known.firstOrNull { it.id == manifest.id && it.entry.version == manifest.version }
            ?: return checks
        if (plan(listOf(target)) !is com.mccal.folio.market.DependencyPlan.Ready) return checks
        return checks.map { if (it === needs) needs.copy(missing = emptyList()) else it }
    }

    /**
     * Whether [entry] can be offered as an update to [installed]: the one answer the Installed tab, the package page,
     * the update notice and automatic updates all read ([UpdateOffer]). A listing this Folio can't read at all is a
     * newer Folio's to install.
     */
    fun updateOffer(entry: MarketEntry, installed: InstalledPackage?): UpdateOffer {
        if (installed == null || entry.entry.version <= installed.version) return UpdateOffer.NONE
        // Betas only for a package the person turned them on for, and never a version they went back from ([PackageVersions.offered]).
        if (!PackageVersions.offered(entry.entry.version, installed.version, prefs.betasFor(entry.id), prefs.wentBackFrom(entry.id))) return UpdateOffer.NONE
        val manifest = entry.entry.manifest ?: return UpdateOffer.NEEDS_NEWER_FOLIO
        return updateOffer(installed.version, entry.entry.version, listingCompatibility(manifest))
    }

    /**
     * Every version [entry]'s own source lists of the package, each as a listing with what stops it worked out the way
     * the list works it out. Only what the signed list really holds: nothing is made up for a source with one version.
     */
    fun listingsOf(entry: MarketEntry): List<MarketEntry> {
        val snapshot = if (entry.source.kind == Source.Kind.BUILT_IN) null
            else sources.cached().firstOrNull { com.mccal.folio.market.sameSource(it.source.url, entry.source.url) }?.snapshot
        val listed = if (entry.source.kind == Source.Kind.BUILT_IN) index()?.packages.orEmpty() else snapshot?.index?.packages.orEmpty()
        val folioList = source.revocations()
        return listed.filter { it.id == entry.id }.map { listing ->
            entry.copy(
                entry = listing,
                revokedReason = snapshot?.revokedReason(listing) ?: folioList?.reasonFor(listing.id, listing.version),
                incompatibleReason = folioVersion?.let { (snapshot?.revocation ?: folioList)?.incompatibleReason(listing.id, listing.version, it) },
                notApproved = !MarketApprovedDevelopers.listed(developers, listing),
                installedCopy = null,
            )
        }
    }

    /** Whether [listing] can't be got here now: pulled, known broken, unapproved, unreadable, not downloadable, or refused by the phone. */
    private fun stoppedFor(listing: MarketEntry): Boolean {
        val manifest = listing.entry.manifest ?: return true
        return listing.unavailable || listing.entry.needs.isNotEmpty() || !listing.entry.installable ||
            com.mccal.folio.market.PackageCompatibility.verdict(listingCompatibility(manifest)).stopsGet
    }

    /**
     * The package page's Versions list for [entry] ([PackageVersions.rows]), each row with the listing "Go back" would
     * install. A built-in listing holds one version, so it never has more than one row.
     */
    fun versionRows(entry: MarketEntry, installed: InstalledPackage?): List<Pair<PackageVersions.Row, MarketEntry>> {
        val listings = listingsOf(entry)
        val rows = PackageVersions.rows(listings.map { PackageVersions.Listed(it.entry.version, !stoppedFor(it)) }, installed?.version, prefs.betasFor(entry.id))
        return rows.mapNotNull { row -> listings.firstOrNull { it.entry.version == row.version }?.let { row to it } }
    }

    /**
     * Goes back to the older listing [entry] of an installed package: the download, checks and install of any Get (the
     * same refusals first), the person's settings kept, and the Undo an update has. The version that was replaced is
     * not offered, or installed by itself, again until a newer one exists.
     */
    suspend fun goBack(entry: MarketEntry): InstallResult {
        val from = store.find(entry.id)
        val stop = when {
            from == null || entry.entry.version >= from.version || entry.source.kind == Source.Kind.BUILT_IN ->
                InstallResult.Failed(InstallResult.Reason.CONFLICT, appContext.getString(R.string.market_cannot_go_back, entry.name))
            entry.revokedReason != null -> InstallResult.Failed(InstallResult.Reason.REVOKED,
                appContext.getString(R.string.text_1_s_was_pulled_by_its_source_2_s, entry.name, entry.revokedReason))
            entry.incompatibleReason != null -> incompatible(entry.name, entry.incompatibleReason)
            entry.notApproved -> notApproved(entry.name)
            else -> null
        }
        if (stop != null) return stop
        val result = sources.download(
            entry.entry, entry.source, installer,
            onProgress = { bytes, total -> MarketWork.downloaded(bytes, total) },
            onApplying = { MarketWork.applying() },
            goingBack = true,
        )
        if (result is InstallResult.Installed) {
            val left = result.replaced?.version ?: from!!.version
            prefs.setWentBackFrom(entry.id, left)
            // The same note as an undone automatic update, so nothing installs it by itself either.
            prefs.skippedUpdates = prefs.skippedUpdates + "${entry.id}@$left"
        }
        return result
    }

    /**
     * The page [pageEntry] names, read as words and pictures only: Folio's own bundled page, or the source's, from its
     * cache or the network. Null when it names none or can't be read. Off the main thread.
     */
    suspend fun pageOf(source: Source, pageEntry: IndexPackage): com.mccal.folio.market.Depiction? = withContext(io) {
        val path = pageEntry.manifest?.depiction ?: return@withContext null
        if (source.kind == Source.Kind.BUILT_IN) depictionOf(pageEntry.id)
        else sources.fetch(source, path, com.mccal.folio.market.Depiction.MAX_CHARS) { _, _ -> }
            ?.decodeToString()
            ?.let { (com.mccal.folio.market.Depiction.parse(it) as? com.mccal.folio.market.ParseResult.Ok)?.value }
    }

    /** Whether [entry] is an update to [installed] the person can put on ([isUpdate]): the Updates list and the notice both ask this. */
    fun isUpdate(entry: MarketEntry, installed: InstalledPackage?): Boolean = isUpdate(entry, updateOffer(entry, installed))

    /** The updates on offer ([offeredUpdates]): the Updates list, Update All and the notice, less the ignored packages. */
    fun offeredUpdates(entries: List<MarketEntry>, installed: Map<String, InstalledPackage>): List<MarketEntry> =
        offeredUpdates(entries, installed, prefs.heldUpdates, index()?.packages.orEmpty().map { it.id }.toSet()) { updateOffer(it, installed[it.id]) }

    /** How a batch ended, in words ready for the banner. */
    sealed interface BatchEnd {
        /** Everything went on. [undo] takes all of it back. */
        data class Done(val count: Int, val undo: com.mccal.folio.market.PackageBatch.Outcome.Finished) : BatchEnd

        /** Nothing changed, or what had changed was put back. */
        data class NotDone(val message: String) : BatchEnd
    }

    /**
     * Puts a plan on as one change: every download is fetched and checked first, then removals and installs are
     * applied in order. One failure anywhere and nothing stays changed. [onConsole] gets the console after every line,
     * each one a step this really took; [keepsQueue] adds the line saying a queue that didn't go on is still there.
     */
    suspend fun runPlan(
        plan: com.mccal.folio.market.DependencyPlan.Ready,
        keepsQueue: Boolean = false,
        onConsole: (MarketConsole) -> Unit,
    ): BatchEnd = withContext(io) {
        val res = appContext.resources
        val byKey = known.associateBy { it.listingKey }
        val total = plan.steps.size + plan.removing.size
        var console = MarketConsole.start(res.getQuantityString(R.plurals.market_console_making_n, total, total))
        fun put(next: MarketConsole) { console = next; onConsole(next) }
        put(console)
        fun nothingChanged(why: String, title: Int = R.string.market_console_nothing_changed) {
            var c = console.stopped(appContext.getString(title), why)
            if (keepsQueue) c = c.line(appContext.getString(R.string.market_console_queue_kept))
            put(c)
        }

        val staged = mutableListOf<com.mccal.folio.market.PackageInstaller.Staged>()
        val downloads = plan.steps.size
        for ((i, step) in plan.steps.withIndex()) {
            val half = i.toFloat() / downloads / 2f
            val entry = byKey[step.listing.key]
            // Folio's own packages are read from inside the app, so the log doesn't claim a download that never happens.
            val words = if (entry?.source?.kind == Source.Kind.BUILT_IN) R.string.market_console_reading else R.string.market_batch_downloading
            put(console.step(MarketConsole.Stage.DOWNLOAD, appContext.getString(words, i + 1, downloads, step.name), half))
            val result = if (entry == null) null else stage(entry) {
                put(console.copy(stage = console.forward(MarketConsole.Stage.CHECK)).line(appContext.getString(R.string.market_console_checking, step.name)))
            }
            when (result) {
                is com.mccal.folio.market.PackageInstaller.StageResult.Ok -> {
                    staged += result.staged
                    put(checkedLines(console, entry!!))
                }
                else -> {
                    val why = reasonOf((result as? com.mccal.folio.market.PackageInstaller.StageResult.Stop)?.result)
                    val said = appContext.getString(R.string.market_batch_not_staged, step.name, why)
                    put(console.line(MarketText.standalone(why), MarketConsole.Kind.ERROR))
                    nothingChanged(said)
                    return@withContext BatchEnd.NotDone(said)
                }
            }
        }
        if (staged.isNotEmpty()) {
            put(console.line(res.getQuantityString(R.plurals.market_console_all_checked, staged.size, staged.size), MarketConsole.Kind.OK))
        }

        val steps = plan.removing.map { com.mccal.folio.market.PackageBatch.Step.Remove(it.id, it.name) } +
            staged.map { com.mccal.folio.market.PackageBatch.Step.Install(it) }
        val outcome = com.mccal.folio.market.PackageBatch(installer).run(steps) { event -> put(logged(console, event)) }
        if (plan.removing.isNotEmpty()) forgetRemovedHolds()
        // A finished batch offers Undo, and putting a removed wallpaper back needs its picture: keep those until the
        // Undo is used or gone ([releaseKeptArt]). A batch that was put back has nothing to keep.
        artKept = if (outcome is com.mccal.folio.market.PackageBatch.Outcome.Finished) plan.removing.map { it.id }.toSet() else emptySet()
        pruneArt()
        when (outcome) {
            is com.mccal.folio.market.PackageBatch.Outcome.Finished -> {
                outcome.installed.forEach { Diagnostics.marketGot(it.installed.id, it) }
                plan.removing.forEach { Diagnostics.marketRemoved(it.id, true) }
                put(
                    console.finished(res.getQuantityString(R.plurals.market_n_changes_made, steps.size, steps.size))
                        .line(res.getQuantityString(R.plurals.market_console_saved_undo_all, steps.size, steps.size), MarketConsole.Kind.OK),
                )
                BatchEnd.Done(steps.size, outcome)
            }
            is com.mccal.folio.market.PackageBatch.Outcome.RolledBack -> {
                Diagnostics.event("Market: a batch stopped at ${outcome.failed} and was put back (${outcome.notBack.size} not back)")
                // Only a rollback that put everything back may say nothing changed; one that couldn't says so.
                val allBack = outcome.notBack.isEmpty()
                val message = if (allBack) {
                    appContext.getString(R.string.market_batch_rolled_back, outcome.failed, reasonOf(outcome.why))
                } else {
                    appContext.getString(R.string.market_batch_partly_back, outcome.failed, reasonOf(outcome.why)) + " " + notBack(outcome.notBack)
                }
                if (allBack) put(console.line(appContext.getString(R.string.market_console_home_as_it_was), MarketConsole.Kind.OK))
                nothingChanged(message, stoppedTitle(outcome.notBack))
                BatchEnd.NotDone(message)
            }
        }
    }

    /** What the checks on a staged download found, one line each, only for checks the source gave Folio to make. */
    private fun checkedLines(console: MarketConsole, entry: MarketEntry): MarketConsole {
        if (entry.source.kind == Source.Kind.BUILT_IN) return console.line(appContext.getString(R.string.market_console_built_in), MarketConsole.Kind.OK)
        var c = console
        val listed = entry.entry
        if (listed.size != null) c = c.line(appContext.getString(R.string.market_console_size_matches), MarketConsole.Kind.OK)
        if (listed.sha256 != null) c = c.line(appContext.getString(R.string.market_console_checksum_matches), MarketConsole.Kind.OK)
        if (listed.sha256 != null && listed.signedBy != null) c = c.line(appContext.getString(R.string.market_console_signature_checks_out), MarketConsole.Kind.OK)
        return c
    }

    /** One batch event as the console shows it. The installer's own words go in as they are. */
    private fun logged(console: MarketConsole, event: com.mccal.folio.market.PackageBatch.Event): MarketConsole = when (event) {
        is com.mccal.folio.market.PackageBatch.Event.Starting ->
            console.step(
                MarketConsole.Stage.APPLY,
                appContext.getString(R.string.market_batch_applying, event.index, event.total, event.name),
                .5f + (event.index - 1).toFloat() / event.total / 2f,
            )
        is com.mccal.folio.market.PackageBatch.Event.Applied -> when (val done = event.done) {
            is com.mccal.folio.market.PackageBatch.Done.Installed -> {
                val replaced = done.result.replaced
                var c = console.line(
                    if (replaced != null) appContext.getString(R.string.market_console_updated_from, replaced.version.toString())
                    else appContext.getString(R.string.market_console_installed),
                    MarketConsole.Kind.OK,
                )
                done.result.notes.forEach { c = c.line(it, MarketConsole.Kind.WARN) }
                c
            }
            is com.mccal.folio.market.PackageBatch.Done.Removed -> console.line(appContext.getString(R.string.market_console_removed), MarketConsole.Kind.OK)
        }
        is com.mccal.folio.market.PackageBatch.Event.Stopped -> console.line(MarketText.standalone(reasonOf(event.why)), MarketConsole.Kind.ERROR)
        com.mccal.folio.market.PackageBatch.Event.PuttingBack -> console.line(appContext.getString(R.string.market_console_putting_back))
        is com.mccal.folio.market.PackageBatch.Event.PutBack -> {
            val done = event.done
            when {
                !event.back -> console.line(appContext.getString(R.string.market_console_not_back, done.name), MarketConsole.Kind.ERROR)
                done is com.mccal.folio.market.PackageBatch.Done.Removed -> console.line(appContext.getString(R.string.market_console_back_again, done.name))
                done is com.mccal.folio.market.PackageBatch.Done.Installed && done.result.replaced != null ->
                    console.line(appContext.getString(R.string.market_console_back_to_version, done.name, done.result.replaced!!.version.toString()))
                else -> console.line(appContext.getString(R.string.market_console_off_again, done.name))
            }
        }
    }

    /** Takes a whole batch back, newest first. Null when all of it came back; otherwise what to say about the rest. */
    suspend fun undoBatch(done: com.mccal.folio.market.PackageBatch.Outcome.Finished): String? = withContext(io) {
        val left = com.mccal.folio.market.PackageBatch(installer).undo(done)
        Diagnostics.event("Market: a batch was undone (${left.size} not back)")
        artKept = emptySet()
        pruneArt()
        left.takeIf { it.isNotEmpty() }?.let(::notBack)
    }

    private fun notBack(names: List<String>) = appContext.getString(R.string.market_batch_not_back, names.joinToString())

    private fun reasonOf(result: InstallResult?): String = when (result) {
        is InstallResult.Failed -> failureReason(appContext, result)
        is InstallResult.NeedsNewerFolio -> appContext.getString(R.string.needs_a_newer_folio)
        is InstallResult.NeedsHost -> appContext.getString(R.string.market_needs_a_tweak, result.tweaks.joinToString())
        is InstallResult.Installed, null -> appContext.getString(R.string.market_download_failed)
    }

    /**
     * Downloads and checks one listing without applying it: the same refusals [get] makes, then size, checksum,
     * author and archive. Folio's own packages need no download.
     */
    private suspend fun stage(entry: MarketEntry, onChecking: () -> Unit = {}): com.mccal.folio.market.PackageInstaller.StageResult {
        val stop = { result: InstallResult -> com.mccal.folio.market.PackageInstaller.StageResult.Stop(result) }
        entry.revokedReason?.let { return stop(InstallResult.Failed(InstallResult.Reason.REVOKED, it)) }
        entry.incompatibleReason?.let { return stop(incompatible(entry.name, it)) }
        if (entry.notApproved) return stop(notApproved(entry.name))
        if (entry.clash == MarketEntry.Impostor.BUILT_IN) {
            return stop(InstallResult.Failed(InstallResult.Reason.MISMATCH, appContext.getString(R.string.text_1_s_offers_this_under_a_name, entry.source.label)))
        }
        if (entry.source.kind == Source.Kind.BUILT_IN) {
            val files = source.filesFor(entry.id) ?: return stop(InstallResult.Failed(InstallResult.Reason.ARCHIVE, appContext.getString(R.string.folio_couldn_t_find_that_package)))
            onChecking()
            return installer.stageBuiltIn(files)
        }
        if (sources.isStale(entry.source)) return stop(InstallResult.Failed(InstallResult.Reason.ARCHIVE, appContext.getString(R.string.market_list_too_old)))
        val bytes = sources.fetchPackage(entry.entry, entry.source) ?: return stop(InstallResult.Failed(InstallResult.Reason.ARCHIVE, appContext.getString(R.string.market_download_failed)))
        onChecking()
        return installer.stage(bytes, expected = entry.entry, origin = InstalledPackage.Origin.FOLIO_SOURCE, sourceUrl = entry.source.url)
    }
}

/** The Market's settings, for screens that only need those (Settings › Market) rather than the whole session. */
internal fun rememberedMarketPrefs(context: Context): MarketPrefs =
    MarketPrefs(FileStore(File(context.applicationContext.filesDir, "market")))

/** Where `folio-pkg serve` plus `adb reverse tcp:8787 tcp:8787` puts a source being written. */
internal const val DEFAULT_LOCAL_SOURCE = "http://localhost:8787/"

/**
 * The supporter source: Keyd's repository publishes its own releases and, beside them, a signed Folio source that
 * lists Keyd as an `externalApp` package.
 *
 * Redeeming a code adds it, so a supporter doesn't have to be handed an address to paste. That only works safely
 * because [SUPPORTER_SOURCE_KEY] ships in the app: adding a source normally shows its key fingerprint and waits
 * for the user, which is what stops someone impersonating a source (T4), and a source that arrives on its own has
 * nobody to ask. With the key already known there is nothing to confirm, and a host answering with a different
 * key fails the signature like any other.
 *
 * An empty key would mean the source is never added - the same rule as `BetaKeys.SUPPORTER` - and it stayed empty
 * until the real key existed, because a placeholder would let anyone publish as Folio's supporter source.
 */
internal const val SUPPORTER_SOURCE = "https://mccal-codes.github.io/folio-keyd/"

// The source's public key (2026-09-21). The private half signs the source in folio-keyd's publishing workflow and
// is nowhere else in any repository.
internal const val SUPPORTER_SOURCE_KEY =
    "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEOn02K6Fhi4Gto1Kb/q7I/iBZd4C0jqD/Y9yI9TyvRXBUy0qx3PqntQIUcFbw2bicxQOgdCLGS1rPevg+ninbOA=="

/**
 * Folio's own tweaks source, Folio Community Tweaks (McCal-Codes/folio-tweaks): the tweaks Folio also ships built in,
 * published and signed on their own so they can be updated between Folio releases.
 *
 * A copy of a built-in package from here is that package's update rather than a claim on its name ([mergeEntries]),
 * but only when the source was trusted with [FIRST_PARTY_SOURCE_KEY]: the same address under another key, or the
 * same id from any other source, is still an impostor. The key ships in the app for that reason, as
 * [SUPPORTER_SOURCE_KEY] does, so a new key for this source needs a Folio release.
 *
 * Added for everyone once, when the Market is open ([MarketAccess.offerFirstPartySource], owner decision D2, 4 Dec
 * 2026), so the tweaks Folio ships built in get their updates between releases without anyone pasting an address.
 */
internal const val FIRST_PARTY_SOURCE = "https://mccal-codes.github.io/folio-tweaks/"

// The source's public key, key id 7028F4F54A35A055, as published at FIRST_PARTY_SOURCE + "key.pub" and checked
// against its signed entry.json on 12 Oct 2026. The private half signs the source in folio-tweaks' publishing
// workflow (the FOLIO_SOURCE_KEY secret) and is nowhere in any repository.
internal const val FIRST_PARTY_SOURCE_KEY =
    "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAETzFnQluMpyJhOofDTJKap1ReL56EalQ32gPmRq32wNW+TnwKMZ7RKgLAoet4j9TY6ie/2W6626K+bCv9VQVjJQ=="

/**
 * Whether [url], trusted with [pinned], is [FIRST_PARTY_SOURCE]: that address, however it was typed, with that key, and
 * the copy Folio holds was signed with it too ([signedWith], the key id of the entry that was accepted with it). The
 * pinned key alone isn't enough: re-pinning changes which key future refreshes need, not who signed what is cached.
 */
internal fun isFirstParty(url: String, pinned: SourceKey?, signedWith: String?): Boolean {
    val key = SourceKey.parse(FIRST_PARTY_SOURCE_KEY) ?: return false
    return pinned == key && signedWith == key.keyId &&
        normalizeSourceUrl(url).equals(FIRST_PARTY_SOURCE, ignoreCase = true)
}

/**
 * Whether this phone sees the Market: Folio Dev or a supporter's code. Everything the Market hands out is also in
 * Settings, so a stable-release user isn't missing a feature — only the store that lists them.
 */
internal object MarketAccess {
    /**
     * A supporter's code opens the Market through the same scope that opens every other early feature, and through
     * the same beta switch: one code, one page to redeem it on, one switch to step back off the betas.
     *
     * Beta Updates on its own no longer opens it. That switch is about which builds you get, and the store is what
     * a supporter gets for supporting.
     */
    fun isOpen(context: Context): Boolean = FeatureGate.MARKET.isOpen(context)

    /**
     * Adds the supporter source, once, when a code is redeemed. Nothing happens without a key built in, and
     * nothing happens twice: a source already in the list is left exactly as it is, name and all.
     *
     * The reading happens in the background and its failure doesn't matter here - the source is in the list
     * either way, and the store refreshes it the next time it's opened.
     */
    fun addSupporterSource(context: Context): Boolean {
        val key = SourceKey.parse(SUPPORTER_SOURCE_KEY) ?: return false
        val app = context.applicationContext
        MarketWork.background {
            val session = MarketSession(app, ReadOnlyMarketLauncher)
            if (!session.sources.has(SUPPORTER_SOURCE)) {
                session.sources.trust(SUPPORTER_SOURCE, key, Source.Kind.SUPPORTER)
            }
        }
        return true
    }

    /**
     * Offers Keyd's source to someone with the Market open and no code, once, so the keyboard is listed for the public
     * as well as for supporters. The key is the one that ships in the app, so nothing needs confirming and a host
     * answering with another key fails the signature as it would for a supporter.
     *
     * It is a one-time offer: [MarketPrefs.keydSourceOffered] is set whether or not the source was added here, so a
     * person who forgets it from Sources does not see it come back. A source already in the list, a supporter's
     * included, is left exactly as it is.
     *
     * Returns true when it added the source. Needs the network only to read the list afterwards, and the source is in
     * the list either way.
     */
    suspend fun offerKeydSource(sources: MarketSources, prefs: MarketPrefs): Boolean {
        if (prefs.keydSourceOffered) return false
        val key = SourceKey.parse(SUPPORTER_SOURCE_KEY) ?: return false
        val added = !sources.has(SUPPORTER_SOURCE)
        if (added) sources.trust(SUPPORTER_SOURCE, key, Source.Kind.RECOMMENDED)
        prefs.keydSourceOffered = true
        return added
    }

    /**
     * Adds Folio's own tweaks source ([FIRST_PARTY_SOURCE]) for everyone with the Market open, once (owner decision D2).
     * It is pinned to [FIRST_PARTY_SOURCE_KEY], which ships in the app, so there is no fingerprint to confirm, and a host
     * answering with another key fails the signature: nothing from it is listed, and it can never stand in for a
     * built-in package ([isFirstParty]).
     *
     * The same one-time rule as [offerKeydSource]: [MarketPrefs.firstPartySourceOffered] is set whether or not it was
     * added here, so a person who removes it from Sources does not see it come back, and a copy they added themselves is
     * left exactly as it is. With no network it still goes into the list and the bundled tweaks keep working; the list
     * is read the next time the Market refreshes.
     *
     * Returns true when it added the source.
     */
    suspend fun offerFirstPartySource(sources: MarketSources, prefs: MarketPrefs): Boolean {
        if (prefs.firstPartySourceOffered) return false
        val key = SourceKey.parse(FIRST_PARTY_SOURCE_KEY) ?: return false
        val added = !sources.has(FIRST_PARTY_SOURCE)
        if (added) sources.trust(FIRST_PARTY_SOURCE, key, Source.Kind.RECOMMENDED)
        prefs.firstPartySourceOffered = true
        return added
    }

    /** The sources Folio adds for everyone with the Market open, each once: Keyd's and Folio's own tweaks. */
    suspend fun offerDefaultSources(sources: MarketSources, prefs: MarketPrefs) {
        offerKeydSource(sources, prefs)
        offerFirstPartySource(sources, prefs)
    }

    /**
     * Removing the code removes the source with it, when the code is what added it. What it listed and installed
     * stays; only the list goes. Once the Market is open to everyone the source is Keyd's for all of them, and a
     * supporter who steps back keeps it like anyone else; the one that went in by [offerKeydSource] never goes.
     */
    fun forgetSupporterSource(context: Context) {
        if (SUPPORTER_SOURCE_KEY.isEmpty() || MarketFeature.RELEASED) return
        val app = context.applicationContext
        MarketWork.background {
            val sources = MarketSession(app, ReadOnlyMarketLauncher).sources
            if (sources.cached().none { it.source.url == normalizeSourceUrl(SUPPORTER_SOURCE) && it.source.kind == Source.Kind.RECOMMENDED }) {
                sources.forget(SUPPORTER_SOURCE)
            }
        }
    }
}

/** Adding or forgetting a source changes no setting and applies no package, and with this it can't. */
private object ReadOnlyMarketLauncher : MarketLauncher {
    override val state = LauncherState()
    override fun installTweak(feature: TweakFeature) = Unit
    override fun removeTweak(feature: TweakFeature) = Unit
    override fun setFeatureScope(id: String, screen: FolioScreen, value: ScopeValue) = Unit
    override fun applyTheme(theme: FolioTheme) = Unit

    // Not silently ignored like the rest: applying is supposed to return what it replaced, and a snapshot invented
    // by a launcher that changed nothing would tell Undo to put back something that was never taken away.
    override fun applyArtBackground(art: Artwork, bytes: ByteArray, sha256: String): String =
        error("this launcher only adds and forgets sources")

    override fun restoreArtBackground(artId: String, snapshot: String) = Unit
}
