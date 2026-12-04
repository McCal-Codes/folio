// SPDX-License-Identifier: MIT
// Liquid Glass border for Folio's dock. The refraction profile (a dome bevel: gentle inside, steep at the border),
// the thin rim of light and the wallpaper colours reflected on the edge come from the Duo Fold Live Glass Lab work.
package com.mccal.folio

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.findViewTreeLifecycleOwner
import java.io.File
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Dock glass settings, kept in SharedPreferences and observable from Compose. */
internal object LiquidGlassTuning {
    // Off until someone turns it on: an update must not change how Home looks by itself.
    var enabled by mutableStateOf(false)
    // One slider drives both: at 100% glass strength is 200% and bevel 30% of the shorter side; both shrink in proportion.
    var intensity by mutableStateOf(.5f)
    val bevel: Float get() = .30f * intensity
    val strength: Float get() = 2f * intensity
    const val DARK_TINT = .30f  // how much darker the inside of the glass is in dark mode     // 1 = Glass Lab default
    var wallpaperVersion by mutableStateOf(0)
    /** The "Darken behind text" gradient Home draws over the background; the glass must bend the same darkened picture. */
    var scrim by mutableStateOf(HomeScrim.None)
    /** "Dark appearance dims wallpaper": the black Home lays over the whole background, which the glass must bend too. */
    var dim by mutableStateOf(0f)
    // Alignment of the picture, saved separately for each screen (keyed by the window width in px).
    var zoom by mutableStateOf(1f)
    var moveX by mutableStateOf(0f)   // fraction of screen width
    var moveY by mutableStateOf(0f)   // fraction of screen height
    private var screenKey = -1
    fun loadScreen(c: Context, key: Int) {
        if (key == screenKey) return
        screenKey = key
        val p = prefs(c)
        zoom = p.getFloat("zoom_$key", 1f); moveX = p.getFloat("x_$key", 0f); moveY = p.getFloat("y_$key", 0f)
    }
    fun saveScreen(c: Context) { if (screenKey >= 0) prefs(c).edit().putFloat("zoom_$screenKey", zoom).putFloat("x_$screenKey", moveX).putFloat("y_$screenKey", moveY).apply() }
    private var loaded = false
    private fun prefs(c: Context) = c.getSharedPreferences("liquid_glass", Context.MODE_PRIVATE)
    fun load(c: Context) {
        if (loaded) return
        loaded = true
        val p = prefs(c)
        enabled = p.getBoolean("enabled", false); intensity = p.getFloat("intensity", .5f)
    }
    fun save(c: Context) { prefs(c).edit().putBoolean("enabled", enabled).putFloat("intensity", intensity).apply() }
}

/** The picture the glass bends: one the user picked (best), else the system wallpaper when Android hands it over. */
internal object LiquidGlassWallpaper {
    @Volatile private var cached: Bitmap? = null
    private fun file(c: Context) = File(c.filesDir, "glass_wallpaper.jpg")
    private var watching = false
    /** One receiver for the whole launcher (not one per element). */
    @Synchronized
    fun watchWallpaper(app: Context) {
        if (watching) return
        watching = true
        app.registerReceiver(object : BroadcastReceiver() { override fun onReceive(c: Context?, i: Intent?) { refresh() } },
            IntentFilter(Intent.ACTION_WALLPAPER_CHANGED), Context.RECEIVER_EXPORTED)
    }

    fun hasPicked(c: Context) = file(c).exists()

    fun load(context: Context): Bitmap? {
        cached?.let { return it }
        val drawable = runCatching { WallpaperManager.getInstance(context).drawable }.getOrNull()
        if (drawable == null) {
            val f = file(context)
            if (f.exists()) BitmapFactory.decodeFile(f.path)?.let { cached = it; return it }
            return null
        }
        val w = drawable.intrinsicWidth
        val h = drawable.intrinsicHeight
        if (w <= 0 || h <= 0) return null
        val scale = minOf(1f, 2200f / maxOf(w, h))
        val bitmap = Bitmap.createBitmap((w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        drawable.setBounds(0, 0, bitmap.width, bitmap.height)
        drawable.draw(Canvas(bitmap))
        cached = bitmap
        return bitmap
    }

    fun import(context: Context, uri: Uri): Boolean {
        val bmp = runCatching {
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
        }.getOrNull() ?: return false
        val scale = minOf(1f, 2200f / maxOf(bmp.width, bmp.height))
        val out = if (scale < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true) else bmp
        file(context).outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        cached = out
        LiquidGlassTuning.wallpaperVersion++
        return true
    }

    private var renderedKey = ""
    private var rendered: Bitmap? = null

    /** Folio's own background, drawn once for the whole screen and shared by every glass element (hardware bitmap, reduced size). */
    @Synchronized
    fun folioBackground(context: Context, width: Int, height: Int, dark: Boolean, scrim: HomeScrim = HomeScrim.None, dim: Float = 0f): Bitmap? {
        if (!launcherBackgroundEnabled(context)) return null
        val key = "$width x $height d$dark r${LauncherBackgroundCache.revision.intValue} v${LiquidGlassTuning.wallpaperVersion} s${scrim.top}/${scrim.bottom} m$dim"
        if (key == renderedKey) rendered?.let { return it }
        val photo = loadLauncherBackground(context) ?: return null
        val s = minOf(1f, 1600f / maxOf(width, height))
        val w = (width * s).toInt().coerceAtLeast(1)
        val h = (height * s).toInt().coerceAtLeast(1)
        val soft = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        androidx.compose.ui.graphics.drawscope.CanvasDrawScope().draw(
            androidx.compose.ui.unit.Density(context.resources.displayMetrics.density), androidx.compose.ui.unit.LayoutDirection.Ltr,
            androidx.compose.ui.graphics.Canvas(Canvas(soft)), androidx.compose.ui.geometry.Size(w.toFloat(), h.toFloat())
        ) {
            drawLauncherBackground(photo.asImageBitmap(), dark)
            // Same bands as Modifier.homeScrim, so the glass bends the picture exactly as it looks on screen.
            val band = size.height * HomeScrim.BAND
            if (scrim.top > 0f) drawRect(androidx.compose.ui.graphics.Brush.verticalGradient(HomeScrim.ramp(scrim.top), 0f, band),
                androidx.compose.ui.geometry.Offset.Zero, androidx.compose.ui.geometry.Size(size.width, band))
            if (scrim.bottom > 0f) drawRect(androidx.compose.ui.graphics.Brush.verticalGradient(HomeScrim.ramp(scrim.bottom).reversed(), size.height - band, size.height),
                androidx.compose.ui.geometry.Offset(0f, size.height - band), androidx.compose.ui.geometry.Size(size.width, band))
            // Then the dark-appearance dim, which Home draws over the background and its scrim.
            if (dim > 0f) drawRect(androidx.compose.ui.graphics.Color.Black.copy(alpha = dim))
        }
        val hw = runCatching { soft.copy(Bitmap.Config.HARDWARE, false) }.getOrNull() ?: soft
        if (hw !== soft) soft.recycle()
        // The previous bitmap is never recycled: glass elements may still be drawing with it (this caused the crash on fold/unfold).
        rendered = hw
        renderedKey = key
        return hw
    }

    /** The system wallpaper changed (or permission was just given): read it again. */
    fun refresh() { cached = null; LiquidGlassTuning.wallpaperVersion++ }

    fun clear(context: Context) { file(context).delete(); cached = null; LiquidGlassTuning.wallpaperVersion++ }
}

/** Settings card for the dock glass; shown in the Dock page. */
@Composable
internal fun LiquidGlassSettingsCard() {
    val context = LocalContext.current
    LaunchedEffect(Unit) { LiquidGlassTuning.load(context) }
    val view = androidx.compose.ui.platform.LocalView.current
    DisposableEffect(view) {
        val owner = view.findViewTreeLifecycleOwner()
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) LiquidGlassWallpaper.refresh() }
        owner?.lifecycle?.addObserver(obs)
        onDispose { owner?.lifecycle?.removeObserver(obs) }
    }
    val t = LiquidGlassTuning
    val title = androidx.compose.ui.res.stringResource(R.string.liquid_glass)
    val sliderDescription = androidx.compose.ui.res.stringResource(R.string.liquid_glass_intensity)
    SettingsCard(title) {
        SettingsSwitch(title, t.enabled, { t.enabled = it; t.save(context) })
        if (t.enabled) {
            Row { Text(androidx.compose.ui.res.stringResource(R.string.intensity), Modifier.weight(1f)); Text("${(t.intensity * 100).toInt()}%") }
            IosSlider(t.intensity, { t.intensity = it; t.save(context) }, 0f..1f, Modifier.semantics { contentDescription = sliderDescription })
        }
    }
}

private const val SOURCE = """
uniform shader content;
uniform float2 size;
uniform float2 origin;
uniform float2 screen;
uniform float radius;
uniform float bevel;
uniform float strength;
uniform float tint;
uniform float lift;

float2 clampIn(float2 u){ return clamp(u, float2(0.5), screen - float2(0.5)); }

half4 main(float2 p){
 float2 c = size * 0.5;
 float2 q = abs(p - c) - (c - float2(radius));
 float outside = length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - radius;
 float d = -outside;
 if (d < 0.0) return half4(0.0);
 float W = max(bevel, 2.0);
 // Beyond the glass band the pixel is fully transparent: skip all the texture work (most of a big panel).
 if (d >= W * 0.95) return half4(0.0);
 float2 s = sign(p - c);
 float2 g;
 if (q.x > 0.0 || q.y > 0.0) { float2 qq = max(q, float2(0.0)); g = s * qq / (length(qq) + 0.0001); }
 else {
  // Straight sides: blend the two edges smoothly so there is no diagonal seam ("cut") near the corners.
  float wx = clamp(1.0 + q.x / W, 0.0, 1.0); wx = wx * wx;
  float wy = clamp(1.0 + q.y / W, 0.0, 1.0); wy = wy * wy;
  float2 v = float2(s.x * wx, s.y * wy);
  g = v / (length(v) + 0.0001);
 }
 float2 n = -g;
 float t = clamp(d / W, 0.0, 1.0);
 float pr = 1.0 - t;
 float bend = 1.0 - sqrt(max(1.0 - pr * pr, 0.0));
 float2 sp = p + origin + n * (bend * strength * W);
 float disp = 0.035 * W * bend * strength;
 half3 col;
 col.r = content.eval(clampIn(sp + n * disp)).r;
 col.g = content.eval(clampIn(sp)).g;
 col.b = content.eval(clampIn(sp - n * disp)).b;
 float rim = 1.0 - smoothstep(0.5, 1.9, d);
 float facing = clamp(dot(g, float2(-0.707, -0.707)) * 0.5 + 0.5, 0.0, 1.0);
 float sheen = 0.25 + 0.75 * facing;
 half3 refl = content.eval(clampIn(p + origin + n * (0.12 * W))).rgb;
 half lum = dot(refl, half3(0.299, 0.587, 0.114));
 half3 reflSat = clamp(mix(half3(lum), refl, half(2.6)) * half(1.4), half3(0.0), half3(1.0));
 half chroma = half(clamp((max(refl.r, max(refl.g, refl.b)) - min(refl.r, min(refl.g, refl.b))) * 2.5, 0.0, 1.0));
 float glow = exp(-d / max(0.06 * W, 1.0));
 col = mix(col, reflSat, half(glow * 0.35) * chroma);
 // Darken the whole band (refraction + coloured glow) exactly like the inside of the element, so no lighter frame shows in dark mode.
 // The inside of the element has a faint white base; give the band the same, then the same darkening, so both match.
 col = col * half(1.0 - lift) + half3(half(lift));
 col *= half(1.0 - tint);
 half3 rimCol = mix(half3(1.0), reflSat, half(0.35));
 col = mix(col, rimCol, half(rim * sheen * 0.85));
 float a = 1.0 - smoothstep(0.45, 0.95, t);
 return half4(col * half(a), half(a));
}
"""

/**
 * Whether Liquid Glass draws at all. The clear fill and the rim go together or not at all: a clear fill with no rim leaves an
 * element with nothing to see but its text on the wallpaper.
 *
 * It takes all four: Android 13 for the shader, the switch (off until someone turns it on), glass that is not set to solid
 * (Reduce Transparency), and Folio's own background behind Home, since that is the only picture the rim can bend. With the
 * system wallpaper behind Home there is no picture to read, so every element keeps its usual glass.
 */
internal fun liquidGlassShows(sdk: Int, switchOn: Boolean, solidGlass: Boolean, hasPicture: Boolean): Boolean =
    sdk >= 33 && switchOn && !solidGlass && hasPicture

/** [liquidGlassShows] for this phone and these settings, read again whenever the background behind Home changes. */
@Composable
private fun liquidGlassOn(): Boolean {
    val context = LocalContext.current
    LiquidGlassTuning.load(context)
    val revision = LauncherBackgroundCache.revision.intValue
    val hasPicture = remember(revision, context) { launcherBackgroundEnabled(context) }
    return liquidGlassShows(Build.VERSION.SDK_INT, LiquidGlassTuning.enabled, LocalSolidGlass.current, hasPicture)
}

/**
 * The faint white an element draws under its Liquid Glass rim instead of its usual frosted fill, or null when Liquid Glass does
 * not draw ([liquidGlassShows]), so the element keeps exactly its own look. The rim is matched to this fill.
 */
@Composable
internal fun liquidGlassFill(alpha: Float = .04f): androidx.compose.ui.graphics.Color? =
    if (liquidGlassOn()) androidx.compose.ui.graphics.Color.White.copy(alpha = alpha) else null

/**
 * Draws the glass border over the element's own background and under its content, so icons stay on top of the glass.
 * Does nothing when Liquid Glass does not draw ([liquidGlassShows]), the same test [liquidGlassFill] uses.
 */
@Composable
internal fun Modifier.liquidGlassRim(cornerPx: Float, onGlass: Boolean = false, fill: Float = .04f): Modifier {
    if (Build.VERSION.SDK_INT < 33) return this
    val context = LocalContext.current
    val view = LocalView.current
    if (!liquidGlassOn()) return this
    val wallpaperVersion = LiquidGlassTuning.wallpaperVersion
    val backgroundRevision = LauncherBackgroundCache.revision.intValue
    val isDark = LocalDuoPalette.current.dark
    val scrim = LiquidGlassTuning.scrim
    val dim = LiquidGlassTuning.dim
    val bounds = remember(view.width, view.height) { context.getSystemService(WindowManager::class.java).currentWindowMetrics.bounds }
    val wallpaper by produceState<Bitmap?>(null, context, wallpaperVersion, backgroundRevision, bounds.width(), bounds.height(), isDark, scrim, dim) {
        value = withContext(Dispatchers.Default) {
            // Folio's own background only. The system wallpaper is not asked for: reading it takes a storage permission Folio does not have.
            runCatching { LiquidGlassWallpaper.folioBackground(context, bounds.width(), bounds.height(), isDark, scrim, dim) }.getOrNull()
        }
    }
    val bitmap = wallpaper ?: return this
    var origin by remember { mutableStateOf(Offset.Zero) }
    // A piece sitting on another glass panel (App Library tiles) is only 40% darker than that panel;
    // its rim is built from the raw wallpaper, so it needs the panel's darkening plus its own.
    val darkTint = if (onGlass) .40f else LiquidGlassTuning.DARK_TINT
    val rimTint = if (onGlass) 1f - (1f - LiquidGlassTuning.DARK_TINT) * (1f - darkTint) else darkTint
    val zoom = 1f; val mx = 0f; val my = 0f  // Folio's own background lines up exactly: no manual alignment needed
    val shader = remember(bitmap, bounds.width(), bounds.height(), zoom, mx, my) {
        val sw = bounds.width().toFloat()
        val sh = bounds.height().toFloat()
        val scale = maxOf(sw / bitmap.width, sh / bitmap.height) * zoom
        val content = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).also {
            it.setLocalMatrix(Matrix().apply {
                postScale(scale, scale)
                postTranslate((sw - bitmap.width * scale) / 2f + mx * sw, (sh - bitmap.height * scale) / 2f + my * sh)
            })
        }
        RuntimeShader(SOURCE).also {
            it.setInputShader("content", content)
            it.setFloatUniform("screen", sw, sh)
        }
    }
    return this
        .onGloballyPositioned {
            val location = IntArray(2)
            view.getLocationOnScreen(location)
            origin = it.positionInRoot() + Offset(location[0].toFloat(), location[1].toFloat())
        }
        .drawBehind {
            val shortSide = minOf(size.width, size.height)
            shader.setFloatUniform("size", size.width, size.height)
            shader.setFloatUniform("origin", origin.x, origin.y)
            shader.setFloatUniform("radius", cornerPx.coerceAtMost(shortSide / 2f))
            shader.setFloatUniform("bevel", minOf(shortSide * LiquidGlassTuning.bevel, 24f * density))
            shader.setFloatUniform("strength", LiquidGlassTuning.strength)
            if (isDark && darkTint > 0f) drawRoundRect(androidx.compose.ui.graphics.Color.Black.copy(alpha = darkTint),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(cornerPx.coerceAtMost(shortSide / 2f)))
            shader.setFloatUniform("tint", if (isDark) rimTint else 0f)
            // [fill] is the element's own white; on a glass panel the panel's 4% is under it too.
            shader.setFloatUniform("lift", if (onGlass) 1f - (1f - .04f) * (1f - fill) else fill)
            drawRect(ShaderBrush(shader))
        }
}

