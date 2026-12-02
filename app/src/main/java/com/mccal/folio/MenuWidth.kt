package com.mccal.folio

import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.LayoutModifier
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * How wide a floating menu may be: never narrower than its usual width [usual] (so a menu of short labels looks as
 * it always did), and never wider than the window [window] less [margin] on each side. A window too narrow even for
 * [usual] gives both ends the window's room. Every unit is the same (px or dp).
 */
internal fun menuWidthRange(usual: Float, window: Float, margin: Float): ClosedFloatingPointRange<Float> {
    val most = maxOf(0f, window - 2f * margin)
    return minOf(usual, most)..most
}

/**
 * The width a menu takes when its longest row needs [needed] to show on one line: that, kept inside
 * [menuWidthRange]. Past the maximum, a row's label wraps between words instead of being cut.
 */
internal fun menuWidth(needed: Float, usual: Float, window: Float, margin: Float): Float =
    needed.coerceIn(menuWidthRange(usual, window, margin))

/**
 * Sizes a floating menu to its longest row (the rows' widest one-line width), between [usual] and the window
 * [window] less [margin] on each side ([menuWidth]). The menu's rows must allow intrinsic measuring: a lazy list
 * inside would not.
 */
internal fun Modifier.menuWidth(usual: Dp, window: Dp, margin: Dp): Modifier {
    val range = menuWidthRange(usual.value, window.value, margin.value)
    return widthIn(min = range.start.dp, max = range.endInclusive.dp).width(IntrinsicSize.Max)
}

/**
 * Leaves this element out of its menu's width: a note under the rows (why editing is locked) wraps to the width the
 * rows chose instead of stretching the menu to its own one-line length.
 */
internal fun Modifier.ignoredByMenuWidth(): Modifier = this.then(IgnoredByMenuWidth)

private object IgnoredByMenuWidth : LayoutModifier {
    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }
    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurable: IntrinsicMeasurable, height: Int) = 0
    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurable: IntrinsicMeasurable, height: Int) = 0
}
