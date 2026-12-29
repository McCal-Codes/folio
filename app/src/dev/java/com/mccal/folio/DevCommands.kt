package com.mccal.folio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Folio Dev only (debug and fast builds; the release has neither this class nor its manifest entry): lets a PC start the
 * Island tester's states, mark the "New build" page seen, name recompositions in traces, hold StandBy off and copy out the
 * saved crash reports with one adb line, instead of tapping through Settings. SENSORLESS makes a Fold with a hinge sensor act like one
 * without ([PretendSensorless]), to test the tent card and Read it with Shizuku.
 * The manifest asks senders to hold DUMP, which the adb shell does and ordinary apps do not.
 * See docs/dev-mode.md for the commands.
 */
class DevCommands : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            action(context, ISLAND) -> {
                val kind = intent.getStringExtra("kind").orEmpty()
                if (!run(context, kind)) Log.i(TAG, "Unknown kind \"$kind\". Valid: ${kinds.keys.joinToString(", ")}") // english-only
            }
            action(context, MARK_SEEN) -> DevBuild.load(context)?.let { DevBuild.markSeen(context, it) }
            action(context, COMPOSE_TRACE) -> { ComposeTrace.on(); Log.i(TAG, "Composition names are on until Folio restarts") } // english-only
            action(context, STANDBY_PAUSE) -> {
                val minutes = intent.getIntExtra("minutes", DEFAULT_PAUSE_MINUTES)
                StandByPause.pauseFor(minutes)
                Log.i(TAG, if (minutes <= 0) "StandBy can come on again" // english-only
                    else "StandBy is held off for ${minutes.coerceAtMost(StandByPause.MAX_MINUTES)} minutes") // english-only
            }
            action(context, SENSORLESS) -> {
                PretendSensorless.on = intent.getBooleanExtra("on", true)
                if (intent.getBooleanExtra("forget", false)) forgetTentStateIds(context)
                Log.i(TAG, if (PretendSensorless.on) "Acting like a Fold without a hinge sensor until Folio restarts" // english-only
                    else "Using the hinge sensor again") // english-only
            }
            action(context, EXPORT_CRASHES) -> Log.i(TAG, "Copied ${exportCrashes(context)} crash reports for adb pull") // english-only
        }
    }

    internal companion object {
        const val ISLAND = "ISLAND"
        const val MARK_SEEN = "MARK_SEEN"
        const val COMPOSE_TRACE = "COMPOSE_TRACE"
        const val STANDBY_PAUSE = "STANDBY_PAUSE"
        const val EXPORT_CRASHES = "EXPORT_CRASHES"
        const val SENSORLESS = "SENSORLESS"
        private const val DEFAULT_PAUSE_MINUTES = 10
        private const val TAG = "FolioDevCommands"

        /** The action is the app id plus the name, so it follows the app id the way the manifest does. */
        fun action(context: Context, name: String) = "${context.packageName}.$name"

        /** Every state the Island tester page offers, plus clear. */
        val kinds: Map<String, (Context) -> Boolean> = linkedMapOf(
            "incoming-call" to IslandTester::incomingCall,
            "ongoing-call" to IslandTester::ongoingCall,
            "countdown" to IslandTester::countdown,
            "alarm" to { c -> IslandTester.alarm(c) },
            "alarm-deaf" to { c -> IslandTester.alarm(c, answers = false) },
            "navigation" to IslandTester::navigation,
            "progress" to IslandTester::progress,
            "music" to IslandTester::music,
            "message" to IslandTester::messageWithReply,
            "other-app" to IslandTester::otherAppNotification,
            "long-message" to IslandTester::longMessage,
            "notice" to IslandTester::notice,
            "notice-undo" to IslandTester::noticeWithUndo,
            "charging" to IslandTester::charging,
            "silent-on" to { c -> IslandTester.silent(c, true) },
            "silent-off" to { c -> IslandTester.silent(c, false) },
            "focus" to IslandTester::focusOn,
            "bluetooth" to IslandTester::bluetooth,
            "clear" to { c -> IslandTester.clear(c); true },
        )

        /**
         * Copies the saved crash reports into Folio Dev's own folder on shared storage, which `adb pull` can read
         * (`/sdcard/Android/data/<app id>/files/crash-reports`), replacing an earlier copy. A Fast build is not
         * debuggable, so the reports in its private files are otherwise only reachable through Share Latest, which sends
         * one. Returns how many were copied.
         */
        fun exportCrashes(context: Context): Int {
            val out = context.getExternalFilesDir(EXPORT_DIR) ?: return 0
            out.listFiles()?.forEach { it.delete() }
            return CrashLog.reports(context).count { runCatching { it.copyTo(java.io.File(out, it.name), overwrite = true) }.isSuccess }
        }
        const val EXPORT_DIR = "crash-reports"

        /** Runs [kind] now; false when it is not one of [kinds] (or the tester refused). */
        fun run(context: Context, kind: String): Boolean = kinds[kind]?.invoke(context) ?: false
    }
}
