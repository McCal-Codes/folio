package com.mccal.folio

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Software Update (like iOS Settings › General › Software Update): checks GitHub Releases for a newer Folio, downloads
 * the APK, verifies its SHA-256 and that it's signed with the same key as the installed app, then hands it to Android's
 * package installer. The only requests are to GitHub's public releases API and download server: about once a day unless
 * updates are set to Manual, and when you check. Folio Dev builds update from new builds instead, so this is off for them.
 */
internal object SoftwareUpdate {
    private const val LATEST = "https://api.github.com/repos/McCal-Codes/folio/releases/latest"

    /*
     * Where betas come from: McCal-Codes/folio-beta, a repository of releases and no code, kept private (McCal's
     * choice, 2026-09-19). GitHub answers 404 to an app asking with no token, so Folio never reads it directly: the
     * supporter worker does, after checking the supporter code (see BETA_BROKER and tools/kofi-worker/beta.js).
     *
     * What protects the phone is unchanged either way: an update installs only if it is signed with the same key as
     * the copy already there ([sameSigner]), so a beta must be signed with the release keystore, and one signed with
     * anything else installs on nothing.
     */

    // GitHub's "latest" skips pre-releases, so the beta channel reads the recent list and takes the newest.
    private const val RECENT = "https://api.github.com/repos/McCal-Codes/folio/releases?per_page=15"
    /**
     * Supporters' betas live in a private repository, which GitHub won't show to an app with no credentials. This
     * worker is asked instead: it checks the supporter code's signature — the same check Folio makes offline — and
     * only then reads the private releases with its own token. Deployed 22 Sep 2026 on McCal's Cloudflare account
     * (tools/kofi-worker). Empty turns it off, and Beta Updates then reads only the public pre-releases.
     */
    internal const val BETA_BROKER = "https://folio-supporter-codes.mccal.workers.dev"
    private const val PREFS = "software_update"
    // Legacy switches (0.5.1–0.6.0), read once to carry a choice over to [Mode].
    private const val AUTO = "auto"
    private const val LAST_CHECK = "lastCheck"
    private const val AUTO_INSTALL = "autoInstall"
    private const val BETA = "beta"
    private const val NOTIFIED_VERSION = "notifiedVersion"
    private const val MODE = "mode"
    /** The version before an install Folio started: afterUpdate clears the downloaded files once the new one is running. */
    private const val AUTO_UPDATED_FROM = "autoUpdatedFrom"
    /** Set only when the idle job installed it: the "Folio was updated" note is for updates you did not start yourself. */
    private const val NOTIFY_UPDATED = "notifyUpdated"
    private const val CHANNEL = "software_update"
    private const val DAY_MS = 24L * 60 * 60 * 1000

    data class Release(val version: String, val apkUrl: String, val sumsUrl: String?, val notesUrl: String,
        /** The release notes from GitHub (Markdown), and the APK's size in bytes. */
        val notes: String = "", val size: Long = 0L, val prerelease: Boolean = false,
        /** An older version rebuilt under a higher versionCode (REL-34), offered only from "Older versions". */
        val rollback: Boolean = false)

    /**
     * Like iOS Automatic Updates. Automatic (the default) checks daily, downloads, and installs when the phone is idle,
     * since installing restarts Home. Notify only tells you. Manual only checks when you ask.
     */
    enum class Mode(@androidx.annotation.StringRes val label: Int) { AUTOMATIC(R.string.automatic), NOTIFY(R.string.notify_me), MANUAL(R.string.manual) }

    sealed interface Status {
        data object Idle : Status
        data object Checking : Status
        data object UpToDate : Status
        data class Available(val release: Release) : Status
        data class Downloading(val release: Release, val fraction: Float? = null) : Status
        /** Downloaded and verified; installs when the phone is idle (or tonight), or now if you tap. */
        data class Ready(val release: Release, val tonight: Boolean) : Status
        data object Installing : Status
        data class Failed(val message: String) : Status
    }

    val status = MutableStateFlow<Status>(Status.Idle)

    /**
     * Why a supporter's last check could not look for betas, as a string resource, or null when it did (or the phone
     * has no supporter code). Without it a lapsed code, the Early access switch or an unreachable beta server all
     * looked like "Folio is up to date".
     */
    val betaNote = MutableStateFlow<Int?>(null)

    /** A stored supporter code is [NONE] (nothing stored), [INVALID] (not signed by Folio or withdrawn), [ENDED] or [WORKING]. */
    internal enum class CodeStanding { NONE, INVALID, ENDED, WORKING }

    internal fun codeStanding(context: Context): CodeStanding {
        val text = Supporter.storedText(context) ?: return CodeStanding.NONE
        if (Supporter.code(context) != null) return CodeStanding.WORKING
        // An ended code still carries a good signature, which is what tells "ran out" from "not a Folio code".
        val signed = BetaCodes.verify(text, Supporter.keys(context), java.time.LocalDate.of(1970, 1, 2), BetaKeys.WITHDRAWN) is BetaCodes.Result.Valid
        return if (signed) CodeStanding.ENDED else CodeStanding.INVALID
    }

    /**
     * What to tell a supporter whose check did not include betas. [code]: where the stored code stands, see
     * [CodeStanding]. [earlyAccess]: the Early access switch is on. [betaUpdates]: Beta Updates is on. [lookupFailed]:
     * the beta server was asked and did not answer. [refused]: it answered, and would not take the code.
     */
    internal fun betaNoteFor(code: CodeStanding, earlyAccess: Boolean, betaUpdates: Boolean, lookupFailed: Boolean,
        refused: Boolean = false): Int? = when {
        code == CodeStanding.NONE -> null
        code == CodeStanding.INVALID -> R.string.beta_note_code_invalid
        code == CodeStanding.ENDED -> R.string.beta_note_code_ended
        !earlyAccess -> R.string.beta_note_early_access_off
        !betaUpdates -> R.string.beta_note_updates_off
        refused -> R.string.beta_note_refused
        lookupFailed -> R.string.beta_note_unreachable
        else -> null
    }

    /** Update work outlives the Settings page and the activity, and only one check or install runs at a time. */
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)
    private val busy = java.util.concurrent.atomic.AtomicBoolean(false)

    fun startCheck(context: Context) = launchExclusive { check(context.applicationContext) }
    fun startInstall(context: Context, release: Release) = launchExclusive { downloadAndInstall(context.applicationContext, release) }
    fun startCheckIfDue(context: Context) {
        // The supporter reminder is local and cheap, and Manual mode has no daily job, so it also runs when Folio opens.
        val app = context.applicationContext
        // Renewal first, so a member whose next code is already waiting is never told their access is ending.
        scope.launch {
            runCatching { SupporterRenewal.check(app) }
            runCatching { SupporterReminder.check(app) }
        }
        launchExclusive { checkIfDue(app) }
    }

    private fun launchExclusive(block: suspend () -> Unit) {
        if (!busy.compareAndSet(false, true)) return
        scope.launch { try { block() } finally { busy.set(false) } }
    }

    fun supported(context: Context) = context.packageName == FOLIO_CLASSES

    /**
     * The chosen mode. Earlier versions stored separate switches; a choice made there carries over. Where there was
     * no choice at all, a fresh install starts on Automatic — that is what Folio offers now — but an update to a
     * phone that was already running Folio does not: on 0.6.0 both switches were off until someone turned them on,
     * and "left it off" and "never saw it" must not be read the same way. Folio installing itself is a thing people
     * say yes to, so an upgrade stays on Manual until they do, in Settings › Software Update.
     *
     * The answer is written down the first time it is asked for, so a later update can't change it again.
     */
    fun mode(context: Context): Mode {
        val prefs = context.getSharedPreferences(PREFS, 0)
        prefs.getString(MODE, null)?.let { saved -> Mode.entries.firstOrNull { it.name == saved }?.let { return it } }
        val chosen = modeFromLegacy(prefs.takeIf { it.contains(AUTO) }?.getBoolean(AUTO, false),
            prefs.getBoolean(AUTO_INSTALL, false), upgraded(context))
        prefs.edit().putString(MODE, chosen.name).apply()
        return chosen
    }

    /** True when this build arrived over an earlier one, rather than being installed for the first time. */
    private fun upgraded(context: Context): Boolean = runCatching {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        info.lastUpdateTime > info.firstInstallTime
    }.getOrDefault(true)  // unknown: treat it as an upgrade, the answer that asks before acting

    internal fun modeFromLegacy(autoCheck: Boolean?, autoInstall: Boolean, upgraded: Boolean = false): Mode = when {
        autoCheck == null -> if (upgraded) Mode.MANUAL else Mode.AUTOMATIC
        !autoCheck -> Mode.MANUAL
        autoInstall -> Mode.AUTOMATIC
        else -> Mode.NOTIFY
    }
    fun setMode(context: Context, mode: Mode) {
        context.getSharedPreferences(PREFS, 0).edit().putString(MODE, mode.name).apply()
        SoftwareUpdateJob.schedule(context)
    }
    fun lastChecked(context: Context): Long = context.getSharedPreferences(PREFS, 0).getLong(LAST_CHECK, 0L)

    /** Like iOS Beta Updates: also offer GitHub pre-releases. Leaving keeps the installed beta until a newer public release. */
    fun beta(context: Context) = context.getSharedPreferences(PREFS, 0).getBoolean(BETA, false)

    /**
     * Where to actually look for an update. Normally the switch above decides; a development build can point this at
     * one channel or the other without touching the switch, so the update path can be walked as a stranger sees it.
     */
    internal fun betaChannel(context: Context): Boolean = when (Dev.channel(context)) {
        Dev.Channel.STABLE -> false
        Dev.Channel.BETA -> true
        Dev.Channel.DEFAULT -> beta(context)
    }
    fun setBeta(context: Context, on: Boolean) {
        context.getSharedPreferences(PREFS, 0).edit().putBoolean(BETA, on).apply()
        status.value = Status.Idle
    }

    fun canPostNotifications(context: Context) = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** One notification per new version, in its own "Software updates" channel the user can mute in Android settings. */
    private fun postAvailable(context: Context, release: Release) {
        val prefs = context.getSharedPreferences(PREFS, 0)
        if (mode(context) == Mode.MANUAL || !canPostNotifications(context) || prefs.getString(NOTIFIED_VERSION, null) == release.version) return
        val manager = context.getSystemService(android.app.NotificationManager::class.java)
        createChannel(context, manager)
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java)
            .setAction(android.content.Intent.ACTION_APPLICATION_PREFERENCES).putExtra(EXTRA_OPEN_UPDATE, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = android.app.Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(context.getString(R.string.folio_1_s_is_available, release.version))
            .setContentText(context.getString(R.string.tap_to_see_what_s_new_and_install_it))
            .setContentIntent(open).setAutoCancel(true).build()
        runCatching { manager.notify(NOTIFICATION_ID, notification) }
        prefs.edit().putString(NOTIFIED_VERSION, release.version).apply()
    }

    /** "Tap to finish updating": used when the install needs a confirmation and Folio isn't on screen. False if it can't be posted. */
    fun postConfirm(context: Context, confirm: Intent): Boolean {
        if (!canPostNotifications(context)) return false
        val manager = context.getSystemService(android.app.NotificationManager::class.java)
        createChannel(context, manager)
        val tap = PendingIntent.getActivity(context, 1, confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        runCatching { manager.notify(NOTIFICATION_ID, android.app.Notification.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(context.getString(R.string.finish_updating_folio)).setContentText(context.getString(R.string.tap_to_install_the_update)).setContentIntent(tap).setAutoCancel(true).build()) }
        return true
    }

    const val EXTRA_OPEN_UPDATE = "folio_open_software_update"
    /** Set when the update notification is tapped, so Settings opens straight to Software Update. */
    @Volatile var openRequested = false
    private const val NOTIFICATION_ID = 4101

    /** After an automatic update: one quiet "Folio was updated" notification, opening What's New. */
    fun afterUpdate(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, 0)
        val from = prefs.getString(AUTO_UPDATED_FROM, null) ?: return
        val now = installedVersion(context)
        if (!isNewer(now, from)) return
        val notify = prefs.getBoolean(NOTIFY_UPDATED, false)
        prefs.edit().remove(AUTO_UPDATED_FROM).remove(NOTIFY_UPDATED).apply()
        updatesDir(context).deleteRecursively()
        File(context.cacheDir, "updates").deleteRecursively()  // where 0.6.0 and earlier downloaded
        // The downloaded files are gone either way; only an update Folio installed on its own is announced.
        if (!notify || !canPostNotifications(context)) return
        val manager = context.getSystemService(android.app.NotificationManager::class.java)
        createChannel(context, manager)
        val open = PendingIntent.getActivity(context, 2, Intent(context, MainActivity::class.java)
            .setAction(android.content.Intent.ACTION_APPLICATION_PREFERENCES).putExtra(EXTRA_OPEN_UPDATE, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        runCatching { manager.notify(NOTIFICATION_ID, android.app.Notification.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(context.getString(R.string.folio_was_updated_to_1_s, now)).setContentText(context.getString(R.string.tap_to_see_what_s_new))
            .setContentIntent(open).setAutoCancel(true).build()) }
    }

    private fun createChannel(context: Context, manager: android.app.NotificationManager) =
        manager.createNotificationChannel(android.app.NotificationChannel(CHANNEL, context.getString(R.string.software_updates_channel), android.app.NotificationManager.IMPORTANCE_DEFAULT)
            .apply { description = context.getString(R.string.new_versions_of_folio) })

    /** The installed versionName without its build metadata: Folio Dev's `0.7.1-beta.1+1425` is `0.7.1-beta.1` (REL-11). */
    fun installedVersion(context: Context): String =
        withoutBuild(runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "0")

    /** A version name without SemVer build metadata (`+1425`), which never counts when versions are compared. */
    internal fun withoutBuild(version: String) = version.substringBefore('+')

    /** The version as Settings shows it, with the build number when the build knows one: "0.7.1-beta.1 (1425)". */
    fun displayVersion(context: Context): String = displayVersion(installedVersion(context), BuildConfig.FOLIO_BUILD)
    internal fun displayVersion(version: String, build: Int) = if (build > 0) "$version ($build)" else version

    /** 1.10.0 is newer than 1.9.2: numeric comparison part by part. */
    /**
     * Semantic versions: numbers part by part, and a pre-release comes before its release
     * (0.7.0-beta.1 < 0.7.0-beta.2 < 0.7.0).
     */
    fun isNewer(candidate: String, installed: String): Boolean {
        fun split(v: String) = withoutBuild(v.removePrefix("v")).split('-', limit = 2).let { it[0].split('.').map { n -> n.toIntOrNull() ?: 0 } to it.getOrNull(1) }
        val (coreA, preA) = split(candidate); val (coreB, preB) = split(installed)
        for (i in 0 until maxOf(coreA.size, coreB.size)) {
            val x = coreA.getOrElse(i) { 0 }; val y = coreB.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        if (preA == null || preB == null) return preA == null && preB != null
        val a = preA.split('.'); val b = preB.split('.')
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrNull(i) ?: return false; val y = b.getOrNull(i) ?: return true
            val nx = x.toIntOrNull(); val ny = y.toIntOrNull()
            val order = if (nx != null && ny != null) nx.compareTo(ny) else x.compareTo(y)
            if (order != 0) return order > 0
        }
        return false
    }

    /**
     * Where to ask for betas, and what to send: the broker's address and the code, or null when there's no broker
     * deployed or no code that carries beta access.
     */
    internal fun betaSource(broker: String, code: String?): Pair<String, String>? {
        val address = broker.trim().trimEnd('/')
        val credential = code?.trim().orEmpty()
        if (address.isEmpty() || credential.isEmpty()) return null
        if (!address.startsWith("https://")) return null  // a code is a credential; it doesn't travel in the clear
        return "$address/beta/releases" to credential
    }

    /** The code to show the broker: the stored supporter code, when it carries beta access. */
    private fun brokerCode(context: Context): String? =
        Supporter.storedText(context)?.takeIf { Supporter.has(context, BetaCodes.SCOPE_BETA) }

    /** Whether this phone can get betas from the broker at all: there is one, and a code it will accept. */
    fun betaSourceReady(context: Context): Boolean = betaSource(BETA_BROKER, brokerCode(context)) != null

    /**
     * The code to send with a download, or null. The broker's download links check the code again ("a ticket passed
     * to somebody else has nothing to present"), so a link from the broker needs it; anything else, GitHub above
     * all, must never see it.
     */
    internal fun downloadCredential(url: String, broker: String, code: String?): String? {
        val address = betaSource(broker, code)?.first?.removeSuffix("/beta/releases") ?: return null
        return code?.trim().takeIf { url.startsWith("$address/") }
    }

    /** The newest release with an APK among [candidates], drafts and rollback builds left out, or null when none has one. */
    internal fun newestOf(candidates: List<JSONObject>): Release? =
        candidates.filter { !it.optBoolean("draft") }.mapNotNull(::releaseOf).filter { !it.rollback }
            .reduceOrNull { a, b -> if (isNewer(b.version, a.version)) b else a }

    /** A rollback build is tagged like v0.6.9-rollback.1: the old version's code under a higher versionCode (REL-34). */
    internal fun isRollbackVersion(version: String) = "-rollback." in version
    internal fun rollbackBase(version: String) = withoutBuild(version.removePrefix("v")).substringBefore("-rollback.")

    /**
     * The older versions this phone can go back to: rollback builds whose version is below the one installed, newest
     * first, one per version (the highest rollback number wins).
     */
    internal fun rollbackOptions(candidates: List<JSONObject>, installed: String): List<Release> {
        val here = rollbackBase(installed)
        return candidates.filter { !it.optBoolean("draft") }.mapNotNull(::releaseOf).filter { it.rollback && isNewer(here, rollbackBase(it.version)) }
            .groupBy { rollbackBase(it.version) }
            .map { (_, builds) -> builds.maxBy { it.version.substringAfter("-rollback.").toIntOrNull() ?: 0 } }
            .sortedWith { a, b -> if (isNewer(rollbackBase(a.version), rollbackBase(b.version))) -1 else 1 }
    }

    /** The versionCode the build gives a version name (see app/build.gradle.kts), or null when the name is not MAJOR.MINOR.PATCH[.HOTFIX]. */
    internal fun versionCodeOf(version: String): Int? {
        val parts = rollbackBase(version).substringBefore('-').split('.').map { it.toIntOrNull() ?: return null }
        if (parts.size !in 3..4) return null
        return (parts[0] * 10000 + parts[1] * 100 + parts[2]) * 10 + parts.getOrElse(3) { 0 }
    }

    /**
     * Whether a check should offer [newest]. It must be newer than what is installed. After a rollback it must also carry
     * a higher versionCode than the rollback build, which sits at the top of its release family (REL-34): a hotfix or the
     * final release of that family would be refused by Android, so Folio waits for the next family instead.
     */
    internal fun offerable(newest: String, installed: String, installedCode: Long): Boolean {
        if (!isNewer(newest, rollbackBase(installed))) return false
        if (!isRollbackVersion(installed)) return true
        return (versionCodeOf(newest) ?: return false) > installedCode
    }

    /** The older versions found by the last look, null until [startRollbackList] has run. */
    val rollbacks = MutableStateFlow<List<Release>?>(null)
    /** True when the last look could not reach the release list, so "none available" is not claimed. */
    val rollbackLookupFailed = MutableStateFlow(false)

    /** Only a normal update may be installed by the idle job: a rollback is installed only when you ask for it. */
    internal fun idleInstallable(release: Release) = !release.rollback

    fun startRollbackList(context: Context) {
        val app = context.applicationContext
        scope.launch {
            rollbackLookupFailed.value = false
            val found = withContext(Dispatchers.IO) {
                runCatching {
                    val a = org.json.JSONArray(get(app, RECENT))
                    rollbackOptions((0 until a.length()).map(a::getJSONObject), installedVersion(app))
                }.getOrNull()
            }
            if (found == null) rollbackLookupFailed.value = true else rollbacks.value = found
        }
    }

    /** Goes back to [release]. The build's versionCode keeps the version you left from being offered until the next family. */
    fun startRollback(context: Context, release: Release) {
        // An update waiting for the idle job must not install in place of, or after, the version you chose.
        SoftwareUpdateJob.cancelInstall(context)
        startInstall(context, release)
    }

    private fun installedCode(context: Context): Long =
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode }.getOrDefault(0L)

    /** A published release with an APK, or null. */
    private fun releaseOf(json: JSONObject): Release? {
        val assets = json.optJSONArray("assets") ?: return null
        fun asset(predicate: (String) -> Boolean) = (0 until assets.length()).map { assets.getJSONObject(it) }
            .firstOrNull { predicate(it.getString("name")) }?.getString("browser_download_url")
        val apk = asset { it.endsWith(".apk") } ?: return null
        val size = (0 until assets.length()).map { assets.getJSONObject(it) }.firstOrNull { it.getString("name").endsWith(".apk") }?.optLong("size") ?: 0L
        return Release(json.getString("tag_name").removePrefix("v"), apk, asset { it == "SHA256SUMS.txt" }, json.optString("html_url"),
            notes = json.optString("body").take(20_000), size = size, prerelease = json.optBoolean("prerelease"),
            rollback = isRollbackVersion(json.getString("tag_name")))
    }

    /** Called when Folio comes to the front and by the daily job: checks at most once a day unless Manual. */
    private suspend fun checkIfDue(context: Context) {
        SoftwareUpdateJob.schedule(context)
        if (!supported(context) || mode(context) == Mode.MANUAL) return
        val prefs = context.getSharedPreferences(PREFS, 0)
        if (System.currentTimeMillis() - prefs.getLong(LAST_CHECK, 0) < DAY_MS) return
        // Stamped here rather than inside check(): opening Settings › Software Update used to spend the day's
        // check on a look, and the download that Automatic owes you never ran.
        prefs.edit().putLong(LAST_CHECK, System.currentTimeMillis()).apply()
        check(context)
        val available = (status.value as? Status.Available)?.release ?: return
        if (mode(context) == Mode.AUTOMATIC) { if (download(context, available)) SoftwareUpdateJob.scheduleInstall(context, tonight = false) }
        else postAvailable(context, available)
    }

    /** Run by the daily job, off the main thread. */
    internal suspend fun backgroundCheck(context: Context) {
        // The supporter reminder rides on the daily job; it reads local state only and never touches the network.
        runCatching { SupporterReminder.check(context) }
        if (busy.compareAndSet(false, true)) try { checkIfDue(context) } finally { busy.set(false) }
    }

    /** Run by the install job when the phone is idle: installs a verified download. */
    internal suspend fun backgroundInstall(context: Context) {
        if (!busy.compareAndSet(false, true)) return
        try {
            val ready = readyApk(context) ?: return
            if (!idleInstallable(ready.first)) return
            installReady(context, ready.first, ready.second, automatic = true)
        } finally { busy.set(false) }
    }

    /** Download now; install when the phone is idle and charging (like iOS "Update Tonight"). */
    fun startUpdateTonight(context: Context, release: Release) = launchExclusive {
        val app = context.applicationContext
        if (download(app, release)) { SoftwareUpdateJob.scheduleInstall(app, tonight = true); status.value = Status.Ready(release, tonight = true) }
    }

    private suspend fun check(context: Context) {
        if (!supported(context)) return
        status.value = Status.Checking
        betaNote.value = null
        status.value = withContext(Dispatchers.IO) {
            runCatching {
                var lookupFailed = false
                var refused = false
                val list = { text: String -> org.json.JSONArray(text).let { a -> (0 until a.length()).map(a::getJSONObject) } }
                // On the beta channel, betas and the public releases together: a supporter shouldn't be stranded on
                // an old beta when a newer stable release goes out, and shouldn't miss a beta either. Betas come
                // through the broker, since the beta repository is private; until it's deployed there are none to
                // read, and the public releases carry on alone.
                val candidates = if (betaChannel(context)) {
                    val brokered = betaSource(BETA_BROKER, brokerCode(context))
                    val betas = brokered?.let {
                        runCatching { list(get(context, it.first, it.second)) }.getOrElse { e -> if (e is BrokerRefused) refused = true; null }
                    }
                    lookupFailed = brokered != null && betas == null
                    val public = runCatching { list(get(context, RECENT)) }.getOrNull()
                    // Either may fail on its own; both failing is a failed check.
                    if (betas == null && public == null) error(context.getString(R.string.no_release_has_an_apk))
                    betas.orEmpty() + public.orEmpty()
                } else {
                    listOf(JSONObject(get(context, LATEST)))
                }
                val newest = newestOf(candidates) ?: error(context.getString(R.string.no_release_has_an_apk))
                betaNote.value = betaNoteFor(codeStanding(context),
                    Supporter.betaOn(context), betaChannel(context), lookupFailed, refused)
                if (!offerable(newest.version, installedVersion(context), installedCode(context))) Status.UpToDate
                else readyApk(context)?.takeIf { it.first.version == newest.version }?.let { Status.Ready(newest, tonight = false) }
                    ?: Status.Available(newest)
            }.getOrElse { Status.Failed(context.getString(R.string.couldn_t_check_for_updates_check_your_co)) }
        }
    }

    /** Downloads, verifies and installs [release] now. Android shows its own confirmation when it needs one. */
    private suspend fun downloadAndInstall(context: Context, release: Release) {
        if (!download(context, release)) return
        readyApk(context)?.let { installReady(context, it.first, it.second) }
    }

    private fun updatesDir(context: Context) = File(context.filesDir, "updates")

    /** Downloads and verifies [release] into the updates folder. False (with Failed status) if anything's wrong. */
    private suspend fun download(context: Context, release: Release): Boolean {
        readyApk(context)?.takeIf { it.first.version == release.version }?.let { status.value = Status.Ready(release, tonight = false); return true }
        status.value = Status.Downloading(release)
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val dir = updatesDir(context).apply { deleteRecursively(); mkdirs() }
                val apk = File(dir, "Folio-${release.version}.apk.part")
                val code = brokerCode(context)
                download(context, release.apkUrl, apk, release.size, downloadCredential(release.apkUrl, BETA_BROKER, code)) {
                    status.value = Status.Downloading(release, it)
                }
                release.sumsUrl?.let { url ->
                    val expected = fetch(context, url, downloadCredential(url, BETA_BROKER, code)).lines().firstOrNull { it.trim().endsWith(".apk") }?.substringBefore(' ')?.trim()
                    require(expected != null && expected.equals(sha256(apk), ignoreCase = true)) { context.getString(R.string.the_download_didn_t_match_its_checksum) }
                }
                require(sameSigner(context, apk)) { context.getString(R.string.the_update_isn_t_signed_with_folio_s_key) }
                require(!release.rollback || higherVersionCode(context, apk)) { context.getString(R.string.rollback_not_higher) }
                check(apk.renameTo(File(dir, "Folio-${release.version}.apk"))) { context.getString(R.string.the_update_couldn_t_be_downloaded) }
                File(dir, "release.json").writeText(JSONObject().put("version", release.version).put("notes", release.notes.take(4000))
                    .put("notesUrl", release.notesUrl).put("rollback", release.rollback).toString())
            }
        }
        return result.fold({ status.value = Status.Ready(release, tonight = false); true },
            { updatesDir(context).deleteRecursively(); status.value = Status.Failed(it.message ?: context.getString(R.string.the_update_couldn_t_be_downloaded)); false })
    }

    /** A verified download that's newer than what's installed, with its release info. */
    private fun readyApk(context: Context): Pair<Release, File>? = runCatching {
        val dir = updatesDir(context)
        val info = JSONObject(File(dir, "release.json").readText())
        val version = info.getString("version")
        val apk = File(dir, "Folio-$version.apk").takeIf { it.exists() } ?: return null
        val rollback = info.optBoolean("rollback")
        if (!rollback && !isNewer(version, installedVersion(context))) { dir.deleteRecursively(); return null }
        Release(version, "", null, info.optString("notesUrl"), info.optString("notes"), rollback = rollback) to apk
    }.getOrNull()

    fun installReadyNow(context: Context) = launchExclusive {
        val app = context.applicationContext
        readyApk(app)?.let { installReady(app, it.first, it.second) }
    }

    /** The update handed to Android's installer, so a cancelled prompt can put it back to Ready. */
    @Volatile private var handedOver: Release? = null

    /**
     * Installs a verified download. Every install leaves the cleanup signal for after the restart, but only an [automatic]
     * one (the idle job) leaves the "updated automatically" note: one you tapped yourself is not worth a notification.
     */
    private suspend fun installReady(context: Context, release: Release, apk: File, automatic: Boolean = false) {
        val result = withContext(Dispatchers.IO) {
            runCatching {
                require(sameSigner(context, apk)) { context.getString(R.string.the_update_isn_t_signed_with_folio_s_key) }
                context.getSharedPreferences(PREFS, 0).edit().putString(AUTO_UPDATED_FROM, installedVersion(context)).putBoolean(NOTIFY_UPDATED, automatic).apply()
                handedOver = release
                install(context, apk)
            }
        }
        status.value = result.fold({ Status.Installing }, { Status.Failed(it.message ?: context.getString(R.string.the_update_couldn_t_be_installed)) })
        SoftwareUpdateJob.cancelInstall(context)
    }

    /** The person tapped Cancel on Android's install prompt: back to a ready update, if one is still on the phone. */
    internal fun cancelled(context: Context) {
        context.getSharedPreferences(PREFS, 0).edit().remove(AUTO_UPDATED_FROM).remove(NOTIFY_UPDATED).apply()
        // After process death the handed-over release is gone from memory, but the verified download is still on disk.
        val release = handedOver ?: readyApk(context)?.first
        status.value = if (release != null && readyApk(context) != null) Status.Ready(release, tonight = false) else Status.Idle
    }

    /** The newest beta newer than this one, and what it brings: shown to someone with no supporter code, so they can see what a coffee gets them. */
    data class BetaTeaser(val version: String, val highlights: List<String>, val more: Int)

    /**
     * Read from public places only, the tags and the notes in the open repository, so it needs no code and sends none.
     * Null when no beta is newer than this phone's version, or when either place can't be reached.
     */
    suspend fun betaTeaser(context: Context): BetaTeaser? = withContext(Dispatchers.IO) {
        runCatching {
            val tags = org.json.JSONArray(get(context, "https://api.github.com/repos/McCal-Codes/folio/tags?per_page=30"))
            val newest = (0 until tags.length()).map { tags.getJSONObject(it).getString("name").removePrefix("v") }
                .filter { "-beta." in it }.reduceOrNull { a, b -> if (isNewer(b, a)) b else a }
            if (newest == null || !isNewer(newest, installedVersion(context))) return@runCatching null
            val (shown, more) = betaHighlights(get(context, "https://raw.githubusercontent.com/McCal-Codes/folio/main/docs/releases/$newest.md"))
            if (shown.isEmpty()) null else BetaTeaser(newest, shown, more)
        }.getOrNull()
    }

    private fun get(context: Context, url: String, code: String? = null): String {
        val c = FolioConnections.open(context, URL(url))
        c.setRequestProperty("Accept", "application/vnd.github+json")
        c.setRequestProperty("User-Agent", "Folio") // english-only
        // The supporter code is the only credential the broker wants, and it goes in a header rather than the address.
        // A redirect is never followed with it; the broker's release list doesn't redirect.
        if (code != null) { c.setRequestProperty("Authorization", "Bearer $code"); c.instanceFollowRedirects = false } // english-only
        c.connectTimeout = 10_000; c.readTimeout = 15_000
        val status = FolioConnections.responseCode(c)
        // The broker answering "no" to a code is a different thing from not answering, and the person is told which.
        if (code != null && status in 400..499) { c.disconnect(); throw BrokerRefused(status) }
        return c.inputStream.bufferedReader().use { it.readText() }.also { c.disconnect() }
    }

    /** The beta server understood the request and refused the supporter code (its [status] is a 4xx). */
    private class BrokerRefused(val status: Int) : java.io.IOException("the beta server refused the code ($status)")

    /**
     * Opens [url] for reading. With a [code], it goes to the broker alone: the broker answers with a redirect to
     * GitHub's own short-lived address, which is followed here by hand, without the code, rather than trusting the
     * connection to leave the header behind.
     */
    private fun open(context: Context, url: String, code: String?, readTimeout: Int): HttpURLConnection {
        fun connect(address: String) = FolioConnections.open(context, URL(address)).apply {
            setRequestProperty("User-Agent", "Folio")  // HTTP headers, never shown // english-only
            connectTimeout = 10_000; this.readTimeout = readTimeout
        }
        // Waits for the answer within the connection's limits, closing it if none comes.
        fun answered(c: HttpURLConnection) = c.also { runCatching { FolioConnections.responseCode(it) }.onFailure { e -> it.disconnect(); throw e } }
        if (code == null) return answered(connect(url).apply { instanceFollowRedirects = true })
        val first = connect(url).apply { instanceFollowRedirects = false; setRequestProperty("Authorization", "Bearer $code") }  // HTTP headers, never shown // english-only
        if (answered(first).responseCode !in 300..399) return first
        val location = first.getHeaderField("Location")  // HTTP headers, never shown // english-only
        first.disconnect()
        // No message: the page then says the update couldn't be downloaded, in the reader's language.
        if (location == null || !location.startsWith("https://")) throw java.io.IOException()
        return answered(connect(location).apply { instanceFollowRedirects = true })
    }

    /** A small file, such as the checksums, read whole. */
    private fun fetch(context: Context, url: String, code: String?): String {
        val c = open(context, url, code, 15_000)
        try { return c.inputStream.bufferedReader().use { it.readText() } } finally { c.disconnect() }
    }

    private fun download(context: Context, url: String, target: File, expectedSize: Long, code: String?, onProgress: (Float?) -> Unit) {
        val c = open(context, url, code, 60_000)
        try {
            val total = c.contentLengthLong.takeIf { it > 0 } ?: expectedSize
            var done = 0L; var reported = -1
            c.inputStream.use { input -> target.outputStream().use { out ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buffer); if (n < 0) break
                    out.write(buffer, 0, n); done += n
                    val percent = if (total > 0) (done * 100 / total).toInt() else -1
                    if (percent != reported) { reported = percent; onProgress(if (total > 0) done.toFloat() / total else null) }
                }
            } }
        } finally { c.disconnect() }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input -> val buf = ByteArray(64 * 1024); while (true) { val n = input.read(buf); if (n < 0) break; digest.update(buf, 0, n) } }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    @Suppress("DEPRECATION")
    /** Android only installs over a copy with a lower versionCode, so a rollback build must carry a higher one. */
    private fun higherVersionCode(context: Context, apk: File): Boolean = runCatching {
        val pm = context.packageManager
        val theirs = pm.getPackageArchiveInfo(apk.path, 0)?.longVersionCode ?: return false
        theirs > pm.getPackageInfo(context.packageName, 0).longVersionCode
    }.getOrDefault(false)

    private fun sameSigner(context: Context, apk: File): Boolean {
        val pm = context.packageManager
        val archive = pm.getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNING_CERTIFICATES) ?: return false
        if (archive.packageName != context.packageName) return false
        val installed = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        val a = archive.signingInfo?.apkContentsSigners?.map { it.toCharsString() }?.toSet().orEmpty()
        val b = installed.signingInfo?.apkContentsSigners?.map { it.toCharsString() }?.toSet().orEmpty()
        return a.isNotEmpty() && a == b
    }

    private fun install(context: Context, apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            // Once Folio installed itself, Android 12+ can update it without asking again.
            setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val sessionId = installer.createSession(params)
        try {
            installer.openSession(sessionId).use { session ->
                apk.inputStream().use { input -> session.openWrite("folio.apk", 0, apk.length()).use { out -> input.copyTo(out); session.fsync(out) } }
                val intent = Intent(context, SoftwareUpdateReceiver::class.java)
                // Mutable so the installer can add its status extras; the intent is explicit to Folio's own receiver.
                val pending = PendingIntent.getBroadcast(context, sessionId, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
                session.commit(pending.intentSender)
            }
        } catch (error: Exception) {
            runCatching { installer.abandonSession(sessionId) }
            throw error
        }
    }
}

/** Android's installer reports back here; when it needs the user's OK, its confirmation screen is shown. */
class SoftwareUpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val reason = verificationReason(intent)
        when (installOutcome(intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE), reason)) {
            InstallOutcome.NEEDS_CONFIRM -> {
                @Suppress("DEPRECATION") val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                // Android may block starting a screen while Folio isn't in front, so then ask with a notification.
                if (FolioForeground.visible.value) runCatching { context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                else if (!SoftwareUpdate.postConfirm(context, confirm))
                    SoftwareUpdate.status.value = SoftwareUpdate.Status.Failed(context.getString(R.string.the_update_is_downloaded_open_software_u))
            }
            InstallOutcome.SUCCESS -> Unit
            // Cancel on Android's prompt: the download is still good, so offer it again rather than showing a failure.
            InstallOutcome.CANCELLED -> SoftwareUpdate.cancelled(context)
            // Not a Cancel: offering the same download again would be stopped the same way.
            InstallOutcome.UNVERIFIED -> SoftwareUpdate.status.value =
                SoftwareUpdate.Status.Failed(context.getString(verificationMessage(reason ?: VERIFICATION_REASON_UNKNOWN)))
            InstallOutcome.FAILED -> SoftwareUpdate.status.value = SoftwareUpdate.Status.Failed(
                intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)?.let { context.getString(R.string.the_update_wasn_t_installed_1_s, it) } ?: context.getString(R.string.the_update_wasn_t_installed))
        }
    }
}

/**
 * Background work for Software Update, through JobScheduler so Android picks a good moment: a daily check when there's
 * a network, and installing a downloaded update when the phone is idle (and charging, for Update Tonight).
 */
class SoftwareUpdateJob : android.app.job.JobService() {
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)

    override fun onStartJob(params: android.app.job.JobParameters): Boolean {
        scope.launch {
            try {
                if (params.jobId == INSTALL) SoftwareUpdate.backgroundInstall(applicationContext) else SoftwareUpdate.backgroundCheck(applicationContext)
            } finally { jobFinished(params, false) }
        }
        return true
    }

    /**
      * Android wants the job back. Whatever it started has to stop with it: an abandoned download went on holding
      * [SoftwareUpdate.busy], so the rescheduled job found it taken, did nothing, and reported success — and the
      * daily check was over for the life of the process.
      */
    override fun onStopJob(params: android.app.job.JobParameters): Boolean {
        scope.coroutineContext.cancelChildren()
        return true
    }

    companion object {
        private const val CHECK = 4102
        private const val INSTALL = 4103

        private fun scheduler(context: Context) = context.getSystemService(android.app.job.JobScheduler::class.java)
        private fun component(context: Context) = android.content.ComponentName(context, SoftwareUpdateJob::class.java)

        /** The daily check, unless updates are Manual or this build doesn't use them. */
        fun schedule(context: Context) {
            val jobs = scheduler(context) ?: return
            if (!SoftwareUpdate.supported(context) || SoftwareUpdate.mode(context) == SoftwareUpdate.Mode.MANUAL) {
                jobs.cancel(CHECK); jobs.cancel(INSTALL); return
            }
            if (jobs.getPendingJob(CHECK) != null) return
            runCatching { jobs.schedule(android.app.job.JobInfo.Builder(CHECK, component(context))
                .setRequiredNetworkType(android.app.job.JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(24L * 60 * 60 * 1000, 6L * 60 * 60 * 1000).build()) }
        }

        /** Installs the downloaded update once the phone is idle (and charging, when [tonight]). */
        fun scheduleInstall(context: Context, tonight: Boolean) {
            runCatching { scheduler(context)?.schedule(android.app.job.JobInfo.Builder(INSTALL, component(context))
                .setRequiresDeviceIdle(true).setRequiresCharging(tonight).build()) }
        }

        fun cancelInstall(context: Context) { scheduler(context)?.cancel(INSTALL) }
    }
}

/**
 * The feature lines of a beta's notes: the bullets under its "What's new" heading, with the Markdown taken out and
 * each cut to a line's length, [limit] of them plus how many more there were.
 */
internal fun betaHighlights(markdown: String, limit: Int = 5): Pair<List<String>, Int> {
    val lines = markdown.lines()
    val start = lines.indexOfFirst { it.startsWith("## ") && it.contains("new", ignoreCase = true) }
    if (start < 0) return emptyList<String>() to 0
    val bullets = lines.drop(start + 1).takeWhile { !it.startsWith("## ") }.filter { it.startsWith("- ") }
        .map { it.removePrefix("- ").replace("**", "").replace("`", "").trim() }
        .map { if (it.length > 150) it.take(147).trimEnd() + "..." else it }
    return bullets.take(limit) to maxOf(0, bullets.size - limit)
}
