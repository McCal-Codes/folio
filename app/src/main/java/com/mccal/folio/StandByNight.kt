package com.mccal.folio

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * When StandBy's night is, in minutes of the day: 10 PM to 6 AM until someone says otherwise. Two times that are the same are a whole day.
 * [withAlarm] ends it at the alarm instead, when one is set near its end.
 */
internal data class StandByNightHours(val start: Int = 22 * 60, val end: Int = 6 * 60, val withAlarm: Boolean = false) {
    /** The night that started last before [now]: when it started, and when it ends by the clock. */
    private fun lastNight(now: LocalDateTime): Pair<LocalDateTime, LocalDateTime> {
        fun at(minute: Int) = LocalTime.of(minute / 60, minute % 60)
        val from = now.toLocalDate().atTime(at(start)).let { if (it > now) it.minusDays(1) else it }
        val to = from.toLocalDate().atTime(at(end)).let { if (it <= from) it.plusDays(1) else it }
        return from to to
    }

    /** Whether [alarm] is the one this night ends with: up to 4 hours before it would end, or 6 after. A nap's timer or tonight's reminder isn't. */
    fun endsWith(alarm: LocalDateTime, now: LocalDateTime): Boolean {
        val (from, to) = lastNight(now)
        return withAlarm && alarm > from && alarm >= to.minusHours(4) && alarm <= to.plusHours(6)
    }

    fun isNight(now: LocalDateTime, alarm: LocalDateTime? = null): Boolean =
        now < (alarm?.takeIf { endsWith(it, now) } ?: lastNight(now).second)
}

/** Whether it is night by the hours in [config], looked at again each minute. The first StandBy keeps 10 PM to 6 AM. */
@Composable
internal fun rememberNightByHours(config: StandByEffectiveConfig, tick: Any?): Boolean {
    val context = LocalContext.current
    val hours = config.nightHours
    val now = displayNow(tick)
    if (!hours.withAlarm) return hours.isNight(now)
    // Once it has rung, Android only tells of the next one, so the one this night ends with is kept.
    // Saved as a time, so turning the screen or folding the phone after it rang doesn't bring the night back until the night's end.
    var lastMs by androidx.compose.runtime.saveable.rememberSaveable(hours) { mutableStateOf<Long?>(null) }
    val next = remember(tick) { UpNext.nextAlarm(context)?.let { LocalDateTime.ofInstant(Instant.ofEpochMilli(it), ZoneId.systemDefault()) } }
    return remember(tick, next, hours) {
        val last = nightAlarm(hours, now, next, lastMs?.let { LocalDateTime.ofInstant(Instant.ofEpochMilli(it), ZoneId.systemDefault()) })
        lastMs = last?.atZone(ZoneId.systemDefault())?.toInstant()?.toEpochMilli()
        hours.isNight(now, last)
    }
}

/** The alarm this night ends with: the [next] one if it fits, else the [last] one seen if it has rung. One turned off before it rang is forgotten. */
internal fun nightAlarm(hours: StandByNightHours, now: LocalDateTime, next: LocalDateTime?, last: LocalDateTime?): LocalDateTime? =
    next?.takeIf { it > now && hours.endsWith(it, now) } ?: last?.takeIf { it <= now }
