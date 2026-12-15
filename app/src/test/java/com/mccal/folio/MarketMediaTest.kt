package com.mccal.folio

import com.mccal.folio.market.DepictionBlock
import com.mccal.folio.market.DepictionVideo
import com.mccal.folio.market.Source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rules for the media row: what plays by itself, where it may come from, and how big it may be. */
class MarketMediaTest {
    private fun source(kind: Source.Kind, url: String = "https://maya.example/folio/") = Source(url, kind = kind)

    @Test fun `only Folio's own bundled media may start by itself, and never under Reduce Motion`() {
        for (kind in Source.Kind.entries) {
            val own = kind == Source.Kind.BUILT_IN
            assertEquals("$kind, motion on", own, MarketMedia.mayAutoplay(kind, reduceMotion = false))
            assertFalse("$kind, Reduce Motion", MarketMedia.mayAutoplay(kind, reduceMotion = true))
        }
    }

    @Test fun `the row is the pictures and then the videos`() {
        val block = DepictionBlock.Screenshots(listOf("a.webp", "b.webp"), listOf(DepictionVideo("v.mp4", "p.webp", 9)))
        assertEquals(
            listOf(MarketMedia.Item.Picture("a.webp"), MarketMedia.Item.Picture("b.webp"), MarketMedia.Item.Video("v.mp4", "p.webp", 9)),
            MarketMedia.items(block),
        )
        assertEquals(2, MarketMedia.items(DepictionBlock.Screenshots(listOf("a.webp", "b.webp"))).size)
    }

    @Test fun `a video comes only from the source's own host`() {
        val maya = source(Source.Kind.ADDED)
        assertEquals("https://maya.example/folio/assets/demo.mp4", MarketMedia.videoUrl(maya, "assets/demo.mp4"))
        assertEquals("https://maya.example/folio/assets/DEMO.MP4", MarketMedia.videoUrl(maya, "assets/DEMO.MP4"))
        assertEquals("https://maya.example/other/demo.mp4", MarketMedia.videoUrl(maya, "https://maya.example/other/demo.mp4"))
        assertNull("another host", MarketMedia.videoUrl(maya, "https://tracker.example/demo.mp4"))
        assertNull("another port", MarketMedia.videoUrl(maya, "https://maya.example:8443/demo.mp4"))
        assertNull("a login in the address", MarketMedia.videoUrl(maya, "https://user@maya.example/demo.mp4"))
        assertNull("http", MarketMedia.videoUrl(maya, "http://maya.example/demo.mp4"))
        assertNull("some other scheme", MarketMedia.videoUrl(maya, "ftp://maya.example/demo.mp4"))
        assertNull("not an mp4", MarketMedia.videoUrl(maya, "assets/demo.webm"))
        assertNull("Folio's own source holds no videos", MarketMedia.videoUrl(source(Source.Kind.BUILT_IN, "folio://built-in/"), "assets/demo.mp4"))
    }

    @Test fun `a video is held to its size and length`() {
        assertTrue(MarketMedia.videoFitsLimits(MarketMedia.MAX_VIDEO_BYTES, MarketMedia.MAX_VIDEO_MS))
        assertFalse(MarketMedia.videoFitsLimits(MarketMedia.MAX_VIDEO_BYTES + 1, 1000))
        assertFalse(MarketMedia.videoFitsLimits(1000, MarketMedia.MAX_VIDEO_MS + 1))
        assertFalse("empty", MarketMedia.videoFitsLimits(0, 1000))
        assertFalse("no length", MarketMedia.videoFitsLimits(1000, 0))
        assertEquals("the page's longest clip plus a second", 31_000, MarketMedia.MAX_VIDEO_MS)
    }

    @Test fun `a fetched moving picture plays only within the size limit`() {
        val gif = "GIF89a".toByteArray()
        assertTrue(MarketMedia.playsAsAnimation(gif + ByteArray(1000)))
        assertFalse(MarketMedia.playsAsAnimation(gif + ByteArray(MarketImages.MAX_ANIMATION_BYTES)))
        assertFalse("a PNG", MarketMedia.playsAsAnimation(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)))
    }

    @Test fun `a big still is decoded smaller, a normal one is not touched`() {
        assertEquals(1000 to 2000, MarketMedia.stillTargetSize(1000, 2000))
        val (w, h) = MarketMedia.stillTargetSize(4000, 8000)
        assertEquals(MarketMedia.MAX_STILL_SIDE, h)
        assertEquals(1024, w)
        assertEquals(0 to 0, MarketMedia.stillTargetSize(0, 0))
    }
}
