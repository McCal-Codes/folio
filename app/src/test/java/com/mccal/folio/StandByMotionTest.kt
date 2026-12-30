package com.mccal.folio

import android.app.Application
import android.app.Notification
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.time.LocalDateTime
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** StandBy's movements: each plays once, ends exactly where things would have been without it, and isn't there under Reduce Motion. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w900dp-h800dp-land")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StandByMotionTest {
    @get:Rule val compose = createComposeRule()

    private lateinit var view: View
    private val eight = LocalDateTime.of(2026, 12, 17, 10, 8)

    @Before @After fun fresh() {
        IslandListenerService.notificationsMutable.value = emptyList()
        ApplicationProvider.getApplicationContext<Application>().getSharedPreferences(SettingKeys.PREFS, 0).edit().clear().commit()
    }

    /** What is on the screen now, kept as a picture when asked for: -Pfolio.clipsDir=<folder>. */
    private fun picture(name: String? = null): Bitmap {
        val box = compose.onNodeWithTag("shown").fetchSemanticsNode().size
        val picture = Bitmap.createBitmap(box.width, box.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(Canvas(picture)) }
        if (name != null) System.getProperty("folio.clipsDir")?.let { dir -> File(dir, "move $name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        return picture
    }
    private fun frame() = compose.mainClock.advanceTimeByFrame()
    private fun pass(ms: Long) = compose.mainClock.advanceTimeBy(ms)
    private fun changed() = Snapshot.sendApplyNotifications()

    @Test fun `hands go the shorter way round and end on the time`() {
        assertEquals(304f, handOnItsWay(304f, 1f), 0f)
        assertEquals(-28f, handOnItsWay(304f, .5f), .01f)
        assertEquals(24f, handOnItsWay(48f, .5f), .01f)
        assertEquals(0f, handOnItsWay(48f, 0f), 0f)
    }

    @Test fun `only what comes after StandBy did is new`() {
        val news = StandByNews()
        assertFalse("nothing is new before StandBy is up", news.isNew("mail"))
        news.settle(listOf("mail"))
        assertFalse(news.isNew("mail"))
        assertTrue(news.isNew("message"))
        news.seen("message")
        assertFalse(news.isNew("message"))
        news.settle(listOf("mail"))
        assertTrue("it went away, so the next one is new again", news.isNew("message"))
    }

    private fun clock(look: () -> StandByClockLook, now: () -> LocalDateTime, night: Boolean, still: Boolean, news: StandByNews? = StandByNews()) {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            view = LocalView.current
            CompositionLocalProvider(LocalReduceMotion provides still, LocalStandByNews provides news) {
                Box(Modifier.size(420.dp, 260.dp).background(Color.Black).testTag("shown"), contentAlignment = Alignment.Center) {
                    androidx.compose.runtime.key(look()) { StandByClockDrawing(StandByStyle(look()), now(), Color.White, Color.Gray, night, Color.DarkGray) }
                }
            }
        }
    }

    /** The clocks whose digits move. The Flip clock turned its cards before, and hands have no digits. */
    private val withDigits = StandByClockLook.entries - listOf(StandByClockLook.FLIP, StandByClockLook.ANALOG, StandByClockLook.NUMERALS)

    @Test fun `a new minute moves in once and ends as it always looked`() {
        var look by mutableStateOf(withDigits.first())
        var now by mutableStateOf(eight)
        clock({ look }, { now }, night = false, still = false)
        for (each in withDigits) {
            look = each; now = eight; changed(); pass(1_000)
            val before = picture()
            now = eight.plusMinutes(1); changed(); frame()
            val first = picture("$each 0")
            pass(96); val early = picture("$each 1")
            pass(96); picture("$each 2")
            pass(96); picture("$each 3")
            pass(1_500)
            val after = picture("$each 4")
            assertFalse("$each shows the new minute before it has moved", first.sameAs(after))
            assertFalse("$each moves", early.sameAs(before) || early.sameAs(after))
            // The same clock, put there with the new minute from the start.
            look = StandByClockLook.ANALOG; changed(); pass(200)
            look = each; changed(); pass(200)
            assertTrue("$each ends as it always looked", picture().sameAs(after))
        }
    }

    @Test fun `with Reduce Motion the new minute is simply there`() = minuteIsSimplyThere(night = false, still = true)
    @Test fun `at night the new minute is simply there`() = minuteIsSimplyThere(night = true, still = false)
    @Test fun `in the first StandBy the new minute is simply there`() = minuteIsSimplyThere(night = false, still = false, news = null)

    private fun minuteIsSimplyThere(night: Boolean, still: Boolean, news: StandByNews? = StandByNews()) {
        var now by mutableStateOf(eight)
        clock({ StandByClockLook.BOLD }, { now }, night, still, news)
        pass(500)
        now = eight.plusMinutes(1); changed(); frame(); frame()
        val first = picture()
        pass(1_000)
        assertTrue(first.sameAs(picture()))
    }

    private val dim = StandByEffectiveConfig(activePackage = true, nightMode = StandByNightMode.NEVER, idle = StandByIdle.DIM, idleAfterMin = 1, tapEmptySpaceCloses = false,
        notifMode = StandByNotifMode.TYPES, markTypes = StandByAppType.entries.toSet(), steadyClock = true)

    private fun standBy(config: StandByEffectiveConfig, still: Boolean = false) {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            view = LocalView.current
            CompositionLocalProvider(LocalReduceMotion provides still) {
                Box(Modifier.size(840.dp, 390.dp).background(Color.Black).testTag("shown")) {
                    StandByFace(DeviceStatus(battery = 83), StandByPosture.TENT, config = config, onDismiss = { })
                }
            }
        }
    }

    @Test fun `the clock moves to the dim one's place, and nothing is left out of place`() {
        standBy(dim.copy(clockLook = StandByClockLook.BOLD))
        pass(59_000)
        picture("dim 0")
        pass(1_200)
        for (i in 1..9) { picture("dim $i"); pass(200) }
        pass(1_500)
        picture("dim 10")
        assertEquals(1, compose.onAllNodes(androidx.compose.ui.test.hasTestTag("standby-dim")).fetchSemanticsNodes().size)
    }

    @Test fun `the hands swing to the time once, when StandBy comes up`() {
        val config = dim.copy(idle = StandByIdle.BRIGHT, clockLook = StandByClockLook.NUMERALS)
        standBy(config)
        frame(); val start = picture("hands 0")
        for (i in 1..4) { pass(80); picture("hands $i") }
        pass(1_500)
        assertFalse("they have moved", start.sameAs(picture("hands 5")))
    }

    @Test fun `a clock chosen later has its hands on the time from the start`() {
        val news = StandByNews()
        compose.mainClock.autoAdvance = false
        var up by mutableStateOf(false)
        compose.setContent { CompositionLocalProvider(LocalReduceMotion provides false, LocalStandByNews provides news) { if (up) share = rememberHandsSwing(night = false)() } }
        up = true; changed(); frame()
        assertTrue("the first time they start at twelve", share < .2f)
        pass(2_000)
        assertEquals(1f, share, 0f)
        up = false; changed(); frame(); share = -1f
        up = true; changed(); frame()
        assertEquals("and not again", 1f, share, 0f)
    }
    private var share = 1f

    @Test fun `on its way the clock is between its two places, at each end in its own`() {
        var share = 0f
        val morph = ClockMorph { share }
        morph.at(false, Rect(0f, 0f, 100f, 50f))
        share = .5f
        assertNull("nothing to go to yet", morph.place(onDim = false))
        morph.at(true, Rect(200f, 0f, 400f, 100f))
        val (own, now) = morph.place(onDim = false)!!
        assertEquals(Rect(0f, 0f, 100f, 50f), own)
        assertEquals(morph.moved, now.left / 200f, .001f)
        assertTrue("between them", now.left > 0f && now.right < 400f && now.height > 50f && now.height < 100f)
        assertEquals("both are drawn in one place", now, morph.place(onDim = true)!!.second)
        share = .15f
        assertEquals("first one clock takes the other's place", 0f, morph.moved, 0f)
        assertTrue("and is there before the other goes", morph.faceClockShown in .1f..(.9f) && morph.dimShown == 1f)
        share = .6f
        assertEquals("the cards are gone before the rest comes", 0f, morph.faceShown + morph.factsShown, .001f)
        for (end in listOf(0f, 1f)) { share = end; assertNull(morph.place(false)); assertNull(morph.place(true)) }
    }

    @Test fun `a message that comes in grows its mark, and one that was there doesn't`() {
        fun item(key: String, category: String) = NotificationItem(key, "com.$key", "", null, null, null, 1L, true, null, importance = 3, category = category)
        val mail = item("mail", Notification.CATEGORY_EMAIL)
        IslandListenerService.notificationsMutable.value = listOf(mail)
        standBy(dim.copy(idle = StandByIdle.BRIGHT))
        fun width() = compose.onNodeWithTag("standby-types").fetchSemanticsNode().size.width
        pass(100)
        val one = width()
        pass(2_000)
        assertEquals("already there when StandBy came up", one, width())
        IslandListenerService.notificationsMutable.value = listOf(mail, item("chat", Notification.CATEGORY_MESSAGE))
        changed(); frame(); frame()
        val first = width()
        for (i in 0..4) { picture("dot $i"); pass(64) }
        pass(2_000)
        assertTrue("$one, $first, ${width()}", first < width() && width() >= one * 2 - 1)
        assertNotNull(picture("dot 5"))
    }

    @Test fun `the light opens from the fold and is one even color in the end`() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            view = LocalView.current
            CompositionLocalProvider(LocalReduceMotion provides false, LocalHinge provides null) {
                Box(Modifier.size(400.dp, 400.dp).testTag("shown")) { TentLight(TentLamp(Color.White), night = false, nightColor = Color.Red, reduceMotion = false) }
            }
        }
        fun light(at: Bitmap, x: Float) = android.graphics.Color.red(at.getPixel((at.width * x).toInt(), at.height / 2))
        pass(250)
        val opening = picture("light 1")
        assertTrue("brightest at the fold", light(opening, .5f) > light(opening, .9f) && light(opening, .5f) > light(opening, .1f))
        pass(250); picture("light 2")
        pass(2_000)
        val open = picture("light 3")
        assertEquals(setOf(light(open, .5f)), listOf(.01f, .1f, .3f, .7f, .99f).map { light(open, it) }.toSet())
    }
}
