package com.mccal.folio

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowContentResolver
import java.io.File
import java.time.LocalDateTime

/** StandBy on your own terms: the hours of its night, AM and PM, the World clock's cities, and the next event while music plays. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w900dp-h900dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StandByHoursTest {
    @get:Rule val compose = createComposeRule()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val dev: Context = object : ContextWrapper(app) { override fun getPackageName() = "com.mccal.folio.dev" }
    private lateinit var view: View

    @After fun quiet() = IslandTester.clear(dev)

    private fun at(hour: Int, minute: Int = 0, day: Int = 17) = LocalDateTime.of(2026, 12, day, hour, minute)

    @Test fun `the night is 10 to 6 until other hours are set`() {
        val usual = StandByNightHours()
        assertTrue(usual.isNight(at(22)) && usual.isNight(at(0)) && usual.isNight(at(5, 59)))
        assertFalse(usual.isNight(at(6)) || usual.isNight(at(12)) || usual.isNight(at(21, 59)))
        // Someone who works nights.
        val day = StandByNightHours(start = 9 * 60 + 30, end = 17 * 60)
        assertTrue(day.isNight(at(9, 30)) && day.isNight(at(16, 59)))
        assertFalse(day.isNight(at(9, 29)) || day.isNight(at(17)) || day.isNight(at(2)))
        assertTrue("the same time twice is all day", StandByNightHours(0, 0).isNight(at(13)))
    }

    @Test fun `the night ends with the alarm, also after it has rung`() {
        val hours = StandByNightHours(withAlarm = true)
        assertTrue("still asleep at 6", hours.isNight(at(6, 30, 18), at(7, 0, 18)))
        assertFalse(hours.isNight(at(7, 0, 18), at(7, 0, 18)))
        assertFalse("an early one", hours.isNight(at(5, 1, 18), at(5, 0, 18)))
        assertTrue("a nap's alarm in the evening doesn't end it", hours.isNight(at(23, 30), at(23, 0)))
        assertFalse("nor does one this afternoon keep it going", hours.isNight(at(9, 0, 18), at(15, 0, 18)))
        assertFalse("without the switch an alarm changes nothing", StandByNightHours().isNight(at(6, 30, 18), at(7, 0, 18)))
        // Android tells only of the next alarm, so the one that rang is remembered, and one turned off is not.
        assertEquals(at(5, 0, 18), nightAlarm(hours, at(4, 59, 18), next = at(5, 0, 18), last = null))
        assertEquals(at(5, 0, 18), nightAlarm(hours, at(5, 1, 18), next = at(5, 0, 19), last = at(5, 0, 18)))
        assertNull(nightAlarm(hours, at(4, 0, 18), next = null, last = at(5, 0, 18)))
        assertEquals("moved later", at(7, 0, 18), nightAlarm(hours, at(4, 0, 18), next = at(7, 0, 18), last = at(5, 0, 18)))
    }

    @Test fun `the settings are read, and a wrong one is the default`() {
        fun config(vararg saved: Pair<String, String>) = resolveStandByConfig(LauncherState(standBy2 = true, installedTweaks = setOf(STANDBY2_ID),
            tweakOptions = TweakOptions.change(emptyMap(), STANDBY2_ID, saved.toMap())), gateOpen = true)
        assertEquals(StandByNightHours(), config().nightHours)
        assertEquals(StandByNightHours(23 * 60 + 30, 8 * 60, true), config("nightStart" to "23:30", "nightEnd" to "08:00", "nightAlarm" to "on").nightHours)
        assertEquals(StandByNightHours(), config("nightStart" to "25:00", "nightEnd" to "8").nightHours)
        assertEquals("Asia/Seoul" to "Europe/London", config("cityOne" to "Asia/Seoul", "cityTwo" to "Europe/London").let { it.cityOne to it.cityTwo })
        assertEquals("UTC", config("cityOne" to "Nowhere/Land").cityOne)
        assertTrue(config("amPm" to "on").amPm)
        assertFalse(config().amPm)
    }

    @Test fun `there are cities to pick from, each once and by name`() {
        val cities = worldCities()
        assertTrue("${cities.size}", cities.size > 200)
        assertEquals("UTC", cities.first().name)
        assertEquals(cities.size, cities.map { it.zone }.toSet().size)
        assertEquals(listOf("Asia/Seoul"), cities.filter { settingsMatches("seoul", it.name, it.keywords) }.map { it.zone })
        assertTrue(cities.any { it.name == "New York" })
    }

    @Test fun `a setting with nothing to do is put away`() {
        fun applies(id: String, vararg saved: Pair<String, String>) = standByOptionApplies(mapOf(STANDBY2_ID to saved.toMap()), id)
        assertTrue(applies("nightStart") && !applies("nightEnd", "nightMode" to "room"))
        assertFalse(applies("cityOne"))
        assertTrue(applies("cityOne", "clock" to "world") && applies("cityTwo", "tent.clock" to "world"))
    }

    /** What is on the screen now, kept as a picture when asked for: -Pfolio.clipsDir=<folder>. */
    private fun picture(name: String) {
        val dir = System.getProperty("folio.clipsDir") ?: return
        val box = compose.onNodeWithTag("shown").fetchSemanticsNode().size
        val picture = Bitmap.createBitmap(box.width, box.height, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.BLACK) }
        compose.runOnUiThread { view.draw(Canvas(picture)) }
        File(dir, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun `AM and PM come before the date only when asked for, and the cities are the ones picked`() {
        var config by mutableStateOf(StandByEffectiveConfig(activePackage = true, nightMode = StandByNightMode.NEVER))
        compose.setContent {
            view = LocalView.current
            CompositionLocalProvider(LocalReduceMotion provides true) {
                Box(Modifier.size(832.dp, 380.dp).testTag("shown")) { StandByFace(DeviceStatus(battery = 83), StandByPosture.LANDSCAPE, config = config) }
            }
        }
        val marked = hasText("AM · ", substring = true).or(hasText("PM · ", substring = true))
        fun count() = compose.onAllNodes(marked, useUnmergedTree = true).fetchSemanticsNodes().size
        for (clock in StandByClockLook.entries) {
            config = config.copy(clockLook = clock, amPm = false)
            compose.waitForIdle()
            assertEquals("$clock", if (clock == StandByClockLook.WORLD) 1 else 0, count())
            config = config.copy(amPm = true)
            compose.waitForIdle()
            assertEquals("$clock", 1, count())
            if (clock == StandByClockLook.NUMERALS) picture("am pm")
        }
        config = config.copy(clockLook = StandByClockLook.WORLD, cityOne = "Asia/Seoul", cityTwo = "Europe/London")
        compose.waitForIdle()
        for (city in listOf("SEOUL", "LONDON")) compose.onNode(hasText(city), useUnmergedTree = true).assertExists()
        picture("cities")
    }

    @Test fun `the phone in the settings says the same`() {
        var config by mutableStateOf(StandByEffectiveConfig(activePackage = true, clockLook = StandByClockLook.WORLD, cityOne = "Asia/Seoul"))
        compose.setContent {
            view = LocalView.current
            CompositionLocalProvider(LocalReduceMotion provides true) {
                Box(Modifier.size(420.dp, 300.dp).testTag("shown")) { StandByPreview(PhoneBody.SLAB, StandByPreviewScene(StandByPosture.LANDSCAPE, card = StandByPreviewCard.NONE), config) }
            }
        }
        fun drawn(): Bitmap {
            compose.waitForIdle()
            return Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { compose.runOnUiThread { view.draw(Canvas(it)) } }
        }
        val before = drawn()
        assertTrue("the same twice", before.sameAs(drawn()))
        config = config.copy(cityOne = "Europe/London")
        assertTrue("another city is another picture", !before.sameAs(drawn()))
        config = config.copy(clockLook = StandByClockLook.BOLD)
        val plain = drawn()
        config = config.copy(amPm = true)
        assertTrue("AM or PM is in it", !plain.sameAs(drawn()))
        picture("preview am pm")
    }

    /** A calendar with one event an hour from now, [title]. */
    private fun calendar(title: () -> String = { "Design review with the whole team" }) {
        shadowOf(app).grantPermissions(android.Manifest.permission.READ_CALENDAR)
        val now = System.currentTimeMillis()
        ShadowContentResolver.registerProviderInternal("com.android.calendar", object : ContentProvider() {
            override fun onCreate() = true
            override fun query(uri: Uri, columns: Array<out String>?, where: String?, args: Array<out String>?, order: String?) = MatrixCursor(columns).apply {
                addRow(arrayOf<Any?>(1L, title(), now + 60 * 60_000, now + 120 * 60_000, 0, 0xFF34C759.toInt(), "Room 4", 0)) }
            override fun getType(uri: Uri): String? = null
            override fun insert(uri: Uri, values: ContentValues?): Uri? = null
            override fun delete(uri: Uri, where: String?, args: Array<out String>?) = 0
            override fun update(uri: Uri, values: ContentValues?, where: String?, args: Array<out String>?) = 0
        })
    }

    @Test fun `the next event line fades in and out as the player makes room, and the clock stays put`() {
        calendar()
        compose.mainClock.autoAdvance = false
        IslandTester.music(dev)
        var config by mutableStateOf(StandByEffectiveConfig(activePackage = true, nightMode = StandByNightMode.NEVER, playerStyle = StandByPlayerStyle.CARD))
        compose.setContent {
            view = LocalView.current
            Box(Modifier.size(832.dp, 380.dp)) {
                StandByFace(DeviceStatus(battery = 83, charging = true, chargeFullInMs = 49 * 60_000L), StandByPosture.LANDSCAPE, config = config)
            }
        }
        fun frames(n: Int) = repeat(n) { androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications(); compose.mainClock.advanceTimeByFrame(); Thread.sleep(2) }
        fun line() = compose.onAllNodes(androidx.compose.ui.test.hasTestTag("standby-next-line")).fetchSemanticsNodes().isNotEmpty()
        // The clock: the largest piece of text that reads as a time.
        fun clockAt() = compose.onAllNodes(androidx.compose.ui.test.SemanticsMatcher("a time") { node ->
            val said = (node.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.Text) { null }.orEmpty().map { it.text } +
                node.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription) { null }.orEmpty())
            said.any { Regex("\\d{1,2}:\\d{2}").containsMatchIn(it) }
        }, useUnmergedTree = true).fetchSemanticsNodes().maxBy { it.boundsInRoot.height }.boundsInRoot
        fun pause() = compose.onNodeWithContentDescription("Pause").getUnclippedBoundsInRoot().top
        frames(120)
        assertTrue("shown", line())
        val clockBefore = clockAt()
        val shownAt = pause()
        config = config.copy(upNext = false)
        frames(4)
        assertTrue("still fading out", line())
        frames(120)
        assertFalse("gone", line())
        val hiddenAt = pause()
        config = config.copy(upNext = true)
        frames(4)
        assertTrue("fading in", line())
        val between = pause()
        assertTrue("the player glides, $hiddenAt to $between to $shownAt", between != hiddenAt && between != shownAt)
        frames(120)
        assertEquals(shownAt, pause())
        assertEquals("the clock beside it stays put", clockBefore, clockAt())
    }

    @Test fun `while music plays the next event is a line under the player, where there is room`() {
        calendar()
        compose.mainClock.autoAdvance = false
        IslandTester.music(dev)
        var size by mutableStateOf(DpSize(832.dp, 380.dp))
        var posture by mutableStateOf(StandByPosture.LANDSCAPE)
        var config by mutableStateOf(StandByEffectiveConfig(activePackage = true, nightMode = StandByNightMode.NEVER, playerStyle = StandByPlayerStyle.CARD))
        compose.setContent {
            view = LocalView.current
            CompositionLocalProvider(LocalReduceMotion provides true) {
                Box(Modifier.size(size).testTag("shown")) {
                    StandByFace(DeviceStatus(battery = 83, charging = true, chargeFullInMs = 49 * 60_000L), posture, config = config.copy(showChargingLine = true))
                }
            }
        }
        fun settle() = repeat(30) { androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications(); compose.mainClock.advanceTimeBy(100); Thread.sleep(5) }
        fun line() = compose.onAllNodes(androidx.compose.ui.test.hasTestTag("standby-next-line")).fetchSemanticsNodes().isNotEmpty()
        settle()
        for ((name, at, pose, player) in listOf(
            Case("cover", DpSize(832.dp, 380.dp), StandByPosture.LANDSCAPE, StandByPlayerStyle.CARD),
            Case("cover compact", DpSize(832.dp, 380.dp), StandByPosture.LANDSCAPE, StandByPlayerStyle.COMPACT),
            Case("portrait", DpSize(380.dp, 832.dp), StandByPosture.PORTRAIT, StandByPlayerStyle.CARD),
            Case("laptop", DpSize(720.dp, 700.dp), StandByPosture.TABLETOP, StandByPlayerStyle.CARD),
            Case("book", DpSize(800.dp, 720.dp), StandByPosture.BOOK, StandByPlayerStyle.CARD),
        )) {
            size = at; posture = pose; config = config.copy(playerStyle = player)
            settle()
            picture("next $name")
            assertTrue(name, line())
            val row = compose.onNodeWithTag("standby-next-line").getUnclippedBoundsInRoot()
            val play = compose.onNodeWithContentDescription("Pause").getUnclippedBoundsInRoot()
            assertTrue("$name: under the player, $play then $row", row.top >= play.bottom)
            assertTrue("$name: all of it on the screen, $row in $at", row.bottom <= at.height && row.right <= at.width)
        }
        // A Flip's cover has no room for both: the player stays whole.
        size = DpSize(360.dp, 180.dp); posture = StandByPosture.LANDSCAPE
        settle()
        assertFalse("too short", line())
        size = DpSize(832.dp, 380.dp); config = config.copy(upNext = false)
        settle()
        assertFalse("Up Next is off", line())
    }

    private data class Case(val name: String, val size: DpSize, val posture: StandByPosture, val player: StandByPlayerStyle)
}
