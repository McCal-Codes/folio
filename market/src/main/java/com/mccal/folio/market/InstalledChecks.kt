package com.mccal.folio.market

import java.util.concurrent.atomic.AtomicLong

/**
 * What Folio knows about each installed version, read off the main thread so a list row asks it without touching the
 * disk: what this Folio refuses about it ([PackageCompatibility.installedRefusals]) and whether a manifest is known to
 * check it with. Each answer is for one id at one version, and a read that started before a newer one never replaces
 * it, so an answer about another version or an older read is never shown.
 */
class InstalledChecks {
    sealed interface Status {
        /** Not read yet for this version. Nothing may offer to turn it on until it is. */
        data object Pending : Status

        /**
         * Read: what is refused (empty when nothing is), whether a manifest is known to check it with, and whether
         * looking up what Folio knows failed, which keeps it off like a refusal.
         */
        data class Known(val refused: List<CompatCheck>, val checkable: Boolean, val readFailed: Boolean = false) : Status
    }

    private val reads = AtomicLong()
    private var committed = 0L
    @Volatile private var answers: Map<String, Pair<DebVersion, Status.Known>> = emptyMap()

    /** Starts a read. Pass what it returns to [commit] with the answers. */
    fun begin(): Long = reads.incrementAndGet()

    /**
     * Keeps [results] (by id: the version read and its answer) unless a read that began later has already been kept.
     * False when they came too late and were dropped.
     */
    @Synchronized
    fun commit(read: Long, results: Map<String, Pair<DebVersion, Status.Known>>): Boolean {
        if (read <= committed) return false
        committed = read
        answers = results
        return true
    }

    /** The answer for [installed] as it is now: [Status.Pending] when none was read for this id at this version. */
    fun status(installed: InstalledPackage): Status =
        answers[installed.id]?.takeIf { it.first == installed.version }?.second ?: Status.Pending
}
