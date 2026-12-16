package com.mccal.folio

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.json.JSONArray
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** How a stand holds the phone: the direction of gravity in the phone's own axes, length 1. */
data class StandAngle(val x: Float, val y: Float, val z: Float) {
    /** How far the screen leans back from straight up, in whole degrees. */
    val lean: Int get() = Math.toDegrees(asin(abs(z).coerceAtMost(1f)).toDouble()).roundToInt()

    /** The angle between two stands, in degrees. */
    fun degreesTo(o: StandAngle): Float =
        Math.toDegrees(acos((x * o.x + y * o.y + z * o.z).coerceIn(-1f, 1f)).toDouble()).toFloat()

    companion object {
        /** From an accelerometer reading, or null when it is too weak to have a direction (falling, or a bad reading). */
        fun of(x: Float, y: Float, z: Float): StandAngle? {
            val length = sqrt(x * x + y * y + z * z)
            return if (length.isNaN() || length < 1f) null else StandAngle(x / length, y / length, z / length)
        }
    }
}

/**
 * The stands the person taught StandBy (Settings › Fold & Displays). StandBy starts on its side without being taught; this
 * adds the angles it would otherwise refuse, like a charger that holds the phone upright.
 */
internal object StandAngles {
    const val MAX = 4

    /** A phone this close to a saved stand is on it; once there it stays until it is clearly off, so the edge can't flicker. */
    private const val ENTER_DEG = 12f
    private const val EXIT_DEG = 18f

    /** Closer to lying flat than this, a saved angle would match any table. */
    private const val FLAT_DEG = 25

    fun on(stands: List<StandAngle>, now: StandAngle?, already: Boolean): Boolean =
        now != null && stands.any { it.degreesTo(now) <= if (already) EXIT_DEG else ENTER_DEG }

    fun tooFlat(angle: StandAngle): Boolean = angle.lean > 90 - FLAT_DEG

    fun toJson(stands: List<StandAngle>): JSONArray = JSONArray().apply {
        stands.forEach { s -> put(JSONArray().apply { for (v in listOf(s.x, s.y, s.z)) put((v * 1000).roundToInt() / 1000.0) }) }
    }

    /** Reads what [toJson] wrote. Anything unreadable, flat or over [MAX] is left out: a backup can come from anywhere. */
    fun fromJson(a: JSONArray?): List<StandAngle> = if (a == null) emptyList() else (0 until a.length()).mapNotNull { i ->
        a.optJSONArray(i)?.takeIf { it.length() == 3 }?.let { v ->
            val (x, y, z) = (0..2).map { v.optDouble(it, 0.0).toFloat() * SensorManager.GRAVITY_EARTH }
            StandAngle.of(x, y, z)
        }?.takeUnless(::tooFlat)
    }.take(MAX)
}

/** What came of teaching: a new stand, or why nothing was saved. */
internal sealed interface StandLesson {
    data class Saved(val stand: StandAngle) : StandLesson
    data object TooFlat : StandLesson

    /** On its side, or a stand that is already saved: StandBy starts there anyway. */
    data object AlreadyWorks : StandLesson
    data object NeverSettled : StandLesson
}

/**
 * Listens to the phone being put on its stand. The first [HANDS_MS] don't count, because the phone is still in the hand that
 * tapped the button; after that the first angle held as steadily as a set-down phone is the stand.
 */
internal class StandTeacher(private val saved: List<StandAngle>) {
    private val tracker = StillnessTracker(windowMs = 2_000, tolerance = LEANING_STILL)
    private var startMs = -1L

    /** What was learned, or null while still waiting. */
    fun add(x: Float, y: Float, z: Float, timeMs: Long): StandLesson? {
        if (startMs < 0) startMs = timeMs
        val waited = timeMs - startMs
        if (waited < HANDS_MS) return null
        val motion = tracker.add(x, y, z, timeMs)
        val angle = tracker.average
        return when {
            !motion.still || angle == null -> if (waited > GIVE_UP_MS) StandLesson.NeverSettled else null
            motion.sideways || StandAngles.on(saved, angle, already = false) -> StandLesson.AlreadyWorks
            StandAngles.tooFlat(angle) -> StandLesson.TooFlat
            else -> StandLesson.Saved(angle)
        }
    }

    companion object {
        const val HANDS_MS = 2_000L
        const val GIVE_UP_MS = 45_000L
    }
}

/**
 * Settings › Fold & Displays › Your stand. One button: put the phone on its stand, let go, and it is saved with a buzz. The
 * sensor runs only while it is listening, and nothing but the angle is kept.
 */
@Composable
internal fun StandByStandsCard(stands: List<StandAngle>, onStands: (List<StandAngle>) -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val haptic = LocalHapticFeedback.current
    var listening by remember { mutableStateOf(false) }
    var lesson by remember { mutableStateOf<StandLesson?>(null) }
    val saved by rememberUpdatedState(stands)
    val save by rememberUpdatedState(onStands)
    fun finish(result: StandLesson) {
        if (!listening) return
        listening = false
        lesson = result
        if (result is StandLesson.Saved) save(saved + result.stand)
        haptic.performHapticFeedback(if (result is StandLesson.Saved) HapticFeedbackType.Confirm else HapticFeedbackType.Reject)
    }
    DisposableEffect(listening) {
        if (!listening) return@DisposableEffect onDispose { }
        val sensors = context.getSystemService(SensorManager::class.java)
        val teacher = StandTeacher(saved)
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                teacher.add(event.values[0], event.values[1], event.values[2], event.timestamp / 1_000_000)?.let(::finish)
            }
            override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
        }
        val before = view.keepScreenOn
        view.keepScreenOn = true
        sensors?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            ?.let { sensors.registerListener(listener, it, SensorManager.SENSOR_DELAY_NORMAL) }
        onDispose { sensors?.unregisterListener(listener); view.keepScreenOn = before }
    }
    // A phone without the sensor, or one that stops sending readings, must not listen for good.
    LaunchedEffect(listening) {
        if (listening) { delay(StandTeacher.GIVE_UP_MS + 5_000); finish(StandLesson.NeverSettled) }
    }

    SettingsCard(stringResource(R.string.standby_stand_title)) {
        stands.forEachIndexed { i, stand ->
            val name = stringResource(R.string.standby_stand_row, i + 1, stand.lean)
            val forget = stringResource(R.string.standby_stand_forget)
            Row(Modifier.fillMaxWidth().heightIn(min = FolioRow.ACTION.dp), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Text(forget, Modifier.testTag("stand-forget-$i").heightIn(min = FolioRow.ACTION.dp)
                    .clickable(role = Role.Button) { lesson = null; onStands(stands.filterIndexed { n, _ -> n != i }) }
                    .semantics { contentDescription = "$forget, $name" }
                    .padding(start = FolioSpace.LARGE.dp).wrapContentHeight(Alignment.CenterVertically),
                    style = MaterialTheme.typography.bodyLarge, color = LocalAccent.current.ink)
            }
        }
        if (listening) {
            Text(stringResource(R.string.standby_stand_listening), Modifier.fillMaxWidth().padding(vertical = FolioSpace.COMPACT.dp)
                .semantics { liveRegion = LiveRegionMode.Polite }.testTag("stand-listening"), style = MaterialTheme.typography.bodyLarge)
            CardAction(stringResource(R.string.cancel), Modifier.fillMaxWidth().testTag("stand-cancel"), onClick = { listening = false })
        } else if (stands.size < StandAngles.MAX) {
            CardAction(stringResource(R.string.standby_stand_teach), Modifier.fillMaxWidth().testTag("stand-teach"),
                onClick = { lesson = null; listening = true })
        }
        lesson?.let { result ->
            CardNote(stringResource(when (result) {
                is StandLesson.Saved -> R.string.standby_stand_saved
                StandLesson.TooFlat -> R.string.standby_stand_flat
                StandLesson.AlreadyWorks -> R.string.standby_stand_known
                StandLesson.NeverSettled -> R.string.standby_stand_unsettled
            }), Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("stand-lesson"))
        }
        CardNote(stringResource(R.string.standby_stand_note))
    }
}
