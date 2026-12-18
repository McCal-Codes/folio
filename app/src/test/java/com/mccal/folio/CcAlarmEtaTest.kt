package com.mccal.folio

import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CcAlarmEtaTest {
    private val ny = ZoneId.of("America/New_York")
    private fun ms(y: Int, mo: Int, d: Int, h: Int, mi: Int, zone: ZoneId = ny) =
        ZonedDateTime.of(y, mo, d, h, mi, 0, 0, zone).toInstant().toEpochMilli()

    @Test fun noAlarmOrPastAlarmIsNull() {
        val now = ms(2026, 11, 13, 22, 0)
        assertNull(ccAlarmEta(null, now, ny))
        assertNull(ccAlarmEta(now, now, ny))
        assertNull(ccAlarmEta(now - 1, now, ny))
    }

    @Test fun laterTodayIsToday() {
        val eta = ccAlarmEta(ms(2026, 11, 13, 23, 30), ms(2026, 11, 13, 22, 0), ny)!!
        assertEquals(CcAlarmDay.TODAY, eta.day)
        assertEquals(1, eta.hours); assertEquals(30, eta.minutes)
    }

    @Test fun nextMorningIsTomorrowWithCountdown() {
        val eta = ccAlarmEta(ms(2026, 11, 14, 6, 30), ms(2026, 11, 13, 22, 18), ny)!!
        assertEquals(CcAlarmDay.TOMORROW, eta.day)
        assertEquals(8, eta.hours); assertEquals(12, eta.minutes)
    }

    @Test fun threeDaysOutIsLater() {
        assertEquals(CcAlarmDay.LATER, ccAlarmEta(ms(2026, 11, 16, 7, 0), ms(2026, 11, 13, 22, 0), ny)!!.day)
    }

    @Test fun secondsAreRoundedDown() {
        val now = ms(2026, 11, 13, 22, 0)
        val eta = ccAlarmEta(now + 59 * 60_000L + 59_000L, now, ny)!!
        assertEquals(0, eta.hours); assertEquals(59, eta.minutes)
    }

    @Test fun springForwardNightCountsRealElapsedTime() {
        // 8 Mar 2026: 2 AM jumps to 3 AM in New York, so 22:00 to 06:30 is 7h 30m, not 8h 30m.
        val eta = ccAlarmEta(ms(2026, 3, 8, 6, 30), ms(2026, 3, 7, 23, 0), ny)!!
        assertEquals(CcAlarmDay.TOMORROW, eta.day)
        assertEquals(6, eta.hours); assertEquals(30, eta.minutes)
    }

    @Test fun fallBackNightCountsRealElapsedTime() {
        // 1 Nov 2026: 2 AM falls back to 1 AM, so 22:00 to 06:30 is 9h 30m.
        val eta = ccAlarmEta(ms(2026, 11, 1, 6, 30), ms(2026, 10, 31, 22, 0), ny)!!
        assertEquals(9, eta.hours); assertEquals(30, eta.minutes)
    }

    @Test fun nextTickLandsOnTheMinuteChange() {
        val now = 1_000_000L
        assertEquals(60_000L, ccAlarmNextTickMillis(now + 120_000L, now))
        assertEquals(15_000L, ccAlarmNextTickMillis(now + 135_000L, now))
        assertEquals(60_000L, ccAlarmNextTickMillis(now - 5L, now))
    }
}
