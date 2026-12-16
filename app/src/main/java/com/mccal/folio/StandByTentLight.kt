package com.mccal.folio

import android.app.Activity
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.hypot
import kotlinx.coroutines.delay

/*
 * StandBy's light under a tent: the inner screen lights the table and the clock is on the cover.
 *
 * Android turns the inner screen off in a tent, and an app that asks for both screens there is told no. A phone that already shows
 * something on both keeps them when it is turned over into a tent, though (measured on a Fold8, 16 Dec 2026). StandBy's laptop and
 * book poses do show both, so from there the two screens only trade places: Home's window becomes the light and the cover's the clock.
 * A phone opened straight from shut into a tent gets the clock alone, as before.
 */

/**
 * Whether the phone stands with its inner screen facing the table, from gravity and the hinge. While both screens are on, Android
 * names that state instead of the pose, so [DeviceStateTent] can't say. Gravity is negative along the z axis when the inner screen
 * points down: a Fold8 in a tent read (-8.5, 0.2, -4.9). Flat on its face is not a tent, and neither is a phone opened flat.
 * [before] keeps a tent that is nearly upright from going back and forth.
 */
internal fun insideFacesDown(before: Boolean, x: Float, y: Float, z: Float, hinge: Float?): Boolean =
    (hinge == null || hinge <= TENT_HINGE_MAX) && hypot(x, y) >= TENT_LEAN && z <= if (before) TENT_LEAVES else TENT_BEGINS

private const val TENT_HINGE_MAX = 150f
private const val TENT_LEAN = 4f
private const val TENT_BEGINS = -1.5f
private const val TENT_LEAVES = -.5f
private const val GRAVITY_SMOOTHING = .25f

/** Below this, a light off the charger lets the screen time out. StandBy off the charger needs the same to start. */
private const val TENT_LIGHT_MIN_BATTERY = 20

internal fun tentLightHoldsScreen(charging: Boolean, battery: Int?): Boolean = charging || battery == null || battery >= TENT_LIGHT_MIN_BATTERY

/** [insideFacesDown] while [watch]; the sensors are off otherwise. */
@Composable
internal fun rememberInsideFacesDown(activity: Activity?, watch: Boolean): Boolean {
    var down by remember { mutableStateOf(false) }
    DisposableEffect(activity, watch) {
        val sensors = activity?.getSystemService(SensorManager::class.java)
        val gravity = FloatArray(3)
        var readings = 0
        var hinge: Float? = null
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                if (event.sensor.type == Sensor.TYPE_HINGE_ANGLE) { hinge = event.values[0]; return }
                // Smoothed, so a knock on the table isn't read as the phone turning over.
                for (i in 0..2) gravity[i] += (event.values[i] - gravity[i]) * if (readings == 0) 1f else GRAVITY_SMOOTHING
                readings++
                down = insideFacesDown(down, gravity[0], gravity[1], gravity[2], hinge)
            }
            override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
        }
        if (watch) for (type in listOf(Sensor.TYPE_HINGE_ANGLE, Sensor.TYPE_ACCELEROMETER)) {
            sensors?.getDefaultSensor(type)?.let { sensors.registerListener(listener, it, SensorManager.SENSOR_DELAY_NORMAL) }
        }
        onDispose { sensors?.unregisterListener(listener); down = false }
    }
    return watch && down
}

/** The light as its settings have it: [color] by day, and how much of it is left, from 1 down to 0 once its time is up. */
internal data class TentLamp(val color: Color, val brightness: Float = 1f, val left: Float = 1f, val sunrise: Float = 0f) {
    /** Once it is out, the screen times out and the phone locks, as StandBy on a charger always does ([standByHoldsScreen]). */
    val lit: Boolean get() = left > 0f || sunrise > 0f
}

/** The last minutes before the light turns off, when it fades. Slow enough that no step shows. */
private const val TENT_LIGHT_FADE_MS = 5 * 60_000L

/** How much of the light is left [onForMs] after it came on, when it turns off after [minutes]. 0 minutes is never. */
internal fun tentLightLeft(onForMs: Long, minutes: Int): Float =
    if (minutes <= 0) 1f else ((minutes * 60_000L - onForMs).toFloat() / TENT_LIGHT_FADE_MS).coerceIn(0f, 1f)

/** The setting's color. "clock" is the tent clock's own, and a white clock gets a warm light, like a lamp's bulb. */
internal fun tentLightColor(setting: String, clock: String): Color = when (setting) {
    "clock" -> if (standByClockColor(clock) == FolioColors.StandByWhite) tentLightColor("warm", clock) else standByClockColor(clock)
    "warm" -> lerp(FolioColors.StandByWhite, FolioColors.StandByAmber, .35f)
    else -> standByClockColor(setting)
}

/** What [lamp] shows: its color by day, the [nightColor] kept dim at night, and the sunrise over both before an alarm. */
internal fun tentLightShown(lamp: TentLamp, nightness: Float, nightColor: Color): Color {
    val steady = lerp(lamp.color, lerp(Color.Black, nightColor, TENT_LIGHT_AT_NIGHT), nightness)
    return lerp(lerp(Color.Black, steady, lamp.brightness * lamp.left), FolioColors.StandBySunrise, lamp.sunrise)
}

private const val TENT_LIGHT_AT_NIGHT = .45f

internal fun tentLightOn(config: StandByEffectiveConfig): Boolean = TweakOptions.on(mapOf(STANDBY2_ID to config.saved), STANDBY2_ID, "tentLight")

/** The light as it is set, with none of its time gone. */
internal fun tentLampOf(config: StandByEffectiveConfig): TentLamp {
    val options = mapOf(STANDBY2_ID to config.saved)
    val clock = StandByProfiles.style(config.saved, StandByPosture.TENT, config.clockLook, config.clockColor).color
    return TentLamp(tentLightColor(TweakOptions.value(options, STANDBY2_ID, "tentColor"), clock),
        (TweakOptions.value(options, STANDBY2_ID, "tentBrightness").toIntOrNull() ?: 100) / 100f)
}

/** The lamp while [on], from StandBy 2's settings. Its time starts over each time the phone is put down as a tent. */
@Composable
internal fun rememberTentLamp(on: Boolean, config: StandByEffectiveConfig): TentLamp {
    val context = LocalContext.current
    val minutes = TweakOptions.value(mapOf(STANDBY2_ID to config.saved), STANDBY2_ID, "tentOff").toIntOrNull() ?: 0
    var left by remember { mutableFloatStateOf(1f) }
    LaunchedEffect(on, minutes) {
        left = 1f
        val since = SystemClock.elapsedRealtime()
        while (on && minutes > 0 && left > 0f) { delay(1_000); left = tentLightLeft(SystemClock.elapsedRealtime() - since, minutes) }
    }
    val tick by rememberMinuteTick()
    val ringing = IslandListenerService.ringing.collectAsStateWithLifecycle().value.takeIf { on }
    val sunrise = rememberStandBySunrise(on && config.sunriseBeforeAlarm, tick, remember(tick, on) { if (on) UpNext.nextAlarm(context) else null }, ringing)
    return tentLampOf(config).copy(left = left, sunrise = sunrise)
}

/** The whole inner screen as a lamp: one even, steady color. */
@Composable
internal fun TentLight(lamp: TentLamp, night: Boolean, nightColor: Color, reduceMotion: Boolean, modifier: Modifier = Modifier) {
    val nightness by animateFloatAsState(if (night) 1f else 0f, FolioMotion.fade(reduceMotion, NIGHT_COMES_MS), label = "tent light night")
    val sunrise by animateFloatAsState(lamp.sunrise, FolioMotion.fade(reduceMotion, SUNRISE_FADE_MS), label = "tent light sunrise")
    Box(modifier.fillMaxSize().background(tentLightShown(lamp.copy(sunrise = sunrise), nightness, nightColor)))
}
