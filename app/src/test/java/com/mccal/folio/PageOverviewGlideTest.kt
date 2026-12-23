package com.mccal.folio

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A page moved in the page overview glides from where it was to its new place, instead of the grid redrawing in its new order in one
 * frame; with Reduce Motion it is there at once. Read from where each tile is drawn (its bounds include the drawing's offset).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PageOverviewGlideTest {
    @get:Rule val compose = createComposeRule()

    private val moves = mutableListOf<Pair<Int, Int>>()
    private val later = ApplicationProvider.getApplicationContext<android.content.Context>().getString(R.string.move_page_later)

    private fun show(reduceMotion: Boolean) = compose.setContent {
        CompositionLocalProvider(LocalReduceMotion provides reduceMotion) {
            PageOverview(layout = HomeLayout(List(HOME_CELLS) { null }, List(4) { null }, minPages = 3), hidden = emptySet(), appRows = 6,
                currentPage = 0, canUndo = false, onMove = { from, to -> moves += from to to }, onSetHidden = { _, _ -> true },
                onAddPage = { -1 }, onRemoveLast = { false }, onUndo = {}, onOpen = {}, onDone = {})
        }
    }

    private fun drawnAt(page: Int): Offset = compose.onNodeWithTag("page-thumb-$page").fetchSemanticsNode().boundsInRoot.topLeft

    private fun moveFirstLater() = compose.runOnUiThread {
        compose.onNodeWithTag("page-thumb-0").fetchSemanticsNode().config[SemanticsActions.CustomActions]
            .first { it.label == later }.action()
    }

    @Test fun `a moved page glides from its old place to its new one`() {
        show(reduceMotion = false)
        compose.waitForIdle()
        val first = drawnAt(0); val second = drawnAt(1)
        compose.mainClock.autoAdvance = false
        moveFirstLater()
        compose.pass(16)
        assertEquals(listOf(0 to 1), moves)
        // A frame in, the tile now in second place is still drawn near the first place, where the page came from.
        val early = drawnAt(1)
        assertTrue("still near where it came from: $early, from $first to $second",
            (early - first).getDistance() < (early - second).getDistance())
        compose.pass(1500)
        // Settled: the two tiles stand as they did before (the grid as a whole can sit lower once the status line says what moved).
        assertEquals(second - first, drawnAt(1) - drawnAt(0))
    }

    @Test fun `with Reduce Motion a moved page is in its new place at once`() {
        show(reduceMotion = true)
        compose.waitForIdle()
        val first = drawnAt(0); val second = drawnAt(1)
        compose.mainClock.autoAdvance = false
        moveFirstLater()
        compose.pass(16)
        assertEquals(listOf(0 to 1), moves)
        assertEquals(second - first, drawnAt(1) - drawnAt(0))
    }
}
