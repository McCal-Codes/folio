package com.mccal.folio

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.compose.ui.test.onAllNodesWithTag
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** An entry of What to Test opens and closes over a moment (SettingsReveal), and its answers are there once it has opened. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WhatToTestRevealTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `an entry's steps and answers open and close smoothly`() {
        // The shipped list, whatever version this test build carries: the page's motion is what is checked here.
        val list = WhatToTest.load(ApplicationProvider.getApplicationContext())!!
        val item = list.items.first()
        compose.setContent { WhatToTestPage(onOpenSetup = {}, shipped = list) }
        compose.waitForIdle()
        compose.onNodeWithTag("what-to-test-worked").assertDoesNotExist()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText(item.title).performClick()
        // Opening: its answers are there, growing in, well before the reveal could have finished.
        val took = compose.passUntil(400) { compose.onAllNodesWithTag("what-to-test-worked").fetchSemanticsNodes().isNotEmpty() }
        assertTrue("The answers took $took ms to appear", took < 200)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.onNodeWithTag("what-to-test-worked").assertExists()
        compose.onNodeWithText(item.title).performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("what-to-test-worked").assertDoesNotExist()
    }
}
