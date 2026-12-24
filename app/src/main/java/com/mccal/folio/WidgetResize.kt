package com.mccal.folio

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

/**
 * One widget being resized on Home: which slot the handles are on, how many cells it covers while the drag is
 * going on, what the widget itself will allow, and the pitches that turn a finger's travel into whole cells.
 *
 * These were eight separate pieces of state in [LauncherScreen], set together and cleared together. A resize never
 * outlived the activity — [slot] was only ever `remember`ed — so gathering the rest behind it changes nothing about
 * when a half-finished resize disappears.
 */
@Stable
internal class WidgetResize {
    /** The placement slot under the handles, or null when no widget is being resized. */
    var slot by mutableStateOf<Int?>(null)
        private set

    /** What the widget itself allows; null for a widget that hasn't said. */
    var constraints by mutableStateOf<WidgetSpanConstraints?>(null)
        private set

    /** Cells the widget covers as the drag goes on, before anything is committed. */
    var width by mutableIntStateOf(1)
    var height by mutableIntStateOf(1)

    /** A cell's width and a row's height in pixels, plus the two pitches the top rows and the app rows use. */
    var pitchX by mutableFloatStateOf(1f)
    var topPitch by mutableFloatStateOf(1f)
    var appPitch by mutableFloatStateOf(1f)

    /**
     * The Home page's measured geometry and whether its widgets keep their free offset (not on two-column or half-folded pages):
     * the resize preview draws from these, the same numbers the page draws its widgets from.
     */
    var geometry by mutableStateOf<HomeGeometry?>(null)
    var free by mutableStateOf(true)

    /** Why the size under the finger isn't the one asked for, when it isn't (shown beside the handle). */
    var limit by mutableStateOf(ResizeLimit.NONE)

    val active: Boolean get() = slot != null

    fun start(slot: Int, width: Int, height: Int, constraints: WidgetSpanConstraints?) {
        this.slot = slot
        this.width = width
        this.height = height
        this.constraints = constraints
        limit = ResizeLimit.NONE
    }

    fun stop() {
        slot = null
    }
}

@Composable
internal fun rememberWidgetResize(): WidgetResize = remember { WidgetResize() }

/** Where a widget draws on its page, in dp from the page's top-left: the same numbers for Home and for the resize preview. */
internal data class WidgetFrame(val x: Float, val y: Float, val width: Float, val height: Float)

/**
 * The frame Home draws [placement] in at [row] (its display row), on [cells]. [free] is whether the page honors a widget's
 * free offset (not on two-column or half-folded pages). [rowTop] is the page's row line, which may include a fold shift.
 */
internal fun widgetFrame(cells: HomeCellLayout, placement: WidgetPlacement, row: Int, free: Boolean,
    rowTop: (Int) -> Float = cells::y): WidgetFrame {
    // The distance a whole row is on the side the offset goes: a clock nudged up from row 2 sits in the half-height rows above it.
    val rowPitch = if (placement.offsetY < 0f && row > 0) rowTop(row) - rowTop(row - 1)
        else if (row + 1 < GRID_ROWS) rowTop(row + 1) - rowTop(row) else rowTop(row) - rowTop(row - 1)
    return WidgetFrame(
        x = cells.x(placement.column, row) + WIDGET_SIDE_MARGIN + if (free) cells.cellWidth * placement.offsetX else 0f,
        y = rowTop(row) + if (free) rowPitch * placement.offsetY else 0f,
        width = (cells.cellWidth * placement.spanX - 2 * WIDGET_SIDE_MARGIN).coerceAtLeast(1f),
        height = (cells.spanHeight(row, placement.spanY) - WIDGET_BOTTOM_MARGIN).coerceAtLeast(48f),
    )
}

/** The space, in dp, a Home widget leaves on each side of its cells, and under them (its label row's room). */
internal const val WIDGET_SIDE_MARGIN = 5f
internal const val WIDGET_BOTTOM_MARGIN = 18f

/** A widget's display row: the retained overflow widget (stored under the grid) draws right after the page's shown rows. */
internal fun displayHomeRow(row: Int, shownRows: Int) = if (row >= GRID_ROWS) shownRows + row - GRID_ROWS else row

/** The cells a Home page draws on: Home lays a page out from its widgets (stacked, or two columns that never cut one). */
internal fun homePageCells(geometry: HomeGeometry, pageWidgets: List<WidgetPlacement>, shownRows: Int): HomeCellLayout =
    HomeCellLayout.forPage(geometry, pageWidgets.map { displayHomeRow(it.row, shownRows) to it.spanY })

/** The frame Home draws the widget at [slot] in for [layout], or null when it isn't on Home. */
internal fun committedWidgetFrame(geometry: HomeGeometry, layout: HomeLayout, slot: Int, appRows: Int, free: Boolean): WidgetFrame? {
    val placement = layout.placement(slot) ?: return null
    val widgets = layout.widgetPlacements.filter { it.page == placement.page }
    val shown = shownHomeRows(appRows, layout.slotsForPage(placement.page), widgets)
    return widgetFrame(homePageCells(geometry, widgets, shown), placement, displayHomeRow(placement.row, shown), free)
}

/**
 * The app rows Home edits with: those of the screen Home is on ([LauncherState.homeAppRowsFor]), the same rows its live
 * previews use, so what Apply or a drop commits is what was shown. Before Home has said which screen it is on (the Add to
 * Home Screen card can arrive first), the fewest rows any screen fits.
 */
internal fun LauncherState.editRowsOn(screen: LayoutScreen?): Int = screen?.let(::homeAppRowsFor) ?: homeAppRows

/** The rows a resize on [screen] previews with: the rows Home shows there. */
internal fun LauncherState.resizePreviewRows(screen: LayoutScreen): Int = homeAppRowsFor(screen)

/** The rows Apply commits a resize on [screen] with. */
internal fun LauncherState.resizeCommitRows(screen: LayoutScreen): Int = editRowsOn(screen)

/**
 * The span whose far edge lies nearest [edge] (dp from the widget's near edge), from [min] to [max]. [line] is the
 * distance from the near edge to the far edge of a span of that many cells. The near edge never moves, so the opposite
 * corner stays anchored, and the handle is on the grid line nearest the finger whatever the rows' heights.
 */
internal fun nearestSpan(edge: Float, min: Int, max: Int, line: (Int) -> Float): Int =
    (min..max.coerceAtLeast(min)).minBy { kotlin.math.abs(line(it) - edge) }

/**
 * The rows a resize handle dragged [dragDp] from a widget of [start] rows at [row] asks for, before any limit. It looks one row
 * past the grid, so a drag beyond the last row is told apart from one that stops on it (and can be explained).
 */
internal fun resizeRowsWanted(cells: HomeCellLayout, row: Int, start: Int, dragDp: Float): Int =
    nearestSpan(cells.spanHeight(row, start) + dragDp, 1, GRID_ROWS - row + 1) { cells.spanHeight(row, it) }

/** The columns a resize handle dragged [dragDp] from a widget of [start] columns asks for, before any limit. */
internal fun resizeColumnsWanted(cellWidth: Float, column: Int, start: Int, dragDp: Float): Int =
    nearestSpan(start * cellWidth + dragDp, 1, GRID_COLUMNS - column + 1) { it * cellWidth }

/** [resizeRowsWanted] kept within [min]..[max]. */
internal fun resizeRowsForDrag(cells: HomeCellLayout, row: Int, start: Int, dragDp: Float, min: Int, max: Int): Int =
    resizeRowsWanted(cells, row, start, dragDp).coerceIn(min, max.coerceAtLeast(min))

/** Why a resize can't have the size asked for; [NONE] when it can. */
internal enum class ResizeLimit { NONE, SMALLEST, LARGEST, PAGE_EDGE, WIDGET_IN_WAY, NO_ROOM_FOR_APPS }

/** The limits a widget at [placement] resizes within on a page of [pageRows] rows: (min width, min height, max width, max height). */
internal data class ResizeBounds(val minWidth: Int, val minHeight: Int, val maxWidth: Int, val maxHeight: Int,
    /** The provider's own largest size, before the page's edge; null when it hasn't said. */
    val providerMaxWidth: Int?, val providerMaxHeight: Int?) {
    val feasible get() = minWidth <= maxWidth && minHeight <= maxHeight

    /** Why [wanted] became [allowed] along one direction, or [ResizeLimit.NONE]. */
    fun clampReason(wanted: Int, allowed: Int, min: Int, providerMax: Int?): ResizeLimit = when {
        wanted == allowed -> ResizeLimit.NONE
        wanted < min -> ResizeLimit.SMALLEST
        providerMax != null && allowed >= providerMax -> ResizeLimit.LARGEST
        else -> ResizeLimit.PAGE_EDGE
    }
}

/** Why a direction the widget doesn't resize in stays at [current] when [wanted] asks for another size. */
internal fun fixedSizeReason(wanted: Int, current: Int): ResizeLimit = when {
    wanted > current -> ResizeLimit.LARGEST
    wanted < current -> ResizeLimit.SMALLEST
    else -> ResizeLimit.NONE
}

/** Folio's defaults for a widget that hasn't said (2 x 2 at least), within the page and the provider's limits. */
internal fun resizeBounds(placement: WidgetPlacement, constraints: WidgetSpanConstraints?, pageRows: Int): ResizeBounds = ResizeBounds(
    minWidth = constraints?.minimum?.width ?: 2, minHeight = constraints?.minimum?.height ?: 2,
    maxWidth = minOf(GRID_COLUMNS - placement.column, constraints?.maximum?.width ?: GRID_COLUMNS),
    maxHeight = minOf(pageRows - placement.row, constraints?.maximum?.height ?: GRID_ROWS),
    providerMaxWidth = constraints?.maximum?.width?.takeIf { it < GRID_COLUMNS - placement.column },
    providerMaxHeight = constraints?.maximum?.height?.takeIf { it < pageRows - placement.row })

/**
 * How far right (or left, if negative) to move the resize label so it stays inside Home's safe-area layer, [margin] in from its edges.
 * The label hangs left from [anchorRight] (beside the handle), so next to a narrow widget in the left columns it started off the
 * screen. [layerWidth] 0 (not yet measured) keeps only the left edge. All in the layer's px.
 */
internal fun resizeLabelShift(anchorRight: Float, labelWidth: Float, layerWidth: Float, margin: Float): Float {
    val left = anchorRight - labelWidth
    val maxLeft = if (layerWidth > 0f) (layerWidth - margin - labelWidth).coerceAtLeast(margin) else Float.MAX_VALUE
    return left.coerceIn(margin, maxLeft) - left
}

/** Why Resize on Home can't change a widget at all, said before any drag (the menu's row and the resize overlay). */
internal enum class ResizeBlock(@androidx.annotation.StringRes val reason: Int) {
    /** Its app gave no size information (gone, or not answering), so there are no limits to resize within. */
    NO_SIZE_INFO(R.string.widget_resize_no_size_info),
    NOT_IN_GRID(R.string.move_this_widget_into_the_six_row_grid_b),
    /** Its app says it resizes in neither direction. It can still be put back at its own size. */
    FIXED_SIZE(R.string.widget_resize_fixed_size),
}

/** What keeps the widget at [placement], within [bounds] (see [resizeBounds]), from being resized on Home, or null when nothing does. */
internal fun resizeBlock(placement: WidgetPlacement, constraints: WidgetSpanConstraints?, bounds: ResizeBounds): ResizeBlock? = when {
    placement.id >= 0 && constraints == null -> ResizeBlock.NO_SIZE_INFO
    placement.page < -1 || placement.row !in 0 until GRID_ROWS || !bounds.feasible -> ResizeBlock.NOT_IN_GRID
    constraints != null && !constraints.canResizeHorizontally && !constraints.canResizeVertically -> ResizeBlock.FIXED_SIZE
    else -> null
}

/** Why the widget at [slot] can't be [spanX] x [spanY] in [layout], when the layout refuses it, or [ResizeLimit.NONE]. */
internal fun resizeRefusal(layout: HomeLayout, slot: Int, spanX: Int, spanY: Int, appRows: Int): ResizeLimit {
    val old = layout.placement(slot) ?: return ResizeLimit.NONE
    if (old.spanX == spanX && old.spanY == spanY) return ResizeLimit.NONE
    if (resizeWidgetMakingRoom(layout, slot, spanX, spanY, appRows) != layout) return ResizeLimit.NONE
    val wanted = old.copy(spanX = spanX, spanY = spanY, offsetX = 0f, offsetY = 0f)
    return if (layout.widgetPlacements.any { it.slot != slot && widgetsOverlap(it, wanted) }) ResizeLimit.WIDGET_IN_WAY
        else ResizeLimit.NO_ROOM_FOR_APPS
}

/**
 * The frame the resize preview shows for the widget at [slot] resized to [width] x [height]: the frame Home will draw it in
 * once the resize is committed ([committedWidgetFrame] of the layout Apply makes), so the outline is the result. A size the
 * layout refuses is shown where it would go, with the layout as it is.
 */
internal fun resizePreviewFrame(geometry: HomeGeometry, layout: HomeLayout, slot: Int, width: Int, height: Int, appRows: Int,
    free: Boolean): WidgetFrame? {
    val placement = layout.placement(slot) ?: return null
    // At its own size too: Apply puts a nudged widget back on its cells (resizing always does), and Home's live preview shows that.
    val candidate = resizeWidgetMakingRoom(layout, slot, width, height, appRows).takeIf { it != layout || (width == placement.spanX && height == placement.spanY) }
        ?: layout.copy(widgetPlacements = layout.widgetPlacements.map {
            if (it.slot == slot) it.copy(spanX = width, spanY = height, offsetX = 0f, offsetY = 0f) else it })
    return committedWidgetFrame(geometry, candidate, slot, appRows, free)
}

/** What an edit did, for the Undo pill: [label] names it ("Widget resized") while [revision] is the edit Undo would take back. */
internal data class UndoNote(val revision: Int, @androidx.annotation.StringRes val label: Int)

/** The note's label while it still describes the latest edit, else null (another edit since, or an Undo, makes it stale). */
internal fun undoNoteLabel(note: UndoNote?, revision: Int): Int? = note?.takeIf { it.revision == revision }?.label
