package com.mccal.folio

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Seen on a Fold on 30 Dec 2026, swiping from the last Home page into the App Library on the inner screen: the library came in as two
 * even halves, the A to Z half cut off at the pager's edge, then rearranged itself into its panes on the fold as it stopped, and the Home
 * page faded out at the left edge instead of sliding off. The library placed the fold from where it was drawn each frame. These lay out
 * the real unfolded workspace at the Fold8's inner size, with a book fold down the middle.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w932dp-h704dp-420dpi")
class LibrarySlideTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val icon = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
    private val apps = ('A'..'L').map { AppEntry("com.example.${it.lowercaseChar()}pp/.Main", "${it}pp", icon) }
    private val personal = AppProfile(0, "Personal", isPersonal = true, isWork = false, quiet = false, unlocked = true, available = true)
    private val state = LauncherState(loading = false, apps = apps, profiles = listOf(personal), homeSlots = List(HOME_CELLS) { null },
        libraryCategories = true)

    // As LauncherScreen lays out the Fold8's inner window: one Home page, the Side Bar dock beside the pager.
    private val width = 932f
    private val geometry = homeGeometry(width, 704f, LayoutPreset(), labels = true, foldAtCenter = true)
    private val pagerWidth = width - LayoutPreset().dockWidth - 28f
    private val panelWidth = width - geometry.homeWidth
    private val leftOrigin = expandedLeftPaneOrigin(width, geometry.homeWidth, geometry.gridWidth)

    /** Home page 0, then the App Library. */
    private val pager = PagerState(currentPage = 0) { 2 }

    private fun show() {
        assertTrue(geometry.expanded && !geometry.horizontalDock)
        val model = LauncherModel(compose.activity.application, readOnly = true)
        // WidgetController registers for activity results, which an activity allows only before it starts; this Home has no widgets.
        val widgets = WidgetController(Robolectric.buildActivity(ComponentActivity::class.java).create().get(), model)
        compose.setContent {
            val density = LocalDensity.current
            val motion = remember { with(density) { WorkspacePageMotion(0, 1, pagerWidth.dp.toPx(), (panelWidth - leftOrigin).dp.toPx()) } }
            val fold = with(density) { (width / 2).dp.roundToPx() }
            var pagerLeft by remember { mutableFloatStateOf(0f) }
            MaterialTheme {
                CompositionLocalProvider(LocalHinge provides Hinge(active = false, vertical = true, startPx = fold, endPx = fold)) {
                    // Measured as LauncherScreen measures its pager.
                    Box(Modifier.width(pagerWidth.dp).fillMaxHeight().onGloballyPositioned { pagerLeft = it.boundsInWindow().left }) {
                        HorizontalPager(pager, Modifier.fillMaxSize(), userScrollEnabled = false) { }
                        ExpandedWorkspace(nativePager = pager, motion = motion, firstHome = 0, leftPageContent = {}, visibleHomePages = 1,
                            panelWidth = panelWidth.dp, contentHeight = 704.dp, bottomSpace = 60.dp, geometry = geometry, state = state,
                            previewSlots = state.homeSlots, previewLeadingSlots = state.leadingSlots, previewWidgetPlacements = emptyList(),
                            appsById = apps.associateBy { it.id }, widgets = widgets, drag = HomeDragState(), target = null, insertionTarget = null,
                            libraryQuery = "", onLibraryQuery = {}, onLaunch = {}, onLaunchFrom = { _, _ -> }, onPinned = { _, _ -> },
                            onTurnOnWork = {}, onActions = {}, onWidget = {}, onFolder = {}, onEmptyWidget = {}, windowLeft = { pagerLeft },
                            onProblem = {})
                    }
                }
            }
        }
    }

    /** Puts the pager [position] of the way from the Home page (0) to the App Library (1), as a held swipe does. */
    private fun at(position: Float) {
        val page = kotlin.math.round(position).toInt()
        compose.runOnIdle { pager.requestScrollToPage(page, position - page) }
        compose.waitForIdle()
    }

    /** The widths the library lays out its categories pane and its A to Z pane at, in px (laid out, not as drawn). */
    private fun panes(): List<Int> = listOf("all-apps-list", "library-az-pane").map {
        compose.onNode(hasTestTag(it) and hasAnyAncestor(hasTestTag("library-page")), useUnmergedTree = true).fetchSemanticsNode().size.width
    }

    @Test fun `the App Library slides in already laid out as it rests`() {
        show()
        at(1f)
        val resting = panes()
        println("resting panes $resting px")
        assertTrue("the fold splits the resting library unevenly: $resting", resting[0] != resting[1])
        for (position in listOf(0f, .3f, .6f, .9f)) {
            at(position)
            assertEquals("the panes $position of the way in", resting, panes())
        }
    }

    @Test fun `the Home pages slide off the edge whole instead of fading out in the margin`() {
        show()
        val paneWidth = geometry.gridWidth + 16f
        // Each page where its right edge is halfway into the margin before the left page's place. Between Home pages a page there
        // is gone; on the way to the App Library it is still sliding off the edge, where the pager has slid it.
        for ((tag, start) in listOf("expanded-leading-home" to leftOrigin, "home-page-0" to panelWidth)) {
            at((start + paneWidth - leftOrigin / 2) / pagerWidth)
            val right = compose.onNode(hasTestTag(tag), useUnmergedTree = true).getBoundsInRoot().right.value
            assertEquals("$tag is where the pager has slid it", leftOrigin / 2, right, 1f)
        }
    }
}
