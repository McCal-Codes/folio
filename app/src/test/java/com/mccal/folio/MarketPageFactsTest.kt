package com.mccal.folio

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.mccal.folio.market.AccessTool
import com.mccal.folio.market.Device
import com.mccal.folio.market.Section
import com.mccal.folio.market.SystemAccess
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The facts on a package page: which kind of phone it is for, the strip under its name, and the Information list. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h700dp")
class MarketPageFactsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `Works on names the phone, not its screens`() {
        assertEquals(R.string.market_works_on_foldables, worksOnLabel(setOf(Device.FOLDABLE)))
        assertEquals(R.string.market_works_on_phones, worksOnLabel(setOf(Device.PHONE)))
        assertEquals(R.string.market_works_on_both, worksOnLabel(Device.entries.toSet()))
    }

    @Test fun `every section has its own name`() {
        assertEquals(Section.entries.size, Section.entries.map(::sectionLabel).toSet().size)
    }

    @Test fun `a strip too wide for the cover scrolls to its last fact`() {
        compose.setContent { MarketFactStrip((1..5).map { PageFact("Label $it", "Value $it") }) }
        compose.onNodeWithText("Value 1").assertIsDisplayed()
        compose.onNodeWithText("Value 5").performScrollTo().assertIsDisplayed()
    }

    @Test fun `facts that fit share the width, and ones that don't end halfway through a cell`() {
        assertEquals(200f, factCellWidth(800f, 4), .01f)
        listOf(320f, 384f, 411f, 430f, 500f).forEach { width ->
            val cell = factCellWidth(width, 5)
            assertEquals("$width", .5f, (width / cell) % 1f, .01f)
            assertEquals("$width", true, cell >= 108f)
        }
    }

    @Test fun `larger text gets wider cells`() {
        assertEquals(true, factCellWidth(411f, 5, fontScale = 2f) >= 216f)
    }

    @Test fun `four facts share a phone's width when their longest word fits`() {
        // A phone's strip is about 395 dp: four cells of ~99 dp, under the old fixed 108 dp, cut "Source" to "Sou" (beta 10).
        assertEquals(395f / 4, factCellWidth(395f, 4, neededDp = 90f), .01f)
        assertEquals("a word that needs more makes the strip scroll", true, factCellWidth(395f, 4, neededDp = 120f) > 395f / 4)
        assertEquals("never narrower than the floor", 395f / 4.5f, factCellWidth(395f, 6, neededDp = 20f), .01f)
    }

    @Test fun `the summary of what changed is one whole sentence`() {
        assertEquals("Needs Folio 0.7.0.", firstSentence("Needs Folio 0.7.0. The rest is unchanged."))
        assertEquals("One line with no end", firstSentence(" One line with no end "))
        assertEquals("첨째。", firstSentence("첨째。둘째。"))
    }

    @Test fun `a page says what a package needs, and what it can use`() {
        val shown = mutableListOf<Pair<String, String>>()
        compose.setContent {
            listOf(null, SystemAccess(), SystemAccess(needs = setOf(AccessTool.ROOT, AccessTool.SHIZUKU)), SystemAccess(supports = setOf(AccessTool.ROOT)))
                .forEach { access -> accessFacts(access).forEach { shown += it.label to it.value } }
        }
        compose.runOnIdle { assertEquals(listOf("Needs" to "Shizuku or Root", "Works with" to "Root"), shown.distinct()) }
    }

    @Test fun `a chip types its word, and All clears it`() {
        var query by androidx.compose.runtime.mutableStateOf("shizuku")
        compose.setContent { MarketAccessChips(listOf("Shizuku", "Root"), query, { query = it }) }
        compose.onNodeWithTag("market-chip-Shizuku").assertIsSelected()
        compose.onNodeWithTag("market-chip-Root").performClick().assertIsSelected()
        compose.runOnIdle { assertEquals("Root", query) }
        compose.onNodeWithTag("market-chip-all").performClick().assertIsSelected()
        compose.runOnIdle { assertEquals("", query) }
    }

    @Test fun `each row of the list is one node with its label and value`() {
        var opened = false
        compose.setContent {
            MarketFactList(listOf(PageFact("Works on", "Foldables", tag = "works"), PageFact("Source", "Maya", tag = "source") { opened = true }))
        }
        compose.onNodeWithTag("works").assertTextContains("Works on").assertTextContains("Foldables")
        compose.onNodeWithTag("source").assertTextContains("Maya").performClick()
        compose.runOnIdle { assertEquals(true, opened) }
    }

    @Test fun `a page with more than one hero keeps every one, unless the look has it in the header`() {
        val blocks = listOf(
            com.mccal.folio.market.DepictionBlock.Hero("assets/a.webp"),
            com.mccal.folio.market.DepictionBlock.Hero("assets/b.webp"),
        )
        assertEquals(listOf("assets/a.webp", "assets/b.webp"), bodyHeroes(blocks, heroInHeader = false))
        assertEquals(emptyList<String>(), bodyHeroes(blocks, heroInHeader = true))
    }
}
