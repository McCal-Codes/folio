package com.mccal.folio

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mccal.folio.market.FeaturedStyle

/** One card's row: a glyph, a short heading and one sentence. */
private class GuideRow(val icon: ImageVector, @StringRes val title: Int, @StringRes val body: Int)

/** One card of the guide. [map] pairs an iOS word with Folio's, for the "Coming from iOS?" card. */
private class GuideCard(@StringRes val title: Int, @StringRes val lead: Int?, val rows: List<GuideRow>, val map: List<Pair<Int, Int>> = emptyList())

/**
 * The four cards, in the words McCal approved in the Mockup Lab's `market-guide` scene (24 Nov 2026). Every sentence
 * says something the Market already does: signed lists from every source but the built-in one, and checksums on each
 * download (RepoClient), a changed key stops and asks (RefreshResult.NeedsTrust), Android asks before an app installs
 * (MarketApkInstall), a package that needs another is named first (CompatCheck.Needs), Undo after getting or updating a
 * Folio package but not after Remove or an app install (MarketScreen's announce and remove), and two crashes within a
 * minute of a change start that package off (PackageSafeMode.noteCrash).
 */
private val GUIDE_CARDS = listOf(
    GuideCard(R.string.market_guide_what_title, R.string.market_guide_what_lead, listOf(
        GuideRow(Icons.Rounded.Tune, R.string.market_guide_tweaks_title, R.string.market_guide_tweaks_body),
        GuideRow(Icons.Rounded.Palette, R.string.market_guide_looks_title, R.string.market_guide_looks_body),
        GuideRow(Icons.Rounded.Apps, R.string.market_guide_apps_title, R.string.market_guide_apps_body),
        GuideRow(Icons.Rounded.Bolt, R.string.market_guide_live_title, R.string.market_guide_live_body),
    )),
    GuideCard(R.string.market_guide_sources_title, R.string.market_guide_sources_lead, listOf(
        GuideRow(Icons.Rounded.VerifiedUser, R.string.market_guide_checked_title, R.string.market_guide_checked_body),
        GuideRow(Icons.Rounded.Key, R.string.market_guide_trust_title, R.string.market_guide_trust_body),
        GuideRow(Icons.Rounded.Group, R.string.market_guide_others_title, R.string.market_guide_others_body),
    )),
    GuideCard(R.string.market_guide_get_title, null, listOf(
        GuideRow(Icons.Rounded.Download, R.string.get, R.string.market_guide_get_body),
        GuideRow(Icons.Rounded.Refresh, R.string.updates, R.string.market_guide_updates_body),
        GuideRow(Icons.Rounded.Link, R.string.market_guide_needs_title, R.string.market_guide_needs_body),
        GuideRow(Icons.AutoMirrored.Rounded.Undo, R.string.undo, R.string.market_guide_undo_body),
    )),
    GuideCard(R.string.market_guide_ios_title, R.string.market_guide_ios_lead, listOf(
        GuideRow(Icons.Rounded.Shield, R.string.market_guide_nojb_title, R.string.market_guide_nojb_body),
        GuideRow(Icons.Rounded.Info, R.string.market_guide_diff_title, R.string.market_guide_diff_body),
    ), map = listOf(
        R.string.market_guide_sileo to R.string.market_guide_the_market,
        R.string.market_guide_repos to R.string.sources,
        R.string.market_guide_tweaks_title to R.string.packages,
        R.string.market_guide_respring to R.string.market_guide_respring_folio,
    )),
)

/**
 * The Market's guide: four cards on what a package is, where packages come from, Get/update/undo, and a page for
 * people coming from Sileo on iOS, in the spirit of Sileo's own first run. Every card has "I know this, skip".
 *
 * The first open ([MarketGuideMode.FULL]) ends on "Choose how Featured looks", the welcome's old second step; opened
 * again from Featured it ends on Done. Back steps back a card, and on the first card closes a guide that was reopened.
 * Cards slide 24 dp and fade; under Reduce Motion they only crossfade. Nothing flashes. Each card scrolls, so the cover
 * screen at the largest text keeps its buttons in view (A11Y-12).
 */
@Composable
internal fun MarketIntroduction(mode: MarketGuideMode, style: FeaturedStyle, onStyle: (FeaturedStyle) -> Unit, onDone: () -> Unit) {
    var step by rememberSaveable(mode) { mutableIntStateOf(0) }
    val styleStep = mode.asksStyle && step == MarketGuideMode.CARDS_COUNT
    val last = step == mode.steps - 1
    BackHandler(enabled = step > 0 || mode == MarketGuideMode.REOPENED) { if (step > 0) step-- else onDone() }
    val reduceMotion = LocalReduceMotion.current
    val nudge = with(LocalDensity.current) { 24.dp.roundToPx() }
    Column(Modifier.fillMaxSize().background(Color.Black).windowInsetsPadding(WindowInsets.safeDrawing)
        .padding(horizontal = FolioSpace.XXL.dp, vertical = FolioSpace.LARGE.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.widthIn(max = 520.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (step > 0) LinkButton(stringResource(R.string.back), tag = "market-guide-back") { step-- }
            Spacer(Modifier.weight(1f))
            if (!styleStep) LinkButton(stringResource(R.string.market_guide_skip), clickLabel = stringResource(R.string.skip_the_guide),
                tag = "market-guide-skip", onClick = onDone)
        }
        // Back slides the other way; Reduce Motion turns both into a plain crossfade (A11Y: no slides).
        AnimatedContent(step, Modifier.weight(1f).widthIn(max = 520.dp).fillMaxWidth(), label = "market guide",
            transitionSpec = {
                val time = 240
                if (reduceMotion) return@AnimatedContent fadeIn(tween(time)) togetherWith fadeOut(tween(time))
                val forward = targetState > initialState
                (slideInHorizontally(tween(time)) { if (forward) nudge else -nudge } + fadeIn(tween(time))) togetherWith
                    (slideOutHorizontally(tween(time)) { if (forward) -nudge else nudge } + fadeOut(tween(time)))
            }) { shown ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = FolioSpace.LARGE.dp)) {
                    if (mode.asksStyle && shown == MarketGuideMode.CARDS_COUNT) StyleStep(style, onStyle, shown, mode.steps)
                    else Card(GUIDE_CARDS[shown], shown, mode.steps)
                }
            }
        }
        Column(Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(top = FolioSpace.SMALL.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val label = when {
                styleStep -> R.string.open_the_market
                last -> R.string.done
                else -> R.string.continue_choice
            }
            FolioButton(stringResource(label), onClick = { if (last) onDone() else step++ }, modifier = Modifier.fillMaxWidth(),
                tag = "market-introduction-next")
            // The dots repeat the "n of m" line, so TalkBack skips them. Both count every step, the style choice too.
            Row(Modifier.padding(top = FolioSpace.MEDIUM.dp).clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(FolioSpace.SMALL.dp)) {
                repeat(mode.steps) { index ->
                    Box(Modifier.size(7.dp).clip(CircleShape).background(Color.White.copy(alpha = if (index == step) 1f else .3f)))
                }
            }
        }
    }
}

/** A text button in the accent, 48 dp tall at least (A11Y-1): Back on the left, "I know this, skip" on the right. */
@Composable
private fun LinkButton(text: String, tag: String, clickLabel: String? = null, onClick: () -> Unit) {
    Text(text, color = LocalAccent.current.ink, fontSize = FolioType.CALLOUT.sp,
        modifier = Modifier.clip(RoundedCornerShape(FolioRadius.CONTROL.dp))
            .clickable(role = Role.Button, onClickLabel = clickLabel, onClick = onClick)
            .heightIn(min = FolioTouch.MIN.dp).padding(horizontal = FolioSpace.MEDIUM.dp, vertical = FolioSpace.MEDIUM.dp)
            .testTag(tag))
}

@Composable
private fun Card(card: GuideCard, index: Int, total: Int) {
    StepCount(index, total)
    Title(stringResource(card.title))
    card.lead?.let {
        Text(stringResource(it), color = Color.White.copy(alpha = .75f), fontSize = FolioType.BODY.sp,
            modifier = Modifier.padding(bottom = FolioSpace.LARGE.dp))
    }
    if (card.map.isNotEmpty()) WordMap(card.map)
    for (row in card.rows) FeatureRow(row)
}

/** Sileo's words beside Folio's, one pair a row; TalkBack reads each pair as one item ("Repos, Sources"). */
@Composable
private fun WordMap(pairs: List<Pair<Int, Int>>) {
    Column(Modifier.fillMaxWidth().padding(bottom = FolioSpace.MEDIUM.dp).clip(RoundedCornerShape(FolioRadius.GROUP.dp))
        .background(FolioColors.SheetSurface).padding(horizontal = FolioSpace.COMFY.dp, vertical = FolioSpace.TINY.dp)) {
        pairs.forEachIndexed { i, (ios, folio) ->
            Row(Modifier.fillMaxWidth().padding(vertical = FolioSpace.COMPACT.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.Top) {
                Text(stringResource(ios), color = Color.White.copy(alpha = .6f), fontSize = FolioType.SUBHEAD.sp, modifier = Modifier.weight(1f))
                Text(stringResource(folio), color = Color.White, fontSize = FolioType.SUBHEAD.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(2f).padding(start = FolioSpace.COMPACT.dp))
            }
            if (i < pairs.lastIndex) Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = .1f)))
        }
    }
}

/** One of a card's rows: a glyph in the accent, a heading TalkBack can jump between, and one sentence. */
@Composable
private fun FeatureRow(row: GuideRow) {
    Row(Modifier.fillMaxWidth().padding(vertical = FolioSpace.COMPACT.dp), verticalAlignment = Alignment.Top) {
        Icon(row.icon, contentDescription = null, tint = LocalAccent.current.ink, modifier = Modifier.padding(top = FolioSpace.HAIR.dp).size(30.dp))
        Column(Modifier.padding(start = FolioSpace.LARGE.dp).weight(1f)) {
            Text(stringResource(row.title), color = Color.White, fontSize = FolioType.BODY.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.semantics { heading() })
            Text(stringResource(row.body), color = Color.White.copy(alpha = .7f), fontSize = FolioType.SUBHEAD.sp,
                modifier = Modifier.padding(top = FolioSpace.HAIR.dp))
        }
    }
}

/** "2 OF 5" above a step's title: the same count as the dots, read out as the step changes, without moving focus. */
@Composable
private fun StepCount(index: Int, total: Int) {
    Text(stringResource(R.string.count_of_total, index + 1, total).uppercase(),
        color = Color.White.copy(alpha = .55f), fontSize = FolioType.FOOTNOTE.sp, letterSpacing = .5.sp,
        modifier = Modifier.padding(bottom = FolioSpace.TINY.dp).semantics { liveRegion = LiveRegionMode.Polite })
}

/** The first open's last step, the welcome's old second one: how Featured should look. */
@Composable
private fun StyleStep(style: FeaturedStyle, onStyle: (FeaturedStyle) -> Unit, index: Int, total: Int) {
    StepCount(index, total)
    Title(stringResource(R.string.choose_how_featured_looks))
    Text(stringResource(R.string.you_can_change_this_any_time_in_the), color = Color.White.copy(alpha = .75f), fontSize = FolioType.CALLOUT.sp)
    Spacer(Modifier.height(FolioSpace.LARGE.dp))
    for (option in FeaturedStyle.entries) {
        StyleCard(option, chosen = option == style) { onStyle(option) }
        Spacer(Modifier.height(FolioSpace.COMPACT.dp))
    }
}

@Composable
private fun Title(text: String) {
    Text(text, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(bottom = FolioSpace.COMPACT.dp).semantics { heading() })
}

@Composable
private fun StyleCard(option: FeaturedStyle, chosen: Boolean, onChoose: () -> Unit) {
    val name = stringResource(option.label)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(FolioRadius.GROUP.dp)).background(FolioColors.SheetSurface)
            .border(if (chosen) 2.dp else 0.dp, if (chosen) LocalAccent.current.ink else Color.Transparent, RoundedCornerShape(FolioRadius.GROUP.dp))
            .clickable(role = Role.RadioButton, onClickLabel = name, onClick = onChoose)
            .padding(FolioSpace.COMFY.dp),
    ) {
        Text(name, color = Color.White, fontSize = FolioType.BODY.sp, fontWeight = FontWeight.Medium)
        Text(stringResource(option.description), color = Color.White.copy(alpha = .7f), fontSize = FolioType.COMPACT.sp)
    }
}
