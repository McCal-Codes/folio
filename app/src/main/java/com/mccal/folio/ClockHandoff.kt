package com.mccal.folio

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.AlarmClock

/** The clock words for Spotlight, from the current language's strings. */
internal fun clockKeywords(context: Context): ClockKeywords = with(context) {
    ClockKeywords(getString(R.string.clock_keywords_timer), getString(R.string.clock_keywords_alarm), getString(R.string.clock_keywords_hour),
        getString(R.string.clock_keywords_minute), getString(R.string.clock_keywords_second), getString(R.string.clock_keywords_am), getString(R.string.clock_keywords_pm))
}

/** The hand-off to the clock app. It never sets EXTRA_SKIP_UI: the clock app shows what it was asked for, and the person confirms it there. */
internal fun clockIntent(request: ClockRequest): Intent = when (request) {
    is ClockRequest.Timer -> Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, request.seconds)
    is ClockRequest.Alarm -> Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, request.hour).putExtra(AlarmClock.EXTRA_MINUTES, request.minute)
}

/** Whether any app answers [intent]; with none, Spotlight shows no row rather than one that does nothing. */
@Suppress("DEPRECATION")
internal fun clockAppAnswers(context: Context, intent: Intent): Boolean = runCatching {
    val packages = context.packageManager
    if (Build.VERSION.SDK_INT >= 33) packages.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0)).isNotEmpty()
    else packages.queryIntentActivities(intent, 0).isNotEmpty()
}.getOrDefault(false)

/** "1 hour 30 minutes": the hours, minutes and seconds that make up [seconds], each from its own plural. */
internal fun clockDurationText(context: Context, seconds: Int): String {
    val res = context.resources
    return listOfNotNull(
        (seconds / 3600).takeIf { it > 0 }?.let { res.getQuantityString(R.plurals.clock_hours, it, it) },
        (seconds % 3600 / 60).takeIf { it > 0 }?.let { res.getQuantityString(R.plurals.clock_minutes, it, it) },
        (seconds % 60).takeIf { it > 0 }?.let { res.getQuantityString(R.plurals.clock_seconds, it, it) },
    ).joinToString(" ")
}
