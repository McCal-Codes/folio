package com.mccal.folio

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NewsFeedTest {
    private val googleFeed = """<?xml version="1.0" encoding="UTF-8"?>
        <rss version="2.0" xmlns:media="http://search.yahoo.com/mrss/"><channel><title>Technology - Latest - Google News</title>
        <item><title>Foldable sales climb for a third quarter &amp; keep rising - The Verge</title>
          <link>https://news.google.com/rss/articles/CBMi1?oc=5</link><pubDate>Tue, 24 Nov 2026 23:05:00 GMT</pubDate>
          <source url="https://www.theverge.com">The Verge</source></item>
        <item><title>No outlet here</title><link>https://news.google.com/rss/articles/CBMi2?oc=5</link></item>
        <item><title>Plain http link is skipped</title><link>http://example.com/a</link></item>
        <item><title></title><link>https://news.google.com/rss/articles/CBMi3</link></item>
        </channel></rss>"""

    @Test fun `google news items lose the outlet suffix and keep outlet, link and time`() {
        val stories = NewsParser.parse(googleFeed.byteInputStream())
        assertEquals(2, stories.size)
        val first = stories.first()
        assertEquals("Foldable sales climb for a third quarter & keep rising", first.title)
        assertEquals("The Verge", first.outlet)
        assertEquals("https://news.google.com/rss/articles/CBMi1?oc=5", first.url)
        assertEquals(1_795_561_500_000L, first.publishedMs)
        assertNull(first.imageUrl)
        assertEquals("a story with no outlet keeps its whole headline", "No outlet here", stories[1].title)
        assertEquals(0L, stories[1].publishedMs)
    }

    @Test fun `a publisher feed's picture is read from media, enclosure or atom`() {
        val rss = """<rss xmlns:media="x"><channel>
            <item><title>A</title><link>https://a.example/1</link><media:thumbnail url="https://a.example/1.jpg"/></item>
            <item><title>B</title><link>https://a.example/2</link><enclosure url="https://a.example/2.jpg" type="image/jpeg" length="1"/></item>
            <item><title>C</title><link>https://a.example/3</link><enclosure url="https://a.example/3.mp3" type="audio/mpeg" length="1"/></item>
            <item><title>D</title><link>https://a.example/4</link><media:content url="http://a.example/4.jpg"/></item>
            </channel></rss>"""
        val stories = NewsParser.parse(rss.byteInputStream(), defaultOutlet = "Example")
        assertEquals(listOf("https://a.example/1.jpg", "https://a.example/2.jpg", null, null), stories.map { it.imageUrl })
        assertTrue(stories.all { it.outlet == "Example" })
        val atom = """<feed><entry><title>E</title><link href="https://a.example/5"/><updated>2026-11-24T23:05:00Z</updated></entry></feed>"""
        val entry = NewsParser.parse(atom.byteInputStream()).single()
        assertEquals("https://a.example/5", entry.url)
        assertEquals(1_795_561_500_000L, entry.publishedMs)
    }

    @Test fun `an atom entry takes its article link, not its picture or itself`() {
        val atom = """<feed><entry><title>E</title>
            <link rel="enclosure" href="https://a.example/pic.jpg"/><link rel="alternate" href="https://a.example/article"/><link rel="self" href="https://a.example/self"/>
            </entry></feed>"""
        assertEquals("https://a.example/article", NewsParser.parse(atom.byteInputStream()).single().url)
    }

    @Test fun `a feed that breaks halfway keeps the stories before the break`() {
        val broken = """<rss><channel><item><title>Kept</title><link>https://a.example/1</link></item><item><title>Lost"""
        assertEquals(listOf("Kept"), NewsParser.parse(broken.byteInputStream()).map { it.title })
        assertTrue(NewsParser.parse("not xml at all".byteInputStream()).isEmpty())
    }

    @Test fun `no more than thirty stories are kept`() {
        val items = (1..50).joinToString("") { "<item><title>S$it</title><link>https://a.example/$it</link></item>" }
        assertEquals(NewsParser.MAX_STORIES, NewsParser.parse("<rss><channel>$items</channel></rss>".byteInputStream()).size)
    }

    @Test fun `the feed address follows the phone's language and region`() {
        assertEquals(NewsLocale("en-US", "US", "US:en"), newsLocale("", ""))
        assertEquals(NewsLocale("ko-KR", "KR", "KR:ko"), newsLocale("ko", "kr"))
        assertEquals("https://news.google.com/rss?hl=en-US&gl=US&ceid=US:en", newsFeedUrl(NewsTopic.TOP, newsLocale("en", "US")))
        assertEquals("https://news.google.com/rss/headlines/section/topic/TECHNOLOGY?hl=en-GB&gl=GB&ceid=GB:en",
            newsFeedUrl(NewsTopic.TECHNOLOGY, newsLocale("en", "GB")))
        assertEquals(NewsTopic.TOP, NewsTopic.fromKey("nonsense"))
        assertEquals(NewsTopic.SPORTS, NewsTopic.fromKey("sports"))
    }

    @Test fun `only google news over https may be fetched, and a big answer is refused`() {
        assertTrue(NewsFetcher.allowed("https://news.google.com/rss"))
        assertFalse(NewsFetcher.allowed("http://news.google.com/rss"))
        assertFalse(NewsFetcher.allowed("https://news.google.com.evil.example/rss"))
        assertFalse(NewsFetcher.allowed("https://example.com/rss"))
        assertEquals(3, NewsFetcher.readCapped(ByteArray(3).inputStream(), 3).size)
        runCatching { NewsFetcher.readCapped(ByteArray(4).inputStream(), 3) }.let { assertTrue(it.isFailure) }
    }

    @Test fun `stories are fetched again after twenty minutes, or when the clock moved back`() {
        assertTrue(newsIsStale(0, 1_000))
        assertFalse(newsIsStale(1_000, 1_000 + NEWS_MAX_AGE_MS - 1))
        assertTrue(newsIsStale(1_000, 1_000 + NEWS_MAX_AGE_MS))
        assertTrue(newsIsStale(5_000, 1_000))
    }

    @Test fun `saved stories come back as they went in, and damaged ones are dropped`() {
        val stories = listOf(NewsStory("A", "X", "https://a.example/1", 5L, "https://a.example/1.jpg"), NewsStory("B", "", "https://a.example/2", 0L))
        assertEquals(stories, decodeStories(encodeStories(stories)))
        assertTrue(decodeStories("{broken").isEmpty())
        assertTrue(decodeStories(null).isEmpty())
        assertTrue(decodeStories("""[{"t":"x","u":"http://a.example"},{"t":"","u":"https://a.example"}]""").isEmpty())
    }

    private val app get() = ApplicationProvider.getApplicationContext<Application>()
    private fun story(title: String) = NewsStory(title, "O", "https://a.example/$title", 1L)

    @Test fun `a fetch fills the card, saves the stories and stamps the time`() = runBlocking {
        DiscoverNews.setTopic(app, NewsTopic.HEALTH)
        var asked = ""
        DiscoverNews.refresh(app, nowMs = 5_000L) { url -> asked = url; listOf(story("one"), story("two")) }
        val now = DiscoverNews.state.value
        assertEquals(listOf("one", "two"), now.stories.map { it.title })
        assertEquals(5_000L, now.updatedMs)
        assertFalse(now.loading || now.failed)
        assertTrue(asked.contains("/topic/HEALTH?"))
        DiscoverNews.load(app)
        assertEquals("saved for the next launch", listOf("one", "two"), DiscoverNews.state.value.stories.map { it.title })
    }

    @Test fun `a failed fetch keeps the stories already shown and says it failed`() = runBlocking {
        DiscoverNews.setTopic(app, NewsTopic.BUSINESS)
        DiscoverNews.refresh(app, nowMs = 1_000L) { listOf(story("kept")) }
        DiscoverNews.refresh(app, nowMs = 1_000L + NEWS_MAX_AGE_MS) { throw java.io.IOException("offline") }
        val now = DiscoverNews.state.value
        assertEquals(listOf("kept"), now.stories.map { it.title })
        assertTrue(now.failed)
        assertFalse(now.loading)
    }

    @Test fun `a fetch that is cancelled leaves the card able to fetch again`() = runBlocking {
        DiscoverNews.setTopic(app, NewsTopic.ENTERTAINMENT)
        val started = kotlinx.coroutines.CompletableDeferred<Unit>()
        val job = kotlinx.coroutines.GlobalScope.launch {
            DiscoverNews.refresh(app, nowMs = 1_000L) { started.complete(Unit); Thread.sleep(300); emptyList() }
        }
        started.await()
        assertTrue(DiscoverNews.state.value.loading)
        job.cancelAndJoin()
        assertFalse("loading must not stay stuck", DiscoverNews.state.value.loading)
        DiscoverNews.refresh(app, nowMs = 2_000L) { listOf(story("again")) }
        assertEquals(listOf("again"), DiscoverNews.state.value.stories.map { it.title })
    }

    @Test fun `a section picked mid-fetch is not overwritten by the earlier answer`() = runBlocking {
        DiscoverNews.setTopic(app, NewsTopic.WORLD)
        DiscoverNews.refresh(app, nowMs = 1_000L) { DiscoverNews.setTopic(app, NewsTopic.SPORTS); listOf(story("world story")) }
        assertEquals(NewsTopic.SPORTS, DiscoverNews.state.value.topic)
        assertTrue(DiscoverNews.state.value.stories.isEmpty())
        DiscoverNews.setTopic(app, NewsTopic.WORLD)
        assertEquals("the answer was saved under its own section", listOf("world story"), DiscoverNews.state.value.stories.map { it.title })
    }

    @Test fun `the section and its stories are remembered on the phone`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        DiscoverNews.setTopic(app, NewsTopic.SCIENCE)
        assertEquals(NewsTopic.SCIENCE, DiscoverNews.state.value.topic)
        assertTrue(DiscoverNews.state.value.stories.isEmpty())
        // Fresh stories are not fetched again: a refresh right after is a no-op that cannot fail.
        app.getSharedPreferences("folio_discover_news", 0).edit().putString("stories_science", encodeStories(listOf(NewsStory("S", "O", "https://a.example/s", 1L))))
            .putLong("updated_science", System.currentTimeMillis()).apply()
        DiscoverNews.load(app)
        runBlocking { DiscoverNews.refresh(app) }
        assertEquals(listOf("S"), DiscoverNews.state.value.stories.map { it.title })
        assertFalse(DiscoverNews.state.value.loading)
        assertFalse(DiscoverNews.state.value.failed)
    }
}
