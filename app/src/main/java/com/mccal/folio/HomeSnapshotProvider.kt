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
 * Guarded in the manifest by the signature permission com.mccal.folio.permission.HOME_SNAPSHOT, so only an app signed with
 * Folio's own key can open it. Files opened read-only; no writes.
 */
class HomeSnapshotProvider : ContentProvider() {
    override fun onCreate() = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw SecurityException("Read only")
        val segments = uri.pathSegments
        if (segments.size != 2) throw FileNotFoundException("Unknown picture")
        val context = context ?: throw FileNotFoundException("Unavailable")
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
        if (segments.size == 1 && segments[0] == "corner") {
            val context = context ?: return null
            val state = runCatching {
                org.json.JSONObject(context.getSharedPreferences(SettingKeys.PREFS, 0).getString(SettingKeys.STATE, "{}") ?: "{}")
            }.getOrDefault(org.json.JSONObject())
            val on = state.optBoolean("roundedCorners", false)
            val dp = state.optDouble("cornerRadius", 40.0).toFloat().takeIf { it.isFinite() } ?: 40f
            return MatrixCursor(arrayOf("enabled", "radius_dp")).apply { addRow(arrayOf<Any>(if (on) 1 else 0, dp)) }
        }
        if (segments.size != 2 || segments[0] != "wallpaper" || segments[1] != "identity") return null
        val context = context ?: return null
        return MatrixCursor(arrayOf("identity")).apply { addRow(arrayOf(FolioHomeSnapshots.wallpaperIdentity(context).orEmpty())) }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException()
}
