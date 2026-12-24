package com.mccal.folio.duet

import org.json.JSONObject

/**
 * One look for Duet, as numbers over the one fold shader ([DuetShader]). A new look is one entry in [DuetStyles]:
 * the picker, the renderer and the package validator all read that list, so they can't disagree about what exists
 * (the catalog idea is from FoldFX by Gary Keeler, MIT; see third_party/duet/PROVENANCE.md).
 */
data class DuetStyle(
    val id: String,
    /** What the picker calls it. */
    @androidx.annotation.StringRes val name: Int,
    /** Blur strength, 1 = Folio's original fold. */
    val frost: Float,
    /** How dark the moving half gets toward its outer edge, 1 = original. */
    val darkening: Float,
    /** 0 = flat glass (original); above 0 the moving half tilts toward you in perspective (hingewave's model). */
    val perspective: Float,
    /** Share of the blur already there at the hinge, so the half frosts as one pane (hingewave's `blurFloor`). */
    val blurFloor: Float,
    /**
     * Duo Fold Live's Classic Glass: iphone-duo's eye at a fixed distance looking at the folding strip, instead of
     * hingewave's tilted pane. [perspective] then scales its tilt.
     */
    val classic: Boolean = false,
    /**
     * How far past the hinge the frost carries into the still half, as a share of the whole screen (Duo Fold Live's
     * seam blend, 7% by default there), so the frost fades out instead of stopping at a hard line. 0 = hard edge.
     */
    val softEdge: Float = 0f,
    /**
     * How frosted the open screen is when its panel lights, 1 = fully. Apple's frost follows the hinge; the Fold8 lights
     * its inner panel at about 125 degrees, where Apple's would be about 61%, so iPhone Duo starts there.
     */
    val startAt: Float = 1f,
    /**
     * Duo Clip: the moving half blurs at once and shades from its outer edge inward, each on its own curve of the fold
     * ([DuetClip]); the open half stays sharp and bright and the whole screen does not dim. The cover is the same look with the whole screen as the moving half.
     * [frost] and [darkening] still scale it. The other looks ignore this.
     */
    val clip: Boolean = false,
)

/**
 * Duo Clip's curves, measured from the 16 Nov 2026 Duo clip (4K, 60 fps) and not just read by eye. All run on how far the
 * fold has gone, 0 flat to 1 closed, and the shade also on how far a point is from the hinge, 0 at the hinge to 1 at the
 * outer edge. Frame by frame (closing, from flat):
 *  - Blur: the half is sharp, then within one frame (17 ms) it is blurred about half as hard as it will get, and it is at its
 *    full blur 0.2 s later while the half has barely lifted. Opening is the same backward: heavy blur until the last few
 *    degrees, then sharp. Here it is a smooth rise (half by about 7 degrees, full by about 22): a hard step would flicker if
 *    the hinge hovers at the threshold, and on the Fold8 it read as a snap.
 *  - Shade: starts about 0.15 s after the blur and runs over about 0.5 s. The outer edge goes dark first (down to about a
 *    fifth of its light by 26 degrees) while the strip next to the hinge keeps its light until about 50 degrees, and the half
 *    is black when closed. The half that stays open never changes, and nothing else on the screen dims.
 * The shader in [DuetShader] repeats this arithmetic; DuetClipTest keeps the two honest.
 */
object DuetClip {
    /** The fold's own strength, an ease over the hinge angle held a little short of full, as FoldTransition makes it. */
    const val HOLD = .9f
    /** The blur steps up to [BLUR_JUMP] of its full strength between these two folds, then rises to full by [BLUR_FULL_AT]. */
    const val BLUR_FROM = 0f
    const val BLUR_JUMP_AT = .04f
    const val BLUR_JUMP = .5f
    const val BLUR_FULL_AT = .12f
    /** The full blur's Gaussian sigma, as a share of the screen's width: the half goes to shapes, as the clip's does. */
    const val BLUR_SIGMA = .031f
    /** How far across the hinge the blurred half fades out, as a share of the screen's length, so there is no hard line. */
    const val HINGE_SOFT = .02f
    /**
     * The outer edge's shade is 1 - e^(-fold / SHADE_TAU): about 0.4 at 6 degrees, 0.5 at 11, 0.7 at 26 and 0.8 at 40, close to what
     * the clip shows. A point [SHADE_REACH] of the way in is as dark as the outer edge's shade raised to this power (the middle of
     * the half is about half as dark as its edge).
     */
    const val SHADE_TAU = .125f
    const val SHADE_REACH = .7f
    /** The hinge strip waits, then follows the rest of the half down to black. */
    const val SHADE_ALL_FROM = .22f
    const val SHADE_ALL_TO = .5f
    /** Up to this share of the half's width next to the hinge is spared the early shade. */
    const val HINGE_SPARED = .12f
    /** The shade stops a little short of black, as the clip does. */
    const val SHADE_PEAK = .97f
    /**
     * The frosted reflection: with the half most of the way over and dark, the clip shows a mirror image of the lit half on it,
     * as glass does. It comes in from [REFLECT_IN_FROM] to [REFLECT_IN_TO] of the fold, is at [REFLECT_PEAK] of the lit half's
     * light between that and [REFLECT_OUT_FROM], and is gone by [REFLECT_OUT_TO] as the half closes. It is strongest at the
     * hinge and fades out toward the outer edge.
     */
    const val REFLECT_IN_FROM = .2f
    const val REFLECT_IN_TO = .32f
    const val REFLECT_OUT_FROM = .42f
    const val REFLECT_OUT_TO = .58f
    const val REFLECT_PEAK = .42f
    const val REFLECT_REACH = 1.4f

    /**
     * Duo Clip's numbers for one screen. [pace] is how much of the shade's own curve (and the reflection's) plays over the whole
     * fold, 1 for all of it, and [blurPace] the same for the blur. [spared] is the share of the half next to the hinge that waits
     * for the shade, [soft] how far across the hinge the layer fades out (a share of the screen's length), [allFrom] to [allTo]
     * where on the shade's curve the whole half goes down together, and [reflect] scales where the reflection comes and goes.
     * A tune that [levelsOff] draws [heldShade] and [heldBlur] in place of those curves, with no lift and no reflection, and
     * reads only [soft] of the other numbers.
     */
    class Tune(val pace: Float, val blurPace: Float, val spared: Float, val soft: Float, val allFrom: Float, val allTo: Float, val reflect: Float,
        val levelsOff: Boolean = false)

    /** The cover screen, and the curves as first measured from the 16 Nov clip: the whole curve plays, and closed is black. */
    val COVER = Tune(pace = 1f, blurPace = 1f, spared = HINGE_SPARED, soft = HINGE_SOFT, allFrom = SHADE_ALL_FROM, allTo = SHADE_ALL_TO, reflect = 1f)

    /**
     * The open screen, fitted to McCal's own Duo screen recording (30 Nov 2026; measured 2 and 3 Dec, bands across the screen
     * every 0.1 s). A screen recording is what the Duo draws, where a camera clip also loses light to the angle. Its fold does
     * not go on to black: about 0.9 s in, half way shut by a steady hand, the picture is held with 1% of the light at the outer
     * edge, 12% in the middle of the half and 44% beside the hinge, and opening again is the same backward. So this tune levels
     * off: it reaches [END] a share of the way into the fold ([doneAt]) and holds it to the shut. Nothing waits beside the
     * hinge (the whole half dims from the start, the outer edge fastest), there is no lift and no reflection (the recording
     * shows neither), and the layer fades out over 5% of the screen past the hinge, on the lit half only, which takes the line
     * off the hinge and dims the lit half's first tenth to about the recording's 87%. Band by band it is within about six points of the recording
     * from 170 degrees on (Mockup Lab, duo-clip-hold.html). Not known: whether the Duo dims further past half way. No clip
     * shows it, and the recording's last fold was a few points darker and still dimming when it ended.
     */
    val OPEN = Tune(pace = 1f, blurPace = 1f, spared = HINGE_SPARED, soft = .05f, allFrom = SHADE_ALL_FROM, allTo = SHADE_ALL_TO, reflect = 1f,
        levelsOff = true)

    /** The picture a tune that levels off ends on: the shade at each distance from the hinge (0) to the outer edge (1), straight lines between. */
    val END = listOf(0f to .24f, .1f to .31f, .3f to .519f, .5f to .619f, .7f to .701f, .9f to .877f, 1f to .93f)
    /**
     * Where a hinge that reports its angle reaches [END]: 20 degrees from shut, as a share of the fold (flat is read at 175, shut at 5).
     * It was half way shut at first, on an outside model of the Duo. On a Fold8 that read wrong (3 Dec 2026): a hand goes quickly to
     * half way and slowly from there, so the half was at its darkest in under half a second and then sat dark for a second or more,
     * where the Duo's recording dims for the whole second its fold takes and is still dimming as its screen goes off.
     */
    const val DONE_AT_ANGLE = .912f
    /** The Duo's own fold, from flat to its held picture. A hinge that only reports steps plays this from its halfway reading. */
    const val DUO_FOLD_MS = 900f
    /**
     * How each part of the half goes to [END]: a small step at once ([HELD_STEP] at the hinge, [HELD_STEP_OUTER] more at the outer
     * edge, in by [HELD_STEP_BY] of the way), then a steady rise that is a little slower to start beside the hinge ([HELD_POWER]
     * there, 1 at the outer edge). The blur is half there by [HELD_JUMP_BY] of the way and all there by [HELD_BLUR_BY]. In the Duo's recording the
     * sharpness is half gone 30 to 120 ms into a fold of 900; this is the slow end of that, because a fold's first frames on a Fold8 are
     * its busiest (the cover is being lit), and the less the picture changes in them the less a late frame shows.
     */
    const val HELD_STEP = .03f
    const val HELD_STEP_OUTER = .19f
    const val HELD_STEP_BY = .03f
    const val HELD_POWER = 1.15f
    const val HELD_POWER_OUTER = .15f
    const val HELD_JUMP_BY = .13f
    const val HELD_BLUR_BY = .45f

    /**
     * With steps, the most of the learned time to shut the curve may take. Recorded on a Fold8 (3 Dec 2026, seven folds): the
     * halfway step is reported with the hinge still near 145 degrees, the shut one 0.8 to 1.0 s later, and the open screen stops
     * drawing about two thirds of the way through that. A curve given the Duo's whole 0.9 s was cut off about 70% of the way to
     * its end picture and never held. Half the learned time puts the end picture up while the inside can still be seen.
     */
    const val STEPPED_DONE_SHARE = .5f

    /**
     * How far into the fold a tune that levels off reaches its end picture. With a real angle, half way shut. With steps the fold
     * only starts at the halfway reading and runs on the learned time to shut ([closeMs]): it plays the Duo's own length when the
     * hand is slow enough for that, and otherwise [STEPPED_DONE_SHARE] of the time, so the picture is there before the phone shuts.
     */
    fun doneAt(continuous: Boolean, closeMs: Float): Float =
        if (continuous) DONE_AT_ANGLE else (DUO_FOLD_MS / closeMs.coerceAtLeast(1f)).coerceAtMost(STEPPED_DONE_SHARE)

    /** The end picture's shade [edge] of the way from the hinge (0) to the outer edge (1). The shader writes the same sum out. */
    fun endShade(edge: Float): Float {
        val e = edge.coerceIn(0f, 1f)
        var shade = END.first().second
        for ((from, to) in END.zipWithNext()) shade += (to.second - from.second) * ((e - from.first) / (to.first - from.first)).coerceIn(0f, 1f)
        return shade
    }

    /** The shade of a tune that levels off, [q] of the way to its end picture (1 and past it: the end picture). */
    fun heldShade(q: Float, edge: Float): Float {
        val e = edge.coerceIn(0f, 1f); val way = q.coerceIn(0f, 1f)
        if (way <= 0f) return 0f
        val step = HELD_STEP + HELD_STEP_OUTER * e * e
        return endShade(e) * (step * smooth(0f, HELD_STEP_BY, way) + (1f - step) * Math.pow(way.toDouble(), (HELD_POWER - HELD_POWER_OUTER * e).toDouble()).toFloat())
    }

    /** The blur of a tune that levels off, [q] of the way to its end picture. */
    fun heldBlur(q: Float): Float = BLUR_JUMP * smooth(0f, HELD_JUMP_BY, q) + (1f - BLUR_JUMP) * smooth(HELD_JUMP_BY, HELD_BLUR_BY, q)

    private fun smooth(from: Float, to: Float, x: Float): Float {
        val t = ((x - from) / (to - from)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /** How far the fold has gone, given the strength [m] the effect is driven with (the ease taken back out). */
    fun progress(m: Float): Float {
        val x = (m / HOLD).coerceIn(0f, 1f)
        // acos(1 - 2x) = 2 asin(sqrt x), which stays exact for the very small x of a fold that has only just begun.
        return (2.0 * kotlin.math.asin(kotlin.math.sqrt(x.toDouble())) / Math.PI).toFloat()
    }

    /** The strength that gives [progress]: the inverse of [progress], so a fade can be timed in how far the fold has gone. */
    fun strength(progress: Float): Float {
        val s = kotlin.math.sin(Math.PI * progress.coerceIn(0f, 1f) / 2.0).toFloat()
        return HOLD * s * s
    }

    /** Share of the blur at [progress]: 0 flat, about half a few degrees in, 1 from about 18 degrees on. */
    fun blur(progress: Float, tune: Tune = COVER, doneAt: Float = DONE_AT_ANGLE): Float {
        if (tune.levelsOff) return heldBlur(progress / doneAt)
        val p = progress * tune.blurPace
        return BLUR_JUMP * smooth(BLUR_FROM, BLUR_JUMP_AT, p) + (1f - BLUR_JUMP) * smooth(BLUR_JUMP_AT, BLUR_FULL_AT, p)
    }

    /** How much of the mirrored lit half shows at [progress], for a point [edge] of the way from the hinge (0) to the outer edge (1). */
    fun reflect(progress: Float, edge: Float, tune: Tune = COVER): Float {
        if (tune.levelsOff) return 0f
        val p = progress * tune.pace
        val window = smooth(REFLECT_IN_FROM * tune.reflect, REFLECT_IN_TO * tune.reflect, p) *
            (1f - smooth(REFLECT_OUT_FROM * tune.reflect, REFLECT_OUT_TO * tune.reflect, p))
        return REFLECT_PEAK * window * Math.pow((1f - edge.coerceIn(0f, 1f)).toDouble(), REFLECT_REACH.toDouble()).toFloat()
    }

    /**
     * Depth: the shade is eased off near the hinge, so the half reads as glass turned away from you with a little of its own picture
     * still showing at the hinge edge (the clip's far half is dim and soft there, not flat black). [LIFT_PEAK] of the shade is let go at
     * the hinge edge, falling to nothing by about [LIFT_REACH] of the way across, so it cannot reach the outer edge, and it only ever
     * lightens a shade that is already there: no shade (no fold, or a low Intensity) means no lift.
     */
    const val LIFT_PEAK = .3f
    const val LIFT_REACH = 1.6f

    /** The shade [shade] gives, with the hinge edge eased off by the lift. [edge] runs from the hinge (0) to the outer edge (1). */
    fun lifted(shade: Float, edge: Float): Float =
        shade * (1f - LIFT_PEAK * Math.pow((1f - edge.coerceIn(0f, 1f)).toDouble(), LIFT_REACH.toDouble()).toFloat())

    /**
     * Share of the shade at [progress] for a point [edge] of the way from the hinge (0) to the outer edge (1). A tune that levels
     * off reaches its end picture [doneAt] of the way into the fold, and its shade is drawn as it is, without [lifted].
     */
    fun shade(progress: Float, edge: Float, tune: Tune = COVER, doneAt: Float = DONE_AT_ANGLE): Float {
        if (tune.levelsOff) return heldShade(progress / doneAt, edge)
        val p = progress * tune.pace
        val away = ((edge - tune.spared) / (1f - tune.spared)).coerceIn(0f, 1f)
        val early = (1.0 - Math.exp(-p / SHADE_TAU.toDouble())).toFloat() * Math.pow(away.toDouble(), SHADE_REACH.toDouble()).toFloat()
        val late = smooth(tune.allFrom, tune.allTo, p)
        return maxOf(early, late) * SHADE_PEAK
    }
}

object DuetStyles {
    /**
     * Apple's iPhone Duo, 1:1 with chuspeeism/iphone-duo's model of Apple's own device: only the cover half moves,
     * seen from a fixed eye straight on (Classic Glass's projection), the 72 px blur and 2x shade, a hard edge at the
     * hinge because the camera half never moves, and no screenshot, because Folio's inner right page is the cover's
     * page. It starts at the frost the real hinge angle gives when the inner panel lights.
     */
    val IPHONE = DuetStyle("iphone", com.mccal.folio.R.string.duet_style_iphone, frost = 1f, darkening = 1f, perspective = 1f,
        blurFloor = 0f, classic = true, softEdge = 0f, startAt = .61f)
    /** Folio's fold as it looked before iPhone Duo became the default (28 Sep 2026). */
    val DUO = DuetStyle("duo", com.mccal.folio.R.string.duet_style_duo, frost = 1f, darkening = 1f, perspective = 0f, blurFloor = 0f)
    /** The moving half tilts toward you and frosts as one pane: hingewave's tuned defaults. */
    val DEEP = DuetStyle("deep", com.mccal.folio.R.string.duet_style_deep, frost = 1f, darkening = 1f, perspective = .75f, blurFloor = .3f,
        softEdge = .07f)
    val SUBTLE = DuetStyle("subtle", com.mccal.folio.R.string.duet_style_subtle, frost = .55f, darkening = .5f, perspective = 0f, blurFloor = 0f,
        softEdge = .07f)
    /** No frost at all, just the shade. The cheapest look, and the same on every Android version. */
    val MINIMAL = DuetStyle("minimal", com.mccal.folio.R.string.duet_style_minimal, frost = 0f, darkening = .8f, perspective = 0f, blurFloor = 0f)
    /** Duo Fold Live's Classic Glass, with its 1.25× blur on the inner screen. */
    val CLASSIC = DuetStyle("classic", com.mccal.folio.R.string.duet_style_classic, frost = 1.25f, darkening = 1f, perspective = 1f,
        blurFloor = 0f, classic = true, softEdge = .07f)

    /**
     * The look of the Duo clip (see [DuetClip]): only the moving half changes, blurred and shaded evenly, and the open
     * half and the screen as a whole stay as they are. It starts where the Fold8 lights its inner panel, about 125 degrees,
     * which is 30% of the way folded: full blur and about two fifths of the shade. The default.
     */
    val CLIP = DuetStyle("clip", com.mccal.folio.R.string.duet_style_clip, frost = 1f, darkening = 1f, perspective = 1f, blurFloor = 0f,
        startAt = .19f, clip = true)

    val all = listOf(CLIP, IPHONE, DUO, CLASSIC, DEEP, SUBTLE, MINIMAL)

    /** What a new install and an unreadable save start on. */
    val DEFAULT = CLIP

    fun from(id: String?): DuetStyle = all.firstOrNull { it.id == id } ?: DEFAULT

    /** With Reduce Motion on, any style becomes a shade: its darkness stays, frost, tilt and soft edge go. */
    fun reducedMotion(style: DuetStyle) = style.copy(frost = 0f, perspective = 0f, blurFloor = 0f, softEdge = 0f, classic = false, clip = false)
}

/** Which way the animation plays (Duo Fold Live's Fold-Only and Unfold-Only modes). */
enum class DuetDirection(val id: String, @androidx.annotation.StringRes val label: Int) {
    BOTH("both", com.mccal.folio.R.string.duet_direction_both),
    OPENING("opening", com.mccal.folio.R.string.duet_direction_opening),
    CLOSING("closing", com.mccal.folio.R.string.duet_direction_closing);

    fun allows(opening: Boolean) = when (this) { BOTH -> true; OPENING -> opening; CLOSING -> !opening }

    companion object {
        fun from(id: String?) = entries.firstOrNull { it.id == id } ?: BOTH
    }
}

/**
 * What a person (or a package) has chosen for Duet. The sliders are multipliers on the style's own numbers, so 1 is
 * "as the style comes" and switching style keeps a person's adjustment. Intensity and the snapshot style stay where
 * they always were (`foldIntensity`, `foldSnapshot`) so older backups keep working.
 */
data class DuetOptions(
    val style: String = DuetStyles.DEFAULT.id,
    val frost: Float = 1f,
    val darkening: Float = 1f,
    val perspective: Float = 1f,
    val direction: String = DuetDirection.BOTH.id,
    /** The Crackgate joke (a pretend hinge fault drawn over the screen): off to start with, and only reachable while its feature gate is open. */
    val crackgate: Boolean = false,
    /** Whether the joke makes a few slow changes after it appears; on to start with. */
    val crackgateGlitchy: Boolean = true,
) {
    val look: DuetStyle get() = DuetStyles.from(style)
    val plays: DuetDirection get() = DuetDirection.from(direction)

    /** The numbers the shader draws with. */
    fun resolved(): DuetStyle = look.let {
        it.copy(frost = it.frost * frost, darkening = it.darkening * darkening, perspective = (it.perspective * perspective).coerceIn(0f, 1f))
    }

    fun toJson(): JSONObject = JSONObject().put("style", style)
        .put("frost", frost.toDouble()).put("darkening", darkening.toDouble()).put("perspective", perspective.toDouble())
        .put("direction", direction).put("crackgate", crackgate).put("crackgateGlitchy", crackgateGlitchy)

    companion object {
        val FROST = 0f..2f
        val DARKENING = 0f..2f
        val PERSPECTIVE = 0f..1.33f

        /** Reads saved options; anything missing or out of range falls back to the default, never throws. */
        fun fromJson(json: JSONObject?): DuetOptions {
            if (json == null) return DuetOptions()
            fun f(key: String, range: ClosedFloatingPointRange<Float>) =
                json.optDouble(key, 1.0).toFloat().takeIf { !it.isNaN() }?.coerceIn(range) ?: 1f
            return DuetOptions(
                style = DuetStyles.from(json.optString("style")).id,
                frost = f("frost", FROST), darkening = f("darkening", DARKENING), perspective = f("perspective", PERSPECTIVE),
                direction = DuetDirection.from(json.optString("direction")).id,
                crackgate = json.optBoolean("crackgate", false), crackgateGlitchy = json.optBoolean("crackgateGlitchy", true),
            )
        }
    }
}
