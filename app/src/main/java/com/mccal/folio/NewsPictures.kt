package com.mccal.folio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.URL
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException

/*
 * Pictures for the Discover card, by the Pictures setting ([NewsPictureMode]). Text only is the default and runs none of this: nothing
 * extra is ever fetched. Feed pictures only downloads the picture a news feed already names for a story (step 3 below). Fetch article
 * pages also covers a story whose feed names none, which Google News never does, by asking the story's own publisher for the one picture
 * it sets for sharing:
 *
 *   1. news.google.com: the story's link is an address Google News keeps, and the publisher's page is found through it (older links hold
 *      the address inside them and need no request at all).
 *   2. the publisher's page: only its <head> is read, as text, for a single <meta property="og:image"> tag.
 *   3. the address in that tag (the publisher's image host): one picture, shrunk and kept on the phone.
 *
 * Nothing from a page is ever run or shown as a page: a size-capped read of text, one tag, then a picture decoded as a picture.
 * Requests carry the generic "Folio" User-Agent, no cookies, no account, no ids; the publisher sees the phone's address and that
 * this headline was read, as any reader's browser would show. https only, with the redirects followed by hand and checked each time.
 */

/** The most stories a refresh looks pictures up for: the ones the card can show. */
internal const val NEWS_PICTURE_STORIES = 6
/** Pictures kept on the phone, newest kept first; older ones go. */
internal const val NEWS_PICTURE_MAX_FILES = 40
/** A refresh stops looking pictures up after this long; stories without one by then are text-only until the next refresh. */
internal const val NEWS_PICTURE_BUDGET_MS = 15_000L
private const val NEWS_PICTURE_PARALLEL = 3
/** The biggest a publisher's page or picture may be before the read is cut off. */
internal const val NEWS_PAGE_HEAD_MAX_BYTES = 300_000
internal const val NEWS_IMAGE_MAX_BYTES = 1_500_000
/** Google's article page is large (about 600 KB, the address is in its last bytes), so its cap is higher. */
internal const val NEWS_GOOGLE_PAGE_MAX_BYTES = 1_500_000
internal const val NEWS_BATCH_MAX_BYTES = 100_000
/** Pictures are kept this many pixels on a side at most, and are refused under [NEWS_PICTURE_MIN_SIDE] (icons and tracking pixels). */
internal const val NEWS_PICTURE_MAX_SIDE = 480
internal const val NEWS_PICTURE_MIN_SIDE = 120
private const val NEWS_PICTURE_MAX_PIXELS = 25_000_000L
private const val NEWS_PICTURE_NONE_RETRY_MS = 6 * 3_600_000L
private const val NEWS_PICTURE_ERROR_RETRY_MS = 30 * 60_000L
private const val NEWS_PICTURE_RETRY_MAX = 200

/** True when pictures may be fetched on this connection: connected, and with Wi-Fi only, on unmetered Wi-Fi or Ethernet. */
internal fun picturesNetworkAllowed(connected: Boolean, wifi: Boolean, ethernet: Boolean, notMetered: Boolean, wifiOnly: Boolean): Boolean =
    connected && (!wifiOnly || ((wifi || ethernet) && notMetered))

internal fun picturesNetworkOk(context: Context, wifiOnly: Boolean): Boolean {
    val manager = context.getSystemService(ConnectivityManager::class.java) ?: return false
    val caps = runCatching { manager.getNetworkCapabilities(manager.activeNetwork) }.getOrNull() ?: return false
    return picturesNetworkAllowed(caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI), caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET),
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED), wifiOnly)
}

private val PRIVATE_SUFFIXES = listOf(".local", ".localhost", ".internal", ".lan", ".home.arpa", ".localdomain", ".intranet")

/** The address as a [URL] when it is a public https one (default port, no user name, a real host name); null for anything else. */
internal fun publicHttpsUrl(text: String): URL? {
    val url = runCatching { URL(text.trim()) }.getOrNull() ?: return null
    if (url.protocol != "https" || url.userInfo != null) return null
    if (url.port != -1 && url.port != 443) return null
    val host = url.host.lowercase(Locale.ROOT)
    if (host.isEmpty() || !host.contains('.')) return null
    if (host.contains(':') || host.startsWith("[") || host.all { it.isDigit() || it == '.' }) return null
    if (host == "localhost" || PRIVATE_SUFFIXES.any { host.endsWith(it) }) return null
    return url
}

/** True for an address on the public internet: not this phone, not the local network, not a link-local or multicast one. */
internal fun isPublicAddress(address: InetAddress): Boolean =
    !(address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress || address.isSiteLocalAddress ||
        address.isMulticastAddress || (address is Inet4Address && (address.address[0].toInt() and 0xFF) == 100 && (address.address[1].toInt() and 0xC0) == 64))

internal class NewsHttpResult(val bytes: ByteArray, val finalUrl: URL, val contentType: String, val truncated: Boolean)

/** One https GET with its redirects followed by hand: every hop is public https, the read is capped, and nothing is kept (no cookies, no cache). */
internal object NewsPictureHttp {
    private const val TIMEOUT_MS = 8_000
    private const val MAX_REDIRECTS = 3
    private const val STOP_WINDOW = 2_000

    /** A page read ends at the end of the head, or as soon as the sharing picture's meta tag has been read, whichever comes first. */
    val HEAD_END = Regex("(?i)</head>|<meta[^>]*og:image[\"'][^>]*>")

    /** Reads at most [maxBytes]: past that it throws when [failIfOver], else stops there. With [stop] it stops as soon as that text has been read. */
    fun get(start: URL, maxBytes: Int, accept: String, failIfOver: Boolean, stop: Regex? = null,
        body: ByteArray? = null, contentType: String? = null): NewsHttpResult {
        var url = start
        for (hop in 0..MAX_REDIRECTS) {
            requireNotNull(publicHttpsUrl(url.toString())) { "Not a public https address" }  // english-only
            val resolved = InetAddress.getAllByName(url.host)
            if (resolved.isEmpty() || !resolved.all(::isPublicAddress)) throw IOException("The host is not on the public internet")
            val connection = url.openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = TIMEOUT_MS
                connection.readTimeout = TIMEOUT_MS
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                // Read by a server, never shown to anyone.
                connection.setRequestProperty("User-Agent", "Folio")  // english-only
                connection.setRequestProperty("Accept", accept)  // english-only
                if (body != null) {
                    connection.requestMethod = "POST"
                    connection.doOutput = true
                    connection.setRequestProperty("Content-Type", contentType ?: "application/x-www-form-urlencoded")  // english-only
                    connection.outputStream.use { it.write(body) }
                }
                val code = connection.responseCode
                if (code in listOf(301, 302, 303, 307, 308)) {
                    val location = connection.getHeaderField("Location") ?: throw IOException("A redirect with no address")
                    url = URL(url, location)
                    if (body != null) throw IOException("A redirect after a POST")
                    continue
                }
                if (code != HttpURLConnection.HTTP_OK) throw IOException("The server answered $code")
                val type = connection.contentType.orEmpty()
                val (bytes, truncated) = connection.inputStream.use { readCapped(it, maxBytes, failIfOver, stop) }
                return NewsHttpResult(bytes, url, type, truncated)
            } finally {
                connection.disconnect()
            }
        }
        throw IOException("Too many redirects")
    }

    internal fun readCapped(input: java.io.InputStream, max: Int, failIfOver: Boolean, stop: Regex? = null): Pair<ByteArray, Boolean> {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var tail = ""
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            if (out.size() + read > max) {
                if (failIfOver) throw IOException("The answer is bigger than $max bytes")
                out.write(buffer, 0, max - out.size())
                return out.toByteArray() to true
            }
            out.write(buffer, 0, read)
            if (stop != null) {
                // The text to stop at may straddle two reads, so the end of the last read is kept.
                val chunk = tail + String(buffer, 0, read, Charsets.ISO_8859_1)
                if (stop.containsMatchIn(chunk)) return out.toByteArray() to false
                tail = chunk.takeLast(STOP_WINDOW)
            }
        }
        return out.toByteArray() to false
    }
}

/** Finds the address of the single sharing picture a page names, reading nothing but its meta tags. */
internal object OgImage {
    private val META = Regex("<meta\\s[^>]*>", RegexOption.IGNORE_CASE)
    private val ATTRIBUTE = Regex("([a-zA-Z:-]+)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')")
    private val WANTED = listOf("og:image:secure_url", "og:image", "twitter:image", "twitter:image:src")

    fun find(html: String, base: URL): URL? {
        val head = html.substringBefore("</head>", html).take(NEWS_PAGE_HEAD_MAX_BYTES)
        val found = HashMap<String, String>()
        for (tag in META.findAll(head)) {
            val attributes = ATTRIBUTE.findAll(tag.value).associate { it.groupValues[1].lowercase(Locale.ROOT) to (it.groups[2]?.value ?: it.groups[3]?.value ?: "") }
            val key = (attributes["property"] ?: attributes["name"])?.trim()?.lowercase(Locale.ROOT) ?: continue
            val content = attributes["content"]?.let(::unescape)?.trim().orEmpty()
            if (key in WANTED && content.isNotEmpty() && key !in found) found[key] = content
        }
        for (key in WANTED) {
            val value = found[key] ?: continue
            val resolved = runCatching { URL(base, value) }.getOrNull()?.toString()?.let(::publicHttpsUrl)
            if (resolved != null) return resolved
        }
        return null
    }

    internal fun unescape(text: String): String = text.replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'")
        .replace("&#x27;", "'").replace("&lt;", "<").replace("&gt;", ">").replace("&#x2F;", "/").replace("&#47;", "/")
}

/** Gets from a Google News story link to the publisher's own page. */
internal object GoogleNewsLink {
    private val ID = Regex("^https://news\\.google\\.com/(?:rss/)?articles/([A-Za-z0-9_-]+)")
    private val SAFE = Regex("^[A-Za-z0-9_-]+$")
    private val NUMBER = Regex("^[0-9]{1,15}$")
    private val TS = Regex("data-n-a-ts=\"([0-9]{1,15})\"")
    private val SG = Regex("data-n-a-sg=\"([A-Za-z0-9_-]{1,100})\"")

    fun articleId(link: String): String? = ID.find(link)?.groupValues?.get(1)

    /** Older Google News links hold the publisher's address inside them (a protobuf string); newer ones do not, and give null here. */
    fun decodeLocal(id: String): String? {
        val bytes = runCatching { java.util.Base64.getUrlDecoder().decode(id) }.getOrNull() ?: return null
        if (bytes.size < 5 || bytes[0].toInt() != 0x08 || bytes[1].toInt() != 0x13 || bytes[2].toInt() != 0x22) return null
        var index = 3
        var length = 0; var shift = 0
        while (index < bytes.size) {
            val b = bytes[index++].toInt() and 0xFF
            length = length or ((b and 0x7F) shl shift)
            if (b and 0x80 == 0) break
            shift += 7
            if (shift > 21) return null
        }
        if (length <= 0 || index + length > bytes.size) return null
        val text = String(bytes, index, length, Charsets.UTF_8)
        return text.takeIf { it.startsWith("https://") && publicHttpsUrl(it) != null }
    }

    /** The timestamp and signature Google's article page carries for this one story, or null. */
    fun parseSignature(html: String): Pair<String, String>? {
        val ts = TS.find(html)?.groupValues?.get(1) ?: return null
        val sg = SG.find(html)?.groupValues?.get(1) ?: return null
        return ts to sg
    }

    /** The form body that asks Google News for the publisher's address of one story; null when anything in it is not a plain token. */
    fun batchBody(id: String, ts: String, sg: String, ceid: String): String? {
        if (!SAFE.matches(id) || !NUMBER.matches(ts) || !SAFE.matches(sg) || !Regex("^[A-Za-z]{2}:[A-Za-z-]{2,10}$").matches(ceid)) return null
        val inner = "[\"garturlreq\",[[\"X\",\"X\",[\"X\",\"X\"],null,null,1,1,\"$ceid\",null,1,null,null,null,null,null,0,1],\"X\",\"X\",1,[1,1,1],1,1,null,0,0,null,0],\"$id\",$ts,\"$sg\"]"
        val quoted = "\"" + inner.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
        val request = "[[[\"Fbv4je\",$quoted,null,\"generic\"]]]"
        return "f.req=" + java.net.URLEncoder.encode(request, "UTF-8")
    }

    /** The publisher's address out of Google's answer, or null. */
    fun parseBatchResponse(text: String): String? = runCatching {
        val outer = org.json.JSONArray(text.substring(text.indexOf("[[")))
        for (i in 0 until outer.length()) {
            val row = outer.optJSONArray(i) ?: continue
            if (row.optString(1) != "Fbv4je") continue
            val inner = org.json.JSONArray(row.optString(2))
            if (inner.optString(0) != "garturlres") continue
            return@runCatching inner.optString(1).takeIf { publicHttpsUrl(it) != null }
        }
        null
    }.getOrNull()
}

/** What a picture lookup for one story came to. */
internal sealed interface PictureOutcome {
    class Found(val imageUrl: String, val jpeg: ByteArray) : PictureOutcome
    /** The publisher names no usable picture: not asked again for hours. */
    object None : PictureOutcome
    /** A request failed (offline, slow, refused): asked again soon. */
    object Error : PictureOutcome
}

/** Where pictures come from: the network, or a test's stand-in. */
internal fun interface PictureSource {
    /** The picture of [story]: the one its feed names, else (only when [articles]) the one its publisher's page names. */
    fun lookup(story: NewsStory, ceid: String, articles: Boolean): PictureOutcome
}

internal object NetworkPictureSource : PictureSource {
    override fun lookup(story: NewsStory, ceid: String, articles: Boolean): PictureOutcome = try {
        val fromFeed = story.imageUrl?.let(::publicHttpsUrl)
        if (fromFeed != null) download(fromFeed)
        else if (!articles) PictureOutcome.None
        else {
            val page = publisherPage(story.url, ceid)
            if (page == null) PictureOutcome.None else {
                val html = NewsPictureHttp.get(page, NEWS_PAGE_HEAD_MAX_BYTES, "text/html", failIfOver = false, stop = NewsPictureHttp.HEAD_END)
                val image = if (html.contentType.contains("html", ignoreCase = true) || html.contentType.isEmpty())
                    OgImage.find(String(html.bytes, Charsets.UTF_8), html.finalUrl) else null
                if (image == null) PictureOutcome.None else download(image)
            }
        }
    } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { PictureOutcome.Error }

    /** One picture: capped, checked to be a raster image, shrunk. */
    private fun download(image: URL): PictureOutcome {
        val picture = NewsPictureHttp.get(image, NEWS_IMAGE_MAX_BYTES, "image/jpeg, image/png, image/webp", failIfOver = true)
        val jpeg = if (picture.contentType.startsWith("image/", ignoreCase = true) && !picture.contentType.contains("svg", ignoreCase = true))
            shrinkPicture(picture.bytes) else null
        return if (jpeg == null) PictureOutcome.None else PictureOutcome.Found(image.toString(), jpeg)
    }

    private fun publisherPage(link: String, ceid: String): URL? {
        val id = GoogleNewsLink.articleId(link) ?: return publicHttpsUrl(link)?.takeIf { !it.host.endsWith("news.google.com") }
        GoogleNewsLink.decodeLocal(id)?.let { return publicHttpsUrl(it) }
        val article = NewsPictureHttp.get(URL("https://news.google.com/rss/articles/$id?oc=5"), NEWS_GOOGLE_PAGE_MAX_BYTES, "text/html", failIfOver = false)
        val (ts, sg) = GoogleNewsLink.parseSignature(String(article.bytes, Charsets.ISO_8859_1)) ?: return null
        val body = GoogleNewsLink.batchBody(id, ts, sg, ceid) ?: return null
        val answer = NewsPictureHttp.get(URL("https://news.google.com/_/DotsSplashUi/data/batchexecute"), NEWS_BATCH_MAX_BYTES, "*/*",
            failIfOver = true, body = body.toByteArray(Charsets.UTF_8), contentType = "application/x-www-form-urlencoded;charset=UTF-8")
        return GoogleNewsLink.parseBatchResponse(String(answer.bytes, Charsets.UTF_8))?.let(::publicHttpsUrl)
    }
}

/**
 * Shrinks a downloaded picture to at most [maxSide] pixels and re-encodes it as a JPEG, so what the phone keeps is a small file it made
 * itself. Null for something that is not a picture, is huge, or is too small to be one (an icon or a tracking pixel).
 */
internal fun shrinkPicture(bytes: ByteArray, maxSide: Int = NEWS_PICTURE_MAX_SIDE): ByteArray? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    val width = bounds.outWidth; val height = bounds.outHeight
    if (width <= 0 || height <= 0 || width.toLong() * height > NEWS_PICTURE_MAX_PIXELS || minOf(width, height) < NEWS_PICTURE_MIN_SIDE) return null
    var sample = 1
    while (maxOf(width, height) / (sample * 2) >= maxSide) sample *= 2
    val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
    val scale = maxSide.toFloat() / maxOf(decoded.width, decoded.height)
    val scaled = if (scale < 1f) Bitmap.createScaledBitmap(decoded, (decoded.width * scale).toInt().coerceAtLeast(1), (decoded.height * scale).toInt().coerceAtLeast(1), true) else decoded
    return ByteArrayOutputStream().also { scaled.compress(Bitmap.CompressFormat.JPEG, 82, it) }.toByteArray()
}

private fun encodeLongs(map: Map<String, Long>): String = JSONObject().also { json -> map.forEach { (key, value) -> json.put(key, value) } }.toString()
private fun decodeLongs(text: String?): Map<String, Long> = runCatching {
    val json = JSONObject(text ?: return emptyMap())
    json.keys().asSequence().associateWith { json.optLong(it) }
}.getOrDefault(emptyMap())
private fun encodeStrings(map: Map<String, String>): String = JSONObject().also { json -> map.forEach { (key, value) -> json.put(key, value) } }.toString()
private fun decodeStrings(text: String?): Map<String, String> = runCatching {
    val json = JSONObject(text ?: return emptyMap())
    json.keys().asSequence().associateWith { json.optString(it) }.filterValues { it.startsWith("https://") }
}.getOrDefault(emptyMap())

/** The pictures kept on the phone for the Discover card, and the lookups that fill them. Nothing here runs unless "Show pictures" is on. */
internal object NewsPictures {
    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("folio_discover_news", Context.MODE_PRIVATE)
    private fun dir(context: Context) = File(context.applicationContext.filesDir, "discover_pictures")
    private fun keyOf(url: String) = java.lang.Long.toHexString(newsStoryKey(url))

    /** Where the picture for the story at [url] is kept (it may not exist). */
    fun file(context: Context, url: String) = File(dir(context), keyOf(url) + ".jpg")

    /** Forgets every picture and every lookup: used when the switch goes off. */
    fun clear(context: Context) {
        dir(context).deleteRecursively()
        prefs(context).edit().remove("pictures_found").remove("pictures_retry").apply()
    }

    /** [stories] without any picture address, for when the switch is off. */
    fun stripped(stories: List<NewsStory>): List<NewsStory> = stories.map { if (it.imageUrl == null) it else it.copy(imageUrl = null) }

    /**
     * Gives each story its picture address when the phone has its picture, and fetches the pictures of the first [NEWS_PICTURE_STORIES]
     * visible stories that have none yet: those whose feed names one, and with [NewsPictureMode.ARTICLES] the others too (in parallel,
     * within [budgetMs], only on a connection [networkOk] allows). A story whose lookup fails or finds nothing goes without and is
     * asked again later ([NEWS_PICTURE_ERROR_RETRY_MS], [NEWS_PICTURE_NONE_RETRY_MS]). Text only fetches nothing and keeps nothing.
     */
    suspend fun fill(context: Context, stories: List<NewsStory>, hidden: List<String>, ceid: String, nowMs: Long, mode: NewsPictureMode,
        networkOk: Boolean, source: PictureSource = NetworkPictureSource, budgetMs: Long = NEWS_PICTURE_BUDGET_MS): List<NewsStory> {
        if (mode == NewsPictureMode.TEXT_ONLY) return stripped(stories)
        val articles = mode == NewsPictureMode.ARTICLES
        val prefs = prefs(context)
        val found = decodeStrings(prefs.getString("pictures_found", null)).toMutableMap()
        val retry = decodeLongs(prefs.getString("pictures_retry", null)).toMutableMap()
        val todo = visibleStories(stories, hidden).take(NEWS_PICTURE_STORIES).filter { story ->
            (articles || story.imageUrl != null) && !file(context, story.url).exists() && (retry[keyOf(story.url)] ?: 0L) <= nowMs
        }
        if (todo.isNotEmpty() && networkOk) {
            dir(context).mkdirs()
            val gate = Semaphore(NEWS_PICTURE_PARALLEL)
            withTimeoutOrNull(budgetMs) {
                coroutineScope {
                    todo.map { story ->
                        async(Dispatchers.IO) {
                            gate.withPermit {
                                ensureActive()
                                val key = keyOf(story.url)
                                // Interruptible, so the budget ends a lookup that is still waiting rather than letting it finish and be kept.
                                val outcome = try { runInterruptible { source.lookup(story, ceid, articles) } }
                                    catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { PictureOutcome.Error }
                                ensureActive()
                                when (outcome) {
                                    is PictureOutcome.Found -> {
                                        val target = file(context, story.url)
                                        val temp = File(target.parentFile, "$key.tmp")
                                        temp.writeBytes(outcome.jpeg)
                                        if (!temp.renameTo(target)) temp.delete() else synchronized(found) { found[key] = outcome.imageUrl; retry.remove(key) }
                                    }
                                    PictureOutcome.None -> synchronized(found) { retry[key] = nowMs + NEWS_PICTURE_NONE_RETRY_MS }
                                    PictureOutcome.Error -> synchronized(found) { retry[key] = nowMs + NEWS_PICTURE_ERROR_RETRY_MS }
                                }
                            }
                        }
                    }.forEach { it.await() }
                }
            }
        }
        val result = stories.map { story ->
            val key = keyOf(story.url)
            val address = found[key]
            // A story keeps the picture address its feed named; one found through its page gets that address; neither shows without its file.
            if (address != null && file(context, story.url).exists()) story.copy(imageUrl = address) else story
        }
        saveLookups(context, result, found, retry)
        return result
    }

    /** Saves the lookups and drops pictures for stories no saved section still lists, and the oldest past [NEWS_PICTURE_MAX_FILES]. */
    private fun saveLookups(context: Context, current: List<NewsStory>, found: MutableMap<String, String>, retry: MutableMap<String, Long>) {
        val prefs = prefs(context)
        val keep = HashSet<String>()
        current.forEach { keep += keyOf(it.url) }
        for (topic in NewsTopic.entries) decodeStories(prefs.getString("stories_${topic.key}", null)).forEach { keep += keyOf(it.url) }
        found.keys.retainAll(keep)
        retry.keys.retainAll(keep)
        if (retry.size > NEWS_PICTURE_RETRY_MAX) retry.entries.sortedBy { it.value }.take(retry.size - NEWS_PICTURE_RETRY_MAX).forEach { retry.remove(it.key) }
        prefs.edit().putString("pictures_found", encodeStrings(found)).putString("pictures_retry", encodeLongs(retry)).apply()
        val files = dir(context).listFiles { f -> f.name.endsWith(".jpg") }.orEmpty()
        files.filter { it.name.removeSuffix(".jpg") !in keep }.forEach { it.delete() }
        files.filter { it.exists() }.sortedByDescending { it.lastModified() }.drop(NEWS_PICTURE_MAX_FILES).forEach { it.delete() }
        dir(context).listFiles { f -> f.name.endsWith(".tmp") }.orEmpty().forEach { it.delete() }
    }
}
