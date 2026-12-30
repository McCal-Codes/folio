package com.mccal.folio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.PowerManager
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.roundToInt

/**
 * Follow Battery Saver: while Android's Battery Saver is on, Home is drawn without its costly looks. This only derives the
 * drawn state from the saved one (as SafeMode and FocusPages do); nothing here is ever saved, so the person's settings are
 * exactly as they left them and everything returns when Battery Saver goes off.
 *
 * What it drops: panel blur, Liquid Glass, glass (it turns nearly solid, as Reduce Transparency does) and looping animations
 * (they already stand still under Reduce Motion). Wallpaper blur and dim are baked in when the wallpaper is saved, so they stay.
 */
internal object PowerLook {
    /** How long the change takes to fade in or out. */
    const val FADE_MS = 400

    /** The fade is drawn in this many steps: smooth to the eye, but Home recomposes 4 times, not on every frame. */
    const val STEPS = 4

    /** [effective] with Battery Saver fully on or fully off. */
    fun effective(state: LauncherState, active: Boolean): LauncherState = effective(state, if (active) 1f else 0f)

    /**
     * [state] as drawn at [factor]: 0 is the saved look, 1 is the Battery Saver look. Does nothing while the setting is off.
     * The values (blur, glass) ease across the whole fade; the on-off ones (Liquid Glass) follow [flagsOn], which [latch] sets
     * only when the fade is fully in and clears only when it is fully out, so nothing swaps at the middle.
     */
    fun effective(state: LauncherState, factor: Float, flagsOn: Boolean = factor >= 1f): LauncherState {
        val f = factor.coerceIn(0f, 1f)
        if (!state.followBatterySaver || f <= 0f) return state
        val solid = state.withSolidGlass()
        return state.copy(
            panelBlur = state.panelBlur * (1f - f),
            widgetGlass = lerp(state.widgetGlass, solid.widgetGlass, f),
            glassOutline = lerp(state.glassOutline, solid.glassOutline, f),
            statusStyle = state.statusStyle.copy(railGlass = lerp(state.statusStyle.railGlass, solid.statusStyle.railGlass, f)),
            // Liquid Glass cannot be half on: it switches only once the fade is fully in (and back on when fully out).
            liquidGlass = if (flagsOn) state.liquidGlass.copy(on = false) else state.liquidGlass,
        )
    }

    /**
     * The on-off parts of the look (Liquid Glass, Reduce Motion, solid glass flag) flip only at the ends of the fade: on once it
     * is fully in ([factor] 1), off once it is fully out (0); in between they keep what they were ([previous]).
     */
    fun latch(factor: Float, previous: Boolean): Boolean = if (factor >= 1f) true else if (factor <= 0f) false else previous

    /** Looping motion stands still while the look's flags are on ([latch]). It is OR-ed into Reduce Motion where that is provided, never put in the state Settings reads. */
    fun stills(state: LauncherState, flagsOn: Boolean): Boolean = state.followBatterySaver && flagsOn

    /**
     * What Settings shows while the Battery Saver look is on: the person's own blur, Liquid Glass, glass and Reduce Motion, so
     * nothing there looks changed. [before] is the state ahead of [effective]; Reduce Transparency and high contrast
     * ([solidWithoutPower]) still show their solid glass, as they do today.
     */
    fun forSettings(drawn: LauncherState, before: LauncherState, factor: Float, solidWithoutPower: Boolean): LauncherState {
        if (!before.followBatterySaver || factor <= 0f) return drawn
        // One copy, not two: each LauncherState copy takes about 150 registers, and two in one method crossed 256 (check-dex-registers.py).
        val ownGlass = !solidWithoutPower
        return drawn.copy(
            panelBlur = before.panelBlur, liquidGlass = before.liquidGlass,
            widgetGlass = if (ownGlass) before.widgetGlass else drawn.widgetGlass,
            glassOutline = if (ownGlass) before.glassOutline else drawn.glassOutline,
            statusStyle = if (ownGlass) drawn.statusStyle.copy(railGlass = before.statusStyle.railGlass) else drawn.statusStyle,
        )
    }

    /** Glass controls show as solid (the shared flag every glass surface reads) while the look's flags are on ([latch]). */
    fun solid(state: LauncherState, flagsOn: Boolean): Boolean = state.followBatterySaver && flagsOn

    /** The raw fade value snapped to [STEPS] steps. */
    fun quantize(raw: Float): Float = (raw.coerceIn(0f, 1f) * STEPS).roundToInt() / STEPS.toFloat()

    private fun lerp(from: Float, to: Float, f: Float) = from + (to - from) * f
}

/** Whether Android's Battery Saver is on right now. */
internal fun batterySaverOn(context: Context): Boolean =
    runCatching { context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true }.getOrDefault(false)

/**
 * The system's Battery Saver, as Compose state: seeded from [PowerManager.isPowerSaveMode] and kept current by the system's
 * change broadcast, which is registered when the screen starts and unregistered when it stops.
 */
internal class BatterySaverHolder(private val context: Context) {
    val on = mutableStateOf(batterySaverOn(context))
    private var registered = false
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) { on.value = batterySaverOn(c) }
    }

    fun start() {
        if (registered) return
        // Read again: it may have changed while the screen was stopped and nothing was listening.
        on.value = batterySaverOn(context)
        val filter = IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
        if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else context.registerReceiver(receiver, filter)
        registered = true
    }

    fun stop() {
        if (!registered) return
        runCatching { context.unregisterReceiver(receiver) }
        registered = false
    }
}

/** Battery Saver as state, like [rememberSystemHighContrast]; follows the lifecycle of the screen it is in. */
@Composable
internal fun rememberBatterySaverOn(): Boolean {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val holder = remember(context) { BatterySaverHolder(context) }
    DisposableEffect(lifecycle, holder) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> holder.start()
                Lifecycle.Event.ON_STOP -> holder.stop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); holder.stop() }
    }
    return holder.on.value
}

/**
 * 0 to 1: how far Home has moved to its Battery Saver look. It eases over [PowerLook.FADE_MS] and is read in steps, so what reads
 * it recomposes a few times during the fade and not once per frame. Under Reduce Motion ([still]) it jumps at once.
 */
@Composable
internal fun rememberPowerFactor(active: Boolean, still: Boolean): State<Float> {
    val raw by animateFloatAsState(if (active) 1f else 0f, if (still) snap() else tween(PowerLook.FADE_MS), label = "battery saver look")
    return remember { derivedStateOf { PowerLook.quantize(raw) } }
}

/** The state Settings reads while the Battery Saver look is on (null: the drawn state is right). */
internal val LocalSettingsLook = androidx.compose.runtime.compositionLocalOf<LauncherState?> { null }

/** The Battery Saver look is being drawn right now, for the note under its switch. */
internal val LocalPowerLookOn = androidx.compose.runtime.compositionLocalOf { false }
