package com.mccal.folio

import androidx.annotation.StringRes

/**
 * One setting a tweak offers on its own page in Settings › Tweaks, beyond its switch and the screens it runs on.
 * Values are stored as short strings under the tweak's id (`LauncherState.tweakOptions`), so a tweak that has never
 * been touched stores nothing and every default is the behavior the tweak had before it had options.
 */
internal sealed interface TweakOption {
    val id: String
    @get:StringRes val label: Int
    val default: String
    @get:StringRes val section: Int? get() = null

    /** A switch. Stored as [ON] or [OFF]. */
    data class Toggle(
        override val id: String,
        @StringRes override val label: Int,
        val on: Boolean,
        @StringRes override val section: Int? = null,
    ) : TweakOption {
        override val default get() = if (on) TweakOptions.ON else TweakOptions.OFF
    }

    /** One of a few named choices, each a stored value and the words for it. With [anyColor], "#RRGGBB" is one too. */
    data class Choice(
        override val id: String,
        @StringRes override val label: Int,
        val choices: List<Pair<String, Int>>,
        override val default: String,
        @StringRes override val section: Int? = null,
        val anyColor: Boolean = false,
        /** The choices are in order, from least to most, so they are stops on a slider rather than a menu. */
        val slider: Boolean = false,
    ) : TweakOption

    /** The order of a few parts. Stored as their names with commas between; every part is in it exactly once. */
    data class Order(
        override val id: String,
        @StringRes override val label: Int,
        val parts: List<Pair<String, Int>>,
        @StringRes override val section: Int? = null,
    ) : TweakOption {
        override val default get() = parts.joinToString(",") { it.first }
    }

    /** Some apps, none at first. Stored as their package names with commas between. */
    data class Apps(override val id: String, @StringRes override val label: Int, @StringRes override val section: Int? = null) : TweakOption {
        override val default get() = ""
    }

    /** Something only the person knows, with a form of its own in Settings. Stored the way its [kind] says. */
    data class Own(
        override val id: String,
        @StringRes override val label: Int,
        val kind: OwnKind,
        override val default: String,
        @StringRes override val section: Int? = null,
    ) : TweakOption
}

internal enum class OwnKind {
    /** A time of day, "22:30". */
    TIME { override fun accepts(value: String) = value.length == 5 && minuteOf(value) != null },
    /** A time zone by its name, "Asia/Seoul", for the city it is named after. Empty is the one Folio picks. */
    CITY { override fun accepts(value: String) = value.isEmpty() || value in java.time.ZoneId.getAvailableZoneIds() },
    /** A color for each of a few apps, "com.example.mail=#3366FF", with commas between. */
    APP_COLORS { override fun accepts(value: String) = value.isEmpty() || value.split(",").size == TweakOptions.appColors(value).size };

    abstract fun accepts(value: String): Boolean
}

/**
 * The options each tweak offers, and how to read and change them. Pure, so the rules are tested without a phone:
 * a stored value that is not a real choice is ignored, and a value equal to the default is not stored at all, which
 * makes "reset" and "never touched" the same thing.
 */
internal object TweakOptions {
    const val ON = "on"
    const val OFF = "off"

    private val table: Map<String, List<TweakOption>> = mapOf(
        // Harborline's swell: how large the icon under your finger gets, how many apps on each side of it grow too, its name, and the tick
        // you feel as the finger crosses from one app to the next. The named sizes are the three it first had.
        "dockMagnify" to listOf(
            TweakOption.Choice("amount", R.string.size, listOf("subtle" to R.string.tweak_swell_12, "1.3" to R.string.tweak_swell_13,
                "standard" to R.string.tweak_swell_14, "1.5" to R.string.tweak_swell_15, "strong" to R.string.tweak_swell_16, "1.8" to R.string.tweak_swell_18,
                "2" to R.string.tweak_swell_20), "standard", slider = true),
            TweakOption.Choice("reach", R.string.tweak_opt_reach, listOf("1" to R.string.tweak_reach_1, "2" to R.string.tweak_reach_2,
                "3" to R.string.tweak_reach_3, "4" to R.string.tweak_reach_4), "2", slider = true),
            TweakOption.Toggle("name", R.string.tweak_opt_app_name, on = true),
            TweakOption.Toggle("tick", R.string.tweak_opt_tick, on = true),
            TweakOption.Toggle("letGo", R.string.tweak_opt_let_go, on = false),
        ),
        // Cabinet: which parts the panel over an app has, in what order, and where it goes while the phone is half folded.
        CABINET_ID to listOf(
            TweakOption.Order("order", R.string.cabinet_parts, CabinetPart.entries.map { it.id to it.label }, section = R.string.cabinet_parts),
        ) + CabinetPart.entries.map { TweakOption.Toggle(it.id, it.label, on = it.shownAtFirst, section = R.string.cabinet_parts) } +
            TweakOption.Toggle("flatHalf", R.string.cabinet_flat_half, on = true, section = R.string.options),
        // Afterglow: the album's own color or a quieter one, how much of it the music card takes, and where it shows. The card and the
        // island's sound bars are ColorFlow's two places.
        AFTERGLOW_ID to listOf(
            TweakOption.Choice("look", R.string.look, listOf("album" to R.string.tweak_album_color, "soft" to R.string.soft), "album", section = R.string.color),
            TweakOption.Choice("strength", R.string.liquid_strength, listOf("40" to R.string.standby2_bright_40, "60" to R.string.standby2_bright_60,
                "80" to R.string.standby2_bright_80, "100" to R.string.standby2_bright_100), "100", section = R.string.color, slider = true),
            TweakOption.Toggle("card", R.string.tweak_opt_music_card, on = true, section = R.string.tweak_where),
            TweakOption.Toggle("island", R.string.tweak_opt_island_bars, on = true, section = R.string.tweak_where),
            TweakOption.Toggle("cabinet", R.string.tweak_opt_cabinet_music, on = true, section = R.string.tweak_where),
            TweakOption.Toggle("standby", R.string.tweak_opt_standby_clock, on = false, section = R.string.tweak_where),
        ),
        // Flipbook: how much of the chosen effect Home shows.
        "pageEffects" to listOf(
            TweakOption.Choice("strength", R.string.liquid_strength, listOf("40" to R.string.standby2_bright_40, "60" to R.string.standby2_bright_60,
                "80" to R.string.standby2_bright_80, "100" to R.string.standby2_bright_100), "100", slider = true),
        ),
        // Palette: how much of an app's color a surface takes, where, and the apps it leaves alone.
        PALETTE_ID to listOf(
            TweakOption.Choice("strength", R.string.liquid_strength, listOf("subtle" to R.string.duet_style_subtle, "balanced" to R.string.tweak_strength_balanced,
                "rich" to R.string.tweak_strength_rich), "balanced", section = R.string.color, slider = true),
            TweakOption.Toggle("cards", R.string.tweak_opt_notification_cards, on = true, section = R.string.tweak_where),
            TweakOption.Toggle("appMenu", R.string.tweak_opt_app_menu_cabinet, on = true, section = R.string.tweak_where),
            TweakOption.Toggle("island", R.string.tweak_opt_island_tint, on = true, section = R.string.tweak_where),
            TweakOption.Own("colors", R.string.tweak_opt_app_colors, OwnKind.APP_COLORS, "", section = R.string.apps),
            TweakOption.Apps("plain", R.string.tweak_opt_plain, section = R.string.apps),
        ),
        // StandBy 2: clock weight, player card style, Up Next, timers, notification colors, night mode, and night brightness.
        STANDBY2_ID to listOf(
            TweakOption.Choice("clock", R.string.standby2_clock, listOf(
                "thin" to R.string.standby2_clock_thin,
                "bold" to R.string.standby2_clock_bold,
                "analog" to R.string.standby2_clock_analog,
                "numerals" to R.string.standby2_clock_numerals,
                "flip" to R.string.standby2_clock_flip,
                "world" to R.string.standby2_clock_world,
                "solar" to R.string.standby2_clock_solar,
                "words" to R.string.standby2_clock_words,
                "stack" to R.string.standby2_clock_stack,
                "neon" to R.string.standby2_clock_neon,
                "nixie" to R.string.standby2_clock_nixie,
                "minimal" to R.string.standby2_clock_minimal,
            ), "thin", section = R.string.look),
            TweakOption.Choice("clockColor", R.string.standby2_clock_color, listOf(
                "white" to R.string.standby2_color_white,
                "amber" to R.string.standby2_color_amber,
                "cyan" to R.string.standby2_color_blue,
                "coral" to R.string.standby2_color_coral,
                "mint" to R.string.standby2_color_mint,
                "purple" to R.string.standby2_color_purple,
            ), "white", section = R.string.look, anyColor = true),
            TweakOption.Toggle("ambientLamp", R.string.standby2_ambient_lamp, on = true, section = R.string.look),
            TweakOption.Toggle("steady", R.string.standby2_steady, on = true, section = R.string.look),
            TweakOption.Toggle("amPm", R.string.standby2_am_pm, on = false, section = R.string.look),
            TweakOption.Own("cityOne", R.string.standby2_city_one, OwnKind.CITY, "UTC", section = R.string.look),
            TweakOption.Own("cityTwo", R.string.standby2_city_two, OwnKind.CITY, "", section = R.string.look),
            TweakOption.Choice("player", R.string.standby2_now_playing, listOf(
                "card" to R.string.standby2_card, "compact" to R.string.standby2_compact, "off" to R.string.off), "card", section = R.string.look),
            TweakOption.Toggle("tentLight", R.string.standby2_tent_on, on = true, section = R.string.standby2_tent_light),
            TweakOption.Choice("tentColor", R.string.standby2_tent_color, listOf(
                "clock" to R.string.standby2_tent_color_clock,
                TENT_ALBUM to R.string.standby2_tent_color_album,
                "warm" to R.string.standby2_color_warm,
                "white" to R.string.standby2_color_white,
                "amber" to R.string.standby2_color_amber,
                "coral" to R.string.standby2_color_coral,
                "mint" to R.string.standby2_color_mint,
                "cyan" to R.string.standby2_color_blue,
                "purple" to R.string.standby2_color_purple,
            ), "clock", section = R.string.standby2_tent_light, anyColor = true),
            TweakOption.Choice("tentBrightness", R.string.standby2_tent_brightness, listOf(
                "20" to R.string.standby2_bright_20, "40" to R.string.standby2_bright_40, "60" to R.string.standby2_bright_60,
                "80" to R.string.standby2_bright_80, "100" to R.string.standby2_bright_100), "100", section = R.string.standby2_tent_light),
            // Off at first: nobody's light goes dim after an update without being asked.
            TweakOption.Toggle("tentRoom", R.string.standby2_tent_room, on = false, section = R.string.standby2_tent_light),
            TweakOption.Choice("tentOff", R.string.standby2_tent_off, listOf(
                "0" to R.string.never, "15" to R.string.standby2_tent_off_15, "30" to R.string.standby2_tent_off_30,
                "60" to R.string.standby2_tent_off_60, "120" to R.string.standby2_tent_off_120), "0", section = R.string.standby2_tent_light),
            TweakOption.Toggle("upNext", R.string.standby2_up_next, on = true, section = R.string.standby2_cards),
            TweakOption.Toggle("infoCards", R.string.standby2_info_cards, on = true, section = R.string.standby2_cards),
            TweakOption.Toggle("timers", R.string.standby2_timers, on = true, section = R.string.standby2_cards),
            TweakOption.Choice("notif", R.string.standby2_glow_dots, listOf(
                "colors" to R.string.standby2_colors, "types" to R.string.standby2_notif_types, "count" to R.string.standby2_count_only, "off" to R.string.off), "colors", section = R.string.standby2_cards),
            TweakOption.Toggle("dotMessages", R.string.standby2_dot_messages, on = true, section = R.string.standby2_dots),
            TweakOption.Toggle("dotMail", R.string.standby2_dot_mail, on = true, section = R.string.standby2_dots),
            TweakOption.Toggle("dotCalls", R.string.standby2_dot_calls, on = true, section = R.string.standby2_dots),
            TweakOption.Toggle("dotSocial", R.string.social, on = true, section = R.string.standby2_dots),
            TweakOption.Toggle("dotCalendar", R.string.standby2_preview_calendar, on = true, section = R.string.standby2_dots),
            TweakOption.Toggle("dotOther", R.string.standby2_dot_other, on = false, section = R.string.standby2_dots),
            TweakOption.Toggle("dotShapes", R.string.standby2_dot_shapes, on = false, section = R.string.standby2_dots),
            TweakOption.Choice("nightMode", R.string.standby2_night_mode, listOf(
                "schedule" to R.string.standby2_night_schedule, "room" to R.string.standby2_night_room, "never" to R.string.standby2_night_never), "schedule", section = R.string.standby2_night_mode),
            TweakOption.Own("nightStart", R.string.standby2_night_start, OwnKind.TIME, "22:00", section = R.string.standby2_night_mode),
            TweakOption.Own("nightEnd", R.string.standby2_night_end, OwnKind.TIME, "06:00", section = R.string.standby2_night_mode),
            TweakOption.Toggle("nightAlarm", R.string.standby2_night_alarm, on = false, section = R.string.standby2_night_mode),
            TweakOption.Choice("nightColor", R.string.standby2_night_color, listOf(
                "red" to R.string.standby2_color_red, "amber" to R.string.standby2_color_amber, "blue" to R.string.standby2_color_blue), "red", section = R.string.standby2_night_mode),
            TweakOption.Choice("nightBrightness", R.string.standby2_night_brightness, listOf(
                "0" to R.string.off, "20" to R.string.standby2_bright_20, "40" to R.string.standby2_bright_40,
                "60" to R.string.standby2_bright_60, "80" to R.string.standby2_bright_80, "100" to R.string.standby2_bright_100), "60", section = R.string.standby2_night_mode),
            TweakOption.Toggle("sunrise", R.string.standby2_sunrise, on = true, section = R.string.standby2_night_mode),
            // Starts as it always was: nobody's StandBy goes dim after an update without being asked.
            TweakOption.Choice("idle", R.string.standby2_idle_then, listOf(
                "bright" to R.string.standby2_idle_bright, "dim" to R.string.standby2_idle_dim, "dark" to R.string.standby2_idle_dark), "bright", section = R.string.standby2_idle),
            TweakOption.Choice("idleAfter", R.string.standby2_idle_after, listOf(
                "1" to R.string.standby2_idle_1, "5" to R.string.standby2_idle_5, "15" to R.string.standby2_tent_off_15, "30" to R.string.standby2_tent_off_30), "5", section = R.string.standby2_idle),
            TweakOption.Toggle("dimBattery", R.string.battery, on = true, section = R.string.standby2_idle),
            TweakOption.Toggle("dimAlarm", R.string.standby2_dim_alarm, on = true, section = R.string.standby2_idle),
            TweakOption.Toggle("dimMusic", R.string.standby2_dim_music, on = false, section = R.string.standby2_idle),
            TweakOption.Toggle("offCharger", R.string.standby2_off_charger, on = false, section = R.string.battery),
        ),
        DUET_ID to listOf(
            TweakOption.Choice("caseFit", R.string.case_fit_edge_clearance, listOf(
                "none" to R.string.case_fit_none, "compact" to R.string.case_fit_compact, "generous" to R.string.case_fit_generous), "none", section = R.string.case_fit_section),
            TweakOption.Toggle("tabletop", R.string.tabletop_controls, on = false, section = R.string.tabletop_controls),
        ),
    )

    fun of(tweakId: String): List<TweakOption> = table[tweakId].orEmpty()

    private fun option(tweakId: String, optionId: String) = of(tweakId).firstOrNull { it.id == optionId }

    /** What the option is now: the stored value if it is a real one, else its default. Unknown options read as "". */
    fun value(options: Map<String, Map<String, String>>, tweakId: String, optionId: String): String {
        val option = option(tweakId, optionId) ?: return ""
        val stored = options[tweakId]?.get(optionId) ?: return option.default
        return if (isValid(option, stored)) stored else option.default
    }

    fun on(options: Map<String, Map<String, String>>, tweakId: String, optionId: String) = value(options, tweakId, optionId) == ON

    /** [options] with one value changed. An unknown option or value changes nothing; the default is stored as nothing. */
    fun set(options: Map<String, Map<String, String>>, tweakId: String, optionId: String, value: String): Map<String, Map<String, String>> {
        // A posture's own clock is stored even when it matches the tweak's, so it outlasts a change there ([StandByProfiles]).
        if (isPostureValue(tweakId, optionId, value)) return options + (tweakId to options[tweakId].orEmpty() + (optionId to value))
        val option = option(tweakId, optionId) ?: return options
        if (!isValid(option, value)) return options
        val before = options[tweakId].orEmpty().let { if (tweakId == STANDBY2_ID) StandByProfiles.afterChangeInSettings(it, optionId) else it }
        val mine = before.let { if (value == option.default) it - optionId else it + (optionId to value) }
        return if (mine.isEmpty()) options - tweakId else options + (tweakId to mine)
    }

    /** [options] with each of [changes] made by [set]. */
    fun change(options: Map<String, Map<String, String>>, tweakId: String, changes: Map<String, String>): Map<String, Map<String, String>> =
        changes.entries.fold(options) { all, (id, value) -> set(all, tweakId, id, value) }

    /** [options] with everything for [tweakId] swapped for [values] (what a package restore puts back), kept to what this build knows. */
    fun replace(options: Map<String, Map<String, String>>, tweakId: String, values: Map<String, String>): Map<String, Map<String, String>> =
        cleaned(options - tweakId + (tweakId to values))

    /**
     * A tweak's saved settings after a package went from setting [was] to setting [now], by the rule an update follows for
     * everything else: what the person chose stays. [before] is what was saved when the package went on.
     *
     * - A first install ([updating] false) sets what the package names.
     * - A value both versions name the same is left alone.
     * - A changed or newly named one is taken only while the setting is still what the old version, or Folio, had it at.
     * - One the new version no longer names goes back to what it was before the package.
     *
     * A setting or value this Folio doesn't have is skipped. Unlike [set], a new clock here leaves each posture's own clock alone.
     */
    fun afterPackage(saved: Map<String, String>, tweakId: String, was: Map<String, String>, now: Map<String, String>, before: Map<String, String>,
        updating: Boolean): Map<String, String> {
        fun known(id: String, value: String) = option(tweakId, id)?.let { isValid(it, value) } ?: isPostureValue(tweakId, id, value)
        fun default(id: String) = option(tweakId, id)?.default
        val out = saved.toMutableMap()
        for (id in was.keys + now.keys) {
            val from = was[id]?.takeIf { known(id, it) }
            val untouched = before[id] ?: default(id)
            val to = if (id in now) now[id]?.takeIf { known(id, it) } ?: continue else untouched
            if (updating && (from == to || (saved[id] ?: default(id)) != (from ?: untouched))) continue
            if (to == null || to == default(id)) out -= id else out[id] = to
        }
        return out
    }

    /** Only what this build knows: a save from a newer Folio may name an option or a value that is not here. */
    fun cleaned(options: Map<String, Map<String, String>>): Map<String, Map<String, String>> =
        options.mapValues { (tweak, values) -> values.filter { (id, value) -> option(tweak, id)?.let { isValid(it, value) } ?: isPostureValue(tweak, id, value) } }
            .filterValues { it.isNotEmpty() }

    private fun isPostureValue(tweakId: String, id: String, value: String) =
        tweakId == STANDBY2_ID && StandByProfiles.isPostureOption(id) && StandByProfiles.isValid(id, value)

    private fun isValid(option: TweakOption, value: String) = when (option) {
        is TweakOption.Toggle -> value == ON || value == OFF
        is TweakOption.Order -> value.split(",").let { it.size == option.parts.size && it.toSet() == option.parts.mapTo(mutableSetOf()) { part -> part.first } }
        is TweakOption.Own -> option.kind.accepts(value)
        is TweakOption.Apps -> value.isEmpty() || value.split(",").let { it.size <= MAX_APPS && it.all(PACKAGE_NAME::matches) }
        is TweakOption.Choice -> option.choices.any { it.first == value } || (option.anyColor && value.startsWith("#") && parseHex(value) != null)
    }

    private const val MAX_APPS = 100
    private val PACKAGE_NAME = Regex("[A-Za-z]\\w*(\\.\\w+)+")

    /** The apps picked in a [TweakOption.Apps], as package names. */
    fun apps(options: Map<String, Map<String, String>>, tweakId: String, optionId: String): Set<String> =
        value(options, tweakId, optionId).split(",").filterTo(linkedSetOf()) { it.isNotEmpty() }

    /** The colors of an [OwnKind.APP_COLORS], by package name. One that is not a package and a color is left out, and so are any past [MAX_APPS]. */
    fun appColors(value: String): Map<String, Int> = value.split(",").mapNotNull { one ->
        val (app, hex) = one.split("=").takeIf { it.size == 2 } ?: return@mapNotNull null
        if (!PACKAGE_NAME.matches(app) || !hex.startsWith("#")) null else parseHex(hex)?.let { app to it }
    }.take(MAX_APPS).toMap()

    /** [colors] as [set] takes them: the newest [MAX_APPS]. */
    fun appColorsValue(colors: Map<String, Int>): String = colors.entries.toList().takeLast(MAX_APPS).joinToString(",") { (app, color) -> "$app=${hexOf(color)}" }

    /** [apps] as [set] takes them, the first [MAX_APPS] of them. */
    fun appsValue(apps: Collection<String>): String = apps.distinct().take(MAX_APPS).joinToString(",")

    /** Harborline's swell at the peak: 1.0 plus this, at the icon under the finger. */
    fun magnifyAmount(options: Map<String, Map<String, String>>): Float = when (val amount = value(options, "dockMagnify", "amount")) {
        "subtle" -> .2f
        "standard" -> .4f
        "strong" -> .6f
        else -> amount.toFloat() - 1f
    }

    /** How many apps on each side of the one under the finger grow with it. */
    fun magnifyReach(options: Map<String, Map<String, String>>): Float = value(options, "dockMagnify", "reach").toFloat()
}
