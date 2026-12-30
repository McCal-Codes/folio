package com.mccal.folio

import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.graphicsLayer
import org.json.JSONObject
import kotlin.math.abs

/**
 * Icon effects (format 0.7.1): what each icon on a Home page does while the page goes by, on top of the page's own
 * transform. Icons spinning, sinking column by column, fading: the kind of thing Cylinder's scripts did, re-created
 * here as numbers from how they look. Cylinder has no license, so nothing of its code or scripts is used.
 *
 * Credits (Settings, Credits; THIRD_PARTY_NOTICES.md): Wave is a concept inspired by Beta382's "Wave" effect name in
 * Cylinder, with motion designed independently for Folio. Effects not built yet keep their wording ready. Snake:
 * "Inspired by Beta382's Snake effect for Cylinder. Independently implemented for Folio." Vortex: name-based, like Wave.
 *
 * Each value is a curve over how far through its move the icon is ([progress]), drawn by the same baked curves as the
 * page's channels ([PageEffectChannels.Curve]). [stagger] lets one column lag the next, so a move can run across the
 * page as a wave. At 0 every value is its resting value, so a settled Home is untouched ([DYN-3]).
 *
 * Nothing here is trusted: [from] drops what it cannot read and clamps every value to [Channel]'s range, and each
 * curve is baked once. Drawing reads two samples per value and blends; the layer block calls nothing that allocates.
 *
 * Photosensitivity (WCAG 2.3.1; the owner is epileptic):
 * - Folio prevents oscillating effect curves unless the person chose them. Each baked table is held one way from rest
 *   as the page moves out ([PageEffectChannels.oneWay]), still a pure function of position, so a value retraces
 *   toward rest when the finger turns round. A package whose curves oscillate ([canOscillate]) is drawn as written
 *   only after the person turns it on from a warning that it may pulse or flash ([asWritten]).
 * - That is not a promise that nothing flashes: a turn, icons overlapping and how much of a page shows still change
 *   the picture.
 * - Icons hold still for a programmatic scroll across several pages ([IconEffectHold]) and in edit mode
 *   (LauncherScreen). Neither is something the person chose.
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
    /** Draw the curves as written, as [PageEffectChannels.asWritten]. Never saved with the effect. */
    val asWritten: Boolean = false,
) {
    /** The baked tables the engine reads. Not part of equality: they are a pure function of the curves. */
    internal val rotationZ: FloatArray? = rotationZCurve?.bake(Channel.ROTATION_Z, !asWritten)
    internal val scale: FloatArray? = scaleCurve?.bake(Channel.SCALE, !asWritten)
    internal val translateX: FloatArray? = translateXCurve?.bake(Channel.TRANSLATE_X, !asWritten)
    internal val translateY: FloatArray? = translateYCurve?.bake(Channel.TRANSLATE_Y, !asWritten)
    internal val alpha: FloatArray? = alphaCurve?.bake(Channel.ALPHA, !asWritten)

    /**
     * True when a curve, as baked, turns back or crosses back past rest ([PageEffectChannels.Curve.oscillates]): a fade
     * that comes back up, a scale that grows and shrinks, a turn or shift that swings back. Worked out once.
     */
    val canOscillate: Boolean by lazy {
        rotationZCurve?.oscillates(Channel.ROTATION_Z) == true || scaleCurve?.oscillates(Channel.SCALE) == true ||
            translateXCurve?.oscillates(Channel.TRANSLATE_X) == true || translateYCurve?.oscillates(Channel.TRANSLATE_Y) == true ||
            alphaCurve?.oscillates(Channel.ALPHA) == true
    }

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
     * How far through its move the icon in [column] (of [columns]) is, 0 at rest to 1, for a page at [position]: how
     * far through its curves the page is ([PageEffectChannels.reach], at rest within the rest zone of a settled page),
     * then the stagger.
     *
     * The column's distance from the page's seam edge, 0 to 1, delays it by up to [stagger] of a page: a page on the
     * right has its seam on its left, a page on the left on its right. [StaggerFrom.OUTER] counts from the other edge.
     */
    fun progress(position: Float, column: Int, columns: Int): Float {
        val p = PageEffectChannels.reach(position)
        if (stagger <= 0f || columns < 2) return p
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

/**
 * When the icons on Home's pages hold still at rest, for the whole pager. Icons move with a direct swipe; they hold
 * still for a programmatic scroll across several pages (Home pressed on a far page, Discover's Home button, a page
 * removed), where every page in between would pass from one side through the middle to the other and its icons would
 * move in and straight back out.
 *
 * Only the code that starts such a scroll knows it is one, so it says so: LauncherPager.animateScrollToPage runs every
 * animated scroll of Home through [jump], which arms a latch when the destination is more than one page from where the
 * pager is. Nothing is inferred from the pager's state, so no swipe, however quickly it follows the last one, can arm
 * it. (Comparing the target page with the settled page did: a swipe anchors on the page under the finger at
 * touch-down, which can be two pages from the page Compose still reports as settled.) The latch keeps the icons still
 * from the jump's first frame until the pager has settled: stopped, with a page whole on screen. So a finger that
 * catches the jump, a second press of Home, or a destination that changes on the way (even to a neighbor) can't bring
 * a transform back mid-flight. [holdUntilSettled] sets the same latch when an effect arrives for still icons while
 * the pager moves (edit mode ending; [ProvideIconEffect]). Icons move again once the pager has settled, where they are
 * at rest anyway, so nothing jumps.
 *
 * Setting or clearing the latch never changes a drawn frame: [jump] sets it only while the pager sits on a page (or
 * the icons are already held), and lets go when it returns if the pager sits on a page again. A jump that starts
 * while icons move is not held: one pressed while a swipe still lands is refused by the pager outright (the swipe
 * owns it at a higher priority), and any other lets the icons follow the pager as a swipe would. A jump refused or
 * cancelled before it moved returns with the pager still on its page, so it leaves nothing armed for the next swipe.
 *
 * The latch is a plain field, not snapshot state: [held] clears it from values the layer blocks already observe, and
 * [jump] sets it before the scroll moves anything, so writing it never asks for another frame. Main thread only.
 */
@Stable
internal class IconEffectHold(private val pager: PagerState) {
    private var latched = false

    /** Jumps started and not yet returned: while one is starting the pager can still look settled. */
    private var jumps = 0

    /** The pager stopped with a page whole on screen, where every icon on it is at rest whatever the effect. */
    fun settled() = !pager.isScrollInProgress && abs(pager.currentPageOffsetFraction) < SETTLED

    /** True while icons hold still. Call it from a layer block, never from composition. */
    fun held(): Boolean {
        // Read first, every time: the layer then hears the pager stop, and clears the latch on the frame after.
        val settled = settled()
        if (settled && jumps == 0) latched = false
        return latched
    }

    /**
     * Runs [scroll], a programmatic scroll to the native page [target]. More than one page from where the pager is now,
     * and started with the icons at rest, it is a jump: icons hold still from its first frame until the pager next
     * settles. Refused, cancelled or done, it lets go on return if the pager sits on a page.
     */
    suspend fun <T> jump(target: Int, scroll: suspend () -> T): T {
        val hold = Snapshot.withoutReadObservation {
            abs(target - (pager.currentPage + pager.currentPageOffsetFraction)) > 1f && (latched || settled())
        }
        if (!hold) return scroll()
        latched = true
        jumps++
        try {
            return scroll()
        } finally {
            jumps--
            // On a page the icons are at rest held or not, so letting go here is no visible step, and a swipe that comes
            // next never finds the latch still set.
            if (jumps == 0 && Snapshot.withoutReadObservation { settled() }) latched = false
        }
    }

    /**
     * Holds the icons still until the pager next settles, if it is moving now. Called while composing, before any
     * layer reads the new effect; a composition that is thrown away only holds the icons a little longer.
     */
    fun holdUntilSettled() {
        if (!Snapshot.withoutReadObservation { settled() }) latched = true
    }

    private companion object {
        /** A page offset below this is a page sitting whole: an icon effect there is no visible move. */
        const val SETTLED = 1e-3f
    }
}

/** One [IconEffectHold] for [pager]. */
@Composable
internal fun rememberIconEffectHold(pager: PagerState): IconEffectHold = remember(pager) { IconEffectHold(pager) }

/** The icon effect a Home page is drawing, and the page in [pager] it is on. Read only in a layer block. */
@Stable
internal class IconEffectHost(
    val effect: IconEffect, private val pager: PagerState, private val page: Int, private val hold: IconEffectHold,
) {
    /** Where the page is ([pagePosition]), or 0 (at rest) while the icons hold still ([IconEffectHold]). */
    fun position(): Float = if (hold.held()) 0f else pager.pagePosition(page)
}

/**
 * The icon effect for the icons below, or null for none. Provided only around a normal Home page that the page effect
 * turns (LauncherScreen), so the App Library, the leading page, unfolded two-page panning and widgets never see one.
 */
internal val LocalIconEffect = compositionLocalOf<IconEffectHost?> { null }

/**
 * Provides [icons] for the page [page] of [pager]. Always provides, null included, so turning icons on or off (a drag
 * starting turns the page effect off) keeps the page's own state instead of composing it afresh.
 *
 * Null takes effect at once: icons go still in the first frame without it (edit mode, Reduce Motion). Otherwise no
 * change of effect moves an icon from one frame to the next:
 * - An effect arriving while icons are still and the pager moves (edit mode ending) waits for the pager to settle, so
 *   it never appears mid-swipe. The hold is set here, while composing, because a layer can read the new effect before
 *   any SideEffect runs.
 * - Another effect replacing one that is moving icons (another effect chosen, a package update mid-swipe) waits too,
 *   but the old effect keeps drawing until then, so its icons go on following the pager instead of snapping to rest.
 *   The new one takes over once the pager has settled, where both draw every icon at rest.
 * A page first composed mid-swipe is not a change, so it moves with its neighbors.
 */
@Composable
internal fun ProvideIconEffect(
    icons: IconEffect?, pager: PagerState, page: Int, hold: IconEffectHold, content: @Composable () -> Unit,
) {
    val last = remember { arrayOf(icons) }
    // What the page draws: icons, or the effect it replaces until the pager settles.
    val drawn = remember { arrayOf(icons) }
    if (last[0] != icons) {
        if (icons != null && drawn[0] == null) hold.holdUntilSettled()
        last[0] = icons
    }
    if (icons == null || drawn[0] == null) {
        drawn[0] = icons
    } else if (drawn[0] != icons) {
        // Read in composition, so the page composes again the moment the pager settles, and only then.
        val settled by remember(hold) { derivedStateOf { hold.settled() } }
        if (settled) drawn[0] = icons
    }
    val effect = drawn[0]
    val host = remember(effect, pager, page, hold) { effect?.let { IconEffectHost(it, pager, page, hold) } }
    CompositionLocalProvider(LocalIconEffect provides host, content = content)
}

/** A layer that moves one icon (a folder) in [column]; nothing at all without an icon effect. */
internal fun Modifier.iconEffect(host: IconEffectHost?, column: Int): Modifier =
    if (host == null) this else graphicsLayer {
        applyIconEffect(host.effect, host.position(), column, GRID_COLUMNS, size.width, size.height)
    }
