package com.mccal.folio

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The beta 9 device recheck (emulator and dev Fold, inner screens): the remove badge was drawn 11 dp in from the icon's corner, so on a
 * dock icon (34 to 47 dp) it sat over the middle and a tap there took the app out of the dock; and on Home with the row gap at 0 a tap
 * 16 dp above the badge, in the row gap under the label of the row above, took the lower icon off Home, the target reaching up past the
 * badge into a gap Duo spacing had widened. These render the real dock column and the real Home grid at the devices' sizes (420 dpi)
 * and measure where the badge is drawn and where a tap removes.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w750dp-h832dp-420dpi")
class RemoveBadgeDeviceGeometryTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val bitmap = android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888)
    private val apps = (1..9).map { AppEntry("com.example.app$it/.Main", "App $it", bitmap) }
    private val edit = HomeEditMode().apply { start() }
    private val removed = mutableListOf<DropTarget>()

    init { edit.onRemove = { removed += it } }

    private fun tap(x: Float, y: Float) {
        compose.onRoot().performTouchInput { click(Offset(x.dp.toPx(), y.dp.toPx())) }
        compose.waitForIdle()
    }

    private fun bounds(tag: String): DpRect = compose.onNode(hasTestTag(tag), useUnmergedTree = true).getBoundsInRoot()

    private fun badgeIn(tag: String): DpRect =
        compose.onNode(hasTestTag(REMOVE_BADGE_TAG) and hasAnyAncestor(hasTestTag(tag)), useUnmergedTree = true).getBoundsInRoot()

    private fun geometry(width: Float, height: Float, dockSlots: Int = 6) =
        homeGeometry(width, height, LayoutPreset(rowGap = 0f), true, dockSlots = dockSlots, duoSpacing = true)

    /** The dock as LauncherScreen lays it out: the bar (icon + 28 dp tall) or the 68 dp Side Bar, with its 8 dp padding along. */
    private fun showDock(geometry: HomeGeometry, ids: List<String>) {
        val horizontal = geometry.horizontalDock
        val pitch = if (horizontal) geometry.dockPitch else geometry.dockRowHeight
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalHomeEdit provides edit) {
                    Box(Modifier.padding(40.dp)) {
                        Box(if (horizontal) Modifier.size((pitch * ids.size + 16).dp, geometry.dockBarHeight.dp)
                            else Modifier.size(LayoutPreset().dockWidth.dp, (pitch * ids.size + 16).dp)) {
                            Column(if (horizontal) Modifier.padding(horizontal = FolioSpace.SMALL.dp) else Modifier.padding(vertical = FolioSpace.SMALL.dp)) {
                                DockAppColumn(ids, ids, apps.associateBy { it.id }, pitch, geometry.dockIcon, HomeDragState(), null,
                                    onLaunch = { _, _ -> }, onChoose = {}, horizontal = horizontal)
                            }
                        }
                    }
                }
            }
        }
    }

    /** Every dock app: the badge on (or just in from) its icon's corner, short of the middle; the middle never removes, the badge does. */
    private fun assertDock(geometry: HomeGeometry, ids: List<String>) {
        ids.forEachIndexed { index, id ->
            val icon = bounds("dock-icon-$id")
            val badge = badgeIn("dock-icon-$id")
            val size = (icon.right - icon.left).value
            val badgeX = ((badge.left + badge.right) / 2 - icon.left).value
            val badgeY = ((badge.top + badge.bottom) / 2 - icon.top).value
            println("dock ${geometry.dockIcon} dp icon, pitch ${geometry.dockPitch}: app $index badge center at ($badgeX, $badgeY) of a $size dp icon")
            // At the corner, like Home's: on it where the place leaves room, and down only as far as keeps it off the app before.
            val before = if (index > 0) bounds("dock-icon-${ids[index - 1]}") else null
            val gap = before?.let { if (geometry.horizontalDock) (icon.left - it.right).value else (icon.top - it.bottom).value }
            val towardBefore = if (geometry.horizontalDock) badgeX else badgeY
            val towardEdge = if (geometry.horizontalDock) badgeY else badgeX
            assertTrue("app $index: badge center ($badgeX, $badgeY) dp in, should sit at the corner", towardEdge <= 4f)
            assertTrue("app $index: badge center $towardBefore dp in, $gap dp from the app before", towardBefore <= maxOf(4f, 11f - (gap ?: 0f) + .5f))
            if (gap != null) assertTrue("app $index: the badge stays off the app before", towardBefore - 11f >= -gap - .5f)
            assertTrue("app $index: the badge stays off the middle", (badge.right - icon.left).value < size / 2 || (badge.bottom - icon.top).value < size / 2)
            tap((icon.left + icon.right).value / 2, (icon.top + icon.bottom).value / 2)
            assertEquals("a tap on app $index's middle removed it", emptyList<DropTarget>(), removed)
            // A little up and left of the middle, toward the badge, is the icon too.
            tap(icon.left.value + size / 2 - 3f, icon.top.value + size / 2 - 3f)
            assertEquals("a tap 3 dp from app $index's middle removed it", emptyList<DropTarget>(), removed)
            tap(((badge.left + badge.right) / 2).value, ((badge.top + badge.bottom) / 2).value)
            assertEquals("the badge removes app $index", listOf<DropTarget>(DropTarget.Dock(index)), removed)
            removed.clear()
        }
    }

    @Test fun `the bottom dock on the emulator's inner screen keeps the badge on the corner, and its middle never removes`() {
        val geometry = geometry(750f, 832f)
        assertTrue("the emulator's inner screen has the bottom bar", geometry.horizontalDock)
        val ids = apps.take(6).map { it.id }
        showDock(geometry, ids)
        assertDock(geometry, ids)
    }

    @Config(qualifiers = "w829dp-h690dp-420dpi")
    @Test fun `the side dock on the Fold's inner screen keeps the badge on the corner, and its middle never removes`() {
        val geometry = geometry(829f, 690f)
        assertTrue("the Fold's inner screen has the Side Bar", !geometry.horizontalDock)
        val ids = apps.take(6).map { it.id }
        showDock(geometry, ids)
        assertDock(geometry, ids)
    }

    @Config(qualifiers = "w829dp-h690dp-420dpi")
    @Test fun `a full side dock with small icons does the same`() {
        // Seven apps in a short window: the smallest dock icons Folio draws (the Fold's own showed 34 to 36 dp ones).
        val geometry = geometry(829f, 560f, dockSlots = 7)
        val ids = apps.take(7).map { it.id }
        showDock(geometry, ids)
        assertDock(geometry, ids)
    }

    /** The real Home grid, row gap 0 and labels on, with an app in the second column of the first two rows. */
    private fun showHome(geometry: HomeGeometry) {
        val slots = MutableList<String?>(HOME_CELLS) { null }
        slots[1] = apps[0].id
        slots[1 + GRID_COLUMNS] = apps[1].id
        val leading = List<String?>(HOME_CELLS) { null }
        val model = LauncherModel(compose.activity.application, readOnly = true)
        // WidgetController registers for activity results, which an activity allows only before it starts; Home here has no widgets.
        val host = org.robolectric.Robolectric.buildActivity(ComponentActivity::class.java).create().get()
        val widgets = WidgetController(host, model)
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalHomeEdit provides edit) {
                    Box(Modifier.padding(top = 40.dp).size(geometry.gridWidth.dp, 700.dp)) {
                        SharedHomeGrid(0, slots, leading, slots, leading, emptyList(), apps.associateBy { it.id }, geometry, labels = true,
                            widgets = widgets, drag = HomeDragState(), target = null, folders = emptyList(),
                            onLaunch = { _, _ -> }, onActions = {}, onWidget = {}, onFolder = {}, onEmptyWidget = {})
                    }
                }
            }
        }
    }

    /** The lower app: its badge on its icon's corner; 16 and 22 dp above the badge never remove it; the badge does, the middle doesn't. */
    private fun assertHomeRowGapZero(geometry: HomeGeometry) {
        val cell = bounds("home-app-${apps[1].id}")
        val badge = badgeIn("home-app-${apps[1].id}")
        val iconLeft = cell.left.value + (geometry.cellWidth - geometry.iconSize) / 2f
        val iconTop = cell.top.value
        val badgeX = (badge.left + badge.right).value / 2
        val badgeY = (badge.top + badge.bottom).value / 2
        println("home ${geometry.iconSize} dp icons, row gap ${geometry.rowGap} (pitch ${geometry.rowHeight}): badge center at " +
            "(${badgeX - iconLeft}, ${badgeY - iconTop}) from the icon's corner")
        assertEquals("the badge is centered on the icon's corner", 0f, badgeX - iconLeft, 1.5f)
        assertEquals(0f, badgeY - iconTop, 1.5f)
        for (above in listOf(16f, 22f)) {
            tap(badgeX, badgeY - above)
            assertEquals("a tap $above dp above the badge removed the icon below", emptyList<DropTarget>(), removed)
        }
        tap(iconLeft + geometry.iconSize / 2, iconTop + geometry.iconSize / 2)
        assertEquals("a tap on the icon's middle removed it", emptyList<DropTarget>(), removed)
        tap(badgeX, badgeY)
        assertEquals("the badge removes the icon", listOf<DropTarget>(DropTarget.Home(1 + GRID_COLUMNS)), removed)
    }

    @Test fun `Home with no row gap on the emulator's inner screen removes only from the badge`() {
        val geometry = geometry(750f, 832f)
        showHome(geometry)
        assertHomeRowGapZero(geometry)
    }

    @Config(qualifiers = "w829dp-h690dp-420dpi")
    @Test fun `Home with no row gap on the Fold's inner screen removes only from the badge`() {
        val geometry = geometry(829f, 690f)
        showHome(geometry)
        assertHomeRowGapZero(geometry)
    }
}
