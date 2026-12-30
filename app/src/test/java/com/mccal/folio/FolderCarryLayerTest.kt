package com.mccal.folio

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Beta 9 on the dev Fold's inner screen: an app carried out of an open folder was drawn about 86 by 76 px up and left of the
 * finger, while the drop went where the finger was. Home steps back to 94% while a folder is open (FolderOpening), and it stayed
 * stepped back for the whole carry. The folder panel hands Home the finger in root coordinates (where it is on screen), and the
 * drop regions are measured there too, so the drop followed the finger; the copy was placed as if Home were full size. Laid out
 * as Home lays it out (a scaled root, the safe-area layer inside it, a cell to drop on), the copy must sit on the finger.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w832dp-h750dp-420dpi")
class FolderCarryLayerTest {
    @get:Rule val compose = createComposeRule()

    private var homeScale by mutableFloatStateOf(1f)
    private var safeTop by mutableIntStateOf(0)
    private var carry by mutableStateOf<(HomeDragState, Offset, Float) -> Offset>({ drag, pointer, scale -> drag.inLayer(pointer, scale) })

    /** A cell low on the right, where the dev Fold's drop was, and a 66 dp copy centered with [carry] on a finger over the cell. */
    private fun layOut() {
        val drag = HomeDragState()
        compose.setContent {
            Box(Modifier.fillMaxSize().graphicsLayer { scaleX = homeScale; scaleY = homeScale }
                .onGloballyPositioned { drag.rootBounds = it.boundsInRoot() }) {
                Box(Modifier.fillMaxSize().padding(top = safeTop.dp).homeOverlayLayer(drag)) {
                    Box(Modifier.offset(560.dp, 520.dp).size(80.dp).dropRegion(drag, DropTarget.Home(13)).testTag("cell"))
                    drag.regions[DropTarget.Home(13)]?.bounds?.let { cell ->
                        // The finger as the folder panel reports it: the cell's middle on screen, in root coordinates.
                        Box(Modifier.offset { val c = carry(drag, cell.center, homeScale)
                            IntOffset((c.x - 33.dp.toPx()).roundToInt(), (c.y - 33.dp.toPx()).roundToInt()) }.size(66.dp).testTag("copy"))
                    }
                }
            }
        }
    }

    /** How far the copy's middle lands from the finger (the cell's middle), in dp on screen, once [change] has been applied. */
    private fun miss(change: () -> Unit): Offset {
        compose.runOnIdle(change)
        compose.waitForIdle()
        val cell = compose.onNodeWithTag("cell").getBoundsInRoot()
        val copy = compose.onNodeWithTag("copy").getBoundsInRoot()
        return Offset(((copy.left + copy.right) / 2 - (cell.left + cell.right) / 2).value, ((copy.top + copy.bottom) / 2 - (cell.top + cell.bottom) / 2).value)
    }

    @Test fun `the carried copy sits on the finger while Home is stepped back, under a status bar and cutout or not`() {
        layOut()
        for (scale in listOf(1f, .97f, .94f)) for (top in listOf(0, 40)) {
            val off = miss { homeScale = scale; safeTop = top }
            assertEquals("Home at $scale, safe area $top dp: x", 0f, off.x, .5f)
            assertEquals("Home at $scale, safe area $top dp: y", 0f, off.y, .5f)
        }
    }

    /**
     * What a carry really does: only Home's scale changes, step by step as the panel fades, with nothing laid out again. The drop
     * region and the layer's origin are measured when they are positioned; if a scale alone did not measure them again, both would
     * stay where Home was stepped back and the copy would drift off the finger as Home comes forward.
     */
    @Test fun `the copy stays on the finger while only Home's scale changes, as it does during the fade`() {
        safeTop = 40
        layOut()
        for (scale in listOf(.94f, .95f, .97f, .99f, 1f, .94f)) {
            val off = miss { homeScale = scale }
            assertEquals("Home at $scale, scale alone: x", 0f, off.x, .5f)
            assertEquals("Home at $scale, scale alone: y", 0f, off.y, .5f)
        }
    }

    @Test fun `ignoring the step back puts the copy up and left of the finger, which is what the dev Fold showed`() {
        carry = { drag, pointer, _ -> drag.inLayer(pointer) }
        layOut()
        assertEquals(0f, miss { homeScale = 1f }.x, .5f)
        val off = miss { homeScale = .94f; safeTop = 40 }
        assertTrue("up and left by tens of dp: $off", off.x < -15f && off.y < -15f && abs(off.x) < 60f)
    }

    @Test fun `Home comes forward and the folder's tile comes back as the panel fades for a carry`() {
        // The panel is fully open (appear 1); carrying an app past its edge fades it (carryFade 1 to 0).
        for ((fade, scale) in listOf(1f to .94f, .5f to .97f, 0f to 1f)) {
            assertEquals("Home's scale at carry fade $fade", scale, FolderOpening.homeScale(FolderOpening.shown(1f, fade)), .0001f)
        }
        assertEquals("the tile is back once the panel has gone", 1f, FolderOpening.tileAlpha("f", "f", FolderOpening.shown(1f, 0f)), 0f)
        assertEquals("and hidden while the panel is open", 0f, FolderOpening.tileAlpha("f", "f", FolderOpening.shown(1f, 1f)), 0f)
    }
}
