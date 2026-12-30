package com.mccal.folio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class FolioConnectionsTest {
    private val root = generateSequence(java.io.File("").absoluteFile) { it.parentFile }.first { java.io.File(it, "CHANGELOG.md").exists() }

    /** A connection that never answers until it is closed, like a host whose IPv6 address goes nowhere. */
    private class Silent : HttpURLConnection(URL("https://example.org/")) {
        val closed = CountDownLatch(1)
        override fun connect() {}
        override fun usingProxy() = false
        override fun disconnect() = closed.countDown()
        override fun getResponseCode(): Int {
            if (!closed.await(30, TimeUnit.SECONDS)) return 200
            throw IOException("closed")
        }
    }

    @Test fun `a request with no answer ends after its connect and read timeouts together`() {
        val c = Silent().apply { connectTimeout = 100; readTimeout = 150 }
        val started = System.nanoTime()
        val failed = runCatching { FolioConnections.responseCode(c) }.isFailure
        val ms = (System.nanoTime() - started) / 1_000_000
        assertTrue(failed)
        assertTrue("ended after $ms ms", ms in 200..5_000)
    }

    @Test fun `the limit is both timeouts, and none when either is unlimited`() {
        assertEquals(18_000L, FolioConnections.limitMs(8_000, 10_000))
        assertNull(FolioConnections.limitMs(0, 10_000))
        assertNull(FolioConnections.limitMs(8_000, 0))
    }

    @Test fun `Folio's own fetches open their connections through FolioConnections`() {
        // A plain openConnection here waits seconds on each address of a host whose IPv6 goes nowhere (beta 10, Settings > Roadmap).
        for (name in listOf("Roadmap.kt", "Supporters.kt", "SupporterRenewal.kt", "SoftwareUpdate.kt")) {
            val text = java.io.File(root, "app/src/main/java/com/mccal/folio/$name").readText()
            assertFalse("$name opens a connection by itself", "openConnection(" in text)
            assertTrue("$name waits for its answer without a limit", "FolioConnections.responseCode(" in text)
        }
    }
}
