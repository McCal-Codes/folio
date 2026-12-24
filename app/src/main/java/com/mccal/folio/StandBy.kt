package com.mccal.folio

import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCompositionContext
import androidx.compose.runtime.CompositionLocalProvider
import android.app.Activity
import android.app.Presentation
import android.os.Bundle
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.WindowManager
import android.graphics.drawable.ColorDrawable
import android.media.AudioAttributes
import android.media.AudioManager
import androidx.compose.material.icons.rounded.Call
import androidx.compose.ui.platform.ComposeView
import android.content.pm.ActivityInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseInQuad
import androidx.compose.animation.core.EaseOutQuad
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.ui.unit.IntSize
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.expandVertically
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.EnterTransition
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import androidx.compose.foundation.border
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Size
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

/**
 * Which way the fold runs while the phone is half open, or null when it is flat, closed or folded shut.
 *
 * Android calls a phone half open only near a right angle (Samsung: about 75° to 115°), and a laptop usually leans further
 * back than that: a Fold8 stood like one read 90° on the hinge, its middle step, while Android still said flat (15 Dec 2026).
 * So with [leaningToo] a fold Android calls flat also counts once the hinge is at its middle step and the phone has been set
 * down ([leaningHalfOpen]). The sensors run only while the fold is in this window and Android hasn't already answered.
 */
@Composable
internal fun rememberHalfOpenPose(activity: Activity, leaningToo: Boolean = true): FoldingFeature.Orientation? {
    val info by remember(activity) { WindowInfoTracker.getOrCreate(activity).windowLayoutInfo(activity) }
        .collectAsStateWithLifecycle(initialValue = null)
    val fold = info?.displayFeatures?.filterIsInstance<FoldingFeature>()?.firstOrNull()
    val reported = fold?.state == FoldingFeature.State.HALF_OPENED
    val started = LocalLifecycleOwner.current.lifecycle.currentStateAsState().value.isAtLeast(Lifecycle.State.STARTED)
    val leaning = rememberLeaningHalfOpen(activity, watch = leaningToo && started && fold != null && !reported)
    return fold?.takeIf { reported || leaning }?.orientation
}

/** Set down with the hinge halfway. Once it is, only the hinge ends it, so a tap or a bump on the table doesn't. */
internal fun leaningHalfOpen(before: Boolean, hingeHalfway: Boolean, still: Boolean): Boolean = hingeHalfway && (before || still)

/** The hinge sensor anywhere between nearly shut and nearly flat. A Fold8 says 90° for all of that. */
internal fun hingeIsHalfway(angle: Float?): Boolean = angle != null && angle in 30f..150f

@Composable
private fun rememberLeaningHalfOpen(activity: Activity, watch: Boolean): Boolean {
    var halfway by remember { mutableStateOf(false) }
    var leaning by remember { mutableStateOf(false) }
    DisposableEffect(watch) {
        val sensors = activity.getSystemService(SensorManager::class.java)
        val listener = hingeListener { halfway = hingeIsHalfway(it); leaning = leaningHalfOpen(leaning, halfway, still = false) }
        if (watch) sensors?.getDefaultSensor(Sensor.TYPE_HINGE_ANGLE)?.let { sensors.registerListener(listener, it, SensorManager.SENSOR_DELAY_NORMAL) }
        onDispose { sensors?.unregisterListener(listener); halfway = false; leaning = false }
    }
    // Motion is read only until the phone has settled, and more strictly than on a charger: a phone held half open in the
    // hand is being read, not set down.
    val settling = watch && halfway && !leaning
    DisposableEffect(settling) {
        val sensors = activity.getSystemService(SensorManager::class.java)
        val tracker = StillnessTracker(tolerance = LEANING_STILL)
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val still = tracker.add(event.values[0], event.values[1], event.values[2], event.timestamp / 1_000_000).still
                leaning = leaningHalfOpen(leaning, halfway, still)
            }
            override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
        }
        if (settling) sensors?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let { sensors.registerListener(listener, it, SensorManager.SENSOR_DELAY_NORMAL) }
        onDispose { sensors?.unregisterListener(listener) }
    }
    return watch && leaning
}

internal fun hingeListener(onAngle: (Float) -> Unit) = object : SensorEventListener {
    override fun onSensorChanged(event: SensorEvent) = onAngle(event.values[0])
    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
}

/** How much gravity may wander, in m/s², for a half-open phone to count as set down rather than held. */
internal const val LEANING_STILL = .2f

/** How StandBy came on. It decides the layout and what ends it. */
internal enum class StandByWay { HALF_OPEN, CHARGING, TENT }

/** The switches in Settings › Fold & Displays › StandBy. */
internal data class StandByWays(
    val halfOpen: Boolean,
    val charging: Boolean,
    val tent: Boolean,
    val offCharger: Boolean = false,
)

/** The ways that are on for this phone: the switches, the gates and whether it has a hinge, as Home works them out. */
internal fun standByWaysFrom(context: android.content.Context, state: LauncherState, chargingOpen: Boolean, standBy2Open: Boolean, onCover: Boolean): StandByWays {
    val offered = standByWaysOffered(hasHinge(context), chargingOpen)
    val config = resolveStandByConfig(state, standBy2Open, onCover = onCover)
    return StandByWays(
        halfOpen = StandByWay.HALF_OPEN in offered && state.standBy,
        charging = StandByWay.CHARGING in offered && state.standByCharging,
        tent = StandByWay.TENT in offered && state.standByTent,
        offCharger = config.activePackage && config.offCharger)
}

/**
 * What the phone is doing, as far as an app can tell. [hingeHalfway] is the public hinge sensor at its middle step: a
 * Galaxy Z Fold8 gives apps only 0°, 90° and 180° ([HingeTracker]). [onCover] means Folio's window is phone-sized.
 */
internal data class StandBySignals(
    val halfOpen: Boolean = false,
    val plugged: Boolean = false,
    val sideways: Boolean = false,
    val still: Boolean = false,
    val hingeHalfway: Boolean = false,
    val onCover: Boolean = false,
    /** Android's own device state says tent (true) or something else (false); null when the phone does not say, then [hingeHalfway] decides. */
    val tentState: Boolean? = null,
    val batteryLevel: Int? = null,
    /** A phone that folds across its short side ([FlipPhone]). Its tent stands upright, where a Fold's lies on its side. */
    val flip: Boolean = false,
    /** Set down at an angle the person taught StandBy ([StandAngles]). It stands in for [sideways], on a charger and off it. */
    val onStand: Boolean = false,
) {
    /** Set down the way StandBy starts by itself: on its side, or on a stand it was taught. */
    val propped: Boolean get() = sideways || onStand
}

/**
 * Whether StandBy should be on, and why, or null.
 *
 * iPhone's own rule, charging, on its side and still, is the one that works in any pose. On the Fold8 the posture a
 * tent really is (TENT) isn't open to apps, and a narrow tent reads 0° on the hinge, the same as closed (measured on
 * the phone, 1 Oct 2026). So the laptop pose comes from the inner screen ([rememberHalfOpenPose]). A tent off the
 * charger needs Folio on the cover and the phone to say tent: Android's device state when it reports one (a Fold8 does,
 * [DeviceStateTent]), otherwise the hinge at its middle step. Pass `still = true` to ask whether a way is
 * ready apart from the phone settling: dismissing StandBy holds until that changes, not until the next tap jiggles it.
 */
internal fun standByWay(ways: StandByWays, s: StandBySignals): StandByWay? = when {
    ways.halfOpen && s.halfOpen -> StandByWay.HALF_OPEN
    ways.charging && s.plugged && s.propped && s.still -> StandByWay.CHARGING
    ways.offCharger && !s.plugged && s.propped && s.still && (s.batteryLevel == null || s.batteryLevel >= 20) -> StandByWay.CHARGING
    ways.tent && s.onCover && !s.halfOpen && (s.tentState ?: s.hingeHalfway) && (s.sideways || s.flip) && s.still -> StandByWay.TENT
    else -> null
}

/**
 * Whether a video is playing, so StandBy should not come on by itself over it. Home is on screen beside a video in
 * split screen, a pop-up window or picture-in-picture, and a phone propped up to watch has StandBy's pose.
 * [musicActive] is `AudioManager.isMusicActive` (something is playing right now) and [contentTypes] are the
 * `AudioAttributes` content types of the players Android lists; neither needs a permission. Music alone never holds
 * StandBy back, since StandBy shows Now Playing.
 */
internal fun standByVideoPlaying(musicActive: Boolean, contentTypes: Collection<Int>): Boolean =
    musicActive && AudioAttributes.CONTENT_TYPE_MOVIE in contentTypes

private fun standByVideoPlaying(context: android.content.Context): Boolean = runCatching {
    val audio = context.getSystemService(AudioManager::class.java) ?: return false
    standByVideoPlaying(audio.isMusicActive, audio.activePlaybackConfigurations.map { it.audioAttributes.contentType })
}.getOrDefault(false)

/** Gravity mostly along the phone's x axis, on its side, and every recent reading close to it, still. */
internal data class MotionState(val sideways: Boolean = false, val still: Boolean = false, val onStand: Boolean = false)

/**
 * On its side and still, from accelerometer readings.
 *
 * Sideways is gravity mostly along the phone's x axis, as nightstand (MIT) tests it, so it holds whether or not the
 * screen turned with the phone, and up to about 60° of lean on a stand. Still is every reading of the last [windowMs]
 * within [tolerance] of their average, which nightstand and StandBy-Android don't check: a phone held sideways on a
 * cable hasn't been set down. A taught stand ([stands]) asks for the steadier [LEANING_STILL] first, since a phone is often
 * held upright to read; after that only a change of angle ends it.
 */
internal class StillnessTracker(private val windowMs: Long = 2_500, private val tolerance: Float = .6f, private val stands: List<StandAngle> = emptyList()) {
    /** [at] stays a Long: a Float counts in steps of a quarter second once a phone has been on for 25 days. */
    private class Reading(val x: Float, val y: Float, val z: Float, val at: Long)

    private val samples = ArrayDeque<Reading>()
    private var onStand = false

    /** The way gravity pulled over the last [windowMs], or null before the first reading. */
    var average: StandAngle? = null; private set

    fun add(x: Float, y: Float, z: Float, timeMs: Long): MotionState {
        samples.addLast(Reading(x, y, z, timeMs))
        while (samples.size > 1 && timeMs - samples.first().at > windowMs) samples.removeFirst()
        val n = samples.size
        val mx = samples.sumOf { it.x.toDouble() }.toFloat() / n
        val my = samples.sumOf { it.y.toDouble() }.toFloat() / n
        val mz = samples.sumOf { it.z.toDouble() }.toFloat() / n
        fun settled(within: Float) = timeMs - samples.first().at >= windowMs * .8 && samples.all {
            val dx = it.x - mx; val dy = it.y - my; val dz = it.z - mz
            dx * dx + dy * dy + dz * dz <= within * within
        }
        average = StandAngle.of(mx, my, mz)
        onStand = stands.isNotEmpty() && StandAngles.on(stands, average, already = onStand) && (onStand || settled(LEANING_STILL))
        return MotionState(sideways = kotlin.math.abs(mx) >= SIDEWAYS_GRAVITY && kotlin.math.abs(mx) > 2 * kotlin.math.abs(my),
            still = settled(tolerance), onStand = onStand)
    }
}

/**
 * The signals [standByWay] needs. Motion and the hinge are watched only while Home is started and a way that needs
 * them could begin: a charger in for "charging", the tent switch on with Folio on the cover. The laptop pose
 * is worked out apart from these ([rememberHalfOpenPose]).
 */
@Composable
internal fun rememberStandBySignals(activity: Activity, ways: StandByWays, plugged: Boolean, halfOpen: Boolean, batteryLevel: Int? = null,
    stands: List<StandAngle> = emptyList()): StandBySignals {
    val onCover = !LocalConfiguration.current.fitsRegularHomeLayout()
    val started = LocalLifecycleOwner.current.lifecycle.currentStateAsState().value.isAtLeast(Lifecycle.State.STARTED)
    val wantMotion = started && ((ways.charging && plugged) || ways.offCharger || (ways.tent && onCover))
    // The phone's own word for the pose, while a tent could begin. Null until it speaks, or for good when it cannot.
    var tentState by remember { mutableStateOf<Boolean?>(null) }
    // It also picks the layout, so it is asked for whichever way could begin: a tent on a charger is still a tent.
    val wantTentState = started && onCover && (ways.tent || (ways.charging && plugged) || ways.offCharger)
    DisposableEffect(wantTentState) {
        val watcher = if (wantTentState) DeviceStateWatcher(activity) { tentState = it }.also { it.start() } else null
        onDispose { watcher?.stop(); tentState = null }
    }
    // The hinge sensor is only the way back for a phone that does not report the pose.
    val wantHinge = wantTentState && tentState == null
    var motion by remember { mutableStateOf(MotionState()) }
    var hinge by remember { mutableStateOf<Float?>(null) }
    DisposableEffect(wantMotion, wantHinge, stands) {
        val sensors = activity.getSystemService(SensorManager::class.java)
        val tracker = StillnessTracker(stands = stands)
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                when (event.sensor.type) {
                    Sensor.TYPE_ACCELEROMETER ->
                        motion = tracker.add(event.values[0], event.values[1], event.values[2], event.timestamp / 1_000_000)
                    Sensor.TYPE_HINGE_ANGLE -> hinge = event.values[0]
                }
            }
            override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
        }
        if (wantMotion) sensors?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            ?.let { sensors.registerListener(listener, it, SensorManager.SENSOR_DELAY_NORMAL) }
        if (wantHinge) sensors?.getDefaultSensor(Sensor.TYPE_HINGE_ANGLE)
            ?.let { sensors.registerListener(listener, it, SensorManager.SENSOR_DELAY_NORMAL) }
        onDispose { sensors?.unregisterListener(listener); motion = MotionState(); hinge = null }
    }
    return StandBySignals(halfOpen = halfOpen, plugged = plugged, sideways = motion.sideways, still = motion.still,
        hingeHalfway = hingeIsHalfway(hinge), onCover = onCover, tentState = tentState, batteryLevel = batteryLevel,
        flip = rememberFlipPhone(activity, halfOpen && onCover), onStand = motion.onStand)
}

/**
 * iPhone-style StandBy for a phone set down half-open: a big clock, date, next alarm, battery and
 * now playing. Dim red at night. Tap anywhere or open the phone flat to leave.
 */
@OptIn(androidx.window.core.ExperimentalWindowApi::class)
@Composable
internal fun StandByOverlay(way: StandByWay?, ready: Boolean, pose: FoldingFeature.Orientation?, blocked: Boolean, status: DeviceStatus,
    onShowing: (Boolean) -> Unit = {}, config: StandByEffectiveConfig = StandByEffectiveConfig.LEGACY_0_6_9,
    signals: StandBySignals = StandBySignals(), ways: StandByWays = StandByWays(halfOpen = false, charging = false, tent = false),
    paused: Boolean = false) {
    var active by remember { mutableStateOf(false) }
    var dismissed by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf<StandByWay?>(null) }
    // Started on a taught stand that doesn't lie on its side: decided as it comes on, so picking the phone up can't turn it.
    var upright by remember { mutableStateOf(false) }
    val uprightNow by rememberUpdatedState(signals.onStand && !signals.sideways)
    // Stillness only decides when StandBy comes on. Once up it stays while its way is ready (still plugged in, still
    // sideways, still half-open), so a bump doesn't hide it; and dismissing holds until then too, so the jiggle of the
    // tap that dismissed it can't bring it straight back.
    // Turned over into a tent while both screens are on, StandBy stays: the inside lights the table and the cover has the clock. Its way
    // in is gone by then (nothing is half open), so it lasts as long as the pose. Leaving it holds until the phone is picked up.
    val activity = androidx.activity.compose.LocalActivity.current
    val cover = remember { mutableStateOf(false) }
    var leftTent by remember { mutableStateOf(false) }
    val wantTent = config.activePackage && tentLightOn(config)
    // Before StandBy is on, an open phone being folded into a tent is seen coming, since a tent can't ask for both screens any more.
    val watching = !active && tentLightWatches(wantTent, ways, home = homeIsInFront(), onCover = signals.onCover, held = dismissed || blocked,
        charging = status.charging, battery = status.battery)
    // Out of a tent the phone was shut before, the inside can light only if it is opened flat and folded back: it is ready at once.
    var litNow by remember { mutableStateOf(false) }
    val fromTent = rememberOutOfTent(signals.onCover, rememberTentOver(activity, wantTent), litNow, homeIsInFront(), closed = dismissed)
    // Closing StandBy holds for the pose it was closed in. Opened out of that tent, the phone may be meant as a lamp again.
    LaunchedEffect(fromTent) { if (fromTent) dismissed = false }
    val table = rememberTableSide(activity, watch = watching || (active && wantTent && !signals.onCover) || (active && cover.value) || leftTent,
        soon = fromTent)
    val insideDown = table.down
    // Both screens are asked for as the phone is turned on its side: once Android calls it a tent they are refused.
    val tentComing = watching && (insideDown || table.near || fromTent)
    val tentLight = active && cover.value && insideDown && wantTent
    androidx.compose.runtime.SideEffect { litNow = tentLight }
    val tentStands = cover.value && insideDown && wantTent
    DisposableEffect(tentStands) { TentStands.now = tentStands; onDispose { TentStands.now = false } }
    if (activity != null && DevBuild.isDevApp(activity)) TentLightRecorder(activity, config, ways, status, TentLightMoment(onCover = signals.onCover,
        active = active, watching = watching, blocked = blocked, dismissed = dismissed, table = table, fromTent = fromTent, bothOn = cover.value, lit = tentLight))
    val dimmer = rememberTentDimmer(config)
    // Outside a tent the lamp button makes the inner screen the light (StandByScreenLamp.kt).
    var screenLamp by remember { mutableStateOf(false) }
    val lamp = rememberTentLamp(tentLight || screenLamp, config, status.charging, dimmer, tent = tentLight)
    androidx.compose.runtime.SideEffect { dimmer.lit = lamp.lit }
    LaunchedEffect(tentLight) { dimmer.reset() }
    LaunchedEffect(leftTent, insideDown) { if (!insideDown) leftTent = false }
    // Between a laptop pose and a tent nothing is half open and nothing faces the table yet. With both screens on, StandBy waits for it.
    // Opened flat it makes way for Home at once; both screens stay ready a little longer ([tentComing]).
    val turning = active && wantTent && cover.value && table.bent
    LaunchedEffect(ready, tentLight, leftTent, turning) {
        if (ready || tentLight) return@LaunchedEffect
        if (turning) delay(TENT_TURN_MS)
        active = false
        if (!leftTent) dismissed = false
    }
    val leave = { leftTent = tentLight; active = false; dismissed = true }
    // Folio Dev's pause (StandByPause) takes StandBy down however it came on, the tent's lamp included, and leaves nothing held:
    // once it ends, StandBy comes back the usual way.
    LaunchedEffect(paused) { if (paused) { active = false; leftTent = false; dismissed = false } }
    val context = LocalContext.current
    LaunchedEffect(way, blocked) {
        if (way == null || blocked || dismissed || active) return@LaunchedEffect
        delay(ENTER_DELAY_MS) // only after the phone has been set down, not while folding through
        // A video beside Home (split screen, pop-up, picture-in-picture) keeps the screen: StandBy waits until it stops.
        while (standByVideoPlaying(context)) delay(VIDEO_RECHECK_MS)
        shown = way
        upright = uprightNow
        active = true
    }
    // Both screens are on and the phone has been set down as a tent: StandBy comes on as it does from a laptop pose.
    val tentSet = watching && insideDown && cover.value && table.still
    LaunchedEffect(tentSet) {
        if (!tentSet) return@LaunchedEffect
        while (standByVideoPlaying(context)) delay(VIDEO_RECHECK_MS)
        shown = StandByWay.HALF_OPEN
        upright = false
        active = true
    }
    LaunchedEffect(way, active) {
        if (active && way != null) {
            shown = way
        }
    }
    val view = LocalView.current
    val awake = active && if (tentLight || screenLamp) lamp.lit && tentLightHoldsScreen(status.charging, status.battery) else standByHoldsScreen(shown, status.charging)
    DisposableEffect(awake) { view.keepScreenOn = awake; onDispose { view.keepScreenOn = false } }
    // On the cover, StandBy is sideways even when Home doesn't turn (auto-rotate off): ask for landscape while it's up.
    // Android honors that below 600 dp; the inner screen has the fold to lay out by instead. A stand that holds the phone
    // upright keeps it upright.
    // A tent on the cover lies on its side however StandBy came on (the tent itself, a charger, or a laptop pose folded on), so it turns
    // too. Whether a stand holds it upright is decided again as the tent begins: a stand taught for another pose says nothing here.
    val coverTent = signals.onCover && !signals.flip && (shown == StandByWay.TENT || (signals.tentState ?: signals.hingeHalfway))
    LaunchedEffect(coverTent) { if (coverTent) upright = uprightNow }
    val turn = standByTurnsSideways(active, shown, upright, coverTent)
    DisposableEffect(turn) {
        val before = activity?.requestedOrientation
        if (turn) activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        onDispose { if (turn && before != null) activity.requestedOrientation = before }
    }
    // Black behind StandBy while it is up. Home's window is Folio's blue-gray (#567587) when no system wallpaper shows,
    // and any frame where StandBy's own black isn't drawn yet (a turn, a relayout as the charger goes in) showed it
    // sweeping in behind the night face (beta 9 QA; WCAG 2.3.1).
    DisposableEffect(active, activity) {
        val window = activity?.window
        val before = window?.decorView?.background
        if (active) window?.setBackgroundDrawable(ColorDrawable(android.graphics.Color.BLACK))
        onDispose { if (active) window?.setBackgroundDrawable(before) }
    }
    BackHandler(active) { leave() }
    // Home keeps everything else off StandBy while it's up (MainActivity: the island, the headphones card, the setup reminder).
    DisposableEffect(active) { onShowing(active); onDispose { if (active) onShowing(false) } }

    val displayManager = remember(activity) { activity?.getSystemService(android.content.Context.DISPLAY_SERVICE) as? DisplayManager }
    val currentDisplayId = activity?.display?.displayId ?: Display.DEFAULT_DISPLAY
    val otherDisplay = remember(displayManager, currentDisplayId, active) {
        if (active) {
            glowDisplay(displayManager, currentDisplayId)
        } else null
    }

    val tick by rememberMinuteTick()
    val scheduleNight = rememberNightByHours(config, tick)
    val roomDark = rememberRoomLightNight(
        enabled = config.activePackage && config.nightMode == StandByNightMode.ROOM_LIGHT,
        initialNight = scheduleNight,
    )
    val ambientNight = resolveStandByNight(config.nightMode, scheduleNight = scheduleNight, roomDark = roomDark)
    val ambientClockInk = if (ambientNight) standByNightPalette(config.nightColor).clock else standByClockColor(config.clockColor)
    // The glow rests while Battery Saver is on, the phone is hot or a camera is open (CoverGlowRest.kt).
    val glowRests = rememberCoverGlowRests(listening = active && config.activePackage && config.ambientLamp)
    val wantAmbient = config.activePackage && config.ambientLamp && !glowRests

    val reduceMotion = LocalReduceMotion.current
    DisposableEffect(otherDisplay, active, ambientClockInk, ambientNight, wantAmbient, config.steadyClock, reduceMotion) {
        var presentation: StandByAmbientPresentation? = null
        if (active && wantAmbient && otherDisplay != null && activity != null) {
            try {
                presentation = StandByAmbientPresentation(activity, otherDisplay, ambientClockInk, ambientNight, config.steadyClock, reduceMotion).apply { show() }
            } catch (_: Exception) {
                presentation = null
            }
        }
        onDispose {
            try { presentation?.dismiss() } catch (_: Exception) {}
            presentation = null
        }
    }

    val cfg = LocalConfiguration.current
    val hinge = LocalHinge.current
    val posture = resolveStandByPosture(
        StandByPostureSignals(
            widthDp = cfg.screenWidthDp.toFloat(),
            heightDp = cfg.screenHeightDp.toFloat(),
            classScale = cfg.classScale,
            way = shown ?: way,
            halfOpenVerticalCrease = pose?.let { it == FoldingFeature.Orientation.VERTICAL },
            hingeSpansPx = hinge?.spans.orEmpty(),
            hingeHalfway = signals.hingeHalfway,
            tentState = signals.tentState,
            sidewaysGravity = signals.sideways,
            flip = signals.flip,
        )
    )
    val lampOffered = screenLampOffered(active, wantTent, innerLit = tentLight, folds = rememberPhoneFolds(), onCover = signals.onCover)
    // StandBy gone or on the cover, a tent lit inside, or its time up: the clock is back, and the next press starts a new light.
    LaunchedEffect(lampOffered, screenLamp, lamp.lit) { if (screenLamp && (!lampOffered || !lamp.lit)) screenLamp = false }
    val (dx, dy) = rememberBurnInOffset(tick)
    val enterTransition = if (reduceMotion) androidx.compose.animation.EnterTransition.None else fadeIn(tween(StandBySafetyCaps.ENTER_FADE_MS))
    val exitTransition = if (reduceMotion) androidx.compose.animation.ExitTransition.None else fadeOut(tween(StandBySafetyCaps.EXIT_FADE_MS))

    val dismissModifier = if (config.tapEmptySpaceCloses) {
        Modifier.clickable(remember { MutableInteractionSource() }, null) { leave() }
    } else {
        Modifier.keepTouches()
    }
    val pressed = remember(active) { mutableStateOf(emptySet<String>()) }
    val face = @Composable { at: StandByPosture, inside: Modifier ->
        Box(Modifier.fillMaxSize().background(Color.Black).then(dismissModifier)) {
            StandByFace(
                status = status,
                posture = at,
                modifier = Modifier.fillMaxSize().then(inside).offset(dx, dy),
                config = config,
                locked = false,
                onDismiss = leave,
                onRingPress = { pressed.value = pressed.value + it },
            )
        }
    }
    val lightScreen = remember(dimmer) { { dimmer.reset(); screenLamp = true } }
    AnimatedVisibility(active, enter = enterTransition, exit = exitTransition) {
        // A ringing alarm or call is part of StandBy: the same face goes over Android's own pop-up for it, unless it ignores its buttons.
        val alarm = IslandListenerService.ringing.collectAsStateWithLifecycle().value?.key
        val call = IslandListenerService.activity.collectAsStateWithLifecycle().value as? IslandActivity.Call
        val ringing = if (config.activePackage && !tentLight) standByRingsOnTop(alarm, call) else null
        // A ringing alarm or call has its buttons on the clock, so the light makes way for it.
        val lampShows = screenLamp && lampOffered && ringing == null
        // Someone in Folio's settings hasn't left StandBy alone.
        CompositionLocalProvider(LocalStandByCovered provides blocked, LocalScreenLamp provides lightScreen.takeIf { lampOffered }) {
            // Under the light nothing of the clock is there for a screen reader either.
            face(posture, if (lampShows) Modifier.safeDrawingPadding().clearAndSetSemantics { } else Modifier.safeDrawingPadding())
        }
        // Over the face rather than instead of it, so a clock being edited is still there when the phone comes back up. It keeps the
        // table's touches to itself.
        LightLayer(tentLight) {
            TentLight(lamp, ambientNight, standByNightPalette(config.nightColor).clock, reduceMotion, Modifier.keepTouches())
        }
        val ignored = rememberAlarmIgnored(ringing, pressed)
        BackHandler(lampShows) { screenLamp = false }
        FullBrightness(lampShows && !ambientNight, activity)
        ScreenLamp(lampShows, lamp, dimmer, ambientNight, standByNightPalette(config.nightColor).clock, reduceMotion) { screenLamp = false }
        StandByOnTop(rememberStandByOnTop(active, homeIsResumed(), ringing != null && !ignored)) { insets -> face(posture, Modifier.padding(insets)) }
    }

    // The cover glows in a laptop or book pose. Folded straight into a tent it never does, so the clock fades in from black.
    var glowing by remember { mutableStateOf(false) }
    LaunchedEffect(active, insideDown) { if (!active) glowing = false else if (!insideDown) glowing = true }
    // A laptop or book pose and a lit lamp have both screens ready, since turned over into a tent the phone can't ask any more.
    val readyForTent = wantTent && (insideDown || turning || screenLamp || fromTent || (pose != null && !signals.onCover && tentLightHoldsScreen(status.charging, status.battery)))
    StandByOtherScreen((active && (wantAmbient || readyForTent)) || tentComing, activity, onUp = { cover.value = it }) { context ->
        Crossfade(tentLight, animationSpec = FolioMotion.fade(reduceMotion, POSTURE_FADE_MS), label = "cover in a tent") { clock ->
            // The cover has no crease of its own to lay out around.
            if (clock) CompositionLocalProvider(LocalHinge provides null, LocalTentDimmer provides dimmer) { TentTurned(table.rotation) { face(StandByPosture.TENT, Modifier) } }
            else if (glowing && wantAmbient) AmbientScreenGlow(ambientClockInk, ambientNight, config.steadyClock, reduceMotion)
            else Box(Modifier.fillMaxSize().background(Color.Black))
        }
    }
}

/**
 * Keeps [content] on the cover while [want] and Android allows it there. The rear screen has one presentation at a time, and Home's
 * dual-screen fold asks for the same one: StandBy claims it here (ending the fold's, if one is up) and gives it back when it is no
 * longer wanted, closing its own session rather than leaving it to Android. One session lasts throughout, whatever it shows: in a
 * tent Android would not start another. [onUp] says when the cover has it.
 */
@OptIn(androidx.window.core.ExperimentalWindowApi::class)
@Composable
internal fun StandByOtherScreen(want: Boolean, activity: Activity?, onUp: (Boolean) -> Unit, content: @Composable (android.content.Context) -> Unit) {
    val shown by rememberUpdatedState(content)
    val parent = rememberCompositionContext()
    val controller = remember(activity) {
        if (activity != null) runCatching { androidx.window.area.WindowAreaController.getOrCreate() }.getOrNull() else null
    }
    // Another app in front ends the session, and Android says the cover is free again while Home can't have it yet. Home back, it is asked anew.
    var up by remember { mutableStateOf(false) }
    var round by remember { mutableIntStateOf(0) }
    var away by remember { mutableStateOf(false) }
    val inFront = homeIsInFront()
    LaunchedEffect(inFront) { if (!inFront) away = true else if (away) { away = false; if (!up) round++ } }
    LaunchedEffect(want, activity, controller, round) {
        if (!want || activity == null || controller == null) return@LaunchedEffect
        val glow = StandByRearGlow(parent, { up = it; onUp(it) }) { shown(it) }
        var told: String? = null
        TentLightLog.add("Both screens wanted") // english-only
        try {
            controller.windowAreaInfos.collect { infos ->
                val rearInfo = infos.firstOrNull { it.type == androidx.window.area.WindowAreaInfo.Type.TYPE_REAR_FACING }
                val capability = rearInfo?.getCapability(androidx.window.area.WindowAreaCapability.Operation.OPERATION_PRESENT_ON_AREA)
                val says = capability?.status?.toString()?.substringAfterLast('_') ?: "nothing"
                if (says != told) { told = says; TentLightLog.add("Both screens are $says") } // english-only
                // A fold's preview has the cover for a moment: ending it frees the cover, and Android then says so here.
                if (RearPresentation.current == RearPresentation.Holder.FOLD) RearPresentation.claim(RearPresentation.Holder.STANDBY)
                if (capability != null && capability.status == androidx.window.area.WindowAreaCapability.Status.WINDOW_AREA_STATUS_AVAILABLE &&
                    RearPresentation.claim(RearPresentation.Holder.STANDBY)) {
                    val executor = androidx.core.content.ContextCompat.getMainExecutor(activity)
                    glow.ask { controller.presentContentOnWindowArea(rearInfo.token, activity, executor, glow) }
                }
            }
        } catch (_: Throwable) {
        } finally {
            TentLightLog.add("Both screens no longer wanted") // english-only
            glow.close()
            RearPresentation.release(RearPresentation.Holder.STANDBY)
        }
    }
}

/**
 * StandBy's glow on the cover screen while the phone stands half open. Android starts the session some time after it is asked for,
 * and the cover may be gone by then: folding a laptop pose on into a tent takes it away, and showing a window on it throws
 * ("the specified display can not be found", a crash on a Fold8, 15 Dec 2026). The glow is an extra, so it gives up quietly.
 */
@OptIn(androidx.window.core.ExperimentalWindowApi::class)
internal class StandByRearGlow(
    private val parent: androidx.compose.runtime.CompositionContext? = null,
    private val onUp: (Boolean) -> Unit = {},
    private val content: @Composable (android.content.Context) -> Unit,
) : androidx.window.area.WindowAreaPresentationSessionCallback {
    // A window on the rear display has no activity behind it, so the glow brings its own lifecycle
    // (without one, Compose throws "ViewTreeLifecycleOwner not found" when the view attaches).
    private var owner: OverlayOwner? = null
    private var session: androidx.window.area.WindowAreaSessionPresenter? = null
    private var closed = false
    private var asked = false
    private var asks = 0

    /**
     * Asks Android for the cover, once at a time. A Fold8 says the cover is free twice in a row and throws at a second ask
     * ("one is already active"), which used to end the session the first one got. A session that keeps ending is let go.
     */
    fun ask(present: () -> Unit) {
        if (asked || asks >= MAX_ASKS) return
        asked = true; asks++
        TentLightLog.add("Asked, try $asks") // english-only
        try { present() } catch (e: RuntimeException) { asked = false; TentLightLog.add("Refused: ${e.message}") } // english-only
    }

    override fun onSessionStarted(session: androidx.window.area.WindowAreaSessionPresenter) {
        this.session = session
        TentLightLog.add(if (closed) "Both screens came on too late" else "Both screens came on") // english-only
        if (closed) return end() // StandBy ended while Android was still starting it
        val glowOwner = OverlayOwner().also { it.start(); owner = it }
        caught("StandBy's cover glow") { // english-only
            session.setContentView(ComposeView(session.context).apply {
                setViewTreeLifecycleOwner(glowOwner)
                setViewTreeSavedStateRegistryOwner(glowOwner)
                this@StandByRearGlow.parent?.let { setParentCompositionContext(it) }
                setContent { content(session.context) }
            })
            onUp(true)
        }.onFailure { end() }
    }

    override fun onSessionEnded(t: Throwable?) { TentLightLog.add("Android ended both screens${t?.message?.let { ": $it" } ?: ""}"); session = null; end() } // english-only
    override fun onContainerVisibilityChanged(isVisible: Boolean) = Unit

    /** StandBy no longer wants the glow: a session that is up closes, and one still on its way closes as it arrives. */
    fun close() { closed = true; end() }

    private fun end() {
        val ending = session
        session = null
        owner?.stop(); owner = null
        asked = false
        onUp(false)
        runCatching { ending?.close() }
    }

    private companion object { const val MAX_ASKS = 4 }
}

/**
 * Whether StandBy asks for landscape: the cover's StandBy lies on its side, except the laptop pose (the inner screen has the fold to lay
 * out by) and a stand that holds the phone [upright]. A tent on the cover ([coverTent]) always lies on its side, also when StandBy came
 * on another way: the tent's own path into StandBy marks it as the laptop pose, since that is where the phone started.
 */
internal fun standByTurnsSideways(active: Boolean, shown: StandByWay?, upright: Boolean, coverTent: Boolean): Boolean =
    active && !upright && (coverTent || shown != StandByWay.HALF_OPEN)

/**
 * Whether StandBy holds the screen on. Only the laptop pose off the charger does, as it always has. On a charger the
 * screen follows its timeout, so the phone locks as usual: with Folio StandBy chosen as the screen saver Android then
 * carries StandBy on over the lock screen, and without it the screen turns off. A tent off the charger follows the
 * timeout too, rather than draining the battery.
 */
internal fun standByHoldsScreen(shown: StandByWay?, charging: Boolean): Boolean = shown == StandByWay.HALF_OPEN && !charging

/**
 * Whether this phone folds, from the hinge sensor Android lists for it: a capability, not a list of models. The laptop
 * and tent ways need a hinge; charging on its side and the screen saver work on any phone.
 */
internal fun hasHinge(context: android.content.Context): Boolean =
    context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_SENSOR_HINGE_ANGLE)

/** The ways Settings offers, in its order: the fold's two only with a hinge, the charger's once its gate is open. */
internal fun standByWaysOffered(hinge: Boolean, chargingOpen: Boolean): List<StandByWay> = buildList {
    if (hinge) add(StandByWay.HALF_OPEN)
    if (chargingOpen) add(StandByWay.CHARGING)
    if (hinge && chargingOpen) add(StandByWay.TENT)
}

/**
 * How strong the secondary night text is drawn. At night the soft ink dimmed to .5 to .7 fell to about 2.3:1 on black;
 * at this strength every night palette reaches 4.5:1 on black and on its card (WCAG 1.4.3). By day the dim stays as asked.
 */
internal const val STANDBY_NIGHT_SOFT_TEXT_ALPHA = .98f
internal fun standByNightTextAlpha(night: Boolean, day: Float): Float = if (night) STANDBY_NIGHT_SOFT_TEXT_ALPHA else day

internal data class StandByNightPalette(
    val clock: Color,
    val text: Color,
    val soft: Color,
    val card: Color,
)

internal fun standByNightPalette(nightColor: String): StandByNightPalette = when (nightColor) {
    "amber" -> StandByNightPalette(
        clock = Color(0xFFCC7A00L),
        text = Color(0xFFFFB340L),
        soft = Color(0xFFFFA01CL),
        card = Color(0xFF1F1404L),
    )
    "blue" -> StandByNightPalette(
        clock = Color(0xFF2563EBL),
        text = Color(0xFF60A5FAL),
        soft = Color(0xFF3B82F6L),
        card = Color(0xFF050B1FL),
    )
    else -> StandByNightPalette(
        clock = FolioColors.StandByNight,
        text = FolioColors.StandByNightText,
        soft = FolioColors.StandByNightSoft,
        card = FolioColors.StandByNightCard,
    )
}

internal data class StandByColorSwatch(val id: String, val color: Color, val nameRes: Int)

internal val STANDBY_CLOCK_COLORS = listOf(
    StandByColorSwatch("white", FolioColors.StandByWhite, R.string.standby2_color_white),
    StandByColorSwatch("amber", FolioColors.StandByAmber, R.string.standby2_color_amber),
    StandByColorSwatch("cyan", FolioColors.StandByBlue, R.string.standby2_color_blue),
    StandByColorSwatch("coral", FolioColors.StandByCoral, R.string.standby2_color_coral),
    StandByColorSwatch("mint", FolioColors.StandByMint, R.string.standby2_color_mint),
    StandByColorSwatch("purple", FolioColors.StandByPurple, R.string.standby2_color_purple),
)

/** How long the clock takes to change color with the song, slow enough that it never reads as a blink. */
private const val ALBUM_FADES_MS = 900

/** The color saved as [name]: one of [STANDBY_CLOCK_COLORS], or any color as "#RRGGBB", lightened if it would be lost on black. */
internal fun standByClockColor(name: String): Color = when (name.lowercase()) {
    "amber" -> FolioColors.StandByAmber
    "cyan" -> FolioColors.StandByBlue
    "coral" -> FolioColors.StandByCoral
    "mint" -> FolioColors.StandByMint
    "purple" -> FolioColors.StandByPurple
    else -> parseHex(name)?.let { Color(nudgeStandByColorOnBlack(it)) } ?: FolioColors.StandByWhite
}

internal val STANDBY_CLOCK_STYLES = listOf(
    StandByClockLook.THIN to R.string.standby2_clock_thin,
    StandByClockLook.BOLD to R.string.standby2_clock_bold,
    StandByClockLook.ANALOG to R.string.standby2_clock_analog,
    StandByClockLook.NUMERALS to R.string.standby2_clock_numerals,
    StandByClockLook.FLIP to R.string.standby2_clock_flip,
    StandByClockLook.WORLD to R.string.standby2_clock_world,
    StandByClockLook.STACK to R.string.standby2_clock_stack,
    StandByClockLook.WORDS to R.string.standby2_clock_words,
    StandByClockLook.NEON to R.string.standby2_clock_neon,
    StandByClockLook.SOLAR to R.string.standby2_clock_solar,
    StandByClockLook.NIXIE to R.string.standby2_clock_nixie,
    StandByClockLook.MINIMAL to R.string.standby2_clock_minimal,
)

/** Moves of the second hand in a second, like a mechanical watch. It used to move with every frame, up to 120 a second, all day. */
internal const val SECOND_HAND_BEATS = 8

/** How long the laptop pose's large player ignores touches, so setting the phone down presses nothing. */
internal const val SETTLE_MS = 1_000L

/** Where the second hand is at [millis], in degrees, on its last whole beat. */
internal fun secondHandAngle(millis: Long): Float = (millis % 60_000) * SECOND_HAND_BEATS / 1000 * (6f / SECOND_HAND_BEATS)

/** Milliseconds from [millis] to the second hand's next beat. */
internal fun untilNextBeat(millis: Long): Long = (1000L / SECOND_HAND_BEATS).let { it - millis % it }

/**
 * The second hand's angle by day, or null where a clock shows none: at night and with Reduce Motion nothing wakes the screen.
 * Read it only while drawing, so a beat redraws the dial and nothing else. The frame wait stops it while StandBy is out of sight.
 */
@Composable
internal fun rememberSecondHand(night: Boolean): State<Float>? {
    if (night || LocalReduceMotion.current) return null
    val angle = remember { mutableFloatStateOf(secondHandAngle(System.currentTimeMillis())) }
    LaunchedEffect(Unit) {
        while (isActive) {
            withFrameMillis { angle.floatValue = secondHandAngle(System.currentTimeMillis()) }
            delay(untilNextBeat(System.currentTimeMillis()))
        }
    }
    return angle
}

/**
 * Soft 6-second radial greeting glow on docking / activation (SetDown inspired).
 * Smoothly rises over 1.8s and gently fades away over 4.2s.
 */
@Composable
internal fun StandByStartGlow(color: Color, enabled: Boolean) {
    if (!enabled) return
    val reduceMotion = LocalReduceMotion.current
    if (reduceMotion) return
    val glowAlpha = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        glowAlpha.animateTo(0.25f, tween(1800, easing = EaseOutQuad))
        glowAlpha.animateTo(0f, tween(4200, easing = EaseInQuad))
    }
    if (glowAlpha.value > 0.001f) {
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind {
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(color.copy(alpha = glowAlpha.value), Color.Transparent),
                            center = center,
                            radius = size.maxDimension * 0.7f,
                        )
                    )
                }
        )
    }
}

/**
 * Burn-in protection offset (`docs/plan-standby-2.md` §0 & §7): a slow 1.5 s glide between minute steps
 * ([StandBySafetyCaps.BURN_IN_GLIDE_MS]), or an instant cut when [LocalReduceMotion] is enabled.
 */
@Composable
internal fun rememberBurnInOffset(tick: Long): Pair<androidx.compose.ui.unit.Dp, androidx.compose.ui.unit.Dp> {
    val reduceMotion = LocalReduceMotion.current
    val (rawX, rawY) = burnInShift(tick)
    val spec = if (reduceMotion) snap<androidx.compose.ui.unit.Dp>() else tween(StandBySafetyCaps.BURN_IN_GLIDE_MS)
    val dx by animateDpAsState(targetValue = rawX.dp, animationSpec = spec, label = "burnInX")
    val dy by animateDpAsState(targetValue = rawY.dp, animationSpec = spec, label = "burnInY")
    return dx to dy
}

/** How much of a new posture's layout is there at once; the rest fades in. */
private const val POSTURE_FADES_FROM = .6f

/**
 * Observes `Sensor.TYPE_LIGHT` via [RoomLightTracker] ONLY while [enabled] is true (`config.activePackage && config.nightMode ==
 * StandByNightMode.ROOM_LIGHT`) and Folio is on screen, on a phone with a light sensor. Home listens while StandBy waits to start;
 * with another app in front it stops, by the window's own lifecycle, as nothing recomposes once Home is out of sight.
 * Returns `null` when disabled or when no light sensor exists so [resolveStandByNight] falls back cleanly. It starts
 * from the last reading ([roomLightStartsNight]), so a dark room opens StandBy already dim.
 */
@Composable
internal fun rememberRoomLightNight(enabled: Boolean, initialNight: Boolean): Boolean? {
    val context = LocalContext.current
    // Start from the last reading Folio heard (Home's StandBy listens while it waits), so the first frame in a dark room
    // is already the night look instead of the schedule's look dimming once the sensor has spoken.
    val startNight = remember(enabled) { RoomLightMemory.startsNight(initialNight) }
    var roomDark by remember(enabled) { mutableStateOf(if (enabled) startNight else null) }
    LifecycleStartEffect(enabled) {
        if (!enabled) {
            roomDark = null
            return@LifecycleStartEffect onStopOrDispose {}
        }
        val sensors = context.getSystemService(SensorManager::class.java)
        val lightSensor = sensors?.getDefaultSensor(Sensor.TYPE_LIGHT)
        if (lightSensor == null) {
            roomDark = null
            return@LifecycleStartEffect onStopOrDispose {}
        }
        // Back from another app, the room may have changed: start again from the last reading, if it is recent.
        val tracker = RoomLightTracker(initialNight = RoomLightMemory.startsNight(initialNight))
        roomDark = tracker.isNight
        // A steady room sends no new reading, so the change that is waiting out its delay is asked again when the delay ends.
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        var lastLux = Float.NaN
        val recheck = object : Runnable {
            override fun run() {
                if (lastLux.isNaN()) return
                val now = android.os.SystemClock.elapsedRealtime()
                roomDark = tracker.onReading(lastLux, now)
                tracker.pendingRemainingMs(now)?.let { handler.postDelayed(this, it + 50L) }
            }
        }
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                if (event.sensor.type == Sensor.TYPE_LIGHT && event.values.isNotEmpty()) {
                    val nowElapsedMs = android.os.SystemClock.elapsedRealtime()
                    lastLux = event.values[0]
                    RoomLightMemory.heard(lastLux, nowElapsedMs)
                    roomDark = tracker.onReading(lastLux, nowElapsedMs)
                    handler.removeCallbacks(recheck)
                    tracker.pendingRemainingMs(nowElapsedMs)?.let { handler.postDelayed(recheck, it + 50L) }
                }
            }
            override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
        }
        sensors.registerListener(listener, lightSensor, SensorManager.SENSOR_DELAY_NORMAL)
        onStopOrDispose {
            sensors.unregisterListener(listener)
            handler.removeCallbacks(recheck)
            RoomLightMemory.stopped(android.os.SystemClock.elapsedRealtime())
        }
    }
    return roomDark
}

/**
 * The last room light reading in this process, for [roomLightStartsNight]. Not saved: a reading from before Folio
 * restarted says nothing about the room now. Touched only on the main thread, where the light listeners run.
 */
private object RoomLightMemory {
    var lux = Float.NaN
    /** When [lux] was last known to be current: its reading, or the moment the last listener stopped. */
    private var heardAtMs = -1L

    fun heard(lux: Float, atMs: Long) { this.lux = lux; heardAtMs = atMs }

    /** A listener that stops had heard nothing newer, so its last reading was the room until now. */
    fun stopped(atMs: Long) { if (!lux.isNaN()) heardAtMs = atMs }

    fun startsNight(scheduleNight: Boolean): Boolean =
        if (heardAtMs < 0L) scheduleNight
        else roomLightStartsNight(lux, android.os.SystemClock.elapsedRealtime() - heardAtMs, scheduleNight)
}

/** The clock and what's next, side by side or [stacked]; the same on Home and in the screen saver. */
@Composable
internal fun StandByFace(
    status: DeviceStatus,
    stacked: Boolean,
    modifier: Modifier = Modifier,
    config: StandByEffectiveConfig = StandByEffectiveConfig.LEGACY_0_6_9,
) {
    StandByFace(
        status = status,
        posture = if (stacked) StandByPosture.PORTRAIT else StandByPosture.LANDSCAPE,
        modifier = modifier,
        config = config,
    )
}

internal class StandByAmbientPresentation(
    context: android.content.Context,
    display: Display,
    private val clockColor: Color,
    private val night: Boolean,
    private val steady: Boolean = true,
    private val reduceMotion: Boolean = false,
) : Presentation(context, display) {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window?.apply {
            addFlags(
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
            )
            setBackgroundDrawable(ColorDrawable(android.graphics.Color.BLACK))
        }
        // A Presentation is a plain Dialog on another display: give the glow and its window a lifecycle of their own.
        val glowOwner = OverlayOwner().also { it.start(); owner = it }
        val composeView = ComposeView(context).apply {
            setContent {
                AmbientScreenGlow(clockColor, night, steady, reduceMotion)
            }
        }
        listOfNotNull(composeView, window?.decorView).forEach {
            it.setViewTreeLifecycleOwner(glowOwner)
            it.setViewTreeSavedStateRegistryOwner(glowOwner)
        }
        setContentView(composeView)
    }

    override fun onStop() {
        owner?.stop(); owner = null
        super.onStop()
    }

    private var owner: OverlayOwner? = null
}

/** True when StandBy keeps its clock and glow still (the default). Set from [StandByEffectiveConfig.steadyClock]. */
internal val LocalStandBySteady = staticCompositionLocalOf { true }

/**
 * The only place a StandBy loop may run (StandBySteadyGuardTest fails on any other `rememberInfiniteTransition`).
 * It returns the still value [rest] unless the "Keep the clock steady" switch is off, it is daytime and Reduce Motion
 * is off; only then does it ease between [from] and [to].
 */
@Composable
internal fun standByPulse(
    from: Float, to: Float, rest: Float, durationMs: Int, night: Boolean, label: String,
    easing: Easing = LinearEasing,
    steady: Boolean = LocalStandBySteady.current,
    reduceMotion: Boolean = LocalReduceMotion.current,
): State<Float> {
    if (steady || night || reduceMotion) return remember(rest) { mutableFloatStateOf(rest) }
    return rememberInfiniteTransition(label = label).animateFloat(
        initialValue = from,
        targetValue = to,
        animationSpec = infiniteRepeatable(animation = tween(durationMs, easing = easing), repeatMode = RepeatMode.Reverse),
        label = label,
    )
}

/** The glow on the cover in [accentColor], which at night is the night color StandBy is set to, and fainter. */
@Composable
internal fun AmbientScreenGlow(accentColor: Color, night: Boolean, steady: Boolean = true, reduceMotion: Boolean = false) {
    val breath by standByPulse(0.45f, 0.85f, rest = 0.65f, durationMs = 4000, night = night, label = "glow_intensity",
        easing = FastOutSlowInEasing, steady = steady, reduceMotion = reduceMotion)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val maxRadius = maxOf(size.width, size.height) * 0.75f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        accentColor.copy(alpha = if (night) 0.25f * breath else 0.45f * breath),
                        accentColor.copy(alpha = if (night) 0.08f * breath else 0.18f * breath),
                        Color.Transparent
                    ),
                    center = center,
                    radius = maxRadius
                ),
                center = center,
                radius = maxRadius
            )
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.NightsStay,
                contentDescription = null,
                tint = accentColor.copy(alpha = 0.4f * breath),
                modifier = Modifier.size(36.dp)
            )
            Text(
                text = stringResource(R.string.standby2_ambient_lamp),
                color = (if (night) accentColor else Color.White).copy(alpha = 0.3f * breath),
                fontSize = FolioType.GROUP_LABEL.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 2.sp
            )
        }
    }
}

/**
 * The 5-posture StandBy face (`BOOK`, `TABLETOP`, `TENT`, `LANDSCAPE`, `PORTRAIT`), shared between Home's
 * [StandByOverlay] and Android's [StandByScreenSaver].
 *
 * - `TABLETOP` (half-open horizontal crease): upper vertical half holds [BigClock] and [StandByStatusChips]
 *   (`FoldRole.INFO`, away from fingers); lower flat half holds [StandByCards] (`FoldRole.CONTROLS`, `ADP-13`).
 * - `BOOK`, `TENT`, `LANDSCAPE`: left half holds [BigClock], right half holds [StandByInfo] (with crease clearance on
 *   `BOOK`).
 * - `PORTRAIT`: top half holds [BigClock], bottom half holds [StandByInfo].
 */
@Composable
internal fun StandByFace(
    status: DeviceStatus,
    posture: StandByPosture,
    modifier: Modifier = Modifier,
    config: StandByEffectiveConfig = StandByEffectiveConfig.LEGACY_0_6_9,
    locked: Boolean = false,
    onDismiss: (() -> Unit)? = null,
    /** Gets the key of the ringing alarm or call when one of its buttons is pressed. */
    onRingPress: (String) -> Unit = {},
) {
    // A glance surface of fixed layout (the clock, the day header): it follows the font size only up to the glance cap, as Home's cards do.
    val density = LocalDensity.current
    CompositionLocalProvider(
        LocalStandBySteady provides config.steadyClock,
        LocalStandBySized provides config.activePackage,
        LocalStandByClockWords provides config.clockWords,
        LocalStandByRingPress provides onRingPress,
        LocalDensity provides androidx.compose.ui.unit.Density(density.density, minOf(density.fontScale, GLANCE_MAX_FONT_SCALE)),
    ) {
        StandByFaceContent(status, posture, modifier, config, locked, onDismiss, onRingPress)
    }
}

@Composable
private fun StandByFaceContent(
    status: DeviceStatus,
    posture: StandByPosture,
    modifier: Modifier,
    config: StandByEffectiveConfig,
    locked: Boolean,
    onDismiss: (() -> Unit)?,
    onRingPress: (String) -> Unit,
) {
    val context = LocalContext.current
    val tick by rememberMinuteTick()
    val now = displayNow(tick)
    val scheduleNight = rememberNightByHours(config, tick)
    val roomDark = rememberRoomLightNight(
        enabled = config.activePackage && config.nightMode == StandByNightMode.ROOM_LIGHT,
        initialNight = scheduleNight,
    )
    // What Done saved here. The screen saver can run without Home, and then no new [config] comes back to say so.
    var saved by remember(config.saved) { mutableStateOf(config.saved) }
    // Changes not saved yet, or null when the clock isn't being edited. Each one names its posture, so turning or folding the phone
    // keeps them without carrying one posture's clock into another: Done saves them all, and Cancel forgets them all.
    var draft by remember { mutableStateOf<Map<String, String>?>(null) }
    val editing = draft != null
    // While the clock is being edited it wears its day colors, since those are what is being chosen. The night look comes back
    // with Cancel, Done or the wait below, and the screen saver's own window stays dim throughout.
    val night = !editing && resolveStandByNight(config.nightMode, scheduleNight = scheduleNight, roomDark = roomDark)
    val palette = standByNightPalette(config.nightColor)

    val chosen = saved + draft.orEmpty()
    val style = StandByProfiles.style(chosen, posture, config.clockLook, config.clockColor)

    // At night the big clock stays a dim color, which is enough at its size; the smaller text uses brighter hues that
    // reach the 4.5:1 small text needs (it was 2.2:1), so the date, chips and cards stay readable in the dark.
    // StandBy 2 fades between the two: slowly into the night, and quickly back when a light comes on.
    val reduceMotion = LocalReduceMotion.current
    val nightness by animateFloatAsState(
        if (night) 1f else 0f,
        FolioMotion.fade(reduceMotion || !config.activePackage, if (night) NIGHT_COMES_MS else NIGHT_GOES_MS),
        label = "nightness",
    )
    fun dayOrNight(day: Color, dark: Color) = androidx.compose.ui.graphics.lerp(day, dark, nightness)
    // Afterglow's color for the clock, which fades from one song's to the next. While the clock is edited it wears its own.
    val album = rememberAlbumLight(config.clockFollowsAlbum)?.takeIf { !editing }
    val dayClockColor by androidx.compose.animation.animateColorAsState(album ?: standByClockColor(style.color),
        if (config.clockFollowsAlbum && !editing && !reduceMotion) androidx.compose.animation.core.tween(ALBUM_FADES_MS) else androidx.compose.animation.core.snap(), label = "clock color")
    val baseClockColor = dayOrNight(dayClockColor, palette.clock)
    val ink = dayOrNight(Color.White, palette.text)
    val soft = dayOrNight(Color.White.copy(alpha = .6f), palette.soft)
    val creasePadding = if (posture.hasCrease) FolioSpace.LARGE.dp else 0.dp

    // Ringing now: the half beside the clock becomes its Snooze and Stop, whatever else was there.
    val ringing = (if (config.activePackage) IslandListenerService.ringing.collectAsStateWithLifecycle().value else null)
        ?.takeUnless { locked && it.needsUnlock }
    val alarm = remember(tick) { UpNext.nextAlarm(context) }
    val nowMs = System.currentTimeMillis()
    val sunrise = rememberStandBySunrise(config.sunriseBeforeAlarm, tick, alarm, ringing)
    val sunriseProgress by androidx.compose.animation.core.animateFloatAsState(sunrise, FolioMotion.fade(LocalReduceMotion.current, SUNRISE_FADE_MS), label = "sunrise")

    val clockInk = if (sunriseProgress > 0f) androidx.compose.ui.graphics.lerp(baseClockColor, FolioColors.StandBySunrise, sunriseProgress) else baseClockColor

    // The screen saver's window has no activity behind it, so there may be no Back to hear: Cancel and Done leave there.
    SafeBackHandler(editing) { draft = null }
    // [locked] is how the screen saver says "may be showing over the lock screen", so there the lock itself is asked, and asked
    // again at every change: a phone can lock while its clock is being edited. A locked phone never changes its clock.
    fun canEditClock() = config.activePackage && !(locked && phoneIsLocked(context))
    val haptic = LocalHapticFeedback.current
    var unlockHint by remember { mutableStateOf(false) }
    val holdClock = {
        if (canEditClock()) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            StandByHoldHint.learned(context)
            draft = emptyMap()
        } else if (locked && phoneIsLocked(context)) {
            unlockHint = true
        }
    }
    // The phone locked while the clock was being edited: say so, or the controls would seem to close by themselves.
    val lockedOut = { draft = null; unlockHint = true }
    val pick = { change: Pair<String, String> -> if (canEditClock()) draft = draft.orEmpty() + change else lockedOut() }
    val swipeClock = { step: Int ->
        val at = STANDBY_CLOCK_STYLES.indexOfFirst { it.first == style.clock }
        pick(StandByProfiles.pickClock(posture, STANDBY_CLOCK_STYLES[(at + step).mod(STANDBY_CLOCK_STYLES.size)].first))
    }
    val done = {
        val changes = draft.orEmpty()
        if (changes.isEmpty() || canEditClock()) {
            if (changes.isNotEmpty()) {
                saved = saved + changes
                FolioSettingsBridge.changeTweakOptions(context, STANDBY2_ID, changes)
            }
            draft = null
        } else {
            lockedOut()
        }
    }
    LaunchedEffect(tick) { if (editing && !canEditClock()) lockedOut() }
    // Walked away from: the bright controls are not left on all night, and nothing half chosen is kept.
    LaunchedEffect(draft) { if (draft != null) { delay(EDIT_IDLE_MS); draft = null } }
    LaunchedEffect(unlockHint) { if (unlockHint) { delay(UNLOCK_HINT_MS); unlockHint = false } }

    // Night brightness 0 means "black until you touch it" (docs/plan-standby-2.md §3 & §7).
    var touchWakeTrigger by remember { mutableIntStateOf(0) }
    var touchAwake by remember { mutableStateOf(false) }
    LaunchedEffect(touchWakeTrigger, night, config.nightBrightnessPercent) {
        if (touchWakeTrigger > 0 && night && config.activePackage && config.nightBrightnessPercent == 0) {
            touchAwake = true
            delay(TOUCH_WAKE_HOLD_MS)
            touchAwake = false
        } else {
            touchAwake = false
        }
    }
    // A call that rings brings the light back too, so its buttons can be seen.
    val callRings = remember { IslandListenerService.activity.map { (it as? IslandActivity.Call)?.incoming == true }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(false).value && config.activePackage
    val effectiveNightPct = when {
        night && (ringing != null || callRings) -> ALARM_NIGHT_PERCENT
        night && config.activePackage && config.nightBrightnessPercent == 0 && touchAwake -> 60
        night && config.activePackage && sunriseProgress > 0f -> maxOf(config.nightBrightnessPercent, (sunriseProgress * 70).toInt())
        else -> config.nightBrightnessPercent
    }
    val nightDimAlpha = if (night && config.activePackage) (effectiveNightPct / 100f).coerceIn(0f, 1f) else 1f

    // Left alone for a while, the cards go away and a dim clock stays, or nothing does. Whatever needs an answer brings the light back.
    val touches = remember { StandByTouches() }
    val idle = rememberStandByIdle(config, busy = LocalStandByCovered.current || editing || ringing != null || callRings || sunriseProgress > 0f || unlockHint, posture, touches)
    val idleShare = animateFloatAsState(if (idle) 1f else 0f, FolioMotion.fade(reduceMotion, if (idle) NIGHT_COMES_MS else NIGHT_GOES_MS), label = "idle")
    val faceThere by remember { derivedStateOf { idleShare.value < 1f } }
    val morph = remember(config.idle, reduceMotion) { if (config.idle == StandByIdle.DIM && !reduceMotion) ClockMorph { idleShare.value } else null }
    val dimThere by remember { derivedStateOf { idleShare.value > 0f } }

    // Nothing on the clock shows that it can be held, so StandBy says so once each of the first few times it starts.
    var holdHint by remember { mutableStateOf(false) }
    var holdHintDone by remember { mutableStateOf(false) }
    val roomForHint = config.activePackage && !editing && !idle && ringing == null && !callRings && nightDimAlpha > 0f
    LaunchedEffect(roomForHint) {
        holdHint = false
        if (!roomForHint || holdHintDone) return@LaunchedEffect
        delay(HOLD_HINT_AFTER_MS)
        if (!canEditClock()) return@LaunchedEffect
        holdHintDone = true
        if (StandByHoldHint.take(context)) { holdHint = true; delay(HOLD_HINT_MS); holdHint = false }
    }
    val touchWakeModifier = if (night && config.activePackage && config.nightBrightnessPercent == 0) {
        Modifier.pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                touchWakeTrigger++
            }
        }
    } else {
        Modifier
    }
    // What is drawn follows [nightDimAlpha] with a fade. A touch, an alarm, the sunrise and the day bring the light back quickly.
    val dimsSlowly = night && !touchAwake && ringing == null && !callRings && sunriseProgress == 0f
    val shownAlpha by animateFloatAsState(nightDimAlpha, FolioMotion.fade(reduceMotion, if (dimsSlowly) NIGHT_COMES_MS else NIGHT_GOES_MS), label = "nightDim")
    // Another posture is another layout: it fades in, rather than everything jumping to a new place at once. Never from black, which
    // reads as the screen going off, and not at all while something rings, so Snooze and Answer are there throughout.
    val firstPosture = remember { posture }
    var turned by remember { mutableStateOf(false) }
    if (posture != firstPosture) turned = true
    val arrived = remember(posture) { androidx.compose.animation.core.Animatable(if (turned && config.activePackage && !reduceMotion && ringing == null && !callRings) POSTURE_FADES_FROM else 1f) }
    LaunchedEffect(arrived) { arrived.animateTo(1f, FolioMotion.fade(reduceMotion, POSTURE_FADE_MS)) }
    val dimmedModifier = modifier.then(touchWakeModifier).graphicsLayer { alpha = shownAlpha * arrived.value * (morph?.faceShown ?: (1f - idleShare.value)) }

    val sessionStartMs = remember { System.currentTimeMillis() }
    val lockScreenShowNotifs = remember(locked, tick) {
        if (!locked) true
        else runCatching { android.provider.Settings.Secure.getInt(context.contentResolver, "lock_screen_show_notifications", 1) != 0 }.getOrDefault(true)
    }
    val wantNotifs = config.activePackage && config.notifMode != StandByNotifMode.OFF && (!locked || lockScreenShowNotifs)
    val rawNotifs = if (wantNotifs) IslandListenerService.notifications.collectAsStateWithLifecycle().value else emptyList()
    val notifSummary = remember(rawNotifs, sessionStartMs, config.notifMode, locked, lockScreenShowNotifs, config.markTypes, config.hiddenPackages) {
        if (!wantNotifs || rawNotifs.isEmpty()) {
            StandByNotifSummary()
        } else {
            val needColors = config.notifMode == StandByNotifMode.COLORS
            val needTypes = config.notifMode == StandByNotifMode.TYPES
            // The marks say what is waiting, whenever it came. The count and the app colors say what is new since StandBy started.
            val since = if (needTypes) 0L else sessionStartMs
            val candidates = rawNotifs.mapNotNull { item ->
                if (item.postTime < since || item.ongoing || item.packageName in config.hiddenPackages) return@mapNotNull null
                if (item.importance != IMPORTANCE_UNKNOWN && item.importance < 3) return@mapNotNull null
                if (!item.canShowBadge || (locked && item.visibility == -1)) return@mapNotNull null
                val resolvedColor = if (!needColors) null else item.color ?: item.icon?.let { bmp ->
                    runCatching {
                        val w = bmp.width.coerceAtLeast(1)
                        val h = bmp.height.coerceAtLeast(1)
                        val step = maxOf(1, minOf(w, h) / 8)
                        val samples = mutableListOf<Int>()
                        var y = 0
                        while (y < h) {
                            var x = 0
                            while (x < w) {
                                samples.add(bmp.getPixel(x, y))
                                x += step
                            }
                            y += step
                        }
                        sampleStandByIconColor(samples.toIntArray())
                    }.getOrNull()
                }
                StandByNotifCandidate(
                    key = item.key,
                    packageName = item.packageName,
                    postTime = item.postTime,
                    color = resolvedColor,
                    ongoing = item.ongoing,
                    importance = item.importance,
                    canShowBadge = item.canShowBadge,
                    visibility = item.visibility,
                    silenced = item.silenced,
                    type = if (needTypes) StandByAppType.of(item, context.packageManager).takeIf { it in config.markTypes } else null,
                )
            }
            resolveStandByNotifications(
                items = candidates,
                sessionStartMs = since,
                mode = config.notifMode,
                locked = locked,
                lockScreenShowNotifs = lockScreenShowNotifs,
            )
        }
    }

    val cardBg = dayOrNight(FolioColors.SecondaryBackground, palette.card)

    // Every touch counts as someone being there, whatever it lands on. It goes on to what it was for.
    val wakesFace by rememberUpdatedState(idle)
    val noticesTouch = if (config.idle == StandByIdle.BRIGHT) Modifier else Modifier.pointerInput(touches) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            // The face that would have heard this isn't there: with Night brightness at 0 the same touch lights it as well.
            if (wakesFace) touchWakeTrigger++
            touches.touched()
        }
    }
    // What is waiting now, so that only a mark that comes later grows into its place.
    val news = remember { StandByNews() }
    androidx.compose.runtime.SideEffect { news.settle(notifSummary.types + notifSummary.dotColors) }
    CompositionLocalProvider(LocalStandByNews provides news.takeIf { config.activePackage }, LocalClockMorph provides morph) {
    BoxWithConstraints(Modifier.fillMaxSize().then(noticesTouch)) {
        // A Flip's cover screen is nearly square: side by side, each half would be too narrow for a clock.
        val squarish = maxWidth < maxHeight * SIDE_BY_SIDE_RATIO
        if (sunriseProgress > 0f) {
            StandBySunriseOverlay(sunriseProgress)
        }
        if (!night) {
            StandByStartGlow(color = clockInk, enabled = config.activePackage)
        }
        val hint = when { unlockHint -> StandByClockHint.UNLOCK; holdHint -> StandByClockHint.HOLD; else -> null }
        val clock = @Composable { half: Modifier ->
            BigClock(
                now = now,
                ink = clockInk,
                soft = soft,
                style = style,
                night = night,
                cardBg = cardBg,
                modifier = half,
                editing = editing,
                hint = hint.takeIf { posture != StandByPosture.TABLETOP },
                hintInk = ink,
                onHold = holdClock.takeIf { config.activePackage },
                onSwipe = swipeClock,
            )
        }
        // The half beside or below the clock: what it always shows, a ringing alarm, or the controls while the clock is being edited.
        val alarmPanel = @Composable { rings: RingingAlarm, half: Modifier ->
            StandByAlarmPanel(rings, locked, night, ink, soft, cardBg, half) { onRingPress(rings.key); IslandListenerService.alarmAction(context, rings, it) }
        }
        val otherHalf = @Composable { half: Modifier, alarm: RingingAlarm?, usual: @Composable () -> Unit ->
            Crossfade(alarm to editing, half, FolioMotion.fade(LocalReduceMotion.current, 200), label = "standByEdit") { (rings, controls) ->
                if (rings != null) {
                    alarmPanel(rings, Modifier.fillMaxSize())
                } else if (controls) {
                    val styleOf = { look: StandByClockLook ->
                        StandByProfiles.style(chosen + StandByProfiles.pickClock(posture, look), posture, config.clockLook, config.clockColor)
                    }
                    StandBySized(Modifier.fillMaxSize()) {
                        StandByEditPanel(posture, style, styleOf, pick, onCancel = { draft = null }, onDone = done, Modifier.fillMaxSize()) { look ->
                            StandByClockDrawing(look, now, standByClockColor(look.color), soft, night, cardBg)
                        }
                    }
                } else {
                    usual()
                }
            }
        }
        val ringFade = FolioMotion.fade(LocalReduceMotion.current, 200)
        // Not there at all while the dim clock is: nothing to press by accident, and no cards to keep up to date.
        if (faceThere) when (posture) {
            StandByPosture.TABLETOP -> Column(dimmedModifier) {
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(bottom = creasePadding)
                        .padding(horizontal = FolioSpace.XXL.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // The chips get their room first, so the clock has the same size and place whatever they show.
                    clock(Modifier.weight(1f, fill = editing).fillMaxWidth())
                    if (!editing) {
                        Spacer(Modifier.height(FolioSpace.MEDIUM.dp))
                        // This clock is only as tall as its digits, so a hint on it would cover the date: it takes the chips' place instead.
                        Box {
                            val chips by animateFloatAsState(if (hint == null) 1f else 0f, FolioMotion.fade(LocalReduceMotion.current, 200), label = "standByChips")
                            Box(Modifier.graphicsLayer { alpha = chips }) { StandByStatusChips(status, ink, soft, config.showChargingLine, keepRoom = true) }
                            Box(Modifier.matchParentSize().wrapContentSize(unbounded = true)) { StandByHintPill(hint, night, cardBg, ink) }
                        }
                    }
                }
                otherHalf(Modifier.weight(1f).fillMaxWidth().padding(top = creasePadding), ringing) {
                    StandByRoom(Modifier.fillMaxSize(), FolioSpace.MEDIUM) {
                        StandByCards(now, status, ink, soft, cardBg, night, config, notifSummary, locked, lockScreenShowNotifs, onDismiss, flatHalf = true)
                    }
                }
            }
            StandByPosture.BOOK, StandByPosture.TENT, StandByPosture.LANDSCAPE -> if (posture == StandByPosture.TENT && squarish) Column(dimmedModifier) {
                clock(Modifier.weight(1f).fillMaxWidth().padding(top = FolioSpace.LARGE.dp))
                otherHalf(Modifier.weight(1f).fillMaxWidth(), ringing) {
                    StandByInfo(now, status, ink, soft, cardBg, night, config, notifSummary, locked, lockScreenShowNotifs, onDismiss, Modifier.fillMaxSize())
                }
            } else AnimatedContent(
                ringing,
                transitionSpec = { fadeIn(ringFade) togetherWith fadeOut(ringFade) },
                contentKey = { it != null },
                label = "standByRinging",
            ) { rings ->
                // A ringing alarm goes under the clock on every face. An open book keeps both on one page, clear of the crease.
                if (rings != null && posture != StandByPosture.BOOK) Column(dimmedModifier) {
                    clock(Modifier.weight(1f).fillMaxWidth().padding(top = FolioSpace.LARGE.dp))
                    alarmPanel(rings, Modifier.weight(1f).fillMaxWidth())
                } else Row(dimmedModifier) {
                    Column(Modifier.weight(1f).fillMaxHeight().padding(end = creasePadding)) {
                        clock(Modifier.weight(1f).fillMaxWidth())
                        if (rings != null) alarmPanel(rings, Modifier.weight(1f).fillMaxWidth())
                    }
                    otherHalf(Modifier.weight(1f).fillMaxHeight().padding(start = creasePadding), null) {
                        StandByInfo(now, status, ink, soft, cardBg, night, config, notifSummary, locked, lockScreenShowNotifs, onDismiss, Modifier.fillMaxSize())
                    }
                }
            }
            StandByPosture.PORTRAIT -> Column(dimmedModifier) {
                clock(Modifier.weight(1f).fillMaxWidth())
                otherHalf(Modifier.weight(1f).fillMaxWidth(), ringing) {
                    StandByInfo(now, status, ink, soft, cardBg, night, config, notifSummary, locked, lockScreenShowNotifs, onDismiss, Modifier.fillMaxSize())
                }
            }
        }
        if (dimThere && config.idle == StandByIdle.DIM) {
            val media = if (config.dimMusic) IslandListenerService.media.collectAsStateWithLifecycle().value else null
            val song = media?.takeIf { it.playing && !(locked && !lockScreenShowNotifs) }?.let { listOfNotNull(it.title, it.subtitle).filter(String::isNotBlank).joinToString(" · ") }
            val facts = standByDimFacts(config, night, status, standByAlarmText(alarm), song, notifSummary)
            val shade = Modifier.graphicsLayer { alpha = (morph?.dimShown ?: idleShare.value) * shownAlpha * (1f + (DIM_NIGHT - 1f) * nightness) }
            StandByDimLayout(posture, modifier.then(shade)) { half ->
                StandByDimFace(now, style, androidx.compose.ui.graphics.lerp(standByDimColor(dayClockColor, DIM_CLOCK), palette.clock, nightness),
                    androidx.compose.ui.graphics.lerp(standByDimColor(Color.White, DIM_TEXT), palette.soft, nightness), night, config.markShapes, facts, rememberSpokenTime(now), half)
            }
        }
        // The touch that brings StandBy back does nothing else.
        if (idle) {
            val wake = stringResource(R.string.standby2_idle_wake)
            Box(Modifier.fillMaxSize().keepTouches().testTag("standby-idle").semantics {
                contentDescription = wake
                onClick { touchWakeTrigger++; touches.touched(); true }
            })
        }
        StandByEdgeGlow(
            summary = notifSummary,
            mode = config.notifMode,
            night = night,
        )
        // Close is part of the face, so it takes the night colors, dims with it and moves with the burn-in shift ([modifier]).
        // At 0% night brightness it goes dark too: a touch wakes the face first, rather than closing StandBy unseen.
        // While the clock is being edited, Cancel and Done take its corner, and while an alarm rings, its buttons do. Back still closes.
        if (onDismiss != null && nightDimAlpha > 0f && !editing && !idle && ringing == null) {
            Box(modifier.graphicsLayer { alpha = shownAlpha * (1f - idleShare.value) }) {
                // A tap on empty space can close StandBy instead of the cross; the lamp button is there either way.
                var asked by remember { mutableIntStateOf(0) }
                var tells by remember { mutableStateOf(false) }
                LaunchedEffect(asked) { if (asked > 0) { tells = true; delay(TENT_HOW_MS); tells = false } }
                val lightScreen = LocalScreenLamp.current
                Row(Modifier.align(Alignment.TopEnd).padding(FolioSpace.MEDIUM.dp)) {
                    if (lightScreen != null || (posture == StandByPosture.TENT && config.activePackage && tentLightOn(config)))
                        TentLampButton(LocalTentDimmer.current, soft) { lightScreen?.invoke() ?: asked++ }
                    if (!config.tapEmptySpaceCloses) StandByCornerButton(Icons.Rounded.Close, stringResource(R.string.standby2_close), soft, Modifier.clickable(onClick = onDismiss))
                }
                StandByPill(tells && LocalTentDimmer.current == null, Icons.Rounded.Lightbulb, stringResource(R.string.standby2_tent_cant), night, dayOrNight(FolioColors.SecondaryBackground, palette.card), ink,
                    Modifier.align(Alignment.BottomCenter).padding(FolioSpace.MEDIUM.dp).testTag("standby-tent-how"))
            }
        }
    }
    }
}

/**
 * Nothing under this can be touched through it: a hold or a drag on an empty part of StandBy used to reach the Home Screen behind.
 * Compose looks no further than the first layer that listens, so listening is enough, and StandBy's own buttons still get their touches.
 */
private fun Modifier.keepTouches() = pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }

/** Long enough to turn a laptop pose over and set it down as a tent. */
private const val TENT_TURN_MS = 5_000L

/** Long enough to read the line and look at the phone. */
private const val TENT_HOW_MS = 6_000L

/** A button in StandBy's top corner. [press] is what makes it one, so a switch can say it is a switch. */
@Composable
internal fun StandByCornerButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, tint: Color, press: Modifier) {
    Box(Modifier.minimumInteractiveComponentSize().size(FolioTouch.MIN.dp).clip(CircleShape).then(press), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
    }
}

/** How much larger than on a Fold's outside screen the clock may get on a larger one. */
internal const val STANDBY_CLOCK_MAX = 1.8f

/** How much of its room's height a clock that grew may fill. */
private const val STANDBY_CLOCK_FILL = .88f

/**
 * How much larger to draw the clock in a room of [width] by [height] dp. It follows the room and not the clock, so the time keeps
 * its size as the minute, the date or a word changes length. Never smaller than the size in the code: half of an outside screen.
 */
internal fun standByClockScale(width: Float, height: Float): Float = minOf(width / 450f, height / 200f).coerceIn(1f, STANDBY_CLOCK_MAX)

/** Draws its content at [percent] of its size in this room ([sized], or else of its own), but never larger than fits, whatever was asked. */
internal fun Modifier.clockSize(percent: Int, sized: Boolean) = layout { measurable, constraints ->
    val full = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0, maxHeight = Constraints.Infinity))
    val room = if (sized && constraints.hasBoundedWidth && constraints.hasBoundedHeight) {
        standByClockScale(constraints.maxWidth.toDp().value, constraints.maxHeight.toDp().value)
    } else 1f
    var fit = percent / 100f * room
    // What the room adds leaves a margin, so a tall clock doesn't grow into the edge of the screen or the camera.
    if (room > 1f && full.height > 0) fit = fit.coerceAtMost(maxOf(percent / 100f, constraints.maxHeight * STANDBY_CLOCK_FILL / full.height))
    if (constraints.hasBoundedHeight && full.height > 0) fit = minOf(fit, constraints.maxHeight / full.height.toFloat())
    if (constraints.hasBoundedWidth && full.width > 0) fit = minOf(fit, constraints.maxWidth / full.width.toFloat())
    val width = (full.width * fit).roundToInt().coerceIn(constraints.minWidth, constraints.maxWidth)
    val height = (full.height * fit).roundToInt().coerceIn(constraints.minHeight, constraints.maxHeight)
    layout(width, height) {
        full.placeWithLayer((width - full.width) / 2, (height - full.height) / 2) { scaleX = fit; scaleY = fit }
    }
}

/** Whether the phone is locked right now. Unknown counts as locked. */
private fun phoneIsLocked(context: android.content.Context): Boolean {
    val keyguard = context.getSystemService(android.app.KeyguardManager::class.java) ?: return true
    return keyguard.isKeyguardLocked || keyguard.isDeviceLocked
}

/** What the clock can say under itself, for a moment. */
private enum class StandByClockHint(val icon: androidx.compose.ui.graphics.vector.ImageVector, val text: Int) {
    UNLOCK(Icons.Rounded.Lock, R.string.standby2_unlock_to_customize),
    HOLD(Icons.Rounded.TouchApp, R.string.standby2_hold_to_customize),
}

/** How often StandBy has said that its clock can be held. It stops after [TIMES], or as soon as someone holds it. */
internal object StandByHoldHint {
    const val TIMES = 3

    private fun prefs(context: android.content.Context) = context.getSharedPreferences(SettingKeys.PREFS, 0)

    /** Whether to say it now. Counts it if so. */
    fun take(context: android.content.Context): Boolean {
        val said = prefs(context).getInt(SettingKeys.STANDBY_HOLD_HINTS, 0)
        if (said >= TIMES) return false
        prefs(context).edit().putInt(SettingKeys.STANDBY_HOLD_HINTS, said + 1).apply()
        return true
    }

    fun learned(context: android.content.Context) = prefs(context).edit().putInt(SettingKeys.STANDBY_HOLD_HINTS, TIMES).apply()
}

/**
 * The clock, large. Holding it ([onHold], null when it can't be changed at all) starts editing; while [editing] a sideways swipe
 * is the next or the previous clock. Sideways, because a swipe up leaves the screen saver.
 */
@Composable
private fun BigClock(
    now: LocalDateTime,
    ink: Color,
    soft: Color,
    style: StandByStyle,
    night: Boolean,
    cardBg: Color,
    modifier: Modifier,
    editing: Boolean,
    hint: StandByClockHint?,
    hintInk: Color,
    onHold: (() -> Unit)?,
    onSwipe: (Int) -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val scale by animateFloatAsState(
        targetValue = if (editing) 0.88f else 1f,
        animationSpec = if (LocalReduceMotion.current) androidx.compose.animation.core.snap() else FolioMotion.spring(FolioMotion.Bounce),
        label = "editScale"
    )
    // A gesture outlives a change of clock, so it asks for what is shown now rather than for what it started on.
    val hold by rememberUpdatedState(onHold)
    val swipe by rememberUpdatedState(onSwipe)
    val forward = if (androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl) 1 else -1
    val customize = stringResource(R.string.standby2_customize)
    val dimmer = LocalTentDimmer.current
    val gestures = when {
        editing -> Modifier.pointerInput(forward) {
            val step = SWIPE_STEP.dp.toPx()
            var dragged = 0f
            var moved = false // one clock a swipe, however far it goes, so a long one on a large screen skips none
            detectHorizontalDragGestures(onDragStart = { dragged = 0f; moved = false }) { change, amount ->
                change.consume()
                dragged += amount
                if (!moved && kotlin.math.abs(dragged) >= step) {
                    moved = true
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    swipe(if (dragged * forward > 0) 1 else -1)
                }
            }
        }
        onHold != null -> Modifier
            .pointerInput(Unit) { detectTapGestures(onLongPress = { hold?.invoke() }) }
            .semantics { onLongClick(customize) { hold?.invoke(); true } }
            .then(if (dimmer != null) Modifier.slidesLight(dimmer) else Modifier)
        else -> Modifier
    }
    // How bright the light is, while it changes and a moment after.
    var telling by remember { mutableStateOf(false) }
    val slidesBefore = remember(dimmer) { dimmer?.slides }
    LaunchedEffect(dimmer?.slides, dimmer?.sliding) {
        telling = dimmer?.slides != slidesBefore
        if (telling && dimmer?.sliding == false) { delay(DIMMER_TELLS_MS); telling = false }
    }

    val spoken = rememberSpokenTime(now)
    Box(modifier.then(gestures), contentAlignment = Alignment.Center) {
        MorphingClock(onDim = false) { Box(
            Modifier
                .semantics { contentDescription = spoken }
                .clockSize(style.sizePercent, LocalStandBySized.current)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .then(
                    if (editing) Modifier
                        .border(2.dp, FolioColors.Blue, RoundedCornerShape(FolioRadius.PANEL.dp))
                        .padding(FolioSpace.LARGE.dp)
                    else Modifier
                ),
            contentAlignment = Alignment.Center,
        ) {
            StandByClockDrawing(style, now, ink, soft, night, cardBg)
        } }
        val below = Modifier.align(Alignment.BottomCenter).padding(FolioSpace.MEDIUM.dp)
        StandByHintPill(hint.takeIf { !telling }, night, cardBg, hintInk, below)
        if (dimmer != null) StandByPill(telling && !editing, Icons.Rounded.Lightbulb, java.text.NumberFormat.getPercentInstance().format(dimmer.percent / 100.0),
            night, cardBg, hintInk, below.testTag("standby-tent-dimmer"), share = dimmer.percent / 100f)
    }
}

/** The time as a screen reader says it, whatever the clock looks like. */
@Composable
private fun rememberSpokenTime(now: LocalDateTime): String {
    val context = LocalContext.current
    return remember(now.hour, now.minute) {
        android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date.from(now.atZone(ZoneId.systemDefault()).toInstant()))
    }
}

private const val DIMMER_TELLS_MS = 1_200L

/** A short line about the clock, there only while [hint] is. */
@Composable
private fun StandByHintPill(hint: StandByClockHint?, night: Boolean, cardBg: Color, ink: Color, modifier: Modifier = Modifier) {
    // What it said stays while it fades out.
    var said by remember { mutableStateOf(StandByClockHint.HOLD) }
    if (hint != null) said = hint
    StandByPill(hint != null, said.icon, stringResource(said.text), night, cardBg, ink, modifier)
}

@Composable
private fun StandByPill(visible: Boolean, icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, night: Boolean, cardBg: Color, ink: Color,
    modifier: Modifier = Modifier, share: Float? = null) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(FolioMotion.fade(LocalReduceMotion.current, 250)),
        exit = fadeOut(FolioMotion.fade(LocalReduceMotion.current, 200)),
    ) {
        Row(
            Modifier
                .clip(CircleShape)
                .background(if (night) cardBg else FolioColors.SecondaryBackground)
                .padding(horizontal = FolioSpace.LARGE.dp, vertical = FolioSpace.COMPACT.dp)
                .semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(FolioSpace.SMALL.dp),
        ) {
            Icon(icon, null, tint = ink, modifier = Modifier.size(16.dp))
            if (share != null) PillBar(share, ink)
            Text(text, color = ink, fontSize = FolioType.SUBHEAD.sp, fontWeight = FontWeight.Medium)
        }
    }
}

/** How much of something there is, filling up or going down as it changes. */
@Composable
private fun PillBar(share: Float, ink: Color) {
    val filled by animateFloatAsState(share, if (LocalReduceMotion.current) androidx.compose.animation.core.snap() else FolioMotion.spring(FolioMotion.Firm), label = "pill bar")
    Canvas(Modifier.size(PILL_BAR_WIDTH.dp, FolioSpace.TINY.dp)) {
        val round = androidx.compose.ui.geometry.CornerRadius(size.height / 2f)
        drawRoundRect(ink.copy(alpha = .25f), cornerRadius = round)
        val long = size.width * filled.coerceIn(0f, 1f)
        val left = if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl) size.width - long else 0f
        drawRoundRect(ink, Offset(left, 0f), androidx.compose.ui.geometry.Size(long, size.height), round)
    }
}

private const val PILL_BAR_WIDTH = 96

/** The font the clock's digits wear, or null for the phone's own. */
private val LocalStandByFont = androidx.compose.runtime.staticCompositionLocalOf<androidx.compose.ui.text.font.FontFamily?> { null }

/** True in the editor's small samples, where the date would be too small to read: they show the digits alone. */
internal val LocalStandBySample = androidx.compose.runtime.staticCompositionLocalOf { false }

/** What the clocks say besides the time: AM or PM before the date, and the World clock's two cities, by their zones. */
internal data class StandByClockWords(val amPm: Boolean = false, val cityOne: String = "UTC", val cityTwo: String = "")
internal val LocalStandByClockWords = androidx.compose.runtime.staticCompositionLocalOf { StandByClockWords() }

/** "PM · ", in the phone's language. */
private fun amPm(now: LocalDateTime) = now.format(DateTimeFormatter.ofPattern("a")) + " · " // english-only

/** The line under a clock: "Thursday, December 17", or "PM · Thursday, December 17" where that was asked for and the phone has 12 hours. */
@Composable
private fun standByDate(now: LocalDateTime): String {
    val date = now.format(DateTimeFormatter.ofPattern(stringResource(R.string.eeee_mmmm_d)))
    return if (LocalStandByClockWords.current.amPm && !android.text.format.DateFormat.is24HourFormat(LocalContext.current)) amPm(now) + date else date
}

/** Digits that keep their place as the minute changes, in the clock's own font. */
@Composable
private fun clockDigits() = TextStyle(fontFeatureSettings = "tnum", fontFamily = LocalStandByFont.current)

/** One clock in its [style], apart from the size: the large one on the face, and the small samples in the editor. */
@Composable
internal fun StandByClockDrawing(style: StandByStyle, now: LocalDateTime, ink: Color, soft: Color, night: Boolean, cardBg: Color) {
    val weight = when (style.clock) {
        StandByClockLook.THIN -> 100
        StandByClockLook.MINIMAL -> 200
        else -> clockWeight(FontWeight.Bold).weight
    }
    val family = if (style.clock in StandByProfiles.CLOCKS_WITH_FONTS) remember(style.font, weight) { clockFontFamily(style.font.face, weight) } else null
    val words = androidx.compose.material3.LocalTextStyle.current
    CompositionLocalProvider(
        LocalStandByFont provides family,
        androidx.compose.material3.LocalTextStyle provides if (family == null) words else words.copy(fontFamily = family),
    ) {
        when (style.clock) {
            StandByClockLook.ANALOG -> AnalogClock(now, ink, soft, night, Modifier)
            StandByClockLook.NUMERALS -> NumeralsClock(now, ink, soft, night, Modifier)
            StandByClockLook.FLIP -> FlipClock(now, ink, soft, night, cardBg, Modifier)
            StandByClockLook.WORLD -> WorldClock(now, ink, soft, night, Modifier)
            StandByClockLook.STACK -> StackClock(now, ink, soft, night, Modifier)
            StandByClockLook.WORDS -> WordsClock(now, ink, soft, night, Modifier)
            StandByClockLook.NEON -> NeonClock(now, ink, soft, night, cardBg, Modifier)
            StandByClockLook.SOLAR -> SolarClock(now, ink, soft, night, Modifier)
            StandByClockLook.NIXIE -> NixieClock(now, ink, soft, night, cardBg, Modifier)
            StandByClockLook.MINIMAL -> MinimalClock(now, ink, soft, night, Modifier)
            StandByClockLook.BOLD, StandByClockLook.THIN -> {
                val context = LocalContext.current
                val is24 = android.text.format.DateFormat.is24HourFormat(context)
                val hourVal = if (is24) now.hour else (if (now.hour % 12 == 0) 12 else now.hour % 12)
                val hrStr = if (is24) String.format("%02d", hourVal) else hourVal.toString()
                val mnStr = String.format("%02d", now.minute)
                val weight = if (style.clock == StandByClockLook.BOLD) clockWeight(FontWeight.Bold) else FontWeight.Thin
                val clockSp = (if (style.clock == StandByClockLook.BOLD) 104 else 116).sp

                val moves = standByDigitsMove(night)
                val colonAlpha by standByPulse(0.35f, 1f, rest = 1f, durationMs = 1000, night = night, label = "colonAlpha")

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StandByDigits(
                            hrStr,
                            moves = moves,
                            color = ink,
                            fontSize = clockSp,
                            fontWeight = weight,
                            lineHeight = 120.sp,
                            style = clockDigits()
                        )
                        Text(
                            ":",
                            color = ink.copy(alpha = colonAlpha),
                            fontSize = clockSp,
                            fontWeight = weight,
                            lineHeight = 120.sp,
                            modifier = Modifier.padding(bottom = 6.dp)
                        )
                        StandByDigits(
                            mnStr,
                            moves = moves,
                            color = ink,
                            fontSize = clockSp,
                            fontWeight = weight,
                            lineHeight = 120.sp,
                            style = clockDigits()
                        )
                    }
                    if (!LocalStandBySample.current) Text(
                        standByDate(now),
                        color = soft,
                        fontSize = FolioType.TITLE3.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}

@Composable
private fun AnalogClock(now: LocalDateTime, ink: Color, soft: Color, night: Boolean, modifier: Modifier) {
    val secondHand = rememberSecondHand(night)
    val swing = rememberHandsSwing(night)
    val min = now.minute
    val hour = now.hour % 12
    val dialLine = dialLine()

    Column(modifier, verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(Modifier.size(180.dp)) {
            val line = dialLine()
            val secAngle = secondHand?.value ?: 0f
            val minAngle = (min + secAngle / 360f) * 6f
            val hourAngle = (hour + minAngle / 360f) * 30f
            val center = Offset(size.width / 2f, size.height / 2f)
            val radius = size.minDimension / 2f - 6f

            // Outer dial ring
            drawCircle(
                color = soft.copy(alpha = 0.25f),
                radius = radius,
                center = center,
                style = Stroke(width = 3.dp.toPx() * line)
            )

            // Hour ticks
            for (i in 0 until 12) {
                val angleRad = Math.toRadians((i * 30.0) - 90.0)
                val isMajor = i % 3 == 0
                val tickLen = if (isMajor) 14.dp.toPx() else 8.dp.toPx()
                val tickWidth = if (isMajor) 3.dp.toPx() else 1.5.dp.toPx()
                val startX = (center.x + (radius - tickLen) * Math.cos(angleRad)).toFloat()
                val startY = (center.y + (radius - tickLen) * Math.sin(angleRad)).toFloat()
                val endX = (center.x + (radius - 2.dp.toPx()) * Math.cos(angleRad)).toFloat()
                val endY = (center.y + (radius - 2.dp.toPx()) * Math.sin(angleRad)).toFloat()
                drawLine(
                    color = if (isMajor) ink else soft.copy(alpha = 0.6f),
                    start = Offset(startX, startY),
                    end = Offset(endX, endY),
                    strokeWidth = tickWidth,
                    cap = StrokeCap.Round
                )
            }

            // Hour hand
            val hrRad = Math.toRadians(handOnItsWay(hourAngle, swing()).toDouble() - 90.0)
            val hrLen = radius * 0.52f
            drawLine(
                color = ink,
                start = center - Offset((10.dp.toPx() * Math.cos(hrRad)).toFloat(), (10.dp.toPx() * Math.sin(hrRad)).toFloat()),
                end = center + Offset((hrLen * Math.cos(hrRad)).toFloat(), (hrLen * Math.sin(hrRad)).toFloat()),
                strokeWidth = 5.dp.toPx() * line,
                cap = StrokeCap.Round
            )

            // Minute hand
            val minRad = Math.toRadians(handOnItsWay(minAngle, swing()).toDouble() - 90.0)
            val minLen = radius * 0.78f
            drawLine(
                color = ink,
                start = center - Offset((12.dp.toPx() * Math.cos(minRad)).toFloat(), (12.dp.toPx() * Math.sin(minRad)).toFloat()),
                end = center + Offset((minLen * Math.cos(minRad)).toFloat(), (minLen * Math.sin(minRad)).toFloat()),
                strokeWidth = 3.5.dp.toPx() * line,
                cap = StrokeCap.Round
            )

            // Second hand (daytime only)
            if (secondHand != null) {
                val secRad = Math.toRadians(secAngle.toDouble() - 90.0)
                val secLen = radius * 0.85f
                drawLine(
                    color = soft,
                    start = center - Offset((14.dp.toPx() * Math.cos(secRad)).toFloat(), (14.dp.toPx() * Math.sin(secRad)).toFloat()),
                    end = center + Offset((secLen * Math.cos(secRad)).toFloat(), (secLen * Math.sin(secRad)).toFloat()),
                    strokeWidth = 1.5.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            // Center pivot
            drawCircle(color = ink, radius = 5.dp.toPx() * line, center = center)
            drawCircle(color = soft, radius = 2.5.dp.toPx() * line, center = center)
        }
        Spacer(Modifier.height(FolioSpace.MEDIUM.dp))
        if (!LocalStandBySample.current) Text(standByDate(now), color = soft, fontSize = FolioType.TITLE3.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun FlipCard(text: String, ink: Color, night: Boolean, cardBg: Color) {
    val reduceMotion = LocalReduceMotion.current
    var prevText by remember { mutableStateOf(text) }
    var currentText by remember { mutableStateOf(text) }
    val flipProgress = remember { Animatable(1f) }

    LaunchedEffect(text) {
        if (text != currentText) {
            prevText = currentText
            currentText = text
            if (!reduceMotion && !night) {
                flipProgress.snapTo(0f)
                flipProgress.animateTo(1f, tween(450, easing = FastOutSlowInEasing))
            } else {
                flipProgress.snapTo(1f)
            }
        }
    }

    val progress = flipProgress.value
    val isFlipping = progress < 1f
    val angle = progress * 180f
    val outline = LocalStandByDim.current
    val bgColor = if (outline) Color.Transparent else if (night) cardBg else FolioColors.StandByCardDark
    val cardWidth = FLIP_CARD_WIDTH.dp
    val cardHeight = FLIP_CARD_HEIGHT.dp
    val halfHeight = FLIP_HALF_HEIGHT.dp
    val flipCorner = FolioRadius.GROUP.dp

    Box(
        Modifier.size(cardWidth, cardHeight).then(if (outline) Modifier.border(1.5.dp, ink.copy(alpha = .6f), RoundedCornerShape(flipCorner)) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        // Upper background half: displays the NEW text top half
        Box(
            Modifier
                .size(cardWidth, halfHeight)
                .align(Alignment.TopCenter)
                .clip(RoundedCornerShape(topStart = flipCorner, topEnd = flipCorner))
                .background(bgColor),
            contentAlignment = Alignment.BottomCenter
        ) {
            FlipDigits(currentText, ink, upperHalf = true)
        }

        // Lower background half: displays the OLD text bottom half (while flipping) or NEW (when finished)
        Box(
            Modifier
                .size(cardWidth, halfHeight)
                .align(Alignment.BottomCenter)
                .clip(RoundedCornerShape(bottomStart = flipCorner, bottomEnd = flipCorner))
                .background(bgColor),
            contentAlignment = Alignment.TopCenter
        ) {
            FlipDigits(if (isFlipping) prevText else currentText, ink, upperHalf = false)
        }

        // The flipping flap
        if (isFlipping) {
            if (angle < 90f) {
                // Top flap folding forward/down showing OLD text top half
                Box(
                    Modifier
                        .size(cardWidth, halfHeight)
                        .align(Alignment.TopCenter)
                        .graphicsLayer {
                            rotationX = -angle
                            cameraDistance = 16f * density
                            transformOrigin = TransformOrigin(0.5f, 1f)
                        }
                        .clip(RoundedCornerShape(topStart = flipCorner, topEnd = flipCorner))
                        .background(bgColor),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    FlipDigits(prevText, ink, upperHalf = true)
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = (angle / 90f) * 0.4f))
                    )
                }
            } else {
                // Bottom flap falling into place showing NEW text bottom half
                Box(
                    Modifier
                        .size(cardWidth, halfHeight)
                        .align(Alignment.BottomCenter)
                        .graphicsLayer {
                            rotationX = 180f - angle
                            cameraDistance = 16f * density
                            transformOrigin = TransformOrigin(0.5f, 0f)
                        }
                        .clip(RoundedCornerShape(bottomStart = flipCorner, bottomEnd = flipCorner))
                        .background(bgColor),
                    contentAlignment = Alignment.TopCenter
                ) {
                    FlipDigits(currentText, ink, upperHalf = false)
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = ((180f - angle) / 90f) * 0.4f))
                    )
                }
            }
        }

        // Center split crease line
        Box(
            Modifier
                .size(cardWidth, 2.dp)
                .align(Alignment.Center)
                .background(Color.Black.copy(alpha = 0.75f))
        )
    }
}

/**
 * One half of a flip card's digits. They are laid out on the whole card, and the half that holds them cuts them at the fold.
 * Laid out in the half itself they had too little room: they sat low and lost their feet.
 */
@Composable
private fun FlipDigits(text: String, ink: Color, upperHalf: Boolean) {
    val toCard = (FLIP_CARD_HEIGHT - FLIP_HALF_HEIGHT) / 2f
    Box(
        Modifier.offset(y = (if (upperHalf) toCard else -toCard).dp).requiredSize(FLIP_CARD_WIDTH.dp, FLIP_CARD_HEIGHT.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = ink, fontSize = 68.sp, fontWeight = clockWeight(FontWeight.Bold), maxLines = 1, softWrap = false, style = clockDigits())
    }
}

private const val FLIP_CARD_WIDTH = 100
private const val FLIP_CARD_HEIGHT = 110
/** Two of these and a thin gap between them make the card. */
private const val FLIP_HALF_HEIGHT = 53

@Composable
private fun FlipClock(now: LocalDateTime, ink: Color, soft: Color, night: Boolean, cardBg: Color, modifier: Modifier) {
    val context = LocalContext.current
    val is24 = android.text.format.DateFormat.is24HourFormat(context)
    val hourVal = if (is24) now.hour else (if (now.hour % 12 == 0) 12 else now.hour % 12)
    val hr = String.format("%02d", hourVal)
    val mn = String.format("%02d", now.minute)

    val colonAlpha by standByPulse(0.35f, 1f, rest = 1f, durationMs = 1000, night = night, label = "flipColonAlpha")

    val flipColonSize = 44.sp

    Column(modifier, verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            FlipCard(hr, ink, night, cardBg)
            Text(":", color = soft.copy(alpha = colonAlpha * 0.7f), fontSize = flipColonSize, fontWeight = clockWeight(FontWeight.Bold))
            FlipCard(mn, ink, night, cardBg)
        }
        Spacer(Modifier.height(FolioSpace.MEDIUM.dp))
        if (!LocalStandBySample.current) Text(standByDate(now), color = soft, fontSize = FolioType.TITLE3.sp, fontWeight = FontWeight.Medium)
    }
}

/** The second city on the World clock: Tokyo, or New York where the clock already shows Tokyo's time (Japan and Korea). */
internal fun standByOtherCity(local: ZoneId, at: Instant): ZoneId {
    val tokyo = ZoneId.of("Asia/Tokyo")
    return if (local.rules.getOffset(at) == tokyo.rules.getOffset(at)) ZoneId.of("America/New_York") else tokyo
}

/** A zone's city in the phone's language, as Android's own clock names it ("Seoul", "서울"). */
internal fun cityName(zone: ZoneId): String =
    runCatching { android.icu.text.TimeZoneNames.getInstance(android.icu.util.ULocale.getDefault()).getExemplarLocationName(zone.id) }.getOrNull()
        ?: zone.id.substringAfterLast('/').replace('_', ' ')

/** "7:30 AM" or "07:30", in the order and words of the phone's language. */
internal fun clockTime(at: LocalDateTime, is24: Boolean): String = runCatching {
    at.format(DateTimeFormatter.ofPattern(android.text.format.DateFormat.getBestDateTimePattern(java.util.Locale.getDefault(), if (is24) "HHmm" else "hmma"))) // english-only
}.getOrElse { at.format(DateTimeFormatter.ofPattern(if (is24) "HH:mm" else "h:mm a")) } // english-only

/** "Tue 7:30 AM" in the order and words of the phone's language. */
/** A day's short name in the phone's language ("Thu"). */
internal fun dayName(day: java.time.LocalDate): String = runCatching {
    day.format(DateTimeFormatter.ofPattern(android.text.format.DateFormat.getBestDateTimePattern(java.util.Locale.getDefault(), "EEE"))) // english-only
}.getOrElse { day.format(DateTimeFormatter.ofPattern("EEE")) } // english-only

internal fun dayAndTime(at: LocalDateTime, is24: Boolean): String {
    val plain = if (is24) "EEE HH:mm" else "EEE h:mm a" // english-only
    return runCatching {
        val local = android.text.format.DateFormat.getBestDateTimePattern(java.util.Locale.getDefault(), if (is24) "EEEHHmm" else "EEEhmma") // english-only
        at.format(DateTimeFormatter.ofPattern(local))
    }.getOrElse { at.format(DateTimeFormatter.ofPattern(plain)) }
}

@Composable
private fun WorldClock(now: LocalDateTime, ink: Color, soft: Color, night: Boolean, modifier: Modifier) {
    val context = LocalContext.current
    val is24 = android.text.format.DateFormat.is24HourFormat(context)
    val pattern = if (is24) "HH:mm" else "h:mm"
    val localZone = ZoneId.systemDefault()
    val localInstant = now.atZone(localZone).toInstant()
    val words = LocalStandByClockWords.current
    val cities = listOf(words.cityOne, words.cityTwo).map { zone ->
        val at = runCatching { ZoneId.of(zone) }.getOrElse { standByOtherCity(localZone, localInstant) }
        cityOf(at.id) to localInstant.atZone(at).toLocalDateTime()
    }
    val worldDigitSize = 76.sp

    Column(modifier, verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        StandByDigits(
            now.format(DateTimeFormatter.ofPattern(pattern)),
            moves = standByDigitsMove(night),
            color = ink,
            fontSize = worldDigitSize,
            fontWeight = clockWeight(FontWeight.Medium),
            style = clockDigits()
        )
        if (LocalStandBySample.current) return@Column
        Text(
            (if (is24) "" else amPm(now)) + "${cityName(localZone)} · " + now.format(DateTimeFormatter.ofPattern(stringResource(R.string.eeee_mmmm_d))),
            color = soft,
            fontSize = FolioType.BODY.sp,
            fontWeight = FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(FolioSpace.COMFY.dp))
        Row(
            Modifier
                .clip(RoundedCornerShape(FolioRadius.GROUP.dp))
                .background(if (LocalStandByDim.current) Color.Transparent else if (night) soft.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.08f))
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            cities.forEachIndexed { index, (city, time) ->
                if (index > 0) Box(Modifier.width(1.dp).height(24.dp).background(soft.copy(alpha = 0.3f)))
                Column(Modifier.weight(1f, fill = false), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(city.uppercase(), color = soft, fontSize = FolioType.GROUP_LABEL.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(clockTime(time, is24), color = ink, fontSize = FolioType.CALLOUT.sp, fontWeight = FontWeight.Bold, style = clockDigits())
                }
            }
        }
    }
}

@Composable
internal fun StandBySunriseOverlay(progress: Float) {
    val clamped = progress.coerceIn(0f, 1f)
    Box(
        Modifier
            .fillMaxSize()
            .drawBehind {
                val glowAlpha = (clamped * 0.45f).coerceIn(0f, 0.45f)
                val centerOffset = Offset(size.width / 2f, size.height * 0.85f)
                val maxDim = maxOf(size.width, size.height)
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            FolioColors.StandBySolarSun.copy(alpha = glowAlpha),
                            FolioColors.StandBySolarArc.copy(alpha = glowAlpha * 0.7f),
                            FolioColors.StandBySolarGlow.copy(alpha = glowAlpha * 0.35f),
                            Color.Transparent,
                        ),
                        center = centerOffset,
                        radius = maxDim * 0.85f,
                    )
                )
            }
    )
}

@Composable
private fun NumeralsClock(now: LocalDateTime, ink: Color, soft: Color, night: Boolean, modifier: Modifier) {
    val secondHand = rememberSecondHand(night)
    val swing = rememberHandsSwing(night)
    val min = now.minute
    val hour = now.hour % 12
    val textMeasurer = rememberTextMeasurer()
    val dialLine = dialLine()

    Column(modifier, verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(Modifier.size(190.dp)) {
            val line = dialLine()
            val secAngle = secondHand?.value ?: 0f
            val minAngle = (min + secAngle / 360f) * 6f
            val hourAngle = (hour + minAngle / 360f) * 30f
            val center = Offset(size.width / 2f, size.height / 2f)
            val radius = size.minDimension / 2f - 6.dp.toPx()

            // Outer dial ring
            drawCircle(
                color = soft.copy(alpha = 0.25f),
                radius = radius,
                center = center,
                style = Stroke(width = 3.dp.toPx() * line)
            )

            // Hour ticks and numerals
            val numeralRadius = radius - 18.dp.toPx()
            val cardinals = mapOf(0 to "12", 3 to "3", 6 to "6", 9 to "9")

            for (i in 0 until 12) {
                val angleRad = Math.toRadians((i * 30.0) - 90.0)
                val isCardinal = cardinals.containsKey(i)
                if (isCardinal) {
                    val numStr = cardinals[i]!!
                    val textLayout = textMeasurer.measure(
                        text = numStr,
                        style = TextStyle(
                            color = ink,
                            fontSize = FolioType.SUBHEAD.sp,
                            fontWeight = FontWeight.Bold
                        )
                    )
                    val numX = (center.x + numeralRadius * Math.cos(angleRad)).toFloat() - (textLayout.size.width / 2f)
                    val numY = (center.y + numeralRadius * Math.sin(angleRad)).toFloat() - (textLayout.size.height / 2f)
                    drawText(textLayout, topLeft = Offset(numX, numY))
                } else {
                    val tickLen = 6.dp.toPx()
                    val startX = (center.x + (radius - tickLen) * Math.cos(angleRad)).toFloat()
                    val startY = (center.y + (radius - tickLen) * Math.sin(angleRad)).toFloat()
                    val endX = (center.x + (radius - 2.dp.toPx()) * Math.cos(angleRad)).toFloat()
                    val endY = (center.y + (radius - 2.dp.toPx()) * Math.sin(angleRad)).toFloat()
                    drawLine(
                        color = soft.copy(alpha = 0.5f),
                        start = Offset(startX, startY),
                        end = Offset(endX, endY),
                        strokeWidth = 2.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
            }

            // Hour hand
            val hrRad = Math.toRadians(handOnItsWay(hourAngle, swing()).toDouble() - 90.0)
            val hrLen = radius * 0.48f
            drawLine(
                color = ink,
                start = center - Offset((10.dp.toPx() * Math.cos(hrRad)).toFloat(), (10.dp.toPx() * Math.sin(hrRad)).toFloat()),
                end = center + Offset((hrLen * Math.cos(hrRad)).toFloat(), (hrLen * Math.sin(hrRad)).toFloat()),
                strokeWidth = 5.dp.toPx() * line,
                cap = StrokeCap.Round
            )

            // Minute hand
            val minRad = Math.toRadians(handOnItsWay(minAngle, swing()).toDouble() - 90.0)
            val minLen = radius * 0.72f
            drawLine(
                color = ink,
                start = center - Offset((12.dp.toPx() * Math.cos(minRad)).toFloat(), (12.dp.toPx() * Math.sin(minRad)).toFloat()),
                end = center + Offset((minLen * Math.cos(minRad)).toFloat(), (minLen * Math.sin(minRad)).toFloat()),
                strokeWidth = 3.5.dp.toPx() * line,
                cap = StrokeCap.Round
            )

            // Second hand (daytime only)
            if (secondHand != null) {
                val secRad = Math.toRadians(secAngle.toDouble() - 90.0)
                val secLen = radius * 0.80f
                drawLine(
                    color = soft,
                    start = center - Offset((14.dp.toPx() * Math.cos(secRad)).toFloat(), (14.dp.toPx() * Math.sin(secRad)).toFloat()),
                    end = center + Offset((secLen * Math.cos(secRad)).toFloat(), (secLen * Math.sin(secRad)).toFloat()),
                    strokeWidth = 1.5.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            // Center pivot
            drawCircle(color = ink, radius = 5.dp.toPx() * line, center = center)
            drawCircle(color = soft, radius = 2.5.dp.toPx() * line, center = center)
        }
        Spacer(Modifier.height(FolioSpace.MEDIUM.dp))
        if (!LocalStandBySample.current) Text(standByDate(now), color = soft, fontSize = FolioType.TITLE3.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun StackClock(now: LocalDateTime, ink: Color, soft: Color, night: Boolean, modifier: Modifier) {
    val context = LocalContext.current
    val is24 = android.text.format.DateFormat.is24HourFormat(context)
    val hourVal = if (is24) now.hour else (if (now.hour % 12 == 0) 12 else now.hour % 12)
    val hr = String.format("%02d", hourVal)
    val mn = String.format("%02d", now.minute)

    val moves = standByDigitsMove(night)
    val numFs = 92.sp
    val dateFs = 18.sp

    Column(modifier, verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        StandByDigits(
            hr,
            moves = moves,
            color = ink,
            fontSize = numFs,
            fontWeight = clockWeight(FontWeight.Bold),
            lineHeight = 84.sp,
            style = clockDigits()
        )
        StandByDigits(
            mn,
            moves = moves,
            color = ink,
            fontSize = numFs,
            fontWeight = clockWeight(FontWeight.Bold),
            lineHeight = 84.sp,
            style = clockDigits()
        )
        Spacer(Modifier.height(FolioSpace.SMALL.dp))
        if (!LocalStandBySample.current) Text(
            standByDate(now),
            color = soft,
            fontSize = dateFs,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun WordsClock(now: LocalDateTime, ink: Color, soft: Color, night: Boolean, modifier: Modifier) {
    val language = stringResource(R.string.standby2_words_language)
    val (line1, line2) = remember(now.hour, now.minute, language) { timeWords(now.hour, now.minute, language) }
    val moves = standByDigitsMove(night)
    val wordsFs = 30.sp
    val wordsDateFs = 18.sp

    Column(
        modifier,
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            stringResource(R.string.standby2_it_is),
            color = soft,
            fontSize = FolioType.SUBHEAD.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 4.sp,
        )
        Spacer(Modifier.height(4.dp))
        StandByDigits(
            line1,
            moves = moves,
            rolls = false,
            color = ink,
            fontSize = wordsFs,
            fontWeight = clockWeight(FontWeight.Bold),
            letterSpacing = 2.sp,
            textAlign = TextAlign.Center,
        )
        StandByDigits(
            line2,
            moves = moves,
            rolls = false,
            color = ink,
            fontSize = wordsFs,
            fontWeight = clockWeight(FontWeight.Bold),
            letterSpacing = 2.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(FolioSpace.MEDIUM.dp))
        if (!LocalStandBySample.current) Text(
            standByDate(now),
            color = soft,
            fontSize = wordsDateFs,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun NeonClock(now: LocalDateTime, ink: Color, soft: Color, night: Boolean, cardBg: Color, modifier: Modifier) {
    val context = LocalContext.current
    val pattern = if (android.text.format.DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm"
    val glowColor = if (night) ink else (if (ink == FolioColors.StandByWhite || ink == Color.White) FolioColors.StandByNeonBlue else ink)
    val pulseAlpha by standByPulse(0.85f, 1f, rest = 1f, durationMs = 1200, night = night, label = "neonAlpha")
    val textGlow = glowColor.copy(alpha = if (night) 0.8f else (0.95f * pulseAlpha))
    val neonDigitSize = 86.sp

    Column(modifier, verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .clip(RoundedCornerShape(FolioRadius.PANEL.dp))
                .background(if (LocalStandByDim.current) Color.Transparent else if (night) cardBg else FolioColors.StandByNeonBg)
                .border(
                    width = 2.dp,
                    color = textGlow.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(FolioRadius.PANEL.dp)
                )
                .padding(horizontal = 24.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            // In place: the glow around a digit can't be cut where it meets the next one's.
            StandByDigits(
                text = now.format(DateTimeFormatter.ofPattern(pattern)),
                moves = standByDigitsMove(night),
                rolls = false,
                color = if (night) ink else FolioColors.StandByNeonCyan,
                fontSize = neonDigitSize,
                fontWeight = clockWeight(FontWeight.Bold),
                style = TextStyle(
                    fontFeatureSettings = "tnum",
                    shadow = if (LocalStandByDim.current) null else androidx.compose.ui.graphics.Shadow(
                        color = textGlow,
                        blurRadius = 36f,
                        offset = Offset.Zero
                    )
                )
            )
        }
        Spacer(Modifier.height(FolioSpace.MEDIUM.dp))
        if (!LocalStandBySample.current) Text(
            standByDate(now),
            color = soft,
            fontSize = FolioType.TITLE3.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun SolarClock(now: LocalDateTime, ink: Color, soft: Color, night: Boolean, modifier: Modifier) {
    val context = LocalContext.current
    val is24 = android.text.format.DateFormat.is24HourFormat(context)
    val timePattern = if (is24) "HH:mm" else "h:mm"
    val place = remember(now.toLocalDate()) { sunPlace(context) }
    val sun = remember(now.toLocalDate(), place) { place?.let { sunOn(now.toLocalDate(), it) } }
    val (isDay, sunProgress) = sunAlong(now, sun)
    val turn = remember(now, place) { place?.let { nextSunTurn(now, it) } }

    Column(modifier, verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(Modifier.size(width = 240.dp, height = 90.dp)) {
            val w = size.width
            val h = size.height
            val horizonY = h - 16.dp.toPx()
            val arcTopY = 16.dp.toPx()

            drawLine(
                color = soft.copy(alpha = 0.3f),
                start = Offset(16.dp.toPx(), horizonY),
                end = Offset(w - 16.dp.toPx(), horizonY),
                strokeWidth = 1.5.dp.toPx(),
                cap = StrokeCap.Round
            )

            val path = androidx.compose.ui.graphics.Path().apply {
                moveTo(24.dp.toPx(), horizonY)
                quadraticTo(w / 2f, arcTopY - 10.dp.toPx(), w - 24.dp.toPx(), horizonY)
            }
            drawPath(
                path = path,
                color = if (isDay) (if (night) ink else FolioColors.StandBySolarSun).copy(alpha = 0.6f) else soft.copy(alpha = 0.25f),
                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
            )

            val t = sunProgress.coerceIn(0f, 1f)
            val p0 = Offset(24.dp.toPx(), horizonY)
            val p1 = Offset(w / 2f, arcTopY - 10.dp.toPx())
            val p2 = Offset(w - 24.dp.toPx(), horizonY)
            val bx = (1 - t) * (1 - t) * p0.x + 2 * (1 - t) * t * p1.x + t * t * p2.x
            val by = (1 - t) * (1 - t) * p0.y + 2 * (1 - t) * t * p1.y + t * t * p2.y

            val sunColor = if (night) ink else (if (isDay) FolioColors.StandBySolarSun else FolioColors.StandBySolarNight)
            drawCircle(
                color = sunColor.copy(alpha = 0.25f),
                radius = 12.dp.toPx(),
                center = Offset(bx, by)
            )
            drawCircle(
                color = sunColor,
                radius = 6.dp.toPx(),
                center = Offset(bx, by)
            )
        }

        val solarTimeFs = 72.sp
        val solarDateFs = 18.sp

        Spacer(Modifier.height(FolioSpace.SMALL.dp))
        StandByDigits(
            text = now.format(DateTimeFormatter.ofPattern(timePattern)),
            moves = standByDigitsMove(night),
            color = ink,
            fontSize = solarTimeFs,
            fontWeight = clockWeight(FontWeight.Bold),
            style = clockDigits()
        )
        if (!LocalStandBySample.current) Text(
            standByDate(now),
            color = soft,
            fontSize = solarDateFs,
            fontWeight = FontWeight.Medium
        )
        if (!LocalStandBySample.current) turn?.let { (rises, at) ->
            Text(stringResource(if (rises) R.string.standby2_sunrise_at else R.string.standby2_sunset_at, clockTime(at, is24)), Modifier.testTag("standby-sun"),
                color = soft, fontSize = FolioType.BODY.sp)
        }
    }
}

@Composable
private fun NixieClock(
    now: LocalDateTime,
    ink: Color,
    soft: Color,
    night: Boolean,
    cardBg: Color,
    modifier: Modifier = Modifier
) {
    val moves = standByDigitsMove(night)
    val context = LocalContext.current
    val is24 = android.text.format.DateFormat.is24HourFormat(context)
    val hourVal = if (is24) now.hour else (if (now.hour % 12 == 0) 12 else now.hour % 12)
    val hrStr = String.format("%02d", hourVal)
    val mnStr = String.format("%02d", now.minute)
    val glowColor = if (night) ink else (if (ink == FolioColors.StandByWhite || ink == Color.White) FolioColors.StandByNixieGlow else ink)
    val filamentColor = if (night) ink.copy(alpha = 0.9f) else FolioColors.StandByNixieFilament

    val flicker by standByPulse(0.94f, 1f, rest = 1f, durationMs = 260, night = night, label = "nixieFlickerAlpha")

    Column(modifier, verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            NixieTube(hrStr[0].toString(), glowColor, filamentColor, flicker, moves)
            NixieTube(hrStr[1].toString(), glowColor, filamentColor, flicker, moves)
            Column(
                modifier = Modifier.padding(horizontal = 4.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(glowColor.copy(alpha = 0.85f * flicker)))
                Box(Modifier.size(8.dp).clip(CircleShape).background(glowColor.copy(alpha = 0.85f * flicker)))
            }
            NixieTube(mnStr[0].toString(), glowColor, filamentColor, flicker, moves)
            NixieTube(mnStr[1].toString(), glowColor, filamentColor, flicker, moves)
        }
        Spacer(Modifier.height(FolioSpace.MEDIUM.dp))
        if (!LocalStandBySample.current) Text(standByDate(now), color = soft, fontSize = FolioType.SUBHEAD.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun NixieTube(
    digit: String,
    glowColor: Color,
    filamentColor: Color,
    flicker: Float,
    moves: Boolean,
) {
    val tubeShape = RoundedCornerShape(FolioRadius.FLOATING.dp)
    val glowDigitSize = 62.sp
    val filamentDigitSize = 60.sp
    val outline = LocalStandByDim.current

    Box(
        modifier = Modifier
            .size(width = 62.dp, height = 110.dp)
            .clip(tubeShape)
            .background(if (outline) Color.Transparent else FolioColors.StandByNixieGlass)
            .border(1.5.dp, glowColor.copy(alpha = if (outline) .6f else 0.25f), tubeShape)
            .drawBehind {
                if (outline) return@drawBehind
                val meshColor = Color.White.copy(alpha = 0.04f)
                var y = 8.dp.toPx()
                while (y < size.height - 8.dp.toPx()) {
                    drawLine(meshColor, Offset(8.dp.toPx(), y), Offset(size.width - 8.dp.toPx(), y), strokeWidth = 1f)
                    y += 8.dp.toPx()
                }
            },
        contentAlignment = Alignment.Center
    ) {
        // A tube's digits are in front of each other, so one goes dark as the next lights up.
        if (!outline) StandByDigits(
            text = digit,
            moves = moves,
            rolls = false,
            color = glowColor.copy(alpha = 0.75f * flicker),
            fontSize = glowDigitSize,
            fontWeight = FontWeight.Black,
            style = clockDigits()
        )
        StandByDigits(
            text = digit,
            moves = moves,
            rolls = false,
            color = filamentColor.copy(alpha = 0.95f * flicker),
            fontSize = filamentDigitSize,
            fontWeight = clockWeight(FontWeight.Bold),
            style = clockDigits()
        )
    }
}

@Composable
private fun MinimalClock(
    now: LocalDateTime,
    ink: Color,
    soft: Color,
    night: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val is24 = android.text.format.DateFormat.is24HourFormat(context)
    val hourVal = if (is24) now.hour else (if (now.hour % 12 == 0) 12 else now.hour % 12)
    val hrStr = if (is24) String.format("%02d", hourVal) else hourVal.toString()
    val mnStr = String.format("%02d", now.minute)
    val moves = standByDigitsMove(night)
    val minimalDigitSize = 88.sp

    Column(modifier, verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StandByDigits(hrStr, moves = moves, color = ink, fontSize = minimalDigitSize, fontWeight = FontWeight.ExtraLight, style = clockDigits())
            Box(Modifier.width(2.dp).height(56.dp).background(soft.copy(alpha = 0.35f)))
            StandByDigits(mnStr, moves = moves, color = ink.copy(alpha = 0.75f), fontSize = minimalDigitSize, fontWeight = FontWeight.ExtraLight, style = clockDigits())
        }
        Spacer(Modifier.height(FolioSpace.TINY.dp))
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(FolioRadius.ROW.dp))
                .background(if (LocalStandByDim.current) Color.Transparent else Color.White.copy(alpha = if (night) 0.06f else 0.1f))
                .padding(horizontal = 14.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (!LocalStandBySample.current) Text(
                standByDate(now),
                color = soft,
                fontSize = FolioType.FOOTNOTE.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
private fun StandByInfo(
    now: LocalDateTime,
    status: DeviceStatus,
    ink: Color,
    soft: Color,
    cardBg: Color,
    night: Boolean,
    config: StandByEffectiveConfig,
    notifSummary: StandByNotifSummary,
    locked: Boolean,
    lockScreenShowNotifs: Boolean,
    onDismiss: (() -> Unit)?,
    modifier: Modifier,
) {
    StandByRoom(modifier.padding(vertical = FolioSpace.XXL.dp), FolioSpace.COMFY) {
        StandByStatusChips(status, ink, soft, config.showChargingLine)
        StandByCards(now, status, ink, soft, cardBg, night, config, notifSummary, locked, lockScreenShowNotifs, onDismiss)
    }
}

/** How much larger than on a Fold's outside screen everything beside the clock may get on a larger one. */
internal const val STANDBY_ROOM_MAX = 1.5f

/**
 * How much larger to draw what is beside the clock, for a half of [width] by [height] dp. The sizes in the code are right for half
 * of a Fold's outside screen; a larger half gets larger cards, with their text and buttons, and never smaller ones.
 */
internal fun standByRoomScale(width: Float, height: Float): Float = minOf(width / 450f, height / 320f).coerceIn(1f, STANDBY_ROOM_MAX)

/** The half beside or below the clock: centered, scrolling when it must, and drawn to the size of the room it has. */
@Composable
internal fun StandByRoom(modifier: Modifier, gap: Int, content: @Composable ColumnScope.() -> Unit) {
    StandBySized(modifier) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = FolioSpace.XXL.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(gap.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
            content = content,
        )
    }
}

/** Draws [content] to the size of the room it has ([standByRoomScale]). */
@Composable
private fun StandBySized(modifier: Modifier, content: @Composable () -> Unit) {
    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        val scale = if (LocalStandBySized.current) standByRoomScale(maxWidth.value, maxHeight.value) else 1f
        CompositionLocalProvider(
            LocalDensity provides androidx.compose.ui.unit.Density(density.density * scale, density.fontScale),
            LocalStandByRoomHeight provides maxHeight.value / scale,
            content = content,
        )
    }
}

/** How tall the half beside the clock is, in the dp of what is drawn in it. */
private val LocalStandByRoomHeight = androidx.compose.runtime.compositionLocalOf { Float.MAX_VALUE }

/** Only StandBy 2 sizes its cards to the screen; the first StandBy stays as it was. */
internal val LocalStandBySized = androidx.compose.runtime.staticCompositionLocalOf { false }

/** Told the key of a ringing call when one of its buttons is pressed. */
private val LocalStandByRingPress = androidx.compose.runtime.staticCompositionLocalOf<(String) -> Unit> { {} }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StandByStatusChips(status: DeviceStatus, ink: Color, soft: Color, showChargingLine: Boolean = false, keepRoom: Boolean = false) {
    val context = LocalContext.current
    val tick by rememberMinuteTick()
    val alarm = remember(tick) { UpNext.nextAlarm(context) }
    val chargeLine = formatStandByChargeLine(
        showChargingLine = showChargingLine,
        charging = status.charging,
        battery = status.battery,
        chargeFullInMs = status.chargeFullInMs,
        chargeOnHold = status.chargeOnHold,
        onHoldFormat = { pct -> context.getString(R.string.standby2_charge_on_hold, pct) },
        fullInFormat = { dur -> context.getString(R.string.standby2_charge_full_in, dur) },
        durationFormat = { hours, minutes ->
            when {
                hours > 0 && minutes > 0 -> context.getString(R.string.standby2_hours_minutes, hours, minutes)
                hours > 0 -> context.getString(R.string.standby2_hours, hours)
                else -> context.getString(R.string.standby2_minutes, minutes)
            }
        },
    )
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(FolioSpace.TINY.dp)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(28.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(FolioSpace.TINY.dp),
        ) {
            status.battery?.let { level ->
                InfoChip(if (status.charging) Icons.Rounded.BatteryChargingFull else Icons.Rounded.BatteryStd, "$level%", ink, soft)
            }
            standByAlarmText(alarm)?.let { InfoChip(Icons.Rounded.Alarm, it, ink, soft) }
        }
        // With [keepRoom] the line's place stays when there is nothing to say, so the clock above doesn't move as it comes and goes.
        (chargeLine ?: "".takeIf { keepRoom && showChargingLine })?.let { line ->
            Text(line, if (line.isEmpty()) Modifier.clearAndSetSemantics { } else Modifier, color = soft, fontSize = FolioType.COMPACT.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun StandByCards(
    now: LocalDateTime,
    status: DeviceStatus,
    ink: Color,
    soft: Color,
    cardBg: Color,
    night: Boolean,
    config: StandByEffectiveConfig,
    notifSummary: StandByNotifSummary,
    locked: Boolean,
    lockScreenShowNotifs: Boolean,
    onDismiss: (() -> Unit)?,
    /** Laptop pose: the cards have the half that lies flat to themselves, so the player's buttons can be big. */
    flatHalf: Boolean = false,
) {
    val context = LocalContext.current
    val tick by rememberMinuteTick()
    val lockHide = locked && !lockScreenShowNotifs
    val activity = IslandListenerService.activity.collectAsStateWithLifecycle().value
    val media = IslandListenerService.media.collectAsStateWithLifecycle().value ?: (activity as? IslandActivity.Media)
    val timer = IslandListenerService.timer.collectAsStateWithLifecycle().value ?: (activity as? IslandActivity.Timer)
    val call = (activity as? IslandActivity.Call)?.takeIf { config.activePackage }
    // A call has the place of the player and the cards below until it ends.
    val showMedia = !lockHide && media != null && config.playerStyle != StandByPlayerStyle.OFF

    if (config.timersBesideMedia && timer != null && !lockHide) {
        StandByTimerCard(timer, ink, soft, cardBg)
    }

    // Up Next / Interactive Widget Carousel while nothing is playing
    // Null until the calendar has been read, so the first card isn't picked before it's known whether anything is coming.
    val upcoming by produceState<List<UpNextEvent>?>(null, tick, lockHide) {
        value = if (lockHide) emptyList() else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { UpNext.events(context, limit = 1) }
    }
    val next = upcoming?.firstOrNull()
    // What it said stays while it fades out.
    val lastCall = remember { mutableStateOf(call) }
    if (call != null) lastCall.value = call
    val fade = FolioMotion.fade(LocalReduceMotion.current, 200)
    AnimatedContent(call != null, transitionSpec = { fadeIn(fade) togetherWith fadeOut(fade) using null }, contentAlignment = Alignment.Center, label = "standByCall") { inCall ->
        val shown = lastCall.value
        if (inCall && shown != null) { StandByCallCard(shown, named = !lockHide, ink, soft, cardBg, night); return@AnimatedContent }
        Column(verticalArrangement = Arrangement.spacedBy(FolioSpace.MEDIUM.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val cards = standByCards(config.upNext && UpNext.hasCalendar(context), LocalStandByRoomHeight.current, config.infoCards)
            if (!showMedia && cards.isNotEmpty() && !lockHide) {
                val ready = upcoming != null || StandByCard.UP_NEXT !in cards
                // Holding its place for the moment the calendar takes, instead of showing one card and then another.
                androidx.compose.runtime.key(ready) { StandByWidgetCarousel(
                    modifier = Modifier.alpha(if (ready) 1f else 0f),
                    shown = cards,
                    now = now,
                    status = status,
                    next = next,
                    ink = ink,
                    soft = soft,
                    cardBg = cardBg,
                    accentColor = if (night) soft else standByClockColor(config.clockColor),
                    night = night,
                ) }
            }

            if (showMedia && media != null) {
                val openMediaAction: (() -> Unit)? = if (!locked && onDismiss != null) {
                    {
                        IslandListenerService.open(context, media)
                        onDismiss()
                    }
                } else null
                // The player and the line under it are one piece, so the gap between them grows with the line instead of jumping.
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    when (config.playerStyle) {
                        StandByPlayerStyle.CARD -> StandByCleanPlayerCard(media, ink, soft, cardBg, night, config.nightColor, openMediaAction, flatHalf)
                        StandByPlayerStyle.COMPACT -> StandByCompactPlayerRow(media, ink, soft, cardBg, night, config.nightColor, openMediaAction)
                        StandByPlayerStyle.LEGACY_SLAB -> StandByLegacyMediaSlab(media, ink, soft, cardBg, night)
                        StandByPlayerStyle.OFF -> Unit
                    }
                    // Only where there is room for it and the player, so nothing has to scroll. It fades in as the player makes room, a new
                    // event crossfades with the last, and what it said stays while it fades out. Once each, nothing repeats.
                    val room = LocalStandByRoomHeight.current
                    val lineShown = next != null && config.activePackage && config.upNext && room >= if (config.playerStyle == StandByPlayerStyle.COMPACT) NEXT_LINE_COMPACT else NEXT_LINE_CARD
                    val lastNext = remember { mutableStateOf(next) }
                    if (lineShown) lastNext.value = next
                    val reduce = LocalReduceMotion.current
                    AnimatedVisibility(lineShown,
                        enter = if (reduce) EnterTransition.None
                            else fadeIn(FolioMotion.spring<Float>(FolioMotion.Appear)) + expandVertically(FolioMotion.spring<IntSize>(FolioMotion.Settle)),
                        exit = if (reduce) ExitTransition.None
                            else fadeOut(FolioMotion.spring<Float>(FolioMotion.Firm)) + shrinkVertically(FolioMotion.spring<IntSize>(FolioMotion.Settle)),
                        label = "standby next line") { // english-only
                        lastNext.value?.let { shown ->
                            ContentSwap(shown, "standby next event", Modifier.padding(top = FolioSpace.MEDIUM.dp)) { event -> // english-only
                                StandByNextLine(event, now, ink, soft, if (night) soft else standByClockColor(config.clockColor), night, flatHalf)
                            }
                        }
                    }
                }
            }
        }
    }

    if (notifSummary.totalCount > 0) {
        StandByNotifRow(notifSummary, soft, night, config.markShapes)
    }
}

/** What the card beside the clock can show. A swipe or a tap moves on to the next one. */
internal enum class StandByCard { UP_NEXT, MONTH, VITALS }

/** A month with six weeks and the chips above it need this much height. */
private const val STANDBY_MONTH_ROOM = 270f

/**
 * The cards for a room [height] dp tall: the next event with Up Next on and access to the [calendar], the month and the battery with
 * [info] on. Where a whole month doesn't fit (a Flip's cover) it would be cut off, as a swipe here changes the card and doesn't scroll.
 */
internal fun standByCards(calendar: Boolean, height: Float, info: Boolean = true): List<StandByCard> = StandByCard.entries.filter {
    when (it) {
        StandByCard.UP_NEXT -> calendar
        StandByCard.MONTH -> info && height >= STANDBY_MONTH_ROOM
        StandByCard.VITALS -> info
    }
}

/**
 * The card to open on: the [last] one left there, unless it isn't here or is Up Next with nothing coming ([hasEvent] false); then the
 * first one with something on it.
 */
internal fun standByFirstCard(shown: List<StandByCard>, last: String?, hasEvent: Boolean): Int {
    fun empty(card: StandByCard) = card == StandByCard.UP_NEXT && !hasEvent
    val first = shown.firstOrNull { it.name == last && !empty(it) } ?: shown.firstOrNull { !empty(it) }
    return shown.indexOf(first).coerceAtLeast(0)
}

@Composable
private fun StandByWidgetCarousel(
    shown: List<StandByCard>,
    now: LocalDateTime,
    status: DeviceStatus,
    next: UpNextEvent?,
    ink: Color,
    soft: Color,
    cardBg: Color,
    accentColor: Color,
    night: Boolean,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    val cards = shown.size
    val prefs = LocalContext.current.getSharedPreferences(SettingKeys.PREFS, 0)
    var widgetIndex by remember(shown) { mutableIntStateOf(standByFirstCard(shown, prefs.getString(SettingKeys.STANDBY_CARD, null), next != null)) }
    var swipeDirection by remember { mutableIntStateOf(1) }
    fun turn(by: Int) {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        swipeDirection = by
        widgetIndex = (widgetIndex + by + cards) % cards
        prefs.edit().putString(SettingKeys.STANDBY_CARD, shown[widgetIndex].name).apply()
    }
    var dragAccumulator by remember { mutableFloatStateOf(0f) }
    val threshold = with(LocalDensity.current) { 24.dp.toPx() }
    val place = stringResource(R.string.count_of_total, widgetIndex + 1, cards)

    Row(
        modifier = modifier
            .widthIn(max = 420.dp)
            .fillMaxWidth()
            .pointerInput(shown) {
                detectVerticalDragGestures(
                    onDragStart = { dragAccumulator = 0f },
                    onDragEnd = {
                        if (dragAccumulator < -threshold) {
                            turn(1)
                        } else if (dragAccumulator > threshold) {
                            turn(-1)
                        }
                        dragAccumulator = 0f
                    },
                    onDragCancel = { dragAccumulator = 0f }
                ) { change, dragAmount ->
                    change.consume()
                    dragAccumulator += dragAmount
                }
            }
            .semantics { stateDescription = place }
            .clickable(remember { MutableInteractionSource() }, null, onClickLabel = stringResource(R.string.next)) { turn(1) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        val reduceMotion = LocalReduceMotion.current
        Box(modifier = Modifier.weight(1f)) {
            androidx.compose.animation.AnimatedContent(
                targetState = widgetIndex,
                transitionSpec = {
                    if (reduceMotion) {
                        fadeIn(FolioMotion.fade(true)) togetherWith fadeOut(FolioMotion.fade(true))
                    } else if (swipeDirection > 0) {
                        (androidx.compose.animation.slideInVertically(animationSpec = FolioMotion.spring(FolioMotion.Quick)) { it / 2 } + androidx.compose.animation.fadeIn(FolioMotion.fadeInSpec(reduceMotion)))
                            .togetherWith(androidx.compose.animation.slideOutVertically(animationSpec = FolioMotion.spring(FolioMotion.Quick)) { -it / 2 } + androidx.compose.animation.fadeOut(FolioMotion.fadeOutSpec(reduceMotion)))
                    } else {
                        (androidx.compose.animation.slideInVertically(animationSpec = FolioMotion.spring(FolioMotion.Quick)) { -it / 2 } + androidx.compose.animation.fadeIn(FolioMotion.fadeInSpec(reduceMotion)))
                            .togetherWith(androidx.compose.animation.slideOutVertically(animationSpec = FolioMotion.spring(FolioMotion.Quick)) { it / 2 } + androidx.compose.animation.fadeOut(FolioMotion.fadeOutSpec(reduceMotion)))
                    }
                },
                label = "standby carousel card" // english-only
            ) { index ->
                when (shown.getOrNull(index)) {
                    StandByCard.MONTH -> StandByMonthWidget(now, ink, soft, cardBg, accentColor, night)
                    StandByCard.VITALS -> StandByVitalsWidget(status, ink, soft, cardBg, accentColor, night)
                    StandByCard.UP_NEXT -> StandByUpNextCard(next, now, ink, soft, cardBg, accentColor, night)
                    null -> Unit
                }
            }
        }
        Column(
            verticalArrangement = Arrangement.spacedBy(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // They only say where you are: a tap or a swipe anywhere on the card moves on.
            if (cards > 1) for (i in 0 until cards) {
                val isSelected = i == widgetIndex
                Box(
                    Modifier
                        .size(6.dp, if (isSelected) 16.dp else 6.dp)
                        .clip(CircleShape)
                        .background(if (isSelected) (if (night) soft else accentColor) else soft.copy(alpha = 0.4f))
                )
            }
        }
    }
}

/** "2:00 PM", "Tue 2:00 PM" on another day, or "Now, until 3:00 PM" once it has started, then where it is. */
@Composable
internal fun upNextWhen(event: UpNextEvent, now: LocalDateTime): String {
    val is24 = android.text.format.DateFormat.is24HourFormat(LocalContext.current)
    fun local(millis: Long) = LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault())
    // Today is under the clock already.
    fun near(at: LocalDateTime) = if (at.toLocalDate() == now.toLocalDate()) clockTime(at, is24) else dayAndTime(at, is24)
    val begin = local(event.begin)
    val end = local(event.end)
    val time = when {
        event.allDay -> {
            // An all-day event is kept at midnight UTC, so its day is the UTC date. It shows only when nothing timed comes first, which is
            // often tomorrow: then it says which day instead of a bare "All Day".
            val day = Instant.ofEpochMilli(event.begin).atZone(java.time.ZoneOffset.UTC).toLocalDate()
            val allDay = stringResource(R.string.all_day)
            if (day <= now.toLocalDate()) allDay else stringResource(R.string.standby2_time_and_place, dayName(day), allDay)
        }
        begin > now -> near(begin)
        else -> stringResource(R.string.standby2_now_until, near(end))
    }
    // A video call's place is its link, which says nothing to a person across the room.
    val place = event.location?.lineSequence()?.first()?.trim()?.takeIf { it.isNotEmpty() && "://" !in it }
    return if (place == null) time else stringResource(R.string.standby2_time_and_place, time, place)
}

/** How tall the room has to be for the next event under the player, for the small player and for the card. */
private const val NEXT_LINE_COMPACT = 190f
private const val NEXT_LINE_CARD = 300f

/** The next event on one line, under the player. */
@Composable
private fun StandByNextLine(event: UpNextEvent, now: LocalDateTime, ink: Color, soft: Color, accentColor: Color, night: Boolean, large: Boolean) {
    Row(Modifier.widthIn(max = if (large) 560.dp else 420.dp).fillMaxWidth().semantics(mergeDescendants = true) {}.testTag("standby-next-line"),
        horizontalArrangement = Arrangement.spacedBy(FolioSpace.SMALL.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(width = 3.dp, height = 18.dp).background(if (night) soft else event.color?.let { Color(it) } ?: accentColor, CircleShape))
        Text(event.title, Modifier.weight(1f, fill = false), color = ink, fontSize = FolioType.SUBHEAD.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        // Both give way on a narrow screen or at a large text size, so the title always keeps room to be read.
        Text(upNextWhen(event.copy(location = null), now), Modifier.weight(1f, fill = false), color = soft, fontSize = FolioType.SUBHEAD.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun StandByUpNextCard(
    next: UpNextEvent?,
    now: LocalDateTime,
    ink: Color,
    soft: Color,
    cardBg: Color,
    accentColor: Color,
    night: Boolean,
) {
    val cardRadius = RoundedCornerShape(FolioRadius.SHEET_TOP.dp)
    val barRadius = RoundedCornerShape(FolioSpace.HAIR.dp)

    if (next != null) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(cardRadius)
                .background(cardBg)
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .width(4.dp)
                    .height(40.dp)
                    .clip(barRadius)
                    .background(if (night) soft else next.color?.let { Color(it) } ?: accentColor)
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(next.title, color = ink, fontSize = FolioType.BODY.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(upNextWhen(next, now), color = soft, fontSize = FolioType.COMPACT.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(cardRadius)
                .background(cardBg)
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.08f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.CalendarToday, contentDescription = null, tint = if (night) soft else accentColor, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.standby2_no_events), color = ink, fontSize = FolioType.SUBHEAD.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text(stringResource(R.string.standby2_widget_calendar), color = soft, fontSize = FolioType.COMPACT.sp)
            }
        }
    }
}

/** Today's number on the month card: black reads on every clock color and every night ink, where white fell to 1.1:1. */
internal val STANDBY_TODAY_TEXT = Color.Black

/** The days of a week in the order [locale] writes them: Sunday first in the United States, Monday first in most of Europe. */
internal fun standByWeek(locale: java.util.Locale): List<java.time.DayOfWeek> =
    java.time.temporal.WeekFields.of(locale).firstDayOfWeek.let { first -> List(7) { first.plus(it.toLong()) } }

@Composable
internal fun StandByMonthWidget(
    now: LocalDateTime,
    ink: Color,
    soft: Color,
    cardBg: Color,
    accentColor: Color,
    night: Boolean,
) {
    val yearMonth = YearMonth.of(now.year, now.month)
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    val week = remember(locale) { standByWeek(locale) }
    val firstDayOfWeek = week.indexOf(yearMonth.atDay(1).dayOfWeek)
    val lengthOfMonth = yearMonth.lengthOfMonth()
    val currentDay = now.dayOfMonth
    val monthWidgetShape = RoundedCornerShape(FolioRadius.SHEET_TOP.dp)
    val daySize = 12.sp

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(monthWidgetShape)
            .background(cardBg)
            .padding(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                now.format(DateTimeFormatter.ofPattern(stringResource(R.string.standby2_month_year_pattern))).uppercase(),
                color = if (night) soft else accentColor,
                fontSize = FolioType.FOOTNOTE.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp
            )
            Icon(Icons.Rounded.CalendarMonth, contentDescription = null, tint = soft, modifier = Modifier.size(15.dp))
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
            week.forEach { day ->
                Text(day.getDisplayName(java.time.format.TextStyle.NARROW, locale), color = soft.copy(alpha = standByNightTextAlpha(night, 0.6f)), fontSize = daySize, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(24.dp), textAlign = TextAlign.Center)
            }
        }
        Spacer(Modifier.height(4.dp))
        val totalCells = ((firstDayOfWeek + lengthOfMonth + 6) / 7) * 7
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            for (row in 0 until (totalCells / 7)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
                    for (col in 0 until 7) {
                        val cellIdx = row * 7 + col
                        val dayNum = cellIdx - firstDayOfWeek + 1
                        val isValid = dayNum in 1..lengthOfMonth
                        val isToday = isValid && dayNum == currentDay
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .then(if (isToday) Modifier.background(if (night) ink else accentColor, CircleShape) else Modifier),
                            contentAlignment = Alignment.Center
                        ) {
                            if (isValid) {
                                Text(
                                    dayNum.toString(),
                                    color = if (isToday) STANDBY_TODAY_TEXT else (if (week[col] >= java.time.DayOfWeek.SATURDAY) soft.copy(alpha = standByNightTextAlpha(night, 0.5f)) else ink),
                                    fontSize = daySize,
                                    fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * The vitals card's charge color. By day a charger turns it green; at night it stays the night palette's [accent]
 * whatever the charger does, so plugging in changes the icon's shape and nothing gets brighter on a dim red face
 * (WCAG 2.3.1, beta 9 QA).
 */
internal fun standByVitalsTint(charging: Boolean, night: Boolean, accent: Color, idle: Color): Color = when {
    night -> accent
    charging -> FolioColors.GreenLight
    else -> idle
}

/** Where the power comes from, for the battery card. */
@androidx.annotation.StringRes
internal fun batteryPowerLine(status: DeviceStatus): Int = when {
    status.charging && status.wireless -> R.string.standby2_battery_wireless
    status.charging -> R.string.standby2_battery_cable
    status.chargeOnHold -> R.string.standby2_battery_held
    else -> R.string.standby2_vitals_battery
}

/** "88°F" or "31°C", in the unit the phone's region uses for the weather. */
internal fun batteryTemperature(celsius: Int, locale: java.util.Locale = java.util.Locale.getDefault()): String {
    val fahrenheit = weatherUnitFor(locale.country) == WeatherUnit.FAHRENHEIT
    val measure = if (fahrenheit) android.icu.util.Measure(Math.round(celsius * 9 / 5f + 32), android.icu.util.MeasureUnit.FAHRENHEIT)
        else android.icu.util.Measure(celsius, android.icu.util.MeasureUnit.CELSIUS)
    return android.icu.text.MeasureFormat.getInstance(locale, android.icu.text.MeasureFormat.FormatWidth.SHORT).format(measure)
}

@Composable
private fun StandByVitalsWidget(
    status: DeviceStatus,
    ink: Color,
    soft: Color,
    cardBg: Color,
    accentColor: Color,
    night: Boolean,
) {
    val vitalsShape = RoundedCornerShape(FolioRadius.SHEET_TOP.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(vitalsShape)
            .background(cardBg)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        val chargingState = stringResource(R.string.charging)
        Row(
            modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) { if (status.charging) stateDescription = chargingState },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(stringResource(R.string.battery), color = if (night) soft else accentColor, fontSize = FolioType.CAPTION.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            Icon(
                imageVector = if (status.charging) Icons.Rounded.Bolt else Icons.Rounded.BatteryFull,
                contentDescription = null,
                tint = standByVitalsTint(status.charging, night, accentColor, idle = FolioColors.RedLight),
                modifier = Modifier.size(18.dp)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(FolioSpace.LARGE.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(50.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val strokeWidth = 5.dp.toPx()
                    val pad = strokeWidth / 2f
                    drawArc(
                        color = Color.White.copy(alpha = 0.15f),
                        startAngle = -90f,
                        sweepAngle = 360f,
                        useCenter = false,
                        style = Stroke(strokeWidth, cap = StrokeCap.Round),
                        size = Size(size.width - strokeWidth, size.height - strokeWidth),
                        topLeft = Offset(pad, pad)
                    )
                    drawArc(
                        color = standByVitalsTint(status.charging, night, accentColor, idle = accentColor),
                        startAngle = -90f,
                        sweepAngle = 360f * ((status.battery ?: 0) / 100f),
                        useCenter = false,
                        style = Stroke(strokeWidth, cap = StrokeCap.Round),
                        size = Size(size.width - strokeWidth, size.height - strokeWidth),
                        topLeft = Offset(pad, pad)
                    )
                }
                Text(status.battery?.let { java.text.NumberFormat.getPercentInstance().format(it / 100.0) } ?: "–", color = ink, fontSize = FolioType.CAPTION.sp, fontWeight = FontWeight.Bold)
            }
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(stringResource(batteryPowerLine(status)), color = ink, fontSize = FolioType.FOOTNOTE.sp, fontWeight = FontWeight.SemiBold)
                status.batteryCelsius?.let { Text(stringResource(R.string.standby2_battery_at, batteryTemperature(it)), color = soft, fontSize = FolioType.CAPTION.sp) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StandByNotifRow(summary: StandByNotifSummary, soft: Color, night: Boolean, shapes: Boolean) {
    if (summary.types.isNotEmpty()) return StandByTypeMarks(summary.types, soft, night, shapes)
    FlowRow(
        modifier = Modifier.semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(FolioSpace.SMALL.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(FolioSpace.TINY.dp),
    ) {
        if (summary.dotColors.isNotEmpty()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
            ) {
                summary.dotColors.forEach { argb ->
                    val dotColor = if (night) soft else Color(argb)
                    androidx.compose.runtime.key(argb) { NewMark(argb, FolioSpace.SMALL.dp) { Box(Modifier.size(FolioSpace.MEDIUM.dp).clip(CircleShape).background(dotColor)) } }
                }
                if (summary.overflowApps > 0) {
                    Text(
                        stringResource(R.string.standby2_more_apps, summary.overflowApps),
                        color = soft,
                        fontSize = FolioType.COMPACT.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
        Text(
            stringResource(R.string.standby2_new_count, summary.totalCount),
            color = soft,
            fontSize = FolioType.SUBHEAD.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun StandByEdgeGlow(
    summary: StandByNotifSummary,
    mode: StandByNotifMode,
    night: Boolean,
) {
    val reduceMotion = LocalReduceMotion.current
    val glowAlpha = remember { Animatable(0f) }
    var glowColor by remember { mutableStateOf(FolioColors.Blue) }
    var lastGlowElapsedMs by remember { mutableLongStateOf(-1L) }
    var initialized by remember { mutableStateOf(false) }
    var lastSeenKey by remember { mutableStateOf<String?>(null) }
    var glowTriggerId by remember { mutableIntStateOf(0) }

    LaunchedEffect(summary.newestGlowKey, mode) {
        if (!initialized) {
            initialized = true
            lastSeenKey = summary.newestGlowKey
            return@LaunchedEffect
        }
        val key = summary.newestGlowKey
        if (key == null || key == lastSeenKey) return@LaunchedEffect
        lastSeenKey = key
        val nowElapsed = android.os.SystemClock.elapsedRealtime()
        if (!shouldTriggerStandByGlow(mode, reduceMotion, summary.newestGlowSilenced, nowElapsed, lastGlowElapsedMs)) {
            return@LaunchedEffect
        }
        lastGlowElapsedMs = nowElapsed
        glowColor = if (night) FolioColors.StandByNight else Color(summary.newestGlowColor ?: FolioColors.Value.Blue.toInt())
        glowTriggerId++
    }

    LaunchedEffect(glowTriggerId, reduceMotion) {
        if (reduceMotion || glowTriggerId == 0) {
            glowAlpha.snapTo(0f)
            return@LaunchedEffect
        }
        glowAlpha.snapTo(0f)
        glowAlpha.animateTo(StandBySafetyCaps.MAX_GLOW_ALPHA, tween(StandBySafetyCaps.GLOW_IN_MS))
        delay(StandBySafetyCaps.GLOW_HOLD_MS.toLong())
        glowAlpha.animateTo(0f, tween(StandBySafetyCaps.GLOW_OUT_MS))
    }

    val currentAlpha = glowAlpha.value
    if (currentAlpha > 0f && !reduceMotion) {
        val activeColor = (if (night) FolioColors.StandByNight else glowColor).copy(alpha = currentAlpha)
        Canvas(Modifier.fillMaxSize()) {
            val band = 36.dp.toPx()
            // Top edge inset glow
            drawRect(
                brush = Brush.verticalGradient(listOf(activeColor, Color.Transparent), startY = 0f, endY = band),
                size = size.copy(height = band),
            )
            // Bottom edge inset glow
            drawRect(
                brush = Brush.verticalGradient(listOf(Color.Transparent, activeColor), startY = size.height - band, endY = size.height),
                topLeft = androidx.compose.ui.geometry.Offset(0f, size.height - band),
                size = size.copy(height = band),
            )
            // Left edge inset glow
            drawRect(
                brush = Brush.horizontalGradient(listOf(activeColor, Color.Transparent), startX = 0f, endX = band),
                size = size.copy(width = band),
            )
            // Right edge inset glow
            drawRect(
                brush = Brush.horizontalGradient(listOf(Color.Transparent, activeColor), startX = size.width - band, endX = size.width),
                topLeft = androidx.compose.ui.geometry.Offset(size.width - band, 0f),
                size = size.copy(width = band),
            )
        }
    }
}

/** Who is calling, with the call's buttons large enough for a nightstand. On a locked phone that hides notifications it doesn't say who ([named]). */
@Composable
private fun StandByCallCard(call: IslandActivity.Call, named: Boolean, ink: Color, soft: Color, cardBg: Color, night: Boolean) {
    Column(
        Modifier
            .widthIn(max = 420.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(FolioRadius.PANEL.dp))
            .background(cardBg)
            // A miss between the buttons must not close StandBy.
            .pointerInput(Unit) { detectTapGestures { } }
            .padding(FolioSpace.LARGE.dp)
            .testTag("standby-call"),
        verticalArrangement = Arrangement.spacedBy(FolioSpace.MEDIUM.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FolioSpace.MEDIUM.dp)) {
            // At night a photo or an app's icon would be the brightest thing in the room.
            if (named && !night) CallAvatar(call, 48.dp) else CircleGlyph(Icons.Rounded.Call, ink, 48.dp)
            Column(Modifier.weight(1f)) {
                val state = stringResource(if (call.incoming) R.string.incoming_call else R.string.island_call)
                Text(if (named) call.title else state, Modifier.semantics { heading() }, color = ink, fontSize = FolioType.TITLE3.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!call.incoming) Chronometer(remember(call.key) { call.since ?: System.currentTimeMillis() }, false, soft, FolioType.CALLOUT.sp)
                else if (named) Text(state, color = soft, fontSize = FolioType.SUBHEAD.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        val pressed = LocalStandByRingPress.current
        CallButtons(call, 64.dp, nightInk = ink.takeIf { night }) { pressed(call.key) }
    }
}

@Composable
private fun StandByTimerCard(timer: IslandActivity.Timer, ink: Color, soft: Color, cardBg: Color) {
    val nowMs by produceState(System.currentTimeMillis(), timer.base, timer.countDown) {
        while (true) {
            value = System.currentTimeMillis()
            delay(1_000L)
        }
    }
    StandByTimerRow(timer.title, formatStandByTimer(timer.base, nowMs, timer.countDown), ink, soft, cardBg)
}

/** A timer's name and how much is [left] of it. */
@Composable
internal fun StandByTimerRow(title: String, left: String, ink: Color, soft: Color, cardBg: Color) {
    Row(
        Modifier
            .widthIn(max = 420.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(FolioRadius.CARD.dp))
            .background(cardBg)
            .padding(horizontal = FolioSpace.LARGE.dp, vertical = FolioSpace.MEDIUM.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Timer, null, tint = soft, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(FolioSpace.MEDIUM.dp))
        Text(
            title.ifBlank { stringResource(R.string.standby2_timer) },
            color = soft,
            fontSize = FolioType.BODY.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(FolioSpace.MEDIUM.dp))
        Text(
            left,
            color = ink,
            fontSize = FolioType.TITLE3.sp,
            fontWeight = FontWeight.SemiBold,
            style = clockDigits(),
        )
    }
}

/**
 * StandBy 2 cleaner Now Playing card (`docs/plan-standby-2.md` §5 Phase 3 & `2026-10-01-standby-now-playing-and-next.md` §2.2):
 * - Fixed `64.dp` art slot (`FolioRadius.CARD.dp` = `14.dp` corner radius) that never shifts whether art is present or absent;
 *   when `media.art` is null, centers `media.icon` at `40.dp` inside the `64.dp` tile (or `MusicNote` at `28.dp`).
 * - No slab background; at night album art is filtered through [nightArtColorMatrix] into StandBy hue.
 * - `2.dp` (`FolioSpace.HAIR.dp`) progress line during the day when `media.durationMs > 0L` (hidden at night).
 * - Three `48.dp` (`FolioTouch.MIN`) transport slots (`32.dp` Play/Pause glyph, `28.dp` skip glyphs at `0.7f` alpha) where
 *   Previous and Next enter the accessibility/touch tree only when offered by `PlaybackState.getActions()`.
 * - [large] (laptop pose) grows all of it to fill the flat half, and ignores touches for its first [SETTLE_MS].
 */
@Composable
internal fun StandByCleanPlayerCard(
    media: IslandActivity.Media,
    ink: Color,
    soft: Color,
    cardBg: Color,
    night: Boolean,
    nightColor: String = "red",
    onOpenMedia: (() -> Unit)? = null,
    large: Boolean = false,
) {
    val artFilter = remember(night, nightColor) {
        if (night) androidx.compose.ui.graphics.ColorFilter.colorMatrix(androidx.compose.ui.graphics.ColorMatrix(nightArtColorMatrix(nightColor)))
        else null
    }
    val headerClickModifier = if (onOpenMedia != null) Modifier.clickable(onClick = onOpenMedia) else Modifier
    // A hand setting the phone down on its flat half lands right where the buttons are.
    var settled by remember { mutableStateOf(!large) }
    LaunchedEffect(Unit) { delay(SETTLE_MS); settled = true }
    val ignoreTouches = if (settled) Modifier else Modifier.pointerInput(Unit) {
        awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } }
    }
    Column(
        Modifier.widthIn(max = if (large) 560.dp else 420.dp).fillMaxWidth().then(ignoreTouches),
        verticalArrangement = Arrangement.spacedBy(if (large) FolioSpace.LARGE.dp else FolioSpace.MEDIUM.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.then(headerClickModifier),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(if (large) 96.dp else 64.dp)
                    .clip(RoundedCornerShape(FolioRadius.CARD.dp))
                    .background(cardBg),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    media.art != null -> Image(
                        bitmap = media.art.asImageBitmap(),
                        contentDescription = null,
                        colorFilter = artFilter,
                        modifier = Modifier.fillMaxSize(),
                    )
                    media.icon != null -> Image(
                        bitmap = media.icon.asImageBitmap(),
                        contentDescription = null,
                        colorFilter = artFilter,
                        modifier = Modifier.size(40.dp),
                    )
                    else -> Icon(Icons.Rounded.MusicNote, null, tint = soft, modifier = Modifier.size(28.dp))
                }
            }
            Spacer(Modifier.width(FolioSpace.LARGE.dp))
            Column(Modifier.weight(1f)) {
                Text(media.title, color = ink, fontSize = (if (large) FolioType.TITLE3 else FolioType.BODY).sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                media.subtitle?.let { Text(it, color = soft, fontSize = (if (large) FolioType.CALLOUT else FolioType.SUBHEAD).sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
        if (!night && media.durationMs > 0L) {
            val currentPosMs by produceState(media.positionMs, media.token, media.playing, media.positionMs) {
                while (media.playing) {
                    value = (runCatching { media.controller.playbackState?.position }.getOrNull() ?: value).coerceAtLeast(0L)
                    delay(1_000L)
                }
            }
            val progress = (currentPosMs.toFloat() / media.durationMs.toFloat()).coerceIn(0f, 1f)
            val barRadius = FolioSpace.HAIR.dp
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(if (large) 4.dp else FolioSpace.HAIR.dp)
                    .clip(RoundedCornerShape(barRadius))
                    .background(Color.White.copy(alpha = 0.16f)),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(progress)
                        .fillMaxHeight()
                        .background(ink),
                )
            }
        }
        StandByTransportRow(media, ink, soft, night, large)
    }
}

@Composable
internal fun StandByCompactPlayerRow(
    media: IslandActivity.Media,
    ink: Color,
    soft: Color,
    cardBg: Color,
    night: Boolean,
    nightColor: String = "red",
    onOpenMedia: (() -> Unit)? = null,
) {
    val artBitmap = media.art ?: media.icon
    val artFilter = remember(night, nightColor) {
        if (night) androidx.compose.ui.graphics.ColorFilter.colorMatrix(androidx.compose.ui.graphics.ColorMatrix(nightArtColorMatrix(nightColor)))
        else null
    }
    val t = runCatching { media.controller.transportControls }.getOrNull()
    val compactArtRadius = FolioSpace.SNUG.dp
    val openModifier = if (onOpenMedia != null) Modifier.clickable(onClick = onOpenMedia) else Modifier
    Row(
        Modifier.widthIn(max = 420.dp).fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).semantics(mergeDescendants = true) {}.then(openModifier),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(FolioSpace.XXL.dp)
                    .clip(RoundedCornerShape(compactArtRadius))
                    .background(cardBg),
                contentAlignment = Alignment.Center,
            ) {
                if (artBitmap != null) {
                    Image(artBitmap.asImageBitmap(), null, colorFilter = artFilter, modifier = Modifier.fillMaxSize())
                } else {
                    Icon(Icons.Rounded.MusicNote, null, tint = soft, modifier = Modifier.size(FolioSpace.COMFY.dp))
                }
            }
            Spacer(Modifier.width(FolioSpace.MEDIUM.dp))
            Column(Modifier.weight(1f)) {
                Text(media.title, color = ink, fontSize = FolioType.BODY.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                media.subtitle?.let { Text(it, color = soft, fontSize = FolioType.SUBHEAD.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
        Box(
            Modifier
                .minimumInteractiveComponentSize()
                .size(FolioTouch.MIN.dp)
                .clip(CircleShape)
                .clickable { if (media.playing) t?.pause() else t?.play() },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (media.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                stringResource(if (media.playing) R.string.pause else R.string.play),
                tint = ink,
                modifier = Modifier.size(28.dp),
            )
        }
    }
}

@Composable
private fun StandByLegacyMediaSlab(media: IslandActivity.Media, ink: Color, soft: Color, cardBg: Color, night: Boolean) {
    BoxWithConstraints(Modifier.widthIn(max = 420.dp).fillMaxWidth().clip(RoundedCornerShape(28.dp))
        .background(cardBg).padding(16.dp)) {
        // On a narrow card (the cover's half of the screen) the controls go under the title, so the title has the
        // card's width instead of a third of it and breaks between words rather than inside one.
        val stacked = maxWidth < 360.dp
        val art: @Composable () -> Unit = {
            media.icon?.let { Image(it.asImageBitmap(), null, Modifier.size(52.dp).clip(RoundedCornerShape(12.dp))) }
            Spacer(Modifier.width(14.dp))
        }
        val words: @Composable (Modifier) -> Unit = { m ->
            Column(m) {
                Text(media.title, color = ink, fontSize = FolioType.BODY.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                media.subtitle?.let { Text(it, color = soft, fontSize = FolioType.COMPACT.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
        if (stacked) Column(verticalArrangement = Arrangement.spacedBy(FolioSpace.SMALL.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) { art(); words(Modifier.weight(1f)) }
            StandByTransportRow(media, ink, soft, night)
        } else Row(verticalAlignment = Alignment.CenterVertically) {
            art()
            words(Modifier.weight(1f))
            StandByTransportControls(media, ink, soft, night)
        }
    }
}

@Composable
private fun StandByTransportRow(media: IslandActivity.Media, ink: Color, soft: Color = ink, night: Boolean = false, large: Boolean = false) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StandByTransportControls(media, ink, soft, night, large)
    }
}

@Composable
private fun StandByTransportControls(media: IslandActivity.Media, ink: Color, soft: Color = ink, night: Boolean = false, large: Boolean = false) {
    val t = runCatching { media.controller.transportControls }.getOrNull()
    val playSize = if (large) 88.dp else FolioTouch.MIN.dp
    val skipSize = if (large) 72.dp else FolioTouch.MIN.dp
    val skipGlyph = if (large) 44.dp else 28.dp
    // A bright disc would glare in a dark room, so at night the large Play is only its sign.
    val disc = large && !night
    val skipTint = if (night) soft else ink.copy(alpha = 0.7f)
    if (media.canSkipPrevious) {
        Box(
            Modifier
                .minimumInteractiveComponentSize()
                .size(skipSize)
                .clip(CircleShape)
                .clickable { t?.skipToPrevious() },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.SkipPrevious,
                stringResource(R.string.previous_track),
                tint = skipTint,
                modifier = Modifier.size(skipGlyph),
            )
        }
    } else {
        Spacer(Modifier.size(skipSize))
    }
    Box(
        Modifier
            .minimumInteractiveComponentSize()
            .size(playSize)
            .clip(CircleShape)
            .then(if (disc) Modifier.background(ink) else Modifier)
            .clickable { if (media.playing) t?.pause() else t?.play() },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (media.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            stringResource(if (media.playing) R.string.pause else R.string.play),
            tint = if (disc) Color.Black else ink,
            modifier = Modifier.size(if (large) 52.dp else FolioSpace.HUGE.dp),
        )
    }
    if (media.canSkipNext) {
        Box(
            Modifier
                .minimumInteractiveComponentSize()
                .size(skipSize)
                .clip(CircleShape)
                .clickable { t?.skipToNext() },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.SkipNext,
                stringResource(R.string.next_track),
                tint = skipTint,
                modifier = Modifier.size(skipGlyph),
            )
        }
    } else {
        Spacer(Modifier.size(skipSize))
    }
}

@Composable
internal fun InfoChip(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, ink: Color, soft: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = soft, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, color = ink, fontSize = FolioType.TITLE3.sp, fontWeight = FontWeight.Medium)
    }
}

private const val ENTER_DELAY_MS = 2_500L
/** How much wider than tall a tent's screen has to be for the clock and the cards to sit side by side. */
internal const val SIDE_BY_SIDE_RATIO = 1.35f
private const val VIDEO_RECHECK_MS = 5_000L
private const val TOUCH_WAKE_HOLD_MS = 8_000L
/** How long the clock's controls wait for a touch before they close without saving. */
private const val EDIT_IDLE_MS = 120_000L

/** How long a new posture's layout takes to appear. */
private const val POSTURE_FADE_MS = 350
/** How long "Unlock to customize" stays after a locked phone's clock was held. */
private const val UNLOCK_HINT_MS = 3_000L

/** The hint to hold the clock: once StandBy has settled, and for long enough to read. */
internal const val HOLD_HINT_AFTER_MS = 1_500L
internal const val HOLD_HINT_MS = 5_000L

/** Into the night colors and brightness, slowly enough not to notice, and back, quickly enough to be of use. */
internal const val NIGHT_COMES_MS = 1_800
internal const val NIGHT_GOES_MS = 400
/** How far a finger goes sideways, in dp, for the next clock. A long swipe goes through several. */
private const val SWIPE_STEP = 72

/** m/s² of gravity along the phone's x axis that counts as on its side: up to about 60° of lean back on a stand. */
private const val SIDEWAYS_GRAVITY = 5f
