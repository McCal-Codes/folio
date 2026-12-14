package com.mccal.folio

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createComposeRule
import kotlinx.coroutines.Job
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

/**
 * A finger interrupting a Home jump, through Folio's real paths ([HomePagerHarness]): Home pressed on the last page
 * (homePressPage, LauncherPager, IconEffectHold.jump), then a finger on Home's own gesture path (onePageGestures).
 *
 * The finger lands on a frame chosen by what the pager reports, never by a count of frames: the jump still running
 * (its scroll in progress, its coroutine active, its target page 0) at one of the three moments a person can catch it:
 * - its first frame, where Compose has already cut to the page next to the target and that page sits whole;
 * - mid-flight, with two pages on screen and every icon held still (a tap there too: it stops the jump, as any
 *   touch-down on Home's pager does, and letting go lands on the nearest page);
 * - its last frames, where the page is already whole but the spring has not finished.
 *
 * Every frame is checked from the press to the end of the swipe after: icons held still while the jump owns the pager
 * and through a catch mid-flight (the hold's design: letting go there would snap icons into place), or following the
 * finger on every frame when it caught the jump with a page whole (letting go there moves nothing). Then the pager has
 * stopped on a whole page, every icon of Wave is at rest, and nothing holds the next swipe.
 *
 * What these catch: a hold that lets go when the jump is called off (the touch-down stops it, as any touch on Home's
 * pager does) snaps every icon into place on the frame after the finger lands; the mid-flight catch and the tap fail
 * on that frame. A touch can't reach the interruption bug ea2d3912 fixed (c55ebae4: a refused or cancelled jump left
 * the latch set): with that hold, the latch was already clear by the frame the finger's drag starts, here at least.
 * The refused and cancelled jumps in IconEffectHoldTest are the ones that fail with it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class HomeJumpInterruptTest {
    @get:Rule val compose = createComposeRule()
    private val home = HomePagerHarness(compose)

    @After fun motion() = FolioMotion.use(false)

    /** Home pressed on the last page, then frames, each one checked still, until [moment] says the finger lands. */
    private fun pressHomeUntil(what: String, moment: () -> Boolean): Job {
        val job = home.pressHome()
        var frames = 0
        while (true) {
            home.frame()
            assertJumpRunning("$what, frame $frames")
            home.assertStill("$what, jump frame $frames")
            if (moment()) return job.also { assertTrue("the jump is the one running", it.isActive) }
            check(++frames < 120) { "$what never came while the jump ran" }
        }
    }

    private fun assertJumpRunning(what: String) =
        assertTrue("$what: the jump is running (scrolling ${home.pager.isScrollInProgress}, target ${home.pager.targetPage})",
            home.pager.isScrollInProgress && home.pager.targetPage == 0)

    private fun whole() = abs(home.pager.currentPageOffsetFraction) < 1e-3f

    // -- Mid-flight: the hold keeps every icon still through the catch, the drag and the landing.

    @Test fun `a finger that catches a Home jump mid-flight keeps every icon still until the pager stops`() = midFlight(false)

    @Test fun `a finger that catches a Home jump mid-flight keeps every icon still until the pager stops, with New motion`() =
        midFlight(true)

    private fun midFlight(newMotion: Boolean) {
        home.show(newMotion, startPage = 5)
        val jump = pressHomeUntil("mid-flight") { home.at() in .25f..(.75f) }
        val caughtAt = home.at()
        home.touch { down(center) }
        home.frame()
        assertTrue("the finger stopped the jump", jump.isCancelled)
        assertTrue("the pager stays where the finger caught it (${home.at()}, caught at $caughtAt)", home.at() == caughtAt)
        home.assertStill("finger down")
        var last = home.at()
        repeat(8) { step ->
            home.touch { moveBy(Offset(-width * .05f, 0f)) }
            home.frame()
            home.assertStill("caught, drag step $step")
            assertTrue("step $step: the pager moves on from where it was (${home.at()} after $last)", abs(home.at() - last) < .2f)
            last = home.at()
        }
        home.touch { up() }
        home.settle("released", home::assertStill)
        home.assertRestedAndFree("after the mid-flight catch")
    }

    // -- First frame: a page whole on screen, so the finger's swipe is an ordinary one.

    @Test fun `a finger that catches a Home jump on its first frame swipes with the icons following`() = wholePage(false, last = false)

    @Test fun `a finger that catches a Home jump on its first frame swipes with the icons following, with New motion`() =
        wholePage(true, last = false)

    // -- Last frames: the page already whole, the spring not yet done. Where the emulator's adb touch kept landing.

    @Test fun `a finger that catches a Home jump in its last frames swipes with the icons following`() = wholePage(false, last = true)

    @Test fun `a finger that catches a Home jump in its last frames swipes with the icons following, with New motion`() =
        wholePage(true, last = true)

    private fun wholePage(newMotion: Boolean, last: Boolean) {
        home.show(newMotion, startPage = 5)
        val what = if (last) "last frames" else "first frame"
        // Last frames: on page 0 already; first frame: on page 1, the page Compose cuts to beside the target.
        val jump = pressHomeUntil(what) { whole() && home.pager.currentPage == if (last) 0 else 1 }
        val caughtOn = home.pager.currentPage
        home.touch { down(center); moveBy(Offset(-width * .05f, 0f)) }
        home.frame()
        assertTrue("the finger took the pager from the jump", jump.isCancelled)
        home.assertFollowing("the frame the finger took over")
        repeat(8) { step ->
            home.touch { moveBy(Offset(-width * .05f, 0f)) }
            home.frame(); home.assertFollowing("$what catch, drag step $step")
        }
        home.assertMoving("$what catch, mid-swipe", caughtOn)
        home.touch { up() }
        home.settle("released", home::assertFollowing)
        home.assertRestedAndFree("after the $what catch")
    }

    // -- A tap: the finger stops the jump where it is, and letting go lands on the nearest page, icons still throughout.

    @Test fun `a tap during a Home jump stops it, and letting go lands on the nearest page with every icon still`() = tap(false)

    @Test fun `a tap during a Home jump stops it, and letting go lands on the nearest page with every icon still, with New motion`() =
        tap(true)

    private fun tap(newMotion: Boolean) {
        home.show(newMotion, startPage = 5)
        val jump = pressHomeUntil("tap") { home.at() in .25f..(.75f) }
        val caughtAt = home.at()
        home.touch { down(center) }
        home.frame()
        assertTrue("the finger stopped the jump", jump.isCancelled)
        home.assertStill("finger down")
        home.touch { up() }
        home.settle("let go", home::assertStill)
        assertTrue("landed on the nearest page to $caughtAt, not ${home.at()}", home.at() == Math.round(caughtAt).toFloat())
        home.assertRestedAndFree("after the tap")
    }
}
