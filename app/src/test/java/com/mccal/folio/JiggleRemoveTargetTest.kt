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
import androidx.compose.ui.unit.DpSize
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

    /** A 56 dp icon (a folder tile's size on the emulator's inner screen) with 80 dp of room around it, which the minus's target may take. */
    private fun show() = compose.setContent {
        MaterialTheme {
            Box(Modifier.fillMaxSize().padding(80.dp)) {
                Box(Modifier.size(iconSize.intValue.dp).testTag("icon").clickable { opened.intValue++ }) {
                    JiggleRemoveButton("Remove Folder", DpSize(80.dp, 80.dp)) { removed.intValue++ }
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
        assertEquals("ends where the badge, centered on the corner, does", 11f, (target.right - icon.left).value, .5f)
        assertEquals(11f, (target.bottom - icon.top).value, .5f)
        assertTrue("reaches out past the icon's corner", target.left < icon.left && target.top < icon.top)
    }

    @Test fun `the badge, and the space beyond the corner, still remove`() {
        show()
        // The badge's inner quarter, on the icon (its middle is the icon's corner), then a point outside the icon, up and left of it.
        compose.onNodeWithTag("icon").performTouchInput { click(Offset(4.dp.toPx(), 4.dp.toPx())) }
        compose.onNodeWithContentDescription("Remove Folder").performTouchInput { click(Offset(8.dp.toPx(), 8.dp.toPx())) }
        compose.runOnIdle { assertEquals(2, removed.intValue); assertEquals(0, opened.intValue) }
    }

    @Test fun `just past the badge, on the icon, opens it`() {
        show()
        compose.onNodeWithTag("icon").performTouchInput { click(Offset(26.dp.toPx(), 26.dp.toPx())) }
        compose.runOnIdle { assertEquals(0, removed.intValue); assertEquals(1, opened.intValue) }
    }

    /**
     * Review of the fix above: a fixed 48 dp target reaches 26 dp out, and a Side Bar with more than six places packs its 40 dp icons
     * 8 dp apart, so the second app's target lay over the bottom of the first app's icon (it is drawn later, so it took the tap). The
     * target now reaches only into the free space of the app's own place.
     */
    @Test fun `in a packed side dock a tap on an app's lower edge never removes the app below, and its badge still does`() {
        val icon = android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888)
        val apps = (1..7).map { AppEntry("com.example.app$it/.Main", "App $it", icon) }
        val ids = apps.map { it.id }
        val edit = HomeEditMode().apply { start() }
        val removedFromDock = mutableListOf<DropTarget>()
        val launched = mutableListOf<String>()
        edit.onRemove = { removedFromDock += it }
        compose.setContent {
            MaterialTheme {
                androidx.compose.runtime.CompositionLocalProvider(LocalHomeEdit provides edit) {
                    Box(Modifier.size(64.dp, (48 * ids.size).dp)) {
                        DockAppColumn(ids, ids, apps.associateBy { it.id }, rowHeight = 48f, iconSize = 40f, drag = HomeDragState(), target = null,
                            onLaunch = { app, _ -> launched += app.id }, onChoose = {})
                    }
                }
            }
        }
        compose.onNodeWithTag("dock-icon-${ids[0]}").performTouchInput { click(Offset(4.dp.toPx(), 38.dp.toPx())) }
        compose.runOnIdle { assertEquals("a tap on the first app's lower edge removed nothing", emptyList<DropTarget>(), removedFromDock) }
        // The icons are 8 dp apart, so the badge comes down to stand in that gap without reaching the app above: its middle 3 dp down.
        compose.onNodeWithTag("dock-icon-${ids[1]}").performTouchInput { click(Offset(2.dp.toPx(), 4.dp.toPx())) }
        compose.runOnIdle { assertEquals(listOf<DropTarget>(DropTarget.Dock(1)), removedFromDock) }
        // The same lower-edge tap is the first app's: out of edit mode it opens it.
        compose.runOnIdle { edit.stop() }
        compose.onNodeWithTag("dock-icon-${ids[0]}").performTouchInput { click(Offset(4.dp.toPx(), 38.dp.toPx())) }
        compose.runOnIdle { assertEquals(listOf(ids[0]), launched) }
    }

    /** An item [size] dp square right under a neighbor (no gap), as with Home's row gap at 0; [room] is what its caller gives. */
    private fun underNeighbor(size: Int, room: DpSize, inset: Int, rtl: Boolean = false) {
        compose.setContent {
            MaterialTheme {
                androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides
                    if (rtl) androidx.compose.ui.unit.LayoutDirection.Rtl else androidx.compose.ui.unit.LayoutDirection.Ltr) {
                    androidx.compose.foundation.layout.Column(Modifier.fillMaxSize().padding(80.dp)) {
                        Box(Modifier.size(size.dp).testTag("above").clickable { neighbor.intValue++ })
                        Box(Modifier.size(size.dp).testTag("icon").clickable { opened.intValue++ }) {
                            JiggleRemoveButton("Remove", room, inset = inset.dp) { removed.intValue++ }
                        }
                    }
                }
            }
        }
    }

    private val neighbor = mutableIntStateOf(0)

    /** Taps 1 dp into the neighbor above the badge; on the badge; on the item's middle. */
    private fun assertNeighborBadgeAndMiddle(size: Int, inset: Int) {
        val badgeX = inset.coerceAtLeast(1)
        val badgeTop = inset - REMOVE_BADGE_DP / 2
        compose.onNodeWithTag("above").performTouchInput { click(Offset(badgeX.dp.toPx(), (size + badgeTop - 1).dp.toPx())) }
        compose.runOnIdle { assertEquals("1 dp above the badge is the neighbor's", 1, neighbor.intValue); assertEquals(0, removed.intValue) }
        compose.onNodeWithTag("icon").performTouchInput { click(Offset(badgeX.dp.toPx(), inset.coerceAtLeast(1).dp.toPx())) }
        compose.runOnIdle { assertEquals("the badge removes", 1, removed.intValue) }
        compose.onNodeWithTag("icon").performTouchInput { click(center) }
        compose.runOnIdle { assertEquals("the middle never removes", 1, removed.intValue); assertEquals(1, opened.intValue) }
        val item = compose.onNodeWithTag("icon").getBoundsInRoot()
        val target = compose.onNodeWithContentDescription("Remove").getBoundsInRoot()
        assertTrue("at least 24 dp", (target.bottom - target.top).value >= 23.5f && (target.right - target.left).value >= 23.5f)
        assertTrue("over the row above no further than the badge is drawn", target.top >= item.top + badgeTop.dp - .5.dp)
        assertTrue("short of the middle", target.bottom <= item.top + (size / 2).dp + .5.dp)
    }

    @Test fun `with no row gap a Home icon's target stays off the row above, and its badge and middle still do what they do`() {
        underNeighbor(56, homeIconRemoveRoom(cellWidth = 100f, iconSize = 56f, rowGap = 0f), inset = 0)
        assertNeighborBadgeAndMiddle(56, inset = 0)
    }

    @Test fun `with no row gap a Home widget's target stays off the row above too, its badge standing out as it does`() {
        underNeighbor(150, widgetRemoveRoom(WidgetFrame(WIDGET_SIDE_MARGIN, 0f, 150f, 150f), 0f, 0f, rowGap = 0f), inset = WIDGET_REMOVE_INSET_DP)
        assertNeighborBadgeAndMiddle(150, inset = WIDGET_REMOVE_INSET_DP)
    }

    @Test fun `right to left, the badge and its target are in the top-right corner, reaching out to the right`() {
        underNeighbor(56, DpSize(80.dp, 0.dp), inset = 0, rtl = true)
        val item = compose.onNodeWithTag("icon").getBoundsInRoot()
        val target = compose.onNodeWithContentDescription("Remove").getBoundsInRoot()
        assertEquals("ends with the badge, 11 dp in from the right", 11f, (item.right - target.left).value, .5f)
        assertEquals("reaches 37 dp out to the right", 37f, (target.right - item.right).value, .5f)
        compose.onNodeWithTag("icon").performTouchInput { click(Offset(width - 4.dp.toPx(), 4.dp.toPx())) }
        compose.onNodeWithTag("icon").performTouchInput { click(center) }
        compose.runOnIdle { assertEquals(1, removed.intValue); assertEquals(1, opened.intValue) }
    }

    @Test fun `the target never gets under 24 dp where there is no room, nor over 48 dp where there is plenty`() {
        val room = androidx.compose.runtime.mutableStateOf(DpSize.Zero)
        compose.setContent {
            MaterialTheme {
                Box(Modifier.fillMaxSize().padding(80.dp)) {
                    Box(Modifier.size(56.dp).testTag("icon")) { JiggleRemoveButton("Remove Widget", room.value, inset = (-6).dp) {} }
                }
            }
        }
        // A badge 6 dp out already stands 17 dp past the edge, so 10 dp beside or 4 dp above adds nothing: the 24 dp floor holds.
        for ((given, expected) in listOf(DpSize.Zero to 24f, DpSize(10.dp, 4.dp) to 24f, DpSize(500.dp, 500.dp) to 48f)) {
            compose.runOnIdle { room.value = given }
            val target = compose.onNodeWithContentDescription("Remove Widget").getBoundsInRoot()
            val width = (target.right - target.left).value
            val height = (target.bottom - target.top).value
            assertEquals("$given wide", expected, width, .5f); assertEquals("$given tall", expected, height, .5f)
            assertTrue(width >= REMOVE_TARGET_MIN_DP && height >= REMOVE_TARGET_MIN_DP)
        }
    }
}
