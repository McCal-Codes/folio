package com.mccal.folio.market

/**
 * A package a plan may draw from: one listing in a source the person already has. A plan never adds a source, so the
 * listings handed in are the whole world it can pick from.
 */
data class PlanListing(
    val listing: IndexPackage,
    val sourceUrl: String,
    val sourceLabel: String,
    val sourceKind: Source.Kind,
    /** Why nothing may install this listing (pulled, known not to work here, a name another package owns), or null. */
    val unavailable: String? = null,
) {
    val id: String get() = listing.id
    val version: DebVersion get() = listing.version
    val name: String get() = listing.manifest?.name?.english ?: listing.id

    /** The same key the store gives the row: two sources can list one id. */
    val key: String get() = "$sourceUrl\n$id"
}

/** One package a plan installs or updates. [neededBy] names the package that pulled it in; null for one the person asked for. */
data class PlanStep(val listing: PlanListing, val neededBy: String?, val replaces: InstalledPackage?) {
    val id: String get() = listing.id
    val name: String get() = listing.name

    /** Added because something needed it, not asked for: the sheet's "Also installs". */
    val alsoInstalled: Boolean get() = neededBy != null
}

/** Why a plan cannot go ahead. Every one names the packages involved, so the sheet can say exactly what is in the way. */
sealed interface PlanProblem {
    /** No source the person has lists a version that fits [relation]. */
    data class NotInSources(val relation: PackageRelation, val neededBy: String) : PlanProblem

    /** Only a supporter source has it. Never added for someone, and never bought in a sheet: the line says where it lives. */
    data class SupporterOnly(val relation: PackageRelation, val neededBy: String, val sourceLabel: String) : PlanProblem

    /** It is an app of its own, which Folio never installs for anyone (MKT-8): "Get it first". */
    data class ExternalApp(val relation: PackageRelation, val neededBy: String, val name: String) : PlanProblem

    /** The only listings that fit can't be installed: pulled by their source or known not to work here. */
    data class Unavailable(val relation: PackageRelation, val neededBy: String, val reason: String) : PlanProblem

    /** It is on the phone but turned off. Turning it back on is the person's call, so the plan stops. */
    data class TurnedOff(val installed: InstalledPackage, val neededBy: String) : PlanProblem

    /** [first] and [second] can't both be on: a conflict or a break between them, in either direction. */
    data class Conflict(val first: String, val second: String) : PlanProblem

    /**
     * A `breaks` between [blocked] and the installed version of [update], in either direction, that a newer version of
     * [update] in the person's sources fixes: "Update it first". Only said when that version exists; without one the
     * plan says [Conflict]. Nothing is updated for the person: the update is theirs to get.
     */
    data class UpdateFirst(val update: String, val blocked: String) : PlanProblem

    /** [name] can't be installed here for a reason nothing in the plan changes (Android, Folio, a capability, a host tweak). */
    data class CannotInstall(val id: String, val name: String, val verdict: CompatVerdict.CannotInstall) : PlanProblem

    /** These packages need each other, so there is no order to put them on in. */
    data class Cycle(val ids: List<String>) : PlanProblem

    /** The chain of dependencies is longer than [DependencyPlan.MAX_DEPTH]. */
    data class TooDeep(val relation: PackageRelation, val neededBy: String) : PlanProblem

    /**
     * More than one source the person added offers [relation], and neither the package's own source nor Folio's does.
     * The same id from two sources is two different things wearing one name, so the person picks, not Folio.
     */
    data class Ambiguous(val relation: PackageRelation, val neededBy: String, val sourceLabels: List<String>) : PlanProblem

    /** The plan would put on more than [DependencyPlan.MAX_STEPS] packages at once. */
    data object TooMany : PlanProblem

    /** Removing [removing] would leave [neededBy], still on the phone, without something it needs. */
    data class StillNeeded(val removing: String, val neededBy: String) : PlanProblem

    /**
     * The only listing that fits is older than the [installed] version on the phone, such as the copy built into Folio
     * after a source delivered a newer one. A plan never goes backwards by itself, so it stops and names both versions.
     */
    data class Older(val name: String, val installed: DebVersion, val listing: DebVersion) : PlanProblem
}

/**
 * What it takes to put a set of packages on: the missing dependencies picked from the sources the person already has,
 * in an order where each package goes on after what it needs. Either the whole plan works or it is [Blocked]: a
 * conflict anywhere stops all of it, so nothing is half done.
 *
 * Pure: it reads listings and records and changes nothing. The installer still checks each package again as it goes
 * on, so a plan that went stale between the sheet and Confirm is refused rather than trusted.
 */
sealed interface DependencyPlan {
    /** [steps] in the order to apply them: dependencies first, each before anything that needs it. */
    data class Ready(val steps: List<PlanStep>, val removing: List<InstalledPackage> = emptyList()) : DependencyPlan {
        val alsoInstalls: List<PlanStep> get() = steps.filter { it.alsoInstalled }
    }

    data class Blocked(val problems: List<PlanProblem>) : DependencyPlan

    companion object {
        /** How long a chain of dependencies may be. Real packages need one or two; a longer chain is a mistake or a trap. */
        const val MAX_DEPTH = 8

        /** How many packages one plan may put on. */
        const val MAX_STEPS = 16

        fun resolve(
            target: PlanListing,
            listings: List<PlanListing>,
            context: CompatContext,
            installedManifest: (InstalledPackage) -> PackageManifest? = { null },
        ): DependencyPlan = resolveAll(listOf(target), listings, context, installedManifest = installedManifest)

        /**
         * A plan for every one of [targets] and [removing] together, the way a queue is confirmed: a dependency two
         * targets share goes on once, a target another one needs goes on first, and a removal is checked against
         * what stays. [context]'s installed list is the phone now.
         *
         * [installedManifest] gives the manifest of an installed version when a list Folio trusts still has it, so a
         * package already on the phone can say what it conflicts with and what it needs. Null leaves that side unchecked.
         */
        fun resolveAll(
            targets: List<PlanListing>,
            listings: List<PlanListing>,
            context: CompatContext,
            removing: Set<String> = emptySet(),
            installedManifest: (InstalledPackage) -> PackageManifest? = { null },
        ): DependencyPlan = Resolver(listings, context, removing, installedManifest).run(targets)
    }
}

private class Resolver(
    private val listings: List<PlanListing>,
    private val context: CompatContext,
    private val removing: Set<String>,
    private val installedManifest: (InstalledPackage) -> PackageManifest?,
) {
    /** What stays on the phone: everything installed except what is being removed. */
    private val staying = context.installed.filter { it.id !in removing }
    private val planned = LinkedHashMap<String, PlanStep>()
    private val visiting = ArrayList<String>()
    private val problems = mutableListOf<PlanProblem>()
    private var tooMany = false
    /** The listings the person picked, so a target another target needs is the one they chose, from its own source. */
    private var chosen = emptyMap<String, PlanListing>()

    fun run(targets: List<PlanListing>): DependencyPlan {
        chosen = targets.associateBy { it.id }
        for (target in targets) visit(target, neededBy = null, depth = 0)
        if (problems.isEmpty()) checkPlan()
        if (problems.isEmpty()) checkRemovals()
        return if (problems.isEmpty()) {
            DependencyPlan.Ready(planned.values.toList(), context.installed.filter { it.id in removing })
        } else {
            DependencyPlan.Blocked(problems.distinct())
        }
    }

    private fun visit(listing: PlanListing, neededBy: String?, depth: Int) {
        val id = listing.id
        planned[id]?.let { step ->
            // The person picked one listing of this id and something in the plan already needs another (another
            // source, or a version their pick doesn't fit). Which one goes on is theirs to say, never swapped quietly.
            if (neededBy == null && step.listing.key != listing.key) {
                problems += PlanProblem.Conflict(step.neededBy ?: step.name, "${listing.name} ${listing.version}")
                return
            }
            // Asked for after something else already pulled it in: it is the person's own choice now, not an extra.
            if (neededBy == null && step.alsoInstalled) planned[id] = step.copy(neededBy = null)
            return
        }
        if (id in visiting) {
            problems += PlanProblem.Cycle(visiting.subList(visiting.indexOf(id), visiting.size) + id)
            return
        }
        val manifest = listing.listing.manifest
        listing.unavailable?.let { reason ->
            // A target the store would not offer Get for. The sheet never gets here for one, but a queue can go stale.
            problems += PlanProblem.Unavailable(PackageRelation(id, null, null), neededBy ?: listing.name, reason)
            return
        }
        if (manifest == null) {
            problems += PlanProblem.Unavailable(PackageRelation(id, null, null), neededBy ?: listing.name, listing.listing.needs.joinToString())
            return
        }
        // What is planned plus the chain being walked, each of which will be planned too.
        if (planned.size + visiting.size >= DependencyPlan.MAX_STEPS) {
            if (!tooMany) problems += PlanProblem.TooMany
            tooMany = true
            return
        }
        visiting += id
        val name = listing.name
        for (relation in manifest.depends) {
            // Folio itself is provided, never a listing to pick: whether this build meets it is checkPlan's to say.
            if (relation.id == FolioCore.ID) continue
            // A version the plan puts on wins over the one on the phone now: that one is being replaced.
            val already = planned[relation.id]
            if (already != null) {
                if (!relation.matches(already.listing.version)) problems += PlanProblem.Conflict(name, "${already.name} ${already.listing.version}")
                continue
            }
            if (staying.any { it.id == relation.id && it.enabled && relation.matches(it.version) }) continue
            if (relation.id in removing) {
                // Taken off in the same batch: say so rather than quietly putting it back on.
                problems += PlanProblem.StillNeeded(context.installed.firstOrNull { it.id == relation.id }?.name ?: relation.id, name)
                continue
            }
            if (relation.id in visiting) {
                problems += PlanProblem.Cycle(visiting.subList(visiting.indexOf(relation.id), visiting.size) + relation.id)
                continue
            }
            val off = staying.firstOrNull { it.id == relation.id && !it.enabled && relation.matches(it.version) }
            if (off != null) {
                problems += PlanProblem.TurnedOff(off, name)
                continue
            }
            if (depth + 1 > DependencyPlan.MAX_DEPTH) {
                problems += PlanProblem.TooDeep(relation, name)
                continue
            }
            when (val pick = choose(relation, name, prefer = listing.sourceUrl)) {
                is Pick.Found -> visit(pick.listing, neededBy = name, depth = depth + 1)
                is Pick.Problem -> problems += pick.problem
            }
        }
        visiting.removeAt(visiting.lastIndex)
        val replaces = context.installed.firstOrNull { it.id == id }
        // Never backwards: putting an older listing over a newer installed version is not something a plan does.
        if (replaces != null && listing.version < replaces.version) {
            problems += PlanProblem.Older(name, replaces.version, listing.version)
            return
        }
        planned[id] = PlanStep(listing, neededBy, replaces = replaces)
    }

    private sealed interface Pick {
        data class Found(val listing: PlanListing) : Pick
        data class Problem(val problem: PlanProblem) : Pick
    }

    /**
     * The listing that fills [relation]: from the requiring package's own source first, then Folio's, and the newest
     * version within that. Past those two, only when exactly one other source the person added offers it: when two
     * do, which one they meant is theirs to say, so the plan stops rather than taking whichever lists a higher
     * version (a source could publish one to win). Never a supporter-only listing, an app of its own, or a listing
     * from an unsigned local source unless the package that needs it came from that same source.
     */
    private fun choose(relation: PackageRelation, neededBy: String, prefer: String): Pick {
        chosen[relation.id]?.takeIf { it.unavailable == null && it.listing.manifest != null && relation.matches(it.version) }
            ?.let { return Pick.Found(it) }
        val fits = listings.filter { it.id == relation.id && it.listing.manifest != null && relation.matches(it.version) }
        if (fits.isEmpty()) return Pick.Problem(PlanProblem.NotInSources(relation, neededBy))
        val usable = fits.filter { it.unavailable == null }
        if (usable.isEmpty()) return Pick.Problem(PlanProblem.Unavailable(relation, neededBy, fits.first().unavailable.orEmpty()))
        val notApps = usable.filter { PackageKind.EXTERNAL_APP !in it.listing.manifest!!.kinds }
        if (notApps.isEmpty()) return Pick.Problem(PlanProblem.ExternalApp(relation, neededBy, usable.first().name))
        val open = notApps.filter { it.sourceKind != Source.Kind.SUPPORTER }
        if (open.isEmpty()) return Pick.Problem(PlanProblem.SupporterOnly(relation, neededBy, notApps.first().sourceLabel))
        // Something that can't be downloaded is no use; Folio's own packages come from inside the app and need no link.
        val downloadable = open.filter { it.sourceKind == Source.Kind.BUILT_IN || it.listing.installable }
        if (downloadable.isEmpty()) return Pick.Problem(PlanProblem.NotInSources(relation, neededBy))
        downloadable.filter { it.sourceUrl == prefer }.maxByOrNull { it.version }?.let { return Pick.Found(it) }
        downloadable.filter { it.sourceKind == Source.Kind.BUILT_IN }.maxByOrNull { it.version }?.let { return Pick.Found(it) }
        // Unsigned and served from the phone: fine for the package that came from there, never picked for another.
        val others = downloadable.filter { it.sourceKind != Source.Kind.LOCAL_DEV }
        if (others.isEmpty()) return Pick.Problem(PlanProblem.NotInSources(relation, neededBy))
        val sources = others.map { it.sourceUrl }.distinct()
        if (sources.size > 1) {
            return Pick.Problem(PlanProblem.Ambiguous(relation, neededBy, sources.map { url -> others.first { it.sourceUrl == url }.sourceLabel }))
        }
        return Pick.Found(others.maxBy { it.version })
    }

    /** What the phone would hold once the plan is on, as records the compatibility checks read. */
    private fun after(except: String): List<InstalledPackage> =
        staying.filter { it.id != except && it.id !in planned } + planned.values.filter { it.id != except }.map { step ->
            InstalledPackage(step.id, step.listing.version, step.name, InstalledPackage.Origin.FOLIO_SOURCE, step.listing.sourceUrl, 0, emptyList())
        }

    /**
     * Every step checked against the phone as it will be with the whole plan on: a conflict with another step, or
     * with something staying, stops the plan and names both. Needs are left out here; the walk above already said why
     * a dependency could not be found.
     */
    private fun checkPlan() {
        for (step in planned.values) {
            val manifest = step.listing.listing.manifest ?: continue
            val ctx = CompatContext(context.capabilities, context.folioVersion, after(step.id), context.hasTweak, context.screens, context.androidSdk, context.folioPackage)
            val checks = PackageCompatibility.check(manifest, ctx, builtIn = step.listing.sourceKind == Source.Kind.BUILT_IN)
                .filter { it !is CompatCheck.Needs }
            for (check in checks.filter { it.state == CompatState.BLOCKED }) {
                when (check) {
                    is CompatCheck.Replaces -> problems += PlanProblem.Conflict(step.name, check.installed!!.name)
                    is CompatCheck.Breaks -> check.broken.forEach { broken ->
                        // An update of what is on the phone fixes it when that version is past the step's `breaks`.
                        val fixed = broken.id !in planned && updateFor(broken) { newer ->
                            (manifest.breaks + manifest.conflicts).none { it.id == broken.id && it.matches(newer.version) }
                        }
                        problems += if (fixed) PlanProblem.UpdateFirst(broken.name, step.name) else PlanProblem.Conflict(step.name, "${broken.name} ${broken.version}")
                    }
                    else -> (PackageCompatibility.verdict(checks) as? CompatVerdict.CannotInstall)?.let {
                        problems += PlanProblem.CannotInstall(step.id, step.name, it)
                    }
                }
            }
        }
        // Needs, against the versions the plan puts on: a step met by the version on the phone now, before a later
        // target replaced it, or a package staying that needs a version the plan updates away from.
        for (step in planned.values) {
            val manifest = step.listing.listing.manifest ?: continue
            for (relation in manifest.depends) {
                val next = planned[relation.id] ?: continue
                if (!relation.matches(next.listing.version)) problems += PlanProblem.Conflict(step.name, "${next.name} ${next.listing.version}")
            }
        }
        for (installed in staying.filter { it.enabled && it.id !in planned }) {
            val manifest = installedManifest(installed) ?: continue
            for (relation in manifest.depends) {
                val next = planned[relation.id] ?: continue
                if (!relation.matches(next.listing.version)) problems += PlanProblem.Conflict(installed.name, "${next.name} ${next.listing.version}")
            }
        }
        // The other way round: a package staying on the phone that says it can't sit beside one the plan puts on.
        for (installed in staying.filter { it.id !in planned }) {
            val manifest = installedManifest(installed) ?: continue
            for (step in planned.values) {
                fun hits(relations: List<PackageRelation>) = relations.any { it.id == step.id && it.matches(step.listing.version) }
                when {
                    hits(manifest.conflicts) -> problems += PlanProblem.Conflict(step.name, installed.name)
                    // It breaks the step: a newer version of it that no longer does is the update to get first.
                    hits(manifest.breaks) -> problems += if (updateFor(installed) { newer ->
                            newer.listing.manifest?.let { hits(it.breaks + it.conflicts) } == false
                        }) PlanProblem.UpdateFirst(installed.name, step.name) else PlanProblem.Conflict(step.name, installed.name)
                }
            }
        }
    }

    /**
     * Whether a source the person has lists a newer version of [installed] that [fits], one that could be got: not
     * pulled, readable, installable on this phone, and from the source it was installed from when it came from one. A package Folio ships or one
     * opened from a file names no source, so any of theirs counts.
     */
    private fun updateFor(installed: InstalledPackage, fits: (PlanListing) -> Boolean): Boolean {
        val from = installed.sourceUrl?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
        return listings.any { listing ->
            listing.id == installed.id && listing.version > installed.version && listing.unavailable == null &&
                listing.listing.manifest != null && (from == null || sameSource(from, listing.sourceUrl)) && fits(listing) &&
                // Only an update this phone could take: nothing it declares (a slot, an Android or Folio it needs) stops it.
                PackageCompatibility.verdict(listing.listing.manifest, context) !is CompatVerdict.CannotInstall
        }
    }

    /** A removal that would leave something staying without what it needs, unless the plan puts a fitting version back. */
    private fun checkRemovals() {
        if (removing.isEmpty()) return
        val left = after(except = "")
        for (installed in staying.filter { it.enabled && it.id !in planned }) {
            val manifest = installedManifest(installed) ?: continue
            for (relation in manifest.depends.filter { it.id in removing }) {
                if (left.none { it.id == relation.id && relation.matches(it.version) }) {
                    val gone = context.installed.firstOrNull { it.id == relation.id }?.name ?: relation.id
                    problems += PlanProblem.StillNeeded(gone, installed.name)
                }
            }
        }
    }
}
