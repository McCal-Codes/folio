package com.mccal.folio

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** How big a folder's card is, and how many grid columns its apps are laid out in when Folio sized it. */
internal data class FolderCard(val width: Float, val height: Float, val columns: Int)

/**
 * The size of an open folder's card. A folder nobody has resized by hand fits its apps: just enough columns and rows for them at the
 * folder's own icon size and label height, plus the paddings, never past the old default (which is the most it can be) and never
 * smaller than one row under the title bar. A size the person made by hand always wins, as it did before.
 *
 * Pure, so the numbers can be tested for both screens and for large text; [FolderPanel] only feeds it what it measured.
 */
internal object FolderSizing {
    /** The floors of a hand-made size. */
    const val MIN_W = 280f
    const val MIN_H = 220f
    const val COVER_MAX_W = 520f
    const val REGULAR_MAX_W = 640f
    const val COVER_MAX_H = 560f
    const val REGULAR_MAX_H = 620f
    /** The default height was 560 dp out of that screen class's own 560 or 620 dp ceiling. */
    const val DEFAULT_H = 560f

    /** One app's cell is this wide (what the grid's Adaptive cells have always been). */
    const val CELL_W = 84f
    private const val PADDING = FolioSpace.XL.toFloat()
    private const val COLUMN_GAP = FolioSpace.SMALL.toFloat()
    private const val ROW_GAP = FolioSpace.COMPACT.toFloat()
    /** The grid's own bottom padding. */
    private const val GRID_BOTTOM = 12f
    /** Label text: the default 16 sp line of labelMedium (and labelSmall), which follows the font scale. */
    private const val LABEL_LINE_SP = 16f
    private const val LABEL_LINES = 2
    private const val TITLE_SP = 28f
    /** Characters of the title the header is kept wide enough for, at about half an em each. */
    private const val TITLE_CHARS = 8

    /** One row of icons: the cell's padding, the icon, the gap, and the label's two lines (one more for a work or unavailable app). */
    fun rowHeight(fontScale: Float, profileLine: Boolean): Float =
        2 * FolioSpace.COMPACT + FolderBadge.ICON + FolioSpace.SNUG +
            (LABEL_LINES + if (profileLine) 1 else 0) * LABEL_LINE_SP * fontScale

    /** The narrowest card whose header (the title and the three-dot button, with room for the first words at this text size) does not clip. */
    fun minWidth(fontScale: Float): Float = 2 * FolioTouch.MIN + TITLE_CHARS * TITLE_SP * fontScale / 2f

    private fun gridHeight(rows: Int, rowHeight: Float) = rows * rowHeight + (rows - 1) * ROW_GAP + GRID_BOTTOM + 2 * PADDING
    private fun gridWidth(columns: Int) = columns * CELL_W + (columns - 1) * COLUMN_GAP + 2 * PADDING

    /**
     * @param count apps in the folder
     * @param handMade the size saved from a corner drag, or null if the folder was never resized
     * @param maxHeight the tallest card that fits the screen under its title, between the margins (what the panel measured)
     * @param columnSetting the Folder columns setting, 0 for as many as fit
     */
    fun card(
        count: Int, handMade: FolderSize?, screenWidth: Float, fontScale: Float, regular: Boolean, maxHeight: Float,
        columnSetting: Int = 0, profileLine: Boolean = false,
    ): FolderCard {
        val maxW = if (regular) REGULAR_MAX_W else COVER_MAX_W
        val maxH = max(maxHeight, MIN_H)
        if (handMade != null) {
            return FolderCard(handMade.width.coerceIn(MIN_W, maxW), handMade.height.coerceIn(MIN_H, maxH), columnSetting)
        }
        // Today's default is the most an unsized folder may take.
        val widthCap = (screenWidth * .86f).coerceIn(MIN_W, maxW)
        val row = rowHeight(fontScale, profileLine)
        val minW = minWidth(fontScale).coerceAtMost(widthCap)
        val fitting = max(1, floor((widthCap - 2 * PADDING + COLUMN_GAP) / (CELL_W + COLUMN_GAP)).toInt())
        val maxColumns = if (columnSetting > 0) min(columnSetting, fitting) else fitting
        val apps = max(count, 1)
        val minH = gridHeight(1, row)
        val heightCap = (maxH * (DEFAULT_H / if (regular) REGULAR_MAX_H else COVER_MAX_H)).coerceIn(MIN_H, maxH).coerceAtLeast(minH)
        // A roughly square block of icons, then wider while the screen has the width and the rows would not fit.
        var columns = min(max(ceil(sqrt(apps.toFloat())).toInt(), 1), maxColumns)
        while (columns < maxColumns && gridHeight(ceil(apps / columns.toFloat()).toInt(), row) > heightCap) columns++
        val rows = ceil(apps / columns.toFloat()).toInt()
        return FolderCard(gridWidth(columns).coerceIn(minW, widthCap), gridHeight(rows, row).coerceIn(minH, heightCap), columns)
    }
}
