package com.mccal.folio

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mccal.folio.market.AccessTool
import com.mccal.folio.market.Device
import com.mccal.folio.market.Section
import com.mccal.folio.market.SystemAccess

/** One fact on a package page: what it is, and its value. [onClick] when the value leads somewhere. */
internal data class PageFact(val label: String, val value: String, val tag: String? = null, val onClick: (() -> Unit)? = null)

/** "Foldables", "Regular phones" or both: the kind of phone, which is what someone choosing a package asks first. */
@StringRes
internal fun worksOnLabel(devices: Set<Device>): Int = when (devices) {
    setOf(Device.FOLDABLE) -> R.string.market_works_on_foldables
    setOf(Device.PHONE) -> R.string.market_works_on_phones
    else -> R.string.market_works_on_both
}

@StringRes
internal fun sectionLabel(section: Section): Int = when (section) {
    Section.THEMES -> R.string.themes
    Section.TWEAKS -> R.string.tweaks
    Section.LAYOUTS -> R.string.market_section_layouts
    Section.WALLPAPERS -> R.string.market_section_wallpapers
    Section.SCRIPTS -> R.string.market_section_scripts
    Section.APPS -> R.string.apps
}

/** The narrowest a strip's cell may be, in dp, at normal text size. "Phones and foldables" still fits on two lines. */
private const val MIN_CELL = 108f

/** The narrowest a cell gets even when its longest word is short, so a strip of short facts doesn't crowd. */
private const val MIN_FIT_CELL = 72f

/**
 * How wide each of [count] cells is in a strip [width] dp wide. They share the width when they all fit. When they
 * don't, the strip always ends halfway through a cell, so it is plain there is more to swipe to. [neededDp] is the
 * width the facts' longest word needs (measured, so it follows the language and text size); without it, [MIN_CELL].
 */
internal fun factCellWidth(width: Float, count: Int, fontScale: Float = 1f, neededDp: Float? = null): Float {
    // Larger text needs a wider cell, or its words break in the middle.
    val narrowest = neededDp?.coerceAtLeast(MIN_FIT_CELL) ?: (MIN_CELL * fontScale.coerceAtLeast(1f))
    if (count <= 0 || width / count >= narrowest) return width / count.coerceAtLeast(1)
    val whole = kotlin.math.floor(width / narrowest - .5f).coerceAtLeast(1f)
    return width / (whole + .5f)
}

/**
 * The strip of facts under a package's name, as the App Store and Sileo have it. The cells share the width when they
 * fit; when they don't, the strip scrolls sideways. A long value wraps, and every cell is as tall as the tallest.
 */
@Composable
internal fun MarketFactStrip(facts: List<PageFact>, modifier: Modifier = Modifier) {
    val line = Color.White.copy(alpha = .12f)
    BoxWithConstraints(
        modifier.fillMaxWidth().testTag("package-facts").drawBehind {
            drawLine(line, Offset(0f, 0f), Offset(size.width, 0f), strokeWidth = 1.dp.toPx())
            drawLine(line, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 1.dp.toPx())
        },
    ) {
        // Four facts on a phone fit at about 99 dp each, under MIN_CELL, and were cut off though every word fit (emulator pass,
        // beta 10): the cells share the width whenever the longest word of any label or value fits in one.
        val density = androidx.compose.ui.platform.LocalDensity.current
        val measurer = androidx.compose.ui.text.rememberTextMeasurer()
        val base = androidx.compose.material3.LocalTextStyle.current
        val needed = androidx.compose.runtime.remember(facts, density, base) {
            val label = base.copy(fontSize = FolioType.FOOTNOTE.sp)
            val value = base.copy(fontSize = FolioType.SUBHEAD.sp, fontWeight = FontWeight.SemiBold)
            fun widest(text: String, style: androidx.compose.ui.text.TextStyle) =
                text.split(' ').filter { it.isNotBlank() }.maxOfOrNull { measurer.measure(it, style).size.width } ?: 0
            val px = facts.maxOfOrNull { maxOf(widest(it.label, label), widest(it.value, value)) } ?: 0
            with(density) { px.toDp().value } + 2 * FolioSpace.SMALL + 2f
        }
        val cell = factCellWidth(maxWidth.value, facts.size, density.fontScale, needed).dp
        Row(Modifier.horizontalScroll(rememberScrollState()).height(IntrinsicSize.Min)) {
            facts.forEachIndexed { i, fact ->
                Box(Modifier.width(cell)) {
                    // One node per cell, so TalkBack reads "Version, 1.0.0" together.
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = FolioSpace.SMALL.dp, vertical = FolioSpace.COMFY.dp).semantics(mergeDescendants = true) {},
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(fact.label, color = Color.White.copy(alpha = .55f), fontSize = FolioType.FOOTNOTE.sp, textAlign = TextAlign.Center)
                        Text(
                            fact.value, color = Color.White, fontSize = FolioType.SUBHEAD.sp, fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center, maxLines = 5, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (i > 0) Box(Modifier.align(Alignment.CenterStart).fillMaxHeight().padding(vertical = FolioSpace.COMPACT.dp).width(1.dp).background(line))
                }
            }
        }
    }
}

/**
 * The page's Information list, App Store style: what each thing is on the left, its value on the right. A long value
 * wraps under itself and never pushes its label away; a value that leads somewhere is in the accent and is one tap.
 */
@Composable
internal fun MarketFactList(facts: List<PageFact>, modifier: Modifier = Modifier) {
    SheetGroup(modifier) {
        facts.forEachIndexed { i, fact ->
            if (i > 0) MenuDivider()
            Row(
                Modifier.fillMaxWidth()
                    .then(if (fact.onClick != null) Modifier.clickable(onClick = fact.onClick) else Modifier)
                    .then(if (fact.tag != null) Modifier.testTag(fact.tag) else Modifier)
                    .semantics(mergeDescendants = true) {}
                    .heightIn(min = FolioRow.ACTION.dp).padding(horizontal = FolioSpace.LARGE.dp, vertical = FolioSpace.MEDIUM.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(fact.label, color = Color.White.copy(alpha = .6f), fontSize = FolioType.SUBHEAD.sp, modifier = Modifier.weight(2f))
                Spacer(Modifier.width(FolioSpace.MEDIUM.dp))
                Text(
                    fact.value, color = if (fact.onClick != null) LocalAccent.current.ink else Color.White,
                    fontSize = FolioType.SUBHEAD.sp, textAlign = TextAlign.End, modifier = Modifier.weight(3f),
                )
            }
        }
    }
}

/** Every version's notes, newest first as the author wrote them, in a card like the page's other sections. */
@Composable
internal fun MarketVersionNotes(entries: List<Pair<String, String>>, modifier: Modifier = Modifier) {
    SheetGroup(modifier) {
        entries.forEachIndexed { i, (version, notes) ->
            if (i > 0) MenuDivider()
            Column(Modifier.fillMaxWidth().padding(horizontal = FolioSpace.LARGE.dp, vertical = FolioSpace.MEDIUM.dp).semantics(mergeDescendants = true) {}) {
                Text(version, color = Color.White, fontSize = FolioType.SUBHEAD.sp, fontWeight = FontWeight.SemiBold)
                Text(notes, color = Color.White.copy(alpha = .7f), fontSize = FolioType.SUBHEAD.sp)
            }
        }
    }
}

private val SENTENCE_END = Regex("(?<=[.!?])\\s+(?=\\p{Lu})|(?<=[。！？])")

/** The first sentence of [notes], for the one-line summary above the description. "Needs Folio 0.7.0." stays whole. */
internal fun firstSentence(notes: String): String = notes.trim().split(SENTENCE_END, limit = 2).first()

/** "Works on" in words, for a package whose manifest may be missing. */
@Composable
internal fun worksOn(devices: Set<Device>?): String = stringResource(worksOnLabel(devices ?: Device.entries.toSet()))

@StringRes
internal fun accessLabel(tool: AccessTool): Int = when (tool) {
    AccessTool.SHIZUKU -> R.string.bridge_way_shizuku
    AccessTool.ROOT -> R.string.bridge_way_root
}

/** "Needs: Shizuku or Root" and "Works with: Root", for a package that uses either. Nothing for one that doesn't. */
@Composable
internal fun accessFacts(access: SystemAccess?): List<PageFact> {
    val either = stringResource(R.string.market_access_either)
    val names = AccessTool.entries.associateWith { stringResource(accessLabel(it)) }
    fun said(tools: Set<AccessTool>) = tools.sorted().map(names::getValue).reduceOrNull { a, b -> either.format(a, b) }
    return listOfNotNull(
        said(access?.needs.orEmpty())?.let { PageFact(stringResource(R.string.market_stat_needs), it, tag = "package-needs") },
        said(access?.supports.orEmpty())?.let { PageFact(stringResource(R.string.market_stat_works_with), it, tag = "package-works-with") },
    )
}

/** Every `hero` picture the body of a page draws, in order: all of them, or none when the look puts the hero in its header. */
internal fun bodyHeroes(blocks: List<com.mccal.folio.market.DepictionBlock>, heroInHeader: Boolean): List<String> =
    if (heroInHeader) emptyList() else blocks.filterIsInstance<com.mccal.folio.market.DepictionBlock.Hero>().map { it.image }
