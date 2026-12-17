package com.mccal.folio

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

/** Harborline's name and Cabinet's parts, order and place. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HarborlineCabinetTest {
    @get:Rule val compose = createComposeRule()
    private val none = emptyMap<String, Map<String, String>>()
    private fun set(vararg values: Pair<String, String>) = TweakOptions.change(none, CABINET_ID, values.toMap())

    @Test fun `the name follows a sliding finger and not a press`() {
        val names = listOf("Phone", "Messages", "Camera")
        lateinit var slide: DockSlide
        compose.setContent {
            slide = rememberDockSlide(3, 60f, 48f, .4f, 2f, 40f, 40f, busy = false)
            Box(Modifier.offset(x = 250.dp, y = 100.dp).size(68.dp, 196.dp)) { DockNameBubble(slide, names, 48f, 68f, horizontal = false, leftHanded = false) }
        }
        compose.runOnIdle { slide.at = slide.pitchPx * .5f; slide.held = true }
        compose.onNodeWithTag("dock-name", useUnmergedTree = true).assertDoesNotExist()
        compose.runOnIdle { slide.slid = true; slide.at = slide.pitchPx * 1.5f }
        val name = compose.onNodeWithTag("dock-name", useUnmergedTree = true).fetchSemanticsNode()
        val root = compose.onRoot(useUnmergedTree = true).fetchSemanticsNode()
        val where = "name ${name.boundsInRoot} size ${name.size} at ${name.positionInRoot} of ${root.size}, swell ${slide.swollen.scale.toList()} ${slide.swollen.shift.toList()}"
        assertTrue(where, !name.boundsInRoot.isEmpty)
        val density = compose.density.density
        // Beside the dock, its tail's side toward it, and level with the icon it names.
        assertTrue(where, name.boundsInRoot.right < 250 * density && name.boundsInRoot.left > 0f)
        assertEquals(where, 100 * density + 8 * density + slide.swollen.center(1, slide.pitchPx), name.boundsInRoot.center.y, 2 * density)
        compose.runOnIdle { assertTrue("the icon under it has grown", slide.swollen.scale[1] > 1.3f) }
        compose.runOnIdle { slide.held = false }
        compose.waitForIdle()
        compose.onNodeWithTag("dock-name", useUnmergedTree = true).assertDoesNotExist()
        compose.runOnIdle { assertEquals(1f, slide.swollen.scale[1], .001f) }
    }

    @Test fun `a slow slide along the dock is not a hold, and a finger kept still is`() {
        val bitmap = android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888)
        val apps = listOf("a", "b", "c").map { AppEntry("com.example.$it/.Main", it, bitmap) }
        val ids = apps.map { it.id }
        lateinit var slide: DockSlide
        var holds = 0
        compose.setContent {
            slide = rememberDockSlide(3, 60f, 44f, .4f, 2f, 40f, 40f, busy = false)
            // Home listens for the hold above the dock, as the launcher does.
            Box(Modifier.size(300.dp).testTag("home").pointerInput(Unit) {
                awaitEachGesture { val down = awaitFirstDown(requireUnconsumed = false); if (awaitLongPressOrCancellation(down.id) != null) holds++ }
            }) {
                Box(Modifier.width(68.dp)) {
                    DockAppColumn(ids, ids, apps.associateBy { it.id }, 60f, 44f, HomeDragState(), null, onLaunch = { _, _ -> }, onChoose = {}, slide = slide)
                }
            }
        }
        val home = compose.onNodeWithTag("home")
        home.performTouchInput { down(Offset(34.dp.toPx(), 30.dp.toPx())); moveBy(Offset(0f, 20.dp.toPx())); moveBy(Offset(0f, 4.dp.toPx())) }
        compose.runOnIdle { assertTrue("sliding", slide.held && slide.slid) }
        home.performTouchInput { advanceEventTime(2_000); moveBy(Offset(0f, 2.dp.toPx())); up() }
        compose.runOnIdle { assertEquals("a slide that rests is still a slide", 0, holds) }
        home.performTouchInput { down(Offset(34.dp.toPx(), 30.dp.toPx())); advanceEventTime(2_000); moveBy(Offset(0f, 1.dp.toPx())); up() }
        compose.runOnIdle { assertEquals("kept still", 1, holds) }
    }

    @Test fun `no name while an icon is carried`() {
        lateinit var slide: DockSlide
        var carried by mutableStateOf(false)
        compose.setContent {
            slide = rememberDockSlide(3, 60f, 48f, .4f, 2f, 40f, 40f, busy = carried)
            Box(Modifier.offset(x = 250.dp, y = 100.dp).size(68.dp, 196.dp)) { DockNameBubble(slide, listOf("Phone", "Messages", "Camera"), 48f, 68f, horizontal = false, leftHanded = false) }
        }
        compose.runOnIdle { slide.held = true; slide.slid = true }
        compose.onNodeWithTag("dock-name", useUnmergedTree = true).assertExists()
        compose.runOnIdle { carried = true }
        compose.waitForIdle()
        compose.onNodeWithTag("dock-name", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test fun `the panel starts with what it always had, in the same order`() {
        assertEquals(listOf(CabinetPart.MEDIA, CabinetPart.NOTIFICATIONS, CabinetPart.SHORTCUTS), cabinetParts(none))
    }

    @Test fun `parts are shown in the chosen order, and one turned off keeps its place`() {
        val mine = set("order" to "shortcuts,screenTime,media,notifications", "screenTime" to "on", "media" to "off")
        assertEquals(listOf(CabinetPart.SHORTCUTS, CabinetPart.SCREEN_TIME, CabinetPart.NOTIFICATIONS), cabinetParts(mine))
        assertEquals(2, cabinetOrder(mine).indexOf(CabinetPart.MEDIA))
    }

    @Test fun `an order with a part missing, twice or unknown is not stored`() {
        for (odd in listOf("media,shortcuts", "media,media,shortcuts,screenTime", "media,notifications,shortcuts,weather", "", "media,notifications,shortcuts,screenTime,media"))
            assertEquals(odd, none, set("order" to odd))
        assertEquals("the order it starts in is stored as nothing", none, set("order" to "media,notifications,shortcuts,screenTime"))
    }

    @Test fun `half folded like a laptop the panel has the flat half, and like a book the icon's side`() {
        val laptop = Hinge(active = true, vertical = false, startPx = 900, endPx = 920)
        assertEquals(Rect(0f, 920f, 2000f, 1800f), cabinetRoom(2000, 1800, laptop, 500f, flat = true))
        val book = Hinge(active = true, vertical = true, startPx = 990, endPx = 1010)
        assertEquals(Rect(0f, 0f, 990f, 1800f), cabinetRoom(2000, 1800, book, 500f, flat = true))
        assertEquals(Rect(1010f, 0f, 2000f, 1800f), cabinetRoom(2000, 1800, book, 1500f, flat = true))
        val all = Rect(0f, 0f, 2000f, 1800f)
        assertEquals("off", all, cabinetRoom(2000, 1800, laptop, 500f, flat = false))
        assertEquals("open flat", all, cabinetRoom(2000, 1800, laptop.copy(active = false), 500f, flat = true))
        assertEquals("no hinge", all, cabinetRoom(2000, 1800, null, 500f, flat = true))
    }

    @Test fun `screen time counts an app once while its screens change, and from midnight if it was open then`() {
        val uses = listOf(ScreenUse("a", true, 100), ScreenUse("b", true, 200), ScreenUse("a", false, 210), ScreenUse("b", false, 300), ScreenUse("b", false, 305))
        assertEquals(200L, timeInFront(uses, 0, 1_000))
        assertEquals("open at midnight", 50L, timeInFront(listOf(ScreenUse("a", false, 50)), 0, 1_000))
        assertEquals("still open", 900L, timeInFront(listOf(ScreenUse("a", true, 100)), 0, 1_000))
        assertEquals(0L, timeInFront(emptyList(), 0, 1_000))
    }

    @Test fun `screen time reads as hours and minutes`() {
        assertEquals("1 hr, 12 min", screenTimeText(72 * 60_000L, Locale.US))
        assertEquals("2 hr", screenTimeText(120 * 60_000L, Locale.US))
        assertEquals("0 min", screenTimeText(20_000L, Locale.US))
    }

    @Test fun `a row dragged by its handle changes the order once, when it is let go`() {
        var order by mutableStateOf(listOf("one", "two", "three"))
        var heard = 0
        compose.setContent {
            Column(Modifier.width(300.dp)) {
                ReorderRows(order, { order = it; heard++ }) { item, handle -> Box(handle.height(50.dp).width(300.dp).testTag("row-$item")) { Text(item) } }
            }
        }
        compose.onNodeWithTag("row-one").performTouchInput { down(center); repeat(12) { moveBy(Offset(0f, 8.dp.toPx())) } }
        compose.runOnIdle { assertEquals("not yet", 0, heard) }
        compose.onNodeWithTag("row-one").performTouchInput { up() }
        compose.runOnIdle { assertEquals(listOf("two", "three", "one"), order); assertEquals(1, heard) }
        // A screen reader moves a row with the handle's own actions, and the first row has nowhere higher to go.
        val actions = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions) and androidx.compose.ui.test.hasTestTag("row-two")).fetchSemanticsNode()
            .config[SemanticsActions.CustomActions]
        assertEquals(1, actions.size)
        compose.runOnIdle { actions.single().action() }
        compose.runOnIdle { assertEquals(listOf("three", "two", "one"), order) }
    }
}
