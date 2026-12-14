package com.mccal.folio

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Reduce Motion turning on or off while a swipe moves Home's pager, through Folio's real paths ([HomePagerHarness]),
 * with Spin chosen: its page shrinks as it leaves and its icons turn, so both the page layer and the icon layers show.
 * Reduce Motion is provided as MainActivity provides it (LocalReduceMotion), which takes the whole effect away
 * (LauncherScreen). It can change while Home is on screen: the power look comes and goes with power saving.
 *
 * Every frame is checked:
 * - Turning on falls back at once: on the first frame every page is flat and every icon at rest, and they stay so.
 * - Turning off brings nothing back mid-swipe: pages flat and icons at rest until the pager stops
 *   ([rememberDrawnPageEffect], [ProvideIconEffect]). Before the fix the page snapped into its shrink on the next frame.
 * - Another effect chosen mid-swipe: the pages go on drawing the old one until the pager stops.
 * Then the pager has stopped on a whole page, nothing is left turned, shrunk or held, and the next swipe follows.
 *
 * The state is written directly; how the system or the power look reaches it is not exercised here.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class ReduceMotionMidSwipeTest {
    @get:Rule val compose = createComposeRule()
    private val home = HomePagerHarness(compose, effect = PageEffect.SPIN.spec!!)

    @After fun motion() = FolioMotion.use(false)

    private fun drag(what: String, steps: Int, each: (String) -> Unit) {
        repeat(steps) { step ->
            home.touch { moveBy(Offset(-width * .05f, 0f)) }
            home.frame(); each("$what, step $step")
        }
    }

    private fun neutral(what: String) { home.assertStill(what); home.assertPagesFlat(what) }
    private fun following(what: String) { home.assertFollowing(what); home.assertPagesFollowing(what) }

    @Test fun `Reduce Motion turning on mid-swipe falls back at once, through the landing and after`() = onMidSwipe(false)

    @Test fun `Reduce Motion turning on mid-swipe falls back at once, through the landing and after, with New motion`() =
        onMidSwipe(true)

    private fun onMidSwipe(newMotion: Boolean) {
        home.show(newMotion, startPage = 2)
        home.touch { down(center) }
        drag("swiping", 7, ::following)
        home.assertMoving("swiping", 2); home.assertPagesMoving("swiping")
        home.setReduceMotion(true); neutral("the first frame with Reduce Motion")
        drag("Reduce Motion, finger still down", 3, ::neutral)
        home.touch { up() }
        home.settle("landing with Reduce Motion", ::neutral)
        home.touch { down(center) }
        drag("swiping with Reduce Motion", 6, ::neutral)
        home.touch { up() }
        home.settle("landing with Reduce Motion", ::neutral)
        home.setReduceMotion(false); neutral("Reduce Motion off, at rest")
        home.assertRestedAndFree("after Reduce Motion")
    }

    @Test fun `Reduce Motion turning on as a swipe lands falls back at once`() = onLanding(false)

    @Test fun `Reduce Motion turning on as a swipe lands falls back at once, with New motion`() = onLanding(true)

    private fun onLanding(newMotion: Boolean) {
        home.show(newMotion, startPage = 2)
        home.touch { down(center) }
        drag("swiping", 8, ::following)
        home.touch { up() }
        home.frame(); following("landing")
        check(home.pager.isScrollInProgress) { "the swipe is still landing" }
        home.setReduceMotion(true); neutral("the first frame with Reduce Motion")
        home.settle("landing with Reduce Motion", ::neutral)
        home.setReduceMotion(false)
        home.assertRestedAndFree("after Reduce Motion")
    }

    @Test fun `Reduce Motion turning off mid-swipe brings nothing back until the pager stops`() = offMidSwipe(false)

    @Test fun `Reduce Motion turning off mid-swipe brings nothing back until the pager stops, with New motion`() =
        offMidSwipe(true)

    private fun offMidSwipe(newMotion: Boolean) {
        home.show(newMotion, startPage = 2)
        home.setReduceMotion(true)
        home.touch { down(center) }
        drag("swiping with Reduce Motion", 5, ::neutral)
        home.setReduceMotion(false); neutral("the first frame without Reduce Motion, mid-swipe")
        drag("Reduce Motion off, finger still down", 4, ::neutral)
        home.touch { up() }
        home.settle("landing", ::neutral)
        home.assertRestedAndFree("after the swipe")
    }

    @Test fun `another effect chosen mid-swipe leaves the pages drawing the old one until the pager stops`() {
        home.show(startPage = 2)
        home.touch { down(center) }
        drag("swiping with Spin", 5, ::following)
        home.choose(PageEffect.CUBE.spec!!)
        home.assertPagesFollowing("the first frame after Cube was chosen")
        home.assertStill("Cube moves no icon: Spin's icons go still at once")
        drag("Cube chosen, finger still down", 3) { home.assertPagesFollowing(it); home.assertStill(it) }
        home.touch { up() }
        home.settle("landing") { home.assertPagesFollowing(it); home.assertStill(it) }
        home.assertPagesFlat("landed")
        // Cube now: the next swipe turns the pages, and no longer draws Spin's shrink.
        home.touch { down(center) }
        drag("swiping with Cube", 6) { home.assertStill(it) }
        home.assertPagesMoving("swiping with Cube")
        val page = home.pager.currentPage
        check(home.pageDrawn.getValue(page).turn != 0f) { "Cube turns the page: ${home.pageDrawn[page]}" }
        home.touch { up() }
    }
}
