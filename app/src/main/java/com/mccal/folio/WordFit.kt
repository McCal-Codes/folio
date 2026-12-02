package com.mccal.folio

import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints

/*
 * Labels that break only between words. Android's line breaker splits a word that is wider than its line ("Suggestion" / "s"),
 * so a label that must never do that is measured first: its type shrinks until its longest word fits, or the layout around it
 * makes room (fewer columns, controls on their own line). The decisions are pure functions so they can be tested.
 */

/** The words of [text], split on whitespace; a label's line can only break between these. */
internal fun labelWords(text: String): List<String> = text.split(Regex("\\s+")).filter { it.isNotEmpty() }

/** How wide the widest word of [text] is in [style], in pixels: the narrowest line it can be set on without a word breaking. */
internal fun TextMeasurer.longestWordWidth(text: String, style: TextStyle): Float =
    labelWords(text).maxOfOrNull { measure(it, style, maxLines = 1, softWrap = false, constraints = Constraints()).size.width.toFloat() } ?: 0f

/**
 * The scale (at most 1) that makes a word [longest] pixels wide fit [room], kept at or above [floor] so text never shrinks below
 * a set size. A word that already fits keeps the full size.
 */
internal fun wordFitScale(longest: Float, room: Float, floor: Float): Float =
    if (longest <= room || longest <= 0f) 1f else (room / longest).coerceIn(floor.coerceAtMost(1f), 1f)

/**
 * The most columns, between [min] and [max], whose cells are each at least [minCell] wide and wide enough for [labelNeed] plus
 * [gap] between neighbors, in [room]. [min] wins when even that does not fit, so there is always a grid.
 */
internal fun columnsForLabels(room: Float, minCell: Float, labelNeed: Float, gap: Float, min: Int, max: Int): Int {
    val cell = maxOf(minCell, labelNeed + gap)
    if (cell <= 0f) return max
    return (room / cell).toInt().coerceIn(min, max)
}

/**
 * Whether a settings row's controls go on their own line under its name: when the name's widest word ([longestWord]) does not
 * fit the room the controls leave it ([room]), or the name would take more than [maxLines] lines there ([lines]).
 */
internal fun stackRowControls(longestWord: Float, lines: Int, room: Float, maxLines: Int = 2): Boolean =
    longestWord > room || lines > maxLines

/**
 * Where a tile's label sits in its slot, so every tile in a row has its first line at the same height whether its label takes one
 * line or two: the first line starts where a one-line label is centered in a [minHeight] touch slot, and the slot grows to fit two
 * lines below that. Returns the first line's top and the slot's height, in the units given.
 */
internal fun tileLabelSlot(lineHeight: Float, minHeight: Float, lines: Int = 2): Pair<Float, Float> {
    val top = ((minHeight - lineHeight) / 2f).coerceAtLeast(0f)
    return top to maxOf(minHeight, top + lineHeight * lines)
}

/**
 * The share of a line a shrunk word is fitted to. Glyph widths do not scale exactly with the type size (hinting, rounding), so a
 * word fitted to the full line can come out a pixel too wide and still be split; fitting it to slightly less leaves room for that.
 */
internal const val WORD_FIT_SLACK = .94f
