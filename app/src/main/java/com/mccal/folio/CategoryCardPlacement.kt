package com.mccal.folio

/** Where an open App Library category sits: its left and top edge and width, in the same units as what it was given. */
internal data class CardPlacement(val left: Float, val top: Float, val width: Float, val crossesFold: Boolean)

/**
 * An open category grows from its own tile ([FeatureGate.LIBRARY_REVAMP]), so it is placed over that tile: centered on it, then
 * kept inside the area. On a screen with a book fold ([fold], the hinge's left..right in the same units) the card stays in
 * the tile's half when at least [minWidth] fits there; otherwise it crosses the middle centered on the fold, so a grid with an
 * even number of columns puts its middle gutter on the hinge and no icon sits on it. Every edge keeps [margin] from the area.
 *
 * All values share one unit and one origin (the area's top left), so the caller can work in pixels or dp.
 */
internal fun categoryCardPlacement(
    tileLeft: Float, tileTop: Float, tileRight: Float, tileBottom: Float,
    areaWidth: Float, areaHeight: Float, cardHeight: Float,
    maxWidth: Float, minWidth: Float, margin: Float,
    fold: ClosedFloatingPointRange<Float>? = null,
): CardPlacement {
    val centerX = (tileLeft + tileRight) / 2
    val centerY = (tileTop + tileBottom) / 2
    val half = fold?.let { if (centerX < (it.start + it.endInclusive) / 2) 0f..it.start else it.endInclusive..areaWidth }
    val inHalf = half != null && half.endInclusive - half.start - 2 * margin >= minWidth
    val (bounds, width) = if (inHalf) half!! to minOf(maxWidth, half.endInclusive - half.start - 2 * margin)
        else (0f..areaWidth) to minOf(maxWidth, (areaWidth - 2 * margin).coerceAtLeast(0f))
    val crosses = fold != null && !inHalf
    val wantedLeft = if (crosses) (fold!!.start + fold.endInclusive) / 2 - width / 2 else centerX - width / 2
    val left = clampInto(wantedLeft, bounds.start + margin, bounds.endInclusive - margin - width)
    val top = clampInto(centerY - cardHeight / 2, margin, areaHeight - margin - cardHeight)
    return CardPlacement(left, top, width, crosses)
}

/** [value] kept between [low] and [high]; when the room is smaller than what is placed, the low edge wins so the start shows. */
private fun clampInto(value: Float, low: Float, high: Float): Float = if (high < low) low else value.coerceIn(low, high)
