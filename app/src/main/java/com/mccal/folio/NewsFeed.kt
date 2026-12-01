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
import java.io.ByteArrayOutputStream
import java.io.IOException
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
 * headlines; the picture's host is asked for the picture). [ARTICLES] also opens each story's page to find the picture its publisher
 * sets for sharing, and Google News's own article page to find that page: always on Wi-Fi only.
 */
internal enum class NewsPictureMode(val key: String) {
    TEXT_ONLY("text"), FEEDS("feeds"), ARTICLES("articles");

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

/** Downloads one Google News feed: https to news.google.com only, short timeouts, and a size cap so a bad answer cannot fill the phone. */
internal object NewsFetcher {
    const val MAX_BYTES = 1_000_000

    fun allowed(url: String): Boolean = url.startsWith("https://news.google.com/")

    fun fetch(url: String): List<NewsStory> {
        require(allowed(url)) { "Not a Google News address" }
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 8_000
            connection.readTimeout = 8_000
            connection.instanceFollowRedirects = true
            // The two headers below are read by a server, not shown to anyone.
            connection.setRequestProperty("User-Agent", "Folio")  // english-only
            connection.setRequestProperty("Accept", "application/rss+xml, application/xml;q=0.9")  // english-only
            if (connection.responseCode != HttpURLConnection.HTTP_OK) throw IOException("Google News answered ${connection.responseCode}")
            return NewsParser.parse(ByteArrayInputStream(connection.inputStream.use { readCapped(it, MAX_BYTES) }))
        } finally {
            connection.disconnect()
        }
    }

    internal fun readCapped(input: InputStream, max: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            if (out.size() + read > max) throw IOException("The feed is bigger than $max bytes")
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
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
    /** Feed pictures only: fetch them only on unmetered Wi-Fi (or Ethernet). On until the person turns it off. Fetch article pages is always Wi-Fi only. */
    val picturesWifiOnly: Boolean = true,
) {
    val pictures: Boolean get() = pictureMode != NewsPictureMode.TEXT_ONLY
    /** Whether pictures are fetched on Wi-Fi only: by choice for Feed pictures only, always for Fetch article pages. */
    val wifiOnly: Boolean get() = pictureMode == NewsPictureMode.ARTICLES || picturesWifiOnly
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

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("folio_discover_news", Context.MODE_PRIVATE)

    private var loaded = false

    /** Where [refresh] gets stories unless it is handed another source: Google News, or a test's stand-in. */
    @Volatile internal var fetcher: (String) -> List<NewsStory> = NewsFetcher::fetch

    /** How long the "Hid Outlet. Undo" line stays on the card; a test's stand-in keeps it up so the test can look at it. */
    @Volatile internal var undoMs: Long = NEWS_UNDO_MS

    /** Reads the saved section, style and stories once per process; later calls leave what is in memory alone. */
    fun ensureLoaded(context: Context) { if (!loaded) load(context) }

    /** Reads the saved section, style and stories again. */
    fun load(context: Context) {
        val prefs = prefs(context)
        val topic = NewsTopic.fromKey(prefs.getString("topic", null))
        loaded = true
        mutable.value = NewsState(topic, NewsStyle.fromKey(prefs.getString("style", null)),
            decodeStories(prefs.getString("stories_${topic.key}", null)), prefs.getLong("updated_${topic.key}", 0L),
            hidden = decodeHidden(prefs.getString("hidden", null)),
            read = pruneRead(decodeRead(prefs.getString("read", null)), System.currentTimeMillis()),
            pictureMode = NewsPictureMode.fromKey(prefs.getString("picture_mode", null)), picturesWifiOnly = prefs.getBoolean("pictures_wifi", true))
    }

    /** Where [refresh] gets a story's picture unless it is handed another source: the publisher, or a test's stand-in. */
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
            for (topic in NewsTopic.entries) {
                val saved = decodeStories(prefs.getString("stories_${topic.key}", null))
                if (saved.any { it.imageUrl != null }) prefs.edit().putString("stories_${topic.key}", encodeStories(NewsPictures.stripped(saved))).apply()
            }
        }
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

    /**
     * Fetches the current section unless its stories are fresh (or [force]). Never throws except to pass a cancellation on; a failure keeps
     * the stories already shown. [fetch] is Google News by default, and a test's stand-in otherwise.
     */
    suspend fun refresh(
        context: Context, force: Boolean = false, nowMs: Long = System.currentTimeMillis(),
        fetch: (String) -> List<NewsStory> = { url -> fetcher(url) },
    ) {
        var topic = NewsTopic.TOP
        var started = false
        var mode = NewsPictureMode.TEXT_ONLY
        var wifiOnly = true
        var hidden = emptyList<String>()
        mutable.update { before ->
            if (before.loading || (!force && !newsIsStale(before.updatedMs, nowMs))) before
            else {
                topic = before.topic; mode = before.pictureMode; wifiOnly = before.wifiOnly; hidden = before.hidden
                started = true; before.copy(loading = true, failed = false)
            }
        }
        if (!started) return
        val locale = Locale.getDefault()
        val edition = newsLocale(locale.language, locale.country)
        val stories = try {
            val fetched = withContext(Dispatchers.IO) { runCatching { fetch(newsFeedUrl(topic, edition)) }.getOrNull().orEmpty() }
            // With a picture mode on, the card's own stories get their pictures before they are drawn, so a row's picture space is settled
            // when it appears. With Text only, nothing here runs and nothing beyond the feed is asked of anyone.
            // A picture problem never costs the stories: whatever goes wrong, they arrive as text.
            if (mode != NewsPictureMode.TEXT_ONLY && fetched.isNotEmpty()) try {
                NewsPictures.fill(context, fetched, hidden, edition.ceid, nowMs, mode, networkOk = pictureNetwork(context, wifiOnly), source = pictureSource)
            } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { fetched }
            else NewsPictures.stripped(fetched)
        } catch (cancelled: CancellationException) {
            // The card left the screen mid-fetch. Without this the state would stay "loading" and nothing would ever fetch again.
            mutable.update { it.copy(loading = false) }
            throw cancelled
        }
        if (stories.isNotEmpty()) {
            prefs(context).edit().putString("stories_${topic.key}", encodeStories(stories)).putLong("updated_${topic.key}", nowMs).apply()
        }
        // The person may have picked another section while this one was loading; its answer is saved above and not drawn.
        mutable.update { now ->
            if (now.topic != topic) now.copy(loading = false)
            else if (stories.isNotEmpty()) now.copy(stories = stories, updatedMs = nowMs, loading = false, failed = false)
            else now.copy(loading = false, failed = true)
        }
    }
}
