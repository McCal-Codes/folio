package com.mccal.folio

import androidx.compose.animation.Animatable
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.withContext

/**
 * Fades for a whole screen used as a light. Android's "Remove animations" makes every Compose animation end in its first frame, and a
 * screen that jumps between black and full light, or from one color to the next, flashes the room (WCAG 2.3.1). These keep their time.
 */
private object KeepsItsTime : MotionDurationScale { override val scaleFactor: Float get() = 1f }

/** [target], reached over [ms] whatever the phone's animation setting. It starts there. */
@Composable
internal fun lightFadesTo(target: Float, ms: Int): State<Float> {
    val at = remember { Animatable(target) }
    LaunchedEffect(target, ms) { withContext(KeepsItsTime) { at.animateTo(target, tween(ms)) } }
    return at.asState()
}

/** [lightFadesTo] for a color. */
@Composable
internal fun lightFadesTo(target: Color, ms: Int): State<Color> {
    val at = remember { Animatable(target) }
    LaunchedEffect(target, ms) { withContext(KeepsItsTime) { at.animateTo(target, tween(ms)) } }
    return at.asState()
}

/** A light over the clock while [on]. It comes up from nothing and goes out over [LIGHT_FADE_MS], also when it is there from the start. */
@Composable
internal fun LightLayer(on: Boolean, content: @Composable BoxScope.() -> Unit) {
    val shown = remember { Animatable(0f) }
    var there by remember { mutableStateOf(on) }
    LaunchedEffect(on) {
        if (on) there = true
        withContext(KeepsItsTime) { shown.animateTo(if (on) 1f else 0f, tween(LIGHT_FADE_MS)) }
        if (!on) there = false
    }
    if (on || there) Box(Modifier.fillMaxSize().graphicsLayer { alpha = shown.value }, content = content)
}

internal const val LIGHT_FADE_MS = 600
