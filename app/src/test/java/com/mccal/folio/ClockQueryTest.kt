package com.mccal.folio

import android.provider.AlarmClock
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class ClockQueryTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "CHANGELOG.md").exists() }

    /** The keywords exactly as the app reads them: from each language's strings.xml. */
    private fun words(dir: String): ClockKeywords {
        val xml = File(root, "app/src/main/res/$dir/strings.xml").readText()
        fun s(name: String) = Regex("""<string name="clock_keywords_$name">([^<]*)</string>""").find(xml)!!.groupValues[1]
        return ClockKeywords(s("timer"), s("alarm"), s("hour"), s("minute"), s("second"), s("am"), s("pm"))
    }

    private val en = words("values")
    private fun p(q: String, is24: Boolean = false, k: ClockKeywords = en) = parseClockQuery(q, is24, k)

    @Test fun timers() {
        assertEquals(ClockRequest.Timer(600), p("timer 10 min"))
        assertEquals(ClockRequest.Timer(600), p("10 minute timer"))
        assertEquals(ClockRequest.Timer(5400), p("1h 30m timer"))
        assertEquals(ClockRequest.Timer(5400), p("timer 1h30m"))
        assertEquals(ClockRequest.Timer(30), p("30 seconds timer"))
        assertEquals(ClockRequest.Timer(5400), p("timer 1.5 hours"))
    }

    @Test fun alarms() {
        assertEquals(ClockRequest.Alarm(7, 30), p("alarm 7:30"))
        assertEquals(ClockRequest.Alarm(7, 0), p("alarm 7am"))
        assertEquals(ClockRequest.Alarm(19, 0), p("alarm 7 pm"))
        assertEquals(ClockRequest.Alarm(0, 15), p("alarm 12:15 am"))
        assertEquals(ClockRequest.Alarm(12, 0), p("alarm 12pm"))
        assertEquals(ClockRequest.Alarm(19, 45), p("alarm 19:45"))
        assertEquals(ClockRequest.Alarm(19, 45), p("alarm 19:45", is24 = true))
    }

    @Test fun bareHourFollowsTheClockSetting() {
        assertEquals(ClockRequest.Alarm(7, 0), p("alarm 7", is24 = false))
        assertEquals(ClockRequest.Alarm(7, 0), p("alarm 7", is24 = true))
        assertNull(p("alarm 19", is24 = false))
        assertEquals(ClockRequest.Alarm(19, 0), p("alarm 19", is24 = true))
        assertEquals(ClockRequest.Alarm(0, 0), p("alarm 0", is24 = true))
        assertNull(p("alarm 0", is24 = false))
    }

    @Test fun keywordsAloneAreNotARequest() {
        assertNull(p("alarm"))
        assertNull(p("timer"))
        assertNull(p("alarms"))
        assertNull(p(""))
        assertNull(p("timer 10"))
        assertNull(p("alarm clock"))
    }

    @Test fun outOfRangeValuesAreNotARequest() {
        assertNull(p("alarm 25:00", is24 = true))
        assertNull(p("alarm 7:60"))
        assertNull(p("alarm 13pm"))
        assertNull(p("alarm 0am"))
        assertNull(p("timer 0 min"))
        assertNull(p("timer 25 hours"))
    }

    @Test fun korean() {
        val ko = words("values-b+ko")
        assertEquals(ClockRequest.Timer(600), p("타이머 10분", k = ko))
        assertEquals(ClockRequest.Timer(5400), p("타이머 1시간 30분", k = ko))
        assertEquals(ClockRequest.Alarm(7, 30), p("알람 7:30", k = ko))
        assertEquals(ClockRequest.Alarm(19, 30), p("알람 오후 7:30", k = ko))
        assertNull(p("알람", k = ko))
    }

    @Test fun chinese() {
        val zh = words("values-b+zh+Hans")
        assertEquals(ClockRequest.Timer(600), p("计时器 10分钟", k = zh))
        assertEquals(ClockRequest.Timer(600), p("10分钟定时器", k = zh))
        assertEquals(ClockRequest.Alarm(7, 30), p("闹钟 7:30", k = zh))
        assertEquals(ClockRequest.Alarm(19, 0), p("闹钟 下午7:00", k = zh))
        assertNull(p("闹钟", k = zh))
    }

    @Test fun theHandOffNeverSkipsTheClockApp() {
        for (request in listOf(ClockRequest.Timer(600), ClockRequest.Alarm(7, 30))) {
            val intent = clockIntent(request)
            assertFalse(intent.hasExtra(AlarmClock.EXTRA_SKIP_UI))
        }
        assertEquals(AlarmClock.ACTION_SET_TIMER, clockIntent(ClockRequest.Timer(600)).action)
        assertEquals(600, clockIntent(ClockRequest.Timer(600)).getIntExtra(AlarmClock.EXTRA_LENGTH, 0))
        val alarm = clockIntent(ClockRequest.Alarm(7, 30))
        assertEquals(AlarmClock.ACTION_SET_ALARM, alarm.action)
        assertEquals(7, alarm.getIntExtra(AlarmClock.EXTRA_HOUR, -1))
        assertEquals(30, alarm.getIntExtra(AlarmClock.EXTRA_MINUTES, -1))
    }
}
