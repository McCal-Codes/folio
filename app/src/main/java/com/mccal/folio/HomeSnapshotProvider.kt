package com.mccal.folio

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.FileNotFoundException

/**
 * Read-only access to Folio's pictures for Fold Live, all under content://<package>.homesnapshot/:
 * - `home/<width>x<height>_r<rotation>`: the settled Home with its icons ([FolioHomeSnapshots.file]);
 * - `wallpaper/<width>x<height>_r<rotation>`: Folio's own background with no icons, cropped for that screen the way Home
 *   crops it ([FolioHomeSnapshots.wallpaperFile]); not found when Folio draws no background of its own;
 * - a query on `wallpaper/identity`: one row, column `identity`, which changes whenever the background does (and is empty
 *   when there is none), so Fold Live knows when to ask for the picture again.
 * - a query on `corner`: one row, columns `enabled` (1 when Home's rounded screen corners are on) and `radius_dp`, so Fold Live
 *   rounds its animated windows the same way.
 * - a query on `standby`: one row, column `standby2` (1 while the StandBy 2 tweak is installed, open and switched on), so Fold Live
 *   keeps its animation from running on and on while StandBy 2 holds the screen.
 * Exported with no permission: every request checks the calling app itself ([FoldLiveAccess], package name and signing
 * certificate), and is refused unless Fold Live is the chosen fold animation. Files opened read-only; no writes.
 */
class HomeSnapshotProvider : ContentProvider() {
    override fun onCreate() = true

    /** Throws unless Fold Live is chosen and the app behind this call is on the list. */
    private fun checkCaller(context: android.content.Context) {
        val uid = android.os.Binder.getCallingUid()
        if (uid == android.os.Process.myUid()) return
        val state = savedState(context)
        val installed = state.optJSONArray("installedTweaks")
        val duetInstalled = installed != null && (0 until installed.length()).any { installed.optString(it) == DUET_ID }
        val shared = FoldLiveAccess.shares(FoldEnginePrefs.liveChosen(context), duetInstalled && state.optBoolean("foldEffect", true))
        if (!shared || !FoldLiveAccess.callerAllowed(context, uid)) throw SecurityException("Not shared with this app")
    }

    private fun savedState(context: android.content.Context): org.json.JSONObject = runCatching {
        org.json.JSONObject(context.getSharedPreferences(SettingKeys.PREFS, 0).getString(SettingKeys.STATE, "{}") ?: "{}")
    }.getOrDefault(org.json.JSONObject())

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw SecurityException("Read only")
        val segments = uri.pathSegments
        if (segments.size != 2) throw FileNotFoundException("Unknown picture")
        val context = context ?: throw FileNotFoundException("Unavailable")
        checkCaller(context)
        val file = when (segments[0]) {
            "home" -> FolioHomeSnapshots.file(context, segments[1])
            "wallpaper" -> FolioHomeSnapshots.wallpaperFile(context, segments[1])
            else -> throw FileNotFoundException("Unknown picture")
        } ?: throw FileNotFoundException("No picture for ${segments[0]}/${segments[1]}")
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri) = "image/jpeg"

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? {
        val segments = uri.pathSegments
        val context = context ?: return null
        checkCaller(context)
        if (segments.size == 1 && segments[0] == "corner") {
            val state = savedState(context)
            val on = state.optBoolean("roundedCorners", false)
            val dp = state.optDouble("cornerRadius", 40.0).toFloat().takeIf { it.isFinite() } ?: 40f
            return MatrixCursor(arrayOf("enabled", "radius_dp")).apply { addRow(arrayOf<Any>(if (on) 1 else 0, dp)) }
        }
        if (segments.size == 1 && segments[0] == "standby") {
            val state = savedState(context)
            val installed = state.optJSONArray("installedTweaks")
            val on = installed != null && (0 until installed.length()).any { installed.optString(it) == STANDBY2_ID } &&
                state.optBoolean("standBy2", false) && FeatureGate.STANDBY_2.isOpen(context)
            return MatrixCursor(arrayOf("standby2")).apply { addRow(arrayOf<Any>(if (on) 1 else 0)) }
        }
        if (segments.size != 2 || segments[0] != "wallpaper" || segments[1] != "identity") return null
        return MatrixCursor(arrayOf("identity")).apply { addRow(arrayOf(FolioHomeSnapshots.wallpaperIdentity(context).orEmpty())) }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException()
}
