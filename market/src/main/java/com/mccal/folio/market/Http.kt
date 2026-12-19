package com.mccal.folio.market

import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** One HTTPS GET. Tests use a fake; the app uses [UrlHttpClient]. */
interface HttpClient {
    /**
     * Gets [url], reading at most [maxBytes]. [etag] sends `If-None-Match`, which is how Folio stays inside GitHub's
     * rate limits: a source that hasn't changed answers 304 with no body.
     */
    fun get(url: String, maxBytes: Int, etag: String? = null): HttpResult

    /**
     * The same, reporting how much has arrived so a download can show its progress. [onProgress] is called with
     * the bytes read so far and the length the server declared, which is -1 when it didn't say.
     *
     * The default ignores progress, so a client that doesn't care - or a fake in a test - needs no change.
     */
    fun get(url: String, maxBytes: Int, onProgress: (Long, Long) -> Unit): HttpResult = get(url, maxBytes, null)
}

sealed interface HttpResult {
    data class Body(val bytes: ByteArray, val etag: String?) : HttpResult {
        override fun equals(other: Any?) = other is Body && other.bytes.contentEquals(bytes) && other.etag == etag
        override fun hashCode() = 31 * bytes.contentHashCode() + etag.hashCode()
    }

    /** The cached copy is still current (HTTP 304). */
    data object NotModified : HttpResult

    /** The file is bigger than the caller allows, so it was never read into memory. */
    data object TooLarge : HttpResult

    /** Nothing was downloaded. [status] is the HTTP status when there was one. */
    data class Failed(val message: String, val status: Int? = null) : HttpResult {
        /** The source isn't there any more: 404, or 410 when the host says it's gone for good. */
        val missing: Boolean get() = status == 404 || status == 410
    }
}

/**
 * `HttpsURLConnection`, locked down for sources: HTTPS only, no cookies, no caching, a plain `User-Agent: Folio`
 * (T13: a source can't tell users apart), a byte cap, and redirects only to other HTTPS URLs.
 *
 * [allowLocalhost] is the one exception, and only Folio Dev sets it: a source being written on this phone and
 * served over `adb reverse` has no certificate and can't have one. It is still only ever plain HTTP **to
 * localhost** - a redirect away from it is refused like any other, so a local source can't send Folio somewhere
 * else in the clear.
 *
 * Two limits, because Android's own client tries a host's addresses one after another: [connectMs] is for each address,
 * so one that never answers costs seconds, and [timeoutMs] is for the whole wait until the host answers, and for each
 * read after that. With one 15 second limit, a phone whose IPv6 went nowhere waited a minute on GitHub Pages.
 */
class UrlHttpClient(
    private val timeoutMs: Int = 15_000,
    private val connectMs: Int = 3_000,
    private val maxRedirects: Int = 3,
    private val allowLocalhost: Boolean = false,
    private val open: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
) : HttpClient {

    override fun get(url: String, maxBytes: Int, onProgress: (Long, Long) -> Unit): HttpResult =
        get(url, maxBytes, etag = null, onProgress = onProgress)

    override fun get(url: String, maxBytes: Int, etag: String?): HttpResult = get(url, maxBytes, etag) { _, _ -> }

    private fun get(url: String, maxBytes: Int, etag: String?, onProgress: (Long, Long) -> Unit): HttpResult {
        var target = url
        repeat(maxRedirects + 1) { hop ->
            val parsed = try {
                URL(target)
            } catch (e: Exception) {
                return HttpResult.Failed("that isn't a link Folio can open")
            }
            if (!parsed.protocol.equals("https", ignoreCase = true) && !(allowLocalhost && isLoopback(parsed))) {
                return HttpResult.Failed(if (hop == 0) "sources must use https" else "that source redirected to an insecure link")
            }
            val connection = try {
                open(parsed)
            } catch (e: IOException) {
                return HttpResult.Failed("couldn't reach the source")
            }
            // Not every connection keeps to connectTimeout (Android's HttpEngine doesn't), so the wait is ended from outside.
            val limit = waits.schedule({ connection.disconnect() }, timeoutMs.toLong(), TimeUnit.MILLISECONDS)
            try {
                connection.requestMethod = "GET"
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                connection.connectTimeout = minOf(connectMs, timeoutMs)
                connection.readTimeout = timeoutMs
                connection.setRequestProperty("User-Agent", USER_AGENT)
                connection.setRequestProperty("Accept-Encoding", "gzip")
                etag?.let { connection.setRequestProperty("If-None-Match", it) }
                val status = try {
                    connection.responseCode
                } catch (e: IOException) {
                    return HttpResult.Failed("couldn't reach the source")
                }
                limit.cancel(false)
                when {
                    status == HttpURLConnection.HTTP_NOT_MODIFIED -> return HttpResult.NotModified
                    status in 300..399 -> {
                        target = connection.getHeaderField("Location") ?: return HttpResult.Failed("that source sent a redirect with no address")
                        if (target.startsWith("/")) target = URL(parsed, target).toString()
                        return@repeat
                    }
                    status != HttpURLConnection.HTTP_OK -> return HttpResult.Failed("the source answered $status", status)
                }
                val declared = connection.getHeaderFieldLong("Content-Length", -1)
                if (declared > maxBytes) return HttpResult.TooLarge
                val stream = if (connection.contentEncoding.equals("gzip", ignoreCase = true)) unzipped(connection.inputStream) else connection.inputStream
                val bytes = stream.use { it.readAtMost(maxBytes, declared, onProgress) } ?: return HttpResult.TooLarge
                return HttpResult.Body(bytes, connection.getHeaderField("ETag"))
            } catch (e: IOException) {
                return HttpResult.Failed("couldn't read from the source")
            } finally {
                limit.cancel(false)
                connection.disconnect()
            }
        }
        return HttpResult.Failed("that source redirected too many times")
    }

    /** Only this phone talking to itself. A name that merely looks local is not enough. */
    private fun isLoopback(url: URL) =
        url.protocol.equals("http", ignoreCase = true) &&
            url.host.lowercase() in setOf("localhost", "127.0.0.1", "::1", "[::1]")

    companion object {
        const val USER_AGENT = "Folio"

        /** Ends connections that wait too long for an answer. One sleeping thread for every client, and none until the first download. */
        private val waits by lazy {
            ScheduledThreadPoolExecutor(1) { task -> Thread(task, "folio-http-limit").apply { isDaemon = true } }.apply { removeOnCancelPolicy = true }
        }

        /** The body of a reply marked gzip. Some clients unpack it and leave the mark on, so it is unpacked only if it still is gzip. */
        private fun unzipped(stream: InputStream): InputStream {
            val peek = java.io.PushbackInputStream(stream, 2)
            val start = ByteArray(2)
            var n = 0
            while (n < 2) { val got = peek.read(start, n, 2 - n); if (got < 0) break; n += got }
            peek.unread(start, 0, n)
            val packed = n == 2 && start[0] == 0x1f.toByte() && start[1] == 0x8b.toByte()
            return if (packed) java.util.zip.GZIPInputStream(peek) else peek
        }

        /** Reads up to [maxBytes], or null when there's more, so a huge or endless response can't fill memory. */
        internal fun InputStream.readAtMost(
            maxBytes: Int,
            declared: Long = -1,
            onProgress: (Long, Long) -> Unit = { _, _ -> },
        ): ByteArray? {
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val read = read(buffer)
                if (read < 0) {
                    onProgress(out.size().toLong(), out.size().toLong())
                    return out.toByteArray()
                }
                if (out.size() + read > maxBytes) return null
                out.write(buffer, 0, read)
                onProgress(out.size().toLong(), declared)
            }
        }
    }
}
