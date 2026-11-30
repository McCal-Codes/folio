package com.mccal.folio

/*
 * The Widgets page as a sheet over Home (FeatureGate.WIDGET_SHEET, the Mockup Lab's widget-picker-resize option A): a grab handle,
 * Home dimmed behind it, two resting heights (55% of the screen and full), a centered sheet two thirds of the width on the unfolded
 * screen and the full width on the cover. Everything here is plain arithmetic in dp so it can be tested without a phone.
 */

/** The share of the screen's height the sheet rests at when it is not full. */
internal const val PICKER_HALF_SHARE = .55f
/** The share of the screen's width the sheet takes on a wide (unfolded) screen, centered so Home shows on both sides. */
internal const val PICKER_WIDE_SHARE = 2f / 3f
/** How far below the half height a drag may pull the sheet before it stops following, as a share of the half height. */
internal const val PICKER_DRAG_FLOOR_SHARE = .7f
/** A release faster than this, in dp a second, settles in the direction of the flick whichever height is nearer. */
internal const val PICKER_FLICK_DP_PER_S = 800f
/** How much Home is dimmed behind the sheet. */
internal const val PICKER_SCRIM_ALPHA = .35f
/** From this sheet width, in dp, the apps stand in a list beside the gallery instead of a row of chips above it. */
internal const val PICKER_LIST_MIN_DP = 520f
/** The app list's width when no crease decides it. */
internal const val PICKER_LIST_DP = 264f
/** The narrowest and widest the app list may be when it is sized to end at the crease. */
internal const val PICKER_LIST_MIN_WIDTH_DP = 200f
internal const val PICKER_LIST_MAX_WIDTH_DP = 360f
/** The narrowest gallery column (GridCells.Adaptive's minimum), which the room after the crease must hold. */
internal const val PICKER_CARD_MIN_DP = 168f
/** The clear space kept each side of the crease: the same margin Control Center's two panes keep. */
internal const val PICKER_HINGE_MARGIN_DP = CC_TWO_PANE_HINGE_MARGIN_DP

/** Where the sheet stands across the screen, in dp from the left edge. */
internal data class PickerSheetFrame(val xDp: Float, val widthDp: Float)

/** The sheet's width and position: two thirds of the width and centered from [wideMinDp] (an unfolded Fold), the full width below it (the cover). */
internal fun pickerSheetFrame(windowWidthDp: Float, wideMinDp: Float = WIDE_PICKER_MIN_DP.toFloat()): PickerSheetFrame {
    if (windowWidthDp < wideMinDp) return PickerSheetFrame(0f, windowWidthDp)
    val width = Math.round(windowWidthDp * PICKER_WIDE_SHARE).toFloat()
    return PickerSheetFrame((windowWidthDp - width) / 2f, width)
}

/** The full height: from just below the status area and camera ([topInsetDp]) to the bottom of the screen. */
internal fun pickerFullHeight(windowHeightDp: Float, topInsetDp: Float): Float = (windowHeightDp - topInsetDp).coerceAtLeast(0f)

/** How much of the first card the half height keeps in view: enough to see there are widgets; the list scrolls inside the sheet for the rest. */
internal const val PICKER_PEEK_DP = 96f
/** The gap between the grid's rows (FolioSpace.COMFY), between the first heading and the first card. */
internal const val PICKER_ROW_GAP_DP = 14f
/** Half and full closer than this are one height: no handle, no expand or collapse, no drag. */
internal const val PICKER_MIN_HEIGHT_STEP_DP = 96f

/**
 * The least height the sheet needs to be useful when not full: the handle, the header (title, destination, search, chips), the first
 * heading of the gallery and [PICKER_PEEK_DP] of the first card under it, measured at the current text size, with the gesture bar under it.
 */
internal fun pickerMinHalfHeight(handleDp: Float, headerDp: Float, headingDp: Float, bottomInsetDp: Float): Float =
    handleDp + headerDp + headingDp + PICKER_ROW_GAP_DP + PICKER_PEEK_DP + bottomInsetDp

/** Whether the sheet has two heights here; when half and full are under [PICKER_MIN_HEIGHT_STEP_DP] apart it is one height, full. */
internal fun pickerHasTwoHeights(halfDp: Float, fullDp: Float): Boolean = fullDp - halfDp >= PICKER_MIN_HEIGHT_STEP_DP

/** The narrowest card in the sheet's gallery, so the pane beside the app list on the unfolded screen holds two cards across. */
internal const val PICKER_SHEET_CARD_MIN_DP = 128f

/** The gallery's column count for a pane [paneDp] wide, the count GridCells.Adaptive(cardMinDp) with [gapDp] between cards arrives at. */
internal fun pickerGalleryColumns(paneDp: Float, cardMinDp: Float, gapDp: Float = PICKER_ROW_GAP_DP): Int =
    maxOf(((paneDp + gapDp) / (cardMinDp + gapDp)).toInt(), 1)

/** The half height: 55% of the screen, grown to [minFitDp] when the content would not fit, and never past [fullDp]. */
internal fun pickerHalfHeight(windowHeightDp: Float, fullDp: Float, minFitDp: Float): Float =
    maxOf(windowHeightDp * PICKER_HALF_SHARE, minFitDp).coerceAtMost(fullDp)

/** How far a drag may move the sheet: a little below the half height, and no higher than full. */
internal fun pickerDragRange(halfDp: Float, fullDp: Float): ClosedFloatingPointRange<Float> =
    minOf(halfDp * PICKER_DRAG_FLOOR_SHARE, fullDp)..fullDp

/**
 * Whether a released drag settles at full height. [velocityDpPerS] is how fast the sheet was growing (positive while dragged up). A flick
 * goes the way it was thrown; a slow release goes to the nearer height, with a tie going to full.
 */
internal fun pickerSettlesFull(heightDp: Float, velocityDpPerS: Float, halfDp: Float, fullDp: Float): Boolean = when {
    velocityDpPerS >= PICKER_FLICK_DP_PER_S -> true
    velocityDpPerS <= -PICKER_FLICK_DP_PER_S -> false
    else -> kotlin.math.abs(fullDp - heightDp) <= kotlin.math.abs(heightDp - halfDp)
}

/** The app list beside the gallery when a crease runs through the row: the list ends a margin before it and the gallery starts a margin after. */
internal data class PickerHingeSplit(val listDp: Float, val galleryStartDp: Float)

/**
 * The split for a row [rowDp] wide whose vertical creases are [hingesDp] (from the row's start edge, as [ccHingeSpansDp] gives them), or null
 * when no crease lies inside the row or the list or the gallery would not get its least width there; the caller then uses [PICKER_LIST_DP].
 */
internal fun pickerHingeSplit(rowDp: Float, hingesDp: List<ClosedFloatingPointRange<Float>>): PickerHingeSplit? {
    val crease = hingesDp.filter { it.start > 0f && it.endInclusive < rowDp }.minByOrNull { it.start } ?: return null
    val list = crease.start - PICKER_HINGE_MARGIN_DP
    val gallery = crease.endInclusive + PICKER_HINGE_MARGIN_DP
    return if (list in PICKER_LIST_MIN_WIDTH_DP..PICKER_LIST_MAX_WIDTH_DP && rowDp - gallery >= PICKER_CARD_MIN_DP) PickerHingeSplit(list, gallery) else null
}

/** The height the sheet was last left at, for the life of the process only: it opens at half height after a restart. */
internal object PickerSheetMemory {
    @Volatile var full: Boolean = false
}
