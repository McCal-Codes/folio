package com.mccal.folio

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import androidx.compose.ui.graphics.asImageBitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Pictures of Folio's settled Home, one per screen size and rotation, for Fold Live's fold animation.
 *
 * Right after a fold Android is still fading the launcher in, so Fold Live could not capture the incoming Home and that half
 * of its animation stayed black. Folio keeps a picture of its own Home taken while that screen was last in use; Fold Live reads
 * it through [HomeSnapshotProvider] (which lets in only the apps in [FoldLiveAccess]). Taken only while Fold Live is chosen, its
 * animation is on and only when Folio draws its own background (with Android's wallpaper behind, the picture would be
 * see-through and is not kept). Nothing leaves the phone; the pictures live in Folio's cache and are cleared when not wanted.
 */
object FolioHomeSnapshots {
    private const val MAX_SIDE = 1440
    private const val DIR = "foldlive-home"
    private val NAME = Regex("""\d{2,5}x\d{2,5}_r[0-3]""")

    private fun dir(context: Context) = File(context.cacheDir, DIR)
    private fun name(width: Int, height: Int, rotation: Int) = "${width}x${height}_r$rotation"

    /** The stored picture for a key like `1248x1972_r0`, or null. */
    fun file(context: Context, key: String): File? =
        if (!NAME.matches(key)) null else File(dir(context), "$key.jpg").takeIf { it.isFile }

    fun clear(context: Context) {
        dir(context).listFiles()?.forEach { it.delete() }
        wallpaperDir(context).listFiles()?.forEach { it.delete() }
    }

    private const val WALLPAPER_DIR = "foldlive-wallpaper"
    private const val WALLPAPER_MAX_SIDE = 2600
    private val wallpaperLock = Any()
    private fun wallpaperDir(context: Context) = File(context.cacheDir, WALLPAPER_DIR)

    /**
     * What is behind Home right now: changes when the person picks another picture or changes its colors. Null when Folio
     * draws no picture (Android's wallpaper is behind Home, or no background was chosen), so Fold Live has nothing to use.
     */
    fun wallpaperIdentity(context: Context): String? =
        if (usesSystemWallpaper(context)) null else launcherBackgroundIdentity(context)

    /**
     * Folio's own background with no icons on it, drawn for a screen of the size in [key] (like `1248x1972_r0`) exactly as
     * Home crops it, or null when Folio draws none. Made when asked and kept until the background changes, so there is
     * nothing to refresh and nothing stale. Called off the main thread (a provider call).
     */
    fun wallpaperFile(context: Context, key: String): File? = synchronized(wallpaperLock) {
        if (!NAME.matches(key)) return null
        val identity = wallpaperIdentity(context) ?: return null
        val (width, height) = key.substringBefore('_').split('x').map { it.toInt() }
        if (width < 2 || height < 2 || max(width, height) > 8000) return null
        val folder = wallpaperDir(context).apply { mkdirs() }
        val file = File(folder, "${key}_${Integer.toHexString(identity.hashCode())}.jpg")
        if (file.isFile) return file
        // A picture of this screen made for an older background is no longer wanted.
        folder.listFiles()?.forEach { if (it.name.startsWith("${key}_")) it.delete() }
        val photo = loadLauncherBackground(context) ?: return null
        val scale = (WALLPAPER_MAX_SIDE.toFloat() / max(width, height)).coerceAtMost(1f)
        val w = (width * scale).roundToInt().coerceAtLeast(1)
        val h = (height * scale).roundToInt().coerceAtLeast(1)
        val drawn = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        return try {
            androidx.compose.ui.graphics.drawscope.CanvasDrawScope().draw(
                androidx.compose.ui.unit.Density(context.resources.displayMetrics.density), androidx.compose.ui.unit.LayoutDirection.Ltr,
                androidx.compose.ui.graphics.Canvas(AndroidCanvas(drawn)), androidx.compose.ui.geometry.Size(w.toFloat(), h.toFloat())
            ) { drawLauncherBackground(photo.asImageBitmap(), false) }
            val temp = File(folder, "$key.tmp")
            temp.outputStream().use { drawn.compress(Bitmap.CompressFormat.JPEG, 92, it) }
            if (temp.renameTo(file)) file else null
        } catch (e: Exception) { null } finally { drawn.recycle() }
    }

    /** Copies the window as it is on screen now (main thread call; the copy and the file write run off it). */
    suspend fun capture(activity: Activity): Boolean {
        val window = activity.window ?: return false
        val view = window.decorView
        val width = view.width; val height = view.height
        if (width <= 0 || height <= 0) return false
        // Only a full-screen Home: a split or pop-up window is not what the fold shows.
        val bounds = activity.windowManager.currentWindowMetrics.bounds
        if (bounds.width() != width || bounds.height() != height) return false
        val rotation = activity.display?.rotation ?: return false
        val full = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val copied = suspendCancellableCoroutine { cont ->
            PixelCopy.request(window, full, { result -> if (cont.isActive) cont.resume(result == PixelCopy.SUCCESS) }, Handler(Looper.getMainLooper()))
        }
        if (!copied) { full.recycle(); return false }
        return withContext(Dispatchers.IO) {
            try {
                val scale = (MAX_SIDE.toFloat() / max(width, height)).coerceAtMost(1f)
                val small = if (scale < 1f) Bitmap.createScaledBitmap(full, (width * scale).roundToInt().coerceAtLeast(1),
                    (height * scale).roundToInt().coerceAtLeast(1), true) else full
                val folder = dir(activity).apply { mkdirs() }
                val key = name(width, height, rotation)
                val temp = File(folder, "$key.tmp")
                temp.outputStream().use { small.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                if (small !== full) small.recycle()
                temp.renameTo(File(folder, "$key.jpg"))
            } catch (e: Exception) { false } finally { full.recycle() }
        }
    }
}
