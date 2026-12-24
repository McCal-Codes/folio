package com.mccal.folio

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertIsDisplayed
import com.mccal.folio.market.Source
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A source's page: it counts what the Sources list counts, says where the packages it doesn't show are, and says
 * Refreshing while a refresh is under way (a tap on a slow network used to look ignored).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class MarketSourcePageTest {
    @get:Rule val compose = createComposeRule()

    private val source = Source("https://example.com/tweaks/")

    private fun page(status: SourceStatus?, shown: Int, underFolio: Int) = compose.setContent {
        MarketSourcePage(
            name = "Example",
            source = source,
            status = status,
            packageCount = shown,
            listedUnderFolio = underFolio,
            showBack = false,
            onBack = {},
            onRefresh = {},
            onForget = {},
        ) {}
    }

    @Test fun `the page counts the whole list and says the rest are listed under Folio`() {
        page(status = null, shown = 1, underFolio = 8)
        compose.onNodeWithText("9 packages").assertIsDisplayed()
        compose.onNodeWithText("8 more are the same as packages built into Folio, so they're listed under Folio.").assertIsDisplayed()
        compose.onAllNodesWithText("Nothing from this source yet", substring = true).assertCountEquals(0)
    }

    @Test fun `with nothing listed under Folio there is no note`() {
        page(status = null, shown = 3, underFolio = 0)
        compose.onNodeWithText("3 packages").assertIsDisplayed()
        compose.onAllNodesWithTag("source-listed-under-folio").assertCountEquals(0)
    }

    @Test fun `a source being refreshed says Refreshing`() {
        page(status = SourceStatus(source, refreshing = true), shown = 1, underFolio = 0)
        compose.onNodeWithText("Refreshing…").assertIsDisplayed()
        compose.onAllNodesWithText("Refresh").assertCountEquals(0)
    }

    @Test fun `when every package is Folio's own the page says so, not that the source is empty`() {
        page(status = null, shown = 0, underFolio = 2)
        compose.onNodeWithText("2 packages").assertIsDisplayed()
        compose.onNodeWithTag("source-listed-under-folio").assertIsDisplayed()
        compose.onAllNodesWithText("Nothing from this source yet", substring = true).assertCountEquals(0)
    }
}
