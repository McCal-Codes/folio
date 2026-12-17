package com.mccal.folio

/**
 * The time in words for the Words clock, on two lines: "SIXTEEN PAST" and "FOUR". [language] is what Folio's own text is in
 * (`standby2_words_language`), so the words and the line above them are never in two languages.
 */
internal fun timeWords(hour: Int, minute: Int, language: String): Pair<String, String> = when (language) {
    "ko" -> koreanTimeWords(hour, minute)
    "zh" -> chineseTimeWords(hour, minute)
    else -> formatTimeWords(hour, minute)
}

private val HOURS_EN = listOf("TWELVE", "ONE", "TWO", "THREE", "FOUR", "FIVE", "SIX", "SEVEN", "EIGHT", "NINE", "TEN", "ELEVEN")
private val UP_TO_TWENTY_EN = HOURS_EN.drop(1) + listOf("TWELVE", "THIRTEEN", "FOURTEEN", "FIFTEEN", "SIXTEEN", "SEVENTEEN", "EIGHTEEN", "NINETEEN", "TWENTY")

internal fun formatTimeWords(hour: Int, minute: Int): Pair<String, String> {
    val thisHour = HOURS_EN[hour % 12]
    val nextHour = HOURS_EN[(hour + 1) % 12]
    return when (minute) {
        0 -> thisHour to "O'CLOCK"
        15 -> "QUARTER PAST" to thisHour
        30 -> "HALF PAST" to thisHour
        45 -> "QUARTER TO" to nextHour
        in 1..29 -> "${minuteToWords(minute)} PAST" to thisHour
        else -> "${minuteToWords(60 - minute)} TO" to nextHour
    }
}

/** 1 to 29: nothing past half an hour is ever said. */
private fun minuteToWords(minute: Int): String =
    if (minute <= 20) UP_TO_TWENTY_EN[minute - 1] else "TWENTY-${UP_TO_TWENTY_EN[minute - 21]}"

private val HOURS_KO = listOf("열두", "한", "두", "세", "네", "다섯", "여섯", "일곱", "여덟", "아홉", "열", "열한")

private fun koreanTimeWords(hour: Int, minute: Int): Pair<String, String> =
    "${HOURS_KO[hour % 12]} 시" to when (minute) { 0 -> "정각"; 30 -> "반"; else -> "${tensAndOnes(minute, "일이삼사오육칠팔구", '십')} 분" }

private val HOURS_ZH = listOf("十二", "一", "两", "三", "四", "五", "六", "七", "八", "九", "十", "十一")

private fun chineseTimeWords(hour: Int, minute: Int): Pair<String, String> =
    "${HOURS_ZH[hour % 12]}点" to when (minute) {
        0 -> "整"
        15 -> "一刻"
        30 -> "半"
        45 -> "三刻"
        in 1..9 -> "零${tensAndOnes(minute, ONES_ZH, '十')}分"
        else -> "${tensAndOnes(minute, ONES_ZH, '十')}分"
    }

private const val ONES_ZH = "一二三四五六七八九"

/** 1 to 59 the way Korean and Chinese both count: sixteen is ten-six, twenty is two-ten. */
private fun tensAndOnes(number: Int, ones: String, ten: Char): String = buildString {
    if (number >= 20) append(ones[number / 10 - 1])
    if (number >= 10) append(ten)
    if (number % 10 > 0) append(ones[number % 10 - 1])
}
