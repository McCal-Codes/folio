package com.mccal.folio

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.DefaultCameraDistance
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import kotlin.math.abs

/**
 * Home's pager as LauncherScreen builds it, for gesture tests that check every frame with the test clock paused:
 * - Folio's own gesture path (onePageGestures with PageGestureLimits) on a box around a HorizontalPager with the same
 *   one-page fling, so a finger pages Home exactly as it does in the app.
 * - Every animated scroll through LauncherPager, so a Home press runs through [IconEffectHold.jump]; [pressHome] picks
 *   its page with [homePressPage], as Home's press handler does.
 * - A built-in effect ([effect], Wave unless a test picks another) resolved as LauncherScreen resolves it: none with
 *   [reduceMotion] (provided as LocalReduceMotion, as MainActivity provides it), the page effect on every page through
 *   [rememberDrawnPageEffect] and [Modifier.pageEffect]'s own block (recorded in [pageDrawn]), and its icons provided around each Home page
 *   ([ProvideIconEffect]) unless Home is in edit mode ([editing], as `homeEdit.active`).
 * - Each page holds one row of [GRID_COLUMNS] icons, each with the layer [Modifier.iconEffect] gives it: the same call,
 *   in the same order, reading the same host. The layer block also records what it drew ([drawn]) and, without
 *   observing anything more, what following the pager with Wave would draw ([follow]), so a test can say on any frame
 *   whether each icon is still, following, or neither.
 */
internal class HomePagerHarness(
    private val compose: ComposeContentTestRule,
    /** The effect chosen in Flipbook: a built-in one with icon effects. */
    val effect: PageEffectSpec = PageEffect.WAVE.spec!!,
    private val pages: Int = 6,
) {
    val icons: IconEffect = effect.icons!!
    /** Home's edit mode, as LauncherScreen's `homeEdit.active`. */
    val editing = mutableStateOf(false)
    /** Reduce Motion, provided as MainActivity provides it (system animation scale, Folio's setting, or the power look). */
    val reduceMotion = mutableStateOf(false)
    /** The effect chosen now: [effect] until a test picks another mid-swipe (another effect chosen, a package update). */
    val chosen = mutableStateOf(effect)

    lateinit var pager: PagerState
    lateinit var scope: CoroutineScope
    lateinit var launcher: LauncherPager
    lateinit var hold: IconEffectHold
    lateinit var limits: PageGestureLimits

    /** One icon layer's transform. */
    data class Layer(val alpha: Float, val scale: Float, val x: Float, val y: Float, val turn: Float) {
        fun near(other: Layer, tolerance: Float) = abs(alpha - other.alpha) <= tolerance && abs(scale - other.scale) <= tolerance &&
            abs(x - other.x) <= tolerance * 100 && abs(y - other.y) <= tolerance * 100 && abs(turn - other.turn) <= tolerance * 100
    }

    private val rest = Layer(1f, 1f, 0f, 0f, 0f)
    private fun GraphicsLayerScope.layer() = Layer(alpha, scaleX, translationX, translationY, rotationZ)
    private fun GraphicsLayerScope.reset() { alpha = 1f; scaleX = 1f; scaleY = 1f; translationX = 0f; translationY = 0f; rotationZ = 0f }
    /** A page layer's transform, the turn being around the vertical axis. */
    private fun GraphicsLayerScope.pageLayer() = Layer(alpha, scaleX, translationX, translationY, rotationY)
    private fun GraphicsLayerScope.resetPage() {
        reset(); rotationY = 0f; transformOrigin = TransformOrigin.Center; cameraDistance = DefaultCameraDistance
    }
    private fun PagerState.travel(spec: PageEffectSpec) =
        if (spec.shiftsSideways) layoutInfo.let { it.pageSize + it.pageSpacing }.toFloat() else 0f

    /** What each icon's layer drew last, by page and column. */
    val drawn = mutableMapOf<Pair<Int, Int>, Layer>()
    /** What the same layer would have drawn following the pager with Wave, on the same frame. */
    val follow = mutableMapOf<Pair<Int, Int>, Layer>()
    /** What each page's layer drew last, and what it would draw following the pager with [effect]. */
    val pageDrawn = mutableMapOf<Int, Layer>()
    val pageFollow = mutableMapOf<Int, Layer>()

    fun show(newMotion: Boolean = false, startPage: Int = 0) {
        FolioMotion.use(newMotion)
        compose.setContent { CompositionLocalProvider(LocalReduceMotion provides reduceMotion.value) {
            pager = rememberPagerState(initialPage = startPage, pageCount = { pages })
            scope = rememberCoroutineScope()
            hold = rememberIconEffectHold(pager)
            launcher = remember(pager, hold) { LauncherPager(pager, 0, hold) }
            limits = remember(pager) { PageGestureLimits(pager) }
            // As LauncherScreen resolves them (the gate open, nothing being dragged): off with Reduce Motion, icons off in edit mode.
            val pageEffect = if (!LocalReduceMotion.current) chosen.value else PageEffect.NONE.spec
            val drawnPageEffect = rememberDrawnPageEffect(pageEffect, hold)
            val homeIconEffect = drawnPageEffect?.icons?.takeIf { !editing.value }
            Box(Modifier.fillMaxSize().onePageGestures(pager, limits).testTag("pager")) {
                HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1,
                    flingBehavior = PagerDefaults.flingBehavior(pager, pagerSnapDistance = limits)) { page ->
                    ProvideIconEffect(homeIconEffect, pager, page, hold) {
                        val host = LocalIconEffect.current // as HomeWorkspace reads it, in composition
                        // Modifier.pageEffect's own block when there is an effect. Without one the app adds no layer at all;
                        // here a layer that sets nothing still records, so each frame says what the page drew.
                        Box(Modifier.fillMaxSize().graphicsLayer {
                            val position = pager.pagePosition(page)
                            Snapshot.withoutReadObservation {
                                applyPageEffect(effect, position, size.width, size.height, pager.travel(effect))
                                pageFollow[page] = pageLayer()
                                resetPage()
                            }
                            drawnPageEffect?.let { applyPageEffect(it, position, size.width, size.height, pager.travel(it)) }
                            pageDrawn[page] = pageLayer()
                        }) {
                            Row(Modifier.fillMaxWidth().height(96.dp)) {
                                repeat(GRID_COLUMNS) { column ->
                                    Box(Modifier.weight(1f).height(96.dp).graphicsLayer {
                                        Snapshot.withoutReadObservation {
                                            applyIconEffect(icons, pager.pagePosition(page), column, GRID_COLUMNS, size.width, size.height)
                                            follow[page to column] = layer()
                                            reset()
                                        }
                                        // Modifier.iconEffect's own block.
                                        host?.let { applyIconEffect(it.effect, it.position(), column, GRID_COLUMNS, size.width, size.height) }
                                        drawn[page to column] = layer()
                                    })
                                }
                            }
                        }
                    }
                }
            }
        } }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
    }

    fun frame() = compose.mainClock.advanceTimeByFrame()
    fun touch(block: TouchInjectionScope.() -> Unit) = compose.onNodeWithTag("pager").performTouchInput(block)
    fun at() = pager.currentPage + pager.currentPageOffsetFraction
    fun visible() = pager.layoutInfo.visiblePagesInfo.map { it.index }

    /** Home pressed with Folio in front and nothing open: the page Home's press handler picks, scrolled to as it does. */
    fun pressHome(): Job {
        val page = homePressPage(alreadyInFront = true, somethingOpen = false, focusPage = null,
            currentPage = launcher.currentPage, homePages = pages, lastHomePage = 0)
        return scope.launch { launcher.animateScrollToPage(page) }
    }

    /** Edit mode on or off, written as the app writes state, then one frame. */
    fun setEditing(on: Boolean) {
        editing.value = on
        Snapshot.sendApplyNotifications()
        frame()
    }

    /** Another effect chosen, written as the app writes state, then one frame. */
    fun choose(spec: PageEffectSpec) {
        chosen.value = spec
        Snapshot.sendApplyNotifications()
        frame()
    }

    /** Reduce Motion on or off, written as the app writes state, then one frame. */
    fun setReduceMotion(on: Boolean) {
        reduceMotion.value = on
        Snapshot.sendApplyNotifications()
        frame()
    }

    /** Every visible page drawn flat: no turn, no shrink, no shift. */
    fun assertPagesFlat(what: String) {
        for (page in visible()) assertEquals("$what: page $page", rest, pageDrawn.getValue(page))
    }

    /** Every visible page drawn where [effect] puts it with the pager where it is. */
    fun assertPagesFollowing(what: String) {
        for (page in visible()) {
            val want = pageFollow.getValue(page)
            val got = pageDrawn.getValue(page)
            assertTrue("$what: page $page drew $got, following is $want (pager at ${at()})", got.near(want, 1e-4f))
        }
    }

    /** At least one visible page visibly turned, shrunk or shifted. */
    fun assertPagesMoving(what: String) {
        assertTrue("$what: every page drew flat (pager at ${at()})", visible().any { !pageDrawn.getValue(it).near(rest, 2e-3f) })
    }

    /** Every icon on every visible page at rest. */
    fun assertStill(what: String) {
        for (page in visible()) for (column in 0 until GRID_COLUMNS)
            assertEquals("$what: page $page column $column", rest, drawn.getValue(page to column))
    }

    /** Every icon on every visible page where Wave puts it with the pager where it is, not held at rest. */
    fun assertFollowing(what: String) {
        for (page in visible()) for (column in 0 until GRID_COLUMNS) {
            val want = follow.getValue(page to column)
            val got = drawn.getValue(page to column)
            assertTrue("$what: page $page column $column drew $got, following is $want (pager at ${at()})", got.near(want, 1e-4f))
        }
    }

    /** At least one icon on [page] visibly away from rest. */
    fun assertMoving(what: String, page: Int) {
        val moved = (0 until GRID_COLUMNS).map { drawn.getValue(page to it) }.filter { !it.near(rest, 2e-2f) }
        assertTrue("$what: no icon on page $page moved (pager at ${at()})", moved.isNotEmpty())
    }

    /** Frames until the pager stops, checking every frame with [check]. */
    fun settle(what: String, each: (String) -> Unit) {
        var frames = 0
        while (pager.isScrollInProgress) {
            frame(); each("$what, frame ${frames++}")
            check(frames < 600) { "the pager never stopped" }
        }
        frame() // the hold lets go on the frame after the pager stops
    }

    /**
     * The pager stopped on a whole page with every icon at rest, and nothing holding them: the next swipe, from there and
     * at once, has the icons following the pager on every frame and visibly moving.
     */
    fun assertRestedAndFree(what: String) {
        assertTrue("$what: the pager stopped (at ${at()})", !pager.isScrollInProgress)
        assertEquals("$what: a whole page", 0f, pager.currentPageOffsetFraction, 1e-3f)
        assertStill("$what, at rest")
        assertPagesFlat("$what, at rest")
        val sign = if (pager.currentPage == 0) -1f else 1f
        touch { down(center) }
        repeat(8) { step ->
            touch { moveBy(Offset(sign * width * .06f, 0f)) }
            frame(); assertFollowing("$what, next swipe step $step"); assertPagesFollowing("$what, next swipe step $step")
        }
        assertMoving("$what, next swipe", pager.currentPage)
        touch { up() }
        settle("$what, next swipe landing", ::assertFollowing)
        assertStill("$what, next swipe landed")
    }
}
