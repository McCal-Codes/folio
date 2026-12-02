package com.mccal.folio

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance

/** WCAG contrast the Discover card's headlines should reach against what is behind them. */
internal const val NEWS_INK_MIN_CONTRAST = 4.5f

/**
 * The ink the Discover card draws with. It starts from Home's own ink (so it moves with Text color, Smart clock ink and
 * the other widgets) and only steps in when that ink would be hard to read on the card: the glass sitting over the
 * wallpaper's main color is worked out, and the other ink is used when Home's ink is under 4.5:1 there and the other
 * reaches it.
 *
 * A hand-picked Text color (Light or Dark) is never overridden, and with no wallpaper color to measure (Android shared
 * none, or a flat surface) Home's ink stands. The result depends only on its inputs, so it changes when the wallpaper,
 * the glass or the ink setting changes and never on its own.
 */
internal fun newsInkFor(ink: HomeInk, glass: Color, glassAlpha: Float, wallpaper: Int?): HomeInk {
    if (!ink.automatic || wallpaper == null) return ink
    val behind = glass.copy(alpha = glassAlpha.coerceIn(0f, 1f)).compositeOver(Color(wallpaper).copy(alpha = 1f))
    val other = HomeInk(dark = !ink.dark, automatic = true)
    val own = contrastRatio(ink.primary.luminance(), behind.luminance())
    if (own >= NEWS_INK_MIN_CONTRAST) return ink
    val alternative = contrastRatio(other.primary.luminance(), behind.luminance())
    return if (alternative >= NEWS_INK_MIN_CONTRAST && alternative > own) other else ink
}

/**
 * The ink of the card's two small labels that stand alone over the wallpaper (the topic name and the updated line). Home's secondary
 * ink is a fainter tint and was hard to read over busy wallpapers; this is the same ink at a higher strength, still Home's own
 * color (so it follows Text color) and never a new one.
 */
internal val HomeInk.newsLabel get() = primary.copy(alpha = if (dark) .85f else .9f)

/** Gives the Discover card's text [newsInkFor] in place of Home's ink. */
@Composable
internal fun ProvideNewsInk(content: @Composable () -> Unit) {
    val ink = LocalHomeInk.current
    val glass = Glass
    val alpha = LocalGlassLook.current.widget
    val wallpaper = LocalWallpaperTone.current.primary
    val news = remember(ink, glass, alpha, wallpaper) { newsInkFor(ink, glass, alpha, wallpaper) }
    CompositionLocalProvider(LocalHomeInk provides news, content = content)
}
