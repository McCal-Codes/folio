package com.mccal.folio

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.URL
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class NewsPicturesTest {
    private val context: Application = ApplicationProvider.getApplicationContext()
    private val base = URL("https://news.example.com/world/story-1")
    private val jpeg: ByteArray = ByteArrayOutputStream().also {
        Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }.compress(Bitmap.CompressFormat.JPEG, 80, it)
    }.toByteArray()

    private fun story(n: Int, outlet: String = "Outlet $n") = NewsStory("Headline $n", outlet, "https://news.google.com/rss/articles/CBMi$n?oc=5", 1_000L * n)

    @Before fun clean() {
        context.getSharedPreferences("folio_discover_news", 0).edit().clear().commit()
        NewsPictures.clear(context)
        DiscoverNews.fetcher = { emptyList() }
        DiscoverNews.load(context)
    }

    @After fun reset() {
        DiscoverNews.fetcher = NewsFetcher::fetch
        DiscoverNews.pictureSource = NetworkPictureSource
        DiscoverNews.pictureNetwork = ::picturesNetworkOk
        NewsPictures.clear(context)
    }

    // ---- addresses ----

    @Test fun `only public https addresses are accepted`() {
        assertNotNull(publicHttpsUrl("https://www.reuters.com/world/a.jpg"))
        assertNotNull(publicHttpsUrl("https://cdn.example.co.uk:443/a.jpg"))
        for (bad in listOf("http://example.com/a.jpg", "https://127.0.0.1/a.jpg", "https://192.168.1.5/a.jpg", "https://[::1]/a.jpg", "https://localhost/a.jpg",
            "https://printer.local/a.jpg", "https://example.com:8443/a.jpg", "https://user:pw@example.com/a.jpg", "https://intranet/a.jpg",
            "ftp://example.com/a.jpg", "javascript:alert(1)", "", "not a url")) assertNull(bad, publicHttpsUrl(bad))
    }

    @Test fun `private, local and shared-range addresses are not public`() {
        for (text in listOf("10.1.2.3", "192.168.0.9", "172.16.5.5", "127.0.0.1", "169.254.1.1", "0.0.0.0", "100.64.0.1", "224.0.0.1", "::1", "fe80::1"))
            assertFalse(text, isPublicAddress(InetAddress.getByName(text)))
        for (text in listOf("8.8.8.8", "151.101.1.1", "2606:4700::1111")) assertTrue(text, isPublicAddress(InetAddress.getByName(text)))
    }

    @Test fun `wifi only needs unmetered wifi or ethernet, and anything needs a connection`() {
        assertTrue(picturesNetworkAllowed(connected = true, wifi = true, ethernet = false, notMetered = true, wifiOnly = true))
        assertTrue(picturesNetworkAllowed(connected = true, wifi = false, ethernet = true, notMetered = true, wifiOnly = true))
        assertFalse("a metered hotspot is not Wi-Fi enough", picturesNetworkAllowed(true, wifi = true, ethernet = false, notMetered = false, wifiOnly = true))
        assertFalse("cellular", picturesNetworkAllowed(true, wifi = false, ethernet = false, notMetered = false, wifiOnly = true))
        assertTrue("cellular when allowed", picturesNetworkAllowed(true, wifi = false, ethernet = false, notMetered = false, wifiOnly = false))
        assertFalse("offline", picturesNetworkAllowed(false, wifi = true, ethernet = false, notMetered = true, wifiOnly = false))
    }

    // ---- the og:image tag ----

    @Test fun `the sharing picture is read from the meta tag in either attribute order`() {
        val a = """<html><head><title>x</title><meta property="og:image" content="https://img.example.com/a.jpg"></head><body></body>"""
        assertEquals("https://img.example.com/a.jpg", OgImage.find(a, base)?.toString())
        val b = """<head><META CONTENT='https://img.example.com/b.jpg' PROPERTY='og:image' /></head>"""
        assertEquals("https://img.example.com/b.jpg", OgImage.find(b, base)?.toString())
        val c = """<head><meta name="twitter:image" content="https://img.example.com/t.jpg"></head>"""
        assertEquals("https://img.example.com/t.jpg", OgImage.find(c, base)?.toString())
    }

    @Test fun `og image wins over twitter image and entities are decoded`() {
        val html = """<head><meta name="twitter:image" content="https://img.example.com/t.jpg">
            <meta property="og:image" content="https://img.example.com/a.jpg?w=1&amp;h=2"></head>"""
        assertEquals("https://img.example.com/a.jpg?w=1&h=2", OgImage.find(html, base)?.toString())
    }

    @Test fun `a relative or protocol-relative address is resolved against the page`() {
        assertEquals("https://news.example.com/img/a.jpg", OgImage.find("""<head><meta property="og:image" content="/img/a.jpg"></head>""", base)?.toString())
        assertEquals("https://cdn.example.com/a.jpg", OgImage.find("""<head><meta property="og:image" content="//cdn.example.com/a.jpg"></head>""", base)?.toString())
    }

    @Test fun `a picture that is not public https is refused, and the next candidate is tried`() {
        assertNull(OgImage.find("""<head><meta property="og:image" content="http://img.example.com/a.jpg"></head>""", base))
        assertNull(OgImage.find("""<head><meta property="og:image" content="https://192.168.1.2/a.jpg"></head>""", base))
        val html = """<head><meta property="og:image" content="http://img.example.com/a.jpg"><meta name="twitter:image" content="https://img.example.com/t.jpg"></head>"""
        assertEquals("https://img.example.com/t.jpg", OgImage.find(html, base)?.toString())
    }

    @Test fun `a page with no picture tag, or one only after the head, gives nothing`() {
        assertNull(OgImage.find("<head><title>No picture</title></head><body></body>", base))
        assertNull(OgImage.find("""<head></head><body><meta property="og:image" content="https://img.example.com/a.jpg"></body>""", base))
        assertNull(OgImage.find("""<head><meta property="og:image" content=""></head>""", base))
    }

    // ---- Google News links ----

    @Test fun `a story link's id is taken only from a google news article address`() {
        assertEquals("CBMiAbc-_9", GoogleNewsLink.articleId("https://news.google.com/rss/articles/CBMiAbc-_9?oc=5"))
        assertEquals("CBMiAbc", GoogleNewsLink.articleId("https://news.google.com/articles/CBMiAbc"))
        assertNull(GoogleNewsLink.articleId("https://evil.example.com/rss/articles/CBMiAbc"))
        assertNull(GoogleNewsLink.articleId("https://news.google.com/topics/xyz"))
    }

    @Test fun `an older link holds the publisher address and needs no request`() {
        val url = "https://www.example.com/a/story"
        val payload = byteArrayOf(0x08, 0x13, 0x22, url.length.toByte()) + url.toByteArray() + byteArrayOf(0xD2.toByte(), 0x01, 0x00)
        val id = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(payload)
        assertEquals(url, GoogleNewsLink.decodeLocal(id))
        val unsafe = "http://www.example.com/a"
        val plain = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(byteArrayOf(0x08, 0x13, 0x22, unsafe.length.toByte()) + unsafe.toByteArray())
        assertNull("plain http is refused", GoogleNewsLink.decodeLocal(plain))
        val newer = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(byteArrayOf(0x08, 0x13, 0x22, 6) + "AU_yqL".toByteArray())
        assertNull("a newer link needs Google to answer", GoogleNewsLink.decodeLocal(newer))
        assertNull(GoogleNewsLink.decodeLocal("not base64 !!"))
    }

    @Test fun `the signature is read from the article page and the request body is built from plain tokens only`() {
        val html = """<div data-n-a-id="x" data-n-a-ts="1796053419" data-n-a-sg="AdwtSYNZwDNhYUv-q9wp-puSJPsy"></div>"""
        val (ts, sg) = GoogleNewsLink.parseSignature(html)!!
        assertEquals("1796053419", ts)
        assertEquals("AdwtSYNZwDNhYUv-q9wp-puSJPsy", sg)
        assertNull(GoogleNewsLink.parseSignature("<div></div>"))
        val body = GoogleNewsLink.batchBody("CBMiAbc", ts, sg, "US:en")!!
        assertTrue(body.startsWith("f.req="))
        assertTrue(java.net.URLDecoder.decode(body, "UTF-8").contains("garturlreq"))
        assertNull("a quote in the id is refused", GoogleNewsLink.batchBody("CBM\"i", ts, sg, "US:en"))
        assertNull(GoogleNewsLink.batchBody("CBMiAbc", "12x", sg, "US:en"))
        assertNull(GoogleNewsLink.batchBody("CBMiAbc", ts, sg, "US:en\",1]"))
    }

    @Test fun `the publisher address is read from google's answer, and an error answer gives nothing`() {
        val answer = ")]}'\n\n[[\"wrb.fr\",\"Fbv4je\",\"[\\\"garturlres\\\",\\\"https://www.example.com/world/story-1\\\",1]\",null,null,null,\"generic\"],[\"di\",24]]"
        assertEquals("https://www.example.com/world/story-1", GoogleNewsLink.parseBatchResponse(answer))
        val error = ")]}'\n\n[[\"wrb.fr\",\"Fbv4je\",null,null,null,[3],\"generic\"],[\"di\",20]]"
        assertNull(GoogleNewsLink.parseBatchResponse(error))
        val local = ")]}'\n\n[[\"wrb.fr\",\"Fbv4je\",\"[\\\"garturlres\\\",\\\"https://192.168.1.1/x\\\",1]\",null,null,null,\"generic\"]]"
        assertNull("a private address is refused", GoogleNewsLink.parseBatchResponse(local))
        assertNull(GoogleNewsLink.parseBatchResponse("not json"))
    }

    // ---- size caps ----

    private fun chunked(bytes: ByteArray, size: Int) = object : InputStream() {
        var at = 0
        override fun read(): Int = if (at < bytes.size) bytes[at++].toInt() and 0xFF else -1
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (at >= bytes.size) return -1
            val n = minOf(size, len, bytes.size - at)
            System.arraycopy(bytes, at, b, off, n); at += n
            return n
        }
    }

    @Test fun `a read past the cap fails when it must and is cut when it may`() {
        val big = ByteArray(10_000) { 'a'.code.toByte() }
        try { NewsPictureHttp.readCapped(chunked(big, 4_000), 5_000, failIfOver = true); throw AssertionError("should have failed") } catch (_: IOException) { }
        val (cut, truncated) = NewsPictureHttp.readCapped(chunked(big, 4_000), 5_000, failIfOver = false)
        assertEquals(5_000, cut.size)
        assertTrue(truncated)
        val (whole, none) = NewsPictureHttp.readCapped(chunked(big, 4_000), 20_000, failIfOver = true)
        assertEquals(10_000, whole.size)
        assertFalse(none)
    }

    @Test fun `a page read stops after the closing head tag, even when it is split across reads and in capitals`() {
        val page = ("<html><head><title>t</title></HEAD>" + "x".repeat(50_000)).toByteArray()
        val (read, truncated) = NewsPictureHttp.readCapped(chunked(page, 7), NEWS_PAGE_HEAD_MAX_BYTES, failIfOver = false, stop = NewsPictureHttp.HEAD_END)
        assertTrue("stopped early: ${read.size}", read.size < 200)
        assertFalse(truncated)
    }

    @Test fun `a page read stops as soon as the sharing picture tag is read, but not at a sibling tag`() {
        val tag = "<meta property=\"og:image\" content=\"https://i.example.com/a.jpg\">"
        val page = ("<html><head><meta property=\"og:image:width\" content=\"1200\">" + tag + "<meta name=\"x\" content=\"y\">" + "z".repeat(50_000)).toByteArray()
        val (read, _) = NewsPictureHttp.readCapped(chunked(page, 9), NEWS_PAGE_HEAD_MAX_BYTES, failIfOver = false, stop = NewsPictureHttp.HEAD_END)
        val text = String(read)
        assertTrue("the picture tag was read", tag in text)
        assertTrue("and the read stopped soon after it: ${read.size}", read.size < 250)
        assertEquals("https://i.example.com/a.jpg", OgImage.find(text, base)?.toString())
        val reversed = "<head><meta content=\"https://i.example.com/b.jpg\" property=\"og:image\"/>" + "z".repeat(40_000)
        val (second, _) = NewsPictureHttp.readCapped(chunked(reversed.toByteArray(), 11), NEWS_PAGE_HEAD_MAX_BYTES, failIfOver = false, stop = NewsPictureHttp.HEAD_END)
        assertEquals("https://i.example.com/b.jpg", OgImage.find(String(second), base)?.toString())
    }

    @Test fun `a picture is shrunk to a small jpeg, and something that is not a picture, or is tiny, is refused`() {
        val shrunk = shrinkPicture(jpeg)!!
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeByteArray(shrunk, 0, shrunk.size, bounds)
        assertTrue(maxOf(bounds.outWidth, bounds.outHeight) <= NEWS_PICTURE_MAX_SIDE)
        assertNull(shrinkPicture("<html>not a picture</html>".toByteArray()))
        val tiny = ByteArrayOutputStream().also { Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
        assertNull("an icon or tracking pixel", shrinkPicture(tiny))
    }

    // ---- the lookup, the cache and the fallback ----

    private fun found(n: Int) = PictureOutcome.Found("https://img.example.com/$n.jpg", jpeg)

    private suspend fun fill(stories: List<NewsStory>, source: PictureSource, nowMs: Long = 10_000_000L, network: Boolean = true, hidden: List<String> = emptyList(),
        budgetMs: Long = 5_000L, mode: NewsPictureMode = NewsPictureMode.ARTICLES) =
        NewsPictures.fill(context, stories, hidden, "US:en", nowMs, mode, network, source, budgetMs)

    @Test fun `a found picture is kept on the phone and given to its story`() = runBlocking {
        val stories = listOf(story(1), story(2))
        val result = fill(stories, { story, _, _ -> if (story.url.contains("CBMi1")) found(1) else PictureOutcome.None })
        assertEquals("https://img.example.com/1.jpg", result[0].imageUrl)
        assertNull("no picture found: the story stays text only", result[1].imageUrl)
        assertTrue(NewsPictures.file(context, stories[0].url).exists())
        assertFalse(NewsPictures.file(context, stories[1].url).exists())
    }

    @Test fun `a story with a kept picture is not asked for again, one with none waits six hours, one that failed waits half an hour`() = runBlocking {
        val calls = AtomicInteger()
        val source = PictureSource { story, _, _ -> calls.incrementAndGet(); if (story.url.contains("CBMi1")) found(1) else if (story.url.contains("CBMi2")) PictureOutcome.None else PictureOutcome.Error }
        val stories = listOf(story(1), story(2), story(3))
        fill(stories, source, nowMs = 1_000_000L)
        assertEquals(3, calls.get())
        fill(stories, source, nowMs = 1_000_000L + 10 * 60_000L)
        assertEquals("nothing is due after ten minutes", 3, calls.get())
        fill(stories, source, nowMs = 1_000_000L + 31 * 60_000L)
        assertEquals("the failed one is asked again, nothing else", 4, calls.get())
        fill(stories, source, nowMs = 1_000_000L + 7 * 3_600_000L)
        assertEquals("after six hours the empty one is asked again too, the kept one never", 6, calls.get())
    }

    @Test fun `no lookup happens on a connection the setting does not allow`() = runBlocking {
        val calls = AtomicInteger()
        val result = fill(listOf(story(1)), { _, _, _ -> calls.incrementAndGet(); found(1) }, network = false)
        assertEquals(0, calls.get())
        assertNull(result[0].imageUrl)
    }

    @Test fun `only the first six visible stories are looked up, and never one from a hidden outlet`() = runBlocking {
        val asked = mutableListOf<String>()
        val stories = (1..10).map { story(it, outlet = if (it == 2) "Hidden Outlet" else "Outlet $it") }
        fill(stories, { story, _, _ -> synchronized(asked) { asked += story.url }; PictureOutcome.None }, hidden = listOf("hidden outlet"))
        assertEquals(6, asked.size)
        assertFalse(asked.any { it.contains("CBMi2?") })
        assertTrue(asked.any { it.contains("CBMi7?") })
        assertFalse(asked.any { it.contains("CBMi8?") })
    }

    @Test fun `a lookup that outlasts the budget is given up on and the story stays text only`() = runBlocking {
        val result = fill(listOf(story(1)), { _, _, _ -> Thread.sleep(3_000); found(1) }, budgetMs = 200L)
        assertNull(result[0].imageUrl)
        assertFalse(NewsPictures.file(context, story(1).url).exists())
    }

    @Test fun `pictures of stories no saved section lists any more are dropped`() = runBlocking {
        val first = (1..6).map { story(it) }
        fill(first, { _, _, _ -> found(1) })
        assertEquals(6, NewsPictures.file(context, first[0].url).parentFile!!.listFiles()!!.size)
        val second = (11..16).map { story(it) }
        fill(second, { _, _, _ -> found(2) })
        assertFalse("a story that left the feed loses its picture", NewsPictures.file(context, first[0].url).exists())
        assertTrue(NewsPictures.file(context, second[0].url).exists())
    }

    // ---- the three modes ----

    private fun withFeedPicture(n: Int) = story(n).copy(imageUrl = "https://img.example.com/feed-$n.jpg")

    @Test fun `text only fetches nothing and strips every picture address`() = runBlocking {
        val calls = AtomicInteger()
        val result = fill(listOf(withFeedPicture(1), story(2)), { _, _, _ -> calls.incrementAndGet(); found(1) }, mode = NewsPictureMode.TEXT_ONLY)
        assertEquals(0, calls.get())
        assertTrue(result.all { it.imageUrl == null })
        assertFalse(context.filesDir.resolve("discover_pictures").exists())
    }

    @Test fun `feed pictures only looks up just the stories whose feed carries a picture, and says it is not allowed to open articles`() = runBlocking {
        val asked = mutableListOf<Pair<String, Boolean>>()
        val result = fill(listOf(withFeedPicture(1), story(2)), { story, _, articles ->
            synchronized(asked) { asked += story.url to articles }
            found(1)
        }, mode = NewsPictureMode.FEEDS)
        assertEquals(1, asked.size)
        assertTrue(asked.single().first.contains("CBMi1"))
        assertFalse("feeds mode never opens an article page", asked.single().second)
        assertEquals("https://img.example.com/1.jpg", result[0].imageUrl)
        assertNull("a story whose feed carries none stays text", result[1].imageUrl)
    }

    @Test fun `fetch article pages looks up every visible story and allows opening articles`() = runBlocking {
        val asked = mutableListOf<Pair<String, Boolean>>()
        fill(listOf(withFeedPicture(1), story(2)), { story, _, articles ->
            synchronized(asked) { asked += story.url to articles }
            PictureOutcome.None
        }, mode = NewsPictureMode.ARTICLES)
        assertEquals(2, asked.size)
        assertTrue(asked.all { it.second })
    }

    @Test fun `a story keeps the picture address its feed named when the picture could not be fetched`() = runBlocking {
        val result = fill(listOf(withFeedPicture(1)), { _, _, _ -> PictureOutcome.None }, mode = NewsPictureMode.FEEDS)
        assertEquals("the address is kept, the card shows nothing without the file", "https://img.example.com/feed-1.jpg", result[0].imageUrl)
        assertFalse(NewsPictures.file(context, story(1).url).exists())
    }

    // ---- the setting ----

    @Test fun `the setting starts as text only with Wi-Fi only on`() {
        assertEquals(NewsPictureMode.TEXT_ONLY, DiscoverNews.state.value.pictureMode)
        assertFalse(DiscoverNews.state.value.pictures)
        assertTrue(DiscoverNews.state.value.picturesWifiOnly)
        assertTrue(DiscoverNews.state.value.wifiOnly)
    }

    @Test fun `fetch article pages is always Wi-Fi only, feed pictures only follows the switch`() {
        DiscoverNews.setPicturesWifiOnly(context, false)
        DiscoverNews.setPictureMode(context, NewsPictureMode.FEEDS)
        assertFalse(DiscoverNews.state.value.wifiOnly)
        DiscoverNews.setPictureMode(context, NewsPictureMode.ARTICLES)
        assertTrue("articles never go over mobile data", DiscoverNews.state.value.wifiOnly)
    }

    @Test fun `in text only a refresh never asks anyone for a picture`() = runBlocking {
        val calls = AtomicInteger()
        DiscoverNews.pictureSource = PictureSource { _, _, _ -> calls.incrementAndGet(); found(1) }
        DiscoverNews.pictureNetwork = { _, _ -> true }
        DiscoverNews.refresh(context, force = true, fetch = { listOf(story(1), withFeedPicture(2)) })
        assertEquals(0, calls.get())
        assertTrue(DiscoverNews.state.value.stories.all { it.imageUrl == null })
        assertFalse(context.filesDir.resolve("discover_pictures").exists())
    }

    @Test fun `choosing a mode changes nothing until a refresh, and the refresh brings the pictures`() = runBlocking {
        val calls = AtomicInteger()
        DiscoverNews.pictureSource = PictureSource { _, _, _ -> calls.incrementAndGet(); found(1) }
        DiscoverNews.pictureNetwork = { _, _ -> true }
        DiscoverNews.setPictureMode(context, NewsPictureMode.ARTICLES)
        assertEquals("choosing it fetches nothing by itself", 0, calls.get())
        DiscoverNews.refresh(context, force = true, fetch = { listOf(story(1)) })
        assertEquals(1, calls.get())
        assertEquals("https://img.example.com/1.jpg", DiscoverNews.state.value.stories.single().imageUrl)
        DiscoverNews.load(context)
        assertEquals("the mode and the picture address survive a restart", NewsPictureMode.ARTICLES, DiscoverNews.state.value.pictureMode)
        assertEquals("https://img.example.com/1.jpg", DiscoverNews.state.value.stories.single().imageUrl)
    }

    @Test fun `going back to text only forgets every picture at once, on the card and on the phone`() = runBlocking {
        DiscoverNews.pictureSource = PictureSource { _, _, _ -> found(1) }
        DiscoverNews.pictureNetwork = { _, _ -> true }
        DiscoverNews.setPictureMode(context, NewsPictureMode.ARTICLES)
        DiscoverNews.refresh(context, force = true, fetch = { listOf(story(1)) })
        val picture = NewsPictures.file(context, story(1).url)
        assertTrue(picture.exists())
        DiscoverNews.setPictureMode(context, NewsPictureMode.TEXT_ONLY)
        assertFalse(picture.exists())
        assertNull(DiscoverNews.state.value.stories.single().imageUrl)
        DiscoverNews.load(context)
        assertEquals(NewsPictureMode.TEXT_ONLY, DiscoverNews.state.value.pictureMode)
        assertNull("the saved stories carry no picture address either", DiscoverNews.state.value.stories.single().imageUrl)
    }

    @Test fun `a picture mode brings in the Photos style from the list, and text only takes it away`() {
        assertEquals(NewsStyle.LIST, DiscoverNews.state.value.style)
        DiscoverNews.setPictureMode(context, NewsPictureMode.FEEDS)
        assertEquals(NewsStyle.PHOTOS, DiscoverNews.state.value.style)
        DiscoverNews.setPictureMode(context, NewsPictureMode.TEXT_ONLY)
        assertEquals(NewsStyle.LIST, DiscoverNews.state.value.style)
    }

    @Test fun `a person who chose Headline keeps it when a picture mode comes in`() {
        DiscoverNews.setStyle(context, NewsStyle.HEADLINE)
        DiscoverNews.setPictureMode(context, NewsPictureMode.FEEDS)
        assertEquals(NewsStyle.HEADLINE, DiscoverNews.state.value.style)
    }

    @Test fun `the menu offers Photos only with a picture mode on`() {
        assertEquals(listOf(NewsStyle.LIST, NewsStyle.HEADLINE), newsMenuStyles(NewsPictureMode.TEXT_ONLY))
        assertEquals(listOf(NewsStyle.LIST, NewsStyle.HEADLINE, NewsStyle.PHOTOS), newsMenuStyles(NewsPictureMode.FEEDS))
        assertEquals(listOf(NewsStyle.LIST, NewsStyle.HEADLINE, NewsStyle.PHOTOS), newsMenuStyles(NewsPictureMode.ARTICLES))
    }

    @Test fun `a saved mode that is unknown reads as text only`() {
        assertEquals(NewsPictureMode.TEXT_ONLY, NewsPictureMode.fromKey(null))
        assertEquals(NewsPictureMode.TEXT_ONLY, NewsPictureMode.fromKey("garbage"))
        for (mode in NewsPictureMode.entries) assertEquals(mode, NewsPictureMode.fromKey(mode.key))
    }

    @Test fun `a failed picture lookup never fails the refresh, the stories still arrive`() = runBlocking {
        DiscoverNews.pictureSource = PictureSource { _, _, _ -> throw IllegalStateException("boom") }
        DiscoverNews.pictureNetwork = { _, _ -> true }
        DiscoverNews.setPictureMode(context, NewsPictureMode.ARTICLES)
        DiscoverNews.refresh(context, force = true, fetch = { listOf(story(1)) })
        assertEquals(1, DiscoverNews.state.value.stories.size)
        assertFalse(DiscoverNews.state.value.failed)
    }

    @Test fun `the wifi setting is remembered`() {
        DiscoverNews.setPicturesWifiOnly(context, false)
        DiscoverNews.load(context)
        assertFalse(DiscoverNews.state.value.picturesWifiOnly)
    }
}
