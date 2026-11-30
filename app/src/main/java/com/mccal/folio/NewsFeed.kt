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

/** What the card draws: the section, its stories (the last good ones stay while a fetch runs or fails), and how the last fetch went. */
internal data class NewsState(
    val topic: NewsTopic = NewsTopic.TOP,
    val style: NewsStyle = NewsStyle.LIST,
    val stories: List<NewsStory> = emptyList(),
    val updatedMs: Long = 0L,
    val loading: Boolean = false,
    val failed: Boolean = false,
)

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

    /** Reads the saved section, style and stories once per process; later calls leave what is in memory alone. */
    fun ensureLoaded(context: Context) { if (!loaded) load(context) }

    /** Reads the saved section, style and stories again. */
    fun load(context: Context) {
        val prefs = prefs(context)
        val topic = NewsTopic.fromKey(prefs.getString("topic", null))
        loaded = true
        mutable.value = NewsState(topic, NewsStyle.fromKey(prefs.getString("style", null)),
            decodeStories(prefs.getString("stories_${topic.key}", null)), prefs.getLong("updated_${topic.key}", 0L))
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
        mutable.update { before ->
            if (before.loading || (!force && !newsIsStale(before.updatedMs, nowMs))) before
            else { topic = before.topic; started = true; before.copy(loading = true, failed = false) }
        }
        if (!started) return
        val locale = Locale.getDefault()
        val stories = try {
            withContext(Dispatchers.IO) { runCatching { fetch(newsFeedUrl(topic, newsLocale(locale.language, locale.country))) }.getOrNull().orEmpty() }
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
