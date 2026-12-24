// SPDX-License-Identifier: MIT
// Liquid Glass: the edge Folio draws around the dock, widgets, the status capsule, Today View, the App Library and Home's buttons.
// The refraction profile (a dome bevel: gentle inside, steep at the border), the thin rim of light and the wallpaper colors
// reflected on the edge are by 3n1r0pia (formerly Sime90 on GitHub), who wrote the same Liquid Glass first in Duo Fold Live's
// Glass Lab and contributed it to Folio under Folio's MIT license.
package com.mccal.folio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The Liquid Glass settings every glass element reads (Settings › Wallpaper & Appearance › Liquid Glass). */
internal val LocalLiquidGlass = compositionLocalOf { LiquidGlass() }

/** Set while Before is held in the Liquid Glass sheet: Home draws these in place of the saved settings, and nothing is saved. */
internal val LiquidGlassPeek = mutableStateOf<LiquidGlass?>(null)

/**
 * A stand-in for the window, for a small drawing of Home that is not Home (the previews in Settings). The edge normally bends
 * Folio's background at the element's place in the window; inside a preview that would bend the wrong part of the wrong
 * picture, at the wrong size. A frame says which picture the preview has behind it and how large its own Home is (px, before
 * the preview is scaled down), and the edge bends that instead, from the element's place within the frame.
 */
internal class LiquidGlassFrame(val picture: Bitmap, val width: Float, val height: Float) {
    /** Where the frame is laid out, set by the preview once it is placed. */
    var coordinates: LayoutCoordinates? by mutableStateOf(null, neverEqualPolicy())
}

/** The preview this glass is drawn in, or null on Home itself. */
internal val LocalLiquidGlassFrame = compositionLocalOf<LiquidGlassFrame?> { null }

/** What Home lays over its background, which the glass has to bend too or its edges come out lighter than Home. */
internal object LiquidGlassTuning {
    /** The "Darken behind text" gradient Home draws over the background; the glass must bend the same darkened picture. */
    var scrim by mutableStateOf(HomeScrim.None)
    /** "Dark appearance dims wallpaper": the black Home lays over the whole background, which the glass must bend too. */
    var dim by mutableStateOf(0f)
}

/** The edge is never wider than this, however large the element (dp). */
private const val MAX_BEVEL_DP = 24f
/** The longer side of the picture the edge bends, and of the small copy colors are read from (px). */
private const val BEND_PICTURE_PX = 1600f
private const val COLOR_PICTURE_PX = 240f

/** Folio's own background, as the glass needs it: once to bend, once small to read colors from. */
internal object LiquidGlassWallpaper {
    private var renderedKey = ""
    private var rendered: Bitmap? = null
    /**
     * The last picture drawn, whatever it was drawn for. A new element starts with it, so its edge is there on its first
     * frame with its fill, and not a frame or two later; the right picture replaces it if this one is out of date.
     * Null once Folio has no background of its own, so an edge never bends a picture that is no longer shown.
     */
    @Volatile var latest: Bitmap? = null
        private set
    private var sampleKey = ""
    private var sampled: Bitmap? = null

    private fun draw(context: Context, photo: Bitmap, w: Int, h: Int, dark: Boolean): Bitmap {
        val soft = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        androidx.compose.ui.graphics.drawscope.CanvasDrawScope().draw(
            androidx.compose.ui.unit.Density(context.resources.displayMetrics.density), androidx.compose.ui.unit.LayoutDirection.Ltr,
            androidx.compose.ui.graphics.Canvas(Canvas(soft)), androidx.compose.ui.geometry.Size(w.toFloat(), h.toFloat())
        ) {
            // The picture alone. Home's "Darken behind text" bands and its dark-appearance dim are laid over it by the
            // shader (the scrim and dim uniforms), so the picture is not drawn again for every step of the dim's fade.
            drawLauncherBackground(photo.asImageBitmap(), dark)
        }
        return soft
    }

    /** Folio's own background, drawn once for the whole screen and shared by every glass element (hardware bitmap, reduced size). */
    @Synchronized
    fun folioBackground(context: Context, width: Int, height: Int, dark: Boolean): Bitmap? {
        if (!launcherBackgroundEnabled(context)) { latest = null; return null }
        val key = "$width x $height d$dark r${LauncherBackgroundCache.revision.intValue}"
        if (key == renderedKey) rendered?.let { return it }
        val photo = loadLauncherBackground(context) ?: return null
        val s = minOf(1f, BEND_PICTURE_PX / maxOf(width, height))
        val soft = draw(context, photo, (width * s).toInt().coerceAtLeast(1), (height * s).toInt().coerceAtLeast(1), dark)
        val hw = runCatching { soft.copy(Bitmap.Config.HARDWARE, false) }.getOrNull() ?: soft
        if (hw !== soft) soft.recycle()
        // The previous bitmap is never recycled: glass elements may still be drawing with it (this caused the crash on fold/unfold).
        rendered = hw
        renderedKey = key
        latest = hw
        return hw
    }

    /**
     * A small plain copy of the same picture, without Home's scrim or dim, for reading colors: the picker's suggestions, the
     * dropper and the readable check. It keeps the window's shape, so a point on screen is the same fraction across it.
     */
    @Synchronized
    fun sample(context: Context, width: Int, height: Int, dark: Boolean): Bitmap? {
        if (!launcherBackgroundEnabled(context) || width <= 0 || height <= 0) return null
        val key = "$width x $height d$dark r${LauncherBackgroundCache.revision.intValue}"
        if (key == sampleKey) sampled?.let { return it }
        val photo = loadLauncherBackground(context) ?: return null
        val s = COLOR_PICTURE_PX / maxOf(width, height)
        val soft = draw(context, photo, (width * s).toInt().coerceAtLeast(1), (height * s).toInt().coerceAtLeast(1), dark)
        sampled = soft
        sampleKey = key
        return soft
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
uniform float3 fillColor;
uniform float shine;
uniform float edge;
uniform float2 scrim;
uniform float dim;

float2 clampIn(float2 u){ return clamp(u, float2(0.5), screen - float2(0.5)); }

// What Home lays over its background at height y: the two "Darken behind text" bands (HomeScrim: a raised cosine,
// darkest at the screen's edge, nothing a band in) and the dark-appearance dim. One black over another multiplies.
float homeShade(float y){
 float band = max(screen.y * ${HomeScrim.BAND}, 1.0);
 float keep = 1.0 - dim;
 if (scrim.x > 0.0) keep *= 1.0 - scrim.x * (0.5 + 0.5 * cos(3.14159265 * clamp(y / band, 0.0, 1.0)));
 if (scrim.y > 0.0) keep *= 1.0 - scrim.y * (0.5 + 0.5 * cos(3.14159265 * clamp((screen.y - y) / band, 0.0, 1.0)));
 return keep;
}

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
 // The band is a few pixels wide, so one shade serves the three samples and the reflection.
 half shade = half(homeShade(clamp(sp.y, 0.0, screen.y)));
 col *= shade;
 float rim = 1.0 - smoothstep(0.5, 1.9, d);
 float facing = clamp(dot(g, float2(-0.707, -0.707)) * 0.5 + 0.5, 0.0, 1.0);
 float sheen = 0.25 + 0.75 * facing;
 half3 refl = content.eval(clampIn(p + origin + n * (0.12 * W))).rgb * shade;
 half lum = dot(refl, half3(0.299, 0.587, 0.114));
 half3 reflSat = clamp(mix(half3(lum), refl, half(2.6)) * half(1.4), half3(0.0), half3(1.0));
 half chroma = half(clamp((max(refl.r, max(refl.g, refl.b)) - min(refl.r, min(refl.g, refl.b))) * 2.5, 0.0, 1.0));
 float glow = exp(-d / max(0.06 * W, 1.0));
 col = mix(col, reflSat, half(glow * edge) * chroma);
 // Darken the whole band (refraction + coloured glow) exactly like the inside of the element, so no lighter frame shows in dark mode.
 // The inside of the element has its own fill (a faint white, or a tint); give the band the same, then the same darkening, so both match.
 col = mix(col, half3(fillColor), half(lift));
 col *= half(1.0 - tint);
 half3 rimCol = mix(half3(1.0), reflSat, half(edge));
 col = mix(col, rimCol, half(rim * sheen * shine));
 float a = 1.0 - smoothstep(0.45, 0.95, t);
 return half4(col * half(a), half(a));
}
"""

/**
 * Whether this surface wears Liquid Glass right now ([liquidGlassShows], and its own Use On switch). The fill and the edge both
 * ask here, so an element never gets one without the other.
 */
@Composable
private fun liquidGlassOn(surface: LiquidSurface): Boolean {
    val glass = LocalLiquidGlass.current
    // Off is the common case and is decided first, before anything is read or remembered.
    if (!glass.on || !glass.uses(surface) || Build.VERSION.SDK_INT < 33) return false
    val context = LocalContext.current
    val revision = LauncherBackgroundCache.revision.intValue
    val hasPicture = remember(revision, context) { launcherBackgroundEnabled(context) }
    return liquidGlassShows(Build.VERSION.SDK_INT, glass.on, LocalSolidGlass.current, hasPicture)
}

/**
 * What an element draws under its Liquid Glass edge instead of its usual frosted fill ([liquidFill]), or null when Liquid Glass
 * does not draw on this surface, so the element keeps exactly its own look. The edge is matched to this fill.
 */
@Composable
internal fun liquidGlassFill(surface: LiquidSurface, clearAlpha: Float = .04f): Color? =
    if (liquidGlassOn(surface)) liquidFill(LocalLiquidGlass.current, clearAlpha, LocalWallpaperTone.current.primary, LocalHomeInk.current.dark) else null

/**
 * Draws the glass edge over the element's own background and under its content, so icons stay on top of the glass.
 * Does nothing when Liquid Glass does not draw on this surface, the same test [liquidGlassFill] uses.
 *
 * [ownWhite] is for an element that keeps its own white fill (Home's capsule buttons): the edge is matched to that white
 * instead of to [liquidGlassFill]. [onGlass] is for an element sitting on another glass panel (an App Library tile).
 */
@Composable
internal fun Modifier.liquidGlassRim(surface: LiquidSurface, cornerPx: Float, onGlass: Boolean = false, ownWhite: Float? = null, clearAlpha: Float = .04f): Modifier {
    if (Build.VERSION.SDK_INT < 33) return this
    if (!liquidGlassOn(surface)) return this
    val glass = LocalLiquidGlass.current
    val context = LocalContext.current
    val view = LocalView.current
    val backgroundRevision = LauncherBackgroundCache.revision.intValue
    val isDark = LocalDuoPalette.current.dark
    val bounds = remember(view.width, view.height) { context.getSystemService(WindowManager::class.java).currentWindowMetrics.bounds }
    val frame = LocalLiquidGlassFrame.current
    // It starts with the last picture drawn (LiquidGlassWallpaper.latest), so the edge is drawn with the fill on the element's
    // first frame; without it the fill showed alone until the picture came back from the other thread.
    val wallpaper by produceState<Bitmap?>(frame?.picture ?: LiquidGlassWallpaper.latest, frame, context, backgroundRevision, bounds.width(), bounds.height(), isDark) {
        // A preview brings its own picture; Home reads Folio's background.
        value = frame?.picture ?: withContext(Dispatchers.Default) {
            // Folio's own background only. The system wallpaper is not asked for: reading it takes a storage permission Folio does not have.
            runCatching { LiquidGlassWallpaper.folioBackground(context, bounds.width(), bounds.height(), isDark) }.getOrNull()
            // A picture that could not be drawn this time keeps the one before it. With no Folio background there is none to keep.
        } ?: value.takeIf { LiquidGlassWallpaper.latest != null }
    }
    val bitmap = wallpaper ?: return this
    var origin by remember { mutableStateOf(Offset.Zero) }
    // In a preview the place is worked out when drawing, from the frame's and the element's layout, whichever was placed first.
    var placed by remember { mutableStateOf<LayoutCoordinates?>(null, neverEqualPolicy()) }
    val background = LocalWallpaperTone.current.primary
    val inkDark = LocalHomeInk.current.dark
    // The element's own fill, which the edge has to match: its own white, or the look's fill.
    val own = if (ownWhite != null) Color.White.copy(alpha = ownWhite) else liquidFill(glass, clearAlpha, background, inkDark)
    // A piece sitting on another glass panel has that panel's fill and darkening under its own; the edge is built from the
    // raw picture, so it needs both.
    val panel = liquidFill(glass, .04f, background, inkDark)
    val lift = if (onGlass) 1f - (1f - panel.alpha) * (1f - own.alpha) else own.alpha
    val darkTint = liquidDarken(glass, isDark, onGlass)
    val rimTint = if (onGlass) 1f - (1f - liquidDarken(glass, isDark)) * (1f - darkTint) else darkTint
    val shader = remember(bitmap, bounds.width(), bounds.height(), frame) {
        val sw = frame?.width ?: bounds.width().toFloat()
        val sh = frame?.height ?: bounds.height().toFloat()
        // Folio's own background lines up exactly with the window (or the preview's with its frame): scaled to cover it, centered.
        val scale = maxOf(sw / bitmap.width, sh / bitmap.height)
        val content = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).also {
            it.setLocalMatrix(Matrix().apply {
                postScale(scale, scale)
                postTranslate((sw - bitmap.width * scale) / 2f, (sh - bitmap.height * scale) / 2f)
            })
        }
        RuntimeShader(SOURCE).also {
            it.setInputShader("content", content)
            it.setFloatUniform("screen", sw, sh)
        }
    }
    return this
        .onGloballyPositioned {
            // Within the window, not on the screen: the picture the edge bends covers the window from its own corner, so in
            // split screen or a floating window a screen position would look up the wrong part of it.
            if (frame != null) placed = it else {
                val location = IntArray(2)
                view.getLocationInWindow(location)
                val at = it.positionInRoot() + Offset(location[0].toFloat(), location[1].toFloat())
                // A move of less than a pixel changes nothing on screen, and following it would redraw the element for nothing.
                if ((at - origin).getDistance() >= 1f) origin = at
            }
        }
        .drawWithCache {
            val shortSide = minOf(size.width, size.height)
            val corner = cornerPx.coerceAtMost(shortSide / 2f)
            val bevel = minOf(shortSide * glass.bevel, MAX_BEVEL_DP * density)
            // The shader is clear everywhere but the edge band, so only the band is drawn: the element's shape with its
            // middle cut out. On a widget or a panel that is most of its pixels the shader never has to run for.
            // Drawn as the space between two rounded rectangles, which the GPU fills directly; a general path of the same
            // shape is turned into a mask first, on every frame the element moves.
            val band = maxOf(bevel, 2f)
            val outer = android.graphics.RectF(0f, 0f, size.width, size.height)
            val inner = android.graphics.RectF(band, band, size.width - band, size.height - band)
            val hollow = size.width > 2 * band && size.height > 2 * band
            val innerCorner = (corner - band).coerceAtLeast(0f)
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { this.shader = shader }
            onDrawBehind {
                shader.setFloatUniform("size", size.width, size.height)
                val at = if (frame == null) origin else {
                    val within = frame.coordinates?.takeIf { it.isAttached }
                    val mine = placed?.takeIf { it.isAttached }
                    if (within != null && mine != null) within.localPositionOf(mine, Offset.Zero) else Offset.Zero
                }
                shader.setFloatUniform("origin", at.x, at.y)
                shader.setFloatUniform("radius", corner)
                shader.setFloatUniform("bevel", bevel)
                shader.setFloatUniform("strength", glass.bend)
                if (darkTint > 0f) drawRoundRect(Color.Black.copy(alpha = darkTint), cornerRadius = androidx.compose.ui.geometry.CornerRadius(corner))
                shader.setFloatUniform("tint", rimTint)
                shader.setFloatUniform("lift", lift)
                shader.setFloatUniform("fillColor", own.red, own.green, own.blue)
                shader.setFloatUniform("shine", glass.shine)
                // Home's scrim and dim are read here, while drawing: the dim fades in over several frames, and each of them
                // only redraws the edge. A preview has neither over its picture.
                val over = if (frame == null) LiquidGlassTuning.scrim else HomeScrim.None
                shader.setFloatUniform("scrim", over.top, over.bottom)
                shader.setFloatUniform("dim", if (frame == null) LiquidGlassTuning.dim else 0f)
                shader.setFloatUniform("edge", glass.edgeColor)
                drawIntoCanvas { canvas ->
                    if (hollow) canvas.nativeCanvas.drawDoubleRoundRect(outer, corner, corner, inner, innerCorner, innerCorner, paint)
                    else canvas.nativeCanvas.drawRoundRect(outer, corner, corner, paint)
                }
            }
        }
}
