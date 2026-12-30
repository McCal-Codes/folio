package com.mccal.folio

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import kotlinx.coroutines.delay
import java.util.Locale

/** The Fold page's words stay English, one per line, like the rest of Folio Dev's pages. */
private object FoldText {
    const val TITLE = "Fold and posture" // english-only
    const val SHOW = "Show live readings" // english-only
    const val HIDE = "Stop reading" // english-only
    const val COPY = "Copy readings" // english-only
    const val CLIP = "Folio fold readings" // english-only
    const val NOTE = "Read only while this is open. Nothing is stored or sent." // english-only
    const val CHANGES = "Changes, newest first" // english-only
}

/** Everything the Fold page shows, read at one moment. Null means the phone didn't say. */
internal data class FoldReading(
    val hinge: Float? = null,
    val hingeKind: HingeCapability = HingeCapability.POSTURE_ONLY,
    /** Android's window library: what it calls the fold and where the crease is, or null when it reports no fold. */
    val fold: String? = null,
    /** The device state's own name, like TENT, from the interface [DeviceStateTent] reads. */
    val deviceState: String? = null,
    val gravity: Triple<Float, Float, Float>? = null,
    val widthDp: Int = 0,
    val heightDp: Int = 0,
    val signals: StandBySignals = StandBySignals(),
    val ways: StandByWays = StandByWays(halfOpen = false, charging = false, tent = false),
    val posture: StandByPosture? = null,
)

/** The page as rows of label and value, the same for the screen and the copied text. */
internal object FoldReadout {
    private const val NONE = "not reported" // english-only

    fun rows(r: FoldReading): List<Pair<String, String>> = listOf(
        "Hinge" to (r.hinge?.let { "%.0f°".format(Locale.US, it) } ?: NONE), // english-only
        "Hinge sensor" to when (r.hingeKind) { // english-only
            HingeCapability.CONTINUOUS -> "every angle"
            HingeCapability.STEPPED -> "a few fixed steps"
            HingeCapability.POSTURE_ONLY -> "no reading yet"
        },
        "Android's fold" to (r.fold ?: NONE), // english-only
        "Device state" to (r.deviceState ?: NONE), // english-only
        "Gravity x, y, z" to (r.gravity?.let { (x, y, z) -> "%.1f, %.1f, %.1f".format(Locale.US, x, y, z) } ?: NONE), // english-only
        "On its side" to yes(r.signals.sideways), // english-only
        "On a taught stand" to yes(r.signals.onStand), // english-only
        "Set down" to yes(r.signals.still), // english-only
        "Plugged in" to yes(r.signals.plugged), // english-only
        "Window" to "${r.widthDp} x ${r.heightDp} dp, ${if (r.signals.onCover) "phone-sized" else "unfolded"}", // english-only
        "Learned to be a Flip" to yes(r.signals.flip), // english-only
        "StandBy's layout" to (r.posture?.name?.lowercase() ?: NONE), // english-only
        "StandBy" to decision(r), // english-only
    )

    /** What StandBy decides from these readings, and why: the way it would start, or the one thing it waits for. */
    fun decision(r: FoldReading): String {
        val way = standByWay(r.ways, r.signals)
        if (way != null) return "would start: ${words(way.name)}" // english-only
        val readiness = standByReadiness(r.ways, r.signals)
        val next = standByNextStep(readiness) ?: return "every way is off"
        val route = readiness.minBy { it.missing.size }.route
        return "waiting for ${words(next.name)} (${words(route.name)})" // english-only
    }

    fun text(r: FoldReading, changes: List<String>): String = buildString {
        rows(r).forEach { (label, value) -> appendLine("$label: $value") }
        if (changes.isNotEmpty()) { appendLine(); appendLine(FoldText.CHANGES); changes.forEach(::appendLine) }
    }.trimEnd()

    /** What is worth a line in the list of changes: gravity wanders all the time, so it is left out. */
    fun change(r: FoldReading): String = listOf(
        r.hinge?.let { "%.0f°".format(Locale.US, it) } ?: "no hinge",
        r.fold?.substringBefore(',') ?: "no fold",
        r.deviceState ?: "no state",
        decision(r),
    ).joinToString(" · ")

    private fun yes(on: Boolean) = if (on) "yes" else "no"
    private fun words(name: String) = name.lowercase().replace('_', ' ')
}

/**
 * Settings › Advanced › Developer › Fold and posture (Folio Dev only): what the hinge, Android and the motion sensor say right
 * now, and what StandBy makes of it. The numbers come from the same functions StandBy uses, so the page can't disagree with it.
 * The sensors run only while it is open, and the readings are redrawn four times a second so they can be read.
 */
@Composable
internal fun FoldReadoutCard(ways: StandByWays, stands: List<StandAngle>) {
    var open by remember { mutableStateOf(false) }
    val activity = LocalContext.current.asActivity()
    SettingsCard(FoldText.TITLE) {
        if (open && activity != null) FoldReadings(activity, ways, stands)
        CardAction(if (open) FoldText.HIDE else FoldText.SHOW, Modifier.fillMaxWidth().testTag("fold-readout-toggle"), onClick = { open = !open })
        CardNote(FoldText.NOTE)
    }
}

@Composable
private fun FoldReadings(activity: Activity, ways: StandByWays, stands: List<StandAngle>) {
    val (plugged, battery) = rememberPowerNow(activity)
    val pose = rememberHalfOpenPose(activity, leaningToo = ways.halfOpen)
    val signals = rememberStandBySignals(activity, ways.copy(offCharger = true), plugged, pose != null, battery, stands, rememberTaughtTent())
    val info by remember(activity) { WindowInfoTracker.getOrCreate(activity).windowLayoutInfo(activity) }
        .collectAsStateWithLifecycle(initialValue = null)
    val fold = info?.displayFeatures?.filterIsInstance<FoldingFeature>()?.firstOrNull()
    var deviceState by remember { mutableStateOf<String?>(null) }
    val raw = remember { RawFold() }
    var shown by remember { mutableStateOf(RawFold.Shown()) }
    DisposableEffect(activity) {
        val watcher = DeviceStateWatcher(activity, onName = { deviceState = it }) {}
        watcher.start()
        val sensors = activity.getSystemService(SensorManager::class.java)
        for (type in intArrayOf(Sensor.TYPE_HINGE_ANGLE, Sensor.TYPE_ACCELEROMETER))
            sensors?.getDefaultSensor(type)?.let { sensors.registerListener(raw, it, SensorManager.SENSOR_DELAY_NORMAL) }
        onDispose { watcher.stop(); sensors?.unregisterListener(raw) }
    }
    LaunchedEffect(raw) { while (true) { shown = raw.shown(); delay(REDRAW_MS) } }

    val cfg = LocalConfiguration.current
    val way = standByWay(ways, signals)
    val reading = FoldReading(
        hinge = shown.hinge, hingeKind = shown.kind, deviceState = deviceState, gravity = shown.gravity,
        fold = fold?.let { "${it.state}, ${it.orientation}, crease at ${it.bounds.toShortString()}".lowercase() }, // english-only
        widthDp = cfg.screenWidthDp, heightDp = cfg.screenHeightDp, signals = signals, ways = ways,
        posture = resolveStandByPosture(StandByPostureSignals(cfg.screenWidthDp.toFloat(), cfg.screenHeightDp.toFloat(), cfg.classScale, way,
            halfOpenVerticalCrease = pose?.let { it == FoldingFeature.Orientation.VERTICAL }, hingeHalfway = signals.hingeHalfway,
            tentState = signals.tentState, sidewaysGravity = signals.sideways, flip = signals.flip)),
    )
    val changes = remember { mutableStateListOf<String>() }
    val opened = remember { SystemClock.elapsedRealtime() }
    val change = FoldReadout.change(reading)
    LaunchedEffect(change) {
        val s = (SystemClock.elapsedRealtime() - opened) / 1000
        changes.add(0, "%d:%02d  %s".format(Locale.US, s / 60, s % 60, change))
        if (changes.size > CHANGES_KEPT) changes.removeAt(changes.lastIndex)
    }
    for ((label, value) in FoldReadout.rows(reading)) Row(
        Modifier.fillMaxWidth().padding(vertical = FolioSpace.COMPACT.dp).semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(FolioSpace.LARGE.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        Text(value, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.End, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Text((listOf(FoldText.CHANGES) + changes).joinToString("\n"), Modifier.fillMaxWidth().padding(vertical = FolioSpace.COMPACT.dp).testTag("fold-readout-changes"),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    CardAction(FoldText.COPY, Modifier.fillMaxWidth().testTag("fold-readout-copy"), onClick = {
        activity.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(FoldText.CLIP, FoldReadout.text(reading, changes.toList())))
    })
}

/** The last hinge and motion readings, kept outside Compose so a sensor can't redraw the page at its own speed. */
private class RawFold : SensorEventListener {
    data class Shown(val hinge: Float? = null, val kind: HingeCapability = HingeCapability.POSTURE_ONLY, val gravity: Triple<Float, Float, Float>? = null)

    private val tracker = HingeTracker(HingeCapability.POSTURE_ONLY)
    private var gravity: Triple<Float, Float, Float>? = null

    fun shown() = Shown(tracker.raw, tracker.capability, gravity)

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_HINGE_ANGLE -> tracker.feed(event.values[0], event.timestamp)
            Sensor.TYPE_ACCELEROMETER -> gravity = Triple(event.values[0], event.values[1], event.values[2])
        }
    }

    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
}

private const val REDRAW_MS = 250L
private const val CHANGES_KEPT = 20
