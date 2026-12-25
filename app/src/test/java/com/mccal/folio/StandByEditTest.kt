package com.mccal.folio

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.service.dreams.DreamService
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers

private val context: Context get() = ApplicationProvider.getApplicationContext()

/** StandBy 2 on, with night off so the clock can be held whatever time the tests run. */
private fun saveStandBy2() {
    FolioSettingsBridge.liveModel = null
    val state = LauncherState(
        installedTweaks = setOf(STANDBY2_ID),
        standBy2 = true,
        tweakOptions = mapOf(STANDBY2_ID to mapOf("nightMode" to "never")),
    )
    context.getSharedPreferences(SettingKeys.PREFS, 0).edit().putString(SettingKeys.STATE, encodeLauncherState(state).toString()).commit()
}

private fun savedOptions(): Map<String, String> {
    val raw = context.getSharedPreferences(SettingKeys.PREFS, 0).getString(SettingKeys.STATE, "{}")!!
    return decodeLauncherState(raw, null).tweakOptions[STANDBY2_ID].orEmpty()
}

private fun lockPhone(locked: Boolean) = shadowOf(context.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(locked)

/** The middle of the clock: it fills the left half when the phone is on its side. */
private fun TouchInjectionScope.clock() = Offset(width * .25f, height * .5f)

/** Holding the clock in the real screen saver, whose window has no activity behind it to send Back to. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w900dp-h420dp-land")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StandByScreenSaverEditTest {
    @get:Rule val compose = createEmptyComposeRule()

    /** Beta 9 crashed here, and took Home down with it: "No OnBackPressedDispatcherOwner was provided". */
    @Test fun `holding the clock in the screen saver edits it without a crash`() {
        saveStandBy2()
        lockPhone(false)
        val saver = Robolectric.buildService(StandByScreenSaver::class.java).create().get()
        val window = Robolectric.buildActivity(Activity::class.java).setup().get().window
        ReflectionHelpers.setField(DreamService::class.java, saver, "mWindow", window) // as DreamService does
        saver.onAttachedToWindow()
        saver.onDreamingStarted()
        compose.onRoot().performTouchInput { longClick(clock()) }
        compose.onNodeWithText("Done").assertExists()
        saver.onDreamingStopped()
        saver.onDetachedFromWindow()
    }
}

/** A locked phone shows StandBy but can't be used to change it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w900dp-h420dp-land")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StandByLockedEditTest {
    @get:Rule val compose = createComposeRule()

    @Before fun standBy2() = saveStandBy2()

    private val buzzes = mutableListOf<HapticFeedbackType>()
    private val haptic = object : HapticFeedback {
        override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) { buzzes += hapticFeedbackType }
    }

    private fun show() = compose.setContent {
        // Reduce Motion: a swipe can land on a clock whose second hand sweeps forever, and the test would wait for it.
        CompositionLocalProvider(LocalHapticFeedback provides haptic, LocalReduceMotion provides true) {
            StandByFace(
                status = DeviceStatus(battery = 83, charging = true),
                posture = StandByPosture.LANDSCAPE,
                config = StandByEffectiveConfig(activePackage = true, nightMode = StandByNightMode.NEVER),
                locked = true, // what the screen saver passes, locked or not
            )
        }
    }
    private fun hold() = compose.onRoot().performTouchInput { longClick(clock()) }

    @Test fun `holding the clock on an unlocked phone edits it`() {
        lockPhone(false)
        show()
        hold()
        compose.onNodeWithText("Done").assertExists()
    }

    @Test fun `the screen around StandBy hears when editing starts and ends, so the full-screen preview can hide its pose tabs`() {
        lockPhone(false)
        val heard = mutableListOf<Boolean>()
        compose.setContent {
            CompositionLocalProvider(LocalHapticFeedback provides haptic, LocalReduceMotion provides true) {
                StandByFace(
                    status = DeviceStatus(battery = 83, charging = true),
                    posture = StandByPosture.LANDSCAPE,
                    config = StandByEffectiveConfig(activePackage = true, nightMode = StandByNightMode.NEVER),
                    locked = true,
                    onEditing = { heard += it },
                )
            }
        }
        compose.waitForIdle()
        assertEquals(listOf(false), heard)
        hold()
        compose.waitForIdle()
        assertEquals(listOf(false, true), heard)
        compose.onNodeWithText("Cancel").performClick()
        compose.waitForIdle()
        assertEquals(listOf(false, true, false), heard)
    }

    @Test fun `holding the clock on a locked phone does nothing, not even a buzz`() {
        lockPhone(true)
        show()
        hold()
        compose.onNodeWithText("Done").assertDoesNotExist()
        assertEquals(emptyList<HapticFeedbackType>(), buzzes)
    }

    private fun swipeLeft(dp: Float = 100f) {
        compose.onRoot().performTouchInput {
            down(clock())
            repeat(10) { moveBy(Offset(-dp / 10 * density, 0f)) }
            up()
        }
        compose.waitForIdle()
    }
    private fun swiped() = StandByProfiles.pickClock(StandByPosture.LANDSCAPE, STANDBY_CLOCK_STYLES[1].first)

    @Test fun `holding the clock on a locked phone says to unlock it`() {
        lockPhone(true)
        show()
        hold()
        compose.onNodeWithText("Unlock to customize").assertExists()
    }

    @Test fun `Done keeps the clock for this posture only, and Cancel keeps nothing`() {
        lockPhone(false)
        show()
        val before = savedOptions()
        hold()
        swipeLeft()
        assertEquals("nothing is saved until Done", before, savedOptions())
        compose.onNodeWithText("Cancel").performClick()
        compose.waitForIdle()
        assertEquals(before, savedOptions())

        hold()
        swipeLeft()
        compose.onNodeWithText("Done").performClick()
        compose.waitForIdle()
        assertEquals(before + swiped(), savedOptions())
    }

    @Test fun `each swipe moves on to the next clock`() {
        lockPhone(false)
        show()
        val picked = List(3) {
            hold()
            swipeLeft()
            compose.onNodeWithText("Done").performClick()
            compose.waitForIdle()
            savedOptions()["landscape.clock"]
        }
        assertEquals(STANDBY_CLOCK_STYLES.drop(1).take(3).map { it.first.name.lowercase() }, picked)
    }

    @Test fun `a long swipe still moves one clock`() {
        lockPhone(false)
        show()
        hold()
        swipeLeft(dp = 300f)
        compose.onNodeWithText("Done").performClick()
        compose.waitForIdle()
        assertEquals(STANDBY_CLOCK_STYLES[1].first.name.lowercase(), savedOptions()["landscape.clock"])
    }

    @Test fun `two swipes in one edit go two clocks on`() {
        lockPhone(false)
        show()
        hold()
        swipeLeft()
        swipeLeft()
        compose.onNodeWithText("Done").performClick()
        compose.waitForIdle()
        assertEquals(STANDBY_CLOCK_STYLES[2].first.name.lowercase(), savedOptions()["landscape.clock"])
    }

    @Test fun `color and size are kept for the clock they were chosen on`() {
        lockPhone(false)
        show()
        hold()
        compose.onNodeWithText("Color").performClick()
        compose.onNodeWithContentDescription("Coral").performClick()
        compose.onNodeWithText("Size").performClick()
        compose.onNodeWithTag("standby-edit-size").performSemanticsAction(SemanticsActions.SetProgress) { it(120f) }
        compose.onNodeWithText("Done").performClick()
        compose.waitForIdle()
        assertEquals("coral" to "120", savedOptions().let { it["landscape.thin.color"] to it["landscape.thin.size"] })
    }

    @Test fun `a new tab crossfades in, the old one is gone once it settles`() {
        lockPhone(false)
        show()
        hold()
        compose.onNodeWithText("Color").performClick()
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Size").performClick()
        compose.passUntil(400) { compose.onAllNodesWithTag("standby-edit-size").fetchSemanticsNodes().isNotEmpty() }
        // Mid-crossfade both tabs are drawn: the new one fading in over the old one fading out.
        compose.onNodeWithContentDescription("Coral", useUnmergedTree = true).assertExists()
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Coral", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("standby-edit-size").assertExists()
    }

    @Test fun `a phone that locks while the clock is being edited keeps its clock`() {
        lockPhone(false)
        show()
        val before = savedOptions()
        hold()
        lockPhone(true)
        swipeLeft()
        assertEquals(before, savedOptions())
        compose.onNodeWithText("Done").assertDoesNotExist()
        compose.onNodeWithText("Unlock to customize").assertExists()
    }
}

/** Cancel and Done are the only ways out of editing in the screen saver, so every shape keeps them, whole and off the clock. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1100dp-h1100dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StandByEditRoomTest {
    @get:Rule val compose = createComposeRule()

    private data class Shape(val name: String, val width: Int, val height: Int, val posture: StandByPosture, val stacked: Boolean = posture.isStacked) {
        /** Where the clock's half ends, along the way the halves are placed. */
        val half get() = (if (stacked) height else width) / 2
    }

    private val shapes = listOf(
        Shape("cover", 411, 650, StandByPosture.PORTRAIT),
        Shape("cover on its side", 650, 380, StandByPosture.LANDSCAPE),
        Shape("tent", 840, 390, StandByPosture.TENT),
        Shape("half folded", 720, 700, StandByPosture.TABLETOP),
        Shape("book", 884, 768, StandByPosture.BOOK),
        Shape("flip, laptop", 412, 960, StandByPosture.TABLETOP),
        Shape("flip, tent", 360, 374, StandByPosture.TENT, stacked = true),
    )

    @Test fun `the controls fit beside every clock`() {
        saveStandBy2()
        lockPhone(false)
        var shown by mutableStateOf(shapes.first() to StandByClockLook.THIN)
        lateinit var view: View
        compose.setContent {
            view = LocalView.current
            val (shape, look) = shown
            key(shown) {
                // Reduce Motion: the analog clock's second hand sweeps forever, and the test would wait for it.
                CompositionLocalProvider(LocalReduceMotion provides true) {
                    Box(Modifier.size(shape.width.dp, shape.height.dp).background(Color.Black).testTag("face")) {
                        StandByFace(
                            status = DeviceStatus(battery = 83, charging = true),
                            posture = shape.posture,
                            config = StandByEffectiveConfig(activePackage = true, nightMode = StandByNightMode.NEVER, clockLook = look),
                        )
                    }
                }
            }
        }
        // Pictures only when asked: -Pfolio.clipsDir=<folder>
        fun keepPicture(name: String) = System.getProperty("folio.clipsDir")?.let { dir ->
            val box = compose.onNodeWithTag("face").fetchSemanticsNode().size
            val picture = Bitmap.createBitmap(box.width, box.height, Bitmap.Config.ARGB_8888)
            compose.runOnIdle { view.draw(Canvas(picture)) }
            File(dir, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        val problems = mutableListOf<String>()
        for (shape in shapes) for ((look, _) in STANDBY_CLOCK_STYLES) {
            shown = shape to look
            compose.waitForIdle()
            keepPicture("${shape.name} $look as it is")
            compose.onNodeWithTag("face").performTouchInput {
                longClick(if (shape.stacked) Offset(width * .5f, height * .25f) else Offset(width * .25f, height * .5f))
            }
            compose.waitForIdle()
            if (compose.onAllNodesWithText("Done").fetchSemanticsNodes().isEmpty()) {
                problems += "${shape.name}, $look: holding the clock opened nothing"
                continue
            }
            for (name in listOf("Cancel", "Done")) {
                val button = compose.onNode(hasText(name) and hasClickAction()).placed()
                val start = if (shape.stacked) button.top else button.left
                if (button.height < 48.dp || start < shape.half.dp || button.bottom > shape.height.dp || button.right > shape.width.dp)
                    problems += "${shape.name}, $look: $name is at $button"
            }
            for (tab in listOf("Font", "Color", "Size", "Style")) {
                compose.onNodeWithText(tab).performClick()
                compose.waitForIdle()
                val tabs = compose.onNodeWithTag("standby-edit-tabs").placed()
                if (tabs.bottom > shape.height.dp || tabs.height < 32.dp) problems += "${shape.name}, $look, $tab: the tabs are at $tabs"
                keepPicture("${shape.name} $look $tab")
            }
        }
        assertTrue(problems.joinToString("\n", prefix = "\n"), problems.isEmpty())
    }
}
