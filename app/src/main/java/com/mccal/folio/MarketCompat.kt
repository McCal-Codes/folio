package com.mccal.folio

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mccal.folio.market.AndroidRelease
import com.mccal.folio.market.CompatCheck
import com.mccal.folio.market.CompatState
import com.mccal.folio.market.FolioMinor
import com.mccal.folio.market.InstalledPackage
import com.mccal.folio.market.Screen
import com.mccal.folio.market.stopsGet

/**
 * One line of the Compatibility card: how it came out, and the words for it. [args] fill the title, [detailArgs] the
 * detail. A line whose title says it all has no [detail].
 */
internal data class CompatLine(
    val state: CompatState,
    @StringRes val title: Int,
    @StringRes val detail: Int?,
    val args: List<String> = emptyList(),
    val detailArgs: List<String> = args,
    /** How to put a blocked line right when its [detail] doesn't already say; null otherwise. Only words: Folio has no action to run for these. */
    @StringRes val fix: Int? = null,
)

/**
 * What the package page says about whether a package works here, from the checks [com.mccal.folio.market.PackageCompatibility]
 * made: the same answer the installer refuses on. Tweak hosts are left out, since the note under the Get button already
 * says which tweak a package adds to and offers it.
 */
internal fun compatLines(checks: List<CompatCheck>): List<CompatLine> = checks.mapNotNull { check ->
    when (check) {
        is CompatCheck.Release -> when {
            check.state == CompatState.BLOCKED -> CompatLine(CompatState.BLOCKED, R.string.compat_needs_folio, R.string.compat_needs_folio_detail,
                listOf(check.needs.toString(), check.have.toString()))
            check.have != null -> CompatLine(CompatState.OK, R.string.compat_works, R.string.compat_works_detail, listOf(check.have.toString()))
            else -> null
        }
        // A script is code, and Folio doesn't run code from a source (ADR 0004), so a newer Folio is no answer for it.
        is CompatCheck.Kinds -> when {
            check.state != CompatState.BLOCKED -> null
            com.mccal.folio.market.PackageKind.SCRIPT in check.unsupported -> CompatLine(CompatState.BLOCKED, R.string.compat_no_scripts, R.string.compat_no_scripts_detail)
            else -> CompatLine(CompatState.BLOCKED, R.string.needs_a_newer_folio, R.string.compat_kind_detail, fix = R.string.compat_fix_update_folio)
        }
        is CompatCheck.Features ->
            if (check.state == CompatState.BLOCKED) CompatLine(CompatState.BLOCKED, R.string.needs_a_newer_folio, R.string.compat_features_detail, fix = R.string.compat_fix_update_folio) else null
        is CompatCheck.Hosts -> null
        is CompatCheck.Replaces -> check.installed?.let {
            CompatLine(CompatState.BLOCKED, R.string.compat_replaces, R.string.compat_replaces_detail, listOf(it.name))
        }
        // Folio itself: "Needs Folio 0.7.0 beta 9 or later", never "install it first".
        is CompatCheck.FolioNeeds -> if (check.state == CompatState.BLOCKED) {
            val floor = com.mccal.folio.market.FolioCore.floor(check.missing)
            val have = check.have?.let(com.mccal.folio.market.FolioCore::display).orEmpty()
            if (floor != null) CompatLine(CompatState.BLOCKED, R.string.compat_needs_folio_or_later, R.string.compat_needs_folio_detail,
                listOf(com.mccal.folio.market.FolioCore.display(floor)), listOf("", have))
            else CompatLine(CompatState.BLOCKED, R.string.needs_a_newer_folio, R.string.compat_features_detail)
        } else null
        is CompatCheck.Needs -> check.required.map { need ->
            if (need in check.missing) CompatLine(CompatState.BLOCKED, R.string.compat_needs_package, R.string.compat_needs_package_detail, listOf(need.id))
            else CompatLine(CompatState.OK, R.string.compat_needs_package, R.string.compat_have_package_detail, listOf(need.id))
        }.let { it.firstOrNull { line -> line.state == CompatState.BLOCKED } ?: it.firstOrNull() }
        is CompatCheck.Screens -> when {
            check.state == CompatState.OK -> CompatLine(CompatState.OK, R.string.compat_screens_both, R.string.compat_screens_both_detail)
            Screen.INNER in check.supported && Screen.COVER !in check.supported ->
                CompatLine(CompatState.NOTE, R.string.compat_screen_inner_only, R.string.compat_screen_inner_only_detail)
            Screen.COVER in check.supported && Screen.INNER !in check.supported ->
                CompatLine(CompatState.NOTE, R.string.compat_screen_cover_only, R.string.compat_screen_cover_only_detail)
            else -> null
        }
        is CompatCheck.Android -> check.have?.let { have ->
            val min = check.min
            val max = check.max
            val (title, args) = when {
                min != null && max != null -> R.string.compat_android_between to listOf(AndroidRelease.name(min), AndroidRelease.name(max))
                min != null -> R.string.compat_android_from to listOf(AndroidRelease.name(min))
                else -> R.string.compat_android_up_to to listOf(AndroidRelease.name(max ?: have))
            }
            val blocked = check.state == CompatState.BLOCKED
            CompatLine(check.state, title, if (blocked) R.string.compat_android_blocked_detail else R.string.compat_android_ok_detail,
                args, listOf(AndroidRelease.name(have)), fix = if (blocked) R.string.compat_fix_other_version else null)
        }
        // Only past the range: inside it, "Works with your Folio" already says enough.
        is CompatCheck.FolioRange -> check.have?.takeIf { check.state == CompatState.NOTE }?.let { have ->
            CompatLine(CompatState.NOTE, R.string.compat_folio_untried, R.string.compat_folio_untried_detail,
                listOf(FolioMinor.of(have).toString()), listOf(check.max.toString()))
        }
        is CompatCheck.Breaks -> check.broken.firstOrNull()?.let {
            CompatLine(CompatState.BLOCKED, R.string.compat_breaks, R.string.compat_breaks_detail, listOf(it.name, it.version.toString()), listOf(it.name))
        }
        // The same words on a listing, an install sheet and a package already on the phone: the title is the whole answer.
        is CompatCheck.Slot -> CompatLine(CompatState.BLOCKED, R.string.compat_exclusive_slot, null, fix = R.string.compat_fix_update_folio)
    }
}

/**
 * An installer's refusal, in the person's language where Folio has its own words for it: a package that declares an
 * exclusive slot ([CompatCheck.Slot]). Every other refusal is the installer's own reason, as before.
 */
internal fun failureReason(context: android.content.Context, result: com.mccal.folio.market.InstallResult.Failed): String =
    if (result.reason == com.mccal.folio.market.InstallResult.Reason.SLOT) context.getString(R.string.compat_exclusive_slot) else result.message

/**
 * What an installed package that is off says first. One Folio refuses now ([refused], a slot) says why in the same words
 * as everywhere else when nothing beside it does ([explained] false, as when a newer version's checks are shown), and
 * never that it was turned off after a crash: Try Again would only be refused.
 */
internal fun offTitle(installed: com.mccal.folio.market.InstalledPackage, refused: Boolean, explained: Boolean = true, needsCheck: Boolean = false): Int = when {
    // What Folio knows about it couldn't be read: it needs checking, whatever else is true.
    needsCheck -> R.string.market_needs_check
    refused -> if (explained) R.string.off else R.string.compat_exclusive_slot
    installed.offCause == com.mccal.folio.market.InstalledPackage.OffCause.PULLED -> R.string.pulled_by_its_source
    // Not from an approved developer: Try Again can't help, only a signed copy got again.
    installed.offCause == com.mccal.folio.market.InstalledPackage.OffCause.UNAPPROVED -> R.string.not_from_an_approved_developer
    installed.offCause == com.mccal.folio.market.InstalledPackage.OffCause.UNCHECKED -> R.string.market_needs_check
    else -> R.string.turned_off_after_a_crash
}

/** The one line a list row says about a package: why it can't be installed, or else a note worth reading. */
internal fun compatSummary(lines: List<CompatLine>): CompatLine? =
    lines.firstOrNull { it.state == CompatState.BLOCKED } ?: lines.firstOrNull { it.state == CompatState.NOTE }

internal fun compatBlocked(lines: List<CompatLine>): CompatLine? = lines.firstOrNull { it.state == CompatState.BLOCKED }

@Composable
private fun CompatLine.titleText() = stringResource(title, *args.toTypedArray())

@Composable
private fun CompatLine.detailText(): String? = detail?.let { stringResource(it, *detailArgs.toTypedArray()) }

/** The short form for a list row, a note under the name. */
@Composable
internal fun CompatLine.rowText() = titleText()

@Composable
internal fun CompatLine.rowColor(): Color = if (state == CompatState.BLOCKED) FolioColors.Warning else Color.White.copy(alpha = .55f)

/** The card on the package page: each line says what it means and whether it is fine, a note, or in the way. */
@Composable
internal fun CompatibilityCard(lines: List<CompatLine>, modifier: Modifier = Modifier) {
    if (lines.isEmpty()) return
    val blocked = compatBlocked(lines) != null
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(FolioRadius.GROUP.dp)).background(FolioColors.SheetSurface)
            .then(if (blocked) Modifier.border(1.dp, FolioColors.Warning, RoundedCornerShape(FolioRadius.GROUP.dp)) else Modifier)
            .padding(FolioSpace.LARGE.dp),
        verticalArrangement = Arrangement.spacedBy(FolioSpace.MEDIUM.dp),
    ) {
        lines.forEach { line ->
            // One item for a screen reader: the state, the title, the reason and the fix are read together.
            Row(Modifier.semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.Top) {
                val (icon, tint) = when (line.state) {
                    CompatState.OK -> Icons.Rounded.CheckCircle to FolioColors.Green
                    CompatState.NOTE -> Icons.Rounded.Info to Color.White.copy(alpha = .55f)
                    CompatState.BLOCKED -> Icons.Rounded.WarningAmber to FolioColors.Warning
                }
                // The icon is the pass or fail answer, so it is also said: colour and shape alone don't reach a screen reader.
                Icon(icon, contentDescription = stringResource(when (line.state) {
                    CompatState.OK -> R.string.compat_state_ok
                    CompatState.NOTE -> R.string.compat_state_note
                    CompatState.BLOCKED -> R.string.compat_state_blocked
                }), tint = tint, modifier = Modifier.size(20.dp))
                Column(Modifier.padding(start = FolioSpace.COMPACT.dp)) {
                    Text(line.titleText(), color = Color.White, fontSize = FolioType.SUBHEAD.sp)
                    line.detailText()?.let { Text(it, color = Color.White.copy(alpha = .55f), fontSize = FolioType.FOOTNOTE.sp) }
                    line.fix?.let { Text(stringResource(it), color = Color.White.copy(alpha = .75f), fontSize = FolioType.FOOTNOTE.sp, modifier = Modifier.testTag("compat-fix")) }
                }
            }
        }
    }
}

/**
 * What a newer listing of something already installed can be offered as. "Update" only when this Folio can put it on
 * as it is now; a newer version that needs a later Folio is said as that, never as an update the person taps and
 * then sees refused, and it isn't counted, announced or fetched in the background either.
 */
internal enum class UpdateOffer {
    /** Nothing newer than what is installed, or nothing installed. */
    NONE,
    UPDATE,
    /** Newer, but it needs a later Folio release or something this release can't do (`minFolio`, a capability, a kind). */
    NEEDS_NEWER_FOLIO,
    /** Newer, and stopped here for another reason: this Android, a conflict, a missing host. */
    CANNOT,
}

/**
 * Whether [entry] is an update the person can put on, given its [offer] ([MarketSession.updateOffer]): the one rule the
 * Installed tab's Updates and the update notice both read, so the list and the notice can't disagree. Besides
 * [UpdateOffer.UPDATE], the listing must not be pulled or marked broken here, not claim a built-in package's id, and not
 * need something this Folio lacks; Get refuses every one of those. Two sources listing one id still count: which one
 * the person meant is theirs to say. Automatic updates read this and then their own, stricter rule ([MarketAutoUpdate]).
 */
internal fun isUpdate(entry: MarketEntry, offer: UpdateOffer?): Boolean =
    offer == UpdateOffer.UPDATE && !entry.unavailable && entry.clash != MarketEntry.Impostor.BUILT_IN && entry.entry.needs.isEmpty()

/**
 * The updates on offer: what the Updates list shows, what Update All queues and what the update notice announces, from
 * one function so the three can't disagree. [isUpdate] for each listing, only from the source the package was
 * installed from ([fromInstalledSource]) and never from a listing whose id another source also uses, less the packages
 * whose updates the person ignores ([held], the switch on a package's page).
 *
 * A package from source A is never offered source B's listing of the same id, however much newer: that is another
 * author's package under the same name, and putting it on is a choice made on its own page, not an update.
 */
internal fun offeredUpdates(
    entries: List<MarketEntry>,
    installed: Map<String, InstalledPackage>,
    held: Set<String>,
    builtInIds: Set<String>,
    offerOf: (MarketEntry) -> UpdateOffer?,
): List<MarketEntry> = entries.filter { entry ->
    val from = installed[entry.id] ?: return@filter false
    entry.id !in held && entry.clash != MarketEntry.Impostor.ANOTHER_SOURCE &&
        fromInstalledSource(entry, from, builtInIds) && isUpdate(entry, offerOf(entry))
}

/**
 * Whether [entry] comes from the source [installed] was installed from, by the rule automatic updates use
 * ([MarketAutoUpdate.isCandidate]): the same source address, or, for a package built into Folio (which records no
 * source), Folio's own listing or Folio's tweaks source's copy standing in for it ([MarketAutoUpdate.standsInForBuiltIn]).
 * A package opened from a file came from no source, so no source offers it an update.
 */
internal fun fromInstalledSource(entry: MarketEntry, installed: InstalledPackage, builtInIds: Set<String>): Boolean {
    if (installed.origin != InstalledPackage.Origin.FOLIO_SOURCE) return false
    val from = installed.sourceUrl
    if (from == null || from == BUILT_IN_SOURCE_URL) {
        return entry.source.kind == com.mccal.folio.market.Source.Kind.BUILT_IN || MarketAutoUpdate.standsInForBuiltIn(entry, builtInIds)
    }
    return entry.source.kind != com.mccal.folio.market.Source.Kind.BUILT_IN &&
        com.mccal.folio.market.sameSource(from, entry.source.url)
}

/**
 * The updates that wait for a newer Folio: what the Updates list shows under "Waiting for Folio". The same listings
 * [offeredUpdates] would count if this Folio could put them on (from the installed source, not ignored, not pulled, no
 * name clash), one per package, the newest. They have no Update button and Update All skips them ([updateAllChanges]
 * reads only [offeredUpdates]); the version on the phone keeps working as it is.
 */
internal fun waitingForFolio(
    entries: List<MarketEntry>,
    installed: Map<String, InstalledPackage>,
    held: Set<String>,
    builtInIds: Set<String>,
    offerOf: (MarketEntry) -> UpdateOffer?,
): List<MarketEntry> = entries.filter { entry ->
    val from = installed[entry.id] ?: return@filter false
    offerOf(entry) == UpdateOffer.NEEDS_NEWER_FOLIO && entry.id !in held && !entry.unavailable && entry.clash == null &&
        fromInstalledSource(entry, from, builtInIds)
}.groupBy { it.id }.values.map { same -> same.maxBy { it.entry.version } }

/**
 * The Folio release a version waits for, as the Updates row says it ("0.7.1"), or null when the listing doesn't say (a
 * version this Folio can't read at all). From the same checks Get is refused on.
 */
internal fun folioNeeded(checks: List<CompatCheck>): String? {
    checks.filterIsInstance<CompatCheck.Release>().firstOrNull { it.state == CompatState.BLOCKED }?.let { return it.needs.toString() }
    return checks.filterIsInstance<CompatCheck.FolioNeeds>().firstOrNull { it.state == CompatState.BLOCKED }
        ?.let { com.mccal.folio.market.FolioCore.floor(it.missing) }?.let(com.mccal.folio.market.FolioCore::display)
}

/**
 * What Update All puts in the Review queue: an update for each package in [offered], the newest one when two sources
 * offer the same package. The queue then runs, checks and undoes them as it does any other batch.
 */
internal fun updateAllChanges(offered: List<MarketEntry>): List<com.mccal.folio.market.MarketQueue.QueuedChange> =
    offered.groupBy { it.id }.values.map { same -> same.maxBy { it.entry.version } }.map {
        com.mccal.folio.market.MarketQueue.QueuedChange(com.mccal.folio.market.MarketQueue.Op.UPDATE, it.id, it.name, it.listingKey)
    }

/** [queue] with every change in [changes] added, as Update All does; past [com.mccal.folio.market.MarketQueue.MAX] the rest wait. */
internal fun queueUpdateAll(
    queue: com.mccal.folio.market.MarketQueue,
    changes: List<com.mccal.folio.market.MarketQueue.QueuedChange>,
): com.mccal.folio.market.MarketQueue = changes.fold(queue) { q, change -> q.add(change) }

/**
 * Package pages read while Folio runs, by source, id and version, so an Updates row can quote what changed
 * ([updateChangelogLine]) and the page itself opens with its own words. The Updates list reads the pages of its rows; any other is here once it was opened.
 */
internal object MarketPagesRead {
    private const val MAX = 64
    private val pages = java.util.concurrent.ConcurrentHashMap<String, com.mccal.folio.market.Depiction>()

    private fun key(sourceUrl: String, id: String, version: com.mccal.folio.market.DebVersion) = "$sourceUrl\n$id@${version.text}"

    fun put(sourceUrl: String, id: String, version: com.mccal.folio.market.DebVersion, page: com.mccal.folio.market.Depiction) {
        if (pages.size >= MAX) pages.clear()
        pages[key(sourceUrl, id, version)] = page
    }

    fun get(sourceUrl: String, id: String, version: com.mccal.folio.market.DebVersion): com.mccal.folio.market.Depiction? =
        pages[key(sourceUrl, id, version)]

    internal fun clear() = pages.clear()
}

/** Longest changelog line an Updates row shows; the row cuts it to two lines as well. */
internal const val UPDATE_CHANGELOG_MAX = 160

/**
 * The first line of what the author says changed in [version], from a package page already read ([page]); null when
 * the page has no entry for exactly that version, so the row shows nothing extra rather than an older version's notes.
 */
internal fun updateChangelogLine(page: com.mccal.folio.market.Depiction?, version: com.mccal.folio.market.DebVersion, languages: List<String> = emptyList()): String? {
    val entry = page?.blocks.orEmpty().filterIsInstance<com.mccal.folio.market.DepictionBlock.Changelog>()
        .flatMap { it.entries }.firstOrNull { it.version == version } ?: return null
    val line = entry.notes.resolve(languages).lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: return null
    return if (line.length <= UPDATE_CHANGELOG_MAX) line else line.take(UPDATE_CHANGELOG_MAX - 1).trimEnd() + "\u2026"
}

/** [UpdateOffer] for a listing at [listing] when [installed] is on the phone, from the checks the installer refuses on. */
internal fun updateOffer(installed: com.mccal.folio.market.DebVersion?, listing: com.mccal.folio.market.DebVersion, checks: List<CompatCheck>): UpdateOffer {
    if (installed == null || listing <= installed) return UpdateOffer.NONE
    // The same answer Get is turned off on: a need the plan can fill, or a host it can add, still updates.
    if (!com.mccal.folio.market.PackageCompatibility.verdict(checks).stopsGet) return UpdateOffer.UPDATE
    val blocked = checks.filter { it.state == CompatState.BLOCKED }
    val needsFolio = blocked.any {
        it is CompatCheck.Release || it is CompatCheck.Features || it is CompatCheck.FolioNeeds ||
            (it is CompatCheck.Kinds && com.mccal.folio.market.PackageKind.SCRIPT !in it.unsupported)
    }
    return if (needsFolio) UpdateOffer.NEEDS_NEWER_FOLIO else UpdateOffer.CANNOT
}
