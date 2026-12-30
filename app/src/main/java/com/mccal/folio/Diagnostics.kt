package com.mccal.folio

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import java.io.File
import kotlin.coroutines.cancellation.CancellationException
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.mccal.folio.market.InstallResult
import com.mccal.folio.market.PackageInstaller

/**
 * What happened before a problem, kept only on the phone (shared only if you choose to): Android's own record of why
 * Folio stopped (freezes, native crashes, being closed for memory), a note when the phone restarted while Folio was on
 * screen, and a short trail of recent events. No notifications, app names you haven't chosen, or anything you typed.
 */
internal object Diagnostics {
    private const val PREFS = "diagnostics"
    private const val LAST_EXIT = "lastExitTimestamp"
    private const val BOOT_COUNT = "bootCount"
    private const val LAST_SEEN = "lastSeenWallTime"
    private const val VISIBLE = "visible"
    private const val TRAIL_FILE = "trail.txt"
    private const val TRAIL_SIZE = 80
    /** A restart within this long of Folio last being on screen is worth a note. */
    private const val RESTART_WINDOW_MS = 2 * 60_000L
    private const val TRACE_LIMIT = 48_000

    private val trail = ArrayDeque<String>()
    private val time = DateTimeFormatter.ofPattern("HH:mm:ss.SSS")

    /**
     * Notes why Notification Center or Control Center closed, just before the trail's "Nothing open over Home", so a panel that
     * closes by itself says which path closed it (beta 6: Control Center closed about a second after a fast swipe open on the
     * Fold's inner screen, and nothing in a report could tell why). Nothing is written when no panel was open.
     */
    fun panelClosed(panel: ShadePanel?, why: PanelClose, detail: String? = null) { if (panel != null) event(panelClosedLine(panel, why, detail)) }

    /** Adds one line to the trail (short, no personal content). */
    @Synchronized fun event(what: String) {
        lastCaught = null // any other line ends a run of repeats
        trail.addLast("${LocalDateTime.now().format(time)}  $what")
        while (trail.size > TRAIL_SIZE) trail.removeFirst()
    }

    /** The automatic package updates (M1), in the trail so Recent Activity can say what happened in the background. */
    fun autoUpdated(id: String, version: Any) = event("Updated $id to $version in the background")
    fun autoUpdateStale(id: String) = event("A staged update for $id was no longer valid")
    fun autoUpdateFailed(id: String, what: String) = event("The update for $id failed: $what")

    @Synchronized fun trailText(): String = trail.joinToString("\n")

    private var lastCaught: String? = null
    private var caughtRepeats = 0

    /**
     * Notes a failure Folio carried on from, in the trail: where it happened and the exception's type. Never its
     * message, which can hold a file path, a package or a name. The same failure again straight after is counted on
     * its line instead of pushing the rest of the trail out.
     *
     * Cancellation is rethrown, not noted: it's a coroutine being stopped on purpose, and swallowing it (as a bare
     * `runCatching` does) leaves work running that was meant to stop. A caller whose scope is never cancelled passes
     * [rethrowCancellation] false: there a cancellation can only come from inside the work, and the user should
     * still be told it failed.
     */
    @Synchronized fun caught(where: String, error: Throwable, rethrowCancellation: Boolean = true) {
        if (error is CancellationException && rethrowCancellation) throw error
        val what = "$where failed: ${error.javaClass.simpleName}"
        if (what == lastCaught && trail.isNotEmpty()) {
            caughtRepeats++
            trail.removeLast()
            trail.addLast("${LocalDateTime.now().format(time)}  $what (×${caughtRepeats + 1})")
        } else {
            event(what)
            lastCaught = what; caughtRepeats = 0
        }
    }

    /** Saves the trail and a heartbeat, so the next start can tell what came before a freeze or restart. */
    fun checkpoint(context: Context, visible: Boolean) {
        // The text is made here, where the trail is; the file write and the settings read happen on a thread of
        // their own, so a slow flash write never lands on a frame (the fold pauses and resumes Home).
        val trail = runCatching { trailText() }.getOrNull() ?: return
        val now = System.currentTimeMillis()
        val app = context.applicationContext
        checkpointWriter.execute {
            runCatching {
                File(CrashLog.dir(app), TRAIL_FILE).writeText(trail)
                app.getSharedPreferences(PREFS, 0).edit().putLong(LAST_SEEN, now)
                    .putBoolean(VISIBLE, visible).putInt(BOOT_COUNT, bootCount(app)).apply()
            }
        }
    }

    private val checkpointWriter = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "folio-checkpoint").apply { isDaemon = true } }

    private fun bootCount(context: Context) =
        runCatching { Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT) }.getOrDefault(-1)

    /** Called once when Folio starts: turns anything Android recorded since last time into local reports. */
    fun onStart(context: Context) {
        runCatching { recordExits(context) }
        runCatching { recordRestart(context) }
        event("Folio started")
    }

    private fun previousTrail(context: Context) =
        runCatching { File(CrashLog.dir(context), TRAIL_FILE).readText() }.getOrNull()?.takeIf { it.isNotBlank() }

    private fun recordExits(context: Context) {
        val am = context.getSystemService(ActivityManager::class.java) ?: return
        val prefs = context.getSharedPreferences(PREFS, 0)
        val seen = prefs.getLong(LAST_EXIT, 0L)
        val exits = am.getHistoricalProcessExitReasons(context.packageName, 0, 5).filter { it.timestamp > seen }
        if (exits.isEmpty()) return
        prefs.edit().putLong(LAST_EXIT, exits.maxOf { it.timestamp }).apply()
        // Java crashes are already written by the crash handler, with their stack trace.
        exits.filter { it.reason in WORTH_REPORTING }.forEach { exit ->
            // Only a freeze's trace, which is text. A native crash's record is a binary tombstone that can hold pieces
            // of whatever Folio had in memory: unreadable, and not something to put in a report someone emails.
            val trace = if (exit.reason == ApplicationExitInfo.REASON_ANR)
                runCatching { exit.traceInputStream?.bufferedReader()?.use { it.readText().take(TRACE_LIMIT) } }.getOrNull() else null
            CrashLog.save(context, "exit", buildString {
                appendLine("Folio ${label(exit.reason)}")
                appendLine("When: ${format(exit.timestamp)}")
                appendLine(CrashLog.environment(context))
                appendLine("Reason: ${exit.description ?: label(exit.reason)} (status ${exit.status}, importance ${exit.importance})")
                appendLine("Memory: ${exit.pss / 1024} MB PSS, ${exit.rss / 1024} MB RSS")
                previousTrail(context)?.let { appendLine(); appendLine("Before it:"); appendLine(it) }
                trace?.let { appendLine(); appendLine("Android's trace:"); append(it) }
            })
        }
    }

    private fun recordRestart(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, 0)
        val lastBoot = prefs.getInt(BOOT_COUNT, -1)
        val boot = bootCount(context)
        if (lastBoot < 0 || boot < 0 || boot == lastBoot) return
        val bootedAt = System.currentTimeMillis() - android.os.SystemClock.elapsedRealtime()
        val lastSeen = prefs.getLong(LAST_SEEN, 0L)
        // Only when Folio was on screen shortly before the phone went down: that's the kind of restart a stuck
        // screen leads to. Ordinary restarts hours later aren't recorded.
        if (!prefs.getBoolean(VISIBLE, false) || lastSeen <= 0 || bootedAt - lastSeen !in 0..RESTART_WINDOW_MS) return
        CrashLog.save(context, "restart", buildString {
            appendLine("Phone restarted while Folio was on screen")
            appendLine("Folio last seen: ${format(lastSeen)}; phone started again: ${format(bootedAt)}")
            appendLine(CrashLog.environment(context))
            appendLine("Android doesn't tell apps why a phone restarted. If you restarted it because Folio stopped responding, please say so in your report.")
            previousTrail(context)?.let { appendLine(); appendLine("Before it:"); append(it) }
        })
    }

    private fun format(epochMs: Long) = LocalDateTime.ofInstant(Instant.ofEpochMilli(epochMs), ZoneId.systemDefault())
        .format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)

    private val WORTH_REPORTING = setOf(ApplicationExitInfo.REASON_ANR, ApplicationExitInfo.REASON_CRASH_NATIVE,
        ApplicationExitInfo.REASON_LOW_MEMORY, ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE,
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE, ApplicationExitInfo.REASON_SIGNALED)

    internal fun label(reason: Int) = when (reason) {
        ApplicationExitInfo.REASON_ANR -> "stopped responding (freeze)"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "native crash"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "was closed by Android to free memory"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "was closed for using too many resources"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "failed to start"
        ApplicationExitInfo.REASON_SIGNALED -> "was stopped by the system"
        else -> "stopped (reason $reason)"
    }

    /** Screen and setup facts that explain most layout and drawing bugs (no personal data). */
    fun screenSummary(context: Context): String {
        val config = context.resources.configuration
        val metrics = context.resources.displayMetrics
        val state = runCatching {
            org.json.JSONObject(context.getSharedPreferences(SettingKeys.PREFS, 0).getString(SettingKeys.STATE, "{}") ?: "{}")
        }.getOrNull()
        val scale = runCatching { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) }.getOrDefault(1f)
        return listOf(
            "${if (config.fitsRegularHomeLayout()) "unfolded" else "folded"} ${config.screenWidthDp}×${config.screenHeightDp} dp",
            "smallest width ${config.smallestScreenWidthDp} dp",
            "density ${metrics.densityDpi} (default ${android.util.DisplayMetrics.DENSITY_DEVICE_STABLE})",
            "font ${config.fontScale}×",
            "animations ${scale}×",
            // Developer options' Don't keep activities makes Home start over after every app, which reads like a Folio bug.
            "don't keep activities ${if (AndroidSettingsHelp.dontKeepActivities(context)) "on" else "off"}",
            "left page ${state?.optString("leftPage", "TODAY") ?: "?"}",
            "wallpaper ${if (state?.optBoolean("systemWallpaper", false) == true) "Android" else "Folio"}",
            "fold effect ${if (state?.optBoolean("foldEffect", true) != false) "on" else "off"}" +
                " (Duet ${state?.optJSONObject("duet")?.optString("style")?.ifBlank { null } ?: "duo"}," +
                " plays ${state?.optJSONObject("duet")?.optString("direction")?.ifBlank { null } ?: "both"})",
            "page effect ${state?.optString("pageEffect")?.ifBlank { PageEffect.NONE.name } ?: "?"}",
            "safe mode ${if (SafeMode.active) "on" else "off"}",
        ).joinToString(", ")
    }

    /**
     * Every sensor that could be the hinge, and what Folio learned about it: some foldables report only a few fixed
     * positions (the Fold8's public sensor gives 0, 90 and 180), which decides how Duet can follow the fold. The idea
     * of a copyable sensor report is from marcoazeem/duo-open (MIT); this is Folio's own listing, no code from it.
     */
    fun hingeReport(context: Context): String = buildString {
        appendLine("Hinge sensors:")
        val sensors = context.getSystemService(android.hardware.SensorManager::class.java)?.getSensorList(android.hardware.Sensor.TYPE_ALL).orEmpty()
        val hinge = Regex("hinge|angle|fold|posture|flip", RegexOption.IGNORE_CASE)
        val found = sensors.filter { it.type == android.hardware.Sensor.TYPE_HINGE_ANGLE || hinge.containsMatchIn(it.name) || hinge.containsMatchIn(it.stringType) }
        if (found.isEmpty()) appendLine("  (none)")
        found.forEach { s ->
            appendLine("  ${s.name} · ${s.vendor} · ${s.stringType} (type ${s.type})" +
                " · range ${s.maximumRange} · resolution ${s.resolution} · min delay ${s.minDelay} µs" +
                " · ${if (s.isWakeUpSensor) "wake-up" else "non-wake-up"}" +
                (if (s.type == android.hardware.Sensor.TYPE_HINGE_ANGLE && s.resolution >= 45f) " · steps only" else ""))
        }
        append(hingeSeen(context))
    }

    /** What Folio has learned about the hinge, as one line. */
    fun hingeSeen(context: Context): String {
        val learned = context.getSharedPreferences("folio", 0).getString("fold_hinge_capability", null)
        return "Folio has seen the hinge as: ${learned?.lowercase() ?: "not moved yet"}"
    }

    /**
     * The camera cutout of each screen as Android reports it (#61): the rects Folio wraps the island around, and the
     * bounds of the cutout's own outline, which on a punch hole is the lens. A rect much taller than its outline is
     * what makes the island too tall at the camera.
     */
    fun cutoutReport(context: Context): String = buildString {
        appendLine("Camera cutouts:")
        val displays = context.getSystemService(android.hardware.display.DisplayManager::class.java)?.displays.orEmpty()
        if (displays.isEmpty()) appendLine("  (no displays)")
        displays.forEach { d ->
            val cutout = runCatching { d.cutout }.getOrNull()
            val size = android.graphics.Point().also { @Suppress("DEPRECATION") d.getRealSize(it) }
            append("  display ${d.displayId} ${size.x}×${size.y}: ")
            if (cutout == null) { appendLine("none"); return@forEach }
            append("rects ${cutout.boundingRects.joinToString { it.toShortString() }}")
            append(", safe insets ${cutout.safeInsetLeft} ${cutout.safeInsetTop} ${cutout.safeInsetRight} ${cutout.safeInsetBottom}")
            val bounds = android.graphics.RectF()
            cutout.cutoutPath?.computeBounds(bounds, true)
            append(", outline ${if (bounds.isEmpty) "none" else "[${bounds.left.toInt()},${bounds.top.toInt()}][${bounds.right.toInt()},${bounds.bottom.toInt()}]"}")
            appendLine()
        }
    }.trimEnd()

    /**
     * What Android shares about its wallpaper, and which background Folio puts behind Home (#353). With Android's
     * wallpaper the Big Clock's colors come from the home colors here, then from the system palette when Android shares
     * none; "none" means neither gave Folio any colors.
     */
    /** What Discover needs and what happened the last time it was asked for: the Google app, Android's split support and the overlay's answer. */
    fun discoverReport(context: Context): String = buildString {
        appendLine("Discover:")
        val google = runCatching { context.packageManager.getPackageInfo(DiscoverClient.GOOGLE_PACKAGE, 0) }.getOrNull()
        appendLine("  Google app: ${google?.let { "${it.versionName} (${it.longVersionCode})" } ?: "not installed"}")
        val overlay = context.packageManager.queryIntentServices(
            android.content.Intent(DiscoverClient.OVERLAY_ACTION).setPackage(DiscoverClient.GOOGLE_PACKAGE), 0).size
        appendLine("  overlay services offered by the Google app: $overlay")
        appendLine("  window extensions: ${runCatching { androidx.window.WindowSdkExtensions.getInstance().extensionVersion }.getOrNull() ?: "unknown"}, " +
            "Discover beside Home: ${if (runCatching { DiscoverEmbedding.supported(context) }.getOrDefault(false)) "supported" else "not supported on this phone"}")
        appendLine("  overlay version asked for: ${DiscoverClient.OVERLAY_VERSION}")
        val debuggable = context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0
        // The Google app logs "Only system and debuggable apps are allowed to connect" and answers anyone else with no binder.
        appendLine("  this Folio is a debug build: ${if (debuggable) "yes" else "no"} (the Google app serves Discover only to system and debug apps)")
        appendLine("  last attempt: ${DiscoverClient.lastResult}")
    }

    fun wallpaperReport(context: Context): String {
        val manager = runCatching { android.app.WallpaperManager.getInstance(context) }.getOrNull()
        fun colors(which: Int) = manager?.let { m -> runCatching { m.getWallpaperColors(which) }.getOrNull() }
            ?.let { c -> listOfNotNull(c.primaryColor.toArgb(), c.secondaryColor?.toArgb(), c.tertiaryColor?.toArgb()) }
        // AOSP's record of where the theme colors come from (a readable setting); One UI may keep its own instead.
        val themeSetting = runCatching { android.provider.Settings.Secure.getString(context.contentResolver, "theme_customization_overlay_packages") }.getOrNull()
        return wallpaperReportText(usesSystemWallpaper(context), runCatching { launcherBackgroundEnabled(context) }.getOrDefault(false),
            colors(android.app.WallpaperManager.FLAG_SYSTEM), colors(android.app.WallpaperManager.FLAG_LOCK),
            systemPalette(context)?.colors, themeColorSource(themeSetting))
    }

    /** The `color_source` in AOSP's theme setting ("home_wallpaper", "lock_wallpaper" or "preset"), or null when not set. */
    internal fun themeColorSource(setting: String?): String? =
        setting?.let { Regex(""""android\.theme\.customization\.color_source"\s*:\s*"([^"]*)"""").find(it)?.groupValues?.get(1) }

    internal fun wallpaperReportText(systemWallpaper: Boolean, folioPictureSaved: Boolean, home: List<Int>?, lock: List<Int>?,
        palette: List<Int>? = null, themeColorSource: String? = null): String = buildString {
        fun text(colors: List<Int>?) = colors?.takeIf { it.isNotEmpty() }?.joinToString(" ") { String.format(java.util.Locale.ROOT, "#%06X", it and 0xFFFFFF) } ?: "none"
        val clockSource = WallpaperTone(primary = home?.firstOrNull(), fromAndroid = systemWallpaper,
            palette = palette?.takeIf { it.size >= 3 }?.let { SystemPalette(it[0], it[1], it[2]) }).colorSource()
        appendLine("Wallpaper:")
        appendLine("  behind Home: ${if (systemWallpaper) "Android's wallpaper" else "Folio's background"}" +
            " (a Folio picture is ${if (folioPictureSaved) "saved" else "not saved"})")
        appendLine("  Android's colors, home: ${text(home)}")
        appendLine("  Android's colors, lock: ${text(lock)}")
        appendLine("  system palette (accent 1, 2, 3 at 500): ${text(palette)}, theme color source: ${themeColorSource ?: "not set"}")
        append("  Big Clock colors: " + if (!systemWallpaper) "from Folio's background" else when (clockSource) {
            WallpaperColorSource.ANDROID_COLORS -> "from Android's wallpaper colors"
            WallpaperColorSource.SYSTEM_PALETTE -> "from the system palette"
            WallpaperColorSource.NONE -> "none"
        })
    }

    fun buildDisplay(): String = "${Build.DISPLAY} (${Build.HARDWARE}, ${Build.SOC_MODEL})"

    /**
     * Everything useful for a bug report in one text: phone and screen, the latest reports, the recent trail and
     * Folio's own log lines (apps can only read their own). Built on demand, shown to you before it goes anywhere.
     */
    fun bundle(context: Context): String = buildString {
        appendLine("Folio diagnostics (${format(System.currentTimeMillis())})")
        appendLine(CrashLog.environment(context))
        appendLine()
        appendLine(processReport())
        appendLine()
        appendLine(widgetReport())
        appendLine()
        appendLine(homeReport(context))
        appendLine()
        appendLine(hingeReport(context))
        appendLine()
        appendLine(FoldLog.report())
        appendLine()
        appendLine(cutoutReport(context))
        appendLine()
        appendLine(wallpaperReport(context))
        appendLine()
        appendLine(discoverReport(context))
        appendLine()
        appendLine("Recent events:")
        appendLine(trailText().ifBlank { "(none)" })
        CrashLog.reports(context).take(3).forEach { appendLine(); appendLine("---- ${it.name}"); appendLine(it.readText().take(12_000)) }
        appendLine()
        appendLine("---- Folio log")
        append(ownLog().takeLast(20_000))
    }.take(60_000)

    // Many more lines than are kept: the window system writes hundreds a second while a screen changes, so a fixed few hundred were all
    // that and nothing of Folio's own. [quietLog] drops those before the tail is cut.
    private fun ownLog(): String = runCatching {
        val process = ProcessBuilder("logcat", "-d", "-t", "3000", "-v", "time", "--pid", android.os.Process.myPid().toString())
            .redirectErrorStream(true).start()
        quietLog(process.inputStream.bufferedReader().use { it.readText() }.also { process.destroy() })
    }.getOrDefault("(log unavailable)")

    /** Tags of Android's window, input and drawing system that say nothing about a Folio problem and fill the log on every fold and rotation. */
    private val LOG_NOISE = setOf("VRI", "ViewRootImpl", "InsetsController", "InsetsSourceConsumer", "BLASTBufferQueue_Java", "InputTransport", "HWUI",
        "InputMethodManager", "InputMethodManagerUtils", "ImeTracker", "perf_hint", "WindowOnBackDispatcher", "DeviceStateManagerGlobal", "incfs", "libc")
    private val LOG_LINE = Regex("""^\d\d-\d\d \d\d:\d\d:\d\d\.\d{3} ([VDIWEFA])/([^(]+)\(""")

    /**
     * [raw] logcat text (`-v time`) without the lines of [LOG_NOISE] tags, so the tail that is kept reaches back to what Folio itself said.
     * Fatal lines are always kept; a line with no tag (a stack trace's continuation) goes with the line before it.
     */
    internal fun quietLog(raw: String): String {
        var keep = true
        return raw.lineSequence().filter { line ->
            val match = LOG_LINE.find(line)
            if (match != null) keep = match.groupValues[1] in "FA" || match.groupValues[2].trim().substringBefore('[') !in LOG_NOISE // "VRI[MainActivity]@8cfe68" is the VRI tag
            keep
        }.joinToString("\n")
    }

    /** Set by the widget code: what each widget on Home is and how it is doing, read when a report is made. */
    @Volatile var widgetStatus: (() -> String)? = null

    /** The widgets Home holds (the app that provides each, its size, whether it is bound), or why that is not known. */
    fun widgetReport(): String = buildString {
        appendLine("Widgets:")
        append(runCatching { widgetStatus?.invoke() }.getOrNull()?.takeIf { it.isNotBlank() } ?: "  (not read yet)")
    }

    /** Set by Home: where Home is right now (screen, page, hidden pages, Focus), read when a report is made. Null when Home is not on screen. */
    @Volatile var homeStatus: (() -> HomeStateInfo?)? = null

    /** Where Home is, one line (null-safe: a read that fails leaves the line saying it is not known). */
    fun homeLine(): String = HomeStateReport.line(runCatching { homeStatus?.invoke() }.getOrNull())

    /** Home's state and the installed Market packages, for the full report. Reads a small file, so call it off the main thread. */
    fun homeReport(context: Context): String {
        val state = HomeStateReport.text(runCatching { homeStatus?.invoke() }.getOrNull())
        val packages = runCatching {
            com.mccal.folio.market.InstalledStore(com.mccal.folio.market.FileStore(File(context.applicationContext.filesDir, "market"))).installed()
                .map { HomeStateReport.PackageLine(it.id, it.version.text, it.enabled, it.origin.id) }
        }.getOrNull()
        return state + "\n" + (packages?.let { HomeStateReport.packages(it) } ?: "Market packages: not read")
    }

    /** What Android knows about this process and what it was doing: lets a report say whether it was short of memory or had run a long time. */
    fun processReport(): String {
        val runtime = Runtime.getRuntime()
        val usedMb = (runtime.totalMemory() - runtime.freeMemory()) / 1_048_576
        val upSeconds = (android.os.SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime()) / 1000
        return "Process: up ${upSeconds / 60} min ${upSeconds % 60} s, heap $usedMb of ${runtime.maxMemory() / 1_048_576} MB, ${Thread.activeCount()} threads"
    }

    /**
     * The bundle, built where it can take its time. It runs logcat and reads report files, and doing that on the
     * main thread from a tap is what froze Folio on a slow phone, usually just when it was already misbehaving.
     */
    suspend fun bundleOffMain(context: Context): String = withContext(Dispatchers.IO) { bundle(context) }

    /** Where an emailed report goes: no GitHub account needed, and nothing passes through a server of Folio's. */
    const val SUPPORT_EMAIL = "contact@mcc-cal.com"

    /**
     * The report as a file, handed to whatever app the person picks. An email app attaches it, so it arrives as one
     * readable file instead of pages of pasted text, and they can open it before anything is sent. [email] addresses
     * it to [SUPPORT_EMAIL]; without it, the share sheet leaves the choice of where entirely to them.
     */
    suspend fun reportIntent(context: Context, email: Boolean, note: String? = null, attachments: List<android.net.Uri> = emptyList()): Intent = withContext(Dispatchers.IO) {
        // Old reports are cleared, but not one a mail app may still be reading: only those more than ten minutes old,
        // and every report gets a name of its own, so two in the same minute don't overwrite each other.
        val dir = File(context.cacheDir, "reports").apply { mkdirs() }
        val now = System.currentTimeMillis()
        dir.listFiles()?.filter { now - it.lastModified() > 10 * 60_000 }?.forEach { it.delete() }
        val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss"))
        val file = File(dir, "folio-report-$stamp-${(1000..9999).random()}.txt").apply { writeText((note?.let { "Test: $it\n\n" } ?: "") + bundle(context)) }
        val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.reports", file)
        val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()
        val files = listOf(uri) + attachments
        // One file is a plain send; screenshots picked by the person go with it as more streams of the same message.
        val send = Intent(if (attachments.isEmpty()) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).setType(mimeFor(email, attachments.isNotEmpty()))
            .putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.folio_bug_report_1, version))
            .putExtra(Intent.EXTRA_TEXT, context.getString(R.string.report_email_body) + (note?.let { "\n\nTest: $it" } ?: ""))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (attachments.isEmpty()) send.putExtra(Intent.EXTRA_STREAM, uri) else send.putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(files))
        // The chooser only passes read access on if every file is also in clipData.
        send.clipData = ClipData.newRawUri("", uri).also { clip -> attachments.forEach { clip.addItem(ClipData.Item(it)) } }
        // No selector: a mail selector inside a chooser left Android's share sheet with "No apps can perform this action"
        // on a phone with Gmail installed. The email type (message/rfc822) is the one every mail app declares, so the
        // chooser lists mail apps only.
        if (email) send.putExtra(Intent.EXTRA_EMAIL, arrayOf(SUPPORT_EMAIL))
        Intent.createChooser(send, context.getString(if (email) R.string.email_a_report else R.string.share_diagnostics))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    /** The type a report is sent as: email apps declare message/rfc822, and anything else takes plain text. */
    fun mimeFor(email: Boolean, withImages: Boolean = false) = if (email) "message/rfc822" else if (withImages) "*/*" else "text/plain"

    /** Whether any mail app can take a report. Needs the `<queries>` entry for SEND message/rfc822 in the manifest. */
    fun hasMailApp(context: Context): Boolean = runCatching {
        context.packageManager.queryIntentActivities(Intent(Intent.ACTION_SEND).setType(mimeFor(true)), 0).isNotEmpty()
    }.getOrDefault(false)

    /**
     * Opens the report for sending. With [email] it goes to the mail apps; when this phone has none it opens the ordinary
     * share sheet instead of one that says nothing can take it. Returns whether something opened.
     */
    suspend fun send(context: Context, email: Boolean, attachments: List<android.net.Uri> = emptyList()): Boolean {
        val asEmail = email && hasMailApp(context)
        return runCatching { context.startActivity(reportIntent(context, asEmail, attachments = attachments)) }.isSuccess
    }

    suspend fun copy(context: Context) {
        val text = bundleOffMain(context)
        context.getSystemService(android.content.ClipboardManager::class.java)
            ?.setPrimaryClip(ClipData.newPlainText("Folio diagnostics", text))
    }

    private const val ASKED = "report_asked_name"

    /**
     * Worth asking about: a crash, a freeze, or a native crash. Not Android closing Folio to free memory, which a
     * launcher in the background has happen to it routinely, and which telling someone "Folio closed unexpectedly"
     * about would only alarm them.
     */
    internal fun worthAsking(report: File): Boolean = when (report.name.substringBefore('-')) {
        "crash" -> true
        "exit" -> runCatching { report.useLines { it.firstOrNull() } }.getOrNull()?.let { first ->
            first == "Folio ${label(ApplicationExitInfo.REASON_ANR)}" || first == "Folio ${label(ApplicationExitInfo.REASON_CRASH_NATIVE)}"
        } == true
        else -> false
    }

    /**
     * The newest crash or freeze nobody has been asked about yet, or null. It remembers the report it last offered,
     * not a time, so a clock that is wrong in either direction can't hide one or offer one twice. The first time this
     * runs it only takes note of what is already there, so someone updating Folio isn't greeted by a report from
     * weeks ago.
     */
    fun unaskedFailure(context: Context): File? {
        val prefs = context.getSharedPreferences(PREFS, 0)
        val newest = CrashLog.reports(context).firstOrNull(::worthAsking)
        if (!prefs.contains(ASKED)) { prefs.edit().putString(ASKED, newest?.name.orEmpty()).apply(); return null }
        return newest?.takeIf { it.name != prefs.getString(ASKED, "") }
    }

    /** Asked about [report], whatever the answer: it is never offered again. */
    fun markAsked(context: Context, report: File) {
        context.getSharedPreferences(PREFS, 0).edit().putString(ASKED, report.name).apply()
    }

    // The Market and the background, in the trail. The words are here, in the one file McCal reads rather than people,
    // so callers hand over facts and a bug report reads the same in every language. Ids, versions and sizes only:
    // never a picture, a path, or what a package contains.

    /** A package fetched and applied, or why not. [id] is null for a file that didn't install, whose id is not known. */
    fun marketGot(id: String?, result: InstallResult) = event("Market get ${id ?: "from a file"}: ${describe(result)}")

    fun marketRemoved(id: String, ok: Boolean) = event("Market remove $id: ${if (ok) "removed" else "nothing changed"}")

    fun marketUndone(id: String, ok: Boolean) = event("Market undo $id: ${if (ok) "put back" else "couldn't put back"}")

    fun marketTurnedOff(id: String, ok: Boolean, bySafeMode: Boolean) =
        event("Market ${if (bySafeMode) "Safe Mode turned off" else "turn off"} $id: ${if (ok) "off" else "nothing changed"}")

    fun marketTurnedOn(id: String, ok: Boolean) = event("Market Try Again $id: ${if (ok) "on" else "still off"}")

    fun marketRestored(restore: PackageInstaller.Restore?) = event(
        if (restore == null) "Market backup: no packages"
        else "Market backup: ${restore.on.size} on, ${restore.off.size} off, ${restore.failed.size} failed" +
            restore.failed.joinToString(prefix = " (", postfix = ")") { it.id }.takeIf { restore.failed.isNotEmpty() }.orEmpty(),
    )

    private fun describe(result: InstallResult) = when (result) {
        is InstallResult.Installed -> "installed ${result.installed.version.text}" +
            (result.replaced?.let { " over ${it.version.text}" } ?: "")
        is InstallResult.NeedsNewerFolio -> "needs a newer Folio (${result.missing.joinToString()})"
        is InstallResult.NeedsHost -> "needs its tweak first (${result.tweaks.joinToString()})"
        is InstallResult.Failed -> "failed, ${result.reason.name}: ${result.message}"
    }

    /** A wallpaper package's picture went on. [shown] is whether it is behind Home now (see ArtSelection). */
    fun artOn(id: String, fresh: Boolean, shown: Boolean) =
        event("Wallpaper $id on (${if (fresh) "new" else "again"}), ${if (shown) "behind Home" else "user's choice kept"}")

    /** A wallpaper package's picture came off. [putBack] is whether the earlier background went back behind Home. */
    fun artOff(id: String, putBack: Boolean) =
        event("Wallpaper $id off, ${if (putBack) "earlier background put back" else "user's choice kept"}")

    /** Why a wallpaper couldn't go on. The installer shows people one general message, so the reason is kept here. */
    fun artRefused(id: String, why: String?) = event("Wallpaper $id refused: ${why ?: "no reason given"}")

    fun artPruned(ids: List<String>) { if (ids.isNotEmpty()) event("Wallpaper art cleared: ${ids.joinToString()}") }

    fun backgroundSet(choice: BackgroundChoice) = event("Background set: ${choice.save()}")

    /** Home asked for its background and got nothing back from the decoder. */
    fun backgroundUnreadable(choice: BackgroundChoice, width: Int = 0, height: Int = 0) =
        event("Background ${choice.save()} couldn't be decoded" + if (width > 0) " (${width}x$height)" else "")

    /** The background was bigger than Folio draws and was decoded smaller. Expected never to happen. */
    fun backgroundSampled(choice: BackgroundChoice, width: Int, height: Int, sample: Int) =
        event("Background ${choice.save()} is ${width}x$height, decoded at 1/$sample")

    /** A pin request turned away. [why] is one of [PinTrust]'s reasons; the package is the one the request named. */
    fun pinRefused(packageName: String?, why: String) = event("Pin request from ${packageName ?: "an unknown app"} refused: $why")
}

/**
 * [runCatching] that leaves a note: a failure goes in the Diagnostics trail as [where] plus its type, and
 * cancellation is rethrown rather than swallowed. For the places Folio recovers from a failure the user would
 * otherwise never hear about; an expected miss (an optional file that isn't there) stays a plain `runCatching`.
 */
internal inline fun <T> caught(where: String, rethrowCancellation: Boolean = true, block: () -> T): Result<T> =
    runCatching(block).onFailure { Diagnostics.caught(where, it, rethrowCancellation) }

/**
 * A named section in a system trace, for Perfetto and Macrobenchmark's TraceSectionMetric. When nothing is tracing
 * it costs a flag check. Android records an app's own sections from a debuggable or profileable build, which is why
 * the fast build is profileable.
 */
internal inline fun <T> traced(section: String, block: () -> T): T {
    androidx.tracing.Trace.beginSection(section)
    try { return block() } finally { androidx.tracing.Trace.endSection() }
}

/** Every way a panel over Home closes, in the words the bug-report trail uses. */
internal enum class PanelClose(val words: String) {
    TAP_OUTSIDE("a tap outside the panel"),
    TAP_BELOW("a tap under the controls"),
    SWIPE_UP("a swipe up"),
    CLOSE_BUTTON("its close button"),
    BACK("Back"),
    ACCESSIBILITY("an accessibility dismiss"),
    AFTER_TOGGLE("Close After Toggle"),
    CONTROL("a control that opens something else"),
    FROM_PANEL("something in the panel"),
    SPOTLIGHT("Spotlight opening"),
    HOME_BUTTON("the Home button"),
    HOME_STOPPED("Home going to the background"),
    WINDOW_RESIZED("the window changing size"),
}

/** The trail line for [Diagnostics.panelClosed], kept apart so a test can read it. */
internal fun panelClosedLine(panel: ShadePanel, why: PanelClose, detail: String? = null): String {
    val name = when (panel) { ShadePanel.QUICK_SETTINGS -> "Control Center"; ShadePanel.NOTIFICATIONS -> "Notification Center"; else -> panel.name }
    return "$name closed by ${why.words}" + (detail?.let { " ($it)" } ?: "")
}
