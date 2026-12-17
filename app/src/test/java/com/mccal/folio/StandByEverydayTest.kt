package com.mccal.folio

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.view.View
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

/** The small things StandBy says all day: the time in words, the sun, the next event, the battery, and which card it opens on. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StandByEverydayTest {
    @get:Rule val compose = createComposeRule()
    private val locale = Locale.getDefault()

    @After fun back() = Locale.setDefault(locale)

    private fun plain(text: String) = text.replace(' ', ' ').replace(' ', ' ').replace(",", "")

    @Test fun `every minute has words of its own, in each language`() {
        for (language in listOf("en", "ko", "zh")) {
            val said = (0..11).flatMap { hour -> (0..59).map { timeWords(hour, it, language) } }
            assertTrue(language, said.none { (first, second) -> (first + second).any(Char::isDigit) })
            assertEquals("$language says two times the same way", said.size, said.toSet().size)
        }
        assertEquals("SIXTEEN PAST" to "FOUR", timeWords(16, 16, "en"))
        assertEquals("NINETEEN TO" to "FIVE", timeWords(16, 41, "en"))
        assertEquals("TWENTY-NINE PAST" to "TWELVE", timeWords(0, 29, "en"))
        assertEquals("네 시" to "십육 분", timeWords(16, 16, "ko"))
        assertEquals("두 시" to "반", timeWords(2, 30, "ko"))
        assertEquals("两点" to "零五分", timeWords(14, 5, "zh"))
        assertEquals("十二点" to "二十分", timeWords(0, 20, "zh"))
    }

    @Test fun `a time follows the phone's hours`() {
        Locale.setDefault(Locale.US)
        val at = LocalDateTime.of(2026, 12, 17, 22, 5)
        assertEquals("10:05 PM", plain(clockTime(at, is24 = false)))
        assertEquals("22:05", clockTime(at, is24 = true))
    }

    @Test fun `the sun runs from sunrise to sunset`() {
        val day = LocalDateTime.of(2026, 12, 17, 0, 0)
        // No place set: 6 to 6, as it always was.
        assertEquals(true to 0f, sunAlong(day.withHour(6), null))
        assertEquals(true to .5f, sunAlong(day.withHour(12), null))
        assertEquals(false to .5f, sunAlong(day, null))
        // New York in December: up a little after 7, down about 16:30.
        val sun = solarSchedule(day.toLocalDate(), 40.71, -74.0, ZoneId.of("America/New_York"))
        assertFalse(sunAlong(day.withHour(7), sun).first)
        assertTrue(sunAlong(day.withHour(8), sun).first)
        assertTrue(sunAlong(day.withHour(16), sun).first)
        assertFalse(sunAlong(day.withHour(17), sun).first)
        (0 until 24 * 60).forEach { assertTrue(sunAlong(day.plusMinutes(it.toLong()), sun).second in 0f..1f) }
        // Tromso: no sunrise in December, no sunset in June.
        val oslo = ZoneId.of("Europe/Oslo")
        assertFalse(sunAlong(day.withHour(12), solarSchedule(day.toLocalDate(), 69.65, 18.96, oslo)).first)
        assertTrue(sunAlong(day, solarSchedule(day.toLocalDate().withMonth(6), 69.65, 18.96, oslo)).first)
    }

    @Test fun `the next sunrise or sunset is the one that comes first`() {
        val hours = ZoneId.systemDefault().rules.getOffset(java.time.Instant.parse("2026-03-20T12:00:00Z")).totalSeconds
        val equator = 0.0 to (hours / 240.0).coerceIn(-180.0, 180.0)
        val day = LocalDateTime.of(2026, 3, 20, 0, 0)
        assertEquals(true, nextSunTurn(day.withHour(3), equator)?.first)
        assertEquals(false, nextSunTurn(day.withHour(12), equator)?.first)
        val late = nextSunTurn(day.withHour(22), equator)
        assertEquals(true, late?.first)
        assertEquals(day.toLocalDate().plusDays(1), late?.second?.toLocalDate())
        assertNull(nextSunTurn(LocalDateTime.of(2026, 12, 17, 12, 0), 80.0 to 0.0))
    }

    @Test fun `the sun's place is the one Appearance saved, while it is fresh`() {
        val context: Context = RuntimeEnvironment.getApplication()
        val prefs = context.getSharedPreferences("appearance", Context.MODE_PRIVATE)
        assertNull(sunPlace(context))
        prefs.edit().putString("lat", "40.71").putString("lon", "-74.0").commit()
        assertEquals(40.71 to -74.0, sunPlace(context))
        prefs.edit().putBoolean("deviceLocation", true).putLong("locationTime", System.currentTimeMillis() - 31L * 24 * 60 * 60 * 1000).commit()
        assertNull(sunPlace(context))
        prefs.edit().putLong("locationTime", System.currentTimeMillis()).putString("lat", "400").commit()
        assertNull(sunPlace(context))
    }

    @Test fun `an event that has started says until when`() {
        Locale.setDefault(Locale.US)
        val now = LocalDateTime.of(2026, 12, 17, 14, 20)
        fun at(hour: Int, day: Int = 17) = LocalDateTime.of(2026, 12, day, hour, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        fun event(begin: Long, end: Long, place: String? = null, allDay: Boolean = false) =
            UpNextEvent(id = 1, title = "Design review", begin = begin, end = end, allDay = allDay, color = null, location = place)
        val events = listOf(event(at(14), at(15), "Room 4"), event(at(16), at(17)), event(at(14), at(9, 18)),
            event(at(0), at(0, 18), allDay = true), event(at(16), at(17), "https://meet.example.com/abc"), event(at(9, 18), at(10, 18)),
            // Calendars keep an all-day event at midnight UTC. Tomorrow's says which day.
            event(LocalDateTime.of(2026, 12, 18, 0, 0).toInstant(java.time.ZoneOffset.UTC).toEpochMilli(),
                LocalDateTime.of(2026, 12, 19, 0, 0).toInstant(java.time.ZoneOffset.UTC).toEpochMilli(), allDay = true))
        var said = emptyList<String>()
        compose.setContent { said = events.map { upNextWhen(it, now) } }
        compose.waitForIdle()
        assertEquals(listOf("Now until 3:00 PM · Room 4", "4:00 PM", "Now until Fri 9:00 AM", "All Day", "4:00 PM", "Fri 9:00 AM", "Fri · All Day"), said.map(::plain))
    }

    @Test fun `StandBy opens on the card it was left on, and an empty one waits`() {
        val all = StandByCard.entries
        assertEquals(0, standByFirstCard(all, null, hasEvent = true))
        assertEquals("nothing is coming", 1, standByFirstCard(all, null, hasEvent = false))
        assertEquals(2, standByFirstCard(all, "VITALS", hasEvent = true))
        assertEquals(1, standByFirstCard(all, "UP_NEXT", hasEvent = false))
        assertEquals("a card that isn't here", 0, standByFirstCard(listOf(StandByCard.VITALS), "MONTH", hasEvent = false))
        assertEquals("all there is", 0, standByFirstCard(listOf(StandByCard.UP_NEXT), null, hasEvent = false))
    }

    @Test fun `the battery card says how it charges and how warm it is`() {
        assertEquals(R.string.standby2_battery_cable, batteryPowerLine(DeviceStatus(charging = true)))
        assertEquals(R.string.standby2_battery_wireless, batteryPowerLine(DeviceStatus(charging = true, wireless = true)))
        assertEquals(R.string.standby2_battery_held, batteryPowerLine(DeviceStatus(chargeOnHold = true)))
        assertEquals(R.string.standby2_vitals_battery, batteryPowerLine(DeviceStatus()))
        assertEquals("88°F", plain(batteryTemperature(31, Locale.US)).replace(" ", ""))
        assertEquals("31°C", plain(batteryTemperature(31, Locale.UK)).replace(" ", ""))
    }

    /** A calendar with one event, from [begin] to [end] minutes from now. */
    private fun calendar(title: String, begin: Long, end: Long, place: String) {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app).grantPermissions(android.Manifest.permission.READ_CALENDAR)
        val now = System.currentTimeMillis()
        ShadowContentResolver.registerProviderInternal("com.android.calendar", object : ContentProvider() {
            override fun onCreate() = true
            override fun query(uri: Uri, columns: Array<out String>?, where: String?, args: Array<out String>?, order: String?) =
                MatrixCursor(columns).apply { addRow(arrayOf<Any?>(1L, title, now + begin * 60_000, now + end * 60_000, 0, 0xFF34C759.toInt(), place, 0)) }
            override fun getType(uri: Uri): String? = null
            override fun insert(uri: Uri, values: ContentValues?): Uri? = null
            override fun delete(uri: Uri, where: String?, args: Array<out String>?) = 0
            override fun update(uri: Uri, values: ContentValues?, where: String?, args: Array<out String>?) = 0
        })
    }

    /** What is on the screen now, kept as a picture when asked for: -Pfolio.clipsDir=<folder>. */
    private fun picture(view: View, name: String) {
        val dir = System.getProperty("folio.clipsDir") ?: return
        val box = compose.onRoot().fetchSemanticsNode().size
        val picture = Bitmap.createBitmap(box.width, box.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(Canvas(picture)) }
        File(dir, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    @Config(sdk = [34], qualifiers = "w832dp-h380dp-land-xhdpi")
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    fun `the cards show the event under way, then the battery, and come back to the one left open`() {
        calendar("Design review", -20, 40, "Room 4")
        var look by mutableStateOf(StandByClockLook.WORDS)
        var shown by mutableStateOf(true)
        lateinit var view: View
        compose.setContent {
            view = LocalView.current
            CompositionLocalProvider(LocalReduceMotion provides true) {
                if (shown) StandByFace(DeviceStatus(battery = 83, charging = true, batteryCelsius = 31, chargeFullInMs = 49 * 60_000L), StandByPosture.LANDSCAPE,
                    config = StandByEffectiveConfig(activePackage = true, clockLook = look, nightMode = StandByNightMode.NEVER))
            }
        }
        val first = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "1 of 3")
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Now, until", substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        picture(view, "words and event")
        compose.onNode(first).performClick()
        look = StandByClockLook.SOLAR
        compose.waitForIdle()
        picture(view, "solar and month")
        compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "2 of 3")).performClick()
        look = StandByClockLook.WORLD
        compose.waitForIdle()
        compose.onNodeWithText("Charging by cable", useUnmergedTree = true).assertExists()
        picture(view, "world and battery")
        shown = false
        compose.waitForIdle()
        shown = true
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Charging by cable"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
    }
}
