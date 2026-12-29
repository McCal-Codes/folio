package com.mccal.folio

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.ParcelFileDescriptor
import androidx.core.content.edit
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.system.exitProcess
import rikka.shizuku.Shizuku

/**
 * The names of this phone's device states, from the text the device_state service dumps (what `dumpsys device_state` prints).
 * Android 14 and earlier send an app bare state numbers, so only this text says which number is the tent. Pure Kotlin.
 */
internal object DeviceStateNames {
    private val STATE = Regex("""DeviceState\{identifier=(\d+),\s*name='([^']*)'""")

    /** Every state the text names, id to name. The same id twice keeps its first name; anything unreadable is skipped. */
    fun parse(dump: String?): Map<Int, String> {
        val states = LinkedHashMap<Int, String>()
        STATE.findAll(dump ?: return states).forEach { m ->
            val id = m.groupValues[1].toIntOrNull() ?: return@forEach
            if (id !in states) states[id] = m.groupValues[2]
        }
        return states
    }

    /** The ids named TENT (any case), in id order. */
    fun tentIds(states: Map<Int, String>): Set<Int> = states.filterValues(DeviceStateTent::isTentName).keys.toSortedSet()
}

/** The tent's state ids read through Shizuku, saved like [tentStateListed]: only on this phone, and a setup backup leaves it out. */
internal const val TENT_STATE_IDS = "tent_state_ids"

/** The device-state ids this phone calls a tent, as Shizuku read them once ([saveTentStateIds]), or none. */
internal fun savedTentStateIds(context: Context): Set<Int> =
    context.getSharedPreferences("folio", 0).getString(TENT_STATE_IDS, null)?.split(',')?.mapNotNull { it.trim().toIntOrNull() }?.toSet().orEmpty()

/** Saves the tent's ids, and that the phone lists a tent, so StandBy reads it from then on. Nothing is saved for no ids. */
internal fun saveTentStateIds(context: Context, ids: Set<Int>) {
    if (ids.isEmpty()) return
    context.getSharedPreferences("folio", 0).edit {
        putString(TENT_STATE_IDS, ids.sorted().joinToString(","))
        putBoolean("tent_listed", true)
    }
}

/** Forgets the tent's ids read through Shizuku, so a read can be tried again. Folio Dev's SENSORLESS command only. */
internal fun forgetTentStateIds(context: Context) = context.getSharedPreferences("folio", 0).edit { remove(TENT_STATE_IDS) }

/** What reading the device state through Shizuku found. */
internal enum class ShizukuTentRead { FOUND, NO_TENT, COULD_NOT_TELL }

/**
 * Folio's Shizuku user service: Shizuku starts this class from Folio's own APK as the shell user, which may read the
 * device_state service's dump. One typed call, no command strings (ADR 0011). Kept by name in proguard-rules.pro.
 */
internal class FolioShellService : IFolioShellService.Stub() {
    override fun tentStateIds(): IntArray? {
        val states = DeviceStateNames.parse(deviceStateDump() ?: return null)
        return if (states.isEmpty()) null else DeviceStateNames.tentIds(states).toIntArray()
    }

    override fun destroy() = exitProcess(0)

    /** The device_state service's own dump, written into a pipe and read back: at most [DUMP_LIMIT] bytes, within [DUMP_MS]. */
    private fun deviceStateDump(): String? = try {
        val binder = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java)
            .invoke(null, "device_state") as? IBinder
        if (binder == null) null else {
            val (read, write) = ParcelFileDescriptor.createPipe()
            val out = ByteArrayOutputStream()
            // Read while the service writes, so a long dump never fills the pipe and stalls it.
            val reader = thread(isDaemon = true) {
                runCatching {
                    ParcelFileDescriptor.AutoCloseInputStream(read).use { input ->
                        val buffer = ByteArray(8192)
                        while (true) {
                            val n = input.read(buffer); if (n < 0) break
                            if (out.size() < DUMP_LIMIT) out.write(buffer, 0, minOf(n, DUMP_LIMIT - out.size()))
                        }
                    }
                }
            }
            // The dump itself gets the same deadline: a device_state that never answers must not hold the read (and its button) forever.
            val started = System.currentTimeMillis()
            val dumper = thread(isDaemon = true) { runCatching { write.use { binder.dump(it.fileDescriptor, arrayOf()) } } }
            dumper.join(DUMP_MS)
            reader.join((DUMP_MS - (System.currentTimeMillis() - started)).coerceAtLeast(1L))
            if (dumper.isAlive || reader.isAlive) null else out.toString(Charsets.UTF_8.name())
        }
    } catch (t: Throwable) {
        null
    }

    private companion object {
        const val DUMP_LIMIT = 256 * 1024
        const val DUMP_MS = 3_000L
    }
}

/**
 * A3: the device-state names, read once through Shizuku. Available while Shizuku runs and has allowed Folio; "needs your
 * permission" while it runs and hasn't; unsupported without it, or with a Shizuku older than version 11. The only code that
 * touches Shizuku (ADR 0011); the System Bridge switch and Safe Mode stop it through the broker.
 */
internal class ShizukuDeviceStateProvider(
    private val running: () -> Boolean = { Shizuku.pingBinder() && !Shizuku.isPreV11() },
    private val granted: () -> Boolean = { Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED },
) : CapabilityProvider {
    override val tier = PrivilegeTier.SHIZUKU
    override val capabilities = setOf(FolioCapability.DEVICE_STATE_NAMES)
    // Running first: asking a Shizuku that is not there whether it allowed Folio throws.
    override fun status() = if (!running()) BackendStatus.UNSUPPORTED else BackendStatus.of(granted())

    companion object {
        private const val REQUEST = 7101
        private const val SERVICE_VERSION = 1
        private const val BIND_MS = 5_000L

        // One listener for the app's life and one answer waiting at a time: a second tap while Shizuku's prompt is up replaces the
        // first's answer instead of adding a listener, so an allow can't start the read twice, and nothing piles up if Shizuku dies.
        private var waiting: ((Boolean) -> Unit)? = null
        private var listening = false
        private val listener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
            if (requestCode == REQUEST) waiting.also { waiting = null }?.invoke(grantResult == PackageManager.PERMISSION_GRANTED)
        }

        /** Asks Shizuku to allow Folio. Shizuku shows its own prompt and the person answers it; [onResult] says whether it was allowed. */
        fun requestPermission(onResult: (Boolean) -> Unit) {
            try {
                waiting = onResult
                if (!listening) { Shizuku.addRequestPermissionResultListener(listener); listening = true }
                Shizuku.requestPermission(REQUEST)
            } catch (t: Throwable) {
                waiting = null
                onResult(false)
            }
        }

        /** Drops the answer still waiting for Shizuku's prompt, when the page that asked closes. */
        fun forgetPermissionRequest() { waiting = null }

        /**
         * Starts [FolioShellService], asks it for the tent's ids once and lets go of it. Blocks, so never call it on the main
         * thread. Null when it could not tell: Shizuku stopped, the service did not answer within [BIND_MS], or anything threw.
         */
        fun readTentIds(context: Context): Set<Int>? {
            val connected = CountDownLatch(1)
            var service: IBinder? = null
            val connection = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, binder: IBinder?) { service = binder; connected.countDown() }
                override fun onServiceDisconnected(name: ComponentName?) {}
            }
            val args = Shizuku.UserServiceArgs(ComponentName(context.packageName, FolioShellService::class.java.name))
                .tag("folio-shell").version(SERVICE_VERSION).processNameSuffix("shell").daemon(false)
            return try {
                Shizuku.bindUserService(args, connection)
                if (!connected.await(BIND_MS, TimeUnit.MILLISECONDS)) null
                else IFolioShellService.Stub.asInterface(service)?.tentStateIds()?.toSet()
            } catch (t: Throwable) {
                null
            } finally {
                runCatching { Shizuku.unbindUserService(args, connection, true) }
            }
        }
    }
}

/**
 * Reads the tent through Shizuku, through the broker so the System Bridge switch and Safe Mode still decide, and saves what it
 * found. Blocks; call it off the main thread.
 */
internal fun readTentWithShizuku(context: Context): ShizukuTentRead {
    val app = context.applicationContext
    val ids = SystemBridge.broker(app).perform(FolioCapability.DEVICE_STATE_NAMES, fallback = { null }) {
        ShizukuDeviceStateProvider.readTentIds(app)
    } ?: return ShizukuTentRead.COULD_NOT_TELL
    if (ids.isEmpty()) return ShizukuTentRead.NO_TENT
    saveTentStateIds(app, ids)
    return ShizukuTentRead.FOUND
}
