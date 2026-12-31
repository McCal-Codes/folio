package com.mccal.folio

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Home's page dots as one control, as on iPhone: a tap steps a page, TalkBack reads one adjustable stop. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class HomePageControlTest {
    @get:Rule val compose = createComposeRule()

    private var page by mutableIntStateOf(1)

    /** The bottom controls as LauncherScreen lays them out: Discover, the page control, All apps page. */
    private fun show(pages: Int = 4) = compose.setContent {
        Row {
            IconButton({}, Modifier.size(FolioTouch.MIN.dp)) { Icon(Icons.Rounded.Explore, "Discover") }
            HomePageControl(pages, pages, page, onPage = { page = it }, onLongPress = {}, modifier = Modifier.weight(1f, fill = false)) {
                Row { repeat(pages) { Box(Modifier.size(PAGE_DOT_PITCH.dp)) } }
            }
            IconButton({}, Modifier.size(FolioTouch.MIN.dp)) { Icon(Icons.Rounded.Explore, "All apps page") }
        }
    }

    @Test fun `TalkBack reads three stops, the scrubber with its page`() {
        show()
        val stops = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ContentDescription)).fetchSemanticsNodes()
        assertEquals(listOf("Discover", "Page scrubber", "All apps page"), stops.map { it.config[SemanticsProperties.ContentDescription].single() })
        compose.onAllNodesWithContentDescription("Page scrubber").assertCountEquals(1)
        val control = compose.onNodeWithTag("home-page-control").fetchSemanticsNode().config
        assertEquals("Home page 2 of 4", control[SemanticsProperties.StateDescription])
        assertEquals(1f, control[SemanticsProperties.ProgressBarRangeInfo].current, 0f)
    }

    @Test fun `setting its progress changes the page`() {
        show()
        compose.onNodeWithTag("home-page-control").performSemanticsAction(SemanticsActions.SetProgress) { it(3f) }
        compose.runOnIdle { assertEquals(3, page) }
        compose.onNodeWithTag("home-page-control").performSemanticsAction(SemanticsActions.SetProgress) { it(0f) }
        compose.runOnIdle { assertEquals(0, page) }
    }

    @Test fun `it grows to 240 dp, and a tap beside the current dot steps one page, on it nothing`() {
        show()
        val control = compose.onNodeWithTag("home-page-control").assertWidthIsEqualTo(PAGE_CONTROL_MAX.dp)
        // Four dots of 28 dp, centered in 240: page 2's dot runs from 92 to 120 dp.
        control.performTouchInput { click(androidx.compose.ui.geometry.Offset(106.dp.toPx(), centerY)) }
        compose.runOnIdle { assertEquals(1, page) }
        control.performTouchInput { click(androidx.compose.ui.geometry.Offset(width - 4.dp.toPx(), centerY)) }
        compose.runOnIdle { assertEquals(2, page) }
        control.performTouchInput { click(androidx.compose.ui.geometry.Offset(4.dp.toPx(), centerY)) }
        compose.runOnIdle { assertEquals(1, page) }
    }

    @Test fun `a tap never leaves the pages`() {
        assertNull(pageControlTap(x = 0f, width = 240f, pitch = 28f, pages = 4, current = 0))
        assertNull(pageControlTap(x = 239f, width = 240f, pitch = 28f, pages = 4, current = 3))
        assertNull(pageControlTap(x = 100f, width = 240f, pitch = 28f, pages = 4, current = 1))
        assertEquals(0, pageControlTap(x = 91f, width = 240f, pitch = 28f, pages = 4, current = 1))
        assertEquals(2, pageControlTap(x = 121f, width = 240f, pitch = 28f, pages = 4, current = 1))
    }
}
