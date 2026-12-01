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
 * extra is ever fetched. Feed pictures downloads only the picture a news feed already names for a story (a media:thumbnail,
 * media:content or image enclosure in the feed itself), from the address the feed gives, which is that outlet's own picture host. No
 * article page is opened and nothing else is asked of anyone; a feed that names no picture (Google News names none) gives text only.
 *
 * Nothing is ever run or shown as a page: a size-capped read, then a picture decoded as a picture. Requests carry the generic "Folio"
 * User-Agent, no cookies, no account, no ids; the picture host sees the phone's address and that this picture was fetched, as any
 * reader's browser would show. https only, with the redirects followed by hand and checked each time.
 */

/** The most stories a refresh looks pictures up for: the ones the card can show. */
internal const val NEWS_PICTURE_STORIES = 6
/** Pictures kept on the phone, newest kept first; older ones go. */
internal const val NEWS_PICTURE_MAX_FILES = 40
/** A refresh stops looking pictures up after this long; stories without one by then are text-only until the next refresh. */
internal const val NEWS_PICTURE_BUDGET_MS = 15_000L
private const val NEWS_PICTURE_PARALLEL = 3
/** The biggest a picture may be before the read is cut off. */
internal const val NEWS_IMAGE_MAX_BYTES = 1_500_000
/**
 * Pictures are kept this many pixels on a side at most, and are refused under [NEWS_PICTURE_MIN_SIDE] (icons and tracking pixels). The
 * thumbnails the feeds carry are small (BBC's 240 by 134, the Guardian's 140 by 112), so the floor sits below both.
 */
internal const val NEWS_PICTURE_MAX_SIDE = 480
internal const val NEWS_PICTURE_MIN_SIDE = 100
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

/** What a server said about a feed the last time, sent back so it can answer "unchanged" instead of the whole feed. */
internal data class FeedValidator(val etag: String?, val lastModified: String?) {
    val isEmpty: Boolean get() = etag == null && lastModified == null
}

/** A header value worth sending back: printable text of a sane length, else nothing (a server's text is never trusted into a request as it is). */
internal fun cleanValidatorText(text: String?): String? = text?.trim()?.takeIf { it.length in 1..200 && it.all { c -> c.code in 0x20..0x7E } }

internal class NewsHttpResult(val status: Int, val bytes: ByteArray, val finalUrl: URL, val contentType: String, val validator: FeedValidator? = null)

/** The server answered something other than OK or Not Modified; [retryAfterSec] is what it asked us to wait, when it said. */
internal class NewsHttpStatus(val code: Int, val retryAfterSec: Long?) : IOException("The server answered $code")  // english-only

/** A Retry-After in seconds (the date form is not read: the answer then falls back to Folio's own wait). */
internal fun parseRetryAfter(text: String?): Long? = text?.trim()?.takeIf { it.length in 1..9 && it.all(Char::isDigit) }?.toLongOrNull()

/**
 * One https GET with its redirects followed by hand: every hop is public https (and, with [onlyHosts], on one of those hosts), the
 * read is capped, and nothing is kept (no cookies, no cache). With a [validator] the request is conditional, and a 304 answers with
 * no body. Used for feeds and for the pictures they name, nothing else.
 */
internal object NewsHttp {
    private const val TIMEOUT_MS = 8_000
    private const val MAX_REDIRECTS = 3

    /** Reads at most [maxBytes]: an answer bigger than that is an error, never a cut-off picture or feed. */
    fun get(start: URL, maxBytes: Int, accept: String, onlyHosts: Set<String>? = null, validator: FeedValidator? = null): NewsHttpResult {
        var url = start
        for (hop in 0..MAX_REDIRECTS) {
            requireNotNull(publicHttpsUrl(url.toString())) { "Not a public https address" }  // english-only
            if (onlyHosts != null && url.host.lowercase(Locale.ROOT) !in onlyHosts) throw IOException("The address left the allowed hosts")  // english-only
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
                validator?.etag?.let { connection.setRequestProperty("If-None-Match", it) }  // english-only
                validator?.lastModified?.let { connection.setRequestProperty("If-Modified-Since", it) }  // english-only
                val code = connection.responseCode
                if (code in listOf(301, 302, 303, 307, 308)) {
                    val location = connection.getHeaderField("Location") ?: throw IOException("A redirect with no address")
                    url = URL(url, location)
                    continue
                }
                if (code == HttpURLConnection.HTTP_NOT_MODIFIED) return NewsHttpResult(code, ByteArray(0), url, "")
                if (code != HttpURLConnection.HTTP_OK) throw NewsHttpStatus(code, parseRetryAfter(connection.getHeaderField("Retry-After")))
                val type = connection.contentType.orEmpty()
                val seen = FeedValidator(cleanValidatorText(connection.getHeaderField("ETag")), cleanValidatorText(connection.getHeaderField("Last-Modified")))  // english-only
                return NewsHttpResult(code, connection.inputStream.use { readCapped(it, maxBytes) }, url, type, seen.takeUnless { it.isEmpty })
            } finally {
                connection.disconnect()
            }
        }
        throw IOException("Too many redirects")
    }

    internal fun readCapped(input: java.io.InputStream, max: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            if (out.size() + read > max) throw IOException("The answer is bigger than $max bytes")
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }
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
    /** The picture the feed names for [story]: nothing else is ever asked for. */
    fun lookup(story: NewsStory): PictureOutcome
}

internal object NetworkPictureSource : PictureSource {
    override fun lookup(story: NewsStory): PictureOutcome = try {
        val image = story.imageUrl?.let(::publicHttpsUrl)
        if (image == null) PictureOutcome.None else download(image)
    } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { PictureOutcome.Error }

    /** One picture: capped, checked to be a raster image, shrunk. */
    private fun download(image: URL): PictureOutcome {
        val picture = NewsHttp.get(image, NEWS_IMAGE_MAX_BYTES, "image/jpeg, image/png, image/webp")
        val jpeg = if (picture.contentType.startsWith("image/", ignoreCase = true) && !picture.contentType.contains("svg", ignoreCase = true))
            shrinkPicture(picture.bytes) else null
        return if (jpeg == null) PictureOutcome.None else PictureOutcome.Found(image.toString(), jpeg)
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

/** The pictures kept on the phone for the Discover card, and the lookups that fill them. Nothing here runs unless Feed pictures is chosen. */
internal object NewsPictures {
    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("folio_discover_news", Context.MODE_PRIVATE)
    private fun dir(context: Context) = File(context.applicationContext.filesDir, "discover_pictures")
    private fun keyOf(url: String) = java.lang.Long.toHexString(newsStoryKey(url))

    /** Where the picture for the story at [url] is kept (it may not exist). */
    fun file(context: Context, url: String) = File(dir(context), keyOf(url) + ".jpg")

    /** Forgets every picture and every lookup: used when the person goes back to Text only. */
    fun clear(context: Context) {
        dir(context).deleteRecursively()
        prefs(context).edit().remove("pictures_found").remove("pictures_retry").apply()
    }

    /** [stories] without any picture address, for Text only. */
    fun stripped(stories: List<NewsStory>): List<NewsStory> = stories.map { if (it.imageUrl == null) it else it.copy(imageUrl = null) }

    /**
     * Gives each story its picture address when the phone has its picture, and fetches the pictures of the first [NEWS_PICTURE_STORIES]
     * visible stories whose feed names one and that have none yet (in parallel, within [budgetMs], only on a connection [networkOk]
     * allows). A story whose lookup fails or finds nothing goes without and is asked again later ([NEWS_PICTURE_ERROR_RETRY_MS],
     * [NEWS_PICTURE_NONE_RETRY_MS]). Text only fetches nothing and keeps nothing.
     */
    suspend fun fill(context: Context, stories: List<NewsStory>, hidden: List<String>, nowMs: Long, mode: NewsPictureMode,
        networkOk: Boolean, source: PictureSource = NetworkPictureSource, budgetMs: Long = NEWS_PICTURE_BUDGET_MS): List<NewsStory> {
        if (mode == NewsPictureMode.TEXT_ONLY) return stripped(stories)
        val prefs = prefs(context)
        val found = decodeStrings(prefs.getString("pictures_found", null)).toMutableMap()
        val retry = decodeLongs(prefs.getString("pictures_retry", null)).toMutableMap()
        val todo = visibleStories(stories, hidden).take(NEWS_PICTURE_STORIES).filter { story ->
            story.imageUrl != null && !file(context, story.url).exists() && (retry[keyOf(story.url)] ?: 0L) <= nowMs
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
                                val outcome = try { runInterruptible { source.lookup(story) } }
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
            // A story keeps the picture address its feed named; it shows only with its file on the phone.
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
        for (source in NewsSource.entries) for (topic in NewsTopic.entries) decodeStories(prefs.getString(newsStoriesKey(source, topic), null)).forEach { keep += keyOf(it.url) }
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
