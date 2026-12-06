package com.mccal.folio

import androidx.core.content.edit
import kotlinx.coroutines.flow.conflate

import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import android.content.SharedPreferences
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection

/**
 * Folio's own background: the picture chosen in Settings, or a plain surface when there is none.
 *
 * Pass [scrim] to darken the top and bottom for the text above (Settings > Wallpaper > Darken behind text): it is
 * drawn into the same cached layer as the background, so it costs nothing per frame.
 *
 * **There is no drift here any more.** Folio used to slide its own background a little as pages moved, which was
 * free while the background was a scene drawn in code: it could be drawn at any width. A picture cannot, so the
 * extra width had to come out of the picture's own pixels, and on the Fold8's inner screen that scaled the print
 * Folio ships up by 1.60x and showed less than a third of it. Android's own wallpaper still drifts, because the
 * system moves that one and can size it accordingly. See [SystemWallpaperParallax].
 */
@Composable
internal fun DuneWallpaper(modifier: Modifier = Modifier, scrim: HomeScrim = HomeScrim.None) {
    val palette = LocalDuoPalette.current
    val context = LocalContext.current.applicationContext
    val revision = LauncherBackgroundCache.revision.intValue
    val initial = remember(revision) { LauncherBackgroundCache.bitmap?.takeUnless { it.isRecycled } }
    val photo = produceState(initialValue = initial, key1 = context, key2 = revision) {
        value = withContext(Dispatchers.IO) { loadLauncherBackground(context) }
    }.value
    // A new picture arriving after this one was first drawn fades in over the old one (iOS does the same when the wallpaper is set).
    // The first picture of a cold start, found while the screen is already up, just appears: nothing was there to fade from.
    val reduceMotion = LocalReduceMotion.current
    val firstRevision = remember { revision }
    var settled by remember { mutableStateOf(photo) }
    // A picture still fading in when the next one arrives stays under it at the strength it had reached, so a second change continues
    // from what is on screen instead of dropping back to the last settled picture. Plain fields: the fade's own value redraws the layer.
    val layers = remember { BackgroundLayers<android.graphics.Bitmap>() }
    // Made anew for each picture, so the first frame of a change already has the new one at zero and never flashes it at full.
    val fade = remember(photo) {
        val fades = backgroundFades(revision != firstRevision, reduceMotion, settled !== photo)
        layers.change(photo, fades)
        Animatable(if (fades) 0f else 1f).also { layers.fade = it }
    }
    LaunchedEffect(fade) {
        if (fade.value < 1f) fade.animateTo(1f, FolioMotion.spring(FolioMotion.Glide))
        settled = photo
        layers.under.clear()
    }
    // Drawn once into its own layer and reused: the background never redraws itself, but during a swipe everything
    // above it does, so it was redrawn every frame (a gradient, three dunes and 29 strokes, full screen) and the GPU
    // missed frames. A cached layer is one texture copy a frame instead.
    Canvas(Modifier.fillMaxSize().then(modifier)
        .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
        // After the layer, so the scrim is rasterised into it with the background rather than composited over it every
        // frame. A vertical gradient is the same at every x, so the drift sliding it sideways cannot show.
        .homeScrim(scrim)) {
        // Read here, in the draw phase, so the fade redraws this layer and nothing else (DYN-16).
        val progress = fade.value.coerceIn(0f, 1f)
        if (progress < 1f) {
            drawLauncherBackground(settled?.takeUnless { it.isRecycled }?.asImageBitmap(), palette.dark)
            layers.under.forEach { (bitmap, strength) -> if (!bitmap.isRecycled) drawLauncherBackground(bitmap.asImageBitmap(), palette.dark, alpha = strength) }
        }
        drawLauncherBackground(photo?.asImageBitmap(), palette.dark, alpha = progress)
    }
}

/** A new background fades in over the old one only when it arrives after the screen was up, motion is on, and it really is a different picture. */
internal fun backgroundFades(arrivedLate: Boolean, reduceMotion: Boolean, changed: Boolean) = arrivedLate && !reduceMotion && changed

/**
 * The pictures a change leaves under the new one: each earlier picture that was still fading in, with how visible it had got, lowest first.
 * Drawn in order they are exactly what was on screen when the change came, so the next fade starts from it (DYN-9, nothing jumps).
 */
internal class BackgroundLayers<T : Any> {
    val under = mutableListOf<Pair<T, Float>>()
    private var top: T? = null
    var fade: Animatable<Float, androidx.compose.animation.core.AnimationVector1D>? = null

    /** [next] is arriving; [fades] says whether it fades in (otherwise it simply replaces everything). */
    fun change(next: T?, fades: Boolean) {
        val shown = top
        val reached = fade?.value ?: 1f
        if (!fades) under.clear() else if (shown != null && reached < 1f) under += shown to reached
        top = next
    }
}

/** The flat surface Home draws with no picture chosen, in dark and in light appearance. Automatic ink reads these (see [flatBackgroundTone]). */
internal val FLAT_BACKGROUND_DARK = Color(0xFF0B0B0C)
internal val FLAT_BACKGROUND_LIGHT = Color(0xFFE9E9EC)

internal fun DrawScope.drawLauncherBackground(photo: ImageBitmap?, dark: Boolean = false, alpha: Float = 1f) {
    if (photo == null || photo.width <= 0 || photo.height <= 0) {
        // No picture chosen. A flat surface rather than a scene: DES-2a says Folio does not draw backgrounds, and
        // this is the absence of one. It still has to be opaque, because Home's window is see-through and a window
        // with nothing behind it keeps showing the frame before (#12, #35).
        drawRect(if (dark) FLAT_BACKGROUND_DARK else FLAT_BACKGROUND_LIGHT, alpha = alpha)
        return
    }
    val destinationWidth = size.width.toInt().coerceAtLeast(1)
    val destinationHeight = size.height.toInt().coerceAtLeast(1)
    val sourceAspect = photo.width.toFloat() / photo.height
    val destinationAspect = destinationWidth.toFloat() / destinationHeight
    val sourceWidth: Int
    val sourceHeight: Int
    if (sourceAspect > destinationAspect) {
        sourceHeight = photo.height
        sourceWidth = (sourceHeight * destinationAspect).toInt().coerceIn(1, photo.width)
    } else {
        sourceWidth = photo.width
        sourceHeight = (sourceWidth / destinationAspect).toInt().coerceIn(1, photo.height)
    }
    drawImage(
        image = photo,
        srcOffset = IntOffset((photo.width - sourceWidth) / 2, (photo.height - sourceHeight) / 2),
        srcSize = IntSize(sourceWidth, sourceHeight),
        dstSize = IntSize(destinationWidth, destinationHeight),
        alpha = alpha,
    )
}

/** Folio's chosen background as the phone's wallpaper. Rendered on surface changes: no animation loop. */
class DuneWallpaperService : WallpaperService() {
    override fun onCreateEngine(): Engine = DuneEngine()

    inner class DuneEngine : Engine(), SharedPreferences.OnSharedPreferenceChangeListener {
        private val painter = CanvasDrawScope()
        private val appearance = AppearanceStore(this@DuneWallpaperService)
        private val appearancePrefs = getSharedPreferences("appearance", MODE_PRIVATE)
        private val backgroundPrefs = launcherBackgroundPreferences(this@DuneWallpaperService)
        private val loader = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        private var photo: ImageBitmap? = cachedLauncherBackground(this@DuneWallpaperService)?.asImageBitmap()
        /** Which picture [photo] is, so a change of picture with no preference changing (a fold, with a separate cover photo) is noticed. */
        private var photoIdentity: String? = launcherBackgroundIdentity(this@DuneWallpaperService)
        // The cache tells its listeners from whichever thread published, so this hops to the engine's own.
        private val backgroundChanged: () -> Unit = { loader.launch { photoMayHaveChanged() } }
        private var photoLoad = 0
        private var photoLoading = false
        private var photoFailed = false
        private var visible = false
        private var timeReceiverRegistered = false
        private val timeReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (visible) { appearance.reloadFromPreferences(systemDark()); render(surfaceHolder) }
            }
        }
        private fun registerTimeReceiver() {
            if (timeReceiverRegistered) return
            ContextCompat.registerReceiver(this@DuneWallpaperService, timeReceiver, IntentFilter().apply {
                addAction(Intent.ACTION_TIME_TICK)
                addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
                addAction(Intent.ACTION_DATE_CHANGED)
                addAction(Intent.ACTION_CONFIGURATION_CHANGED)
            }, ContextCompat.RECEIVER_NOT_EXPORTED)
            timeReceiverRegistered = true
        }
        private fun unregisterTimeReceiver() {
            if (!timeReceiverRegistered) return
            unregisterReceiver(timeReceiver)
            timeReceiverRegistered = false
        }
        override fun onSurfaceCreated(holder: SurfaceHolder) { super.onSurfaceCreated(holder); appearance.reloadFromPreferences(systemDark()); render(holder) }
        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height); appearance.reloadFromPreferences(systemDark()); render(holder)
        }
        /** Drops the picture in hand when another one became current. The frame on screen stays until the new one is loaded and drawn. */
        private fun photoMayHaveChanged() {
            val identity = launcherBackgroundIdentity(this@DuneWallpaperService)
            if (identity == photoIdentity) return
            photoIdentity = identity
            photoLoad++
            photoLoading = false
            photoFailed = false
            photo = cachedLauncherBackground(this@DuneWallpaperService)?.asImageBitmap()
            if (visible) render(surfaceHolder)
        }
        override fun onVisibilityChanged(visible: Boolean) {
            this.visible = visible
            if (visible) {
                photoLoad++
                photoLoading = false
                photoFailed = false
                photoIdentity = launcherBackgroundIdentity(this@DuneWallpaperService)
                photo = cachedLauncherBackground(this@DuneWallpaperService)?.asImageBitmap()
                appearancePrefs.registerOnSharedPreferenceChangeListener(this)
                backgroundPrefs.registerOnSharedPreferenceChangeListener(this)
                LauncherBackgroundCache.listen(backgroundChanged)
                registerTimeReceiver()
                appearance.reloadFromPreferences(systemDark()); render(surfaceHolder)
            } else {
                appearancePrefs.unregisterOnSharedPreferenceChangeListener(this)
                backgroundPrefs.unregisterOnSharedPreferenceChangeListener(this)
                LauncherBackgroundCache.forget(backgroundChanged)
                unregisterTimeReceiver()
            }
        }
        override fun onDestroy() {
            photoLoad++
            loader.cancel()
            unregisterTimeReceiver()
            appearancePrefs.unregisterOnSharedPreferenceChangeListener(this)
            backgroundPrefs.unregisterOnSharedPreferenceChangeListener(this)
            LauncherBackgroundCache.forget(backgroundChanged)
            super.onDestroy()
        }
        override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences?, key: String?) {
            if (sharedPreferences === backgroundPrefs) {
                photoLoad++
                photoIdentity = launcherBackgroundIdentity(this@DuneWallpaperService)
                photo = cachedLauncherBackground(this@DuneWallpaperService)?.asImageBitmap()
                photoLoading = false
                photoFailed = false
            }
            if (visible) { appearance.reloadFromPreferences(systemDark()); render(surfaceHolder) }
        }
        private fun systemDark() = resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        private fun render(holder: SurfaceHolder) {
            if (!holder.surface.isValid) return
            if (launcherBackgroundEnabled(this@DuneWallpaperService) && photo == null && !photoFailed) {
                if (photoLoading) return
                photoLoading = true
                val request = ++photoLoad
                loader.launch {
                    val loaded = withContext(Dispatchers.IO) { loadLauncherBackground(this@DuneWallpaperService) }
                    if (request == photoLoad) {
                        photoLoading = false
                        photo = loaded?.asImageBitmap()
                        photoFailed = loaded == null
                        if (visible) render(holder)
                    }
                }
                return
            }
            if (!launcherBackgroundEnabled(this@DuneWallpaperService)) { photo = null; photoFailed = false }
            val canvas = try { holder.lockCanvas() } catch (_: IllegalArgumentException) { null } ?: return
            try {
                painter.draw(Density(resources.displayMetrics.density), LayoutDirection.Ltr,
                    androidx.compose.ui.graphics.Canvas(canvas), Size(canvas.width.toFloat(), canvas.height.toFloat())) {
                        drawLauncherBackground(photo, appearance.state.dark)
                    }
            } finally { holder.unlockCanvasAndPost(canvas) }
        }
    }
}

/**
 * With Android's wallpaper behind Home, tell the wallpaper which page is showing so it can shift a little
 * as pages change (the parallax iPhone and most launchers have). Draws nothing.
 *
 * **Why a still picture is moved less than the pages it follows.** A live wallpaper draws itself as wide as it
 * likes, so it can afford the full travel. A still one is a fixed image the system has cropped to the screen, and
 * there is no spare width to slide: asking for the whole travel across two pages slides it twice as far as the
 * picture can go, which the system absorbs by squashing the movement into whatever margin it happens to have.
 * AOSP's answer, in `WallpaperOffsetInterpolator`, is [MIN_PARALLAX_SPAN]: spread a still wallpaper's parallax over
 * at least four pages however few there really are, and use the true count only when the wallpaper is live. Folio
 * asked for the true count either way, so on a two page Home it moved Android's wallpaper twice as far as Android's
 * own launcher would.
 */
@Composable
internal fun SystemWallpaperParallax(pager: androidx.compose.foundation.pager.PagerState) {
    val view = androidx.compose.ui.platform.LocalView.current
    val manager = androidx.compose.runtime.remember(view) { android.app.WallpaperManager.getInstance(view.context) }
    androidx.compose.runtime.LaunchedEffect(pager, view) {
        // getWallpaperInfo() is a binder call, so it is read once here rather than on every page of every swipe.
        // A wallpaper swapped while Home is open keeps the old span until Home is next composed, which costs a
        // slightly wrong drift and nothing else.
        val live = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            runCatching { manager.wallpaperInfo }.getOrNull() != null
        }
        // The offset call is a binder round-trip: keep it off the UI thread and drop stale positions.
        androidx.compose.runtime.snapshotFlow { pager.currentPage + pager.currentPageOffsetFraction to pager.pageCount }
            .conflate()
            .collect { (position, count) ->
                val token = view.windowToken ?: return@collect
                val pages = if (live) count else maxOf(MIN_PARALLAX_SPAN, count)
                val steps = (pages - 1).coerceAtLeast(1)
                // The fold's copy of the wallpaper (PhoneWallpaperCopy.kt) sits where this puts Android's.
                WallpaperPlacement.fraction = (position / steps).coerceIn(0f, 1f)
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    runCatching {
                        // yStep is 1f, not 0f: a wallpaper that works out its vertical pixel offset from the step
                        // divides by it, and Folio was handing it a zero to divide by while still asking for the
                        // middle of the vertical range below. AOSP passes 1f here for the same pair of values.
                        manager.setWallpaperOffsetSteps(1f / steps, 1f)
                        manager.setWallpaperOffsets(token, (position / steps).coerceIn(0f, 1f), .5f)
                    }
                }
            }
    }
}

/**
 * The fewest pages a still wallpaper's parallax is spread over, matching `MIN_PARALLAX_PAGE_SPAN` in AOSP's
 * `WallpaperOffsetInterpolator`. See [SystemWallpaperParallax] for why a still picture gets less travel.
 */
private const val MIN_PARALLAX_SPAN = 4

/**
 * Switches Home between Android's wallpaper and Folio's own background.
 *
 * Turning it on needs the window itself, not just a flag on it: `android:windowShowWallpaper` belongs to the theme
 * the window was built from, and a window built opaque shows the wallpaper only through the relayout before covering
 * it again, which looked like the wallpaper flashing up and vanishing. The setting is saved here, at once, and
 * [MainActivity] picks the wallpaper theme from it, so starting the screen again is what actually turns it on.
 *
 * Turning it off needs no restart: an opaque background over the same window hides the wallpaper, as it always did.
 */
/**
 * The activity behind a context. Compose inside a sheet or dialog hands out a wrapper rather than the activity, so
 * `context as? Activity` there is null and whatever it guarded silently never happens.
 */
internal tailrec fun android.content.Context.asActivity(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is android.content.ContextWrapper -> baseContext.asActivity()
    else -> null
}

internal fun android.app.Activity.applyWallpaperWindow(system: Boolean) {
    // Saved here and on its own before the screen starts again: the full state save can be held back (a first run
    // still loading its apps), and the new window is built from what's saved. apply() is enough, since the new screen
    // runs in this process and reads the same preferences in memory.
    getSharedPreferences(SettingKeys.PREFS, 0).edit { putBoolean(SettingKeys.SYSTEM_WALLPAPER, system) }
    if (system && !showsWallpaper) { startAgain(); return }
    val background = if (system) android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT)
        else obtainStyledAttributes(R.style.Theme_Duo, intArrayOf(android.R.attr.windowBackground)).let { it.getDrawable(0).also { _ -> it.recycle() } }
    window.setBackgroundDrawable(background)
    if (system) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
    else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
}

/**
 * A new instance of this screen, with a new window. Not `recreate()`: Android keeps the old window across it, and a
 * window first made opaque stays opaque to the screen even after it asks for the wallpaper, so the wallpaper never
 * showed and every swipe piled onto the last frame (#12, #35). The same intent, so Settings opens again on top.
 */
private fun android.app.Activity.startAgain() {
    startActivity(android.content.Intent(intent).addFlags(
        android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK))
    finish()
}

/** Whether this window actually shows Android's wallpaper behind it, whatever the setting says. */
internal val android.app.Activity.showsWallpaper: Boolean
    get() = window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER != 0

/** Whether Home shows Android's wallpaper (read straight from saved state: needed before the activity's window exists). */
internal fun usesSystemWallpaper(context: android.content.Context): Boolean = runCatching {
    val prefs = context.getSharedPreferences(SettingKeys.PREFS, 0)
    if (prefs.contains(SettingKeys.SYSTEM_WALLPAPER)) return@runCatching prefs.getBoolean(SettingKeys.SYSTEM_WALLPAPER, false)
    org.json.JSONObject(prefs.getString(SettingKeys.STATE, "{}") ?: "{}").optBoolean("systemWallpaper", false)
}.getOrDefault(false)

/** Once per process: the window is rebuilt at most once to match the setting, so a mismatch can never loop. */
internal object WallpaperWindowRepair { var tried = false }
