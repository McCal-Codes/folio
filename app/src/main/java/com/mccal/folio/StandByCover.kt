package com.mccal.folio

import android.graphics.PixelFormat
import android.view.WindowManager
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCompositionContext
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.findViewTreeSavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.delay

/** How long StandBy stays on top after the alarm ends, while Android's pop-up slides away under it. */
internal const val STANDBY_COVER_LINGER_MS = 900L

/** How long a clock app gets to answer Snooze or Stop before its own pop-up is uncovered. Samsung's took under a second on a Fold. */
internal const val ALARM_ANSWER_MS = 3_000L

/**
 * The key of what rings and has all its buttons in StandBy, or null when Android's own pop-up must stay in view: for a call that
 * can't be answered and declined from here, and when an alarm and a call ring at once, since StandBy shows only one of them.
 */
internal fun standByRingsOnTop(alarm: String?, call: IslandActivity.Call?): String? = when {
    call?.incoming != true -> alarm
    alarm != null -> null
    else -> call.key.takeIf { call.canAnswer && call.canDecline }
}

/**
 * Whether StandBy should be on top of Android's pop-ups. Only while it is up, in front ([resumed]: never over a clock app's own
 * screen, or any other app) and an alarm or a call rings, and a moment after.
 */
@Composable
internal fun rememberStandByOnTop(active: Boolean, resumed: Boolean, ringing: Boolean): Boolean {
    var held by remember { mutableStateOf(false) }
    LaunchedEffect(ringing) {
        if (ringing) held = true else { delay(STANDBY_COVER_LINGER_MS); held = false }
    }
    return active && resumed && (ringing || held)
}

/**
 * Whether the alarm ringing now went on after its button was pressed here. Then StandBy must get out of the way: Android's pop-up for
 * it, hidden under StandBy, is the only other way to silence it. [ringing] and [pressed] are alarm keys. Only the newest of several
 * alarms is shown, so what each one did is kept until nothing rings: one that ignored its button may be shown again after another.
 */
@Composable
internal fun rememberAlarmIgnored(ringing: String?, pressed: MutableState<Set<String>>): Boolean {
    var ignored by remember { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(ringing, pressed.value) {
        // A snoozed alarm rings again under the same key: the old press doesn't count for it.
        if (ringing == null) { pressed.value = emptySet(); ignored = emptySet() }
        else if (ringing in pressed.value && ringing !in ignored) { delay(ALARM_ANSWER_MS); ignored = ignored + ringing }
    }
    return ringing != null && ringing in ignored
}

/** Home is the app in front: not behind another app, a lock screen or a dark screen. */
@Composable
internal fun homeIsResumed(): Boolean = LocalLifecycleOwner.current.lifecycle.currentStateAsState().value.isAtLeast(Lifecycle.State.RESUMED)

/**
 * [homeIsResumed], and also while Folio's own invisible fold helper lies over Home ([FoldBridgeActivity]). It comes up in the middle of
 * every fold. Taken for another app, it ended the tent's light there: both screens were let go, and Android refuses them to a phone that
 * is a tent by then (played back on a Fold8, 18 Dec 2026).
 */
@Composable
internal fun homeIsInFront(): Boolean {
    val state = LocalLifecycleOwner.current.lifecycle.currentStateAsState().value
    return homeInFront(state, FoldBridgeActivity.overHome.value)
}

internal fun homeInFront(state: Lifecycle.State, foldHelperUp: Boolean): Boolean =
    state.isAtLeast(Lifecycle.State.RESUMED) || (foldHelperUp && state.isAtLeast(Lifecycle.State.STARTED))

/**
 * Android always pops a ringing alarm up over the app in front, and no app can turn another's pop-up off. So while [show] is true,
 * StandBy draws the same face once more in a window of Folio's gestures service, which sits above pop-ups. The pop-up itself is left
 * alone underneath: should Folio stop, it is still there to silence the alarm. Without the service nothing is drawn and the pop-up shows.
 *
 * [content] gets Home's own insets, so nothing moves when the window comes and goes.
 */
@Composable
internal fun StandByOnTop(show: Boolean, content: @Composable (PaddingValues) -> Unit) {
    val home = LocalView.current
    val parent = rememberCompositionContext()
    val insets by rememberUpdatedState(WindowInsets.safeDrawing.asPaddingValues())
    val face by rememberUpdatedState(content)
    DisposableEffect(show) {
        val remove = if (!show) null else SystemShadeAccessibilityService.drawOnTop { service ->
            ComposeView(service).apply {
                setViewTreeLifecycleOwner(home.findViewTreeLifecycleOwner())
                setViewTreeSavedStateRegistryOwner(home.findViewTreeSavedStateRegistryOwner())
                setParentCompositionContext(parent)
                setContent { face(insets) }
            }
        }
        onDispose { remove?.invoke() }
    }
}

/** The whole display, under the camera and the bars too. Not focusable, so Back still goes to Home. */
internal fun standByOnTopParams(): WindowManager.LayoutParams = WindowManager.LayoutParams(
    WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
    PixelFormat.OPAQUE,
).apply {
    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
    title = "Folio StandBy" // english-only
}
