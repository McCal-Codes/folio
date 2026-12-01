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
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class NewsPicturesTest {
    private val context: Application = ApplicationProvider.getApplicationContext()
    private val jpeg: ByteArray = ByteArrayOutputStream().also {
        Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }.compress(Bitmap.CompressFormat.JPEG, 80, it)
    }.toByteArray()

    /** A story whose feed carries a picture, as BBC's and the Guardian's do. */
    private fun story(n: Int, outlet: String = "Outlet $n") =
        NewsStory("Headline $n", outlet, "https://news.example.com/rss/articles/CBMi$n?oc=5", 1_000L * n, "https://img.example.com/feed-$n.jpg")

    /** A story whose feed carries none, as Google News's never do. */
    private fun textStory(n: Int) = story(n).copy(imageUrl = null)

    @Before fun clean() {
        context.getSharedPreferences("folio_discover_news", 0).edit().clear().commit()
        NewsPictures.clear(context)
        DiscoverNews.fetcher = plainFetcher { emptyList() }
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

    @Test fun `a read past the cap fails, and one within it is read whole`() {
        val big = ByteArray(10_000) { 'a'.code.toByte() }
        try { NewsHttp.readCapped(chunked(big, 4_000), 5_000); throw AssertionError("should have failed") } catch (_: IOException) { }
        assertEquals(10_000, NewsHttp.readCapped(chunked(big, 4_000), 20_000).size)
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

    @Test fun `the small thumbnails the feeds carry are kept, and anything smaller than that is refused`() {
        fun picture(w: Int, h: Int) = ByteArrayOutputStream().also { Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
        assertNotNull("the Guardian's 140 by 112", shrinkPicture(picture(140, 112)))
        assertNotNull("the BBC's 240 by 134", shrinkPicture(picture(240, 134)))
        assertNull("an icon", shrinkPicture(picture(NEWS_PICTURE_MIN_SIDE - 1, 200)))
    }

    // ---- the lookup, the cache and the fallback ----

    private fun found(n: Int) = PictureOutcome.Found("https://img.example.com/$n.jpg", jpeg)

    private suspend fun fill(stories: List<NewsStory>, source: PictureSource, nowMs: Long = 10_000_000L, network: Boolean = true, hidden: List<String> = emptyList(),
        budgetMs: Long = 5_000L, mode: NewsPictureMode = NewsPictureMode.FEEDS) =
        NewsPictures.fill(context, stories, hidden, nowMs, mode, network, source, budgetMs)

    @Test fun `a found picture is kept on the phone and given to its story`() = runBlocking {
        val stories = listOf(story(1), story(2))
        val result = fill(stories, { story -> if (story.url.contains("CBMi1")) found(1) else PictureOutcome.None })
        assertEquals("https://img.example.com/1.jpg", result[0].imageUrl)
        assertEquals("the feed's own address is kept, but with no file the card draws nothing", "https://img.example.com/feed-2.jpg", result[1].imageUrl)
        assertTrue(NewsPictures.file(context, stories[0].url).exists())
        assertFalse(NewsPictures.file(context, stories[1].url).exists())
    }

    @Test fun `a story with a kept picture is not asked for again, one with none waits six hours, one that failed waits half an hour`() = runBlocking {
        val calls = AtomicInteger()
        val source = PictureSource { story -> calls.incrementAndGet(); if (story.url.contains("CBMi1")) found(1) else if (story.url.contains("CBMi2")) PictureOutcome.None else PictureOutcome.Error }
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
        val result = fill(listOf(story(1)), { _ -> calls.incrementAndGet(); found(1) }, network = false)
        assertEquals(0, calls.get())
        assertFalse("nothing was downloaded", NewsPictures.file(context, story(1).url).exists())
        assertEquals("https://img.example.com/feed-1.jpg", result[0].imageUrl)
    }

    @Test fun `only the first six visible stories are looked up, and never one from a hidden outlet`() = runBlocking {
        val asked = mutableListOf<String>()
        val stories = (1..10).map { story(it, outlet = if (it == 2) "Hidden Outlet" else "Outlet $it") }
        fill(stories, { story -> synchronized(asked) { asked += story.url }; PictureOutcome.None }, hidden = listOf("hidden outlet"))
        assertEquals(6, asked.size)
        assertFalse(asked.any { it.contains("CBMi2?") })
        assertTrue(asked.any { it.contains("CBMi7?") })
        assertFalse(asked.any { it.contains("CBMi8?") })
    }

    @Test fun `a lookup that outlasts the budget is given up on and the story stays text only`() = runBlocking {
        val result = fill(listOf(story(1)), { _ -> Thread.sleep(3_000); found(1) }, budgetMs = 200L)
        assertEquals("https://img.example.com/feed-1.jpg", result[0].imageUrl)
        assertFalse(NewsPictures.file(context, story(1).url).exists())
    }

    @Test fun `pictures of stories no saved section lists any more are dropped`() = runBlocking {
        val first = (1..6).map { story(it) }
        fill(first, { _ -> found(1) })
        assertEquals(6, NewsPictures.file(context, first[0].url).parentFile!!.listFiles()!!.size)
        val second = (11..16).map { story(it) }
        fill(second, { _ -> found(2) })
        assertFalse("a story that left the feed loses its picture", NewsPictures.file(context, first[0].url).exists())
        assertTrue(NewsPictures.file(context, second[0].url).exists())
    }

    // ---- the two modes ----

    @Test fun `text only fetches nothing and strips every picture address`() = runBlocking {
        val calls = AtomicInteger()
        val result = fill(listOf(story(1), textStory(2)), { _ -> calls.incrementAndGet(); found(1) }, mode = NewsPictureMode.TEXT_ONLY)
        assertEquals(0, calls.get())
        assertTrue(result.all { it.imageUrl == null })
        assertFalse(context.filesDir.resolve("discover_pictures").exists())
    }

    @Test fun `feed pictures looks up just the stories whose feed carries a picture`() = runBlocking {
        val asked = mutableListOf<String>()
        val result = fill(listOf(story(1), textStory(2)), { story ->
            synchronized(asked) { asked += story.url }
            found(1)
        }, mode = NewsPictureMode.FEEDS)
        assertEquals(1, asked.size)
        assertTrue(asked.single().contains("CBMi1"))
        assertEquals("https://img.example.com/1.jpg", result[0].imageUrl)
        assertNull("a story whose feed carries none stays text", result[1].imageUrl)
    }

    @Test fun `a feed that carries no pictures costs no picture request at all`() = runBlocking {
        val calls = AtomicInteger()
        val result = fill((1..6).map { textStory(it) }, { _ -> calls.incrementAndGet(); found(1) })
        assertEquals(0, calls.get())
        assertTrue(result.all { it.imageUrl == null })
    }

    @Test fun `a story keeps the picture address its feed named when the picture could not be fetched`() = runBlocking {
        val result = fill(listOf(story(1)), { _ -> PictureOutcome.None }, mode = NewsPictureMode.FEEDS)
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

    @Test fun `the Wi-Fi switch decides whether pictures may use mobile data`() {
        DiscoverNews.setPictureMode(context, NewsPictureMode.FEEDS)
        assertTrue(DiscoverNews.state.value.wifiOnly)
        DiscoverNews.setPicturesWifiOnly(context, false)
        assertFalse(DiscoverNews.state.value.wifiOnly)
    }

    @Test fun `in text only a refresh never asks anyone for a picture`() = runBlocking {
        val calls = AtomicInteger()
        DiscoverNews.pictureSource = PictureSource { _ -> calls.incrementAndGet(); found(1) }
        DiscoverNews.pictureNetwork = { _, _ -> true }
        DiscoverNews.refresh(context, force = true, fetch = { listOf(story(1), story(2)) })
        assertEquals(0, calls.get())
        assertTrue(DiscoverNews.state.value.stories.all { it.imageUrl == null })
        assertFalse(context.filesDir.resolve("discover_pictures").exists())
    }

    @Test fun `choosing a mode changes nothing until a refresh, and the refresh brings the pictures`() = runBlocking {
        val calls = AtomicInteger()
        DiscoverNews.pictureSource = PictureSource { _ -> calls.incrementAndGet(); found(1) }
        DiscoverNews.pictureNetwork = { _, _ -> true }
        DiscoverNews.setPictureMode(context, NewsPictureMode.FEEDS)
        assertEquals("choosing it fetches nothing by itself", 0, calls.get())
        DiscoverNews.refresh(context, force = true, fetch = { listOf(story(1)) })
        assertEquals(1, calls.get())
        assertEquals("https://img.example.com/1.jpg", DiscoverNews.state.value.stories.single().imageUrl)
        DiscoverNews.load(context)
        assertEquals("the mode and the picture address survive a restart", NewsPictureMode.FEEDS, DiscoverNews.state.value.pictureMode)
        assertEquals("https://img.example.com/1.jpg", DiscoverNews.state.value.stories.single().imageUrl)
    }

    @Test fun `going back to text only forgets every picture at once, on the card and on the phone`() = runBlocking {
        DiscoverNews.pictureSource = PictureSource { _ -> found(1) }
        DiscoverNews.pictureNetwork = { _, _ -> true }
        DiscoverNews.setPictureMode(context, NewsPictureMode.FEEDS)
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

    @Test fun `Feed pictures brings in the Photos style from the list, and text only takes it away`() {
        assertEquals(NewsStyle.LIST, DiscoverNews.state.value.style)
        DiscoverNews.setPictureMode(context, NewsPictureMode.FEEDS)
        assertEquals(NewsStyle.PHOTOS, DiscoverNews.state.value.style)
        DiscoverNews.setPictureMode(context, NewsPictureMode.TEXT_ONLY)
        assertEquals(NewsStyle.LIST, DiscoverNews.state.value.style)
    }

    @Test fun `a person who chose Headline keeps it when Feed pictures comes in`() {
        DiscoverNews.setStyle(context, NewsStyle.HEADLINE)
        DiscoverNews.setPictureMode(context, NewsPictureMode.FEEDS)
        assertEquals(NewsStyle.HEADLINE, DiscoverNews.state.value.style)
    }

    @Test fun `the menu offers Photos only with Feed pictures on`() {
        assertEquals(listOf(NewsStyle.LIST, NewsStyle.HEADLINE), newsMenuStyles(NewsPictureMode.TEXT_ONLY))
        assertEquals(listOf(NewsStyle.LIST, NewsStyle.HEADLINE, NewsStyle.PHOTOS), newsMenuStyles(NewsPictureMode.FEEDS))
    }

    @Test fun `a saved mode that is unknown reads as text only`() {
        assertEquals(NewsPictureMode.TEXT_ONLY, NewsPictureMode.fromKey(null))
        assertEquals(NewsPictureMode.TEXT_ONLY, NewsPictureMode.fromKey("garbage"))
        for (mode in NewsPictureMode.entries) assertEquals(mode, NewsPictureMode.fromKey(mode.key))
    }

    @Test fun `a failed picture lookup never fails the refresh, the stories still arrive`() = runBlocking {
        DiscoverNews.pictureSource = PictureSource { _ -> throw IllegalStateException("boom") }
        DiscoverNews.pictureNetwork = { _, _ -> true }
        DiscoverNews.setPictureMode(context, NewsPictureMode.FEEDS)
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
