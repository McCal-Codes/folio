package com.mccal.folio

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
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
import androidx.core.content.edit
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

/**
 * The tent the person taught StandBy, on a Fold that can't tell a tent by itself (no hinge sensor, and a device state that names
 * none). One per phone, kept in "folio" and left out of a setup backup, since another phone stands its own way.
 */
internal object TaughtTent {
    const val KEY = "tent_taught"

    private fun prefs(context: Context) = context.getSharedPreferences("folio", 0)

    fun get(context: Context): StandAngle? =
        StandAngles.fromJson(runCatching { JSONArray(prefs(context).getString(KEY, null) ?: return null) }.getOrNull()).firstOrNull()

    /** Saves [tent] in place of any before it, or forgets it with null. */
    fun set(context: Context, tent: StandAngle?) =
        prefs(context).edit { if (tent == null) remove(KEY) else putString(KEY, StandAngles.toJson(listOf(tent)).toString()) }
}

/** [TaughtTent], kept up to date while it is taught or forgotten. */
@Composable
internal fun rememberTaughtTent(): StandAngle? {
    val context = LocalContext.current
    var tent by remember { mutableStateOf(TaughtTent.get(context)) }
    DisposableEffect(context) {
        val prefs = context.getSharedPreferences("folio", 0)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> if (key == TaughtTent.KEY) tent = TaughtTent.get(context) }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return tent
}

/** What came of teaching: a new stand, or why nothing was saved. */
internal sealed interface StandLesson {
    data class Saved(val stand: StandAngle) : StandLesson
    data object TooFlat : StandLesson

    /** On its side, or a stand that is already saved: StandBy starts there anyway. */
    data object AlreadyWorks : StandLesson
    data object NeverSettled : StandLesson

    /** A tent that isn't on its side, where StandBy looks for one. */
    data object NotOnSide : StandLesson

    /** A tent taught with Settings on the inner screen, where a tent can't be. */
    data object NotOnCover : StandLesson
}

/**
 * Listens to the phone being put on its stand. The first [HANDS_MS] don't count, because the phone is still in the hand that
 * tapped the button; after that the first angle held as steadily as a set-down phone is the stand. A [tent] must be on its side
 * like the tent StandBy looks for, or upright on a [flip].
 */
internal class StandTeacher(private val saved: List<StandAngle>, private val tent: Boolean = false, private val flip: Boolean = false) {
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
            tent && !motion.sideways && !flip -> StandLesson.NotOnSide
            !tent && (motion.sideways || StandAngles.on(saved, angle, already = false)) -> StandLesson.AlreadyWorks
            StandAngles.tooFlat(angle) -> StandLesson.TooFlat
            else -> StandLesson.Saved(angle)
        }
    }

    companion object {
        const val HANDS_MS = 2_000L
        const val GIVE_UP_MS = 45_000L

        /** Why a tent can't be taught right now, before listening: only on the cover screen, where a tent stands. */
        fun tentRefusal(onCover: Boolean): StandLesson? = StandLesson.NotOnCover.takeUnless { onCover }
    }
}

/** One teaching at a time: whether it is listening, what came of the last one, and the buzz that says so. */
private class StandLessons(private val haptic: HapticFeedback, private val onSaved: (StandAngle) -> Unit) {
    var listening by mutableStateOf(false)
    var lesson by mutableStateOf<StandLesson?>(null)

    fun start() { lesson = null; listening = true }

    /** The teacher's answer, once: a late reading after Cancel says nothing. */
    fun finish(result: StandLesson) { if (listening) { listening = false; tell(result) } }

    fun tell(result: StandLesson) {
        lesson = result
        if (result is StandLesson.Saved) onSaved(result.stand)
        haptic.performHapticFeedback(if (result is StandLesson.Saved) HapticFeedbackType.Confirm else HapticFeedbackType.Reject)
    }
}

/** The sensor runs only while [StandLessons.listening], with the screen kept on, and gives up when the phone never settles. */
@Composable
private fun rememberStandLessons(teacher: () -> StandTeacher, onSaved: (StandAngle) -> Unit): StandLessons {
    val context = LocalContext.current
    val view = LocalView.current
    val haptic = LocalHapticFeedback.current
    val save by rememberUpdatedState(onSaved)
    val makeTeacher by rememberUpdatedState(teacher)
    val lessons = remember { StandLessons(haptic) { save(it) } }
    DisposableEffect(lessons.listening) {
        if (!lessons.listening) return@DisposableEffect onDispose { }
        val sensors = context.getSystemService(SensorManager::class.java)
        val teaching = makeTeacher()
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                teaching.add(event.values[0], event.values[1], event.values[2], event.timestamp / 1_000_000)?.let(lessons::finish)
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
    LaunchedEffect(lessons.listening) {
        if (lessons.listening) { delay(StandTeacher.GIVE_UP_MS + 5_000); lessons.finish(StandLesson.NeverSettled) }
    }
    return lessons
}

/** A saved angle and its Forget button. */
@Composable
private fun StandRow(name: String, tag: String, onForget: () -> Unit) {
    val forget = stringResource(R.string.standby_stand_forget)
    Row(Modifier.fillMaxWidth().heightIn(min = FolioRow.ACTION.dp), horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Text(forget, Modifier.testTag(tag).heightIn(min = FolioRow.ACTION.dp)
            .clickable(role = Role.Button, onClick = onForget)
            .semantics { contentDescription = "$forget, $name" }
            .padding(start = FolioSpace.LARGE.dp).wrapContentHeight(Alignment.CenterVertically),
            style = MaterialTheme.typography.bodyLarge, color = LocalAccent.current.ink)
    }
}

/** What came of the last lesson, read out as it appears. */
@Composable
private fun StandLessonNote(lesson: StandLesson, tag: String, saved: Int = R.string.standby_stand_saved) {
    CardNote(stringResource(when (lesson) {
        is StandLesson.Saved -> saved
        StandLesson.TooFlat -> R.string.standby_stand_flat
        StandLesson.AlreadyWorks -> R.string.standby_stand_known
        StandLesson.NeverSettled -> R.string.standby_stand_unsettled
        StandLesson.NotOnSide -> R.string.standby_tent_not_on_side
        StandLesson.NotOnCover -> R.string.standby_tent_not_on_cover
    }), Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag(tag))
}

/**
 * Settings › Fold & Displays › Your stand. One button: put the phone on its stand, let go, and it is saved with a buzz. The
 * sensor runs only while it is listening, and nothing but the angle is kept.
 */
@Composable
internal fun StandByStandsCard(stands: List<StandAngle>, onStands: (List<StandAngle>) -> Unit) {
    val saved by rememberUpdatedState(stands)
    val lessons = rememberStandLessons({ StandTeacher(saved) }) { onStands(saved + it) }

    SettingsCard(stringResource(R.string.standby_stand_title)) {
        stands.forEachIndexed { i, stand ->
            StandRow(stringResource(R.string.standby_stand_row, i + 1, stand.lean), "stand-forget-$i") {
                lessons.lesson = null; onStands(stands.filterIndexed { n, _ -> n != i })
            }
        }
        if (lessons.listening) {
            Text(stringResource(R.string.standby_stand_listening), Modifier.fillMaxWidth().padding(vertical = FolioSpace.COMPACT.dp)
                .semantics { liveRegion = LiveRegionMode.Polite }.testTag("stand-listening"), style = MaterialTheme.typography.bodyLarge)
            CardAction(stringResource(R.string.cancel), Modifier.fillMaxWidth().testTag("stand-cancel"), onClick = { lessons.listening = false })
        } else if (stands.size < StandAngles.MAX) {
            CardAction(stringResource(R.string.standby_stand_teach), Modifier.fillMaxWidth().testTag("stand-teach"), onClick = lessons::start)
        }
        lessons.lesson?.let { StandLessonNote(it, "stand-lesson") }
        CardNote(stringResource(R.string.standby_stand_note))
    }
}

/**
 * Settings › Fold & Displays › Your tent, on a Fold that can't tell a tent by itself ([tentTeachable]). With Settings on the cover
 * screen, stand the phone as a tent, tap and let go: the angle is saved with a buzz, and the tent switch and its light appear.
 * Teaching again replaces it. Where Shizuku runs, Read it with Shizuku asks the phone's device state once which state is the tent
 * ([readTentWithShizuku]); when it finds one, [onTentFound] runs, the phone is no longer teachable and the card shows the answer until the page closes.
 */
@Composable
internal fun StandByTentCard(onTentFound: () -> Unit = {}) {
    val context = LocalContext.current
    val onCover = !LocalConfiguration.current.fitsRegularHomeLayout()
    val tent = rememberTaughtTent()
    val flip = remember { FlipPhone.known(context) }
    val lessons = rememberStandLessons({ StandTeacher(emptyList(), tent = true, flip = flip) }) { TaughtTent.set(context, it) }

    SettingsCard(stringResource(R.string.standby_tent_title)) {
        tent?.let { StandRow(stringResource(R.string.standby_tent_row, it.lean), "tent-forget") { lessons.lesson = null; TaughtTent.set(context, null) } }
        if (lessons.listening) {
            Text(stringResource(R.string.standby_tent_listening), Modifier.fillMaxWidth().padding(vertical = FolioSpace.COMPACT.dp)
                .semantics { liveRegion = LiveRegionMode.Polite }.testTag("tent-listening"), style = MaterialTheme.typography.bodyLarge)
            CardAction(stringResource(R.string.cancel), Modifier.fillMaxWidth().testTag("tent-cancel"), onClick = { lessons.listening = false })
        } else {
            CardAction(stringResource(R.string.standby_tent_teach), Modifier.fillMaxWidth().testTag("tent-teach"),
                onClick = { StandTeacher.tentRefusal(onCover)?.let(lessons::tell) ?: lessons.start() })
        }
        lessons.lesson?.let { StandLessonNote(it, "tent-lesson", saved = R.string.standby_tent_saved) }
        if (!lessons.listening) ShizukuTentAction(onTentFound)
        CardNote(stringResource(R.string.standby_tent_note))
    }
}

/** Read it with Shizuku, shown only while Shizuku runs (allowed or not yet), and a one-line answer after a read. */
@Composable
private fun ShizukuTentAction(onTentFound: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val broker = remember { SystemBridge.broker(context) }
    var state by remember { mutableStateOf(broker.state(FolioCapability.DEVICE_STATE_NAMES)) }
    var reading by remember { mutableStateOf(false) }
    var answer by remember { mutableStateOf<Int?>(null) }
    DisposableEffect(Unit) { onDispose { SystemBridge.forgetShizukuRequest() } }
    fun read() {
        reading = true
        scope.launch {
            val found = withContext(Dispatchers.IO) { readTentWithShizuku(context) }
            reading = false
            answer = when (found) {
                ShizukuTentRead.FOUND -> R.string.standby_tent_shizuku_found
                ShizukuTentRead.NO_TENT -> R.string.standby_tent_shizuku_none
                ShizukuTentRead.COULD_NOT_TELL -> R.string.standby_tent_shizuku_failed
            }
            if (found == ShizukuTentRead.FOUND) onTentFound()
        }
    }
    // Once the tent is found there's nothing left to read, so only the answer stays.
    if (answer != R.string.standby_tent_shizuku_found && (state.available || state.reason == UnavailableReason.NOT_GRANTED)) {
        CardAction(stringResource(R.string.standby_tent_shizuku), Modifier.fillMaxWidth().testTag("tent-shizuku"), enabled = !reading, onClick = {
            answer = null
            if (state.available) read()
            else SystemBridge.requestShizuku { allowed ->
                state = broker.state(FolioCapability.DEVICE_STATE_NAMES)
                if (allowed && state.available) read() else answer = R.string.standby_tent_shizuku_denied
            }
        })
    }
    answer?.let { CardNote(stringResource(it), Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("tent-shizuku-answer")) }
}
