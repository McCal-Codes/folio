package com.mccal.folio.market

import org.json.JSONArray
import org.json.JSONObject

/**
 * What the launcher lets a package change. `:market` never touches the Home screen itself, so Folio Lite can reuse the
 * store later with a different host.
 */
interface PackageHost {
    /** What this build of Folio can do. A package needing anything else is never applied. */
    val capabilities: Set<Capability>

    /**
     * Applies [change] and returns a snapshot of what it replaced, which Folio keeps until the user dismisses Undo.
     * Throwing means nothing was applied.
     */
    fun apply(change: PackageChange): String

    /** Puts back what [apply] replaced. Called for Undo, for Remove, and when a later step of an install fails. */
    fun restore(change: PackageChange, snapshot: String)

    /**
     * Whether an update can move [old] to [new] in place ([updateInPlace]). False, the default, means the installer
     * takes [old] off and applies [new], which puts each setting back as it was before the package and then sets it
     * again: anything the person chose in between is lost.
     */
    fun canUpdateInPlace(old: PackageChange, new: PackageChange): Boolean = false

    /**
     * Moves Home from [old], applied over [snapshot], to [new], keeping what the person changed since: whatever the two
     * versions set the same is left as it is now. Returns the snapshot [new] keeps, which still describes Home before
     * the package, so Remove puts back what it would have before the update. Only called when [canUpdateInPlace] said
     * yes; the installer also calls it the other way round for Undo and to put an update back that stopped part way.
     */
    fun updateInPlace(old: PackageChange, snapshot: String, new: PackageChange): String =
        error("this host can't update a change in place")

    /**
     * The snapshot for [change] when it is already on Home without a package having put it there, such as a tweak turned on in
     * Settings' Tweak Library: what Remove puts back. Null when it isn't on, or for a change that only a package makes.
     */
    fun alreadyOn(change: PackageChange): String? = null

    /** Whether [snapshot] came from [alreadyOn]: the package was only written down, and Home had its change without it. */
    fun wasAlreadyOn(snapshot: String): Boolean = false

    /**
     * Whether the tweak [id] is on this phone, however it got there: from the Market or from Settings' Tweak Library,
     * which records no package. An add-on ([PackageKind.hostTweak]) is only installed where its host is. False unless
     * a host says otherwise, so a host that forgets to answer refuses add-ons rather than installing them bare.
     */
    fun hasTweak(id: String): Boolean = false

    /**
     * What [change] would replace, read without applying it: the same text [apply] would return. The installer writes it
     * down before the change, so a process killed between the change taking effect and the installer noting its snapshot
     * can still be put back. Null when it can't be read ahead of time, which leaves that one change as it was.
     */
    fun snapshotBefore(change: PackageChange): String? = null

    /**
     * What the person has made of [change] since it went on, read just before a removal that Undo can take back: the
     * settings they changed, or that its page effect is the one they chose. Taking the package off clears those, and
     * putting it on again only gives the package's own, so [rechoose] hands this back. Null when there is nothing to keep.
     */
    fun choiceBefore(change: PackageChange): String? = null

    /** Gives back what [choiceBefore] read, once the change is on again. */
    fun rechoose(change: PackageChange, choice: String) = Unit

    /**
     * Taking [change] off while [others], changes of packages that stay on, each with the snapshot it keeps, still set
     * some of the same things: two sources can each offer StandBy 2. What an other still sets is left as it is, so the
     * result's [Shared.snapshot] is [snapshot] without it. Where [change] went on first, its record of what was there
     * before either package is handed to the other ([Shared.others], in the same order), so the last one taken off puts
     * that back. Null, the default, when nothing is shared: [change] comes off from [snapshot] as always.
     */
    fun leaveShared(change: PackageChange, snapshot: String, others: List<Pair<PackageChange, String>>): Shared? = null

    /** What [leaveShared] decided: the snapshot to take the change off from, and every other's snapshot. */
    data class Shared(val snapshot: String, val others: List<String>)
}

/** A package Folio has installed, and what it replaced. */
data class InstalledPackage(
    val id: String,
    val version: DebVersion,
    val name: String,
    val origin: Origin,
    val sourceUrl: String?,
    val installedAt: Long,
    /** What each change replaced, in the order it was applied, so Undo and Remove can walk back. */
    val snapshots: List<String>,
    val enabled: Boolean = true,
    /** Why Safe Mode turned this package off, when it did. */
    val disabledReason: String? = null,
    /**
     * What turned it off, so the store can say so: a crash can be tried again, a pulled version can't. Null for a
     * record from before this was kept, or one turned off for another reason; those read as before.
     */
    val offCause: OffCause? = null,
) {
    enum class OffCause(val id: String) {
        CRASH("crash"), PULLED("pulled"),

        /**
         * Restored from a backup with no manifest Folio could check it against: it stays off, with its settings, until
         * one is found ([PackageInstaller.enable] with it) or it is installed again. An older Folio reads it as no cause.
         */
        UNCHECKED("unchecked"),

        /** Not from an approved developer ([ApprovedDevelopers]): a backup put it back on a release Folio. Try Again can't help. */
        UNAPPROVED("unapproved");

        companion object {
            fun from(id: String) = entries.firstOrNull { it.id == id }
        }
    }

    enum class Origin(val id: String) {
        FOLIO_SOURCE("folio-source"), FILE("file"), PLAY_ICON_PACK("play-icon-pack"), LAUNCHER_IMPORT("launcher-import");

        companion object {
            fun from(id: String) = entries.firstOrNull { it.id == id } ?: FOLIO_SOURCE
        }
    }
}

sealed interface InstallResult {
    /** Applied. [undo] puts everything back, and stays valid until the user dismisses the message. */
    data class Installed(val installed: InstalledPackage, val replaced: InstalledPackage?, val notes: List<String>) : InstallResult

    /** The package is fine but this Folio can't run it. */
    data class NeedsNewerFolio(val missing: List<String>) : InstallResult

    /** An add-on whose host tweak isn't on this phone yet ([PackageKind.hostTweak]). Nothing was applied. */
    data class NeedsHost(val tweaks: List<String>) : InstallResult

    data class Failed(val reason: Reason, val message: String) : InstallResult

    /**
     * [DOWNGRADE]: a newer version of the same package is already on the phone, and nothing goes backwards by itself.
     * [SLOT]: the package declares an exclusive `slot`, which this Folio refuses ([CompatCheck.Slot]).
     * [UNAPPROVED]: no approved developer signed it ([ApprovedDevelopers]), on a release Folio.
     */
    enum class Reason { HASH, SIZE, ARCHIVE, MANIFEST, MISMATCH, CONFLICT, DEPENDS, APPLY, REVOKED, NEEDS_NEWER, AUTHOR, ANDROID, BREAKS, INCOMPATIBLE, DOWNGRADE, SLOT, UNAPPROVED }
}

/**
 * Installs, removes and undoes packages (Phase 3).
 *
 * The order is download, hash, open, read, check, stage, apply, record — and every step happens before anything on the
 * Home screen changes. If applying the third change of a package fails, the first two are put back, so a package is
 * never half applied. The previous version is kept until Undo is dismissed.
 */
class PackageInstaller(
    private val store: InstalledStore,
    private val host: PackageHost,
    private val safeMode: PackageSafeMode = PackageSafeMode(store.keyValue),
    /** Who owns which package id. Signatures are only checked for packages that came from a source. */
    private val authors: AuthorTrust = AuthorTrust(store.keyValue),
    private val clock: () -> Long = { System.currentTimeMillis() / 1000 },
    /** This build's release number, for a package's `minFolio`. Null skips that check, which only a test does. */
    private val folioVersion: FolioVersion? = null,
    /** This phone's Android API level, for `minSdk`/`maxSdk`. Null skips that check, which only a test does. */
    private val androidSdk: Int? = null,
    /** This build as a package ([FolioCore.version]), for a `depends` on Folio. Null meets none. */
    private val folioPackage: DebVersion? = null,
    /**
     * The developers this build installs from ([ApprovedDevelopers]): a release Folio's list. Null installs from any
     * developer, signed or not, which is Folio Dev (and the tests that aren't about this).
     */
    private val developers: ApprovedDevelopers? = null,
) {
    private val journal = ApplyJournal(store)
    private val batchJournal = BatchJournal(store)

    /**
     * The manifests Folio knows for an installed version besides the one kept with it: its own shipped copy, and what
     * the lists it trusts carry for that version. The Market sets this; with none, only the kept manifest is known.
     * Any one of them that Folio refuses ([refusedOnPhone]) keeps the package off.
     */
    @Volatile var knownManifests: (InstalledPackage) -> List<PackageManifest> = { emptyList() }

    /** A batch that was cut short and taken back: what came off or went back on, and what couldn't come back. */
    data class InterruptedBatch(val putBack: List<String>, val notBack: List<String>)

    /** A batch starts ([PackageBatch]). False when it can't be written down, and then it must not go on. */
    internal fun batchBegin(): Boolean {
        batchInFlight = true
        return batchJournal.begin().also { if (!it) batchInFlight = false }
    }

    /** Written before [staged] goes on, with the version it replaces. */
    internal fun batchWillInstall(staged: Staged): Boolean =
        batchJournal.add(BatchJournal.Step.Install(staged.id, staged.name, staged.version.text, store.find(staged.id)))

    /** Written before [id] comes off, with its record and changes. False when there is nothing to write down. */
    internal fun batchWillRemove(id: String): Boolean {
        val record = store.find(id) ?: return false
        val changes = store.changesFor(record.id, record.version) ?: return false
        return batchJournal.add(BatchJournal.Step.Remove(record, changes, store.keptManifestText(id)))
    }

    /** The batch ended in this process, finished or put back: nothing is left to recover. */
    internal fun batchEnd() {
        batchJournal.clear()
        batchInFlight = false
    }

    /** Only [PackageBatch]'s own failure path: the batch stopped without ending, so the journal stays for [recoverInterruptedBatch]. */
    internal fun batchAbandoned() { batchInFlight = false }

    /**
     * Called at start, after [recoverInterrupted]: if the last process died part way through a batch, every step of it
     * that had gone through is taken back, newest first, so the phone is as it was before Confirm. Null when no batch
     * was cut short, or one is running in this process.
     */
    fun recoverInterruptedBatch(): InterruptedBatch? = synchronized(LOCK) {
        if (inFlight || batchInFlight) return null
        val steps = batchJournal.read() ?: return null
        val putBack = mutableListOf<String>()
        val notBack = mutableListOf<String>()
        for (step in steps.reversed()) {
            when (step) {
                is BatchJournal.Step.Install -> {
                    // Went on only if the phone has that version now; a step cut off mid-apply was put back by [recoverInterrupted].
                    val now = store.find(step.id)?.takeIf { it.version.text == step.version && step.replaced?.version?.text != step.version }
                        ?: continue
                    if (runCatching { undo(InstallResult.Installed(now, step.replaced, emptyList())) }.getOrDefault(false)) putBack += now.name else notBack += now.name
                }
                is BatchJournal.Step.Remove -> {
                    if (store.find(step.record.id) != null) continue
                    if (runCatching { restoreRemoved(Removed(step.record, step.changes, manifest = step.manifest)) }.getOrDefault(false)) putBack += step.record.name
                    else notBack += step.record.name
                }
            }
        }
        batchJournal.clear()
        InterruptedBatch(putBack, notBack)
    }

    /** An install that was cut short and put back. */
    data class Interrupted(val id: String, val name: String)

    /**
     * Called at start. If the last process died part way through an install or update (the journal is still there),
     * everything it had applied is put back, newest first, and an update's earlier version is put back on, so Home is
     * what it was and the package list matches it. Does nothing while an install is running in this process, and
     * nothing when the install had in fact finished.
     */
    fun recoverInterrupted(): Interrupted? = synchronized(LOCK) {
        if (inFlight) return null
        val entry = journal.read() ?: return null
        val recorded = store.find(entry.id)
        // Written down and then killed before the journal was cleared: the install finished, nothing to put back.
        val finished = recorded != null && recorded.version.toString() == entry.version && entry.replacedVersion != entry.version
        if (!finished) {
            // The change that was being applied when the process died has no snapshot in the list yet; the one written
            // before it was applied puts it back, newest first like the rest.
            entry.pending?.let { before -> entry.changes.getOrNull(entry.snapshots.size)?.let { runCatching { host.restore(it, before) } } }
            val previous = recorded?.takeIf { it.version.toString() == entry.replacedVersion && entry.replacedEnabled }
            val previousChanges = previous?.let { store.changesFor(it.id, it.version) }
            if (previous != null && previousChanges != null) {
                putBack(previous, previousChanges, entry.changes, entry.snapshots, entry.carried)
            } else {
                takeOff(entry.changes, entry.snapshots)
            }
        }
        journal.clear()
        // Put back, or already finished: either way nothing of this install is left to blame.
        if (finished) safeMode.endChange() else safeMode.abandonChange()
        if (finished) null else Interrupted(entry.id, entry.name)
    }

    /**
     * Reads [bytes] as a package and applies it. [expected] is the index entry it came from, when there was one: its
     * hash, size, id and version all have to match what's inside the file (T1, and the "no bait and switch" rule).
     */
    fun install(
        bytes: ByteArray,
        expected: IndexPackage? = null,
        origin: InstalledPackage.Origin = InstalledPackage.Origin.FOLIO_SOURCE,
        sourceUrl: String? = null,
    ): InstallResult = when (val v = verify(bytes, expected)) {
        is Verified.Stop -> v.result
        is Verified.Ok -> apply(v.pkg, origin, sourceUrl, pinning = v.pinning)
    }

    /**
     * A package that passed every check on its bytes and has not touched Home: one step of a batch, which downloads
     * and checks everything before anything is applied ([PackageBatch]). Only the installer makes one.
     */
    class Staged internal constructor(
        internal val pkg: FolioPackage,
        internal val pinning: Pair<String, String>?,
        internal val origin: InstalledPackage.Origin,
        internal val sourceUrl: String?,
        internal val builtIn: Boolean,
    ) {
        val id: String get() = pkg.id
        val name: String get() = pkg.manifest.name.english
        val version: DebVersion get() = pkg.version
    }

    sealed interface StageResult {
        data class Ok(val staged: Staged) : StageResult
        data class Stop(val result: InstallResult) : StageResult
    }

    /** Every check [install] makes on [bytes], and nothing applied. */
    fun stage(
        bytes: ByteArray,
        expected: IndexPackage?,
        origin: InstalledPackage.Origin = InstalledPackage.Origin.FOLIO_SOURCE,
        sourceUrl: String? = null,
    ): StageResult = when (val v = verify(bytes, expected)) {
        is Verified.Stop -> StageResult.Stop(v.result)
        is Verified.Ok -> StageResult.Ok(Staged(v.pkg, v.pinning, origin, sourceUrl, builtIn = false))
    }

    /** The same for a package that ships inside Folio ([installBuiltIn]). */
    fun stageBuiltIn(files: Map<String, ByteArray>): StageResult = when (val read = readFiles(files)) {
        is ReadResult.Ok -> StageResult.Ok(Staged(read.pkg, null, InstalledPackage.Origin.FOLIO_SOURCE, null, builtIn = true))
        is ReadResult.NeedsNewerFolio -> StageResult.Stop(InstallResult.NeedsNewerFolio(read.missing))
        is ReadResult.Failed -> StageResult.Stop(InstallResult.Failed(read.reason, read.message))
    }

    /** Applies a package [stage] checked, with every check an install makes on the phone as it is now. */
    fun applyStaged(staged: Staged): InstallResult =
        apply(staged.pkg, staged.origin, staged.sourceUrl, builtIn = staged.builtIn, pinning = staged.pinning)

    /** What [removeKeeping] took off: enough to put it back as it was ([restoreRemoved]). */
    class Removed internal constructor(
        val record: InstalledPackage,
        internal val changes: List<PackageChange>,
        /** By position in [changes]: what the person had made of each one ([PackageHost.choiceBefore]). */
        internal val choices: Map<Int, String> = emptyMap(),
        /** The manifest kept at install ([InstalledStore.keepManifest]), so what [enable] refuses still applies once it is back. */
        internal val manifest: String? = null,
    )

    /** [remove], keeping the record and what it changed so a batch's Undo can put it back. Null when nothing was removed. */
    fun removeKeeping(id: String): Removed? {
        val record = store.find(id) ?: return null
        val changes = store.changesFor(record.id, record.version) ?: return null
        // Read while it is still on: a package that is off has nothing of the person's on Home to keep.
        val choices = if (!record.enabled) emptyMap() else changes.withIndex()
            .mapNotNull { (at, change) -> runCatching { host.choiceBefore(change) }.getOrNull()?.let { at to it } }.toMap()
        val manifest = store.keptManifestText(id)
        return if (remove(id)) Removed(record, changes, choices, manifest) else null
    }

    /**
     * Puts a removed package back: its record, and, if it was on, its changes applied again from where Home is now,
     * the way Try Again does. False when it is back in the list but could not go back on; it stays there, turned off,
     * so it can still be removed.
     */
    fun restoreRemoved(removed: Removed): Boolean {
        val record = removed.record
        if (store.find(record.id) != null) return false
        if (!record.enabled) return store.put(record, removed.changes).also { if (it) store.keepManifest(record.id, removed.manifest) }
        if (!store.put(record.copy(enabled = false, snapshots = emptyList(), installedAt = clock()), removed.changes)) return false
        // Back before it goes on, so a version Folio refuses now (a slot) stays off, in the list, with its settings.
        store.keepManifest(record.id, removed.manifest)
        if (!enable(record.id)) return false
        // On again with the package's own settings; now what the person had made of them, so it is back as it was.
        for ((at, choice) in removed.choices) removed.changes.getOrNull(at)?.let { change -> runCatching { host.rechoose(change, choice) } }
        return true
    }

    /** What [verify] found: a package that passed every check on the bytes, or the result to give instead. */
    private sealed interface Verified {
        data class Ok(val pkg: FolioPackage, val pinning: Pair<String, String>?) : Verified
        data class Stop(val result: InstallResult) : Verified
    }

    /** Every check an install makes on the bytes themselves: size, checksum, author, the archive, and that it is the package the source listed. */
    private fun verify(bytes: ByteArray, expected: IndexPackage?): Verified {
        expected?.size?.let { if (bytes.size != it) return Verified.Stop(InstallResult.Failed(InstallResult.Reason.SIZE, "that download isn't the size the source listed")) }
        expected?.sha256?.let {
            if (sha256Hex(bytes) != it) return Verified.Stop(InstallResult.Failed(InstallResult.Reason.HASH, "that download doesn't match the source's checksum"))
        }
        // Who wrote it, which is a different question from who handed it over. Checked here, against the bytes that
        // actually arrived, so a mirror can carry a package but can't alter it or publish under its author's name.
        var pinning: Pair<String, String>? = null
        // The key whose signature was checked against these bytes, for [developers]. Only a signature that verified
        // counts: one an index names but nothing checked (no checksum to check it over) is no signature at all.
        var signer: String? = null
        if (expected?.sha256 != null) {
            when (val author = authors.check(expected.id, expected.version, expected.sha256, expected.signedBy)) {
                is AuthorTrust.Result.FirstTime -> pinning = expected.id to author.keyBase64
                else -> if (!author.installable) {
                    return Verified.Stop(InstallResult.Failed(InstallResult.Reason.AUTHOR, author.message))
                }
            }
            if (expected.signedBy != null) signer = expected.signedBy.keyBase64
        }
        val pkg = when (val read = read(bytes)) {
            is ReadResult.Ok -> read.pkg
            is ReadResult.NeedsNewerFolio -> return Verified.Stop(InstallResult.NeedsNewerFolio(read.missing))
            is ReadResult.Failed -> return Verified.Stop(InstallResult.Failed(read.reason, read.message))
        }
        // A package shared as a file has no index to carry a signature, so it carries its own. The same rules
        // apply: a name that already belongs to another key is refused, whichever way the package arrived.
        if (expected?.signedBy == null) {
            when (val author = authors.checkFiles(pkg.id, pkg.version, pkg.files)) {
                is AuthorTrust.Result.FirstTime -> pinning = pkg.id to author.keyBase64
                else -> if (!author.installable) {
                    return Verified.Stop(InstallResult.Failed(InstallResult.Reason.AUTHOR, author.message))
                }
            }
            // checkFiles verified it, or refused above: a signature.json that doesn't verify never gets this far.
            signer = AuthorSignature.fromFiles(pkg.files)?.keyBase64
        }
        // A release Folio installs only what an approved developer signed. Unsigned work stays in Folio Dev.
        if (developers != null && !developers.approvesKey(signer)) {
            return Verified.Stop(InstallResult.Failed(InstallResult.Reason.UNAPPROVED, ApprovedDevelopers.REFUSAL))
        }
        // What the user was shown comes from the index's copy of the manifest, so the package has to be what that
        // copy said: a mirror could otherwise label a tweak bundle "Appearance only" and have it applied anyway.
        val shown = expected?.manifest
        if (shown != null && (shown.kinds != pkg.manifest.kinds || shown.permissions != pkg.manifest.permissions)) {
            return Verified.Stop(InstallResult.Failed(InstallResult.Reason.MISMATCH, "that package isn't the one the source listed"))
        }
        if (expected != null && (expected.id != pkg.id || expected.version != pkg.version)) {
            return Verified.Stop(InstallResult.Failed(InstallResult.Reason.MISMATCH, "that package isn't the one the source listed"))
        }
        return Verified.Ok(pkg, pinning)
    }

    /** What stops [pkg] from going on this phone, as the result an install gives, or null when nothing does. */
    private fun compatStop(pkg: FolioPackage, builtIn: Boolean): InstallResult? = compatStop(pkg.manifest, pkg.changes, builtIn)

    private fun compatStop(manifest: PackageManifest, changes: List<PackageChange>, builtIn: Boolean): InstallResult? {
        // One answer for the page and for the installer (PackageCompatibility): what stops an install here is what the
        // page would have said before the person tapped Get, in the same order.
        val already = store.installed()
        val context = CompatContext(host.capabilities, folioVersion, already, host::hasTweak, androidSdk = androidSdk, folioPackage = folioPackage)
        // No `else`: a new kind of check that can block must be given its result here, or this stops compiling. One
        // that fell through to `else -> null` would install.
        return when (val stop = (PackageCompatibility.verdict(manifest, context, changes, builtIn) as? CompatVerdict.CannotInstall)?.cause) {
            // Nothing on the phone can change its Android version, so this is said plainly and never offered as a fix.
            is CompatCheck.Android -> InstallResult.Failed(InstallResult.Reason.ANDROID, "that package is made for ${AndroidRelease.range(stop.min, stop.max)}")
            // Folio can't keep one package per slot yet, so it never installs one as if the slot weren't there.
            is CompatCheck.Slot -> InstallResult.Failed(InstallResult.Reason.SLOT, PackageCompatibility.SLOT_REFUSED)
            is CompatCheck.Breaks -> InstallResult.Failed(
                InstallResult.Reason.BREAKS,
                "that package doesn't work with ${stop.broken.joinToString { "${it.name} ${it.version}" }}; update it first",
            )
            is CompatCheck.Kinds -> InstallResult.NeedsNewerFolio(stop.unsupported.map { it.id })
            is CompatCheck.Features -> InstallResult.NeedsNewerFolio(stop.missing.map { it.id })
            // Capabilities catch a package that names something this build hasn't got; `minFolio` catches one that
            // needs a later Folio's behaviour without naming anything. Both mean the same thing to the user.
            is CompatCheck.Release -> InstallResult.NeedsNewerFolio(listOf("Folio ${stop.needs}"))
            // The same for a `depends` on Folio itself: a newer Folio, never "install it first".
            is CompatCheck.FolioNeeds -> InstallResult.NeedsNewerFolio(listOf("Folio " + (FolioCore.floor(stop.missing)?.let(FolioCore::display) ?: "newer")))
            // An add-on without its host would sit on the phone doing nothing, so the host comes first.
            is CompatCheck.Hosts -> InstallResult.NeedsHost(stop.missing)
            is CompatCheck.Replaces -> InstallResult.Failed(InstallResult.Reason.CONFLICT, "that package replaces ${stop.installed?.name}")
            // Dependencies have to be on first. The sheet's "Also installs" ([DependencyPlan]) puts them on in the same
            // batch, ahead of this one ([PackageBatch]); on its own, a package is still refused without them.
            is CompatCheck.Needs -> InstallResult.Failed(InstallResult.Reason.DEPENDS, "that package needs ${stop.missing.joinToString { it.toString() }} first")
            // Notes, never blocks.
            is CompatCheck.Screens, is CompatCheck.FolioRange, null -> null
        }
    }

    /**
     * Updates an installed package's record to a new version that changes exactly the same things, without touching
     * Home: nothing is undone and nothing is applied again, so a setting changed since the install keeps its value. The
     * snapshots are kept as they are, because they still describe what to put back. It is for automatic updates, which
     * must never change a setting; anything else (the changes differ, the package is off, it is not installed) is
     * refused so the caller can leave it for the person to tap.
     */
    fun updateKeepingSettings(
        bytes: ByteArray,
        expected: IndexPackage? = null,
        origin: InstalledPackage.Origin = InstalledPackage.Origin.FOLIO_SOURCE,
        sourceUrl: String? = null,
    ): InstallResult {
        val verified = when (val v = verify(bytes, expected)) {
            is Verified.Stop -> return v.result
            is Verified.Ok -> v
        }
        val pkg = verified.pkg
        val old = store.find(pkg.id)?.takeIf { it.enabled }
            ?: return InstallResult.Failed(InstallResult.Reason.CONFLICT, "that package isn't installed and on, so it can't be updated in place")
        olderThanInstalled(pkg, old)?.let { return it }
        if (store.changesFor(old.id, old.version) != pkg.changes) {
            return InstallResult.Failed(InstallResult.Reason.MISMATCH, "that update changes settings, so it needs the person to apply it")
        }
        compatStop(pkg, builtIn = false)?.let { return it }
        val updated = old.copy(version = pkg.version, name = pkg.manifest.name.english, origin = origin, sourceUrl = sourceUrl, installedAt = clock())
        if (!store.put(updated, changes = pkg.changes)) {
            return InstallResult.Failed(InstallResult.Reason.APPLY, "Folio couldn't save that update, so nothing changed")
        }
        verified.pinning?.let { (id, key) -> authors.remember(id, key) }
        store.keepManifest(pkg.id, pkg.files[PackageArchive.MANIFEST]?.decodeToString())
        return InstallResult.Installed(updated, old, pkg.notes)
    }

    /**
     * Puts back the version an in-place update ([updateKeepingSettings]) replaced. The update never touched Home, so
     * neither does this: the record goes back to [from], whose changes are still stored under its own version. It only
     * works while the installed version is still [to] and on, and the old version's changes are still there; otherwise
     * it says no and nothing changes.
     */
    fun undoUpdateInPlace(id: String, from: DebVersion, to: DebVersion): Boolean {
        val current = store.find(id)?.takeIf { it.enabled && it.version == to } ?: return false
        val changes = store.changesFor(id, from) ?: return false
        val back = current.copy(version = from)
        if (!refusedNow(back)) return store.put(back, changes)
        // A version Folio refuses now (a slot) comes back off, its settings kept, as from any other Undo.
        safeMode.beginChange(id)
        undoChanges(current)
        val put = store.put(back.copy(enabled = false, snapshots = emptyList()), changes)
        safeMode.endChange()
        return put
    }

    /**
     * Goes back to an older version of an installed package, which [install] refuses (never backwards). Everything
     * else is the same path: the size, checksum, author, approval and compatibility checks on the bytes, then the
     * ordinary update, so what the version can move in place keeps the person's settings, and Undo puts the newer
     * version back. Refused, changing nothing, unless the package is installed and these bytes are an older version of it.
     */
    fun goBack(
        bytes: ByteArray,
        expected: IndexPackage?,
        origin: InstalledPackage.Origin = InstalledPackage.Origin.FOLIO_SOURCE,
        sourceUrl: String? = null,
    ): InstallResult {
        val verified = when (val v = verify(bytes, expected)) {
            is Verified.Stop -> return v.result
            is Verified.Ok -> v
        }
        val installed = store.find(verified.pkg.id)
            ?: return InstallResult.Failed(InstallResult.Reason.CONFLICT, "that package isn't installed, so there is no version to go back from")
        if (verified.pkg.version >= installed.version) {
            return InstallResult.Failed(InstallResult.Reason.CONFLICT, "${verified.pkg.version} isn't older than ${installed.version}, so nothing changed")
        }
        return apply(verified.pkg, origin, sourceUrl, pinning = verified.pinning, allowOlder = true)
    }

    private fun apply(
        pkg: FolioPackage,
        origin: InstalledPackage.Origin,
        sourceUrl: String?,
        builtIn: Boolean = false,
        /** Only [goBack]: the version may be older than the installed one. */
        allowOlder: Boolean = false,
        /** The id and author key to remember, once this package is really on. */
        pinning: Pair<String, String>? = null,
    ): InstallResult {
        compatStop(pkg, builtIn)?.let { return it }

        // Applying starts here. Safe Mode watches from now until the marker is cleared, so a crash while a package is
        // being applied turns that package off instead of leaving Home unusable.
        val replaced = store.find(pkg.id)
        // Never backwards. The copy built into Folio can be older than one a source delivered since (Cabinet 1.0.0
        // inside the APK, 1.0.1 from Folio's tweaks source), and no Get, dependency or batch may quietly put the older
        // one over it. Undo and putting a version back go through their own paths, not this one.
        if (!allowOlder) olderThanInstalled(pkg, replaced)?.let { return it }
        // One change to Home at a time in this process, and a flag saying so, so recovering after a killed process
        // can never roll back an install that is still running.
        return synchronized(LOCK) {
            inFlight = true
            try { applyNow(pkg, origin, sourceUrl, pinning, replaced) } finally { inFlight = false }
        }
    }

    /** The refusal for [pkg] when [installed] is a newer version of it, or null when [pkg] is the same or newer. */
    private fun olderThanInstalled(pkg: FolioPackage, installed: InstalledPackage?): InstallResult? =
        if (installed != null && pkg.version < installed.version) {
            InstallResult.Failed(
                InstallResult.Reason.DOWNGRADE,
                "${installed.name} ${installed.version} is already on, which is newer than ${pkg.version}, so nothing changed",
            )
        } else null

    private fun applyNow(
        pkg: FolioPackage,
        origin: InstalledPackage.Origin,
        sourceUrl: String?,
        pinning: Pair<String, String>?,
        replaced: InstalledPackage?,
    ): InstallResult {
        safeMode.beginChange(pkg.id)
        // A version Safe Mode turned off has already had its changes taken off Home, so it is neither undone nor
        // updated in place: the new version goes on from where Home is now.
        val previous = replaced?.takeIf { it.enabled }
        val previousChanges = previous?.let { store.changesFor(it.id, it.version) }
        // What the update can move in place keeps what the person chose since the old version went on.
        val carried = carriedOver(previous, previousChanges, pkg.changes)
        // Nothing is changed that Folio couldn't first write down how to put back: a store that won't take the journal
        // means the install doesn't start.
        if (!journal.begin(pkg.id, pkg.manifest.name.english, pkg.version.toString(), pkg.changes, replaced, carried)) {
            safeMode.abandonChange()
            return InstallResult.Failed(InstallResult.Reason.APPLY, "Folio couldn't write down what it was about to do, so nothing changed")
        }
        val snapshots = mutableListOf<String>()
        var before: String? = null
        try {
            // Everything the update can't move in place comes off first, as it always has.
            previous?.let { undoChanges(it, keep = carried.filterNotNull().toSet()) }
            for ((i, change) in pkg.changes.withIndex()) {
                // Where Home is right now, written before the change: a process killed after the change takes effect
                // but before its snapshot is noted can still put it back.
                before = host.snapshotBefore(change)
                check(journal.pending(snapshots, before)) { "the journal can't be written" }
                val from = carried[i]
                snapshots += if (from != null && previous != null && previousChanges != null) {
                    host.updateInPlace(previousChanges[from], previous.snapshots[from], change)
                } else {
                    host.apply(change)
                }
                // Written after each change, so a process that dies part way knows exactly what to put back.
                check(journal.progress(snapshots)) { "the journal can't be written" }
            }
        } catch (e: Exception) {
            // A change that failed while being moved in place goes back to how it was just before.
            val failed = snapshots.size
            if (carried.getOrNull(failed) != null) before?.let { b -> runCatching { host.restore(pkg.changes[failed], b) } }
            // Put back everything this install had already changed, newest first, and the version it replaced: a
            // failed update leaves the phone exactly as it was, with the old version still working.
            if (previous != null && previousChanges != null) {
                putBack(previous, previousChanges, pkg.changes, snapshots, carried)
            } else {
                takeOff(pkg.changes, snapshots)
            }
            journal.clear()
            safeMode.abandonChange()
            return InstallResult.Failed(InstallResult.Reason.APPLY, "Folio couldn't apply that package, so nothing changed")
        }
        val installed = InstalledPackage(
            id = pkg.id,
            version = pkg.version,
            name = pkg.manifest.name.english,
            origin = origin,
            sourceUrl = sourceUrl,
            installedAt = clock(),
            snapshots = snapshots,
        )
        // Nothing stays applied that Folio couldn't write down. A package on the Home screen and missing from the
        // list is one nobody can remove, so a store that won't write means the whole install is put back.
        if (!store.put(installed, changes = pkg.changes)) {
            // An update puts the version it replaced back on, as a failed apply does, so the record Folio still has
            // for it matches Home.
            if (previous != null && previousChanges != null) {
                putBack(previous, previousChanges, pkg.changes, snapshots, carried)
            } else {
                takeOff(pkg.changes, snapshots)
            }
            journal.clear()
            safeMode.abandonChange()
            return InstallResult.Failed(InstallResult.Reason.APPLY, "Folio couldn't save that package, so nothing changed")
        }
        // Only once the package is really on: a key remembered for an install that failed would own the id anyway.
        pinning?.let { (id, key) -> authors.remember(id, key) }
        store.keepManifest(pkg.id, pkg.files[PackageArchive.MANIFEST]?.decodeToString())
        journal.clear()
        safeMode.endChange()
        return InstallResult.Installed(installed, replaced, pkg.notes)
    }

    /**
     * Installs a package that ships inside Folio, from files rather than a download: the built-in themes and tweaks in
     * `docs/sdk/source`. Everything after opening the archive is the same.
     */
    fun installBuiltIn(files: Map<String, ByteArray>): InstallResult {
        val pkg = when (val read = readFiles(files)) {
            is ReadResult.Ok -> read.pkg
            is ReadResult.NeedsNewerFolio -> return InstallResult.NeedsNewerFolio(read.missing)
            is ReadResult.Failed -> return InstallResult.Failed(read.reason, read.message)
        }
        // A package that ships inside this APK can't need a later Folio than the one it's part of, whatever its
        // manifest says: Folio's own packages name the release they're written for, and the version number is only
        // bumped when that release goes out.
        return apply(pkg, InstalledPackage.Origin.FOLIO_SOURCE, sourceUrl = null, builtIn = true)
    }

    /**
     * Keeps the installed list in step with tweaks turned on and off in Settings, which makes no package record. Without one the
     * Market never offered those tweaks an update. Each package in [builtIn] (files by package id) whose tweaks are all on, and
     * that no installed package already sets, is written down as installed; one written down that way whose tweak is gone again
     * is dropped. Nothing on Home changes. Returns whether the list did, or, with [write] false, whether it would.
     */
    fun followHome(builtIn: Map<String, Map<String, ByteArray>>, write: Boolean = true): Boolean {
        var changed = false
        val claimed = mutableSetOf<TweakId>()
        val records = store.installed()
        for (record in records) {
            val changes = store.changesFor(record.id, record.version).orEmpty()
            if (onlyWrittenDown(record) && changes.any { host.alreadyOn(it) == null }) {
                if (!write) return true
                store.remove(record.id)
                changed = true
            } else claimed += tweaksOf(changes)
        }
        for ((id, files) in builtIn) {
            if (records.any { it.id == id }) continue
            val pkg = (readFiles(files) as? ReadResult.Ok)?.pkg ?: continue
            val tweaks = tweaksOf(pkg.changes)
            if (tweaks.isEmpty() || tweaks.any { it in claimed }) continue
            val snapshots = pkg.changes.map { host.alreadyOn(it) ?: "" }
            if (snapshots.any { it.isEmpty() }) continue
            if (!write) return true
            val record = InstalledPackage(pkg.id, pkg.version, pkg.manifest.name.english, InstalledPackage.Origin.FOLIO_SOURCE, sourceUrl = null,
                installedAt = clock(), snapshots = snapshots)
            if (!store.put(record, changes = pkg.changes)) continue
            store.keepManifest(pkg.id, pkg.files[PackageArchive.MANIFEST]?.decodeToString())
            claimed += tweaks
            changed = true
        }
        return changed
    }

    private fun onlyWrittenDown(record: InstalledPackage) =
        record.enabled && record.snapshots.isNotEmpty() && record.snapshots.all(host::wasAlreadyOn)

    private fun tweaksOf(changes: List<PackageChange>): Set<TweakId> =
        changes.filterIsInstance<PackageChange.Tweaks>().flatMapTo(mutableSetOf()) { change -> change.bundle.tweaks.map { it.id } }

    /**
     * Turns a package off the way Safe Mode does: its changes come off the Home screen, and its record stays so it
     * can be put back with [enable].
     *
     * Taking the changes off is the point. Marking the record and leaving a theme applied turns nothing off — Folio
     * would start, crash on the same thing, and say it had already dealt with it.
     */
    fun disable(id: String, reason: String, cause: InstalledPackage.OffCause? = null): Boolean {
        val installed = store.find(id)?.takeIf { it.enabled } ?: return false
        safeMode.beginChange(id)
        undoChanges(installed)
        store.setEnabled(id, enabled = false, reason = reason, cause = cause)
        safeMode.endChange()
        return true
    }

    /**
     * Puts a package that was turned off back on: Try Again, after Safe Mode.
     *
     * The changes are the ones recorded when it was installed, applied again from where Home is now, so the
     * snapshots are new. If applying fails halfway it goes back off rather than being left half on.
     *
     * With [overHome] false a change that is already on stays as it is now. A restore puts the person's settings back first,
     * and the package's own must not go over them.
     */
    fun enable(id: String, manifest: PackageManifest? = null, manifestText: String? = null, overHome: Boolean = true): Boolean {
        val installed = store.find(id)?.takeIf { !it.enabled } ?: return false
        // Turned off because no approved developer signed it: only a signed copy, installed again, puts it back.
        if (developers != null && installed.offCause == InstalledPackage.OffCause.UNAPPROVED) return false
        val changes = store.changesFor(installed.id, installed.version) ?: return false
        if (!allowedBack(installed, changes, manifest)) return false
        if (!putOn(id, changes, overHome)) return false
        // Checked at last: it keeps what it was checked against, as an install does, so later checks have it.
        if (installed.offCause == InstalledPackage.OffCause.UNCHECKED && manifestText != null) {
            val text = (PackageManifest.parse(manifestText) as? ParseResult.Ok)?.value
            if (text != null && text.id == installed.id && text.version == installed.version) store.keepManifest(id, manifestText)
        }
        return true
    }

    private fun putOn(id: String, changes: List<PackageChange>, overHome: Boolean): Boolean {
        // As at install: an add-on whose host was removed since stays off, rather than going on to do nothing. This is
        // also what keeps one off when a backup is restored onto a phone without its host.
        if (missingHosts(changes).isNotEmpty()) return false
        safeMode.beginChange(id)
        val snapshots = mutableListOf<String>()
        try {
            for (change in changes) snapshots += (if (overHome) null else host.alreadyOn(change)) ?: host.apply(change)
        } catch (e: Exception) {
            changes.take(snapshots.size).zip(snapshots).reversed().forEach { (change, snapshot) ->
                runCatching { host.restore(change, snapshot) }
            }
            safeMode.endChange()
            return false
        }
        store.setEnabled(id, enabled = true, snapshots = snapshots)
        safeMode.endChange()
        return true
    }

    /**
     * [enable] for a record whose shipped version stands in for the older [previous] one a backup held: each change the
     * host can move in place goes from what the older version set to what this one sets, keeping what the person
     * changed since ([PackageHost.updateInPlace], as an update does); the rest are applied as [enable] would. [previous]
     * is only compared against. There is no snapshot from before the package on this phone, so none is passed.
     */
    private fun enableOver(id: String, previous: List<PackageChange>): Boolean {
        val installed = store.find(id)?.takeIf { !it.enabled } ?: return false
        val changes = store.changesFor(installed.id, installed.version) ?: return false
        if (!allowedBack(installed, changes, null)) return false
        if (missingHosts(changes).isNotEmpty()) return false
        safeMode.beginChange(id)
        val taken = mutableSetOf<Int>()
        val snapshots = mutableListOf<String>()
        try {
            for (change in changes) {
                val from = previous.indices.firstOrNull { it !in taken && host.canUpdateInPlace(previous[it], change) }
                snapshots += if (from != null) {
                    taken += from
                    host.updateInPlace(previous[from], "", change)
                } else {
                    host.apply(change)
                }
            }
        } catch (e: Exception) {
            changes.take(snapshots.size).zip(snapshots).reversed().forEach { (change, snapshot) ->
                runCatching { host.restore(change, snapshot) }
            }
            safeMode.endChange()
            return false
        }
        store.setEnabled(id, enabled = true, snapshots = snapshots)
        safeMode.endChange()
        return true
    }

    /**
     * Whether [installed] may go back on: what no install may put on, turning it on may not either. A version that
     * declares a slot stays off, kept. One a backup brought back unchecked ([InstalledPackage.OffCause.UNCHECKED]) goes on
     * only with a [manifest] for exactly that version that passes every check an install makes.
     */
    private fun allowedBack(installed: InstalledPackage, changes: List<PackageChange>, manifest: PackageManifest?): Boolean {
        if (refusedNow(installed)) return false
        if (installed.offCause != InstalledPackage.OffCause.UNCHECKED) return true
        val checked = manifest ?: knownFor(installed)?.firstOrNull() ?: return false
        if (checked.id != installed.id || checked.version != installed.version) return false
        return compatStop(checked, changes, builtIn = false) == null
    }

    /** [knownManifests] for exactly [installed]'s id and version, or null when Folio couldn't read what it knows. */
    private fun knownFor(installed: InstalledPackage): List<PackageManifest>? =
        runCatching { knownManifests(installed) }.getOrNull()
            ?.filter { it.id == installed.id && it.version == installed.version }

    /**
     * Whether Folio could read what it knows about [installed] ([knownManifests]). When it couldn't, nothing turns the
     * package on: it stays off, its settings kept, until Folio can check it.
     */
    fun canCheck(installed: InstalledPackage): Boolean = knownFor(installed) != null

    /** Whether [installed] must stay off: something Folio knows refuses it, or what Folio knows couldn't be read. */
    private fun refusedNow(installed: InstalledPackage): Boolean = !canCheck(installed) || refusedOnPhone(installed).isNotEmpty()

    /**
     * What this Folio refuses about the version of [installed] on the phone ([PackageCompatibility.installedRefusals]),
     * from every manifest it knows for that version: the one kept when it went on, its own shipped copy and the lists
     * it trusts ([knownManifests]). One that says slot is enough. Empty when none refuses it, or none is known.
     */
    fun refusedOnPhone(installed: InstalledPackage): List<CompatCheck> =
        (listOfNotNull(store.manifestOf(installed)) + knownFor(installed).orEmpty()).flatMap(PackageCompatibility::installedRefusals).distinct()

    /** The host tweaks installed package [id] is an add-on to that aren't on this phone ([PackageKind.hostTweak]). */
    fun missingHosts(id: String): List<String> =
        store.find(id)?.let { store.changesFor(it.id, it.version) }?.let(::missingHosts).orEmpty()

    private fun missingHosts(changes: List<PackageChange>): List<String> =
        changes.mapNotNull { it.hostTweak }.distinct().filterNot(host::hasTweak)

    /** Takes a package off, putting back whatever it replaced. */
    fun remove(id: String): Boolean {
        val installed = store.find(id) ?: return false
        safeMode.beginChange(id)
        // One that Safe Mode turned off has already had its changes taken off; undoing them again would restore
        // whatever Home looked like before it, over whatever the user has done since.
        if (installed.enabled) undoChanges(installed)
        store.remove(id)
        safeMode.endChange()
        return true
    }

    /**
     * True when [bytes] is a package whose changes are exactly the ones the installed version applied: an update that
     * touches none of the person's settings (new text, pictures, a version), so it can go in without undoing anything.
     */
    fun changesUnchanged(bytes: ByteArray, installed: InstalledPackage): Boolean {
        val pkg = (read(bytes) as? ReadResult.Ok)?.pkg ?: return false
        return pkg.id == installed.id && store.changesFor(installed.id, installed.version) == pkg.changes
    }

    /** Undo right after an install: remove what went on, and put the previous version back if there was one. */
    fun undo(result: InstallResult.Installed): Boolean {
        val previous = result.replaced
        // The previous version's own changes were recorded when it was installed. Read them before anything is taken
        // off: without them there is nothing to put back, and removing first would leave the user with neither
        // version.
        val changes = previous?.let { store.changesFor(it.id, it.version) }
        if (previous != null && changes == null) return false
        // A version Folio refuses now (a slot) comes back as Undo Remove brings it: in the list, off, its settings kept.
        val refused = previous != null && refusedNow(previous)
        if (previous != null && changes != null && previous.enabled && !refused && undoInPlace(result.installed, previous, changes)) return true
        // Read before the removal drops it: the version that comes back keeps its manifest, and what Folio refuses about it.
        val previousManifest = previous?.let(store::manifestTextFor)
        remove(result.installed.id)
        if (previous == null || changes == null) return true
        safeMode.beginChange(previous.id)
        val snapshots = mutableListOf<String>()
        // A version that was turned off goes back into the list still turned off: putting its changes on would
        // leave the record saying one thing and the Home screen showing another.
        val on = previous.enabled && !refused
        if (on) runCatching { changes.forEach { snapshots += host.apply(it) } }
        store.put(previous.copy(snapshots = snapshots, installedAt = clock(), enabled = on,
            disabledReason = previous.disabledReason.takeIf { !previous.enabled }, offCause = previous.offCause.takeIf { !previous.enabled }), changes)
        store.keepManifest(previous.id, previousManifest)
        safeMode.endChange()
        return true
    }

    /**
     * Undo of an update the way the update went: what can move back in place does, so a setting the person changed
     * since stays theirs, and the rest comes off and goes back on as before. False, changing nothing, when no change
     * of [installed] can move back, or it is no longer the version on the phone.
     */
    private fun undoInPlace(installed: InstalledPackage, previous: InstalledPackage, changes: List<PackageChange>): Boolean {
        val current = store.find(installed.id)?.takeIf { it.enabled && it.version == installed.version } ?: return false
        val currentChanges = store.changesFor(current.id, current.version) ?: return false
        val carried = carriedOver(current, currentChanges, changes)
        if (carried.all { it == null }) return false
        safeMode.beginChange(previous.id)
        undoChanges(current, keep = carried.filterNotNull().toSet())
        val snapshots = mutableListOf<String>()
        runCatching {
            for ((i, change) in changes.withIndex()) {
                val from = carried[i]
                snapshots += if (from != null) host.updateInPlace(currentChanges[from], current.snapshots[from], change) else host.apply(change)
            }
        }
        val previousManifest = store.manifestTextFor(previous)
        store.remove(current.id)
        store.put(previous.copy(snapshots = snapshots, installedAt = clock()), changes)
        store.keepManifest(previous.id, previousManifest)
        safeMode.endChange()
        return true
    }

    /**
     * For each of [next], the index of the change in [previous]'s that it takes over from in place, or null where it
     * doesn't: only for a version that is on, only where Folio kept what that change replaced, and only where the host
     * can move it ([PackageHost.canUpdateInPlace]). Each earlier change is taken over at most once.
     */
    private fun carriedOver(previous: InstalledPackage?, previousChanges: List<PackageChange>?, next: List<PackageChange>): List<Int?> {
        if (previous == null || previousChanges == null) return next.map { null }
        val taken = mutableSetOf<Int>()
        return next.map { change ->
            previousChanges.indices.firstOrNull { k ->
                k !in taken && k < previous.snapshots.size && host.canUpdateInPlace(previousChanges[k], change)
            }?.also { taken += it }
        }
    }

    /** Takes [changes] off Home, newest first, as far as [snapshots] say they went on. */
    private fun takeOff(changes: List<PackageChange>, snapshots: List<String>) {
        changes.take(snapshots.size).zip(snapshots).reversed().forEach { (change, snapshot) ->
            runCatching { host.restore(change, snapshot) }
        }
    }

    /**
     * Puts [old] back on after an update to it stopped part way: in this process when a change failed, or at the next
     * start when the process died. [snapshots] are what the new version's first [newChanges] replaced, as far as it got,
     * and [carried] is [carriedOver] for the update.
     *
     * A change the update had moved in place is moved back the same way, keeping what the person chose; one it was
     * going to move but hadn't is still on as it was. The rest of [old] came off before the update began, so it goes on
     * again, and the record is written back with what each change now replaced.
     */
    private fun putBack(old: InstalledPackage, oldChanges: List<PackageChange>, newChanges: List<PackageChange>, snapshots: List<String>, carried: List<Int?>) {
        val movedBack = mutableMapOf<Int, String>()
        newChanges.take(snapshots.size).zip(snapshots).withIndex().reversed().forEach { (j, applied) ->
            val (change, snapshot) = applied
            val k = carried.getOrNull(j)?.takeIf { it in oldChanges.indices }
            if (k != null) {
                runCatching { host.updateInPlace(change, snapshot, oldChanges[k]) }
                    .onSuccess { movedBack[k] = it }
                    .onFailure { runCatching { host.restore(change, snapshot) } }
            } else {
                runCatching { host.restore(change, snapshot) }
            }
        }
        val stillOn = carried.withIndex().filter { (j, k) -> k != null && j >= snapshots.size }.mapNotNullTo(mutableSetOf()) { it.value }
        val again = mutableListOf<String>()
        for ((k, change) in oldChanges.withIndex()) {
            again += movedBack[k] ?: old.snapshots.getOrNull(k)?.takeIf { k in stillOn }
                ?: runCatching { host.apply(change) }.getOrNull() ?: break
        }
        store.put(old.copy(snapshots = again), oldChanges)
    }

    /** What [restoreBackup] put back. */
    data class Restore(
        /** Packages whose changes are on Home again. */
        val on: List<InstalledPackage>,
        /** Packages that were off when the backup was taken, and are off here too, with their reason kept. */
        val off: List<InstalledPackage>,
        /** Packages this Folio couldn't put back on. They are in the list, turned off, so they can still be removed. */
        val failed: List<InstalledPackage>,
    )

    /**
     * What a restore asks of what Folio already trusts, never of the backup: a backup is a file, and anyone can write
     * one. The launcher answers from the packages Folio ships and the lists its sources signed. Every answer defaults
     * to "nothing known", which only a test relies on.
     */
    interface RestoreChecks {
        /** The package Folio ships under [id], read from its own files, or null when it ships none by that name. */
        fun builtIn(id: String): FolioPackage? = null

        /** The manifests the lists Folio trusts give for [record]'s id and version, for the checks an install makes. */
        fun listed(record: InstalledPackage): List<PackageManifest> = emptyList()

        /** Why [record]'s version was pulled, worded for the person, or null when it wasn't. */
        fun pulled(record: InstalledPackage): String? = null

        /** Whether a list Folio trusts says [record]'s version doesn't work with this Folio (ADR 0013). */
        fun incompatible(record: InstalledPackage): Boolean = false
    }

    /**
     * Puts back the packages a layout backup carried, around the launcher putting its own layout back.
     *
     * A backup records what each package *changed*, never what Home looked like when it changed: its snapshots were
     * taken on the phone it came from and describe nothing here, so nothing is replayed from them. Every package goes
     * in turned off, and the ones that were on when the backup was taken have their recorded changes applied again
     * from where this phone is now - which is what [enable] does for Try Again, and why a package Safe Mode had
     * turned off comes back off, with its changes not applied and its reason kept.
     *
     * A backup is a file, so nothing in it is taken on its word. A record keeps the source it names only when this
     * phone already had that exact package, the same version with the same changes; one that is a package Folio ships,
     * with that package's own changes, is Folio's, and an older version of one is replaced by Folio's own copy,
     * keeping its on or off; anything else is recorded as opened from a file. A name that belongs to an author's key here, or to a package Folio ships, stays off unless it is that package, as an install
     * from a file would be refused. Then every package that was on gets the checks an install makes, as far as
     * [checks] can answer them: pulled, not working with this Folio, its manifest's Android range, conflicts, breaks
     * and dependencies, and what this build can do. One that fails any of them stays off.
     *
     * The order is the point, because a package's changes and the layout being restored are the same launcher:
     *  1. this phone's packages come off first, while the snapshots saying what they replaced still describe it;
     *  2. [putLayoutBack] restores the layout, onto a Home with no package on it;
     *  3. the backup's packages go on over that, so what each one records replacing is what is really underneath.
     *
     * [offReason] is what the user is told about a package this Folio couldn't put back on. Returns null, leaving
     * this phone's own packages alone, when the backup's packages can't be read; [putLayoutBack] runs either way.
     */
    fun restoreBackup(
        text: String,
        offReason: String,
        checks: RestoreChecks = object : RestoreChecks {},
        /**
         * [text] is this phone's own list, taken by [InstalledStore.export] moments before (a restore's Undo), never a
         * file. Its records were this phone's and keep their origin and source, as its own packages do in any restore.
         */
        fromThisPhone: Boolean = false,
        /** What a package with no manifest to check it against is told: it stays off until one is found. */
        uncheckedReason: String = offReason,
        /** What the user is told about a package that comes back off because no approved developer signed it. */
        unapprovedReason: String = ApprovedDevelopers.REFUSAL,
        putLayoutBack: () -> Unit,
    ): Restore? {
        val read = store.readBackup(text)
        if (read == null) {
            putLayoutBack()
            return null
        }
        // Newest first, for the same reason a package undoes its own changes in reverse: each snapshot is the Home
        // screen from before that package, so taking an older one off first would throw away everything stacked on
        // top of it and then put it back.
        // This phone's own packages, kept so a restore that fails after they come off can put them back. Without it
        // the caller said "this phone's were left as they are" about packages that were already gone.
        val mine = store.readBackup(store.export())
        // Settled before anything comes off, while this phone's own records are still what they were.
        val vetted = read.records.map { vet(it, read, if (fromThisPhone) read else mine, checks) }
        // A record Folio's own shipped copy stands in for carries that copy's changes under its version, never the backup's.
        val replacedChanges = vetted.mapNotNull { v -> v.shippedChanges?.let { "${v.record.id}@${v.record.version}" to it } }
        // A backup's own manifest only for what nothing Folio trusts speaks for: one Folio ships or a list it trusts
        // carries always wins, and a backup can't stand in for it (an edited copy without the slot, say).
        val vouched = vetted.filter { v -> v.shipped != null || checks.listed(v.record).isNotEmpty() }
            .mapTo(mutableSetOf()) { "${it.record.id}@${it.record.version}" }
        val backup = InstalledStore.Backup(vetted.map { it.record }, read.changes + replacedChanges, read.manifests.filterKeys { it !in vouched })
        val refused = vetted.filter { !it.trusted }.mapTo(mutableSetOf()) { it.record.id }
        val unapproved = vetted.filter { it.unapproved }.mapTo(mutableSetOf()) { it.record.id }
        val shipped = vetted.mapNotNull { v -> v.shipped?.let { v.record.id to it } }.toMap()
        // What the older version set, for moving to the shipped one the way an update does (keeping what the person
        // changed since). Only compared against, never applied.
        val movedFrom = vetted.mapNotNull { v -> v.olderChanges?.let { v.record.id to it } }.toMap()
        // The manifests this phone kept, read before its packages come off (which drops them). A version that comes back
        // as it was gets its own back, so what Folio refuses about it (a slot) still holds when it goes on again.
        val kept = store.installed().associate { it.id to (it.version to store.keptManifestText(it.id)) }
        fun keepFor(records: List<InstalledPackage>) = records.forEach { r ->
            kept[r.id]?.takeIf { it.first == r.version }?.second?.let { store.keepManifest(r.id, it) }
        }
        // One that was only written down ([followHome]) did nothing to Home, so there is nothing of it to take off.
        store.installed().reversed().forEach { if (onlyWrittenDown(it)) store.remove(it.id) else remove(it.id) }
        putLayoutBack()
        try {
            store.restore(backup)
            keepFor(backup.records)
        } catch (e: Exception) {
            mine?.let { own ->
                runCatching { store.restore(own) }
                runCatching { keepFor(own.records) }
                own.wasOn.forEach { runCatching { enable(it, overHome = false) } }
            }
            throw e
        }
        val wentOn = mutableListOf<InstalledPackage>()
        val failed = mutableListOf<InstalledPackage>()
        // Nothing goes on that no manifest can be checked for: not Folio's, not on a trusted list, not carried by the
        // backup or kept on this phone. It stays off with its settings until one is found or it is installed again, and
        // so does one that was already off, so Try Again can't put it on unchecked later.
        // Not one held as unapproved, though: "needs a check" offers Try Again once a manifest is found, and no manifest
        // makes an unsigned package approved.
        val unchecked = backup.records.filter { r ->
            r.id !in unapproved && shipped[r.id] == null && checks.listed(r).isEmpty() && store.find(r.id)?.let(store::manifestOf) == null
        }.mapTo(mutableSetOf()) { it.id }
        for (r in backup.records.filter { it.id in unchecked && !it.enabled && it.offCause != InstalledPackage.OffCause.PULLED }) {
            store.setEnabled(r.id, enabled = false, reason = r.disabledReason, cause = InstalledPackage.OffCause.UNCHECKED)
        }
        for (id in backup.wasOn) {
            val record = store.find(id) ?: continue
            if (id in unchecked && checks.pulled(record) == null) {
                store.setEnabled(id, enabled = false, reason = uncheckedReason, cause = InstalledPackage.OffCause.UNCHECKED)
                store.find(id)?.let { failed += it }
                continue
            }
            // Pulled says so, as it does for one Folio turns off at start, so Try Again isn't offered for it.
            val pulled = checks.pulled(record)
            if (pulled != null) {
                store.setEnabled(id, enabled = false, reason = pulled, cause = InstalledPackage.OffCause.PULLED)
                store.find(id)?.let { failed += it }
                continue
            }
            val changes = store.changesFor(record.id, record.version)
            val passes = id !in refused && changes != null && !checks.incompatible(record) &&
                installable(record, changes, shipped[id], checks)
            val on = if (!passes) false else movedFrom[id]?.let { enableOver(id, it) } ?: enable(id, overHome = false)
            if (on) {
                store.find(id)?.let { wentOn += it }
            } else if (id in unapproved) {
                store.setEnabled(id, enabled = false, reason = unapprovedReason, cause = InstalledPackage.OffCause.UNAPPROVED)
                store.find(id)?.let { failed += it }
            } else {
                store.setEnabled(id, enabled = false, reason = offReason)
                store.find(id)?.let { failed += it }
            }
        }
        // One the backup had off is held off the same way: what a backup file says about why it was off (a crash,
        // say, which offers Try Again) is the file's word, not this phone's. So is "pulled": it stays only when a list
        // this phone trusts says so.
        for (id in unapproved - backup.wasOn.toSet()) {
            val pulled = store.find(id)?.let(checks::pulled)
            if (pulled != null) {
                store.setEnabled(id, enabled = false, reason = pulled, cause = InstalledPackage.OffCause.PULLED)
            } else {
                store.setEnabled(id, enabled = false, reason = unapprovedReason, cause = InstalledPackage.OffCause.UNAPPROVED)
            }
        }
        val couldNot = failed.mapTo(mutableSetOf()) { it.id }
        return Restore(wentOn, store.installed().filter { !it.enabled && it.id !in couldNot }, failed)
    }

    /** A backup's record with the origin Folio can stand behind, and whether its changes may go on at all. */
    private class Vetted(
        val record: InstalledPackage,
        val trusted: Boolean,
        /** Refused because this build installs only from approved developers, and a backup carries no signature. */
        val unapproved: Boolean = false,
        val shipped: FolioPackage? = null,
        /** The shipped copy's changes, written down, when it stands in for an older version in the backup. */
        val shippedChanges: String? = null,
        /** The older version's changes from the backup, when the shipped copy stands in for it: a reference only. */
        val olderChanges: List<PackageChange>? = null,
    )

    private fun vet(record: InstalledPackage, backup: InstalledStore.Backup, mine: InstalledStore.Backup?, checks: RestoreChecks): Vetted {
        val key = "${record.id}@${record.version}"
        val changes = backup.changes[key]
        // This phone's own package, unchanged: it passed every check when it went on here, so its origin is its own.
        val own = mine?.records?.firstOrNull { it.id == record.id && it.version == record.version }
            ?.takeIf { changes != null && mine.changes[key] == changes }
            // One a restore here already held off for want of an approved developer is still that: restoring the same
            // backup again must not make it this phone's own and put it on. Nor is one held off as pulled: a restore
            // holds that before asking for an approved developer, so it never passed that check here.
            ?.takeIf {
                developers == null ||
                    (it.offCause != InstalledPackage.OffCause.UNAPPROVED && it.offCause != InstalledPackage.OffCause.PULLED)
            }
        if (own != null) return Vetted(record.copy(origin = own.origin, sourceUrl = own.sourceUrl), trusted = true)
        val asFile = record.copy(origin = InstalledPackage.Origin.FILE, sourceUrl = null)
        // A name Folio ships is Folio's: the backup's copy is that package only if it changes exactly what it does.
        checks.builtIn(record.id)?.let { pkg ->
            val same = pkg.version == record.version && changes != null && sameChanges(pkg.changes, changes)
            if (same) return Vetted(record.copy(origin = InstalledPackage.Origin.FOLIO_SOURCE, sourceUrl = null), trusted = true, shipped = pkg)
            // An older version of a package Folio ships, such as a backup from before this release moved it on: Folio's
            // own copy takes its place, with its own changes and version, and the person's on or off comes with it. The
            // backup's changes are never applied. A newer version stays as it is (nothing goes backwards by itself), and
            // the same version with other changes is not Folio's.
            if (record.version < pkg.version) {
                return Vetted(
                    record.copy(version = pkg.version, name = pkg.manifest.name.english, origin = InstalledPackage.Origin.FOLIO_SOURCE, sourceUrl = null),
                    trusted = true, shipped = pkg, shippedChanges = store.encodeChanges(pkg.changes),
                    olderChanges = changes?.let(store::decodeChanges).orEmpty(),
                )
            }
            // Under Folio's own name, so the backup's changes are no one's. A release Folio says why and offers no Try Again.
            return Vetted(asFile, trusted = false, unapproved = developers != null)
        }
        // A backup carries no signature, so a name an author's key owns here can't be shown to be theirs. For the same
        // reason a release Folio can't show any of it came from an approved developer: it comes back off, to be got again.
        if (developers != null) return Vetted(asFile, trusted = false, unapproved = true)
        return Vetted(asFile, trusted = authors.keyFor(record.id) == null)
    }

    /** Whether [changes] are [pkg]'s, compared the way the store writes them down. */
    private fun sameChanges(pkg: List<PackageChange>, changes: String): Boolean {
        val written = store.decodeChanges(store.encodeChanges(pkg))?.let(store::encodeChanges)
        return written != null && written == store.decodeChanges(changes)?.let(store::encodeChanges)
    }

    /**
     * The checks an install makes that a backup's record can still be given: what this build can do, and, where Folio
     * ships the package or a list it trusts has the manifest for that version, everything [compatStop] asks of one.
     */
    private fun installable(record: InstalledPackage, changes: List<PackageChange>, shipped: FolioPackage?, checks: RestoreChecks): Boolean {
        // A backup can come from a Folio that does more than this one. A package needing something this build
        // hasn't got is left off rather than failing halfway through being applied, as at install.
        if (!changes.flatMap { it.capabilities }.all { it in host.capabilities }) return false
        if (shipped != null) return compatStop(shipped.manifest, changes, builtIn = true) == null
        val listed = checks.listed(record)
        if (listed.isNotEmpty()) return listed.none { compatStop(it, changes, builtIn = false) != null }
        // Carried by the backup or kept on this phone: the same checks, read from that manifest.
        return store.manifestOf(record)?.let { compatStop(it, changes, builtIn = false) == null } ?: true
    }

    /** Takes [installed]'s changes off Home, newest first, except the ones at the indexes in [keep]. */
    private fun undoChanges(installed: InstalledPackage, keep: Set<Int> = emptySet()) {
        val changes = store.changesFor(installed.id, installed.version) ?: return
        changes.zip(installed.snapshots).withIndex().reversed().forEach { (k, applied) ->
            if (k !in keep) runCatching { host.restore(applied.first, leavingShared(installed.id, applied.first, applied.second)) }
        }
    }

    /**
     * [snapshot], for taking [change] of package [id] off, without what another package that is on still sets
     * ([PackageHost.leaveShared]). Beta 9 QA: StandBy 2 from two sources, the first one removed turned it off under the
     * second, whose snapshot had been read with it on, so removing the second turned it back on for good.
     */
    private fun leavingShared(id: String, change: PackageChange, snapshot: String): String {
        val others = store.installed().filter { it.enabled && it.id != id }.flatMap { other ->
            store.changesFor(other.id, other.version).orEmpty().zip(other.snapshots).mapIndexed { k, applied -> Triple(other.id, k, applied) }
        }
        if (others.isEmpty()) return snapshot
        val shared = runCatching { host.leaveShared(change, snapshot, others.map { it.third }) }.getOrNull() ?: return snapshot
        if (shared.others.size != others.size) return snapshot
        // The others' records take what this one knew from before them, so the last to go puts back the Home before both.
        others.zip(shared.others).filter { (other, now) -> now != other.third.second }.groupBy { it.first.first }.forEach { (otherId, handed) ->
            val record = store.find(otherId) ?: return@forEach
            val snapshots = record.snapshots.toMutableList()
            for ((other, now) in handed) if (other.second in snapshots.indices) snapshots[other.second] = now
            store.setEnabled(otherId, enabled = true, snapshots = snapshots)
        }
        return shared.snapshot
    }

    sealed interface ReadResult {
        data class Ok(val pkg: FolioPackage) : ReadResult
        data class NeedsNewerFolio(val missing: List<String>) : ReadResult
        data class Failed(val reason: InstallResult.Reason, val message: String) : ReadResult
    }

    /** Opens a package and reads everything in it, without applying anything. Used by the install sheet's preview. */
    fun read(bytes: ByteArray): ReadResult = when (val archive = PackageArchive.read(bytes)) {
        is PackageArchive.Result.Ok -> readFiles(archive.files)
        is PackageArchive.Result.Rejected -> ReadResult.Failed(InstallResult.Reason.ARCHIVE, archive.reason)
    }

    /** The same, for a package whose files Folio already has: the built-in ones. */
    fun readFiles(files: Map<String, ByteArray>): ReadResult {
        if (PackageArchive.MANIFEST !in files) return ReadResult.Failed(InstallResult.Reason.ARCHIVE, "a package needs a manifest.json")
        val notes = mutableListOf<String>()
        val manifest = when (val parsed = PackageManifest.parse(files.getValue(PackageArchive.MANIFEST).decodeToString())) {
            is ParseResult.Ok -> parsed.value.also { notes += parsed.ignored }
            is ParseResult.Unsupported -> return ReadResult.NeedsNewerFolio(parsed.needs)
            is ParseResult.Invalid -> return ReadResult.Failed(InstallResult.Reason.MANIFEST, parsed.errors.first())
        }
        // Refused, not installed as nothing: before 0.6.8 a reserved kind installed a record with no changes under a
        // label saying it ran a script (found 30 Sep 2026).
        manifest.kinds.filter { it.reserved }.takeIf { it.isNotEmpty() }?.let { reserved ->
            return ReadResult.NeedsNewerFolio(reserved.map(PackageKind::id))
        }
        // An app listing is something its source offers through Android (MarketExternalApp), never a Folio package.
        if (PackageKind.EXTERNAL_APP in manifest.kinds) {
            return ReadResult.Failed(InstallResult.Reason.MANIFEST, "that's an app, which the source that lists it offers through Android")
        }
        val depiction = manifest.depiction?.let { path ->
            files[path]?.let { bytes ->
                when (val parsed = Depiction.parse(bytes.decodeToString())) {
                    is ParseResult.Ok -> parsed.value.also { notes += parsed.ignored }
                    // A page that can't be read is a shame, not a reason to refuse the package.
                    else -> null.also { notes += "$path couldn't be read" }
                }
            }
        }
        val changes = mutableListOf<PackageChange>()
        for (kind in manifest.kinds) {
            val change = when (kind) {
                PackageKind.THEME -> files["theme.json"]?.let { PackageChange.Theme(it.decodeToString()) }
                    ?: return ReadResult.Failed(InstallResult.Reason.MANIFEST, "that package says it has a theme but has no theme.json")
                PackageKind.TWEAK_BUNDLE -> {
                    val text = files["tweaks.json"]?.decodeToString()
                        ?: return ReadResult.Failed(InstallResult.Reason.MANIFEST, "that package says it has tweaks but has no tweaks.json")
                    when (val parsed = TweakBundle.parse(text)) {
                        is ParseResult.Ok -> PackageChange.Tweaks(parsed.value)
                        is ParseResult.Unsupported -> return ReadResult.NeedsNewerFolio(parsed.needs)
                        is ParseResult.Invalid -> return ReadResult.Failed(InstallResult.Reason.MANIFEST, "tweaks.json: ${parsed.errors.first()}")
                    }
                }
                PackageKind.LAYOUT_PRESET -> files["layout.json"]?.let { PackageChange.Layout(it.decodeToString()) }
                    ?: return ReadResult.Failed(InstallResult.Reason.MANIFEST, "that package says it has a layout but has no layout.json")
                // A picture, named as one: the archive allows other file types under assets/, and handing one of
                // those to the wallpaper as image bytes is a guess about a name an author chose.
                PackageKind.WALLPAPER -> {
                    // Not "the first image under assets/": a depiction's hero and screenshots live there too, and a zip
                    // lists them in whatever order the author's tool wrote. The wallpaper is the image the page does
                    // not spend, and if there are several, the biggest, because a wallpaper is the largest picture
                    // in its own package.
                    val spent = buildSet {
                        depiction?.blocks?.forEach { block ->
                            when (block) {
                                is DepictionBlock.Hero -> add(block.image)
                                is DepictionBlock.Screenshots -> addAll(block.images)
                                else -> Unit
                            }
                        }
                    }
                    val image = files.entries
                        .filter { it.key.startsWith("assets/") && it.key.substringAfterLast('.').lowercase() in IMAGE_TYPES }
                        .filterNot { it.key in spent }
                        .maxByOrNull { it.value.size }
                        ?: return ReadResult.Failed(InstallResult.Reason.MANIFEST, "that package says it has a wallpaper but has no image of its own")
                    // The credit is read here because here is where the manifest is open. A host applying this
                    // change is handed the change and nothing else, so an artist and a license that are not
                    // carried along cannot be shown beside the picture later.
                    val artist = manifest.author.name.english
                    val license = manifest.license.orEmpty()
                    if (artist.isBlank() || license.isBlank()) return ReadResult.Failed(
                        InstallResult.Reason.MANIFEST,
                        "a wallpaper has to say who made it and what it is licensed under",
                    )
                    PackageChange.Wallpaper(
                        path = image.key, bytes = image.value, id = manifest.id,
                        title = manifest.name.english, artist = artist, license = license,
                        detail = manifest.description?.english.orEmpty(),
                        source = manifest.author.url.orEmpty(),
                    )
                }
                PackageKind.ICON_PACK_LINK -> {
                    val json = files["iconpack.json"]?.decodeToString()
                        ?: return ReadResult.Failed(InstallResult.Reason.MANIFEST, "that package says it links an icon pack but has no iconpack.json")
                    val name = readIconPackName(json)
                        ?: return ReadResult.Failed(InstallResult.Reason.MANIFEST, "iconpack.json needs the icon pack's package name")
                    PackageChange.IconPack(name)
                }
                PackageKind.PAGE_EFFECT -> {
                    val text = files["effect.json"]?.decodeToString()
                        ?: return ReadResult.Failed(InstallResult.Reason.MANIFEST, "that package says it has a page effect but has no effect.json")
                    when (val parsed = PackageChange.PageEffect.read(manifest.id, manifest.name.english, text)) {
                        is ParseResult.Ok -> parsed.value
                        is ParseResult.Unsupported -> return ReadResult.NeedsNewerFolio(parsed.needs)
                        is ParseResult.Invalid -> return ReadResult.Failed(InstallResult.Reason.MANIFEST, "effect.json: ${parsed.errors.first()}")
                    }
                }
                // Refused above: never reaches here.
                PackageKind.SETTINGS_SCHEMA, PackageKind.SCRIPT, PackageKind.EXTERNAL_APP -> null
            }
            change?.let(changes::add)
        }
        val assets = files.filterKeys { it.startsWith("assets/") }
        return ReadResult.Ok(FolioPackage(manifest, depiction, changes, assets, notes.take(Problems.MAX_REPORTED), files))
    }

    private fun readIconPackName(text: String): String? {
        val problems = Problems()
        val json = parseStrictObject(text, 4096, problems) ?: return null
        val name = Fields(json, "", problems, setOf("\$schema", "format", "package")).string("package", true, ANDROID_PACKAGE, 200)
        return if (problems.errors.isEmpty()) name else null
    }

    private companion object {
        /** One change to Home at a time in this process, and whether one is running now (see [recoverInterrupted]). */
        val LOCK = Any()
        @Volatile var inFlight = false

        /** A [PackageBatch] is running in this process, so [recoverInterruptedBatch] must leave its journal alone. */
        @Volatile var batchInFlight = false

        val ANDROID_PACKAGE = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+\\z")

        /** What a wallpaper picture can be, matching the archive's own list of allowed types. */
        val IMAGE_TYPES = setOf("png", "webp", "jpg", "jpeg")
    }
}

/**
 * Safe Mode for one package (T9), on top of the launcher's own. A marker is written while a package is being changed;
 * if Folio crashes twice within a minute of that, the package that was being changed starts turned off, with its
 * settings kept, so the user can Try Again, Remove it or look at the details.
 */
class PackageSafeMode(private val store: KeyValueStore, private val clock: () -> Long = { System.currentTimeMillis() / 1000 }) {
    fun beginChange(id: String) = store.set(KEY, JSONObject().put("id", id).put("at", clock()).toString())

    /**
     * The change finished, but the marker stays for the same minute, with the time reset: a package that applies
     * cleanly and then crashes Folio a moment later while Home draws it is the one to turn off, and a marker cleared
     * here would never have blamed it. It is only ever read after a crash (see [noteCrash]), and it expires.
     */
    fun endChange() {
        val marker = store.get(KEY)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return
        store.set(KEY, marker.put("at", clock()).put("done", true).toString())
    }

    /**
     * The change was put back (it failed, or it was interrupted and recovered), so there is nothing left applied to blame:
     * the marker goes, instead of staying for a minute as [endChange] leaves it. Otherwise two crashes soon after could
     * turn off the earlier version that was just restored.
     */
    fun abandonChange() { store.set(KEY, null) }

    /**
     * Called when Folio starts after a crash. Returns the package to turn off, if a change was in flight recently and
     * this is the second crash.
     */
    fun noteCrash(): String? {
        val marker = store.get(KEY)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return null
        val id = marker.optString("id").takeIf { it.isNotEmpty() } ?: return null
        if (clock() - marker.optLong("at") > WINDOW_SECONDS) {
            store.set(KEY, null)
            return null
        }
        val crashes = marker.optInt("crashes") + 1
        if (crashes < 2) {
            store.set(KEY, marker.put("crashes", crashes).toString())
            return null
        }
        store.set(KEY, null)
        return id
    }

    private companion object {
        const val KEY = "market:safe-mode"
        const val WINDOW_SECONDS = 60L
    }
}

/**
 * What an install was about to do and has done so far, written before the first change and cleared when the install
 * ends either way. If it is still there at the next start, the process died in the middle (S2 in the 5 Oct audit).
 */
internal class ApplyJournal(private val store: InstalledStore) {
    data class Entry(
        val id: String, val name: String, val version: String, val changes: List<PackageChange>, val snapshots: List<String>,
        val replacedVersion: String?, val replacedEnabled: Boolean,
        /** What the change being applied when the process died would have replaced, written just before it ran; null if it could not be read ahead. */
        val pending: String? = null,
        /**
         * For each new change, the replaced version's change it was moving in place, or null. Empty for an install,
         * and for a journal written before updates moved anything in place, which recovery reads as before.
         */
        val carried: List<Int?> = emptyList(),
    )

    /** Each write says whether the store really took it: an install that can't be written down must not go on. */
    fun begin(
        id: String, name: String, version: String, changes: List<PackageChange>, replaced: InstalledPackage?,
        carried: List<Int?> = emptyList(),
    ): Boolean {
        val json = JSONObject().put("id", id).put("name", name).put("version", version).put("changes", store.encodeChanges(changes))
            .put("snapshots", JSONArray())
        replaced?.let { json.put("replacedVersion", it.version.toString()).put("replacedEnabled", it.enabled) }
        if (carried.any { it != null }) json.put("carried", JSONArray(carried.map { it ?: -1 }))
        return store.keyValue.set(KEY, json.toString())
    }

    /** Written before a change is applied. [before] is null when the host can't read it ahead of time. */
    fun pending(snapshots: List<String>, before: String?): Boolean {
        val json = store.keyValue.get(KEY)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return false
        json.put("snapshots", JSONArray(snapshots))
        if (before != null) json.put("pending", before) else json.remove("pending")
        return store.keyValue.set(KEY, json.toString())
    }

    /** Written after a change: the change is in the list now, so the pending one is no longer needed. */
    fun progress(snapshots: List<String>): Boolean {
        val json = store.keyValue.get(KEY)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return false
        json.remove("pending")
        return store.keyValue.set(KEY, json.put("snapshots", JSONArray(snapshots)).toString())
    }

    fun clear() { store.keyValue.set(KEY, null) }

    fun read(): Entry? {
        val json = store.keyValue.get(KEY)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return null
        val changes = store.decodeChanges(json.optString("changes")) ?: return null
        val snapshots = json.optJSONArray("snapshots")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()
        val id = json.optString("id").takeIf { it.isNotEmpty() } ?: return null
        return Entry(id, json.optString("name", id), json.optString("version"), changes, snapshots,
            json.optString("replacedVersion").takeIf { it.isNotEmpty() }, json.optBoolean("replacedEnabled"),
            if (json.has("pending")) json.optString("pending") else null,
            json.optJSONArray("carried")?.let { a -> (0 until a.length()).map { i -> a.optInt(i, -1).takeIf { it >= 0 } } }.orEmpty())
    }

    private companion object { const val KEY = "market:apply-journal" }
}

/**
 * What a batch is doing, step by step, written before each step and cleared when the batch ends. A single install's
 * [ApplyJournal] puts back the one package a killed process was applying; this one puts back the steps of the batch
 * that had already gone through, so a batch is all or nothing even when Android ends the process part way.
 */
internal class BatchJournal(private val store: InstalledStore) {
    sealed interface Step {
        /** [id] at [version] was about to go on, over [replaced] (the version on the phone then, or null). */
        data class Install(val id: String, val name: String, val version: String, val replaced: InstalledPackage?) : Step

        /** [record] was about to come off, with what it changed and the manifest kept for it, so it can be put back as it was. */
        data class Remove(val record: InstalledPackage, val changes: List<PackageChange>, val manifest: String? = null) : Step
    }

    fun begin(): Boolean = store.keyValue.set(KEY, JSONObject().put("steps", JSONArray()).toString())

    fun add(step: Step): Boolean {
        val json = store.keyValue.get(KEY)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return false
        val entry = when (step) {
            is Step.Install -> JSONObject().put("op", "install").put("id", step.id).put("name", step.name).put("version", step.version)
                .also { e -> step.replaced?.let { e.put("replaced", store.recordJson(it)) } }
            is Step.Remove -> JSONObject().put("op", "remove").put("record", store.recordJson(step.record))
                .put("changes", store.encodeChanges(step.changes)).also { e -> step.manifest?.let { e.put("manifest", it) } }
        }
        json.getJSONArray("steps").put(entry)
        return store.keyValue.set(KEY, json.toString())
    }

    fun clear() { store.keyValue.set(KEY, null) }

    /** The steps written down, oldest first, or null when no batch was cut short. A step Folio can't read is skipped. */
    fun read(): List<Step>? {
        val json = store.keyValue.get(KEY)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return null
        val steps = json.optJSONArray("steps") ?: return emptyList()
        return (0 until steps.length()).mapNotNull { i ->
            val e = steps.optJSONObject(i) ?: return@mapNotNull null
            when (e.optString("op")) {
                "install" -> e.optString("id").takeIf { it.isNotEmpty() }?.let { id ->
                    Step.Install(id, e.optString("name", id), e.optString("version"), e.optJSONObject("replaced")?.let(store::recordFrom))
                }
                "remove" -> {
                    val record = e.optJSONObject("record")?.let(store::recordFrom)
                    val changes = store.decodeChanges(e.optString("changes"))
                    if (record != null && changes != null) Step.Remove(record, changes, e.optString("manifest").takeIf { e.has("manifest") }) else null
                }
                else -> null
            }
        }
    }

    private companion object { const val KEY = "market:batch-journal" }
}

/** What's installed, what each package changed, and what it replaced. */
class InstalledStore(internal val keyValue: KeyValueStore) {
    fun installed(): List<InstalledPackage> = read().values.toList()

    fun find(id: String): InstalledPackage? = read()[id]

    /**
     * Records a package and what it changed. False means nothing could be written down, which matters: a change Folio
     * can't remember is one the user can't undo or remove.
     */
    fun put(installed: InstalledPackage, changes: List<PackageChange>): Boolean {
        // The changes go first: a record pointing at changes that aren't there is worse than no record.
        if (!keyValue.set(changesKey(installed.id, installed.version), encodeChanges(changes))) return false
        val all = read().toMutableMap()
        all[installed.id] = installed
        return write(all)
    }

    fun remove(id: String) {
        val all = read().toMutableMap()
        // What that version changed goes with it. Kept, these pile up for ever; the only reader is Undo, which
        // runs before the record is dropped.
        all.remove(id)?.let { keyValue.set(changesKey(it.id, it.version), null) }
        keyValue.set(manifestKey(id), null)
        keyValue.set(beforeKey(id), null)
        write(all)
    }

    /**
     * Keeps the manifest of the version just installed, for the store to show when its source now lists a version this
     * Folio can't read: the row and page fell back to the bare id with a letter for an icon (beta 9 QA). Nothing is
     * installed from it; the checks read from it are what Try Again and a restore refuse ([PackageInstaller.refusedOnPhone]).
     * A backup carries it ([export]), so a restore can check what it puts back.
     */
    fun keepManifest(id: String, text: String?) {
        // The one it replaces is kept too, so an Undo that puts that version back still has it ([manifestOf]).
        val old = keyValue.get(manifestKey(id))
        keyValue.set(beforeKey(id), if (text != null && old != text) old else null)
        keyValue.set(manifestKey(id), text)
    }

    /**
     * The text [keepManifest] kept for the version of [id] on the phone, or else the last one kept: to carry it across
     * a removal that can be undone, or into a backup.
     */
    internal fun keptManifestText(id: String): String? =
        find(id)?.let { installed -> matching(installed)?.first } ?: keyValue.get(manifestKey(id))

    /**
     * The manifest [keepManifest] kept for [installed], when it is still the version on the phone, or the version an
     * Undo or a rollback put back.
     */
    fun manifestOf(installed: InstalledPackage): PackageManifest? = matching(installed)?.second

    /** The text of [manifestOf], to keep across a removal of the record. */
    internal fun manifestTextFor(installed: InstalledPackage): String? = matching(installed)?.first

    private fun matching(installed: InstalledPackage): Pair<String, PackageManifest>? =
        listOf(manifestKey(installed.id), beforeKey(installed.id)).firstNotNullOfOrNull { key ->
            val text = keyValue.get(key) ?: return@firstNotNullOfOrNull null
            val manifest = (PackageManifest.parse(text) as? ParseResult.Ok)?.value ?: return@firstNotNullOfOrNull null
            manifest.takeIf { it.id == installed.id && it.version == installed.version }?.let { text to it }
        }

    private fun manifestKey(id: String) = "installed:manifest:$id"
    private fun beforeKey(id: String) = "installed:manifest-before:$id"

    /**
     * Marks a package off or on again, keeping its record and what it changed. Only the record: putting the changes
     * back or taking them off is [PackageInstaller.disable] and [PackageInstaller.enable], because that touches Home.
     */
    fun setEnabled(id: String, enabled: Boolean, reason: String? = null, snapshots: List<String>? = null, cause: InstalledPackage.OffCause? = null) {
        val all = read().toMutableMap()
        all[id]?.let {
            all[id] = it.copy(enabled = enabled, disabledReason = if (enabled) null else reason,
                offCause = if (enabled) null else cause, snapshots = snapshots ?: it.snapshots)
        }
        write(all)
    }

    /**
     * Everything about installed packages, for Folio's layout backup: the records and what each package changed, so a
     * restored backup can put them back without downloading anything again.
     *
     * The snapshots are deliberately left behind. A snapshot is what one change replaced *on this phone*, and it
     * describes nothing on another one; putting a package back means applying its changes again from wherever that
     * phone is, which is [PackageInstaller.restoreBackup]'s job. Unreadable data is left out rather than thrown, as
     * everywhere else here.
     */
    fun export(): String {
        val stored = runCatching { JSONArray(keyValue.get(KEY) ?: "[]") }.getOrDefault(JSONArray())
        val packages = JSONArray()
        val changes = JSONObject()
        val manifests = JSONObject()
        for (i in 0 until stored.length()) {
            val json = stored.optJSONObject(i) ?: continue
            val key = "${json.optString("id")}@${json.optString("version")}"
            json.remove("snapshots")
            packages.put(json)
            keyValue.get(changesKey(key))?.let { text -> runCatching { changes.put(key, JSONArray(text)) } }
            recordFrom(json)?.let(::matching)?.let { manifests.put(key, it.first) }
        }
        return JSONObject().put("format", 1).put("packages", packages).put("changes", changes).put("manifests", manifests).toString()
    }

    /** A backup's packages, read but not written: nothing on this phone has been touched yet. */
    class Backup internal constructor(
        /** Every package the backup carries, on or off, as it was on the phone the backup came from. */
        val records: List<InstalledPackage>,
        /** What each of them changed, keyed `id@version` exactly as [export] wrote it. */
        internal val changes: Map<String, String>,
        /**
         * The manifest each one was installed with, keyed the same way, when the phone kept it: what a restore checks a
         * package against when no list Folio trusts has it. A backup is a file, so it counts as much as a file opened.
         */
        internal val manifests: Map<String, String> = emptyMap(),
    ) {
        /** The ids that were on when the backup was taken. */
        val wasOn: List<String> = records.filter { it.enabled }.map { it.id }
    }

    /** Reads what [export] wrote, and writes nothing. Null means Folio can't read it, and this phone is untouched. */
    fun readBackup(text: String): Backup? {
        val json = runCatching { JSONObject(text) }.getOrNull() ?: return null
        if (json.optInt("format") != 1) return null
        // One record per id, as the store itself keeps: two records for one package would have the installer turn
        // it on and then, finding it already on, write it off again with the list and Home no longer agreeing.
        val records = parse(json.optJSONArray("packages") ?: return null).distinctBy { it.id }.take(MAX_BACKUP_PACKAGES)
        val changes = json.optJSONObject("changes") ?: JSONObject()
        // Only the keys its own records account for. A backup says what it carries; it doesn't get to name keys of
        // its own in Folio's store.
        val wanted = records.mapTo(mutableSetOf()) { "${it.id}@${it.version}" }
        // Only a manifest that reads, and is the record's own id and version.
        val manifests = json.optJSONObject("manifests") ?: JSONObject()
        return Backup(
            records,
            changes.keys().asSequence().filter { it in wanted }
                .mapNotNull { key -> changes.optJSONArray(key)?.let { key to it.toString() } }.toMap(),
            manifests.keys().asSequence().filter { it in wanted }.mapNotNull { key ->
                val text = manifests.optString(key).takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                val m = (PackageManifest.parse(text) as? ParseResult.Ok)?.value ?: return@mapNotNull null
                if ("${m.id}@${m.version}" == key) key to text else null
            }.toMap(),
        )
    }

    /**
     * Writes a backup's packages: every one of them turned off, with no snapshots, because whatever they replaced
     * they replaced on another phone. Turning the right ones back on is [PackageInstaller.restoreBackup], because
     * that puts changes on Home and only the installer does that.
     */
    fun restore(backup: Backup) {
        // The changes go first, as in [put]: a record pointing at changes that aren't there is worse than no record.
        // A write that fails (a full disk) throws, so the restore puts this phone's own packages back instead of
        // reporting packages that were never written.
        for ((key, text) in backup.changes) check(keyValue.set(changesKey(key), text)) { "Package changes could not be saved" }
        check(write(backup.records.associate { it.id to it.copy(enabled = false, snapshots = emptyList()) })) { "Packages could not be saved" }
        for (r in backup.records) keepManifest(r.id, backup.manifests["${r.id}@${r.version}"])
    }

    fun changesFor(id: String, version: DebVersion): List<PackageChange>? =
        keyValue.get(changesKey(id, version))?.let(::decodeChanges)

    private fun changesKey(id: String, version: DebVersion) = changesKey("$id@$version")

    private fun changesKey(key: String) = "installed:changes:$key"

    private fun read(): Map<String, InstalledPackage> {
        val text = keyValue.get(KEY) ?: return emptyMap()
        val array = runCatching { JSONArray(text) }.getOrNull() ?: return emptyMap()
        return parse(array).associateBy { it.id }
    }

    /** The records in [array], skipping any Folio can't read. Used for the store's own list and for a backup's. */
    private fun parse(array: JSONArray): List<InstalledPackage> =
        (0 until array.length()).mapNotNull { i -> array.optJSONObject(i)?.let(::recordFrom) }

    /** One record as the store writes it, or null when it can't be read. Also how the batch journal keeps one. */
    internal fun recordFrom(json: JSONObject): InstalledPackage? {
        val version = DebVersion.parse(json.optString("version")) ?: return null
        return InstalledPackage(
            id = json.optString("id"),
            version = version,
            name = json.optString("name"),
            origin = InstalledPackage.Origin.from(json.optString("origin")),
            sourceUrl = json.optString("sourceUrl").takeIf { it.isNotEmpty() },
            installedAt = json.optLong("installedAt"),
            snapshots = json.optJSONArray("snapshots")?.let { a -> (0 until a.length()).map(a::optString) }.orEmpty(),
            enabled = json.optBoolean("enabled", true),
            disabledReason = json.optString("disabledReason").takeIf { it.isNotEmpty() },
            offCause = InstalledPackage.OffCause.from(json.optString("offCause")),
        ).takeIf { it.id.isNotEmpty() }
    }

    internal fun recordJson(p: InstalledPackage): JSONObject = JSONObject()
        .put("id", p.id).put("version", p.version.text).put("name", p.name)
        .put("origin", p.origin.id).put("sourceUrl", p.sourceUrl).put("installedAt", p.installedAt)
        .put("snapshots", JSONArray(p.snapshots)).put("enabled", p.enabled).put("disabledReason", p.disabledReason)
        .put("offCause", p.offCause?.id)

    private fun write(all: Map<String, InstalledPackage>): Boolean {
        val array = JSONArray()
        for (p in all.values) array.put(recordJson(p))
        return keyValue.set(KEY, array.toString())
    }

    // Changes are stored as data, so Undo and Remove work after a restart without keeping the package file around.
    internal fun encodeChanges(changes: List<PackageChange>): String {
        val array = JSONArray()
        for (change in changes) {
            val json = JSONObject()
            when (change) {
                is PackageChange.Theme -> json.put("kind", "theme").put("json", change.json)
                is PackageChange.Layout -> json.put("kind", "layout").put("json", change.json)
                is PackageChange.IconPack -> json.put("kind", "iconPack").put("package", change.packageName)
                // Deliberately without the image. A record is a description of what a package changed, not a
                // second copy of it (STA-11). Base64 of a picture is 1.33x the picture, and the picture is already
                // on disk where the host put it, so writing it here again cost a wallpaper 2.33x its own size for
                // nothing. What the host needs to put it back is the id and the credit, which are here.
                is PackageChange.Wallpaper -> json.put("kind", "wallpaper").put("path", change.path)
                    .put("id", change.id).put("title", change.title).put("artist", change.artist)
                    .put("license", change.license).put("detail", change.detail).put("source", change.source)
                    .put("sha256", change.pictureSha256)
                is PackageChange.PageEffect -> json.put("kind", "pageEffect").put("id", change.id).put("name", change.name)
                    .put("maxRotation", change.maxRotation.toDouble()).put("pivot", change.pivot)
                    .put("shrink", change.shrink.toDouble()).put("cameraWidths", change.cameraWidths.toDouble())
                    .apply { change.channels?.let { put("channels", JSONObject(it)) } }
                    .apply { change.icons?.let { put("icons", JSONObject(it)) } }
                is PackageChange.Tweaks -> json.put("kind", "tweaks").put(
                    "tweaks",
                    JSONArray().apply {
                        change.bundle.tweaks.forEach {
                            put(JSONObject().put("id", it.id.id).put("enabled", it.enabled).put("cover", it.cover).put("inner", it.inner)
                                .apply { if (it.options.isNotEmpty()) put("options", JSONObject(it.options)) })
                        }
                    },
                )
            }
            array.put(json)
        }
        return array.toString()
    }

    internal fun decodeChanges(text: String): List<PackageChange>? {
        val array = runCatching { JSONArray(text) }.getOrNull() ?: return null
        return (0 until array.length()).mapNotNull { i ->
            val json = array.optJSONObject(i) ?: return@mapNotNull null
            when (json.optString("kind")) {
                "theme" -> PackageChange.Theme(json.optString("json"))
                "layout" -> PackageChange.Layout(json.optString("json"))
                "iconPack" -> PackageChange.IconPack(json.optString("package"))
                "pageEffect" -> PackageChange.PageEffect.parse(json.optString("id"), json.optString("name"), json.toString())
                // A record written before wallpapers carried their credit decodes with blank fields, which
                // PackageChange.Wallpaper.credited reads as "do not show", so an old record cannot smuggle an
                // uncredited picture back in through a restore.
                "wallpaper" -> PackageChange.Wallpaper(
                    json.optString("path"),
                    // No bytes in a record, by design. An empty array means "the picture is wherever it was put",
                    // which is true on the phone that installed it and false on a phone restoring someone else's
                    // backup; the host is what tells those two apart.
                    ByteArray(0),
                    id = json.optString("id"), title = json.optString("title"), artist = json.optString("artist"),
                    license = json.optString("license"), detail = json.optString("detail"),
                    source = json.optString("source"), sha256 = json.optString("sha256"),
                )
                "tweaks" -> {
                    val list = json.optJSONArray("tweaks") ?: return@mapNotNull null
                    PackageChange.Tweaks(
                        TweakBundle(
                            (0 until list.length()).mapNotNull { k ->
                                val t = list.optJSONObject(k) ?: return@mapNotNull null
                                TweakId.from(t.optString("id"))?.let {
                                    TweakSetting(it, t.optBoolean("enabled"), t.optBoolean("cover", true), t.optBoolean("inner", true),
                                        t.optJSONObject("options")?.let(::readOptionRecord).orEmpty())
                                }
                            },
                        ),
                    )
                }
                else -> null
            }
        }
    }

    private companion object {
        const val KEY = "installed:packages"

        /** As many packages as a backup may carry, in the spirit of every other cap here. */
        const val MAX_BACKUP_PACKAGES = 200
    }
}

/**
 * A tweak's options as a record saved them: numbers come back as Double and strings as String, the two shapes
 * [TweakOptions] allows. Anything else is from a newer format and is left out rather than turned into a string.
 */
internal fun readOptionRecord(o: JSONObject): Map<String, Any> = o.keys().asSequence().mapNotNull { key ->
    when (val v = o.opt(key)) {
        is Number -> key to v.toDouble()
        is String -> key to v
        else -> null
    }
}.toMap()
