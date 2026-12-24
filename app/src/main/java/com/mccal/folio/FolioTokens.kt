package com.mccal.folio

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp

/**
 * Folio's shared colors: Apple's dark-appearance system colors, named once so screens, themes and Market packages all
 * point at the same values. Use these instead of writing hex colors in a screen.
 */
internal object FolioColors {
    /** The frosted glass behind panels over another app (see FrostedBackdrop): its dark base, and the three patches' colors when the wallpaper gives none. */
    val FrostBase = Color(0xFF16171A)
    val FrostPatchA = Color(0xFF3A4A5E)
    val FrostPatchB = Color(0xFF4A3A5E)
    val FrostPatchC = Color(0xFF3A5E52)
    /**
     * The palette as ARGB numbers, for the places that hold a color as a value rather than a `Color`: a tweak's
     * tint, a Focus mode, a saved layout's icon tint. One source of truth, so a number and a color can't drift.
     */
    object Value {
        const val Blue = 0xFF0A84FFL
        const val BlueDeep = 0xFF0A6FD6L
        const val BlueOnDark = 0xFF6CB4FFL
        const val Red = 0xFFFF453AL
        const val RedLight = 0xFFFF3B30L
        const val RedOnDark = 0xFFFF8A80L
        const val StandByNight = 0xFFB3261EL
        const val StandByNightText = 0xFFFF453AL
        const val StandByNightSoft = 0xFFE63B30L
        const val StandByNightCard = 0xFF1A0605L
        const val RedSoft = 0xFFFF6961L
        const val Green = 0xFF30D158L
        const val GreenLight = 0xFF34C759L
        const val Orange = 0xFFFF9F0AL
        const val Yellow = 0xFFFFD60AL
        const val Indigo = 0xFF5E5CE6L
        const val Purple = 0xFFBF5AF2L
        const val Pink = 0xFFFF375FL
        const val Cyan = 0xFF64D2FFL
        const val CyanLight = 0xFF32ADE6L
        const val Teal = 0xFF30B0C7L
        const val Gray = 0xFF8E8E93L
        const val Warning = 0xFFFFB340L
        /** The Home tint swatches after Warning and RedSoft. */
        const val TintPink = 0xFFFF7EB6L
        const val TintPurple = 0xFFBF8CFFL
        const val TintBlue = 0xFF64B5FFL
        const val TintTeal = 0xFF5EE0C4L
        const val TintGreen = 0xFF9BE15DL
        const val TintGray = 0xFFE8E8E8L
        const val SecondaryBackground = 0xFF1C1C1EL
        /** Black and white as numbers. Black is also the alpha bits of any opaque color, and White keeps a color's 32 bits when it is held in a Long. */
        const val Black = 0xFF000000L
        const val White = 0xFFFFFFFFL
        const val SheetSurface = 0xFF2C2C2EL
        const val MenuSurface = 0xFF3A3A3CL
        const val LightBackground = 0xFFF2F2F7L
    }

    val Blue = Color(Value.Blue)
    /**
     * Blue deep enough for white text to clear 4.5:1 (4.93): filled buttons. iOS puts white on [Blue] itself, which
     * measures 3.65 and fails WCAG AA for text this size, so Folio's filled buttons sit a shade deeper (A11Y-9).
     */
    val BlueDeep = Color(Value.BlueDeep)
    /** Blue for text and links on a dark surface, where [Blue] is too dark to read (6.19:1 on a sheet). */
    val BlueOnDark = Color(Value.BlueOnDark)
    val Red = Color(Value.Red)
    /** The light-appearance red (destructive text on light surfaces, badges). */
    val RedLight = Color(Value.RedLight)
    /** Destructive text on dark menus and sheets: [Red] measures 3.33 on a menu's grey, this one 4.97 (A11Y-9). */
    val RedOnDark = Color(Value.RedOnDark)
    /** StandBy at night, the big clock: a dim red, 3.2:1 on black, enough for text that large (WCAG 1.4.3). */
    val StandByNight = Color(Value.StandByNight)
    /** StandBy's smaller night text: 6.2:1 on black and 5.7:1 on [StandByNightCard], over the 4.5:1 small text needs. */
    val StandByNightText = Color(Value.StandByNightText)
    /** StandBy's secondary night text (dates, artists, times): 5.0:1 on black and 4.7:1 on [StandByNightCard]. */
    val StandByNightSoft = Color(Value.StandByNightSoft)
    /** StandBy's cards at night (Up Next, Now Playing). */
    val StandByNightCard = Color(Value.StandByNightCard)
    val StandByBg = Color(0xFF0C0C0E)
    /** The metal edge of the phone drawn in settings ([PhoneView]). */
    val PhoneEdge = Color(0xFFB9BAC0)
    val StandByCardDark = Color(0xFF1E1E22)
    val StandByNeonBlue = Color(0xFF00E5FF)
    val StandByNeonCyan = Color(0xFFE0F7FA)
    val StandByNeonBg = Color(0xFF0D1117)
    val StandBySolarSun = Color(0xFFFFB74D)
    val StandBySolarArc = Color(0xFFFF6F00)
    val StandBySolarGlow = Color(0xFF8B2500)
    val StandBySolarNight = Color(0xFF90CAF9)
    val StandBySolarYellow = Color(0xFFFFD54F)
    val StandByNixieGlow = Color(0xFFFF6D00)
    val StandByNixieFilament = Color(0xFFFFE082)
    val StandByNixieGlass = Color(0xFF0F0B08)
    val StandByWeatherSun = Color(0xFFFFB300)
    val StandByWhite = Color(0xFFF5F5F7)
    val StandByAmber = Color(0xFFFF9F0A)
    val StandByBlue = Color(0xFF64D2FF)
    val StandByCoral = Color(0xFFFF6B5E)
    val StandByMint = Color(0xFF30D158)
    val StandByPurple = Color(0xFFBF5AF2)
    val StandByCrimson = Color(0xFF8B0000)
    val StandBySunrise = Color(0xFFFFB03A)
    /** A softer red, for a state that is wrong rather than destructive: a source that failed, a paused profile. */
    val RedSoft = Color(Value.RedSoft)
    val Green = Color(Value.Green)
    /** The light-appearance green (iOS systemGreen): switch tracks and confirmations on light surfaces. */
    val GreenLight = Color(Value.GreenLight)
    val Orange = Color(Value.Orange)
    val Yellow = Color(Value.Yellow)
    val Indigo = Color(Value.Indigo)
    val Purple = Color(Value.Purple)
    val Pink = Color(Value.Pink)
    val Cyan = Color(Value.Cyan)
    /** The light-appearance cyan (iOS systemCyan). */
    val CyanLight = Color(Value.CyanLight)
    /** iOS systemTeal. Folio's accent teal is its own color ([FolioAccents.Teal]); this is the system one. */
    val Teal = Color(Value.Teal)
    val Gray = Color(Value.Gray)
    /**
     * Amber for something that needs attention but isn't destructive: a package Safe Mode turned off, an unsigned
     * file, a setting that is about to change. Status colors never follow the accent (see [LocalAccent]).
     */
    val Warning = Color(Value.Warning)
    /** Grouped background and cards in dark appearance. */
    val SecondaryBackground = Color(Value.SecondaryBackground)
    /** The grey a sheet, an alert and a grouped card sit on. */
    val SheetSurface = Color(Value.SheetSurface)
    /** The grey a pop-up menu sits on, a step lighter than a sheet. */
    val MenuSurface = Color(Value.MenuSurface)
    /** iOS's grouped background in light appearance, for the few Folio surfaces that follow the system theme. */
    val LightBackground = Color(Value.LightBackground)
    /** The darkest container in the sheet scheme, under [SecondaryBackground]. */
    val SurfaceLowest = Color(0xFF141416)
    /** The container glass cards are built on ([FolioGlass.card]), and the sheet scheme's `surfaceContainer`. */
    val SurfaceCard = Color(0xFF242428)
    /** Caption and helper text in the sheet scheme (Material's `onSurfaceVariant`). */
    val LabelVariant = Color(0xFFA4A4A8)
    /** The sheet scheme's strong outline. */
    val Outline = Color(0xFF545458)
    /** Hairline dividers in the sheet scheme. */
    val OutlineVariant = Color(0xFF38383A)
    /**
     * A switch's track when off. It is close to the sheet it sits on (1.3:1), so the thumb's position, not the track,
     * carries the state.
     */
    val TrackOff = Color(0xFF39393D)
    /** The sliding thumb of a segmented control; white text on it is 5.9:1. */
    val SegmentThumb = Color(0xFF636366)
    /** What floating menus and action sheets are drawn on, at 80 to 97% depending on the blur behind. */
    val PopoverSurface = Color(0xFF2A2A2E)
    /** The outline and handle of a widget that can't be dropped where it is: softer than [Red], which is for destructive actions. */
    val InvalidDrop = Color(0xFFFF6B6B)
    /** The bezel drawn around a phone in the Customization previews. */
    val PreviewBezel = Color(0xFF0B0B0C)
    /** Supporting text on [SecondaryBackground]-style cards in dark appearance (iOS secondaryLabel). */
    val SecondaryLabelOnDark = Color(0xFFA4A4AA)
    /** Supporting text on [LightBackground]-style cards in light appearance (iOS secondaryLabel). */
    val SecondaryLabelOnLight = Color(0xFF6C6C70)
    /** Supporting text on dark glass and sheets. */
    val SecondaryLabel = Color.White.copy(alpha = .62f)
    /** Hint text in an empty field: white at .55 is 4.67:1 or better on the sheet, menu and popover surfaces (WCAG 1.4.3). */
    val PlaceholderLabel = Color.White.copy(alpha = .55f)
}

/**
 * The color Folio uses for the thing you can act on: buttons, switches, selection, links. Two roles, because one
 * color can't do both jobs on a dark surface: [fill] sits behind white text, [ink] is the accent as text.
 */
internal data class FolioAccent(val fill: Color, val ink: Color)

/** What Settings offers under Accent. Folio's own teal is the default; Apple's blue is there for whoever wants it. */
enum class AccentChoice(val id: String) { FOLIO_TEAL("teal"), APPLE_BLUE("blue") }

internal object FolioAccents {
    /** Folio's app icon, which ships in teal (#173D43 to #2E5E66), and the soft icon's mint for text. */
    val Teal = FolioAccent(fill = Color(0xFF2A6A70), ink = Color(0xFF6DB7B4))
    /** iOS's blue, deep enough for white text to pass AA. */
    val Blue = FolioAccent(fill = FolioColors.BlueDeep, ink = FolioColors.BlueOnDark)
    fun of(choice: AccentChoice) = when (choice) {
        AccentChoice.FOLIO_TEAL -> Teal
        AccentChoice.APPLE_BLUE -> Blue
    }
}

/** The accent in force, from Settings › Wallpaper & Appearance › Accent. */
internal val LocalAccent = androidx.compose.runtime.staticCompositionLocalOf { FolioAccents.Teal }

/**
 * Folio's spacing scale, in dp. These are the gaps Folio already uses; a size off the scale needs a reason in a
 * comment beside it. See docs/standards/design.md (DES-6).
 */
internal object FolioSpace {
    const val HAIR = 2
    const val TINY = 4
    const val SNUG = 6
    const val SMALL = 8
    /** A list row's vertical inset, and the gap either side of a chevron. */
    const val COMPACT = 10
    const val MEDIUM = 12
    /** A sidebar or library row's horizontal inset: 16 crowds a 44 dp icon beside it. */
    const val COMFY = 14
    const val LARGE = 16
    const val XL = 20
    const val XXL = 24
    const val HUGE = 32
}

/** Folio's corner radii, in dp. Inner corners are concentric: outer radius minus the padding between them (DES-8). */
internal object FolioRadius {
    /** Small controls: chips, search fields, inline buttons. */
    const val CONTROL = 10
    /** Menus, alerts, form sheets and cards. */
    const val CARD = 14
    /** Groups inside a sheet. */
    const val GROUP = 16
    /** Grouped settings cards. */
    const val GROUPED_CARD = 20
    /** Panels and large surfaces. */
    const val PANEL = 24
    /** The top corners of a bottom sheet. */
    const val SHEET_TOP = 28
    /** List rows, search fields and small cards that sit on a sheet. */
    const val ROW = 12
    /** Floating menus and action sheets. */
    const val FLOATING = 18
    /** Notification cards and the stack behind them. */
    const val NOTIFICATION = 22
    /** The dock and the side rail: a capsule. */
    const val RAIL = 30
    /** A segmented control's track. */
    const val SEGMENT = 9
    /** A segmented control's thumb: the track's radius minus its 2 dp inset, so the corners stay concentric (DES-8). */
    const val SEGMENT_THUMB = 7
}

/**
 * Folio's type scale, in sp, following iOS's text styles. Home app labels come from [LabelSize] instead, because they
 * follow the user's icon size.
 */
internal object FolioType {
    const val TITLE = 28
    const val BODY = 17
    const val SUBHEAD = 15
    const val FOOTNOTE = 13
    /** Dense rows, chip labels (SemiBold when selected) and secondary controls. */
    const val COMPACT = 14
    /** iOS Callout: list values and supporting lines a step above [SUBHEAD]. */
    const val CALLOUT = 16
    /** iOS Title 3: sheet and card headings. */
    const val TITLE3 = 20
    /** iOS Caption 2: timestamps and the smallest supporting text. Home app labels use [LabelSize] instead. */
    const val CAPTION = 11
    /** Uppercase group labels, SemiBold with .4sp tracking. */
    const val GROUP_LABEL = 12
    /** The big title at the top of a Settings page, and its line height (a two-line title keeps air between its lines). */
    const val LARGE_TITLE = 32
    const val LARGE_TITLE_LINE = 38
    /** The one big figure on a small Home card (the Date card's day, the Weather card's temperature), and its line height. */
    const val CARD_FIGURE = 44
    const val CARD_FIGURE_LINE = 46
}

/** The largest system font scale glanceable chrome follows (A11Y-13): Home's app labels, and the text on a built-in widget card. */
internal const val GLANCE_MAX_FONT_SCALE = 1.3f

/**
 * What to multiply an sp size by so the system's [fontScale] stops growing it at [GLANCE_MAX_FONT_SCALE]: 1 up to that scale,
 * less beyond it. Text that cannot grow with its box (an icon's one-line label, a card of fixed size) would otherwise be cut off at 200%.
 */
internal fun glanceFontFactor(fontScale: Float): Float = if (fontScale <= GLANCE_MAX_FONT_SCALE) 1f else GLANCE_MAX_FONT_SCALE / fontScale

/**
 * The smallest a finger's target may be, in dp (A11Y-1). What a control *draws* can be smaller: put the drawn thing
 * inside a box this size rather than growing the thing itself, so a 32 dp circle still takes a 48 dp tap.
 */
internal object FolioTouch {
    const val MIN = 48
}

/** How far glanceable chrome text (tab labels) follows the font size: up to 1.3 times (A11Y-13). */
internal const val CHROME_TEXT_CAP = 1.3f

/** The most a page headline grows with the font size: 200%, the largest Android's Settings offers (A11Y-12). */
internal const val HEADLINE_TEXT_CAP = 2f

/**
 * The size in sp to give chrome text so that, drawn at [fontScale], it is no larger than [size] x [cap]. Only for a short
 * label that cannot wrap, like a tab's; body text keeps the full scale (A11Y-12). A font scale that is not a positive
 * number leaves the size alone.
 */
internal fun cappedTextSize(size: Float, fontScale: Float, cap: Float = CHROME_TEXT_CAP): Float =
    if (!(fontScale > cap)) size else size * cap / fontScale

@androidx.compose.runtime.Composable
internal fun cappedSp(size: Int, cap: Float = CHROME_TEXT_CAP): androidx.compose.ui.unit.TextUnit =
    cappedTextSize(size.toFloat(), androidx.compose.ui.platform.LocalDensity.current.fontScale, cap).sp

/** Row heights, in dp: iOS's list metrics, and never below the 48dp touch target (A11Y-1). */
internal object FolioRow {
    const val ACTION = 48
    const val NAV = 52
}

/**
 * Folio's shared springs as (damping, stiffness) pairs. Always run them through [MotionSpeed.spring] so they follow
 * Settings › Gestures › Animation Speed; Reduce Motion is handled by the callers.
 */
internal object FolioMotion {
    /** How long the Gauge takes to sweep to a new battery level: long enough to read as movement, short enough to ignore. */
    const val GAUGE_MS = 650

    /** Sheets and panels settling into place. */
    val Settle = .86f to 420f
    /** Quick responses to a touch (buttons, toggles, closing). */
    val Quick = .8f to 700f
    /** A level moving to a new reading (the battery ring): no bounce, unhurried, and it retargets smoothly when readings arrive close together. */
    val Glide = 1f to 170f
    /** Firm, no-bounce snaps (dismissals). */
    val Firm = 1f to 700f
    /** A panel, island or overlay appearing or resizing: a little overshoot, unhurried. */
    val Appear = .78f to 400f
    /** The Dynamic Island swelling out of the camera and shrinking back into it, like a drop: soft and slow. Changes in between use [Appear]. */
    val Emerge = .86f to 130f
    /** Small controls answering a finger (switch thumbs, segments, a pressed card, a released pull): quick and a touch bouncy. */
    val Control = .75f to 1500f
    /** A value following another with no overshoot (gauges, progress). */
    val Snap = 1f to 1500f

    // The 0.6.9 motion pass (docs/research-motion-0-6-9.md). Damping never goes below 0.7: that is about 4.6% overshoot,
    // the most a settle that starts with the finger's speed should have, and Apple calls more than that exaggerated.
    /** Full pages and panels sliding in from an edge: soft, no visible overshoot, about 0.32 s. */
    val Sheet = .9f to 380f
    /** Menus opening from the pressed object: a hint of life, about 0.25 s. Close them on [Firm]. */
    val Menu = .78f to 650f
    /** A settle that starts with the finger's speed (a flick, a drop): visibly passes the line and eases back. Never for a tap. */
    val Bounce = .7f to 480f

    /**
     * True while the 0.6.9 motion pass is on for this phone. It follows [FeatureGate.MOTION_V2] when the app starts, and
     * on a beta or Folio Dev build a switch in Settings › Advanced can override it, to compare the old motion with the
     * new. It is Compose state, so a screen that reads it redraws the moment the switch is flipped.
     */
    private val v2State = androidx.compose.runtime.mutableStateOf(false)
    val v2: Boolean get() = v2State.value

    /** What the switch says, if it was ever used: on, off, or null for "follow the gate". */
    fun resolve(override: Boolean?, gateOpen: Boolean) = override ?: gateOpen

    /**
     * The saved switch counts only while the pass is still on trial. Once the gate is open for everyone the switch is gone from Settings,
     * so a "off" saved during a beta would leave that tester on the old motion with no way back; it is ignored then.
     */
    fun overrideInEffect(saved: Boolean?, gateOpenForEveryone: Boolean): Boolean? = saved.takeUnless { gateOpenForEveryone }

    private const val PREFS = "folio_motion"
    private const val OVERRIDE = "motionPassOverride"

    /** Sets [v2] from the gate and the saved switch; called once when the app starts. */
    fun initialize(context: android.content.Context) {
        val saved = context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
        val override = if (saved.contains(OVERRIDE)) saved.getBoolean(OVERRIDE, false) else null
        use(resolve(overrideInEffect(override, FeatureGate.MOTION_V2.open), FeatureGate.MOTION_V2.isOpen(context)))
    }

    /** The switch in Settings › Advanced. Takes effect at once for what is on screen and for everything opened after. */
    fun setEnabled(context: android.content.Context, on: Boolean) {
        context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE).edit().putBoolean(OVERRIDE, on).apply()
        use(on)
    }

    /** Turns the pass on or off in memory only. The switch and the tests both go through here. */
    internal fun use(on: Boolean) { v2State.value = on }

    /** Whether the switch is shown: only while the pass is still on trial, on a beta or Folio Dev build. */
    fun switchVisible(context: android.content.Context) = !FeatureGate.MOTION_V2.open && FeatureGate.MOTION_V2.isOpen(context)

    /** The new spring when the motion pass is on, and the numbers the caller used before it when it is not. */
    fun pick(old: Pair<Float, Float>, new: Pair<Float, Float>) = if (v2) new else old
    fun <T> spring(pair: Pair<Float, Float>, visibilityThreshold: T? = null) = MotionSpeed.spring(pair.first, pair.second, visibilityThreshold)

    /** Reduce Motion's stand-in for anything that would slide or grow in: a fade where it lands, this long. */
    const val FADE_MS = 150

    /**
     * How many times a name too long for its place slides by before it rests at its start. Forever, an island notice or a paused song's
     * title kept Home redrawing 60 times a second for as long as it showed, and a loop is against Folio's motion rules.
     */
    const val MARQUEE_PASSES = 2

    /** The shared fade: in 180 ms, out 120 ms. The outgoing side is shorter so two fades crossing never leave both half shown for long. */
    const val FADE_IN_MS = 180
    const val FADE_OUT_MS = 120

    /**
     * A fade's length with Animation Speed applied the way [MotionSpeed.spring] does, except that it only ever gets longer: Snappy keeps
     * the standard length rather than shortening a fade (WCAG 2.3.1), and Relaxed stretches it.
     */
    fun fadeMs(ms: Int, speed: MotionSpeed = MotionSpeed.current): Int = (ms / minOf(speed.factor, 1f)).toInt()

    /** One fade of [ms] (the shared in length by default) that snaps under Reduce Motion. Every plain fade in Folio goes through here. */
    fun fade(reduce: Boolean, ms: Int = FADE_IN_MS, speed: MotionSpeed = MotionSpeed.current): androidx.compose.animation.core.FiniteAnimationSpec<Float> =
        if (reduce) androidx.compose.animation.core.snap() else androidx.compose.animation.core.tween(fadeMs(ms, speed))
    fun fadeInSpec(reduce: Boolean) = fade(reduce, FADE_IN_MS)
    fun fadeOutSpec(reduce: Boolean) = fade(reduce, FADE_OUT_MS)

    // Advanced island › Animation speed (docs/mockups/lab/island-adjust.html, 2d). Multipliers on the island's own springs and
    // fades, on top of Settings › Gestures › Animation Speed. Reduce Motion still wins; nothing loops at any step.
    /** Slower: the island's morph and fades take about two thirds longer. */
    const val ISLAND_SLOWER = .6f
    /** Standard: exactly the island's motion before the option existed. */
    const val ISLAND_STANDARD = 1f
    /** Faster: half again as quick. */
    const val ISLAND_FASTER = 1.5f
    /** The most the island's step times Animation Speed may reach, so a change is never so quick it reads as a flicker (WCAG 2.3.1). */
    const val ISLAND_FASTEST = 2.2f
    /** When the island goes away it shrinks for this long, in ms, before it starts to fade. */
    const val ISLAND_EXIT_HOLD_MS = 220
    /** How long the shrinking island then takes to fade into the camera, in ms. */
    const val ISLAND_EXIT_FADE_MS = 380
    /** The shortest an island fade may be made, in ms. */
    const val ISLAND_MIN_FADE_MS = 60

    /** A (damping, stiffness) pair with its stiffness scaled by [multiplier]; 1 gives the pair back unchanged. */
    fun scaled(pair: Pair<Float, Float>, multiplier: Float) = if (multiplier == 1f) pair else pair.first to pair.second * multiplier

    /**
     * Reduce Motion keeps motion that shows a state (a switch thumb, a segment) but takes out the overshoot: the same
     * stiffness at damping 1. Under Android's Remove animations Compose ends it at once anyway.
     */
    fun calm(pair: Pair<Float, Float>, reduce: Boolean) = if (reduce) 1f to pair.second else pair
}

/**
 * The Dynamic Island's own look options (Settings › Dynamic Island › Advanced island). Every default is what the island
 * did before the options existed, so nothing changes for anyone who never opens the page.
 */
internal object FolioIsland {
    /** The island's colors as ARGB numbers: Black is the default, and the only one drawn while the island wraps a real camera hole. */
    const val Black = 0xFF000000L
    const val Graphite = 0xFF1C1C1EL
    const val Navy = 0xFF1D2B53L
    const val Plum = 0xFF3A1D2EL
    const val White = 0xFFFFFFFFL

    /** Text on the island must reach this contrast against the island (WCAG 1.4.3), measured for the secondary text strength below. */
    const val TEXT_MIN_CONTRAST = 4.5
    /** How strong the island's secondary text is (subtitles, labels): the dimmest text the contrast rule is measured at. */
    const val SECONDARY_TEXT_ALPHA = .6f
    /** One step of lightness, 0 to 1, when a custom color is moved until its text is readable. */
    const val NUDGE_STEP = .01f

    /** Corner radius steps as a share of the fully round pill (half its height). Round is exactly today's pill. */
    const val CORNERS_ROUND = 1f
    const val CORNERS_SOFT = .72f
    const val CORNERS_SQUARER = .5f
    /** The expanded card's corner radius per step, in dp. Round is today's 34. */
    const val CARD_ROUND = 34f
    const val CARD_SOFT = 26f
    const val CARD_SQUARER = 18f

    /** How far a swipe up on the island must travel to count, in dp (the same as putting a card away). */
    const val SWIPE_UP_DP = 24
}

/**
 * The colors of the Crackgate joke (a pretend hinge fault, drawn over other apps). Cyan, white and green only; there is no red here on
 * purpose, as red flashes are a seizure risk. Copied from the Mockup Lab scene crackgate-joke.html.
 */
internal object CrackgateColors {
    /** Top of the bright bar, a pale blue. */
    val BarTop = Color(0xFF9FC8FF)
    /** The bright core of the bar, white. */
    val BarCore = Color.White
    /** The lower middle of the bar, white with a hint of cyan. */
    val BarMiddle = Color(0xFFF1FCFF)
    /** Bottom edge of the bar, light cyan. */
    val BarBottom = Color(0xFFB4ECFF)
    /** The soft blue glow around the bar. */
    val BarGlow = Color(80, 170, 255)
    /** The thin green line fault. */
    val GreenLine = Color(0xFF6DFFA0)
    /** The soft green glow around the green line. */
    val GreenGlow = Color(60, 255, 140)
    /** The hinge hairline above the bright point. */
    val HairUpper = Color.White
    /** The hinge hairline below the bright point, pale mint. */
    val HairLower = Color(0xFFE4FFF3)
    /** The faint glow around the lower hairline. */
    val HairLowerGlow = Color(150, 255, 220)
}
