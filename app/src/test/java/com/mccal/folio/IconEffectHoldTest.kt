package com.mccal.folio

import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

/**
 * When icons hold still ([IconEffectHold], [ProvideIconEffect]), checked frame by frame on a real pager with the
 * test clock paused, swiped through Folio's own gesture path (onePageGestures) and scrolled through Home's pager wrapper
 * (LauncherPager) as the app does: they move with every swipe, hold still for a programmatic scroll across several
 * pages however it is interrupted or redirected, go still at once when the effect goes away mid-swipe (edit mode, Reduce Motion),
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
    /** Home's pager wrapper, through which every animated scroll of Home runs (LauncherScreen). */
    private lateinit var launcher: LauncherPager
    private lateinit var hold: IconEffectHold

    @After fun motion() = FolioMotion.use(false)

    private fun show(newMotion: Boolean = false) {
        FolioMotion.use(newMotion)
        compose.setContent {
            pager = rememberPagerState(pageCount = { 6 })
            scope = rememberCoroutineScope()
            hold = rememberIconEffectHold(pager)
            launcher = remember(pager, hold) { LauncherPager(pager, 0, hold) }
            val limits = remember(pager) { PageGestureLimits(pager) }
            // As LauncherScreen lays Home out: Folio's own gesture path (one page per swipe, PageGestures.kt) owns the
            // swipe, around a pager with the same one-page fling.
            Box(Modifier.fillMaxSize().onePageGestures(pager, limits).testTag("pager")) {
                HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1,
                    flingBehavior = PagerDefaults.flingBehavior(pager, pagerSnapDistance = limits)) { page ->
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
        scope.launch { launcher.animateScrollToPage(4) }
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

    @Test fun `a finger that catches the scroll leaves the icons still until the pager stops`() = fingerCatch(false)

    @Test fun `a finger that catches the scroll leaves the icons still until the pager stops, with New motion`() =
        fingerCatch(true)

    private fun fingerCatch(newMotion: Boolean) {
        show(newMotion)
        scope.launch { launcher.animateScrollToPage(5) }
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
        scope.launch { launcher.animateScrollToPage(5) }
        repeat(6) { frame(); assertStill("first jump") }
        scope.launch { launcher.animateScrollToPage(1) }
        settleStill("redirected")
        assertEquals(1, pager.settledPage)
        dragShowsEffects("after the redirect")
    }

    /** One ordinary swipe through Folio's gesture path: [fraction] of the width (left for the next page), then up. */
    private fun swipe(fraction: Float, steps: Int = 10) = touch {
        down(center)
        repeat(steps) { moveBy(Offset(-width * fraction / steps, 0f)) }
        up()
    }

    private fun at() = pager.currentPage + pager.currentPageOffsetFraction

    /** Every visible page's icons drawn where the pager is with [effect], not held at rest. */
    private fun assertFollowing(what: String, effect: IconEffect = fade) {
        val at = at()
        for (page in visible()) {
            val drawn = PageEffectChannels.sample(effect.alpha!!, effect.progress(page - at, 0, GRID_COLUMNS))
            assertEquals("$what: page $page with the pager at $at", drawn, seen.getValue(page), 1e-3f)
        }
    }

    /** Frames until the pager stops, checking every frame that the icons follow it. */
    private fun settleFollowing(what: String, effect: IconEffect = fade) {
        var frames = 0
        while (pager.isScrollInProgress) {
            frame(); assertFollowing("$what, frame ${frames++}", effect)
            check(frames < 600) { "the pager never stopped" }
        }
    }

    // Swipes in quick succession through Folio's gesture path: each one starts while the last still settles and aims at
    // a neighbor of the page under the finger, so none is a jump, and the icons follow the pager on every frame.
    @Test fun `swipes in quick succession, either way, move the icons on every frame`() = quickSwipes(false)

    @Test fun `swipes in quick succession, either way, move the icons on every frame, with New motion`() =
        quickSwipes(true)

    private fun quickSwipes(newMotion: Boolean) {
        show(newMotion)
        swipe(.6f)
        frame()
        assertTrue("the first swipe is still settling at ${at()}", pager.isScrollInProgress && pager.targetPage == 1)
        touch { down(center) }
        repeat(10) { step ->
            touch { moveBy(Offset(-width * .06f, 0f)) }
            frame(); assertFollowing("second swipe, step $step (target ${pager.targetPage}, settled ${pager.settledPage})")
        }
        touch { up() }
        frame()
        assertEquals("the second swipe goes on to page 2", 2, pager.targetPage)
        repeat(2) { frame(); assertFollowing("second swipe settling") }
        // And straight back the other way while it settles.
        touch { down(center) }
        repeat(10) { step ->
            touch { moveBy(Offset(width * .06f, 0f)) }
            frame(); assertFollowing("swipe back, step $step (target ${pager.targetPage}, settled ${pager.settledPage})")
        }
        touch { up() }
        settleFollowing("swipe back settling")
        frame()
        assertStill("landed on ${pager.settledPage}")
    }

    // The order PageGestures starts a swipe in, driven directly: the next swipe's scroll starts (undispatched) while the
    // last one is still running, as a settle is when the next touch comes. Compose then still reports the page the last
    // scroll started from as settled, two pages from where the new swipe aims; inferring a jump from that held the icons
    // still for a whole ordinary swipe.
    @Test fun `a swipe whose scroll starts while the last one still runs is not a jump`() {
        show()
        val step = { (pager.layoutInfo.pageSize + pager.layoutInfo.pageSpacing).toFloat() }
        val first = scope.launch { pager.scroll { with(pager) { updateTargetPage(1) }; scrollBy(step() * .6f); awaitCancellation() } }
        frame()
        val second = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            pager.scroll { with(pager) { updateTargetPage(2) }; scrollBy(step() * .6f); awaitCancellation() }
        }
        frame()
        val reported = "target ${pager.targetPage}, settled ${pager.settledPage}, at ${at()}"
        assertEquals(reported, 2, pager.targetPage)
        assertEquals("Compose's settled page ($reported)", 0, pager.settledPage)
        assertFollowing(reported)
        second.cancel(); first.cancel()
    }

    // Home pressed while a swipe still lands: the swipe's settle owns the pager at a higher priority than any programmatic
    // scroll, so the pager refuses the jump. Nothing may hold the icons for it, on any frame of the landing or of the
    // swipe after.
    @Test fun `a jump the pager refuses while a swipe lands leaves the icons following`() = refusedJump(false)

    @Test fun `a jump the pager refuses while a swipe lands leaves the icons following, with New motion`() =
        refusedJump(true)

    private fun refusedJump(newMotion: Boolean) {
        show(newMotion)
        swipe(.6f)
        frame(); assertFollowing("landing")
        assertTrue("the swipe is still landing at ${at()}", pager.isScrollInProgress && pager.targetPage == 1)
        val jump = scope.launch(start = CoroutineStart.UNDISPATCHED) { launcher.animateScrollToPage(5) }
        assertTrue("the pager refused the jump", jump.isCancelled)
        settleFollowing("landing after the refused jump")
        assertEquals(1, pager.settledPage)
        frame(); assertStill("landed")
        nextSwipeFollows("after the refused jump")
    }

    /** One more swipe, from wherever the pager sits, checked on every frame: the icons follow it, nothing holds them. */
    private fun nextSwipeFollows(what: String) {
        touch { down(center) }
        repeat(8) { step ->
            touch { moveBy(Offset(-width * .06f, 0f)) }
            frame(); assertFollowing("$what, swipe step $step")
        }
        assertMoving("$what, mid-swipe", pager.currentPage)
        touch { up() }
        settleFollowing("$what, swipe landing")
    }

    // A jump called off before its first frame (the screen leaving, or the next press): the pager never left its page.
    @Test fun `a jump cancelled before it moves leaves nothing holding the next swipe`() {
        show()
        val jump = scope.launch(start = CoroutineStart.UNDISPATCHED) { launcher.animateScrollToPage(2) }
        jump.cancel()
        assertEquals("the pager never left page 0", 0f, at(), 0f)
        // The next swipe at once, with no frame between in which the layers could see the pager stopped.
        nextSwipeFollows("after the cancelled jump")
    }

    // The hold's own promise, whatever the scroll it runs: one that ends without moving the pager (refused, or called off
    // before it starts) leaves nothing armed, even with no frame between in which a layer could see the pager still.
    @Test fun `a jump that ends without moving the pager leaves nothing armed for the next swipe`() {
        show()
        val jump = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            hold.jump(3) { throw CancellationException("refused before it moved") }
        }
        assertTrue(jump.isCancelled)
        val step = { (pager.layoutInfo.pageSize + pager.layoutInfo.pageSpacing).toFloat() }
        val swipe = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            pager.scroll(MutatePriority.UserInput) {
                with(pager) { updateTargetPage(1) }
                repeat(8) { scrollBy(step() * .06f); withFrameNanos { } }
                awaitCancellation()
            }
        }
        repeat(8) { frame(); assertFollowing("swiping, frame $it") }
        assertMoving("mid-swipe", 0)
        swipe.cancel()
    }

    // Discover's Home button, then Home pressed while that scroll still runs: the icons are moving, so the jump doesn't
    // hold them (holding would snap them to rest); they follow the pager on every frame. Each page changes its icons
    // only as the pager carries it: the page passed on the way rises and falls once, the others go one way.
    @Test fun `a jump started during a one-page programmatic scroll leaves the icons following`() {
        show()
        scope.launch { launcher.animateScrollToPage(1) }
        repeat(3) { frame(); assertFollowing("one page, frame $it") }
        assertTrue("the one-page scroll is under way at ${at()}", pager.isScrollInProgress && at() > .02f && at() < .9f)
        scope.launch { launcher.animateScrollToPage(3) }
        val drawn = mutableMapOf<Int, MutableList<Float>>()
        var frames = 0
        while (frames == 0 || pager.isScrollInProgress) {
            frame(); assertFollowing("jump, frame ${frames++}")
            for (page in visible()) drawn.getOrPut(page) { mutableListOf() } += seen.getValue(page)
            check(frames < 600) { "the pager never stopped" }
        }
        assertEquals(3, pager.settledPage)
        val turns = drawn.mapValues { (_, alphas) -> turns(alphas) }
        assertEquals("times each page's icons turned back: $drawn", mapOf(1 to 0, 2 to 1, 3 to 0), turns.filterKeys { it in 1..3 })
        assertTrue("no other page turned back: $turns", turns.filterKeys { it !in 1..3 }.values.all { it == 0 })
    }

    /** How many times [values] change direction, ignoring float noise. */
    private fun turns(values: List<Float>): Int {
        var turns = 0
        var direction = 0f
        for (i in 1 until values.size) {
            val step = values[i] - values[i - 1]
            if (abs(step) < 1e-4f) continue
            if (direction != 0f && step * direction < 0f) turns++
            direction = step
        }
        return turns
    }

    // Discover's Home button: one page is a swipe's worth, so the icons move as for a swipe.
    @Test fun `a programmatic scroll of one page moves the icons like a swipe`() {
        show()
        scope.launch { launcher.animateScrollToPage(1) }
        frame()
        assertTrue(pager.isScrollInProgress)
        settleFollowing("one page")
        assertEquals(1, pager.settledPage)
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

    // Another effect chosen, or a package update, mid-swipe: the icons go on following the pager with the effect they
    // had, on every frame, and the new one takes over once the pager has stopped, where both draw every icon at rest.
    @Test fun `another effect chosen mid-swipe takes over once the pager stops, the old one drawing until then`() {
        show()
        touch { down(center); moveBy(Offset(-width * .3f, 0f)) }
        frame(); assertMoving("swiping", 0)
        provide(other); assertFollowing("the first frame after the change")
        touch { moveBy(Offset(-width * .1f, 0f)) }
        frame(); assertFollowing("still mid-swipe")
        touch { up() }
        settleFollowing("released")
        frame(); assertStill("landed on ${pager.settledPage}")
        // The new effect now, on the next swipe: a fade to .5, not to 0.
        val sign = if (pager.currentPage == 0) -1f else 1f
        touch { down(center) }
        repeat(6) { step ->
            touch { moveBy(Offset(sign * width * .06f, 0f)) }
            frame(); assertFollowing("the new effect, step $step", other)
        }
        assertMoving("the new effect moves the icons", pager.currentPage)
        touch { up() }
        settleFollowing("the next swipe", other)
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
