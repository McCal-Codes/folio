package com.mccal.folio

import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

/**
 * Page Effects: how a Home page moves while you swipe to the next one. The idea is Barrel's, re-created from scratch.
 *
 * [NONE] is the default and stays the default. Home's page swipe is Folio's most expensive journey (J2 in
 * [docs/standards/performance.md]), a swipe on the inner screen already drops more frames than One UI Home does, and
 * every one of these effects spends GPU time that path does not have to spare. So this is something you turn on,
 * having seen what it costs on your phone, and never something Folio decides for you.
 *
 * Each effect is a pure function of one number: where the page sits relative to the viewport, in page widths
 * ([pagePosition]). Nought is settled and filling the screen, +1 is one page to the right, -1 one page to the left.
 * That keeps the whole feature testable ([DYN-20]) and, more importantly, keeps it out of composition: [pageEffect]
 * reads the pager inside `graphicsLayer { }`, so a swipe invalidates one layer per page rather than recomposing Home
 * ([PRF-7], [DYN-16]).
 *
 * What these deliberately do not do:
 * - **No alpha on the page.** A `RenderNode` with alpha below 1 and overlapping content draws into an offscreen
 *   buffer, which is a whole extra page-sized surface per page, per frame. An icon may fade ([IconEffect]): its buffer
 *   is one cell, on the layer each icon already has.
 * - **No clip, no shadow, no blur, no `CompositingStrategy.Offscreen`.** Every effect here is a transform matrix on a
 *   layer Compose already has, so the cost is fill rate and a non-axis-aligned blit, nothing else.
 * - **No allocation in the layer block.** The three values come back as floats, and `TransformOrigin` is a value
 *   class over a `Long`.
 */
enum class PageEffect(@androidx.annotation.StringRes val label: Int) {
    /** Pages slide flat, exactly as they always have. The default, and what Reduce Motion and Safe Mode fall back to. */
    NONE(R.string.none),

    /**
     * Pages hinge like the faces of a box: each one pivots on the edge it shares with its neighbour and turns away
     * until it is edge-on at a full page out.
     */
    CUBE(R.string.cube),

    /**
     * Cube seen from inside: pages hinge on the same seam, but toward you, like the walls of a room. The idea is
     * Cylinder's Cube (inside), by Reed Weichler, re-created here as numbers; Cylinder has no license, so no code.
     *
     * Its free edge comes toward the camera, which is how a face looked huge before the camera fix of 29 Sep 2026
     * ([PageEffectSpec.cameraDistance]). With the camera two page widths away, an edge reaches twice its size only
     * edge-on, a full page out, where it has left the screen.
     */
    INSIDE_CUBE(R.string.inside_cube),

    /** Pages turn a little and step back as they leave, the way a row of cards passing a window would. */
    CAROUSEL(R.string.carousel),

    /**
     * Pages step back as they leave, without turning: Page Squeeze by Beta382 for Cylinder, re-created as numbers.
     * With no turn, Android draws it as a flat scale with no 3D camera at all.
     */
    STACK(R.string.stack),

    /**
     * The page slides flat and steps back a little while every icon on it turns a full circle in its own plane, the
     * way Cylinder's effects made icons whirl as a page went by. Re-created from how it looks: Cylinder has no license.
     */
    SPIN(R.string.spin),

    /**
     * The page slides flat while its icons sink, shrink and fade column by column, the column at the seam first and
     * the far one last, like a wave running across the page. The concept is inspired by Beta382's "Wave" effect name in Cylinder; the motion
     * is designed independently for Folio, and no Cylinder code is used.
     */
    WAVE(R.string.wave);

    /**
     * Degrees around the vertical axis at [position].
     *
     * Positive for a page to the right, negative for one to the left, which turns each page's free edge away from
     * the viewer and makes the cube read as a solid seen from outside. Android puts the camera on the layer's pivot,
     * so a face turned toward the camera is flung outward from its hinge, and one turned away pulls back toward it.
     * This was the other way round until 2026-09-25, and a recording of a swipe on the Fold8's cover screen showed
     * both halves of that: the leaving page swung its clock out at the viewer, huge, and the arriving page was
     * thrown off the right edge of the screen and never seen turning in at all.
     *
     * The clamp is not cosmetic: a page two positions out would otherwise reach 180 degrees and come back into view
     * mirrored, and pages that far out are kept composed on purpose ([PRF-9]).
     *
     * [INSIDE_CUBE] is the cube with the sign flipped, so its free edges turn toward the viewer instead.
     */
    fun rotationY(position: Float): Float = spec?.rotationY(position) ?: 0f

    /** Uniform scale at [position]. Always 1 for a settled page, so Home is untouched at rest ([DYN-3]). */
    fun scale(position: Float): Float = spec?.scale(position) ?: 1f

    /**
     * Where the vertical axis runs through the page, 0 at its left edge and 1 at its right.
     *
     * The cube pivots on the seam: a page to the right turns about its left edge, a page to the left about its right
     * edge, so the two edges that meet stay met and the pages never cross. Everything else turns about its middle.
     */
    fun pivotX(position: Float): Float = spec?.pivotX(position) ?: .5f

    /**
     * How far the camera sits from the page, as a multiple of the page's own width.
     *
     * Android's own advice for a rotation about Y is to keep the camera further away than the view is wide, or the
     * perspective tears. Below about 1.5 widths a 90 degree hinge distorts into a wedge; above about 4 it flattens
     * into the sheared rectangle that gives these effects away. The cube needs the stronger perspective because it
     * turns all the way to edge-on; the carousel barely turns, so it gets a calmer camera.
     *
     * Measuring it in page widths rather than in a fixed distance is what keeps the effect looking the same on the
     * cover screen and on the inner one, which are nearly two to one in width ([ADP-1]: the window decides, not the
     * model name).
     */
    val cameraWidths: Float get() = spec?.cameraWidths ?: 1f

    companion object {
        /** A full quarter turn, so a page is exactly edge-on when it is exactly one page out: the faces of a box. */
        internal const val CUBE_DEGREES = 90f

        /** Enough turn to read as depth, little enough that icon labels stay legible all the way through a swipe. */
        internal const val CAROUSEL_DEGREES = 28f

        /** A leaving page ends at 80% of its size. Deeper and the gap between pages starts to look like a mistake. */
        internal const val CAROUSEL_SHRINK = .2f

        /**
         * A leaving page ends at three quarters of its size, deeper than Carousel's: with no turn, stepping back is all
         * that shows Stack's depth. The number shown in the Mockup Lab.
         */
        internal const val STACK_SHRINK = .25f

        /** Spin's page steps back only a little: the icons turning are the effect, not the page. */
        internal const val SPIN_SHRINK = .1f

        /** The saved value, or [NONE] for a save from before Page Effects and for anything unrecognised. */
        fun of(name: String?): PageEffect = entries.firstOrNull { it.name == name } ?: NONE

        /** What Flipbook's page offers: every effect but [NONE], which is Flipbook switched off. */
        internal val CHOICES: List<PageEffect> = entries.filter { it != NONE }
    }
}

/**
 * Where [page] sits relative to the viewport, in page widths: 0 settled, +1 one page to the right, -1 one to the left.
 *
 * Both reads are snapshot state, so call this from a layer or draw block and not from composition.
 */
internal fun PagerState.pagePosition(page: Int): Float = page - (currentPage + currentPageOffsetFraction)

/**
 * Applies [effect] to one Home page of [pager].
 *
 * With [PageEffect.NONE] this adds nothing at all: no layer, no state read, not one instruction per frame. That is
 * the point of returning `this` rather than an identity transform, and it is where the feature is switched off for
 * Reduce Motion, for Safe Mode, and for a phone the gate is still shut on ([REL-4a]).
 *
 * It transforms how a page is drawn and never where it is: the pager still measures, places, snaps and reports the
 * same pages at the same positions. The caller keeps it off while an icon is being dragged, because a drop lands by
 * coordinates and a layer transform moves the coordinates under the finger.
 */
internal fun Modifier.pageEffect(effect: PageEffect, pager: PagerState, page: Int): Modifier =
    pageEffect(effect.spec, pager, page)

/** The same, for any spec: a built-in effect or one a package described. Null draws nothing extra. */
internal fun Modifier.pageEffect(effect: PageEffectSpec?, pager: PagerState, page: Int): Modifier =
    if (effect == null) this else graphicsLayer {
        val position = pager.pagePosition(page)
        // The pager's own page step, read only by an effect that shifts a page sideways, so every other effect reads
        // exactly the state it read before channels existed.
        val travel = if (effect.shiftsSideways) pager.layoutInfo.let { it.pageSize + it.pageSpacing }.toFloat() else 0f
        applyPageEffect(effect, position, size.width, size.height, travel)
    }

/**
 * The page effect Home's pages draw for [effect]. As for the icons ([ProvideIconEffect]), no change of effect moves a
 * page from one frame to the next, except for going away:
 * - None takes effect at once: Reduce Motion turned on falls back in the first frame, and a drag starting must not
 *   have a layer move the coordinates under the finger.
 * - An effect arriving (Reduce Motion turned off, the power look ending) or replacing another (another effect chosen,
 *   a package update) while the pager moves waits for it to settle, the old one drawing until then. A settled page
 *   is drawn untouched by every effect ([DYN-3]), so the change shows nothing. Before 13 Dec 2026 it took effect at
 *   once, and a page snapped into its turn or shrink mid-swipe.
 */
@Composable
internal fun rememberDrawnPageEffect(effect: PageEffectSpec?, hold: IconEffectHold): PageEffectSpec? {
    val drawn = remember { arrayOf(effect) }
    if (effect == null || drawn[0] == effect) drawn[0] = effect
    else {
        // Read in composition only while a change waits, so Home composes again the moment the pager settles.
        val settled by remember(hold) { derivedStateOf { hold.settled() } }
        if (settled) drawn[0] = effect
    }
    return drawn[0]
}

/**
 * Sets one page's layer for [effect] at [position]: the whole of what Flipbook draws, as a pure function of its
 * inputs so a test can hold it to the numbers ([DYN-20]). [widthPx] and [heightPx] are the layer's size, [travelPx]
 * how far the pager moves a page for one position (only a sideways shift reads it).
 *
 * Transforms only, on the layer the page already has: no clip, no shadow, no blur, no offscreen buffer and nothing
 * that fades. With no channels the four properties it sets are the four it always set, computed the same way, and the
 * three channels adds (rotationZ, translationX, translationY) stay at the layer's own resting values.
 */
internal fun GraphicsLayerScope.applyPageEffect(
    effect: PageEffectSpec, position: Float, widthPx: Float, heightPx: Float, travelPx: Float,
) {
    transformOrigin = TransformOrigin(effect.pivotX(position), effect.pivotY)
    rotationY = effect.rotationY(position)
    scaleX = effect.scale(position)
    scaleY = scaleX
    cameraDistance = effect.cameraDistance(widthPx)
    if (effect.channels != null) {
        rotationZ = effect.rotationZ(position)
        translationX = effect.translateX(position) * travelPx
        translationY = effect.translateY(position) * heightPx
    }
}

/**
 * A page effect as data: the four numbers the engine turns into a layer transform (ADR 0008: the engine lives in
 * Folio, the effect can come from a package). Built-in effects are specs too, so a packaged one is drawn by exactly
 * the same code.
 *
 * Nothing a package says is trusted: [of] clamps every number to the range the engine is known to draw well. Turning
 * past a quarter turn would show a page's back, shrinking past a third makes Home read as a thumbnail, and a camera
 * nearer than 1.5 page widths tears the perspective ([PageEffect.cameraWidths]).
 *
 * [channels] (format 0.7.0) refine the four numbers with curves and more ways to move. Without them a spec draws
 * exactly what it drew before they existed; with them, each channel replaces the one thing it names and every
 * channel left out still comes from the four numbers.
 *
 * [icons] (format 0.7.0) move each icon on the page as well, on top of the page's own transform ([IconEffect]).
 */
data class PageEffectSpec(
    /** Degrees around the vertical axis at one full page out. */
    val maxRotation: Float,
    /** Where a turning page pivots: on the edge it shares with its neighbor, or through its middle. */
    val pivot: Pivot,
    /** How much smaller a page is at one full page out, 0 for not at all. */
    val shrink: Float,
    /** Camera distance in page widths. */
    val cameraWidths: Float,
    /** Curves and extra movement, already clamped and baked; null for a v1 effect. */
    val channels: PageEffectChannels? = null,
    /** What each icon on the page does, already clamped and baked; null leaves the icons still. */
    val icons: IconEffect? = null,
) {
    enum class Pivot { SEAM, CENTER }

    /** The same effect, turning, shrinking and moving [share] as much. Its pivots and camera stay, so pages that meet still meet. */
    fun atStrength(share: Float): PageEffectSpec =
        if (share == 1f) this else copy(maxRotation = maxRotation * share, shrink = shrink * share, channels = channels?.atStrength(share))

    fun rotationY(position: Float): Float =
        channels?.rotationY?.let { PageEffectChannels.odd(it, position) } ?: (maxRotation * position.coerceIn(-1f, 1f))

    fun scale(position: Float): Float =
        channels?.scale?.let { PageEffectChannels.even(it, position) } ?: (1f - shrink * abs(position).coerceAtMost(1f))

    fun pivotX(position: Float): Float {
        val share = channels?.pivotX ?: return when (pivot) {
            Pivot.CENTER -> .5f
            Pivot.SEAM -> if (position > 0f) 0f else 1f
        }
        // A share of the way from the seam to the outer edge: a page on the right has its seam on the left.
        return if (position > 0f) share else 1f - share
    }

    /** Where the turn's axis crosses the page vertically, in page heights from the top: the middle unless a channel says. */
    val pivotY: Float get() = channels?.pivotY ?: .5f

    /** Degrees in the page's own plane, positive clockwise for a page on the right. 0 without a channel. */
    fun rotationZ(position: Float): Float = channels?.rotationZ?.let { PageEffectChannels.odd(it, position) } ?: 0f

    /** A sideways shift as a share of the page's travel, outward for a page on the right when positive. */
    fun translateX(position: Float): Float = channels?.translateX?.let { PageEffectChannels.odd(it, position) } ?: 0f

    /** A drop in page heights, the same on both sides. */
    fun translateY(position: Float): Float = channels?.translateY?.let { PageEffectChannels.even(it, position) } ?: 0f

    /** True when a curve on the page or on its icons oscillates, so Folio asks before drawing it as written. */
    val canOscillate: Boolean get() = channels?.canOscillate == true || icons?.canOscillate == true

    /** True when a page channel moves sharply near a full page out ([PageEffectChannels.steepAtEdge]); Flipbook says so. */
    val steepAtEdge: Boolean get() = channels?.steepAtEdge == true

    /** The same effect with its curves drawn as written, for one the person turned on knowing it may pulse or flash. */
    fun withCurvesAsWritten(): PageEffectSpec = written

    /** Baked once per effect, not on every composition that asks. */
    private val written: PageEffectSpec by lazy {
        if (channels?.asWritten != false && icons?.asWritten != false) this
        else copy(channels = channels?.copy(asWritten = true), icons = icons?.copy(asWritten = true))
    }

    /**
     * What a confirmation was given for: the curves as Folio saves them, and how Folio draws them ([RENDER_REVISION]).
     * A package update that changes the curves changes this, and so does a Folio that would draw them differently, so
     * Folio asks again. Nothing else goes in: a Folio update that draws curves the same way keeps the yes.
     */
    fun curvesFingerprint(): String = fingerprint

    private val fingerprint: String by lazy { fingerprint(RENDER_REVISION) }

    /** [curvesFingerprint] as a Folio drawing curves at [revision] works it out. */
    internal fun fingerprint(revision: Int): String {
        val text = "$revision|${channels?.toJson()}|${icons?.toJson()}"
        return java.security.MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    /** True when drawing needs the pager's page step, so nothing else reads it. */
    val shiftsSideways: Boolean get() = channels?.translateX != null

    /**
     * The layer's `cameraDistance` for a page [widthPx] pixels wide: [cameraWidths] page widths.
     *
     * Compose hands `cameraDistance` to `RenderNode` unchanged, `RenderNode` reads it as inches, and Skia's 3D camera
     * turns inches into pixels at 72 per inch, whatever the screen's density ([POINTS_PER_INCH]). Until 29 Sep 2026
     * this divided by the screen's dpi instead, which put the camera 72/420 as far away as meant on the Fold8: Cube's
     * camera sat a third of a page from the seam and a page shrank to a sliver a third of the way through a swipe.
     */
    fun cameraDistance(widthPx: Float): Float = cameraWidths * widthPx / POINTS_PER_INCH

    companion object {
        /**
         * Which way of drawing a packaged effect's curves a confirmation was given under: how the curves turn into drawn
         * values, meaning the samples, the ranges, the eases, the one-way hold and the rest zone. It is part of every
         * [curvesFingerprint], so a yes is for what the person was warned about as Folio draws it. Bump it whenever one
         * of those changes; never for the app's version, so an update that leaves them alone keeps every yes. When an
         * effect starts or stops drawing is not part of it: that timing never shows a curve the person did not confirm.
         */
        const val RENDER_REVISION = 2

        /** Skia's `Sk3DView::setCameraLocation` works in points: an inch of camera distance is 72 pixels. */
        const val POINTS_PER_INCH = 72f
        const val MAX_ROTATION = 90f
        const val MAX_SHRINK = .3f
        const val MIN_CAMERA = 1.5f
        const val MAX_CAMERA = 4f

        /**
         * A spec from untrusted numbers (a package's manifest), each held to what the engine draws well. [channels]
         * and [icons] come already clamped and baked ([PageEffectChannels.from], [IconEffect.from]).
         */
        fun of(
            maxRotation: Float, pivot: Pivot, shrink: Float, cameraWidths: Float,
            channels: PageEffectChannels? = null, icons: IconEffect? = null,
        ) =
            PageEffectSpec(
                maxRotation.takeIf { it.isFinite() }?.coerceIn(-MAX_ROTATION, MAX_ROTATION) ?: 0f,
                pivot,
                shrink.takeIf { it.isFinite() }?.coerceIn(0f, MAX_SHRINK) ?: 0f,
                cameraWidths.takeIf { it.isFinite() }?.coerceIn(MIN_CAMERA, MAX_CAMERA) ?: 3f,
                channels,
                icons,
            )
    }
}

/**
 * Page effect channels (format 0.7.0): each one a curve over how far out a page is, so an effect can wait, ease, or
 * do something a straight line from the four v1 numbers cannot (a drop, a spin in the page's own plane, a door's
 * outer-edge hinge).
 *
 * A curve has up to [MAX_KEYS] keys, each a value at a distance 0 to 1 pages out, and one [Ease] between every pair.
 * Past the last key a curve holds its last value, and past a full page out it holds the value at one page, as the v1
 * numbers do. At 0 every curve is the channel's resting value whatever the keys say, so a settled page is untouched
 * ([DYN-3]).
 *
 * The turns and the sideways shift are odd (a page on the left does the opposite of one on the right, so a cube's
 * edges stay met); the drop and the scale are even (both sides step back the same way).
 *
 * Within [REST_ZONE] of a settled page every curve is at rest, so the small overshoot when a flick lands moves
 * nothing on the page it lands on ([pageReach]).
 *
 * Nothing here is trusted: [from] drops what it cannot read and clamps every value to [Channel]'s range, and each
 * curve is baked once into [SAMPLES] floats. Folio prevents oscillating curves: a table is held one way ([oneWay])
 * unless the person allowed this effect after a warning that it may pulse or flash ([asWritten], [canOscillate]).
 * Drawing reads two samples and blends, with no search and no easing maths in the layer block.
 */
data class PageEffectChannels(
    val rotationYCurve: Curve? = null,
    val rotationZCurve: Curve? = null,
    val translateXCurve: Curve? = null,
    val translateYCurve: Curve? = null,
    val scaleCurve: Curve? = null,
    /** A share of the way from the seam edge (0) to the outer edge (1); null leaves the v1 pivot. */
    val pivotX: Float? = null,
    /** Page heights from the top, 0 to [MAX_PIVOT_Y]; null is the middle. */
    val pivotY: Float? = null,
    /**
     * Draw the curves as written, oscillations and all. Only once the person has been told the effect may pulse or
     * flash and turned it on anyway ([PageEffectSpec.withCurvesAsWritten]); never saved with the effect.
     */
    val asWritten: Boolean = false,
) {
    /** The baked tables the engine reads. Not part of equality: they are a pure function of the curves. */
    internal val rotationY: FloatArray? = rotationYCurve?.bake(Channel.ROTATION_Y, !asWritten)
    internal val rotationZ: FloatArray? = rotationZCurve?.bake(Channel.ROTATION_Z, !asWritten)
    internal val translateX: FloatArray? = translateXCurve?.bake(Channel.TRANSLATE_X, !asWritten)
    internal val translateY: FloatArray? = translateYCurve?.bake(Channel.TRANSLATE_Y, !asWritten)
    internal val scale: FloatArray? = scaleCurve?.bake(Channel.SCALE, !asWritten)

    /** True when a curve, as baked, turns back or crosses back past rest ([Curve.oscillates]). Worked out once. */
    val canOscillate: Boolean by lazy {
        rotationYCurve?.oscillates(Channel.ROTATION_Y) == true || rotationZCurve?.oscillates(Channel.ROTATION_Z) == true ||
            translateXCurve?.oscillates(Channel.TRANSLATE_X) == true || translateYCurve?.oscillates(Channel.TRANSLATE_Y) == true ||
            scaleCurve?.oscillates(Channel.SCALE) == true
    }

    /**
     * True when a curve moves more than [EDGE_SWING] of its range in the last [REST_ZONE] of a page ([Curve.edgeSwing]).
     * A page's channels are not held there ([pageReach]), so the strip of the next page that shows as a swipe lands,
     * under a tenth of the screen, changes that sharply, once out and back. It goes one way, so Folio draws it as
     * written, and Flipbook notes it beside the effect (FlipbookEffects). folio-pkg warns with the same rule.
     */
    val steepAtEdge: Boolean by lazy {
        rotationYCurve?.steepAtEdge(Channel.ROTATION_Y) == true || rotationZCurve?.steepAtEdge(Channel.ROTATION_Z) == true ||
            translateXCurve?.steepAtEdge(Channel.TRANSLATE_X) == true || translateYCurve?.steepAtEdge(Channel.TRANSLATE_Y) == true ||
            scaleCurve?.steepAtEdge(Channel.SCALE) == true
    }

    /**
     * How the value moves between two keys: the quadratic eases, so the Mockup Lab can draw the same curve in a line of
     * JavaScript. One ease per curve, applied to every span between its keys.
     */
    enum class Ease(val json: String) {
        LINEAR("linear"), IN("in"), OUT("out"), IN_OUT("inOut");

        fun apply(t: Float): Float = when (this) {
            LINEAR -> t
            IN -> t * t
            OUT -> 1f - (1f - t) * (1f - t)
            IN_OUT -> if (t < .5f) 2f * t * t else 1f - 2f * (1f - t) * (1f - t)
        }

        companion object {
            fun of(name: String?): Ease? = entries.firstOrNull { it.json == name }
        }
    }

    /**
     * What a curve needs to know about the value it moves: its name in effect.json, its range, and its resting value.
     * The page's [Channel]s are one set; the icons' ([IconEffect.Channel]) are another, drawn by the same curves.
     */
    interface Range {
        val json: String
        val min: Float
        val max: Float
        val identity: Float
    }

    /** One channel's name in effect.json, its range, its resting value, and whether a page on the left mirrors it. */
    enum class Channel(
        override val json: String, override val min: Float, override val max: Float, override val identity: Float, val odd: Boolean,
    ) : Range {
        ROTATION_Y("rotationY", -PageEffectSpec.MAX_ROTATION, PageEffectSpec.MAX_ROTATION, 0f, true),
        ROTATION_Z("rotationZ", -45f, 45f, 0f, true),
        TRANSLATE_X("translateX", -1f, 1f, 0f, true),
        TRANSLATE_Y("translateY", 0f, .25f, 0f, false),
        SCALE("scale", .6f, 1f, 1f, false),
    }

    /** Every curve [share] of the way from its resting value to what it was. */
    fun atStrength(share: Float): PageEffectChannels {
        fun Curve.at(channel: Channel) = copy(keys = keys.map { it.copy(value = channel.identity + (it.value - channel.identity) * share) })
        return copy(rotationYCurve = rotationYCurve?.at(Channel.ROTATION_Y), rotationZCurve = rotationZCurve?.at(Channel.ROTATION_Z),
            translateXCurve = translateXCurve?.at(Channel.TRANSLATE_X), translateYCurve = translateYCurve?.at(Channel.TRANSLATE_Y),
            scaleCurve = scaleCurve?.at(Channel.SCALE))
    }

    /** A value at [at] pages out, 0 to 1. */
    data class Key(val at: Float, val value: Float)

    /** Keys sorted by [Key.at], each [at][Key.at] once, at most [MAX_KEYS], values already clamped. */
    data class Curve(val keys: List<Key>, val ease: Ease = Ease.LINEAR) {
        /** The value at [x] (0 to 1), with the resting value forced at 0. */
        fun valueAt(channel: Range, x: Float): Float {
            var fromAt = 0f
            var fromValue = channel.identity
            for (key in keys) {
                if (key.at <= 0f) continue // identity at 0, whatever the key says
                if (x <= key.at) {
                    val t = ease.apply((x - fromAt) / (key.at - fromAt))
                    return fromValue + (key.value - fromValue) * t
                }
                fromAt = key.at
                fromValue = key.value
            }
            return fromValue
        }

        /**
         * The curve as [SAMPLES] floats, eased. With [oneWay] (the default) it is held to one direction, so it can't
         * oscillate ([PageEffectChannels.oneWay]); without it, it is drawn as written.
         */
        fun bake(channel: Range, oneWay: Boolean = true): FloatArray =
            FloatArray(SAMPLES) { i -> if (i == 0) channel.identity else valueAt(channel, i / (SAMPLES - 1f)) }
                .also { if (oneWay) oneWay(it, channel.identity) }

        /**
         * Whether the baked curve, eased and sampled as the engine draws it, turns back toward rest or crosses back past
         * it as the page moves out: the curve the one-way hold changes. Such an effect may pulse or flash, so Folio asks
         * before drawing it as written.
         */
        fun oscillates(channel: Range): Boolean {
            val written = bake(channel, oneWay = false)
            val held = bake(channel)
            val span = (channel.max - channel.min).coerceAtLeast(1e-6f)
            return written.indices.any { abs(written[it] - held[it]) > span * OSCILLATION_TOLERANCE }
        }

        /**
         * The share of [channel]'s range the baked curve (as written) spans between a page [REST_ZONE] short of a full
         * page out and a full page out: the largest difference between the value there, blended as drawn, and every
         * sample after it. folio-pkg works it out the same way (tools/folio-pkg.py, edge_swing).
         */
        fun edgeSwing(channel: Range): Float {
            val table = bake(channel, oneWay = false)
            val from = pageReach(1f - REST_ZONE)
            val values = listOf(sample(table, from)) + table.drop((from * (SAMPLES - 1)).toInt() + 1)
            return (values.max() - values.min()) / (channel.max - channel.min).coerceAtLeast(1e-6f)
        }

        /** True when [edgeSwing] is more than [EDGE_SWING]: see [PageEffectChannels.steepAtEdge]. */
        fun steepAtEdge(channel: Range): Boolean = edgeSwing(channel) > EDGE_SWING

        fun toJson(): JSONObject = JSONObject().put("ease", ease.json)
            .put("keys", JSONArray().apply { keys.forEach { put(JSONObject().put("at", it.at.toDouble()).put("value", it.value.toDouble())) } })

        companion object {
            /**
             * A curve from untrusted JSON: `{"keys": [{"at": 0.1, "value": 0}, ...], "ease": "inOut"}`. A key
             * without two finite numbers is dropped, [at][Key.at] is held to 0..1, a repeated [at][Key.at] keeps its
             * first value, values are clamped to [channel]'s range, and only the first [MAX_KEYS] count. No usable
             * key, no curve.
             */
            fun from(json: JSONObject?, channel: Range): Curve? {
                val array = json?.optJSONArray("keys") ?: return null
                val keys = (0 until array.length()).mapNotNull { i ->
                    val key = array.optJSONObject(i) ?: return@mapNotNull null
                    val at = key.optDouble("at", Double.NaN).toFloat()
                    val value = key.optDouble("value", Double.NaN).toFloat()
                    if (!at.isFinite() || !value.isFinite()) null
                    else Key(at.coerceIn(0f, 1f), value.coerceIn(channel.min, channel.max))
                }.take(MAX_KEYS).sortedBy { it.at }.distinctBy { it.at }
                if (keys.isEmpty()) return null
                return Curve(keys, Ease.of(json.optString("ease")) ?: Ease.LINEAR)
            }
        }
    }

    fun toJson(): JSONObject = JSONObject().apply {
        rotationYCurve?.let { put(Channel.ROTATION_Y.json, it.toJson()) }
        rotationZCurve?.let { put(Channel.ROTATION_Z.json, it.toJson()) }
        translateXCurve?.let { put(Channel.TRANSLATE_X.json, it.toJson()) }
        translateYCurve?.let { put(Channel.TRANSLATE_Y.json, it.toJson()) }
        scaleCurve?.let { put(Channel.SCALE.json, it.toJson()) }
        pivotX?.let { put("pivotX", it.toDouble()) }
        pivotY?.let { put("pivotY", it.toDouble()) }
    }

    companion object {
        /** Keys per curve. Enough for a pause, an ease out and a settle; few enough to read at a glance. */
        const val MAX_KEYS = 8

        /** Baked samples per curve, 0 to 1 pages out in steps of 1/32. */
        const val SAMPLES = 33

        /** A hub below the page, as Wheel needs, but no further than a page below it. */
        const val MAX_PIVOT_Y = 2f

        /**
         * Channels from untrusted JSON (an effect.json's `channels`, or Folio's own saved copy). Anything unreadable
         * is left out rather than refused: the market module has already refused a package whose channels break the
         * format, so what reaches here is held to the engine's ranges, not judged. Null when nothing usable is left.
         */
        fun from(json: JSONObject?): PageEffectChannels? {
            json ?: return null
            fun curve(channel: Channel) = Curve.from(json.optJSONObject(channel.json), channel)
            val channels = PageEffectChannels(
                rotationYCurve = curve(Channel.ROTATION_Y),
                rotationZCurve = curve(Channel.ROTATION_Z),
                translateXCurve = curve(Channel.TRANSLATE_X),
                translateYCurve = curve(Channel.TRANSLATE_Y),
                scaleCurve = curve(Channel.SCALE),
                pivotX = pivotShare(json.opt("pivotX")),
                pivotY = json.optDouble("pivotY", Double.NaN).toFloat().takeIf { it.isFinite() }?.coerceIn(0f, MAX_PIVOT_Y),
            )
            return channels.takeIf { it != PageEffectChannels() }
        }

        /** `seam`, `center`, `outer`, or a share 0 to 1 from the seam edge to the outer edge. */
        internal fun pivotShare(value: Any?): Float? = when (value) {
            "seam" -> 0f
            "center" -> .5f
            "outer" -> 1f
            is Number -> value.toFloat().takeIf { it.isFinite() }?.coerceIn(0f, 1f)
            else -> null
        }

        /**
         * How near a whole page a curve stays put, as a share of a page: within it of a settled page every curve is at
         * rest, and an icon's is also at its last value within it of a full page out. A flick's landing passes its page
         * by less than this ([PagerFeel.OVERSHOOT]) and comes back, so without it a curve that does most of its change
         * in the first few hundredths of a page (a fade to 0 by 0.04) would blink every icon out and back in on each
         * landing, with no warning, since the curve itself only goes one way.
         */
        const val REST_ZONE = PagerFeel.OVERSHOOT

        /**
         * How far through its curves an icon on a page [position] pages out is, 0 to 1: 0 within [REST_ZONE] of a
         * settled page, 1 within it of a full page out, and a straight line between, so halfway is still halfway. It
         * depends only on the position, never on the gesture. It is continuous, and every curve is at rest at 0, so
         * entering or leaving the zone moves nothing by a step; and it only grows as the page moves out, so a curve
         * held one way stays one way. Held at both ends, so no page of a flick's landing moves an icon.
         */
        internal fun reach(position: Float): Float = ((abs(position) - REST_ZONE) / (1f - 2f * REST_ZONE)).coerceIn(0f, 1f)

        /**
         * [reach] for the page's own channels, held at the rest end only: 0 within [REST_ZONE] of a settled page, then a
         * straight line to 1 at a full page out. Pages tile the screen, so a page near a full page out must keep moving:
         * held at its last value (a seam cube's 90 degrees, edge on) it would leave a strip of wallpaper up to the
         * zone's width beside the page next to it, at the start and end of every swipe and through a landing's overshoot.
         * The same promises hold: continuous, at rest through the landing page's overshoot, and only growing outward.
         */
        internal fun pageReach(position: Float): Float = ((abs(position) - REST_ZONE) / (1f - REST_ZONE)).coerceIn(0f, 1f)

        /** The table's value at [pageReach] of [position], held at one page out, with the sign of [position]. */
        internal fun odd(table: FloatArray, position: Float): Float {
            val value = sample(table, pageReach(position))
            return if (position < 0f) -value else value
        }

        /** The table's value at [pageReach] of [position], held at one page out, the same on both sides. */
        internal fun even(table: FloatArray, position: Float): Float = sample(table, pageReach(position))

        /** More than this share of a channel's range in the last [REST_ZONE] of a page is steep at the edge ([steepAtEdge]). */
        const val EDGE_SWING = .25f

        /**
         * Below this share of a channel's range, a difference between the written and the held curve is float noise.
         */
        const val OSCILLATION_TOLERANCE = 1e-4f

        /**
         * Holds a baked table to one direction: from [identity] toward its last value, never turning back. Each sample
         * is the farthest the curve has gone that way at or before its own position, so a curve that goes past its last
         * value holds there, and one that ends at rest stays at rest.
         *
         * The table is still a pure function of how far out the page is, with no memory of the gesture: as a page
         * moves farther from rest a value only moves away from rest, and when the finger turns round it retraces the
         * same way back. This prevents oscillating effect curves (keys like 0.3, 1.2, 0.3, 1.2 would grow and shrink
         * an icon several times on one quick swipe). It is not a promise that nothing flashes: a turn, overlap and how
         * much of a page shows still change the picture. A package whose curves oscillate is drawn this way until the
         * person turns it on knowing it may pulse or flash ([PageEffectSpec.withCurvesAsWritten]).
         */
        internal fun oneWay(table: FloatArray, identity: Float) {
            val toward = table[table.size - 1] - identity
            if (abs(toward) < 1e-6f) {
                table.fill(identity)
                return
            }
            val sign = if (toward > 0f) 1f else -1f
            var farthest = 0f
            for (i in table.indices) {
                farthest = maxOf(farthest, (table[i] - identity) * sign)
                table[i] = identity + sign * farthest
            }
        }

        /** The table's value at [x] pages out (held to 0..1), blended between the two samples either side. */
        internal fun sample(table: FloatArray, x: Float): Float {
            val scaled = x.coerceIn(0f, 1f) * (SAMPLES - 1)
            val index = scaled.toInt()
            if (index >= SAMPLES - 1) return table[SAMPLES - 1]
            val from = table[index]
            return from + (table[index + 1] - from) * (scaled - index)
        }
    }
}

/** The built-in effects as specs. [PageEffect.NONE] has none: it adds no layer at all. */
internal val PageEffect.spec: PageEffectSpec? get() = when (this) {
    PageEffect.NONE -> null
    PageEffect.CUBE -> PageEffectSpec(PageEffect.CUBE_DEGREES, PageEffectSpec.Pivot.SEAM, 0f, 2f)
    PageEffect.INSIDE_CUBE -> PageEffectSpec(-PageEffect.CUBE_DEGREES, PageEffectSpec.Pivot.SEAM, 0f, 2f)
    PageEffect.CAROUSEL -> PageEffectSpec(PageEffect.CAROUSEL_DEGREES, PageEffectSpec.Pivot.CENTER, PageEffect.CAROUSEL_SHRINK, 3f)
    PageEffect.STACK -> PageEffectSpec(0f, PageEffectSpec.Pivot.CENTER, PageEffect.STACK_SHRINK, 3f)
    PageEffect.SPIN -> PageEffectSpec(0f, PageEffectSpec.Pivot.CENTER, PageEffect.SPIN_SHRINK, 3f, icons = IconEffect.SPIN)
    PageEffect.WAVE -> PageEffectSpec(0f, PageEffectSpec.Pivot.CENTER, 0f, 3f, icons = IconEffect.WAVE)
}

/** A page effect a Market package installed: its package id, the name the picker shows, and its clamped spec. */
data class PackagedPageEffect(val id: String, val name: String, val spec: PageEffectSpec) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name)
        .put("maxRotation", spec.maxRotation.toDouble()).put("pivot", spec.pivot.name)
        .put("shrink", spec.shrink.toDouble()).put("cameraWidths", spec.cameraWidths.toDouble())
        .apply { spec.channels?.let { put("channels", it.toJson()) } }
        .apply { spec.icons?.let { put("icons", it.toJson()) } }

    companion object {
        /** From a package's untrusted numbers: [PageEffectSpec.of], [PageEffectChannels.from] and [IconEffect.from] clamp them. */
        fun of(
            id: String, name: String, maxRotation: Float, pivot: String, shrink: Float, cameraWidths: Float,
            channels: JSONObject? = null, icons: JSONObject? = null,
        ) = PackagedPageEffect(id, name, PageEffectSpec.of(maxRotation, if (pivot.equals("seam", true)) PageEffectSpec.Pivot.SEAM
            else PageEffectSpec.Pivot.CENTER, shrink, cameraWidths, PageEffectChannels.from(channels), IconEffect.from(icons)))

        fun from(json: JSONObject?): PackagedPageEffect? {
            json ?: return null
            val id = json.optString("id").takeIf { it.isNotBlank() } ?: return null
            return of(id, json.optString("name", id), json.optDouble("maxRotation", 0.0).toFloat(), json.optString("pivot"),
                json.optDouble("shrink", 0.0).toFloat(), json.optDouble("cameraWidths", 3.0).toFloat(),
                json.optJSONObject("channels"), json.optJSONObject("icons"))
        }
    }
}
