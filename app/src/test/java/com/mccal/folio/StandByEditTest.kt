package com.mccal.folio

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.service.dreams.DreamService
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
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

    private fun show() = compose.setContent {
        StandByFace(
            status = DeviceStatus(battery = 83, charging = true),
            posture = StandByPosture.LANDSCAPE,
            config = StandByEffectiveConfig(activePackage = true, nightMode = StandByNightMode.NEVER),
            locked = true, // what the screen saver passes, locked or not
        )
    }
    private fun hold() = compose.onRoot().performTouchInput { longClick(clock()) }

    @Test fun `holding the clock on an unlocked phone edits it`() {
        lockPhone(false)
        show()
        hold()
        compose.onNodeWithText("Done").assertExists()
    }

    @Test fun `holding the clock on a locked phone does nothing`() {
        lockPhone(true)
        show()
        hold()
        compose.onNodeWithText("Done").assertDoesNotExist()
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
