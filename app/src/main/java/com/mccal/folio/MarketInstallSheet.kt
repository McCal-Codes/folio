package com.mccal.folio

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Power
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mccal.folio.market.CompatCheck
import com.mccal.folio.market.CompatState
import com.mccal.folio.market.IndexPackage
import com.mccal.folio.market.PackageCompatibility
import com.mccal.folio.market.stopsGet
import com.mccal.folio.market.PackageSafety
import com.mccal.folio.market.PlanStep
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics

/**
 * What you agree to before a package is applied: what it changes, what it can't reach, and where it came from.
 *
 * Everything here is read from the manifest, so it says the same thing whoever wrote the package. Nothing has been
 * applied when this is on screen; Get is the first moment anything changes.
 */
@Composable
internal fun MarketInstallSheet(
    entry: IndexPackage, builtIn: Boolean, onGet: () -> Unit, onCancel: () -> Unit,
    host: HostTweak? = null, onGetHost: () -> Unit = {}, checks: List<CompatCheck> = emptyList(),
    alsoInstalls: List<PlanStep> = emptyList(), blocked: List<String> = emptyList(), onQueue: (() -> Unit)? = null,
    /** The version on the phone when this is an update to it, so the sheet says Update and from what to what. */
    updatingFrom: String? = null,
) {
    val manifest = entry.manifest ?: return
    val context = androidx.compose.ui.platform.LocalContext.current
    // Everything Get fetches counts, the packages it also installs included; what is built in downloads nothing.
    val onMobile by rememberMeteredNetwork()
    val download = planDownload(entry.size, builtIn, alsoInstalls)
    MarketInstallSheet(
        manifest = manifest,
        origin = InstallOrigin(
            line = stringResource(if (builtIn) R.string.built_into_folio_so_there_s_nothing_to else R.string.downloaded_from_a_source_you_added),
            provenance = entry.provenance?.let { stringResource(R.string.built_from_1_s_2_s, it.repo, it.commit) },
            checksum = entry.sha256,
        ),
        onGet = onGet,
        onCancel = onCancel,
        host = host,
        onGetHost = onGetHost,
        checks = checks,
        alsoInstalls = alsoInstalls,
        blocked = blocked,
        onQueue = onQueue,
        updatingFrom = updatingFrom,
        downloadBytes = download?.bytes,
        downloadSizeComplete = download?.complete ?: true,
        onMobileData = download != null && onMobile,
    )
}

/** Where a package came from, in the words the sheet shows. */
internal data class InstallOrigin(
    val line: String,
    val provenance: String? = null,
    val checksum: String? = null,
    /** Shown in amber when there's something to be careful about, like a file nobody signed. */
    val warning: String? = null,
)

/** The tweak a package is an add-on to ([com.mccal.folio.market.PackageKind.hostTweak]), and whether it's on the phone. */
internal data class HostTweak(val id: String, val name: String, val onPhone: Boolean)

/** "Works with Flipbook": the package is an add-on, and this is the tweak it adds to. */
@Composable
internal fun WorksWithChip(host: HostTweak, modifier: Modifier = Modifier) {
    Row(
        modifier.clip(RoundedCornerShape(FolioRadius.CARD.dp)).background(FolioColors.Teal.copy(alpha = .2f))
            .padding(horizontal = FolioSpace.SMALL.dp, vertical = FolioSpace.HAIR.dp).testTag("works-with"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Power, contentDescription = null, tint = FolioColors.Teal, modifier = Modifier.size(14.dp))
        Text(stringResource(R.string.works_with_1_s, host.name), color = FolioColors.Teal, fontSize = FolioType.FOOTNOTE.sp,
            modifier = Modifier.padding(start = FolioSpace.TINY.dp))
    }
}

/**
 * Said before Get rather than after it fails: the tweak this add-on needs isn't on the phone, so Get is off and this
 * offers the tweak instead. [onGetHost] opens the tweak's own listing, or adds the tweak back.
 */
@Composable
internal fun NeedsHostNote(host: HostTweak, packageName: String, onGetHost: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(FolioRadius.CARD.dp)).background(FolioColors.Warning.copy(alpha = .14f))
            .padding(horizontal = FolioSpace.COMFY.dp, vertical = FolioSpace.SMALL.dp).testTag("needs-host"),
    ) {
        Text(stringResource(R.string.needs_1_s_get_1_s_first_then_2_s_adds_an, host.name, packageName),
            color = FolioColors.Warning, fontSize = FolioType.FOOTNOTE.sp, modifier = Modifier.padding(top = FolioSpace.TINY.dp))
        Text(
            stringResource(R.string.get_tweak, host.name),
            color = LocalAccent.current.ink, fontSize = FolioType.SUBHEAD.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clip(RoundedCornerShape(FolioRadius.CARD.dp))
                .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onGetHost)
                .heightIn(min = FolioRow.ACTION.dp).wrapContentHeight(),
        )
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun MarketInstallSheet(
    manifest: com.mccal.folio.market.PackageManifest,
    origin: InstallOrigin,
    onGet: () -> Unit,
    onCancel: () -> Unit,
    host: HostTweak? = null,
    onGetHost: () -> Unit = {},
    /** What [com.mccal.folio.market.PackageCompatibility] made of this package here: the sheet and the installer read one answer. */
    checks: List<CompatCheck> = emptyList(),
    /** The dependencies Get adds, from sources the person already has ([com.mccal.folio.market.DependencyPlan]). */
    alsoInstalls: List<PlanStep> = emptyList(),
    /** Why the plan can't go ahead, one sentence each. Get is off while there is anything here. */
    blocked: List<String> = emptyList(),
    /** Adds it to the queue instead of getting it now. Null where there is no queue (a file someone opened). */
    onQueue: (() -> Unit)? = null,
    /** The version on the phone when this is an update to it: the sheet says Update, and "1.0.0 → 1.0.1". */
    updatingFrom: String? = null,
    /** What Get downloads, when that is known; with [onMobileData] the sheet says so before anything is fetched. */
    downloadBytes: Long? = null,
    /** False when something in the plan lists no size: [downloadBytes] is then the least it downloads. */
    downloadSizeComplete: Boolean = true,
    onMobileData: Boolean = false,
) {
    val safety = PackageSafety.of(manifest)
    val name = manifest.name.english
    val verdict = remember(checks) { PackageCompatibility.verdict(checks) }
    val hostMissing = host != null && !host.onPhone
    // Off while something is in the way, whatever it is; a missing host tweak is off too, and has its own note.
    val getOff = hostMissing || verdict.stopsGet || blocked.isNotEmpty()
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = FolioSpace.XL.dp).testTag("market-install-sheet")) {
        // An update says so: what changes on the phone is the version, from what is on now to this one.
        Text(stringResource(if (updatingFrom != null) R.string.update_1_s else R.string.get_1_s, name), color = Color.White, fontSize = FolioType.TITLE3.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = FolioSpace.TINY.dp).testTag("market-install-title"))
        Text(
            if (updatingFrom != null) "${manifest.author.name.english} · $updatingFrom → ${manifest.version}"
            else stringResource(R.string.text_1_s_version_2_s, manifest.author.name.english, manifest.version.toString()),
            color = Color.White.copy(alpha = .55f), fontSize = FolioType.COMPACT.sp, modifier = Modifier.padding(bottom = FolioSpace.MEDIUM.dp),
        )
        host?.let { WorksWithChip(it, Modifier.padding(bottom = FolioSpace.SMALL.dp)) }
        if (hostMissing) NeedsHostNote(host!!, name, onGetHost, Modifier.padding(bottom = FolioSpace.MEDIUM.dp))
        // Why it can't be had, or what to know first. Lines that are simply fine are left to the package page.
        val said = compatLines(checks).filter { it.state != CompatState.OK }
        if (said.isNotEmpty()) CompatibilityCard(said, Modifier.padding(bottom = FolioSpace.MEDIUM.dp).testTag("install-compat"))
        if (blocked.isNotEmpty()) {
            Column(
                Modifier.padding(bottom = FolioSpace.MEDIUM.dp).fillMaxWidth().clip(RoundedCornerShape(FolioRadius.CARD.dp))
                    .background(FolioColors.Warning.copy(alpha = .14f)).padding(FolioSpace.COMFY.dp).testTag("install-blocked"),
                verticalArrangement = Arrangement.spacedBy(FolioSpace.TINY.dp),
            ) {
                blocked.forEach { Text(it, color = FolioColors.Warning, fontSize = FolioType.FOOTNOTE.sp) }
            }
        }
        // Said before Get, because it's part of deciding: the author declared AI helped make this.
        manifest.aiAssisted?.let { ai ->
            Row(Modifier.padding(bottom = FolioSpace.MEDIUM.dp).testTag("install-ai-assisted"), verticalAlignment = Alignment.Top) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = Color.White.copy(alpha = .55f), modifier = Modifier.size(16.dp).padding(top = FolioSpace.HAIR.dp))
                Column(Modifier.padding(start = FolioSpace.SMALL.dp)) {
                    Text(stringResource(R.string.made_with_help_from_ai_1_s, ai.tools.joinToString()), color = Color.White.copy(alpha = .85f), fontSize = FolioType.COMPACT.sp)
                    ai.note?.let { Text(it.english, color = Color.White.copy(alpha = .55f), fontSize = FolioType.FOOTNOTE.sp) }
                }
            }
        }

        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(FolioRadius.CARD.dp)).background(FolioColors.SheetSurface).padding(FolioSpace.COMFY.dp)) {
            Icon(Icons.Rounded.Shield, contentDescription = null, tint = FolioColors.Green, modifier = Modifier.size(20.dp))
            Text(safety.summary, color = Color.White.copy(alpha = .85f), fontSize = FolioType.FOOTNOTE.sp, modifier = Modifier.padding(start = FolioSpace.COMPACT.dp))
        }

        // What comes with it, said before Get: Folio adds nothing the person hasn't seen named here.
        if (alsoInstalls.isNotEmpty() && blocked.isEmpty()) {
            SheetHeading(stringResource(R.string.also_installs))
            SheetGroup(Modifier.testTag("install-also")) {
                Column(Modifier.padding(FolioSpace.COMFY.dp), verticalArrangement = Arrangement.spacedBy(FolioSpace.SNUG.dp)) {
                    alsoInstalls.forEach { step ->
                        Column(Modifier.semantics(mergeDescendants = true) {}) {
                            Text("${step.name} ${step.listing.version}", color = Color.White, fontSize = FolioType.SUBHEAD.sp)
                            Text(
                                listOfNotNull(step.neededBy?.let { stringResource(R.string.market_1_s_needs_it, it) }, step.listing.sourceLabel).joinToString(" · "),
                                color = Color.White.copy(alpha = .55f), fontSize = FolioType.FOOTNOTE.sp,
                            )
                        }
                    }
                }
            }
            Text(
                stringResource(R.string.market_also_installs_note),
                color = Color.White.copy(alpha = .55f), fontSize = FolioType.FOOTNOTE.sp,
                modifier = Modifier.padding(start = FolioSpace.LARGE.dp, end = FolioSpace.LARGE.dp, top = FolioSpace.TINY.dp),
            )
        }

        SheetGroupLabel(stringResource(if (safety.changes.isEmpty()) R.string.changes else R.string.what_it_changes))
        SheetGroup {
            Column(Modifier.padding(FolioSpace.COMFY.dp), verticalArrangement = Arrangement.spacedBy(FolioSpace.SNUG.dp)) {
                if (safety.changes.isEmpty()) {
                    Line(Icons.Rounded.Check, FolioColors.Green, stringResource(R.string.how_folio_looks_and_nothing_else))
                } else {
                    safety.changes.forEach { Line(Icons.Rounded.Check, FolioColors.Warning, it) }
                }
            }
        }

        SheetGroupLabel(stringResource(R.string.what_it_can_t_reach))
        SheetGroup {
            Column(Modifier.padding(FolioSpace.COMFY.dp), verticalArrangement = Arrangement.spacedBy(FolioSpace.SNUG.dp)) {
                safety.cannotAccess.forEach { Line(Icons.Rounded.Close, Color.White.copy(alpha = .45f), it) }
            }
        }

        SheetGroupLabel(stringResource(R.string.where_it_came_from))
        SheetGroup {
            Column(Modifier.padding(FolioSpace.COMFY.dp), verticalArrangement = Arrangement.spacedBy(FolioSpace.TINY.dp)) {
                origin.warning?.let {
                    Text(it, color = FolioColors.Warning, fontSize = FolioType.COMPACT.sp)
                }
                Text(origin.line, color = Color.White.copy(alpha = .85f), fontSize = FolioType.COMPACT.sp)
                origin.provenance?.let { Text(it, color = Color.White.copy(alpha = .55f), fontSize = FolioType.FOOTNOTE.sp) }
                origin.checksum?.let {
                    Text(stringResource(R.string.checksum_1_s, it.take(16)), color = Color.White.copy(alpha = .55f), fontSize = FolioType.FOOTNOTE.sp)
                }
            }
        }

        // The sheet is the one step before the download starts, so the warning sits here: Get goes ahead, Cancel waits for Wi-Fi.
        val size = meteredSizeText(androidx.compose.ui.platform.LocalContext.current, downloadBytes)
        when {
            !onMobileData -> null
            downloadSizeComplete -> size?.let { stringResource(R.string.market_mobile_data_warning, it) }
            size != null -> stringResource(R.string.market_mobile_data_warning_at_least, size)
            else -> stringResource(R.string.market_mobile_data_warning_unsized)
        }?.let {
            Text(it, color = FolioColors.Warning, fontSize = FolioType.COMPACT.sp,
                modifier = Modifier.padding(top = FolioSpace.MEDIUM.dp).semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite }.testTag("market-metered"))
        }
        Spacer(Modifier.height(16.dp))
        val extras = alsoInstalls.size.takeIf { blocked.isEmpty() } ?: 0
        val getName = when {
            extras > 0 -> pluralStringResource(R.plurals.market_get_1_s_and_n_it_needs, extras, name, extras)
            updatingFrom != null -> stringResource(R.string.update_1_s, name)
            else -> stringResource(R.string.get_1_s, name)
        }
        // Three buttons can't always share a line on a cover screen or at a large text size: Get drops below rather than clipping.
        androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, itemVerticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.cancel),
                color = LocalAccent.current.ink, fontSize = FolioType.CALLOUT.sp,
                modifier = Modifier.clip(RoundedCornerShape(FolioRadius.CARD.dp)).clickable(onClick = onCancel)
                    .heightIn(min = FolioRow.ACTION.dp).wrapContentHeight().padding(horizontal = FolioSpace.LARGE.dp, vertical = FolioSpace.MEDIUM.dp),
            )
            if (onQueue != null) {
                Text(
                    stringResource(R.string.add_to_queue),
                    color = LocalAccent.current.ink.copy(alpha = if (getOff) .4f else 1f), fontSize = FolioType.CALLOUT.sp,
                    modifier = Modifier.clip(RoundedCornerShape(FolioRadius.CARD.dp))
                        .clickable(enabled = !getOff, role = androidx.compose.ui.semantics.Role.Button, onClickLabel = stringResource(R.string.add_1_s_to_the_queue, name), onClick = onQueue)
                        .heightIn(min = FolioRow.ACTION.dp).wrapContentHeight().padding(horizontal = FolioSpace.MEDIUM.dp, vertical = FolioSpace.MEDIUM.dp)
                        .testTag("market-install-queue"),
                )
            }
            // Off while the tweak it adds to is missing: the note above says why, and offers the tweak.
            Text(
                when {
                    extras > 0 -> stringResource(R.string.market_get_n, extras + 1)
                    updatingFrom != null -> stringResource(R.string.update)
                    else -> stringResource(R.string.get)
                },
                color = Color.White.copy(alpha = if (getOff) .4f else 1f), fontSize = FolioType.CALLOUT.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(FolioRadius.CARD.dp))
                    .background(if (getOff) Color.White.copy(alpha = .12f) else LocalAccent.current.fill)
                    .clickable(enabled = !getOff, onClickLabel = getName, onClick = onGet)
                    .heightIn(min = FolioRow.ACTION.dp).wrapContentHeight().padding(horizontal = 22.dp, vertical = FolioSpace.MEDIUM.dp)
                    .testTag("market-install-confirm"),
            )
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun Line(icon: androidx.compose.ui.graphics.vector.ImageVector, tint: Color, text: String) {
    Row(verticalAlignment = Alignment.Top) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp).padding(top = FolioSpace.HAIR.dp))
        Text(text, color = Color.White.copy(alpha = .85f), fontSize = FolioType.COMPACT.sp, modifier = Modifier.padding(start = FolioSpace.SMALL.dp))
    }
}
