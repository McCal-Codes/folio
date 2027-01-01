package com.mccal.folio

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

/**
 * New motion's flick landing passes its page by a little and eases back (FolioMotion.Bounce, PagerFeel.OVERSHOOT).
 * Curves stay at rest that close to a settled page ([PageEffectChannels.reach] for icons, [PageEffectChannels.pageReach]
 * for the page), so the overshoot moves nothing on the page it lands on, and nothing steps entering or leaving that
 * state. Checked frame by frame on a real pager with the test clock paused,
 * flicked through Folio's own gesture path, reading what each layer block set: every icon and page channel.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class EffectOvershootTest {
    @get:Rule val compose = createComposeRule()
    @After fun motion() = FolioMotion.use(false)

    private fun curve(vararg keys: Pair<Number, Number>) = JSONObject().put("ease", "linear")
        .put("keys", JSONArray().apply { keys.forEach { (at, value) -> put(JSONObject().put("at", at).put("value", value)) } })

    /** Every icon channel, each a straight line across its whole range over one page. */
    private val icons = IconEffect.from(JSONObject().put("alpha", curve(1 to 0)).put("scale", curve(1 to .3))
        .put("rotationZ", curve(1 to 360)).put("translateX", curve(1 to 2)).put("translateY", curve(1 to 2)))!!

    /** A fade done within 0.04 of a page: drawn straight from the position, it blinked icons out and in on every landing. */
    private val steep = IconEffect.from(JSONObject().put("alpha", curve(.04 to 0)))!!

    /** Every page channel, the same way. */
    private val page = PageEffectSpec.of(0f, PageEffectSpec.Pivot.SEAM, 0f, 3f, PageEffectChannels.from(JSONObject()
        .put("rotationY", curve(1 to 90)).put("rotationZ", curve(1 to 45)).put("translateX", curve(1 to 1))
        .put("translateY", curve(1 to .25)).put("scale", curve(1 to .6))))

    /** One run of a layer block on page 2: where the page was, and the values the block set. */
    private class Drawn(val position: Float, val values: FloatArray)

    /** [steeper]: how much steeper than written the rest zone draws a straight curve (held at both ends, or the rest end). */
    private class Channels(val names: List<String>, val ranges: FloatArray, val rest: FloatArray, val steeper: Float)

    private val iconChannels = Channels(listOf("icon alpha", "icon scale", "icon rotationZ", "icon translateX", "icon translateY"),
        floatArrayOf(1f, .7f, 360f, 2f, 2f), floatArrayOf(1f, 1f, 0f, 0f, 0f), 1f / (1f - 2f * PageEffectChannels.REST_ZONE))
    private val pageChannels = Channels(listOf("page rotationY", "page rotationZ", "page translateX", "page translateY", "page scale"),
        floatArrayOf(90f, 45f, 1f, .25f, .4f), floatArrayOf(0f, 0f, 0f, 0f, 1f), 1f / (1f - PageEffectChannels.REST_ZONE))

    private val iconRuns = mutableListOf<Drawn>()
    private val steepRuns = mutableListOf<Drawn>()
    private val pageRuns = mutableListOf<Drawn>()
    /** The same for page 3, the far page: the strip of it that shows while the landing passes page 2. */
    private val farRuns = mutableListOf<Drawn>()
    private lateinit var pager: PagerState

    /** Four pages, on page 1, New motion on; records what page 2's layers set. */
    private fun show() {
        FolioMotion.use(true)
        compose.setContent {
            pager = rememberPagerState(initialPage = 1, pageCount = { 4 })
            val limits = remember(pager) { PageGestureLimits(pager) }
            Box(Modifier.fillMaxSize().onePageGestures(pager, limits).testTag("pager")) {
                HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1,
                    flingBehavior = PagerDefaults.flingBehavior(pager, pagerSnapDistance = limits)) { index ->
                    Column(Modifier.fillMaxSize().graphicsLayer {
                        val position = pager.pagePosition(index)
                        val travel = pager.layoutInfo.let { it.pageSize + it.pageSpacing }.toFloat()
                        applyPageEffect(page, position, size.width, size.height, travel)
                        val values = { floatArrayOf(rotationY, rotationZ, translationX / travel, translationY / size.height, scaleX) }
                        if (index == 2) pageRuns += Drawn(position, values())
                        if (index == 3) farRuns += Drawn(position, values())
                    }) {
                        Box(Modifier.fillMaxWidth().height(80.dp).graphicsLayer {
                            val position = pager.pagePosition(index)
                            applyIconEffect(icons, position, 0, GRID_COLUMNS, size.width, size.height)
                            if (index == 2) iconRuns += Drawn(position,
                                floatArrayOf(alpha, scaleX, rotationZ, translationX / size.width, translationY / size.height))
                        })
                        Box(Modifier.fillMaxWidth().height(80.dp).graphicsLayer {
                            val position = pager.pagePosition(index)
                            applyIconEffect(steep, position, 0, GRID_COLUMNS, size.width, size.height)
                            if (index == 2) steepRuns += Drawn(position, floatArrayOf(alpha))
                        })
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
    }

    private fun frame() = compose.mainClock.advanceTimeByFrame()
    private fun touch(block: TouchInjectionScope.() -> Unit) = compose.onNodeWithTag("pager").performTouchInput(block)

    /**
     * Within the rest zone every value is exactly at rest. Between two consecutive runs no value moves more than its
     * slope allows for how far the page moved: each curve is a straight line, made steeper only by the rest zone, so a
     * bigger step would be a jump, into or out of rest included.
     */
    private fun assertSmooth(runs: List<Drawn>, channels: Channels) {
        val zone = PageEffectChannels.REST_ZONE
        val steeper = channels.steeper
        for ((i, run) in runs.withIndex()) {
            for (c in channels.names.indices) {
                val name = channels.names[c]
                if (abs(run.position) <= zone) assertEquals("$name at ${run.position}", channels.rest[c], run.values[c], 1e-5f)
                if (i == 0) continue
                val before = runs[i - 1]
                val allowed = channels.ranges[c] * (steeper * abs(run.position - before.position) + 1e-4f)
                val step = abs(run.values[c] - before.values[c])
                assertTrue("$name stepped $step from ${before.position} to ${run.position}, more than $allowed", step <= allowed)
            }
        }
    }

    @Test fun `a flick's landing overshoots, and no icon or page channel moves for it or steps into or out of rest`() {
        show()
        // A quick flick toward page 2, a page in the middle, so the landing overshoots instead of stretching.
        touch {
            down(center)
            repeat(6) { moveBy(Offset(-width * .05f, 0f), delayMillis = 8) }
            up()
        }
        var frames = 0
        while (pager.isScrollInProgress) { frame(); check(frames++ < 600) { "the pager never stopped" } }
        frame()
        assertEquals(2, pager.settledPage)
        val farthest = steepRuns.minOf { it.position }
        assertTrue("the landing passed page 2: farthest $farthest", farthest < -.005f)
        assertTrue("by less than the rest zone: farthest $farthest", farthest > -PageEffectChannels.REST_ZONE)
        // The overshoot moved nothing: the steep fade stays fully opaque past rest and back.
        for (run in steepRuns.filter { it.position <= 0f }) assertEquals("steep fade at ${run.position}", 1f, run.values[0], 0f)
        assertTrue("the landing was drawn frame by frame",
            iconRuns.count { abs(it.position) <= PageEffectChannels.REST_ZONE } >= 3)
        assertSmooth(iconRuns, iconChannels)
        assertSmooth(pageRuns, pageChannels)
        // The far page isn't held near a full page out (PageEffectChannels.pageReach), so no wallpaper opens beside page
        // 2: through the overshoot it is drawn exactly where it is, continuously, retracing only the end of its curves.
        val far = farRuns.filter { it.position < 1.5f }
        assertTrue("the far page came on screen in the landing: nearest ${far.minOf { it.position }}",
            far.minOf { it.position } < 1f - .005f)
        for (run in far) {
            // Written out rather than read from pageReach, so a band at the far end fails here.
            val zone = PageEffectChannels.REST_ZONE
            val reach = ((abs(run.position) - zone) / (1f - zone)).coerceIn(0f, 1f)
            for (c in pageChannels.names.indices) {
                val sign = if (pageChannels.rest[c] == 1f) -1f else 1f
                assertEquals("${pageChannels.names[c]} of the far page at ${run.position}",
                    pageChannels.rest[c] + sign * pageChannels.ranges[c] * reach, run.values[c], pageChannels.ranges[c] * 1e-4f)
            }
        }
        assertSmooth(far, pageChannels)

        // Leaving rest again: a slow swipe back out of page 2, frame by frame.
        iconRuns.clear(); pageRuns.clear()
        touch { down(center) }
        repeat(30) {
            touch { moveBy(Offset(width * .01f, 0f), delayMillis = 40) }
            frame()
        }
        assertTrue("the swipe left the rest zone: page 2 at ${iconRuns.last().position}",
            iconRuns.last().position > PageEffectChannels.REST_ZONE)
        assertSmooth(iconRuns, iconChannels)
        assertSmooth(pageRuns, pageChannels)
        touch { up() }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
    }
}
