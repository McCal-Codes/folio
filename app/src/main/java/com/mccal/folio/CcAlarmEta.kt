package com.mccal.folio

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Which day the next alarm rings on, relative to now: the tile says "Today", "Tomorrow" or the weekday. */
internal enum class CcAlarmDay { TODAY, TOMORROW, LATER }

/**
 * What the Alarm tile says about the next alarm: the day, the wall-clock time to format, and the time left rounded down to whole
 * minutes. Pure (TST-1): [now] and [zone] are passed in, so day boundaries and daylight saving changes are testable.
 */
internal data class CcAlarmEta(val day: CcAlarmDay, val triggerMillis: Long, val hours: Int, val minutes: Int)

/** Null when there is no alarm or it is already past (the system clears it a moment after it rings). */
internal fun ccAlarmEta(triggerMillis: Long?, nowMillis: Long, zone: ZoneId): CcAlarmEta? {
    if (triggerMillis == null || triggerMillis <= nowMillis) return null
    val left = Duration.ofMillis(triggerMillis - nowMillis)
    val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
    val ringsOn: LocalDate = Instant.ofEpochMilli(triggerMillis).atZone(zone).toLocalDate()
    val day = when (ringsOn) {
        today -> CcAlarmDay.TODAY
        today.plusDays(1) -> CcAlarmDay.TOMORROW
        else -> CcAlarmDay.LATER
    }
    val totalMinutes = left.toMinutes()
    return CcAlarmEta(day, triggerMillis, (totalMinutes / 60).toInt(), (totalMinutes % 60).toInt())
}

/** Milliseconds until the countdown's minute next changes, so a tick can sleep exactly that long instead of polling (DYN-14). */
internal fun ccAlarmNextTickMillis(triggerMillis: Long, nowMillis: Long): Long {
    val leftMs = triggerMillis - nowMillis
    if (leftMs <= 0) return 60_000L
    val intoMinute = leftMs % 60_000L
    return if (intoMinute == 0L) 60_000L else intoMinute
}
