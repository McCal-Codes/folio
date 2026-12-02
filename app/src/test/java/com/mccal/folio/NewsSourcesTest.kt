package com.mccal.folio

import android.app.Application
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
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class NewsSourcesTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val us = newsLocale("en", "US")

    private fun story(title: String, outlet: String = "O", image: String? = null) = NewsStory(title, outlet, "https://a.example/$title", 1L, image)

    @Before fun clean() {
        app.getSharedPreferences("folio_discover_news", 0).edit().clear().commit()
        NewsPictures.clear(app)
        DiscoverNews.fetcher = plainFetcher { emptyList() }
        DiscoverNews.pictureNetwork = { _, _ -> true }
        DiscoverNews.load(app)
    }

    @After fun reset() {
        DiscoverNews.fetcher = NewsFetcher::fetch
        DiscoverNews.pictureSource = NetworkPictureSource
        DiscoverNews.pictureNetwork = ::picturesNetworkOk
        NewsPictures.clear(app)
    }

    // ---- which feeds, and only those ----

    @Test fun `each source has its own feed addresses over https, and Google News keeps the old ones`() {
        assertEquals("https://news.google.com/rss?hl=en-US&gl=US&ceid=US:en", NewsSource.GOOGLE.feedUrl(NewsTopic.TOP, us))
        assertEquals("https://feeds.bbci.co.uk/news/rss.xml", NewsSource.BBC.feedUrl(NewsTopic.TOP, us))
        assertEquals("https://feeds.bbci.co.uk/news/science_and_environment/rss.xml", NewsSource.BBC.feedUrl(NewsTopic.SCIENCE, us))
        assertEquals("https://www.theguardian.com/international/rss", NewsSource.GUARDIAN.feedUrl(NewsTopic.TOP, us))
        assertEquals("https://www.theguardian.com/technology/rss", NewsSource.GUARDIAN.feedUrl(NewsTopic.TECHNOLOGY, us))
        for (source in NewsSource.entries) for (topic in NewsTopic.entries) {
            val url = source.feedUrl(topic, us) ?: continue
            assertTrue("$source $topic", url.startsWith("https://"))
            assertEquals("$url belongs to its source and is allowed", source, NewsSource.forFeedUrl(url))
            assertTrue(NewsFetcher.allowed(url))
        }
    }

    @Test fun `every source offers Top stories and only Google News offers the national section`() {
        for (source in NewsSource.entries) assertTrue(source.offers(NewsTopic.TOP))
        assertTrue(NewsSource.GOOGLE.offers(NewsTopic.NATION))
        assertFalse(NewsSource.BBC.offers(NewsTopic.NATION))
        assertFalse(NewsSource.GUARDIAN.offers(NewsTopic.NATION))
        assertNull(NewsSource.BBC.feedUrl(NewsTopic.NATION, us))
    }

    @Test fun `only the three known hosts over plain https are ever fetched as feeds`() {
        for (bad in listOf("http://feeds.bbci.co.uk/news/rss.xml", "https://feeds.bbci.co.uk.evil.example/news/rss.xml", "https://evil.example/feeds.bbci.co.uk",
            "https://www.theguardian.com@evil.example/rss", "https://www.theguardian.com:8443/rss", "https://theguardian.com/rss", "https://127.0.0.1/rss",
            "https://www.bbc.co.uk/news", "ftp://news.google.com/rss", "")) {
            assertFalse(bad, NewsFetcher.allowed(bad))
            assertNull(bad, NewsSource.forFeedUrl(bad))
        }
    }

    @Test fun `the source and the pictures it carries are what the menu says`() {
        assertFalse(NewsSource.GOOGLE.carriesPictures)
        assertTrue(NewsSource.BBC.carriesPictures)
        assertTrue(NewsSource.GUARDIAN.carriesPictures)
        assertEquals(NewsSource.GOOGLE, NewsSource.fromKey(null))
        assertEquals(NewsSource.GOOGLE, NewsSource.fromKey("garbage"))
        for (source in NewsSource.entries) assertEquals(source, NewsSource.fromKey(source.key))
    }

    // ---- reading a picture-carrying feed ----

    @Test fun `a BBC feed gives its thumbnail, its link and the outlet we credit`() {
        val xml = """<?xml version="1.0"?><rss xmlns:media="http://search.yahoo.com/mrss/"><channel>
            <item><title><![CDATA[Two churches damaged as envoy condemns 'disgusting acts']]></title><description>d</description>
            <link>https://www.bbc.co.uk/news/articles/cmn907005893o?at_medium=RSS&amp;at_campaign=rss</link><pubDate>Tue, 01 Dec 2026 13:46:27 GMT</pubDate>
            <media:thumbnail width="240" height="134" url="https://ichef.bbci.co.uk/ace/standard/240/cpsprodpb/7a97/live/a.png"/></item>
            <item><title>No picture here</title><link>https://www.bbc.co.uk/news/articles/x</link></item></channel></rss>"""
        val stories = NewsParser.parse(xml.byteInputStream(), NewsSource.BBC.outlet)
        assertEquals(2, stories.size)
        assertEquals("BBC News", stories[0].outlet)
        assertEquals("https://www.bbc.co.uk/news/articles/cmn907005893o?at_medium=RSS&at_campaign=rss", stories[0].url)
        assertEquals("https://ichef.bbci.co.uk/ace/standard/240/cpsprodpb/7a97/live/a.png", stories[0].imageUrl)
        assertNull(stories[1].imageUrl)
    }

    @Test fun `a Guardian feed gives its first media picture and keeps only https ones`() {
        val xml = """<?xml version="1.0"?><rss xmlns:media="http://search.yahoo.com/mrss/" xmlns:dc="http://purl.org/dc/elements/1.1/"><channel>
            <item><title>Story one</title><link>https://www.theguardian.com/world/2026/dec/01/one</link><dc:date>2026-12-01T10:00:00Z</dc:date>
            <media:content width="140" url="https://i.guim.co.uk/img/media/abc/master/6880.jpg?width=140&amp;quality=85&amp;s=1"/></item>
            <item><title>Story two</title><link>https://www.theguardian.com/world/2026/dec/01/two</link>
            <media:content width="140" url="http://i.guim.co.uk/img/two.jpg"/></item></channel></rss>"""
        val stories = NewsParser.parse(xml.byteInputStream(), NewsSource.GUARDIAN.outlet)
        assertEquals("https://i.guim.co.uk/img/media/abc/master/6880.jpg?width=140&quality=85&s=1", stories[0].imageUrl)
        assertEquals("The Guardian", stories[0].outlet)
        assertTrue(stories[0].publishedMs > 0)
        assertNull("a plain http picture is dropped", stories[1].imageUrl)
    }

    // ---- where each source keeps its stories ----

    @Test fun `Google News keeps the saved keys it always had and every other pair has its own`() {
        assertEquals("stories_top", newsStoriesKey(NewsSource.GOOGLE, NewsTopic.TOP))
        assertEquals("updated_world", newsUpdatedKey(NewsSource.GOOGLE, NewsTopic.WORLD))
        assertEquals("stories_bbc_top", newsStoriesKey(NewsSource.BBC, NewsTopic.TOP))
        val all = NewsSource.entries.flatMap { s -> NewsTopic.entries.flatMap { t -> listOf(newsStoriesKey(s, t), newsUpdatedKey(s, t), newsValidatorKey(s, t)) } }
        assertEquals(all.size, all.toSet().size)
    }

    @Test fun `choosing a source shows its own saved stories, remembers the choice, and falls back to Top for a section it lacks`() = runBlocking {
        DiscoverNews.setTopic(app, NewsTopic.NATION)
        DiscoverNews.refresh(app, force = true, nowMs = 1_000L) { listOf(story("google nation")) }
        DiscoverNews.setSource(app, NewsSource.BBC)
        assertEquals(NewsSource.BBC, DiscoverNews.state.value.source)
        assertEquals("BBC has no national section", NewsTopic.TOP, DiscoverNews.state.value.topic)
        assertTrue("nothing of Google's shows under BBC", DiscoverNews.state.value.stories.isEmpty())
        DiscoverNews.refresh(app, force = true, nowMs = 2_000L) { listOf(story("bbc top", "BBC News")) }
        DiscoverNews.load(app)
        assertEquals("the choice survives a restart", NewsSource.BBC, DiscoverNews.state.value.source)
        assertEquals(listOf("bbc top"), DiscoverNews.state.value.stories.map { it.title })
        DiscoverNews.setSource(app, NewsSource.GOOGLE)
        DiscoverNews.setTopic(app, NewsTopic.NATION)
        assertEquals("Google's own saved stories are untouched", listOf("google nation"), DiscoverNews.state.value.stories.map { it.title })
    }

    @Test fun `a refresh asks the chosen source's feed, credits its outlet, and nobody else`() = runBlocking {
        val asked = mutableListOf<FeedRequest>()
        DiscoverNews.fetcher = { request -> asked += request; FeedAnswer.Fresh(listOf(story("x"))) }
        DiscoverNews.setSource(app, NewsSource.GUARDIAN)
        DiscoverNews.setTopic(app, NewsTopic.SCIENCE)
        DiscoverNews.refresh(app, force = true, nowMs = 1_000L)
        assertEquals(1, asked.size)
        assertEquals("https://www.theguardian.com/science/rss", asked.single().url)
        assertEquals("The Guardian", asked.single().outlet)
        assertNull("nothing saved yet, so nothing to be unchanged from", asked.single().validator)
    }

    // ---- conditional requests ----

    private val tag = FeedValidator("\"abc\"", "Tue, 01 Dec 2026 10:00:00 GMT")

    @Test fun `a feed's validator is sent next time, and an unchanged answer keeps the stories and restamps them`() = runBlocking {
        val asked = mutableListOf<FeedRequest>()
        var answer: FeedAnswer = FeedAnswer.Fresh(listOf(story("one"), story("two")), tag)
        DiscoverNews.fetcher = { request -> asked += request; answer }
        DiscoverNews.setSource(app, NewsSource.GUARDIAN)
        DiscoverNews.refresh(app, force = true, nowMs = 1_000L)
        answer = FeedAnswer.Unchanged
        DiscoverNews.refresh(app, nowMs = 1_000L + NEWS_MAX_AGE_MS)
        assertEquals(tag, asked[1].validator)
        val now = DiscoverNews.state.value
        assertEquals(listOf("one", "two"), now.stories.map { it.title })
        assertEquals("restamped, so the next check is a full period away", 1_000L + NEWS_MAX_AGE_MS, now.updatedMs)
        assertFalse(now.failed || now.loading)
        DiscoverNews.refresh(app, force = true, nowMs = 1_000L + 2 * NEWS_MAX_AGE_MS)
        assertEquals("the validator survives an unchanged answer", tag, asked[2].validator)
        assertEquals(3, asked.size)
    }

    @Test fun `a fresh answer replaces the validator, and one without a validator drops it`() = runBlocking {
        val asked = mutableListOf<FeedRequest>()
        var answer: FeedAnswer = FeedAnswer.Fresh(listOf(story("one")), tag)
        DiscoverNews.fetcher = { request -> asked += request; answer }
        DiscoverNews.refresh(app, force = true, nowMs = 1_000L)
        val newer = FeedValidator("\"def\"", null)
        answer = FeedAnswer.Fresh(listOf(story("one"), story("three")), newer)
        DiscoverNews.refresh(app, force = true, nowMs = 2_000L)
        answer = FeedAnswer.Fresh(listOf(story("four")), null)
        DiscoverNews.refresh(app, force = true, nowMs = 3_000L)
        DiscoverNews.refresh(app, force = true, nowMs = 4_000L)
        assertEquals(listOf(null, tag, newer, null), asked.map { it.validator })
    }

    @Test fun `changing the pictures choice makes the next fetch ask for the whole feed`() = runBlocking {
        val asked = mutableListOf<FeedRequest>()
        DiscoverNews.fetcher = { request -> asked += request; FeedAnswer.Fresh(listOf(story("one")), tag) }
        DiscoverNews.refresh(app, force = true, nowMs = 1_000L)
        DiscoverNews.refresh(app, force = true, nowMs = 2_000L)
        assertEquals(tag, asked[1].validator)
        DiscoverNews.setPictureMode(app, NewsPictureMode.FEEDS)
        DiscoverNews.refresh(app, force = true, nowMs = 3_000L)
        assertNull("a saved answer may lack the picture addresses the new choice needs", asked[2].validator)
    }

    @Test fun `a validator is never sent when there is nothing saved to fall back on`() = runBlocking {
        val asked = mutableListOf<FeedRequest>()
        DiscoverNews.fetcher = { request -> asked += request; if (asked.size == 1) FeedAnswer.Fresh(listOf(story("one")), tag) else FeedAnswer.Fresh(emptyList(), tag) }
        DiscoverNews.refresh(app, force = true, nowMs = 1_000L)
        app.getSharedPreferences("folio_discover_news", 0).edit().remove("stories_top").commit()
        DiscoverNews.refresh(app, force = true, nowMs = 2_000L)
        assertNull(asked[1].validator)
    }

    @Test fun `validators are kept as text that is safe to send back`() {
        assertEquals(tag, decodeValidator(encodeValidator(tag)))
        assertEquals(FeedValidator("\"x\"", null), decodeValidator(encodeValidator(FeedValidator("\"x\"", null))))
        assertNull(decodeValidator("not json"))
        assertNull(decodeValidator(null))
        assertNull(decodeValidator("{}"))
        assertNull("a newline in a server's text is never sent back", cleanValidatorText("abc\r\nX-Evil: 1"))
        assertNull(cleanValidatorText("a".repeat(201)))
        assertNull(cleanValidatorText("   "))
        assertEquals("W/\"abc\"", cleanValidatorText(" W/\"abc\" "))
    }

    // ---- backing off ----

    private val busy = NewsHttpStatus(503, null)

    @Test fun `the wait after a refusal doubles up to six hours, and honors a longer Retry-After up to a day`() {
        assertEquals(20 * 60_000L, newsBackoffMs(1, null))
        assertEquals(40 * 60_000L, newsBackoffMs(2, null))
        assertEquals(80 * 60_000L, newsBackoffMs(3, null))
        assertEquals(6 * 3_600_000L, newsBackoffMs(10, null))
        assertEquals(2 * 3_600_000L, newsBackoffMs(1, 7_200))
        assertEquals("a short Retry-After never shortens our own wait", 20 * 60_000L, newsBackoffMs(1, 5))
        assertEquals(86_400_000L, newsBackoffMs(1, 10_000_000))
        assertEquals(20 * 60_000L, newsBackoffMs(0, -5))
    }

    @Test fun `only too many requests and server errors count as a refusal`() {
        for (code in listOf(429, 500, 502, 503, 504, 599)) assertTrue("$code", newsIsBackoffStatus(code))
        for (code in listOf(200, 304, 400, 403, 404, 418)) assertFalse("$code", newsIsBackoffStatus(code))
        assertEquals(7L, parseRetryAfter("7"))
        assertNull("a date is not read", parseRetryAfter("Wed, 21 Oct 2026 07:28:00 GMT"))
        assertNull(parseRetryAfter(null))
        assertNull(parseRetryAfter("-3"))
    }

    @Test fun `a saved wait is read back, and a moved clock does not lock a source out`() {
        assertEquals(5_000L to 2, decodeBackoff(encodeBackoff(5_000L, 2), 1_000L))
        assertEquals(0L to 0, decodeBackoff(null, 1_000L))
        assertEquals(0L to 0, decodeBackoff("junk", 1_000L))
        assertEquals("more than a day ahead can only be a clock that moved", 0L to 0, decodeBackoff(encodeBackoff(1_000L + 90_000_000L, 3), 1_000L))
    }

    @Test fun `after a 503 the source is not asked again until the wait is over, even by a forced refresh`() = runBlocking {
        var calls = 0
        DiscoverNews.fetcher = { calls++; throw busy }
        DiscoverNews.refresh(app, force = true, nowMs = 1_000L)
        assertEquals(1, calls)
        assertTrue(DiscoverNews.state.value.failed)
        DiscoverNews.refresh(app, force = true, nowMs = 1_000L + 10 * 60_000L)
        assertEquals("ten minutes later nobody is asked", 1, calls)
        assertTrue("the card says it failed rather than hanging", DiscoverNews.state.value.failed && !DiscoverNews.state.value.loading)
        DiscoverNews.refresh(app, force = true, nowMs = 1_000L + 20 * 60_000L)
        assertEquals("once the wait is over it is asked again", 2, calls)
        DiscoverNews.refresh(app, force = true, nowMs = 1_000L + 20 * 60_000L + 30 * 60_000L)
        assertEquals("the second refusal doubled the wait to forty minutes", 2, calls)
        DiscoverNews.refresh(app, force = true, nowMs = 1_000L + 20 * 60_000L + 40 * 60_000L)
        assertEquals(3, calls)
    }

    @Test fun `a 429 with Retry-After waits as long as the server asked`() = runBlocking {
        var calls = 0
        DiscoverNews.fetcher = { calls++; throw NewsHttpStatus(429, 7_200) }
        DiscoverNews.refresh(app, force = true, nowMs = 1_000L)
        DiscoverNews.refresh(app, force = true, nowMs = 1_000L + 119 * 60_000L)
        assertEquals(1, calls)
        DiscoverNews.refresh(app, force = true, nowMs = 1_000L + 121 * 60_000L)
        assertEquals(2, calls)
    }

    @Test fun `being offline or getting a 404 is not a refusal and does not start a wait`() = runBlocking {
        var calls = 0
        DiscoverNews.fetcher = { calls++; if (calls == 1) throw IOException("offline") else throw NewsHttpStatus(404, null) }
        DiscoverNews.refresh(app, force = true, nowMs = 1_000L)
        DiscoverNews.refresh(app, force = true, nowMs = 2_000L)
        DiscoverNews.refresh(app, force = true, nowMs = 3_000L)
        assertEquals(3, calls)
    }

    @Test fun `a good answer ends the wait and the count starts again`() = runBlocking {
        var calls = 0
        var fail = true
        DiscoverNews.fetcher = { calls++; if (fail) throw busy else FeedAnswer.Fresh(listOf(story("ok"))) }
        DiscoverNews.refresh(app, force = true, nowMs = 1_000L)
        fail = false
        DiscoverNews.refresh(app, force = true, nowMs = 1_000L + 20 * 60_000L)
        assertEquals(listOf("ok"), DiscoverNews.state.value.stories.map { it.title })
        fail = true
        DiscoverNews.refresh(app, force = true, nowMs = 100_000_000L)
        DiscoverNews.refresh(app, force = true, nowMs = 100_000_000L + 20 * 60_000L)
        assertEquals("the new first refusal waited twenty minutes, not forty", 4, calls)
    }

    @Test fun `a refusal from one source does not hold back another`() = runBlocking {
        var calls = 0
        DiscoverNews.fetcher = { request -> calls++; if (request.url.contains("bbci")) throw busy else FeedAnswer.Fresh(listOf(story("g"))) }
        DiscoverNews.setSource(app, NewsSource.BBC)
        DiscoverNews.refresh(app, force = true, nowMs = 1_000L)
        DiscoverNews.setSource(app, NewsSource.GOOGLE)
        DiscoverNews.refresh(app, force = true, nowMs = 2_000L)
        assertEquals(2, calls)
        assertEquals(listOf("g"), DiscoverNews.state.value.stories.map { it.title })
    }

    // ---- pictures with a source that carries them ----

    @Test fun `Feed pictures with a picture-carrying feed fetches only the pictures the feed names, and Text only fetches none`() = runBlocking {
        val asked = mutableListOf<String>()
        DiscoverNews.pictureSource = PictureSource { story -> synchronized(asked) { asked += story.imageUrl.orEmpty() }; PictureOutcome.None }
        DiscoverNews.fetcher = plainFetcher {
            listOf(story("a", image = "https://ichef.bbci.co.uk/a.jpg"), story("b"), story("c", image = "https://ichef.bbci.co.uk/c.jpg"))
        }
        DiscoverNews.setSource(app, NewsSource.BBC)
        DiscoverNews.refresh(app, force = true, nowMs = 1_000L)
        assertTrue("Text only asks for no picture", asked.isEmpty())
        assertTrue(DiscoverNews.state.value.stories.all { it.imageUrl == null })
        DiscoverNews.setPictureMode(app, NewsPictureMode.FEEDS)
        assertTrue("choosing it fetches nothing by itself", asked.isEmpty())
        DiscoverNews.refresh(app, force = true, nowMs = 2_000L)
        assertEquals(listOf("https://ichef.bbci.co.uk/a.jpg", "https://ichef.bbci.co.uk/c.jpg"), asked.sorted())
        assertNotNull(DiscoverNews.state.value.stories.first { it.title == "a" }.imageUrl)
    }
}
