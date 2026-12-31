package com.mccal.folio

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput

/** Opens customization through the same narrow background margin used on a packed Home page. */
internal fun ComposeTestRule.openHomeCustomization(page: Int? = null) {
    val margin = page?.let { onNodeWithTag("home-options-margin-$it") }
        ?: (-1..20).firstNotNullOfOrNull { candidate ->
            onNodeWithTag("home-options-margin-$candidate").takeIf {
                runCatching { it.assertIsDisplayed() }.isSuccess
            }
        }
        ?: error("No visible Home options margin")
    fun longPress() {
        margin.performTouchInput {
            down(Offset(center.x, center.y))
            advanceEventTime(750)
            up()
        }
        waitForIdle()
    }
    fun optionsShown() = onAllNodesWithTag("empty-space-customize").fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
    // The first long press starts edit mode, as on an iPhone; in edit mode a second one opens the Home options.
    longPress()
    if (!optionsShown()) longPress()
    waitUntil(5_000) { optionsShown() }
    onNodeWithTag("empty-space-customize").performClick()
}

/**
 * Shows Home's page dots, which a test taps to change pages, and returns the strip's choice to put back after. The strip
 * shows the Search pill unless someone picked the dots (HomeStrip.SEARCH is the default), so a test can't count on them.
 */
internal fun LauncherModel.showPageDots(): HomeStrip = state.value.homeStrip.also { setHomeStrip(HomeStrip.DOTS) }
