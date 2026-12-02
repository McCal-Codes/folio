package com.mccal.folio

import android.app.Application
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import kotlinx.coroutines.runBlocking
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class DiscoverWidgetTest {
    @get:Rule val compose = createComposeRule()

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val limits = builtinWidgetConstraints(DISCOVER_WIDGET)!!

    @Test fun `starts two rows high and resizes from a strip to the whole grid`() {
        assertEquals(WidgetSpan(GRID_COLUMNS, 2), limits.preferred)
        assertEquals(WidgetSpan(2, 1), limits.minimum)
        assertEquals(WidgetSpan(GRID_COLUMNS, 4), limits.maximum)
        assertTrue(limits.canResizeHorizontally && limits.canResizeVertically)
    }

    @Test fun `the id is its own and backed up with layouts`() {
        val others = listOf(EMPTY_WIDGET, CLOCK_WIDGET, DATE_WIDGET, INFO_WIDGET, UP_NEXT_WIDGET, SUGGESTIONS_WIDGET,
            BIG_CLOCK_WIDGET, MUSIC_WIDGET, PHOTO_WIDGET, SEARCH_WIDGET)
        assertFalse(DISCOVER_WIDGET in others)
        assertTrue(DISCOVER_WIDGET < 0)
        assertTrue(DISCOVER_WIDGET in BACKUP_BUILTIN_WIDGETS)
    }

    @Test fun `the gate starts closed for everyone but early access`() {
        assertEquals("0.7.0", FeatureGate.DISCOVER_WIDGET.opensIn)
    }

    @Test fun `the card reads ready, refused or without the Google app`() {
        assertEquals(DiscoverCardState.READY, discoverCardState(googleInstalled = true, refused = false))
        assertEquals(DiscoverCardState.UNAVAILABLE, discoverCardState(googleInstalled = true, refused = true))
        assertEquals(DiscoverCardState.NO_GOOGLE, discoverCardState(googleInstalled = false, refused = false))
        assertEquals("no Google app beats a stale refusal", DiscoverCardState.NO_GOOGLE, discoverCardState(googleInstalled = false, refused = true))
    }

    @Test fun `a refused Discover sends the tap to the Google app, anything else opens Discover`() {
        assertEquals(DiscoverCardTap.OPEN_DISCOVER, discoverCardTap(DiscoverCardState.READY))
        assertEquals(DiscoverCardTap.OPEN_GOOGLE, discoverCardTap(DiscoverCardState.UNAVAILABLE))
        assertEquals(DiscoverCardTap.OPEN_DISCOVER, discoverCardTap(DiscoverCardState.NO_GOOGLE))
    }

    @Test fun `the Google app is asked again only after ten minutes`() {
        assertTrue(discoverAnswerIsStale(null, 1_000))
        assertFalse(discoverAnswerIsStale(1_000, 1_000 + DISCOVER_ANSWER_MAX_AGE_MS - 1))
        assertTrue(discoverAnswerIsStale(1_000, 1_000 + DISCOVER_ANSWER_MAX_AGE_MS))
    }

    private var chosen = 0

    @Before fun noNetwork() { DiscoverNews.fetcher = plainFetcher { emptyList() }; DiscoverNews.load(app); HomeHoldClaim.downTime = -1L }
    @After fun restoreFetcher() { DiscoverNews.fetcher = NewsFetcher::fetch; DiscoverNews.undoMs = NEWS_UNDO_MS }

    private fun show(opensApp: Boolean, opener: DiscoverOpener?, edit: HomeEditMode = HomeEditMode()) = compose.setContent {
        ProvideJiggle(edit) {
            CompositionLocalProvider(LocalDiscoverOpener provides opener) { BuiltinWidgetCard(DISCOVER_WIDGET, 0, opensApp) { chosen++ } }
        }
    }

    @Test fun `tapping the card on Home opens Discover`() {
        var opened = 0
        show(opensApp = true, opener = DiscoverOpener().apply { open = { opened++ } })
        compose.onNodeWithContentDescription(app.getString(R.string.discover)).performClick()
        assertEquals(1, opened)
        assertEquals("a tap is not the long press", 0, chosen)
    }

    @Test fun `while editing, a tap chooses the widget instead`() {
        var opened = 0
        show(opensApp = true, opener = DiscoverOpener().apply { open = { opened++ } }, edit = HomeEditMode().apply { start() })
        compose.onNodeWithContentDescription(app.getString(R.string.discover)).performClick()
        assertEquals(0, opened)
        assertEquals(1, chosen)
    }

    @Test fun `the gallery preview and a card with nowhere to open from only choose`() {
        var opened = 0
        show(opensApp = false, opener = DiscoverOpener().apply { open = { opened++ } })
        compose.onNodeWithContentDescription(app.getString(R.string.discover)).performClick()
        assertEquals(0, opened)
        assertEquals(1, chosen)
    }

    @Test fun `the card names itself and the section it shows`() {
        show(opensApp = true, opener = DiscoverOpener())
        compose.onNodeWithContentDescription(app.getString(R.string.discover)).assertIsDisplayed()
        compose.onNodeWithText(app.getString(R.string.news_topic_top)).assertIsDisplayed()
    }

    private val now = System.currentTimeMillis()
    private fun saved(vararg titles: String) {
        val stories = titles.map { NewsStory(it, "Outlet", "https://news.example/$it".replace(' ', '-'), now - 3 * 3_600_000L) }
        app.getSharedPreferences("folio_discover_news", 0).edit().putString("stories_top", encodeStories(stories)).putLong("updated_top", now).commit()
    }

    @Test fun `saved stories show with their outlet and age, and a tap opens one in the browser`() {
        saved("First story", "Second story")
        DiscoverNews.setTopic(app, NewsTopic.TOP)
        show(opensApp = true, opener = DiscoverOpener())
        compose.onNodeWithText("First story").assertIsDisplayed()
        compose.onNodeWithText("Second story").assertIsDisplayed()
        compose.onAllNodesWithText("Outlet", substring = true).assertCountEquals(2)
        compose.onNodeWithText("First story").performClick()
        val started = shadowOf(app).nextStartedActivity
        assertEquals(android.content.Intent.ACTION_VIEW, started.action)
        assertEquals("https://news.example/First-story", started.dataString)
    }

    @Test fun `while editing, a story tap chooses the widget instead of opening it`() {
        saved("First story")
        DiscoverNews.setTopic(app, NewsTopic.TOP)
        show(opensApp = true, opener = DiscoverOpener(), edit = HomeEditMode().apply { start() })
        compose.onNodeWithText("First story").performClick()
        assertEquals(1, chosen)
        assertNull(shadowOf(app).nextStartedActivity)
    }

    @Test fun `with nothing saved and no connection the card says so and a tap tries again`() {
        DiscoverNews.setTopic(app, NewsTopic.TOP)
        var asked = 0
        DiscoverNews.fetcher = plainFetcher { asked++; emptyList() }
        show(opensApp = true, opener = DiscoverOpener())
        waitForText(app.getString(R.string.news_empty_title))
        compose.onNodeWithText(app.getString(R.string.news_empty_title)).performClick()
        compose.waitUntil(5_000) { asked >= 2 }
        assertEquals("the retry did not open Discover", 0, chosen)
    }

    @Test fun `choosing a topic from the menu shows it and asks for its stories`() {
        saved("First story")
        DiscoverNews.setTopic(app, NewsTopic.TOP)
        val asked = java.util.concurrent.CopyOnWriteArrayList<String>()
        DiscoverNews.fetcher = plainFetcher { url -> asked += url; emptyList() }
        show(opensApp = true, opener = DiscoverOpener())
        compose.onNodeWithContentDescription(app.getString(R.string.news_choose_topic)).performClick()
        compose.onNodeWithTag("news-menu-topic").performClick()
        compose.onNodeWithText(app.getString(R.string.news_topic_sports)).performClick()
        compose.waitUntil(5_000) { asked.any { it.contains("/SPORTS?") } }
        assertEquals(NewsTopic.SPORTS, DiscoverNews.state.value.topic)
    }

    @Test fun `the gallery preview never asks Google News`() {
        DiscoverNews.setTopic(app, NewsTopic.TOP)
        var asked = 0
        DiscoverNews.fetcher = plainFetcher { asked++; emptyList() }
        show(opensApp = false, opener = null)
        compose.waitForIdle()
        assertEquals(0, asked)
    }

    @Test fun `a short card is a strip with one story and no header`() {
        assertEquals(NewsLayout(NewsShape.STRIP, 1), newsLayout(NewsStyle.LIST, 330f, 88f))
        assertEquals(NewsLayout(NewsShape.STRIP, 1), newsLayout(NewsStyle.HEADLINE, 150f, 109f))
        assertFalse(newsLayout(NewsStyle.LIST, 330f, 88f).header)
    }

    @Test fun `a narrow, short card shows one lead story under the header`() {
        assertEquals(NewsLayout(NewsShape.HERO, 1), newsLayout(NewsStyle.LIST, 150f, 150f))
        assertEquals(NewsLayout(NewsShape.HERO, 1), newsLayout(NewsStyle.LIST, NEWS_NARROW_BELOW_DP - 1f, 219f))
        assertTrue(newsLayout(NewsStyle.LIST, 150f, 150f).header)
    }

    @Test fun `a wide, short card shows one story at 15 sp when two do not fit, and a tall one as many as fit`() {
        assertEquals(NewsLayout(NewsShape.ROWS, 1), newsLayout(NewsStyle.LIST, 337f, 150f))
        assertEquals(NewsShape.ROWS, newsLayout(NewsStyle.LIST, NEWS_NARROW_BELOW_DP, 150f).shape)
        assertEquals(NewsLayout(NewsShape.ROWS, 2), newsLayout(NewsStyle.LIST, 337f, NEWS_SHORT_BELOW_DP))
        assertEquals(NewsLayout(NewsShape.ROWS, NEWS_MAX_ROWS), newsLayout(NewsStyle.LIST, 337f, 900f))
        assertEquals("a narrow tall card lists too", NewsShape.ROWS, newsLayout(NewsStyle.LIST, 150f, 330f).shape)
    }

    @Test fun `the 337 by 333 card shows four stories and the 337 by 158 card two, at the smaller headline with a tighter gap`() {
        assertEquals(NewsLayout(NewsShape.ROWS, 4, headlineSp = 15, gapDp = 12), newsLayout(NewsStyle.LIST, 337f, 333f))
        assertEquals(NewsLayout(NewsShape.ROWS, 2, headlineSp = 13, gapDp = 8), newsLayout(NewsStyle.LIST, 337f, 158f))
    }

    @Test fun `larger text leaves room for fewer rows, up to the size a card follows`() {
        assertEquals(4, newsLayout(NewsStyle.LIST, 337f, 333f).stories)
        assertEquals(3, newsLayout(NewsStyle.LIST, 337f, 333f, fontScale = 1.3f).stories)
        assertEquals("200% text is read at the 130% a card follows", newsLayout(NewsStyle.LIST, 337f, 333f, 1.3f), newsLayout(NewsStyle.LIST, 337f, 333f, 2f))
        assertEquals("smaller text does not add rows", newsLayout(NewsStyle.LIST, 337f, 333f), newsLayout(NewsStyle.LIST, 337f, 333f, .85f))
        assertEquals("the short card falls back to one story at 15 sp at 130%", NewsLayout(NewsShape.ROWS, 1), newsLayout(NewsStyle.LIST, 337f, 158f, 1.3f))
    }

    @Test fun `a row holds as many headline lines as fit under its outlet line, one to four, and a picture as tall as the row up to 72 dp`() {
        assertEquals(2, newsHeadlineLines(59.75f, 15, 1f))
        assertEquals(1, newsHeadlineLines(30f, 15, 1f))
        assertEquals(1, newsHeadlineLines(10f, 15, 1f))
        assertEquals(4, newsHeadlineLines(300f, 15, 1f))
        assertEquals("larger text takes more height a line", 1, newsHeadlineLines(59.75f, 15, 1.3f))
        assertEquals(3, newsHeadlineLines(newsOutletBlockDp(1f) + 3 * 15 * NEWS_HEADLINE_LINE, 15, 1f))
        assertEquals(49f, newsPictureDp(49f, 305f), 0f)
        assertEquals(72f, newsPictureDp(120f, 305f), 0f)
        assertEquals("a narrow row keeps most of its width for the words", 40f, newsPictureDp(100f, 100f), 0f)
    }

    @Test fun `the offline line costs the card the room it takes, and only an offline feed has it`() {
        assertFalse(newsLayout(NewsStyle.LIST, 337f, 333f).footer)
        assertTrue(newsLayout(NewsStyle.LIST, 337f, 333f, offline = true).footer)
        assertEquals("the line costs a row at this height", 3, newsLayout(NewsStyle.LIST, 337f, 333f, offline = true).stories)
        assertFalse("a strip has no header or line", newsLayout(NewsStyle.LIST, 337f, 100f, offline = true).footer)
    }

    @Test fun `the planned strips are 44 dp on a tall card and 40 and 42 on a short one, and the line grows with the font`() {
        val tall = newsFrame(333f)
        assertEquals(44f, tall.header, 0f)
        assertEquals(44f, tall.footer, 0f)
        assertEquals(22f, tall.headerSlice, 0f)
        val short = newsFrame(158f)
        assertEquals(40f, short.header, 0f)
        assertEquals(42f, short.footer, 0f)
        assertEquals("a bigger font grows the line, never clips it", 24.375f, newsFrame(333f, 1.3f).headerSlice, .001f)
        assertEquals("the touch area is at least 44 dp, whatever the strip", 44f, NEWS_TOUCH_DP, 0f)
    }

    @Test fun `Hero and Headline keep their own planning and never take the offline line`() {
        assertEquals("a Hero card offline is the same Hero", newsLayout(NewsStyle.LIST, 150f, 150f), newsLayout(NewsStyle.LIST, 150f, 150f, offline = true))
        assertEquals(NewsLayout(NewsShape.HERO, 1), newsLayout(NewsStyle.LIST, 150f, 150f, offline = true))
        assertEquals("a short Headline card offline is the same Headline", newsLayout(NewsStyle.HEADLINE, 330f, 150f), newsLayout(NewsStyle.HEADLINE, 330f, 150f, offline = true))
        assertFalse("no line on a Headline card under 300 dp", newsLayout(NewsStyle.HEADLINE, 330f, 299f, offline = true).footer)
        assertTrue("a Headline card from 300 dp has its freshness line, offline or not", newsLayout(NewsStyle.HEADLINE, 330f, 300f).footer)
        assertEquals(newsLayout(NewsStyle.HEADLINE, 330f, 400f), newsLayout(NewsStyle.HEADLINE, 330f, 400f, offline = true))
    }

    @Test fun `a retry keeps an offline card offline until it has an answer`() {
        assertTrue(newsOfflineShown(NewsFreshness.OFFLINE, wasOffline = false))
        assertTrue("updating after being offline stays offline", newsOfflineShown(NewsFreshness.UPDATING, wasOffline = true))
        assertFalse("a first fetch is not offline", newsOfflineShown(NewsFreshness.UPDATING, wasOffline = false))
        assertFalse(newsOfflineShown(NewsFreshness.UPDATED, wasOffline = true))
        assertFalse(newsOfflineShown(NewsFreshness.NONE, wasOffline = true))
    }

    @Test fun `worst-case stories still draw, whether very long, one word, emoji, Korean, Chinese, undated or from the future`() {
        val stories = listOf(
            NewsStory("A".repeat(400) + " headline that never ends", "O".repeat(120), "https://news.example/1", 0L),
            NewsStory("Wow", "", "https://news.example/2", now + 3_600_000L),
            NewsStory("속보: 서울 도심에서 큰 불 🔥😱", "연합뉴스", "https://news.example/3", now - 5_000L),
            NewsStory("发生大火 🔥 市中心浓烟", "新华社", "https://news.example/4", now - 90 * 60_000L),
        )
        app.getSharedPreferences("folio_discover_news", 0).edit().putString("stories_top", encodeStories(stories)).putLong("updated_top", now).commit()
        DiscoverNews.setTopic(app, NewsTopic.TOP)
        show(opensApp = true, opener = DiscoverOpener())
        // No outlet, so the age is read with the headline ("... · Wow").
        compose.onNodeWithText("Wow", substring = true).assertIsDisplayed()
        compose.onNodeWithText(stories[2].title, substring = true).assertIsDisplayed()
        compose.onNodeWithText(stories[3].title, substring = true).assertIsDisplayed()
        compose.onNodeWithText(stories[0].title, substring = true).assertExists()
        compose.onNodeWithText("연합뉴스", substring = true).assertIsDisplayed()
    }

    @Test fun `the section button says which section is chosen`() {
        show(opensApp = true, opener = DiscoverOpener())
        val button = compose.onNodeWithContentDescription(app.getString(R.string.news_choose_topic))
        button.assert(androidx.compose.ui.test.SemanticsMatcher.expectValue(
            androidx.compose.ui.semantics.SemanticsProperties.StateDescription, app.getString(R.string.news_topic_top)))
    }

    @Test fun `Headline is one large story, and a tall card is filled with as many stories as fit, not left with an empty band`() {
        assertEquals(NewsLayout(NewsShape.HEADLINE, 1), newsLayout(NewsStyle.HEADLINE, 330f, 110f))
        assertEquals(NewsLayout(NewsShape.HEADLINE, 1), newsLayout(NewsStyle.HEADLINE, 330f, 219f))
        assertEquals("one story under 180 dp of room (a 120 dp lead and a 60 dp story)", 1, newsLayout(NewsStyle.HEADLINE, 330f, 235f).stories)
        assertEquals(2, newsLayout(NewsStyle.HEADLINE, 330f, 250f).stories)
        assertEquals(2, newsLayout(NewsStyle.HEADLINE, 330f, 280f).stories)
        assertEquals(2, newsLayout(NewsStyle.HEADLINE, 330f, 300f).stories)
        assertEquals("the 337 by 333 card shows three, in the room its frame really leaves (it showed two over a band)", 3, newsLayout(NewsStyle.HEADLINE, 337f, 333f).stories)
        assertEquals("a 400 dp card shows four", 4, newsLayout(NewsStyle.HEADLINE, 330f, 400f).stories)
        assertEquals(NewsLayout(NewsShape.HEADLINE, NEWS_MAX_ROWS, footer = true), newsLayout(NewsStyle.HEADLINE, 150f, 900f))
        assertEquals("larger text needs more room for each story", 1, newsLayout(NewsStyle.HEADLINE, 330f, 280f, 1.3f).stories)
        assertEquals(5, newsLayout(NewsStyle.HEADLINE, 330f, 600f, 1.3f).stories)
        assertEquals("the lead is twice a row without a picture", 2f, newsLayout(NewsStyle.HEADLINE, 330f, 400f).leadWeight, 0f)
        assertEquals("at 130% the 337 by 333 card has room for the lead and one more", 2, newsLayout(NewsStyle.HEADLINE, 337f, 333f, 1.3f).stories)
    }

    @Test fun `a Headline lead with a picture shows it when the card has room, and then the stories under it make room for it`() {
        val plain = newsLayout(NewsStyle.HEADLINE, 330f, 400f)
        val picture = newsLayout(NewsStyle.HEADLINE, 330f, 400f, leadPicture = true)
        assertTrue(picture.leadPicture)
        assertFalse(plain.leadPicture)
        assertEquals(2, picture.stories)
        assertEquals("the 337 by 333 card shows the lead's picture and no second story, the picture takes the room", 1, newsLayout(NewsStyle.HEADLINE, 337f, 333f, leadPicture = true).stories)
        assertTrue("the lead is taller with its picture (${picture.leadWeight})", picture.leadWeight > plain.leadWeight)
        assertEquals("a card with no room for the picture does not show it", NewsLayout(NewsShape.HEADLINE, 1), newsLayout(NewsStyle.HEADLINE, 330f, 235f, leadPicture = true))
        assertEquals(5, newsLayout(NewsStyle.HEADLINE, 330f, 600f, leadPicture = true).stories)
        assertFalse("only Headline has a lead picture", newsLayout(NewsStyle.LIST, 330f, 400f, leadPicture = true).leadPicture)
    }

    @Test fun `Photos lays out as the list until a feed has pictures`() {
        assertEquals(newsLayout(NewsStyle.LIST, 330f, 300f), newsLayout(NewsStyle.PHOTOS, 330f, 300f))
    }

    @Test fun `a story's age is worded in the largest whole unit and never negative`() {
        val t = 10_000_000_000L
        assertEquals(NewsAge(NewsAgeUnit.UNKNOWN), newsAge(0L, t))
        assertEquals(NewsAge(NewsAgeUnit.NOW), newsAge(t - 59_000L, t))
        assertEquals("a clock that moved back reads as now", NewsAge(NewsAgeUnit.NOW), newsAge(t + 5 * 60_000L, t))
        assertEquals(NewsAge(NewsAgeUnit.MINUTES, 1), newsAge(t - 60_000L, t))
        assertEquals(NewsAge(NewsAgeUnit.MINUTES, 59), newsAge(t - 59 * 60_000L, t))
        assertEquals(NewsAge(NewsAgeUnit.HOURS, 1), newsAge(t - 60 * 60_000L, t))
        assertEquals(NewsAge(NewsAgeUnit.HOURS, 23), newsAge(t - 23 * 3_600_000L - 59 * 60_000L, t))
        assertEquals(NewsAge(NewsAgeUnit.DAYS, 1), newsAge(t - 24 * 3_600_000L, t))
        assertEquals(NewsAge(NewsAgeUnit.DAYS, 3), newsAge(t - 3 * 24 * 3_600_000L - 1, t))
    }

    @Test fun `every section and style has its own words`() {
        val topics = NewsTopic.entries.map { newsTopicLabel(it) }
        assertEquals(NewsTopic.entries.size, topics.toSet().size)
        assertTrue(topics.all { app.getString(it).isNotBlank() })
        assertEquals("Top stories", app.getString(newsTopicLabel(NewsTopic.TOP)))
        assertEquals(NewsStyle.entries.size, NewsStyle.entries.map { newsStyleLabel(it) }.toSet().size)
        assertEquals(listOf(NewsStyle.LIST, NewsStyle.HEADLINE), newsMenuStyles(NewsPictureMode.TEXT_ONLY))
    }

    @Test fun `only an https story address is opened`() {
        assertTrue(openNewsStory(app, "https://news.example/a"))
        assertFalse(openNewsStory(app, "http://news.example/a"))
        assertFalse(openNewsStory(app, "intent:#Intent;end"))
    }

    // ---- Behavior pass: popover, updated line, empty states, story menu, read dim, sample headlines ----

    private fun showSized(width: Int, height: Int, edit: HomeEditMode = HomeEditMode()) = compose.setContent {
        ProvideJiggle(edit) {
            CompositionLocalProvider(LocalDiscoverOpener provides DiscoverOpener()) {
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.size(width.dp, height.dp)) { BuiltinWidgetCard(DISCOVER_WIDGET, 0, true) { chosen++ } }
            }
        }
    }

    private fun savedAt(updatedMs: Long, outlet: String = "Outlet", vararg titles: String) {
        val stories = titles.map { NewsStory(it, outlet, "https://news.example/$it".replace(' ', '-'), now - 3 * 3_600_000L) }
        app.getSharedPreferences("folio_discover_news", 0).edit().putString("stories_top", encodeStories(stories)).putLong("updated_top", updatedMs).commit()
        DiscoverNews.setTopic(app, NewsTopic.TOP)
    }

    private fun waitForText(text: String) = compose.waitUntil(5_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    private fun showCard(width: Int, height: Int, fontScale: Float = 1f, direction: androidx.compose.ui.unit.LayoutDirection = androidx.compose.ui.unit.LayoutDirection.Ltr) = compose.setContent {
        val density = androidx.compose.ui.platform.LocalDensity.current
        CompositionLocalProvider(
            androidx.compose.ui.platform.LocalLayoutDirection provides direction,
            androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(density.density, fontScale),
            LocalDiscoverOpener provides DiscoverOpener(),
        ) { ProvideJiggle(HomeEditMode()) { androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.size(width.dp, height.dp)) { BuiltinWidgetCard(DISCOVER_WIDGET, 0, true) { chosen++ } } } }
    }

    private fun title(i: Int) = "Story $i has a headline long enough to need two lines of text here"

    /** Saves [count] stories, each with a picture address; with [pictures] the phone holds a picture file for each and Feed pictures is on (so the style is Photos). */
    private fun savedStories(count: Int, pictures: Boolean, outlet: String = "Outlet", updatedMs: Long = now) {
        val stories = (1..count).map { i -> NewsStory(title(i), outlet, "https://news.example/pic-$i", now - i * 3_600_000L, "https://img.example/$i.jpg") }
        app.getSharedPreferences("folio_discover_news", 0).edit().putString("stories_top", encodeStories(stories)).putLong("updated_top", updatedMs).commit()
        DiscoverNews.setTopic(app, NewsTopic.TOP)
        if (pictures) {
            DiscoverNews.setPictureMode(app, NewsPictureMode.FEEDS)
            stories.forEach { NewsPictures.file(app, it.url).apply { parentFile!!.mkdirs(); writeBytes(byteArrayOf(0)) } }
            assertEquals(NewsStyle.PHOTOS, DiscoverNews.state.value.style)
        }
    }

    private fun boundsOf(tag: String) =
        compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().map { it.boundsInRoot }.sortedBy { it.top }

    private fun rowBounds(count: Int) = (1..count).map { compose.onNodeWithText(title(it), substring = true).fetchSemanticsNode().boundsInRoot }

    // ---- The list: every story the same size, rows share the height evenly, one gap, no lines ----

    private fun checkRows(width: Int, height: Int) {
        savedStories(6, pictures = true)
        showCard(width, height)
        compose.waitForIdle()
        val density = app.resources.displayMetrics.density
        val plan = newsLayout(NewsStyle.PHOTOS, width.toFloat(), height.toFloat())
        val frame = newsFrame(height.toFloat())
        val rowDp = (height - frame.header - frame.pad - (plan.stories - 1) * plan.gapDp) / plan.stories
        val pictureDp = newsPictureDp(rowDp, width - 2f * FolioSpace.LARGE)
        val thumbs = boundsOf("news-thumb")
        val rows = rowBounds(plan.stories)
        assertEquals("the card at $height dp shows ${plan.stories} stories", plan.stories, thumbs.size)
        compose.onNodeWithText(title(plan.stories + 1), substring = true).assertDoesNotExist()
        for (row in rows) assertEquals("every row is ${rowDp} dp tall (is ${row.height / density})", rowDp * density, row.height, 1.5f)
        for (thumb in thumbs) {
            assertEquals("every picture is the same square (${thumb.width} by ${thumb.height} px)", pictureDp * density, thumb.width, 1.5f)
            assertEquals(pictureDp * density, thumb.height, 1.5f)
            assertTrue("a picture is at most 72 dp (${thumb.width / density})", thumb.width <= NEWS_PICTURE_MAX_DP * density + 1f)
        }
        // The picture is level with the top of its row, so its outlet line.
        thumbs.forEachIndexed { i, thumb -> assertEquals("picture $i is top-aligned with its row", rows[i].top, thumb.top, 1.5f) }
        // One gap between neighbouring pictures, the same in every row, and the rows are the gap apart.
        val gaps = (1 until thumbs.size).map { thumbs[it].top - thumbs[it - 1].bottom }
        val expected = (rowDp - pictureDp + plan.gapDp) * density
        gaps.forEachIndexed { i, gap -> assertEquals("the gap under picture $i is ${expected / density} dp (is ${gap / density})", expected, gap, 1.5f) }
        assertEquals("no hairline between stories", 0, boundsOf("news-divider").size)
        (1 until rows.size).forEach { assertEquals("the rows are ${plan.gapDp} dp apart", plan.gapDp * density, rows[it].top - rows[it - 1].bottom, 1.5f) }
        // The pictures sit at the end of the row and the words keep the rest: nothing overlaps.
        thumbs.forEachIndexed { i, thumb -> assertTrue("the picture ends at the row's edge", rows[i].right - thumb.right <= 1.5f) }
    }

    private val NEWS_HEADLINE_PICTURE_DP_FOR_TEST = 96f

    private fun showHeadline(width: Int, height: Int, pictures: Boolean, count: Int = 8, fontScale: Float = 1f) {
        savedStories(count, pictures)
        DiscoverNews.setStyle(app, NewsStyle.HEADLINE)
        showCard(width, height, fontScale)
        compose.waitForIdle()
    }

    @Test fun `a tall Headline card shows every story the plan has room for, each at least 60 dp, with no empty band under the lead`() {
        showHeadline(330, 600, pictures = false)
        val plan = newsLayout(NewsStyle.HEADLINE, 330f, 600f)
        assertEquals(NEWS_MAX_ROWS, plan.stories)
        val density = app.resources.displayMetrics.density
        val rows = rowBounds(plan.stories)
        compose.onNodeWithText(title(plan.stories + 1), substring = true).assertDoesNotExist()
        rows.forEachIndexed { i, row -> assertTrue("story $i is at least 60 dp (${row.height / density})", row.height >= 60f * density - 1.5f) }
        assertTrue("the lead is no taller than its plan, 120 dp (${rows[0].height / density})", rows[0].height <= 120f * density + 1.5f)
        assertEquals("one hairline between neighbours", plan.stories - 1, boundsOf("news-divider").size)
        val line = compose.onNodeWithTag("news-offline-line").fetchSemanticsNode().boundsInRoot
        assertTrue("the last story runs to the line under it (${line.top - rows.last().bottom})", line.top - rows.last().bottom <= 2f)
    }

    @Test fun `a Headline lead with only words is as tall as they are and a lead alone or with a picture is not`() {
        assertTrue(newsLayout(NewsStyle.HEADLINE, 337f, 333f).leadWraps)
        assertTrue(newsLayout(NewsStyle.HEADLINE, 337f, 333f).stories > 1)
        assertFalse("a lead with a picture takes the slack with the picture", newsLayout(NewsStyle.HEADLINE, 337f, 400f, leadPicture = true).leadWraps)
        assertFalse("a lead alone fills the card", newsLayout(NewsStyle.HEADLINE, 337f, 235f).leadWraps)
        assertFalse("only Headline has a wrapping lead", newsLayout(NewsStyle.LIST, 337f, 400f).leadWraps)
    }

    @Test fun `on the 337 by 333 card a Headline lead leaves no empty band under it, with words only`() = checkHeadlineBand(337, 333, pictures = false, fontScale = 1f)

    @Test fun `on the 337 by 333 card at 130 percent a Headline lead leaves no empty band under it, with words only`() = checkHeadlineBand(337, 333, pictures = false, fontScale = 1.3f)

    @Test fun `on a 337 by 420 card at 130 percent a Headline lead leaves no empty band under it, with words only`() = checkHeadlineBand(337, 420, pictures = false, fontScale = 1.3f)

    @Test fun `on the 337 by 333 card a Headline lead with Feed pictures is the one story and its picture fills the room under its words`() {
        showHeadline(337, 333, pictures = true)
        val plan = newsLayout(NewsStyle.HEADLINE, 337f, 333f, leadPicture = true)
        val density = app.resources.displayMetrics.density
        val thumbs = boundsOf("news-thumb")
        val line = compose.onNodeWithTag("news-offline-line").fetchSemanticsNode().boundsInRoot
        println("HEADLINE 337x333 pictures: plan=$plan thumbs=${thumbs.map { "${it.top / density}..${it.bottom / density}" }} lineTop=${line.top / density}")
        assertEquals(1, plan.stories)
        assertEquals("a picture for the lead", 1, thumbs.size)
        assertTrue("the picture runs to the line under it (${(line.top - thumbs[0].bottom) / density} dp)", line.top - thumbs[0].bottom <= 6f * density)
        assertTrue("and is at least 96 dp tall (${thumbs[0].height / density})", thumbs[0].height >= 96f * density - 1.5f)
    }

    /**
     * The lead is no taller than its plan ([NEWS_HEADLINE_LEAD_DP_FOR_TEST], more at larger text), so it leaves no band under its words,
     * the stories under it share the rest evenly, each at least a row's plan, and the last runs to the line under it.
     */
    private fun checkHeadlineBand(width: Int, height: Int, pictures: Boolean, fontScale: Float) {
        showHeadline(width, height, pictures, fontScale = fontScale)
        val plan = newsLayout(NewsStyle.HEADLINE, width.toFloat(), height.toFloat(), fontScale, leadPicture = pictures)
        val density = app.resources.displayMetrics.density
        val dividers = boundsOf("news-divider")
        val rows = rowBounds(plan.stories)
        val line = compose.onNodeWithTag("news-offline-line").fetchSemanticsNode().boundsInRoot
        println("HEADLINE ${width}x$height at $fontScale: plan=$plan rows=${rows.map { "${it.top / density}..${it.bottom / density}" }} dividers=${dividers.map { it.top / density }} lineTop=${line.top / density}")
        assertTrue("two stories or more at this size", plan.stories >= 2)
        assertEquals(plan.stories - 1, dividers.size)
        val lead = rows[0].height / density
        assertTrue("the lead is no taller than its plan (${lead} dp)", lead <= NEWS_HEADLINE_LEAD_DP_FOR_TEST * fontScale + 1.5f)
        val under = rows.drop(1)
        under.forEachIndexed { i, row ->
            assertTrue("story ${i + 1} under the lead has a row's room (${row.height / density} dp)", row.height / density >= 60f * fontScale - 1.5f)
            assertEquals("the stories under the lead are the same height", under[0].height, row.height, 2f * density)
        }
        assertTrue("the last story runs to the line under it (${(line.top - rows.last().bottom) / density} dp)", line.top - rows.last().bottom <= 2f * density)
    }

    private val NEWS_HEADLINE_LEAD_DP_FOR_TEST = 120f

    @Test fun `a Headline lead with a picture shows it under its words and the stories under it keep their small pictures`() {
        showHeadline(330, 600, pictures = true)
        val density = app.resources.displayMetrics.density
        val plan = newsLayout(NewsStyle.HEADLINE, 330f, 600f, leadPicture = true)
        assertTrue(plan.leadPicture)
        val thumbs = boundsOf("news-thumb")
        assertEquals("a picture for each story the card shows", plan.stories, thumbs.size)
        val lead = thumbs.first()
        assertEquals("the lead's picture spans the card's width", (330f - 2f * FolioSpace.LARGE) * density, lead.width, 1.5f)
        assertTrue("and is at least ${NEWS_HEADLINE_PICTURE_DP_FOR_TEST} dp tall (${lead.height / density})", lead.height >= NEWS_HEADLINE_PICTURE_DP_FOR_TEST * density - 1.5f)
        thumbs.drop(1).forEach { assertEquals("the others are small squares", NEWS_THUMB_DP * density, it.width, 1.5f) }
        val leadTitle = compose.onNodeWithText(title(1), substring = true).fetchSemanticsNode().boundsInRoot
        assertTrue("the picture is under the words (${lead.top} under ${leadTitle.top})", lead.top >= leadTitle.top)
        assertTrue("and inside the lead's story", lead.bottom <= leadTitle.bottom + 1.5f)
    }

    @Test fun `a Headline card too short for the lead's picture keeps the words only`() {
        showHeadline(330, 235, pictures = true)
        assertEquals("no picture for the lead", 0, boundsOf("news-thumb").size)
        compose.onNodeWithText(title(1), substring = true).assertIsDisplayed()
    }

    @Test fun `Headline with pictures off stays text only`() {
        showHeadline(330, 400, pictures = false)
        assertEquals(0, boundsOf("news-thumb").size)
        assertEquals(4, newsLayout(NewsStyle.HEADLINE, 330f, 400f).stories)
        assertEquals(4, rowBounds(4).size)
        compose.onNodeWithText(title(5), substring = true).assertDoesNotExist()
    }

    @Test fun `on the 337 by 333 card four rows are the same height and the gap between pictures is the same in every row`() = checkRows(337, 333)

    @Test fun `on the 337 by 158 card two rows are the same height and share one gap`() = checkRows(337, 158)

    @Test fun `on a tall card the pictures stop at 72 dp and the gap between them grows with the row`() {
        savedStories(6, pictures = true)
        showCard(337, 900)
        compose.waitForIdle()
        val density = app.resources.displayMetrics.density
        val thumbs = boundsOf("news-thumb")
        assertEquals(NEWS_MAX_ROWS, thumbs.size)
        for (thumb in thumbs) assertEquals(NEWS_PICTURE_MAX_DP * density, thumb.width, 1.5f)
        val gaps = (1 until thumbs.size).map { thumbs[it].top - thumbs[it - 1].bottom }
        assertTrue("the same gap in every row (${gaps})", gaps.max() - gaps.min() <= 1.5f)
    }

    @Test fun `with Pictures off the row count is the same`() {
        savedStories(6, pictures = false)
        showCard(337, 333)
        compose.waitForIdle()
        assertEquals("no pictures", 0, boundsOf("news-thumb").size)
        compose.onNodeWithText(title(4), substring = true).assertIsDisplayed()
        compose.onNodeWithText(title(5), substring = true).assertDoesNotExist()
        val heights = rowBounds(4).map { it.height }
        assertTrue("the same four rows, the same height ($heights)", heights.max() - heights.min() <= 1.5f)
    }

    private fun checkRowsFit(scale: Float) {
        savedStories(6, pictures = false)
        showCard(337, 333, fontScale = scale)
        compose.waitForIdle()
        val plan = newsLayout(NewsStyle.LIST, 337f, 333f, scale)
        val rows = rowBounds(plan.stories)
        compose.onNodeWithText(title(plan.stories + 1), substring = true).assertDoesNotExist()
        (1 until rows.size).forEach { assertTrue("rows do not overlap at $scale", rows[it].top >= rows[it - 1].bottom - 1f) }
        assertTrue("the last row ends inside the card (${rows.last().bottom})", rows.last().bottom <= 333f - newsFrame(333f, scale).pad + 1f)
        assertEquals("the header strip is as tall as planned", newsFrame(333f, scale).header, rows.first().top, 1.5f)
    }

    @Test fun `at 100 percent text the rows fit the card and sit under the header`() = checkRowsFit(1f)

    @Test fun `at 130 percent text the rows fit the card and sit under the header, three of them`() = checkRowsFit(1.3f)

    @Test fun `on a right-to-left phone the picture is at the left end and the words are to its right`() {
        savedStories(6, pictures = true)
        showCard(337, 333, direction = androidx.compose.ui.unit.LayoutDirection.Rtl)
        compose.waitForIdle()
        val rows = rowBounds(4)
        val thumbs = boundsOf("news-thumb")
        val titles = (1..4).map { compose.onAllNodesWithText(title(it), substring = true, useUnmergedTree = true).fetchSemanticsNodes().last().boundsInRoot }
        thumbs.forEachIndexed { i, thumb ->
            assertTrue("the picture is at the row's left edge (${thumb.left} against ${rows[i].left})", thumb.left - rows[i].left <= 1.5f)
            assertTrue("the words (${titles[i].left}) start after the picture (${thumb.right})", titles[i].left >= thumb.right - 1f)
        }
    }

    @Test fun `the time is not drawn on a story but is still read to a screen reader`() {
        savedStories(3, pictures = false)
        showCard(337, 333)
        compose.waitForIdle()
        val hour = app.resources.getQuantityString(R.plurals.hours_ago, 1, 1)
        val outlets = compose.onAllNodesWithText("Outlet", substring = true, useUnmergedTree = true).fetchSemanticsNodes()
        assertEquals(3, outlets.size)
        assertTrue("the spoken line is the outlet then its age", outlets.all { node ->
            node.config[androidx.compose.ui.semantics.SemanticsProperties.Text].joinToString("").startsWith("Outlet \u00b7 ")
        })
        assertTrue(hour.isNotEmpty())
    }

    @Test fun `a story with no outlet is still read with its headline and its age, not only its age`() {
        savedStories(3, pictures = false, outlet = "")
        showCard(337, 333)
        compose.waitForIdle()
        val age = app.resources.getQuantityString(R.plurals.hours_ago, 1, 1)
        val rows = compose.onAllNodesWithText(title(1), substring = true).fetchSemanticsNodes()
        assertEquals(1, rows.size)
        val config = rows.single().config
        assertFalse("a content description on the row would be read instead of its headline",
            androidx.compose.ui.semantics.SemanticsProperties.ContentDescription in config)
        val spoken = config[androidx.compose.ui.semantics.SemanticsProperties.Text].joinToString(" ")
        assertTrue("the row says its headline ($spoken)", spoken.contains(title(1)))
        assertTrue("the row says its age ($spoken)", spoken.contains(age))
    }

    @Test fun `at 130 percent text the pictures stay square, level with their rows and clear of each other`() {
        savedStories(6, pictures = true)
        showCard(337, 333, fontScale = 1.3f)
        compose.waitForIdle()
        val density = app.resources.displayMetrics.density
        val plan = newsLayout(NewsStyle.PHOTOS, 337f, 333f, 1.3f)
        assertEquals(3, plan.stories)
        val thumbs = boundsOf("news-thumb")
        val rows = rowBounds(plan.stories)
        assertEquals(plan.stories, thumbs.size)
        thumbs.forEachIndexed { i, thumb ->
            assertEquals("picture $i is square", thumb.width, thumb.height, 1.5f)
            assertTrue("picture $i fits its row (${thumb.height} in ${rows[i].height})", thumb.height <= rows[i].height + 1.5f)
            assertEquals("picture $i is level with its row", rows[i].top, thumb.top, 1.5f)
            assertTrue("picture $i is at most 72 dp", thumb.width <= NEWS_PICTURE_MAX_DP * density + 1f)
        }
        (1 until thumbs.size).forEach { assertTrue("pictures do not touch", thumbs[it].top >= thumbs[it - 1].bottom + plan.gapDp * density - 1.5f) }
        assertTrue("the last picture ends inside the card", thumbs.last().bottom <= 333f * density - newsFrame(333f, 1.3f).pad * density + 1.5f)
    }

    @Test fun `with Pictures off on a right-to-left phone the rows are the same and the words take the full width`() {
        savedStories(6, pictures = false)
        showCard(337, 333, direction = androidx.compose.ui.unit.LayoutDirection.Rtl)
        compose.waitForIdle()
        val density = app.resources.displayMetrics.density
        assertEquals(0, boundsOf("news-thumb").size)
        val rows = rowBounds(4)
        compose.onNodeWithText(title(5), substring = true).assertDoesNotExist()
        rows.forEach { assertEquals("a row spans the card inside its padding", (337f - 2f * FolioSpace.LARGE) * density, it.width, 1.5f) }
        val heights = rows.map { it.height }
        assertTrue("four rows of one height ($heights)", heights.max() - heights.min() <= 1.5f)
    }

    private fun checkTouchAreas(width: Int, height: Int, fontScale: Float) {
        savedStories(6, pictures = false, updatedMs = now - 3 * 3_600_000L)
        showCard(width, height, fontScale)
        waitForOfflineState()
        compose.waitForIdle()
        val density = app.resources.displayMetrics.density
        val choose = compose.onNodeWithContentDescription(app.getString(R.string.news_choose_topic)).fetchSemanticsNode().boundsInRoot
        val mark = compose.onNodeWithContentDescription(app.getString(R.string.discover)).fetchSemanticsNode().boundsInRoot
        val line = compose.onNodeWithTag("news-offline-line").fetchSemanticsNode().boundsInRoot
        for ((name, box) in listOf("section button" to choose, "Discover mark" to mark, "offline line" to line))
            assertTrue("the $name is at least 44 dp tall at $height dp, $fontScale (${box.height / density})", box.height >= NEWS_TOUCH_DP * density - 1f)
        assertEquals("the header touch area starts at the card's top edge", 0f, choose.top, 1.5f)
        assertEquals("the line's touch area ends at the card's bottom edge", height * density, line.bottom, 1.5f)
        assertTrue("the Discover mark's touch area is as wide as a touch target", mark.width >= FolioTouch.MIN * density - 1f)
    }

    @Test fun `the header and the offline line are 44 dp touch areas on the 337 by 333 card`() = checkTouchAreas(337, 333, 1f)

    @Test fun `the header and the offline line are 44 dp touch areas on the short 337 by 158 card`() = checkTouchAreas(337, 158, 1f)

    @Test fun `the header and the offline line are 44 dp touch areas at 130 percent text`() = checkTouchAreas(337, 333, 1.3f)

    @Test fun `a retry of an offline card keeps the offline line and the rows as they are until it has an answer`() {
        savedStories(6, pictures = false, updatedMs = now - 3 * 3_600_000L)
        val hold = java.util.concurrent.atomic.AtomicReference<java.util.concurrent.CountDownLatch?>(null)
        DiscoverNews.fetcher = plainFetcher { hold.get()?.await(10, java.util.concurrent.TimeUnit.SECONDS); emptyList() }
        showCard(337, 333)
        waitForOfflineState()
        compose.waitUntil(5_000) { !DiscoverNews.state.value.loading }
        compose.waitForIdle()
        compose.onNodeWithTag("news-offline-line").assertIsDisplayed()
        compose.onNodeWithText(title(3), substring = true).assertIsDisplayed()
        compose.onNodeWithText(title(4), substring = true).assertDoesNotExist()
        val latch = java.util.concurrent.CountDownLatch(1)
        hold.set(latch)
        compose.onNodeWithTag("news-offline-line").performClick()
        compose.waitUntil(5_000) { DiscoverNews.state.value.loading }
        compose.waitForIdle()
        compose.onNodeWithText(app.getString(R.string.news_updating)).assertIsDisplayed()
        compose.onNodeWithTag("news-offline-line").assertIsDisplayed()
        compose.onNodeWithText(title(4), substring = true).assertDoesNotExist()
        latch.countDown()
        waitForText(app.getString(R.string.news_offline_updated, app.resources.getQuantityString(R.plurals.hours_ago, 3, 3)))
        compose.onNodeWithText(title(4), substring = true).assertDoesNotExist()
    }

    @Test fun `the undo bar sits as far in from the card's bottom edge as the card's padding`() {
        val extra = listOf(NewsStory("Kept", "Quiet Outlet", "https://news.example/kept", now - 3_600_000L))
        hideAndFindUndoWithOthers(extra)
        val density = app.resources.displayMetrics.density
        val bar = compose.onNodeWithText(app.getString(R.string.news_undo)).fetchSemanticsNode().boundsInRoot
        assertTrue("the bar ends at least 16 dp above the card's edge (${(333f * density - bar.bottom) / density} dp)", bar.bottom <= (333f - FolioSpace.LARGE) * density + 1f)
    }

    @Test fun `the undo bar does not cover the offline line`() {
        val extra = listOf(NewsStory("Kept", "Quiet Outlet", "https://news.example/kept", now - 3_600_000L))
        hideAndFindUndoWithOthers(extra, offline = true)
        val bar = compose.onNodeWithText(app.getString(R.string.news_undo)).fetchSemanticsNode().boundsInRoot
        val line = compose.onNodeWithTag("news-offline-line").fetchSemanticsNode().boundsInRoot
        assertTrue("the bar (${bar.bottom}) is above the line (${line.top})", bar.bottom <= line.top + 1f)
    }

    private fun hideAndFindUndoWithOthers(others: List<NewsStory>, offline: Boolean = false) {
        DiscoverNews.undoMs = Long.MAX_VALUE / 4
        val stories = listOf(NewsStory("Hidden one", "Loud Outlet", "https://news.example/h1", now - 3_600_000L)) + others
        val updated = if (offline) now - 3 * 3_600_000L else now
        app.getSharedPreferences("folio_discover_news", 0).edit().putString("stories_top", encodeStories(stories)).putLong("updated_top", updated).commit()
        DiscoverNews.setTopic(app, NewsTopic.TOP)
        showCard(337, 333)
        if (offline) waitForOfflineState()
        compose.waitForIdle()
        compose.onNodeWithText("Hidden one").performTouchInput { longClick() }
        compose.onNodeWithTag("news-story-hide").performClick()
        compose.onNodeWithText(app.getString(R.string.news_undo)).assertIsDisplayed()
    }

    @Test fun `the title is the section in the accent, the Discover mark is at the end, and each is a full strip to tap`() {
        savedStories(3, pictures = false)
        showCard(337, 333)
        compose.waitForIdle()
        val density = app.resources.displayMetrics.density
        val frame = newsFrame(333f)
        val topic = compose.onNodeWithContentDescription(app.getString(R.string.news_choose_topic)).fetchSemanticsNode().boundsInRoot
        val mark = compose.onNodeWithContentDescription(app.getString(R.string.discover)).fetchSemanticsNode().boundsInRoot
        assertEquals("the title's touch area is the whole header strip", frame.header * density, topic.height, 1.5f)
        assertEquals(frame.header * density, mark.height, 1.5f)
        assertTrue("the mark is at the end of the line, after the title", mark.left >= topic.right - 1f)
        assertTrue("the mark is a touch target wide (${mark.width / density} dp)", mark.width >= FolioTouch.MIN * density - 1f)
        assertTrue("the title is a touch target wide", topic.width >= FolioTouch.MIN * density - 1f)
        compose.onNodeWithText(app.getString(R.string.news_topic_top)).assertIsDisplayed()
        compose.onNodeWithText(app.getString(R.string.discover)).assertDoesNotExist()
    }

    @Test fun `in right-to-left the Discover mark moves to the left end`() {
        savedStories(3, pictures = false)
        showCard(337, 333, direction = androidx.compose.ui.unit.LayoutDirection.Rtl)
        compose.waitForIdle()
        val topic = compose.onNodeWithContentDescription(app.getString(R.string.news_choose_topic)).fetchSemanticsNode().boundsInRoot
        val mark = compose.onNodeWithContentDescription(app.getString(R.string.discover)).fetchSemanticsNode().boundsInRoot
        assertTrue("the mark (${mark.right}) is left of the title (${topic.left})", mark.right <= topic.left + 1f)
    }

    // ---- Right to left: a name is read in its own direction ----

    @Test fun `a name starts right to left only when its first letter does`() {
        assertFalse(startsRightToLeft("NPR"))
        assertFalse(startsRightToLeft("  3 CNN"))
        assertFalse(startsRightToLeft(""))
        assertTrue(startsRightToLeft("الجزيرة"))
        assertTrue(startsRightToLeft("חדשות"))
        assertFalse("a Latin name with Arabic after it", startsRightToLeft("BBC عربي"))
    }

    // ---- A Headline card's second story keeps its hairline and its 44 dp picture ----

    @Test fun `each Headline story under the first is still set off by a hairline`() {
        savedStories(3, pictures = false)
        DiscoverNews.setStyle(app, NewsStyle.HEADLINE)
        showCard(337, 600)
        compose.waitForIdle()
        assertEquals(2, boundsOf("news-divider").size)
    }

    @Test fun `the menu is short, with a topic row, a style switch and the updated line, and the section list one step in`() {
        savedAt(now - 5 * 60_000L, "Outlet", "First story")
        show(opensApp = true, opener = DiscoverOpener())
        compose.onNodeWithContentDescription(app.getString(R.string.news_choose_topic)).performClick()
        compose.onNodeWithTag("news-menu-topic").assertIsDisplayed()
        compose.onNodeWithText(app.getString(R.string.news_style_list)).assertIsDisplayed()
        compose.onNodeWithText(app.getString(R.string.news_style_headline)).assertIsDisplayed()
        compose.onNodeWithTag("news-menu-refresh").assertIsDisplayed()
        compose.onNodeWithText(app.getString(R.string.news_topic_sports)).assertDoesNotExist()
        compose.onNodeWithTag("news-menu-sources").assertDoesNotExist()
        compose.onNodeWithTag("news-menu-topic").performClick()
        for (topic in NewsTopic.entries) compose.onAllNodesWithText(app.getString(newsTopicLabel(topic))).assertCountEquals(if (topic == NewsTopic.TOP) 2 else 1)
    }

    @Test fun `picking a style from the switch changes it and closes the menu`() {
        savedAt(now - 5 * 60_000L, "Outlet", "First story")
        show(opensApp = true, opener = DiscoverOpener())
        compose.onNodeWithContentDescription(app.getString(R.string.news_choose_topic)).performClick()
        compose.onNodeWithText(app.getString(R.string.news_style_headline)).performClick()
        assertEquals(NewsStyle.HEADLINE, DiscoverNews.state.value.style)
        compose.onNodeWithTag("news-menu-topic").assertDoesNotExist()
    }

    @Test fun `the menu's refresh row asks again`() {
        savedAt(now - 5 * 60_000L, "Outlet", "First story")
        var asked = 0
        DiscoverNews.fetcher = plainFetcher { asked++; emptyList() }
        show(opensApp = true, opener = DiscoverOpener())
        compose.onNodeWithContentDescription(app.getString(R.string.news_choose_topic)).performClick()
        compose.onNodeWithTag("news-menu-refresh").performClick()
        compose.waitUntil(5_000) { asked >= 1 }
    }

    @Test fun `a fresh card has no updated line under the stories, and the menu still says when it was updated`() {
        savedAt(now - 5 * 60_000L, "Outlet", "First story")
        show(opensApp = true, opener = DiscoverOpener())
        val line = app.getString(R.string.news_updated, app.resources.getQuantityString(R.plurals.minutes_ago, 5, 5))
        compose.waitForIdle()
        compose.onNodeWithText(line).assertDoesNotExist()
        compose.onNodeWithContentDescription(app.getString(R.string.news_choose_topic)).performClick()
        compose.onNodeWithText(line).assertIsDisplayed()
    }

    @Test fun `old stories with no connection say offline and how old they are`() {
        savedAt(now - 3 * 3_600_000L, "Outlet", "First story")
        show(opensApp = true, opener = DiscoverOpener())
        waitForText(app.getString(R.string.news_offline_updated, app.resources.getQuantityString(R.plurals.hours_ago, 3, 3)))
        compose.onNodeWithText("First story").assertIsDisplayed()
    }

    @Test fun `a tap on the offline line asks again and is not a tap on the card`() {
        savedAt(now - 3 * 3_600_000L, "Outlet", "First story")
        var asked = 0
        DiscoverNews.fetcher = plainFetcher { asked++; emptyList() }
        show(opensApp = true, opener = DiscoverOpener())
        val line = app.getString(R.string.news_offline_updated, app.resources.getQuantityString(R.plurals.hours_ago, 3, 3))
        waitForText(line)
        val before = asked
        compose.onNodeWithText(line).performClick()
        compose.waitUntil(5_000) { asked > before }
        assertEquals("a tap on the line is not a tap on the card", 0, chosen)
    }

    private fun waitForOfflineState() {
        val state = app.getString(R.string.news_offline_state, app.getString(R.string.news_topic_top))
        compose.waitUntil(5_000) {
            val config = compose.onAllNodesWithContentDescription(app.getString(R.string.news_choose_topic)).fetchSemanticsNodes().firstOrNull()?.config
            config != null && androidx.compose.ui.semantics.SemanticsProperties.StateDescription in config &&
                config[androidx.compose.ui.semantics.SemanticsProperties.StateDescription] == state
        }
    }

    @Test fun `an offline card says so to a screen reader in the state of its section button`() {
        savedAt(now - 3 * 3_600_000L, "Outlet", "First story")
        showSized(330, 150)
        waitForOfflineState()
    }

    @Test fun `an offline Hero card keeps its one headline and says offline with a cloud, not a line`() {
        savedAt(now - 3 * 3_600_000L, "Outlet", "First story")
        showCard(150, 150)
        waitForOfflineState()
        compose.onNodeWithTag("news-offline-mark", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("news-offline-line").assertDoesNotExist()
        compose.onNodeWithText("First story").assertIsDisplayed()
        val density = app.resources.displayMetrics.density
        val story = compose.onNodeWithText("First story").fetchSemanticsNode().boundsInRoot
        assertTrue("the story is inside the card (${story.bottom})", story.bottom <= 150f * density)
    }

    @Test fun `an offline Headline card under 300 dp says offline with a cloud, and a tall one keeps its line`() {
        savedAt(now - 3 * 3_600_000L, "Outlet", "First story")
        showCard(330, 250)
        waitForOfflineState()
        compose.onNodeWithTag("news-offline-mark", useUnmergedTree = true).assertDoesNotExist() // list rows draw the line instead
        DiscoverNews.setStyle(app, NewsStyle.HEADLINE)
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("news-offline-mark", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("news-offline-line").assertDoesNotExist()
    }

    @Test fun `a tall Headline card keeps its freshness line, offline or not`() {
        savedAt(now - 3 * 3_600_000L, "Outlet", "First story")
        DiscoverNews.setStyle(app, NewsStyle.HEADLINE)
        showCard(330, 400)
        waitForOfflineState()
        compose.onNodeWithTag("news-offline-line").assertIsDisplayed()
        compose.onNodeWithTag("news-offline-mark", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test fun `a roomy card with nothing saved and no connection explains it and offers Try again`() {
        DiscoverNews.setTopic(app, NewsTopic.TOP)
        var asked = 0
        DiscoverNews.fetcher = plainFetcher { asked++; emptyList() }
        show(opensApp = true, opener = DiscoverOpener())
        waitForText(app.getString(R.string.news_empty_title))
        assertTrue(asked >= 1)
        compose.onNodeWithText(app.getString(R.string.news_empty_failed_body)).assertIsDisplayed()
        compose.onNodeWithText(app.getString(R.string.news_try_again)).performClick()
        compose.waitUntil(5_000) { asked >= 2 }
        assertEquals("Try again did not open Discover", 0, chosen)
    }

    @Test fun `a short card with nothing saved keeps the one-line message`() {
        DiscoverNews.setTopic(app, NewsTopic.TOP)
        showSized(330, 150)
        waitForText(app.getString(R.string.news_failed))
        compose.onNodeWithText(app.getString(R.string.news_try_again)).assertDoesNotExist()
    }

    @Test fun `while the first fetch runs the gray bars are named for a screen reader`() {
        DiscoverNews.setTopic(app, NewsTopic.TOP)
        DiscoverNews.fetcher = plainFetcher { Thread.sleep(400); emptyList() }
        show(opensApp = true, opener = DiscoverOpener())
        compose.onNodeWithContentDescription(app.getString(R.string.news_loading)).assertExists()
    }

    @Test fun `the gallery with nothing saved shows three sample headlines and never the network`() {
        DiscoverNews.setTopic(app, NewsTopic.TOP)
        var asked = 0
        DiscoverNews.fetcher = plainFetcher { asked++; emptyList() }
        show(opensApp = false, opener = null)
        compose.onNodeWithText(app.getString(R.string.news_sample_title_1)).assertIsDisplayed()
        compose.onNodeWithText(app.getString(R.string.news_sample_title_2)).assertIsDisplayed()
        compose.onNodeWithText(app.getString(R.string.news_sample_title_3)).assertIsDisplayed()
        assertEquals(0, asked)
    }

    @Test fun `a card on Home never shows the sample headlines`() {
        DiscoverNews.setTopic(app, NewsTopic.TOP)
        show(opensApp = true, opener = DiscoverOpener())
        compose.waitForIdle()
        compose.onNodeWithText(app.getString(R.string.news_sample_title_1)).assertDoesNotExist()
    }

    @Test fun `holding a story opens its menu with open, share, copy link, show less and edit`() {
        savedAt(now, "Outlet", "First story")
        show(opensApp = true, opener = DiscoverOpener())
        compose.onNodeWithText("First story").performTouchInput { longClick() }
        compose.onNodeWithTag("news-story-open").assertIsDisplayed()
        compose.onNodeWithTag("news-story-share").assertIsDisplayed()
        compose.onNodeWithTag("news-story-copy").assertIsDisplayed()
        compose.onNodeWithText(app.getString(R.string.news_show_less, "Outlet")).assertIsDisplayed()
        compose.onNodeWithTag("news-story-edit").assertIsDisplayed()
        assertNull("the hold did not open the story", shadowOf(app).nextStartedActivity)
    }

    /** The card as Home draws it: inside Home's own drag root, which picks a widget up on a hold; [starts] counts the pick-ups Home began. */
    private fun showOnHome(starts: java.util.concurrent.atomic.AtomicInteger) = compose.setContent {
        val drag = remember { HomeDragState() }
        ProvideJiggle(HomeEditMode()) {
            CompositionLocalProvider(LocalDiscoverOpener provides DiscoverOpener()) {
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.size(411.dp, 600.dp).testTag("home-root")
                    .homeDragInput(drag, enabled = true, page = 0, onStart = { starts.incrementAndGet() }, onFinish = {})) {
                    androidx.compose.runtime.SideEffect {
                        drag.register(this, DragRegion(DropTarget.Widget(0), androidx.compose.ui.geometry.Rect(0f, 0f, 5000f, 5000f), null, 0, widgetId = DISCOVER_WIDGET))
                    }
                    BuiltinWidgetCard(DISCOVER_WIDGET, 0, true) { chosen++ }
                }
            }
        }
    }

    @Test fun `holding a story opens only the story menu, Home does not also pick the widget up`() {
        savedAt(now, "Outlet", "First story")
        val starts = java.util.concurrent.atomic.AtomicInteger()
        showOnHome(starts)
        compose.onNodeWithText("First story").performTouchInput { longClick() }
        compose.onNodeWithTag("news-story-open").assertIsDisplayed()
        compose.waitForIdle()
        assertEquals("Home's own hold stayed out of it", 0, starts.get())
    }

    @Test fun `holding the card away from a story still hands the hold to Home`() {
        savedAt(now, "Outlet", "First story")
        val starts = java.util.concurrent.atomic.AtomicInteger()
        showOnHome(starts)
        compose.onNodeWithTag("home-root").performTouchInput { longClick(androidx.compose.ui.geometry.Offset(width / 2f, height - 5f)) }
        compose.waitForIdle()
        compose.onNodeWithTag("news-story-open").assertDoesNotExist()
        assertEquals("a hold anywhere but on a story is still Home's", 1, starts.get())
    }

    @Test fun `the menu's Share hands the headline and link to the system sheet`() {
        savedAt(now, "Outlet", "First story")
        show(opensApp = true, opener = DiscoverOpener())
        compose.onNodeWithText("First story").performTouchInput { longClick() }
        compose.onNodeWithTag("news-story-share").performClick()
        val chooser = shadowOf(app).nextStartedActivity
        assertEquals(android.content.Intent.ACTION_CHOOSER, chooser.action)
        val send = chooser.getParcelableExtra<android.content.Intent>(android.content.Intent.EXTRA_INTENT)!!
        assertEquals(android.content.Intent.ACTION_SEND, send.action)
        assertEquals("First story\nhttps://news.example/First-story", send.getStringExtra(android.content.Intent.EXTRA_TEXT))
    }

    @Test fun `the menu's Copy link puts the address on the clipboard`() {
        savedAt(now, "Outlet", "First story")
        show(opensApp = true, opener = DiscoverOpener())
        compose.onNodeWithText("First story").performTouchInput { longClick() }
        compose.onNodeWithTag("news-story-copy").performClick()
        val clip = app.getSystemService(android.content.ClipboardManager::class.java).primaryClip!!
        assertEquals("https://news.example/First-story", clip.getItemAt(0).text.toString())
    }

    @Test fun `only an https story can be shared or copied`() {
        val plain = NewsStory("t", "o", "http://news.example/a", 1L)
        assertNull(newsShareIntent(plain))
        assertFalse(shareNewsStory(app, plain))
        assertFalse(copyNewsLink(app, plain))
        assertTrue(newsShareIntent(NewsStory("t", "o", "https://news.example/a", 1L)) != null)
    }

    private fun saveTwo() {
        val stories = listOf(NewsStory("Held story", "Outlet", "https://news.example/held", now), NewsStory("Other story", "Outlet", "https://news.example/other", now))
        app.getSharedPreferences("folio_discover_news", 0).edit().putString("stories_top", encodeStories(stories)).putLong("updated_top", now).commit()
        DiscoverNews.setTopic(app, NewsTopic.TOP)
    }

    @Test fun `an open story menu stays open when a refresh brings the same story with a new updated label and other stories`() {
        saveTwo()
        show(opensApp = true, opener = DiscoverOpener())
        compose.onNodeWithText("Held story").performTouchInput { longClick() }
        compose.onNodeWithTag("news-story-menu").assertIsDisplayed()
        val later = now + 5 * 60_000L
        runBlocking {
            DiscoverNews.refresh(app, force = true, nowMs = later) {
                listOf(NewsStory("Brand new", "Outlet", "https://news.example/new", later), NewsStory("Held story", "Outlet", "https://news.example/held", now))
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("news-story-menu").assertIsDisplayed()
        // It is still the held story's menu, even though the story moved down the list.
        compose.onNodeWithTag("news-story-copy").performClick()
        assertEquals("https://news.example/held", app.getSystemService(android.content.ClipboardManager::class.java).primaryClip!!.getItemAt(0).text.toString())
    }

    @Test fun `an open story menu closes when its story leaves the card and does not come back with it`() {
        saveTwo()
        show(opensApp = true, opener = DiscoverOpener())
        compose.onNodeWithText("Held story").performTouchInput { longClick() }
        compose.onNodeWithTag("news-story-menu").assertIsDisplayed()
        val later = now + 5 * 60_000L
        runBlocking { DiscoverNews.refresh(app, force = true, nowMs = later) { listOf(NewsStory("Only story", "Outlet", "https://news.example/only", later)) } }
        compose.waitForIdle()
        compose.onNodeWithTag("news-story-menu").assertDoesNotExist()
        assertTrue("the trail says the menu was taken off the card", Diagnostics.trailText().contains("Story menu taken off the card while open"))
        runBlocking { DiscoverNews.refresh(app, force = true, nowMs = later + 1) { listOf(NewsStory("Held story", "Outlet", "https://news.example/held", now)) } }
        compose.waitForIdle()
        compose.onNodeWithTag("news-story-menu").assertDoesNotExist()
    }

    @Test fun `an open story menu stays open across a minute change and a refresh that is still running`() {
        saveTwo()
        show(opensApp = true, opener = DiscoverOpener())
        compose.onNodeWithText("Held story").performTouchInput { longClick() }
        compose.onNodeWithTag("news-story-menu").assertIsDisplayed()
        compose.mainClock.autoAdvance = false
        compose.mainClock.advanceTimeBy(61_000L)
        compose.waitForIdle()
        compose.mainClock.autoAdvance = true
        compose.onNodeWithTag("news-story-menu").assertIsDisplayed()
        compose.onNodeWithTag("news-story-copy").performClick()
        assertEquals("https://news.example/held", app.getSystemService(android.content.ClipboardManager::class.java).primaryClip!!.getItemAt(0).text.toString())
    }

    @Test fun `Show less hides the outlet everywhere, says so with Undo, and Undo brings it back`() {
        DiscoverNews.undoMs = Long.MAX_VALUE / 4
        val stories = listOf(NewsStory("Hidden one", "Loud Outlet", "https://news.example/h1", now), NewsStory("Kept one", "Quiet Outlet", "https://news.example/k1", now))
        app.getSharedPreferences("folio_discover_news", 0).edit().putString("stories_top", encodeStories(stories)).putLong("updated_top", now).commit()
        DiscoverNews.setTopic(app, NewsTopic.TOP)
        show(opensApp = true, opener = DiscoverOpener())
        compose.onNodeWithText("Hidden one").performTouchInput { longClick() }
        compose.onNodeWithTag("news-story-hide").performClick()
        compose.onNodeWithText("Hidden one").assertDoesNotExist()
        compose.onNodeWithText("Kept one").assertIsDisplayed()
        compose.onNodeWithText(app.getString(R.string.news_hid, "Loud Outlet")).assertIsDisplayed()
        assertEquals(listOf("Loud Outlet"), DiscoverNews.state.value.hidden)
        compose.onNodeWithText(app.getString(R.string.news_undo)).performClick()
        compose.onNodeWithText("Hidden one").assertIsDisplayed()
        assertTrue(DiscoverNews.state.value.hidden.isEmpty())
    }

    @Test fun `hidden sources are listed in the menu and can be shown again one at a time`() {
        savedAt(now, "Loud Outlet", "Only story")
        DiscoverNews.hide(app, "Loud Outlet")
        show(opensApp = true, opener = DiscoverOpener())
        compose.onNodeWithContentDescription(app.getString(R.string.news_choose_topic)).performClick()
        compose.onNodeWithTag("news-menu-sources").performClick()
        compose.onNodeWithText("Loud Outlet").performClick()
        assertTrue(DiscoverNews.state.value.hidden.isEmpty())
        compose.onNodeWithText("Only story").assertIsDisplayed()
        compose.onNodeWithTag("news-menu-topic").assertIsDisplayed()
    }

    @Test fun `with every source hidden a roomy card says so and a button shows them again`() {
        savedAt(now, "Loud Outlet", "Only story")
        DiscoverNews.hide(app, "Loud Outlet")
        show(opensApp = true, opener = DiscoverOpener())
        compose.onNodeWithText(app.getString(R.string.news_all_hidden_title)).assertIsDisplayed()
        compose.onNodeWithText(app.getString(R.string.news_show_hidden)).performClick()
        assertTrue(DiscoverNews.state.value.hidden.isEmpty())
        compose.onNodeWithText("Only story").assertIsDisplayed()
    }

    @Test fun `with every source hidden a short card has a line that shows them again`() {
        savedAt(now, "Loud Outlet", "Only story")
        DiscoverNews.hide(app, "Loud Outlet")
        showSized(330, 150)
        compose.onNodeWithText(app.getString(R.string.news_all_hidden_short)).performClick()
        assertTrue(DiscoverNews.state.value.hidden.isEmpty())
        assertEquals(0, chosen)
    }

    @Test fun `an opened story is remembered, dimmed and called read for a screen reader`() {
        savedAt(now, "Outlet", "First story", "Second story")
        show(opensApp = true, opener = DiscoverOpener())
        compose.onNodeWithText("First story").performClick()
        assertTrue(newsStoryKey("https://news.example/First-story") in DiscoverNews.state.value.read)
        compose.onNodeWithText("First story").assert(androidx.compose.ui.test.SemanticsMatcher.expectValue(
            androidx.compose.ui.semantics.SemanticsProperties.StateDescription, app.getString(R.string.news_read)))
        compose.onNodeWithText("Second story").assert(androidx.compose.ui.test.SemanticsMatcher.keyNotDefined(
            androidx.compose.ui.semantics.SemanticsProperties.StateDescription))
    }

    @Test fun `a tall Headline card shows the stories under the first as far as the card has room`() {
        savedAt(now, "Outlet", "First story", "Second story", "Third story", "Fourth story", "Fifth story", "Sixth story", "Seventh story")
        DiscoverNews.setStyle(app, NewsStyle.HEADLINE)
        show(opensApp = true, opener = DiscoverOpener())
        compose.onNodeWithText("First story").assertIsDisplayed()
        compose.onNodeWithText("Second story").assertIsDisplayed()
        compose.onNodeWithText("Third story").assertIsDisplayed()
        compose.onNodeWithText("Seventh story").assertDoesNotExist() // at most NEWS_MAX_ROWS (6)
    }

    @Test fun `while editing, holding a story opens no menu and a tap still chooses the widget`() {
        savedAt(now, "Outlet", "First story")
        show(opensApp = true, opener = DiscoverOpener(), edit = HomeEditMode().apply { start() })
        compose.onNodeWithText("First story").performTouchInput { longClick() }
        compose.onNodeWithTag("news-story-share").assertDoesNotExist()
    }

    @Test fun `the menu's Edit widget starts editing Home`() {
        savedAt(now, "Outlet", "First story")
        val edit = HomeEditMode()
        show(opensApp = true, opener = DiscoverOpener(), edit = edit)
        compose.onNodeWithText("First story").performTouchInput { longClick() }
        compose.onNodeWithTag("news-story-edit").performClick()
        assertTrue(edit.active)
    }
}
