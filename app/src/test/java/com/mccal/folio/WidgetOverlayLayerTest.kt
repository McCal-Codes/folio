package com.mccal.folio

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.roundToInt

/**
 * The resize outline and Move Freely's overlay are drawn in Home's safe-area layer (inside its `windowInsetsPadding`), while the
 * widget's drop region is measured in root coordinates. The Fold cover (4 Dec 2026, candidate b50e96a9) showed the outline about
 * 103 px under the widget: the overlay subtracted Home's root origin, which sits above the safe area by the status bar and the
 * camera cutout. Laid out as Home lays it out, with the safe area inset or not and with edit mode's push or not, the outline must
 * cover the widget exactly.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class WidgetOverlayLayerTest {
    @get:Rule val compose = createComposeRule()

    private var safeTop by mutableIntStateOf(0)
    private var editPush by mutableIntStateOf(0)
    private var place by mutableStateOf<(HomeDragState, Rect) -> Rect>({ drag, bounds -> drag.inLayer(bounds) })

    /** A root, Home's safe-area layer inset by [safeTop] dp, and a widget pushed down [editPush] dp; the outline placed with [place]. */
    private fun layOut() {
        val drag = HomeDragState()
        compose.setContent {
            Box(Modifier.fillMaxSize().onGloballyPositioned { drag.rootBounds = it.boundsInRoot() }) {
                Box(Modifier.fillMaxSize().padding(top = safeTop.dp).homeOverlayLayer(drag)) {
                    Box(Modifier.offset(20.dp, (40 + editPush).dp).size(160.dp, 150.dp).dropRegion(drag, DropTarget.Widget(0)).testTag("widget"))
                    drag.regions[DropTarget.Widget(0)]?.bounds?.let { bounds ->
                        val at = place(drag, bounds)
                        Box(Modifier.offset { IntOffset(at.left.roundToInt(), at.top.roundToInt()) }.size(160.dp, 150.dp).testTag("outline"))
                    }
                }
            }
        }
    }

    /** How far below the widget the outline lands, in dp, once [change] has been applied. */
    private fun outlineMiss(change: () -> Unit): Float {
        compose.runOnIdle(change)
        compose.waitForIdle()
        val widget = compose.onNodeWithTag("widget").getBoundsInRoot()
        val outline = compose.onNodeWithTag("outline").getBoundsInRoot()
        assertEquals("left", widget.left.value, outline.left.value, .5f)
        return outline.top.value - widget.top.value
    }

    @Test fun `the outline covers the widget with edit mode on and off, under a status bar and cutout or not`() {
        layOut()
        for (top in listOf(0, 40)) for (push in listOf(0, 43)) {
            assertEquals("safe area $top dp, edit push $push dp", 0f, outlineMiss { safeTop = top; editPush = push }, .5f)
        }
    }

    @Test fun `Home's root origin misses by the safe area's inset, which is what the cover showed`() {
        // What 68396337 did: right only where the safe area starts at Home's root (the emulator with its status bar hidden).
        place = { drag, bounds -> bounds.translate(-drag.rootOrigin) }
        layOut()
        assertEquals(0f, outlineMiss { safeTop = 0; editPush = 43 }, .5f)
        assertEquals(40f, outlineMiss { safeTop = 40 }, .5f)
    }
}
