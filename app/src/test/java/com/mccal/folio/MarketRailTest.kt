package com.mccal.folio

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The Market's tabs on the long edge. With the keyboard up on a cover lying on its side the rail was too short for the names, and they
 * were cut in half (seen on a Galaxy Z Fold8, 17 Dec 2026).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MarketRailTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `a tall rail names its tabs, and a short one shows icons that are still named`() {
        var tall by mutableStateOf(true)
        var picked = MarketTab.entries.first()
        compose.setContent {
            Box(Modifier.height(if (tall) 340.dp else 170.dp)) { MarketRail(picked) { picked = it } }
        }
        MarketTab.entries.forEach { compose.onAllNodesWithText(context(it)).fetchSemanticsNodes().let { nodes -> assertEquals(1, nodes.size) } }
        tall = false
        compose.waitForIdle()
        MarketTab.entries.forEach { tab ->
            assertEquals("no half names", 0, compose.onAllNodesWithText(context(tab)).fetchSemanticsNodes().size)
            compose.onNodeWithContentDescription(context(tab)).assertIsDisplayed()
            val tabAt = compose.onNodeWithTag("market-tab-${tab.name.lowercase()}").getUnclippedBoundsInRoot()
            assertTrue("$tab inside the rail: $tabAt", tabAt.bottom <= 170.dp)
        }
        compose.onNodeWithTag("market-tab-installed").performClick()
        compose.runOnIdle { assertEquals(MarketTab.INSTALLED, picked) }
    }

    private fun context(tab: MarketTab) = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>().getString(tab.label)
}
