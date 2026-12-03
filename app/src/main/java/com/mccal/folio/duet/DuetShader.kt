// SPDX-License-Identifier: MIT
// The perspective projection and blur floor below are ported from Ant-lib/hingewave (MIT, Copyright (c) 2026 Ant-lib),
// core/shader/hingewave.glsl at 06833f508354. Classic Glass's projection is ported from
// joeconsorti/duo-fold-live (MIT, Copyright (c) 2026 Duo Fold Live contributors), ClassicGlassShader.kt at 8ca4371bf4c8,
// itself adapted from chuspeeism/iphone-duo (MIT). See third_party/duet/PROVENANCE.md.
package com.mccal.folio.duet

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.asComposeRenderEffect
import com.mccal.folio.FoldGeometry

/**
 * Duet's one fold shader. With [DuetStyles.DUO] it draws exactly what Folio drew before iPhone Duo: the moving half blurred with
 * radius ∝ m·e^1.35 and darkened toward its outer edge (chuspeeism/iphone-duo's model), plus the light sweep. A style
 * only changes the numbers: frost and darkening scale those curves, the blur floor frosts the half as one pane, and
 * perspective tilts it toward the viewer before sampling (hingewave's projection, run on the live screen instead of
 * hingewave's still-picture pyramid, which a launcher can't use).
 */
@RequiresApi(33)
internal class DuetShader {
    private val shader = RuntimeShader(SOURCE)

    /** [tiltX] and [tiltY] are the phone's turn since the fold began, already in screen axes (see [DuetMotion]); only Duo Clip reads them. */
    fun effect(width: Float, height: Float, m: Float, cover: Boolean, geometry: FoldGeometry,
        style: DuetStyle = DuetStyles.DEFAULT, cornerPx: Float = 0f, tiltX: Float = 0f, tiltY: Float = 0f,
        clipDoneAt: Float = DuetClip.DONE_AT_ANGLE): androidx.compose.ui.graphics.RenderEffect {
        if (style.clip) return if (cover) clipEffect(width, height, m, clipCoverPanel(width, height, geometry), style, 0f, 0f, DuetClip.COVER, soft = 1f)
            else clipEffect(width, height, m, geometry, style, tiltX, tiltY, DuetClip.OPEN, doneAt = clipDoneAt)
        shader.setFloatUniform("size", width, height)
        shader.setFloatUniform("axis", if (geometry.horizontal) 1f else 0f)
        shader.setFloatUniform("hingePos", geometry.hingePx)
        shader.setFloatUniform("side", if (geometry.movingAfterHinge) 1f else -1f)
        shader.setFloatUniform("m", m)
        // 72px on a 1600px-wide canvas in the recreation ≈ 4.5% of width; the cover uses a light version.
        shader.setFloatUniform("maxRadius", width * .045f)
        shader.setFloatUniform("cover", if (cover) 1f else 0f)
        shader.setFloatUniform("frost", style.frost)
        shader.setFloatUniform("darken", style.darkening)
        // Duo Clip has its own path above, so the older cover look below never sees it.
        shader.setFloatUniform("persp", if (style.clip) 0f else style.perspective)
        shader.setFloatUniform("blurFloor", style.blurFloor)
        shader.setFloatUniform("classic", if (style.classic) 1f else 0f)
        shader.setFloatUniform("corner", cornerPx)
        shader.setFloatUniform("seam", style.softEdge)
        return RenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
    }

    private val clipShader by lazy(LazyThreadSafetyMode.NONE) { RuntimeShader(CLIP_SOURCE) }

    /**
     * Duo Clip on the open screen. The blur is the system's own Gaussian (smooth at any strength, where a shader's few taps turn
     * grainy), taken of the whole screen; a small shader then keeps it only on the moving half, fades it out across the hinge so
     * there is no hard line, and shades it from the outer edge in. That is laid over the screen as it is, so the half behind
     * the hinge is never touched. [doneAt] is how far into the fold a tune that levels off reaches its end picture.
     */
    private fun clipEffect(width: Float, height: Float, m: Float, geometry: FoldGeometry, style: DuetStyle, tiltX: Float, tiltY: Float,
        tune: DuetClip.Tune, soft: Float = -1f, doneAt: Float = DuetClip.DONE_AT_ANGLE): androidx.compose.ui.graphics.RenderEffect {
        val extent = if (geometry.horizontal) height else width
        clipShader.setFloatUniform("size", width, height)
        clipShader.setFloatUniform("axis", if (geometry.horizontal) 1f else 0f)
        clipShader.setFloatUniform("hingePos", geometry.hingePx)
        clipShader.setFloatUniform("side", if (geometry.movingAfterHinge) 1f else -1f)
        clipShader.setFloatUniform("m", m)
        clipShader.setFloatUniform("darken", style.darkening)
        clipShader.setFloatUniform("soft", if (soft >= 0f) soft else extent * tune.soft)
        clipShader.setFloatUniform("pace", tune.pace)
        clipShader.setFloatUniform("spared", tune.spared)
        clipShader.setFloatUniform("allFrom", tune.allFrom)
        clipShader.setFloatUniform("allTo", tune.allTo)
        clipShader.setFloatUniform("refl", tune.reflect)
        clipShader.setFloatUniform("done", if (tune.levelsOff) doneAt.coerceIn(.05f, 1f) else 0f)
        // Duo Fold Live's motion glass: a turn along the fold stretches or squeezes the moving half away from the hinge, a turn
        // across it skews it. The half that moves after the hinge is the mirror of the one before it.
        val response = style.perspective
        val along = (if (geometry.horizontal) tiltY else tiltX) * (if (geometry.movingAfterHinge) -1f else 1f) * response
        val across = (if (geometry.horizontal) tiltX else tiltY) * response
        clipShader.setFloatUniform("along", along)
        clipShader.setFloatUniform("skew", across)
        val progress = DuetClip.progress(m)
        val sigma = width * DuetClip.BLUR_SIGMA * style.frost * DuetClip.blur(progress, tune, doneAt.coerceIn(.05f, 1f))
        val half = RenderEffect.createRuntimeShaderEffect(clipShader, "content")
        val layer = if (sigma >= .5f) RenderEffect.createChainEffect(half, RenderEffect.createBlurEffect(sigma, sigma, android.graphics.Shader.TileMode.CLAMP)) else half
        return RenderEffect.createBlendModeEffect(RenderEffect.createOffsetEffect(0f, 0f), layer, android.graphics.BlendMode.SRC_OVER).asComposeRenderEffect()
    }

    companion object {
        /** hingewave's tuned eye distance, in widths of the moving half. */
        const val EYE_DISTANCE = 2f
        /** How far the moving half tilts at full perspective, half folded (60°). */
        const val MAX_TILT_RAD = 1.0471976f

        /**
         * [DuetClip.endShade], written out for the shader: the first point's shade plus each straight line's share of its rise.
         * Shader source, never shown to anyone, so it is not text to translate.
         */
        internal val END_SHADE = DuetClip.END.zipWithNext().joinToString(" + ", prefix = "${DuetClip.END.first().second} + ") { (from, to) ->
            "${to.second - from.second} * clamp((e - ${from.first}) / ${to.first - from.first}, 0.0, 1.0)" // english-only
        }

        /** The two shaders' sources, for the test that compiles them. */
        internal val SOURCES get() = listOf(SOURCE, CLIP_SOURCE)

        private val CLIP_SOURCE = """
            uniform shader content;     // the whole screen, already blurred
            uniform float2 size;
            uniform float axis;
            uniform float hingePos;
            uniform float side;
            uniform float m;
            uniform float darken;
            uniform float soft;         // how far across the hinge the blur fades out, px
            uniform float along;        // phone turned along the fold: log2 of how much the half stretches away from the hinge
            uniform float skew;         // phone turned across it: how far the half's far edge slides
            uniform float pace;         // DuetClip.Tune, as Kotlin has it: how much of the shade's curve plays over the fold,
            uniform float spared;       // the share next to the hinge that waits for the shade,
            uniform float allFrom;      // where on the curve the whole half goes down together,
            uniform float allTo;
            uniform float refl;         // and the scale of where the reflection comes and goes
            uniform float done;         // above 0, the tune levels off: how far into the fold it reaches its end picture

            // Duo Clip's shade, the same arithmetic as DuetClip.shade in Kotlin.
            float clipShade(float a, float edge) {
                float away = clamp((edge - spared) / (1.0 - spared), 0.0, 1.0);
                float early = (1.0 - exp(-a / ${DuetClip.SHADE_TAU})) * pow(away, ${DuetClip.SHADE_REACH});
                float late = smoothstep(allFrom, allTo, a);
                return max(early, late) * ${DuetClip.SHADE_PEAK};
            }

            // The shade of a tune that levels off, the same arithmetic as DuetClip.endShade and DuetClip.heldShade in Kotlin.
            float endShade(float e) {
                return $END_SHADE;
            }

            float heldShade(float q, float e) {
                float way = clamp(q, 0.0, 1.0);
                float first = ${DuetClip.HELD_STEP} + ${DuetClip.HELD_STEP_OUTER} * e * e;
                float rise = way > 0.0 ? pow(way, ${DuetClip.HELD_POWER} - ${DuetClip.HELD_POWER_OUTER} * e) : 0.0;
                return endShade(e) * (first * smoothstep(0.0, ${DuetClip.HELD_STEP_BY}, way) + (1.0 - first) * rise);
            }

            // The frosted reflection, the same arithmetic as DuetClip.reflect in Kotlin.
            float clipReflect(float a, float edge) {
                float window = smoothstep(${DuetClip.REFLECT_IN_FROM} * refl, ${DuetClip.REFLECT_IN_TO} * refl, a)
                    * (1.0 - smoothstep(${DuetClip.REFLECT_OUT_FROM} * refl, ${DuetClip.REFLECT_OUT_TO} * refl, a));
                return ${DuetClip.REFLECT_PEAK} * window * pow(1.0 - clamp(edge, 0.0, 1.0), ${DuetClip.REFLECT_REACH});
            }

            half4 main(float2 p) {
                float fold = 2.0 * asin(sqrt(clamp(m / ${DuetClip.HOLD}, 0.0, 1.0))) / 3.14159265;
                float a = fold * pace;      // where the shade and the reflection are on their own curves
                float coord = axis < 0.5 ? p.x : p.y;
                float extent = axis < 0.5 ? size.x : size.y;
                float into = side < 0.0 ? hingePos - coord : coord - hingePos;   // how far inside the moving half
                // The layer is whole on the half that folds, right up to the hinge, and fades out only across the half that stays lit.
                // Fading it on both sides let the sharp screen show through the blur beside the hinge, as a double picture (seen on a Fold8,
                // 3 Dec 2026, once the band was widened).
                float keep = smoothstep(-soft, 0.0, into);
                if (keep <= 0.0) return half4(0.0);
                float hs = side < 0.0 ? max(hingePos, 1.0) : max(extent - hingePos, 1.0);
                float edge = clamp(into / hs, 0.0, 1.0);
                // A tune that levels off is drawn as it is. The first curves get depth: the hinge edge keeps a little of its own
                // picture, the same arithmetic as DuetClip.lifted in Kotlin.
                float s = done > 0.0 ? min(1.0, heldShade(fold / max(done, 0.05), edge) * darken)
                    : min(1.0, clipShade(a, edge) * darken) * (1.0 - ${DuetClip.LIFT_PEAK} * pow(1.0 - edge, ${DuetClip.LIFT_REACH}));
                float k = 1.0 - s;
                // Motion glass (Duo Fold Live): sample the half from where a viewer who moved would see it. It grows in with the fold.
                float tilt = smoothstep(0.0, 0.15, fold);
                float acrossExtent = axis < 0.5 ? size.y : size.x;
                float srcInto = into / exp2(clamp(along * tilt, -2.0, 2.0));
                float srcCoord = clamp(hingePos + side * srcInto, 0.0, extent);
                float srcAcross = clamp((axis < 0.5 ? p.y : p.x) + 0.125 * skew * tilt * (into / extent) * acrossExtent, 0.0, acrossExtent);
                half4 c = content.eval(axis < 0.5 ? float2(srcCoord, srcAcross) : float2(srcAcross, srcCoord));
                half3 rgb = c.rgb * k;
                // The lit half, mirrored about the hinge, as it shows on the dark glass. Only while the point mirrors onto the screen.
                float mirrored = 2.0 * hingePos - coord;
                float r = done > 0.0 ? 0.0 : clipReflect(a, edge);
                if (r > 0.0 && mirrored >= 0.0 && mirrored <= extent) {
                    half4 lit = content.eval(axis < 0.5 ? float2(mirrored, p.y) : float2(p.x, mirrored));
                    rgb = min(rgb + lit.rgb * r, half3(1.0));
                }
                // The shade is a black layer over everything the half shows, so where Folio draws nothing (the system's wallpaper
                // shows through there) it darkens that too: the layer's alpha is what black at s over the screen would leave.
                float alpha = c.a + s * (1.0 - c.a);
                return half4(rgb * keep, alpha * keep);
            }
        """

        private const val SOURCE = """
            uniform shader content;
            uniform float2 size;
            uniform float m;
            uniform float maxRadius;
            uniform float cover;
            uniform float axis;     // 0: the hinge runs top to bottom (compare x); 1: side to side (compare y)
            uniform float hingePos; // the hinge along that axis
            uniform float side;     // -1: the moving half (or the cover's hinge edge) is before it; +1: after it
            uniform float frost;    // blur scale, 1 = original
            uniform float darken;   // darkening scale, 1 = original
            uniform float persp;    // 0 = flat glass; 1 = tilted by $MAX_TILT_RAD rad when half folded
            uniform float blurFloor;
            uniform float classic;  // 1: Classic Glass (Duo Fold Live) projection and blur
            uniform float corner;   // the display's corner radius in px
            uniform float seam;     // soft edge: how far past the hinge the frost carries, share of the whole screen
            // Above 0 when a point on the flat screen falls outside the panel's rounded corners. A tilted pane is
            // the panel itself, so where its corners project there is nothing to see: they come out rounded.
            float outsidePanel(float2 q) {
                if (corner <= 0.0) return -1.0;
                float2 d = abs(q - size * 0.5) - (size * 0.5 - corner);
                return length(max(d, 0.0)) - corner;
            }


            // 24-tap disk (3 rings) keeps large radii smooth.
            half4 blur(float2 p, float r) {
                if (r < 0.75) return content.eval(p);
                float a = r * 0.33; float b = r * 0.66; float c = r;
                float a7 = a * 0.7071; float b7 = b * 0.7071; float c7 = c * 0.7071;
                half4 sum = content.eval(p) * 0.08;
                sum += (content.eval(p + float2(a, 0.0)) + content.eval(p + float2(-a, 0.0)) + content.eval(p + float2(0.0, a)) + content.eval(p + float2(0.0, -a))
                      + content.eval(p + float2(a7, a7)) + content.eval(p + float2(-a7, a7)) + content.eval(p + float2(a7, -a7)) + content.eval(p + float2(-a7, -a7))) * 0.05;
                sum += (content.eval(p + float2(b, 0.0)) + content.eval(p + float2(-b, 0.0)) + content.eval(p + float2(0.0, b)) + content.eval(p + float2(0.0, -b))
                      + content.eval(p + float2(b7, b7)) + content.eval(p + float2(-b7, b7)) + content.eval(p + float2(b7, -b7)) + content.eval(p + float2(-b7, -b7))) * 0.04;
                sum += (content.eval(p + float2(c, 0.0)) + content.eval(p + float2(-c, 0.0)) + content.eval(p + float2(0.0, c)) + content.eval(p + float2(0.0, -c))
                      + content.eval(p + float2(c7, c7)) + content.eval(p + float2(-c7, c7)) + content.eval(p + float2(c7, -c7)) + content.eval(p + float2(-c7, -c7))) * 0.025;
                return sum;
            }

            half4 main(float2 p) {
                float mc = clamp(m, 0.0, 1.0);
                float mm = mc * mc * (3.0 - 2.0 * mc) * max(1.0, m); // smoothstep (as in the recreation), scaled by intensity
                float coord = axis < 0.5 ? p.x : p.y;
                float extent = axis < 0.5 ? size.x : size.y;
                if (cover > 0.5) {
                    // Outer screen, as on iPhone Duo: blur and darkness grow away from the hinge edge
                    // toward the free edge. Same curves as the inner half.
                    float eo = clamp(side < 0.0 ? coord / extent : (extent - coord) / extent, 0.0, 1.0);
                    half4 co = blur(p, maxRadius * frost * mm * pow(eo, 1.35));
                    float dO = clamp((eo - 0.2) / 0.8, 0.0, 1.0);
                    float ko = 1.0 - min(1.0, 2.0 * mm * darken * pow(dO, 1.35));
                    return half4(co.rgb * ko, co.a);
                }
                // Inner screen: the half with the cover behind it stays sharp; the moving half is blurred and
                // darkened toward its outer edge.
                float e; float hs;
                // Past the hinge, on the still half: sharp, except within the soft edge, where the frost fades out
                // (Duo Fold Live's seam blend). No shade there: that half isn't moving.
                float past = side < 0.0 ? coord - hingePos : hingePos - coord;
                if (past >= 0.0) {
                    float reach = seam * extent;
                    if (reach <= 0.0 || past >= reach) return content.eval(p);
                    float fade = 1.0 - smoothstep(0.0, reach, past);
                    return blur(p, maxRadius * frost * mm * 0.35 * fade);
                }
                if (side < 0.0) {
                    hs = max(hingePos, 1.0);
                    e = clamp((hingePos - coord) / hs, 0.0, 1.0);
                } else {
                    hs = max(extent - hingePos, 1.0);
                    e = clamp((coord - hingePos) / hs, 0.0, 1.0);
                }
                // With a soft edge the frost doesn't start from nothing at the hinge either, so the two sides meet.
                float edgeFloor = seam > 0.0 ? 0.35 * (1.0 - smoothstep(0.0, 0.25, e)) : 0.0;
                float2 q = p;
                if (classic > 0.5) {
                    // Duo Fold Live / iphone-duo: an eye at z = 40 over a strip 15.7987 units across (the whole
                    // screen); the half moves in that strip, so its far edge is 7.899 units from the hinge.
                    float a = min(mc, 0.97) * 1.570796327 * clamp(persp, 0.0, 1.0);
                    float e2 = e * cos(a) * 40.0 / max(1.0, 40.0 - e * 7.89935 * sin(a));
                    float c2 = side < 0.0 ? hingePos - e2 * hs : hingePos + e2 * hs;
                    q = axis < 0.5 ? float2(c2, p.y) : float2(p.x, c2);
                    if (outsidePanel(q) > 0.0) return half4(0.0, 0.0, 0.0, 1.0);
                    // Apple's model samples a pre-blurred mip at each of its 25 wide taps; a live screen has no mips,
                    // so those taps show as ghost copies of every edge (seen in DuetRenderCheckTest). Folio's disk
                    // at twice the radius has about the same spread (binomial at spacing r: sigma = r) and no ghosts.
                    half4 g = blur(q, 2.0 * maxRadius * frost * mm * max(edgeFloor, pow(e, 1.35)));
                    float dg = clamp((e - 0.2) / 0.8, 0.0, 1.0);
                    return half4(g.rgb * (1.0 - min(1.0, 2.0 * mm * darken * pow(dg, 1.35))), g.a);
                }
                if (persp > 0.0) {
                    // hingewave: a ray from the eye through the tilted pane back to the flat screen. At the hinge
                    // nothing moves; toward the far edge the pane leans in, and a ray that misses the screen is black.
                    float along = axis < 0.5 ? size.y : size.x;
                    float v = (axis < 0.5 ? p.y : p.x) / along;
                    float tilt = persp * mc * $MAX_TILT_RAD;
                    float dz = e * sin(tilt);
                    float t = $EYE_DISTANCE / ($EYE_DISTANCE - dz);
                    float e2 = 0.5 + t * (e * cos(tilt) - 0.5);
                    float v2 = 0.5 + t * (v - 0.5);
                    if (e2 < 0.0 || e2 > 1.0 || v2 < 0.0 || v2 > 1.0) return half4(0.0, 0.0, 0.0, 1.0);
                    float c2 = side < 0.0 ? hingePos - e2 * hs : hingePos + e2 * hs;
                    q = axis < 0.5 ? float2(c2, v2 * along) : float2(v2 * along, c2);
                    if (outsidePanel(q) > 0.0) return half4(0.0, 0.0, 0.0, 1.0);
                }
                half4 c = blur(q, maxRadius * frost * mm * max(edgeFloor, blurFloor + (1.0 - blurFloor) * pow(e, 1.35)));
                float d = clamp((e - 0.2) / 0.8, 0.0, 1.0);
                float k = 1.0 - min(1.0, 2.0 * mm * darken * pow(d, 1.35));
                // A soft band of light that leaves the hinge and crosses the half as it clears, brightest mid-way
                // (idea from FoldFX).
                float band = (e - (1.0 - mc)) / 0.1;
                float sweep = exp(-band * band) * 0.55 * mc * (1.0 - mc);
                return half4(c.rgb * k + half3(sweep) * c.a, c.a);
            }
        """
    }
}

/**
 * The cover screen as Duo Clip's moving half: the whole screen swings away from the hinge edge, so the hinge sits on that edge
 * and the half moves toward the other side. Blur, shade and timing are then exactly the inside's. (Duo Fold Live models the cover
 * the same way, a panel that folds about its hinge edge; Folio's own cover look used its older curves.)
 */
internal fun clipCoverPanel(width: Float, height: Float, g: FoldGeometry): FoldGeometry {
    val extent = if (g.horizontal) height else width
    return FoldGeometry(g.horizontal, if (g.movingAfterHinge) extent else 0f, !g.movingAfterHinge)
}
