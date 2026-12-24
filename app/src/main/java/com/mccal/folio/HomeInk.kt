package com.mccal.folio

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.os.Handler
import android.os.Looper
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * iOS-style legibility for things drawn straight on the wallpaper (labels, status, page dots, cards' text):
 * dark ink over light wallpapers, white ink over dark ones.
 */
@Immutable
internal data class HomeInk(val dark: Boolean, /** Chosen from the wallpaper (Automatic) rather than set by hand. */ val automatic: Boolean = false,
    /**
     * How far the colors are from white ink (0) to dark ink (1). It matches [dark] except during the gentle fade when the ink
     * changes ([rememberHomeInk]); [dark] itself switches at the start of the fade, for what can only be one or the other.
     */
    val blend: Float = if (dark) 1f else 0f,
    /**
     * A stronger halo behind this ink's labels, 0 for none: the shade a label's patch of the picture needs ([labelHalo]), from
     * [CLOCK_SHADE_MIN] up to [LABEL_SHADE_MAX]. Only labels read it.
     */
    val halo: Float = 0f,
    /** Accessibility > Stronger label contrast: labels get a soft pill behind them and Medium weight. */
    val strongLabels: Boolean = false) {
    val primary get() = lerp(Color.White, FolioColors.SecondaryBackground, blend)
    val secondary get() = primary.copy(alpha = .75f + (.65f - .75f) * blend)
    /** Decoration only (page dots, ticks, dividers): at .4 and .3 it can never reach 4.5:1, so words use [secondary]. */
    val faint get() = primary.copy(alpha = .4f + (.3f - .4f) * blend)
    /** Soft shadow for labels: dark under white text, light under dark text, stronger and wider when [halo] asks for it. */
    val labelShadow get() = labelHaloStrength(halo).let { t ->
        Shadow(lerp(Color.Black.copy(alpha = .55f + (LABEL_HALO_ALPHA_MAX - .55f) * t), Color.White.copy(alpha = .45f + (LABEL_HALO_ALPHA_MAX - .45f) * t), blend),
            Offset(0f, 1f), 3f + (LABEL_HALO_BLUR_MAX - 3f) * t)
    }
    /** The soft pill behind a label with Stronger label contrast: dark behind white text, light behind dark text. */
    val labelPill get() = lerp(Color.Black.copy(alpha = LABEL_PILL_ALPHA), Color.White.copy(alpha = LABEL_PILL_ALPHA), blend)
}

internal val LocalHomeInk = staticCompositionLocalOf { HomeInk(dark = false) }

/**
 * "AUTO", "LIGHT" (white text) or "DARK" (dark text). [measuredDark] is what Smart clock ink found behind Home's text
 * ([nextMeasuredHomeInk]), null when it is off or has measured nothing yet: it decides Automatic only, never Light or Dark.
 */
internal fun homeInkFor(setting: String, wallpaperPrefersDarkText: Boolean, measuredDark: Boolean? = null) = HomeInk(when (setting) {
    "DARK" -> true
    "LIGHT" -> false
    else -> measuredDark ?: wallpaperPrefersDarkText
}, automatic = setting != "DARK" && setting != "LIGHT")

/**
 * Home's ink from Smart clock ink's measurement must never flip back and forth (WCAG 2.3.1). The brightness behind Home's
 * text (relative luminance, 0 to 1) has to reach [HOME_INK_GO_DARK] to bring dark ink and fall to [HOME_INK_GO_LIGHT] to bring
 * white ink back; anything between keeps the ink there is. White and dark ink (about 0.012) hold the same contrast at about 0.2.
 * The band is kept narrow so the ink that is kept is never badly unreadable: anywhere in it the kept ink still holds about
 * 3.2:1 (white at 0.27, dark at 0.15).
 *
 * One picture is never trusted alone: one taken while an app is still closing shows the app, not the wallpaper. A reading that
 * wants the other ink only marks it [MeasuredHomeInk.pendingAt]; the ink changes when a later reading, at least
 * [HOME_INK_CONFIRM_GAP_MS] after it with none disagreeing between, wants the same. A reading that does not want the change clears
 * it. After a change the ink also holds for [HOME_INK_HOLD_MS], whatever is measured.
 */
internal const val HOME_INK_GO_DARK = .27f
internal const val HOME_INK_GO_LIGHT = .15f
internal const val HOME_INK_HOLD_MS = 10_000L
/** The least time between the reading that wants a change and the one that confirms it. */
internal const val HOME_INK_CONFIRM_GAP_MS = 2_000L
/** When a reading wants a change, Home asks for one more picture this long after it, to confirm it. */
internal const val HOME_INK_CONFIRM_DELAY_MS = 2_500L
/** Home asks for a picture this long after it comes to the front or the wallpaper changes, once a closing app has gone. */
internal const val HOME_INK_SETTLE_MS = 700L
/** How long the fade between inks takes (a snap under Reduce Motion), in [HOME_INK_FADE_STEPS] even steps. */
internal const val HOME_INK_FADE_MS = 600
internal const val HOME_INK_FADE_STEPS = 8

/**
 * The ink the measurement chose, when it last changed it (null: not changed yet), and when a reading that wants the other ink
 * was taken, waiting for a second one to confirm it (null: none waiting).
 */
internal data class MeasuredHomeInk(val dark: Boolean, val changedAt: Long? = null, val pendingAt: Long? = null)

/**
 * The next state from a new [luminance] measured at [now]. [current] is null before the first measurement, while Home shows
 * [fallbackDark] (the answer without the service); the first change needs confirming like any other.
 */
internal fun nextMeasuredHomeInk(current: MeasuredHomeInk?, fallbackDark: Boolean, luminance: Float, now: Long): MeasuredHomeInk {
    val base = current ?: MeasuredHomeInk(fallbackDark)
    val wanted = when {
        luminance >= HOME_INK_GO_DARK -> true
        luminance <= HOME_INK_GO_LIGHT -> false
        else -> base.dark
    }
    if (wanted == base.dark) return base.copy(pendingAt = null)
    val pending = base.pendingAt ?: return base.copy(pendingAt = now)
    val held = base.changedAt?.let { now - it < HOME_INK_HOLD_MS } ?: false
    if (now - pending < HOME_INK_CONFIRM_GAP_MS || held) return base
    return MeasuredHomeInk(wanted, changedAt = now)
}

/** [blend] in [HOME_INK_FADE_STEPS] even steps, so a fade recomposes Home a few times rather than every frame. */
internal fun steppedBlend(blend: Float): Float =
    kotlin.math.round(blend.coerceIn(0f, 1f) * HOME_INK_FADE_STEPS) / HOME_INK_FADE_STEPS

/**
 * Home's ink for [setting] over [tone]. With Text color on Automatic, Android's own wallpaper behind Home and Smart clock
 * ink on, it follows what is really behind Home's text ([SmartClockInk.sampleHome]) on the clock's terms: only while Folio's
 * Home is in front with nothing of Folio's over it, never in Safe Mode, from pictures taken at most once every two seconds.
 * Home asks for a picture itself only [HOME_INK_SETTLE_MS] after it comes to the front, the wallpaper's tone changes or following
 * starts, plus the one picture [HOME_INK_CONFIRM_DELAY_MS] after a reading that wants a change; the Big Clock's own pictures feed
 * it too. Otherwise it is exactly [homeInkFor] from the wallpaper's tone, as before. A change of ink fades gently in steps.
 */
@Composable
internal fun rememberHomeInk(setting: String, tone: WallpaperTone): HomeInk {
    val context = LocalContext.current
    val smart by SmartInkService.connected.collectAsStateWithLifecycle()
    val follows = smart && tone.fromAndroid && setting != "DARK" && setting != "LIGHT"
    val foreground by FolioForeground.visible.collectAsStateWithLifecycle()
    val inFront = shouldSampleClockInk(foreground, LocalHomeCovered.current, SafeMode.active)
    val displayId = context.display?.displayId ?: 0
    var measured by remember { mutableStateOf<MeasuredHomeInk?>(null) }
    val reading by SmartClockInk.homeReading.collectAsStateWithLifecycle()
    DisposableEffect(follows) {
        if (!follows) { measured = null; SmartClockInk.stopHome() }
        onDispose { if (follows) SmartClockInk.stopHome() }
    }
    // Coming to the front, a new wallpaper tone or following starting: one picture once a closing app has gone. Leaving Home
    // cancels it.
    LaunchedEffect(follows, tone, inFront) {
        if (!follows || !inFront) return@LaunchedEffect
        kotlinx.coroutines.delay(HOME_INK_SETTLE_MS)
        SmartClockInk.sampleHome(displayId)
    }
    // A reading wants a change: exactly one more picture to confirm it, never a loop (a pending change keeps its time).
    val pendingAt = measured?.pendingAt
    LaunchedEffect(pendingAt, follows, inFront) {
        if (pendingAt == null || !follows || !inFront) return@LaunchedEffect
        kotlinx.coroutines.delay(HOME_INK_CONFIRM_DELAY_MS)
        SmartClockInk.sampleHome(displayId)
    }
    LaunchedEffect(reading, follows) {
        val r = reading ?: return@LaunchedEffect
        if (follows) measured = nextMeasuredHomeInk(measured, tone.prefersDarkText, r.luminance, r.at)
    }
    val ink = homeInkFor(setting, tone.prefersDarkText, if (follows) measured?.dark else null)
    val fade = animateFloatAsState(if (ink.dark) 1f else 0f,
        if (LocalReduceMotion.current) snap() else tween(HOME_INK_FADE_MS), label = "home ink")
    // LocalHomeInk is static, so each new value recomposes Home: only the steps are read here, never each frame.
    val blend by remember(fade) { derivedStateOf { steppedBlend(fade.value) } }
    return ink.copy(blend = blend)
}

internal fun WallpaperColors?.prefersDarkText(): Boolean =
    this != null && colorHints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT != 0

/**
 * What Folio knows about the wallpaper behind Home, without reading its pixels. [fromAndroid] is true when Android's own
 * wallpaper is behind Home (the user's setting, not whether a Folio picture happens to be saved): the colors are then
 * the ones Android shares for it, and all null when it shares none.
 *
 * [palette] is the phone's theme colors (Android's system palette), kept only with Android's wallpaper and only for the
 * colors a person picks as the wallpaper's (the Big Clock's, and tinted icons' "Wallpaper color" through [choiceColor]),
 * as their second source when Android shares no wallpaper colors (One UI on the Fold8 shares none). It stays out of
 * [primary]: the status rail and the glass read [primary] as the wallpaper's own color, which the palette is not.
 */
@Immutable
internal data class WallpaperTone(val prefersDarkText: Boolean = false, val primary: Int? = null, val secondary: Int? = null,
    val tertiary: Int? = null, val fromAndroid: Boolean = false, val palette: SystemPalette? = null)

internal val LocalWallpaperTone = staticCompositionLocalOf { WallpaperTone() }

/**
 * The tone of the flat surface Home draws when there is no picture ([FLAT_BACKGROUND_LIGHT], [FLAT_BACKGROUND_DARK]): dark ink on
 * the light one, white on the dark one. Automatic ink follows it, as it follows a picture's tone (27 Oct sweep, F03: white labels
 * on the near-white surface of a fresh install).
 */
internal fun flatBackgroundTone(darkAppearance: Boolean) = WallpaperTone(prefersDarkText = !darkAppearance)

internal fun WallpaperColors?.tone(fromAndroid: Boolean = false, palette: SystemPalette? = null) = WallpaperTone(prefersDarkText(),
    this?.primaryColor?.toArgb(), this?.secondaryColor?.toArgb(), this?.tertiaryColor?.toArgb(), fromAndroid, palette)

/**
 * The middle shade (500, tone 50) of the three accent ranges of Android's system palette (API 31+). Android, or One UI
 * when its Color palette is on, makes these from the wallpaper or from a color the user picked; an app can't always tell which.
 * The middle shade keeps each range's hue without the lightening or darkening of the light and dark theme roles.
 */
@Immutable
internal data class SystemPalette(val accent1: Int, val accent2: Int, val accent3: Int) {
    val colors get() = listOf(accent1, accent2, accent3)
}

internal fun systemPalette(context: android.content.Context): SystemPalette? = runCatching {
    SystemPalette(context.getColor(android.R.color.system_accent1_500), context.getColor(android.R.color.system_accent2_500),
        context.getColor(android.R.color.system_accent3_500))
}.getOrNull()

/** Where the Big Clock's colors come from with Android's wallpaper, in the order they are tried (NONE for a Folio picture). */
internal enum class WallpaperColorSource { ANDROID_COLORS, SYSTEM_PALETTE, NONE }

internal fun WallpaperTone.colorSource(): WallpaperColorSource = when {
    !fromAndroid -> WallpaperColorSource.NONE
    primary != null -> WallpaperColorSource.ANDROID_COLORS
    palette != null -> WallpaperColorSource.SYSTEM_PALETTE
    else -> WallpaperColorSource.NONE
}

/**
 * The color a "Wallpaper color" choice stands for, from the same sources in the same order as the Big Clock
 * ([colorSource]): the wallpaper's own main color, else with Android's wallpaper the phone's theme color (the palette's
 * first accent), else null. Unlike [WallpaperTone.primary], which the status rail and the glass read as the wallpaper's
 * own color, this can be the palette's, so it is only for things a person picks as "the wallpaper's color".
 */
internal fun WallpaperTone.choiceColor(): Int? = primary ?: palette?.accent1?.takeIf { fromAndroid }

/** What tinted icons draw with "Wallpaper color" picked, and what its dot in Home customization shows: one source for both. */
internal fun wallpaperIconTint(tone: WallpaperTone): Int? = tone.choiceColor()?.let(::vividTint)

/**
 * Android's colors for the home screen's wallpaper, or a tone with no colors when it shares none (or the call fails).
 * The system palette rides along for the clock's second source; it is read only when the wallpaper colors are missing.
 */
internal fun WallpaperManager.androidWallpaperTone(context: android.content.Context): WallpaperTone {
    val colors = runCatching { getWallpaperColors(WallpaperManager.FLAG_SYSTEM) }.getOrNull()
    return colors.tone(fromAndroid = true, palette = if (colors == null) systemPalette(context) else null)
}

/**
 * The wallpaper's tone. Android's wallpaper: the system's own colors and hints (no permission needed, updates
 * when the wallpaper changes). A picture of Folio's, whether your photo or a piece of art: the same, computed
 * from the picture itself. No picture at all: white text, no tint.
 */
@Composable
internal fun rememberWallpaperTone(systemWallpaper: Boolean, darkAppearance: Boolean = false): WallpaperTone {
    val context = LocalContext.current
    if (systemWallpaper) {
        val manager = remember(context) { WallpaperManager.getInstance(context) }
        // Read once where it is composed, so the first frame already has the colors; later reads go off the main thread.
        var tone by remember { mutableStateOf(manager.androidWallpaperTone(context)) }
        val scope = rememberCoroutineScope()
        val refresh = { scope.launch { tone = withContext(Dispatchers.IO) { manager.androidWallpaperTone(context) } }; Unit }
        DisposableEffect(manager) {
            // Any change reads the home screen's colors again rather than trusting the ones handed over: One UI reports
            // `which` with its own display bits added (5 is home on the main screen), and the colors in a callback can
            // be the lock screen's or the other screen's.
            val listener = WallpaperManager.OnColorsChangedListener { _, _ -> refresh() }
            runCatching { manager.addOnColorsChangedListener(listener, Handler(Looper.getMainLooper())) }
            onDispose { runCatching { manager.removeOnColorsChangedListener(listener) } }
        }
        // The listener only hears changes. Android can have no colors yet right after boot or while a live wallpaper
        // starts, so Home asks again each time it comes back rather than keeping a first empty answer for good.
        androidx.lifecycle.compose.LifecycleResumeEffect(manager) { refresh(); onPauseOrDispose { } }
        return tone
    }
    val revision = LauncherBackgroundCache.revision.intValue
    // No picture: Home draws a flat surface, light in light appearance, so the first frame already has the right ink.
    val flat = flatBackgroundTone(darkAppearance)
    val none = remember(revision, context) { !launcherBackgroundEnabled(context) }
    val tone by produceState(if (none) flat else WallpaperTone(), revision, darkAppearance) {
        value = withContext(Dispatchers.Default) {
            val photo = loadLauncherBackground(context)?.takeUnless { it.isRecycled } ?: return@withContext flat
            runCatching { WallpaperColors.fromBitmap(photo).tone() }.getOrDefault(WallpaperTone())
        }
    }
    return tone
}

/** Blends [base] toward the wallpaper's main color, keeping [base]'s alpha (iOS-style tinted material). */
internal fun tintedGlass(base: Color, wallpaper: Int?, amount: Float = .28f): Color {
    if (wallpaper == null) return base
    val w = Color(wallpaper)
    return Color(base.red + (w.red - base.red) * amount, base.green + (w.green - base.green) * amount,
        base.blue + (w.blue - base.blue) * amount, base.alpha)
}

/** A clear, bright version of a wallpaper color for tinted icons (saturation ≥ 45%, brightness ≥ 85%). */
internal fun vividTint(argb: Int): Int {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(argb, hsv)
    hsv[1] = hsv[1].coerceAtLeast(.45f)
    hsv[2] = hsv[2].coerceAtLeast(.85f)
    return android.graphics.Color.HSVToColor(hsv)
}
