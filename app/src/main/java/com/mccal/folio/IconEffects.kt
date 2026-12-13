package com.mccal.folio

import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.graphicsLayer
import org.json.JSONObject
import kotlin.math.abs

/**
 * Icon effects (format 0.7.0): what each icon on a Home page does while the page goes by, on top of the page's own
 * transform. Icons spinning, sinking column by column, fading: the kind of thing Cylinder's scripts did, re-created
 * here as numbers from how they look. Cylinder has no license, so nothing of its code or scripts is used.
 *
 * Each value is a curve over how far through its move the icon is ([progress]), drawn by the same baked curves as the
 * page's channels ([PageEffectChannels.Curve]). [stagger] lets one column lag the next, so a move can run across the
 * page as a wave. At 0 every value is its resting value, so a settled Home is untouched ([DYN-3]).
 *
 * Nothing here is trusted: [from] drops what it cannot read and clamps every value to [Channel]'s range, and each
 * curve is baked once. Drawing reads two samples per value and blends, with no allocation in the layer block.
 *
 * Epilepsy safety (WCAG 2.3.1): the baked [alpha] table never rises as the icon moves out ([neverRising]). One page
 * crossing moves an icon's progress one way only, so an icon fades at most once per crossing and can never blink or
 * pulse, whatever keys a package wrote.
 */
data class IconEffect(
    val rotationZCurve: PageEffectChannels.Curve? = null,
    val scaleCurve: PageEffectChannels.Curve? = null,
    val translateXCurve: PageEffectChannels.Curve? = null,
    val translateYCurve: PageEffectChannels.Curve? = null,
    val alphaCurve: PageEffectChannels.Curve? = null,
    /** The share of a page, 0 to [MAX_STAGGER], by which the farthest column lags the first. */
    val stagger: Float = 0f,
    /** Which column moves first: the one at the seam, or the one at the outer edge. */
    val staggerFrom: StaggerFrom = StaggerFrom.SEAM,
) {
    /** The baked tables the engine reads. Not part of equality: they are a pure function of the curves. */
    internal val rotationZ: FloatArray? = rotationZCurve?.bake(Channel.ROTATION_Z)
    internal val scale: FloatArray? = scaleCurve?.bake(Channel.SCALE)
    internal val translateX: FloatArray? = translateXCurve?.bake(Channel.TRANSLATE_X)
    internal val translateY: FloatArray? = translateYCurve?.bake(Channel.TRANSLATE_Y)
    internal val alpha: FloatArray? = alphaCurve?.bake(Channel.ALPHA)?.also(::neverRising)

    enum class StaggerFrom(val json: String) {
        SEAM("seam"), OUTER("outer");

        companion object {
            fun of(name: String?): StaggerFrom? = entries.firstOrNull { it.json == name }
        }
    }

    /**
     * One icon value's name in effect.json, its range, its resting value, and whether an icon on a page to the left
     * mirrors it. Turns are in degrees, shifts in cells (a cell's width across, its height down).
     */
    enum class Channel(
        override val json: String, override val min: Float, override val max: Float, override val identity: Float, val odd: Boolean,
    ) : PageEffectChannels.Range {
        ROTATION_Z("rotationZ", -360f, 360f, 0f, true),
        SCALE("scale", .3f, 1.2f, 1f, false),
        TRANSLATE_X("translateX", -2f, 2f, 0f, true),
        TRANSLATE_Y("translateY", -2f, 2f, 0f, false),
        ALPHA("alpha", 0f, 1f, 1f, false),
    }

    /**
     * How far through its move the icon in [column] (of [columns]) is, 0 at rest to 1, for a page at [position].
     *
     * The column's distance from the page's seam edge, 0 to 1, delays it by up to [stagger] of a page: a page on the
     * right has its seam on its left, a page on the left on its right. [StaggerFrom.OUTER] counts from the other edge.
     */
    fun progress(position: Float, column: Int, columns: Int): Float {
        val p = abs(position)
        if (stagger <= 0f || columns < 2) return p.coerceIn(0f, 1f)
        val fromSeam = (if (position > 0f) column else columns - 1 - column).coerceIn(0, columns - 1) / (columns - 1f)
        val k = if (staggerFrom == StaggerFrom.SEAM) fromSeam else 1f - fromSeam
        return ((p - stagger * k) / (1f - stagger)).coerceIn(0f, 1f)
    }

    fun toJson(): JSONObject = JSONObject().apply {
        rotationZCurve?.let { put(Channel.ROTATION_Z.json, it.toJson()) }
        scaleCurve?.let { put(Channel.SCALE.json, it.toJson()) }
        translateXCurve?.let { put(Channel.TRANSLATE_X.json, it.toJson()) }
        translateYCurve?.let { put(Channel.TRANSLATE_Y.json, it.toJson()) }
        alphaCurve?.let { put(Channel.ALPHA.json, it.toJson()) }
        if (stagger > 0f) put("stagger", stagger.toDouble())
        if (staggerFrom != StaggerFrom.SEAM) put("staggerFrom", staggerFrom.json)
    }

    companion object {
        /** A column may lag by up to this share of a page, so even the last one still has 0.4 of a page to move in. */
        const val MAX_STAGGER = .6f

        /** Spin: every icon turns a full circle in its own plane by one page out. */
        val SPIN = IconEffect(rotationZCurve = curve(360f, PageEffectChannels.Ease.IN_OUT))

        /** Wave: icons sink 0.6 of a cell, shrink and fade, the column at the seam first. */
        val WAVE = IconEffect(
            translateYCurve = curve(.6f, PageEffectChannels.Ease.IN),
            scaleCurve = curve(.7f, PageEffectChannels.Ease.IN),
            alphaCurve = curve(.35f, PageEffectChannels.Ease.IN),
            stagger = .4f,
        )

        private fun curve(atOnePage: Float, ease: PageEffectChannels.Ease) =
            PageEffectChannels.Curve(listOf(PageEffectChannels.Key(1f, atOnePage)), ease)

        /**
         * Icons from untrusted JSON (an effect.json's `icons`, or Folio's own saved copy), read the way
         * [PageEffectChannels.from] reads channels: what cannot be read is left out, the rest is held to the engine's
         * ranges. A stagger with no curve moves nothing, so null when no curve is left.
         */
        fun from(json: JSONObject?): IconEffect? {
            json ?: return null
            fun curve(channel: Channel) = PageEffectChannels.Curve.from(json.optJSONObject(channel.json), channel)
            val icons = IconEffect(
                rotationZCurve = curve(Channel.ROTATION_Z),
                scaleCurve = curve(Channel.SCALE),
                translateXCurve = curve(Channel.TRANSLATE_X),
                translateYCurve = curve(Channel.TRANSLATE_Y),
                alphaCurve = curve(Channel.ALPHA),
                stagger = json.optDouble("stagger", Double.NaN).toFloat().takeIf { it.isFinite() }?.coerceIn(0f, MAX_STAGGER) ?: 0f,
                staggerFrom = StaggerFrom.of(json.optString("staggerFrom")) ?: StaggerFrom.SEAM,
            )
            val none = IconEffect()
            return icons.takeIf { it.copy(stagger = 0f, staggerFrom = StaggerFrom.SEAM) != none }
        }

        /**
         * Holds a baked table to its running minimum, so it never rises from one sample to the next. For the fade:
         * an icon that faded out and back in during one swipe would blink, and the owner of this launcher, like
         * anyone with photosensitive epilepsy, must never be shown that (WCAG 2.3.1).
         */
        internal fun neverRising(table: FloatArray) {
            for (i in 1 until table.size) if (table[i] > table[i - 1]) table[i] = table[i - 1]
        }
    }
}

/**
 * Sets one icon's layer for [effect] with its page at [position]: [column] of [columns] for the stagger, [widthPx] and
 * [heightPx] the icon's cell. The pivot stays where the layer's is, the middle of the cell. The fade multiplies the
 * layer's alpha, so set the icon's own alpha first; it never replaces it.
 */
internal fun GraphicsLayerScope.applyIconEffect(
    effect: IconEffect, position: Float, column: Int, columns: Int, widthPx: Float, heightPx: Float,
) {
    val x = effect.progress(position, column, columns)
    val side = if (position < 0f) -1f else 1f
    effect.rotationZ?.let { rotationZ = side * PageEffectChannels.sample(it, x) }
    effect.scale?.let { scaleX = PageEffectChannels.sample(it, x); scaleY = scaleX }
    effect.translateX?.let { translationX = side * PageEffectChannels.sample(it, x) * widthPx }
    effect.translateY?.let { translationY = PageEffectChannels.sample(it, x) * heightPx }
    effect.alpha?.let { alpha *= PageEffectChannels.sample(it, x) }
}

/** The icon effect a Home page is drawing, and where that page is ([pagePosition]); read only in a layer block. */
@Stable
internal class IconEffectHost(val effect: IconEffect, val position: () -> Float)

/**
 * The icon effect for the icons below, or null for none. Provided only around a normal Home page that the page effect
 * turns (LauncherScreen), so the App Library, the leading page, unfolded two-page panning and widgets never see one.
 */
internal val LocalIconEffect = compositionLocalOf<IconEffectHost?> { null }

/**
 * Provides [icons] for the page [page] of [pager]. Always provides, null included, so turning icons on or off (a drag
 * starting turns the page effect off) keeps the page's own state instead of composing it afresh.
 */
@Composable
internal fun ProvideIconEffect(icons: IconEffect?, pager: PagerState, page: Int, content: @Composable () -> Unit) {
    val host = remember(icons, pager, page) { icons?.let { IconEffectHost(it) { pager.pagePosition(page) } } }
    CompositionLocalProvider(LocalIconEffect provides host, content = content)
}

/** A layer that moves one icon (a folder) in [column]; nothing at all without an icon effect. */
internal fun Modifier.iconEffect(host: IconEffectHost?, column: Int): Modifier =
    if (host == null) this else graphicsLayer {
        applyIconEffect(host.effect, host.position(), column, GRID_COLUMNS, size.width, size.height)
    }
