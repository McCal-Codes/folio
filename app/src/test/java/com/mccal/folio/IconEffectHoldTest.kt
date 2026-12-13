package com.mccal.folio

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * When icons hold still ([IconEffectHold], [ProvideIconEffect]), checked frame by frame on a real pager with the
 * test clock paused: they move with a direct swipe, hold still for a programmatic scroll across several pages however
 * it is interrupted or redirected, go still at once when the effect goes away mid-swipe (edit mode, Reduce Motion),
 * and never come back mid-flight. Each icon here fades out as its page leaves (alpha = 1 - how far out), so any
 * alpha under 1 is an icon moving.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class IconEffectHoldTest {
    @get:Rule val compose = createComposeRule()

    private fun curve(vararg keys: Pair<Number, Number>) = JSONObject().put("ease", "linear")
        .put("keys", JSONArray().apply { keys.forEach { (at, value) -> put(JSONObject().put("at", at).put("value", value)) } })

    private val fade = IconEffect.from(JSONObject().put("alpha", curve(1 to 0)))!!
    private val other = IconEffect.from(JSONObject().put("alpha", curve(1 to .5)))!!
    private val icons = mutableStateOf<IconEffect?>(fade)
    /** The alpha each page's icon drew last, from its own layer block. */
    private val seen = mutableMapOf<Int, Float>()
    private val compositions = mutableMapOf<Int, Int>()
    private lateinit var pager: PagerState
    private lateinit var scope: CoroutineScope

    private fun show() {
        compose.setContent {
            pager = rememberPagerState(pageCount = { 6 })
            scope = rememberCoroutineScope()
            val hold = rememberIconEffectHold(pager)
            HorizontalPager(pager, Modifier.fillMaxSize().testTag("pager"), beyondViewportPageCount = 1) { page ->
                ProvideIconEffect(icons.value, pager, page, hold) {
                    // As SharedHomeGrid reads it: the host in composition, the position only in the layer block.
                    val host = LocalIconEffect.current
                    SideEffect { compositions[page] = (compositions[page] ?: 0) + 1 }
                    Box(Modifier.fillMaxSize().graphicsLayer {
                        host?.let { applyIconEffect(it.effect, it.position(), 0, GRID_COLUMNS, size.width, size.height) }
                        seen[page] = alpha
                    })
                }
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
    }

    private fun frame() = compose.mainClock.advanceTimeByFrame()

    /** Home providing another effect (or none): written as the app writes state, then one frame. */
    private fun provide(effect: IconEffect?) {
        icons.value = effect
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        frame()
    }
    private fun visible() = pager.layoutInfo.visiblePagesInfo.map { it.index }
    private fun touch(block: TouchInjectionScope.() -> Unit) = compose.onNodeWithTag("pager").performTouchInput(block)

    private fun assertStill(what: String) {
        for (page in visible()) assertEquals("$what: page $page", 1f, seen.getValue(page), 0f)
    }

    private fun assertMoving(what: String, page: Int) {
        val alpha = seen.getValue(page)
        assertTrue("$what: page $page drew $alpha", alpha > .05f && alpha < .98f)
    }

    /** Frames until the pager stops, checking every frame that no icon moved. */
    private fun settleStill(what: String) {
        var frames = 0
        while (pager.isScrollInProgress) {
            frame(); assertStill("$what, frame ${frames++}")
            check(frames < 600) { "the pager never stopped" }
        }
        frame() // the latch clears on the frame after the pager stops
    }

    private fun dragShowsEffects(what: String) {
        // Toward a page that exists: left from the first page, right from any other.
        val sign = if (pager.currentPage == 0) -1f else 1f
        touch { down(center); moveBy(Offset(sign * width * .35f, 0f)) }
        frame()
        assertMoving("$what: a direct swipe moves icons again", pager.currentPage)
        touch { up() }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
    }

    @Test fun `a direct swipe moves the icons of the page it leaves and the page it brings in`() {
        show()
        assertStill("settled")
        touch { down(center); moveBy(Offset(-width * .35f, 0f)) }
        frame()
        assertMoving("leaving", 0)
        assertMoving("arriving", 1)
        touch { up() }
    }

    // Home pressed on a far page: every page between would fade in and straight back out.
    @Test fun `a programmatic scroll across several pages holds every icon still, the whole way`() {
        show()
        scope.launch { pager.animateScrollToPage(4) }
        val passed = mutableSetOf<Int>()
        var frames = 0
        while (frames == 0 || pager.isScrollInProgress) {
            frame(); passed += visible(); assertStill("frame ${frames++}")
            check(frames < 600)
        }
        assertTrue("the scroll went through a page between: $passed", passed.any { it in 1..3 })
        frame()
        assertEquals(4, pager.settledPage)
        assertStill("landed")
        dragShowsEffects("after the jump")
    }

    @Test fun `a finger that catches the scroll leaves the icons still until the pager stops`() {
        show()
        scope.launch { pager.animateScrollToPage(5) }
        repeat(4) { frame(); assertStill("jumping") }
        touch { down(center); moveBy(Offset(width * .2f, 0f)) }
        frame(); assertStill("caught")
        touch { moveBy(Offset(width * .1f, 0f)) }
        frame(); assertStill("dragged after the catch")
        touch { up() }
        settleStill("released")
        dragShowsEffects("after the catch")
    }

    // Home pressed twice, or a destination that changes on the way: here to a neighbor of the page it started on,
    // where only the latch knows a jump is still running.
    @Test fun `a new destination mid-scroll keeps the icons still until the pager stops`() {
        show()
        scope.launch { pager.animateScrollToPage(5) }
        repeat(6) { frame(); assertStill("first jump") }
        scope.launch { pager.animateScrollToPage(1) }
        settleStill("redirected")
        assertEquals(1, pager.settledPage)
        dragShowsEffects("after the redirect")
    }

    // Edit mode starting mid-swipe, or Reduce Motion turned on: Home stops providing the effect.
    @Test fun `an effect that goes away mid-swipe leaves the icons still at once, and coming back waits for the pager to stop`() {
        show()
        touch { down(center); moveBy(Offset(-width * .3f, 0f)) }
        frame(); assertMoving("swiping", 0)
        provide(null); assertStill("the first frame without the effect")
        // Edit mode ends while the finger is still down: nothing comes back mid-swipe.
        provide(fade); assertStill("back, mid-swipe")
        touch { moveBy(Offset(-width * .1f, 0f)) }
        frame(); assertStill("still mid-swipe")
        touch { up() }
        settleStill("released")
        dragShowsEffects("after the swipe")
    }

    @Test fun `another effect chosen mid-swipe waits for the pager to stop`() {
        show()
        touch { down(center); moveBy(Offset(-width * .3f, 0f)) }
        frame(); assertMoving("swiping", 0)
        provide(other); assertStill("switched mid-swipe")
        touch { up() }
        settleStill("released")
        dragShowsEffects("with the new effect")
    }

    // Only what this test shows: the pages' content isn't composed again while a swipe moves the icons.
    // Frame timing, compositing and allocation are for the Fold to measure.
    @Test fun `a swipe moves the icons without composing the pages again`() {
        show()
        val before = compositions.toMap()
        touch { down(center) }
        for (step in 1..8) {
            touch { moveBy(Offset(-width * .05f, 0f)) }
            frame()
        }
        assertMoving("swiping", 0)
        for ((page, count) in before) assertEquals("page $page", count, compositions[page])
        touch { up() }
    }
}
