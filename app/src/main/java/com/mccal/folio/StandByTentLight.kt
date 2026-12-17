package com.mccal.folio

import android.app.Activity
import android.graphics.Bitmap
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.NumberFormat
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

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

/** Off the charger "Never" still ends, so a light left on in a tent doesn't run the battery down. */
private const val TENT_LIGHT_OFF_CHARGER_MINUTES = 30

/** After how many minutes the light turns off, set to [setting] (0 is never). */
internal fun tentLightMinutes(setting: Int, charging: Boolean): Int = if (setting <= 0 && !charging) TENT_LIGHT_OFF_CHARGER_MINUTES else setting

/** How much of the light is left [onForMs] after it came on, when it turns off after [minutes]. 0 minutes is never. */
internal fun tentLightLeft(onForMs: Long, minutes: Int): Float =
    if (minutes <= 0) 1f else ((minutes * 60_000L - onForMs).toFloat() / TENT_LIGHT_FADE_MS).coerceIn(0f, 1f)

/**
 * The setting's color. "clock" is the tent clock's own, and a white clock gets a warm light, like a lamp's bulb. "album" is the color of
 * the song that is playing ([rememberAlbumLight]), and the clock's when there is none.
 */
internal fun tentLightColor(setting: String, clock: String, album: Color? = null): Color = when (setting) {
    TENT_ALBUM -> album ?: tentLightColor("clock", clock)
    "clock" -> if (standByClockColor(clock) == FolioColors.StandByWhite) tentLightColor("warm", clock) else standByClockColor(clock)
    "warm" -> lerp(FolioColors.StandByWhite, FolioColors.StandByAmber, .35f)
    else -> standByClockColor(setting)
}

/** The light color that follows the music. */
internal const val TENT_ALBUM = "album"

/**
 * The color an album cover gives the light: the one that covers the most of it and isn't a gray, made bright enough to light a table
 * (how bright the light is has a setting of its own). Null for a cover in black and white.
 */
internal fun albumLight(pixels: IntArray): Color? = backgroundSuggestions(pixels, ALBUM_COLORS).map(::rgbToHsl)
    .firstOrNull { (_, saturation, lightness) -> saturation >= .25f && lightness in .12f.. .92f }
    ?.let { (hue, saturation, lightness) -> Color(hslToRgb(hue, saturation.coerceAtMost(.9f), lightness.coerceIn(.55f, .75f))) }

private const val ALBUM_COLORS = 5
private const val ALBUM_SIDE = 32

/** [albumLight] of the song that is playing while [want], or null. Players stop for a moment between songs, so a color stays a little. */
@Composable
internal fun rememberAlbumLight(want: Boolean): Color? {
    val art = IslandListenerService.media.collectAsStateWithLifecycle().value?.takeIf { want && it.playing }?.art
    var color by remember { mutableStateOf<Color?>(null) }
    LaunchedEffect(art, want) {
        if (art == null && want) delay(ALBUM_STAYS_MS)
        color = art?.let { withContext(Dispatchers.Default) { albumLight(smallPixels(it)) } }
    }
    return color
}

private const val ALBUM_STAYS_MS = 4_000L

private fun smallPixels(art: Bitmap): IntArray = runCatching {
    val small = Bitmap.createScaledBitmap(art, ALBUM_SIDE, ALBUM_SIDE, true).let { if (it.config == Bitmap.Config.HARDWARE) it.copy(Bitmap.Config.ARGB_8888, false) else it }
    IntArray(ALBUM_SIDE * ALBUM_SIDE).also { small.getPixels(it, 0, ALBUM_SIDE, 0, 0, ALBUM_SIDE, ALBUM_SIDE) }
}.getOrDefault(IntArray(0))

/** What [lamp] shows: its color by day, the [nightColor] kept dim at night, and the sunrise over both before an alarm. */
internal fun tentLightShown(lamp: TentLamp, nightness: Float, nightColor: Color): Color {
    val steady = lerp(lamp.color, lerp(Color.Black, nightColor, TENT_LIGHT_AT_NIGHT), nightness)
    return lerp(lerp(Color.Black, steady, lamp.brightness * lamp.left), FolioColors.StandBySunrise, lamp.sunrise)
}

private const val TENT_LIGHT_AT_NIGHT = .45f

internal fun tentLightOn(config: StandByEffectiveConfig): Boolean = TweakOptions.on(mapOf(STANDBY2_ID to config.saved), STANDBY2_ID, "tentLight")

internal fun tentFollowsAlbum(config: StandByEffectiveConfig): Boolean =
    TweakOptions.value(mapOf(STANDBY2_ID to config.saved), STANDBY2_ID, "tentColor") == TENT_ALBUM

private fun tentBrightness(config: StandByEffectiveConfig): Int =
    TweakOptions.value(mapOf(STANDBY2_ID to config.saved), STANDBY2_ID, "tentBrightness").toIntOrNull() ?: 100

/** The light as it is set, with none of its time gone, while a song with the color [album] plays. */
internal fun tentLampOf(config: StandByEffectiveConfig, album: Color? = null): TentLamp {
    val clock = StandByProfiles.style(config.saved, StandByPosture.TENT, config.clockLook, config.clockColor).color
    return TentLamp(tentLightColor(TweakOptions.value(mapOf(STANDBY2_ID to config.saved), STANDBY2_ID, "tentColor"), clock, album), tentBrightness(config) / 100f)
}

/**
 * The light's brightness, changed by sliding a finger up or down on the tent's clock. It stops at the same [stops] as the slider in
 * Settings, and [onSave] gets the one it was left at.
 */
internal class TentDimmer(val stops: List<Int>, saved: Int, private val onSave: (Int) -> Unit) {
    var percent by mutableIntStateOf(saved)
    var sliding by mutableStateOf(false)
        private set
    /** How many slides there have been, so one too quick to be seen as [sliding] still counts. */
    var slides by mutableIntStateOf(0)
        private set
    private var from = saved

    fun start() { from = percent; sliding = true; slides++ }

    /** The finger is [up] of the clock's height above where it started. True when that is another stop. */
    fun slide(up: Float): Boolean {
        val at = stops.indices.minByOrNull { kotlin.math.abs(stops[it] - from) } ?: return false
        val next = stops[(at + (up / TENT_SLIDE_ROOM * stops.lastIndex).roundToInt()).coerceIn(stops.indices)]
        return (next != percent).also { percent = next }
    }

    fun end() { sliding = false; if (percent != from) onSave(percent) }

    /** For a screen reader, which moves it without a finger on the clock. */
    fun set(next: Int) { slides++; if (next != percent) { percent = next; onSave(next) } }
}

/** How much of the clock's height a finger goes through from the dimmest light to the brightest. */
private const val TENT_SLIDE_ROOM = .6f

/** The light's [TentDimmer], on the cover of a tent whose light is on. */
internal val LocalTentDimmer = staticCompositionLocalOf<TentDimmer?> { null }

@Composable
internal fun rememberTentDimmer(config: StandByEffectiveConfig): TentDimmer {
    val context = LocalContext.current
    val saved = tentBrightness(config)
    val dimmer = remember(context) {
        val stops = TweakOptions.of(STANDBY2_ID).filterIsInstance<TweakOption.Choice>().first { it.id == "tentBrightness" }.choices.mapNotNull { it.first.toIntOrNull() }
        TentDimmer(stops, saved) { FolioSettingsBridge.changeTweakOptions(context, STANDBY2_ID, mapOf("tentBrightness" to it.toString())) }
    }
    LaunchedEffect(saved) { if (!dimmer.sliding) dimmer.percent = saved }
    return dimmer
}

/** Sliding up or down here moves [dimmer]. A tap and a hold still reach what is under it. */
@Composable
internal fun Modifier.slidesLight(dimmer: TentDimmer): Modifier {
    val haptic = LocalHapticFeedback.current
    val says = stringResource(R.string.standby2_tent_brightness_now, NumberFormat.getPercentInstance().format(dimmer.percent / 100.0))
    return pointerInput(dimmer) {
        var up = 0f
        detectVerticalDragGestures(onDragStart = { up = 0f; dimmer.start() }, onDragEnd = dimmer::end, onDragCancel = dimmer::end) { change, amount ->
            change.consume()
            up -= amount
            if (dimmer.slide(up / size.height.coerceAtLeast(1))) haptic.perform(FolioHaptic.Step)
        }
    }.semantics {
        stateDescription = says
        progressBarRangeInfo = ProgressBarRangeInfo(dimmer.stops.indexOf(dimmer.percent).toFloat(), 0f..dimmer.stops.lastIndex.toFloat(), dimmer.stops.size - 2)
        setProgress { at -> dimmer.set(dimmer.stops[at.roundToInt().coerceIn(dimmer.stops.indices)]); true }
    }
}

/**
 * The lamp while [on], from StandBy 2's settings. Its time starts over each time the phone is put down as a tent, the charger goes in
 * or out, and a finger slides on the clock ([slides]), which also brings back a light that had turned itself off.
 */
@Composable
internal fun rememberTentLamp(on: Boolean, config: StandByEffectiveConfig, charging: Boolean, slides: Int): TentLamp {
    val context = LocalContext.current
    val minutes = tentLightMinutes(TweakOptions.value(mapOf(STANDBY2_ID to config.saved), STANDBY2_ID, "tentOff").toIntOrNull() ?: 0, charging)
    var left by remember { mutableFloatStateOf(1f) }
    LaunchedEffect(on, minutes, slides) {
        left = 1f
        val since = SystemClock.elapsedRealtime()
        while (on && minutes > 0 && left > 0f) { delay(1_000); left = tentLightLeft(SystemClock.elapsedRealtime() - since, minutes) }
    }
    val tick by rememberMinuteTick()
    val ringing = IslandListenerService.ringing.collectAsStateWithLifecycle().value.takeIf { on }
    val sunrise = rememberStandBySunrise(on && config.sunriseBeforeAlarm, tick, remember(tick, on) { if (on) UpNext.nextAlarm(context) else null }, ringing)
    return tentLampOf(config, rememberAlbumLight(on && tentFollowsAlbum(config))).copy(left = left, sunrise = sunrise)
}

/**
 * The whole inner screen as a lamp: one even, steady color. Another song's color and another brightness always arrive as a fade, also
 * with Reduce Motion: a screen this large that jumped from one color to the next would flash the room (WCAG 2.3.1).
 */
@Composable
internal fun TentLight(lamp: TentLamp, night: Boolean, nightColor: Color, reduceMotion: Boolean, modifier: Modifier = Modifier) {
    val nightness by animateFloatAsState(if (night) 1f else 0f, FolioMotion.fade(reduceMotion, NIGHT_COMES_MS), label = "tent light night")
    val sunrise by animateFloatAsState(lamp.sunrise, FolioMotion.fade(reduceMotion, SUNRISE_FADE_MS), label = "tent light sunrise")
    val color by animateColorAsState(lamp.color, tween(TENT_COLOR_MS), label = "tent light color")
    val brightness by animateFloatAsState(lamp.brightness, tween(TENT_DIM_MS), label = "tent light brightness")
    // It goes a little every second, and all of it can come back at once.
    val left by animateFloatAsState(lamp.left, tween(TENT_BACK_MS), label = "tent light left")
    Box(modifier.fillMaxSize().background(tentLightShown(lamp.copy(color = color, brightness = brightness, left = left, sunrise = sunrise), nightness, nightColor)))
}

private const val TENT_COLOR_MS = 2_000
private const val TENT_DIM_MS = 350
private const val TENT_BACK_MS = 1_000
