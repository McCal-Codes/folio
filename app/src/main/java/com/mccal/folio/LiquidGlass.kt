package com.mccal.folio

import androidx.compose.ui.graphics.Color
import org.json.JSONArray
import org.json.JSONObject

/**
 * What the glass is made of. Clear is the faint white the look started with; Tinted takes the background's own color, more
 * opaque, for people who find Clear hard to read (iOS 26.1 offers the same two); Color is one the person picks.
 */
enum class LiquidLook(@androidx.annotation.StringRes val label: Int) { CLEAR(R.string.clear), TINTED(R.string.tinted), COLOR(R.string.color) }

/**
 * Where the editing panel sits on a wide window. The same three places, and the same names, as Control Center's side choice
 * ([CcSide]); kept as its own type because it is saved with Home's settings.
 */
enum class PanelSide(@androidx.annotation.StringRes val label: Int) { LEFT(R.string.cc_side_left), MIDDLE(R.string.cc_side_middle), RIGHT(R.string.cc_side_right) }

/** The things on Home that can wear Liquid Glass, as the sheet's Use On switches group them. */
enum class LiquidSurface(@androidx.annotation.StringRes val label: Int) {
    /** The dock and the status capsule: one side rail on a wide window. */
    DOCK(R.string.liquid_use_dock),
    /** Home's widgets, and Today View's search bar and cards. */
    WIDGETS(R.string.liquid_use_widgets),
    /** The App Library panel and its category tiles. */
    LIBRARY(R.string.app_library),
    /** Home's round and capsule buttons. */
    BUTTONS(R.string.liquid_use_buttons),
}

/**
 * Liquid Glass (Settings › Wallpaper & Appearance): a clear glass with an edge that bends the picture behind Home, in place of
 * the frost on the surfaces in [LiquidSurface]. Off until someone turns it on; every other value starts at the look the
 * contribution shipped with, so turning it on gives that look and nothing has to be set.
 */
data class LiquidGlass(
    val on: Boolean = false,
    val look: LiquidLook = LiquidLook.CLEAR,
    /** How far the edge bends the picture, 0 to 1. It drives the edge's width and its strength together. */
    val intensity: Float = .5f,
    /** The color of the Color look, as 0xAARRGGBB. */
    val tint: Long = DEFAULT_TINT,
    /** How much of the tint the glass carries (Tinted and Color), 0 to 1. */
    val strength: Float = .45f,
    /** The bright line along the edge, 0 to 1. */
    val shine: Float = .85f,
    /** How much of the background's color the edge picks up, 0 to 1. */
    val edgeColor: Float = .35f,
    /** How much darker the inside of the glass is in Dark Appearance, 0 to [MAX_DARKEN]. */
    val darken: Float = .30f,
    /** Surfaces that keep their usual glass. Empty means Liquid Glass is used everywhere. */
    val unused: Set<LiquidSurface> = emptySet(),
    /** Where the editing panel sits on a wide window. Not part of the look. */
    val side: PanelSide = PanelSide.RIGHT,
    val saved: List<Long> = emptyList(),
    val recent: List<Long> = emptyList(),
) {
    /** The edge's width as a share of the element's shorter side. */
    val bevel: Float get() = .30f * intensity
    /** How strongly the edge bends what is behind it. */
    val bend: Float get() = 2f * intensity

    fun uses(surface: LiquidSurface) = surface !in unused

    /** The look alone, for telling whether anything a person would see has changed. */
    fun sameLookAs(other: LiquidGlass) = copy(side = other.side, saved = other.saved, recent = other.recent) == other

    /** This color goes to the front of the recent ones, unless it is saved already. */
    fun remembering(color: Long): LiquidGlass =
        if (color in saved) this else copy(recent = (listOf(color) + recent.filter { it != color }).take(MAX_RECENT))

    fun saving(color: Long): LiquidGlass =
        if (color in saved) this else copy(saved = (listOf(color) + saved).take(MAX_SAVED), recent = recent.filter { it != color })

    /** Everything a person can set, back to the start; what they saved stays, and so does whether it is on. */
    fun reset() = LiquidGlass(on = on, side = side, saved = saved, recent = recent)

    fun toJson(): JSONObject = JSONObject().put("on", on).put("look", look.name).put("intensity", intensity.toDouble()).put("tint", tint)
        .put("strength", strength.toDouble()).put("shine", shine.toDouble()).put("edge", edgeColor.toDouble()).put("darken", darken.toDouble())
        .put("unused", JSONArray(unused.map { it.name })).put("side", side.name).put("saved", JSONArray(saved)).put("recent", JSONArray(recent))

    companion object {
        const val DEFAULT_TINT = FolioColors.Value.BlueOnDark
        const val MAX_DARKEN = .6f
        const val MAX_SAVED = 3
        const val MAX_RECENT = 2

        /** Never throws: a missing or damaged value falls back to its default, so an old save or a hand-edited backup still loads. */
        fun fromJson(j: JSONObject?): LiquidGlass {
            if (j == null) return LiquidGlass()
            val d = LiquidGlass()
            fun share(key: String, fallback: Float, max: Float = 1f) = j.optDouble(key, fallback.toDouble()).toFloat().let { if (it.isNaN()) fallback else it.coerceIn(0f, max) }
            fun colors(key: String, max: Int) = j.optJSONArray(key)?.let { a -> (0 until a.length()).mapNotNull { i -> a.optLong(i, -1L).takeIf { it >= 0 }?.let(::opaque) } }.orEmpty().distinct().take(max)
            return LiquidGlass(
                on = j.optBoolean("on", false),
                look = LiquidLook.entries.firstOrNull { it.name == j.optString("look") } ?: d.look,
                intensity = share("intensity", d.intensity),
                tint = opaque(j.optLong("tint", d.tint)),
                strength = share("strength", d.strength), shine = share("shine", d.shine), edgeColor = share("edge", d.edgeColor),
                darken = share("darken", d.darken, MAX_DARKEN),
                unused = j.optJSONArray("unused")?.let { a -> (0 until a.length()).mapNotNull { i -> LiquidSurface.entries.firstOrNull { it.name == a.optString(i) } } }.orEmpty().toSet(),
                side = PanelSide.entries.firstOrNull { it.name == j.optString("side") } ?: d.side,
                saved = colors("saved", MAX_SAVED), recent = colors("recent", MAX_RECENT),
            )
        }

        /** A stored color with its alpha forced to opaque, whatever was written. */
        internal fun opaque(color: Long) = (color and 0xFFFFFFL) or FolioColors.Value.Black
    }
}

/**
 * Whether Liquid Glass draws at all. The clear fill and the edge go together or not at all: a clear fill with no edge leaves an
 * element with nothing to see but its text on the wallpaper.
 *
 * It takes all four: Android 13 for the shader, the switch (off until someone turns it on), glass that is not set to solid
 * (Reduce Transparency), and Folio's own background behind Home, since that is the only picture the edge can bend. With the
 * system wallpaper behind Home there is no picture to read, so every element keeps its usual glass.
 */
internal fun liquidGlassShows(sdk: Int, switchOn: Boolean, solidGlass: Boolean, hasPicture: Boolean): Boolean =
    sdk >= 33 && switchOn && !solidGlass && hasPicture

/**
 * Liquid Glass as Home's elements see it. With Android's wallpaper behind Home there is nothing of Folio's on screen for the
 * edge to bend: a picture of Folio's may still be saved from before, but it is not the one being shown, and bending it would
 * put a different picture in every edge. So there it reads as off and every element keeps its usual glass. The saved settings
 * are not changed, and it is back the moment a Folio background is.
 */
internal fun LiquidGlass.behind(systemWallpaper: Boolean): LiquidGlass = if (systemWallpaper && on) copy(on = false) else this

/** Neutral gray, for a background Folio has no color for yet. */
private val NO_COLOR = FolioColors.Value.Gray.toInt()

/**
 * The Tinted look's color: the background's own, pushed away from Home's text so the text reads on it (darker under white
 * text, lighter under dark text).
 */
internal fun liquidTintedColor(background: Int?, inkDark: Boolean): Int =
    mixRgb(background ?: NO_COLOR, if (inkDark) WHITE else BLACK, .45f)

/**
 * What an element paints under its edge in place of its frost. [clearAlpha] is the faint white of the Clear look, which a few
 * elements set for themselves (a category tile in light appearance is a touch more solid than the panel it sits on).
 */
internal fun liquidFill(glass: LiquidGlass, clearAlpha: Float, background: Int?, inkDark: Boolean): Color = when (glass.look) {
    LiquidLook.CLEAR -> Color.White.copy(alpha = clearAlpha)
    LiquidLook.TINTED -> Color(liquidTintedColor(background, inkDark)).copy(alpha = .25f + .5f * glass.strength)
    LiquidLook.COLOR -> Color(glass.tint.toInt()).copy(alpha = .10f + .6f * glass.strength)
}

/** The black laid inside the glass in Dark Appearance. An element on another glass panel (a category tile) takes a little more. */
internal fun liquidDarken(glass: LiquidGlass, dark: Boolean, onGlass: Boolean = false): Float =
    if (!dark) 0f else (glass.darken + if (onGlass) .10f else 0f).coerceIn(0f, .75f)

/**
 * How well Home's text reads on the glass, as a WCAG contrast ratio against what is under it: the background's average color
 * ([behind]), Home's dim in Dark Appearance, the glass's own darkening and its fill, in the order they are drawn.
 */
internal fun liquidContrast(glass: LiquidGlass, behind: Int, dark: Boolean, dim: Float, inkDark: Boolean, background: Int?): Float {
    val fill = liquidFill(glass, .04f, background, inkDark)
    var under = mixRgb(behind, BLACK, dim.coerceIn(0f, 1f))
    under = mixRgb(under, argbOf(fill), fill.alpha)
    under = mixRgb(under, BLACK, liquidDarken(glass, dark))
    return contrastRatio(under, if (inkDark) INK_DARK else WHITE)
}

/** Home's dark text, FolioColors.SecondaryBackground, as the readable check uses it. */
private val INK_DARK = FolioColors.Value.SecondaryBackground.toInt()

/** The least contrast text needs on glass to count as easy to read: WCAG's 3 to 1 for large and bold text, which Home's labels are. */
internal const val LIQUID_READABLE = 3f

/**
 * The smallest change that makes text on the glass easy to read, or the glass unchanged when none does. In order: Clear
 * becomes Tinted; the tint gets stronger; in Dark Appearance the glass darkens; a Tinted that still does not read carries on
 * from its own color as a Color; and a Color moves lighter or darker, away from the text. Hue and saturation are never touched.
 */
internal fun liquidMadeReadable(glass: LiquidGlass, behind: Int, dark: Boolean, dim: Float, inkDark: Boolean, background: Int?): LiquidGlass {
    fun reads(g: LiquidGlass) = liquidContrast(g, behind, dark, dim, inkDark, background) >= LIQUID_READABLE
    if (reads(glass)) return glass
    var g = if (glass.look == LiquidLook.CLEAR) glass.copy(look = LiquidLook.TINTED) else glass
    repeat(200) {
        if (reads(g)) return g
        g = when {
            g.strength < 1f -> g.copy(strength = (g.strength + .05f).coerceAtMost(1f))
            dark && g.darken < LiquidGlass.MAX_DARKEN -> g.copy(darken = (g.darken + .05f).coerceAtMost(LiquidGlass.MAX_DARKEN))
            // Tinted has given all it can: its color, as a Color, can go further from the text than the background's own allows.
            g.look == LiquidLook.TINTED -> g.copy(look = LiquidLook.COLOR, tint = colorLong(liquidTintedColor(background, inkDark)))
            else -> {
                val hsl = rgbToHsl(g.tint.toInt())
                val lightness = (hsl[2] + if (inkDark) .04f else -.04f).coerceIn(0f, 1f)
                if (lightness == hsl[2]) return glass
                g.copy(tint = colorLong(hslToRgb(hsl[0], hsl[1], lightness)))
            }
        }
    }
    return if (reads(g)) g else glass
}

/** The average color of a picture's pixels, opaque. */
internal fun averageColor(pixels: IntArray): Int {
    if (pixels.isEmpty()) return NO_COLOR
    var r = 0L; var g = 0L; var b = 0L
    for (p in pixels) { r += p shr 16 and 0xFF; g += p shr 8 and 0xFF; b += p and 0xFF }
    val n = pixels.size
    return BLACK or ((r / n).toInt() shl 16) or ((g / n).toInt() shl 8) or (b / n).toInt()
}

/**
 * The color a given share of the way up a picture's pixels when they are ranked from darkest to lightest: .15 is one of its
 * dark parts, .85 one of its light parts. The readable check uses these rather than the average, because text has to read
 * over the worst part of the picture it can land on: white text over the light parts, dark text over the dark ones.
 */
internal fun backgroundTone(pixels: IntArray, share: Float): Int {
    if (pixels.isEmpty()) return NO_COLOR
    val ranked = pixels.sortedBy { relativeLuminance(it) }
    return ranked[(share.coerceIn(0f, 1f) * (ranked.size - 1)).toInt()] or BLACK
}

/**
 * Up to [count] colors that stand for a picture: the ones that cover the most of it, counted with a lean toward the vivid and
 * away from near-black and near-white, and far enough apart that no two look the same. The picker offers them first, so a
 * tint that goes with the background is one tap away.
 */
internal fun backgroundSuggestions(pixels: IntArray, count: Int = 4): List<Int> {
    class Bucket { var n = 0; var r = 0L; var g = 0L; var b = 0L }
    val buckets = HashMap<Int, Bucket>()
    for (p in pixels) {
        val r = p shr 16 and 0xFF; val g = p shr 8 and 0xFF; val b = p and 0xFF
        val e = buckets.getOrPut((r shr 5 shl 6) or (g shr 5 shl 3) or (b shr 5)) { Bucket() }
        e.n++; e.r += r; e.g += g; e.b += b
    }
    val ranked = buckets.values.map { e ->
        val color = BLACK or ((e.r / e.n).toInt() shl 16) or ((e.g / e.n).toInt() shl 8) or (e.b / e.n).toInt()
        val hsl = rgbToHsl(color)
        color to e.n * (1f + hsl[1]) * if (hsl[2] > .08f && hsl[2] < .94f) 1f else .2f
    }.sortedByDescending { it.second }
    val picked = ArrayList<Int>()
    for ((color, _) in ranked) {
        if (picked.none { rgbDistance(it, color) <= 70f }) picked += color
        if (picked.size == count) break
    }
    return picked
}

/** A corner radius larger than any element, for capsules and circles: the edge then takes half the shorter side. */
internal const val LIQUID_CAPSULE = Float.MAX_VALUE

/** The editing panel is a panel beside Home on a window this wide (dp), and a sheet along the bottom on a narrower one. */
internal const val LIQUID_PANEL_BESIDE_DP = 600

/** Decided by the window's size, never by the device, so a fold, a tablet and a phone on its side all get what fits them. */
internal fun liquidPanelBeside(windowWidthDp: Int): Boolean = windowWidthDp >= LIQUID_PANEL_BESIDE_DP

/** Where a dragged panel settles: the third of the window its middle is over. */
internal fun panelSideAt(panelCenterX: Float, windowWidth: Float): PanelSide = when {
    windowWidth <= 0f -> PanelSide.RIGHT
    panelCenterX < windowWidth / 3f -> PanelSide.LEFT
    panelCenterX > windowWidth * 2f / 3f -> PanelSide.RIGHT
    else -> PanelSide.MIDDLE
}

/** The panel's left edge for a side, given the room left over beside it. */
internal fun panelX(side: PanelSide, room: Float): Float = when (side) {
    PanelSide.LEFT -> 0f
    PanelSide.MIDDLE -> room / 2f
    PanelSide.RIGHT -> room
}.coerceAtLeast(0f)
