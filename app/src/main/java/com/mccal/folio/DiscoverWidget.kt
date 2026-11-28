package com.mccal.folio

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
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

/** How the card lays itself out at a height: whether it has the header row, and how many stories it shows. */
internal data class NewsLayout(val header: Boolean, val rows: Int)

/** Below this height the card is a strip: no header, one story. */
internal const val NEWS_STRIP_BELOW_DP = 110f
private const val NEWS_PADDING_DP = 24f
private const val NEWS_HEADER_DP = 44f
private const val NEWS_ROW_DP = 64f
internal const val NEWS_MAX_ROWS = 6

/** What fits in [heightDp]: a strip shows one story; Headline shows one large story under the header; List shows as many rows as fit. */
internal fun newsLayout(style: NewsStyle, heightDp: Float): NewsLayout = when {
    heightDp < NEWS_STRIP_BELOW_DP -> NewsLayout(header = false, rows = 1)
    style == NewsStyle.HEADLINE -> NewsLayout(header = true, rows = 1)
    else -> NewsLayout(header = true, rows = ((heightDp - NEWS_PADDING_DP - NEWS_HEADER_DP) / NEWS_ROW_DP).toInt().coerceIn(1, NEWS_MAX_ROWS))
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

/** The styles the menu offers. Photos waits for feeds that carry pictures; Google News has none. */
internal val NEWS_MENU_STYLES = listOf(NewsStyle.LIST, NewsStyle.HEADLINE)

/** How often the card asks for fresh stories while Home is open. The stories themselves are only fetched again once [NEWS_MAX_AGE_MS] old. */
internal const val NEWS_REFRESH_EVERY_MS = 5 * 60_000L

/** Opens a story's address in the person's browser; false when it is not https or nothing could open it. */
internal fun openNewsStory(context: Context, url: String): Boolean {
    if (!url.startsWith("https://")) return false
    return runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess
}

/**
 * Home's Discover widget: Google News stories on Home, in the frosted glass the other cards use. Google draws the real Discover feed in
 * its own window, so the card cannot show that; it shows the public Google News headlines for the section the person picks, and its
 * header ("Discover") still opens Discover (or the Google app when Discover is refused). A story opens in the browser.
 *
 * How many stories show follows the card's height ([newsLayout]), the stories refresh while Home is open ([NEWS_REFRESH_EVERY_MS]), and
 * the last ones stay on the phone for when there is no connection. While Home is being edited, and in the gallery, every tap chooses
 * the widget through [onOpen] instead. Nothing on the card moves or fades, so Reduce Motion needs nothing from it.
 */
@Composable
internal fun DiscoverWidgetCard(live: Boolean, onOpen: (DiscoverCardState) -> Unit) {
    val context = LocalContext.current
    val edit = LocalHomeEdit.current
    val scope = rememberCoroutineScope()
    val googleInstalled = remember { context.packageManager.getLaunchIntentForPackage(DiscoverClient.GOOGLE_PACKAGE) != null }
    val refused by DiscoverAvailability.refused.collectAsStateWithLifecycle()
    // The gallery shows the card as it starts, not as this phone's Google app answers.
    val state = if (live) discoverCardState(googleInstalled, refused) else DiscoverCardState.READY
    // With no Google app the answer is never used (no Google app beats a refusal), so the card does not ask.
    if (live && googleInstalled) LaunchedEffect(Unit) { DiscoverAvailability.refreshIfStale(context) }
    // Read once before the first frame, so saved stories draw at once. Idempotent, so a recomposition that repeats it is harmless.
    remember(context) { DiscoverNews.ensureLoaded(context); true }
    val news by DiscoverNews.state.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // STARTED, not RESUMED: Folio's own Discover host window sits over Home and keeps Home started but never resumed.
    if (live) LaunchedEffect(Unit) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) { DiscoverNews.refresh(context); delay(NEWS_REFRESH_EVERY_MS) }
        }
    }
    val tick by rememberMinuteTick()
    val nowMs = remember(tick, news.stories) { System.currentTimeMillis() }
    val interact = live && !edit.active
    val failedEmpty = news.stories.isEmpty() && news.failed
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val layout = newsLayout(news.style, maxHeight.value)
        // GlassCard shrinks its content on a short card (down to 60%) so a clock fits; headlines are read at full size, so undo that.
        val shrink = (minOf(maxWidth, maxHeight) / 150.dp).coerceIn(.6f, 1f)
        GlassCard(onClick = {
            if (interact && failedEmpty) scope.launch { DiscoverNews.refresh(context, force = true) } else onOpen(state)
        }) {
            val inner = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(inner.density / shrink, inner.fontScale)) {
                Column(Modifier.fillMaxSize()) {
                    if (layout.header) NewsHeader(news.topic, news.style, state, interact,
                        onOpen = { onOpen(state) },
                        onTopic = { topic -> DiscoverNews.setTopic(context, topic); scope.launch { DiscoverNews.refresh(context) } },
                        onStyle = { style -> DiscoverNews.setStyle(context, style) })
                    NewsBody(news, layout, nowMs) { story -> if (!(interact && openNewsStory(context, story.url))) onOpen(state) }
                }
            }
        }
    }
}

@Composable
private fun NewsHeader(topic: NewsTopic, style: NewsStyle, state: DiscoverCardState, interact: Boolean, onOpen: () -> Unit,
    onTopic: (NewsTopic) -> Unit, onStyle: (NewsStyle) -> Unit) {
    val ink = LocalHomeInk.current
    var menu by remember { mutableStateOf(false) }
    val unavailable = when (state) {
        DiscoverCardState.READY -> null
        DiscoverCardState.UNAVAILABLE -> stringResource(R.string.discover_widget_unavailable)
        DiscoverCardState.NO_GOOGLE -> stringResource(R.string.discover_widget_needs_google)
    }
    val choose = stringResource(R.string.news_choose_topic)
    Row(Modifier.fillMaxWidth().heightIn(min = NEWS_HEADER_DP.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).heightIn(min = NEWS_HEADER_DP.dp).widgetTap(onOpen)
            .semantics(mergeDescendants = true) { role = Role.Button; if (unavailable != null) stateDescription = unavailable },
            verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Explore, null, tint = ink.primary, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(FolioSpace.SMALL.dp))
            Text(stringResource(R.string.discover), color = ink.primary, fontSize = FolioType.SUBHEAD.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box {
            Row(Modifier.heightIn(min = NEWS_HEADER_DP.dp).widgetTap { if (interact) menu = true else onOpen() }
                .semantics(mergeDescendants = true) { role = Role.Button; contentDescription = choose },
                verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(newsTopicLabel(topic)), color = ink.secondary, fontSize = FolioType.FOOTNOTE.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 120.dp))
                Icon(Icons.Rounded.UnfoldMore, null, tint = ink.secondary, modifier = Modifier.padding(start = FolioSpace.HAIR.dp).size(16.dp))
            }
            FolioMenuPopup(menu, onDismiss = { menu = false }, tag = "news-menu") {
                for (option in NewsTopic.entries) NewsMenuRow(stringResource(newsTopicLabel(option)), option == topic) { menu = false; onTopic(option) }
                HorizontalDivider(color = Color.White.copy(alpha = .1f), thickness = .5.dp)
                Text(stringResource(R.string.style), color = Color.White.copy(alpha = .6f), fontSize = FolioType.FOOTNOTE.sp,
                    modifier = Modifier.padding(start = FolioSpace.MEDIUM.dp, top = FolioSpace.SMALL.dp, end = FolioSpace.MEDIUM.dp))
                for (option in NEWS_MENU_STYLES) NewsMenuRow(stringResource(newsStyleLabel(option)), option == style) { menu = false; onStyle(option) }
            }
        }
    }
}

@Composable
private fun NewsMenuRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).selectable(selected, role = Role.RadioButton, onClick = onClick)
        .padding(horizontal = FolioSpace.MEDIUM.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(24.dp), contentAlignment = Alignment.CenterStart) {
            if (selected) Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(18.dp))
        }
        Text(label, color = Color.White, fontSize = FolioType.BODY.sp)
    }
}

/** The stories, or what stands in for them: flat gray bars while the first fetch runs, a line when it failed with nothing saved. */
@Composable
private fun ColumnScope.NewsBody(news: NewsState, layout: NewsLayout, nowMs: Long, onStory: (NewsStory) -> Unit) {
    val ink = LocalHomeInk.current
    val shown = news.stories.take(layout.rows)
    if (shown.isEmpty()) {
        if (news.failed) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.CenterStart) {
                Text(stringResource(R.string.news_failed), color = ink.secondary, fontSize = FolioType.FOOTNOTE.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        } else {
            Column(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically)) {
                for (fraction in listOf(1f, .9f, .6f)) {
                    Box(Modifier.fillMaxWidth(fraction).height(12.dp).background(ink.secondary.copy(alpha = .3f), CircleShape))
                }
            }
        }
        return
    }
    val large = news.style == NewsStyle.HEADLINE && layout.header
    shown.forEachIndexed { index, story ->
        if (index > 0) HorizontalDivider(color = ink.secondary.copy(alpha = .25f), thickness = .5.dp)
        NewsRow(story, nowMs, large, Modifier.fillMaxWidth().weight(1f)) { onStory(story) }
    }
}

@Composable
private fun NewsRow(story: NewsStory, nowMs: Long, large: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val ink = LocalHomeInk.current
    val age = newsAge(story.publishedMs, nowMs)
    val time = when (age.unit) {
        NewsAgeUnit.UNKNOWN -> ""
        NewsAgeUnit.NOW -> stringResource(R.string.time_now)
        NewsAgeUnit.MINUTES -> pluralStringResource(R.plurals.minutes_ago, age.count, age.count)
        NewsAgeUnit.HOURS -> pluralStringResource(R.plurals.hours_ago, age.count, age.count)
        NewsAgeUnit.DAYS -> pluralStringResource(R.plurals.days_ago, age.count, age.count)
    }
    val meta = listOf(story.outlet, time).filter { it.isNotBlank() }.joinToString(" · ")
    val open = stringResource(R.string.news_open_story)
    Column(modifier.widgetTap(onClick).semantics(mergeDescendants = true) { role = Role.Button; onClick(label = open, action = null) }.padding(vertical = FolioSpace.TINY.dp),
        verticalArrangement = Arrangement.Center) {
        if (meta.isNotEmpty()) Text(meta, color = ink.secondary, fontSize = FolioType.GROUP_LABEL.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(story.title, color = ink.primary, fontSize = (if (large) FolioType.TITLE3 else FolioType.SUBHEAD).sp, fontWeight = FontWeight.Medium,
            maxLines = if (large) 5 else 2, overflow = TextOverflow.Ellipsis)
    }
}
