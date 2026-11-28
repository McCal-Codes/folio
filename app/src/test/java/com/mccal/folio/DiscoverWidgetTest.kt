package com.mccal.folio

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertIsDisplayed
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

    @Before fun noNetwork() { DiscoverNews.fetcher = { emptyList() } }
    @After fun restoreFetcher() { DiscoverNews.fetcher = NewsFetcher::fetch }

    private fun show(opensApp: Boolean, opener: DiscoverOpener?, edit: HomeEditMode = HomeEditMode()) = compose.setContent {
        ProvideJiggle(edit) {
            CompositionLocalProvider(LocalDiscoverOpener provides opener) { BuiltinWidgetCard(DISCOVER_WIDGET, 0, opensApp) { chosen++ } }
        }
    }

    @Test fun `tapping the card on Home opens Discover`() {
        var opened = 0
        show(opensApp = true, opener = DiscoverOpener().apply { open = { opened++ } })
        compose.onNodeWithText(app.getString(R.string.discover)).performClick()
        assertEquals(1, opened)
        assertEquals("a tap is not the long press", 0, chosen)
    }

    @Test fun `while editing, a tap chooses the widget instead`() {
        var opened = 0
        show(opensApp = true, opener = DiscoverOpener().apply { open = { opened++ } }, edit = HomeEditMode().apply { start() })
        compose.onNodeWithText(app.getString(R.string.discover)).performClick()
        assertEquals(0, opened)
        assertEquals(1, chosen)
    }

    @Test fun `the gallery preview and a card with nowhere to open from only choose`() {
        var opened = 0
        show(opensApp = false, opener = DiscoverOpener().apply { open = { opened++ } })
        compose.onNodeWithText(app.getString(R.string.discover)).performClick()
        assertEquals(0, opened)
        assertEquals(1, chosen)
    }

    @Test fun `the card names itself and the section it shows`() {
        show(opensApp = true, opener = DiscoverOpener())
        compose.onNodeWithText(app.getString(R.string.discover)).assertIsDisplayed()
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
        DiscoverNews.fetcher = { asked++; emptyList() }
        show(opensApp = true, opener = DiscoverOpener())
        compose.waitUntil(5_000) { asked >= 1 }
        compose.onNodeWithText(app.getString(R.string.news_failed)).assertIsDisplayed()
        compose.onNodeWithText(app.getString(R.string.news_failed)).performClick()
        compose.waitUntil(5_000) { asked >= 2 }
        assertEquals("the retry did not open Discover", 0, chosen)
    }

    @Test fun `choosing a topic from the menu shows it and asks for its stories`() {
        saved("First story")
        DiscoverNews.setTopic(app, NewsTopic.TOP)
        val asked = java.util.concurrent.CopyOnWriteArrayList<String>()
        DiscoverNews.fetcher = { url -> asked += url; emptyList() }
        show(opensApp = true, opener = DiscoverOpener())
        compose.onNodeWithContentDescription(app.getString(R.string.news_choose_topic)).performClick()
        compose.onNodeWithText(app.getString(R.string.news_topic_sports)).performClick()
        compose.waitUntil(5_000) { asked.any { it.contains("/SPORTS?") } }
        assertEquals(NewsTopic.SPORTS, DiscoverNews.state.value.topic)
    }

    @Test fun `the gallery preview never asks Google News`() {
        DiscoverNews.setTopic(app, NewsTopic.TOP)
        var asked = 0
        DiscoverNews.fetcher = { asked++; emptyList() }
        show(opensApp = false, opener = null)
        compose.waitForIdle()
        assertEquals(0, asked)
    }

    @Test fun `a short card is a strip with one story and no header`() {
        assertEquals(NewsLayout(header = false, rows = 1), newsLayout(NewsStyle.LIST, 88f))
        assertEquals(NewsLayout(header = false, rows = 1), newsLayout(NewsStyle.HEADLINE, 109f))
    }

    @Test fun `a taller card shows a row for each 64 dp left under the header`() {
        assertEquals(NewsLayout(true, 1), newsLayout(NewsStyle.LIST, 110f))
        assertEquals(NewsLayout(true, 1), newsLayout(NewsStyle.LIST, 150f))
        assertEquals(NewsLayout(true, 2), newsLayout(NewsStyle.LIST, 200f))
        assertEquals(NewsLayout(true, 3), newsLayout(NewsStyle.LIST, 270f))
        assertEquals("never more than six", NewsLayout(true, NEWS_MAX_ROWS), newsLayout(NewsStyle.LIST, 900f))
    }

    @Test fun `Headline is one large story at any height from a card up`() {
        assertEquals(NewsLayout(true, 1), newsLayout(NewsStyle.HEADLINE, 110f))
        assertEquals(NewsLayout(true, 1), newsLayout(NewsStyle.HEADLINE, 600f))
    }

    @Test fun `Photos lays out as the list until a feed has pictures`() {
        assertEquals(newsLayout(NewsStyle.LIST, 300f), newsLayout(NewsStyle.PHOTOS, 300f))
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
        assertEquals(listOf(NewsStyle.LIST, NewsStyle.HEADLINE), NEWS_MENU_STYLES)
    }

    @Test fun `only an https story address is opened`() {
        assertTrue(openNewsStory(app, "https://news.example/a"))
        assertFalse(openNewsStory(app, "http://news.example/a"))
        assertFalse(openNewsStory(app, "intent:#Intent;end"))
    }
}
