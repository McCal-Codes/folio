package com.mccal.folio

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.service.dreams.DreamService
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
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

private fun savedClock(): String {
    val raw = context.getSharedPreferences(SettingKeys.PREFS, 0).getString(SettingKeys.STATE, "{}")!!
    return TweakOptions.value(decodeLauncherState(raw, null).tweakOptions, STANDBY2_ID, "clock")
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

    @Test fun `holding the clock on a locked phone does nothing, not even a buzz`() {
        lockPhone(true)
        show()
        hold()
        compose.onNodeWithText("Done").assertDoesNotExist()
        assertEquals(emptyList<HapticFeedbackType>(), buzzes)
    }

    @Test fun `each swipe moves on to the next clock`() {
        lockPhone(false)
        show()
        hold()
        fun swipeUp() = compose.onRoot().performTouchInput {
            down(clock())
            repeat(5) { moveBy(Offset(0f, -18f)) }
            up()
        }
        val swiped = List(3) { swipeUp(); compose.waitForIdle(); savedClock() }
        assertEquals(STANDBY_CLOCK_STYLES.drop(1).take(3).map { it.first.name.lowercase() }, swiped)
    }

    @Test fun `a phone that locks while the clock is being edited keeps its clock`() {
        lockPhone(false)
        show()
        hold()
        lockPhone(true)
        val before = savedClock()
        compose.onRoot().performTouchInput {
            down(clock())
            repeat(8) { moveBy(Offset(0f, -height * .05f)) }
            up()
        }
        assertEquals(before, savedClock())
        compose.onNodeWithText("Done").assertDoesNotExist()
    }
}

/** Done is the only way out of editing in the screen saver, so every clock leaves room for it, on the cover screen too. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w900dp-h900dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StandByEditRoomTest {
    @get:Rule val compose = createComposeRule()

    private data class Shape(val name: String, val width: Int, val height: Int, val posture: StandByPosture)

    @Test fun `Done keeps its full size under every clock`() {
        saveStandBy2()
        lockPhone(false)
        val shapes = listOf(
            Shape("cover", 411, 650, StandByPosture.PORTRAIT),
            Shape("cover on its side", 650, 380, StandByPosture.LANDSCAPE),
            Shape("half folded", 720, 700, StandByPosture.TABLETOP),
        )
        var shown by mutableStateOf(shapes.first() to StandByClockLook.THIN)
        compose.setContent {
            val (shape, look) = shown
            key(shown) {
                // Reduce Motion: the analog clock's second hand sweeps forever, and the test would wait for it.
                CompositionLocalProvider(LocalReduceMotion provides true) {
                    Box(Modifier.size(shape.width.dp, shape.height.dp).testTag("face")) {
                        StandByFace(
                            status = DeviceStatus(battery = 83, charging = true),
                            posture = shape.posture,
                            config = StandByEffectiveConfig(activePackage = true, nightMode = StandByNightMode.NEVER, clockLook = look),
                        )
                    }
                }
            }
        }
        val problems = mutableListOf<String>()
        for (shape in shapes) for ((look, _) in STANDBY_CLOCK_STYLES) {
            shown = shape to look
            compose.waitForIdle()
            compose.onNodeWithTag("face").performTouchInput {
                longClick(if (shape.posture == StandByPosture.LANDSCAPE) Offset(width * .25f, height * .5f) else Offset(width * .5f, height * .25f))
            }
            compose.waitForIdle()
            val done = compose.onNodeWithText("Done").getUnclippedBoundsInRoot()
            val room = if (shape.posture == StandByPosture.LANDSCAPE) shape.height else shape.height / 2
            val height = (done.bottom - done.top).value
            if (height < 26f || done.bottom.value > room + 1f) problems += "${shape.name}, $look: %.0f dp tall, ends at %.0f of $room".format(height, done.bottom.value)
        }
        assertTrue(problems.joinToString("\n", prefix = "\n"), problems.isEmpty())
    }
}
