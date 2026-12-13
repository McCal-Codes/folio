package com.mccal.folio

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Beta 9 on the emulator: in edit mode a tap near a folder's middle took the folder off Home (Undo put it back). The remove badge's
 * 44 dp target was centered on the 22 dp badge, so it reached 33 dp into the icon, past the middle of a 56 dp tile. The target is now
 * 48 dp and reaches out past the corner instead: the badge and the space beyond it remove, the icon itself opens.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class JiggleRemoveTargetTest {
    @get:Rule val compose = createComposeRule()

    private val opened = mutableIntStateOf(0)
    private val removed = mutableIntStateOf(0)
    private val iconSize = mutableIntStateOf(56)

    /** A 56 dp icon (a folder tile's size on the emulator's inner screen) with room around it, as on Home. */
    private fun show() = compose.setContent {
        MaterialTheme {
            Box(Modifier.fillMaxSize().padding(80.dp)) {
                Box(Modifier.size(iconSize.intValue.dp).testTag("icon").clickable { opened.intValue++ }) {
                    JiggleRemoveButton("Remove Folder") { removed.intValue++ }
                }
            }
        }
    }

    @Test fun `a tap on the icon's middle opens it and never removes it`() {
        show()
        for (icon in listOf(48, 56, 64)) {
            compose.runOnIdle { iconSize.intValue = icon; removed.intValue = 0; opened.intValue = 0 }
            compose.onNodeWithTag("icon").performTouchInput { click(center) }
            compose.runOnIdle { assertEquals("$icon dp icon removed", 0, removed.intValue); assertEquals("$icon dp icon opened", 1, opened.intValue) }
        }
    }

    @Test fun `the target is 48 dp, holds the badge, and reaches out past the corner rather than in`() {
        show()
        val icon = compose.onNodeWithTag("icon").getBoundsInRoot()
        val target = compose.onNodeWithContentDescription("Remove Folder").getBoundsInRoot()
        assertEquals(48f, (target.right - target.left).value, .5f)
        assertEquals(48f, (target.bottom - target.top).value, .5f)
        assertEquals("ends where the 22 dp badge does", 22f, (target.right - icon.left).value, .5f)
        assertEquals(22f, (target.bottom - icon.top).value, .5f)
        assertTrue("reaches out past the icon's corner", target.left < icon.left && target.top < icon.top)
    }

    @Test fun `the badge, and the space beyond the corner, still remove`() {
        show()
        // The badge's middle (11 dp in from the icon's corner), then a point outside the icon, up and left of it.
        compose.onNodeWithTag("icon").performTouchInput { click(Offset(11.dp.toPx(), 11.dp.toPx())) }
        compose.onNodeWithContentDescription("Remove Folder").performTouchInput { click(Offset(8.dp.toPx(), 8.dp.toPx())) }
        compose.runOnIdle { assertEquals(2, removed.intValue); assertEquals(0, opened.intValue) }
    }

    @Test fun `just past the badge, on the icon, opens it`() {
        show()
        compose.onNodeWithTag("icon").performTouchInput { click(Offset(26.dp.toPx(), 26.dp.toPx())) }
        compose.runOnIdle { assertEquals(0, removed.intValue); assertEquals(1, opened.intValue) }
    }
}
