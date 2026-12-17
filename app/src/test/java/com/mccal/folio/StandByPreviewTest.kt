package com.mccal.folio

import android.graphics.Rect
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The preview on StandBy 2's page ([StandByPreviewArea]) and the phone it is drawn on ([PhoneView]). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h860dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StandByPreviewTest {
    @get:Rule val compose = createComposeRule()

    private val stage = Size(900f, 700f)

    // A Galaxy Z Fold8's two screens, as it reports them upright.
    private val cover = ScreenShape(1248, 1972, 2.625f, 26f, Rect(589, 34, 659, 104))
    private val inner = ScreenShape(2448, 1848, 2.625f, 18f, Rect(1823, 18, 1901, 96))
    private val fold8 = phoneBodyOf(PhoneKind.FOLD, listOf(inner, cover))

    private fun view(body: PhoneBody, posture: StandByPosture) = PhoneView(body, phonePose(body, posture), stage, 70f)

    @Test fun aPhoneIsOfferedOnlyThePosesItCanMake() {
        assertEquals(listOf(StandByPosture.LANDSCAPE, StandByPosture.PORTRAIT), PhoneKind.of(hinge = false, flip = false).postures)
        assertEquals(StandByPosture.entries.toSet(), PhoneKind.of(hinge = true, flip = false).postures.toSet())
        assertEquals(StandByPosture.entries.toSet(), PhoneKind.of(hinge = true, flip = true).postures.toSet())
    }

    @Test fun theDrawingHasThisPhonesOwnShape() {
        assertEquals(1972 / 2.625f, fold8.long, .1f)
        assertEquals(1248 / 2.625f, fold8.half, .1f)
        assertEquals(26 / 2.625f + BEZEL, fold8.corner, .1f)
        // Outside, the camera is in the middle at the top; inside, it is on the half with the back cameras. Both tops are the same end of the hinge.
        val (outside, inside) = fold8.cameras
        assertEquals(PhoneScreen.OUTSIDE to PhoneScreen.INSIDE_BACK, outside.screen to inside.screen)
        assertEquals(fold8.half / 2, outside.y, 1f)
        assertEquals(fold8.half * .52f, inside.y, 2f)
        assertTrue(outside.x > fold8.long * .9f && inside.x > fold8.long * .9f)
    }

    @Test fun oneScreenIsEnoughForTheSize() {
        for (seen in listOf(cover, inner)) {
            val body = phoneBodyOf(PhoneKind.FOLD, listOf(seen))
            assertEquals("$seen", fold8.half / fold8.long, body.half / body.long, .04f)
            assertEquals(1, body.cameras.size)
        }
        val slab = phoneBodyOf(PhoneKind.SLAB, listOf(ScreenShape(1080, 2400, 2.625f, 60f, Rect(510, 30, 570, 90))))
        assertEquals(1200f / 1080f, slab.half / slab.long, .01f)
        assertEquals(PhoneScreen.INSIDE_COVER, slab.cameras.single().screen)
        assertTrue(slab.cameras.single().y < slab.half * .1f)
    }

    @Test fun aPhoneThatSaysNothingIsDrawnAsUsual() {
        assertEquals(PhoneBody.FOLD, phoneBodyOf(PhoneKind.FOLD, emptyList()))
        assertEquals(PhoneBody.SLAB, phoneBodyOf(PhoneKind.SLAB, listOf(ScreenShape(0, 0, 2f))))
        assertEquals("not the shape of a phone", PhoneBody.SLAB, phoneBodyOf(PhoneKind.SLAB, listOf(ScreenShape(3840, 600, 2f))))
    }

    @Test fun everyPoseFitsTheStageAndShowsTheRightScreens() {
        for (body in PhoneBody.entries + fold8) for (posture in body.postures) {
            val v = view(body, posture)
            assertTrue("$body $posture", v.bounds.left >= 69f && v.bounds.top >= 69f && v.bounds.right <= 831f && v.bounds.bottom <= 631f)
            val closed = posture == StandByPosture.TENT || body.kind == PhoneKind.FOLD && posture in listOf(StandByPosture.LANDSCAPE, StandByPosture.PORTRAIT)
            assertEquals("$body $posture outside", closed, v.seen(PhoneScreen.OUTSIDE))
            assertEquals("$body $posture inside", !closed, v.seen(PhoneScreen.INSIDE_COVER))
            // The tent's far half shows its lit inside.
            if (!closed || posture == StandByPosture.TENT) assertTrue("$body $posture back", v.seen(PhoneScreen.INSIDE_BACK))
        }
    }

    @Test fun textOnAScreenIsTheRightWayUpAndNotMirrored() {
        // With the hinge lying down a screen's own right is right and its down is down; with it standing up, the drawing is on its side.
        for (body in PhoneBody.entries + fold8) for (posture in body.postures) {
            val v = view(body, posture)
            for (screen in PhoneScreen.entries.filter { v.seen(it) }) {
                val p = floatArrayOf(0f, 0f, 100f, 0f, 0f, 100f)
                v.onScreen(screen).mapPoints(p)
                val (right, down) = (p[2] - p[0] to p[3] - p[1]) to (p[4] - p[0] to p[5] - p[1])
                if (phonePose(body, posture).roll == 0f) assertTrue("$body $posture $screen", right.first > 0f && down.second > 0f)
                else assertTrue("$body $posture $screen", right.second < 0f && down.first > 0f)
            }
        }
    }

    @Test fun aChangedSettingIsShown() {
        val fold = PhoneBody.FOLD.postures
        val scene = StandByPreviewScene(StandByPosture.LANDSCAPE, StandByPreviewTime.NIGHT)
        assertEquals(StandByPosture.TENT to StandByPreviewTime.DAY, scene.showing(setOf("tentColor"), fold).run { posture to time })
        assertEquals(StandByPreviewTime.NIGHT, scene.copy(time = StandByPreviewTime.DAY).showing(setOf("nightColor"), fold).time)
        assertEquals(StandByPreviewTime.ALARM, scene.showing(setOf("sunrise"), fold).time)
        assertEquals(StandByPreviewCard.MUSIC, scene.showing(setOf("player"), fold).card)
        assertEquals(StandByPosture.BOOK, scene.showing(setOf("book.clock", "book.flip.color"), fold).posture)
        // Reset changes everything at once, which says nothing about what to look at.
        assertEquals(scene, scene.showing(setOf("player", "sunrise"), fold))
        assertEquals("a pose the phone can't make", StandByPosture.LANDSCAPE, scene.showing(setOf("tentColor"), PhoneBody.SLAB.postures).posture)
    }

    @Test fun onlyCardsThatAreOnAreShown() {
        val off = StandByEffectiveConfig(upNext = false, infoCards = false, playerStyle = StandByPlayerStyle.OFF, timersBesideMedia = false)
        for (card in StandByPreviewCard.entries) assertTrue("$card", standByPreviewCards(card, off).isEmpty())
        val on = off.copy(infoCards = true, playerStyle = StandByPlayerStyle.CARD, timersBesideMedia = true)
        assertEquals(listOf(StandByPreviewCard.MUSIC), standByPreviewCards(StandByPreviewCard.MUSIC, on))
        assertEquals(listOf(StandByPreviewCard.TIMER, StandByPreviewCard.MONTH), standByPreviewCards(StandByPreviewCard.TIMER, on))
    }

    @Test fun aShortPageKeepsItsRoom() {
        // A Fold8's cover, lying on its side and standing up.
        assertTrue(standByPreviewHeight(600.dp, 475.dp) < 230.dp)
        assertTrue(standByPreviewHeight(475.dp, 751.dp) > 300.dp)
        assertNull(standByPreviewKept(400.dp))
        for (page in listOf(480, 700, 1200)) assertTrue(standByPreviewKept(page.dp)!! < (page * .3f).dp)
    }

    @Test fun thePreviewStaysInViewSmallerWhileThePageScrolls() {
        val state = StandByPreviewState(PhoneBody.FOLD, StandByPreviewScene(StandByPosture.TENT))
        compose.setContent {
            CompositionLocalProvider(LocalReduceMotion provides true) {
                val scroll = rememberScrollState()
                Column(Modifier.height(800.dp).testTag("page").verticalScroll(scroll)) {
                    StandByPreviewArea(StandByEffectiveConfig(activePackage = true), scroll, state)
                    Box(Modifier.fillMaxWidth().height(2000.dp))
                }
            }
        }
        val before = compose.onNodeWithTag("standby-preview").fetchSemanticsNode().boundsInRoot
        compose.onNodeWithTag("page").performTouchInput { swipeUp(startY = height * .95f, endY = height * .1f) }
        compose.waitForIdle()
        val after = compose.onNodeWithTag("standby-preview").fetchSemanticsNode().boundsInRoot
        assertEquals(0f, after.top, 1f)
        assertTrue("${before.height} to ${after.height}", after.height < before.height * .75f)
    }

    @Test fun picksAPoseAndPressesNothingInThePicture() {
        val state = StandByPreviewState(PhoneBody.FOLD, StandByPreviewScene(StandByPosture.TENT, card = StandByPreviewCard.ALARM))
        compose.setContent {
            CompositionLocalProvider(LocalReduceMotion provides true) {
                Column { StandByPreviewArea(StandByEffectiveConfig(activePackage = true), rememberScrollState(), state) }
            }
        }
        compose.onNodeWithTag("standby-pose-tabletop").performClick()
        compose.onNodeWithTag("standby-pose-tabletop").assertIsSelected()
        assertEquals(StandByPosture.TABLETOP, state.scene.posture)
        // A screen reader hears one description, not buttons that do nothing.
        compose.onAllNodesWithText(androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>().getString(R.string.alarm_snooze)).assertCountEquals(0)
        compose.onNodeWithTag("standby-full-screen", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("standby-preview-full").performClick()
        compose.onNodeWithTag("standby-full-screen", useUnmergedTree = true).assertExists()
    }
}
