package com.mccal.folio

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import kotlinx.coroutines.launch

/** How the Discover card reads: ready, the Google app turning Folio away, or no Google app at all. */
internal enum class DiscoverCardState { READY, UNAVAILABLE, NO_GOOGLE }

internal fun discoverCardState(googleInstalled: Boolean, refused: Boolean): DiscoverCardState = when {
    !googleInstalled -> DiscoverCardState.NO_GOOGLE
    refused -> DiscoverCardState.UNAVAILABLE
    else -> DiscoverCardState.READY
}

/**
 * What a tap does. Ready (and with no Google app, where Home's own dialog explains it) opens Discover; when the Google app is
 * refusing Folio, Discover would only show an error, so the tap opens the Google app itself.
 */
internal enum class DiscoverCardTap { OPEN_DISCOVER, OPEN_GOOGLE }

internal fun discoverCardTap(state: DiscoverCardState): DiscoverCardTap =
    if (state == DiscoverCardState.UNAVAILABLE) DiscoverCardTap.OPEN_GOOGLE else DiscoverCardTap.OPEN_DISCOVER

/** True when the Google app was last asked [maxAgeMs] or more ago, or never: the card asks again as it appears, but not on every page swipe. */
internal fun discoverAnswerIsStale(lastAskedMs: Long?, nowMs: Long, maxAgeMs: Long = DISCOVER_ANSWER_MAX_AGE_MS): Boolean =
    lastAskedMs == null || nowMs - lastAskedMs >= maxAgeMs

internal const val DISCOVER_ANSWER_MAX_AGE_MS = 10 * 60_000L

/**
 * Opens Discover for the card, set by the launcher screen: the page left of Home when Discover is that page, the
 * full-screen Discover otherwise. Null (the gallery, a preview) leaves a tap to choose the widget instead.
 */
internal class DiscoverOpener { var open: () -> Unit = {} }

internal val LocalDiscoverOpener = androidx.compose.runtime.staticCompositionLocalOf<DiscoverOpener?> { null }

/** Does what [discoverCardTap] says for [state]; false when nothing could be opened. */
internal fun openDiscoverFromCard(context: Context, state: DiscoverCardState, opener: DiscoverOpener?): Boolean = when (discoverCardTap(state)) {
    DiscoverCardTap.OPEN_GOOGLE -> context.packageManager.getLaunchIntentForPackage(DiscoverClient.GOOGLE_PACKAGE)
        ?.let { runCatching { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess } == true
    DiscoverCardTap.OPEN_DISCOVER -> opener?.let { it.open(); true } == true
}

/**
 * The forms the card takes. A strip is one story with no header; Hero is one story under the header on a narrow card; Headline is one
 * large story; Rows is the list: every story the same size, as many as the card has room for.
 */
internal enum class NewsShape { STRIP, HERO, HEADLINE, ROWS }

/**
 * How the card lays itself out at a size: its [shape], how many stories it shows, whether the line under the stories is reserved, and for
 * Rows the headline size in sp and the gap between stories in dp (a short card steps down to [NEWS_SHORT_HEADLINE_SP] and a tighter gap to
 * fit two). For Rows [footer] is the offline line and nothing else; Headline keeps what it always had, a freshness line on a tall card.
 */
internal data class NewsLayout(
    val shape: NewsShape, val stories: Int, val footer: Boolean = false,
    val headlineSp: Int = FolioType.SUBHEAD, val gapDp: Int = NEWS_ROW_GAP_DP,
    /** Headline only: the lead story shows its picture, in a band under its words. */
    val leadPicture: Boolean = false,
) {
    val header: Boolean get() = shape != NewsShape.STRIP

    /** Headline only: how much taller the lead story is than each story under it (their heights share the card's by these weights). */
    val leadWeight: Float get() = (NEWS_HEADLINE_LEAD_DP + (if (leadPicture) NEWS_HEADLINE_PICTURE_DP else 0f)) / NEWS_HEADLINE_ROW_DP

    /**
     * Headline only: the lead is as tall as its own words (at most [NEWS_HEADLINE_LEAD_LINES] lines) and the stories under it share what
     * is left, so a short title leaves no empty band under it. A lead with a picture is not: its picture takes the slack. A lead alone fills the card.
     */
    val leadWraps: Boolean get() = shape == NewsShape.HEADLINE && !leadPicture && stories > 1
}

/** Below this height the card is a strip: no header, one story. */
internal const val NEWS_STRIP_BELOW_DP = 110f
/** Under this width two columns do not fit, so a short card shows one story. */
internal const val NEWS_NARROW_BELOW_DP = 300f
/** Under this height the card is short: it keeps a little less padding and a tighter header, so two stories can fit. */
internal const val NEWS_SHORT_BELOW_DP = 220f
/** A headline's lines sit 1.22 times its size apart, tighter than body text, so two lines of three words are not a tall block. */
internal const val NEWS_HEADLINE_LINE = 1.22f
/** The lines of the header, the outlet and the offline line sit 1.25 times their size apart. */
internal const val NEWS_CHROME_LINE = 1.25f
/** The header title and the offline line are drawn this tall (more at larger text); their touch area is the whole strip around them. */
internal const val NEWS_SLICE_DP = 22f
/**
 * The least height of a header or offline-line touch area. A short card's strip is a little less than this (40 dp), so the touch area
 * reaches over the edge of the first or last story, where the header or line is on top, instead of the planned room shrinking.
 */
internal const val NEWS_TOUCH_DP = 44f
/** The drawn sizes of the header's chevron and Discover mark and of the offline cloud. */
private const val NEWS_CHEVRON_DP = FolioSpace.LARGE
private const val NEWS_MARK_DP = FolioSpace.XL
private const val NEWS_CLOUD_DP = FolioSpace.COMFY
/** The gap between stories, and between them on a short card that steps down to the smaller headline. */
internal const val NEWS_ROW_GAP_DP = FolioSpace.MEDIUM
internal const val NEWS_SHORT_ROW_GAP_DP = FolioSpace.SMALL
/** The headline size a short card falls back to when two stories at [FolioType.SUBHEAD] do not fit. */
internal const val NEWS_SHORT_HEADLINE_SP = FolioType.FOOTNOTE
/** A story's picture is as tall as its row but never taller than this, and never more than [NEWS_PICTURE_MAX_SHARE] of the row's width. */
internal const val NEWS_PICTURE_MAX_DP = 72
internal const val NEWS_PICTURE_MAX_SHARE = .4f
/** The most headline lines a row gives its story, and the fewest it is planned for. */
internal const val NEWS_MAX_LINES = 4
/**
 * Headline plans in the room the card's own frame leaves ([newsFrame]: the padding and header above, and on a card from
 * [NEWS_HEADLINE_FOOTER_FROM_DP] tall the line for freshness below). The lead story needs [NEWS_HEADLINE_LEAD_DP] and each story under it
 * [NEWS_HEADLINE_ROW_DP], so a tall card shows as many as it has room for instead of one story over an empty band. A lead with a
 * picture shows it in a band of [NEWS_HEADLINE_PICTURE_DP] or more under its words, when the card has room for that.
 */
private const val NEWS_HEADLINE_LEAD_DP = 120f
/** The lead's words keep to this many lines, which is what [NEWS_HEADLINE_LEAD_DP] has room for (outlet line and four lines of large type). */
internal const val NEWS_HEADLINE_LEAD_LINES = 4
private const val NEWS_HEADLINE_ROW_DP = 60f
private const val NEWS_HEADLINE_PICTURE_DP = 96f
private const val NEWS_HEADLINE_FOOTER_FROM_DP = 300f
/** The most stories a card shows. */
internal const val NEWS_MAX_ROWS = 6

/**
 * The vertical room a header card spends besides its stories, in dp: the card's own padding (14, or 12 on a short card), the header and
 * the footer when there is one. The header and the offline line are [NEWS_SLICE_DP] tall, or the height of their text at large sizes.
 */
internal data class NewsFrame(val pad: Float, val headerGap: Float, val headerSlice: Float, val footerSlice: Float) {
    /** Card edge to the first story: padding above the title, the title, and the gap under it. The whole strip is the title's touch area. */
    val header: Float get() = pad + headerSlice + headerGap
    /** Last story to the card edge when the offline line is drawn: the gap above it, the line, and the padding under it. */
    val footer: Float get() = FolioSpace.SMALL + footerSlice + pad
}

internal fun newsFrame(heightDp: Float, fontScale: Float = 1f): NewsFrame {
    val scale = fontScale.coerceIn(1f, GLANCE_MAX_FONT_SCALE)
    val short = heightDp < NEWS_SHORT_BELOW_DP
    return NewsFrame(
        pad = (if (short) FolioSpace.MEDIUM else FolioSpace.COMFY).toFloat(),
        headerGap = (if (short) FolioSpace.SNUG else FolioSpace.SMALL).toFloat(),
        headerSlice = maxOf(NEWS_SLICE_DP, FolioType.SUBHEAD * NEWS_CHROME_LINE * scale),
        footerSlice = maxOf(NEWS_SLICE_DP, FolioType.FOOTNOTE * NEWS_CHROME_LINE * scale),
    )
}

/** The height of a story's outlet line and the hair of space under it, at [scale] times the text size. */
internal fun newsOutletBlockDp(scale: Float): Float = FolioType.CAPTION * NEWS_CHROME_LINE * scale + FolioSpace.HAIR

/** How many headline lines a story of [rowDp] height has room for under its outlet line, between one and [NEWS_MAX_LINES]. */
internal fun newsHeadlineLines(rowDp: Float, headlineSp: Int, scale: Float): Int =
    ((rowDp - newsOutletBlockDp(scale)) / (headlineSp * NEWS_HEADLINE_LINE * scale)).toInt().coerceIn(1, NEWS_MAX_LINES)

/** A story's picture side in dp: the row's height, up to [NEWS_PICTURE_MAX_DP], and no wider a share of the row than [NEWS_PICTURE_MAX_SHARE]. */
internal fun newsPictureDp(rowDp: Float, rowWidthDp: Float): Float = minOf(rowDp, NEWS_PICTURE_MAX_DP.toFloat(), rowWidthDp * NEWS_PICTURE_MAX_SHARE)

/**
 * What fits in a card [widthDp] by [heightDp]. Every story in the list is the same size. A row needs its outlet line and two headline
 * lines, with [NEWS_ROW_GAP_DP] between rows; when that leaves room for one story only, two smaller ones with a tighter gap are tried
 * before settling for one. [offline] is whether the offline line is drawn under the rows, which costs them the room it takes. Strip, Hero
 * and Headline do not use it: they keep their own planning and their own offline sign (the cloud beside the section name, or the line
 * on a tall Headline card).
 */
internal fun newsLayout(style: NewsStyle, widthDp: Float, heightDp: Float, fontScale: Float = 1f, offline: Boolean = false, leadPicture: Boolean = false): NewsLayout {
    // Text grows with the system font size (up to the cap a card follows), so a row needs that much more height or its title is cut.
    val scale = fontScale.coerceIn(1f, GLANCE_MAX_FONT_SCALE)
    val narrow = widthDp < NEWS_NARROW_BELOW_DP
    return when {
        heightDp < NEWS_STRIP_BELOW_DP -> NewsLayout(NewsShape.STRIP, 1)
        style == NewsStyle.HEADLINE -> {
            val footer = heightDp >= NEWS_HEADLINE_FOOTER_FROM_DP
            // The room the stories really have: the card's own frame (its padding and header above, the line or the padding below).
            val frame = newsFrame(heightDp, fontScale)
            val room = heightDp - frame.header - (if (footer) frame.footer else frame.pad)
            val withPicture = leadPicture && room >= (NEWS_HEADLINE_LEAD_DP + NEWS_HEADLINE_PICTURE_DP) * scale
            val lead = (NEWS_HEADLINE_LEAD_DP + (if (withPicture) NEWS_HEADLINE_PICTURE_DP else 0f)) * scale
            val more = ((room - lead) / (NEWS_HEADLINE_ROW_DP * scale)).toInt().coerceIn(0, NEWS_MAX_ROWS - 1)
            NewsLayout(NewsShape.HEADLINE, 1 + more, footer, leadPicture = withPicture)
        }
        heightDp < NEWS_SHORT_BELOW_DP && narrow -> NewsLayout(NewsShape.HERO, 1)
        else -> {
            val frame = newsFrame(heightDp, fontScale)
            val room = heightDp - frame.header - (if (offline) frame.footer else frame.pad)
            fun fit(sp: Int, gap: Int): Int {
                val block = newsOutletBlockDp(scale) + 2 * sp * NEWS_HEADLINE_LINE * scale
                return ((room + gap) / (block + gap)).toInt().coerceIn(1, NEWS_MAX_ROWS)
            }
            val tall = fit(FolioType.SUBHEAD, NEWS_ROW_GAP_DP)
            if (tall < 2 && fit(NEWS_SHORT_HEADLINE_SP, NEWS_SHORT_ROW_GAP_DP) >= 2)
                NewsLayout(NewsShape.ROWS, fit(NEWS_SHORT_HEADLINE_SP, NEWS_SHORT_ROW_GAP_DP), offline, NEWS_SHORT_HEADLINE_SP, NEWS_SHORT_ROW_GAP_DP)
            else NewsLayout(NewsShape.ROWS, tall, offline)
        }
    }
}

/**
 * Whether the card still says offline: it does while a retry runs. A retry clears the failure ([DiscoverNews.refresh] sets loading and
 * not failed), so without this the line would vanish, the rows would grow, and a failed retry would take the row back.
 */
internal fun newsOfflineShown(freshness: NewsFreshness, wasOffline: Boolean): Boolean = when (freshness) {
    NewsFreshness.OFFLINE -> true
    NewsFreshness.UPDATING -> wasOffline
    else -> false
}

/** How long ago a story came out, as the unit the card words it in. [UNKNOWN] when the feed gave no date. */
internal enum class NewsAgeUnit { UNKNOWN, NOW, MINUTES, HOURS, DAYS }

internal data class NewsAge(val unit: NewsAgeUnit, val count: Int = 0)

internal fun newsAge(publishedMs: Long, nowMs: Long): NewsAge {
    if (publishedMs <= 0L) return NewsAge(NewsAgeUnit.UNKNOWN)
    val minutes = relativeMinutes(publishedMs, nowMs)
    return when {
        minutes < 1 -> NewsAge(NewsAgeUnit.NOW)
        minutes < 60 -> NewsAge(NewsAgeUnit.MINUTES, minutes.toInt())
        minutes < 24 * 60 -> NewsAge(NewsAgeUnit.HOURS, (minutes / 60).toInt())
        else -> NewsAge(NewsAgeUnit.DAYS, (minutes / (24 * 60)).coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
    }
}

/** The section's name for its menu row and for the button that opens the menu. */
@androidx.annotation.StringRes
internal fun newsTopicLabel(topic: NewsTopic): Int = when (topic) {
    NewsTopic.TOP -> R.string.news_topic_top
    NewsTopic.WORLD -> R.string.news_topic_world
    NewsTopic.NATION -> R.string.news_topic_nation
    NewsTopic.BUSINESS -> R.string.news_topic_business
    NewsTopic.TECHNOLOGY -> R.string.news_topic_technology
    NewsTopic.SPORTS -> R.string.news_topic_sports
    NewsTopic.SCIENCE -> R.string.news_topic_science
    NewsTopic.HEALTH -> R.string.news_topic_health
    NewsTopic.ENTERTAINMENT -> R.string.news_topic_entertainment
}

@androidx.annotation.StringRes
internal fun newsStyleLabel(style: NewsStyle): Int = when (style) {
    NewsStyle.LIST -> R.string.news_style_list
    NewsStyle.HEADLINE -> R.string.news_style_headline
    NewsStyle.PHOTOS -> R.string.news_style_photos
}

/** The styles the menu offers: Photos, which draws the pictures, only while a picture mode is on. */
internal fun newsMenuStyles(mode: NewsPictureMode): List<NewsStyle> =
    if (mode == NewsPictureMode.TEXT_ONLY) listOf(NewsStyle.LIST, NewsStyle.HEADLINE) else listOf(NewsStyle.LIST, NewsStyle.HEADLINE, NewsStyle.PHOTOS)

/** How often the card asks for fresh stories while Home is open. The stories themselves are only fetched again once [NEWS_MAX_AGE_MS] old. */
internal const val NEWS_REFRESH_EVERY_MS = 5 * 60_000L

/** Opens a story's address in the person's browser; false when it is not https or nothing could open it. */
internal fun openNewsStory(context: Context, url: String): Boolean {
    if (!url.startsWith("https://")) return false
    return runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess
}

/** What the long-press menu on a story can say about its link: share only an https address, as a story's tap does. */
internal fun newsShareIntent(story: NewsStory): Intent? {
    if (!story.url.startsWith("https://")) return null
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "${story.title}\n${story.url}")
    return Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}

/** Hands a story's headline and link to the system share sheet; Folio sends nothing itself. False when there is no https link or nothing could share it. */
internal fun shareNewsStory(context: Context, story: NewsStory): Boolean =
    newsShareIntent(story)?.let { runCatching { context.startActivity(it) }.isSuccess } == true

/** Puts a story's link on the clipboard. Android 13 and newer confirm it themselves; older versions get a short note from Folio. */
internal fun copyNewsLink(context: Context, story: NewsStory): Boolean {
    if (!story.url.startsWith("https://")) return false
    val clipboard = context.getSystemService(android.content.ClipboardManager::class.java) ?: return false
    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Story link", story.url))  // english-only
    if (android.os.Build.VERSION.SDK_INT < 33) android.widget.Toast.makeText(context, R.string.news_link_copied, android.widget.Toast.LENGTH_SHORT).show()
    return true
}

/** How long the "Hid Outlet. Undo" line stays on the card. */
internal const val NEWS_UNDO_MS = 6_000L

/** What a story's long-press menu does. Built by the card, which knows the context; null where taps only choose the widget. */
private class StoryMenu(
    val open: (NewsStory) -> Unit,
    val share: (NewsStory) -> Unit,
    val copy: (NewsStory) -> Unit,
    val hide: (NewsStory) -> Unit,
    val edit: () -> Unit,
)

/** Three made-up headlines for the widget gallery, so a card that has saved nothing yet does not look empty there. Nothing is fetched for them. */
@Composable
private fun sampleStories(nowMs: Long): List<NewsStory> = listOf(
    NewsStory(stringResource(R.string.news_sample_title_1), stringResource(R.string.news_sample_outlet_1), "https://example.com/sample-1", nowMs - 25 * 60_000L),
    NewsStory(stringResource(R.string.news_sample_title_2), stringResource(R.string.news_sample_outlet_2), "https://example.com/sample-2", nowMs - 2 * 3_600_000L),
    NewsStory(stringResource(R.string.news_sample_title_3), stringResource(R.string.news_sample_outlet_3), "https://example.com/sample-3", nowMs - 5 * 3_600_000L),
)

@Composable
private fun newsAgeText(age: NewsAge): String = when (age.unit) {
    NewsAgeUnit.UNKNOWN -> ""
    NewsAgeUnit.NOW -> stringResource(R.string.time_now)
    NewsAgeUnit.MINUTES -> pluralStringResource(R.plurals.minutes_ago, age.count, age.count)
    NewsAgeUnit.HOURS -> pluralStringResource(R.plurals.hours_ago, age.count, age.count)
    NewsAgeUnit.DAYS -> pluralStringResource(R.plurals.days_ago, age.count, age.count)
}

/** "Updating", "Updated 2m ago" or "Offline. Updated 3h ago"; with nothing to say about freshness, the action the line performs. */
@Composable
private fun newsFreshnessText(footer: NewsFooter): String {
    val age = newsAgeText(footer.age)
    return when (footer.freshness) {
        NewsFreshness.UPDATING -> stringResource(R.string.news_updating)
        NewsFreshness.UPDATED -> if (age.isEmpty()) stringResource(R.string.news_refresh) else stringResource(R.string.news_updated, age)
        NewsFreshness.OFFLINE -> if (age.isEmpty()) stringResource(R.string.news_offline) else stringResource(R.string.news_offline_updated, age)
        NewsFreshness.NONE -> stringResource(R.string.news_refresh)
    }
}

/**
 * Home's Discover widget: Google News stories on Home, in the frosted glass the other cards use. Google draws the real Discover feed in
 * its own window, so the card cannot show that; it shows the public Google News headlines for the section the person picks, and its
 * header ("Discover") still opens Discover (or the Google app when Discover is refused). A story opens in the browser, and holding one
 * opens a short menu (open, share, copy the link, show less from its outlet, edit the widget); holding anywhere else keeps Home's own hold.
 *
 * How many stories show follows the card's height ([newsLayout]), the stories refresh while Home is open ([NEWS_REFRESH_EVERY_MS]), and
 * the last ones stay on the phone for when there is no connection, with an "Offline. Updated 3h ago" line that taps to try again. While
 * Home is being edited, and in the gallery, every tap chooses the widget through [onOpen] instead. Nothing on the card moves or fades, so
 * Reduce Motion needs nothing from it.
 */
@Composable
internal fun DiscoverWidgetCard(live: Boolean, onOpen: (DiscoverCardState) -> Unit) {
    val context = LocalContext.current
    val edit = LocalHomeEdit.current
    val hold = LocalWidgetHold.current
    val scope = rememberCoroutineScope()
    val googleInstalled = remember { context.packageManager.getLaunchIntentForPackage(DiscoverClient.GOOGLE_PACKAGE) != null }
    val refused by DiscoverAvailability.refused.collectAsStateWithLifecycle()
    // The gallery shows the card as it starts, not as this phone's Google app answers.
    val state = if (live) discoverCardState(googleInstalled, refused) else DiscoverCardState.READY
    // With no Google app the answer is never used (no Google app beats a refusal), so the card does not ask.
    if (live && googleInstalled) LaunchedEffect(Unit) { DiscoverAvailability.refreshIfStale(context) }
    // Read once before the first frame, so saved stories draw at once. Idempotent, so a recomposition that repeats it is harmless.
    remember(context) { DiscoverNews.ensureLoaded(context); true }
    val saved by DiscoverNews.state.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // STARTED, not RESUMED: Folio's own Discover host window sits over Home and keeps Home started but never resumed.
    if (live) LaunchedEffect(Unit) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) { DiscoverNews.refresh(context); delay(NEWS_REFRESH_EVERY_MS) }
        }
    }
    val tick by rememberMinuteTick()
    val nowMs = remember(tick, saved.stories, saved.updatedMs, saved.loading, saved.failed) { System.currentTimeMillis() }
    // The gallery with nothing saved shows sample headlines; a card on Home never does.
    val samples = sampleStories(nowMs)
    val news = if (!live && saved.stories.isEmpty()) saved.copy(stories = samples) else saved
    val interact = live && !edit.active
    val visible = remember(news.stories, news.hidden) { visibleStories(news.stories, news.hidden) }
    val empty = newsEmpty(news)
    val footer = newsFooter(news, nowMs)
    // A retry of an offline card keeps saying offline until it has an answer (see newsOfflineShown), so the rows do not reflow.
    var wasOffline by remember { mutableStateOf(false) }
    val offline = newsOfflineShown(footer.freshness, wasOffline)
    SideEffect { if (wasOffline != offline) wasOffline = offline }
    var undo by remember { mutableStateOf<String?>(null) }
    // Which story's menu is open, by its address. It lives on the card, not on a row, so a refresh, a minute change or a re-ordered list
    // never moves it to another story or closes it; it closes only when the story leaves the card (see NewsBody) or the person closes it.
    var menuStory by remember { mutableStateOf<String?>(null) }
    if (undo != null) LaunchedEffect(undo) { delay(DiscoverNews.undoMs); undo = null }
    val refreshNow: () -> Unit = { scope.launch { DiscoverNews.refreshNow(context) } }
    val openStory: (NewsStory) -> Unit = { story ->
        if (interact && openNewsStory(context, story.url)) DiscoverNews.markRead(context, story.url) else onOpen(state)
    }
    val menu = if (interact) StoryMenu(
        open = openStory,
        share = { story -> shareNewsStory(context, story) },
        copy = { story -> copyNewsLink(context, story) },
        hide = { story -> DiscoverNews.hide(context, story.outlet); undo = story.outlet.trim() },
        edit = { hold?.invoke() ?: edit.start() },
    ) else null
    val readKeys = news.read.keys
    // A story shows a picture only in the Photos or Headline style with a picture mode on, on a live card, and when the phone already holds that
    // story picture, so the picture space of a row is settled before it is drawn and the text never moves when a picture appears.
    val showPictures = live && news.pictures && (news.style == NewsStyle.PHOTOS || news.style == NewsStyle.HEADLINE)
    val pictureFile: (NewsStory) -> File? = { story ->
        if (showPictures && story.imageUrl != null) NewsPictures.file(context, story.url).takeIf { it.exists() } else null
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val fontScale = LocalDensity.current.fontScale
        val layout = newsLayout(news.style, maxWidth.value, maxHeight.value, fontScale, offline = offline,
            leadPicture = visible.firstOrNull()?.let { pictureFile(it) != null } == true)
        val frame = newsFrame(maxHeight.value, fontScale)
        val roomy = maxHeight.value >= NEWS_SHORT_BELOW_DP
        // The line under the stories: the offline line under rows (kept while a retry runs), a freshness line on a tall Headline card.
        val line = layout.footer && (layout.shape == NewsShape.ROWS || footer.freshness != NewsFreshness.NONE)
        // Hero and Headline have no room for the offline line, so a cloud beside the section name says it, as it always did.
        val offlineMark = offline && !line && layout.header
        // GlassCard shrinks its content on a short card (down to 60%) so a clock fits; headlines are read at full size, so undo that.
        val shrink = (minOf(maxWidth, maxHeight) / 150.dp).coerceIn(.6f, 1f)
        // A card with a header takes its vertical padding into the header's and the offline line's strips (see [NewsFrame]), so those
        // strips are the touch areas; a strip keeps the card's own padding.
        GlassCard(onClick = {
            if (interact && empty == NewsEmpty.FAILED) refreshNow() else onOpen(state)
        }, contentPadding = if (layout.header) PaddingValues(horizontal = FolioSpace.LARGE.dp) else PaddingValues(FolioSpace.LARGE.dp)) {
            val inner = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(inner.density / shrink, inner.fontScale)) {
                Box(Modifier.fillMaxSize()) {
                    // The stories sit in the room the plan gives them. The header and the line are drawn over the card's top and bottom
                    // strips afterwards, so on a short card their 44 dp touch areas win over the few dp they share with a story's edge.
                    Column(Modifier.fillMaxSize().padding(top = if (layout.header) frame.header.dp else 0.dp,
                        bottom = if (!layout.header) 0.dp else if (line) frame.footer.dp else frame.pad.dp)) {
                        NewsBody(visible, empty, layout, roomy, nowMs, { story -> newsStoryKey(story.url) in readKeys }, pictureFile, menu, menuStory, { menuStory = it }, openStory,
                            onRetry = { if (interact) refreshNow() else onOpen(state) },
                            onShowHidden = { if (interact) DiscoverNews.unhideAll(context) else onOpen(state) })
                    }
                    if (layout.header) Box(Modifier.align(Alignment.TopStart).fillMaxWidth()) {
                        NewsHeader(news, footer, offline, offlineMark, state, interact, frame,
                            onOpen = { onOpen(state) },
                            onTopic = { topic -> DiscoverNews.setTopic(context, topic); scope.launch { DiscoverNews.refresh(context) } },
                            onStyle = { style -> DiscoverNews.setStyle(context, style) },
                            onRefresh = refreshNow,
                            onUnhide = { outlet -> DiscoverNews.unhide(context, outlet) },
                            onUnhideAll = { DiscoverNews.unhideAll(context) },
                            onPictures = { mode ->
                                DiscoverNews.setPictureMode(context, mode)
                                // Picking a mode fetches nothing by itself; this asks for the pictures now, and Text only forgets them at once.
                                if (mode != NewsPictureMode.TEXT_ONLY) scope.launch { DiscoverNews.refresh(context, force = true) }
                            },
                            onSource = { source ->
                                DiscoverNews.setSource(context, source)
                                // Picking a source fetches its feed once (a fresh saved one is shown as it is).
                                scope.launch { DiscoverNews.refresh(context) }
                            },
                            onPicturesWifi = { wifiOnly ->
                                DiscoverNews.setPicturesWifiOnly(context, wifiOnly)
                                if (!wifiOnly && news.pictures) scope.launch { DiscoverNews.refresh(context, force = true) }
                            })
                    }
                    // Under rows the line is only for a feed that is offline; "Updated 2m ago" lives in the menu.
                    if (line) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth()) { NewsFooterLine(footer, interact, frame, refreshNow) { onOpen(state) } }
                    // It sits clear of the offline line, and as far in from the edge as a card's own padding.
                    val undoInset = if (line) frame.footer.dp else if (layout.header) FolioSpace.LARGE.dp else 0.dp
                    // The last outlet stays in the bar while it fades out, so the text does not go blank mid-exit.
                    val lastUndo = remember { arrayOf("") }
                    undo?.let { lastUndo[0] = it }
                    val undoStill = LocalReduceMotion.current
                    androidx.compose.animation.AnimatedVisibility(undo != null, Modifier.align(Alignment.BottomCenter).padding(bottom = undoInset),
                        enter = androidx.compose.animation.fadeIn(FolioMotion.fadeInSpec(undoStill)),
                        exit = androidx.compose.animation.fadeOut(FolioMotion.fadeOutSpec(undoStill))) {
                        NewsUndoBar(lastUndo[0], Modifier) { DiscoverNews.unhide(context, lastUndo[0]); undo = null }
                    }
                }
            }
        }
    }
}

private enum class NewsMenuPage { MAIN, TOPICS, SOURCES, PICTURES, FEED }

@Composable
private fun NewsHeader(news: NewsState, footer: NewsFooter, offline: Boolean, offlineMark: Boolean, state: DiscoverCardState, interact: Boolean, frame: NewsFrame,
    onOpen: () -> Unit, onTopic: (NewsTopic) -> Unit, onStyle: (NewsStyle) -> Unit, onRefresh: () -> Unit,
    onUnhide: (String) -> Unit, onUnhideAll: () -> Unit, onPictures: (NewsPictureMode) -> Unit, onPicturesWifi: (Boolean) -> Unit,
    onSource: (NewsSource) -> Unit) {
    val ink = LocalHomeInk.current
    var menu by remember { mutableStateOf(false) }
    var page by remember { mutableStateOf(NewsMenuPage.MAIN) }
    var anchorBounds by remember { mutableStateOf<androidx.compose.ui.unit.IntRect?>(null) }
    val close = { menu = false; page = NewsMenuPage.MAIN }
    // With the last hidden source shown again there is no list left to stand on.
    val shownPage = if (page == NewsMenuPage.SOURCES && news.hidden.isEmpty()) NewsMenuPage.MAIN else page
    val unavailable = when (state) {
        DiscoverCardState.READY -> null
        DiscoverCardState.UNAVAILABLE -> stringResource(R.string.discover_widget_unavailable)
        DiscoverCardState.NO_GOOGLE -> stringResource(R.string.discover_widget_needs_google)
    }
    val choose = stringResource(R.string.news_choose_topic)
    val discover = stringResource(R.string.discover)
    val topicName = stringResource(newsTopicLabel(news.topic))
    // A calm header, as on iOS's news widget: the section's name is the title, in the accent, with a small chevron because it opens the
    // section menu, and Folio's Discover mark sits at the end and opens Discover. Both are drawn about 22 dp tall but take the whole strip
    // from the card's edge down as their touch area, at least [NEWS_TOUCH_DP] tall (on a short card it reaches over the first story's edge).
    // Offline is said once in the title for a screen reader, since the line under the stories is only drawn on a card with room for it.
    val topicState = if (offline) stringResource(R.string.news_offline_state, topicName) else topicName
    val strip = maxOf(frame.header, NEWS_TOUCH_DP).dp
    val top = frame.pad.dp
    val slice = frame.headerSlice.dp
    val accent = LocalAccent.current.ink
    Row(Modifier.fillMaxWidth().height(strip), verticalAlignment = Alignment.Top) {
        Box(Modifier.weight(1f)) { Box(Modifier.align(Alignment.TopStart).onGloballyPositioned { anchorBounds = it.boundsInWindow().let { r -> androidx.compose.ui.unit.IntRect(r.left.toInt(), r.top.toInt(), r.right.toInt(), r.bottom.toInt()) } }) {
            Row(Modifier.height(strip).widthIn(min = FolioTouch.MIN.dp).widgetTap { if (interact) { page = NewsMenuPage.MAIN; menu = true } else onOpen() }
                // Said aloud as "Choose a topic, Top stories": without the state a screen reader hears only the action.
                .semantics(mergeDescendants = true) { role = Role.Button; contentDescription = choose; stateDescription = topicState }
                .padding(top = top, bottom = strip - top - slice),
                verticalAlignment = Alignment.CenterVertically) {
                // A card too short for the offline line shows a small cloud beside the section name instead.
                if (offlineMark) Icon(Icons.Rounded.CloudOff, null, tint = ink.newsLabel, modifier = Modifier.testTag("news-offline-mark").padding(end = FolioSpace.HAIR.dp).size(NEWS_CLOUD_DP.dp))
                Text(topicName, color = accent, fontSize = FolioType.SUBHEAD.sp, lineHeight = (FolioType.SUBHEAD * NEWS_CHROME_LINE).sp,
                    fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Icon(Icons.Rounded.KeyboardArrowDown, null, tint = accent, modifier = Modifier.padding(start = FolioSpace.HAIR.dp).size(NEWS_CHEVRON_DP.dp))
            }
            // A short menu: three or four rows, with the section list and the hidden sources one step in, so it opens under the card
            // instead of flipping up over the widget above (the old list was 14 rows).
            // Hung from the section button by its start edge, so it does not move with the label; kept inside the window (see menuPlacement).
            FolioAnchoredMenu(menu, onDismiss = close, anchorBounds = anchorBounds, tag = "news-menu") {
                when (shownPage) {
                    NewsMenuPage.MAIN -> {
                        NewsMenuValueRow(stringResource(R.string.news_menu_topic), topicName, chevron = true, tag = "news-menu-topic") { page = NewsMenuPage.TOPICS }
                        NewsMenuValueRow(stringResource(R.string.news_menu_feed), stringResource(newsSourceName(news.source)),
                            chevron = true, tag = "news-menu-feed") { page = NewsMenuPage.FEED }
                        NewsStyleSwitch(news.style, newsMenuStyles(news.pictureMode)) { style -> close(); onStyle(style) }
                        NewsMenuValueRow(stringResource(R.string.news_menu_pictures), stringResource(newsPictureModeValue(news.pictureMode)),
                            chevron = true, tag = "news-menu-pictures") { page = NewsMenuPage.PICTURES }
                        if (news.hidden.isNotEmpty()) NewsMenuValueRow(stringResource(R.string.news_menu_hidden_sources), news.hidden.size.toString(),
                            chevron = true, tag = "news-menu-sources") { page = NewsMenuPage.SOURCES }
                        MenuDivider()
                        MenuRow(newsFreshnessText(footer), Icons.Rounded.Refresh, tag = "news-menu-refresh", enabled = footer.freshness != NewsFreshness.UPDATING,
                            maxLines = 2) { close(); onRefresh() }
                    }
                    NewsMenuPage.TOPICS -> {
                        NewsMenuBack(stringResource(R.string.news_menu_topic)) { page = NewsMenuPage.MAIN }
                        MenuDivider()
                        Column(Modifier.width(NEWS_MENU_WIDTH_DP.dp)) {
                            for (pair in NewsTopic.entries.filter { news.source.offers(it) }.chunked(2)) Row(Modifier.fillMaxWidth()) {
                                for (option in pair) NewsTopicCell(stringResource(newsTopicLabel(option)), option == news.topic, Modifier.weight(1f)) { close(); onTopic(option) }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                    NewsMenuPage.FEED -> {
                        NewsMenuBack(stringResource(R.string.news_menu_feed)) { page = NewsMenuPage.MAIN }
                        MenuDivider()
                        Column(Modifier.width(NEWS_MENU_WIDTH_DP.dp)) {
                            for (option in NewsSource.entries) NewsChoiceOption(stringResource(newsSourceName(option)), stringResource(newsSourceNote(option)),
                                selected = option == news.source, tag = "news-feed-" + option.key) { close(); onSource(option) }
                        }
                    }
                    NewsMenuPage.PICTURES -> {
                        NewsMenuBack(stringResource(R.string.news_menu_pictures)) { page = NewsMenuPage.MAIN }
                        MenuDivider()
                        Column(Modifier.width(NEWS_MENU_WIDTH_DP.dp)) {
                            for (mode in NewsPictureMode.entries) NewsChoiceOption(stringResource(newsPictureModeLabel(mode)), stringResource(newsPictureModeNote(mode)),
                                selected = mode == news.pictureMode, tag = "news-pictures-" + mode.key) { onPictures(mode) }
                        }
                        MenuDivider()
                        // Text only has nothing to limit, so the row waits for Feed pictures.
                        MenuRow(stringResource(R.string.news_pictures_wifi), tag = "news-pictures-wifi", enabled = news.pictureMode == NewsPictureMode.FEEDS,
                            checked = news.wifiOnly) { onPicturesWifi(!news.picturesWifiOnly) }
                    }
                    NewsMenuPage.SOURCES -> {
                        NewsMenuBack(stringResource(R.string.news_menu_hidden_sources)) { page = NewsMenuPage.MAIN }
                        MenuDivider()
                        for (outlet in news.hidden) NewsMenuValueRow(outlet, stringResource(R.string.news_menu_show), chevron = false) { onUnhide(outlet) }
                        if (news.hidden.size > 1) {
                            MenuDivider()
                            MenuRow(stringResource(R.string.news_menu_show_all)) { close(); onUnhideAll() }
                        }
                    }
                }
            }
        } }
        // Folio's Discover mark, at the end of the title line; it opens Discover. Drawn small, but a full-width touch target.
        Box(Modifier.height(strip).widthIn(min = FolioTouch.MIN.dp).widgetTap(onOpen)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = discover
                if (unavailable != null) stateDescription = unavailable
            }.padding(top = top, bottom = strip - top - slice), contentAlignment = Alignment.CenterEnd) {
            Icon(Icons.Rounded.Explore, null, tint = accent, modifier = Modifier.size(NEWS_MARK_DP.dp))
        }
    }
}

private const val NEWS_MENU_WIDTH_DP = 260

/** A menu row with a value on its right and, for a row that opens a list, a chevron: "Topic   Technology  >". */
@Composable
private fun NewsMenuValueRow(title: String, value: String, chevron: Boolean, tag: String? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = FolioTouch.MIN.dp).clickable(role = Role.Button, onClick = onClick)
        .then(if (tag != null) Modifier.testTag(tag) else Modifier)
        .padding(horizontal = FolioSpace.LARGE.dp, vertical = FolioSpace.MEDIUM.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = Color.White, fontSize = FolioType.CALLOUT.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(FolioSpace.SMALL.dp))
        Text(value, color = Color.White.copy(alpha = .6f), fontSize = FolioType.CALLOUT.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 120.dp))
        if (chevron) Icon(Icons.Rounded.ChevronRight, null, tint = Color.White.copy(alpha = .3f), modifier = Modifier.mirroredForRtl())
    }
}

/** While a finger is down on this part, Home leaves the hold to it ([HomeHoldClaim]), so only the story menu opens. */
private fun Modifier.holdClaim(): Modifier = pointerInput(Unit) {
    awaitEachGesture { HomeHoldClaim.downTime = awaitFirstDown(requireUnconsumed = false).uptimeMillis }
}

/**
 * The button of an empty card, drawn in the card's own ink so it reads on any wallpaper: the shared tonal button is made for dark
 * glass and its light accent text disappears on a pale card.
 */
@Composable
private fun NewsActionButton(text: String, ink: Color, onClick: () -> Unit, tag: String) {
    Box(Modifier.heightIn(min = FolioTouch.MIN.dp).clip(RoundedCornerShape(FolioRadius.CONTROL.dp)).background(ink.copy(alpha = .14f))
        .clickable(role = Role.Button, onClick = onClick).testTag(tag).padding(horizontal = FolioSpace.LARGE.dp), contentAlignment = Alignment.Center) {
        Text(text, color = ink, fontSize = FolioType.CALLOUT.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** A source's name, shown as the value on the menu's News feed row and as its choice. */
internal fun newsSourceName(source: NewsSource): Int = when (source) {
    NewsSource.GOOGLE -> R.string.news_source_google
    NewsSource.BBC -> R.string.news_source_bbc
    NewsSource.GUARDIAN -> R.string.news_source_guardian
}

/** What a source is and whom choosing it contacts, in plain words under its name. */
internal fun newsSourceNote(source: NewsSource): Int = when (source) {
    NewsSource.GOOGLE -> R.string.news_source_note_google
    NewsSource.BBC -> R.string.news_source_note_bbc
    NewsSource.GUARDIAN -> R.string.news_source_note_guardian
}

/** The short name of a picture mode, shown as the value on the menu's Pictures row. */
internal fun newsPictureModeValue(mode: NewsPictureMode): Int = when (mode) {
    NewsPictureMode.TEXT_ONLY -> R.string.news_pictures_value_text
    NewsPictureMode.FEEDS -> R.string.news_pictures_value_feeds
}

internal fun newsPictureModeLabel(mode: NewsPictureMode): Int = when (mode) {
    NewsPictureMode.TEXT_ONLY -> R.string.news_pictures_mode_text
    NewsPictureMode.FEEDS -> R.string.news_pictures_mode_feeds
}

/** What a picture mode does, in plain words: shown under its name so the choice is made knowing who is contacted. */
internal fun newsPictureModeNote(mode: NewsPictureMode): Int = when (mode) {
    NewsPictureMode.TEXT_ONLY -> R.string.news_pictures_note_text
    NewsPictureMode.FEEDS -> R.string.news_pictures_note_feeds
}

/** One choice on a menu page: a checkmark column, its name, and under it what it does and who it contacts. */
@Composable
private fun NewsChoiceOption(label: String, note: String, selected: Boolean, tag: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = FolioTouch.MIN.dp).selectable(selected, role = Role.RadioButton, onClick = onClick)
        .testTag(tag).padding(horizontal = FolioSpace.MEDIUM.dp, vertical = FolioSpace.SNUG.dp)) {
        Box(Modifier.width(20.dp).padding(top = 2.dp), contentAlignment = Alignment.TopStart) {
            if (selected) Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(16.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(label, color = Color.White, fontSize = FolioType.CALLOUT.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
            Text(note, color = Color.White.copy(alpha = .6f), fontSize = FolioType.FOOTNOTE.sp)
        }
    }
}

/** The row at the top of a second menu page: a back chevron and the page's name. */
@Composable
private fun NewsMenuBack(title: String, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = FolioTouch.MIN.dp).clickable(role = Role.Button, onClick = onBack)
        .padding(horizontal = FolioSpace.MEDIUM.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.ChevronLeft, null, tint = LocalAccent.current.ink, modifier = Modifier.mirroredForRtl())
        Text(title, color = Color.White, fontSize = FolioType.CALLOUT.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** One section in the two-column list, with iOS's leading check on the chosen one. */
@Composable
private fun NewsTopicCell(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Row(modifier.heightIn(min = FolioTouch.MIN.dp).selectable(selected, role = Role.RadioButton, onClick = onClick)
        .padding(horizontal = FolioSpace.MEDIUM.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(20.dp), contentAlignment = Alignment.CenterStart) {
            if (selected) Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(16.dp))
        }
        Text(label, color = Color.White, fontSize = FolioType.COMPACT.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** The style as a switch (List, Headline and, with pictures on, Photos), the way iOS sets a view in a menu; each part is a full-size touch target. */
@Composable
private fun NewsStyleSwitch(style: NewsStyle, options: List<NewsStyle>, onStyle: (NewsStyle) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = FolioSpace.MEDIUM.dp)) {
        for (option in options) {
            val selected = option == style
            Box(Modifier.weight(1f).heightIn(min = FolioTouch.MIN.dp).selectable(selected, role = Role.RadioButton) { onStyle(option) }
                .padding(horizontal = 2.dp, vertical = FolioSpace.SNUG.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.fillMaxSize().heightIn(min = 36.dp).clip(RoundedCornerShape(FolioRadius.CARD.dp))
                    .background(Color.White.copy(alpha = if (selected) .2f else .06f)), contentAlignment = Alignment.Center) {
                    Text(stringResource(newsStyleLabel(option)), color = Color.White, fontSize = FolioType.COMPACT.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/**
 * "Offline. Updated 3h ago" under the stories, drawn [NewsFrame.footerSlice] tall; a tap asks again. It is only for a feed that is
 * offline: a fresh one says nothing here and its "Updated 2m ago" is the menu's last row (a tall Headline card still has its freshness
 * line). The strip from the stories to the card's edge is the touch area, at least [NEWS_TOUCH_DP] tall.
 */
@Composable
private fun NewsFooterLine(footer: NewsFooter, interact: Boolean, frame: NewsFrame, onRefresh: () -> Unit, onOpen: () -> Unit) {
    val ink = LocalHomeInk.current
    val refresh = stringResource(R.string.news_refresh)
    val strip = maxOf(frame.footer, NEWS_TOUCH_DP)
    Row(Modifier.testTag("news-offline-line").fillMaxWidth().height(strip.dp).widgetTap { if (interact) onRefresh() else onOpen() }
        .semantics(mergeDescendants = true) { role = Role.Button; onClick(label = refresh, action = null) }
        .padding(top = (strip - frame.pad - frame.footerSlice).dp, bottom = frame.pad.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (footer.freshness == NewsFreshness.OFFLINE) {
            Icon(Icons.Rounded.CloudOff, null, tint = ink.newsLabel, modifier = Modifier.padding(end = FolioSpace.SNUG.dp).size(NEWS_CLOUD_DP.dp))
        }
        Text(newsFreshnessText(footer), color = ink.newsLabel, fontSize = FolioType.FOOTNOTE.sp, lineHeight = (FolioType.FOOTNOTE * NEWS_CHROME_LINE).sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The line shown for a few seconds after a source is hidden, so one slip is one tap to take back. It fades in and out. */
@Composable
private fun NewsUndoBar(outlet: String, modifier: Modifier, onUndo: () -> Unit) {
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(FolioRadius.CARD.dp)).background(FolioColors.MenuSurface)
        .semantics { liveRegion = LiveRegionMode.Polite }.padding(start = FolioSpace.MEDIUM.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.news_hid, outlet), color = Color.White, fontSize = FolioType.FOOTNOTE.sp, maxLines = 2,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Box(Modifier.heightIn(min = FolioTouch.MIN.dp).clickable(role = Role.Button, onClick = onUndo).padding(horizontal = FolioSpace.MEDIUM.dp),
            contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.news_undo), color = LocalAccent.current.ink, fontSize = FolioType.FOOTNOTE.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** The stories, or what stands in for them: gray bars while the first fetch runs, a short explanation when it failed or every source is hidden. */
@Composable
private fun ColumnScope.NewsBody(shown: List<NewsStory>, empty: NewsEmpty, layout: NewsLayout, roomy: Boolean, nowMs: Long,
    isRead: (NewsStory) -> Boolean, pictureFile: (NewsStory) -> File?, menu: StoryMenu?,
    menuStory: String?, onMenuStory: (String?) -> Unit, onStory: (NewsStory) -> Unit, onRetry: () -> Unit, onShowHidden: () -> Unit) {
    val ink = LocalHomeInk.current
    if (empty != NewsEmpty.NONE) {
        NewsEmptyState(empty, roomy, onRetry, onShowHidden)
        return
    }
    val stories = shown.take(layout.stories)
    val line = ink.secondary.copy(alpha = .2f)
    // An open menu belongs to a story the card still shows; if that story left (or the card stopped being live) it closes, and stays closed.
    LaunchedEffect(menuStory, menu == null, stories.map { it.url }) {
        if (menuStory != null && (menu == null || stories.none { it.url == menuStory })) onMenuStory(null)
    }
    // Keyed by address, so a row (and its picture and menu) follows its story when the list re-orders instead of staying in its slot.
    @Composable fun row(story: NewsStory, look: NewsLook?, modifier: Modifier, headlineSp: Int = FolioType.SUBHEAD, withPicture: Boolean = true, wrap: Boolean = false) = key(story.url) {
        NewsRow(story, nowMs, look, headlineSp, modifier, isRead(story), if (withPicture) pictureFile(story) else null, menu, wrap = wrap, menuOpen = menuStory == story.url,
            onMenuOpen = { open -> onMenuStory(if (open) story.url else if (menuStory == story.url) null else menuStory) }) { onStory(story) }
    }
    when (layout.shape) {
        NewsShape.STRIP -> row(stories[0], NewsLook.STRIP, Modifier.fillMaxWidth().weight(1f))
        NewsShape.HERO -> row(stories[0], NewsLook.HERO, Modifier.fillMaxWidth().weight(1f))
        // One large story; on a tall card the next one sits under it, so the card is not mostly empty.
        NewsShape.HEADLINE -> {
            // A lead with only words is as tall as they are and the stories under it share what is left, so a short title leaves no empty
            // band under it; a lead with a picture shares the height by the plan's weights and its picture takes the slack.
            if (layout.leadWraps) row(stories[0], NewsLook.BIG, Modifier.fillMaxWidth(), withPicture = false, wrap = true)
            else row(stories[0], NewsLook.BIG, Modifier.fillMaxWidth().weight(layout.leadWeight), withPicture = layout.leadPicture)
            stories.drop(1).forEach { story ->
                HorizontalDivider(Modifier.testTag("news-divider"), color = line, thickness = .5.dp)
                row(story, NewsLook.ROW, Modifier.fillMaxWidth().weight(1f))
            }
        }
        // Every story the same size, sharing the card's height evenly with one gap between them and no lines, as in iOS's News widget.
        // A row works out its own headline lines and picture from the height it is given.
        NewsShape.ROWS -> Column(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(layout.gapDp.dp)) {
            stories.forEach { story -> row(story, null, Modifier.fillMaxWidth().weight(1f), layout.headlineSp) }
        }
    }
}

/** What stands where the stories would be. A roomy card gets a glyph, a title, one line and a button; a short one gets a line. */
@Composable
private fun ColumnScope.NewsEmptyState(kind: NewsEmpty, roomy: Boolean, onRetry: () -> Unit, onShowHidden: () -> Unit) {
    val ink = LocalHomeInk.current
    when {
        kind == NewsEmpty.LOADING -> {
            val loading = stringResource(R.string.news_loading)
            Column(Modifier.fillMaxWidth().weight(1f).semantics(mergeDescendants = true) { contentDescription = loading },
                verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically)) {
                for (fraction in listOf(1f, .9f, .6f)) {
                    Box(Modifier.fillMaxWidth(fraction).height(12.dp).background(ink.secondary.copy(alpha = .3f), CircleShape))
                }
            }
        }
        roomy -> {
            val failed = kind == NewsEmpty.FAILED
            Column(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(if (failed) Icons.Rounded.CloudOff else Icons.Rounded.VisibilityOff, null, tint = ink.secondary, modifier = Modifier.size(28.dp))
                Spacer(Modifier.height(FolioSpace.SMALL.dp))
                Text(stringResource(if (failed) R.string.news_empty_title else R.string.news_all_hidden_title), color = ink.primary,
                    fontSize = FolioType.SUBHEAD.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                Text(stringResource(if (failed) R.string.news_empty_failed_body else R.string.news_all_hidden_body), color = ink.secondary,
                    fontSize = FolioType.FOOTNOTE.sp, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(FolioSpace.SMALL.dp))
                NewsActionButton(stringResource(if (failed) R.string.news_try_again else R.string.news_show_hidden), ink.primary,
                    if (failed) onRetry else onShowHidden, tag = if (failed) "news-retry" else "news-show-hidden")
            }
        }
        kind == NewsEmpty.FAILED -> Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.CenterStart) {
            Text(stringResource(R.string.news_failed), color = ink.secondary, fontSize = FolioType.FOOTNOTE.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        else -> Box(Modifier.fillMaxWidth().weight(1f).widgetTap(onShowHidden).semantics(mergeDescendants = true) { role = Role.Button },
            contentAlignment = Alignment.CenterStart) {
            Text(stringResource(R.string.news_all_hidden_short), color = ink.secondary, fontSize = FolioType.FOOTNOTE.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * The picture of a Strip or a Headline's second story is this square, in dp. A list row's picture is as tall as its row instead
 * ([newsPictureDp]).
 */
internal const val NEWS_THUMB_DP = 44
/** The clear space between a Headline's second story's picture and the hairline (or the card edge) above and below it. */
internal const val NEWS_THUMB_GAP_DP = 8

/** How a story's text is set: the title's size and weight, how many lines it may take, and where it sits in its box. A list row (no look) sets its own. */
private enum class NewsLook(val size: Int, val weight: FontWeight, val lines: Int, val top: Boolean, val picture: Int? = null, val banner: Boolean = false) {
    STRIP(FolioType.SUBHEAD, FontWeight.SemiBold, 2, false, picture = NEWS_THUMB_DP),
    HERO(FolioType.SUBHEAD, FontWeight.SemiBold, 5, true),
    /** The Headline lead: large type, and with a picture it is a band under the words (so the words keep to three lines). */
    BIG(FolioType.TITLE3, FontWeight.SemiBold, NEWS_HEADLINE_LEAD_LINES, true, banner = true),
    ROW(FolioType.SUBHEAD, FontWeight.Medium, 2, false, picture = NEWS_THUMB_DP),
}

/** The words of a Headline lead that has a picture keep to this many lines, so the picture has the rest. */
private const val NEWS_BANNER_LINES = 3

/** The outlet leads in semibold and the time follows lighter, as in iOS's news widgets; the line reads in its outlet's own direction. */
@Composable
private fun NewsOutletLine(story: NewsStory, time: String, direction: LayoutDirection) {
    val ink = LocalHomeInk.current
    if (story.outlet.isNotBlank() || time.isNotEmpty()) CompositionLocalProvider(LocalLayoutDirection provides direction) { Row {
        if (story.outlet.isNotBlank()) Text(story.outlet, color = ink.secondary, fontSize = FolioType.CAPTION.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        if (time.isNotEmpty()) Text(if (story.outlet.isNotBlank()) " · $time" else time, color = ink.secondary,
            fontSize = FolioType.CAPTION.sp, maxLines = 1, softWrap = false)
    } }
}

/** A story already opened in the last day is drawn at this share of its ink, so what is new stands out; its outlet keeps full strength. */
private const val NEWS_READ_TITLE_ALPHA = .65f

@Composable
private fun NewsRow(story: NewsStory, nowMs: Long, look: NewsLook?, headlineSp: Int, modifier: Modifier, read: Boolean, picture: File?, menu: StoryMenu?,
    menuOpen: Boolean, onMenuOpen: (Boolean) -> Unit, wrap: Boolean = false, onClick: () -> Unit) {
    val ink = LocalHomeInk.current
    val time = newsAgeText(newsAge(story.publishedMs, nowMs))
    val open = stringResource(R.string.news_open_story)
    val readLabel = stringResource(R.string.news_read)
    // On a card that is live, holding a story opens its menu; elsewhere the hold stays the widget's own (Home picks it up, Today View edits).
    val tap = if (menu != null) Modifier.holdClaim().combinedClickable(onLongClickLabel = stringResource(R.string.news_story_options),
        onLongClick = { onMenuOpen(true) }, onClick = onClick) else Modifier.widgetTap(onClick)
    val titleInk = if (read) ink.primary.copy(alpha = NEWS_READ_TITLE_ALPHA) else ink.primary
    // The line reads in its outlet's own direction (an English name stays at the start of its line on a right-to-left phone), not the screen's.
    val appDirection = LocalLayoutDirection.current
    val lineDirection = if (story.outlet.isBlank()) appDirection else if (startsRightToLeft(story.outlet)) LayoutDirection.Rtl else LayoutDirection.Ltr
    Box(modifier) {
        val rowSemantics: androidx.compose.ui.semantics.SemanticsPropertyReceiver.() -> Unit = {
            role = Role.Button; onClick(label = open, action = null); if (read) stateDescription = readLabel
        }
        if (look == null) {
            // A list row: the outlet's name, then the headline in as many lines as the row holds, and a picture at the end as tall as the
            // row (up to NEWS_PICTURE_MAX_DP), level with the outlet line. The time is not drawn but is still read to a screen reader.
            BoxWithConstraints(Modifier.fillMaxSize().then(tap).semantics(mergeDescendants = true, properties = rowSemantics)) {
                val scale = LocalDensity.current.fontScale
                val lines = newsHeadlineLines(maxHeight.value, headlineSp, scale)
                val side = newsPictureDp(maxHeight.value, maxWidth.value).dp
                Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f)) {
                        if (story.outlet.isNotBlank()) CompositionLocalProvider(LocalLayoutDirection provides lineDirection) {
                            Text(story.outlet, color = ink.secondary, fontSize = FolioType.CAPTION.sp, lineHeight = (FolioType.CAPTION * NEWS_CHROME_LINE).sp,
                                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth().clearAndSetSemantics {
                                    text = androidx.compose.ui.text.AnnotatedString(if (time.isEmpty()) story.outlet else "${story.outlet} \u00b7 $time")
                                })
                        }
                        Spacer(Modifier.height(FolioSpace.HAIR.dp))
                        // With no outlet line to carry it, the age is said with the headline, as text (a content description on the row
                        // would be read instead of the headline).
                        val spoken = if (story.outlet.isBlank() && time.isNotEmpty()) "$time · ${story.title}" else null
                        Text(story.title, color = titleInk, fontSize = headlineSp.sp, lineHeight = (headlineSp * NEWS_HEADLINE_LINE).sp,
                            fontWeight = FontWeight.SemiBold, maxLines = lines, overflow = TextOverflow.Ellipsis,
                            modifier = if (spoken == null) Modifier else Modifier.clearAndSetSemantics { text = androidx.compose.ui.text.AnnotatedString(spoken) })
                    }
                    // It is a decoration, so a screen reader reads the story as before.
                    if (picture != null) {
                        Spacer(Modifier.width(FolioSpace.MEDIUM.dp))
                        NewsThumb(picture, Modifier.size(side))
                    }
                }
            }
        } else if (look.banner && picture != null) {
            // The lead with a picture: the outlet, the words in up to three lines, and the picture filling the rest of the lead's height.
            Column(Modifier.fillMaxSize().then(tap).semantics(mergeDescendants = true, properties = rowSemantics).padding(vertical = FolioSpace.TINY.dp)) {
                NewsOutletLine(story, time, lineDirection)
                Spacer(Modifier.height(FolioSpace.HAIR.dp))
                Text(story.title, color = titleInk, fontSize = look.size.sp, fontWeight = look.weight, maxLines = NEWS_BANNER_LINES, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(FolioSpace.SMALL.dp))
                NewsThumb(picture, Modifier.fillMaxWidth().weight(1f))
            }
        } else Row((if (wrap) Modifier.fillMaxWidth() else Modifier.fillMaxSize()).then(tap).semantics(mergeDescendants = true, properties = rowSemantics)
            .padding(vertical = FolioSpace.TINY.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).then(if (wrap) Modifier else Modifier.fillMaxHeight()), verticalArrangement = if (look.top) Arrangement.Top else Arrangement.Center) {
                NewsOutletLine(story, time, lineDirection)
                Spacer(Modifier.height(FolioSpace.HAIR.dp))
                Text(story.title, color = titleInk, fontSize = look.size.sp, fontWeight = look.weight, maxLines = look.lines, overflow = TextOverflow.Ellipsis)
            }
            // The picture sits at the end at one fixed square size, centered in its row, with its own gap from the hairlines (the row's
            // padding plus a little more makes it NEWS_THUMB_GAP_DP). A row too short for that gives the picture less height, never less gap.
            if (picture != null && look.picture != null) {
                Spacer(Modifier.width(FolioSpace.MEDIUM.dp))
                NewsThumb(picture, Modifier.padding(vertical = (NEWS_THUMB_GAP_DP - FolioSpace.TINY).dp).size(look.picture.dp))
            }
        }
        // The Recent Activity trail says how a story menu closed when nothing the person picked closed it, so a menu that
        // vanishes on a phone can be told apart: dismissed by its popup (a touch outside it, or Back), or taken off the card.
        val openNow by rememberUpdatedState(menuOpen)
        DisposableEffect(Unit) { onDispose { if (openNow) Diagnostics.event("Story menu taken off the card while open") } } // english-only
        if (menu != null) FolioMenuPopup(menuOpen, onDismiss = { Diagnostics.event("Story menu dismissed by its popup (touch outside or Back)"); onMenuOpen(false) }, tag = "news-story") { // english-only
            MenuRow(stringResource(R.string.news_open_story), Icons.Rounded.OpenInBrowser, tag = "news-story-open") { onMenuOpen(false); menu.open(story) }
            MenuRow(stringResource(R.string.news_share), Icons.Rounded.Share, tag = "news-story-share") { onMenuOpen(false); menu.share(story) }
            MenuRow(stringResource(R.string.news_copy_link), Icons.Rounded.ContentCopy, tag = "news-story-copy") { onMenuOpen(false); menu.copy(story) }
            if (story.outlet.isNotBlank()) MenuRow(stringResource(R.string.news_show_less, story.outlet.trim()), Icons.Rounded.VisibilityOff,
                tag = "news-story-hide", maxLines = 2) { onMenuOpen(false); menu.hide(story) }
            MenuDivider()
            MenuRow(stringResource(R.string.news_edit_widget), Icons.Rounded.Edit, tag = "news-story-edit") { onMenuOpen(false); menu.edit() }
        }
    }
}

/** Whether [text] starts with a letter that reads right to left (Arabic, Hebrew); false for Latin letters or when it has no letters. */
internal fun startsRightToLeft(text: String): Boolean {
    var i = 0
    while (i < text.length) {
        val cp = text.codePointAt(i)
        when (Character.getDirectionality(cp)) {
            Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> return true
            Character.DIRECTIONALITY_LEFT_TO_RIGHT -> return false
        }
        i += Character.charCount(cp)
    }
    return false
}

/** How long a picture takes to come in once it is read from the phone, in milliseconds. */
private const val NEWS_PICTURE_FADE_MS = 250

/**
 * A story picture, drawn into the space its row already set aside for it. It is read from the phone own copy, off the main thread, and
 * comes in with one slow fade (no fade under Reduce Motion); until then the space is a quiet tint, not an empty box.
 */
@Composable
private fun NewsThumb(file: File, modifier: Modifier) {
    val ink = LocalHomeInk.current
    val bitmap by produceState<ImageBitmap?>(null, file.path) {
        value = withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeFile(file.path)?.asImageBitmap() }.getOrNull() }
    }
    val still = LocalReduceMotion.current
    val alpha by animateFloatAsState(if (bitmap != null) 1f else 0f, if (still) snap() else tween(NEWS_PICTURE_FADE_MS), label = "news picture")
    // One corner radius for every picture; the crop is centered, so a wide picture loses equal strips from both sides.
    Box(modifier.testTag("news-thumb").clip(RoundedCornerShape(FolioRadius.CONTROL.dp)).background(ink.secondary.copy(alpha = .12f))) {
        bitmap?.let { Image(it, null, Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha }, contentScale = ContentScale.Crop, alignment = Alignment.Center) }
    }
}
