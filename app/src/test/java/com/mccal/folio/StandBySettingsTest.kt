package com.mccal.folio

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w480dp-h900dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // the pretend one has no perspective
class StandBySettingsTest {
    @get:Rule val compose = createComposeRule()

    private val stage = Size(1000f, 740f)
    private fun view(body: PhoneBody, posture: StandByPosture) = PhoneView(body, phonePose(body, posture), stage, 70f)

    /** Where the middle of [shown] is in the picture. */
    private fun PhoneView.middleOf(shown: PartInPicture): Offset =
        floatArrayOf(shown.area.center.x, shown.area.center.y).also(onScreen(shown.screen)::mapPoints).let { Offset(it[0], it[1]) }

    @Test fun everyPartThatShowsCanBeTapped() {
        for (body in listOf(PhoneBody.FOLD, PhoneBody.FLIP, PhoneBody.SLAB)) for (posture in body.postures) for (card in StandByPreviewCard.entries) {
            val view = view(body, posture)
            val shown = standByPartsShown(body, posture, card).filter { view.seen(it.screen) }
            val which = "$posture on ${body.kind} with $card"
            assertTrue("$which has no clock to tap", shown.any { it.part == StandByPart.CLOCK })
            assertEquals("cards in $which", card != StandByPreviewCard.NONE, shown.any { it.part == StandByPart.CARDS })
            if (posture == StandByPosture.TENT) assertTrue("the light in $which", shown.any { it.part == StandByPart.LIGHT })
            // In a tent the half in front covers part of the one behind it, so only the light's own place is checked by hand.
            shown.filter { it.part != StandByPart.LIGHT }.forEach { assertEquals(which, it.part, view.partAt(view.middleOf(it), body, posture, card)?.part) }
            assertNull("the table is no part", view.partAt(Offset(2f, 2f), body, posture, card))
        }
    }

    @Test fun aPartTurnsThePhoneToWhereItShows() {
        val fold = PhoneBody.FOLD.postures
        val scene = StandByPreviewScene(StandByPosture.TABLETOP, card = StandByPreviewCard.NONE)
        assertEquals(StandByPosture.TENT, scene.facing(StandByPart.LIGHT, fold).posture)
        assertEquals(StandByPosture.LANDSCAPE, scene.copy(posture = StandByPosture.LANDSCAPE).facing(StandByPart.LIGHT, PhoneBody.SLAB.postures).posture)
        assertEquals(StandByPreviewTime.NIGHT, scene.facing(StandByPart.NIGHT, fold).time)
        assertEquals(StandByPreviewCard.MONTH, scene.facing(StandByPart.CARDS, fold).card)
        assertEquals(StandByPosture.TABLETOP, scene.facing(StandByPart.CLOCK, fold).posture)
    }

    @Test fun aColorCanBeAnyColorAndStaysReadable() {
        val set = { id: String, value: String -> TweakOptions.value(TweakOptions.set(emptyMap(), STANDBY2_ID, id, value), STANDBY2_ID, id) }
        assertEquals("#3366FF", set("clockColor", "#3366FF"))
        assertEquals("#3366FF", set("tentColor", "#3366FF"))
        assertEquals("white", set("clockColor", "#nothex"))
        assertEquals("white", set("clockColor", "3366FF"))
        assertEquals("red", set("nightColor", "#3366FF"))
        assertEquals(Color(0xFF3366FF), standByClockColor("#3366FF"))
        assertTrue("black would be lost on black", standByClockColor("#000000") != Color.Black)
        assertEquals(FolioColors.StandByMint, standByClockColor("mint"))
    }

    private fun show(): () -> LauncherState {
        var state by mutableStateOf(LauncherState(installedTweaks = setOf(STANDBY2_ID), standBy2 = true))
        compose.setContent {
            val scroll = rememberScrollState()
            Column(Modifier.width(440.dp).verticalScroll(scroll)) {
                StandBySettings(state, scroll) { id, value -> state = state.copy(tweakOptions = TweakOptions.set(state.tweakOptions, STANDBY2_ID, id, value)) }
            }
        }
        return { state }
    }

    @Test fun lightIsOnlyForAPhoneThatFolds() {
        show()
        compose.onNodeWithTag("standby-part-light").assertDoesNotExist()
        compose.onNodeWithTag("standby-part-night").assertExists()
    }

    @Test fun aButtonOpensOnlyItsOwnSettings() {
        show()
        compose.onNodeWithTag("standby-panel-clock").assertExists()
        compose.onNodeWithTag("standby-part-night").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("tweak-option-standby2-nightMode").assertExists()
        compose.onNodeWithTag("standby-panel-clock").assertDoesNotExist()
        compose.onNodeWithTag("standby-part-cards").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("tweak-option-standby2-player").assertExists()
    }

    @Test fun aColorIsPickedWithOneTapAndAnyColorOpensTheSliders() {
        val state = show()
        val saved = { TweakOptions.value(state().tweakOptions, STANDBY2_ID, "clockColor") }
        compose.onNodeWithTag("standby-part-color").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onAllNodesWithContentDescription("Mint")[0].performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals("mint", saved())
        compose.onNodeWithTag("color-hue", useUnmergedTree = true).assertDoesNotExist()
        compose.onAllNodesWithContentDescription("Any color")[0].performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals("it starts from the color in use", hexOf(FolioColors.StandByMint.toArgb()), saved())
        compose.onNodeWithTag("color-hue", useUnmergedTree = true).assertExists()
    }

    @Test fun tappingTheClockOnThePhoneOpensItsSettings() {
        show()
        compose.onNodeWithTag("standby-part-night").performScrollTo().performClick()
        compose.waitForIdle()
        // Robolectric's phone doesn't fold, so it starts flat on its side, with the month to the right of the clock.
        compose.onNodeWithTag("standby-preview").performScrollTo().performTouchInput { click(Offset(width * .3f, height * .5f)) }
        compose.waitForIdle()
        compose.onNodeWithTag("standby-part-clock").assertIsSelected()
    }
}
