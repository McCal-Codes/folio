package com.mccal.folio

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipe
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The Market console: what it keeps, what each state offers, and what TalkBack and Reduce Motion get. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class MarketConsoleTest {
    @get:Rule val compose = createComposeRule()

    private fun running(): MarketConsole = MarketConsole.start("Making 2 changes")
        .step(MarketConsole.Stage.DOWNLOAD, "Downloading 1 of 1: Blur Kit", 0f)
        .line("The checksum matches.", MarketConsole.Kind.OK)
        .step(MarketConsole.Stage.APPLY, "1 of 2: Old Labels", .5f)

    @Test fun `a step is the line under the title and a line in the log`() {
        val c = running()
        assertEquals("1 of 2: Old Labels", c.now)
        assertEquals(MarketConsole.Stage.APPLY, c.stage)
        assertEquals(MarketConsole.Kind.STEP, c.lines.last().kind)
        assertTrue(c.running)
    }

    @Test fun `the strip and the bar only move forward, so nothing flicks back and forth`() {
        val c = MarketConsole.start("Making 2 changes")
            .step(MarketConsole.Stage.DOWNLOAD, "Downloading 1 of 2: A", 0f)
            .let { it.copy(stage = it.forward(MarketConsole.Stage.CHECK)) }
            .step(MarketConsole.Stage.DOWNLOAD, "Downloading 2 of 2: B", .25f)
            .step(MarketConsole.Stage.DOWNLOAD, "Downloading 2 of 2: B", .1f)
        assertEquals(MarketConsole.Stage.CHECK, c.stage)
        assertEquals(.25f, c.progress)
        assertEquals("Downloading 2 of 2: B", c.now)
    }

    @Test fun `stopping keeps the stage it stopped in, and finishing fills the bar`() {
        val stopped = running().stopped("Nothing changed", "Glass Dock couldn't go on")
        assertEquals(MarketConsole.Stage.APPLY, stopped.stage)
        assertEquals(MarketConsole.State.STOPPED, stopped.state)
        assertFalse(stopped.running)
        val done = running().finished("2 changes made")
        assertEquals(MarketConsole.Stage.DONE, done.stage)
        assertEquals(1f, done.progress)
        assertEquals(null, done.now)
    }

    @Test fun `the log keeps the newest lines and never grows without end`() {
        var c = MarketConsole.start("Making 1 change")
        repeat(MarketConsole.MAX_LINES + 50) { c = c.line("line $it") }
        assertEquals(MarketConsole.MAX_LINES, c.lines.size)
        assertEquals("line ${MarketConsole.MAX_LINES + 49}", c.lines.last().text)
    }

    @Test fun `Copy Log is the title, the step and every line, in order`() {
        assertEquals(
            "Making 2 changes\n1 of 2: Old Labels\nDownloading 1 of 1: Blur Kit\nThe checksum matches.\n1 of 2: Old Labels",
            running().text(),
        )
    }

    @Test fun `while it runs, Hide is the only way out and Working can't be pressed`() {
        var hidden = 0
        compose.setContent { MarketConsoleSheet(running(), canUndo = false, backToReview = false, onHide = { hidden++ }, onCopy = {}, onUndo = {}, onBackToReview = {}) }
        compose.onNodeWithTag("market-console-working").assertIsNotEnabled()
        compose.onNodeWithTag("market-console-copy").assertDoesNotExist()
        compose.onNodeWithTag("market-console-undo").assertDoesNotExist()
        compose.onNodeWithTag("market-console-hide").performClick()
        assertEquals(1, hidden)
    }

    @Test fun `TalkBack hears the title and step as one polite heading, and the strip as one sentence`() {
        compose.setContent { MarketConsoleSheet(running(), canUndo = false, backToReview = false, onHide = {}, onCopy = {}, onUndo = {}, onBackToReview = {}) }
        compose.onNodeWithTag("market-console-title")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        compose.onNodeWithContentDescription("Download, done, Check, done, Apply, in progress, Done, not yet").assertIsDisplayed()
    }

    @Test fun `done offers Copy Log, Undo and Done`() {
        var copied = 0
        var undone = 0
        val done = running().finished("2 changes made")
        compose.setContent { MarketConsoleSheet(done, canUndo = true, backToReview = false, onHide = {}, onCopy = { copied++ }, onUndo = { undone++ }, onBackToReview = {}) }
        compose.onNodeWithText("2 changes made").assertIsDisplayed()
        compose.onNodeWithTag("market-console-copy").performClick()
        compose.onNodeWithTag("market-console-undo").performClick()
        compose.onNodeWithTag("market-console-done").assertIsDisplayed()
        assertEquals(1, copied)
        assertEquals(1, undone)
        compose.onNodeWithContentDescription("Download, done, Check, done, Apply, done, Done, done").assertIsDisplayed()
    }

    @Test fun `done with nothing left to undo has no Undo`() {
        compose.setContent { MarketConsoleSheet(running().finished("2 changes made"), canUndo = false, backToReview = false, onHide = {}, onCopy = {}, onUndo = {}, onBackToReview = {}) }
        compose.onNodeWithTag("market-console-undo").assertDoesNotExist()
    }

    @Test fun `a queue that stopped goes back to Review, and the strip says where it stopped`() {
        var reviewed = 0
        val stopped = running().line("the launcher refused that change", MarketConsole.Kind.ERROR).stopped("Nothing changed", "Old Labels couldn't go on")
        compose.setContent { MarketConsoleSheet(stopped, canUndo = false, backToReview = true, onHide = {}, onCopy = {}, onUndo = {}, onBackToReview = { reviewed++ }) }
        compose.onNodeWithText("Nothing changed").assertIsDisplayed()
        compose.onNodeWithText("the launcher refused that change").assertIsDisplayed()
        compose.onNodeWithTag("market-console-done").assertDoesNotExist()
        compose.onNodeWithTag("market-console-review").performClick()
        assertEquals(1, reviewed)
        compose.onNodeWithContentDescription("Download, done, Check, done, Apply, stopped here, Done, not yet").assertIsDisplayed()
    }

    @Test fun `Done is finished with the log, which is not the same as hiding it`() {
        var hidden = 0
        var closed = 0
        compose.setContent {
            MarketConsoleSheet(running().finished("2 changes made"), canUndo = false, backToReview = false, onHide = { hidden++ }, onDone = { closed++ }, onCopy = {}, onUndo = {}, onBackToReview = {})
        }
        compose.onNodeWithTag("market-console-done").performClick()
        assertEquals(1, closed)
        assertEquals(0, hidden)
    }

    @Test fun `a rollback that couldn't put everything back never says nothing changed`() {
        assertEquals(R.string.market_console_nothing_changed, stoppedTitle(emptyList()))
        assertEquals(R.string.market_console_not_all_back, stoppedTitle(listOf("Glass Dock")))
    }

    @Test fun `a log hidden before it finished stays offered until it is closed or the next job starts`() {
        val finished = MarketConsole.start("Making 1 change").finished("1 change made")
        try {
            MarketWork.batch("dev.test.one", "failed") { put ->
                put(MarketConsole.start("Making 1 change"))
                MarketWork.consoleShown = false // Hidden while it ran.
                put(finished)
                MarketSession.BatchEnd.NotDone("test")
            }
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            assertFalse(MarketWork.busy)
            assertEquals(finished, MarketWork.hiddenLog)
            MarketWork.consoleShown = true
            assertEquals("open, it is not hidden", null, MarketWork.hiddenLog)
            MarketWork.consoleShown = false
            MarketWork.closeConsole()
            assertEquals(null, MarketWork.hiddenLog)
            assertEquals(null, MarketWork.console)
        } finally {
            MarketWork.takenBatch()
            MarketWork.closeConsole()
        }
    }

    @Test fun `under Reduce Motion the log still shows the newest line`() {
        var c = MarketConsole.start("Making 1 change")
        repeat(80) { c = c.line("line $it") }
        compose.setContent {
            CompositionLocalProvider(LocalReduceMotion provides true) {
                MarketConsoleSheet(c, canUndo = false, backToReview = false, onHide = {}, onCopy = {}, onUndo = {}, onBackToReview = {})
            }
        }
        compose.onNodeWithText("line 79").assertIsDisplayed()
    }

    private fun shown(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() &&
        runCatching { compose.onNodeWithText(text).assertIsDisplayed() }.isSuccess

    private fun sheet(start: MarketConsole): (MarketConsole) -> Unit {
        var c by mutableStateOf(start)
        compose.setContent {
            MarketConsoleSheet(c, canUndo = false, backToReview = false, onHide = {}, onCopy = {}, onUndo = {}, onBackToReview = {})
        }
        return { c = it; compose.waitForIdle() }
    }

    @Test fun `at the bottom, the log follows each new line and offers no Latest`() {
        var c = MarketConsole.start("Making 1 change")
        repeat(80) { c = c.line("line $it") }
        val show = sheet(c)
        assertTrue(shown("line 79"))
        c = c.line("line 80"); show(c)
        assertTrue("the newest line is in view", shown("line 80"))
        compose.onNodeWithTag("market-console-latest").assertDoesNotExist()
    }

    @Test fun `scrolled back, the reader keeps their place, and Latest takes them to the newest line`() {
        var c = MarketConsole.start("Making 1 change")
        repeat(80) { c = c.line("line $it") }
        val show = sheet(c)
        repeat(4) { compose.onNodeWithTag("market-console-log").performTouchInput { swipeDown() } }
        compose.waitForIdle()
        repeat(3) { c = c.line("new $it"); show(c) }
        assertFalse("new lines don't pull the log down", shown("new 2"))
        assertFalse("still where the reader left it", shown("line 79"))
        compose.onNodeWithTag("market-console-latest").assertIsDisplayed().performClick()
        compose.waitForIdle()
        assertTrue(shown("new 2"))
        compose.onNodeWithTag("market-console-latest").assertDoesNotExist()
        // And it follows again from there.
        c = c.line("after"); show(c)
        assertTrue(shown("after"))
    }

    @Test fun `scrolling back down to the bottom by hand starts following again`() {
        var c = MarketConsole.start("Making 1 change")
        repeat(80) { c = c.line("line $it") }
        val show = sheet(c)
        compose.onNodeWithTag("market-console-log").performTouchInput { swipeDown() }
        compose.waitForIdle()
        repeat(40) { compose.onNodeWithTag("market-console-log").performTouchInput { swipe(Offset(width * .2f, height * .8f), Offset(width * .2f, height * .1f)) } }
        compose.waitForIdle()
        assertTrue("back at the bottom", shown("line 79"))
        compose.onNodeWithTag("market-console-latest").assertDoesNotExist()
        c = c.line("after"); show(c)
        assertTrue(shown("after"))
    }

    @Test fun `only the bottom follows`() {
        assertTrue(consoleFollows(atBottom = true, readerDragging = false))
        assertFalse(consoleFollows(atBottom = false, readerDragging = false))
    }

    // A line arriving mid-drag scrolled the log to it and took the reader's place away.
    @Test fun `nothing follows while the reader has hold of the log`() {
        assertFalse(consoleFollows(atBottom = true, readerDragging = true))
        assertFalse(consoleFollows(atBottom = false, readerDragging = true))
    }
}
