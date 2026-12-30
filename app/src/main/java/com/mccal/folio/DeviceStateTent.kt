package com.mccal.folio

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.concurrent.Executor

/**
 * Whether Android's own device state says the phone is standing as a tent. Android's public window API never reports a tent (a Fold8
 * shows "no folding feature" in that pose), but the framework's device-state service does, by name, and let an ordinary app
 * listen to it (measured on a Fold8, 6 Oct 2026). That service is not part of the SDK, so this is a guarded extra: any failure reads
 * as "can't tell" and StandBy goes on with the hinge and motion signals it always had.
 */
internal object DeviceStateTent {
    /** True for a state named TENT, false for any other named state, null when [state] says nothing readable. */
    fun isTent(state: Any?): Boolean? = name(state)?.let(::isTentName)

    /** Whether a state's name is the tent's, in any case. The one rule the watcher and the Shizuku read share. */
    fun isTentName(name: String?): Boolean = name.equals("TENT", ignoreCase = true)

    /** The state's own name, like TENT or OPENED, or null when [state] says nothing readable. */
    fun name(state: Any?): String? = NAME.find(state?.toString() ?: return null)?.groupValues?.get(1)

    // Any name in quotes, as the Shizuku read takes it (DeviceStateNames), so the two never disagree about a name with a digit.
    private val NAME = Regex("name='([^']+)'")

    /**
     * Whether the phone's list of the states it can be in has a tent: true or false for a list of named states, null for anything
     * else. Android 14 and earlier send bare numbers (an int array), which name nothing, so they are never guessed at.
     */
    fun listsTent(states: Any?): Boolean? {
        val names = (states as? List<*>)?.map(::name)?.takeIf { it.isNotEmpty() } ?: return null
        return if (names.any(::isTentName)) true else if (names.all { it != null }) false else null
    }

    /**
     * What the framework's callback object does when it is called: a device-state change reports [onTent], the supported-state list
     * reports [onListed]; the three Object methods a proxy must answer get ordinary answers; everything else is ignored.
     * Android 14 and earlier report a change as a bare number (`onStateChanged`): that is read only against [tentIds], the ids
     * Shizuku once read as the tent ([savedTentStateIds]), and ignored while there are none.
     */
    fun invoke(onTent: (Boolean?) -> Unit, proxy: Any, method: String, args: Array<out Any?>?, onListed: (Boolean?) -> Unit = {},
        tentIds: Set<Int> = emptySet()): Any? = when (method) {
        "onDeviceStateChanged" -> { onTent(isTent(args?.firstOrNull())); null }
        "onStateChanged" -> { (args?.firstOrNull() as? Int)?.takeIf { tentIds.isNotEmpty() }?.let { onTent(it in tentIds) }; null }
        "onSupportedStatesChanged" -> { onListed(listsTent(args?.firstOrNull())); null }
        "equals" -> proxy === args?.firstOrNull()
        "hashCode" -> System.identityHashCode(proxy)
        "toString" -> "FolioDeviceStateCallback"
        else -> null
    }
}

/** Saved once the phone's device state has listed a tent. Written once and never taken back; only on this phone, a setup backup leaves it out. */
private const val TENT_LISTED = "tent_listed"

/** The app version [probeTentListed] last asked under, so it asks once per version. */
private const val TENT_PROBED = "tent_probed_version"

/** How long the probe waits for the service's first answer before it lets go. */
private const val TENT_PROBE_MS = 3_000L

/** Whether this phone's device state has ever listed a tent, so StandBy can read one without a hinge sensor. */
internal fun tentStateListed(context: Context): Boolean =
    if (PretendSensorless.on) savedTentStateIds(context).isNotEmpty() else context.getSharedPreferences("folio", 0).getBoolean(TENT_LISTED, false)

/**
 * Whether StandBy can tell a tent here: by the hinge sensor, by the phone's device state, or by an angle the person taught it
 * ([TaughtTent]). Settings offers the tent switch and its light only then. Where the hinge angle itself is read, ask [hasHinge].
 */
internal fun tentReadable(context: Context): Boolean = hasHinge(context) || tentStateListed(context) || TaughtTent.get(context) != null

/** The saved settings [tentReadable] reads: a tent taught, listed by the probe, or read through Shizuku. */
internal val TENT_READABLE_KEYS = setOf(TaughtTent.KEY, TENT_LISTED, TENT_STATE_IDS)

/**
 * [tentReadable], kept up to date: the probe and Read it with Shizuku save their answer while Home is already drawn, and
 * StandBy's tent way follows at once instead of after Folio restarts.
 */
@androidx.compose.runtime.Composable
internal fun rememberTentReadable(): Boolean {
    val context = androidx.compose.ui.platform.LocalContext.current
    var readable by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(tentReadable(context)) }
    androidx.compose.runtime.DisposableEffect(context) {
        val prefs = context.getSharedPreferences("folio", 0)
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key in TENT_READABLE_KEYS) readable = tentReadable(context)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return readable
}

/** A Fold that can't tell a tent by itself, so Settings offers to teach it one ([StandByTentCard]). */
internal fun tentTeachable(context: Context): Boolean = phoneFolds(context) && !hasHinge(context) && !tentStateListed(context)

/**
 * Asks the device-state service once which states this phone has, on a Fold without a hinge sensor. The tent watcher only runs while
 * the tent switch is on, and the switch is only offered once a tent can be read, so without this a phone that names a tent would never
 * say so. It registers, takes the list the service sends on registering, and lets go: at once, or after [TENT_PROBE_MS].
 */
internal fun probeTentListed(context: Context) {
    val prefs = context.getSharedPreferences("folio", 0)
    if (prefs.getBoolean(TENT_LISTED, false) || hasHinge(context) || !phoneFolds(context)) return
    val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode }.getOrDefault(0L)
    if (prefs.getLong(TENT_PROBED, -1L) == version) return
    var watcher: DeviceStateWatcher? = null
    val done = { watcher?.stop(); watcher = null }
    // Marked done only once the service has answered, or can't be used here: a probe that runs out of time on a slow start is
    // tried again at the next launch instead of waiting for the next version.
    val answered = { prefs.edit { putLong(TENT_PROBED, version) }; done() }
    watcher = DeviceStateWatcher(context.applicationContext, onListed = { answered() }) { if (it == null) answered() }
    watcher?.start()
    Handler(Looper.getMainLooper()).postDelayed({ done() }, TENT_PROBE_MS)
}

/**
 * Listens while StandBy could use it. [onTent] is called on the main thread; null means the service is not usable here.
 * [onName] gets the state's own name, for the developer Fold page. [onListed] gets whether the phone's list of states has a tent;
 * a list that does is also remembered ([tentStateListed]).
 */
internal class DeviceStateWatcher(private val context: Context, private val onName: (String?) -> Unit = {},
    private val onListed: (Boolean?) -> Unit = {}, private val onTent: (Boolean?) -> Unit) {
    private var manager: Any? = null
    private var callback: Any? = null
    private var unregister: Method? = null

    fun start() {
        if (callback != null) return
        try {
            val service = context.getSystemService("device_state") ?: return unusable("no device_state service")
            val type = Class.forName("android.hardware.devicestate.DeviceStateManager\$DeviceStateCallback")
            val tentIds = savedTentStateIds(context)
            val proxy = Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { p, method, args ->
                if (method.name == "onDeviceStateChanged") onName(DeviceStateTent.name(args?.firstOrNull()))
                DeviceStateTent.invoke(onTent, p, method.name, args, onListed = { listed ->
                    if (listed == true) noteTentListed()
                    onListed(listed)
                }, tentIds = tentIds)
            }
            val main = Handler(Looper.getMainLooper())
            service.javaClass.getMethod("registerCallback", Executor::class.java, type).invoke(service, Executor { main.post(it) }, proxy)
            unregister = service.javaClass.getMethod("unregisterCallback", type)
            manager = service; callback = proxy
        } catch (t: Throwable) {
            // Hidden API: it can be absent, renamed or refused on another phone or after an update. Never a crash, never a guess.
            unusable("${t.cause ?: t}")
        }
    }

    fun stop() {
        val m = manager; val c = callback
        manager = null; callback = null
        if (m != null && c != null) runCatching { unregister?.invoke(m, c) }
    }

    private fun noteTentListed() {
        val prefs = context.getSharedPreferences("folio", 0)
        if (!prefs.getBoolean(TENT_LISTED, false)) prefs.edit { putBoolean(TENT_LISTED, true) }
    }

    private fun unusable(why: String) {
        runCatching { Log.i("FolioDeviceState", "Device state not available to this app: $why") }
        onTent(null)
    }
}
