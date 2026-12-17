package com.mccal.folio

import android.app.Application
import android.app.KeyguardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.TextStyle
import java.util.Locale
import java.util.TimeZone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private val app: Context get() = ApplicationProvider.getApplicationContext<Application>()
private fun lock(locked: Boolean) = shadowOf(app.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(locked)

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w900dp-h420dp-land")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StandByHoldHintTest {
    @get:Rule val compose = createComposeRule()

    private val words = "Hold the clock to customize"
    private var start by mutableIntStateOf(0)

    @Before fun fresh() {
        app.getSharedPreferences(SettingKeys.PREFS, 0).edit().clear().commit()
        lock(false)
        compose.mainClock.autoAdvance = false
    }

    private fun show() = compose.setContent {
        CompositionLocalProvider(LocalReduceMotion provides true) {
            key(start) {
                StandByFace(DeviceStatus(battery = 83), StandByPosture.LANDSCAPE,
                    config = StandByEffectiveConfig(activePackage = true, nightMode = StandByNightMode.NEVER), locked = true)
            }
        }
    }
    private fun said() = compose.onAllNodesWithText(words).fetchSemanticsNodes().isNotEmpty()
    private fun settle(ms: Long) = compose.mainClock.advanceTimeBy(ms)

    @Test fun `it says how to edit the clock the first few times, then never again`() {
        show()
        repeat(StandByHoldHint.TIMES) {
            assertFalse("not before StandBy has settled", said())
            settle(HOLD_HINT_AFTER_MS + 200)
            assertTrue("start ${it + 1}", said())
            settle(HOLD_HINT_MS + 500)
            assertFalse("it goes by itself", said())
            start++
            settle(100)
        }
        settle(HOLD_HINT_AFTER_MS + 500)
        assertFalse(said())
    }

    @Test fun `someone who has held the clock isn't told again`() {
        show()
        settle(200)
        compose.onRoot().performTouchInput { longClick(Offset(width * .25f, height * .5f)) }
        settle(1_000)
        start++
        settle(HOLD_HINT_AFTER_MS + 500)
        assertFalse(said())
    }

    @Test fun `a locked phone isn't told, and that doesn't use up a time`() {
        lock(true)
        show()
        settle(HOLD_HINT_AFTER_MS + 500)
        assertFalse(said())
        assertEquals(0, app.getSharedPreferences(SettingKeys.PREFS, 0).getInt(SettingKeys.STANDBY_HOLD_HINTS, 0))
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w720dp-h700dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StandByHalfFoldedClockTest {
    @get:Rule val compose = createComposeRule()

    /** The battery chip sits right under the clock, so it moves whenever the clock moves or changes size. */
    @Test fun `the clock stays where it is as the charging line comes and goes`() {
        var status by mutableStateOf(DeviceStatus(battery = 83, charging = false))
        compose.setContent {
            CompositionLocalProvider(LocalReduceMotion provides true) {
                StandByFace(status, StandByPosture.TABLETOP, config = StandByEffectiveConfig(activePackage = true, nightMode = StandByNightMode.NEVER, showChargingLine = true))
            }
        }
        val before = compose.onNodeWithText("83%").getUnclippedBoundsInRoot()
        status = DeviceStatus(battery = 83, charging = true, chargeOnHold = true)
        compose.waitForIdle()
        compose.onNodeWithText("On hold at 83%").assertExists()
        assertEquals(before.top, compose.onNodeWithText("83%").getUnclippedBoundsInRoot().top)
    }

    @Test fun `the hint leaves the date uncovered`() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            StandByFace(DeviceStatus(battery = 83), StandByPosture.TABLETOP, config = StandByEffectiveConfig(activePackage = true, nightMode = StandByNightMode.NEVER))
        }
        val hint = compose.onNodeWithText("Hold the clock to customize")
        repeat(40) { if (runCatching { hint.assertExists() }.isFailure) compose.mainClock.advanceTimeBy(100) }
        val date = compose.onNodeWithText(LocalDate.now().dayOfWeek.getDisplayName(TextStyle.FULL, Locale.US), substring = true)
        assertTrue(hint.getUnclippedBoundsInRoot().top >= date.getUnclippedBoundsInRoot().bottom)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w900dp-h420dp-land")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StandByNightFadeTest {
    @get:Rule val compose = createComposeRule()

    // StandBy's schedule asks the real clock, so the test lives where it is just past 1 AM.
    private val zone = TimeZone.getDefault()
    @Before fun atNight() {
        val away = 1 - ZonedDateTime.now(ZoneOffset.UTC).hour
        TimeZone.setDefault(TimeZone.getTimeZone(ZoneOffset.ofHours(if (away < -12) away + 24 else away)))
    }
    @After fun backHome() = TimeZone.setDefault(zone)

    private var mode by mutableStateOf(StandByNightMode.NEVER)
    private fun become(next: StandByNightMode) {
        // With the clock driven by hand, nothing else tells Compose that the value changed.
        compose.runOnUiThread { mode = next; Snapshot.sendApplyNotifications() }
        repeat(2) { compose.mainClock.advanceTimeByFrame() }
    }
    private fun show(reduceMotion: Boolean) {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(LocalReduceMotion provides reduceMotion) {
                StandByFace(DeviceStatus(battery = 83), StandByPosture.LANDSCAPE,
                    config = StandByEffectiveConfig(activePackage = true, clockLook = StandByClockLook.BOLD, nightMode = mode, nightBrightnessPercent = 30))
            }
        }
        compose.mainClock.advanceTimeBy(9_000) // past the glow StandBy starts with
    }
    /** How bright the brightest spot is, which is the clock: the glow StandBy greets the day with is far dimmer. */
    private fun light(): Float {
        // Drawn by hand: captureToImage waits for frames that a test driving the clock itself never sends.
        val view = (compose.onRoot().fetchSemanticsNode().root as ViewRootForTest).view
        val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(Canvas(picture)) }
        var most = 0f
        for (x in 0 until picture.width step 2) for (y in 0 until picture.height step 2) {
            val c = picture.getPixel(x, y)
            most = maxOf(most, (Color.red(c) + Color.green(c) + Color.blue(c)) * Color.alpha(c) / 255f)
        }
        return most
    }

    @Test fun `night comes on slowly and goes quickly, without a jump or a flicker`() {
        show(reduceMotion = false)
        val day = light()
        become(StandByNightMode.SCHEDULE)
        val coming = List(8) { compose.mainClock.advanceTimeBy(NIGHT_COMES_MS / 6L); light() }
        assertTrue("no jump at first: $day then $coming", coming.first() > day * .7f)
        assertEquals("only ever darker: $coming", coming.sortedDescending(), coming)
        val night = coming.last()
        assertTrue("$day to $night", night < day * .5f)
        become(StandByNightMode.NEVER)
        compose.mainClock.advanceTimeBy(NIGHT_GOES_MS + 300L)
        assertEquals(day, light(), day * .05f)
    }

    @Test fun `with Reduce Motion it changes at once`() {
        show(reduceMotion = true)
        val day = light()
        become(StandByNightMode.SCHEDULE)
        compose.mainClock.advanceTimeBy(300)
        assertTrue(light() < day * .5f)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w420dp-h420dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeBehindStandByTest {
    @get:Rule val compose = createComposeRule()

    private fun picture(): Bitmap {
        val view = (compose.onRoot().fetchSemanticsNode().root as ViewRootForTest).view
        return Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { compose.runOnUiThread { view.draw(Canvas(it)) } }
    }

    @Test fun `the charging ring turns on Home, and stands still while StandBy hides it`() {
        val hidden = mutableStateOf(false)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(LocalHomeHidden provides hidden) { StatusRail(DeviceStatus(battery = 60, charging = true)) }
        }
        fun moves(): Boolean {
            compose.mainClock.advanceTimeBy(4_000) // past the surge that a charger starts with
            val before = picture()
            compose.mainClock.advanceTimeBy(1_300)
            return !before.sameAs(picture())
        }
        assertTrue("on Home", moves())
        compose.runOnUiThread { hidden.value = true; Snapshot.sendApplyNotifications() }
        assertFalse("behind StandBy", moves())
        compose.runOnUiThread { hidden.value = false; Snapshot.sendApplyNotifications() }
        assertTrue("back on Home", moves())
    }

    // Left running it redrew the whole screen 60 times a second for as long as the phone was plugged in, all night at 100%.
    @Test fun `the comet plays a couple of turns when charging starts, then the ring is still`() {
        val status = mutableStateOf(DeviceStatus(battery = 60, charging = true))
        compose.mainClock.autoAdvance = false
        compose.setContent { StatusRail(status.value) }
        fun moves(): Boolean {
            val before = picture()
            compose.mainClock.advanceTimeBy(1_300)
            return !before.sameAs(picture())
        }
        compose.mainClock.advanceTimeBy(4_000)
        assertTrue("turning", moves())
        compose.mainClock.advanceTimeBy(8_000)
        assertFalse("still after its turns", moves())
    }

    @Test fun `a full battery on its charger has no comet`() {
        compose.mainClock.autoAdvance = false
        compose.setContent { StatusRail(DeviceStatus(battery = 100, charging = true)) }
        // Past the moments a full charge starts with (the surge, the swell and the check) and the offline fan's three sweeps (a test phone
        // has no connection), each of which plays once.
        compose.mainClock.advanceTimeBy(9_000)
        val before = picture()
        compose.mainClock.advanceTimeBy(2_500)
        assertTrue("still at 100%", before.sameAs(picture()))
    }

    @Test fun `low battery breathes a few times and then holds still`() {
        compose.mainClock.autoAdvance = false
        compose.setContent { StatusRail(DeviceStatus(battery = 6, charging = false)) }
        fun moves(): Boolean {
            val before = picture()
            compose.mainClock.advanceTimeBy(700)
            return !before.sameAs(picture())
        }
        compose.mainClock.advanceTimeBy(2_000)
        assertTrue("breathing", moves())
        compose.mainClock.advanceTimeBy(10_000)
        assertFalse("still after its breaths", moves())
    }
}

class SecondHandTest {
    @Test fun `it goes around once a minute in even beats`() {
        assertEquals(0f, secondHandAngle(0), 0f)
        assertEquals(90f, secondHandAngle(15_000), 0f)
        assertEquals(0f, secondHandAngle(60_000), 0f)
        val stops = (0L until 60_000L).map(::secondHandAngle).distinct()
        assertEquals(60 * SECOND_HAND_BEATS, stops.size)
        assertTrue(stops.zipWithNext().all { (a, b) -> b - a == 6f / SECOND_HAND_BEATS })
    }

    @Test fun `it sleeps until the next beat, never for nothing`() {
        for (at in 0L until 2_000L) {
            val next = untilNextBeat(at)
            assertTrue(next in 1..1000L / SECOND_HAND_BEATS)
            assertTrue(secondHandAngle(at + next) != secondHandAngle(at))
            if (next > 1) assertEquals(secondHandAngle(at), secondHandAngle(at + next - 1), 0f)
        }
    }
}
