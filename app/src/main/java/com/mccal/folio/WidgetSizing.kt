package com.mccal.folio

import kotlin.math.ceil

data class WidgetSpan(val width: Int, val height: Int)

data class WidgetGridSizing(
    val columns: Int,
    val rows: Int,
    /** Distance between adjacent grid lines. A widget's content is span * pitch - gap. */
    val cellWidthDp: Float,
    /** Conservative pitch when the UI has rows of different heights. */
    val cellHeightDp: Float,
    /** Largest row pitch, used to keep a provider maximum valid across mixed-height rows. */
    val maximumCellHeightDp: Float = cellHeightDp,
    val horizontalGapDp: Float = 0f,
    val verticalGapDp: Float = 0f,
    /** Exact pitches used to publish the content rectangle for an anchored placement. */
    val topRowHeightDp: Float = cellHeightDp,
    val appRowHeightDp: Float = cellHeightDp,
)

/**
 * Home's widget grid for [geometry] with [rows] rows: measured column width, the half-height widget rows' pitch and the app rows'
 * pitch. The widget gallery, a widget's Size menu and Android's Add to Home Screen card all size providers from this.
 */
fun homeWidgetGrid(geometry: HomeGeometry, rows: Int): WidgetGridSizing {
    val topPitch = (geometry.widgetHeight + 18f) / 2f
    return WidgetGridSizing(GRID_COLUMNS, rows, geometry.cellWidth, minOf(topPitch, geometry.rowHeight), maxOf(topPitch, geometry.rowHeight),
        10f, 18f, topRowHeightDp = topPitch, appRowHeightDp = geometry.rowHeight)
}

/**
 * The widget grid Home last measured, published by the Home screen, for a flow that sizes a widget while Home isn't drawn (Android's
 * Add to Home Screen card). Null until Home has been laid out once in this process.
 */
object MeasuredHomeGrid {
    @Volatile var grid: WidgetGridSizing? = null

    /** The measured grid with [rows] rows, or Folio's usual phone pitch on a cold start (about 90 dp columns, 97 dp widget rows, 88 dp app rows). */
    fun orFallback(rows: Int): WidgetGridSizing = grid?.copy(rows = rows)
        ?: WidgetGridSizing(GRID_COLUMNS, rows, 90f, 88f, 97f, 10f, 18f, topRowHeightDp = 97f, appRowHeightDp = 88f)
}

data class WidgetContentSize(val widthDp: Float, val heightDp: Float)

fun WidgetGridSizing.contentSize(column: Int, row: Int, spanX: Int, spanY: Int): WidgetContentSize {
    require(column >= 0 && row >= 0 && spanX > 0 && spanY > 0)
    fun rowTop(value: Int) = if (value <= 2) value * topRowHeightDp
        else 2 * topRowHeightDp + (value - 2) * appRowHeightDp
    return WidgetContentSize(
        (spanX * cellWidthDp - horizontalGapDp).coerceAtLeast(1f),
        (rowTop(row + spanY) - rowTop(row) - verticalGapDp).coerceAtLeast(1f),
    )
}

data class WidgetProviderSizing(
    val minWidthDp: Float,
    val minHeightDp: Float,
    val minResizeWidthDp: Float = 0f,
    val minResizeHeightDp: Float = 0f,
    val maxResizeWidthDp: Float = 0f,
    val maxResizeHeightDp: Float = 0f,
    val targetCellWidth: Int = 0,
    val targetCellHeight: Int = 0,
    val horizontalPaddingDp: Float = 0f,
    val verticalPaddingDp: Float = 0f,
    val resizeMode: Int = RESIZE_NONE,
) {
    val canResizeHorizontally get() = resizeMode and RESIZE_HORIZONTAL != 0
    val canResizeVertically get() = resizeMode and RESIZE_VERTICAL != 0

    companion object {
        const val RESIZE_NONE = 0
        const val RESIZE_HORIZONTAL = 1
        const val RESIZE_VERTICAL = 2
    }
}

data class WidgetSpanConstraints(
    val preferred: WidgetSpan,
    val minimum: WidgetSpan,
    val maximum: WidgetSpan,
    val canResizeHorizontally: Boolean,
    val canResizeVertically: Boolean,
    val minimumFitsGrid: Boolean = true,
)

/** True when [span] is within these limits, so an existing footprint can be kept when a different widget replaces the one in it. */
fun WidgetSpanConstraints.accepts(span: WidgetSpan): Boolean =
    span.width in minimum.width..maximum.width && span.height in minimum.height..maximum.height

/** Derives bounded spans; minimumFitsGrid reports when provider minima exceed the grid. */
fun widgetSpanConstraints(provider: WidgetProviderSizing, grid: WidgetGridSizing): WidgetSpanConstraints? {
    require(grid.columns > 0 && grid.rows > 0)
    require(grid.cellWidthDp > 0f && grid.cellHeightDp > 0f && grid.maximumCellHeightDp > 0f)
    require(grid.horizontalGapDp >= 0f && grid.verticalGapDp >= 0f)

    require(provider.horizontalPaddingDp >= 0f && provider.verticalPaddingDp >= 0f)
    fun widthSpan(size: Float) = spanForSize(size + provider.horizontalPaddingDp, grid.cellWidthDp, grid.horizontalGapDp)
    fun heightSpan(size: Float, pitch: Float = grid.cellHeightDp) =
        spanForSize(size + provider.verticalPaddingDp, pitch, grid.verticalGapDp)
    val legacyWidth = widthSpan(provider.minWidthDp)
    val legacyHeight = heightSpan(provider.minHeightDp)

    val resizeMinWidth = widthSpan(provider.minResizeWidthDp)
    val resizeMinHeight = heightSpan(provider.minResizeHeightDp)
    val declaredMaxWidth = widthSpan(provider.maxResizeWidthDp)
    val declaredMaxHeight = heightSpan(provider.maxResizeHeightDp, grid.maximumCellHeightDp)
    val maxWidth = (if (provider.maxResizeWidthDp > 0f) declaredMaxWidth else grid.columns)
        .coerceAtLeast(resizeMinWidth)
    val maxHeight = (if (provider.maxResizeHeightDp > 0f) declaredMaxHeight else grid.rows)
        .coerceAtLeast(resizeMinHeight)
    val targetPairValid = provider.targetCellWidth in resizeMinWidth..maxWidth &&
        provider.targetCellHeight in resizeMinHeight..maxHeight
    val preferredWidth = if (targetPairValid) provider.targetCellWidth else legacyWidth
    val preferredHeight = if (targetPairValid) provider.targetCellHeight else legacyHeight
    val minWidth = minOf(preferredWidth, resizeMinWidth)
    val minHeight = minOf(preferredHeight, resizeMinHeight)
    val effectiveMinWidth = if (provider.canResizeHorizontally) minWidth else preferredWidth
    val effectiveMinHeight = if (provider.canResizeVertically) minHeight else preferredHeight
    val effectiveMaxWidth = if (provider.canResizeHorizontally) maxWidth else preferredWidth
    val effectiveMaxHeight = if (provider.canResizeVertically) maxHeight else preferredHeight
    val boundedMinWidth = effectiveMinWidth.coerceIn(1, grid.columns)
    val boundedMinHeight = effectiveMinHeight.coerceIn(1, grid.rows)
    val boundedMaxWidth = effectiveMaxWidth.coerceIn(boundedMinWidth, grid.columns)
    val boundedMaxHeight = effectiveMaxHeight.coerceIn(boundedMinHeight, grid.rows)

    return WidgetSpanConstraints(
        preferred = WidgetSpan(
            preferredWidth.coerceIn(boundedMinWidth, boundedMaxWidth),
            preferredHeight.coerceIn(boundedMinHeight, boundedMaxHeight),
        ),
        minimum = WidgetSpan(boundedMinWidth, boundedMinHeight),
        maximum = WidgetSpan(boundedMaxWidth, boundedMaxHeight),
        canResizeHorizontally = provider.canResizeHorizontally,
        canResizeVertically = provider.canResizeVertically,
        minimumFitsGrid = effectiveMinWidth <= grid.columns && effectiveMinHeight <= grid.rows,
    )
}

private fun spanForSize(sizeDp: Float, cellDp: Float, gapDp: Float): Int =
    ceil(((sizeDp.coerceAtLeast(0f) + gapDp) / cellDp).toDouble()).toInt().coerceAtLeast(1)

/**
 * Size limits for Folio's own widgets, which have no provider to ask. Suggestions resizes freely, from one cell to the
 * whole 4 x 4 grid. Music is short enough for the Strip at its minimum (3 x 1: two columns of a phone leave no room for a title beside the controls) and square at its maximum for the Poster; the
 * others keep the defaults (null).
 */
fun builtinWidgetConstraints(id: Int): WidgetSpanConstraints? = when (id) {
    SUGGESTIONS_WIDGET -> WidgetSpanConstraints(
        preferred = WidgetSpan(2, 2), minimum = WidgetSpan(1, 1), maximum = WidgetSpan(GRID_COLUMNS, 4),
        canResizeHorizontally = true, canResizeVertically = true)
    MUSIC_WIDGET -> WidgetSpanConstraints(
        preferred = WidgetSpan(4, 2), minimum = WidgetSpan(MUSIC_MIN_COLUMNS, 1), maximum = WidgetSpan(GRID_COLUMNS, 4),
        canResizeHorizontally = true, canResizeVertically = true)
    // Photos: tall card for the unfolded left pane (2 x 3) by default, square (2 x 2) or a wide strip (4 x 1) when resized.
    PHOTO_WIDGET -> WidgetSpanConstraints(
        preferred = WidgetSpan(2, 3), minimum = WidgetSpan(2, 1), maximum = WidgetSpan(GRID_COLUMNS, 4),
        canResizeHorizontally = true, canResizeVertically = true)
    // Search: a strip (4 x 1) by default, a card with settings shortcuts from two rows up.
    SEARCH_WIDGET -> WidgetSpanConstraints(
        preferred = WidgetSpan(GRID_COLUMNS, 1), minimum = WidgetSpan(3, 1), maximum = WidgetSpan(GRID_COLUMNS, 2),
        canResizeHorizontally = true, canResizeVertically = true)
    // Discover: Google News stories. Wide and two rows high by default (a header and two stories), down to a 2 x 1 strip with one story
    // and up to the whole 4 x 4 for six.
    DISCOVER_WIDGET -> WidgetSpanConstraints(
        preferred = WidgetSpan(GRID_COLUMNS, 2), minimum = WidgetSpan(2, 1), maximum = WidgetSpan(GRID_COLUMNS, 4),
        canResizeHorizontally = true, canResizeVertically = true)
    // Weather: a 2 x 2 card with today; from 2 x 1 (the temperature and its condition) to the page width, where the next three days join it.
    WEATHER_WIDGET -> WidgetSpanConstraints(
        preferred = WidgetSpan(2, 2), minimum = WidgetSpan(2, 1), maximum = WidgetSpan(GRID_COLUMNS, 2),
        canResizeHorizontally = true, canResizeVertically = true)
    else -> null
}

/** The size a built-in widget starts at: its own preferred size, or the Clock's and Date's 2 × 2 (the Big Clock is as wide as the page). */
fun builtinDefaultSpan(id: Int): WidgetSpan =
    builtinWidgetConstraints(id)?.preferred ?: WidgetSpan(if (id == BIG_CLOCK_WIDGET) GRID_COLUMNS else 2, 2)
