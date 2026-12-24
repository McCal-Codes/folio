package com.mccal.folio

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.platform.LocalHapticFeedback
import org.json.JSONArray

/**
 * The parts of Folio whose haptics can be switched off on their own (Settings › Gestures & Actions). The master
 * Haptic feedback switch stays above them: with it off nothing buzzes, whatever is chosen here.
 */
enum class HapticSurface(@androidx.annotation.StringRes val label: Int) {
    HOME(R.string.home_label), DOCK(R.string.dock), CONTROL_CENTER(R.string.control_center),
    CONTROLS(R.string.haptics_area_controls), SPOTLIGHT(R.string.spotlight);
}

/** The haptics every area starts from: the system's when the master switch is on, [NoHaptics] when it is off. Null outside Home's window. */
internal val LocalSurfaceHaptics = compositionLocalOf<HapticFeedback?> { null }

/** What a [surface] feels: nothing when it is switched off, otherwise whatever [base] gives. */
internal fun hapticsFor(base: HapticFeedback, surface: HapticSurface, off: Set<HapticSurface>): HapticFeedback =
    if (surface in off) NoHaptics else base

/**
 * The root of one area. A switched-off area re-provides [NoHaptics] as the haptic feedback, so the call sites below it
 * stay as they are. An area that is on gets the master switch's choice back, even inside another area that is off.
 */
@Composable
internal fun HapticSurfaceHost(surface: HapticSurface, off: Set<HapticSurface>, content: @Composable () -> Unit) {
    val base = LocalSurfaceHaptics.current ?: LocalHapticFeedback.current
    CompositionLocalProvider(LocalHapticFeedback provides hapticsFor(base, surface, off), content = content)
}

internal fun hapticOffToJson(off: Set<HapticSurface>): JSONArray = JSONArray(off.map { it.name }.sorted())

/** Unknown names (from a newer build's backup) are skipped; no array means every area is on. */
internal fun hapticOffFromJson(a: JSONArray?): Set<HapticSurface> =
    if (a == null) emptySet() else (0 until a.length()).mapNotNull { i -> HapticSurface.entries.firstOrNull { it.name == a.optString(i) } }.toSet()
