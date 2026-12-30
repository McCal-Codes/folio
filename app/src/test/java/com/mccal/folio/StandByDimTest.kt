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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** StandBy left alone: the dim clock, and the marks for types of apps. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w900dp-h800dp-land")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StandByDimTest {
    @get:Rule val compose = createComposeRule()

    private val dim = StandByEffectiveConfig(activePackage = true, nightMode = StandByNightMode.NEVER, idle = StandByIdle.DIM, tapEmptySpaceCloses = false,
        notifMode = StandByNotifMode.TYPES, markTypes = StandByAppType.entries.toSet())
    private val minute = 60_000L

    @Before @After fun fresh() {
        IslandListenerService.notificationsMutable.value = emptyList()
        ApplicationProvider.getApplicationContext<Application>().getSharedPreferences(SettingKeys.PREFS, 0).edit().clear().commit()
    }

    private fun item(key: String, pkg: String, category: String? = null, conversation: Boolean = false, importance: Int = 3) =
        NotificationItem(key, pkg, "", null, null, null, 1L, true, null, importance = importance, conversation = conversation, category = category)
    private fun has(tag: String) = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    @Test fun `what a notification says it is decides its type`() {
        val none = { LibraryCategory.OTHER }
        assertEquals(StandByAppType.MESSAGES, StandByAppType.of(Notification.CATEGORY_MESSAGE, false) { LibraryCategory.SOCIAL })
        assertEquals(StandByAppType.MAIL, StandByAppType.of(Notification.CATEGORY_EMAIL, false, none))
        assertEquals(StandByAppType.CALLS, StandByAppType.of(Notification.CATEGORY_MISSED_CALL, false, none))
        assertEquals(StandByAppType.CALENDAR, StandByAppType.of(Notification.CATEGORY_EVENT, false, none))
        assertEquals(StandByAppType.MESSAGES, StandByAppType.of(null, true, none))
        assertEquals(StandByAppType.SOCIAL, StandByAppType.of(null, false) { LibraryCategory.SOCIAL })
        assertEquals(StandByAppType.OTHER, StandByAppType.of(Notification.CATEGORY_PROMO, false, none))
    }

    @Test fun `one mark a type, always in the same order`() {
        fun of(key: String, type: StandByAppType?, time: Long) = StandByNotifCandidate(key, key, time, type = type)
        val some = listOf(of("a", StandByAppType.SOCIAL, 9), of("b", StandByAppType.MESSAGES, 1), of("c", StandByAppType.SOCIAL, 5), of("d", null, 7))
        val shown = resolveStandByNotifications(some, 0, StandByNotifMode.TYPES)
        assertEquals(listOf(StandByAppType.MESSAGES, StandByAppType.SOCIAL), shown.types)
        assertNull("a mark never glows", shown.newestGlowKey)
        assertEquals(0, resolveStandByNotifications(listOf(of("d", null, 7)), 0, StandByNotifMode.TYPES).totalCount)
    }

    @Test fun `the dim clock reads on black`() {
        fun ratio(c: Color) = contrastRatio(c.toArgb(), Color.Black.toArgb())
        for (color in STANDBY_CLOCK_COLORS) ratio(standByDimColor(standByClockColor(color.id), DIM_CLOCK)).let { assertTrue("${color.id}: $it", it >= 3f) }
        assertTrue(ratio(standByDimColor(Color.White, DIM_TEXT)) >= 4.5f)
        for (type in StandByAppType.entries) ratio(standByDimColor(type.color, DIM_MARK)).let { assertTrue("$type: $it", it >= 3f) }
    }

    @Test fun `nobody's StandBy goes dim unasked`() {
        val state = LauncherState(installedTweaks = setOf(STANDBY2_ID), standBy2 = true, hiddenApps = setOf("com.secret/.Main"))
        val before = resolveStandByConfig(state, gateOpen = true)
        assertEquals(StandByIdle.BRIGHT, before.idle)
        assertEquals(StandByNotifMode.COLORS, before.notifMode)
        assertEquals(setOf("com.secret"), before.hiddenPackages)
        val options = TweakOptions.set(TweakOptions.set(state.tweakOptions, STANDBY2_ID, "idle", "dim"), STANDBY2_ID, "notif", "types")
        val after = resolveStandByConfig(state.copy(tweakOptions = options), gateOpen = true)
        assertEquals(StandByIdle.DIM to StandByNotifMode.TYPES, after.idle to after.notifMode)
        assertEquals("everything else is off until asked for", StandByAppType.entries - StandByAppType.OTHER, after.markTypes.sorted())
        assertTrue(listOf("idleAfter", "dimAlarm", "dotMail").all { standByOptionApplies(options, it) })
        assertFalse(listOf("idleAfter", "dimAlarm", "dotMail").any { standByOptionApplies(state.tweakOptions, it) })
    }

    @Test fun `at night only the alarm is left beside the time`() {
        val status = DeviceStatus(battery = 80)
        val all = dim.copy(dimMusic = true)
        assertEquals(StandByDimFacts(80, false, "7:00", "Song"), standByDimFacts(all, false, status, "7:00", "Song", StandByNotifSummary()))
        assertEquals(StandByDimFacts(null, false, "7:00", null), standByDimFacts(all, true, status, "7:00", "Song", StandByNotifSummary()))
    }

    private fun face(config: StandByEffectiveConfig) {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(LocalReduceMotion provides true) {
                Box(Modifier.size(840.dp, 390.dp).background(Color.Black).testTag("face")) {
                    StandByFace(DeviceStatus(battery = 83), StandByPosture.LANDSCAPE, config = config, onDismiss = { })
                }
            }
        }
    }
    private fun pass(ms: Long) = compose.mainClock.advanceTimeBy(ms)

    @Test fun `left alone it dims, and one touch brings it back and does nothing else`() {
        IslandListenerService.notificationsMutable.value = listOf(item("a", "com.chat", Notification.CATEGORY_MESSAGE))
        face(dim)
        pass(4 * minute)
        assertFalse(has("standby-dim"))
        // A touch on an empty part starts the wait over.
        compose.onNodeWithTag("face").performTouchInput { click(Offset(width * .02f, height * .5f)) }
        pass(4 * minute)
        assertFalse("the wait started over", has("standby-dim"))
        pass(2 * minute)
        assertTrue(has("standby-dim") && has("standby-idle"))
        assertTrue("the message's mark", has("standby-types"))
        compose.onNodeWithTag("face").performTouchInput { down(center) }
        pass(1_000)
        assertFalse(has("standby-dim") || has("standby-idle"))
        compose.onNodeWithTag("face").performTouchInput { up() }
        pass(4 * minute)
        assertFalse(has("standby-dim"))
        pass(2 * minute)
        assertTrue("and again", has("standby-dim"))
    }

    @Test fun `time with Folio's settings open over it isn't time left alone`() {
        val covered = mutableStateOf(true)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(LocalReduceMotion provides true, LocalStandByCovered provides covered.value) {
                StandByFace(DeviceStatus(), StandByPosture.TENT, config = dim.copy(idleAfterMin = 1))
            }
        }
        pass(10 * minute)
        assertFalse(has("standby-idle"))
        covered.value = false
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        pass(minute / 2)
        assertFalse("a whole minute from when they closed", has("standby-idle"))
        pass(minute)
        assertTrue(has("standby-idle"))
    }

    @Test fun `dark shows nothing, and bright never changes`() {
        var config by mutableStateOf(dim.copy(idle = StandByIdle.DARK, idleAfterMin = 1))
        compose.mainClock.autoAdvance = false
        compose.setContent { CompositionLocalProvider(LocalReduceMotion provides true) { StandByFace(DeviceStatus(), StandByPosture.TENT, config = config) } }
        pass(2 * minute)
        assertTrue(has("standby-idle"))
        assertFalse(has("standby-dim"))
        config = dim.copy(idle = StandByIdle.BRIGHT, idleAfterMin = 1)
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        pass(90 * minute)
        assertFalse(has("standby-idle") || has("standby-dim"))
    }

    @Test fun `a hidden app, a silent one and a type that is off get no mark`() {
        IslandListenerService.notificationsMutable.value = listOf(item("a", "com.secret", Notification.CATEGORY_MESSAGE),
            item("b", "com.mail", Notification.CATEGORY_EMAIL, importance = 2), item("c", "com.other"))
        face(dim.copy(hiddenPackages = setOf("com.secret"), markTypes = StandByAppType.entries.toSet() - StandByAppType.OTHER, idleAfterMin = 1))
        pass(2 * minute)
        assertTrue(has("standby-dim"))
        assertFalse(has("standby-types"))
    }

    private class Shape(val name: String, val width: Int, val height: Int, val posture: StandByPosture)

    @Test fun `every clock fits dimmed, with everything under it`() {
        val shapes = listOf(Shape("cover", 411, 650, StandByPosture.PORTRAIT), Shape("tent", 840, 390, StandByPosture.TENT),
            Shape("laptop", 720, 700, StandByPosture.TABLETOP), Shape("book", 884, 768, StandByPosture.BOOK), Shape("flip tent", 360, 374, StandByPosture.TENT))
        var shown by mutableStateOf(Triple(shapes.first(), StandByClockLook.THIN, false))
        lateinit var view: View
        val facts = StandByDimFacts(83, true, "Fri 7:00 AM", "A rather long song name · Some Artist and Friends", StandByNotifSummary(6, types = StandByAppType.entries))
        compose.setContent {
            view = LocalView.current
            val (shape, look, night) = shown
            key(shown) {
                CompositionLocalProvider(LocalReduceMotion provides true, LocalStandBySized provides true) {
                    Box(Modifier.size(shape.width.dp, shape.height.dp).background(Color.Black).testTag("face")) {
                        StandByDimLayout(shape.posture, Modifier) { half ->
                            val style = StandByProfiles.style(emptyMap(), shape.posture, look, "mint")
                            val palette = standByNightPalette("red")
                            StandByDimFace(java.time.LocalDateTime.of(2026, 12, 17, 10, 8), style, if (night) palette.clock else standByDimColor(standByClockColor("mint"), DIM_CLOCK),
                                if (night) palette.soft else standByDimColor(Color.White, DIM_TEXT), night, false, facts, "10:08", half)
                        }
                    }
                }
            }
        }
        for (shape in shapes) for ((look, _) in STANDBY_CLOCK_STYLES) for (night in listOf(false, true)) {
            shown = Triple(shape, look, night)
            compose.waitForIdle()
            val room = compose.onNodeWithTag("standby-dim").fetchSemanticsNode().boundsInRoot
            val marks = compose.onNodeWithTag("standby-types").fetchSemanticsNode()
            assertTrue("${shape.name} $look", marks.boundsInRoot.bottom <= room.bottom && marks.boundsInRoot.height >= marks.size.height)
            // Pictures only when asked: -Pfolio.clipsDir=<folder>
            System.getProperty("folio.clipsDir")?.let { dir ->
                val box = compose.onNodeWithTag("face").fetchSemanticsNode().size
                val picture = Bitmap.createBitmap(box.width, box.height, Bitmap.Config.ARGB_8888)
                compose.runOnIdle { view.draw(Canvas(picture)) }
                File(dir, "dim ${shape.name} $look ${if (night) "night" else "day"}.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
    }
}
