package com.mccal.folio.market

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.zip.GZIPOutputStream

/** How long the Market waits for a host, found on a phone whose IPv6 went nowhere: every page took a minute. */
class HttpClientWaitTest {
    private open class Fake(private val body: ByteArray = "ok".toByteArray(), private val encoding: String? = null) : HttpURLConnection(URL("https://maya.example/")) {
        val ended = CountDownLatch(1)
        override fun connect() = Unit
        override fun usingProxy() = false
        override fun disconnect() { ended.countDown() }
        override fun getResponseCode() = 200
        override fun getInputStream() = body.inputStream()
        override fun getContentEncoding() = encoding
        override fun getHeaderField(name: String?): String? = null
    }

    private fun gzip(text: String) = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(text.toByteArray()) } }.toByteArray()

    private fun body(connection: Fake) = (UrlHttpClient(open = { connection }).get("https://maya.example/", 4096) as HttpResult.Body).bytes

    @Test fun `a host that never answers is given up on at the limit, even by a connection with no limit of its own`() {
        val silent = object : Fake() {
            override fun getResponseCode(): Int { ended.await(); throw IOException("disconnect() called") }
        }
        val started = System.nanoTime()
        val result = UrlHttpClient(timeoutMs = 200, open = { silent }).get("https://maya.example/", 4096)
        assertTrue(result is HttpResult.Failed)
        assertTrue((System.nanoTime() - started) / 1_000_000 < 5_000)
    }

    @Test fun `one address that never answers costs seconds, not the whole wait`() {
        val connection = Fake()
        UrlHttpClient(open = { connection }).get("https://maya.example/", 4096)
        assertEquals(3_000, connection.connectTimeout)
        assertEquals(15_000, connection.readTimeout)
    }

    @Test fun `a gzip reply reads the same whether or not the connection already unpacked it`() {
        val page = "a page of words"
        assertArrayEquals(page.toByteArray(), body(Fake(gzip(page), "gzip")))
        assertArrayEquals(page.toByteArray(), body(Fake(page.toByteArray(), "gzip")))
        assertArrayEquals("x".toByteArray(), body(Fake("x".toByteArray(), "gzip")))
    }
}
