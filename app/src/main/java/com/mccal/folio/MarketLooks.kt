package com.mccal.folio

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mccal.folio.market.IndexPackage
import com.mccal.folio.market.MarketLook
import com.mccal.folio.market.SourceBanners

/**
 * The style layer under the Market's Look setting ([MarketLook]). The Market has one set of screens and one set of data;
 * a look only changes these tokens and the few layout variants below, never what a screen offers or does.
 *
 * [CLASSIC] holds exactly the values the Market used before looks existed, and every screen keeps its old code path when
 * [MarketLookStyle.classic] is true, so the default store draws as it did.
 */
internal data class MarketLookStyle(
    val look: MarketLook,
    /** The size of a tab's big title, in sp. */
    val titleSize: Int,
    /** How a section's name sits over its packages. */
    val sectionLabel: SectionLabel,
    /** How the packages of a section are laid out. */
    val rows: Rows,
    /** The corner of a group or a card around rows, in dp. */
    val groupRadius: Int,
    /** A package's icon in a list, in dp. */
    val iconSize: Int,
    /** Whether Featured and a source's page show the source's banner carousel, when it has one. */
    val bannerCarousel: Boolean,
    /** A banner's corner when the source doesn't say, in dp. */
    val bannerRadius: Int,
    /** How a package page opens. */
    val pageHeader: PageHeader,
    /** How Get, Update and Remove look in a row and on a page. */
    val action: Action,
) {
    val classic: Boolean get() = look == MarketLook.CLASSIC

    enum class SectionLabel { PLAIN, HEADLINE, CAPS, MATERIAL }
    enum class Rows { FLAT, CARDS, INSET_GROUP, MATERIAL_CARDS }
    enum class PageHeader { BAND, BANNER, LARGE_ICON, MATERIAL_CARD }
    enum class Action { TEXT, CAPSULE, TONAL }

    companion object {
        val CLASSIC = MarketLookStyle(
            MarketLook.CLASSIC, titleSize = 30, sectionLabel = SectionLabel.PLAIN, rows = Rows.FLAT, groupRadius = FolioRadius.GROUP,
            iconSize = 44, bannerCarousel = false, bannerRadius = FolioRadius.GROUP, pageHeader = PageHeader.BAND, action = Action.TEXT,
        )

        /** Sileo: a banner carousel, packages as large rounded cards, a page that opens on a wide banner in its color. */
        private val SILEO = MarketLookStyle(
            MarketLook.SILEO, titleSize = 34, sectionLabel = SectionLabel.HEADLINE, rows = Rows.CARDS, groupRadius = 18,
            iconSize = 56, bannerCarousel = true, bannerRadius = 14, pageHeader = PageHeader.BANNER, action = Action.CAPSULE,
        )

        /** iOS: grouped inset lists, a large title, iOS spacing and corners. Folio's own fonts and icons, no Apple assets. */
        private val IOS = MarketLookStyle(
            MarketLook.IOS, titleSize = 34, sectionLabel = SectionLabel.CAPS, rows = Rows.INSET_GROUP, groupRadius = 10,
            iconSize = 48, bannerCarousel = false, bannerRadius = 10, pageHeader = PageHeader.LARGE_ICON, action = Action.CAPSULE,
        )

        /** Material 3: cards and tonal buttons in the color roles of Folio's own sheet theme. */
        private val MATERIAL = MarketLookStyle(
            MarketLook.MATERIAL, titleSize = 28, sectionLabel = SectionLabel.MATERIAL, rows = Rows.MATERIAL_CARDS, groupRadius = 12,
            iconSize = 48, bannerCarousel = true, bannerRadius = 28, pageHeader = PageHeader.MATERIAL_CARD, action = Action.TONAL,
        )

        fun of(look: MarketLook) = when (look) {
            MarketLook.CLASSIC -> CLASSIC
            MarketLook.SILEO -> SILEO
            MarketLook.IOS -> IOS
            MarketLook.MATERIAL -> MATERIAL
        }
    }
}

/** The look the Market is drawn in. Classic outside the Market, so a screen borrowed elsewhere looks as it always did. */
internal val LocalMarketLook = staticCompositionLocalOf { MarketLookStyle.CLASSIC }

/** The words for each look. `:market` holds the choice; the sentences live here, where translators reach them. */
@get:androidx.annotation.StringRes
internal val MarketLook.label: Int
    get() = when (this) {
        MarketLook.CLASSIC -> R.string.market_look_classic
        MarketLook.SILEO -> R.string.market_look_sileo
        MarketLook.IOS -> R.string.market_look_ios
        MarketLook.MATERIAL -> R.string.market_look_material
    }

@get:androidx.annotation.StringRes
internal val MarketLook.description: Int
    get() = when (this) {
        MarketLook.CLASSIC -> R.string.market_look_classic_detail
        MarketLook.SILEO -> R.string.market_look_sileo_detail
        MarketLook.IOS -> R.string.market_look_ios_detail
        MarketLook.MATERIAL -> R.string.market_look_material_detail
    }

/**
 * The Look choice: one checked row per look, a radio button to TalkBack, and a line under the list saying what the chosen
 * one changes. Rows rather than a segmented control, so four names still fit at the largest text.
 */
@Composable
internal fun MarketLookPicker(look: MarketLook, onLook: (MarketLook) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier) {
        SheetGroupLabel(stringResource(R.string.market_look))
        SheetGroup {
            MarketLook.entries.forEachIndexed { i, option ->
                if (i > 0) MenuDivider()
                Box(Modifier.padding(horizontal = FolioSpace.LARGE.dp)) {
                    IosCheckRow(stringResource(option.label), option == look, { onLook(option) }, tag = "market-look-${option.id}")
                }
            }
        }
        Text(
            stringResource(look.description), color = Color.White.copy(alpha = .55f), fontSize = FolioType.FOOTNOTE.sp,
            modifier = Modifier.padding(horizontal = FolioSpace.LARGE.dp, vertical = FolioSpace.SMALL.dp),
        )
    }
}

/** A tab's big title, in the look's size. Marked as a heading, so TalkBack can jump to it. */
@Composable
internal fun MarketLookTitle(text: String, style: MarketLookStyle, eyebrow: String? = null) {
    Column(Modifier.padding(top = FolioSpace.MEDIUM.dp, bottom = FolioSpace.SMALL.dp)) {
        if (eyebrow != null) Text(eyebrow, color = Color.White.copy(alpha = .55f), fontSize = FolioType.FOOTNOTE.sp)
        if (style.rows == MarketLookStyle.Rows.MATERIAL_CARDS) {
            Text(text, style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { heading() })
        } else {
            Text(text, color = Color.White, fontSize = style.titleSize.sp, fontWeight = FontWeight.Bold, lineHeight = (style.titleSize + 6).sp,
                modifier = Modifier.semantics { heading() })
        }
    }
}

/** A section's name over its packages, in the look's way: a headline (Sileo), small capitals (iOS) or a Material title. */
@Composable
internal fun MarketLookSectionLabel(text: String, style: MarketLookStyle) {
    val said = Modifier.semantics { heading() }
    when (style.sectionLabel) {
        MarketLookStyle.SectionLabel.HEADLINE -> Text(text, color = Color.White, fontSize = FolioType.TITLE3.sp, fontWeight = FontWeight.Bold,
            modifier = said.padding(top = FolioSpace.LARGE.dp, bottom = FolioSpace.SMALL.dp))
        // iOS lines the group's label up with the text inside the group, and draws it in small capitals.
        MarketLookStyle.SectionLabel.CAPS -> Text(text.uppercase(), color = Color.White.copy(alpha = .55f), fontSize = FolioType.FOOTNOTE.sp,
            letterSpacing = .4.sp, modifier = said.padding(start = FolioSpace.LARGE.dp, top = FolioSpace.XL.dp, bottom = FolioSpace.SNUG.dp))
        MarketLookStyle.SectionLabel.MATERIAL -> Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
            modifier = said.padding(start = FolioSpace.TINY.dp, top = FolioSpace.LARGE.dp, bottom = FolioSpace.SMALL.dp))
        MarketLookStyle.SectionLabel.PLAIN -> Text(text, color = Color.White.copy(alpha = .55f), fontSize = FolioType.SUBHEAD.sp,
            modifier = Modifier.padding(top = FolioSpace.COMPACT.dp, bottom = FolioSpace.TINY.dp))
    }
}

/** What a group's rows draw with: the space at both ends of a row, and whether a hairline goes under it. */
internal typealias MarketLookRow<T> = @Composable (item: T, inset: Dp, divider: Boolean) -> Unit

/**
 * Packages laid out the look's way, in [columns] across. Reading order and TalkBack's order stay the list's order: row by
 * row, left to right. Not used by Classic, which keeps its own flat rows.
 */
@Composable
internal fun <T> MarketLookGroup(style: MarketLookStyle, items: List<T>, columns: Int, modifier: Modifier = Modifier, row: MarketLookRow<T>) {
    val shape = RoundedCornerShape(style.groupRadius.dp)
    val across = columns.coerceAtLeast(1)
    when (style.rows) {
        // One rounded card per package, with room between them: Sileo's package cells, and Material's cards.
        MarketLookStyle.Rows.CARDS, MarketLookStyle.Rows.MATERIAL_CARDS, MarketLookStyle.Rows.FLAT -> {
            val material = style.rows == MarketLookStyle.Rows.MATERIAL_CARDS
            val card = if (material) MaterialTheme.colorScheme.surfaceContainerHigh else FolioColors.SheetSurface
            Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(FolioSpace.COMPACT.dp)) {
                for (chunk in items.chunked(across)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(FolioSpace.COMPACT.dp)) {
                        for (item in chunk) {
                            Box(Modifier.weight(1f).clip(shape).background(card).padding(vertical = FolioSpace.SNUG.dp)) {
                                row(item, FolioSpace.COMFY.dp, false)
                            }
                        }
                        repeat(across - chunk.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
        // iOS's grouped inset list: one rounded group, a hairline between rows that starts where the text does.
        MarketLookStyle.Rows.INSET_GROUP -> Column(modifier.fillMaxWidth().clip(shape).background(FolioColors.SheetSurface)) {
            val chunks = items.chunked(across)
            chunks.forEachIndexed { at, chunk ->
                Row(Modifier.fillMaxWidth()) {
                    for (item in chunk) Box(Modifier.weight(1f)) { row(item, FolioSpace.LARGE.dp, at < chunks.lastIndex) }
                    repeat(across - chunk.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/**
 * A source's banner carousel ([SourceBanners]), as Sileo shows one at the top of a repo and on Featured.
 *
 * It never moves by itself: you swipe it, and the dots say where you are. Nothing in it flashes or blinks (WCAG 2.3.1),
 * and a swipe is the pager's own settle, which Android's animator scale and Folio's Animation Speed already govern. A
 * banner for a package this source doesn't list is left out, so a banner can only ever open what its own source offers.
 */
@Composable
internal fun MarketBanners(
    banners: SourceBanners,
    packages: List<IndexPackage>,
    style: MarketLookStyle,
    onOpenPackage: (String) -> Unit,
    onOpenLink: (String) -> Unit,
    picture: @Composable (String, Modifier) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listed = packages.map { it.id }.toSet()
    val shown = banners.items.filter { it.packageId == null || it.packageId in listed }
    if (shown.isEmpty()) return
    val pager = rememberPagerState(pageCount = { shown.size })
    val radius = (banners.cornerRadius ?: style.bannerRadius).dp
    // Folio's own banners are drawn 2:1; Sileo's are about 16:9. Kept between the two, so an odd size can't make a strip or a tower.
    val aspect = (banners.aspect ?: (16f / 9f)).coerceIn(1.5f, 2.4f)
    Column(modifier.fillMaxWidth()) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // A peek of the next banner says there is more to swipe to, as Sileo's carousel does. On a wide window the
            // banners stop growing and two or three sit side by side.
            val itemWidth = if (maxWidth > 520.dp) minOf(maxWidth * .48f, 420.dp) else maxWidth - 28.dp
            val height = itemWidth / aspect
            HorizontalPager(
                state = pager,
                pageSize = androidx.compose.foundation.pager.PageSize.Fixed(itemWidth),
                pageSpacing = FolioSpace.COMPACT.dp,
                modifier = Modifier.fillMaxWidth(),
            ) { page ->
                val banner = shown[page]
                val title = banner.title.english
                val open = stringResource(R.string.open_1_s, title)
                Box(
                    Modifier.fillMaxWidth().heightIn(min = height).clip(RoundedCornerShape(radius)).background(FolioColors.SheetSurface)
                        // The title below is what TalkBack reads; the picture under it says nothing more.
                        .clickable(onClickLabel = open, role = Role.Button) {
                            banner.packageId?.let(onOpenPackage) ?: banner.url?.let(onOpenLink)
                        },
                ) {
                    picture(banner.image, Modifier.matchParentSize())
                    // A shade under the words, so they read on any picture; still, it never moves.
                    Box(Modifier.matchParentSize().background(Brush.verticalGradient(0f to Color.Transparent, .35f to Color.Transparent, 1f to Color.Black.copy(alpha = .85f))))
                    // The words stop growing at Folio's cap for text on a picture, so 200% text can't run off the banner.
                    Box(Modifier.matchParentSize(), contentAlignment = Alignment.BottomStart) {
                        CappedFont {
                            Text(
                                title, color = Color.White, fontSize = FolioType.TITLE3.sp, fontWeight = FontWeight.Bold, maxLines = 2,
                                overflow = TextOverflow.Ellipsis, lineHeight = 24.sp,
                                modifier = Modifier.padding(FolioSpace.LARGE.dp),
                            )
                        }
                    }
                }
            }
        }
        if (shown.size > 1) {
            val where = stringResource(R.string.featured_page_1_d_of_2_d, pager.currentPage + 1, shown.size)
            Row(
                Modifier.fillMaxWidth().padding(vertical = FolioSpace.SMALL.dp).semantics { contentDescription = where },
                horizontalArrangement = Arrangement.Center,
            ) {
                // Still dots: the one you are on is brighter. No animation, so a quick swipe can't make them flicker.
                repeat(shown.size) { page ->
                    Box(Modifier.padding(horizontal = 3.dp).size(7.dp).clip(CircleShape)
                        .background(Color.White.copy(alpha = if (page == pager.currentPage) 1f else .3f)))
                }
            }
        } else {
            Spacer(Modifier.padding(bottom = FolioSpace.SMALL.dp))
        }
    }
}

/** Text inside it grows with the system's size only up to [GLANCE_MAX_FONT_SCALE], Folio's cap for words on a picture. */
@Composable
private fun CappedFont(content: @Composable () -> Unit) {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, minOf(density.fontScale, GLANCE_MAX_FONT_SCALE)), content = content)
}

/**
 * A package page's header in the Sileo and Material looks: the page's `hero` picture, wide, under a shade of the page's
 * own color, with the icon and name on it. Without a hero it is the color alone, as a Sileo page without a banner is.
 */
@Composable
internal fun MarketBannerHeader(
    style: MarketLookStyle,
    tint: Color,
    hero: (@Composable (Modifier) -> Unit)?,
    icon: @Composable () -> Unit,
    name: String,
    author: String?,
    extra: @Composable () -> Unit,
) {
    val material = style.pageHeader == MarketLookStyle.PageHeader.MATERIAL_CARD
    val shape = RoundedCornerShape(if (material) 28.dp else FolioRadius.GROUP.dp)
    // The shade under the words: the page's color, darkened so white text on it keeps its contrast whatever the color is.
    val deep = lerp(tint, Color.Black, .6f)
    val container = if (material) lerp(MaterialTheme.colorScheme.surfaceContainerHigh, tint, .18f) else deep
    Column(Modifier.padding(top = FolioSpace.COMPACT.dp).fillMaxWidth().clip(shape).background(container)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // A picture gets room to show; the color alone is a short band, not a tall empty block.
            val height = if (hero != null) (maxWidth / 2f).coerceIn(140.dp, 280.dp) else 88.dp
            Box(Modifier.fillMaxWidth().heightIn(min = height)) {
                if (hero != null) hero(Modifier.matchParentSize())
                else Box(Modifier.matchParentSize().background(Brush.linearGradient(listOf(tint, deep))))
                Box(Modifier.matchParentSize().background(Brush.verticalGradient(0f to Color.Transparent, .5f to Color.Transparent, 1f to deep)))
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(FolioSpace.LARGE.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            icon()
            Spacer(Modifier.width(FolioSpace.MEDIUM.dp))
            Column(Modifier.weight(1f)) {
                if (material) {
                    Text(name, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurface)
                    author?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                } else {
                    Text(name, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold, lineHeight = 30.sp)
                    author?.let { Text(it, color = Color.White.copy(alpha = .75f), fontSize = FolioType.COMPACT.sp) }
                }
                extra()
            }
        }
    }
}

/** iOS's package header: a large icon beside a large name, on the page itself rather than a band. */
@Composable
internal fun MarketLargeIconHeader(icon: @Composable () -> Unit, name: String, author: String?, extra: @Composable () -> Unit) {
    Row(Modifier.padding(top = FolioSpace.MEDIUM.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        icon()
        Spacer(Modifier.width(FolioSpace.LARGE.dp))
        Column(Modifier.weight(1f)) {
            Text(name, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, lineHeight = 28.sp)
            author?.let { Text(it, color = LocalAccent.current.ink, fontSize = FolioType.SUBHEAD.sp) }
            extra()
        }
    }
}

/**
 * Get, Update or Remove in a look other than Classic: a capsule (Sileo and iOS) or Material's tonal button. Always at
 * least 48 dp tall, and named with its package for TalkBack, as the Classic word is.
 */
@Composable
internal fun MarketLookAction(label: String, described: String, style: MarketLookStyle, enabled: Boolean, onClick: () -> Unit) {
    if (style.action == MarketLookStyle.Action.TONAL) {
        androidx.compose.material3.FilledTonalButton(
            onClick = onClick, enabled = enabled,
            modifier = Modifier.heightIn(min = FolioRow.ACTION.dp).semantics { contentDescription = described },
        ) { Text(label, fontWeight = FontWeight.SemiBold) }
        return
    }
    val accent = LocalAccent.current.ink
    // The whole 48 dp box is the button, wider and taller than the pill it draws.
    Box(
        Modifier.heightIn(min = FolioRow.ACTION.dp).widthIn(min = FolioRow.ACTION.dp).clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).semantics { contentDescription = described },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = accent.copy(alpha = if (enabled) 1f else .4f), fontSize = FolioType.SUBHEAD.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.clip(CircleShape).background(Color.White.copy(alpha = if (enabled) .12f else .06f))
                .heightIn(min = FolioRow.ACTION.dp - 12.dp).padding(horizontal = FolioSpace.LARGE.dp, vertical = FolioSpace.SNUG.dp)
                // The pill is taller than its word, which would otherwise sit at the top of it.
                .wrapContentHeight(),
        )
    }
}

/**
 * The shared-element scopes for a look's list-to-page transition. Null in Classic, beside a list, and under Reduce
 * Motion or Android's Remove animations, so there is nothing to animate.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
internal class MarketShared(val layout: SharedTransitionScope, val visibility: AnimatedVisibilityScope)

internal val LocalMarketShared = staticCompositionLocalOf<MarketShared?> { null }

/**
 * The modifier that carries a package's icon from its row to its page and back. [key] names the listing, so two sources
 * offering one id never trade icons. Nothing when there is no transition to take part in.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun marketSharedIcon(key: String?): Modifier {
    val shared = LocalMarketShared.current ?: return Modifier
    if (key == null) return Modifier
    return with(shared.layout) {
        Modifier.sharedElement(
            rememberSharedContentState("market-icon-$key"),
            shared.visibility,
            boundsTransform = { _, _ -> FolioMotion.spring(FolioMotion.Sheet, androidx.compose.ui.geometry.Rect.VisibilityThreshold) },
        )
    }
}

/**
 * The list and a package page as two scenes, with the package's icon carried between them (see [marketSharedIcon]).
 * The page fades and settles in from a little smaller; going back is the same in reverse. Fades follow Folio's Animation
 * Speed but never get shorter than the standard length (WCAG 2.3.1), and Android's animator scale applies to all of it.
 * Only for a look other than Classic, on a narrow window, with motion allowed: the caller decides.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun MarketSharedPanes(openId: String?, panes: @Composable (String?) -> Unit) {
    androidx.compose.animation.SharedTransitionLayout(androidx.compose.ui.Modifier.fillMaxSize()) {
        androidx.compose.animation.AnimatedContent(
            targetState = openId,
            modifier = Modifier.fillMaxSize(),
            label = "market page",
            transitionSpec = {
                val inMs = FolioMotion.fadeMs(MARKET_PAGE_IN_MS)
                val outMs = FolioMotion.fadeMs(FolioMotion.FADE_OUT_MS)
                val opening = targetState != null
                val enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(inMs)) +
                    (if (opening) androidx.compose.animation.scaleIn(FolioMotion.spring(FolioMotion.Sheet), initialScale = .96f) else androidx.compose.animation.EnterTransition.None)
                val exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(outMs)) +
                    (if (!opening) androidx.compose.animation.scaleOut(FolioMotion.spring(FolioMotion.Sheet), targetScale = .96f) else androidx.compose.animation.ExitTransition.None)
                (enter togetherWith exit).apply { targetContentZIndex = if (opening) 1f else 0f }
            },
        ) { shownId ->
            CompositionLocalProvider(LocalMarketShared provides MarketShared(this@SharedTransitionLayout, this@AnimatedContent)) {
                panes(shownId)
            }
        }
    }
}

/** How long a package page takes to fade in, before Animation Speed: a little longer than the shared fade, under the icon's move. */
private const val MARKET_PAGE_IN_MS = 220
