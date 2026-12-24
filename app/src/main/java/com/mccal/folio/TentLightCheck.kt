package com.mccal.folio

import android.app.Activity
import android.app.KeyguardManager
import android.app.role.RoleManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** The Tent light card's words stay English, one per line, like the rest of Folio Dev's pages. */
private object TentText {
    const val TITLE = "Tent light" // english-only
    const val LIGHT = "Light the inner screen now" // english-only
    const val HOW = "Open the phone flat, press the button, then fold it into a tent. This lights the screen without StandBy, so it shows what this phone allows." // english-only
    const val RECORD = "Record, newest first" // english-only
    const val EMPTY = "Nothing yet. Make a tent from the Home Screen, then come back here." // english-only
    const val COPY = "Copy the record" // english-only
    const val CLEAR = "Clear the record" // english-only
    const val CLIP = "Folio tent light record" // english-only
    const val NOTE = "Kept in memory until Folio restarts. Times, fold readings and settings only. Nothing is sent." // english-only
    const val FOLD_NOW = "Now fold the phone into a tent. Tap here to stop." // english-only
    const val WAITING = "Asking Android for both screens" // english-only
    const val COVER_ON = "Both screens are on" // english-only
    const val NOT_HERE = "Android says no from here. Open the phone flat first, then press the button again. Tap here to stop." // english-only
}

/**
 * Why the tent's light came on or didn't, step by step, for the owner to read or copy on a phone no PC is plugged into. Only Folio Dev
 * keeps it ([on]): in memory, with times, fold readings and the light's own settings, and nothing about the person.
 */
internal object TentLightLog {
    private const val KEPT = 60
    private val clock = DateTimeFormatter.ofPattern("HH:mm:ss.SSS")
    @Volatile var on = false
    val lines = mutableStateListOf<String>()
    /** What has to be true for the light, as StandBy sees it now. */
    val needs = mutableStateOf<List<Pair<String, Boolean>>>(emptyList())

    fun add(what: String) {
        if (!on) return
        lines.add(0, "${LocalDateTime.now().format(clock)}  $what")
        while (lines.size > KEPT) lines.removeAt(lines.lastIndex)
    }

    fun text(): String = (needs.value.map { (what, ok) -> "${if (ok) "yes" else "NO "}  $what" } + "" + lines).joinToString("\n")
}

/** What StandBy's tent light is waiting for, in words. The first that fails is what stops it. */
internal fun tentLightNeeds(package2: Boolean, light: Boolean, ways: StandByWays, charging: Boolean, battery: Int?, homeApp: Boolean, rival: Boolean): List<Pair<String, Boolean>> = listOf(
    "StandBy 2 is installed and on" to package2, // english-only
    "Table light is on in StandBy 2" to light, // english-only
    "StandBy can start half open, in a tent or while charging now" to (ways.halfOpen || ways.tent || ways.offCharger || (ways.charging && charging)), // english-only
    "Charging, or enough battery" to tentLightHoldsScreen(charging, battery), // english-only
    "This app is the Home app" to homeApp, // english-only
    "Duo Standby is off or not installed (only one app can have both screens)" to !rival, // english-only
)

/** What StandBy knows at one moment of a fold, for the record. */
internal data class TentLightMoment(val onCover: Boolean, val active: Boolean, val watching: Boolean, val blocked: Boolean, val dismissed: Boolean,
    val table: TableSide, val fromTent: Boolean, val bothOn: Boolean, val lit: Boolean) {
    /** One line of the record. [homeInFront] and [locked] say why an open phone isn't watched. */
    fun words(homeInFront: Boolean, locked: Boolean): String = listOfNotNull(
        if (onCover) "Cover" else "Inner", // english-only
        if (active) "StandBy on" else "StandBy off", // english-only
        when {
            watching -> "watching" // english-only
            active -> null
            blocked -> "not watching (Settings or a panel is open)" // english-only
            dismissed -> "not watching (closed by hand)" // english-only
            locked && !homeInFront -> "not watching (the phone is locked)" // english-only
            !homeInFront -> "not watching (another app or window is in front)" // english-only
            else -> "not watching" // english-only
        },
        "may be a tent".takeIf { table.near }, // english-only
        "just out of a tent".takeIf { fromTent }, // english-only
        "inside faces down".takeIf { table.down }, // english-only
        "both screens on".takeIf { bothOn }, // english-only
        "LIGHT ON".takeIf { lit }, // english-only
    ).joinToString(", ")
}

/** Whether this app is the one Home opens: with Folio Dev beside Folio, the other one may be. */
private fun isHomeApp(context: Context): Boolean =
    runCatching { context.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_HOME) }.getOrDefault(false)

/** Duo Standby asks Android for the same second screen, at the same moment, and Android gives it to one app. Switched off counts as gone. */
private fun rivalStandBy(context: Context): Boolean =
    runCatching { context.packageManager.getApplicationInfo("app.setdownclock", 0).enabled }.getOrDefault(false)

/** Whether the lock screen is up: Home is behind it, and can't ask for both screens. */
private fun phoneLocked(context: Context): Boolean =
    runCatching { context.getSystemService(KeyguardManager::class.java).isKeyguardLocked }.getOrDefault(false)

/** Keeps [TentLightLog] while Home is there, in Folio Dev only: the hinge's steps, Android's name for the pose, and each [moment] that differs. */
@Composable
internal fun TentLightRecorder(activity: Activity, config: StandByEffectiveConfig, ways: StandByWays, status: DeviceStatus, moment: TentLightMoment) {
    DisposableEffect(activity) {
        TentLightLog.on = true
        val watcher = DeviceStateWatcher(activity, onName = { TentLightLog.add("Android says $it") }) {} // english-only
        watcher.start()
        val sensors = activity.getSystemService(SensorManager::class.java)
        var last: Float? = null
        val hinge = hingeListener { if (it != last) { last = it; TentLightLog.add("Hinge ${it.toInt()}") } } // english-only
        sensors?.getDefaultSensor(Sensor.TYPE_HINGE_ANGLE)?.let { sensors.registerListener(hinge, it, SensorManager.SENSOR_DELAY_UI) }
        onDispose { watcher.stop(); sensors?.unregisterListener(hinge) }
    }
    // Asked of Android when Home comes back, not each time StandBy is drawn.
    val resumed = homeIsResumed()
    val homeApp = remember(resumed) { isHomeApp(activity) }
    val rival = remember(resumed) { rivalStandBy(activity) }
    val needs = tentLightNeeds(config.activePackage, tentLightOn(config), ways, status.charging, status.battery, homeApp, rival)
    LaunchedEffect(needs) { TentLightLog.needs.value = needs }
    val inFront = homeIsInFront()
    val line = remember(moment, inFront) { moment.words(inFront, locked = !inFront && phoneLocked(activity)) }
    LaunchedEffect(line) { TentLightLog.add(line) }
}

/** Settings › Advanced › Developer › Tent light (Folio Dev only). */
@Composable
internal fun TentLightCard() {
    val activity = LocalContext.current.asActivity()
    var trying by remember { mutableStateOf(false) }
    var up by remember { mutableStateOf(false) }
    SettingsCard(TentText.TITLE) {
        for ((what, ok) in TentLightLog.needs.value) Row(Modifier.fillMaxWidth().padding(vertical = FolioSpace.COMPACT.dp).semantics(mergeDescendants = true) {},
            horizontalArrangement = Arrangement.spacedBy(FolioSpace.LARGE.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(what, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Text(if (ok) "Yes" else "No", style = MaterialTheme.typography.bodyLarge, color = if (ok) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error) // english-only
        }
        CardNote(TentText.HOW)
        CardAction(TentText.LIGHT, Modifier.fillMaxWidth().testTag("tent-light-now"), onClick = { TentLightLog.add("Button pressed"); trying = true }) // english-only
        Text((listOf(TentText.RECORD) + TentLightLog.lines.ifEmpty { listOf(TentText.EMPTY) }).joinToString("\n"),
            Modifier.fillMaxWidth().padding(vertical = FolioSpace.COMPACT.dp).testTag("tent-light-record"),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        CardAction(TentText.COPY, Modifier.fillMaxWidth().testTag("tent-light-copy"), onClick = {
            activity?.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(TentText.CLIP, TentLightLog.text()))
        })
        CardAction(TentText.CLEAR, Modifier.fillMaxWidth(), onClick = { TentLightLog.lines.clear() })
        CardNote(TentText.NOTE)
    }
    StandByOtherScreen(trying, activity, onUp = { up = it }) { CoverNote() }
    if (trying) Dialog(onDismissRequest = { trying = false }, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val view = LocalView.current
        var waited by remember { mutableStateOf(false) }
        LaunchedEffect(up) { waited = false; delay(1_500); waited = !up }
        DisposableEffect(view) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false; TentLightLog.add("Stopped") } } // english-only
        Box(Modifier.fillMaxSize().background(tentLightColor("warm", "white")).clickable { trying = false }.testTag("tent-light-lit"), contentAlignment = Alignment.Center) {
            Text(if (up) TentText.FOLD_NOW else if (waited) TentText.NOT_HERE else TentText.WAITING, Modifier.padding(FolioSpace.XXL.dp), color = Color.Black, fontSize = 22.sp, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun CoverNote() = Column(Modifier.fillMaxSize().background(Color.Black).padding(FolioSpace.XXL.dp), verticalArrangement = Arrangement.Center) {
    Text(TentText.COVER_ON, color = Color.White, fontSize = 22.sp)
    Text(TentLightLog.lines.take(8).joinToString("\n"), color = Color.White, fontSize = 14.sp)
}
