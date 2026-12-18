package com.mccal.folio

import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import kotlin.math.abs

/**
 * The rotation a screen needs for its top to be up, as Android counts it (0 to 3), while gravity pulls along [x] and [y] of the phone.
 * [before] is kept while neither side clearly wins, so a leaning tent doesn't go back and forth.
 */
internal fun uprightRotation(x: Float, y: Float, before: Int? = null): Int? = when {
    abs(x) > abs(y) * CLEARLY -> if (x < 0) 3 else 1
    abs(y) > abs(x) * CLEARLY -> if (y > 0) 0 else 2
    else -> before
}

/** How far to turn what is drawn on a screen Android shows at [shown] so that it stands as [needed]. Clockwise, in degrees. */
internal fun turnBy(shown: Int, needed: Int?): Int = if (needed == null) 0 else ((needed - shown + 4) % 4) * 90

/**
 * [content] standing upright on the cover of a tent. While both screens are on, the cover is a window beside Home's and not Home's own:
 * Android turns it as it likes, and opened upright it stayed upright in a tent on its side (a Fold8, 18 Dec 2026). No app can ask for the
 * cover's rotation there, so what is drawn is turned instead, to [needed] ([uprightRotation]). Touches turn with it.
 */
@Composable
internal fun TentTurned(needed: Int?, content: @Composable () -> Unit) {
    val shown = rememberShownRotation()
    val turn = turnBy(shown, needed)
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding(), contentAlignment = Alignment.Center) {
        LaunchedEffect(turn, maxWidth, maxHeight) {
            TentLightLog.add("Cover is ${maxWidth.value.toInt()} x ${maxHeight.value.toInt()}, Android's turn $shown, needs $needed, turned by $turn") // english-only
        }
        val across = turn % 180 != 0
        Box(Modifier.requiredSize(if (across) maxHeight else maxWidth, if (across) maxWidth else maxHeight).graphicsLayer { rotationZ = turn.toFloat() }) { content() }
    }
}

/** How Android shows the screen this is on, 0 to 3. Turned half way round neither its size nor its configuration changes, so the screen is asked. */
@Composable
private fun rememberShownRotation(): Int {
    val view = LocalView.current
    var rotation by remember(view) { mutableIntStateOf(view.display?.rotation ?: 0) }
    DisposableEffect(view) {
        val displays = view.context.getSystemService(DisplayManager::class.java)
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = Unit
            override fun onDisplayChanged(displayId: Int) {
                val mine = view.display ?: return
                if (mine.displayId == displayId) rotation = mine.rotation
            }
        }
        displays?.registerDisplayListener(listener, Handler(Looper.getMainLooper()))
        view.display?.let { rotation = it.rotation }
        onDispose { displays?.unregisterDisplayListener(listener) }
    }
    return rotation
}

private const val CLEARLY = 1.3f
