package com.mccal.folio

import android.hardware.camera2.CameraManager
import android.os.PowerManager
import android.view.Display
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat

/**
 * When StandBy's glow on the other screen rests. The glow is an extra that keeps a second screen lit, so it steps aside while Battery
 * Saver is on, while the phone is hot (Android's thermal status at severe or worse, when it starts slowing the phone to cool it), and
 * while an app has a camera open, since the cover may be its viewfinder. It comes back on its own once all three are clear.
 */
internal fun coverGlowRests(batterySaver: Boolean, thermalStatus: Int, camerasInUse: Int): Boolean =
    batterySaver || thermalStatus >= PowerManager.THERMAL_STATUS_SEVERE || camerasInUse > 0

/**
 * Whether StandBy's glow rests right now, as state, watched only while [listening]. Android tells Folio about heat and cameras
 * without a permission: the thermal status listener, and camera availability (which says only that some camera is in use, never
 * which app or what it sees).
 */
@Composable
internal fun rememberCoverGlowRests(listening: Boolean): Boolean {
    val saver = rememberBatterySaverOn()
    val context = LocalContext.current.applicationContext
    val thermal = remember { mutableIntStateOf(PowerManager.THERMAL_STATUS_NONE) }
    val inUse = remember { mutableStateOf(emptySet<String>()) }
    DisposableEffect(listening, context) {
        if (!listening) return@DisposableEffect onDispose { }
        val executor = ContextCompat.getMainExecutor(context)
        val power = context.getSystemService(PowerManager::class.java)
        val onHeat = PowerManager.OnThermalStatusChangedListener { thermal.intValue = it }
        runCatching { thermal.intValue = power?.currentThermalStatus ?: PowerManager.THERMAL_STATUS_NONE; power?.addThermalStatusListener(executor, onHeat) }
        val cameras = context.getSystemService(CameraManager::class.java)
        val onCamera = object : CameraManager.AvailabilityCallback() {
            override fun onCameraUnavailable(cameraId: String) { inUse.value = inUse.value + cameraId }
            override fun onCameraAvailable(cameraId: String) { inUse.value = inUse.value - cameraId }
        }
        runCatching { cameras?.registerAvailabilityCallback(executor, onCamera) }
        onDispose {
            runCatching { power?.removeThermalStatusListener(onHeat) }
            runCatching { cameras?.unregisterAvailabilityCallback(onCamera) }
            thermal.intValue = PowerManager.THERMAL_STATUS_NONE
            inUse.value = emptySet()
        }
    }
    return listening && coverGlowRests(saver, thermal.intValue, inUse.value.size)
}

/** What StandBy needs to know of a display to choose one for its glow. */
internal data class GlowDisplay(val id: Int, val valid: Boolean, val flags: Int)

/**
 * The screen StandBy's glow goes on: the phone's own other screen, never the one StandBy is on, and never a TV, a cast screen or
 * another app's display. Android 17 lists the phone's own screens ([builtInIds]). Before it, Folio keeps to screens Android marks
 * [Display.FLAG_SECURE] and not [Display.FLAG_PRIVATE]: an app's virtual display (a screen recorder's or a casting app's) can't be
 * secure without a system permission. The flag a TV has, [Display.FLAG_PRESENTATION], is no use here: a Fold's own cover has it
 * too (seen on a Fold8, 23 Dec 2026).
 * Null when there is none.
 */
internal fun glowDisplayId(displays: List<GlowDisplay>, currentId: Int, builtInIds: Set<Int>?): Int? =
    displays.firstOrNull {
        it.id != currentId && it.valid &&
            if (builtInIds != null) it.id in builtInIds
            else it.flags and Display.FLAG_SECURE != 0 && it.flags and Display.FLAG_PRIVATE == 0
    }?.id

/** The [glowDisplayId] display itself, from what [manager] lists. */
internal fun glowDisplay(manager: android.hardware.display.DisplayManager?, currentId: Int): Display? {
    val all = manager?.displays.orEmpty()
    val builtIn = if (android.os.Build.VERSION.SDK_INT >= 37)
        runCatching { manager?.getDisplays(android.hardware.display.DisplayManager.DISPLAY_CATEGORY_BUILT_IN_DISPLAYS)?.map { it.displayId }?.toSet() }.getOrNull()
    else null
    val id = glowDisplayId(all.map { GlowDisplay(it.displayId, it.isValid, it.flags) }, currentId, builtIn) ?: return null
    return all.firstOrNull { it.displayId == id }
}
