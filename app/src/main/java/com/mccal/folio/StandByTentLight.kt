package com.mccal.folio

import android.app.Activity
import android.graphics.Bitmap
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.NumberFormat
import kotlin.math.abs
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
 *
 * So the light has to ask for both screens before Android calls the phone a tent. It calls it that only on its side, so upright there is
 * time and sideways there is not: a Fold8's hinge says 0, 90 or 180 and nothing between, and by "90" a sideways fold is a tent already.
 * Motion is the only earlier sign an ordinary app gets. An open phone with Home in front is watched, and both screens are asked for as
 * soon as it is turned on its side with its inside tipping away ([tentMayCome]), whether or not StandBy was on. In a laptop or book pose,
 * or with the lamp on, StandBy has them ready already. Once there they are kept while the phone turns over, through a reading that says
 * otherwise ([TentTurn]). A phone opened straight from shut into a tent can't: Android keeps its inside off, and the lamp button says so.
 */

/**
 * Which way the inner screen faces: [down] to the table ([insideFacesDown]), and [still] once the phone has been set down like that.
 * [near] is a phone that may be about to ([tentMayCome]), and [bent] one that isn't open flat. [rotation] is how the cover has to be drawn
 * to stand upright ([uprightRotation]).
 */
internal data class TableSide(val down: Boolean = false, val still: Boolean = false, val near: Boolean = false, val bent: Boolean = false,
    val rotation: Int? = null)

/**
 * Whether Home should watch for a tent to light the table under, before StandBy is on: only the open phone's Home, in front, with a way
 * into StandBy that a tent has ([ways]) and the power for the light. Once it was closed by hand it stays away until that is over.
 */
internal fun tentLightWatches(wanted: Boolean, ways: StandByWays, home: Boolean, onCover: Boolean, held: Boolean, charging: Boolean, battery: Int?): Boolean =
    wanted && home && !onCover && !held && tentLightHoldsScreen(charging, battery) &&
        (ways.halfOpen || ways.tent || ways.offCharger || (ways.charging && charging))

/**
 * Whether the phone stands with its inner screen facing the table, from gravity and the hinge. While both screens are on, Android
 * names that state instead of the pose, so [DeviceStateTent] can't say. Gravity is negative along the z axis when the inner screen
 * points down: a Fold8 in a tent read (-8.5, 0.2, -4.9). Flat on its face is not a tent, and neither is a phone opened flat.
 * [before] keeps a tent that is nearly upright from going back and forth.
 */
internal fun insideFacesDown(before: Boolean, x: Float, y: Float, z: Float, hinge: Float?): Boolean =
    (hinge == null || hinge <= TENT_HINGE_MAX) && hypot(x, y) >= TENT_LEAN && z <= if (before) TENT_LEAVES else TENT_BEGINS

/**
 * Whether a tent may be next: the phone is on its side, and its inside is upright or tipping away from whoever holds it. Open flat that is
 * how a phone is turned over before it is folded, and no way to look at it. Half open it can still face up, as a laptop
 * pose does before it is turned over. It only gets both screens ready: nothing is lit before [insideFacesDown]. Shut, asking is no use.
 */
internal fun tentMayCome(x: Float, z: Float, hinge: Float?): Boolean = hinge != null && hinge >= SHUT_HINGE && abs(x) >= ON_ITS_SIDE &&
    z <= if (hinge > TENT_HINGE_MAX) OPEN_TIPS_AWAY else HALF_OPEN_TIPS

/**
 * The readings while a phone folds and turns over, smoothed so a knock on the table isn't read as the phone turning. Turning it from
 * upright to its side passes through poses that are no tent (on its face, or straight up), and dropping both screens there loses them
 * for good, so each answer lasts a moment after the last reading that gave it. Opened flat, [TableSide.down] is over at once.
 */
internal class TentTurn {
    private val gravity = FloatArray(3)
    private var readings = 0
    private var downAt: Long? = null
    private var nearAt: Long? = null
    private var nearSince: Long? = null
    private var rotation: Int? = null

    fun add(x: Float, y: Float, z: Float, hinge: Float?, atMs: Long): TableSide {
        val now = floatArrayOf(x, y, z)
        for (i in 0..2) gravity[i] += (now[i] - gravity[i]) * if (readings == 0) 1f else GRAVITY_SMOOTHING
        readings++
        val bent = hinge == null || hinge <= TENT_HINGE_MAX
        if (insideFacesDown(downAt != null, gravity[0], gravity[1], gravity[2], hinge)) downAt = atMs
        else if (!bent || atMs - (downAt ?: atMs) > DOWN_LASTS_MS) downAt = null
        // Straight from the sensor: here the first sign counts, and a wrong one lights nothing.
        if (tentMayCome(x, z, hinge)) nearAt = atMs else if (atMs - (nearAt ?: atMs) > NEAR_LASTS_MS) nearAt = null
        // Held open like that and never folded, someone is lying down with it: the cover goes dark until the phone has been turned back.
        if (nearAt == null) nearSince = null else if (nearSince == null || bent) nearSince = atMs
        val near = atMs - (nearSince ?: atMs) <= NEAR_OPEN_MS
        rotation = uprightRotation(gravity[0], gravity[1], rotation)
        return TableSide(down = downAt != null, near = nearAt != null && near, bent = bent, rotation = rotation)
    }
}

private const val DOWN_LASTS_MS = 1_500L
private const val NEAR_LASTS_MS = 3_000L
private const val NEAR_OPEN_MS = 10_000L
private const val SHUT_HINGE = 45f
private const val OPEN_TIPS_AWAY = 1f
private const val HALF_OPEN_TIPS = 3f
private const val ON_ITS_SIDE = 5f
private const val TENT_HINGE_MAX = 150f
private const val TENT_LEAN = 4f
private const val TENT_BEGINS = -1.5f
private const val TENT_LEAVES = -.5f
private const val GRAVITY_SMOOTHING = .25f

/** Below this, a light off the charger lets the screen time out. StandBy off the charger needs the same to start. */
private const val TENT_LIGHT_MIN_BATTERY = 20

internal fun tentLightHoldsScreen(charging: Boolean, battery: Int?): Boolean = charging || battery == null || battery >= TENT_LIGHT_MIN_BATTERY

/**
 * When Android last said the phone stopped being a tent, or null. Heard also while Home is stopped: a phone stood up locked shows the lock
 * screen, not Home. Android only calls when the pose changes, so listening costs nothing.
 */
@Composable
internal fun rememberTentOver(activity: Activity?, want: Boolean): Long? {
    var over by remember { mutableStateOf<Long?>(null) }
    DisposableEffect(activity, want) {
        var tent = false
        val watcher = if (want && activity != null) DeviceStateWatcher(activity) { now ->
            if (tent && now != true) over = SystemClock.elapsedRealtime()
            tent = now == true
        }.also { it.start() } else null
        onDispose { watcher?.stop() }
    }
    return over
}

/**
 * True for a while once the phone is open after it stood as a tent, until [over] ([rememberTentOver]) or with its table [lit]. That is how
 * the light is started from a shut phone: Android turns the inside on only once it is open, and by the time it is folded back, however it
 * was held, both screens have to be on. With Home not [inFront] yet (the lock screen), the time starts when it is.
 */
@Composable
internal fun rememberOutOfTent(onCover: Boolean, over: Long?, lit: Boolean, inFront: Boolean, closed: Boolean = false, now: () -> Long = SystemClock::elapsedRealtime): Boolean {
    var used by remember { mutableStateOf<Long?>(null) }
    var wasLit by remember { mutableStateOf(false) }
    var since by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(onCover, over, lit, inFront, closed) {
        val stood = over != null && over != used && now() - over <= OPENS_WITHIN_MS
        when {
            lit -> wasLit = true
            // Closed by hand where it stood: the light is wanted again only once the phone has really left the tent.
            closed && !stood -> wasLit = false
            onCover -> { wasLit = false; since = null }
            inFront && (stood || wasLit) -> { used = over; wasLit = false; since = now() }
        }
    }
    LaunchedEffect(since) { if (since != null) { delay(OUT_OF_TENT_MS); since = null } }
    return since != null && !onCover
}

/** How long after the tent Home may come to the front: time to open the phone and unlock it. */
private const val OPENS_WITHIN_MS = 30_000L
/** Long enough to open the phone, turn it and fold it back. */
private const val OUT_OF_TENT_MS = 15_000L

/**
 * Whether the phone stands with its inside lighting the table, or about to. Its hinge may read shut there with the open screen still on,
 * which anywhere else is a hinge that is wrong ([FalseFoldGuard]).
 */
internal object TentStands { @Volatile var now = false }

/**
 * Whether the phone has been set down. StandBy waits two seconds, so it doesn't come on in a hand. A phone opened out of a tent and folded
 * back ([rememberOutOfTent]) is surely meant to be one again, so with `soon` it only has to stop moving: shutting it doesn't light it.
 */
internal class TentSetDown {
    private val usual = StillnessTracker()
    private val quick = StillnessTracker(windowMs = SOON_MS)

    fun add(x: Float, y: Float, z: Float, atMs: Long, soon: Boolean): Boolean {
        val still = usual.add(x, y, z, atMs).still
        return quick.add(x, y, z, atMs).still && soon || still
    }
}

private const val SOON_MS = 1_000L

/**
 * [TentTurn] while [watch]: only with Home in front on the open phone, or StandBy up. Motion is read slowly until the phone folds. The
 * hinge can't be what starts it, since it speaks too late for a tent on its side (see the top of this file). [soon] as in [TentSetDown].
 */
@Composable
internal fun rememberTableSide(activity: Activity?, watch: Boolean, soon: Boolean = false): TableSide {
    var side by remember { mutableStateOf(TableSide()) }
    val angle = remember { mutableStateOf<Float?>(null) }
    val turn = remember(activity, watch) { TentTurn() }
    val setDown = remember(activity, watch) { TentSetDown() }
    val soonNow by rememberUpdatedState(soon)
    DisposableEffect(activity, watch) {
        val sensors = activity?.getSystemService(SensorManager::class.java)
        val listener = hingeListener { angle.value = it }
        if (watch) sensors?.getDefaultSensor(Sensor.TYPE_HINGE_ANGLE)?.let { sensors.registerListener(listener, it, SensorManager.SENSOR_DELAY_UI) }
        onDispose { sensors?.unregisterListener(listener); angle.value = null; side = TableSide() }
    }
    val folded = (angle.value ?: 0f) <= TENT_HINGE_MAX
    DisposableEffect(activity, watch, folded) {
        val sensors = activity?.getSystemService(SensorManager::class.java)
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val at = event.timestamp / 1_000_000
                val still = setDown.add(event.values[0], event.values[1], event.values[2], at, soonNow)
                val now = turn.add(event.values[0], event.values[1], event.values[2], angle.value, at)
                side = now.copy(still = now.down && still)
            }
            override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
        }
        if (watch) sensors?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            ?.let { sensors.registerListener(listener, it, if (folded) SensorManager.SENSOR_DELAY_UI else SensorManager.SENSOR_DELAY_NORMAL) }
        onDispose { sensors?.unregisterListener(listener) }
    }
    return if (watch) side else TableSide()
}

/**
 * The light as its settings have it: [color] by day, and how much of it is [left], from 1 down to 0 once its time is up. [room] is how bright
 * the room is for a light that follows it ([roomLevel]), and [warms] whether its color does too: a color you picked stays as it is.
 */
internal data class TentLamp(val color: Color, val brightness: Float = 1f, val left: Float = 1f, val sunrise: Float = 0f, val room: Float = 1f,
    val warms: Boolean = false) {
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

/**
 * What [lamp] shows: its color by day, the [nightColor] kept dim at night, and the sunrise over both before an alarm. The night look is
 * made for a dark room already, so the room doesn't dim it a second time.
 */
internal fun tentLightShown(lamp: TentLamp, nightness: Float, nightColor: Color): Color {
    val day = if (lamp.warms) roomWarms(lamp.color, lamp.room) else lamp.color
    val steady = lerp(day, lerp(Color.Black, nightColor, TENT_LIGHT_AT_NIGHT), nightness)
    val room = roomDims(lamp.room + (1f - lamp.room) * nightness)
    return lerp(lerp(Color.Black, steady, lamp.brightness * lamp.left * room), FolioColors.StandBySunrise, lamp.sunrise)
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
    val setting = TweakOptions.value(mapOf(STANDBY2_ID to config.saved), STANDBY2_ID, "tentColor")
    val color = tentLightColor(setting, clock, album)
    return TentLamp(color, tentBrightness(config) / 100f, warms = color == tentLightColor("white", clock) || color == tentLightColor("warm", clock))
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
    /** Whether the light is on right now: not switched off here, and its time not up. Set by StandBy while the phone is a tent. */
    var lit by mutableStateOf(true)
    /** Switched off with the lamp button on the cover. It comes on again with the button, a slide, or the next tent. */
    var off by mutableStateOf(false)
        private set

    fun start() { from = percent; sliding = true; slides++; off = false }

    /** The lamp button: off, or on again with its time started over. */
    fun press() { if (lit) off = true else { off = false; slides++ } }

    /** Another tent begins with the light on. */
    fun reset() { off = false }

    /** The finger is [up] of the clock's height above where it started. True when that is another stop. */
    fun slide(up: Float): Boolean {
        val at = stops.indices.minByOrNull { kotlin.math.abs(stops[it] - from) } ?: return false
        val next = stops[(at + (up / TENT_SLIDE_ROOM * stops.lastIndex).roundToInt()).coerceIn(stops.indices)]
        return (next != percent).also { percent = next }
    }

    fun end() { sliding = false; if (percent != from) onSave(percent) }

    /** For a screen reader, which moves it without a finger on the clock. */
    fun set(next: Int) { slides++; off = false; if (next != percent) { percent = next; onSave(next) } }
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
 * The lamp while [on], from StandBy 2's settings. Its time starts over each time the phone is put down as a [tent], the charger goes in
 * or out, and a finger slides on the clock ([TentDimmer.slides]), which also brings back a light that had turned itself off.
 */
@Composable
internal fun rememberTentLamp(on: Boolean, config: StandByEffectiveConfig, charging: Boolean, dimmer: TentDimmer, tent: Boolean = false): TentLamp {
    val context = LocalContext.current
    val minutes = tentLightMinutes(TweakOptions.value(mapOf(STANDBY2_ID to config.saved), STANDBY2_ID, "tentOff").toIntOrNull() ?: 0, charging)
    // Full again in the same frame the light is asked for, so a light that ran out last time isn't read as out the moment it comes back.
    var left by remember(on, tent, minutes, dimmer.slides) { mutableFloatStateOf(1f) }
    LaunchedEffect(on, tent, minutes, dimmer.slides) {
        left = 1f
        val since = SystemClock.elapsedRealtime()
        while (on && minutes > 0 && left > 0f) { delay(1_000); left = tentLightLeft(SystemClock.elapsedRealtime() - since, minutes) }
    }
    val tick by rememberMinuteTick()
    val ringing = IslandListenerService.ringing.collectAsStateWithLifecycle().value.takeIf { on }
    val sunrise = rememberStandBySunrise(on && config.sunriseBeforeAlarm, tick, remember(tick, on) { if (on) UpNext.nextAlarm(context) else null }, ringing)
    val follows = tentFollowsRoom(config)
    val room = rememberRoomStep(on && follows)
    return tentLampOf(config, rememberAlbumLight(on && tentFollowsAlbum(config)))
        .copy(left = if (dimmer.off) 0f else left, sunrise = sunrise, brightness = dimmer.percent / 100f, room = if (follows) room else 1f)
}

/**
 * The lamp button on StandBy's clock. With [dimmer] the inside of a tent is lit, and it switches that light off and on. Without it [onAsk]
 * makes the inner screen the light where StandBy is on it ([ScreenLamp]), or says why there is none.
 */
@Composable
internal fun TentLampButton(dimmer: TentDimmer?, tint: Color, onAsk: () -> Unit) {
    val lit = dimmer?.lit == true
    StandByCornerButton(if (lit) Icons.Rounded.Lightbulb else Icons.Outlined.Lightbulb, stringResource(R.string.standby2_part_light), tint,
        (if (dimmer != null) Modifier.toggleable(lit, role = Role.Switch) { dimmer.press() } else Modifier.clickable(role = Role.Button, onClick = onAsk)).testTag("standby-tent-lamp"))
}

/**
 * The whole inner screen as a lamp: one even, steady color. Another song's color and another brightness always arrive as a fade, also
 * with Reduce Motion: a screen this large that jumped from one color to the next would flash the room (WCAG 2.3.1).
 */
@Composable
internal fun TentLight(lamp: TentLamp, night: Boolean, nightColor: Color, reduceMotion: Boolean, modifier: Modifier = Modifier) {
    val nightness by lightFadesTo(if (night) 1f else 0f, NIGHT_COMES_MS)
    val sunrise by lightFadesTo(lamp.sunrise, SUNRISE_FADE_MS)
    val color by lightFadesTo(lamp.color, TENT_COLOR_MS)
    val brightness by lightFadesTo(lamp.brightness, TENT_DIM_MS)
    val room by lightFadesTo(lamp.room, ROOM_FADE_MS)
    // It goes a little every second, and all of it can come back at once.
    val left by lightFadesTo(lamp.left, TENT_BACK_MS)
    // Coming on, it opens from the fold. Only from dark: a light that is still going out just comes back.
    val open = remember { Animatable(if (reduceMotion) 1f else 0f) }
    LaunchedEffect(lamp.lit) {
        if (!lamp.lit || reduceMotion) return@LaunchedEffect
        if (left < LIGHT_IS_OUT) open.snapTo(0f)
        open.animateTo(1f, tween(TENT_OPENS_MS, easing = LinearOutSlowInEasing))
    }
    val hinge = LocalHinge.current
    Canvas(modifier.fillMaxSize().background(Color.Black)) {
        val vertical = hinge?.vertical ?: true
        val fold = if (hinge == null) .5f else (hinge.startPx + hinge.endPx) / 2f / (if (vertical) size.width else size.height)
        val shown = tentLightShown(lamp.copy(color = color, brightness = brightness, left = left, sunrise = sunrise, room = room), nightness, nightColor)
        lightFromFold(shown, open.value, fold.coerceIn(0f, 1f), vertical)
    }
}

private const val TENT_OPENS_MS = 1_200
private const val LIGHT_IS_OUT = .05f
private const val TENT_COLOR_MS = 2_000
private const val TENT_DIM_MS = 350
private const val TENT_BACK_MS = 1_000
