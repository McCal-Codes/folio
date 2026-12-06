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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The App Library's empty search, and the large letter shown while the A to Z index is scrubbed. */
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
}
