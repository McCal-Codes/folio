package com.mccal.folio

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The clock on a tent's cover stands upright whichever way Android turned that screen. The readings are the owner's Fold8's. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w475dp-h751dp-port")
class TentTurnedTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `gravity says which way is up`() {
        assertEquals("a tent on its side, as Android shows its own cover there", 3, uprightRotation(-9.4f, -.1f))
        assertEquals("the other way round", 1, uprightRotation(9.4f, -.1f))
        assertEquals("a tent standing upright", 0, uprightRotation(.2f, 8.5f))
        assertNull("not clear yet", uprightRotation(-6f, 6f))
        assertEquals("leaning, as it was", 3, uprightRotation(-6f, 6f, before = 3))
    }

    @Test fun `nothing is turned when android has it right, and the rest is made up`() {
        assertEquals(0, turnBy(shown = 3, needed = 3))
        assertEquals("upright cover, sideways tent: its left edge is up", 270, turnBy(shown = 0, needed = 3))
        assertEquals(90, turnBy(shown = 0, needed = 1))
        assertEquals(180, turnBy(shown = 1, needed = 3))
        assertEquals(0, turnBy(shown = 0, needed = null))
    }

    @Test fun `on an upright cover the clock is laid out wide, with its top at the left edge`() {
        var size = IntSize.Zero
        var root = IntSize.Zero
        var top = Offset.Zero
        compose.setContent {
            Box(Modifier.fillMaxSize().onSizeChanged { root = it }) {
                TentTurned(needed = 3) {
                    Box(Modifier.fillMaxSize().onSizeChanged { size = it }) {
                        Box(Modifier.align(Alignment.TopCenter).size(2.dp).onGloballyPositioned { top = it.positionInRoot() })
                    }
                }
            }
        }
        compose.waitForIdle()
        assertTrue("wide: $size", size.width > size.height)
        assertEquals(root, IntSize(size.height, size.width))
        assertTrue("the top is at the left: $top of $root", top.x < root.width * .05f && top.y > root.height * .4f && top.y < root.height * .6f)
    }

    @Test fun `when android turns the cover after all, ours is taken back`() {
        var size = IntSize.Zero
        compose.setContent { TentTurned(needed = 1) { Box(Modifier.fillMaxSize().onSizeChanged { size = it }) } }
        compose.waitForIdle()
        assertTrue("turned by Folio: $size", size.width > size.height)
        val display = android.view.Display.DEFAULT_DISPLAY
        org.robolectric.shadows.ShadowDisplayManager.changeDisplay(display, "w751dp-h475dp-land")
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        compose.waitForIdle()
        assertTrue("android's turn alone, on a window still upright here: $size", size.width < size.height)
    }
}
