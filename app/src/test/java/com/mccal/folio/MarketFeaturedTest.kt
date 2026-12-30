package com.mccal.folio

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import com.mccal.folio.market.DebVersion
import com.mccal.folio.market.FeaturedItem
import com.mccal.folio.market.IndexPackage
import com.mccal.folio.market.LocalizedText
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The Featured carousel moves on by itself until a finger lands on it.
 *
 * It used to stop after one banner, because it watched `isScrollInProgress` to notice a touch — and a carousel
 * advancing itself is a scroll in progress, so its own first move looked like the user's.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class MarketFeaturedTest {
    @get:Rule val compose = createComposeRule()

    private fun entry(id: String, name: String) = IndexPackage(
        id = id,
        version = requireNotNull(DebVersion.parse("1.0.0")),
        url = null, sha256 = null, size = null, provenance = null,
        manifest = null,
    ).let { it to FeaturedItem(packageId = id, label = LocalizedText.of(name), image = null) }

    @Test fun `it moves on by itself, more than once`() {
        val one = entry("dev.one.a", "One")
        val two = entry("dev.two.b", "Two")
        val three = entry("dev.three.c", "Three")
        compose.mainClock.autoAdvance = false
        compose.setContent {
            Column {
                MarketFeatured(
                    featured = listOf(one.second, two.second, three.second),
                    packages = listOf(one.first, two.first, three.first),
                    calm = false,
                    onOpen = {},
                )
            }
        }
        compose.mainClock.advanceTimeBy(50)
        // Each banner shows the package's id, because these have no manifest to take a name from.
        compose.onNodeWithText("dev.one.a").assertIsDisplayed()

        fun showing(id: String): Boolean =
            compose.onAllNodesWithTextSafe(id).any()

        // Two advances, not one: the bug let the first happen and then stopped.
        compose.mainClock.advanceTimeBy(6_000)
        compose.waitForIdle()
        assertTrue("the second banner should have come round", showing("dev.two.b"))
        compose.mainClock.advanceTimeBy(6_000)
        compose.waitForIdle()
        assertTrue("and the third", showing("dev.three.c"))
    }

    @Test fun `it waits at least five seconds on a banner`() {
        assertTrue(FEATURED_ADVANCE_MS >= 5_000L)
        val one = entry("dev.one.a", "One")
        val two = entry("dev.two.b", "Two")
        compose.mainClock.autoAdvance = false
        compose.setContent {
            MarketFeatured(featured = listOf(one.second, two.second), packages = listOf(one.first, two.first), calm = false, onOpen = {})
        }
        compose.mainClock.advanceTimeBy(4_900)
        compose.waitForIdle()
        assertTrue("still on the first banner", compose.onAllNodesWithTextSafe("dev.one.a").isNotEmpty())
        assertTrue("not on the second yet", compose.onAllNodesWithTextSafe("dev.two.b").isEmpty())
    }

    @Test fun `under Reduce Motion it never moves by itself`() {
        val one = entry("dev.one.a", "One")
        val two = entry("dev.two.b", "Two")
        compose.mainClock.autoAdvance = false
        compose.setContent {
            androidx.compose.runtime.CompositionLocalProvider(LocalReduceMotion provides true) {
                MarketFeatured(featured = listOf(one.second, two.second), packages = listOf(one.first, two.first), calm = false, onOpen = {})
            }
        }
        compose.mainClock.advanceTimeBy(30_000)
        compose.waitForIdle()
        assertTrue("the first banner stays", compose.onAllNodesWithTextSafe("dev.one.a").isNotEmpty())
        assertTrue("the second never comes round by itself", compose.onAllNodesWithTextSafe("dev.two.b").isEmpty())
    }

    // A banner whose picture couldn't be drawn was an empty card on the main Fold (30 Dec 2026).
    @Test fun `a banner whose picture can't be drawn shows its name instead`() {
        val (pkg, item) = entry("dev.one.a", "One")
        compose.setContent {
            MarketFeatured(
                featured = listOf(item.copy(image = "assets/gone.webp")), packages = listOf(pkg), calm = false, onOpen = {},
                picture = { _, modifier -> androidx.compose.foundation.layout.Box(modifier.testTag("banner-picture")) },
                hasPicture = { false },
            )
        }
        compose.onNodeWithText("dev.one.a").assertIsDisplayed()
        // The banner is one tap target, so its parts are only in the unmerged tree.
        compose.onAllNodesWithTag("banner-picture", useUnmergedTree = true).assertCountEquals(0)
    }

    @Test fun `a banner whose picture draws shows only the picture`() {
        val (pkg, item) = entry("dev.one.a", "One")
        compose.setContent {
            MarketFeatured(
                featured = listOf(item.copy(image = "assets/here.webp")), packages = listOf(pkg), calm = false, onOpen = {},
                picture = { _, modifier -> androidx.compose.foundation.layout.Box(modifier.testTag("banner-picture")) },
                hasPicture = { it == "assets/here.webp" },
            )
        }
        compose.onNodeWithTag("banner-picture", useUnmergedTree = true).assertExists()
        assertTrue("the picture carries its own words", compose.onAllNodesWithTextSafe("dev.one.a").isEmpty())
    }
}

/** Reads the tree without failing when nothing matches, so a test can ask rather than assert. */
private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithTextSafe(text: String) =
    onAllNodes(androidx.compose.ui.test.hasText(text, substring = true)).fetchSemanticsNodes()
