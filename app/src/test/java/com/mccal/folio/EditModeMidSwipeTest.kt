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
 * Home's edit mode starting or ending while a swipe moves the pager, through Folio's real paths ([HomePagerHarness]):
 * a finger on onePageGestures, Wave resolved as LauncherScreen resolves it, and edit mode written as `homeEdit.active`
 * is, which takes the icon effect away (LauncherScreen: `drawnPageEffect?.icons?.takeIf { !homeEdit.active }`).
 *
 * Every frame is checked: edit mode starting leaves every icon at rest on the first frame it is on and for the rest of
 * the swipe; edit mode ending mid-swipe brings nothing back until the pager has stopped; and once the pager has
 * stopped with edit mode off, every icon is at rest and the next swipe has them following on every frame.
 *
 * What edit mode draws on an icon (its badge and the rest) is inside the icon's layer, so an icon at rest means its
 * controls are too. How edit mode gets turned on mid-swipe is not exercised here: the state is written directly.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class EditModeMidSwipeTest {
    @get:Rule val compose = createComposeRule()
    private val home = HomePagerHarness(compose)

    @After fun motion() = FolioMotion.use(false)

    /** Finger down and [steps] drag steps toward the next page, each frame checked with [each]. */
    private fun drag(what: String, steps: Int, each: (String) -> Unit) {
        repeat(steps) { step ->
            home.touch { moveBy(Offset(-width * .05f, 0f)) }
            home.frame(); each("$what, step $step")
        }
    }

    @Test fun `edit mode starting mid-swipe leaves every icon at rest at once, through the landing and after`() = startsMidSwipe(false)

    @Test fun `edit mode starting mid-swipe leaves every icon at rest at once, through the landing and after, with New motion`() =
        startsMidSwipe(true)

    private fun startsMidSwipe(newMotion: Boolean) {
        home.show(newMotion, startPage = 2)
        home.touch { down(center) }
        drag("swiping", 7, home::assertFollowing)
        home.assertMoving("swiping", 2)
        home.setEditing(true); home.assertStill("the first frame in edit mode")
        drag("in edit mode, finger still down", 3, home::assertStill)
        home.touch { up() }
        home.settle("landing in edit mode", home::assertStill)
        home.assertStill("landed in edit mode")
        // A swipe in edit mode moves no icon.
        home.touch { down(center) }
        drag("swiping in edit mode", 6, home::assertStill)
        home.touch { up() }
        home.settle("landing in edit mode", home::assertStill)
        home.setEditing(false); home.assertStill("edit mode off, at rest")
        home.assertRestedAndFree("after edit mode")
    }

    @Test fun `edit mode starting as a swipe lands leaves every icon at rest at once`() = startsLanding(false)

    @Test fun `edit mode starting as a swipe lands leaves every icon at rest at once, with New motion`() = startsLanding(true)

    private fun startsLanding(newMotion: Boolean) {
        home.show(newMotion, startPage = 2)
        home.touch { down(center) }
        drag("swiping", 8, home::assertFollowing)
        home.touch { up() }
        home.frame(); home.assertFollowing("landing")
        check(home.pager.isScrollInProgress) { "the swipe is still landing" }
        home.setEditing(true); home.assertStill("the first frame in edit mode")
        home.settle("landing in edit mode", home::assertStill)
        home.setEditing(false)
        home.assertRestedAndFree("after edit mode")
    }

    @Test fun `edit mode ending mid-swipe brings no icon back until the pager stops`() = endsMidSwipe(false)

    @Test fun `edit mode ending mid-swipe brings no icon back until the pager stops, with New motion`() = endsMidSwipe(true)

    private fun endsMidSwipe(newMotion: Boolean) {
        home.show(newMotion, startPage = 2)
        home.setEditing(true)
        home.touch { down(center) }
        drag("swiping in edit mode", 5, home::assertStill)
        home.setEditing(false); home.assertStill("the first frame out of edit mode, mid-swipe")
        drag("out of edit mode, finger still down", 4, home::assertStill)
        home.touch { up() }
        home.settle("landing", home::assertStill)
        home.assertRestedAndFree("after the swipe")
    }
}
