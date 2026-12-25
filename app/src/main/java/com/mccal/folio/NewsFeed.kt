package com.mccal.folio

import android.content.Context
import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.time.OffsetDateTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One story in the Discover widget: where it is from, when, where a tap goes, and its picture when the feed gives one. */
internal data class NewsStory(val title: String, val outlet: String, val url: String, val publishedMs: Long, val imageUrl: String? = null)

/** The Google News sections the widget can show. [section] is the name Google's headline feeds use; Top has none. */
internal enum class NewsTopic(val key: String, val section: String?) {
    TOP("top", null), WORLD("world", "WORLD"), NATION("nation", "NATION"), BUSINESS("business", "BUSINESS"),
    TECHNOLOGY("technology", "TECHNOLOGY"), SPORTS("sports", "SPORTS"), SCIENCE("science", "SCIENCE"),
    HEALTH("health", "HEALTH"), ENTERTAINMENT("entertainment", "ENTERTAINMENT");

    companion object {
        fun fromKey(key: String?): NewsTopic = entries.firstOrNull { it.key == key } ?: TOP
    }
}

/**
 * Where a card's headlines come from, chosen in the card's News feed menu. Google News is the default and carries no pictures; the
 * others are outlets' own public feeds that do. Each is asked for its headlines only (and, with Feed pictures on, for the pictures its
 * feed names), always as "Folio", on the card's own refresh and no sooner. A source offers only the sections its feed has.
 */
internal enum class NewsSource(val key: String, val outlet: String, val host: String, val carriesPictures: Boolean) {
    GOOGLE("google", "", "news.google.com", false),
    BBC("bbc", "BBC News", "feeds.bbci.co.uk", true),  // english-only
    GUARDIAN("guardian", "The Guardian", "www.theguardian.com", true);  // english-only

    /** The feed of [topic], or null when this source has none for it. Google News depends on the phone's language and region. */
    fun feedUrl(topic: NewsTopic, locale: NewsLocale): String? = when (this) {
        GOOGLE -> newsFeedUrl(topic, locale)
        BBC -> BBC_FEEDS[topic]?.let { "https://feeds.bbci.co.uk/$it" }
        GUARDIAN -> GUARDIAN_FEEDS[topic]?.let { "https://www.theguardian.com/$it" }
    }

    fun offers(topic: NewsTopic): Boolean = feedUrl(topic, newsLocale("en", "US")) != null

    companion object {
        fun fromKey(key: String?): NewsSource = entries.firstOrNull { it.key == key } ?: GOOGLE

        /** The source whose feed [url] is, or null for any other address: a feed is fetched from these hosts over https and nowhere else. */
        fun forFeedUrl(url: String): NewsSource? {
            val parsed = publicHttpsUrl(url) ?: return null
            val host = parsed.host.lowercase(Locale.ROOT)
            return entries.firstOrNull { it.host == host }
        }

        private val BBC_FEEDS = mapOf(
            NewsTopic.TOP to "news/rss.xml", NewsTopic.WORLD to "news/world/rss.xml", NewsTopic.BUSINESS to "news/business/rss.xml",
            NewsTopic.TECHNOLOGY to "news/technology/rss.xml", NewsTopic.SPORTS to "sport/rss.xml", NewsTopic.SCIENCE to "news/science_and_environment/rss.xml",
            NewsTopic.HEALTH to "news/health/rss.xml", NewsTopic.ENTERTAINMENT to "news/entertainment_and_arts/rss.xml",
        )
        private val GUARDIAN_FEEDS = mapOf(
            NewsTopic.TOP to "international/rss", NewsTopic.WORLD to "world/rss", NewsTopic.BUSINESS to "uk/business/rss",
            NewsTopic.TECHNOLOGY to "technology/rss", NewsTopic.SPORTS to "sport/rss", NewsTopic.SCIENCE to "science/rss",
            NewsTopic.HEALTH to "society/health/rss", NewsTopic.ENTERTAINMENT to "culture/rss",
        )
    }
}

/** Where a source's saved stories, fetch time and cache validator live in the preferences. Google News keeps the keys it always had. */
internal fun newsStoriesKey(source: NewsSource, topic: NewsTopic) = if (source == NewsSource.GOOGLE) "stories_${topic.key}" else "stories_${source.key}_${topic.key}"
internal fun newsUpdatedKey(source: NewsSource, topic: NewsTopic) = if (source == NewsSource.GOOGLE) "updated_${topic.key}" else "updated_${source.key}_${topic.key}"
internal fun newsValidatorKey(source: NewsSource, topic: NewsTopic) = "validator_${source.key}_${topic.key}"

/**
 * How the widget lays its stories out. List is a headline per row with its outlet and time, Headline is one story in large type, and
 * Photos is the same list with a picture on each story that has one (only feeds that carry pictures do; Google News has none, so Photos
 * shows as List there).
 */
internal enum class NewsStyle(val key: String) {
    LIST("list"), HEADLINE("headline"), PHOTOS("photos");

    companion object {
        fun fromKey(key: String?): NewsStyle = entries.firstOrNull { it.key == key } ?: LIST
    }
}

/**
 * Where a card's pictures come from, chosen in the card's Pictures menu. [TEXT_ONLY] is the default: nothing extra is ever fetched.
 * [FEEDS] downloads only the picture a news feed already names for a story (the feed's own host is already being asked for the
 * headlines; the picture's host is asked for the picture). No article page is ever opened.
 */
internal enum class NewsPictureMode(val key: String) {
    TEXT_ONLY("text"), FEEDS("feeds");

    companion object {
        fun fromKey(key: String?): NewsPictureMode = entries.firstOrNull { it.key == key } ?: TEXT_ONLY
    }
}

/** The language and edition Google News is asked for, from the phone's own locale (United States English when it has none). */
internal data class NewsLocale(val hl: String, val gl: String, val ceid: String)

internal fun newsLocale(language: String, country: String): NewsLocale {
    val lang = language.trim().ifEmpty { "en" }.lowercase(Locale.ROOT)
    val region = country.trim().ifEmpty { "US" }.uppercase(Locale.ROOT)
    return NewsLocale(hl = "$lang-$region", gl = region, ceid = "$region:$lang")
}

internal fun newsFeedUrl(topic: NewsTopic, locale: NewsLocale): String {
    val query = "hl=${locale.hl}&gl=${locale.gl}&ceid=${locale.ceid}"
    return if (topic.section == null) "https://news.google.com/rss?$query"
    else "https://news.google.com/rss/headlines/section/topic/${topic.section}?$query"
}

/** Stories older than this are fetched again as Home appears; younger ones are shown as they are. */
internal const val NEWS_MAX_AGE_MS = 20 * 60_000L

/** True when [updatedMs] is unknown, in the future (the clock moved) or at least [maxAgeMs] old. */
internal fun newsIsStale(updatedMs: Long, nowMs: Long, maxAgeMs: Long = NEWS_MAX_AGE_MS): Boolean =
    updatedMs <= 0L || nowMs < updatedMs || nowMs - updatedMs >= maxAgeMs

/** "Headline - Outlet" without the outlet: Google News adds the name to every title, and the card shows it on its own line. */
internal fun cleanHeadline(title: String, outlet: String): String {
    val flat = title.replace(Regex("\\s+"), " ").trim()
    if (outlet.isBlank()) return flat
    for (dash in listOf(" - ", " – ", " — ")) {
        if (flat.endsWith("$dash$outlet")) return flat.removeSuffix("$dash$outlet").trim()
    }
    return flat
}

/** A feed's date as milliseconds: RSS's RFC 1123 or Atom's ISO 8601; 0 when it is neither. */
internal fun parseNewsDate(text: String): Long {
    val value = text.trim()
    if (value.isEmpty()) return 0L
    return runCatching { ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }.getOrNull()
        ?: runCatching { OffsetDateTime.parse(value).toInstant().toEpochMilli() }.getOrNull()
        ?: 0L
}

/**
 * Reads the stories out of an RSS or Atom feed. Only https links and pictures are kept (a tap opens the link in a browser, and the
 * widget never loads from plain http), a story without a headline or a link is skipped, and a feed that breaks halfway keeps what
 * was read before the break.
 */
internal object NewsParser {
    const val MAX_STORIES = 30

    fun parse(input: InputStream, defaultOutlet: String = ""): List<NewsStory> {
        val stories = ArrayList<NewsStory>()
        runCatching {
            val parser = Xml.newPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            parser.setInput(input, null)
            var inItem = false
            var title = ""; var link = ""; var date = ""; var source = ""; var image: String? = null
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT && stories.size < MAX_STORIES) {
                if (event == XmlPullParser.START_TAG) {
                    when (parser.name) {
                        "item", "entry" -> { inItem = true; title = ""; link = ""; date = ""; source = ""; image = null }
                        "title" -> if (inItem) title = parser.nextText()
                        // RSS has the address as text; Atom has it in href, and an entry may have several links (the article, a picture, itself).
                        "link" -> if (inItem) {
                            val href = parser.getAttributeValue(null, "href")
                            val rel = parser.getAttributeValue(null, "rel")
                            val text = parser.nextText()
                            if (href == null) { if (link.isEmpty()) link = text }
                            else if (link.isEmpty() || rel == "alternate") link = href
                        }
                        "pubDate", "published", "updated", "dc:date" -> if (inItem) date = parser.nextText()
                        // Google News names the outlet here; an Atom <source> has no url attribute and is left alone.
                        "source" -> if (inItem && parser.getAttributeValue(null, "url") != null) source = parser.nextText()
                        "media:thumbnail", "media:content" -> if (inItem && image == null) image = parser.getAttributeValue(null, "url")
                        "enclosure" -> if (inItem && image == null && parser.getAttributeValue(null, "type")?.startsWith("image/") == true)
                            image = parser.getAttributeValue(null, "url")
                    }
                } else if (event == XmlPullParser.END_TAG && (parser.name == "item" || parser.name == "entry") && inItem) {
                    inItem = false
                    val url = link.trim()
                    val outlet = source.trim().ifEmpty { defaultOutlet }
                    val headline = cleanHeadline(title, outlet)
                    if (headline.isNotEmpty() && url.startsWith("https://")) {
                        stories += NewsStory(headline, outlet, url, parseNewsDate(date), image?.trim()?.takeIf { it.startsWith("https://") })
                    }
                }
                event = parser.next()
            }
        }
        return stories
    }
}

/** One feed to fetch: its address, the outlet to credit when its stories name none, and what the server said last time (null to ask for everything). */
internal class FeedRequest(val url: String, val outlet: String, val validator: FeedValidator?)

/** What a feed fetch came to: the stories (with the validator to send next time), or the server's word that nothing changed. */
internal sealed interface FeedAnswer {
    class Fresh(val stories: List<NewsStory>, val validator: FeedValidator? = null) : FeedAnswer
    object Unchanged : FeedAnswer
}

/** A fetch that knows only addresses and stories, for a test's stand-in: it never says "unchanged". */
internal fun plainFetcher(read: (String) -> List<NewsStory>): (FeedRequest) -> FeedAnswer = { request -> FeedAnswer.Fresh(read(request.url)) }

/** Downloads one feed: https to a known source's host only, short timeouts, a size cap so a bad answer cannot fill the phone, conditional when it can be. */
internal object NewsFetcher {
    const val MAX_BYTES = 1_000_000

    fun allowed(url: String): Boolean = NewsSource.forFeedUrl(url) != null

    fun fetch(request: FeedRequest): FeedAnswer {
        val source = requireNotNull(NewsSource.forFeedUrl(request.url)) { "Not a news feed address" }  // english-only
        // Read by a server, never shown to anyone.
        val answer = NewsHttp.get(URL(request.url), MAX_BYTES, "application/rss+xml, application/xml;q=0.9, text/xml;q=0.8",  // english-only
            onlyHosts = setOf(source.host), validator = request.validator)
        if (answer.status == HttpURLConnection.HTTP_NOT_MODIFIED) return FeedAnswer.Unchanged
        return FeedAnswer.Fresh(NewsParser.parse(ByteArrayInputStream(answer.bytes), request.outlet), answer.validator)
    }
}

internal fun encodeStories(stories: List<NewsStory>): String = JSONArray().also { array ->
    for (story in stories) array.put(JSONObject().put("t", story.title).put("o", story.outlet).put("u", story.url).put("p", story.publishedMs)
        .also { if (story.imageUrl != null) it.put("i", story.imageUrl) })
}.toString()

internal fun decodeStories(text: String?): List<NewsStory> {
    if (text.isNullOrBlank()) return emptyList()
    return runCatching {
        val array = JSONArray(text)
        (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val title = item.optString("t"); val url = item.optString("u")
            if (title.isEmpty() || !url.startsWith("https://")) null
            else NewsStory(title, item.optString("o"), url, item.optLong("p"), item.optString("i").takeIf { it.startsWith("https://") })
        }
    }.getOrDefault(emptyList())
}

/** A short stable number for a story's address, so the phone can remember a story was opened without keeping the address itself (64-bit FNV-1a). */
internal fun newsStoryKey(url: String): Long {
    var hash = 0xcbf29ce484222325UL.toLong()
    for (byte in url.toByteArray(Charsets.UTF_8)) hash = (hash xor (byte.toLong() and 0xff)) * 0x100000001b3L
    return hash
}

/** An opened story is remembered for this long, then forgotten: stories leave the feed in about a day, so the list never grows. */
internal const val NEWS_READ_FORGET_MS = 24 * 3_600_000L
/** The most opened stories remembered at once; the newest stay. */
internal const val NEWS_READ_MAX = 200
/** The most sources a person can hide; the oldest hidden is let go first. */
internal const val NEWS_HIDDEN_MAX = 50
/** A tap on the updated line asks Google News again at most this often, so a run of taps is one request. */
internal const val NEWS_MANUAL_REFRESH_MIN_MS = 30_000L

/** Keeps the opened stories that are under a day old (and not from the future, when the clock moved), at most [NEWS_READ_MAX] of the newest. */
internal fun pruneRead(read: Map<Long, Long>, nowMs: Long): Map<Long, Long> =
    read.filter { (_, openedMs) -> openedMs in 1..nowMs && nowMs - openedMs < NEWS_READ_FORGET_MS }
        .entries.sortedByDescending { it.value }.take(NEWS_READ_MAX).associate { it.key to it.value }

internal fun encodeRead(read: Map<Long, Long>): String = JSONObject().also { json ->
    for ((key, openedMs) in read) json.put(java.lang.Long.toHexString(key), openedMs)
}.toString()

internal fun decodeRead(text: String?): Map<Long, Long> {
    if (text.isNullOrBlank()) return emptyMap()
    return runCatching {
        val json = JSONObject(text)
        json.keys().asSequence().mapNotNull { name ->
            val key = runCatching { java.lang.Long.parseUnsignedLong(name, 16) }.getOrNull() ?: return@mapNotNull null
            key to json.optLong(name)
        }.toMap()
    }.getOrDefault(emptyMap())
}

private fun sameOutlet(a: String, b: String) = a.trim().equals(b.trim(), ignoreCase = true)

/** [hidden] with [outlet] added (case and spacing do not make a second entry); a blank outlet adds nothing, and the oldest goes at [NEWS_HIDDEN_MAX]. */
internal fun hideOutlet(hidden: List<String>, outlet: String): List<String> {
    val name = outlet.trim()
    if (name.isEmpty() || hidden.any { sameOutlet(it, name) }) return hidden
    return (hidden + name).takeLast(NEWS_HIDDEN_MAX)
}

internal fun showOutlet(hidden: List<String>, outlet: String): List<String> = hidden.filterNot { sameOutlet(it, outlet) }

internal fun isOutletHidden(hidden: List<String>, outlet: String): Boolean = outlet.isNotBlank() && hidden.any { sameOutlet(it, outlet) }

/** The stories whose outlet the person has not hidden. A story with no outlet cannot be hidden, so it always stays. */
internal fun visibleStories(stories: List<NewsStory>, hidden: List<String>): List<NewsStory> =
    if (hidden.isEmpty()) stories else stories.filterNot { isOutletHidden(hidden, it.outlet) }

internal fun encodeHidden(hidden: List<String>): String = JSONArray().also { array -> hidden.forEach { array.put(it) } }.toString()

internal fun decodeHidden(text: String?): List<String> {
    if (text.isNullOrBlank()) return emptyList()
    return runCatching {
        val array = JSONArray(text)
        (0 until array.length()).map { array.optString(it).trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase(Locale.ROOT) }.takeLast(NEWS_HIDDEN_MAX)
    }.getOrDefault(emptyList())
}

/** After a 429 or a 5xx a source is left alone for this long, doubling with each failure in a row up to [NEWS_BACKOFF_MAX_MS]. */
internal const val NEWS_BACKOFF_BASE_MS = NEWS_MAX_AGE_MS
internal const val NEWS_BACKOFF_MAX_MS = 6 * 3_600_000L
/** A server's own Retry-After is honored, but never for longer than a day. */
internal const val NEWS_RETRY_AFTER_MAX_SEC = 86_400L

/** How long to leave a source alone after its [failures]th failure in a row (1 for the first), or as long as the server asked if that is longer. */
internal fun newsBackoffMs(failures: Int, retryAfterSec: Long?): Long {
    val own = minOf(NEWS_BACKOFF_BASE_MS shl (failures - 1).coerceIn(0, 6), NEWS_BACKOFF_MAX_MS)
    val told = (retryAfterSec ?: 0L).coerceIn(0L, NEWS_RETRY_AFTER_MAX_SEC) * 1000L
    return maxOf(own, told)
}

/** True for the answers that mean "slow down": too many requests, or the server itself failing. */
internal fun newsIsBackoffStatus(code: Int) = code == 429 || code in 500..599

internal fun encodeBackoff(untilMs: Long, failures: Int) = "$untilMs,$failures"

/** The saved wait as (until, failures); a missing or odd one is no wait, and one more than a day ahead is a moved clock and ignored. */
internal fun decodeBackoff(text: String?, nowMs: Long): Pair<Long, Int> {
    val parts = text?.split(',') ?: return 0L to 0
    val until = parts.getOrNull(0)?.toLongOrNull() ?: return 0L to 0
    val failures = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 50) ?: 0
    return if (until - nowMs > NEWS_RETRY_AFTER_MAX_SEC * 1000L) 0L to 0 else until to failures
}

internal fun encodeValidator(validator: FeedValidator): String = JSONObject().also { json ->
    validator.etag?.let { json.put("e", it) }; validator.lastModified?.let { json.put("m", it) }
}.toString()

internal fun decodeValidator(text: String?): FeedValidator? {
    if (text.isNullOrBlank()) return null
    return runCatching {
        val json = JSONObject(text)
        FeedValidator(cleanValidatorText(json.optString("e").ifEmpty { null }), cleanValidatorText(json.optString("m").ifEmpty { null })).takeUnless { it.isEmpty }
    }.getOrNull()
}

/** What the card draws: the section, its stories (the last good ones stay while a fetch runs or fails), and how the last fetch went. */
internal data class NewsState(
    val topic: NewsTopic = NewsTopic.TOP,
    val style: NewsStyle = NewsStyle.LIST,
    val stories: List<NewsStory> = emptyList(),
    val updatedMs: Long = 0L,
    val loading: Boolean = false,
    val failed: Boolean = false,
    /** Outlets the person chose to see less of. They stay on the phone, apply to every section, and never leave it. */
    val hidden: List<String> = emptyList(),
    /** Stories the person opened (see [newsStoryKey]) and when, so the card can dim them. Forgotten after [NEWS_READ_FORGET_MS]. */
    val read: Map<Long, Long> = emptyMap(),
    /** Where pictures come from. Text only until the person picks another: then nothing beyond the feed is fetched ([NewsPictures]). */
    val pictureMode: NewsPictureMode = NewsPictureMode.TEXT_ONLY,
    /** Feed pictures: fetch them only on unmetered Wi-Fi (or Ethernet). On until the person turns it off. */
    val picturesWifiOnly: Boolean = true,
    /** Where headlines come from. Google News until the person picks another. */
    val source: NewsSource = NewsSource.GOOGLE,
) {
    val pictures: Boolean get() = pictureMode != NewsPictureMode.TEXT_ONLY
    val wifiOnly: Boolean get() = picturesWifiOnly
}

/** What the line under the stories says about their freshness. */
internal enum class NewsFreshness { NONE, UPDATING, UPDATED, OFFLINE }

internal data class NewsFooter(val freshness: NewsFreshness, val age: NewsAge = NewsAge(NewsAgeUnit.UNKNOWN))

/**
 * "Updating", "Updated 2m ago", or "Offline. Updated 3h ago": offline is said only when the last try failed and the saved stories are
 * past [NEWS_MAX_AGE_MS], so a blip right after a good fetch does not worry anyone. Nothing when no stories were ever saved.
 */
internal fun newsFooter(news: NewsState, nowMs: Long): NewsFooter = when {
    news.stories.isEmpty() -> NewsFooter(NewsFreshness.NONE)
    news.loading -> NewsFooter(NewsFreshness.UPDATING)
    news.updatedMs <= 0L -> NewsFooter(if (news.failed) NewsFreshness.OFFLINE else NewsFreshness.NONE)
    news.failed && newsIsStale(news.updatedMs, nowMs) -> NewsFooter(NewsFreshness.OFFLINE, newsAge(news.updatedMs, nowMs))
    else -> NewsFooter(NewsFreshness.UPDATED, newsAge(news.updatedMs, nowMs))
}

/** True when a tap on the updated line may ask Google News again: never while a fetch runs, always after a failure, else not within 30 seconds of a good one. */
internal fun newsMayRefreshNow(news: NewsState, nowMs: Long): Boolean =
    !news.loading && (news.failed || news.updatedMs <= 0L || nowMs < news.updatedMs || nowMs - news.updatedMs >= NEWS_MANUAL_REFRESH_MIN_MS)

/** What the card shows in place of stories: nothing is missing, the first fetch runs, it failed with nothing saved, or every outlet is hidden. */
internal enum class NewsEmpty { NONE, LOADING, FAILED, ALL_HIDDEN }

internal fun newsEmpty(news: NewsState): NewsEmpty = when {
    visibleStories(news.stories, news.hidden).isNotEmpty() -> NewsEmpty.NONE
    news.stories.isNotEmpty() -> NewsEmpty.ALL_HIDDEN
    news.failed -> NewsEmpty.FAILED
    else -> NewsEmpty.LOADING
}

/**
 * The stories behind the Discover widget. It remembers the section and the last stories of each section on the phone, so the card draws at
 * once and still has something to show with no connection, and it asks Google News again only when those are [NEWS_MAX_AGE_MS] old.
 */
internal object DiscoverNews {
    private val mutable = MutableStateFlow(NewsState())
    val state: StateFlow<NewsState> = mutable

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(NEWS_PREFS, Context.MODE_PRIVATE)

    private var loaded = false

    /** Where [refresh] gets stories unless it is handed another source: the chosen feed, or a test's stand-in. */
    @Volatile internal var fetcher: (FeedRequest) -> FeedAnswer = NewsFetcher::fetch

    /** How long the "Hid Outlet. Undo" line stays on the card; a test's stand-in keeps it up so the test can look at it. */
    @Volatile internal var undoMs: Long = NEWS_UNDO_MS

    /** Reads the saved section, style and stories once per process; later calls leave what is in memory alone. */
    fun ensureLoaded(context: Context) { if (!loaded) load(context) }

    /** Reads the saved section, style and stories again. */
    fun load(context: Context) {
        val prefs = prefs(context)
        val source = NewsSource.fromKey(prefs.getString("source", null))
        // A section the chosen source has no feed for falls back to Top stories, which every source has.
        val topic = NewsTopic.fromKey(prefs.getString("topic", null)).let { if (source.offers(it)) it else NewsTopic.TOP }
        loaded = true
        mutable.value = NewsState(topic, NewsStyle.fromKey(prefs.getString("style", null)),
            decodeStories(prefs.getString(newsStoriesKey(source, topic), null)), prefs.getLong(newsUpdatedKey(source, topic), 0L),
            hidden = decodeHidden(prefs.getString("hidden", null)),
            read = pruneRead(decodeRead(prefs.getString("read", null)), System.currentTimeMillis()),
            pictureMode = NewsPictureMode.fromKey(prefs.getString("picture_mode", null)), picturesWifiOnly = prefs.getBoolean("pictures_wifi", true), source = source)
    }

    /** Where [refresh] gets a story's picture unless it is handed another source: the feed's picture host, or a test's stand-in. */
    @Volatile internal var pictureSource: PictureSource = NetworkPictureSource

    /** Whether pictures may be fetched on the current connection; a test's stand-in answers for the phone's network. */
    @Volatile internal var pictureNetwork: (Context, Boolean) -> Boolean = ::picturesNetworkOk

    /**
     * Picks where pictures come from. Text only forgets every picture and lookup at once, on the phone and on the card; the others change
     * nothing until the next refresh (the caller asks for one), so choosing one never fetches by itself. The Photos style, which draws the
     * pictures, is offered only with a picture mode on: choosing a mode from Text only switches the card to it, and going back to Text
     * only leaves it.
     */
    fun setPictureMode(context: Context, mode: NewsPictureMode) {
        val prefs = prefs(context)
        val before = mutable.value
        prefs.edit().putString("picture_mode", mode.key).apply()
        if (mode == NewsPictureMode.TEXT_ONLY) {
            NewsPictures.clear(context)
            for (source in NewsSource.entries) for (topic in NewsTopic.entries) {
                val saved = decodeStories(prefs.getString(newsStoriesKey(source, topic), null))
                if (saved.any { it.imageUrl != null }) prefs.edit().putString(newsStoriesKey(source, topic), encodeStories(NewsPictures.stripped(saved))).apply()
            }
        }
        // A saved feed answer may lack (or still carry) the picture addresses the new choice needs, so the next fetch asks for the whole feed.
        prefs.edit().also { editor -> for (source in NewsSource.entries) for (topic in NewsTopic.entries) editor.remove(newsValidatorKey(source, topic)) }.apply()
        val style = when {
            mode == NewsPictureMode.TEXT_ONLY && before.style == NewsStyle.PHOTOS -> NewsStyle.LIST
            mode != NewsPictureMode.TEXT_ONLY && !before.pictures && before.style == NewsStyle.LIST -> NewsStyle.PHOTOS
            else -> before.style
        }
        if (style != before.style) prefs.edit().putString("style", style.key).apply()
        mutable.update {
            it.copy(pictureMode = mode, style = style, stories = if (mode == NewsPictureMode.TEXT_ONLY) NewsPictures.stripped(it.stories) else it.stories)
        }
    }

    fun setPicturesWifiOnly(context: Context, wifiOnly: Boolean) {
        prefs(context).edit().putBoolean("pictures_wifi", wifiOnly).apply()
        mutable.update { it.copy(picturesWifiOnly = wifiOnly) }
    }

    private fun setHidden(context: Context, hidden: List<String>) {
        prefs(context).edit().putString("hidden", encodeHidden(hidden)).apply()
        mutable.update { it.copy(hidden = hidden) }
    }

    /** Shows fewer stories from [outlet], in every section, until [unhide]. */
    fun hide(context: Context, outlet: String) = setHidden(context, hideOutlet(mutable.value.hidden, outlet))

    fun unhide(context: Context, outlet: String) = setHidden(context, showOutlet(mutable.value.hidden, outlet))

    fun unhideAll(context: Context) = setHidden(context, emptyList())

    /** Remembers that the story at [url] was opened, so the card can dim it for the next day. */
    fun markRead(context: Context, url: String, nowMs: Long = System.currentTimeMillis()) {
        val read = pruneRead(mutable.value.read + (newsStoryKey(url) to nowMs), nowMs)
        prefs(context).edit().putString("read", encodeRead(read)).apply()
        mutable.update { it.copy(read = read) }
    }

    /** A person's tap on the updated line: fetch again now, unless a fetch runs or a good one just finished ([newsMayRefreshNow]). */
    suspend fun refreshNow(context: Context, nowMs: Long = System.currentTimeMillis()) {
        if (newsMayRefreshNow(mutable.value, nowMs)) refresh(context, force = true, nowMs = nowMs)
    }

    fun setStyle(context: Context, style: NewsStyle) {
        prefs(context).edit().putString("style", style.key).apply()
        mutable.update { it.copy(style = style) }
    }

    fun setTopic(context: Context, topic: NewsTopic) {
        prefs(context).edit().putString("topic", topic.key).apply()
        load(context)
    }

    /** Picks where headlines come from; its saved stories (if any) show at once, and the caller asks for a refresh. */
    fun setSource(context: Context, source: NewsSource) {
        prefs(context).edit().putString("source", source.key).apply()
        load(context)
    }

    /**
     * Fetches the current section of the chosen source unless its stories are fresh (or [force]). Never throws except to pass a
     * cancellation on; a failure keeps the stories already shown. Where the source gave a validator, the request is conditional, and an
     * "unchanged" answer keeps the saved stories. After a 429 or a 5xx the source is left alone for a while ([newsBackoffMs]), even for
     * a forced refresh. [fetch] is a test's stand-in for the network, which reads a feed by its address.
     */
    suspend fun refresh(
        context: Context, force: Boolean = false, nowMs: Long = System.currentTimeMillis(),
        fetch: ((String) -> List<NewsStory>)? = null,
    ) {
        var topic = NewsTopic.TOP
        var source = NewsSource.GOOGLE
        var started = false
        var mode = NewsPictureMode.TEXT_ONLY
        var wifiOnly = true
        var hidden = emptyList<String>()
        mutable.update { before ->
            if (before.loading || (!force && !newsIsStale(before.updatedMs, nowMs))) before
            else {
                topic = before.topic; source = before.source; mode = before.pictureMode; wifiOnly = before.wifiOnly; hidden = before.hidden
                started = true; before.copy(loading = true, failed = false)
            }
        }
        if (!started) return
        val prefs = prefs(context)
        val locale = Locale.getDefault()
        val edition = newsLocale(locale.language, locale.country)
        val storiesKey = newsStoriesKey(source, topic)
        val backoffKey = "backoff_${source.key}"
        val (waitUntil, failuresBefore) = decodeBackoff(prefs.getString(backoffKey, null), nowMs)
        val saved = decodeStories(prefs.getString(storiesKey, null))
        val url = source.feedUrl(topic, edition)
        val request = FeedRequest(url.orEmpty(), source.outlet, if (saved.isEmpty()) null else decodeValidator(prefs.getString(newsValidatorKey(source, topic), null)))
        val send: (FeedRequest) -> FeedAnswer = if (fetch != null) plainFetcher(fetch) else fetcher
        var validator: FeedValidator? = null
        var unchanged = false
        val stories = try {
            var failure: Exception? = null
            val answer = if (url == null || nowMs < waitUntil) null else withContext(Dispatchers.IO) {
                try { send(request) } catch (cancelled: CancellationException) { throw cancelled } catch (e: Exception) { failure = e; null }
            }
            val refused = failure as? NewsHttpStatus
            if (refused != null && newsIsBackoffStatus(refused.code)) {
                val failures = failuresBefore + 1
                prefs.edit().putString(backoffKey, encodeBackoff(nowMs + newsBackoffMs(failures, refused.retryAfterSec), failures)).apply()
            } else if (answer != null) prefs.edit().remove(backoffKey).apply()
            val fetched = when (answer) {
                is FeedAnswer.Fresh -> { validator = answer.validator; answer.stories }
                FeedAnswer.Unchanged -> { unchanged = true; saved }
                null -> emptyList()
            }
            // With Feed pictures on, the card's own stories get their pictures before they are drawn, so a row's picture space is settled
            // when it appears. With Text only, nothing here runs and nothing beyond the feed is asked of anyone.
            // A picture problem never costs the stories: whatever goes wrong, they arrive as text.
            if (mode != NewsPictureMode.TEXT_ONLY && fetched.isNotEmpty()) try {
                NewsPictures.fill(context, fetched, hidden, nowMs, mode, networkOk = pictureNetwork(context, wifiOnly), source = pictureSource)
            } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { fetched }
            else NewsPictures.stripped(fetched)
        } catch (cancelled: CancellationException) {
            // The card left the screen mid-fetch. Without this the state would stay "loading" and nothing would ever fetch again.
            mutable.update { it.copy(loading = false) }
            throw cancelled
        }
        if (stories.isNotEmpty()) {
            prefs.edit().putString(storiesKey, encodeStories(stories)).putLong(newsUpdatedKey(source, topic), nowMs)
                .also { editor ->
                    // "Unchanged" keeps the validator it was asked with; a fresh answer replaces it (or drops it when the server gave none).
                    if (!unchanged) validator?.let { editor.putString(newsValidatorKey(source, topic), encodeValidator(it)) } ?: editor.remove(newsValidatorKey(source, topic))
                }.apply()
        }
        // The person may have picked another section or source while this one was loading; its answer is saved above and not drawn.
        mutable.update { now ->
            if (now.topic != topic || now.source != source) now.copy(loading = false)
            else if (stories.isNotEmpty()) now.copy(stories = stories, updatedMs = nowMs, loading = false, failed = false)
            else now.copy(loading = false, failed = true)
        }
    }
}

/** The Discover news card's saved settings, shared by the feed and its pictures. */
internal const val NEWS_PREFS = "folio_discover_news"
