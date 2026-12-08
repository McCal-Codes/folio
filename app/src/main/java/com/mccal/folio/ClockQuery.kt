package com.mccal.folio

/** What a Spotlight query asks the clock app for: a countdown of [seconds], or an alarm at [hour] (0-23) and [minute]. */
internal sealed interface ClockRequest {
    data class Timer(val seconds: Int) : ClockRequest
    data class Alarm(val hour: Int, val minute: Int) : ClockRequest
}

/** The words that mean timer, alarm, hours, minutes, seconds, AM and PM. Each is space-separated and comes from strings.xml, so each language brings its own. */
internal class ClockKeywords(timer: String, alarm: String, hour: String, minute: String, second: String, am: String, pm: String) {
    internal val timer = words(timer)
    internal val alarm = words(alarm)
    internal val hour = words(hour)
    internal val minute = words(minute)
    internal val second = words(second)
    internal val am = words(am)
    internal val pm = words(pm)

    private fun words(list: String) = list.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }.sortedByDescending { it.length }
}

/** A keyword as a regex: Latin words must stand alone ("min" is not the start of "mint"); Chinese and Korean words may touch their neighbors. */
private fun alternation(words: List<String>): String = words.joinToString("|") { word ->
    val body = Regex.escape(word)
    if (word.all { it.code < 128 }) "(?<![\\p{L}])$body(?![\\p{L}])" else body
}

private const val MAX_TIMER_SECONDS = 24 * 60 * 60

/**
 * Reads "timer 10 min", "10 minute timer", "1h 30m timer", "alarm 7:30", "alarm 7am" or "alarm 19:45" as a [ClockRequest], or null when the
 * query isn't one. A keyword alone ("alarm") is null, so an app named Alarm still wins. A bare hour ("alarm 7") follows the phone's
 * [is24Hour] setting: 0 to 23 on a 24-hour clock, 1 to 12 (AM, noon for 12) on a 12-hour one. Offline; it only reads the query.
 */
internal fun parseClockQuery(query: String, is24Hour: Boolean, keywords: ClockKeywords): ClockRequest? {
    val q = query.trim().lowercase().replace('：', ':')
    if (q.isEmpty()) return null
    val timerWord = Regex(alternation(keywords.timer))
    val alarmWord = Regex(alternation(keywords.alarm))
    if (timerWord.containsMatchIn(q)) parseDuration(timerWord.replace(q, " ").trim(), keywords)?.let { return it }
    if (alarmWord.containsMatchIn(q)) parseTime(alarmWord.replace(q, " ").trim(), is24Hour, keywords)?.let { return it }
    return null
}

private fun parseDuration(text: String, keywords: ClockKeywords): ClockRequest.Timer? {
    if (text.isEmpty()) return null
    val unit = alternation(keywords.hour + keywords.minute + keywords.second)
    val number = """\d+(?:[.,]\d+)?"""
    if (!Regex("""^(?:\s*$number\s*(?:$unit))+\s*$""").matches(text)) return null
    var seconds = 0.0
    for (m in Regex("""($number)\s*($unit)""").findAll(text)) {
        val amount = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
        seconds += amount * when (m.groupValues[2]) {
            in keywords.hour -> 3600
            in keywords.minute -> 60
            else -> 1
        }
    }
    val whole = Math.round(seconds)
    return if (whole in 1..MAX_TIMER_SECONDS) ClockRequest.Timer(whole.toInt()) else null
}

private fun parseTime(text: String, is24Hour: Boolean, keywords: ClockKeywords): ClockRequest.Alarm? {
    if (text.isEmpty()) return null
    val marker = alternation(keywords.am + keywords.pm)
    val match = Regex("""^(?:($marker)\s*)?(\d{1,2})(?:[:.](\d{2}))?\s*($marker)?$""").matchEntire(text) ?: return null
    val before = match.groupValues[1]
    val after = match.groupValues[4]
    if (before.isNotEmpty() && after.isNotEmpty()) return null
    val word = before.ifEmpty { after }
    val hour = match.groupValues[2].toInt()
    val hasMinutes = match.groupValues[3].isNotEmpty()
    val minute = if (hasMinutes) match.groupValues[3].toInt() else 0
    if (minute !in 0..59) return null
    val resolved = when {
        word.isNotEmpty() -> {
            if (hour !in 1..12) return null
            if (word in keywords.pm) hour % 12 + 12 else hour % 12
        }
        hasMinutes || is24Hour -> if (hour in 0..23) hour else return null
        else -> if (hour in 1..12) hour else return null
    }
    return ClockRequest.Alarm(resolved, minute)
}
