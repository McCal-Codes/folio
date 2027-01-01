@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.mccal.folio

import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import android.appwidget.AppWidgetProviderInfo
import android.os.UserManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.TextStyle
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

@Composable
internal fun ExpandedWorkspace(
    nativePager: androidx.compose.foundation.pager.PagerState,
    motion: WorkspacePageMotion,
    firstHome: Int,
    leftPageContent: @Composable (Modifier) -> Unit,
    /** iPad-style Today View kept beside Home in place of the unfolded-only page. */
    besideContent: (@Composable (Modifier) -> Unit)? = null,
    visibleHomePages: Int,
    panelWidth: Dp,
    contentHeight: Dp,
    bottomSpace: Dp,
    geometry: HomeGeometry,
    state: LauncherState,
    previewSlots: List<String?>,
    previewLeadingSlots: List<String?>,
    previewWidgetPlacements: List<WidgetPlacement>,
    appsById: Map<String, AppEntry>,
    widgets: WidgetController,
    drag: HomeDragState,
    target: DropTarget?,
    insertionTarget: DropTarget?,
    libraryQuery: String,
    onLibraryQuery: (String) -> Unit,
    onLaunch: (AppEntry) -> Unit,
    onLaunchFrom: (AppEntry, android.graphics.Rect?) -> Unit,
    onPinned: (String, Boolean) -> Unit,
    onTurnOnWork: (Long) -> Unit,
    onRetryApps: () -> Unit = {},
    onActions: (AppEntry) -> Unit,
    onWidget: (Int) -> Unit,
    onFolder: (String) -> Unit,
    onEmptyWidget: (Int) -> Unit,
    onMove: (String, Int) -> Unit = { _, _ -> },
    /** The app menu opened from the App Library rather than from Home. */
    onLibraryActions: (AppEntry) -> Unit = onActions,
    /** Back swipe progress over the App Library (predictive back), 0–1. */
    libraryBack: () -> Float = { 0f },
    /** Where the App Library was left, kept by Home across a fold or an unfold. */
    libraryPlace: LibraryPlace? = null,
    /**
     * Where this workspace's left edge is in the window, in px, without New motion's rubber band: where the App Library stops, so
     * it is laid out for the fold as it will rest while it slides. Read as the library is placed. Null: where it is drawn.
     */
    windowLeft: (() -> Float)? = null,
    /** A tap on the message Home shows when apps or the layout couldn't be loaded. */
    onProblem: () -> Unit,
) {
    val density = LocalDensity.current
    val viewportWidth = motion.pageWidth
    val stride = motion.homeStride
    val initialHomeOrigin = with(density) { panelWidth.toPx() }
    val homePaneWidth = with(density) { (geometry.gridWidth + 16f).dp.toPx() }
    val stateHolder = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val visibleHomes by remember(nativePager, motion, firstHome, visibleHomePages, initialHomeOrigin, homePaneWidth) {
        derivedStateOf(structuralEqualityPolicy()) {
            val physicalPosition = nativePager.currentPage + nativePager.currentPageOffsetFraction
            val scroll = motion.offset(physicalPosition)
            val intersectingHomes = (0 until visibleHomePages).filter { page ->
                val start = initialHomeOrigin + page * stride
                start + homePaneWidth > scroll && start < scroll + viewportWidth
            }
            val nearestLogicalPage = nativePager.currentPage - firstHome
            // While Discover is current, keep the initial Home pair cached. Otherwise Home 2
            // is recreated midway through the first native exit and provider inflation can
            // block the gesture frame even though that pane began offscreen.
            val retentionAnchor = nearestLogicalPage.coerceAtLeast(0)
            (intersectingHomes + (retentionAnchor - 1..retentionAnchor + 1))
                .filter { it in 0 until visibleHomePages }.distinct().sorted()
        }
    }
    val place: Modifier.(Float) -> Modifier = { x ->
        offset {
            val physicalPosition = nativePager.currentPage + nativePager.currentPageOffsetFraction
            IntOffset((x - motion.offset(physicalPosition)).roundToInt(), 0)
        }
    }
    // A pane that has slid off to the left leaves its last stretch in the margin before the first grid column (the panes
    // start 259 px in, so the one before is not gone when the next arrives). That edge is not a page to look at: it fades out
    // as it reaches the margin and, once only the margin holds it, is moved out of reach so a touch there cannot land on it.
    // Only between Home pages: past the last one, the App Library pushes the pages off the edge as they were there. Faded by
    // where they had been pushed to, they faded out in the margin on the way, a ghost at the left edge as the library settled.
    // A window too narrow for the grid beside a wide dock (650 to 680 dp unfolded) lays the last page out past the pager's edge,
    // so the pager alone left a strip of it beside the library once it stopped: what would still show there slides that much
    // farther, a share at a time, and is gone as the library stops. Right to left the panes are mirrored but a layer's
    // translation is not, so both moves go the way the pages leave.
    val marginPx = (initialHomeOrigin - stride).coerceAtLeast(0f)
    val marginFadePx = with(density) { 96.dp.toPx() }
    val lastHomePosition = (firstHome + visibleHomePages - 1).toFloat()
    val libraryScroll = motion.offset(lastHomePosition + 1f)
    val leave = if (LocalLayoutDirection.current == LayoutDirection.Rtl) 1f else -1f
    val clearOfMargin: Modifier.(Float) -> Modifier = { x ->
        graphicsLayer {
            val physicalPosition = nativePager.currentPage + nativePager.currentPageOffsetFraction
            val right = x - motion.offset(minOf(physicalPosition, lastHomePosition)) + homePaneWidth
            val hidden = right <= marginPx
            val pastLast = (physicalPosition - lastHomePosition).coerceIn(0f, 1f)
            val showingAtRest = (x - libraryScroll + homePaneWidth).coerceAtLeast(0f)
            translationX = leave * (if (hidden) 2f * homePaneWidth else pastLast * showingAtRest)
            alpha = ((right - marginPx) / marginFadePx).coerceIn(0f, 1f)
        }
    }
    val showDiscover by remember(nativePager, firstHome) {
        derivedStateOf(structuralEqualityPolicy()) {
            firstHome > 0 && nativePager.currentPage + nativePager.currentPageOffsetFraction <= firstHome + .25f
        }
    }
    val leadingX = initialHomeOrigin - stride
    val showLeading by remember(nativePager, motion, firstHome, panelWidth, leadingX, homePaneWidth) {
        derivedStateOf(structuralEqualityPolicy()) {
            val physicalPosition = nativePager.currentPage + nativePager.currentPageOffsetFraction
            val scroll = motion.offset(physicalPosition)
            panelWidth.value > 0f && physicalPosition - firstHome < 2.25f &&
                leadingX - scroll + homePaneWidth > -24f
        }
    }
    val libraryPhysicalPage = firstHome + visibleHomePages
    val showLibrary by remember(nativePager, libraryPhysicalPage) {
        derivedStateOf(structuralEqualityPolicy()) {
            nativePager.currentPage + nativePager.currentPageOffsetFraction >= libraryPhysicalPage - 1.25f
        }
    }

    Box(Modifier.fillMaxSize().clipToBounds().testTag("expanded-workspace")) {
        if (showDiscover) {
            key("discover-pane") {
                Box(Modifier.place(-viewportWidth).fillMaxSize()) { leftPageContent(Modifier.fillMaxSize()) }
            }
        }

        if (showLeading) {
            key("expanded-leading-home") {
                stateHolder.SaveableStateProvider("expanded-leading-home") {
                    Box(Modifier.place(leadingX).clearOfMargin(leadingX).width((geometry.gridWidth + 16f).dp).fillMaxHeight()
                        .testTag("expanded-leading-home")) {
                        if (besideContent != null) besideContent(Modifier.fillMaxSize()) else HomePagePane(
                            -1, state, previewSlots, previewLeadingSlots, previewWidgetPlacements, appsById, geometry, contentHeight, bottomSpace,
                            widgets, drag, target, insertionTarget, showLargeWidget = true,
                            onLaunch = onLaunchFrom, onActions = onActions, onWidget = onWidget,
                            onFolder = onFolder, onEmptyWidget = onEmptyWidget, onMove = onMove, onProblem = onProblem,
                            modifier = Modifier,
                        )
                    }
                }
            }
        }

        visibleHomes.forEach { page ->
            key("expanded-home-$page") {
                stateHolder.SaveableStateProvider("expanded-home-$page") {
                    Box(Modifier.place(initialHomeOrigin + page * stride).clearOfMargin(initialHomeOrigin + page * stride)
                        .width((geometry.gridWidth + 16f).dp).fillMaxHeight()) {
                        HomePagePane(
                            page, state, previewSlots, previewLeadingSlots, previewWidgetPlacements, appsById, geometry, contentHeight, bottomSpace,
                            widgets, drag, target, insertionTarget, showLargeWidget = page > 0,
                            onLaunch = onLaunchFrom, onActions = onActions, onWidget = onWidget,
                            onFolder = onFolder,
                            onEmptyWidget = onEmptyWidget,
                            onMove = onMove,
                            onProblem = onProblem,
                        )
                    }
                }
            }
        }

        if (showLibrary) {
            key("library-pane") {
                val libraryPadding = PaddingValues(start = FolioSpace.LARGE.dp, top = FolioSpace.LARGE.dp, bottom = bottomSpace)
                val paddingLeft = with(density) { libraryPadding.calculateLeftPadding(LocalLayoutDirection.current).toPx() }
                Box(Modifier.place((visibleHomePages - 1) * stride + viewportWidth).fillMaxSize()) {
                    AppLibrary(state, libraryQuery, onLibraryQuery, onLaunch, onPinned,
                        onActions = onLibraryActions,
                        modifier = Modifier.fillMaxSize()
                            .graphicsLayer { val b = libraryBack(); scaleX = 1f - .14f * b; scaleY = scaleX; alpha = 1f - .35f * b; translationX = size.width * .08f * b }
                            .padding(libraryPadding)
                            .testTag("library-page"),
                        drag = drag, page = visibleHomePages, onLaunchFrom = onLaunchFrom, onTurnOnWork = onTurnOnWork, onRetryApps = onRetryApps, place = libraryPlace,
                        // Once it stops, it is at the workspace's own edge, inside its padding.
                        restLeft = windowLeft?.let { left -> { left() + paddingLeft } })
                }
            }
        }
    }
}

@Composable
internal fun HomePagePane(
    page: Int,
    state: LauncherState,
    previewSlots: List<String?>,
    previewLeadingSlots: List<String?>,
    previewWidgetPlacements: List<WidgetPlacement>,
    appsById: Map<String, AppEntry>,
    geometry: HomeGeometry,
    contentHeight: Dp,
    bottomSpace: Dp,
    widgets: WidgetController,
    drag: HomeDragState,
    target: DropTarget?,
    insertionTarget: DropTarget?,
    showLargeWidget: Boolean,
    onLaunch: (AppEntry, android.graphics.Rect?) -> Unit,
    onActions: (AppEntry) -> Unit,
    onWidget: (Int) -> Unit,
    onFolder: (String) -> Unit,
    onEmptyWidget: (Int) -> Unit = {},
    /** Moves an app or folder by a number of cells (TalkBack actions and Alt+arrow keys; no dragging needed). */
    onMove: (String, Int) -> Unit = { _, _ -> },
    /** A tap on the message Home shows when apps or the layout couldn't be loaded. */
    onProblem: () -> Unit,
    modifier: Modifier = Modifier,
    /** The part of the page this pager page draws: its widget rows or its app rows alone on a window too short for both. */
    band: HomeBand = HomeBand.ALL,
) {
    val homeOptionsLabel = stringResource(R.string.home_options)
    val homeScroll = rememberScrollState()
    var paneBounds by remember { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
    val pageStart = homeCellIndex(page, 0)
    val backgroundTarget = (pageStart until pageStart + HOME_CELLS).firstOrNull { index ->
        homeCellShown(index, geometry.appRows) && state.layout.slotAt(index) == null && state.widgetPlacements.none { index in it.coveredIndices() }
    } ?: pageStart
    val verticalEdge = with(LocalDensity.current) { 42.dp.toPx() }
    LaunchedEffect(drag.active, page, paneBounds) {
        while (drag.active) {
            val pointer = drag.pointer
            val amount = when {
                !paneBounds.contains(pointer) -> 0f
                pointer.y < paneBounds.top + verticalEdge && homeScroll.canScrollBackward -> -18f
                pointer.y > paneBounds.bottom - verticalEdge && homeScroll.canScrollForward -> 18f
                else -> 0f
            }
            if (amount != 0f) homeScroll.scrollBy(amount)
            delay(16)
        }
    }
    val edit = LocalHomeEdit.current
    val context = LocalContext.current
    val doubleTapAction = FolioAction.entries.firstOrNull { it.name == state.triggerActions[FolioTrigger.DOUBLE_TAP.name] } ?: FolioAction.NONE
    Box(modifier.testTag("home-page-$page")
        // Jiggle mode: a tap on empty space (not on an icon, which handles its own taps) finishes editing.
        .pointerInput(edit.active, doubleTapAction, backgroundTarget, drag.active) {
            // Like iPhone, a long-press anywhere on empty Home (below the grid too) starts jiggle mode,
            // and a second one opens the Home options.
            val longPress: (Offset) -> Unit = { if (!drag.active) onEmptyWidget(backgroundTarget) }
            when {
                edit.active -> detectTapGestures(onTap = { edit.stop() }, onLongPress = longPress)
                // Activator-style double-tap on empty Home.
                doubleTapAction != FolioAction.NONE -> detectTapGestures(onDoubleTap = { FolioActions.run(context, doubleTapAction) }, onLongPress = longPress)
                else -> detectTapGestures(onLongPress = longPress)
            }
        }
        .semantics {
            onLongClick(homeOptionsLabel) {
                if (!drag.active) onEmptyWidget(backgroundTarget)
                !drag.active
            }
        }
        .onGloballyPositioned { paneBounds = it.boundsInRoot() }
        .width((geometry.gridWidth + 16f).dp)
        .height((contentHeight - bottomSpace).coerceAtLeast(0.dp))) {
        Box(Modifier.width(16.dp).fillMaxHeight().testTag("home-options-margin-$page")
            .pointerInput(backgroundTarget, drag.active) {
                detectTapGestures(onLongPress = {
                    if (!drag.active) onEmptyWidget(backgroundTarget)
                })
            })
        // Jiggle mode: room under the + / Edit / Done bar so the top row's remove buttons never crowd it.
        // Frozen while something is held: sliding the grid under a finger would change where it drops.
        var roomWanted by remember { mutableStateOf(edit.active) }
        roomWanted = editBarShown(roomWanted, edit.active, drag.active)
        // Only as much room as the Edit bar actually needs above this page's first row; pushing the whole grid down by a
        // fixed amount cut off the bottom row's labels on screens that already had space at the top.
        // Unfolded, the bar is at the top too and the grid gives way by the little the pills need beyond the free strip.
        // The upright unfolded window keeps its grid clear of the bar's corners, so there the bar needs no room at all.
        val besideGrid = jiggleBarBesideGrid(geometry.horizontalDock, geometry.dockBesideRail, geometry.homeWidth, geometry.gridWidth, LocalDensity.current.fontScale)
        val editRoom by animateDpAsState(if (roomWanted) jiggleBarRoom(((if (geometry.expanded) JIGGLE_BAR_BOTTOM_UNFOLDED + (JIGGLE_BAR_LIFT - edit.barLift) else JIGGLE_BAR_BOTTOM) + edit.barExtra).value, geometry.contentTop, besideGrid).dp else 0.dp, label = "jiggle room")
        // The page was pushed down by the edit room, so its last row would sit under the page controls at rest. The page gets that much
        // more height (the controls below are small in edit mode, and drop to make way), instead of a bottom row cut off until you scroll.
        // Not on a page that scrolls (a phone held sideways): its controls stay put on their shelf, so the extra height ran the last row
        // under them (emulator pass, beta 10). There the row is reached by scrolling, inside the page.
        Column(Modifier.layout { measurable, constraints ->
                val extra = if (constraints.hasBoundedHeight && !geometry.controlShelf) editRoom.roundToPx() else 0
                val placeable = measurable.measure(constraints.copy(minHeight = constraints.minHeight + extra, maxHeight = if (constraints.hasBoundedHeight) constraints.maxHeight + extra else constraints.maxHeight))
                // Report the size the parent allows: a taller one is clamped, and Compose then re-centers the content on the clamp, which
                // lifted the whole grid by half the room (the edit bar kept overlapping the first row). The page still draws its extra height.
                layout(placeable.width, placeable.height.coerceIn(constraints.minHeight, constraints.maxHeight)) { placeable.placeRelative(0, 0) }
            }.offset(x = 16.dp).width(geometry.gridWidth.dp).fillMaxHeight()
            // A page taller than its window (a flip's cover) fades at the edge it scrolls toward, instead of ending in a hard cut.
            .edgeFade(homeScroll).verticalScroll(homeScroll)
            // Room under the last row, but only as much as the pane has left: rows that fill the pane must not make the page
            // scrollable, or a short upward drag left one page 8 dp above the other until Folio restarted.
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                val room = homePageBottomRoom(placeable.height, homeScroll.viewportSize, FolioSpace.SMALL.dp.roundToPx())
                layout(placeable.width, placeable.height + room) { placeable.placeRelative(0, 0) }
            }
            .padding(top = geometry.contentTop.dp + editRoom)) {
            val (pageIcon, pageLabels) = (state.pageStyles[page] ?: PageStyle()).apply(geometry, state.labels)
            // A short window hides the names to fit its rows (HomeGeometry.labelsShown), whatever this page asks for.
            SharedHomeGrid(page, state.homeSlots, state.leadingSlots, previewSlots, previewLeadingSlots, previewWidgetPlacements,
                appsById, geometry.copy(iconSize = pageIcon), pageLabels && geometry.labelsShown, widgets, drag, target,
                folders = state.folders, onLaunch = onLaunch, onActions = onActions, onWidget = onWidget,
                onFolder = onFolder, onEmptyWidget = onEmptyWidget, onMove = onMove,
                onEmptyDoubleTap = if (doubleTapAction == FolioAction.NONE) null else ({ FolioActions.run(context, doubleTapAction) }),
                tabletop = TweakOptions.on(state.tweakOptions, DUET_ID, "tabletop"), band = band)
            if (!state.homeReady) LinearProgressIndicator(Modifier.fillMaxWidth().padding(FolioSpace.LARGE.dp))
            if (state.error != null) Text(state.error, color = Color.White,
                modifier = Modifier.clickable(role = androidx.compose.ui.semantics.Role.Button, onClickLabel = stringResource(R.string.fix_saved_layout), onClick = onProblem)
                    .heightIn(min = FolioTouch.MIN.dp).padding(FolioSpace.MEDIUM.dp))
        }
    }
}

@Composable
internal fun CircleControl(icon: ImageVector, label: String, tag: String, visualSize: Dp, action: () -> Unit) {
    IconButton(onClick = action, modifier = Modifier.size(visualSize.coerceAtLeast(48.dp)).testTag(tag)) {
        Box(Modifier.size(visualSize).testTag("$tag-visual").background(liquidGlassFill(LiquidSurface.BUTTONS) ?: Glass.copy(alpha = .22f), CircleShape)
            .liquidGlassRim(LiquidSurface.BUTTONS, LIQUID_CAPSULE)
            .border(1.dp, Color.White.copy(alpha = .25f), CircleShape), contentAlignment = Alignment.Center) {
            // Home's ink, not fixed white: on a light surface a white icon on light glass vanished (27 Oct sweep, F03 follow-up).
            Icon(icon, label, tint = LocalHomeInk.current.primary, modifier = Modifier.size(22.dp))
        }
    }
}

/**
 * Whether an app or folder is drawn on the page whose cells are [pageRange], given where the live preview puts it ([previewIndex]:
 * the layout Apply or the drop will commit, null when it leaves Home). An item the edit pushes onto another page is not drawn here,
 * so the preview shows it gone, as Apply will; its saved cell only anchors its slide back if the edit is cancelled.
 */
internal fun drawnOnPage(previewIndex: Int?, pageRange: IntRange): Boolean = previewIndex != null && previewIndex in pageRange

@Composable
internal fun SharedHomeGrid(
    page: Int,
    savedSlots: List<String?>,
    savedLeadingSlots: List<String?>,
    previewSlots: List<String?>,
    previewLeadingSlots: List<String?>,
    widgetPlacements: List<WidgetPlacement>,
    appsById: Map<String, AppEntry>,
    geometry: HomeGeometry,
    labels: Boolean,
    widgets: WidgetController,
    drag: HomeDragState,
    target: DropTarget?,
    folders: List<FolderEntry>,
    onLaunch: (AppEntry, android.graphics.Rect?) -> Unit,
    onActions: (AppEntry) -> Unit,
    onWidget: (Int) -> Unit,
    onFolder: (String) -> Unit,
    onEmptyWidget: (Int) -> Unit,
    onMove: (String, Int) -> Unit = { _, _ -> },
    /** The Double Tap action, for empty cells: each cell takes its own taps, so the page behind never sees them. */
    onEmptyDoubleTap: (() -> Unit)? = null,
    tabletop: Boolean = false,
    /** Only the widget rows (0 and 1) or only the app rows, drawn from the top: see [HomeBand]. Rows left out take no drops. */
    band: HomeBand = HomeBand.ALL,
) {
    val rowHeight = geometry.rowHeight
    val edit = LocalHomeEdit.current
    // Flipbook's icon effect, only on a Home page the page effect turns; its position is read in each icon's layer.
    val iconEffect = LocalIconEffect.current
    val pageStart = homeCellIndex(page, 0)
    val pageRange = pageStart until pageStart + HOME_CELLS
    fun savedAt(index: Int) = if (page == -1) savedLeadingSlots.getOrNull(homeCellLocal(index)) else savedSlots.getOrNull(index)
    fun previewAt(index: Int) = if (page == -1) previewLeadingSlots.getOrNull(homeCellLocal(index)) else previewSlots.getOrNull(index)
    fun savedIndexOf(id: String) = if (page == -1) savedLeadingSlots.indexOf(id).takeIf { it >= 0 }?.let { homeCellIndex(-1, it) }
        else savedSlots.indexOf(id).takeIf { it >= 0 }
    fun previewIndexOf(id: String) = if (page == -1) previewLeadingSlots.indexOf(id).takeIf { it >= 0 }?.let { homeCellIndex(-1, it) }
        else previewSlots.indexOf(id).takeIf { it >= 0 }
    val draggedId = drag.source?.appId
    val homeTarget = (target as? DropTarget.Home)?.index
    val source = drag.source?.target as? DropTarget.Home
    // Positions are null when absent: on the unfolded-only page (-1) real indices are negative, so -1 is a real cell.
    val draggedPreviewIndex = draggedId?.let(::previewIndexOf)
    val hiddenIndex = when {
        !drag.active || !drag.moved -> null
        homeTarget != null -> draggedPreviewIndex
        source != null && target !is DropTarget.Dock -> draggedPreviewIndex
        else -> null
    }
    val dimDragged = drag.active && !drag.moved && source != null
    val pending = widgets.pendingPlacement?.takeIf { it.page == page }
    val pendingIsReplacement = pending != null && widgetPlacements.any { it.slot == pending.slot }
    val pageWidgets = widgetPlacements.filter { it.page == page } + listOfNotNull(pending?.takeUnless { pendingIsReplacement })
    // Cells under a widget take no app, so they get no empty-cell hint during a drag (it showed through the widget).
    val widgetCells = remember(pageWidgets) { pageWidgets.flatMapTo(mutableSetOf()) { it.coveredIndices() } }
    // More rows: the rows Home shows, or more where apps or widgets already sit lower; cells past them aren't drawn.
    val shownRows = shownHomeRows(geometry.appRows, pageRange.map { previewAt(it) ?: savedAt(it) }, pageWidgets)
    // The retained overflow widget (stored under the grid) draws right after the shown rows.
    fun displayRow(row: Int) = displayHomeRow(row, shownRows)
    val widgetRows = pageWidgets.map { displayRow(it.row) to it.spanY }
    val renderedRows = maxOf(shownRows, widgetRows.maxOfOrNull { it.first + it.second } ?: 0)
    // Stacked, or two columns side by side in a short, wide window (see HomeCellLayout).
    val cells = remember(geometry, widgetRows) { HomeCellLayout.forPage(geometry, widgetRows) }
    fun inBand(row: Int) = when (band) { HomeBand.ALL -> true; HomeBand.WIDGETS -> row < 2; HomeBand.APPS -> row >= 2 }
    // The app rows of a page whose widget rows are drawn apart start at the top: everything moves up by the widget rows' height.
    val bandTop = if (band == HomeBand.APPS) cells.y(2) else 0f
    val bandHeight = when (band) { HomeBand.ALL -> cells.height(renderedRows); HomeBand.WIDGETS -> cells.y(2); HomeBand.APPS -> cells.height(renderedRows) - bandTop }
    // Half folded like a laptop (phone upright): rows that would sit in the fold spring down past it, like iPhone Duo.
    val hinge = LocalHinge.current?.takeIf { it.active && !it.vertical }
    val density = LocalDensity.current
    // A widget move or resize that pushes apps along is committed as the gesture ends, when no drag or editing is on any more, and Undo
    // puts them back the same way: apps slide for a moment after the slots change. Folding changes the geometry, not the slots, so it
    // still places icons at once.
    // A new Rows setting does the same: with Settings open beside Home (the unfolded screens), the rows and icons settle to the new size
    // instead of jumping. Both screens use the same row count, so folding never starts this.
    val currentSlots = if (page == -1) savedLeadingSlots else savedSlots
    val currentPreview = if (page == -1) previewLeadingSlots else previewSlots
    var layoutSettling by remember { mutableStateOf(false) }
    var seenSlots by remember { mutableStateOf(currentSlots) }
    var seenPreview by remember { mutableStateOf(currentPreview) }
    var seenRows by remember { mutableIntStateOf(geometry.appRows) }
    // The preview counts too: apps that slide along while a widget is resized slide back if it is cancelled, instead of snapping.
    LaunchedEffect(currentSlots, currentPreview, geometry.appRows) {
        if (currentSlots != seenSlots || currentPreview != seenPreview || geometry.appRows != seenRows) {
            seenSlots = currentSlots; seenPreview = currentPreview; seenRows = geometry.appRows
            layoutSettling = true; kotlinx.coroutines.delay(700); layoutSettling = false
        }
    }
    val iconSize by animateFloatAsState(geometry.iconSize,
        if (layoutSettling) FolioMotion.spring<Float>(FolioMotion.Snap) else androidx.compose.animation.core.snap<Float>(), label = "home icon size")
    var gridTopDp by remember { mutableFloatStateOf(0f) }
    var gridLeftDp by remember { mutableFloatStateOf(0f) }
    // Over Folio's own photo each label reads the patch of it behind the label (LabelInk), worked out off the main thread per photo and
    // grid, from where the grid really sits in the window: unfolded, a page can be either pane. Android's wallpaper has none.
    val windowConfig = androidx.compose.ui.platform.LocalConfiguration.current
    val windowWidthDp = windowConfig.screenWidthDp.toFloat(); val windowHeightDp = windowConfig.screenHeightDp.toFloat()
    val labelLineDp = LocalLabelSize.current.lineSp
    // The grid's corner moves every frame while the edit bar's room animates, a page is swiped or the page scrolls, so it is read
    // through lambdas inside the label work, never here in composition.
    val labelBoxesAt = remember(cells, shownRows, geometry, windowWidthDp, windowHeightDp, labelLineDp, bandTop) {
        { left: Float, top: Float -> labelBoxes(GRID_COLUMNS, shownRows, { column, row -> cells.x(column, row) },
            { row -> cells.y(row) - bandTop }, cells.cellWidth, left, top, geometry.iconSize, labelLineDp, windowWidthDp, windowHeightDp) }
    }
    val labelRegions = if (labels) rememberLabelRegions(labelBoxesAt, { gridLeftDp }, { gridTopDp }, windowWidthDp / windowHeightDp.coerceAtLeast(1f),
        windowWidthDp, windowHeightDp,
        !LocalWallpaperTone.current.fromAndroid) else null
    val darkening = LocalHomeDarkening.current
    // Null while pending; the dim is taken in 20ths so its fade does not hand every label a new region each frame.
    fun labelRegionAt(column: Int, row: Int): RegionStats? {
        val index = row * GRID_COLUMNS + column
        val regions = labelRegions ?: return null
        val region = regions.stats?.getOrNull(index) ?: return null
        return region.shaded(quantizedShade(darkening.alphaOver(regions.boxes.getOrNull(index) ?: return null)))
    }
    val fold = hinge?.let { h -> with(density) {
        foldDisplacement(cells, renderedRows, gridTopDp, h.startPx.toDp().value, h.endPx.toDp().value, widgetRows)
    } }
    val tabletopOn = hinge != null && !hinge.vertical && tabletop
    val tabletopExtra = if (tabletopOn && fold != null) 24f else 0f
    val foldShift by animateFloatAsState((fold?.second ?: 0f) + tabletopExtra, FolioMotion.spring(.85f to 380f), label = "fold shift")
    val foldRow = fold?.first ?: Int.MAX_VALUE
    fun rowTop(row: Int) = cells.y(row) - bandTop + if (row >= foldRow) foldShift else 0f
    CompositionLocalProvider(LocalHomeIconSize provides geometry.iconSize) {
    Box(Modifier.fillMaxWidth().height((bandHeight + foldShift).dp)
        .onGloballyPositioned { val bounds = it.boundsInWindow(); with(density) { gridTopDp = bounds.top.toDp().value; gridLeftDp = bounds.left.toDp().value } }) {
        val cellWidth = cells.cellWidth.dp
        fun cellX(column: Int, row: Int) = cells.x(column, row).dp
        // What an icon's remove target may take outside it in edit mode (JiggleRemoveButton); a widget's is worked out from its frame.
        val iconRoom = homeIconRemoveRoom(cells.cellWidth, iconSize, geometry.rowGap)

        repeat(shownRows * GRID_COLUMNS) { localIndex ->
            val globalIndex = pageStart + localIndex
            val cell = DropTarget.Home(globalIndex)
            val savedId = savedAt(globalIndex)
            val savedApp = appsById[savedId]
            val savedFolder = folders.firstOrNull { it.id == savedId }
            val previewId = previewAt(globalIndex)
            // With a folder plate showing (FolderOrRoom), the plate is the feedback; the cell outline would double it.
            val highlighted = drag.active && target == cell && (drag.mergePreview == null || savedId != drag.mergePreview)
            val gap = hiddenIndex == globalIndex
            val row = localIndex / GRID_COLUMNS
            val cellHeight = cells.spanHeight(row, 1)
            if (inBand(row)) Box(Modifier.offset(x = cellX(localIndex % GRID_COLUMNS, row), y = rowTop(row).dp)
                .width(cellWidth).height(cellHeight.dp).testTag("home-cell-$globalIndex")
                .dropRegion(drag, cell, savedApp?.id ?: savedFolder?.id, page)
                // Keyboard and switch focus goes to the app or folder itself, not the empty cell behind it.
                .focusProperties { canFocus = false }
                .combinedClickable(onClick = { if (savedFolder != null) onFolder(savedFolder.id) else if (edit.active) edit.stop() },
                    onLongClick = { if (savedId == null && !drag.active) onEmptyWidget(globalIndex) },
                    // Only on an empty cell outside jiggle mode, so a tap on an app or folder isn't held back waiting
                    // for a second one.
                    onDoubleClick = onEmptyDoubleTap?.takeIf { savedId == null && !edit.active && !drag.active })
                .background(if (highlighted) Glass.copy(alpha = .25f) else Color.Transparent, RoundedCornerShape(FolioRadius.GROUP.dp))
                .border(if (highlighted) 2.dp else 0.dp,
                    if (highlighted) Color.White.copy(alpha = .8f) else Color.Transparent, RoundedCornerShape(FolioRadius.GROUP.dp)),
                contentAlignment = Alignment.TopCenter) {
                if (showsDropHint(drag.active, drag.source?.appId != null, gap, previewId, globalIndex in widgetCells)) Box(
                    Modifier.size(iconSize.dp).testTag(if (gap) "drag-gap-home-$globalIndex" else "empty-home-slot-$globalIndex")
                        .background(Glass.copy(alpha = if (gap) .16f else .08f), RoundedCornerShape(18.dp))
                        .border(if (gap) 2.dp else 1.dp, Color.White.copy(alpha = if (gap) .55f else .3f), RoundedCornerShape(18.dp)))
            }
        }

        val ids = (if (page == -1) savedLeadingSlots + previewLeadingSlots
            else savedSlots.slicePage(pageRange) + previewSlots.slicePage(pageRange)).filterNotNull().distinct()
        ids.forEach { id ->
            val savedIndex = savedIndexOf(id)
            val previewIndex = previewIndexOf(id)
            val renderIndex = previewIndex?.takeIf { it in pageRange } ?: savedIndex?.takeIf { it in pageRange } ?: return@forEach
            val app = appsById[id] ?: return@forEach
            if (!inBand((renderIndex - pageStart) / GRID_COLUMNS)) return@forEach
            key(id) {
                val localIndex = renderIndex - pageStart
                val row = localIndex / GRID_COLUMNS
                // Slide only while rearranging; a new screen size (folding) must place icons immediately.
                val animatedOffset by animateIntOffsetAsState(
                    with(density) { IntOffset(cellX(localIndex % GRID_COLUMNS, row).toPx().roundToInt(), rowTop(row).dp.toPx().roundToInt()) },
                    animationSpec = if (drag.active || edit.active || layoutSettling) FolioMotion.spring(FolioMotion.Snap, IntOffset(1, 1))
                        else androidx.compose.animation.core.snap(),
                    label = "home insertion $id", // english-only
                )
                val visible = drawnOnPage(previewIndex, pageRange) && renderIndex != hiddenIndex
                val opacity by animateFloatAsState(
                    if (dimDragged && id == draggedId) .28f else 1f,
                    label = "home insertion visibility $id", // english-only
                )
                val plateOn = drag.mergePreview == id
                // Only labels that are shown over Folio's own photo follow it; the rest keep Home's ink without the work.
                val labelInk = if (visible && labelRegions != null) rememberLabelInk(labelRegionAt(localIndex % GRID_COLUMNS, row)) else null
                val plateGrowth by animateFloatAsState(if (plateOn) 1f else 0f,
                    FolioMotion.spring(if (plateOn) FolioMotion.Quick else FolioMotion.Firm), label = "folderPlate $id")
                Box(Modifier.offset { animatedOffset }.width(cellWidth).height(rowHeight.dp)
                    .graphicsLayer {
                        alpha = opacity * drag.landing.cellAlpha(id)
                        iconEffect?.let { applyIconEffect(it.effect, it.position(), localIndex % GRID_COLUMNS, GRID_COLUMNS, size.width, size.height) }
                    }.moveActions(id, page, onMove).testTag("home-app-$id"), contentAlignment = Alignment.TopCenter) {
                    if (visible) CompositionLocalProvider(LocalLabelInk provides labelInk) { AppTile(app, iconSize, labels,
                        onClick = { if (!edit.active) onLaunch(app, it) }, onLongClick = { onActions(app) },
                        onRemove = if (edit.active && savedIndex != null) {{ edit.onRemove(DropTarget.Home(savedIndex)) }} else null,
                        removeRoom = iconRoom,
                        plate = if (plateOn || plateGrowth > .001f) ({ plateGrowth }) else null) }
                }
            }
        }
        folders.forEach { folder ->
            val savedIndex = savedIndexOf(folder.id)
            val previewIndex = previewIndexOf(folder.id)
            val renderIndex = previewIndex?.takeIf { it in pageRange } ?: savedIndex?.takeIf { it in pageRange } ?: return@forEach
            if (!inBand((renderIndex - pageStart) / GRID_COLUMNS)) return@forEach
            key(folder.id) {
                val localIndex = renderIndex - pageStart
                val row = localIndex / GRID_COLUMNS
                val place = with(density) { IntOffset(cellX(localIndex % GRID_COLUMNS, row).toPx().roundToInt(), rowTop(row).dp.toPx().roundToInt()) }
                // With the motion pass, a folder pushed along by a drag slides with the apps around it, on the same stiff spring;
                // without it, it jumps as it always did. Only while rearranging: a new screen size (folding) places it at once.
                val slides = FolioMotion.v2 && (drag.active || edit.active || layoutSettling)
                val placed by animateIntOffsetAsState(place,
                    animationSpec = if (slides) FolioMotion.spring<IntOffset>(FolioMotion.Snap) else androidx.compose.animation.core.snap(),
                    label = "folderSlide ${folder.id}")
                // As for apps: a folder the edit sends to another page (a resize or a drop pushing it along) is not drawn on this one.
                val drawn = drawnOnPage(previewIndex, pageRange)
                val labelInk = if (drawn && labelRegions != null) rememberLabelInk(labelRegionAt(localIndex % GRID_COLUMNS, row)) else null
                if (drawn) CompositionLocalProvider(LocalLabelInk provides labelInk) { FolderTile(folder, appsById, iconSize, labels, drag, page,
                    Modifier.offset { placed }.width(cellWidth).height(rowHeight.dp).iconEffect(iconEffect, localIndex % GRID_COLUMNS)
                        .moveActions(folder.id, page, onMove).testTag("home-folder-${folder.id}"),
                    onLaunchApp = { onLaunch(it, null) },
                    onRemove = if (edit.active && savedIndex != null) {{ edit.onRemove(DropTarget.Home(savedIndex)) }} else null,
                    removeRoom = iconRoom,
                    onClick = { onFolder(folder.id) }) }
            }
        }
        pageWidgets.forEach { placement ->
            if (!inBand(displayRow(placement.row))) return@forEach
            key("widget-${placement.slot}") {
                val row = displayRow(placement.row)
                // A freely placed widget drifts part of a cell from the cells it keeps; the two-column and half-folded
                // layouts move rows around, so there it stays on its cells. The resize preview draws from the same frame.
                val free = !geometry.splitColumns && hinge == null
                val frame = widgetFrame(cells, placement, row, free, ::rowTop)
                val width = frame.width.dp
                val x = frame.x.dp
                val y = frame.y
                val height = frame.height
                if (placement == pending) {
                    // TalkBack names the widget by what its app calls it, not by the class behind it.
                    val name = remember(widgets.pendingProvider) { widgets.pendingLabel() } ?: stringResource(R.string.widget)
                    val waiting = stringResource(R.string.widget_waiting_for_setup, name)
                    Surface(Modifier.offset(x = x, y = y.dp).width(width).height(height.dp)
                        .testTag("widget-pending-${placement.slot}").semantics(mergeDescendants = true) { contentDescription = waiting },
                        color = Glass.copy(alpha = .72f),
                        shape = RoundedCornerShape(FolioRadius.PANEL.dp), border = androidx.compose.foundation.BorderStroke(2.dp, Color.White)) {
                        Column(Modifier.padding(FolioSpace.COMFY.dp), verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            SnapLoader(size = 28.dp)
                            Spacer(Modifier.height(8.dp)); Text(stringResource(R.string.finish_widget_setup), color = Ink)
                        }
                    }
                } else MovableWidget(placement.id, placement.slot, widgets, drag, target,
                    Modifier.offset(x = x, y = y.dp).width(width).height(height.dp), page = page,
                    removeRoom = widgetRemoveRoom(frame, cells.x(placement.column, row), rowTop(row), geometry.rowGap)) { onWidget(placement.slot) }
            }
        }
    }
    }
}

/** One way to move a Home item without dragging: what TalkBack offers, what it says after, and the cell offset. */
internal data class HomeMove(@androidx.annotation.StringRes val label: Int, @androidx.annotation.StringRes val moved: Int, val offset: Int)

/** Left, right, up, down, and the same cell on the next or previous page. */
internal fun homeMoveOffsets(page: Int): List<HomeMove> = buildList {
    add(HomeMove(R.string.move_left, R.string.moved_left, -1)); add(HomeMove(R.string.move_right, R.string.moved_right, 1))
    add(HomeMove(R.string.move_up, R.string.moved_up, -GRID_COLUMNS)); add(HomeMove(R.string.move_down, R.string.moved_down, GRID_COLUMNS))
    // The unfolded-only page has no neighbors to move to.
    if (page >= 0) {
        add(HomeMove(R.string.move_to_next_page, R.string.moved_to_next_page, HOME_CELLS))
        if (page > 0) add(HomeMove(R.string.move_to_previous_page, R.string.moved_to_previous_page, -HOME_CELLS))
    }
}

/**
 * Lets TalkBack and keyboard users rearrange Home: custom accessibility actions, and Alt+arrow keys (Alt+Page Up/Down
 * for pages) on the focused icon. Folio says where the item went.
 */
@Composable
private fun Modifier.moveActions(id: String, page: Int, onMove: (String, Int) -> Unit): Modifier {
    val view = androidx.compose.ui.platform.LocalView.current
    val context = androidx.compose.ui.platform.LocalContext.current
    fun perform(move: HomeMove) { onMove(id, move.offset); view.announceForAccessibility(context.getString(move.moved)) }
    val offsets = homeMoveOffsets(page)
    val labels = offsets.map { stringResource(it.label) }
    return semantics {
        customActions = offsets.mapIndexed { i, move -> androidx.compose.ui.semantics.CustomAccessibilityAction(labels[i]) { perform(move); true } }
    }.onPreviewKeyEvent { event ->
        if (event.type != androidx.compose.ui.input.key.KeyEventType.KeyDown || !event.isAltPressed) return@onPreviewKeyEvent false
        val action = when (event.key) {
            androidx.compose.ui.input.key.Key.DirectionLeft -> offsets.firstOrNull { it.offset == -1 }
            androidx.compose.ui.input.key.Key.DirectionRight -> offsets.firstOrNull { it.offset == 1 }
            androidx.compose.ui.input.key.Key.DirectionUp -> offsets.firstOrNull { it.offset == -GRID_COLUMNS }
            androidx.compose.ui.input.key.Key.DirectionDown -> offsets.firstOrNull { it.offset == GRID_COLUMNS }
            androidx.compose.ui.input.key.Key.PageDown -> offsets.firstOrNull { it.offset == HOME_CELLS }
            androidx.compose.ui.input.key.Key.PageUp -> offsets.firstOrNull { it.offset == -HOME_CELLS }
            else -> null
        } ?: return@onPreviewKeyEvent false
        perform(action); true
    }
}

/**
 * Whether a Home cell shows its hint while an app is carried: the outlined gap where the app will go, or a faint outline on
 * an empty cell it could go to. Never on a cell under a widget, which takes no app.
 */
internal fun showsDropHint(dragging: Boolean, carryingApp: Boolean, gap: Boolean, previewId: String?, underWidget: Boolean) =
    dragging && carryingApp && !underWidget && (gap || previewId == null)

/**
 * The room (px) a Home page leaves under its last row. A page taller than its pane (a flip's cover) scrolls and keeps the full
 * [roomPx] at the end; a page that fits gets only the slack it has, so it never becomes scrollable by the room alone.
 * [viewportPx] is 0 before the pane's first measure.
 */
internal fun homePageBottomRoom(contentPx: Int, viewportPx: Int, roomPx: Int): Int =
    if (viewportPx <= 0 || contentPx > viewportPx) roomPx else minOf(roomPx, viewportPx - contentPx)
