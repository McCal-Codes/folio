package com.mccal.folio

import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The App Library's empty notes and empty search, its lists with the keyboard up, and the large letter shown while the A to Z index
 * is scrubbed.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class LibraryRailAndSearchTest {
    @get:Rule val compose = createComposeRule()

    private val icon = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
    private fun app(name: String, work: Boolean = false) = AppEntry("com.example.${name.lowercase()}/.Main", name, icon,
        isWork = work, userSerial = if (work) 10 else 0)
    private val personal = AppProfile(0, "Personal", isPersonal = true, isWork = false, quiet = false, unlocked = true, available = true)
    private fun workProfile(available: Boolean) = AppProfile(10, "Work", isPersonal = false, isWork = true, quiet = !available,
        unlocked = available, available = available)

    private var query by mutableStateOf("")

    private fun show(state: LauncherState) = compose.setContent { AppLibrary(state, query, { query = it }, {}, { _, _ -> }, {}) }

    private fun library(vararg apps: AppEntry, workAvailable: Boolean? = null) = LauncherState(loading = false, apps = apps.toList(),
        profiles = listOfNotNull(personal, workAvailable?.let(::workProfile)), libraryCategories = false)

    // The view the library is drawn in, and the window's height in pixels, for raising a keyboard over it.
    private var view: android.view.View? = null
    private var windowHeight = 0

    private fun showWatched(state: LauncherState) = compose.setContent {
        view = androidx.compose.ui.platform.LocalView.current
        windowHeight = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height
        AppLibrary(state, query, { query = it }, {}, { _, _ -> }, {})
    }

    /** Raises a keyboard [heightDp] tall the way Android reports one, as an inset off the window's bottom edge. Returns its top, in pixels. */
    private fun raiseKeyboard(heightDp: Int): Float {
        val keyboard = with(compose.density) { heightDp.dp.roundToPx() }
        compose.runOnIdle {
            ViewCompat.dispatchApplyWindowInsets(view!!, WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, keyboard))
                .setVisible(WindowInsetsCompat.Type.ime(), true).build())
        }
        compose.waitForIdle()
        return (windowHeight - keyboard).toFloat()
    }

    /** Where [text]'s middle is across the list, against the middle of the list's rows (left of the 48 dp letter index). */
    private fun offCenter(text: String): Float {
        val note = compose.onNodeWithText(text).fetchSemanticsNode().boundsInRoot
        val list = compose.onNodeWithTag("all-apps-list").fetchSemanticsNode().boundsInRoot
        val rows = list.width - with(compose.density) { FolioTouch.MIN.dp.toPx() }
        return (note.left + note.right) / 2f - (list.left + rows / 2f)
    }

    @Test fun `a search that finds nothing offers to clear it, and typing carries on`() {
        show(library(app("Maps")))
        compose.onNodeWithTag("library-search").performClick()
        compose.onNodeWithTag("library-search").performTextInput("zzz")
        compose.onNodeWithText("No apps found").assertIsDisplayed()
        compose.onNodeWithTag("library-search-work").assertDoesNotExist()
        compose.onNodeWithTag("library-search-clear").performClick()
        compose.runOnIdle { assertEquals("", query) }
        compose.onNodeWithTag("library-search").assertIsFocused()
        compose.onNodeWithText("Maps").assertIsDisplayed()
    }

    @Test fun `a search that finds nothing can move to the Work apps with the same words`() {
        show(library(app("Maps"), app("Slack", work = true), workAvailable = true))
        compose.onNodeWithTag("library-search").performClick()
        compose.onNodeWithTag("library-search").performTextInput("Sla")
        compose.onNodeWithText("Slack").assertDoesNotExist()
        compose.onNodeWithTag("library-search-work").performClick()
        compose.onNodeWithText("Slack").assertIsDisplayed()
        compose.onNodeWithText("Work").assertIsSelected()
        compose.onNodeWithTag("library-search").assertIsFocused()
        compose.runOnIdle { assertEquals("Sla", query) }
        compose.onNodeWithTag("library-search-work").assertDoesNotExist()
    }

    @Test fun `Work that is paused is not offered`() {
        query = "zzz"
        show(library(app("Maps"), app("Slack", work = true), workAvailable = false))
        compose.onNodeWithTag("library-search-clear").assertIsDisplayed()
        compose.onNodeWithTag("library-search-work").assertDoesNotExist()
    }

    /**
     * Reported on 0.6.9 and seen on a Fold8 on the beta 8 candidate: scroll the library, go to Home, come back, and it opened
     * part-way down. Home had cleared the place, but the library was still built beside the last Home page and kept its scroll.
     */
    @Test fun `a visit that ends sends a library that is still built back to the top`() {
        val place = LibraryPlace()
        val state = library(*('A'..'Z').map { app("${it}pp") }.toTypedArray())
        compose.setContent { AppLibrary(state, query, { query = it }, {}, { _, _ -> }, {}, place = place) }
        compose.onNodeWithText("App").assertIsDisplayed()
        compose.onNodeWithTag("all-apps-list").performTouchInput { swipeUp() }
        compose.onNodeWithText("App").assertDoesNotExist()
        compose.runOnIdle { assertTrue("the place follows the scroll", place.index > 0) }
        compose.runOnIdle { place.clear() } // as Home does when the pager settles on another page
        compose.onNodeWithText("App").assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, place.index) }
    }

    /** A fold builds the library again with the same place and no visit ending: that must still keep the scroll. */
    @Test fun `a library built again mid-visit keeps its place`() {
        val place = LibraryPlace()
        val state = library(*('A'..'Z').map { app("${it}pp") }.toTypedArray())
        var built by mutableStateOf(0)
        compose.setContent { androidx.compose.runtime.key(built) { AppLibrary(state, query, { query = it }, {}, { _, _ -> }, {}, place = place) } }
        compose.onNodeWithTag("all-apps-list").performTouchInput { swipeUp() }
        val kept = compose.runOnIdle { place.index }
        assertTrue(kept > 0)
        compose.runOnIdle { built++ }
        compose.onNodeWithText("App").assertDoesNotExist()
        compose.runOnIdle { assertEquals(kept, place.index) }
    }

    @Test fun `scrubbing the index shows the letter beside it until the finger lifts`() {
        show(library(*('A'..'Z').map { app("${it}pp") }.toTypedArray()))
        val index = compose.onNodeWithTag("library-letter-index")
        compose.onNodeWithTag("library-letter-bubble", useUnmergedTree = true).assertDoesNotExist()
        index.performTouchInput { down(Offset(centerX, 1f)); moveTo(Offset(centerX, height * .5f)) }
        val bubble = compose.onNodeWithTag("library-letter-bubble", useUnmergedTree = true)
        bubble.assertIsDisplayed()
        val shown = bubble.fetchSemanticsNode().config[SemanticsProperties.Text].joinToString("") { it.text }
        val marked = index.fetchSemanticsNode().config[SemanticsProperties.StateDescription]
        assertTrue("middle of the alphabet, not $shown", shown in listOf("L", "M", "N", "O"))
        assertEquals(shown, marked)
        // Clear of the thumb: wholly to the list side of the strip.
        assertTrue(bubble.fetchSemanticsNode().boundsInRoot.right < index.fetchSemanticsNode().boundsInRoot.left)
        index.performTouchInput { up() }
        compose.onNodeWithTag("library-letter-bubble", useUnmergedTree = true).assertDoesNotExist()
    }

    /** Found in a sweep on 31 Dec 2026: "Loading apps" and "No apps found" sat at the start, while the other empty notes are centered. */
    @Test fun `still loading and nothing to show are centered like the other empty notes`() {
        var state by mutableStateOf(LauncherState(loading = true, libraryCategories = false))
        compose.setContent { AppLibrary(state, query, { query = it }, {}, { _, _ -> }, {}) }
        val px = with(compose.density) { 1.dp.toPx() }
        val loading = org.robolectric.RuntimeEnvironment.getApplication().getString(R.string.loading_apps)
        assertEquals("$loading, across the list", 0f, offCenter(loading), px)
        compose.runOnIdle { state = library() }
        assertEquals("No apps found, across the list", 0f, offCenter("No apps found"), px)
    }

    /** Found in a sweep on 31 Dec 2026: a paused Work profile with nothing listed said "No apps found" under its own note. */
    @Test fun `a paused Work profile with nothing to browse says why, once`() {
        show(library(app("Maps"), workAvailable = false))
        compose.onNodeWithText("Work").performClick()
        compose.onNodeWithText("Work apps are paused").assertIsDisplayed()
        compose.onNodeWithTag("turn-on-work").assertIsDisplayed()
        compose.onNodeWithText("No apps found").assertDoesNotExist()
        // A search that finds nothing still says so, with its way back.
        compose.onNodeWithTag("library-search").performClick()
        compose.onNodeWithTag("library-search").performTextInput("zzz")
        compose.onNodeWithText("No apps found").assertIsDisplayed()
        compose.onNodeWithTag("library-search-clear").assertIsDisplayed()
    }

    /** Found in a sweep on 31 Dec 2026: unfolded, the search results ran on under the keyboard, so the last of them could not be reached. */
    @Config(qualifiers = "w932dp-h704dp")
    @Test fun `wide search results scroll up clear of the keyboard`() {
        val names = ('A'..'Z').flatMap { letter -> (1..3).map { "${letter}pp $it" } }
        showWatched(library(*names.map { app(it) }.toTypedArray()).copy(libraryCategories = true))
        compose.onNodeWithTag("library-search").performClick()
        compose.onNodeWithTag("library-search").performTextInput("pp")
        compose.onNodeWithTag("library-az-pane").assertDoesNotExist() // the wide results, not the split A to Z
        val keyboardTop = raiseKeyboard(300)
        val list = compose.onNodeWithTag("all-apps-list")
        assertTrue("the results end where the keyboard starts", list.fetchSemanticsNode().boundsInWindow.bottom <= keyboardTop + 1f)
        repeat(8) { list.performTouchInput { swipeUp() } }
        val last = compose.onNodeWithText(names.last()).fetchSemanticsNode().boundsInWindow
        assertTrue("the last result is above the keyboard (${last.bottom} against $keyboardTop)", last.bottom <= keyboardTop)
    }

    /** The A to Z list made its own room for the keyboard before; that room is now shared with every library list, so it must still be there. */
    @Test fun `the A to Z list and its index end above the keyboard`() {
        showWatched(library(*('A'..'Z').map { app("${it}pp") }.toTypedArray()))
        val keyboardTop = raiseKeyboard(300)
        val index = compose.onNodeWithTag("library-letter-index")
        assertTrue("the index ends where the keyboard starts", index.fetchSemanticsNode().boundsInWindow.bottom <= keyboardTop + 1f)
        // The tag is on the list and its room together, so swipe where the rows still show, above the keys.
        repeat(8) { compose.onNodeWithTag("all-apps-list").performTouchInput { swipeUp(startY = height * .4f, endY = 0f) } }
        val last = compose.onNodeWithText("Zpp").fetchSemanticsNode().boundsInWindow
        assertTrue("the last app is above the keyboard (${last.bottom} against $keyboardTop)", last.bottom <= keyboardTop)
    }
}
