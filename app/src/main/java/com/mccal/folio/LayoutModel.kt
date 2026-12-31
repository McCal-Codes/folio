package com.mccal.folio

/**
 * Jake's reference measures 76px dock artwork against 106px home artwork. With [legible] (a Tier B window: see
 * [TIER_A_MIN_HEIGHT]) a small Home icon does not drag the dock's down with it (23 dp under a 32 dp icon): it keeps [MIN_DOCK_ICON],
 * never past [DUO_DOCK_RATIO] of Home's icon.
 */
fun dockIconSize(homeIconSize: Float, legible: Boolean = false): Float {
    val ratio = homeIconSize * (76f / 106f)
    return if (legible) maxOf(ratio, minOf(MIN_DOCK_ICON, homeIconSize * DUO_DOCK_RATIO)) else ratio
}

/**
 * DUO_SPACING (see FeatureGate): measured on the Fold8 against an iPhone Duo, the dock's apps are about 80% of Home's
 * icons (Folio's 71.7% reads 14% small on the cover), and the cover's rows sit about 17% closer than the Duo's.
 * The dock ratio is a ceiling that never drops below [dockIconSize]; the row gain is capped and only spends free height.
 */
const val DUO_DOCK_RATIO = 0.80f
const val DUO_ROW_GAIN_CAP = 0.20f
/**
 * The most a row's pitch grows to, in dp: the Duo's measured 16.4 mm row pitch (tape photos, plus or minus 5 percent, so 17.2 mm
 * at most) over Android's nominal 0.15875 mm per dp (1 dp is 1/160 inch). On the Fold8 that is about 16.9 mm on the cover
 * (0.1558 mm per dp) and 17.9 mm on the inner screen (0.1651), the pitch's own 5 percent being wider than the density's error.
 * A window with more room than this gets another row (Automatic), or margins (a row count picked by hand), not taller rows.
 */
const val DUO_ROW_PITCH_MAX_DP = 108.5f
/**
 * The same for the unfolded screen held upright (the bottom dock bar): one Duo owner's inner screen measured 19.6 mm rows (plus
 * or minus 0.3 mm) there, with the icon still 9.9 mm, so the room goes to spacing. PROVISIONAL (one owner's setup): 19.9 mm over
 * 0.15875 mm per dp, and a gain of up to 30 percent over Folio's own pitch. A design choice between the two measurements.
 */
const val DUO_PORTRAIT_ROW_PITCH_MAX_DP = 125.4f
const val DUO_PORTRAIT_ROW_GAIN_CAP = 0.30f

/**
 * DUO_PANE_GAP (see FeatureGate): on the unfolded screen, how close the left page's grid sits to the right one's when the phone is
 * flat (32 dp between the two grids, matching iPhone Duo's ~1.5x of an icon column gap), and the closest either grid may come to the
 * window's left edge. Partly folded ([bookFolded] true), the left page returns to the middle of the left half, so the two halves
 * separate across the crease. Returns the left pane box's origin in dp (the grid inside it starts 16 dp further in).
 */
const val DUO_FLAT_PANE_GAP_DP = 32f

fun expandedLeftPaneOrigin(windowWidthDp: Float, homeWidthDp: Float, gridWidthDp: Float, duoPaneGap: Boolean = false, bookFolded: Boolean = false): Float {
    val centeredInLeftHalf = (windowWidthDp / 2f - gridWidthDp) / 2f - 16f
    if (!duoPaneGap || bookFolded) return centeredInLeftHalf
    val rightGridStart = windowWidthDp - homeWidthDp + 16f
    val duoGridStart = (rightGridStart - DUO_FLAT_PANE_GAP_DP - gridWidthDp).coerceAtLeast(16f)
    return maxOf(centeredInLeftHalf, duoGridStart - 16f)
}

data class LayoutPreset(
    val iconSize: Float = 66f,
    val rowGap: Float = 8f,
    val dockWidth: Float = 68f,
    val dockPosition: Float = 0.56f,
    val dockAlignToGrid: Boolean = true,
    /** Home Screen & Dock › Dock: per screen, like the other values here. */
    val dockPlacement: DockPlacement = DockPlacement.AUTOMATIC,
    /** Home Screen & Dock › Status: level with the first row of apps, or at [statusPosition]. */
    val statusAlignToGrid: Boolean = true,
    /** 0 = the top of the screen, 1 = as low as it goes while the dock still fits under it. */
    val statusPosition: Float = 0f,
    /**
     * Space between columns. [DEFAULT_COLUMN_GAP] is Folio's own spacing for each screen; every dp more shrinks the icons
     * by that much (the grid can't grow past the window), every dp less narrows the columns so apps sit closer.
     */
    val columnGap: Float = DEFAULT_COLUMN_GAP,
    /** Extra space between dock apps, on the Side Bar and in the bottom bar. */
    val dockSpacing: Float = 0f,
    /** Height of the widget rows, as a share of Folio's own for the screen. */
    val widgetScale: Float = 1f,
    /** Home Screen & Dock › Position › Apps › Top: the page starts at the top instead of centered in the free space. */
    val pageTop: Boolean = false,
    /**
     * Home Screen & Dock › Dock › Size: how big the dock's apps are, as a share of Folio's own for the screen (1 = as before).
     * Larger sizes grow only as far as the dock's room allows, so a small window never overflows and a tablet gets the most.
     */
    val dockSize: Float = 1f,
    /** Home Screen & Dock › Dock › Center on the side: the Side Bar dock sits in the middle of the free height beside the page. */
    val dockCentered: Boolean = false,
    /**
     * Home Screen & Dock › Dock › Fit more dock apps. Off by default: a Side Bar dock place is never shorter than 48 dp, the
     * smallest comfortable touch target, so a short screen shows fewer places. On, a place may shrink to [COMPACT_DOCK_PITCH] and
     * the icons shrink with it, so more places fit.
     */
    val dockCompact: Boolean = false,
) {
    fun sanitized() = copy(
        iconSize = iconSize.coerceIn(40f, 68f),
        rowGap = rowGap.coerceIn(0f, 28f),
        dockWidth = dockWidth.coerceIn(MIN_DOCK_WIDTH, MAX_DOCK_WIDTH),
        dockPosition = dockPosition.coerceIn(0f, 1f),
        statusPosition = statusPosition.coerceIn(0f, 1f),
        columnGap = columnGap.takeIf { it.isFinite() }?.coerceIn(8f, 40f) ?: DEFAULT_COLUMN_GAP,
        dockSpacing = dockSpacing.takeIf { it.isFinite() }?.coerceIn(0f, 24f) ?: 0f,
        widgetScale = widgetScale.takeIf { it.isFinite() }?.coerceIn(.8f, 1.25f) ?: 1f,
        dockSize = dockSize.takeIf { it.isFinite() }?.coerceIn(MIN_DOCK_SIZE, MAX_DOCK_SIZE) ?: 1f,
    )
}

/** The Side Bar dock is 56 to this wide; the Size setting widens it with its apps (see [dockWidthForSize]). */
/** The least a Side Bar dock place may measure: 48 dp is the comfortable touch target, 40 dp is what Fit more dock apps allows. */
const val STANDARD_DOCK_PITCH = 48f
const val COMPACT_DOCK_PITCH = 40f
const val MIN_DOCK_WIDTH = 56f
const val MAX_DOCK_WIDTH = 104f
/** The narrowest a Home page's grid gets. */
const val MIN_HOME_GRID = 192f
/** What a Home page keeps beside its grid next to a Side Bar dock: the page's margins and the dock's distance from the edge. */
const val DOCK_GRID_MARGIN = 44f
const val MIN_DOCK_SIZE = .8f
const val MAX_DOCK_SIZE = 1.6f

/** The dock's width for a Size: Folio's 68 dp at 100%, then as much wider or narrower as the dock's apps (about 47 dp) are. */
fun dockWidthForSize(size: Float): Float = (68f + 47.3f * (size - 1f)).coerceIn(MIN_DOCK_WIDTH, MAX_DOCK_WIDTH)

const val DEFAULT_COLUMN_GAP = 16f
/** Narrowest column (dp) when app names show, so common names fit on one line. */
const val MIN_LABELED_COLUMN = 64f
/** Rows picked by hand (Rows › 5, 6 or 7) shrink icons to fit, but never below this, so labels stay readable. */
const val MIN_ROWS_ICON = 48f
/** The smallest widget row, and the smallest icon Home shrinks to before it gives up and last-resorts to [LAST_RESORT_ICON]. */
const val MIN_WIDGET_HEIGHT = 88f
const val MIN_ROW_ICON = 40f
/** Only when four rows cannot fit any other way (a window of Tier A height under its page controls): rows stay at least 48 dp tall. */
const val LAST_RESORT_ICON = 32f
/** The least a row of apps measures, with or without names: the comfortable touch target. */
const val MIN_ROW_HEIGHT = 48f
/** What a row keeps under its icon once a short window has hidden the app names to fit (see [HomeGeometry.labelsShown]). */
const val HIDDEN_LABEL_SPACE = 8f
/**
 * On a Tier B window the dock's icons keep at least this (see [dockIconSize]): 0.717 of a small Home icon is a speck
 * (23 dp under a 32 dp icon), and the places they sit in are 48 dp or more anyway.
 */
const val MIN_DOCK_ICON = 35f
/**
 * A window shorter than this is Tier B (ADP-5): its page still fits, never scrolls. Where the widget row and four app rows do not
 * fit, it gives way in order: the space between rows, the app names (once the icons would go under [MIN_ROWS_ICON] with them),
 * the icons (down to [MIN_ROW_ICON], rows never under [MIN_ROW_HEIGHT]), the widget row (down to [MIN_WIDGET_HEIGHT]); still too
 * short (a flip's cover screen), the page's widget row moves to its own page ([HomeGeometry.widgetPage]), like a flip's cover.
 */
const val TIER_A_MIN_HEIGHT = 480f
/** Narrowest column of a short window's two-column Home: an icon at [MIN_ROW_ICON] with its 8 dp each side. */
const val MIN_SPLIT_CELL = 56f

/** The page controls under Home: the 48 dp touch targets of the strip plus the 6 dp under them (FolioTouch.MIN + FolioSpace.SNUG). */
const val HOME_STRIP_RESERVE_DP = 54f
/** The same with the Preview bar above it (measured 114 dp on the emulator, plus the 12 dp gap kept above it). */
const val HOME_PREVIEW_RESERVE_DP = 126f

/**
 * The space the page controls take under Home: the strip, and the Preview bar until Folio is the Home app; more if measured so.
 * The Preview bar's space is kept while Home is edited or an icon is dragged (when the bar is hidden) on purpose: freeing it would
 * resize every icon under the finger the moment a drag starts. The cost is smaller icons before Folio is the Home app.
 */
fun homeControlsSpace(isDefaultHome: Boolean, measuredDp: Float): Float =
    if (isDefaultHome) maxOf(HOME_STRIP_RESERVE_DP, measuredDp) else maxOf(HOME_PREVIEW_RESERVE_DP, measuredDp + 12f)

/** How far Google Discover's frame beside Home has always stayed in from the pager's edges. */
const val DISCOVER_FRAME_EDGE_DP = 32f
/** The gap kept between the bottom of Discover's frame and the page controls (or the dock bar) under it. */
const val DISCOVER_CONTROLS_GAP_DP = 12f

/**
 * How far above the pager's bottom edge Google Discover's live frame ends. The feed is another app's window, so Folio's page
 * controls (and a bottom dock bar, which stays on the Discover page) cannot be layered over it without covering its text: the frame
 * stops above the space they take, [controlsDp] (see [homeControlsSpace]) plus [dockBarDp] (the bar and its gap, 0 for the side
 * rail). Never less than the 32 dp the frame always kept.
 */
fun discoverFrameBottomInset(controlsDp: Float, dockBarDp: Float, stripEmpty: Boolean = false, previewBar: Boolean = false,
    gestureInsetDp: Float = 0f): Float =
    // The strip shows nothing on Discover and nothing else (a dock bar, the Preview bar) fills that band: the frame comes down
    // to its own edge, matching its top margin, and no lower than the system gesture bar.
    if (stripEmpty && !previewBar && dockBarDp <= 0f) maxOf(DISCOVER_FRAME_EDGE_DP, gestureInsetDp.coerceAtLeast(0f))
    else maxOf(DISCOVER_FRAME_EDGE_DP, controlsDp.coerceAtLeast(0f) + dockBarDp.coerceAtLeast(0f) + DISCOVER_CONTROLS_GAP_DP)

/**
 * The left and right edges, in window pixels, of Google Discover's frame across a pager running from [pagerLeft] to [pagerRight]:
 * [leadPx] in from the left, [trailPx] in from the right, as it always was. With the dock as a bottom bar the pager spans the whole
 * window and the side column (the status rail, and Back to Home and Search under it) stands over it; the frame then stops [gapPx]
 * short of that column ([railLeft] to [railRight], on whichever side it is: left-handed and right-to-left both move it), so the
 * feed never covers those buttons. A column that does not reach into the frame, or none (railRight <= railLeft), changes nothing.
 */
fun discoverFrameEdges(pagerLeft: Float, pagerRight: Float, railLeft: Float, railRight: Float,
    leadPx: Float, trailPx: Float, gapPx: Float): Pair<Float, Float> {
    var left = pagerLeft + leadPx
    var right = pagerRight - trailPx
    if (railRight > railLeft && railRight > left && railLeft < right) {
        if ((railLeft + railRight) / 2f >= (pagerLeft + pagerRight) / 2f) right = minOf(right, railLeft - gapPx)
        else left = maxOf(left, railRight + gapPx)
    }
    return left to right
}

/** What Today View keeps clear under its last widget at least: the room that has always been enough above the page dots. */
const val TODAY_BOTTOM_PADDING_DP = 96f
/** The breathing room kept between Today View's last widget and the page controls when the controls need more than that. */
const val TODAY_CONTROLS_GAP_DP = 16f

/**
 * How far above the window's bottom edge Today View's last widget stops when scrolled to the end. Today View scrolls under the page
 * controls (its bottom edge fades), but its end must rest above them: a fixed 96 dp cleared the strip, not the Preview bar (126 dp,
 * more at large text) that sits above it until Folio is the Home app, so at a short window and a large font the last widget ran
 * under "Use as Home". Never less than 96 dp, so Home that is already the default looks exactly as before.
 */
fun todayBottomPadding(isDefaultHome: Boolean, measuredDp: Float): Float =
    maxOf(TODAY_BOTTOM_PADDING_DP, homeControlsSpace(isDefaultHome, measuredDp) + TODAY_CONTROLS_GAP_DP)

/**
 * How far the edit bar's + and Edit pills reach from the window's edge at the default text size, in dp (measured on the fold
 * AVD's inner display: the Edit pill ends 122 dp in). Grows with the text size, because the pills hold text.
 */
const val JIGGLE_BAR_CLUSTER_DP = 124f

/** How long the Undo pill stays after a change to Home, in ms. */
const val UNDO_PILL_MS = 5000L

/**
 * Whether the edit bar sits beside the page rather than above its first row: the upright unfolded window keeps its grid centered
 * with the dock as a bottom bar, so the grid starts further from the window's edge than the bar's pills reach. Judged from
 * window width, grid width and text size only.
 */
fun jiggleBarBesideGrid(horizontalDock: Boolean, dockBesideRail: Boolean, windowWidth: Float, gridWidth: Float, fontScale: Float): Boolean =
    horizontalDock && !dockBesideRail && (windowWidth - gridWidth) / 2f >= JIGGLE_BAR_CLUSTER_DP * fontScale.coerceAtLeast(1f)

/**
 * The room Home keeps under the + / Edit / Done bar in edit mode: only what the bar needs above the first row, none when the bar
 * sits in the strip beside the page. The bar is at the top in every posture; an unfolded window passes the smaller JIGGLE_BAR_BOTTOM_UNFOLDED. Pushing a grid down that has no spare height
 * (F01, 27 Oct sweep) leaves its last row under the dock.
 */
fun jiggleBarRoom(barBottom: Float, contentTop: Float, besideGrid: Boolean): Float =
    if (besideGrid) 0f else (barBottom - contentTop).coerceAtLeast(0f)

enum class DockPlacement {
    /** Side Bar, or a bar along the bottom when a regular-size screen is upright (iPhone Duo). */
    AUTOMATIC,
    SIDE,
    /** Along the bottom wherever it fits: short landscape phone screens keep the Side Bar so every row stays full size. */
    BOTTOM;
    companion object { fun parse(name: String?) = entries.firstOrNull { it.name == name } ?: AUTOMATIC }
}

data class HomeGeometry(
    val expanded: Boolean,
    val homeWidth: Float,
    val gridWidth: Float,
    val iconSize: Float,
    val rowHeight: Float,
    val widgetHeight: Float,
    val contentTop: Float,
    val dockTop: Float,
    val dockHeight: Float,
    val dockRowHeight: Float,
    /** Short, wide windows: the page's rows are laid out as two 4-column halves side by side. */
    val splitColumns: Boolean = false,
    val cellWidth: Float = gridWidth / 4f,
    val zoneGap: Float = 0f,
    /** Tall, roomy windows (the unfolded screen in portrait): one centered page with the dock as a bar along the bottom. */
    val horizontalDock: Boolean = false,
    /** The bottom dock was chosen on a phone-sized screen: it sits under the grid, beside the status Side Bar. */
    val dockBesideRail: Boolean = false,
    val dockBarHeight: Float = 0f,
    /** Where the status Side Bar starts. */
    val statusTop: Float = contentTop,
    /** App rows this layout was made for (see [visibleHomeRows]), and how many would fit this window. */
    val appRows: Int = BASE_APP_ROWS,
    val fitAppRows: Int = BASE_APP_ROWS,
    /** The space under each row's label, after any tightening for extra rows. */
    val rowGap: Float = 8f,
    /** Columns narrower than the grid (a smaller Space between columns): where the first one starts. */
    val columnsInset: Float = 0f,
    /** The bottom dock bar's distance between apps. */
    val dockPitch: Float = 0f,
    /** The most width the bottom dock bar can have in this window; a bar with more apps than fit scrolls. 0 = not measured. */
    val dockBarRoom: Float = 0f,
    /** The size of the apps in the dock (and the bar). Equal to [dockIconSize] unless DUO_SPACING made them larger. */
    val dockIcon: Float = dockIconSize(iconSize),
    /** The Side Bar's width in this window: Dock › Width, or less where that would cut off the page's last column (see [homeGeometry]). */
    val dockWidth: Float = 68f,
    /**
     * How many of the dock's places the Side Bar shows whole: as many as stack at 48 dp in the room it has (never fewer than four).
     * A dock holding more shows its first places and keeps the rest saved, like the iPhone's dock, which never shows half an icon.
     */
    val dockShownSlots: Int = MAX_DOCK_SLOTS,
    /** The drawn size of the Discover and All Apps glyphs beside the page dots: see [pageControlGlyph]. */
    val controlGlyph: Float = PAGE_CONTROL_GLYPH,
    /** A short window (Tier B): the controls at the page's foot sit on a glass shelf instead of floating over the wallpaper. */
    val controlShelf: Boolean = false,
    /** False when a short window hides the app names so four rows fit (Tier B, see [TIER_A_MIN_HEIGHT]); the setting is unchanged. */
    val labelsShown: Boolean = true,
    /**
     * The widget row and four app rows do not fit this window even at their smallest (a flip's cover screen): a page's widget rows
     * (rows 0 and 1) are drawn on a page of their own before its app rows, and this geometry is laid out for the app rows alone.
     */
    val widgetPage: Boolean = false,
)

/** The quiet glyph size beside the page dots on a window with room, as it has always been. */
const val PAGE_CONTROL_GLYPH = 17f

/**
 * A short window (Tier B, a flip's cover) draws its small icons larger too, so the glyphs beside the page dots stay readable
 * when the rest of Home is reflowed. The touch target stays [FolioTouch.MIN] either way; only the drawing grows, and never past it.
 */
const val PAGE_CONTROL_GLYPH_LEGIBLE = 22f

fun pageControlGlyph(legible: Boolean): Float = if (legible) PAGE_CONTROL_GLYPH_LEGIBLE else PAGE_CONTROL_GLYPH

/**
 * Where Home's cells (4 columns, [GRID_ROWS] rows) draw on a page. Stacked: one 4-column grid whose first two rows are the
 * half-height widget rows. Two columns (short, wide windows): rows before [splitRow] on the left and the
 * rest on the right, like a stacked iOS layout rearranging into two columns when there's width for it.
 */
data class HomeCellLayout(val cellWidth: Float, val topPitch: Float, val rowHeight: Float, val splitRow: Int?, val zoneGap: Float,
    val widgetsOnTop: Boolean = true, val inset: Float = 0f) {
    /** Rows 0–1 are widget-height halves, except on a two-column page with no widgets up there (then they're app rows). */
    fun pitch(row: Int) = if (row < 2 && (splitRow == null || widgetsOnTop)) topPitch else rowHeight
    private fun onRight(row: Int) = splitRow != null && row >= splitRow
    fun x(column: Int, row: Int) = inset + (if (onRight(row)) 4f * cellWidth + zoneGap else 0f) + column * cellWidth
    fun y(row: Int) = ((if (onRight(row)) splitRow!! else 0) until row).fold(0f) { sum, r -> sum + pitch(r) }
    fun spanHeight(row: Int, rows: Int) = (row until row + rows).fold(0f) { sum, r -> sum + pitch(r) }
    fun height(rows: Int) = if (splitRow == null) spanHeight(0, rows) else maxOf(spanHeight(0, splitRow), spanHeight(splitRow, rows - splitRow))

    companion object {
        /**
         * [widgets] are (row, spanY) of the page's widgets; a widget is never cut across the two halves. Two columns keep
         * four app rows split between the halves; extra rows (More rows) continue in the right half after its rows.
         */
        fun forPage(geometry: HomeGeometry, widgets: List<Pair<Int, Int>>): HomeCellLayout {
            val topPitch = (geometry.widgetHeight + 18f) / 2f
            val split = if (!geometry.splitColumns) null else
                // Like iPhone Duo's Home: widgets top-left with two app rows under them, the other app rows on the right.
                (if (widgets.any { it.first < 2 }) listOf(4, 2, 3) else listOf(3, 4, 2))
                    .firstOrNull { s -> widgets.none { (row, span) -> row < s && row + span > s } }
            return HomeCellLayout(geometry.cellWidth, topPitch, geometry.rowHeight, split, geometry.zoneGap,
                widgetsOnTop = widgets.any { it.first < 2 }, inset = geometry.columnsInset)
        }
    }
}

/** Advance old defaults without changing individually tuned values. */
fun upgradePreset(preset: LayoutPreset, schema: Int, expanded: Boolean): LayoutPreset = when {
    schema < 2 -> preset.copy(
        iconSize = if (preset.iconSize == if (expanded) 58f else 54f) 66f else preset.iconSize,
        rowGap = if (preset.rowGap == 12f) 8f else preset.rowGap,
        dockWidth = if (preset.dockWidth == 64f) 68f else preset.dockWidth,
    )
    schema == 2 && preset.iconSize == 60f -> preset.copy(iconSize = 66f)
    else -> preset
}

/** Android's medium window width class starts here (window size classes: 600, 840, 1200, 1600 dp). */
const val ANDROID_MEDIUM_WIDTH_DP = 600f

/**
 * Folio's own fit rules beside Android's classes (ADP-3): each is the number a layout was measured against, named
 * so a change is made once. Compared after multiplying by `classScale` where the call site already does.
 */
/** Wide enough for two Home panels side by side: the expanded Home, Discover's expanded dock. */
const val EXPANDED_HOME_MIN_WIDTH_DP = 650f
/** Below this height the dock and status rail draw their compact form. */
const val COMPACT_DOCK_MAX_HEIGHT_DP = 500f
/** Today View puts its widgets in two columns from this width. */
const val TODAY_TWO_COLUMN_MIN_WIDTH_DP = 560f

/**
 * Folio's own height for the regular Home layout, not an Android size class (Android's medium height starts at
 * 480 dp): Home's widget row, four app rows, status and dock need about this much. The unfolded screen clears it in
 * either rotation; the cover in landscape (~475 dp) doesn't.
 */
const val HOME_REGULAR_MIN_HEIGHT_DP = 560f

/**
 * Whether a window gets Folio's regular Home layout (like an iOS regular size class in both dimensions): Android's
 * medium width and Folio's own [HOME_REGULAR_MIN_HEIGHT_DP]. Never a device, display or orientation check.
 * [classScale] converts to dp at the phone's own density (see [classScale]), so a changed display size can't turn a
 * phone-sized screen into a tablet one.
 */
/**
 * Which of Home's saved layouts a window uses. The cover and any window too small to be "expanded" use the cover's
 * ([COVER]); an expanded window uses the inner screen's, and an upright one ([INNER_UPRIGHT], taller than wide) uses its
 * own only if the person made one (see [LauncherState.portrait]), else the inner screen's, as it always has.
 */
enum class LayoutScreen { COVER, INNER, INNER_UPRIGHT }

/**
 * What a new Folio starts with for a screen (McCal 25 Oct 2026, after the iPhone and iPad pictures: they pack apps from the top and leave
 * the free space at the bottom). A phone-size window starts with the page at the top; the open screens keep the page centered. A saved
 * layout keeps what it has, and Reset this layout goes back to this.
 */
fun defaultPreset(screen: LayoutScreen): LayoutPreset = if (screen == LayoutScreen.COVER) LayoutPreset(pageTop = true) else LayoutPreset()

/** The one rule for which layout a window of this size gets; Home, Discover and Settings all ask it. */
fun layoutScreenFor(widthDp: Float, heightDp: Float, classScale: Float = 1f): LayoutScreen =
    if (widthDp * classScale >= EXPANDED_HOME_MIN_WIDTH_DP && heightDp * classScale >= HOME_REGULAR_MIN_HEIGHT_DP)
        (if (heightDp > widthDp) LayoutScreen.INNER_UPRIGHT else LayoutScreen.INNER) else LayoutScreen.COVER

fun fitsRegularHomeLayout(widthDp: Float, heightDp: Float, classScale: Float = 1f) =
    widthDp * classScale >= ANDROID_MEDIUM_WIDTH_DP && heightDp * classScale >= HOME_REGULAR_MIN_HEIGHT_DP

/**
 * Whether a configuration change actually moved the walls: a fold, an unfold, a rotation or a resize, rather than
 * something like a font-scale or theme change that leaves the window where it was. A few dp of difference is the
 * system bars coming and going, not a new screen.
 */
fun windowChangedShape(was: Pair<Int, Int>?, now: Pair<Int, Int>, slack: Int = 8): Boolean =
    was != null && (kotlin.math.abs(was.first - now.first) > slack || kotlin.math.abs(was.second - now.second) > slack)

/** Current density over the device's own ([stableDpi]); 1 when either is unknown. */
fun classScale(densityDpi: Int, stableDpi: Int): Float =
    if (densityDpi <= 0 || stableDpi <= 0) 1f else densityDpi.toFloat() / stableDpi

/**
 * The space Home keeps under the Side Bar dock for [count] round controls at the bottom of the rail, drawn in
 * LauncherScreen as a column of dock-sized circles with [FolioSpace.SMALL] between them and [FolioSpace.SNUG] under
 * them, plus a 10 dp gap above (the same gap the dock keeps under the status). Never less than the 28 dp kept with none.
 */
fun railControlsReserve(count: Int, homeIconSize: Float): Float {
    if (count <= 0) return 28f
    // Each circle is drawn at the dock icon's size but takes a whole touch target (CircleControl enlarges it to 48 dp), so the
    // stack is that tall: reserving only the drawn size left the Today View's arrow over the dock's last app on a short window.
    val stack = count * maxOf(dockIconSize(homeIconSize), FolioTouch.MIN.toFloat()) + (count - 1) * FolioSpace.SMALL
    return maxOf(28f, FolioSpace.SNUG + stack + 10f)
}

/**
 * How many apps the dock holds: four, or more if the person asks. Up to [STANDARD_DOCK_SLOTS] on any window; a tall one has
 * room for more, up to [MAX_DOCK_SLOTS] (see [dockCapacity]). [MAX_DOCK_SLOTS] is also what is saved, restored and imported.
 */
const val MIN_DOCK_SLOTS = 4
const val STANDARD_DOCK_SLOTS = 6
const val MAX_DOCK_SLOTS = 9

/**
 * How many places the dock may have in a window [heightDp] tall: what the Side Bar can stack under the status rail and above
 * the page controls (about 250 dp together, and 16 dp of padding) at one dock app's pitch (its icon and 8 dp, never under the 48 dp a place needs), never fewer than [STANDARD_DOCK_SLOTS] so no window
 * loses what it had, never more than [MAX_DOCK_SLOTS]. A 780 dp window takes nine, a 740 dp one eight, a 700 dp one seven.
 */
fun dockCapacity(heightDp: Float, homeIconSize: Float, dockSize: Float = 1f): Int =
    ((heightDp - 266f) / (dockIconSize(homeIconSize) * dockSize + 8f).coerceAtLeast(STANDARD_DOCK_PITCH)).toInt().coerceIn(STANDARD_DOCK_SLOTS, MAX_DOCK_SLOTS)

fun homeGeometry(width: Float, height: Float, preset: LayoutPreset, labels: Boolean, statusHeight: Float = 0f, labelHeight: Float = 20f, inLibrary: Boolean = false, homeBottomSpace: Float = 44f,
    /** How many round controls (search, back to Home) sit at the bottom of the rail on the page shown now: 0, 1 or 2. */
    railControls: Int = 1,
    /** The same on the Home pages. They anchor the dock, so swiping to a page with one more control moves it only to fit. */
    homeRailControls: Int = railControls,
    /** See [fitsRegularHomeLayout]: size classes are judged at the phone's own density. */
    classScale: Float = 1f,
    /** App rows to lay out (More rows); the result's [HomeGeometry.fitAppRows] says how many fit this window. */
    appRows: Int = BASE_APP_ROWS,
    /** A book-style fold down the middle of the window: the Home half stays on its side of it. */
    foldAtCenter: Boolean = false,
    /** Rows › Automatic: space left under the last row that fits is shared between the rows (up to 12 dp each). */
    fillSpace: Boolean = false,
    /** Dock apps (see [MIN_DOCK_SLOTS]); the dock gets as many touch targets as it has slots. */
    dockSlots: Int = MIN_DOCK_SLOTS,
    /**
     * Whether the status Side Bar is shown. Without it, a bottom dock bar has nothing to sit beside, so the page and the
     * bar use the whole width (Full-width Home); with it, they leave its strip as they always did.
     */
    statusRail: Boolean = true,
    /**
     * A widget fills exactly two app rows (`2 * row - 18`), so the top rows have the same pitch as every other row on a
     * page with a widget or without one, and the dock, which starts where row 2 does, lines up on every page. Widget
     * Size has no job then (the widget is as tall as two rows). Off: the widget keeps the height Widget Size gives it.
     */
    widgetsFillRows: Boolean = false,
    /**
     * Rows were picked by hand (Rows › 5, 6 or 7): when the rows don't fit even with the space under labels tightened, the icons
     * get smaller (down to [MIN_ROWS_ICON]) instead of the page scrolling. Automatic and Rows › 4 never shrink icons for rows.
     */
    shrinkIconsForRows: Boolean = false,
    /**
     * DUO_SPACING: dock apps up to [DUO_DOCK_RATIO] of Home's icons where the dock has the room, and on a phone-sized
     * window (not the unfolded screen, not split columns) with the usual four rows, rows spaced out by up to
     * [DUO_ROW_GAIN_CAP] when the window has free height. Off: exactly today's geometry.
     */
    duoSpacing: Boolean = false,
    /**
     * The space the page controls really take under Home (see [homeControlsSpace]); [homeBottomSpace] is only the base the layout
     * is measured for. When the usual four app rows would end under the controls at the base, the window is laid out again for
     * this space, so a short window never clips its last row. Windows that already clear the controls are laid out as before.
     */
    controlsSpace: Float = 0f): HomeGeometry {
    val bottomSpaceIn = homeBottomSpace
    val baseBottomSpace = bottomSpaceIn
    val p = preset.sanitized()
    val slots = dockSlots.coerceIn(MIN_DOCK_SLOTS, MAX_DOCK_SLOTS).toFloat()
    // Unfolded Duo layout only with regular size both ways; the cover in landscape is still compact.
    // Two Duo panels side by side need a window wider than tall. Taller than wide (portrait), iPhone Duo keeps one
    // centered Home page with the dock as a horizontal bar: the only pose where Apple keeps horizontal bars.
    val regular = fitsRegularHomeLayout(width, height, classScale)
    val tallRegular = regular && height > width
    // Landscape phone screens keep the Side Bar dock: a bottom bar would take too much of a short screen.
    val horizontalDock = when (p.dockPlacement) {
        DockPlacement.AUTOMATIC -> tallRegular
        DockPlacement.SIDE -> false
        // Short windows (split screen, pop-up windows) keep the Side Bar too, so the page still fits above the bar.
        DockPlacement.BOTTOM -> regular || (height > width && height >= HOME_REGULAR_MIN_HEIGHT_DP)
    }
    // Everywhere but the upright unfolded screen, the status Side Bar stays and the bottom dock sits beside it.
    val dockBesideRail = horizontalDock && !tallRegular && statusRail
    // A bottom bar with no status Side Bar: nothing to leave room for, so the grid takes the width (less its margins).
    val fullWidth = horizontalDock && !tallRegular && !statusRail
    val expanded = width * classScale >= 650f && height * classScale >= HOME_REGULAR_MIN_HEIGHT_DP && !tallRegular
    val homeWidth = if (expanded) minOf(460f, width * 0.56f, if (foldAtCenter) width / 2f else Float.MAX_VALUE) else width
    val dockBarHeight = if (horizontalDock) dockIconSize(p.iconSize) * p.dockSize + 28f else 0f
    val homeBottomSpace = bottomSpaceIn + if (horizontalDock) dockBarHeight + 16f else 0f
    // The Side Bar's width as laid out. Unfolded, where the pager leaves the Side Bar its strip, a wide Dock › Width
    // beside a narrow page (the fold at the center of a 650 to 679 dp window) would leave the grid under its
    // narrowest and cut off the page's last column, so there the Side Bar is only as wide as the page allows.
    // Its apps keep their size, and the setting keeps its value for wider windows.
    val dockWidth = if (expanded && !(horizontalDock && !dockBesideRail))
        minOf(p.dockWidth, homeWidth - DOCK_GRID_MARGIN - MIN_HOME_GRID).coerceAtLeast(MIN_DOCK_WIDTH) else p.dockWidth
    // Columns about as wide as an icon and its breathing room, centered, instead of stretching across a big screen.
    // Status sits in the top-right corner, so the same margin is kept on both sides and the grid stays centered.
    // Portrait (horizontal dock): the four columns spread across the screen between equal margins, like iPad mini's
    // Home, rather than sitting in a narrow block when Display size / Screen zoom gives the screen more room (issue #10).
    // Upright with a Side Bar dock: the same centered spread, beside the dock.
    var gridWidth = if (tallRegular && horizontalDock) minOf(width - 2f * (p.dockWidth + 56f), 4f * p.iconSize * 2.6f).coerceAtLeast(4f * (p.iconSize + 16f))
        else if (tallRegular) minOf(width - p.dockWidth - DOCK_GRID_MARGIN, 4f * p.iconSize * 2.6f).coerceAtLeast(MIN_HOME_GRID)
        else if (fullWidth) (homeWidth - 32f).coerceAtLeast(MIN_HOME_GRID)
        else (homeWidth - dockWidth - DOCK_GRID_MARGIN).coerceAtLeast(MIN_HOME_GRID)
    // Keep the same icon rhythm when labels are hidden; allow larger system text to fit.
    var labelSpace = if (labels) maxOf(20f, labelHeight) else 20f
    var labelsShown = labels
    var widgetPage = false
    fun rowFor(iconSize: Float, gap: Float) = maxOf(MIN_ROW_HEIGHT, iconSize + labelSpace) + gap
    // With widgetsFillRows the widget block is two rows high whatever the gap and icon end up as (never under 88 dp).
    fun filledWidget(iconSize: Float, gap: Float) = (2f * rowFor(iconSize, gap) - 18f).coerceAtLeast(88f)
    // Icons take at most 80% of their column, so the space between apps grows with the screen instead of
    // shrinking to a sliver on narrow phones.
    var icon = minOf(p.iconSize, (gridWidth / 4f * .8f).coerceAtLeast(32f))
    var gap = p.rowGap
    val fitHeight = height - 16f - homeBottomSpace
    // DUO_SPACING spaces and centers the page for the controls' real space, not only the base it was fitted to; the last row's
    // own space under its label may sit over the controls' padding, so the visible bands above and below come out alike.
    val realExtra = if (duoSpacing) (controlsSpace - baseBottomSpace).coerceAtLeast(0f) else 0f
    // Space between columns, relative to Folio's own for this window: more shrinks icons (not below 40 dp), less
    // narrows the columns (never so far that apps are closer than the 8 dp / fifth-of-a-column rule).
    val columnExtra = p.columnGap - DEFAULT_COLUMN_GAP
    // With app names showing, columns stay wide enough for a typical name ("Calculator", "Play Store") on one line.
    val minLabeledCell = if (labels) MIN_LABELED_COLUMN else 0f
    fun narrowed(cell: Float) = if (columnExtra >= 0f) cell else minOf(cell, maxOf(cell + columnExtra, icon + 8f, icon / .8f, minLabeledCell))
    fun spacedIcon(value: Float) = if (columnExtra <= 0f) value else minOf(value, maxOf(40f, value - columnExtra))
    val rows = appRows.coerceIn(BASE_APP_ROWS, MAX_APP_ROWS)
    // Rows the page is spaced and centered for: the rows it shows (Rows › 4 keeps today's layout).
    var layoutRows = rows
    // More rows never tighten the space under labels below 4 dp.
    val tightGap = minOf(p.rowGap, 4f)
    var fitRows = BASE_APP_ROWS
    // Tier B (under 480 dp high) fits too: the app names give way before the icons get small, and where even the smallest sizes do not
    // fit, the widget row gets a page of its own (see [TIER_A_MIN_HEIGHT]).
    val tierB = height * classScale < TIER_A_MIN_HEIGHT
    // Tier B hides the app names once keeping them would take the icons under [MIN_ROWS_ICON], the size names stay readable beside,
    // and gives the rows the names' room (with names off too, whose rows otherwise keep that room for an even rhythm).
    fun hideLabelsFor(iconWithLabels: Float) {
        if (tierB && labelSpace > HIDDEN_LABEL_SPACE && iconWithLabels < MIN_ROWS_ICON) { labelsShown = false; labelSpace = HIDDEN_LABEL_SPACE }
    }
    // An icon smaller than this buys no height: the row is [MIN_ROW_HEIGHT] tall whatever is in it.
    fun usefulIconFloor(gap: Float) = maxOf(LAST_RESORT_ICON, MIN_ROW_HEIGHT - labelSpace - gap)
    // Short, wide windows (the cover in landscape): two 4-column halves side by side instead of one tall,
    // squashed grid, so icons stay full size (iPad likewise keeps widgets in a column beside its apps).
    val zoneGap = 28f
    var splitCell = (gridWidth - zoneGap) / 8f
    // A short window whose four rows cannot stack even at the smallest sizes also splits with narrower columns (down to
    // [MIN_SPLIT_CELL]): one tall grid would run under the controls, with no way to reach its last rows.
    val stackedFloor = MIN_WIDGET_HEIGHT + 18f + BASE_APP_ROWS * maxOf(48f, MIN_ROW_ICON + labelSpace)
    val splitColumns = !expanded && width > height * 1.15f && (splitCell >= 64f || (splitCell >= MIN_SPLIT_CELL && stackedFloor > fitHeight))
    var cell = gridWidth / 4f
    var widget: Float
    if (splitColumns) {
        icon = spacedIcon(minOf(p.iconSize, splitCell - 16f))
        splitCell = narrowed(splitCell)
        if (4f * rowFor(icon, gap) > fitHeight) gap = 0f
        widget = (minOf(176f, 2f * splitCell - 10f) * p.widgetScale).coerceAtLeast(88f)
        // The left half (widget row over two app rows) is the taller: a short window drops the names before its icons get small.
        if ((if (widgetsFillRows) filledWidget(icon, gap) else widget) + 18f + 2f * rowFor(icon, gap) > fitHeight)
            hideLabelsFor(if (widgetsFillRows) fitHeight / 4f - labelSpace - gap else (fitHeight - 88f - 18f) / 2f - labelSpace - gap)
        if (4f * rowFor(icon, gap) > fitHeight) icon = minOf(icon, (fitHeight / 4f - labelSpace).coerceAtLeast(40f))
        if (widgetsFillRows) widget = filledWidget(icon, gap)
        // The left half holds the widget row over two app rows; shorten the widget before it runs under the controls.
        else if (widget + 18f + 2f * rowFor(icon, gap) > fitHeight) widget = (fitHeight - 18f - 2f * rowFor(icon, gap)).coerceAtLeast(88f)
        // Still under the controls (a very short window): icons go below their usual floor before any row is cut off.
        val leftHalf = (if (widgetsFillRows) filledWidget(icon, gap) else widget) + 18f + 2f * rowFor(icon, gap)
        if (leftHalf > fitHeight) icon = minOf(icon, (if (widgetsFillRows) fitHeight / 4f - labelSpace - gap
            else (fitHeight - widget - 18f) / 2f - labelSpace - gap).coerceAtLeast(usefulIconFloor(gap)))
        // Narrower columns keep the two halves together, centered like the page itself.
        gridWidth = 8f * splitCell + zoneGap
    } else {
        icon = spacedIcon(icon)
        cell = narrowed(cell)
        // The widget row is as wide as the four columns.
        widget = (minOf(176f, 2f * cell - 5f) * p.widgetScale).coerceAtLeast(88f)
        // The widget rows and the space under them; none when they have a page of their own.
        fun widgetBlock(g: Float = gap) = if (widgetPage) 0f else (if (widgetsFillRows) filledWidget(icon, g) else widget) + 18f
        fun needed(n: Int = BASE_APP_ROWS, g: Float = gap) = widgetBlock(g) + n * rowFor(icon, g)
        // More rows: as many app rows as fit at full size, plus one if a tighter space under the labels makes room.
        val fitting = (BASE_APP_ROWS..MAX_APP_ROWS).lastOrNull { needed(it) <= fitHeight } ?: (BASE_APP_ROWS - 1)
        fitRows = (if (fitting < MAX_APP_ROWS && needed(fitting + 1, tightGap) <= fitHeight) fitting + 1 else fitting)
            .coerceAtLeast(BASE_APP_ROWS)
        // The icon that makes four rows fill the height (filled widgets are two rows tall whatever Widget Size says, so that page is
        // six rows and the old scale is left out of the fit).
        fun fittingIcon() = (if (widgetsFillRows && !widgetPage) fitHeight / (BASE_APP_ROWS + 2f)
            else (fitHeight - widgetBlock()) / BASE_APP_ROWS) - labelSpace - gap
        val startIcon = icon; val startGap = gap; val startWidget = widget; val startLabelSpace = labelSpace
        // Other short windows: tighten row spacing, then (Tier B) the app names, then icons, then the widget row, so the four app
        // rows fit the height instead of running under the controls. Rows stay at least 48dp tall.
        fun fitStacked() {
            if (needed() > fitHeight) gap = 0f
            if (needed() > fitHeight) hideLabelsFor(fittingIcon())
            if (needed() > fitHeight) icon = minOf(icon, fittingIcon().coerceAtLeast(MIN_ROW_ICON))
            if (!widgetsFillRows && !widgetPage && needed() > fitHeight) widget = minOf(widget, (fitHeight - 18f - 4f * rowFor(icon, gap)).coerceAtLeast(MIN_WIDGET_HEIGHT))
            // Four rows still do not fit (a short window too narrow to split): the same last resort as the two-column page.
            if (needed() > fitHeight) icon = minOf(icon, fittingIcon().coerceAtLeast(usefulIconFloor(gap)))
        }
        fitStacked()
        // Tier B, and even the smallest sizes leave the last row under the controls: the widget rows move to a page of their own and
        // the app rows are fitted again on their own, from the full sizes (they may well keep their names now).
        if (tierB && needed() > fitHeight + .5f) {
            widgetPage = true
            icon = startIcon; gap = startGap; labelSpace = startLabelSpace; labelsShown = labels
            widget = minOf(startWidget, (fitHeight - 18f).coerceAtLeast(MIN_WIDGET_HEIGHT))
            fitStacked()
        }
        // Laid out for the rows shown, so Rows › 4 looks exactly like before; switching the setting re-centers the page.
        layoutRows = rows
        // Extra rows tighten the spacing only when that's what makes them fit; otherwise the page scrolls.
        if (layoutRows > BASE_APP_ROWS && needed(layoutRows) > fitHeight) {
            val tight = minOf(gap, tightGap)
            if (needed(layoutRows, tight) <= fitHeight) gap = tight
            else if (shrinkIconsForRows) {
                // Both ways of spending the height: a filled widget is two rows tall, so everything shares (rows + 2) pitches.
                val pitch = if (widgetsFillRows && !widgetPage) fitHeight / (layoutRows + 2f) else (fitHeight - widgetBlock(tight)) / layoutRows
                gap = tight
                icon = minOf(icon, (pitch - labelSpace - tight).coerceAtLeast(MIN_ROWS_ICON))
            }
        }
    }
    val rowBeforeFill = rowFor(icon, gap)
    val duoPitchMax = if (tallRegular) DUO_PORTRAIT_ROW_PITCH_MAX_DP else DUO_ROW_PITCH_MAX_DP
    // Automatic rows fill the height: leftover space (less than a row) is shared out as even space between rows
    // instead of a wide empty margin, capped so pages never look stretched; the rest stays as the centering margin.
    // (Not in windows so short the spacing was already squeezed to fit.)
    if (fillSpace && !splitColumns && !p.pageTop && gap >= tightGap) {
        // Filled widgets grow with the gap too (two rows each), so the share is over the rows the page really has.
        val taken = (if (widgetPage) 0f else if (widgetsFillRows) 2 * rowFor(icon, gap) else widget + 18f) + layoutRows * rowFor(icon, gap)
        val leftover = fitHeight - realExtra - taken
        // With Duo spacing the pitch ceiling holds here too (the spacing the person set may already be past it, and stays).
        val room = if (duoSpacing) (maxOf(rowBeforeFill, duoPitchMax) - rowFor(icon, gap)).coerceAtLeast(0f) else Float.MAX_VALUE
        if (leftover > 0f) gap += minOf(leftover / (layoutRows + if (widgetPage) 0 else if (widgetsFillRows) 3 else 1), 12f, room)
    }
    // DUO_SPACING: the Duo's rows are about 17% further apart than Folio's on the cover (an iPhone's, about 16 mm). Any window
    // and any row count, whose spacing was not squeezed to fit, and only out of height that is really free, never past
    // [DUO_ROW_GAIN_CAP]: a bigger window gets more rows (Automatic) rather than stretched ones.
    if (duoSpacing && !splitColumns && !p.pageTop && gap >= p.rowGap) {
        val taken = (if (widgetPage) 0f else if (widgetsFillRows) 2 * rowFor(icon, gap) else widget + 18f) + layoutRows * rowFor(icon, gap)
        val leftover = fitHeight - realExtra - taken
        val gainCap = if (tallRegular) DUO_PORTRAIT_ROW_GAIN_CAP else DUO_ROW_GAIN_CAP
        val allowed = minOf(rowBeforeFill * (1f + gainCap), maxOf(rowBeforeFill, duoPitchMax)) - rowFor(icon, gap)
        val units = layoutRows + if (widgetsFillRows && !widgetPage) 2 else 0
        if (leftover > 0f && allowed > 0f) gap += minOf(leftover / units, allowed)
    }
    if (widgetsFillRows) widget = filledWidget(icon, gap)
    val row = rowFor(icon, gap)
    // The widget rows and the space under them above the first app row: none where they have a page of their own.
    val topBlock = if (widgetPage) 0f else widget + 18f
    // Center the page vertically. Two columns: the left half (widget row plus two app rows) is the taller one; extra
    // rows continue in the right half and scroll, so they don't move the page either.
    val pageHeight = if (splitColumns) maxOf(widget + 18f + 2f * row, 3f * row) else topBlock + layoutRows * row
    // Centered in the free space; tall phones may sit lower (up to 18% of the height) instead of leaving the bottom empty.
    // DUO_SPACING: what is left after the rows are spaced is shared evenly above and below, so neither band looks large.
    val contentTop = if (p.pageTop) 16f else if (duoSpacing && !splitColumns) ((height - (pageHeight - gap) - homeBottomSpace - realExtra) / 2f).coerceAtLeast(16f)
        else ((height - pageHeight - homeBottomSpace) / 2f).coerceIn(16f, maxOf(72f, height * .18f))
    // Search reclaims the redundant bottom controls' space for all four dock apps.
    // Extremely short windows still scroll rather than reduce touch targets below 48dp.
    // The status rail sits at the content top; in two columns the dock shares its edge with it, so it starts below.
    // Under the dock: the controls' real stack, not a fixed 124 dp sized for two at one icon size (#256: one Search button
    // took 124 dp, and the dock's spacing was squeezed to fit what was left).
    val homeReserve = railControlsReserve(homeRailControls, icon)
    val bottomReserve = if (inLibrary) 12f else railControlsReserve(railControls, icon)
    // A custom status position runs from the top down to where the status still leaves room for four dock targets
    // under it (or, with the dock at the bottom, until it would reach the dock bar). Before the status is measured it
    // sits level with the apps.
    val statusSpan = (statusHeight - 22f).coerceAtLeast(0f)
    val statusTop = if (p.statusAlignToGrid || statusHeight <= 0f) contentTop else {
        val lowest = if (horizontalDock) height - homeBottomSpace - statusSpan
            else height - homeReserve - slots * 48f - 16f - 10f - statusSpan
        16f + p.statusPosition * (lowest - 16f).coerceAtLeast(0f)
    }
    // [statusHeight] is the rail's full height (its location slot included) plus a 22dp margin, and the rail sits at
    // [contentTop], so the dock starts 10dp under the status capsule whatever the capsule holds (Focus, Silent, Rings…).
    // In very short windows the gap gives way first, never the capsule itself.
    val statusBottom = if (statusHeight > 0f) statusTop + statusHeight - 22f else 0f
    val belowStatus = if (statusHeight > 0f) maxOf(statusBottom, minOf(statusBottom + 10f, height - homeReserve - 76f)) else 0f
    val topLimit = maxOf(8f, belowStatus)
    // Outer dock edges span the first through third icon images, excluding the last label.
    // Never shorter than four 48dp dock targets, even when a short window has shrunk the rows.
    // Space between dock apps makes the dock taller; aligned with the rows, it grows evenly above and below them.
    val dockSpace = p.dockSpacing
    val pitchFloor = if (p.dockCompact) COMPACT_DOCK_PITCH else STANDARD_DOCK_PITCH
    // A Side Bar about to end a place short of the four it always holds gives up some air first: the gap under the status
    // narrows to SNUG and the space kept under the dock loses its spare margin, so a flip's cover held sideways shows all
    // four apps instead of three and a fade (25 Dec 2026). The dock only takes this when it wins a whole place.
    fun wholePlacesIn(room: Float) = kotlin.math.floor((room - 16f) / pitchFloor + .001f)
    fun tightReserve(reserve: Float, controls: Int) = if (controls <= 0) FolioSpace.SMALL.toFloat() else reserve - (10f - FolioSpace.SNUG)
    val tightTopLimit = if (statusHeight > 0f) maxOf(8f, minOf(topLimit, statusBottom + FolioSpace.SNUG)) else topLimit
    // The App Library keeps no controls under its dock, but never more room there than Home's tightened dock, or the swipe would cost a place.
    val tightBottomReserve = if (inLibrary) minOf(bottomReserve, tightReserve(homeReserve, homeRailControls)) else tightReserve(bottomReserve, railControls)
    val looseRoom = (height - topLimit - bottomReserve).coerceAtLeast(76f)
    val tightRoom = (height - tightTopLimit - tightBottomReserve).coerceAtLeast(76f)
    // Judged on the Home pages, so the App Library and Discover keep the same gaps and the dock never moves on a swipe.
    val looseHomeRoom = (height - topLimit - homeReserve).coerceAtLeast(76f)
    val tightHomeRoom = (height - tightTopLimit - tightReserve(homeReserve, homeRailControls)).coerceAtLeast(76f)
    val tightDock = !horizontalDock && !splitColumns && wholePlacesIn(looseHomeRoom) < minOf(slots, MIN_DOCK_SLOTS.toFloat()) &&
        wholePlacesIn(tightHomeRoom) > wholePlacesIn(looseHomeRoom)
    val dockTopLimit = if (tightDock) tightTopLimit else topLimit
    val dockBottomReserve = if (tightDock) tightBottomReserve else bottomReserve
    val dockHomeReserve = if (tightDock) tightReserve(homeReserve, homeRailControls) else homeReserve
    val dockRoom = if (tightDock) tightRoom else looseRoom
    // The Side Bar shows only the places that fit whole; the bottom bar scrolls sideways as before.
    val shownSlots = if (horizontalDock) slots else minOf(slots, maxOf(MIN_DOCK_SLOTS.toFloat(), kotlin.math.floor((dockRoom - 16f) / pitchFloor)))
    val desiredHeight = maxOf(shownSlots * pitchFloor + 16f, (if (p.dockAlignToGrid) 2f * row + icon else 256f) + shownSlots * dockSpace)
    // A Side Bar too short for even the four places it always holds ends on a whole place and scrolls to the rest,
    // instead of cutting the last icon in half at its edge (a landscape phone or a small window).
    val wholePlaces = kotlin.math.floor((dockRoom - 16f) / pitchFloor + .001f).coerceAtLeast(1f)
    val dockHeight = if (!horizontalDock && wholePlaces < shownSlots) wholePlaces * pitchFloor + 16f else minOf(desiredHeight, dockRoom)
    val dockRowHeight = ((dockHeight - 16f) / shownSlots).coerceAtLeast(pitchFloor)
    // Use the home position as the anchor, so removing library buttons does not
    // move a low-positioned dock on ordinary page swipes. Move up only to fit.
    val homeDockHeight = minOf(desiredHeight, (height - dockTopLimit - dockHomeReserve).coerceAtLeast(76f))
    // Aligned with the app rows: below the widget row when stacked; in two columns the app rows start at the
    // top, so the dock starts below the status rail instead of running into it.
    // Two columns (iPhone Duo): status pinned to the top of the rail, the dock to the bottom, open space between.
    val homeDockTop = (if (splitColumns) height - dockHomeReserve - homeDockHeight
        // Centered: the same space above the dock (under the status) as below it (over the page controls), whatever the screen's height.
        else if (p.dockCentered) dockTopLimit + (height - dockHomeReserve - dockTopLimit - homeDockHeight).coerceAtLeast(0f) / 2f
        else if (p.dockAlignToGrid) contentTop + topBlock - 2f * dockSpace else height * p.dockPosition - homeDockHeight / 2f)
        .coerceIn(dockTopLimit, maxOf(dockTopLimit, height - homeDockHeight - dockHomeReserve))
    val dockTop = homeDockTop.coerceIn(dockTopLimit, maxOf(dockTopLimit, height - dockHeight - dockBottomReserve))
    // Bottom bar: the spacing widens each app's slot, but the bar still fits its window (beside the Side Bar, or the whole width).
    val barRoom = (if (dockBesideRail) width - dockWidth - 12f else width) - 32f
    // DUO_SPACING dock apps: never smaller than today's, larger only while the pill, the row (or the bar, and its room)
    // still holds them with margin, so every fit rule keeps working.
    val oldDockIcon = dockIconSize(icon, legible = tierB)
    val dockIconRoom = if (horizontalDock) minOf(dockBarHeight - 22f, (barRoom - 16f) / slots - 22f) else minOf(p.dockWidth - 12f, dockRowHeight - 4f)
    val roomyDockIcon = if (!duoSpacing) oldDockIcon else maxOf(oldDockIcon, minOf(icon * DUO_DOCK_RATIO, dockIconRoom))
    // Dock › Size: smaller is smaller; larger grows only as far as the dock has room (never below what it had), so it always fits.
    val sizedDockIcon = if (p.dockSize <= 1f) roomyDockIcon * p.dockSize
        else minOf(roomyDockIcon * p.dockSize, maxOf(roomyDockIcon, dockIconRoom))
    // Fit more dock apps: the icon gives way to the room a place has, so a tighter place never crowds it.
    val fittedDockIcon = if (p.dockCompact) minOf(sizedDockIcon, maxOf(dockIconRoom, 24f)) else sizedDockIcon
    // A Side Bar holding more than the standard six packs its places at the 48 dp a touch target needs, so its icons give way to leave
    // 8 dp between them (never under 28 dp) instead of touching. Six or fewer keep the icon they always had.
    val dockIcon = if (!horizontalDock && shownSlots > STANDARD_DOCK_SLOTS) minOf(fittedDockIcon, maxOf(dockRowHeight - 8f, 28f)) else fittedDockIcon
    val basePitch = dockIcon + 22f
    val dockPitch = if (dockSpace <= 0f) basePitch else minOf(basePitch + dockSpace, maxOf(basePitch, (barRoom - 16f) / slots))
    // With the dock at the bottom and no Side Bar beside the page (upright unfolded, or Full-width Home), the page is
    // centered in the window, so narrower columns stay centered too instead of hugging the left edge.
    val columnsInset = if (!splitColumns && horizontalDock && !dockBesideRail) (gridWidth - 4f * cell) / 2f else 0f
    val laidOut = HomeGeometry(expanded, homeWidth, gridWidth, icon, row, widget, contentTop, dockTop, dockHeight, dockRowHeight,
        splitColumns = splitColumns, cellWidth = if (splitColumns) splitCell else cell, zoneGap = if (splitColumns) zoneGap else 0f,
        horizontalDock = horizontalDock, dockBarHeight = dockBarHeight, dockBesideRail = dockBesideRail, statusTop = statusTop,
        appRows = rows, fitAppRows = if (splitColumns) BASE_APP_ROWS else fitRows, rowGap = gap, columnsInset = columnsInset, dockPitch = dockPitch,
        // barRoom keeps a 32 dp margin for spacing the apps out; the bar itself may use the whole room beside the Side Bar.
        dockBarRoom = (barRoom + 32f).coerceAtLeast(0f), dockIcon = dockIcon, dockWidth = dockWidth, dockShownSlots = shownSlots.toInt(),
        controlGlyph = pageControlGlyph(legible = tierB), controlShelf = tierB, labelsShown = labelsShown, widgetPage = widgetPage)
    // The page controls take more than the space this was measured for, and the usual four rows would end under them:
    // lay the window out again for the real space (once), so no row of a short window is clipped.
    // The visible page ends before the last row's own space under its label.
    val shownEnd = contentTop - gap + if (splitColumns) pageHeight else topBlock + minOf(layoutRows, BASE_APP_ROWS) * row
    val dockExtra = homeBottomSpace - baseBottomSpace
    if (controlsSpace > baseBottomSpace && shownEnd > height - controlsSpace - dockExtra + 0.5f) {
        return homeGeometry(width, height, preset, labels, statusHeight, labelHeight, inLibrary, controlsSpace, railControls, homeRailControls,
            classScale, appRows, foldAtCenter, fillSpace, dockSlots, statusRail, widgetsFillRows, shrinkIconsForRows, duoSpacing, controlsSpace = 0f)
    }
    return laidOut
}

/** Keep stored order stable across installs, removals and configuration changes. */
fun reconcileOrder(saved: List<String>, installed: List<String>): List<String> {
    val present = installed.toSet()
    return (saved.filter { it in present } + installed).distinct()
}

/** Installing an app must never create a home-screen pin. */
fun reconcilePins(saved: List<String>, installed: List<String>): List<String> {
    val available = installed.toSet()
    return saved.filter { it in available }.distinct()
}

fun migrateHomePins(legacy: List<String>, installed: List<String>, suggested: List<String>): List<String> {
    val surviving = reconcilePins(legacy, installed)
    val oldSet = surviving.toSet()
    val wasReordered = surviving.isNotEmpty() && surviving != installed.filter { it in oldSet }
    return if (wasReordered) surviving.take(16) else reconcilePins(suggested, installed).take(16)
}

fun homePageCount(cellCount: Int) = maxOf(1, (cellCount + HOME_CELLS - 1) / HOME_CELLS)

fun moveApp(order: List<String>, id: String, offset: Int): List<String> {
    val from = order.indexOf(id)
    if (from < 0) return order
    val to = (from + offset).coerceIn(0, order.lastIndex)
    return order.toMutableList().apply { add(to, removeAt(from)) }
}

/**
 * A Home page's own look (after Atria's per-page layouts): icon size and labels. It only changes how icons draw inside
 * their cells, never the grid, so widgets, dragging and the dock stay lined up on every page.
 */
data class PageStyle(val iconScale: Float = 1f, val labels: Boolean? = null) {
    val isDefault get() = iconScale == 1f && labels == null

    /** Icon size and label visibility on this page, given the Home-wide values and the cell the icon lives in. */
    fun apply(geometry: HomeGeometry, labelsHome: Boolean): Pair<Float, Boolean> {
        val labels = labels ?: labelsHome
        // Without labels an icon may use the label's room too; it never outgrows its cell.
        val room = minOf(geometry.cellWidth - 8f, geometry.rowHeight - (if (labels) 22f else 8f))
        return (geometry.iconSize * iconScale).coerceIn(32f, maxOf(32f, room)) to labels
    }

    companion object {
        val SIZES = listOf("Small" to .82f, "Default" to 1f, "Large" to 1.14f)
    }
}

/** A folder's own width and height (dp), set by dragging its resize handle; a folder without one sizes itself
 * automatically. Free-form rather than grid-snapped, since a folder doesn't live on Home's app grid. */
data class FolderSize(val width: Float, val height: Float)

/**
 * iPhone Duo-style displacement around a horizontal fold (a half-open phone held upright): instead of leaving a row of
 * icons in the curve, that row and every row after it move down past the fold. A widget is never split: if one spans
 * the fold, the move starts at its first row. All values in dp; [gridTop] and the hinge are in window coordinates.
 * Returns the first moved row and how far rows move, or null when nothing is in the fold (or the page is two columns).
 */
fun foldDisplacement(cells: HomeCellLayout, rows: Int, gridTop: Float, hingeTop: Float, hingeBottom: Float,
    widgets: List<Pair<Int, Int>>, margin: Float = 12f): Pair<Int, Float>? {
    if (cells.splitRow != null || hingeBottom <= hingeTop - 1f) return null
    val hit = (0 until rows).firstOrNull { row ->
        val top = gridTop + cells.y(row)
        val bottom = top + cells.spanHeight(row, 1)
        bottom > hingeTop - margin && top < hingeBottom + margin
    } ?: return null
    val start = widgets.filter { (row, span) -> row < hit && row + span > hit }.minOfOrNull { it.first } ?: hit
    val shift = hingeBottom + margin - (gridTop + cells.y(start))
    return if (shift > 0f) start to shift else null
}

/**
 * App Library category columns for a library [widthDp] wide: as many tiles as fit at about the size they are on a
 * phone (~150dp with 14dp gaps, to the nearest count), so the unfolded screen shows more categories rather than bigger
 * ones. The library panel isn't centered on the fold, so an even column count wouldn't keep tiles off the crease.
 */
fun libraryColumns(widthDp: Float): Int =
    kotlin.math.round((widthDp + LIBRARY_GAP_DP) / (LIBRARY_TILE_DP + LIBRARY_GAP_DP)).toInt().coerceIn(2, 6)

private const val LIBRARY_TILE_DP = 150f
private const val LIBRARY_GAP_DP = 14f

/**
 * How much larger Folio draws on big screens (tablets, desktop windows, large foldables), so Home, the dock, panels
 * and sheets fill the space like iPad does instead of looking like a phone layout floating in a big window.
 * Exactly 1 on phones, flip phones and the Galaxy Z Fold's inner screen; grows with the smaller of the two sides.
 */
fun uiScale(widthDp: Float, heightDp: Float, classScale: Float = 1f): Float {
    if (!fitsRegularHomeLayout(widthDp, heightDp, classScale)) return 1f
    // Judged at the device's own density: a phone set to a larger Smallest width / smaller Screen zoom has more dp,
    // not a bigger screen, and scaling it up would undo that choice (and shrink Home below the unfolded layout).
    val long = maxOf(widthDp, heightDp) * classScale
    val short = minOf(widthDp, heightDp) * classScale
    return minOf(long / 960f, short / 700f).coerceIn(1f, 1.45f)
}

/**
 * Edit-mode grabbers: the saved dock position that puts the dock's middle at [centerY] dp in a window [height] dp tall.
 * [homeGeometry] clamps whatever is saved to the safe edges, so any drag ends somewhere safe and the grabber can't lose
 * the dock off screen. Inverse of `height * dockPosition - dockHeight / 2` there.
 */
fun dockPositionForCenter(centerY: Float, height: Float): Float =
    if (height <= 0f) LayoutPreset().dockPosition else (centerY / height).coerceIn(0f, 1f)

/**
 * A keyboard or TalkBack step: the position that puts the dock [steps] of 5% of the window height above (negative) or
 * below where it is drawn now ([visibleCenter]). It starts from the drawn place, not the saved one, because a drag to an
 * edge saves 0 or 1 while the dock stops at the safe edge: stepping from the saved value would do nothing visible for
 * several steps.
 */
fun dockPositionStepFrom(visibleCenter: Float, height: Float, steps: Int): Float =
    dockPositionForCenter(visibleCenter + steps * 0.05f * height, height)
