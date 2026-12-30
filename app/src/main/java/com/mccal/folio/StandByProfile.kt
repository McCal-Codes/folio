package com.mccal.folio

import androidx.annotation.StringRes

/** The fonts the clocks made of plain type can wear. [face] is the name [clockFontFamily] knows it by. */
internal enum class StandByFont(val id: String, val face: String, @StringRes val label: Int) {
    DEFAULT("default", "DEFAULT", R.string.default_choice),
    ROUNDED("rounded", "ROUNDED", R.string.face_rounded),
    SERIF("serif", "SERIF", R.string.face_serif),
    MONO("mono", "MONO", R.string.face_mono),
}

/** How the clock looks in one posture: which one, and the color, font and size it wears there. */
internal data class StandByStyle(
    val clock: StandByClockLook = StandByClockLook.THIN,
    val color: String = "white",
    val font: StandByFont = StandByFont.DEFAULT,
    val sizePercent: Int = StandByProfiles.FULL_SIZE,
)

/**
 * StandBy 2's clock for each posture, kept with the tweak's other options under longer names:
 *
 * - `tent.clock` is the clock in a tent.
 * - `tent.bold.color`, `tent.bold.font` and `tent.bold.size` are what Bold wears in a tent, so trying another clock and coming
 *   back loses nothing.
 *
 * A posture that was never edited has none of these and follows the tweak's own clock and color, as every posture did before.
 * A value that matches them is still stored: "Thin in a tent" has to outlast a change of the tweak's own clock to Bold.
 * Pure, so the rules are tested without a phone.
 */
internal object StandByProfiles {
    const val FULL_SIZE = 100
    const val SIZE_STEP = 10
    val SIZES = 60..140

    private const val CLOCK = "clock"
    private const val COLOR = "color"
    private const val FONT = "font"
    private const val SIZE = "size"

    private val StandByPosture.key get() = name.lowercase()
    private val StandByClockLook.key get() = name.lowercase()

    private fun clockNamed(key: String?) = StandByClockLook.entries.firstOrNull { it.key == key }

    /** The clocks made of plain type. The others draw their own digits, and a font would do nothing there or spoil them. */
    val CLOCKS_WITH_FONTS = setOf(
        StandByClockLook.THIN, StandByClockLook.BOLD, StandByClockLook.STACK, StandByClockLook.WORDS, StandByClockLook.MINIMAL,
    )

    /** What [posture] shows, from what is [saved] for it, then the tweak's own [clock] and [color]. */
    fun style(saved: Map<String, String>, posture: StandByPosture, clock: StandByClockLook, color: String): StandByStyle {
        val shown = clockNamed(saved["${posture.key}.$CLOCK"]) ?: clock
        fun worn(field: String) = "${posture.key}.${shown.key}.$field".let { key -> saved[key]?.takeIf { isValid(key, it) } }
        return StandByStyle(
            clock = shown,
            color = worn(COLOR) ?: color,
            font = worn(FONT)?.let { id -> StandByFont.entries.first { it.id == id } } ?: StandByFont.DEFAULT,
            sizePercent = worn(SIZE)?.toInt() ?: FULL_SIZE,
        )
    }

    fun pickClock(posture: StandByPosture, clock: StandByClockLook) = "${posture.key}.$CLOCK" to clock.key
    fun pickColor(posture: StandByPosture, clock: StandByClockLook, color: String) = "${posture.key}.${clock.key}.$COLOR" to color
    fun pickFont(posture: StandByPosture, clock: StandByClockLook, font: StandByFont) = "${posture.key}.${clock.key}.$FONT" to font.id
    fun pickSize(posture: StandByPosture, clock: StandByClockLook, percent: Int) =
        "${posture.key}.${clock.key}.$SIZE" to ((percent + SIZE_STEP / 2) / SIZE_STEP * SIZE_STEP).coerceIn(SIZES).toString()

    /** Whether [id] has the shape of the names above, so it belongs to a posture rather than to the tweak as a whole. */
    fun isPostureOption(id: String) = '.' in id

    /** Whether this build knows the posture, the clock and the [value]. A save from a newer Folio may name one that is not here. */
    fun isValid(id: String, value: String): Boolean {
        val parts = id.split('.')
        if (StandByPosture.entries.none { it.key == parts[0] }) return false
        if (parts.size == 2) return parts[1] == CLOCK && clockNamed(value) != null
        if (parts.size != 3 || clockNamed(parts[1]) == null) return false
        return when (parts[2]) {
            COLOR -> STANDBY_CLOCK_COLORS.any { it.id == value }
            FONT -> StandByFont.entries.any { it.id == value }
            SIZE -> value.toIntOrNull()?.let { it in SIZES && it % SIZE_STEP == 0 && it.toString() == value } == true
            else -> false
        }
    }

    /**
     * [values] after the tweak's own [optionId] changed in Settings. Settings has one clock and one color for every posture, so
     * a choice there reaches them all. Otherwise it would seem to do nothing in a posture that was edited on its own screen.
     */
    fun afterChangeInSettings(values: Map<String, String>, optionId: String): Map<String, String> = when (optionId) {
        "clock" -> values.filterKeys { !it.endsWith(".$CLOCK") }
        "clockColor" -> values.filterKeys { !it.endsWith(".$COLOR") }
        else -> values
    }
}
