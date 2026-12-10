package com.mccal.folio

import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Cooperation with Duo Fold Live (a separate fold-animation app for the Galaxy Z Fold).
 *
 * Duo Fold Live publishes a read-only flag at content://<package>.state/state (one row: enabled 1/0, api).
 * While its animation is enabled, Folio pauses its own fold effect (Duet) and the stay-awake helper
 * (FoldBridgeActivity): both ran at the same time as Duo Fold Live's animation, and the helper, put on top
 * of Home at the start of a close, made Duo Fold Live abort ("Focused primary Home pending") or reject its
 * Home capture (COMPETING_TASK). Duo Fold Live keeps the cover screen awake by itself.
 * The user's own settings are not changed: they apply again as soon as Duo Fold Live is turned off.
 */
object DuoFoldLiveLink {
    // Fold Live is the renamed Duo Fold Live (new package); the old packages may still be installed.
    private val PACKAGES = listOf("org.foldlive", "org.foldlive.test", "org.duofold.live", "org.duofold.live.test")

    private fun uri(pkg: String): Uri = Uri.parse("content://$pkg.state/state")

    /** Blocking (a cross-app query): call it off the main thread. False if not installed or unreadable. */
    fun active(context: Context): Boolean = PACKAGES.any { pkg ->
        val installed = runCatching { context.packageManager.getPackageInfo(pkg, 0) }.isSuccess
        installed && runCatching {
            context.contentResolver.query(uri(pkg), null, null, null, null)?.use { c ->
                c.moveToFirst() && c.getInt(c.getColumnIndexOrThrow("enabled")) == 1
            } ?: false
        }.getOrDefault(false)
    }

    /** How well Folio and Fold Live are joined: installed, allowed to read Folio's Home pictures, and its animation turned on. */
    enum class Sync { NOT_INSTALLED, NO_ACCESS, OFF, SYNCED }

    private const val HOME_SNAPSHOT = "com.mccal.folio.permission.HOME_SNAPSHOT"

    private fun installed(context: Context): List<String> =
        PACKAGES.filter { runCatching { context.packageManager.getPackageInfo(it, 0) }.isSuccess }

    // The pictures are guarded by a signature permission: an app signed with another key never holds it.
    private fun mayRead(context: Context, pkg: String): Boolean =
        context.packageManager.checkPermission(HOME_SNAPSHOT, pkg) == android.content.pm.PackageManager.PERMISSION_GRANTED

    /** Whether an installed Fold Live may read Folio's Home pictures; if none may, Folio takes none. Blocking: call it off the main thread. */
    fun canReadHome(context: Context): Boolean = installed(context).any { mayRead(context, it) }

    /** Blocking (a cross-app query): call it off the main thread. */
    fun sync(context: Context): Sync {
        val found = installed(context)
        if (found.isEmpty()) return Sync.NOT_INSTALLED
        if (found.none { mayRead(context, it) }) return Sync.NO_ACCESS
        return if (active(context)) Sync.SYNCED else Sync.OFF
    }

    /** Whether Duo Fold Live's animation is on: read on every resume and whenever Duo Fold Live reports a change. */
    @Composable
    fun rememberActive(): State<Boolean> {
        val context = LocalContext.current.applicationContext
        val lifecycleOwner = LocalLifecycleOwner.current
        val state = remember { mutableStateOf(false) }
        val scope = rememberCoroutineScope()
        DisposableEffect(lifecycleOwner, context) {
            fun refresh() { scope.launch { state.value = withContext(Dispatchers.IO) { active(context) } } }
            val lifecycle = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) refresh() }
            val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) = refresh()
            }
            lifecycleOwner.lifecycle.addObserver(lifecycle)
            PACKAGES.forEach { pkg -> runCatching { context.contentResolver.registerContentObserver(uri(pkg), false, observer) } }
            refresh()
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(lifecycle)
                runCatching { context.contentResolver.unregisterContentObserver(observer) }
            }
        }
        return state
    }
}
