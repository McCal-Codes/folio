package com.mccal.folio

import android.app.Activity
import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.mutableStateOf
import java.lang.ref.WeakReference

/**
 * Keeps the phone awake when folding from Home.
 *
 * One UI's folding policy sends the phone to sleep when the top task is Home/Recents, even with
 * "Continue apps on cover screen: Always". While the hinge starts closing, Folio puts this invisible,
 * ordinary activity on top; the fold then counts as an app continuing to the cover screen. As soon
 * as the cover display takes over, it finishes and Home shows on the cover, still awake. It also
 * finishes if the fold is abandoned.
 */
class FoldBridgeActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private val giveUp = Runnable { finishQuietly("timeout") }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Invisible and edge to edge with the status bar hidden, like Home underneath, so the cover
        // screen doesn't flash a status bar (or hide the island) while this helper is on top.
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        // This window's theme is the old translucent one, which leaves the bars to the system: without this flag the two colors below
        // are ignored and the gesture bar's strip is drawn black for as long as the helper is on top, the whole of a fold (seen along
        // the bottom of the open screen in recordings of a Fold8, 3 Dec 2026).
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        if (android.os.Build.VERSION.SDK_INT >= 29) { window.isNavigationBarContrastEnforced = false; window.isStatusBarContrastEnforced = false }
        window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(androidx.core.view.WindowInsetsCompat.Type.statusBars())
        }
        instance = WeakReference(this)
        overHome.value = true // also when the one before it was still closing as this one was asked for
        if (!wanted) { finishQuietly("cancelled before start"); return }
        handler.postDelayed(giveUp, TIMEOUT_MS)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Cover first: Folio moved Home to the cover while the phone is still closing, so stay up until the fold has finished.
        if (coverFirst) return
        if (!newConfig.fitsRegularHomeLayout()) {
            // On the cover now: hand back to Home after the switch settles.
            handler.removeCallbacks(giveUp)
            handler.postDelayed({ finishQuietly("cover") }, HANDOFF_MS)
        }
    }

    // Any touch means the person is using the phone half-open: get out of the way.
    override fun onResume() { super.onResume(); if (!wanted) finishQuietly("cancelled") }

    override fun onUserInteraction() = finishQuietly("touch")

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        if (instance.get() === this) { instance.clear(); overHome.value = false }
        super.onDestroy()
    }

    private fun finishQuietly(reason: String) {
        wanted = false
        if (isFinishing) return
        finish()
        @Suppress("DEPRECATION") overridePendingTransition(0, 0)
    }

    companion object {
        private const val TAG = "FolioFold"
        private const val TIMEOUT_MS = 2_500L
        private const val HANDOFF_MS = 220L
        private var instance = WeakReference<FoldBridgeActivity>(null)
        /** Set by start(), cleared by cancel(): an activity created after cancel finishes at once. */
        @Volatile private var wanted = false

        /** True from the moment the bridge is asked for until it is gone: Home is paused then, yet still what the person is looking at. */
        val overHome = mutableStateOf(false)

        fun start(context: Context) {
            wanted = true
            if (instance.get()?.isFinishing == false) return
            overHome.value = true
            val options = ActivityOptions.makeCustomAnimation(context, 0, 0).toBundle()
            runCatching {
                context.startActivity(Intent(context, FoldBridgeActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION), options)
            }.onFailure { overHome.value = false; Log.w(TAG, "bridge failed", it) }
        }

        fun cancel() { wanted = false; coverFirst = false; instance.get()?.finishQuietly("reopened") }

        /**
         * Dual-screen fold moved Home to the cover ahead of the hinge: the bridge then waits for [handOff] instead of leaving at the
         * first cover-sized configuration. The timeout still applies.
         */
        @Volatile var coverFirst = false

        /** The phone is shut after a cover-first fold: leave as after any fold. */
        fun handOff() {
            coverFirst = false
            instance.get()?.let { a -> a.handler.removeCallbacks(a.giveUp); a.handler.postDelayed({ a.finishQuietly("cover") }, HANDOFF_MS) }
        }
    }
}
