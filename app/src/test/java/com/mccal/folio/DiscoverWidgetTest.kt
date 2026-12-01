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

    @Test fun `a wide, short card puts a lead story beside a column of others`() {
        assertEquals(NewsLayout(NewsShape.SPLIT, 2), newsLayout(NewsStyle.LIST, 330f, 150f))
        assertEquals(NewsLayout(NewsShape.SPLIT, 3), newsLayout(NewsStyle.LIST, 330f, 200f))
        assertEquals("a card exactly as wide as the narrow limit has two columns", NewsShape.SPLIT, newsLayout(NewsStyle.LIST, NEWS_NARROW_BELOW_DP, 150f).shape)
    }

    @Test fun `a tall card stacks a lead story over rows`() {
        assertEquals(NewsLayout(NewsShape.STACK, 1), newsLayout(NewsStyle.LIST, 330f, NEWS_STACK_FROM_DP))
        assertEquals(NewsLayout(NewsShape.STACK, 2), newsLayout(NewsStyle.LIST, 330f, 260f))
        assertEquals(NewsLayout(NewsShape.STACK, 3, footer = true), newsLayout(NewsStyle.LIST, 330f, 330f))
        assertEquals("never more than six", NewsLayout(NewsShape.STACK, NEWS_MAX_ROWS, footer = true), newsLayout(NewsStyle.LIST, 330f, 900f))
        assertEquals("a narrow tall card stacks too", NewsShape.STACK, newsLayout(NewsStyle.LIST, 150f, 330f).shape)
    }

    @Test fun `larger text leaves room for fewer rows, up to the size a card follows`() {
        assertEquals(3, newsLayout(NewsStyle.LIST, 330f, 330f).stories)
        assertEquals(2, newsLayout(NewsStyle.LIST, 330f, 330f, fontScale = 1.3f).stories)
        assertEquals("200% text is read at the 130% a card follows", newsLayout(NewsStyle.LIST, 330f, 330f, 1.3f), newsLayout(NewsStyle.LIST, 330f, 330f, 2f))
        assertEquals("smaller text does not add rows", newsLayout(NewsStyle.LIST, 330f, 330f), newsLayout(NewsStyle.LIST, 330f, 330f, .85f))
        assertEquals("a wide short card keeps its lead and one beside it at the largest text", NewsLayout(NewsShape.SPLIT, 2), newsLayout(NewsStyle.LIST, 330f, 150f, 2f))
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
        compose.onNodeWithText("Wow").assertIsDisplayed()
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

    @Test fun `Headline is one large story, and a tall card shows the next one under it so it is not mostly empty`() {
        assertEquals(NewsLayout(NewsShape.HEADLINE, 1), newsLayout(NewsStyle.HEADLINE, 330f, 110f))
        assertEquals(NewsLayout(NewsShape.HEADLINE, 1), newsLayout(NewsStyle.HEADLINE, 330f, 219f))
        assertEquals(NewsLayout(NewsShape.HEADLINE, 2, footer = true), newsLayout(NewsStyle.HEADLINE, 150f, 600f))
        assertEquals("larger text needs more room for the second story", 1, newsLayout(NewsStyle.HEADLINE, 330f, 310f, 1.3f).stories)
    }

    @Test fun `the updated line is on a card from 300 dp tall and takes its room from the rows`() {
        assertFalse(newsLayout(NewsStyle.LIST, 330f, NEWS_FOOTER_FROM_DP - 1f).footer)
        assertTrue(newsLayout(NewsStyle.LIST, 330f, NEWS_FOOTER_FROM_DP).footer)
        assertFalse("a strip, hero and split never carry it", newsLayout(NewsStyle.LIST, 330f, 150f).footer)
        assertEquals(3, newsLayout(NewsStyle.LIST, 330f, 299f).stories)
        assertEquals("the line costs a row at the height it appears", 2, newsLayout(NewsStyle.LIST, 330f, 300f).stories)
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

    @Test fun `in a tall card a one-line lead is only as tall as its text, so no empty band sits under it, and the rows share the rest evenly`() {
        savedAt(now - 60_000L, "Outlet", "Lead", "Second story", "Third story")
        showSized(330, 380)
        compose.waitForIdle()
        fun box(title: String) = compose.onNodeWithText(title, substring = true).fetchSemanticsNode().boundsInRoot
        val lead = box("Lead")
        val second = box("Second story")
        val third = box("Third story")
        assertTrue("the lead (${lead.height}) is no taller than a row (${second.height})", lead.height <= second.height)
        assertEquals("the rows share the rest equally", second.height, third.height, 1f)
        assertEquals("the lead sits directly above the first row", lead.bottom, second.top - 1f, 2f)
    }

    // ---- Right to left: the outlet and time line reads in its outlet's direction ----

    @Test fun `a name starts right to left only when its first letter does`() {
        assertFalse(startsRightToLeft("NPR"))
        assertFalse(startsRightToLeft("  3 CNN"))
        assertFalse(startsRightToLeft(""))
        assertTrue(startsRightToLeft("الجزيرة"))
        assertTrue(startsRightToLeft("חדשות"))
        assertFalse("a Latin name with Arabic after it", startsRightToLeft("BBC عربي"))
    }

    private fun outletAndTimeBounds(direction: androidx.compose.ui.unit.LayoutDirection, outlet: String): Pair<androidx.compose.ui.geometry.Rect, androidx.compose.ui.geometry.Rect> {
        savedAt(now - 60_000L, outlet, "Lead story")
        compose.setContent {
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalLayoutDirection provides direction, LocalDiscoverOpener provides DiscoverOpener(),
            ) { androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.size(330.dp, 300.dp)) { BuiltinWidgetCard(DISCOVER_WIDGET, 0, true) { chosen++ } } }
        }
        compose.waitForIdle()
        val name = compose.onAllNodesWithText(outlet, useUnmergedTree = true).fetchSemanticsNodes().first().boundsInRoot
        val time = compose.onAllNodesWithText("3h", substring = true, useUnmergedTree = true).fetchSemanticsNodes().first().boundsInRoot
        return name to time
    }

    @Test fun `on a right-to-left phone an English outlet still reads name then time, with the time to its right`() {
        val (name, time) = outletAndTimeBounds(androidx.compose.ui.unit.LayoutDirection.Rtl, "Outlet")
        assertTrue("the time (${time.left}) follows the name (${name.right}) on its right", time.left >= name.right - 1f)
    }

    @Test fun `on a right-to-left phone an Arabic outlet reads from the right, the time to its left`() {
        val (name, time) = outletAndTimeBounds(androidx.compose.ui.unit.LayoutDirection.Rtl, "الجزيرة")
        assertTrue("the time (${time.right}) follows the name (${name.left}) on its left", time.right <= name.left + 1f)
    }

    // ---- Pictures: one thumbnail size in every row, and a clear gap between a picture and the hairlines ----

    /** Saves [count] stories that each carry a picture address and have a picture file on the phone, with Feed pictures on (so the style is Photos). */
    private fun savedWithPictures(count: Int) {
        val stories = (1..count).map { i ->
            val title = if (i == 1) "A long lead headline that needs three lines to be read in a card this narrow, so the lead is tall" else "Story number $i"
            NewsStory(title, "Outlet", "https://news.example/pic-$i", now - i * 3_600_000L, "https://img.example/$i.jpg")
        }
        app.getSharedPreferences("folio_discover_news", 0).edit().putString("stories_top", encodeStories(stories)).putLong("updated_top", now).commit()
        DiscoverNews.setTopic(app, NewsTopic.TOP)
        DiscoverNews.setPictureMode(app, NewsPictureMode.FEEDS)
        stories.forEach { NewsPictures.file(app, it.url).apply { parentFile!!.mkdirs(); writeBytes(byteArrayOf(0)) } }
        assertEquals(NewsStyle.PHOTOS, DiscoverNews.state.value.style)
    }

    private fun boundsOf(tag: String) =
        compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().map { it.boundsInRoot }.sortedBy { it.top }

    private fun checkPictureSpacing(height: Int) {
        savedWithPictures(6)
        showSized(330, height)
        compose.waitForIdle()
        val density = app.resources.displayMetrics.density
        val thumbs = boundsOf("news-thumb")
        val dividers = boundsOf("news-divider")
        assertTrue("the card at $height dp shows at least two pictures (${thumbs.size})", thumbs.size >= 2)
        for (thumb in thumbs) {
            assertEquals("every picture is the same square (${thumb.width} by ${thumb.height} px)", NEWS_THUMB_DP * density, thumb.width, 1f)
            assertEquals(NEWS_THUMB_DP * density, thumb.height, 1f)
        }
        val gap = NEWS_THUMB_GAP_DP * density - 1f
        assertEquals("a hairline sits between each pair of rows", thumbs.size - 1, dividers.size)
        dividers.forEachIndexed { i, line ->
            assertTrue("the picture above hairline $i keeps ${NEWS_THUMB_GAP_DP} dp (is ${(line.top - thumbs[i].bottom) / density} dp)", line.top - thumbs[i].bottom >= gap)
            assertTrue("the picture below hairline $i keeps ${NEWS_THUMB_GAP_DP} dp (is ${(thumbs[i + 1].top - line.bottom) / density} dp)", thumbs[i + 1].top - line.bottom >= gap)
        }
    }

    @Test fun `in a tall card every picture is one size and keeps its distance from the hairlines`() = checkPictureSpacing(380)

    @Test fun `in a card with no footer every picture is one size and keeps its distance from the hairlines`() = checkPictureSpacing(299)

    @Test fun `in the shortest list card every picture is one size and keeps its distance from the hairlines`() = checkPictureSpacing(NEWS_STACK_FROM_DP.toInt() + 4)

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

    @Test fun `a tall card says when it was updated, and a tap on the line asks again`() {
        savedAt(now - 5 * 60_000L, "Outlet", "First story")
        var asked = 0
        DiscoverNews.fetcher = plainFetcher { asked++; emptyList() }
        show(opensApp = true, opener = DiscoverOpener())
        val line = app.getString(R.string.news_updated, app.resources.getQuantityString(R.plurals.minutes_ago, 5, 5))
        compose.onNodeWithText(line).assertIsDisplayed()
        assertEquals("fresh stories are not fetched on their own", 0, asked)
        compose.onNodeWithText(line).performClick()
        compose.waitUntil(5_000) { asked >= 1 }
        assertEquals("a tap on the line is not a tap on the card", 0, chosen)
    }

    @Test fun `old stories with no connection say offline and how old they are`() {
        savedAt(now - 3 * 3_600_000L, "Outlet", "First story")
        show(opensApp = true, opener = DiscoverOpener())
        waitForText(app.getString(R.string.news_offline_updated, app.resources.getQuantityString(R.plurals.hours_ago, 3, 3)))
        compose.onNodeWithText("First story").assertIsDisplayed()
    }

    @Test fun `a short card flags offline stories beside the section name, and says so to a screen reader`() {
        savedAt(now - 3 * 3_600_000L, "Outlet", "First story")
        showSized(330, 150)
        val state = app.getString(R.string.news_offline_state, app.getString(R.string.news_topic_top))
        compose.waitUntil(5_000) {
            val config = compose.onAllNodesWithContentDescription(app.getString(R.string.news_choose_topic)).fetchSemanticsNodes().firstOrNull()?.config
            config != null && androidx.compose.ui.semantics.SemanticsProperties.StateDescription in config &&
                config[androidx.compose.ui.semantics.SemanticsProperties.StateDescription] == state
        }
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
        compose.onNodeWithTag("home-root").performTouchInput { longClick(androidx.compose.ui.geometry.Offset(width / 2f, height * 0.9f)) }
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

    @Test fun `a tall Headline card shows the next story under the first`() {
        savedAt(now, "Outlet", "First story", "Second story", "Third story")
        DiscoverNews.setStyle(app, NewsStyle.HEADLINE)
        show(opensApp = true, opener = DiscoverOpener())
        compose.onNodeWithText("First story").assertIsDisplayed()
        compose.onNodeWithText("Second story").assertIsDisplayed()
        compose.onNodeWithText("Third story").assertDoesNotExist()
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
