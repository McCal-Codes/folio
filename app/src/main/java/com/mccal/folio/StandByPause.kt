package com.mccal.folio

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.produceState
import kotlinx.coroutines.delay

/**
 * Holds StandBy off for a while, so a phone left on its charger shows Home for a measurement or a test instead of
 * StandBy. Only Folio Dev's STANDBY_PAUSE adb command (DevCommands, docs/dev-mode.md) sets it, and nothing keeps it:
 * it ends at its time, or when Folio restarts. The release build has no way to set it, so there it is never on.
 */
internal object StandByPause {
    /** The longest one command can hold StandBy off, so a forgotten pause can't hide it for the rest of the day. */
    const val MAX_MINUTES = 120

    /** When the pause ends, on the [SystemClock.elapsedRealtime] clock; 0 when StandBy isn't paused. */
    val until = mutableLongStateOf(0L)

    /** Holds StandBy off for [minutes] from now (at most [MAX_MINUTES]); 0 or less ends a pause. */
    fun pauseFor(minutes: Int, now: Long = SystemClock.elapsedRealtime()) {
        until.longValue = if (minutes <= 0) 0L else now + minutes.coerceAtMost(MAX_MINUTES) * 60_000L
    }

    fun paused(now: Long = SystemClock.elapsedRealtime()) = now < until.longValue
}

/** True while [StandByPause] holds StandBy off; turns false by itself when the pause runs out. */
@Composable
internal fun standByPaused(): Boolean {
    val until = StandByPause.until.longValue
    val paused by produceState(StandByPause.paused(), until) {
        val left = until - SystemClock.elapsedRealtime()
        value = left > 0
        if (left > 0) { delay(left); value = false }
    }
    return paused
}
