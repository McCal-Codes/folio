package com.mccal.folio

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Keeps a transient surface (a menu, a panel, a preview) on screen while it animates away, and lets it open again part way.
 * The owner removes the surface only once the exit has run; until then [leaving] says it is on its way out, so it takes no
 * taps and asks nothing more of the window.
 */
@Stable
internal class SurfaceExit {
    var leaving by mutableStateOf(false)
        private set

    /** True the first time: the caller runs the exit. A second Back or tap while it leaves changes nothing. */
    fun leave(): Boolean = if (leaving) false else { leaving = true; true }

    /** True when an exit was under way and is now called off: the caller animates back in from wherever it is. */
    fun reopen(): Boolean = if (!leaving) false else { leaving = false; true }
}

/**
 * The longest an exit waits for frames before it lands anyway: the same 900 ms as an entrance's timeout and [OverlayExit]'s,
 * longer than [FolioMotion.Firm] takes at the slowest Animation Speed.
 */
internal const val SURFACE_EXIT_TIMEOUT_MS = 900L

/** Reduce Motion's exit is the short fade its entrance uses; otherwise [spring] (menus close on [FolioMotion.Firm]). */
internal fun exitSpec(reduceMotion: Boolean, spring: Pair<Float, Float> = FolioMotion.Firm): AnimationSpec<Float> =
    if (reduceMotion) tween(FolioMotion.FADE_MS) else FolioMotion.spring(spring)

/** Whether a close animates: only with New motion on ([FolioMotion.v2]); with it off it happens at once, as [OverlayExit] does. */
internal fun exitAnimates(motionPass: Boolean = FolioMotion.v2) = motionPass

/**
 * Runs an exit: animates to 0, then calls [onGone]. If frames stop (Folio went behind an app it just opened), the value lands
 * at 0 after [SURFACE_EXIT_TIMEOUT_MS] anyway, so a closed surface can never stay on screen. Opening again cancels this
 * coroutine (any other animateTo does), and then [onGone] is not called. Unlike [OverlayExit], which counts up and has no way
 * back, this one can be called off part way, which a menu or panel opened again mid-close needs.
 */
internal suspend fun Animatable<Float, AnimationVector1D>.exit(spec: AnimationSpec<Float>, onGone: () -> Unit) {
    if (!exitAnimates() || withTimeoutOrNull(SURFACE_EXIT_TIMEOUT_MS) { animateTo(0f, spec) } == null) snapTo(0f)
    onGone()
}
