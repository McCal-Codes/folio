package com.mccal.folio

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleStartEffect
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/*
 * The tent light following the room: softer and warmer as it gets dark.
 *
 * The sensor also sees a little of the light itself (3 lux in a dark room, measured on a Galaxy Z Fold in a tent). More light can then ask
 * for more light, so two things keep that from running away: below [ROOM_DARK_LUX] nothing changes, and the curve is so flat that any extra
 * light asks for at most half as much again. It settles instead of climbing, however bright a white table throws it back.
 */

/** How bright the room is, from 0 (dark) to 1 (daylight indoors), as the eye has it: each doubling of the light is the same step. */
internal fun roomLevel(lux: Float): Float = (ln(lux.coerceAtLeast(ROOM_DARK_LUX) / ROOM_DARK_LUX) / ln(ROOM_BRIGHT_LUX / ROOM_DARK_LUX)).coerceIn(0f, 1f)

/** [roomLevel] in tenths, so a reading that trembles doesn't keep the light moving. */
internal fun roomStep(lux: Float): Float = (roomLevel(lux) * ROOM_STEPS).roundToInt() / ROOM_STEPS.toFloat()

/** How much of its set brightness the light keeps in a room this bright. */
internal fun roomDims(level: Float): Float = ROOM_DIMMEST + (1f - ROOM_DIMMEST) * level

/** A white light gets warmer as the room gets darker, like a lamp turned down. */
internal fun roomWarms(color: Color, level: Float): Color = lerp(color, FolioColors.StandByAmber, ROOM_WARMTH * (1f - level))

internal fun tentFollowsRoom(config: StandByEffectiveConfig): Boolean =
    TweakOptions.on(mapOf(STANDBY2_ID to config.saved), STANDBY2_ID, "tentRoom")

internal fun hasLightSensor(context: Context): Boolean =
    context.getSystemService(SensorManager::class.java)?.getDefaultSensor(Sensor.TYPE_LIGHT) != null

/**
 * [roomStep] while [want] and Folio is on screen, or 1 (the brightness as set) where there is no sensor. It starts dark, so the light comes
 * up softly and grows to fit the room. A hand passing over the phone is gone before [ROOM_SETTLES_MS] and changes nothing.
 */
@Composable
internal fun rememberRoomStep(want: Boolean): Float {
    val context = LocalContext.current
    val sensor = remember(context) { context.getSystemService(SensorManager::class.java)?.getDefaultSensor(Sensor.TYPE_LIGHT) } ?: return 1f
    var read by remember { mutableStateOf<Float?>(null) }
    var settled by remember { mutableFloatStateOf(0f) }
    LifecycleStartEffect(want, sensor) {
        val sensors = context.getSystemService(SensorManager::class.java)
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val step = roomStep(event.values.firstOrNull() ?: return)
                if (step != read) TentLightLog.add("Room ${event.values[0].toInt()} lux, level ${(step * ROOM_STEPS).roundToInt()} of $ROOM_STEPS") // english-only
                read = step
            }
            override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
        }
        if (want) sensors?.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_NORMAL)
        // The level it had stays, so a light going out doesn't change on its way. The next light reads the room anew.
        onStopOrDispose { sensors?.unregisterListener(listener); read = null }
    }
    var first by remember(want) { mutableStateOf(true) }
    LaunchedEffect(read) {
        val next = read ?: return@LaunchedEffect
        if (!first) delay(ROOM_SETTLES_MS)
        first = false
        settled = next
    }
    return settled
}

/** At or below this the room is dark. Above the light's own glow on the sensor, and where StandBy's night look by room light isn't far off. */
internal const val ROOM_DARK_LUX = 5f
/** A room with its lights on, or by a window. */
internal const val ROOM_BRIGHT_LUX = 200f
private const val ROOM_STEPS = 10
/** Still a light to see the table by. */
private const val ROOM_DIMMEST = .35f
private const val ROOM_WARMTH = .35f
private const val ROOM_SETTLES_MS = 1_500L
/** Slow enough that nobody sees it move. */
internal const val ROOM_FADE_MS = 4_000
