@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.mccal.folio

import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Check
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.roundToIntRect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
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
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

internal val Ink: Color
    @Composable get() = LocalDuoPalette.current.ink
internal val Glass: Color
    @Composable get() = LocalDuoPalette.current.glass

@Composable
fun DuoTheme(dark: Boolean = false, accent: AccentChoice = DuoAppearanceRuntime.accent, content: @Composable () -> Unit) {
    val palette = if (dark) DarkDuoPalette else LightDuoPalette
    // Every Folio surface reads its accent from here, so Settings › Accent reaches Home, the sheets and the Market
    // in one place rather than each screen naming a color.
    // Each text's direction follows its own content (TextDirections.kt), set here once for every screen and sheet.
    val layoutDirection = androidx.compose.ui.platform.LocalLayoutDirection.current
    val typography = remember(layoutDirection) { Typography().followingContent(layoutDirection) }
    CompositionLocalProvider(LocalDuoPalette provides palette, LocalAccent provides FolioAccents.of(accent)) {
        MaterialTheme(typography = typography, colorScheme = if (dark) darkColorScheme(primary = Color(0xFF9BC5D7), onPrimary = Color(0xFF12303D),
            surface = Color(0xFF17272E), onSurface = palette.ink, secondary = Color(0xFFD1BE98),
            secondaryContainer = Color(0xFF314852), onSecondaryContainer = palette.ink)
        else lightColorScheme(primary = Color(0xFF30596D), onPrimary = Color.White,
            surface = Color(0xFFF4F7F8), onSurface = palette.ink, secondary = Color(0xFF84775F),
            secondaryContainer = Color(0xFFDCE8ED), onSecondaryContainer = palette.ink), content = content)
    }
}


/** The full-dock refusal tick, read inside the Dock's haptic host so the Dock switch governs it, not Home's. */
@Composable
private fun DockRefuseTick(blocked: Boolean) {
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(blocked) { if (blocked) haptic.perform(FolioHaptic.Refuse) }
}

@Composable
fun LauncherScreen(
    state: LauncherState, model: LauncherModel, widgets: WidgetController, homeRequests: Int,
    homeFromFront: Boolean = false,
    onLaunch: (AppEntry) -> Unit, onMakeDefault: () -> Unit, onAppInfo: (AppEntry) -> Unit,
    isDefaultHome: Boolean, deviceStatus: DeviceStatus, onStatusMode: (Boolean) -> Unit, onWallpaperPreview: () -> Unit,
    onDiscover: () -> Unit = {}, searchRequests: Int = 0, settingsRequests: Int = 0,
    onLaunchFrom: (AppEntry, android.graphics.Rect?) -> Unit = { app, _ -> onLaunch(app) },
    onGoogleSearch: (android.graphics.Rect?) -> Boolean = { false },
    appearance: AppearanceState = AppearanceState(),
    onAppearanceMode: (AppearanceMode) -> Unit = {},
    onAppearanceAccent: (AccentChoice) -> Unit = {},
    onAppearanceManual: (String, Double, Double) -> Unit = { _, _, _ -> },
    onAppearanceDeviceLocation: () -> Unit = {},
    onAppearanceClear: () -> Unit = {},
    showFirstRun: Boolean = false,
    onFinishFirstRun: () -> Unit = {},
    onShadeSetup: () -> Unit = {},
    onShowWelcome: () -> Unit = {},
    onShowWhatsNew: () -> Unit = {},
) {
    if (simpleHomeShown(state, model, homeRequests, onLaunch)) return // Simple Mode draws its own Home (SimpleHome.kt)
    val cancelLabel = stringResource(R.string.cancel)
    val swappedApps = LocalSwappedApps.current
    var sheet by rememberSaveable { mutableStateOf("") }
    // Customize (icon looks over Home), opened from the Edit menu.
    var customizeHome by rememberSaveable { mutableStateOf(false) }
    var liquidGlassSheet by rememberSaveable { mutableStateOf(false) }
    var dockSlot by rememberSaveable { mutableIntStateOf(0) }
    var widgetSession by remember { mutableStateOf<WidgetPickerSession?>(null) }
    var widgetPlacementMessage by remember { mutableStateOf<String?>(null) }
    val picker = rememberWidgetRequest()
    val resize = rememberWidgetResize()
    // What the last edit did, named on the Undo pill ("Widget resized", "Folder created") while that edit is the one Undo takes back.
    var undoNote by remember { mutableStateOf<UndoNote?>(null) }
    // The Performance log times Home's swipe and a widget's resize on their own, so a slow one shows up by name.
    LaunchedEffect(resize.active) {
        if (!resize.active) return@LaunchedEffect
        PerfLog.begin(PerfScenario.WIDGET_RESIZE)
        try { kotlinx.coroutines.awaitCancellation() } finally { PerfLog.end(PerfScenario.WIDGET_RESIZE) }
    }
    // The Big Clock being edited right on Home (Customize on its menu): Looks, color, Fine tune, Done.
    var clockEditSlot by remember { mutableStateOf<Int?>(null) }
    var placeSlot by remember { mutableStateOf<Int?>(null) }
    // Held back for the beta until 0.6.9 (FeatureGate): the new ways to shape a folder, and the Big Clock's own menu rows.
    val homeView = androidx.compose.ui.platform.LocalView.current
    val folderEditing = rememberGateOpen(FeatureGate.FOLDER_EDITING)
    val wallpaperFraming = rememberGateOpen(FeatureGate.WALLPAPER_PREVIEW)
    val newFolderTitle = stringResource(R.string.new_folder_name) // in the phone's language, not always English
    val clockCustomize = rememberGateOpen(FeatureGate.CLOCK_CUSTOMIZE)
    val overlays = rememberHomeOverlays()
    var customizationPage by rememberSaveable { mutableStateOf(CustomizationPage.OVERVIEW) }
    // The Market was opened from its page in Settings, so Back at the Market's top goes back to that page (see marketBackTarget).
    var marketFromSettings by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(sheet) {
        if (sheet != "widgets") { picker.stackSlot = null; picker.toToday = false }
    }
    var savedPage by rememberSaveable { mutableIntStateOf(0) }
    var lastHomePage by rememberSaveable { mutableIntStateOf(0) }
    // Each screen's own resting Home page, and the App Library's place: a fold or an unfold goes back to what that screen had.
    var homeMemory by rememberSaveable(stateSaver = HomePageMemory.Saver) { mutableStateOf(HomePageMemory()) }
    val libraryPlace = remember { LibraryPlace() }
    var revealFolderPage by remember { mutableStateOf<Int?>(null) }
    var libraryQuery by rememberSaveable { mutableStateOf("") }
    var pinQuery by rememberSaveable { mutableStateOf("") }
    val launcherActivity = androidx.activity.compose.LocalActivity.current as MainActivity
    // Delete App: Android's own confirmation, then a notice that says what happened. A delete can't be undone, so no Undo;
    // Folio's Home and folders let go of the app when Android says the package is gone, as for any uninstall.
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    var deletingPackage by rememberSaveable { mutableStateOf<String?>(null) }
    val uninstall = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { result ->
        val label = deleting ?: return@rememberLauncherForActivityResult
        val pkg = deletingPackage
        deleting = null; deletingPackage = null
        when (deleteOutcome(result.resultCode, installResultOf(result.data), pkg == null || isInstalled(launcherActivity, pkg))) {
            DeleteOutcome.DELETED -> IslandEvents.notice(launcherActivity, launcherActivity.getString(R.string.app_deleted, label))
            DeleteOutcome.CANCELED -> Unit
            DeleteOutcome.FAILED -> IslandEvents.notice(launcherActivity, launcherActivity.getString(R.string.app_not_deleted, label))
        }
    }
    val deleteApp: (AppEntry) -> Unit = { app ->
        deleting = app.label
        deletingPackage = app.packageName
        runCatching { uninstall.launch(uninstallIntent(app.packageName)) }.onFailure {
            deleting = null; deletingPackage = null
            IslandEvents.notice(launcherActivity, launcherActivity.getString(R.string.app_not_deleted, app.label))
        }
    }
    // The setting says Android's wallpaper but the window was built without it: rebuild it once to match.
    LaunchedEffect(state.systemWallpaper) {
        if (state.systemWallpaper && !launcherActivity.showsWallpaper && !WallpaperWindowRepair.tried) {
            WallpaperWindowRepair.tried = true
            launcherActivity.applyWallpaperWindow(true)
        }
    }
    val launcherRootView = LocalView.current.rootView
    val marketSession = remember(model) { MarketSession(launcherActivity, ModelLauncher(model, launcherActivity)) }
    // Package recovery, as Home starts. First, an install the last process died in the middle of is put back. Then
    // Package Safe Mode: a package that was applied just before Folio crashed twice is turned off, so a bad one cannot
    // keep Home from opening. It counts only when the last run really crashed, never for a fold or an unfold. Last, a
    // package whose source has pulled the version on the phone is turned off, its settings kept.
    val recoveryContext = LocalContext.current
    LaunchedEffect(marketSession) {
        var pulled = emptyList<com.mccal.folio.market.InstalledPackage>()
        var batchPutBack: String? = null
        val interrupted = withContext(Dispatchers.IO) {
            marketSession.recoverInterrupted().also {
                batchPutBack = marketSession.recoverInterruptedBatch()
                if (SafeMode.takeCrashedLastRun()) marketSession.noteCrash()
                pulled = marketSession.turnOffPulled()
            }
        }
        // A batch that was cut short is said once, as a batch; the one package it was applying is part of it.
        batchPutBack?.let { IslandEvents.notice(recoveryContext, it) }
            ?: interrupted?.let { IslandEvents.notice(recoveryContext, recoveryContext.getString(R.string.market_install_put_back, it.name)) }
        pulled.forEach { IslandEvents.notice(recoveryContext, recoveryContext.getString(R.string.text_1_s_was_pulled_so_it_s_off, it.name)) }
    }
    // Keyd's source, offered once to anyone with the Market open. Apart from recovery above so Home never waits on the network.
    LaunchedEffect(marketSession) {
        if (MarketAccess.isOpen(recoveryContext)) withContext(Dispatchers.IO) { MarketAccess.offerDefaultSources(marketSession.sources, marketSession.prefs) }
    }
    DisposableEffect(sheet == "widgets") {
        val active = sheet == "widgets"
        if (active) LiveDiscover.setExternalResultPending(launcherActivity, "main", "widget-picker", true)
        onDispose { if (active) LiveDiscover.setExternalResultPending(launcherActivity, "main", "widget-picker", false) }
    }
    val appsById = remember(state.apps) { state.apps.associateBy { it.id } }
    val drag = remember { HomeDragState() }
    val folderOwnsInput = overlays.folder != null || drag.source?.folderId != null
    DisposableEffect(folderOwnsInput) {
        if (folderOwnsInput) LiveDiscover.setExternalResultPending(launcherActivity, "main", "folder-panel", true)
        onDispose { if (folderOwnsInput) LiveDiscover.setExternalResultPending(launcherActivity, "main", "folder-panel", false) }
    }
    val haptic = LocalHapticFeedback.current
    // The Dock's own haptics (its switch, not Home's): the master choice, or nothing when the Dock is switched off.
    val dockHaptic = hapticsFor(LocalSurfaceHaptics.current ?: haptic, HapticSurface.DOCK, state.hapticOff)
    // The saved Liquid Glass (never the drawn one, which Battery Saver forces off): what the editors start from and write back.
    val savedGlass = model.state.collectAsStateWithLifecycle().value.liquidGlass
    val homeEdit = remember { HomeEditMode() }
    homeEdit.onRemove = { target -> if (target is DropTarget.Widget) widgets.remove(target.index) else model.removePlacement(target) }
    // While a Focus limits Home's pages, editing is locked; trying explains why instead. Pages the person hid are not a lock:
    // editing shows them again (FocusPages.revealHidden) so every cell being edited is a real one.
    val focusLock = LocalFocusLock.current
    var lockNotice by remember { mutableIntStateOf(0) }
    LaunchedEffect(focusLock) { if (focusLock != null) homeEdit.stop() }
    // The Page overview: every Home page as a small picture, to add, hide, show and move them. Asked for from the page dots (a second
    // long press, once Home is jiggling), the page counter, or the Home menu.
    var pageOverview by rememberSaveable { mutableStateOf(false) }
    // The real page Home was on when the overview opened, kept on the same page as it moves; Done goes back to it.
    var overviewReal by remember { mutableIntStateOf(0) }
    // Long-press on empty Home starts jiggle mode (iPhone); a second long-press opens the Home options.
    // Counts each time the Edit menu is asked to open, so a request while it is still closing opens it again.
    var editMenuOpens by remember { mutableIntStateOf(0) }
    // The same for an app's panel.
    var panelOpens by remember { mutableIntStateOf(0) }
    val onEmptyLongPress: (Int) -> Unit = { index ->
        if (focusLock?.mode != null) { haptic.perform(FolioHaptic.Refuse); lockNotice++ }
        else if (homeEdit.active) { overlays.emptyCell = index; editMenuOpens++ }
        else { homeEdit.lastEmptyIndex = index; haptic.perform(FolioHaptic.PickedUp); homeEdit.start() }
    }
    val homePages = state.homePages
    val pendingNewPage = widgets.pendingPlacement?.page == homePages
    val visibleHomePages = homePages + if (drag.active || widgetSession != null || pendingNewPage) 1 else 0
    val screenConfig = androidx.compose.ui.platform.LocalConfiguration.current
    var expandedWorkspace by remember(screenConfig) { mutableStateOf(screenConfig.fitsRegularHomeLayout()) }
    /** Where the jiggle bar's Edit button is, so its menu opens right under it. */
    var editPillBounds by remember { mutableStateOf<androidx.compose.ui.unit.IntRect?>(null) }
    // Where the edit bar's box starts in the window: the strip above it is all the unfolded bar can be lifted into.
    var barBoxTopPx by remember { mutableFloatStateOf(-1f) }
    // The page left of Home is Folio's Today View, Google Discover when chosen and available, or nothing at all.
    // When the Google app refuses to serve Discover (see DiscoverAvailability) the choice shows Today View instead of an error page.
    val discoverContext = androidx.compose.ui.platform.LocalContext.current
    remember { DiscoverAvailability.load(discoverContext) }
    val discoverRefused by DiscoverAvailability.refused.collectAsStateWithLifecycle()
    LaunchedEffect(state.leftPage) { if (state.leftPage == "DISCOVER") DiscoverAvailability.refresh(discoverContext) }
    val todayMode = state.leftPage == "TODAY" || (state.leftPage == "DISCOVER" && discoverRefused)
    val discoverMode = state.leftPage == "DISCOVER" && !discoverRefused
    // Only Discover hosted beside Home reads the recorded Home layer.
    val hostedDiscover = discoverMode && DiscoverBounds.available
    val currentTodayMode by rememberUpdatedState(todayMode)
    val firstHome = if (todayMode || (discoverMode && DiscoverBounds.available)) 1 else 0
    DisposableEffect(discoverMode) {
        // Only Discover mode starts Google's hidden feed window (any other choice closes one that's running).
        if (!discoverMode) LiveDiscover.setExternalResultPending(launcherActivity, "main", "today-view", true)
        onDispose { if (!discoverMode) LiveDiscover.setExternalResultPending(launcherActivity, "main", "today-view", false) }
    }
    val pageCount = visibleHomePages + 1
    // A window too short for a page's widget rows and its app rows together draws them as two pager pages (HomeGeometry.widgetPage).
    val homeBands = remember { mutableStateOf(HomeBands()) }
    val nativePager = rememberPagerState(initialPage = savedPage.coerceIn(-firstHome, pageCount - 1) + firstHome,
        pageCount = { homeBands.value.homeSlots(visibleHomePages) + 1 + firstHome })
    // Icons hold still for an animated scroll across several pages, which every scroll below runs through the pager for.
    val iconEffectHold = rememberIconEffectHold(nativePager)
    val pager = remember(nativePager, firstHome, iconEffectHold) { LauncherPager(nativePager, firstHome, iconEffectHold, homeBands) }
    // Opens the overview, unless a Focus is limiting the pages (turn it off first, like every other edit).
    val openPageOverview: () -> Unit = {
        if (focusLock?.mode != null) { haptic.perform(FolioHaptic.Refuse); lockNotice++ }
        else {
            val shown = focusLock?.shown ?: List(homePages) { it }
            overviewReal = shown.getOrNull(pager.currentPage.coerceIn(0, maxOf(0, shown.size - 1))) ?: 0
            // The overview is set first so ending editing for it keeps the empty pages: it is where pages are added and moved.
            pageOverview = true; overlays.emptyCell = null; homeEdit.stop()
        }
    }
    // Editing shows the pages the person hid and ending it hides them again, so the pages Home draws change with it: the page Home was
    // on, and the ones remembered, follow it, and the pager lands on it once it has its new count.
    var revealJump by remember { mutableStateOf<Int?>(null) }
    val pruneScope = rememberCoroutineScope()
    val pruneReduceMotion = LocalReduceMotion.current
    // Ending editing drops the Home pages left with nothing on them, like iOS; never in the middle of a drag, a widget placement or a resize.
    fun mayDropPages() = !homeEdit.active && !pageOverview && !drag.active && widgetSession == null && !resize.active &&
        widgets.pendingPlacement == null
    homeEdit.around = { change ->
        val before = FocusPages.shown(model.state.value)
        val onPage = pager.currentPage
        val ending = homeEdit.active
        change()
        // Resting on a page that is about to go, Home first moves to the nearest page that stays (the empty one is dropped after).
        val onReal = before.getOrNull(onPage)
        val leaving = ending && mayDropPages() && onReal != null && HomePages.isEmptyPage(model.state.value.layout, onReal) &&
            HomePages.pruneEmptyPages(model.state.value.layout, PageSide(emptyMap(), emptySet(), emptyList()))?.kept?.contains(onReal) == false
        val pruned = if (ending && !leaving && mayDropPages()) model.dropEmptyPages() else null
        val after = FocusPages.shown(model.state.value)
        if (before != after || pruned != null) {
            fun follow(index: Int) = if (index < 0) index
                else if (pruned != null) HomePages.followPrunedIndex(index, before, pruned, after)
                else HomePages.followShownIndex(index, before, null, after)
            savedPage = follow(savedPage); lastHomePage = follow(lastHomePage)
            homeMemory = HomePageMemory(follow(homeMemory.cover), follow(homeMemory.inner))
            // Past the last Home page is the Library, which stays the Library however many pages show before it.
            val target = if (onPage >= before.size) after.size else follow(onPage)
            // Pages were dropped: the pager takes its new place in the same frame as the new page count, so nothing jumps.
            if (pruned != null) { revealJump = null; pager.requestScrollToPage(target) } else revealJump = target
        }
        if (leaving && onReal != null) pruneScope.launch {
            // Let the pager first land where hiding pages again put it.
            snapshotFlow { revealJump }.first { it == null }
            val prune = HomePages.pruneEmptyPages(model.state.value.layout, PageSide(emptyMap(), emptySet(), emptyList())) ?: return@launch
            val shown = FocusPages.shown(model.state.value)
            val stay = prune.kept[prune.follow(onReal)]
            val index = shown.indexOf(stay).takeIf { it >= 0 } ?: shown.indices.minByOrNull { kotlin.math.abs(shown[it] - stay) } ?: 0
            if (pruneReduceMotion) pager.scrollToPage(index) else pager.animateScrollToPage(index)
            // Editing may have started again, or something else begun, while Home moved: then the pages stay for now.
            if (!mayDropPages()) return@launch
            val ahead = FocusPages.shown(model.state.value)
            val resting = pager.currentPage
            val done = model.dropEmptyPages() ?: return@launch
            val now = FocusPages.shown(model.state.value)
            fun follow(i: Int) = if (i < 0) i else HomePages.followPrunedIndex(i, ahead, done, now)
            savedPage = follow(savedPage); lastHomePage = follow(lastHomePage)
            homeMemory = HomePageMemory(follow(homeMemory.cover), follow(homeMemory.inner))
            pager.requestScrollToPage(if (resting >= ahead.size) now.size else follow(resting))
        }
    }
    LaunchedEffect(revealJump) { revealJump?.let { pager.scrollToPage(it); revealJump = null } }
    DisposableEffect(Unit) { onDispose { FocusPages.revealHidden = false } }
    // firstHome can change after launch (the Google app's answer about Discover, or the Left of Home choice): keep the same logical page.
    val previousFirstHome = remember { intArrayOf(firstHome) }
    LaunchedEffect(firstHome) {
        val before = previousFirstHome[0]
        previousFirstHome[0] = firstHome
        if (before != firstHome) nativePager.scrollToPage(nativePageAfterFirstHomeChange(nativePager.currentPage, before, firstHome, nativePager.pageCount))
    }
    LaunchedEffect(pager) {
        var swiping = false
        try { snapshotFlow { pager.state.isScrollInProgress }.collect { now ->
            if (now && !swiping) { PerfLog.begin(PerfScenario.HOME_SWIPE); swiping = true }
            else if (!now && swiping) { PerfLog.end(PerfScenario.HOME_SWIPE); swiping = false }
        } } finally { if (swiping) PerfLog.end(PerfScenario.HOME_SWIPE) }
    }
    // Moving an icon, for the Performance log: from the first move of a carried app until its landing has finished, so the
    // carry, the others making room, a folder plate and the landing all count. The same window with the motion pass off,
    // so old and new compare like for like.
    LaunchedEffect(drag) {
        var moving = false
        try { snapshotFlow { (drag.active && drag.moved && drag.source?.appId != null) || drag.landing.flyingId != null }.collect { now ->
            if (now && !moving) { PerfLog.begin(PerfScenario.ICON_MOVE); moving = true }
            else if (!now && moving) { PerfLog.end(PerfScenario.ICON_MOVE); moving = false }
        } } finally { if (moving) PerfLog.end(PerfScenario.ICON_MOVE) }
    }
    fun leaveTemporaryWidgetPage() {
        val persistedPages = model.state.value.homePages
        if (pager.currentPage >= persistedPages)
            pager.requestScrollToPage((persistedPages - 1).coerceAtLeast(0))
    }
    var priorPendingPlacement by remember { mutableStateOf<WidgetPlacement?>(null) }
    LaunchedEffect(widgets.pendingPlacement, state.layout) {
        val pending = widgets.pendingPlacement
        if (pending != null) priorPendingPlacement = pending
        else priorPendingPlacement?.let { prior ->
            if (model.placement(prior.slot) == null && prior.page >= homePages) leaveTemporaryWidgetPage()
            priorPendingPlacement = null
        }
    }
    val pageGestures = remember(nativePager) { PageGestureLimits(nativePager) }
    SideEffect { pageGestures.editing = drag.active || widgetSession != null || resize.active; LiveDiscover.allowNativeOpen = pager.currentPage == 0 && !drag.active && widgetSession == null && !resize.active }
    val pageFling = androidx.compose.foundation.pager.PagerDefaults.flingBehavior(nativePager, pagerSnapDistance = pageGestures,
        snapAnimationSpec = MotionSpeed.spring(1f, androidx.compose.animation.core.Spring.StiffnessMediumLow * 1.2f))
    // Page Effects, resolved once here so nothing about the feature is consulted where it doesn't apply (REL-4a):
    // NONE adds no layer, no pager read and no per-frame work at all. Gated until 0.6.8, off with Reduce Motion
    // (DYN-11, A11Y-14), and off while an icon or widget is being moved, because a drop lands by coordinates and a
    // layer transform would move the coordinates under the finger.
    val pageEffectsOpen = rememberGateOpen(FeatureGate.PAGE_EFFECTS)
    val chosenEffect = remember(state) { state.pageEffectSpec() }
    val pageEffect = if (pageEffectsOpen && !LocalReduceMotion.current && !drag.active && !resize.active && widgetSession == null)
        chosenEffect else PageEffect.NONE.spec
    // Icons stay still in edit mode, where they jiggle and are picked up: only the page turns. They also hold still
    // for a programmatic scroll across several pages (IconEffectHold).
    // What the pages draw: none at once, but an effect arriving or changing waits for the pager to stop.
    val drawnPageEffect = rememberDrawnPageEffect(pageEffect, iconEffectHold)
    // The icons of the effect the pages draw, so an effect with none replacing one with icons mid-swipe leaves them moving
    // until the pager stops, as the page does; edit mode and Reduce Motion still take them away at once.
    val homeIconEffect = drawnPageEffect?.icons?.takeIf { !homeEdit.active }
    var nativeMotion by remember { mutableStateOf(false) }
    DisposableEffect(nativePager) {
        val callback: (Float) -> Unit = { progress ->
            val scrolling = nativePager.isScrollInProgress
            if (DuoMotionTrace.enabled) DuoMotionTrace.event("native_callback_received",
                "progress=$progress scrolling=$scrolling nativeMotion=$nativeMotion current=${nativePager.currentPage} offset=${nativePager.currentPageOffsetFraction}")
            if (!scrolling || nativeMotion) {
                val priorNativeMotion = nativeMotion
                nativeMotion = progress > 0f && progress < 1f
                val position = 1f - progress
                val page = position.roundToInt()
                if (DuoMotionTrace.enabled) DuoMotionTrace.event("native_callback_accepted",
                    "progress=$progress nativeMotion=$priorNativeMotion->$nativeMotion requestPage=$page requestOffset=${position - page}")
                nativePager.requestScrollToPage(page, position - page)
            } else if (DuoMotionTrace.enabled) DuoMotionTrace.event("native_callback_rejected",
                "progress=$progress reason=compose_scrolling nativeMotion=$nativeMotion")
        }
        LiveDiscover.onNativeProgress = callback
        onDispose { if (LiveDiscover.onNativeProgress === callback) LiveDiscover.onNativeProgress = null }
    }
    LaunchedEffect(nativePager) {
        snapshotFlow { Triple((1f - nativePager.currentPage - nativePager.currentPageOffsetFraction).coerceIn(0f, 1f), nativePager.isScrollInProgress, nativeMotion) to (nativePager.targetPage < firstHome) }
            .collect { (motion, towardFeed) ->
                val (progress, scrolling, native) = motion
                if (firstHome > 0 && !currentTodayMode) {
                    if (DuoMotionTrace.enabled) DuoMotionTrace.event("pager_observer",
                        "progress=$progress scrolling=$scrolling nativeMotion=$native towardFeed=$towardFeed")
                    if (scrolling) {
                        if (nativeMotion && DuoMotionTrace.enabled) DuoMotionTrace.event("native_owner_cleared",
                            "reason=compose_scrolling progress=$progress")
                        nativeMotion = false
                        LiveDiscover.page(progress, true, towardFeed)
                    } else if (!native) LiveDiscover.page(progress, false)
                }
            }
    }
    val scope = rememberCoroutineScope()
    DisposableEffect(pager) {
        val callback = { scope.launch { pager.animateScrollToPage(0) }; Unit }
        LiveDiscover.onHomeRequest = callback
        onDispose { if (LiveDiscover.onHomeRequest === callback) LiveDiscover.onHomeRequest = null }
    }
    var previousHomePages by remember { mutableIntStateOf(homePages) }
    var previousEditRevision by remember { mutableIntStateOf(state.editRevision) }
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    // Folding or unfolding is a change of screen. A split screen only shrinks the window, so it never counts as one.
    val inSplitScreen = launcherActivity.isInMultiWindowMode
    val windowScreen = screenFor(screenConfig.fitsRegularHomeLayout())
    val screenHolder = remember { arrayOf(windowScreen) }
    if (!inSplitScreen) screenHolder[0] = windowScreen
    val homeScreen = screenHolder[0]
    val recordScreen by rememberUpdatedState(homeScreen)
    val recordSplit by rememberUpdatedState(inSplitScreen)
    LaunchedEffect(pager, homePages) {
        snapshotFlow { pager.settledPage to drag.active }.distinctUntilChanged().collect { (page, moving) ->
            if (!moving) {
                savedPage = page
                if (page in 0 until homePages) {
                    lastHomePage = page
                    if (!recordSplit) homeMemory = homeMemory.with(recordScreen, page)
                }
            }
        }
    }
    // Back on a screen used before, Home shows the page that screen was on, not the page the other one was on. A screen not
    // used yet keeps the page it is on, the App Library stays open, and nothing moves under an icon or widget being carried.
    val screenBefore = remember { arrayOf(homeScreen) }
    LaunchedEffect(homeScreen) {
        val before = screenBefore[0]
        screenBefore[0] = homeScreen
        if (before == homeScreen || drag.active || widgetSession != null || resize.active) return@LaunchedEffect
        pageAfterScreenChange(pager.settledPage, homePages, homeMemory.page(homeScreen))?.let { pager.scrollToPage(it) }
    }
    // A bug report says where Home is (screen, page, hidden pages, what each screen rested on, Focus). Read only when a report is made.
    val homeStatusNow = rememberUpdatedState<() -> HomeStateInfo?> {
        val real = model.state.value
        HomeStateInfo(homeScreen, pager.currentPage, FocusPages.shown(real).size, real.layout.pageCount, real.hiddenPages,
            homeMemory.cover.takeIf { it >= 0 }, homeMemory.inner.takeIf { it >= 0 },
            focusOn = real.activeFocus != null, focusLimitsPages = FocusPages.lockingFocus(real) != null, profile = real.profile().name.lowercase())
    }
    DisposableEffect(Unit) { Diagnostics.homeStatus = { homeStatusNow.value() }; onDispose { Diagnostics.homeStatus = null } }
    LaunchedEffect(homePages, state.editRevision) {
        if (homePages != previousHomePages && !drag.active) {
            // Pin edits in the library keep the library selected; a completed drop stays on home.
            if (state.editRevision == previousEditRevision) {
                if (pager.currentPage == previousHomePages) pager.scrollToPage(homePages)
                else if (pager.currentPage >= pageCount) pager.scrollToPage(homePages - 1)
            } else if (pager.currentPage >= homePages) pager.scrollToPage(homePages - 1)
        }
        previousHomePages = homePages
        previousEditRevision = state.editRevision
    }
    LaunchedEffect(pager.settledPage) { if (pager.settledPage != homePages) focus.clearFocus() }
    // Paging away from the App Library, or the Home button taking you back, leaves its search behind like iOS does.
    LaunchedEffect(pager.settledPage, visibleHomePages) {
        if (pager.settledPage != visibleHomePages) { libraryPlace.clear(); if (libraryQuery.isNotEmpty()) libraryQuery = "" }
    }
    LaunchedEffect(pager.settledPage, visibleHomePages) { if (pager.settledPage !in 0 until visibleHomePages) homeEdit.stop() }
    LaunchedEffect(state.verticalStatus) { onStatusMode(state.verticalStatus) }
    LaunchedEffect(homeRequests) { if (homeRequests > 0) {
        // An app can pause Home after the destination is visible but before its settle completes.
        // A Focus with its own Home page brings Home back there, like iOS Focus pages.
        val active = state.focusModes.firstOrNull { it.id == state.activeFocus }
        val focusPage = focusLock?.let { FocusPages.openPage(active, it.realPages, it.shown) } ?: FocusModes.homePage(active, homePages)
        // Something open on Home (a sheet, a menu, a folder, edit mode) is closed by this press and nothing more.
        val somethingOpen = sheet.isNotEmpty() || homeEdit.active || widgetSession != null || resize.active || picker.packageName != null || overlays.anyOpen || pageOverview
        val page = homePressPage(homeFromFront, somethingOpen, focusPage, pager.currentPage, homePages, lastHomePage)
        drag.clear(); widgetSession = null; resize.stop(); sheet = ""; picker.packageName = null; pageOverview = false
        picker.exactTarget = false; widgetPlacementMessage = null; overlays.closeAllAnimatingFolder(); homeEdit.stop()
        focus.clearFocus(); keyboard?.hide()
        pager.animateScrollToPage(page)
    } }
    // Given half of a split screen, show a Home page (one cover-sized page beside the app) rather than where Folio was left.
    val splitScreen = inSplitScreen
    LaunchedEffect(splitScreen) { splitViewHomePage(splitScreen, pager.currentPage, homePages, lastHomePage)?.let { pager.scrollToPage(it) } }
    // Turning on a Focus with a Home page goes straight there.
    LaunchedEffect(state.activeFocus) {
        val active = state.focusModes.firstOrNull { it.id == state.activeFocus }
        (focusLock?.let { FocusPages.openPage(active, it.realPages, it.shown) } ?: FocusModes.homePage(active, homePages))?.let { pager.animateScrollToPage(it) }
    }
    LaunchedEffect(settingsRequests) { if (launcherActivity.settingsRequestsSeen.take(settingsRequests)) {
        drag.clear(); widgetSession = null; resize.stop(); overlays.menu = null; homeEdit.stop()
        if (SoftwareUpdate.openRequested) { SoftwareUpdate.openRequested = false; customizationPage = CustomizationPage.SOFTWARE_UPDATE }
        val linked = SettingsLink.page?.also { customizationPage = it; SettingsLink.page = null }
        sheet = if (MarketLink.pending != null || MarketImport.pending != null) "market"
            else sheetForAppIcon(linked, customizationPage, MarketAccess.isOpen(launcherActivity))
    } }
    // An opened .foliopkg waits in MarketImport.pending until it's installed or cancelled (MarketScreen). Leaving the
    // Market is cancelling it, so it can't come back the next time Settings opens. Only a move away from the Market
    // counts: on a cold start the import itself is what opens Folio, and the first sheet value must not clear it.
    var sheetBefore by remember { mutableStateOf(sheet) }
    LaunchedEffect(sheet) {
        if (sheetBefore == "market" && sheet != "market") MarketImport.pending = null
        if (sheet != "market") marketFromSettings = false
        sheetBefore = sheet
    }
    // Saved layout damaged, or apps failed to load: say so instead of quietly showing an empty Home.
    var problemDismissed by rememberSaveable(state.error) { mutableStateOf(false) }
    state.error?.takeIf { !problemDismissed && sheet.isEmpty() }?.let {
        if (model.layoutDamaged) DamagedLayoutDialog(newerFolio = model.layoutFromNewerFolio,
            onRestore = { SettingsLink.page = CustomizationPage.BACKUP; customizationPage = CustomizationPage.BACKUP; sheet = "settings" },
            onNotNow = { problemDismissed = true }, onStartFresh = { model.resetDamagedLayout() })
        else AlertDialog(onDismissRequest = { problemDismissed = true },
            title = { Text(stringResource(R.string.apps_couldn_t_be_loaded)) },
            text = { Text(stringResource(R.string.apps_could_not_be_loaded)) },
            confirmButton = { TextButton(onClick = { problemDismissed = true; model.refresh() }) { Text(stringResource(R.string.try_again)) } },
            dismissButton = { TextButton(onClick = { problemDismissed = true }) { Text(stringResource(R.string.not_now)) } })
    }
    // Home keeps the message under its grid after Not Now. A tap on it tries again; a damaged layout is something
    // trying again can't mend, so there it brings back the choices above.
    val onProblem = { if (model.layoutDamaged) problemDismissed = false else model.refresh() }
    LaunchedEffect(searchRequests) { if (searchRequests > 0) { drag.clear(); widgetSession = null; resize.stop(); sheet = ""; picker.packageName = null; picker.exactTarget = false; overlays.menu = null
        if (!state.googleSearch || !onGoogleSearch(null)) pager.animateScrollToPage(homePages)
    } }
    val widgetPickerBack = {
        if (widgetSession != null) {
            leaveTemporaryWidgetPage(); widgetSession = null; widgetPlacementMessage = null
        } else {
            sheet = ""; picker.packageName = null; picker.exactTarget = false; widgetPlacementMessage = null
        }
    }
    BackHandler(enabled = sheet == "widgets") { widgetPickerBack() }
    // Off while Spotlight or a top panel is open, so Back always closes those first, whatever order the handlers registered in.
    // App Library, predictive back: the library eases back as you swipe and returns to Home when you let go.
    var libraryBack by remember { mutableFloatStateOf(0f) }
    val libraryBackActive = sheet.isEmpty() && !launcherActivity.spotlightVisible.value && launcherActivity.topPanel.value == null &&
        pager.currentPage == visibleHomePages && !resize.active && !drag.active && overlays.menu == null && !homeEdit.active
    PredictiveBack(enabled = libraryBackActive, onProgress = { libraryBack = it }, onCancel = { libraryBack = 0f },
        onBack = { focus.clearFocus(); scope.launch { pager.animateScrollToPage(0); libraryBack = 0f } })
    BackHandler(enabled = sheet.isEmpty() && !launcherActivity.spotlightVisible.value && launcherActivity.topPanel.value == null && !libraryBackActive) { if (resize.active) resize.stop() else if (drag.active) {
        val destination = if (drag.source?.target is DropTarget.Library) homePages else drag.originPage.coerceAtMost(homePages - 1)
        drag.clear(); scope.launch { pager.scrollToPage(destination) }
    } else if (overlays.menu != null) overlays.menu = null else if (homeEdit.active) homeEdit.stop()
        // Previewing (Folio isn't the Home app yet): Back on the first page leaves, like any other app.
        else if (!isDefaultHome && pager.currentPage == 0) launcherActivity.moveTaskToBack(true)
        else { focus.clearFocus(); scope.launch { pager.animateScrollToPage(0) } } }
    val openDiscover = { if (firstHome > 0) scope.launch { pager.animateScrollToPage(-1) } else if (discoverMode) onDiscover(); Unit }
    // The Discover widget opens the page when Discover is the page left of Home, and the full-screen Discover otherwise.
    val discoverOpener = remember { DiscoverOpener() }
    SideEffect { discoverOpener.open = { if (firstHome > 0 && discoverMode) { scope.launch { pager.animateScrollToPage(-1) }; Unit } else onDiscover() } }
    val openLibrary = { scope.launch { pager.animateScrollToPage(homePages) }; Unit }
    // The page controls under Home (and the Preview bar before Folio is the Home app), measured: the old guess
    // of 44dp, 88dp with the Preview bar, left the App Library's panel under the Preview bar sideways.
    // Declared here, above the pages, so Today View can stop its last widget above them too.
    var bottomControlsHeight by remember { mutableStateOf(0.dp) }
    // Where Google Discover's frame ends above the window's bottom: over the page controls and a bottom dock bar (set below,
    // where the dock is laid out), so the feed's text never runs under them. The pager's last bounds re-place the frame when it changes.
    var discoverBottomInset by remember { mutableStateOf(DISCOVER_FRAME_EDGE_DP.dp) }
    val discoverPagerBounds = remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    // The side column of Back to Home and Search, in the window: with a bottom dock it stands over the pager, and the frame stops short of it.
    val discoverRailBounds = remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    val todayContent: @Composable (Modifier) -> Unit = { pageModifier ->
        TodayView(state, widgets, pageModifier,
            onSearch = { launcherActivity.openSpotlight() }, onLaunch = onLaunch,
            onAddWidget = { picker.toToday = true; picker.anyApp(); sheet = "widgets" },
            onRemove = model::removeTodayWidget, onMove = model::moveTodayWidget,
            bottomPadding = todayBottomPadding(isDefaultHome, bottomControlsHeight.value).dp)
    }
    val leftPageContent: @Composable (Modifier) -> Unit = { pageModifier ->
        when {
            !todayMode -> DiscoverContent(pageModifier.padding(start = FolioSpace.LARGE.dp, top = FolioSpace.LARGE.dp,
                bottom = maxOf(FolioSpace.LARGE.dp, discoverBottomInset)))
            expandedWorkspace && state.todayUnfolded != "PAGE" -> Box(pageModifier)
            else -> todayContent(pageModifier)
        }
    }

    val dragWindowPage = if (expandedWorkspace && (drag.active || widgetSession != null)) pager.settledPage else pager.currentPage
    val eligibleDragPages = remember(expandedWorkspace, dragWindowPage, visibleHomePages) {
        if (expandedWorkspace && dragWindowPage in 0 until visibleHomePages) {
            setOfNotNull((dragWindowPage - 1).takeIf { it >= -1 }, dragWindowPage)
        } else setOf(dragWindowPage)
    }
    // Derived, so the finger moving inside the same cell does not recompose the whole screen: the pointer is read here,
    // and the screen only reads the answer, which changes when the finger crosses into another target. Keyed on what
    // the answer also depends on that is not snapshot state.
    val target by remember(eligibleDragPages, state.layout) {
        derivedStateOf {
            val rawTarget = if (drag.active) drag.destination(drag.pointer, eligibleDragPages)?.target else null
            if (rawTarget is DropTarget.Home && drag.source?.target is DropTarget.Widget) {
                val slot = (drag.source!!.target as DropTarget.Widget).index
                model.placement(slot)?.let {
                    DropTarget.Home(adjustedWidgetDropIndex(rawTarget.index, it, drag.source!!.bounds, drag.origin))
                } ?: rawTarget
            } else rawTarget
        }
    }
    // The same answer the drop gives (carriedDockRefusal), so "Dock full" never shows for a drop that then lands.
    val blockedDock = drag.moved && target is DropTarget.Dock &&
        drag.source?.appId?.let { carriedDockRefusal(state.layout, it, drag.source?.folderId, model.dockCapacity) != null } == true
    val insertionTarget = target.takeIf { drag.moved && !blockedDock }
    LaunchedEffect(drag.active, drag.moved) {
        val source = drag.source
        val id = source?.appId
        if (focusLock != null && drag.active && drag.moved) { drag.clear(); overlays.menu = null; lockNotice++; return@LaunchedEffect }
        if (drag.active && drag.moved && id != null && overlays.menu == id) { overlays.menu = null; homeEdit.start() }
        // Dragging out of the App Library heads to Home only once the app actually moves (holding just shows the menu).
        // (An app carried out of an open folder has a Library target too, but it is already on Home: it must not move the page.)
        if (drag.active && drag.moved && source?.target is DropTarget.Library && source.folderId == null) {
            withFrameNanos { }
            pager.scrollToPage(lastHomePage.coerceIn(0, homePages - 1))
        }
    }
    // A light tick each time the dragged item snaps to a new spot.
    LaunchedEffect(insertionTarget) { if (insertionTarget != null && drag.moved) haptic.perform(FolioHaptic.Step) }
    // A full dock turns an app away out loud: a refusal tick (in the Dock's own haptics, see DockRefuseTick), and the dock shakes its head.
    val dockShake = remember { Animatable(0f) }
    val dockReduceMotion = LocalReduceMotion.current
    LaunchedEffect(blockedDock) {
        if (!blockedDock) return@LaunchedEffect
        if (!dockReduceMotion) DOCK_SHAKE_STEPS.forEach { dockShake.animateTo(it, tween(DOCK_SHAKE_STEP_MS, easing = FastOutSlowInEasing)) }
    }
    val widgetRawTarget = widgetSession?.let { session -> drag.regions.values.firstOrNull {
        it.target is DropTarget.Home && it.page in eligibleDragPages && it.bounds.contains(session.pointer)
    }?.target as? DropTarget.Home }
    // More rows: automatic placement uses the rows every page shows; a page already drawn taller (apps placed lower
    // on the other screen) also takes drops in those rows.
    // The screen class from the current window metrics, recomputed on every configuration change (folding, unfolding
    // and rotating), so the rows follow the screen Home is on (#13).
    val windowConfig = androidx.compose.ui.platform.LocalConfiguration.current
    val currentScreen = remember(windowConfig, launcherActivity) {
        val bounds = androidx.window.layout.WindowMetricsCalculator.getOrCreate().computeCurrentWindowMetrics(launcherActivity).bounds
        val d = launcherActivity.resources.displayMetrics.density
        layoutScreenFor(bounds.width() / d, bounds.height() / d, windowConfig.classScale)
    }
    val homeAppRows = state.resizePreviewRows(currentScreen)
    // Edits commit with these rows too, so a drop or a resize lands where Home showed it (see editRowsOn).
    SideEffect { model.screen = currentScreen }
    val visibleRows = visibleHomeRows(homeAppRows)
    fun pageRows(page: Int) = shownHomeRows(homeAppRows, state.layout.slotsForPage(page), state.widgetPlacements.filter { it.page == page })
    fun draftAt(index: Int, span: WidgetSpan, slot: Int) = widgetCandidate(state.layout, slot, index, span.width, span.height, pageRows(homeCellPage(index)))
    // A widget held from the picker keeps its whole footprint on the page: the cell under the finger, moved back inside the grid.
    val widgetDragCell = widgetSession?.takeIf { it.dragging && it.targetIndex == null }?.let { session ->
        widgetRawTarget?.let { clampWidgetCell(it.index, session.span, pageRows(homeCellPage(it.index))) } }
    val widgetDraft = widgetSession?.let { session -> session.candidate ?: widgetRawTarget?.let { cell ->
        (session.targetIndex ?: if (session.dragging) widgetDragCell else cell.index)?.let { draftAt(it, session.span, session.slot) }
    } ?: session.targetIndex?.let { draftAt(it, session.span, session.slot) } }
    val dropHomePage = if (pager.currentPage >= visibleHomePages)
        lastHomePage.coerceIn(0, homePages - 1) else pager.currentPage.coerceIn(0, homePages)
    // Dropping one app onto another creates a folder with both (like iOS/Android), not a reorder - a drag out of
    // a folder is unaffected, that already goes through removeAppFromFolder in finishDrag regardless of target.
    fun folderMergeTarget(sourceAppId: String?, index: Int): String? {
        // A folder being carried never becomes part of another one (folders do not nest), so it falls through to a move.
        if (!folderEditing || sourceAppId == null || isFolderId(sourceAppId) || drag.source?.folderId != null) return null
        val occupant = state.layout.slotAt(index) ?: return null
        return occupant.takeIf { it != sourceAppId && state.layout.folder(it) == null }
    }
    // An app held over a folder's cell goes into the folder. The cell has to stay put while it is held there: the live
    // preview below would otherwise slide the folder out from under the finger, the folder's own drop target would move
    // with it, and the release would land on the empty cell as a swap instead of a drop into the folder.
    fun folderDropTarget(sourceAppId: String?, index: Int): String? {
        if (sourceAppId == null || isFolderId(sourceAppId)) return null
        val occupant = state.layout.slotAt(index) ?: return null
        return occupant.takeIf { state.layout.folder(it) != null && drag.source?.folderId != it }
    }
    // Folder or make room (FolderOrRoom), with folders on drop: only the middle of an app, held, makes a folder; its edge or a gap,
    // held a moment, makes room; passing over an app does nothing. The gesture is the same with or without the motion pass and with
    // Reduce Motion: only how the plate and the room appear differs.
    val folderOrRoom = FolderOrRoom.rulesApply(folderEditing)
    val hoverIndex = (insertionTarget as? DropTarget.Home)?.index
    val hoverApp = if (folderOrRoom && hoverIndex != null) folderMergeTarget(drag.source?.appId, hoverIndex) else null
    // The held position is read inside the derivation, so only the yes/no reaches composition, not every pointer move.
    val heldOverMiddle by remember(hoverApp, folderOrRoom) {
        derivedStateOf {
            val heldCenter = if (!folderOrRoom || !drag.active || !drag.moved) null
                else if (drag.landing.lifted) drag.landing.heldAt(drag.pointer - drag.rootOrigin) + Offset(drag.landing.size / 2f, drag.landing.size / 2f)
                else drag.pointer - drag.rootOrigin
            hoverApp != null && FolderOrRoom.inMiddle(heldCenter, IconBounds.of(hoverApp)?.let {
                androidx.compose.ui.geometry.Rect(it.left.toFloat(), it.top.toFloat(), it.right.toFloat(), it.bottom.toFloat()).translate(-drag.landing.rootInWindow)
            })
        }
    }
    val middleIndex = hoverIndex.takeIf { heldOverMiddle }
    var armedMerge by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(middleIndex, folderOrRoom) {
        armedMerge = null
        if (folderOrRoom && middleIndex != null) { delay(FolderOrRoom.FOLDER_WAIT_MS); armedMerge = middleIndex }
    }
    var roomTarget by remember { mutableStateOf<DropTarget?>(null) }
    LaunchedEffect(insertionTarget, heldOverMiddle, folderOrRoom) {
        if (!folderOrRoom || insertionTarget == null) { roomTarget = null; return@LaunchedEffect }
        // Over the middle the others stay where they are; anywhere else they make room after a moment.
        if (heldOverMiddle) return@LaunchedEffect
        if (insertionTarget is DropTarget.Home) delay(FolderOrRoom.ROOM_WAIT_MS)
        roomTarget = insertionTarget
    }
    SideEffect { drag.mergePreview = if (folderOrRoom && drag.active) armedMerge?.let { folderMergeTarget(drag.source?.appId, it) } else null }
    /** The app a drop on [index] makes a folder with: with FolderOrRoom only once its middle was held long enough. */
    fun mergesAt(sourceAppId: String?, index: Int): String? = folderMergeTarget(sourceAppId, index)?.takeIf { !folderOrRoom || armedMerge == index }
    val resizeSlot = resize.slot.takeIf { resize.active }
    val previewLayout = remember(state.layout, drag.source, insertionTarget, drag.moved, homeAppRows, folderOrRoom, armedMerge, roomTarget,
        resizeSlot, resize.width, resize.height) {
        val id = drag.source?.appId
        when {
            folderOrRoom && id != null && drag.moved -> when {
                armedMerge != null -> state.layout
                insertionTarget is DropTarget.Home && folderDropTarget(id, insertionTarget.index) != null -> state.layout
                roomTarget is DropTarget.Home || roomTarget is DropTarget.Dock -> carriedLayout(state.layout, id, drag.source?.folderId, roomTarget!!, homeAppRows, model.dockCapacity)
                else -> state.layout
            }
            // The live preview should not ghost-shift neighbors out of the way for a move that will not happen -
            // the target cell's own hover highlight is the only feedback until release, same as a real platform.
            id != null && insertionTarget is DropTarget.Home &&
                (folderMergeTarget(id, insertionTarget.index) != null || folderDropTarget(id, insertionTarget.index) != null) -> state.layout
            id != null && insertionTarget is DropTarget.Home -> carriedLayout(state.layout, id, drag.source?.folderId, insertionTarget, homeAppRows, model.dockCapacity)
            id != null && insertionTarget is DropTarget.Dock -> carriedLayout(state.layout, id, drag.source?.folderId, insertionTarget, homeAppRows, model.dockCapacity)
            drag.source?.target is DropTarget.Widget && insertionTarget is DropTarget.Home ->
                moveWidgetMakingRoom(state.layout, (drag.source!!.target as DropTarget.Widget).index, insertionTarget.index, homeAppRows)
            // Resizing a widget: the apps in the way slide along as the handle moves, like they do while one is dragged.
            resizeSlot != null -> resizeWidgetMakingRoom(state.layout, resizeSlot, resize.width, resize.height, homeAppRows)
            else -> state.layout
        }
    }
    val edgeWidth = with(LocalDensity.current) { 30.dp.toPx() }
    val edgeActive = (drag.active && drag.moved) || widgetSession?.dragging == true
    // Derived: composition only sees -1, 0 or 1, not the finger's every position.
    val edge by remember(widgetSession, edgeActive, edgeWidth) {
        derivedStateOf {
            if (!edgeActive) 0
            else dragEdgeDirection(widgetSession?.takeIf { it.dragging }?.pointer ?: drag.pointer, drag.rootBounds, edgeWidth)
        }
    }
    LaunchedEffect(edgeActive, edge) {
        if (edge != 0) while (drag.active || widgetSession?.dragging == true) {
            delay(650)
            if (!drag.active && widgetSession?.dragging != true) break
            // Do not key this effect on currentPage: it changes halfway through the
            // animation and would cancel the turn before the inner grid is visible.
            // Once the hold commits a turn, finish its animation while the finger moves
            // into the incoming page. Leaving the edge cancels only the next hold timer.
            // A page whose widget rows have a page of their own (a flip's cover) turns through them too.
            var turned = false
            scope.launch { turned = pager.turnTowardEdge(edge, homePages) }.join()
            if (!turned) break
        }
    }
    fun finishDrag(cancelled: Boolean) {
        val source = drag.source ?: return
        val moved = drag.moved
        val rawDestination = drag.dropTarget(cancelled, eligibleDragPages)
        val destination = if (rawDestination is DropTarget.Home && source.target is DropTarget.Widget) {
            model.placement(source.target.index)?.let {
                DropTarget.Home(adjustedWidgetDropIndex(rawDestination.index, it, source.bounds, drag.origin))
            }
                ?: rawDestination
        } else rawDestination
        // With the motion pass, an app that moved flies to its place (or back to it, for a drop that did nothing), unless it
        // went into a folder, made one, or was removed: those keep the copy's old exit.
        val lands = drag.landing.lifted && moved && source.appId != null && destination != DropTarget.Remove && destination !is DropTarget.Folder &&
            !(destination is DropTarget.Home && (folderDropTarget(source.appId, destination.index) != null || mergesAt(source.appId, destination.index) != null))
        val releasedAt = drag.pointer - drag.rootOrigin
        val releaseSpeed = drag.releaseVelocity()
        // An app carried out of a folder goes where it was let go ([LauncherModel.finishFolderCarry]); after a cancel there is no
        // destination, so it falls through to the rest, which does nothing without one.
        val changed = model.finishFolderCarry(source, destination) ?: when {
            destination == DropTarget.Remove -> model.removePlacement(source.target)
            destination is DropTarget.Home && source.target is DropTarget.Widget -> model.moveWidgetTo(source.target.index, destination.index)
            destination is DropTarget.Home && folderDropTarget(source.appId, destination.index) != null ->
                model.addAppToFolder(folderDropTarget(source.appId, destination.index)!!, source.appId!!)
            // Drop an app on another app, like iOS and Android: the two become a new folder instead of swapping
            // places. Dropping on an existing folder already goes through DropTarget.Folder above.
            destination is DropTarget.Home && mergesAt(source.appId, destination.index) != null ->
                (model.createFolder(source.appId!!, mergesAt(source.appId, destination.index)!!, destination.index, newFolderTitle) != null)
                    .also { if (it) undoNote = UndoNote(model.state.value.editRevision, R.string.folder_created) }
            destination != null && source.appId != null -> model.applyDrop(source.appId, destination)
            else -> false
        }
        if (moved && !cancelled && changed) haptic.perform(FolioHaptic.GestureDone)
        // Like iPhone, dragging something on Home leaves Home in jiggle mode.
        if (moved && !cancelled && source.target !is DropTarget.Library && source.folderId == null) homeEdit.start()
        val returnToLibrary = source.target is DropTarget.Library && source.folderId == null && !changed
        val destinationHomePage = (destination as? DropTarget.Home)?.index?.let(::homeCellPage)
        val currentWindow = pager.settledPage.coerceIn(0, visibleHomePages - 1)
        val page = when (destination) {
            is DropTarget.Home -> if (expandedWorkspace && homeCellPage(destination.index) in eligibleDragPages) currentWindow else destinationHomePage!!
            is DropTarget.Dock -> dropHomePage
            is DropTarget.Widget -> 0
            else -> if (source.target is DropTarget.Library) pager.currentPage else drag.originPage
        }
        if (lands) drag.landing.land(scope, source.appId!!, releasedAt, releaseSpeed)
        scope.launch {
            // Let a new home page compose before removing the temporary drop page.
            withFrameNanos { }
            drag.clear()
            // Cleared only now, so a drop without a landing never shows the old copy for a frame.
            if (!lands) drag.landing.drop()
            withFrameNanos { }
            pager.scrollToPage(if (returnToLibrary) model.state.value.homePages else page.coerceIn(0, model.state.value.homePages - 1))
            if (!moved && !cancelled) {
                // A held dock app already shows its menu; only an empty slot opens the app chooser.
                if (source.target is DropTarget.Dock) { if (source.appId == null) { dockSlot = source.target.index; sheet = "dock" } else overlays.menu = source.appId }
                else if (source.target is DropTarget.Widget) { if (focusLock != null) lockNotice++ else { picker.slot = source.target.index; sheet = "widgetActions" } }
                else if (source.appId?.let(::isFolderId) == true) overlays.folder = source.appId
                else if (source.folderId == null) overlays.menu = source.appId
            }
        }
    }

    val homeLayer = rememberGraphicsLayer()
    DisposableEffect(homeLayer) {
        homeLayer.compositingStrategy = androidx.compose.ui.graphics.layer.CompositingStrategy.Offscreen
        LiveDiscover.homeLayer = homeLayer
        onDispose { if (LiveDiscover.homeLayer === homeLayer) LiveDiscover.homeLayer = null }
    }
    // The hold delay covers all of Home, including the root detector that picks icons up, which is built here.
    WithHoldDelay(state.holdDelay) {
    Box(Modifier.fillMaxSize().graphicsLayer {
        // The feed frame reuses the pager's render nodes in another window. Give Main
        // a complete render target so cross-window damage cannot erase stationary controls.
        // Only Google Discover's hosted feed needs it; with Today View an extra offscreen pass just costs frames.
        compositingStrategy = if (!hostedDiscover) androidx.compose.ui.graphics.CompositingStrategy.Auto
            else androidx.compose.ui.graphics.CompositingStrategy.Offscreen
        // The 0.6.9 motion pass (MO5): Home steps back a little while a folder is open; not under Reduce Motion.
        FolderOpening.homeScaleNow(FolioMotion.v2, dockReduceMotion).takeIf { it != 1f }?.let { s -> scaleX = s; scaleY = s }
    }.onSizeChanged { LiveDiscover.fullSize = androidx.compose.ui.geometry.Size(it.width.toFloat(), it.height.toFloat()) }.testTag("launcher-root").onGloballyPositioned { drag.landing.rootInWindow = it.boundsInWindow().topLeft }.homeDragInput(drag,
        enabled = sheet.isEmpty() && !showFirstRun && overlays.menu == null && !resize.active && pager.currentPage >= 0,
        page = pager.currentPage, eligiblePages = eligibleDragPages, onStart = {
            focus.clearFocus(); keyboard?.hide()
            // An icon carried from the dock buzzes by the Dock switch, anything else by Home's.
            (if (drag.source?.target is DropTarget.Dock) dockHaptic else haptic).perform(FolioHaptic.PickedUp)
            // The 0.6.9 motion pass: an app carried from Home or the dock lifts where it is and later lands (DragLanding).
            val carried = drag.source?.takeIf { (it.target is DropTarget.Home || it.target is DropTarget.Dock) && it.folderId == null }
                ?.appId?.takeUnless(::isFolderId)
            drag.landing.begin(scope, carried, drag.pointer - drag.rootOrigin, FolioMotion.v2, dockReduceMotion)
            // iPhone: holding an app shows its menu right away (no Android-style pick-up). Moving while still
            // holding dismisses the menu, picks the app up and starts jiggle mode (see the effect below).
            drag.source?.let { src ->
                if (!homeEdit.active && src.appId != null && !isFolderId(src.appId) && src.folderId == null && src.target !is DropTarget.Widget) {
                    overlays.menu = src.appId
                    // Held in the App Library (a row or a tile's icon): the menu offers Change Category, and Home's icons stay put.
                    overlays.libraryMenu = if (src.target is DropTarget.Library) src.appId else null
                }
            }
            if (drag.source?.folderId != null) overlays.folder = null
        },
        onFinish = { cancelled -> finishDrag(cancelled) }, immediate = homeEdit.active)
        .twoFingerSwipeDown(FolioAction.entries.firstOrNull { it.name == state.triggerActions[FolioTrigger.TWO_FINGER_DOWN.name] }
            ?.takeIf { it != FolioAction.NONE && sheet.isEmpty() && !homeEdit.active }) { FolioActions.run(launcherActivity, it) }) {
        // Settings or the Market over Home in edit mode: the wiggle holds still until Home shows again.
        ProvideJiggle(homeEdit, homeHidden = { homeHiddenByPage(LauncherPages.isOpen(launcherActivity), SettingsPeek.value != null) }) {
        val panelWide = androidx.compose.ui.platform.LocalConfiguration.current.fitsRegularHomeLayout()
        val tone = LocalWallpaperTone.current
        val homeInk = rememberHomeInk(state.homeInk, tone).let { if (state.strongerLabels) it.copy(strongLabels = true) else it }
        val swiping = remember(nativePager) { { nativePager.isScrollInProgress } }
        val basePalette = LocalDuoPalette.current
        val tintAmount = state.glassTintAmount
        val tinted = if (tintAmount > 0f) remember(basePalette, tone.primary, tintAmount) { basePalette.copy(glass = tintedGlass(basePalette.glass, tone.primary, tintAmount)) } else basePalette
        // Reduce Transparency: nearly solid glass must still contrast with the text on it, so it's dark under white text
        // and light under dark text (whatever the appearance), keeping a little of the wallpaper tint.
        val palette = if (LocalSolidGlass.current) tinted.copy(glass = tintedGlass(
            if (homeInk.dark) FolioColors.LightBackground else FolioColors.SecondaryBackground, tone.primary, tintAmount * .5f)) else tinted
        val homeApps = remember(state.apps, state.hiddenApps) { HomeApps(state.apps.filter { it.id !in state.hiddenApps && it.available }) { onLaunchFrom(it, null) } }
        val removedIcons = remember { RemovedIcons() }
        val bigClockStyles = remember(state.bigClockStyles) { BigClockStyles(state.bigClockStyles, model::setBigClockStyle) }
        // iOS "dark appearance dims wallpaper" and its legibility gradient over the background. They are worked out here, above
        // everything that draws on the wallpaper, so the Big Clock can measure its picture as it really looks (LocalHomeDarkening).
        val dim by androidx.compose.animation.core.animateFloatAsState(if (state.dimWallpaperDark && appearance.dark) .3f else 0f, label = "wallpaper dim")
        // It gives way to the dim rather than darkening the same pixels twice, and stands down where Home's text is dark ink
        // and a dark scrim would take contrast away. See HomeScrim.
        val scrim = HomeScrim.of(state.homeScrim, homeInk.dark, dim)
        // Liquid Glass bends a copy of the background: it needs the same gradient and dim, or its rims come out lighter than Home.
        SideEffect { LiquidGlassTuning.scrim = scrim; LiquidGlassTuning.dim = dim }
        CompositionLocalProvider(LocalOpenMenuId provides homeLiftedMenuId(overlays.menu, overlays.libraryMenu), LocalDiscoverOpener provides discoverOpener, LocalWidgetStacks provides state.widgetStacks, LocalHomeDarkening provides HomeDarkening(dim, scrim), LocalStackRotate provides state.stackRotate, LocalHomeApps provides homeApps,
            LocalBigClockStyles provides bigClockStyles,
            LocalHomeInk provides homeInk, LocalHomeSwiping provides swiping, LocalDuoPalette provides palette,
            // Remembered so every icon isn't recomposed each time Home recomposes (a new lambda changes the local).
            LocalStackedApps provides state.iconStacks.keys,
            LocalRemovedIcons provides removedIcons,
            // Icon Actions: an icon's saved swipes and double tap, while the gate is open, Home is not being edited and Safe Mode is off
            // (in Safe Mode icons keep their normal gestures, rather than a swipe being taken and then refused).
            LocalIconActions provides remember(state.iconActions, homeEdit.active, haptic, launcherActivity) {
                if (!iconActionsAvailable(homeEdit.active, SafeMode.active, state.iconActions.isNotEmpty(), FeatureGate.ICON_ACTIONS.isOpen(launcherActivity))) null
                else IconActionHost(actionsFor = { state.iconActions[it] }, run = { ref ->
                    haptic.perform(FolioHaptic.Step)
                    ActionRunner.run(launcherActivity, ref, ActionSource.ICON)
                })
            },
            LocalIconStack provides remember(homeEdit.active, haptic) {
                if (homeEdit.active) null else { app: AppEntry -> haptic.perform(FolioHaptic.Open); overlays.stackFan = app.id }
            },
            LocalAppPanel provides remember(state.appPanels, state.featureScopes, homeEdit.active, haptic, panelWide) {
                val panelsOn = FeatureScopes.on(state.featureScopes, "appPanels", state.appPanels, screenFor(panelWide))
                if (panelsOn && !homeEdit.active) { app: AppEntry -> haptic.perform(FolioHaptic.Open); overlays.panel = app.id; panelOpens++ } else null
            }) {
        // Folio's background unless Android's wallpaper is really behind the window: a see-through window with
        // nothing behind it shows every earlier frame (#12, #35), so the worst case is a plain surface, never a
        // smear. Only Android's wallpaper drifts now, and the system is what moves it (DYN-11: Reduce Motion leaves
        // it still); a picture of Folio's has no spare width to slide, so it stays where it is.
        val backgroundMoves = state.wallpaperMotion && !LocalReduceMotion.current
        // The scrim (iOS's legibility gradient, A11Y-9 and DES-16) rides inside the layer the background is already cached in, so it costs nothing per frame.
        if (!state.systemWallpaper || !launcherActivity.showsWallpaper) DuneWallpaper(Modifier.foldMotionWallpaper(), scrim = scrim)
        else {
            if (backgroundMoves) SystemWallpaperParallax(nativePager)
            // Android's wallpaper is the system's to draw, so there is no cached layer of Folio's to bake the scrim
            // into: here it is two gradient bands of fill a frame, in the window's own render node, with no new layer.
            if (scrim.draws) Box(Modifier.fillMaxSize().homeScrim(scrim))
        }
        if (dim > 0f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = dim)))
        // Behind the grid: a removed icon's copy plays out in the cell that was just emptied.
        RemovedIconsHost(removedIcons)
        // Home never moves for the keyboard: including IME insets here re-measured the whole grid on every
        // frame of the keyboard animation (Spotlight/search jank). Sheets that need it use imePadding themselves.
        var homeBoxTop by remember { mutableFloatStateOf(0f) }
        val hinge = LocalHinge.current
        // Short windows run the rail the full height, so keep the upright island's strip clear there. Regular-size
        // windows (unfolded portrait) keep Home centered: the island sits below the status and beside the dock bar.
        val homeInsets = WindowInsets.safeDrawing.exclude(WindowInsets.ime).union(rememberHiddenCameraInsets())
            .union(rememberSideIslandInsets(state.island && androidx.compose.ui.platform.LocalConfiguration.current.let {
                !it.fitsRegularHomeLayout() }))
        BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { homeBoxTop = it.positionInWindow().y }
            .windowInsetsPadding(homeInsets).homeOverlayLayer(drag)) {
            // Tier C: a tiny cover screen gets the focused Home instead of a full page shrunk past tappable sizes.
            // Settings and first-run setup still open over the regular screen below.
            if (isMicroWindow(maxWidth.value, maxHeight.value) && sheet.isEmpty() && !showFirstRun) {
                val microApps = remember(state.dock, state.homeSlots, appsById) {
                    (state.dock + state.homeSlots).filterNotNull().distinct().mapNotNull(appsById::get)
                }
                MicroHome(microApps, deviceStatus, maxWidth, maxHeight, onLaunch = onLaunch,
                    onNotifications = { launcherActivity.openSystemShade(ShadePanel.NOTIFICATIONS) },
                    onSearch = { launcherActivity.openSpotlight() }, onSettings = { sheet = "settings" })
                return@BoxWithConstraints
            }
            val classScale = androidx.compose.ui.platform.LocalConfiguration.current.classScale
            val wide = maxWidth.value * classScale >= EXPANDED_HOME_MIN_WIDTH_DP && maxHeight.value * classScale >= HOME_REGULAR_MIN_HEIGHT_DP
            val layoutScreen = layoutScreenFor(maxWidth.value, maxHeight.value, classScale)
            val boxHeightDp = maxHeight.value
            val preset = state.presetFor(layoutScreen)
            val density = LocalDensity.current
            val inLibrary = pager.currentPage == visibleHomePages
            var statusHeight by remember { mutableFloatStateOf(0f) }
            // While an app is dragged toward a full dock that can still grow, it shows one open place at the end: drop there
            // and the dock becomes a place bigger. Gone again as soon as the drag ends.
            // A tall window has room for more dock places than a short one (see dockCapacity).
            val dockPlaces = dockCapacity(maxHeight.value, preset.iconSize, preset.dockSize)
            SideEffect { model.dockCapacity = dockPlaces }
            val dockOpenPlace = drag.active && drag.source?.appId != null && drag.source?.target !is DropTarget.Dock &&
                state.dock.size < dockPlaces && state.dock.none { it == null }
            val shownDock = if (dockOpenPlace) state.dock + null else state.dock
            val fillRows = rememberGateOpen(FeatureGate.WIDGETS_FILL_ROWS)
            val duoSpacing = rememberGateOpen(FeatureGate.DUO_SPACING)
            val caseFit = TweakOptions.value(state.tweakOptions, DUET_ID, "caseFit")
            val caseFitInset = when (caseFit) {
                "compact" -> 4.dp
                "generous" -> 8.dp
                else -> 0.dp
            }
            val windowHeightDp = maxHeight.value
            val railControlsShown = (if (pager.currentPage == -1) 1 else 0) + (if (!state.searchPill || pager.currentPage !in 0 until homePages) 1 else 0)
            val geometry = homeGeometry(maxWidth.value, maxHeight.value, preset, state.labels, dockSlots = shownDock.size, statusRail = state.verticalStatus,
                statusHeight = if (state.verticalStatus) statusHeight + 22f else 0f,
                labelHeight = with(density) { (LocalLabelSize.current.lineSp * glanceFontFactor(fontScale)).sp.toDp().value } + 6f, inLibrary = inLibrary,
                homeBottomSpace = if (isDefaultHome) 44f else 88f,
                // What the controls really take: a window whose four rows would end under them is laid out again for it.
                controlsSpace = homeControlsSpace(isDefaultHome, bottomControlsHeight.value),
                // The rail's round controls, counted as the column at its bottom draws them: Search without the search
                // pill or off the Home pages, and Back to Home on Discover. Home's own count anchors the dock.
                railControls = railControlsShown,
                homeRailControls = if (state.searchPill) 0 else 1, classScale = classScale, appRows = homeAppRows,
                widgetsFillRows = fillRows,
                foldAtCenter = hinge?.vertical == true, fillSpace = state.homeRows == 0, shrinkIconsForRows = state.homeRows > BASE_APP_ROWS,
                duoSpacing = duoSpacing)
            // Too short for a page's widget rows and its four app rows (a flip's cover): a page using its widget rows draws them on a
            // pager page of their own before its app rows. Judged from the saved layout, so a drag in progress never moves the pages.
            val bandSplit = if (!geometry.widgetPage) emptyList()
                else List(visibleHomePages) { widgetRowsUsed(it, state.homeSlots, state.widgetPlacements) }
            LaunchedEffect(bandSplit) {
                val old = pager.bands
                val new = HomeBands(bandSplit)
                if (old == new) return@LaunchedEffect
                val slot = slotAfterBandsChange(nativePager.currentPage - firstHome, old, new)
                // Both in one frame: the slots and the page they keep, so no frame shows the right count on the wrong page.
                pager.bands = new
                nativePager.requestScrollToPage(slot + firstHome)
            }
            // Half folded like a laptop: the status (information) stays above the hinge and the dock (controls) goes
            // below it, like Folio's other fold-aware panels; the dock scrolls if the lower half is short.
            val tableHinge = hinge?.takeIf { it.active && !it.vertical }
            val hingeTop = tableHinge?.let { with(density) { (it.startPx - homeBoxTop).toDp().value } }
            val hingeBottom = tableHinge?.let { with(density) { (it.endPx - homeBoxTop).toDp().value } }
            val statusTopShown = if (hingeTop != null && geometry.statusTop + statusHeight > hingeTop - 8f)
                maxOf(16f, hingeTop - 8f - statusHeight) else geometry.statusTop
            val dockTopShown = if (hingeBottom != null && !geometry.horizontalDock && geometry.dockTop < hingeBottom + 8f)
                hingeBottom + 8f else geometry.dockTop
            val dockHeightShown = if (dockTopShown != geometry.dockTop)
                minOf(geometry.dockHeight, (maxHeight.value - dockTopShown - 12f).coerceAtLeast(56f)) else geometry.dockHeight
            // More rows (Automatic): remember how many rows fit this screen, so both screens can show the same number.
            // Only the full-screen Home counts: not split-screen or pop-up windows, short windows, or two-column pages
            // (micro covers never get here).
            val measuresRows = !geometry.splitColumns && maxHeight.value * classScale >= HOME_REGULAR_MIN_HEIGHT_DP &&
                !launcherActivity.isInMultiWindowMode
            LaunchedEffect(measuresRows, layoutScreen, geometry.fitAppRows) { if (measuresRows) model.recordHomeFit(layoutScreen, geometry.fitAppRows) }
            // Dev builds only: one trail line whenever what places Home's page changes. On 29 Nov 2026 the right page was seen
            // 8 dp higher than the left one on a Fold with no known cause; this says which input moved the next time it happens.
            if (DevBuild.isDevApp(launcherActivity)) {
                val layoutLine = "Home layout ${maxWidth.value.roundToInt()}x${maxHeight.value.roundToInt()} top ${geometry.contentTop.roundToInt()} rows $homeAppRows fit ${geometry.fitAppRows} controls ${bottomControlsHeight.value.roundToInt()} status ${statusHeight.roundToInt()} $layoutScreen $currentScreen page ${pager.currentPage}" // english-only
                // Only once it settles: a resize or fold moves the size a dp a frame, and a line per frame filled the 15-line trail.
                LaunchedEffect(layoutLine) { kotlinx.coroutines.delay(LAYOUT_LINE_SETTLE_MS); Diagnostics.event(layoutLine) }
            }
            SideEffect {
                resize.pitchX = with(density) { geometry.cellWidth.dp.toPx() }
                resize.topPitch = with(density) { ((geometry.widgetHeight + 18f) / 2f).dp.toPx() }
                resize.appPitch = with(density) { geometry.rowHeight.dp.toPx() }
                resize.geometry = geometry
                MeasuredHomeGrid.grid = homeWidgetGrid(geometry, visibleRows)
                resize.free = !geometry.splitColumns && hinge?.takeIf { it.active && !it.vertical } == null
            }
            LaunchedEffect(geometry.gridWidth, geometry.widgetHeight, geometry.rowHeight) { resize.stop() }
            SideEffect { expandedWorkspace = geometry.expanded }
            // Unfolded with Today View beside Home (or off), there's nothing to the left of Home: spring back.
            val noLeftPageUnfolded = todayMode && geometry.expanded && state.todayUnfolded != "PAGE"
            // Stop the swipe itself (not just spring back): the Today View is already on screen beside Home.
            SideEffect { pageGestures.minPage = if (noLeftPageUnfolded) firstHome else 0 }
            LaunchedEffect(noLeftPageUnfolded, pager.settledPage) {
                if (noLeftPageUnfolded && pager.settledPage < 0) pager.animateScrollToPage(0)
            }
            LaunchedEffect(geometry.expanded) {
                if (!geometry.expanded) {
                    val sessionTargetsLeading = widgetSession?.let { session ->
                        session.candidate?.page == -1 || session.targetIndex?.let(::homeCellPage) == -1
                    } == true
                    val savedTargetLeading = picker.targetIndex != Int.MIN_VALUE && homeCellPage(picker.targetIndex) == -1
                    if (sessionTargetsLeading || savedTargetLeading) {
                        widgetSession = null
                        picker.targetIndex = Int.MIN_VALUE
                        picker.anyApp()
                        picker.profileSerial = null
                        widgetPlacementMessage = null
                        sheet = ""
                    }
                    val dragTouchesLeading = drag.source?.page == -1 ||
                        ((target as? DropTarget.Home)?.index?.let(::homeCellPage) == -1)
                    if (dragTouchesLeading) {
                        drag.clear()
                    }
                }
            }
            val contentHeight = maxHeight
            val contentWidth = maxWidth
            val panelWidth = maxWidth - geometry.homeWidth.dp
            // A phone-sized screen keeps the status Side Bar beside Home even with the dock at the bottom.
            val pagerWidth = if (geometry.horizontalDock && !geometry.dockBesideRail) maxWidth else maxWidth - preset.dockWidth.dp - 28.dp
            // DUO_PANE_GAP: flat, the left page sits closer to the right one so the two halves read as one Home; partly folded
            // (a vertical book hinge that is active), it springs back to the middle of the left half to clear the crease.
            val duoPaneGap = state.unfoldedSeamlessGap
            val bookFolded = hinge?.let { it.active && it.vertical } == true
            val targetLeftOrigin = expandedLeftPaneOrigin(maxWidth.value, geometry.homeWidth, geometry.gridWidth, duoPaneGap, bookFolded).dp
            val leftColumnOrigin by animateDpAsState(targetLeftOrigin,
                if (LocalReduceMotion.current) androidx.compose.animation.core.snap() else FolioMotion.spring(FolioMotion.Settle), label = "duo pane origin")
            // Decouple the gesture motion stride from the animated visual origin so the coordinate space
            // does not shift or reallocate during swipe gestures or settling springs.
            val homeStride = panelWidth - targetLeftOrigin
            // The same space the geometry was laid out for (the measured controls, never below the strip's own 54dp), so the
            // page box and the rows in it agree; the Preview bar gets a clear gap above it.
            val controlsSpace = homeControlsSpace(isDefaultHome, bottomControlsHeight.value).dp
            val bottomSpace = controlsSpace + if (geometry.horizontalDock) (geometry.dockBarHeight + 16f).dp else 0.dp
            // The bottom dock bar sits above the controls (its own gap and case inset under it) and stays on the Discover page.
            // Folded, the Side Bar carries Add and Done in edit mode, but only where its column has the room under the dock for two round
            // controls: a short window (a phone held sideways) has none, and the controls then sat on the dock's last apps, so the bar
            // at the top carries them there as it does unfolded. Judged from where the dock ends, not from a size class.
            val editControlsOnRail = state.verticalStatus && !geometry.expanded &&
                windowHeightDp - (geometry.dockTop + geometry.dockHeight) >= 2 * (dockIconSize(geometry.iconSize).coerceAtLeast(FolioTouch.MIN.toFloat()) + FolioSpace.SMALL) + 24f
            // On Google Discover the strip gives way to Back to Home: nothing where the rail has that control, one icon where it
            // does not, so the page always has exactly one (see discoverStrip). The feed's frame follows the same condition.
            val stripOnDiscover = discoverStrip(pager.currentPage == -1 && discoverMode,
                railShowsBackToHome(inLibrary, drag.active, homeEdit.active, editControlsOnRail, geometry.expanded))
            val discoverInsetNow = discoverFrameBottomInset(controlsSpace.value,
                if (geometry.horizontalDock) geometry.dockBarHeight + FolioSpace.SMALL + caseFitInset.value else 0f,
                stripEmpty = stripOnDiscover == DiscoverStrip.EMPTY, previewBar = !isDefaultHome,
                gestureInsetDp = with(density) { WindowInsets.navigationBars.getBottom(density).toDp().value }).dp
            SideEffect { discoverBottomInset = discoverInsetNow }
            val prepareDiscoverFrame = {
                val bounds = discoverPagerBounds.value
                if (bounds != null && firstHome > 0 && !todayMode) {
                    val padding = DISCOVER_FRAME_EDGE_DP * density.density
                    val rail = discoverRailBounds.value
                    val (left, right) = discoverFrameEdges(bounds.left, bounds.right, rail?.left ?: 0f, rail?.right ?: 0f,
                        padding, 16 * density.density, DISCOVER_CONTROLS_GAP_DP * density.density)
                    LiveDiscover.prepare(launcherActivity,
                        android.graphics.Rect(left.toInt(), (bounds.top + padding).toInt(),
                            right.toInt(), (bounds.bottom - discoverInsetNow.value * density.density).toInt()), bounds.width)
                }
            }
            // The controls' height arrives after the pager is placed (and changes with the text size or the Preview bar): place the frame again.
            LaunchedEffect(discoverInsetNow, firstHome, todayMode) { prepareDiscoverFrame() }
            val workspaceMotion = if (geometry.expanded) remember(firstHome, visibleHomePages, pagerWidth, homeStride, density) {
                WorkspacePageMotion(firstHome, visibleHomePages, with(density) { pagerWidth.toPx() }, with(density) { homeStride.toPx() })
            } else null
            val dockScroll = rememberScrollState()
            var gestureOriginInRoot by remember { mutableStateOf(Offset.Zero) }
            var gestureOriginInWindow by remember { mutableStateOf(Offset.Zero) }
            var scrubberBounds by remember { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
            // The edit-mode dock grabber, so a downward drag on it moves the dock instead of opening Spotlight or the shade (#326).
            var grabberBounds by remember { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
            // Unfolded with Today beside Home, Today stands next to the current Home page, so the page number alone
            // let a pull down on Today open Spotlight. Its bounds keep it as still as the Today page is.
            val todayBeside = todayMode && state.todayUnfolded == "BESIDE"
            var todayBesideBounds by remember { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
            val todayBesideContent: @Composable (Modifier) -> Unit = { pageModifier ->
                DisposableEffect(Unit) { onDispose { todayBesideBounds = androidx.compose.ui.geometry.Rect.Zero } }
                todayContent(pageModifier.onGloballyPositioned { todayBesideBounds = it.boundsInRoot() })
            }
            val pagerInputEnabled = pager.currentPage in -firstHome..visibleHomePages && !drag.active &&
                widgetSession == null && !resize.active && sheet.isEmpty() && !showFirstRun && overlays.menu == null &&
                overlays.folder == null && overlays.emptyCell == null && overlays.newFolder == null &&
                launcherActivity.backups.preview == null && !launcherActivity.backups.pickerPending &&
                !launcherActivity.backgrounds.pickerPending && widgets.setupStatus == null &&
                widgets.reconfigureWidgetId == null
            val libraryPullZone = with(density) { 40.dp.toPx() }
            val dockSwells = FeatureScopes.on(state.featureScopes, "dockMagnify", state.dockMagnify, screenFor(wide))
            Box(Modifier.fillMaxSize().onGloballyPositioned {
                gestureOriginInRoot = it.boundsInRoot().topLeft
                gestureOriginInWindow = it.boundsInWindow().topLeft
            }.onePageGestures(
                nativePager,
                pageGestures,
                motion = workspaceMotion,
                enabled = pagerInputEnabled,
                // Positive IDs are provider-owned Android views. Leave their vertical
                // stream untouched so scrollable widgets retain native gesture handling.
                // A dock that is already scrolled, or magnifies under the finger, also gets first use of a downward drag.
                canStartDownwardSwipe = { point ->
                    // App Library: like iOS, Notification Center and Control Center pull down from the top edge; lower
                    // down, a downward drag scrolls the library.
                    if (pager.currentPage == visibleHomePages) point.y < libraryPullZone
                    else if (pager.currentPage !in 0 until visibleHomePages) false
                    else if (todayBeside && todayBesideBounds.contains(point + gestureOriginInRoot)) false
                    // Home's page gestures see a touch before the grabber does, so a pull down on it opened Spotlight and only
                    // drags upward reached it: "the dock handle rarely works" (#326).
                    else if (homeEdit.active && grabberBounds.contains(point + gestureOriginInRoot)) false else {
                        val region = drag.hit(point + gestureOriginInRoot, eligibleDragPages)
                        val rootOnScreen = IntArray(2).also(launcherRootView::getLocationOnScreen)
                        val screenPoint = point + gestureOriginInWindow +
                            Offset(rootOnScreen[0].toFloat(), rootOnScreen[1].toFloat())
                        // Sliding along the dock magnifies it (Harbor), so it never opens Spotlight.
                        !(region?.target is DropTarget.Dock && (dockScroll.value > 0 || dockSwells)) &&
                            !((region?.target as? DropTarget.Widget)?.index?.let { state.widgetStacks[it]?.isNotEmpty() } == true) &&
                            // A swipe down on a stacked icon opens its stack, not Spotlight.
                            region?.appId?.let { it in state.iconStacks } != true &&
                            !nativeWidgetConsumesVerticalGesture(launcherRootView, screenPoint)
                    }
                },
                // Along a bar at the bottom, a slide is sideways too: it swells the dock and leaves the page where it is.
                canStartGesture = { point -> (geometry.expanded || homePages < 2 || !state.pageScrub || !scrubberBounds.contains(point + gestureOriginInRoot)) &&
                    !(dockSwells && geometry.horizontalDock && drag.hit(point + gestureOriginInRoot, eligibleDragPages)?.target is DropTarget.Dock) },
                onDownwardSwipe = { panel ->
                    // The App Library has its own search field, so a pull from its top middle does nothing.
                    if (panel == ShadePanel.SEARCH) {
                        if (pager.currentPage != visibleHomePages) when (state.swipeDownHome) {
                            "SPOTLIGHT" -> launcherActivity.openSpotlight()
                            // Notification Center, or Android's own shade when Folio's panels are off.
                            "NOTIFICATIONS" -> launcherActivity.openSystemShade(ShadePanel.NOTIFICATIONS)
                        }
                    }
                    else launcherActivity.openSystemShade(panel)
                },
                onLeadingOverscroll = if (firstHome == 0 && discoverMode) onDiscover else null,
                // Discover opens with a pull from the first page (and is a live window when it is a page), so that
                // edge keeps today's stop.
                leadingStretch = !(firstHome == 0 && discoverMode),
            )) {
            val pagerModifier = Modifier.align(if (state.leftHanded) Alignment.TopEnd else Alignment.TopStart)
                .fillMaxHeight().width(pagerWidth)
                .drawWithContent {
                    // The recorded Home layer only feeds Google Discover's frame; Today View and None draw directly.
                    if (!hostedDiscover) drawContent()
                    else {
                        homeLayer.record { this@drawWithContent.drawContent() }
                        drawLayer(homeLayer)
                    }
                    LiveDiscover.host.get()?.invalidateFrame()
                }.testTag("app-pager")
                .discoverSwipe(discoverMode && firstHome == 0 && pager.currentPage == 0 && !drag.active && sheet.isEmpty() &&
                    !showFirstRun && overlays.menu == null, onDiscover)
                .onGloballyPositioned {
                    if (firstHome > 0 && !todayMode) {
                        val bounds = it.boundsInWindow()
                        LiveDiscover.pagerOrigin = bounds.topLeft
                        discoverPagerBounds.value = bounds
                        prepareDiscoverFrame()
                    }
                }
                .semantics { stateDescription = if (pager.currentPage == -1) launcherActivity.getString(R.string.discover) else if (pager.currentPage == visibleHomePages) launcherActivity.getString(R.string.all_apps) else launcherActivity.getString(R.string.home_page_1_d_of_2_d, pager.currentPage + 1, visibleHomePages)
                    // Polite: TalkBack says the new page when a swipe lands, without cutting off what it was reading (A11Y-7).
                    liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite }
                // New motion's rubber band at the first and last page: the pages slide as a drawn layer, read only
                // while drawing, so a stretch never relayouts Home. It comes after the bounds Discover's frame is measured from, so
                // a stretch does not move that frame.
                .then(if (FolioMotion.v2) Modifier.graphicsLayer { translationX = -pageGestures.stretch } else Modifier)
            OwnMethod { if (geometry.expanded) {
                Box(pagerModifier) {
                    // PagerState remains the source of truth for native Discover progress,
                    // snapping, accessibility state, and programmatic page requests.
                    HorizontalPager(nativePager, Modifier.fillMaxSize(), userScrollEnabled = false,
                        key = { if (it < firstHome) "discover" else if (it - firstHome == visibleHomePages) "library" else "home-${it - firstHome}" }) { }
                    ExpandedWorkspace(
                        nativePager = nativePager, motion = workspaceMotion!!, firstHome = firstHome,
                        visibleHomePages = visibleHomePages, panelWidth = panelWidth,
                        contentHeight = contentHeight, bottomSpace = bottomSpace, geometry = geometry,
                        state = state, previewSlots = previewLayout.slots, previewLeadingSlots = previewLayout.leadingSlots,
                        previewWidgetPlacements = previewLayout.widgetPlacements, appsById = appsById,
                        widgets = widgets, drag = drag, target = target, insertionTarget = insertionTarget,
                        libraryQuery = libraryQuery, onLibraryQuery = { libraryQuery = it },
                        onLaunch = onLaunch, onLaunchFrom = onLaunchFrom, onPinned = model::setPinned,
                        onTurnOnWork = { model.turnOnWork(it) }, onRetryApps = { model.refresh() },
                        onActions = { overlays.menu = it.id }, onWidget = { if (focusLock != null) lockNotice++ else { picker.slot = it; sheet = "widgetActions" } },
                        onLibraryActions = { overlays.menu = it.id; overlays.libraryMenu = it.id },
                        onFolder = { overlays.folder = it },
                        onEmptyWidget = onEmptyLongPress,
                        onMove = { id, offset -> if (focusLock != null) lockNotice++ else model.move(id, offset) },
                        onProblem = onProblem,
                        libraryBack = { libraryBack }, libraryPlace = libraryPlace,
                        leftPageContent = leftPageContent,
                        besideContent = if (todayBeside) todayBesideContent else null,
                    )
                }
            } else {
                HorizontalPager(nativePager, pagerModifier,
                    // Keep adjacent Home panes attached so ordinary back-and-forth paging does
                    // not synchronously inflate provider RemoteViews inside the gesture frame.
                    // Discover is two physical positions before Home 2. Retain both Home
                    // neighbors to avoid reinflating Home 2's RemoteViews during native exit.
                    beyondViewportPageCount = if (firstHome > 0) 2 else 1,
                    userScrollEnabled = !drag.active && !resize.active, flingBehavior = pageFling,
                    key = { val slot = it - firstHome; val keyPage = pager.bands.pageOf(slot)
                        if (it < firstHome) "discover" else if (keyPage == visibleHomePages) "library"
                        else if (pager.bands.bandOf(slot) == HomeBand.WIDGETS) "home-$keyPage-widgets" else "home-$keyPage" }) { physicalPage ->
                    val page = pager.bands.pageOf(physicalPage - firstHome)
                    val band = pager.bands.bandOf(physicalPage - firstHome)
                    if (page == -1) {
                        // Every page in this pager turns, not only Home: a cube whose neighbour slides in flat is not
                        // a cube, and this is the page on Home's left.
                        leftPageContent(Modifier.fillMaxSize().pageEffect(drawnPageEffect, nativePager, physicalPage))
                    } else if (page == visibleHomePages) {
                        AppLibrary(state, libraryQuery, { libraryQuery = it }, onLaunch, model::setPinned,
                            // Unfolded portrait: the Side Bar's status capsule sits in the top corner, so the library keeps
                            // the same side margin Home does instead of running underneath it.
                            onActions = { overlays.menu = it.id; overlays.libraryMenu = it.id }, modifier = Modifier.fillMaxSize()
                                // The page effect turns the whole page, so it goes outside the library's own layer:
                                // that one pushes the library back as Home returns, and the two stack rather than fight.
                                .pageEffect(drawnPageEffect, nativePager, physicalPage)
                                .graphicsLayer { val b = libraryBack; scaleX = 1f - .14f * b; scaleY = scaleX; alpha = 1f - .35f * b; translationX = size.width * .08f * b }
                                .padding(top = FolioSpace.LARGE.dp, bottom = bottomSpace)
                                .padding(libraryEdges(geometry.horizontalDock && !geometry.dockBesideRail && state.verticalStatus, preset.dockWidth, state.leftHanded,
                                    spansWindow = geometry.horizontalDock && !geometry.dockBesideRail)).testTag("library-page"),
                            drag = drag, page = visibleHomePages, onLaunchFrom = onLaunchFrom, onTurnOnWork = { model.turnOnWork(it) }, onRetryApps = { model.refresh() }, place = libraryPlace)
                    } else {
                        // Centered beside the rail when the grid is narrower than the space (short, wide windows).
                        // Page Effects turn the page as it goes by, and only here, where one page fills the window.
                        // Unfolded, Home pans two pages at once past the window (ExpandedWorkspace) and there is no
                        // single page turning to speak of.
                        //
                        // The layer wraps the pane, not this Row: the Row fills the window and centres a narrower
                        // grid beside the rail, so a cube pivoting on the Row would hinge on the window edge, out in
                        // the empty margin, instead of on the seam the pane shares with its neighbour.
                        Row(Modifier.fillMaxSize().testTag("home-surface"), horizontalArrangement = Arrangement.Center) {
                            Box(Modifier.pageEffect(drawnPageEffect, nativePager, physicalPage)) {
                                // Icon effects move each app and folder on top of the page's turn; widgets keep the page's turn only.
                                ProvideIconEffect(homeIconEffect, nativePager, physicalPage, iconEffectHold) {
                                HomePagePane(page, state, previewLayout.slots, previewLayout.leadingSlots, previewLayout.widgetPlacements, appsById, geometry, contentHeight,
                                    bottomSpace, widgets, drag, target, insertionTarget, showLargeWidget = false,
                                    onLaunch = onLaunchFrom, onActions = { overlays.menu = it.id },
                                    onWidget = { if (focusLock != null) lockNotice++ else { picker.slot = it; sheet = "widgetActions" } },
                                    onFolder = { overlays.folder = it },
                                    onEmptyWidget = onEmptyLongPress,
                                    onMove = { id, offset -> if (focusLock != null) lockNotice++ else model.move(id, offset) },
                                    onProblem = onProblem, band = band)
                                }
                            }
                            // The pane starts with a 16 dp margin before its grid. With nothing beside the page (dock at the
                            // bottom, no Side Bar) the Row centers the page in the window, so the same margin after it keeps
                            // the grid itself centered instead of 8 dp to the right.
                            if (geometry.horizontalDock && !geometry.dockBesideRail) Spacer(Modifier.width(FolioSpace.LARGE.dp))
                        }
                    }
                }
            } }
            if (state.verticalStatus) StatusRail(deviceStatus,
                Modifier.align(railTop(state.leftHanded)).railEdge(state.leftHanded, 12.dp + caseFitInset).offset(y = statusTopShown.dp)
                    .width(preset.dockWidth.dp).onSizeChanged {
                        // The whole rail, location slot included: the dock goes below all of it.
                        statusHeight = with(density) { it.height.toDp().value }
                    },
                compact = contentHeight < COMPACT_DOCK_MAX_HEIGHT_DP.dp, iconSize = dockIconSize(geometry.iconSize).dp, style = state.statusStyle,
                focus = state.focusModes.firstOrNull { it.id == state.activeFocus },
                // A tap opens Control Center (not while Home is being edited or an icon is dragged).
                onOpen = if (homeEdit.active || drag.active) null else ({ launcherActivity.openSystemShade(ShadePanel.QUICK_SETTINGS) }),
                openLabel = stringResource(R.string.control_center),
                // Live activities grow the rail under the status; the dock below moves with the measured height.
                island = if (state.island && state.railActivities) ({
                    RailLiveActivity(IslandListenerService.activity.collectAsStateWithLifecycle().value
                        ?.takeUnless { it is IslandActivity.Call && "CALL" in state.islandEventsOff }, preset.dockWidth.dp)
                }) else null)
            // Background and border without clipping, so Harbor-style magnified icons can grow past the rail.
            // Portrait unfolded (iPhone Duo): a horizontal dock bar centered along the bottom, above the page controls.
            val dockPitch = geometry.dockPitch
            val dockBarFull = (dockPitch * shownDock.size + 16f).dp
            // More dock apps than the window has room for: the bar stops at the room it has and scrolls.
            val fromRoom = if (geometry.dockBarRoom > 0f) minOf(dockBarFull, geometry.dockBarRoom.dp) else dockBarFull
            // Half folded like a book, the bar lives on the trailing half and must not reach across the hinge.
            val dockBarWidth = if (geometry.horizontalDock && hinge?.active == true && hinge.vertical) minOf(fromRoom, contentWidth / 2 - 8.dp) else fromRoom
            val dockBarScrolls = dockBarFull > dockBarWidth
            val dockBarScroll = rememberScrollState()
            // A place opening or closing in the dock moves the bar and the icons with a spring; a change of window (fold,
            // rotate) still lands at once, so the dock never lags behind the rest of Home. Reduce Motion lands at once too.
            var settledDockSlots by remember { mutableIntStateOf(shownDock.size) }
            val dockResizes = settledDockSlots != shownDock.size
            SideEffect { settledDockSlots = shownDock.size }
            val dockSpec: AnimationSpec<Float> = if (dockResizes && !dockReduceMotion) FolioMotion.spring(FolioMotion.Settle) else snap()
            val dockPitchShown by animateFloatAsState(if (geometry.horizontalDock) dockPitch else geometry.dockRowHeight, dockSpec, label = "dock pitch")
            val dockRailHeightShown by animateFloatAsState(dockHeightShown, dockSpec, label = "dock height")
            val dockBarWidthShown = animateFloatAsState(dockBarWidth.value, dockSpec, label = "dock width").value.dp
            // Like iPhone, the dock bar steps aside for Today View: it follows the swipe out, then leaves altogether so
            // it can't sit over Today's widgets and Edit button (#25). Only the bar; the Side Bar dock is beside Today.
            val dockStepsAsideForToday = todayMode && firstHome > 0 && geometry.horizontalDock
            val dockAwayForToday by remember(dockStepsAsideForToday, nativePager) {
                derivedStateOf { dockStepsAsideForToday && nativePager.currentPage + nativePager.currentPageOffsetFraction <= .02f }
            }
            // Harborline: the dock gets longer as its icons swell, into the free space on either side of it and no further: the status above
            // the Side Bar dock (or the hinge) and the page's controls below it, or the edges of the window beside the bar. A dock that
            // scrolls has none, so its icons only close up.
            val dockSlideGrows = if (geometry.horizontalDock) !dockBarScrolls else dockHeightShown + 1f >= minOf(shownDock.size, geometry.dockShownSlots) * geometry.dockRowHeight + 16f
            val dockSlide = if (!dockSwells || dockReduceMotion) null else {
                val count = if (geometry.horizontalDock) shownDock.size else minOf(shownDock.size, geometry.dockShownSlots)
                val (before, after) = if (geometry.horizontalDock) {
                    val free = if (hinge?.active == true && hinge.vertical) contentWidth.value / 2 else geometry.dockBarRoom.takeIf { it > 0f } ?: contentWidth.value
                    (if (!dockSlideGrows) 0f else (free - dockBarWidth.value) / 2 - FolioSpace.SMALL).let { it to it }
                } else if (!dockSlideGrows) 0f to 0f
                else {
                    val top = maxOf(if (state.verticalStatus) statusTopShown + statusHeight else 0f, if (dockTopShown != geometry.dockTop) hingeBottom ?: 0f else 0f)
                    // Without round controls below it, the dock can use the space kept for them.
                    val foot = boxHeightDp - if (railControlsShown > 0) railControlsReserve(railControlsShown, geometry.iconSize) else FolioSpace.SMALL.toFloat()
                    dockTopShown - top - FolioSpace.SMALL to foot - dockTopShown - dockHeightShown
                }
                rememberDockSlide(count, dockPitchShown, geometry.dockIcon, TweakOptions.magnifyAmount(state.tweakOptions), TweakOptions.magnifyReach(state.tweakOptions),
                    before.coerceAtLeast(0f), after.coerceAtLeast(0f), busy = drag.active || homeEdit.active)
            }
            // Edit mode: a grabber under the Side Bar dock to drag it up or down (#21). Only where the dock follows a saved
            // position rather than the grid, and below the dock so it never takes a drag meant for a dock app.
            if (homeEdit.active && sheet.isEmpty() && !geometry.horizontalDock && !geometry.dockBesideRail && !geometry.splitColumns &&
                !preset.dockAlignToGrid && FeatureGate.DOCK_GRABBERS.isOpen(launcherActivity)) OwnMethod {
                // Read through updated state: folding, unfolding or resizing keeps edit mode, and the drag below must use the new screen and height.
                val grabScreen by rememberUpdatedState(layoutScreen)
                val centerDp by rememberUpdatedState(dockTopShown + dockHeightShown / 2f)
                val windowHeight by rememberUpdatedState(boxHeightDp)
                val currentPreset by rememberUpdatedState(preset)
                // The drag is added up here from where it started, so two moves before the screen redraws are both counted.
                // Forget where it was once it's gone, so a stale spot never blocks a pull down later.
                DisposableEffect(Unit) { onDispose { grabberBounds = androidx.compose.ui.geometry.Rect.Zero } }
                var dragStartCenter by remember { mutableFloatStateOf(0f) }
                var dragged by remember { mutableFloatStateOf(0f) }
                // The grabber follows the dock, so it moves under the finger while it is dragged. Drag deltas in its own
                // coordinates then shrink towards zero and the dock only moved sometimes (#326). Measure the finger in
                // window coordinates instead: the grabber's top in the window plus where the finger is inside it.
                var grabberTop by remember { mutableFloatStateOf(0f) }
                var dragStartY by remember { mutableFloatStateOf(0f) }
                val moveLabel = stringResource(R.string.move_dock)
                val upLabel = stringResource(R.string.move_dock_up)
                val downLabel = stringResource(R.string.move_dock_down)
                Box(Modifier.align(railTop(state.leftHanded)).railEdge(state.leftHanded, 12.dp + caseFitInset)
                    // Under the dock, but never lower than a touch target above the bottom of the window.
                    .offset(y = minOf(dockTopShown + dockHeightShown + 4f, boxHeightDp - FolioTouch.MIN - 8f).dp).width(preset.dockWidth.dp).height(FolioTouch.MIN.dp)
                    .onGloballyPositioned { grabberBounds = it.boundsInRoot(); grabberTop = it.positionInWindow().y }
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(onDragStart = { offset -> dragStartCenter = centerDp; dragged = 0f; dragStartY = grabberTop + offset.y }) { change, _ ->
                            change.consume()
                            dragged = (grabberTop + change.position.y - dragStartY) / density.density
                            model.setPreset(grabScreen, currentPreset.copy(dockPosition = dockPositionForCenter(dragStartCenter + dragged, windowHeight)))
                        }
                    }.semantics {
                        contentDescription = moveLabel
                        customActions = listOf(
                            androidx.compose.ui.semantics.CustomAccessibilityAction(upLabel) { model.setPreset(grabScreen, currentPreset.copy(dockPosition = dockPositionStepFrom(centerDp, windowHeight, -1))); true },
                            androidx.compose.ui.semantics.CustomAccessibilityAction(downLabel) { model.setPreset(grabScreen, currentPreset.copy(dockPosition = dockPositionStepFrom(centerDp, windowHeight, 1))); true })
                    }.testTag("dock-grabber"), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(width = 56.dp, height = 28.dp).background(Glass.copy(alpha = .9f), RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.UnfoldMore, null, tint = Color.White, modifier = Modifier.size(20.dp))
                    }
                }
            }
            if (!dockAwayForToday) OwnMethod { Box((if (geometry.horizontalDock) (if (hinge?.active == true && hinge.vertical)
                    // Half folded like a book: the bar sits centered on the trailing half, off the hinge.
                    Modifier.align(Alignment.BottomEnd).padding(end = ((contentWidth / 2 - dockBarWidthShown) / 2).coerceAtLeast(0.dp))
                else if (geometry.dockBesideRail)
                    // Centered under the grid, which sits beside the status Side Bar.
                    Modifier.align(if (state.leftHanded) Alignment.BottomEnd else Alignment.BottomStart)
                        .padding(start = if (state.leftHanded) 0.dp else ((pagerWidth + FolioSpace.LARGE.dp - dockBarWidthShown) / 2).coerceAtLeast(0.dp),
                            end = if (state.leftHanded) ((pagerWidth + FolioSpace.LARGE.dp - dockBarWidthShown) / 2).coerceAtLeast(0.dp) else 0.dp)
                    else Modifier.align(Alignment.BottomCenter))
                    .padding(bottom = controlsSpace + FolioSpace.SMALL.dp + caseFitInset)
                    .width(dockBarWidthShown).height(geometry.dockBarHeight.dp)
                else Modifier.align(railTop(state.leftHanded)).railEdge(state.leftHanded, 12.dp + caseFitInset).offset(y = dockTopShown.dp)
                    .width(preset.dockWidth.dp).height(dockRailHeightShown.dp)).graphicsLayer {
                    translationX = dockShake.value * this.density
                    if (dockStepsAsideForToday) {
                        // Read here, not in composition, so following the swipe doesn't recompose the screen.
                        val towardToday = (1f - nativePager.currentPage - nativePager.currentPageOffsetFraction).coerceIn(0f, 1f)
                        alpha = 1f - towardToday
                        translationY = towardToday * size.height * .6f
                    }
                    // Composite the stationary dock independently of the shared pager layer (not while magnifying: it would clip).
                    compositingStrategy = if (dockSlide != null) androidx.compose.ui.graphics.CompositingStrategy.Auto
                        else androidx.compose.ui.graphics.CompositingStrategy.Offscreen
                }.testTag("dock")) {
                // The glass is a layer of its own, so it can grow with Harborline's swell while the icons keep their places.
                Box(Modifier.matchParentSize().dockGrown(geometry.horizontalDock) { dockSlide?.swollen }
                    .background(liquidGlassFill(LiquidSurface.DOCK) ?: Glass.copy(alpha = state.statusStyle.railGlass), RoundedCornerShape(FolioRadius.RAIL.dp))
                    .liquidGlassRim(LiquidSurface.DOCK, FolioRadius.RAIL * androidx.compose.ui.platform.LocalDensity.current.density)
                    .border(1.dp, LocalGlassLook.current.outlineColor, RoundedCornerShape(FolioRadius.RAIL.dp)))
                Column(if (geometry.horizontalDock) (if (dockBarScrolls) Modifier.fillMaxHeight().horizontalEdgeFade(dockBarScroll).horizontalScroll(dockBarScroll) else Modifier.fillMaxSize()).padding(horizontal = FolioSpace.SMALL.dp) else Modifier.padding(vertical = FolioSpace.SMALL.dp)
                    // Scrolling cuts off what is outside its box, so a dock with all its apps in view does without while its icons can swell.
                    .then(if (dockSlide != null && dockSlideGrows) Modifier else Modifier.edgeFade(dockScroll).verticalScroll(dockScroll))) {
                    HapticSurfaceHost(HapticSurface.DOCK, state.hapticOff) { DockRefuseTick(blockedDock); DockAppColumn(if (geometry.horizontalDock) shownDock else shownDock.take(geometry.dockShownSlots), if (geometry.horizontalDock) previewLayout.dock else previewLayout.dock.take(geometry.dockShownSlots), appsById, dockPitchShown,
                        geometry.dockIcon, drag, insertionTarget,
                        onLaunch = onLaunchFrom, onChoose = { dockSlot = it; sheet = "dock" },
                        slide = dockSlide, slideTakesTouch = dockSlideGrows, magnifyTick = TweakOptions.on(state.tweakOptions, "dockMagnify", "tick"),
                        letGoOpens = TweakOptions.on(state.tweakOptions, "dockMagnify", "letGo"),
                        leftHanded = state.leftHanded, horizontal = geometry.horizontalDock) }
                }
                if (dockSlide != null && dockSlideGrows && TweakOptions.on(state.tweakOptions, "dockMagnify", "name")) DockNameBubble(dockSlide,
                    previewLayout.dock.map { id -> id?.let(appsById::get)?.label }, geometry.dockIcon, if (geometry.horizontalDock) geometry.dockBarHeight else preset.dockWidth,
                    geometry.horizontalDock, state.leftHanded)
            } }
            // Unfolded, the pager carries the extra left page beside Home, so a row centred on the whole pager lands
            // over that page's widgets rather than under the Home it belongs to (reported 20 Sep 2026). The extra
            // page's width is held out of the row, leaving it centred on Home on both screens.
            val besideHome = if (geometry.expanded) panelWidth.coerceAtLeast(0.dp) else 0.dp
            // The strip's height with its usual contents, kept while Discover swaps them out so Home's rows never shift.
            var normalStripHeight by remember { mutableStateOf(FolioTouch.MIN.dp) }
            OwnMethod { Column(Modifier.align(if (state.leftHanded) Alignment.BottomEnd else Alignment.BottomStart).width(pagerWidth)
                .onSizeChanged { bottomControlsHeight = with(density) { it.height.toDp() } }
                // In edit mode the page is pushed down for the bar, so these controls drop a little to stay clear of the last row.
                // Not on a window whose page scrolls: the last row is reached by scrolling, and a dropped shelf would run into the
                // system gesture bar and sit under a widget's remove badge.
                .offset(y = animateDpAsState(if (!homeEdit.active || geometry.controlShelf) 0.dp else if (geometry.expanded) JIGGLE_BAR_CONTROLS_DROP else JIGGLE_BAR_CONTROLS_DROP_FOLDED, label = "controls drop").value)
                .padding(start = if (state.leftHanded) 0.dp else besideHome + FolioSpace.LARGE.dp,
                    end = if (state.leftHanded) besideHome + FolioSpace.LARGE.dp else 0.dp, bottom = FolioSpace.SNUG.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (!isDefaultHome && !homeEdit.active && !drag.active) PreviewBar(onUseAsHome = { sheet = ""; onMakeDefault() },
                    onExit = { launcherActivity.moveTaskToBack(true) })
                // A page that scrolls runs under these controls, so on such a window they rest on a glass shelf tinted against Home's
                // ink (a dark tint under white icons, a light one under dark icons): they stay readable over any widget or wallpaper
                // without a blur, and the shelf's strength follows the Glass setting.
                val shelfInk = LocalHomeInk.current
                val shelfGlass = LocalGlassLook.current
                Row(if (!geometry.controlShelf || stripOnDiscover != DiscoverStrip.NORMAL) Modifier else Modifier.testTag("control-shelf")
                    .background(if (shelfInk.dark) Color.White.copy(alpha = (shelfGlass.widget * 2.4f).coerceAtMost(.68f))
                        else Color.Black.copy(alpha = (shelfGlass.widget * 2.6f).coerceAtMost(.68f)), CircleShape)
                    .border(1.dp, shelfGlass.outlineColor, CircleShape).padding(horizontal = FolioSpace.SMALL.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                    // On Google Discover the Discover button, the page list and the library button give way to one Back to Home
                    // control (or nothing, where the rail has it); the swap fades with the page, and snaps under Reduce Motion.
                    val reduceStripMotion = LocalReduceMotion.current
                    androidx.compose.animation.AnimatedContent(stripOnDiscover, label = "discover strip",
                        transitionSpec = {
                            androidx.compose.animation.fadeIn(FolioMotion.fadeInSpec(reduceStripMotion)) togetherWith
                                androidx.compose.animation.fadeOut(FolioMotion.fadeOutSpec(reduceStripMotion)) using
                                androidx.compose.animation.SizeTransform(clip = false) { _, _ -> androidx.compose.animation.core.snap() }
                        }, contentAlignment = Alignment.Center) { stripMode ->
                    if (stripMode != DiscoverStrip.NORMAL) Box(Modifier.height(normalStripHeight).widthIn(min = FolioTouch.MIN.dp), contentAlignment = Alignment.Center) {
                        if (stripMode == DiscoverStrip.HOME) IconButton(onClick = { scope.launch { pager.animateScrollToPage(0) } },
                            Modifier.size(FolioTouch.MIN.dp).testTag("discover-strip-home")) {
                            Icon(Icons.Rounded.ArrowForward, stringResource(R.string.back_to_home), tint = LocalHomeInk.current.primary.copy(alpha = .65f),
                                modifier = Modifier.size(geometry.controlGlyph.dp))
                        }
                    } else Row(Modifier.onSizeChanged { if (it.height > 0) normalStripHeight = with(density) { it.height.toDp() } },
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                            // Only when there is a page to the left of Home: with Today View and Discover both off, the
                            // button led nowhere (reported on r/GalaxyFold, 18 Sep 2026).
                            if (!drag.active && (firstHome > 0 || discoverMode)) IconButton(onClick = openDiscover, Modifier.size(FolioTouch.MIN.dp).testTag("discover-page-link")) {
                                Icon(Icons.Rounded.Explore, stringResource(R.string.discover), tint = LocalHomeInk.current.primary.copy(alpha = .65f), modifier = Modifier.size(geometry.controlGlyph.dp))
                            }
                            // iOS: a "Search" capsule where the page dots are; the dots come back while paging or editing.
                            // iOS: drag sideways along the Search pill or the dots to scrub through Home pages, a tick per page.
                            var scrubbing by remember { mutableStateOf(false) }
                            val scrubStep = with(density) { 34.dp.toPx() }
                            // Home is at rest on a page: the strip shows the Search button, nothing, or the dots, as chosen. Away from
                            // rest the dots always show, so there is always a way to tell where you are.
                            val atRest = !homeEdit.active && !drag.active && !scrubbing &&
                                !nativePager.isScrollInProgress && pager.currentPage in 0 until homePages
                            val nothingOpen = rememberGateOpen(FeatureGate.HOME_STRIP_NOTHING)
                            val stripNow = stripView(state.homeStrip, atRest, nothingOpen)
                            androidx.compose.animation.AnimatedContent(stripNow, label = "search pill",
                                // Cover screen only: unfolded, Home already shows two pages side by side.
                                modifier = if (geometry.expanded || homePages < 2 || !state.pageScrub) Modifier else Modifier.onGloballyPositioned { scrubberBounds = it.boundsInRoot() }.pointerInput(homePages) {
                                    var startPage = 0
                                    var travel = 0f
                                    detectHorizontalDragGestures(
                                        onDragStart = { scrubbing = true; travel = 0f; startPage = pager.currentPage.coerceIn(0, homePages - 1) },
                                        onDragEnd = { scrubbing = false }, onDragCancel = { scrubbing = false },
                                    ) { change, amount ->
                                        change.consume()
                                        travel += amount
                                        val page = (startPage + (travel / scrubStep).roundToInt()).coerceIn(0, homePages - 1)
                                        if (page != pager.currentPage) {
                                            haptic.perform(FolioHaptic.Step)
                                            scope.launch { pager.scrollToPage(page) }
                                        }
                                    }
                                }.description(R.string.page_scrubber),
                                transitionSpec = { androidx.compose.animation.fadeIn(FolioMotion.fadeInSpec(reduceStripMotion)) togetherWith
                                    androidx.compose.animation.fadeOut(FolioMotion.fadeOutSpec(reduceStripMotion)) },
                                contentAlignment = Alignment.Center) { view ->
                                if (view == StripView.PILL) HomeSearchPill { if (!state.googleSearch || !onGoogleSearch(null)) launcherActivity.openSpotlight() }
                                // Nothing at rest, but the strip keeps its height and width so Home never shifts and dragging
                                // along it still moves between pages.
                                else if (view == StripView.EMPTY) Box(Modifier.height(FolioTouch.MIN.dp).widthIn(min = 120.dp))
                                // iOS's page control: the dots stay small and the strip around them takes the tap, so a
                                // finger has 48 dp of height without the dots spacing apart (A11Y-1).
                                else Box(Modifier.height(FolioTouch.MIN.dp), contentAlignment = Alignment.Center) {
                                    // With the new motion on, the active dot is a worm drawn over the resting dots: it stretches toward the next
                                    // page as the finger moves, read when drawing so a swipe recomposes nothing. Off, or with Reduce Motion, it is the dot it was.
                                    val dotWorm = FolioMotion.v2 && !LocalReduceMotion.current && visibleHomePages <= 6
                                    val dotDensity = LocalDensity.current
                                    val dotInk = LocalHomeInk.current
                                    Row(Modifier.heightIn(min = 30.dp).background(if (scrubbing) Color.White.copy(alpha = .18f) else Color.Transparent, CircleShape)
                                        .then(if (dotWorm) Modifier.dotWorm({ pager.position }, homePages, dotInk.primary, with(dotDensity) { 28.dp.toPx() },
                                            with(dotDensity) { (if (scrubbing) FolioSpace.SNUG.dp else 0.dp).toPx() }, with(dotDensity) { 3.dp.toPx() }) else Modifier)
                                        .padding(horizontal = if (scrubbing) FolioSpace.SNUG.dp else 0.dp), verticalAlignment = Alignment.CenterVertically) {
                                    if (visibleHomePages <= 6) repeat(visibleHomePages) { index ->
                                        Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                                            if (index == homePages) Icon(Icons.Rounded.Add, null, tint = dotInk.primary, modifier = Modifier.size(14.dp))
                                            else if (dotWorm) Box(Modifier.size(4.dp).background(dotInk.faint, CircleShape))
                                            else Box(Modifier.size(if (index == pager.currentPage) 6.dp else 4.dp).background(if (index == pager.currentPage) LocalHomeInk.current.primary else LocalHomeInk.current.faint, CircleShape))
                                        }
                                    } else {
                                        // Seven pages or more show "3 / 8" instead of dots, with no slice to press: the counter opens the Page overview
                                        // on a tap (the way to find a page among many) and, like the dots, starts editing or opens it on a long press.
                                        val counterLabel = stringResource(R.string.page_overview)
                                        Box(Modifier.heightIn(min = FolioTouch.MIN.dp).padding(horizontal = FolioSpace.SMALL.dp)
                                            .combinedClickable(role = Role.Button, onClickLabel = counterLabel, onClick = { haptic.perform(FolioHaptic.Step); openPageOverview() },
                                                onLongClickLabel = counterLabel, onLongClick = {
                                                    haptic.perform(FolioHaptic.PickedUp)
                                                    if (homeEdit.active || focusLock?.mode != null) openPageOverview() else homeEdit.start()
                                                })
                                            .testTag("home-page-counter"), contentAlignment = Alignment.Center) {
                                            Text(pageOfPages(minOf(pager.currentPage + 1, homePages), homePages), color = dotInk.primary, fontSize = FolioType.GROUP_LABEL.sp)
                                        }
                                    }
                                    }
                                    // The taps live here, a slice per dot, the full height of the strip. Each slice keeps its
                                    // own name, so TalkBack still reads and activates one page at a time.
                                    if (visibleHomePages <= 6) Row(Modifier.matchParentSize()
                                        .padding(horizontal = if (scrubbing) FolioSpace.SNUG.dp else 0.dp)) {
                                        repeat(visibleHomePages) { index ->
                                            val dotLabel = if (index == homePages) stringResource(R.string.new_home_page) else stringResource(R.string.home_page, index + 1)
                                            Box(Modifier.width(28.dp).fillMaxHeight()
                                                .combinedClickable(
                                                    role = Role.Button,
                                                    onClickLabel = dotLabel,
                                                    onClick = {
                                                        if (index == pager.currentPage && index > 0) {
                                                            haptic.perform(FolioHaptic.Step)
                                                            scope.launch { pager.animateScrollToPage(0) }
                                                        } else {
                                                            scope.launch { pager.animateScrollToPage(index) }
                                                        }
                                                    },
                                                    onLongClickLabel = stringResource(R.string.page_overview),
                                                    onLongClick = {
                                                        // Already jiggling, a long press here did nothing; now it opens the Page overview.
                                                        haptic.perform(FolioHaptic.PickedUp)
                                                        if (homeEdit.active || focusLock?.mode != null) openPageOverview() else homeEdit.start()
                                                    }
                                                )
                                                .semantics { contentDescription = dotLabel }.testTag("home-page-dot-$index"))
                                        }
                                    }
                                }
                            }
                            IconButton(onClick = openLibrary, Modifier.size(FolioTouch.MIN.dp).testTag("library-page-link")) {
                                Icon(Icons.AutoMirrored.Rounded.FormatListBulleted, stringResource(R.string.all_apps_page), tint = LocalHomeInk.current.primary.copy(alpha = if (pager.currentPage == homePages) 1f else .6f), modifier = Modifier.size(geometry.controlGlyph.dp))
                            }
                    } }
                }
            } }
            // The Undo pill is a passing offer: it fades after a few seconds. Undo stays in the edit bar, the rail and Home's menu.
            var undoPillShown by remember { mutableStateOf(false) }
            LaunchedEffect(state.editRevision, state.canUndoEdit) {
                undoPillShown = state.canUndoEdit
                if (state.canUndoEdit) { kotlinx.coroutines.delay(UNDO_PILL_MS); undoPillShown = false }
            }
            androidx.compose.animation.AnimatedVisibility(
                visible = undoPillShown && state.canUndoEdit && sheet.isEmpty() && !drag.active,
                // Above the dock when it runs along the bottom, not on top of its icons.
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = bottomControlsHeight + FolioSpace.COMFY.dp +
                    (if (geometry.horizontalDock && !geometry.dockBesideRail) (geometry.dockBarHeight + 8f).dp else 0.dp)),
                // Settle in, Firm out; Reduce Motion fades in place with no slide (DYN-6, DYN-11).
                enter = if (LocalReduceMotion.current) androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(FolioMotion.FADE_MS))
                    else androidx.compose.animation.fadeIn(FolioMotion.spring(FolioMotion.Settle)) +
                        androidx.compose.animation.slideInVertically(FolioMotion.spring(FolioMotion.Settle, androidx.compose.ui.unit.IntOffset(1, 1))) { it / 2 },
                exit = if (LocalReduceMotion.current) androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(FolioMotion.FADE_MS))
                    else androidx.compose.animation.fadeOut(FolioMotion.spring(FolioMotion.Firm)) +
                        androidx.compose.animation.slideOutVertically(FolioMotion.spring(FolioMotion.Firm, androidx.compose.ui.unit.IntOffset(1, 1))) { it / 2 }
            ) {
                androidx.compose.material3.Surface(
                    onClick = {
                        haptic.perform(FolioHaptic.Commit)
                        model.undoEdit()
                    },
                    shape = CircleShape,
                    color = FolioColors.PopoverSurface.copy(alpha = .95f),
                    border = FolioGlass.edge,
                    shadowElevation = 8.dp
                ) {
                    Row(
                        Modifier.padding(horizontal = FolioSpace.COMFY.dp, vertical = FolioSpace.SMALL.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(FolioSpace.SMALL.dp)
                    ) {
                        undoNoteLabel(undoNote, state.editRevision)?.let { what ->
                            Text(stringResource(what) + " ·", color = Color.White.copy(alpha = .85f), fontSize = FolioType.CAPTION.sp,
                                modifier = Modifier.testTag("undo-pill-note"))
                        }
                        Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = null, tint = LocalAccent.current.ink, modifier = Modifier.size(16.dp))
                        Text(stringResource(R.string.undo), color = Color.White, fontSize = FolioType.CAPTION.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            // Unfolded, a camera off the middle puts the island pill over the far page's edit pills: Done then sits to the right of the pill and
            // the other pills to its left. Judged from where the pill is and where the bar's pills run, not from the layout that results.
            val barRightPx = with(density) { pagerWidth.toPx() - FolioSpace.COMFY.dp.toPx() }
            val barSpanPx = with(density) { JIGGLE_BAR_SPAN.toPx() * LocalDensity.current.fontScale.coerceAtLeast(1f) }
            val barAroundIsland = geometry.expanded && state.island && homeEdit.active && !state.leftHanded && IslandFootprint.shown &&
                IslandFootprint.rightPx > barRightPx - barSpanPx && IslandFootprint.leftPx < barRightPx
            // The lift is as much as the strip above the bar allows, up to JIGGLE_BAR_LIFT: the pills' drawn top sits ~10 dp inside the bar's
            // box, and keeps 4 dp from the window's top edge. A short, wide window has no strip, so its bar stays on screen and Home gives
            // way for what the lift falls short by (HomePagePane reads it from here).
            val barStripDp = if (barBoxTopPx < 0f) JIGGLE_BAR_LIFT else with(density) { barBoxTopPx.toDp() } + 6.dp
            SideEffect { homeEdit.barLift = barStripDp.coerceIn(0.dp, JIGGLE_BAR_LIFT) }
            // On the same terms as the room Home makes for it: a carry that starts edit mode brings the bar at the drop, not over the top row.
            var editBar by remember { mutableStateOf(homeEdit.active) }
            editBar = editBarShown(editBar, homeEdit.active, drag.active)
            androidx.compose.animation.AnimatedVisibility(editBar && sheet.isEmpty(),
                // At the top in every posture, as on iOS, clear of the Dynamic Island. Unfolded it used to sit at the bottom beside
                // the page dots and the Library button, where Edit, Undo and Redo crowded them. Unfolded, the pills gather at the
                // pager's far end, away from the island at the middle of the top edge.
                Modifier.align(if (state.leftHanded) Alignment.TopEnd else Alignment.TopStart).then(if (barAroundIsland) Modifier.fillMaxWidth() else Modifier.width(pagerWidth))
                    .onGloballyPositioned { barBoxTopPx = it.positionInWindow().y }
                    .then(if (geometry.expanded) Modifier.offset(y = -homeEdit.barLift) else Modifier),
                enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.slideInVertically { -it / 2 },
                exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.slideOutVertically { -it / 2 }) {
                val barTop = if (state.island && !geometry.expanded) JIGGLE_BAR_ISLAND_GAP else FolioSpace.HAIR.dp
                // A narrow window (a flip's cover screen is about 360 dp wide, less the Side Bar) cannot hold Add, Edit, Undo, Redo and Done in
                // one row: Done was squeezed into a column of single letters. The pills wrap to a second row there instead, and Home gives
                // way for the height (the bar's own height beyond one row of pills, measured here and read by HomeWorkspace).
                // Before wrapping, a narrow bar tries a compact form: Done as the round check the Side Bar uses for it and slim side margins,
                // so on a flip's cover all five fit one row and Home's last row isn't pushed under the controls (25 Dec 2026). Wider text
                // (a longer word for Edit, larger font) still wraps as before. Home makes no room for a wrap the compact form is about to undo.
                var compactBar by remember(pagerWidth, geometry.expanded, barAroundIsland) { mutableStateOf(false) }
                val barSide = if (compactBar) FolioSpace.HAIR.dp else FolioSpace.COMFY.dp
                val barModifier = Modifier.fillMaxWidth().padding(start = barSide, end = barSide, top = barTop)
                    .onGloballyPositioned {
                        val extra = (with(density) { it.size.height.toDp() } - barTop - JIGGLE_BAR_ROW).coerceAtLeast(0.dp)
                        if (extra > 0.dp && !compactBar && !geometry.expanded && !barAroundIsland) compactBar = true
                        else homeEdit.barExtra = extra
                    }
                    .testTag("jiggle-bar")
                run {
                    val editPage = pager.currentPage.coerceIn(0, homePages - 1)
                    // Folded, the Side Bar carries Add and Done in edit mode (whenever the status rail is on), so the bar keeps only Edit
                    // rather than showing each of them twice. Unfolded the rail is tall with the dock and its drag handle, so Add and Done
                    // join Edit in the bar at the top and the rail keeps nothing at its foot to overlap.
                    val railHasControls = editControlsOnRail
                    val addPill: @Composable () -> Unit = {
                        if (!railHasControls) JigglePill("", Icons.Rounded.Add, description = stringResource(R.string.add_widget)) {
                            picker.slot = model.nextWidgetSlot(); picker.targetIndex = homeCellIndex(editPage, 0); picker.anyApp(); picker.profileSerial = null; sheet = "widgets"
                        }
                    }
                    // Back and forward beside Edit, as on Apple's: take the last change back, or put it back again. Dimmed when there is nothing to do.
                    // In the narrow strip beside the page there is no width for them in the row, so they stand under Edit instead.
                    val stepsBesideEdit = !jiggleBarBesideGrid(geometry.horizontalDock, geometry.dockBesideRail, geometry.homeWidth, geometry.gridWidth, LocalDensity.current.fontScale)
                    val editPill: @Composable () -> Unit = {
                        JigglePill(stringResource(R.string.edit), modifier = Modifier.onGloballyPositioned { editPillBounds = it.boundsInWindow().roundToIntRect() }) {
                            overlays.emptyCell = homeEdit.lastEmptyIndex?.takeIf { homeCellPage(it) == editPage } ?: homeCellIndex(editPage, 0)
                            editMenuOpens++
                        }
                    }
                    val stepPills: @Composable () -> Unit = {
                        JigglePill("", Icons.AutoMirrored.Rounded.Undo, description = stringResource(R.string.undo), enabled = state.canUndoEdit) {
                            haptic.perform(FolioHaptic.Commit); model.undoEdit()
                        }
                        JigglePill("", Icons.AutoMirrored.Rounded.Redo, description = stringResource(R.string.redo), enabled = model.canRedoEdit(state.layout)) {
                            haptic.perform(FolioHaptic.Commit); model.redoEdit()
                        }
                    }
                    val donePill: @Composable () -> Unit = {
                        if (!railHasControls) JigglePill(if (compactBar) "" else stringResource(R.string.done), if (compactBar) Icons.Rounded.Check else null,
                            description = stringResource(R.string.done), emphasized = true) { haptic.perform(FolioHaptic.Commit); homeEdit.stop() }
                    }
                    if (barAroundIsland) Row(barModifier, verticalAlignment = Alignment.CenterVertically) {
                        // The pills to the left of the island end beside it, and Done starts beside its far edge, or joins them when an
                        // open card leaves no room for it there.
                        val gap = JIGGLE_BAR_ISLAND_SIDE_GAP
                        val leftRoom = with(density) { (IslandFootprint.leftPx - FolioSpace.COMFY.dp.toPx()).toDp() } - gap
                        val doneRight = with(density) { doneFitsRightOfIsland((contentWidth - FolioSpace.COMFY.dp).toPx(), IslandFootprint.rightPx,
                            gap.toPx(), JIGGLE_DONE_PILL_MIN.toPx() * fontScale.coerceAtLeast(1f)) }
                        Box(Modifier.width(leftRoom.coerceAtLeast(0.dp)), contentAlignment = Alignment.CenterEnd) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FolioSpace.SMALL.dp)) {
                                addPill()
                                if (stepsBesideEdit) { editPill(); stepPills() }
                                else Column { editPill(); Row { stepPills() } }
                                if (!doneRight) donePill()
                            }
                        }
                        if (doneRight) {
                            Spacer(Modifier.width(with(density) { (IslandFootprint.rightPx - IslandFootprint.leftPx).toDp() } + gap * 2))
                            donePill()
                        }
                    } else FlowRow(barModifier,
                        horizontalArrangement = if (geometry.expanded) Arrangement.spacedBy(FolioSpace.SMALL.dp, Alignment.End) else Arrangement.Start,
                        itemVerticalAlignment = Alignment.CenterVertically) {
                        addPill()
                        if (stepsBesideEdit) { editPill(); stepPills() }
                        else Column { editPill(); Row { stepPills() } }
                        // Unfolded, keep all three together at the top right instead of spread across two pages.
                        if (!geometry.expanded) Spacer(Modifier.weight(1f))
                        donePill()
                    }
                }
            }
            if (!inLibrary && !drag.active) OwnMethod { Column(Modifier.align(railBottom(state.leftHanded)).railEdge(state.leftHanded, 12.dp + caseFitInset).padding(bottom = FolioSpace.SNUG.dp)
                .width(preset.dockWidth.dp).onGloballyPositioned {
                    val bounds = it.boundsInWindow()
                    if (bounds != discoverRailBounds.value) { discoverRailBounds.value = bounds; prepareDiscoverFrame() }
                }, horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(FolioSpace.SMALL.dp)) {
                val controlSize = dockIconSize(geometry.iconSize).dp
                if (homeEdit.active && editControlsOnRail) {
                    CircleControl(Icons.Rounded.Add, stringResource(R.string.add_widget), "rail-add-widget", controlSize) {
                        val editPage = pager.currentPage.coerceIn(0, homePages - 1)
                        picker.slot = model.nextWidgetSlot()
                        picker.targetIndex = homeCellIndex(editPage, 0)
                        picker.anyApp()
                        picker.profileSerial = null
                        sheet = "widgets"
                    }
                    // Undo and Redo live in the top bar. A third rail button used to appear after the first change and push Add
                    // up over the dock (seen on the Fold's cover screen).
                    CircleControl(Icons.Rounded.Check, stringResource(R.string.done), "rail-done", controlSize) {
                        haptic.perform(FolioHaptic.Commit)
                        homeEdit.stop()
                    }
                } else if (!(homeEdit.active && geometry.expanded)) {
                    if (pager.currentPage == -1) CircleControl(Icons.Rounded.ArrowForward, stringResource(R.string.back_to_home), "discover-home", controlSize) { scope.launch { pager.animateScrollToPage(0) } }
                    val searchBounds = remember { android.graphics.Rect() }
                    if (!state.searchPill || pager.currentPage !in 0 until homePages) Box(Modifier.onGloballyPositioned { searchBounds.set(it.boundsInWindow().toAndroidBounds()) }) {
                        CircleControl(Icons.Rounded.Search, if (state.googleSearch) stringResource(R.string.search_google) else stringResource(R.string.search_apps), "search", controlSize) {
                            if (!state.googleSearch || !onGoogleSearch(searchBounds)) launcherActivity.openSpotlight()
                        }
                    }
                }
            } }
            if (sheet.isNotEmpty() && sheet != "widgets" && sheet != "widgetActions") OwnMethod {
                val activeCustomizationPage = if (sheet == "settings:wallpaper") CustomizationPage.WALLPAPER else customizationPage
                ModalBottomSheet(onDismissRequest = {
                    sheet = ""; picker.packageName = null; picker.exactTarget = false
                }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                    properties = ModalBottomSheetProperties(shouldDismissOnBackPress = false),
                    containerColor = MaterialTheme.colorScheme.surface, fullScreen = sheet.startsWith("settings") || sheet == "market") {
                    // Settings answers Back first while it's past its top page, here and in the Market's Settings tab
                    // (CustomizationSheet); whatever reaches the sheet closes it.
                    // With New motion, closing with Back or Done plays the page's or sheet's exit first.
                    val sheetExit = LocalOverlayExit.current
                    ModalDialogBackHandler {
                        sheetExit.closeWithExit { sheet = ""; picker.packageName = null; picker.exactTarget = false }
                    }
                    when (sheet) {
                        "dock" -> AppPicker(pickerApps(state), dockSlot,
                            onSelect = {
                                if (canPlaceInDock(state.layout, it.id, model.dockCapacity)) {
                                    model.applyDrop(it.id, DropTarget.Dock(dockSlot)); sheet = ""
                                }
                            },
                            onClear = { model.removePlacement(DropTarget.Dock(dockSlot)) },
                            onLongClick = { overlays.menu = it.id; sheet = "" },
                            canSelect = { canPlaceInDock(state.layout, it.id, model.dockCapacity) }, refusal = { dockRefusal(state.layout, it.id, model.dockCapacity) },
                            blockedHint = if (state.dock.none { it == null } && state.dock.size >= model.dockCapacity) stringResource(R.string.dock_full_move_an_app_out_first) else null)
                        "pins" -> Column(Modifier.fillMaxHeight(.9f).imePadding()) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = FolioSpace.XL.dp), horizontalArrangement = Arrangement.End) {
                                TextButton(onClick = { sheetExit.closeWithExit { sheet = "" } }) { Text(stringResource(R.string.done)) }
                            }
                            AppLibrary(state, pinQuery, { pinQuery = it }, onLaunch, model::setPinned,
                                onActions = { overlays.menu = it.id; sheet = "" }, editing = true, modifier = Modifier.weight(1f).fillMaxWidth(),
                                onTurnOnWork = { model.turnOnWork(it) })
                        }
                        "settings", "settings:wallpaper", "market" -> {
                          val settingsSheet: @Composable (String) -> Unit = { host ->
                            CompositionLocalProvider(LocalPreviewPage provides pager.currentPage.coerceIn(0, homePages - 1)) {
                            HapticSurfaceHost(HapticSurface.CONTROLS, state.hapticOff) { CustomizationSheet(LocalSettingsLook.current ?: state, wide, model, initiallyUpright = layoutScreen == LayoutScreen.INNER_UPRIGHT, isDefaultHome = isDefaultHome,
                            page = activeCustomizationPage, onPage = { customizationPage = it; sheet = host },
                            onMakeDefault = { sheet = ""; onMakeDefault() },
                            onClose = { sheetExit.closeWithExit { sheet = "" } }, onEditPins = { sheet = "pins" },
                            // Settings > Control Center > Edit controls: Settings closes and Control Center opens in edit mode.
                            onEditControlCenter = { sheet = ""; CcEditRequest.request(); launcherActivity.openSystemShade(ShadePanel.QUICK_SETTINGS) },
                            onCustomizeLiquidGlass = { sheet = ""; liquidGlassSheet = true },
                            onWidget = { picker.slot = it; picker.anyApp(); sheet = "widgets" },
                            onAddWidget = { page -> picker.slot = model.nextWidgetSlot(); picker.targetIndex = page * HOME_CELLS; picker.anyApp(); sheet = "widgets" },
                            onRemoveWidget = widgets::remove,
                            onExportLayout = { sheet = ""; launcherActivity.backups.startExport() },
                            onSaveLayoutToFolder = { launcherActivity.backups.saveToFolioFolder(it) },
                            onImportLayout = { sheet = ""; launcherActivity.backups.startImport() },
                            onImportNova = { sheet = ""; launcherActivity.backups.startNovaImport() },
                            appearance = appearance, onAppearanceMode = onAppearanceMode, onAppearanceAccent = onAppearanceAccent,
                            onAppearanceManual = onAppearanceManual, onAppearanceDeviceLocation = onAppearanceDeviceLocation,
                            onAppearanceClear = onAppearanceClear,
                            onShadeSetup = { sheet = ""; onShadeSetup() },
                            onShowWelcome = { sheet = ""; onShowWelcome() },
                            onShowWhatsNew = { sheet = ""; onShowWhatsNew() },
                            backgrounds = launcherActivity.backgrounds,
                            onOpenMarket = { if (sheet != "market") marketFromSettings = true; customizationPage = CustomizationPage.OVERVIEW; sheet = "market" },
                            onWallpaperPreview = { sheet = ""; onWallpaperPreview() }, homePage = pager.currentPage.coerceIn(0, homePages - 1)) }
                            }
                          }
                          if (sheet == "market") {
                              // Added before the Market, so the Market's own pages and its Settings tab answer Back first.
                              ModalDialogBackHandler(enabled = marketBackTarget(marketFromSettings) != null) {
                                  marketBackTarget(marketFromSettings)?.let { customizationPage = it; sheet = "settings" }
                              }
                              // The Market lives here, so its Settings tab is Folio's own Settings rather than a jump.
                              MarketScreen(marketSession, state.installedTweaks, onClose = { sheetExit.closeWithExit { sheet = "" } },
                                  settingsContent = { settingsSheet("market") })
                          } else {
                              settingsSheet("settings")
                          }
                        }
                        "expandedWidget" -> model.placement(picker.slot)?.let { placement ->
                            ExpandedWidgetPreview(placement, deviceStatus, onClose = { sheet = "" })
                        }
                    }
                }
            }
            // The widget's hold menu: a popover beside the widget, not a sheet (WidgetContextMenu).
            if (sheet == "widgetActions") OwnMethod {
                model.placement(picker.slot)?.let { placement ->
                    val gridSizing = homeWidgetGrid(geometry, pageRows(placement.page).coerceAtLeast(visibleRows))
                    val constraints = widgets.manager.getAppWidgetInfo(placement.id)?.let { widgets.sizing(it, gridSizing) } ?: builtinWidgetConstraints(placement.id)
                    WidgetContextMenu(placement, constraints, rows = pageRows(placement.page),
                        stackCards = model.stackCards(placement.slot), stackLabel = { widgetLabel(launcherActivity, it, widgets, swappedApps) },
                        stackRotate = state.stackRotate, onStackRotate = model::setStackRotate,
                        onAddToStack = {
                            picker.stackSlot = placement.slot; picker.slot = placement.slot
                            picker.anyApp(); sheet = "widgets"
                        },
                        onRemoveFromStack = { model.removeFromStack(placement.slot, it) },
                        onShowFirstInStack = { model.showFirstInStack(placement.slot, it) },
                        canConfigure = widgets.canReconfigure(placement.id),
                        onConfigure = { widgets.reconfigure(placement.id); sheet = "" },
                        isValid = { x, y -> (x == placement.spanX && y == placement.spanY) || resizeWidgetMakingRoom(state.layout, picker.slot, x, y, homeAppRows) != state.layout },
                        onResize = { x, y ->
                            if (model.resizeWidget(picker.slot, x, y)) undoNote = UndoNote(model.state.value.editRevision, R.string.widget_resized)
                        },
                        onStartResize = { x, y ->
                            resize.start(picker.slot, x, y, constraints)
                            sheet = ""
                        },
                        onMoveToPage = { page ->
                            (0 until HOME_CELLS).firstOrNull { local ->
                                widgetCandidate(state.layout, placement.slot, page * HOME_CELLS + local,
                                    placement.spanX, placement.spanY, visibleRows) != null
                            }?.let { model.moveWidgetTo(placement.slot, page * HOME_CELLS + it) } == true
                        }, homePages = homePages,
                        onReplace = {
                            picker.packageName = null
                            picker.profileSerial = widgets.manager.getAppWidgetInfo(placement.id)?.profile?.let {
                                launcherActivity.getSystemService(UserManager::class.java).getSerialNumberForUser(it)
                            }?.takeIf { it >= 0 }
                            picker.exactTarget = false; sheet = "widgets"
                        },
                        onRemove = { widgets.remove(picker.slot); sheet = "" },
                        onClose = { sheet = "" },
                        onEditHome = { sheet = ""; haptic.perform(FolioHaptic.PickedUp); homeEdit.start() },
                        onCustomize = if (placement.id == BIG_CLOCK_WIDGET && clockCustomize) {{ clockEditSlot = placement.slot; sheet = "" }}
                            else if (placement.id == PHOTO_WIDGET) {{ PhotoWidgetBus.requestOptions(); sheet = "" }} else null,
                        onRemovePhoto = if (placement.id == PHOTO_WIDGET && PhotoWidgetStore.load(launcherActivity).uris.isNotEmpty()) {{ PhotoWidgetBus.removeCurrent(launcherActivity); sheet = "" }} else null,
                        onWeatherRefresh = if (placement.id == WEATHER_WIDGET) {{ WeatherRepository.requestRefresh(); sheet = "" }} else null,
                        onPlace = if (placement.id == BIG_CLOCK_WIDGET && clockCustomize && !geometry.splitColumns && !(hinge?.let { it.active && !it.vertical } ?: false)) {{ placeSlot = placement.slot; sheet = "" }} else null,
                        onExpand = if (placement.id in BACKUP_BUILTIN_WIDGETS || placement.id < 0) {{ sheet = "expandedWidget" }} else null)
                }
            }
            // One-time hints (FirstUseHints): the first Home after setup, and the first unfolded one. Doing the thing counts as having seen it.
            LaunchedEffect(showFirstRun, homeEdit.active, overlays.menu) {
                if (homeEdit.active || overlays.menu != null) FirstUseHints.done(launcherActivity, FirstUseHint.HOLD)
                else if (!showFirstRun && sheet.isEmpty()) { kotlinx.coroutines.delay(2_500); FirstUseHints.show(launcherActivity, FirstUseHint.HOLD) }
            }
            LaunchedEffect(wide, showFirstRun) {
                if (wide && !showFirstRun && FirstUseHints.pending(launcherActivity, FirstUseHint.UNFOLD)) {
                    kotlinx.coroutines.delay(2_500)
                    // The island holds one notice, so the unfold hint waits out the hold hint instead of replacing it.
                    if (FirstUseHints.pending(launcherActivity, FirstUseHint.HOLD)) kotlinx.coroutines.delay(IslandEvents.NOTICE_SHOW_MS + 1_000)
                    FirstUseHints.show(launcherActivity, FirstUseHint.UNFOLD)
                }
            }
            // iOS-style notice when editing is locked by a Focus.
            FocusLockNotice(lockNotice, focusLock, Modifier.align(Alignment.TopCenter))
            if (showFirstRun) {
                // Full-screen, iOS Setup Assistant style; Back steps back, Skip Setup or Get Started finishes.
                ModalBottomSheet(onDismissRequest = onFinishFirstRun, modifier = Modifier.testTag("first-run-setup"), fullScreen = true) {
                    Onboarding(isDefaultHome, onMakeDefault, onShadeSetup,
                        systemWallpaper = state.systemWallpaper,
                        onWallpaper = { value ->
                            if (value != state.systemWallpaper) { model.setSystemWallpaper(value); launcherActivity.applyWallpaperWindow(value) }
                        },
                        onFinish = onFinishFirstRun, state = state, model = model,
                        // The quiet step for a phone with Shizuku or root: setup closes and Settings opens on System Bridge.
                        onOpenBridge = {
                            customizationPage = CustomizationPage.SYSTEM_BRIDGE
                            sheet = sheetForAppIcon(CustomizationPage.SYSTEM_BRIDGE, customizationPage, MarketAccess.isOpen(launcherActivity))
                        },
                        // Bringing a layout: the same pickers as Settings › Backup; their review opens above setup.
                        onImportNova = { launcherActivity.backups.startNovaImport() },
                        onRestoreBackup = { launcherActivity.backups.startImport() },
                        // Finish setting up's extras: setup closes and Settings opens on that page.
                        onOpenSettings = { page ->
                            customizationPage = page
                            sheet = sheetForAppIcon(page, customizationPage, MarketAccess.isOpen(launcherActivity))
                        })
                }
            }
            if (sheet == "widgets") OwnMethod {
                val catalogProfiles = remember(state.profiles) { state.profiles.filter { it.isPersonal || it.isWork } }
                val selectedProfile = catalogProfiles.firstOrNull { it.userSerial == picker.profileSerial }
                    ?: catalogProfiles.firstOrNull { it.isPersonal } ?: AppProfile(0, stringResource(R.string.personal), true, false, false, true, true)
                val userManager = remember(launcherActivity) { launcherActivity.getSystemService(UserManager::class.java) }
                val providers = remember(picker.packageName, selectedProfile, sheet, state.apps) {
                    val user = userManager.getUserForSerialNumber(selectedProfile.userSerial)
                    if (user == null || !selectedProfile.available || !selectedProfile.unlocked || selectedProfile.quiet) emptyList()
                    else runCatching { picker.packageName?.let { widgets.providersForPackage(it, user) }
                        ?: widgets.providers(user) }.getOrDefault(emptyList()).filter { provider ->
                        provider.widgetCategory and AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN != 0 &&
                            provider.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_HIDE_FROM_PICKER == 0
                    }
                }
                val catalog by produceState<List<WidgetCatalogEntry>?>(null, providers, selectedProfile.userSerial, sheet) {
                    value = withContext(Dispatchers.IO) { widgetCatalog(launcherActivity, providers, selectedProfile) }
                }
                val topPitch = (geometry.widgetHeight + 18f) / 2f
                val pickerSizing = remember(geometry, visibleRows) { homeWidgetGrid(geometry, visibleRows) }
                val footprint: (AppWidgetProviderInfo) -> WidgetSpan? = { provider ->
                    widgets.sizing(provider, pickerSizing)?.takeIf { it.minimumFitsGrid }?.preferred
                }
                // The second step draws the page the widget is going to; the Today View and stacks have no page to draw, and a replacement
                // below the six-row grid is locked to where it already is, so those keep the placement mode.
                var placeSpan by remember { mutableStateOf<WidgetSpan?>(null) }
                val existingPlacement = model.placement(picker.slot)
                val pickerPlacement = if (picker.toToday || picker.stackSlot != null || (existingPlacement != null && existingPlacement.row + existingPlacement.spanY > GRID_ROWS)) null else {
                    val first = if (expandedWorkspace) -1 else 0
                    fun free(page: Int, span: WidgetSpan, exact: Boolean) = (0 until HOME_CELLS).map { homeCellIndex(page, it) }
                        .firstOrNull { widgetCandidate(state.layout, picker.slot, it, span.width, span.height, if (exact) pageRows(page) else visibleRows) != null }
                    val start = existingPlacement?.let { homeCellIndex(it.page, it.row * GRID_COLUMNS + it.column) }
                        ?: picker.targetIndex.takeUnless { it == Int.MIN_VALUE } ?: 0
                    PickerPlacement(first, homePages, start,
                        rows = { page -> pageRows(page) },
                        taken = { page -> buildSet {
                            state.layout.slotsForPage(page).forEachIndexed { local, id -> if (id != null) add(local) }
                            state.widgetPlacements.filter { it.page == page && it.slot != picker.slot }.forEach { w -> w.coveredIndices().forEach { add(homeCellLocal(it)) } }
                        } },
                        fits = { index, span -> draftAt(index, span, picker.slot) != null },
                        contentSize = { span, row -> pickerSizing.contentSize(0, row.coerceIn(0, GRID_ROWS - 1), span.width, span.height) },
                        freeOnPage = { page, span -> free(page, span, exact = true) },
                        firstFree = { span, page -> (listOf(page) + (first..homePages).filter { it != page }).firstNotNullOfOrNull { free(it, span, exact = false) } })
                }
                VisualWidgetPicker(catalog, catalogProfiles.ifEmpty { listOf(selectedProfile) }, selectedProfile,
                    edgeInsets = homeInsets,
                    onSelectProfile = { picker.profileSerial = it.userSerial; widgetPlacementMessage = null },
                    onTurnOnWork = { model.turnOnWork(it) }, hiddenForDrag = widgetSession != null,
                    footprint = footprint,
                    constraintsOf = { provider -> widgets.sizing(provider, pickerSizing) },
                    placement = pickerPlacement,
                    onPlaceSize = { placeSpan = it },
                    onAddAt = { provider, builtinId, index, span ->
                        val draft = draftAt(index, span, picker.slot)
                        if (draft == null) widgetPlacementMessage = launcherActivity.getString(R.string.there_isn_t_room_there_try_another_space)
                        else {
                            if (provider != null) widgets.add(draft, provider, pickerSizing)
                            else if (builtinId != null) widgets.setBuiltin(draft.copy(id = builtinId))
                            widgetPlacementMessage = null; sheet = ""; picker.packageName = null
                        }
                    },
                    onBack = widgetPickerBack,
                    onTap = tap@{ provider ->
                        // The size chosen in the picker's second step, taken once so it cannot carry over into the next widget added.
                        val pickedSpan = placeSpan
                        placeSpan = null
                        if (picker.toToday) {
                            widgets.addToToday(provider, TodaySize.forChoice(pickedSpan, widgets.sizing(provider, pickerSizing), TodaySize.MEDIUM), pickerSizing)
                            picker.toToday = false; sheet = ""; picker.packageName = null
                            return@tap
                        }
                        picker.stackSlot?.let { stackSlot ->
                            val placement = model.placement(stackSlot)
                            val min = widgets.sizing(provider, pickerSizing)?.minimum
                            if (placement == null || (min != null && (min.width > placement.spanX || min.height > placement.spanY))) {
                                widgetPlacementMessage = launcherActivity.getString(R.string.this_widget_needs_a_bigger_space_than_th)
                            } else {
                                widgets.addToStack(stackSlot, provider, pickerSizing)
                                picker.stackSlot = null; sheet = ""; picker.packageName = null; widgetPlacementMessage = null
                            }
                            return@tap
                        }
                        footprint(provider)?.let { defaultSpan ->
                            val existing = model.placement(picker.slot)
                            val constraints = widgets.sizing(provider, pickerSizing)
                            // A size chosen in the picker's second step wins over the old footprint and the widget's own.
                            val chosenSpan = pickedSpan?.takeIf { constraints == null || constraints.accepts(it) }
                            val span = chosenSpan ?: existing?.let { placement ->
                                WidgetSpan(placement.spanX, placement.spanY).takeIf {
                                    constraints != null && it.width in constraints.minimum.width..constraints.maximum.width &&
                                        it.height in constraints.minimum.height..constraints.maximum.height
                                }
                            } ?: defaultSpan
                            val special = existing?.takeIf { it.row + it.spanY > GRID_ROWS }
                            if (special != null) {
                                widgetSession = WidgetPickerSession(provider, picker.slot,
                                    WidgetSpan(special.spanX, special.spanY), Offset.Zero,
                                    dragging = false, candidate = special)
                                widgetPlacementMessage = null
                                scope.launch { pager.scrollToPage(special.page.coerceAtLeast(0).coerceAtMost(homePages - 1)) }
                                return@let
                            }
                            val requestedIndex = existing?.let { homeCellIndex(it.page, it.row * GRID_COLUMNS + it.column) }
                                ?: picker.targetIndex.takeUnless { it == Int.MIN_VALUE } ?: 0
                            val requestedPage = homeCellPage(requestedIndex).coerceIn(if (expandedWorkspace) -1 else 0, homePages)
                            val availablePages = (if (expandedWorkspace) -1 else 0)..homePages
                            val autoPages = (listOf(requestedPage) + availablePages.filter { it != requestedPage })
                            val freeIndex = if (existing != null || picker.exactTarget) requestedIndex.takeIf {
                                draftAt(it, span, picker.slot) != null
                            } else autoPages.asSequence().flatMap { page ->
                                (0 until HOME_CELLS).asSequence().map { homeCellIndex(page, it) }
                            }.firstOrNull { widgetCandidate(state.layout, picker.slot, it, span.width, span.height, visibleRows) != null }
                            val targetIndex = freeIndex ?: requestedIndex
                            widgetSession = WidgetPickerSession(provider, picker.slot, span, Offset.Zero,
                                dragging = false, targetIndex = targetIndex)
                            widgetPlacementMessage = if (freeIndex == null)
                                launcherActivity.getString(R.string.there_isn_t_room_for_this_size_choose_an) else null
                            scope.launch { pager.scrollToPage(homeCellPage(targetIndex).coerceIn(0, homePages)) }
                        }
                    },
                    onBuiltin = builtin@{ builtinId ->
                        val pickedSpan = placeSpan
                        placeSpan = null
                        if (picker.toToday) {
                            model.addTodayWidget(builtinId, TodaySize.forChoice(pickedSpan, builtinWidgetConstraints(builtinId), TodaySize.SMALL))
                            picker.toToday = false; sheet = ""; return@builtin
                        }
                        picker.stackSlot?.let { stackSlot ->
                            model.addToStack(stackSlot, builtinId); picker.stackSlot = null; sheet = ""; picker.packageName = null
                            return@builtin
                        }
                        val existing = model.placement(picker.slot)
                        val special = existing?.takeIf { it.row + it.spanY > GRID_ROWS }
                        // Big Clock starts as wide as the page, like the Lock Screen clock; the others are small.
                        val limits = builtinWidgetConstraints(builtinId)
                        // Replacing keeps the old footprint only when the new widget accepts it: a narrow Suggestions slot is
                        // too small for the Music widget, which then starts at its own preferred size.
                        val chosenSpan = pickedSpan?.takeIf { limits == null || limits.accepts(it) }
                        val span = chosenSpan ?: existing?.let { WidgetSpan(it.spanX, it.spanY) }?.takeIf { limits == null || limits.accepts(it) }
                            ?: builtinDefaultSpan(builtinId)
                        if (special != null) {
                            widgetSession = WidgetPickerSession(null, picker.slot, span, Offset.Zero,
                                dragging = false, candidate = special, builtinId = builtinId)
                            widgetPlacementMessage = null
                            scope.launch { pager.scrollToPage(special.page.coerceAtLeast(0).coerceAtMost(homePages - 1)) }
                            return@builtin
                        }
                        val requested = existing?.let {
                            homeCellIndex(it.page, it.row * GRID_COLUMNS + it.column)
                        } ?: picker.targetIndex.takeUnless { it == Int.MIN_VALUE } ?: 0
                        val requestedPage = homeCellPage(requested).coerceIn(if (expandedWorkspace) -1 else 0, homePages)
                        val availablePages = (if (expandedWorkspace) -1 else 0)..homePages
                        val exact = model.placement(picker.slot) != null || picker.exactTarget
                        val candidates = if (exact) sequenceOf(requested)
                            else (listOf(requestedPage) + availablePages.filter { it != requestedPage }).asSequence()
                                .flatMap { page -> (0 until HOME_CELLS).asSequence().map { homeCellIndex(page, it) } }
                        val free = candidates.firstOrNull {
                            widgetCandidate(state.layout, picker.slot, it, span.width, span.height, if (exact) pageRows(homeCellPage(it)) else visibleRows) != null
                        }
                        widgetSession = WidgetPickerSession(null, picker.slot, span, Offset.Zero,
                            dragging = false, targetIndex = free ?: requested, builtinId = builtinId)
                        widgetPlacementMessage = if (free == null)
                            launcherActivity.getString(R.string.there_isn_t_room_for_this_card_choose_an) else null
                        scope.launch { pager.scrollToPage(homeCellPage(free ?: requested).coerceIn(0, homePages)) }
                    },
                    onDragStart = { source, point ->
                        // Another app's widget or one of Folio's own: the same session, so the same preview, bar and drop.
                        widgetDragSession(source, picker.slot, point, picker.stackSlot != null || picker.toToday, footprint)?.let { started ->
                            widgetSession = started
                            widgetPlacementMessage = null
                            scope.launch { pager.scrollToPage(lastHomePage.coerceIn(0, homePages - 1)) }
                        }
                    },
                    onDrag = { point -> widgetSession = widgetSession?.copy(pointer = point) },
                    onDrop = {
                        val outcome = widgetDropOutcome(widgetSession, widgetDraft)
                        if (outcome != WidgetDropOutcome.Refused) {
                            when (outcome) {
                                is WidgetDropOutcome.AddProvider -> widgets.add(outcome.at, outcome.info, pickerSizing)
                                is WidgetDropOutcome.AddBuiltin -> widgets.setBuiltin(outcome.at)
                                WidgetDropOutcome.Refused -> Unit
                            }
                            widgetSession = null; sheet = ""; picker.packageName = null
                        } else {
                            leaveTemporaryWidgetPage(); widgetSession = null
                            widgetPlacementMessage = launcherActivity.getString(R.string.there_isn_t_room_there_try_another_space)
                        }
                    },
                    onCancelDrag = {
                        if (widgetSession != null) {
                            leaveTemporaryWidgetPage(); widgetSession = null
                        }
                    },
                    destination = when {
                        picker.toToday -> stringResource(R.string.adding_to_today_view)
                        picker.stackSlot != null -> stringResource(R.string.adding_to_a_stack)
                        picker.targetIndex != Int.MIN_VALUE && homeCellPage(picker.targetIndex) >= 0 ->
                            stringResource(R.string.adding_to_page, homeCellPage(picker.targetIndex) + 1)
                        else -> null
                    })
                widgetSession?.let { session ->
                    val placementDensity = LocalDensity.current
                    val sessionEntry = session.provider?.let { selected -> catalog?.firstOrNull {
                        it.provider.provider == selected.provider && it.provider.profile == selected.profile } }
                    // Legacy overflow replacements are locked to their existing view
                    // bounds and may begin below the canonical six-row grid. They have
                    // no Home-cell address; specialAnchor below is their visual anchor.
                    val candidateIndex = widgetDraft?.takeIf { session.candidate == null }
                        ?.let { homeCellIndex(it.page, it.row * GRID_COLUMNS + it.column) }
                    val visualIndex = candidateIndex ?: widgetDragCell ?: widgetRawTarget?.index ?: session.targetIndex
                    val specialAnchor = session.candidate?.let { drag.regions[DropTarget.Widget(session.slot)]?.bounds }
                    val anchor = specialAnchor ?: visualIndex?.let { drag.regions[DropTarget.Home(it)]?.bounds }
                    Box(Modifier.fillMaxSize().testTag("widget-placement-mode")
                        .then(if (!session.dragging && session.candidate == null) Modifier.pointerInput(session.slot, session.span) {
                            detectTapGestures { local ->
                                val point = local + drag.rootOrigin
                                val cell = drag.regions.values.firstOrNull {
                                    it.target is DropTarget.Home && it.page in eligibleDragPages && it.bounds.contains(point)
                                }?.target as? DropTarget.Home
                                cell?.let { widgetSession = session.copy(pointer = point, targetIndex = it.index) }
                            }
                        } else Modifier)) {
                        if (anchor != null) {
                            val density = LocalDensity.current
                            val cellWidthPx = with(density) { geometry.cellWidth.dp.toPx() }
                            fun pickerRowTop(row: Int): Float = if (row <= 2) row * with(density) { topPitch.dp.toPx() }
                                else with(density) { (geometry.widgetHeight + 18f + (row - 2) * geometry.rowHeight).dp.toPx() }
                            val candidateRow = homeCellLocal(visualIndex ?: 0) / GRID_COLUMNS
                            // Never wider than the screen, and never past its edges: a widget too big for the page is still shown whole.
                            val screenWidthPx = with(density) { androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp.toPx() }
                            val previewWidth = specialAnchor?.let { with(density) { it.width.toDp() } }
                                ?: with(density) { (cellWidthPx * session.span.width - 10.dp.toPx()).coerceAtMost(screenWidthPx).toDp() }
                            val previewHeight = specialAnchor?.let { with(density) { it.height.toDp() } }
                                ?: with(density) { (pickerRowTop(candidateRow + session.span.height) -
                                    pickerRowTop(candidateRow) - 18.dp.toPx()).coerceAtLeast(48.dp.toPx()).toDp() }
                            val previewX = if (specialAnchor != null) anchor.left
                                else (anchor.left + with(density) { 5.dp.toPx() })
                                    .coerceIn(0f, (screenWidthPx - with(density) { previewWidth.toPx() }).coerceAtLeast(0f))
                            Surface(Modifier.offset { IntOffset(previewX.roundToInt(), anchor.top.roundToInt()) }
                                .size(previewWidth, previewHeight).testTag("widget-placement-preview")
                                .semantics { stateDescription = if (widgetDraft != null) launcherActivity.getString(R.string.ready_to_place) else launcherActivity.getString(R.string.no_room_here) },
                                color = if (widgetDraft != null) Glass.copy(alpha = .82f) else Color(0xFFE7B6B6).copy(alpha = .9f),
                                shape = RoundedCornerShape(FolioRadius.PANEL.dp), border = androidx.compose.foundation.BorderStroke(3.dp,
                                    if (widgetDraft != null) Color.White else FolioColors.InvalidDrop)) {
                                Box(Modifier.fillMaxSize()) {
                                    if (sessionEntry != null) WidgetProviderPreview(sessionEntry, session.span,
                                        Modifier.fillMaxSize().padding(5.dp).clip(RoundedCornerShape(18.dp)))
                                    // One of Folio's own draws itself, as on its picker card; with no room it shows only "No room here", so
                                    // nothing is written over anything else.
                                    else if (session.builtinId != null) {
                                        if (widgetDraft != null) BuiltinLivePreview(session.builtinId, Modifier.fillMaxSize().padding(5.dp)
                                            .clip(RoundedCornerShape(FolioRadius.FLOATING.dp)), WidgetContentSize(previewWidth.value - 10f, previewHeight.value - 10f))
                                    }
                                    else if (widgetDraft != null) Column(Modifier.align(Alignment.Center).padding(FolioSpace.MEDIUM.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(session.provider?.loadLabel(launcherActivity.packageManager)?.toString().orEmpty(), color = Ink,
                                            textAlign = TextAlign.Center)
                                        Text(widgetSizeLabel(session.span), color = Ink)
                                    }
                                    if (widgetDraft == null) Box(Modifier.matchParentSize()
                                        .background(Color(0xFFB83B3B).copy(alpha = .34f)), contentAlignment = Alignment.Center) {
                                        Text(stringResource(R.string.no_room_here), color = Color.White, fontWeight = FontWeight.SemiBold,
                                            textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = FolioSpace.SMALL.dp))
                                    }
                                }
                            }
                        } else if (session.dragging) {
                            val noRoomHere = stringResource(R.string.no_room_here)
                            val floatScreenPx = with(LocalDensity.current) { androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp.toPx() }
                            // Kept on screen when the finger is near an edge, so "No room here" is never cut off.
                            Surface(Modifier.offset { IntOffset((session.pointer.x - 90.dp.toPx()).coerceIn(0f, (floatScreenPx - 180.dp.toPx()).coerceAtLeast(0f)).roundToInt(),
                                (session.pointer.y - 60.dp.toPx()).roundToInt()) }.size(180.dp, 120.dp)
                                .testTag("widget-placement-preview").semantics { stateDescription = noRoomHere },
                                color = Color(0xFFE7B6B6).copy(alpha = .9f), shape = RoundedCornerShape(FolioRadius.PANEL.dp)) {
                                Box(contentAlignment = Alignment.Center) {
                                    if (sessionEntry != null) WidgetProviderPreview(sessionEntry, session.span,
                                        Modifier.fillMaxSize().padding(5.dp).clip(RoundedCornerShape(18.dp)))
                                    Box(Modifier.matchParentSize().background(Color(0xFFB83B3B).copy(alpha = .34f)),
                                        contentAlignment = Alignment.Center) { Text(stringResource(R.string.no_room_here), color = Color.White,
                                            textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = FolioSpace.SMALL.dp)) }
                                }
                            }
                        }
                        // Last, so it stays on top of the ghost and Cancel / Place always get the tap.
                        // A flow, so at large text the parts wrap between each other instead of breaking a word ("Cance" / "l"), and
                        // the bar keeps a margin from the screen's sides.
                        FlowRow(Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.folioSafeTop)
                            .padding(top = FolioSpace.SMALL.dp, start = FolioSpace.LARGE.dp, end = FolioSpace.LARGE.dp)
                            .background(Glass.copy(alpha = .97f), RoundedCornerShape(22.dp))
                            .testTag("widget-placement-toolbar"), horizontalArrangement = Arrangement.Center,
                            itemVerticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = widgetPickerBack, modifier = Modifier.heightIn(min = FolioTouch.MIN.dp)) { Text(stringResource(R.string.back_to_widgets)) }
                            if (session.candidate != null) Text(stringResource(R.string.replace_here), color = Ink,
                                modifier = Modifier.testTag("widget-replacement-locked"))
                            val targetPage = homeCellPage(session.targetIndex ?: 0)
                            if (!session.dragging && session.candidate == null) IconButton(
                                enabled = targetPage > if (expandedWorkspace) -1 else 0, onClick = {
                                val local = homeCellLocal(session.targetIndex ?: 0)
                                val page = targetPage - 1
                                widgetSession = session.copy(targetIndex = homeCellIndex(page, local))
                                scope.launch { pager.animateScrollToPage(page.coerceAtLeast(0)) }
                            }) { Icon(Icons.Rounded.ChevronLeft, stringResource(R.string.previous_home_page)) }
                            Text(widgetSizeLabel(session.span), color = Ink, modifier = Modifier.padding(horizontal = FolioSpace.SMALL.dp))
                            if (!session.dragging && session.candidate == null) IconButton(enabled = targetPage < homePages, onClick = {
                                val local = homeCellLocal(session.targetIndex ?: 0)
                                val page = (targetPage + 1).coerceAtMost(homePages)
                                widgetSession = session.copy(targetIndex = homeCellIndex(page, local))
                                scope.launch { pager.animateScrollToPage(page.coerceAtLeast(0)) }
                            }) { Icon(Icons.Rounded.ChevronRight, stringResource(R.string.next_home_page)) }
                            if (!session.dragging) TextButton(enabled = widgetDraft != null, onClick = {
                                widgetDraft?.let { draft ->
                                    val contentSize = specialAnchor?.let { bounds -> with(placementDensity) {
                                        WidgetContentSize(bounds.width.toDp().value, bounds.height.toDp().value)
                                    } }
                                    session.provider?.let { widgets.add(draft, it, pickerSizing, contentSize) }
                                        ?: session.builtinId?.let { widgets.setBuiltin(draft.copy(id = it)) }
                                    widgetSession = null; sheet = ""; picker.packageName = null
                                }
                            }, modifier = Modifier.heightIn(min = FolioTouch.MIN.dp).testTag("widget-placement-apply")) { Text(stringResource(R.string.place)) }
                            TextButton(onClick = { leaveTemporaryWidgetPage(); widgetSession = null; sheet = ""; picker.packageName = null },
                                modifier = Modifier.heightIn(min = FolioTouch.MIN.dp).testTag("widget-placement-cancel")) { Text(stringResource(R.string.cancel)) }
                        }
                    }
                }
                widgetPlacementMessage?.let { message ->
                    Surface(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(FolioSpace.XL.dp),
                        color = Glass, shape = RoundedCornerShape(FolioRadius.FLOATING.dp)) { Text(message, Modifier.padding(FolioSpace.LARGE.dp), color = Ink) }
                }
            }
        }
        val landing = drag.landing
        (if (drag.active && landing.lifted) drag.source?.appId else landing.flyingId)?.let { appsById[it] }?.let { app ->
            val side = with(LocalDensity.current) { landing.size.toDp() }
            val shape = RoundedCornerShape(side * .24f)
            AppIcon(app, stringResource(R.string.moving_named, app.label), Modifier
                .offset {
                    // The landing works in the launcher root's pixels; this copy is drawn in Home's safe-area layer.
                    val p = drag.inLayer((if (drag.active) landing.heldAt(drag.pointer - drag.rootOrigin) else landing.position.value) + drag.rootOrigin,
                        FolderOpening.homeScaleNow(FolioMotion.v2, dockReduceMotion))
                    IntOffset(p.x.roundToInt(), p.y.roundToInt())
                }
                .size(side)
                .graphicsLayer {
                    scaleX = landing.scale.value; scaleY = scaleX; alpha = landing.fade.value
                    shadowElevation = PressFeedback.LIFT_SHADOW_DP.dp.toPx() * landing.liftProgress(); this.shape = shape; clip = true
                }
                .testTag("drag-ghost"))
        }
        if (drag.active) {
            if (drag.moved) {
                if (pager.currentPage > 0) Box(Modifier.align(Alignment.CenterStart).width(6.dp).height(112.dp)
                    .background(Color.White.copy(alpha = if (edge < 0) .9f else .3f), RoundedCornerShape(6.dp)).testTag("drag-edge-left"))
                if (pager.currentPage < homePages) Box(Modifier.align(Alignment.CenterEnd).width(6.dp).height(112.dp)
                    .background(Color.White.copy(alpha = if (edge > 0) .9f else .3f), RoundedCornerShape(6.dp)).testTag("drag-edge-right"))
            }
            appsById[drag.source?.appId]?.takeUnless { drag.landing.lifted }?.let { app ->
                val size = 66.dp
                val px = with(LocalDensity.current) { size.toPx() }
                AppIcon(app, stringResource(R.string.moving_named, app.label), Modifier
                    // Home is drawn smaller while a folder it came out of fades (FolderOpening): the copy keeps to the finger all the same.
                    .offset { val at = drag.inLayer(drag.pointer, FolderOpening.homeScaleNow(FolioMotion.v2, dockReduceMotion))
                        IntOffset((at.x - px / 2).roundToInt(), (at.y - px * .65f).roundToInt()) }
                    .size(size).shadow(16.dp, RoundedCornerShape(FolioRadius.GROUP.dp)).clip(RoundedCornerShape(FolioRadius.GROUP.dp)).testTag("drag-ghost"))
            }
            drag.source?.appId?.let { state.layout.folder(it) }?.let { folder ->
                Surface(Modifier.offset { val at = drag.inLayer(drag.pointer)
                    IntOffset((at.x - 42.dp.toPx()).roundToInt(), (at.y - 52.dp.toPx()).roundToInt()) }.size(84.dp)
                    .shadow(16.dp, RoundedCornerShape(FolioRadius.GROUPED_CARD.dp)).testTag("folder-drag-ghost"),
                    color = Glass.copy(alpha = .96f), shape = RoundedCornerShape(FolioRadius.GROUPED_CARD.dp)) {
                    Box(contentAlignment = Alignment.Center) { Text(folder.title, color = Ink, textAlign = TextAlign.Center) }
                }
            }
            drag.source?.widgetId?.let { id ->
                val width = 144.dp; val height = 108.dp
                val x = with(LocalDensity.current) { width.toPx() }
                val y = with(LocalDensity.current) { height.toPx() }
                Surface(Modifier.offset { val at = drag.inLayer(drag.pointer); IntOffset((at.x - x / 2).roundToInt(), (at.y - y * .65f).roundToInt()) }
                    .size(width, height).shadow(16.dp, RoundedCornerShape(FolioRadius.PANEL.dp)).testTag("drag-ghost"),
                    color = Glass.copy(alpha = .95f), shape = RoundedCornerShape(FolioRadius.PANEL.dp)) {
                    Column(Modifier.padding(FolioSpace.LARGE.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Rounded.Widgets, null, tint = Ink)
                        Spacer(Modifier.height(8.dp))
                        Text(remember(id, widgets, swappedApps) { widgetLabel(launcherActivity, id, widgets, swappedApps) }, color = Ink, maxLines = 2, textAlign = TextAlign.Center)
                    }
                }
            }
            if (blockedDock) Surface(
                Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.folioSafeTop)
                    .padding(top = FolioSpace.COMPACT.dp, start = FolioSpace.XL.dp, end = 100.dp),
                color = Glass.copy(alpha = .96f), shape = RoundedCornerShape(FolioRadius.FLOATING.dp)
            ) {
                Text(stringResource(R.string.dock_full_move_an_app_out_first),
                    Modifier.padding(horizontal = FolioSpace.LARGE.dp, vertical = FolioSpace.MEDIUM.dp), color = Ink, fontSize = FolioType.FOOTNOTE.sp)
            }
            if (drag.moved && drag.source?.target !is DropTarget.Library &&
                drag.source?.appId?.let(::isFolderId) != true) Surface(
                // Keep removal in the right-side control area that is vacated during a drag.
                // A centered target overlaps the expanded workspace's right-hand first cell.
                Modifier.align(railBottom(state.leftHanded)).navigationBarsPadding().railEdge(state.leftHanded, 12.dp + caseFitInset).padding(bottom = FolioSpace.MEDIUM.dp)
                    .width((if (expandedWorkspace) state.expanded else state.compact).dockWidth.dp).height(64.dp)
                    .dropRegion(drag, DropTarget.Remove).testTag("remove-drop-target"),
                color = if (target == DropTarget.Remove) Color(0xFFB33B3B) else Glass.copy(alpha = .96f), shape = RoundedCornerShape(FolioRadius.PANEL.dp)) {
                Column(Modifier.fillMaxSize().padding(vertical = FolioSpace.SNUG.dp), verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.DeleteOutline, null)
                    Text(stringResource(R.string.remove), fontSize = FolioType.CAPTION.sp, maxLines = 1)
                }
            }
        }
        clockEditSlot?.let { slot ->
            if (model.placement(slot) == null) clockEditSlot = null
            else {
                BackHandler { clockEditSlot = null }
                val windowHeight = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height
                // In the half of the screen the clock is not in, so the real clock stays in view.
                val clockLow = (BigClockBounds.bySlot[slot]?.center?.y ?: 0f) > windowHeight / 2f
                Box(Modifier.fillMaxSize(), contentAlignment = if (clockLow) Alignment.TopCenter else Alignment.BottomCenter) {
                    ClockEditBar(slot, state.bigClockStyles[slot], { model.setBigClockStyle(slot, it) },
                        onDone = { clockEditSlot = null }, enterFromTop = clockLow,
                        // Built from the saved Liquid Glass: the drawn one is forced off under Battery Saver and must never be saved.
                        saved = savedGlass.saved.map { it.toInt() }, recent = savedGlass.recent.map { it.toInt() },
                        onSave = { model.setLiquidGlass(model.state.value.liquidGlass.saving(colorLong(it))) },
                        onRecent = { model.setLiquidGlass(model.state.value.liquidGlass.remembering(colorLong(it))) },
                        modifier = if (clockLow) Modifier.windowInsetsPadding(WindowInsets.folioSafeTop).padding(top = FolioSpace.SMALL.dp)
                            else Modifier.navigationBarsPadding().padding(bottom = FolioSpace.LARGE.dp))
                }
            }
        }
        placeSlot?.let { slot ->
            val placement = model.placement(slot)
            val bounds = drag.regions[DropTarget.Widget(slot)]?.bounds
            if (placement == null || bounds == null) LaunchedEffect(slot) { placeSlot = null }
            else WidgetPlaceOverlay(placement, drag.inLayer(bounds), state.layout, resize.pitchX, resize.topPitch, resize.appPitch,
                onApply = { column, row -> model.placeWidgetFreely(slot, column, row); placeSlot = null }, onClose = { placeSlot = null })
        }
        resize.slot?.let { slot ->
            val placement = model.placement(slot)
            val bounds = drag.regions[DropTarget.Widget(slot)]?.bounds
            val resizeGeometry = resize.geometry
            if (placement != null && bounds != null && resizeGeometry != null) {
                val limits = resizeBounds(placement, resize.constraints, pageRows(placement.page))
                val block = resizeBlock(placement, resize.constraints, limits)
                val feasible = block == null || block == ResizeBlock.FIXED_SIZE
                val refusal = if (feasible) resizeRefusal(state.layout, slot, resize.width, resize.height, homeAppRows) else ResizeLimit.NONE
                val valid = feasible && refusal == ResizeLimit.NONE
                val density = LocalDensity.current
                // The preview is the frame the widget takes once committed (see resizePreviewFrame), placed by where the widget is drawn
                // now. Home already draws the resize's layout (previewLayout above), so the measured bounds are of that frame: they fix the
                // page's origin, which also takes in a fold's shift. The widget's top-left cell stays put; only the far edges follow the handle.
                val shownLayout = resizeWidgetMakingRoom(state.layout, slot, resize.width, resize.height, homeAppRows)
                val drawn = committedWidgetFrame(resizeGeometry, shownLayout, slot, homeAppRows, resize.free)
                val frame = resizePreviewFrame(resizeGeometry, state.layout, slot, resize.width, resize.height, homeAppRows, resize.free)
                if (drawn != null && frame != null) {
                    val dpPx = density.density
                    // Drop regions are in root coordinates; this overlay is drawn in Home's safe-area layer, which starts below the status
                    // bar and a camera cutout (about 100 px down on a Fold's cover), not at Home's root.
                    val widget = drag.inLayer(bounds)
                    val left = widget.left + (frame.x - drawn.x) * dpPx
                    val top = widget.top + (frame.y - drawn.y) * dpPx
                    val cells = homePageCells(resizeGeometry, state.widgetPlacements.filter { it.page == placement.page }, pageRows(placement.page))
                    val dragCells by rememberUpdatedState(cells)
                    val dragLimits by rememberUpdatedState(limits)
                    val dragFeasible by rememberUpdatedState(feasible)
                    val sizeLabel = widgetSizeLabel(WidgetSpan(resize.width, resize.height))
                    val reason = when (if (refusal != ResizeLimit.NONE) refusal else resize.limit) {
                        ResizeLimit.SMALLEST -> stringResource(R.string.widget_resize_smallest)
                        ResizeLimit.LARGEST -> stringResource(R.string.widget_resize_largest)
                        ResizeLimit.PAGE_EDGE -> stringResource(R.string.widget_resize_page_edge)
                        ResizeLimit.WIDGET_IN_WAY -> stringResource(R.string.widget_resize_widget_in_way)
                        ResizeLimit.NO_ROOM_FOR_APPS -> stringResource(R.string.widget_resize_no_room_for_apps)
                        ResizeLimit.NONE -> null
                    }
                    Box(Modifier.offset { IntOffset(left.roundToInt(), top.roundToInt()) }
                        .size(frame.width.dp, frame.height.dp)
                        .border(3.dp, if (valid) Color.White else FolioColors.InvalidDrop, RoundedCornerShape(FolioRadius.PANEL.dp))
                        .semantics { stateDescription = listOfNotNull(sizeLabel, reason).joinToString(", ") }
                        .testTag("widget-resize-preview-$slot")) {
                        // The proposed footprint, beside the handle, and why a size can't be had when the reason is known. It hangs just
                        // under the outline, so it covers none of the widget and a one-column widget doesn't squeeze it. Beside a narrow
                        // widget in the left columns it would start off the screen, so it moves over to stay inside Home's safe-area layer.
                        val labelEnd = 40.dp
                        Box(Modifier.align(Alignment.BottomEnd).height(0.dp).padding(end = labelEnd)
                            .wrapContentHeight(Alignment.Top, unbounded = true).wrapContentWidth(Alignment.End, unbounded = true)) {
                        Column(Modifier.layout { measurable, constraints ->
                                val label = measurable.measure(constraints)
                                layout(label.width, label.height) {
                                    label.place(resizeLabelShift(left + (frame.width - labelEnd.value) * dpPx, label.width.toFloat(), drag.layerWidth,
                                        FolioSpace.SMALL * dpPx).roundToInt(), 0)
                                }
                            }
                            .padding(top = FolioSpace.SMALL.dp).widthIn(max = 280.dp)
                            .clip(RoundedCornerShape(FolioRadius.CARD.dp)).background(Color.Black.copy(alpha = .65f))
                            .padding(horizontal = FolioSpace.SMALL.dp, vertical = FolioSpace.TINY.dp)
                            .semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite }
                            .testTag("widget-resize-footprint-$slot"),
                            horizontalAlignment = Alignment.End) {
                            Text(sizeLabel, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = FolioType.CAPTION.sp)
                            if (reason != null) Text(reason, color = Color.White, fontSize = FolioType.CAPTION.sp, textAlign = TextAlign.End,
                                modifier = Modifier.testTag("widget-resize-reason-$slot"))
                        }
                        }
                        Box(Modifier.align(Alignment.BottomEnd).offset(12.dp, 12.dp).size(44.dp)
                            .background(if (valid) Color.White else FolioColors.InvalidDrop, CircleShape)
                            .testTag("widget-resize-handle-$slot")
                            .pointerInput(slot, resize.constraints) {
                                var dx = 0f; var dy = 0f; var startWidth = resize.width; var startHeight = resize.height
                                detectDragGestures(onDragStart = {
                                    dx = 0f; dy = 0f; startWidth = resize.width; startHeight = resize.height
                                }, onDrag = { change, amount ->
                                    change.consume(); dx += amount.x; dy += amount.y
                                    if (dragFeasible) {
                                        val b = dragLimits
                                        var limit = ResizeLimit.NONE
                                        // In the page's own dp: the far edge goes to the grid line nearest the finger, so the handle
                                        // stays under it across the half-height widget rows and the taller app rows.
                                        // A direction the widget doesn't resize in keeps its size and says so (a fixed-size widget).
                                        val wantedWidth = resizeColumnsWanted(dragCells.cellWidth, placement.column, startWidth, dx / dpPx)
                                        if (resize.constraints?.canResizeHorizontally != false) {
                                            resize.width = wantedWidth.coerceIn(b.minWidth, b.maxWidth)
                                            limit = b.clampReason(wantedWidth, resize.width, b.minWidth, b.providerMaxWidth)
                                        } else limit = fixedSizeReason(wantedWidth, startWidth)
                                        val wantedHeight = resizeRowsWanted(dragCells, placement.row, startHeight, dy / dpPx)
                                        (if (resize.constraints?.canResizeVertically != false) {
                                            resize.height = wantedHeight.coerceIn(b.minHeight, b.maxHeight)
                                            b.clampReason(wantedHeight, resize.height, b.minHeight, b.providerMaxHeight)
                                        } else fixedSizeReason(wantedHeight, startHeight))
                                            .takeIf { it != ResizeLimit.NONE }?.let { limit = it }
                                        resize.limit = limit
                                    }
                                })
                            }, contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.OpenInFull, stringResource(R.string.drag_to_resize_widget), tint = Ink, modifier = Modifier.size(22.dp))
                        }
                        // May be wider than a one-column widget, so neither label breaks inside a word ("Ap" / "ply").
                        Row(Modifier.align(Alignment.TopCenter).wrapContentWidth(unbounded = true).padding(top = FolioSpace.SMALL.dp)
                            .background(Glass.copy(alpha = .96f), RoundedCornerShape(FolioRadius.GROUPED_CARD.dp))) {
                            TextButton(onClick = { resize.stop() }, modifier = Modifier.testTag("widget-resize-cancel-$slot")) { Text(stringResource(R.string.cancel), softWrap = false, maxLines = 1) }
                            TextButton(enabled = valid, onClick = {
                                // At its own size this only puts a nudged widget back on its cells, as the preview shows.
                                if (model.resizeWidget(slot, resize.width, resize.height)) undoNote = UndoNote(model.state.value.editRevision, R.string.widget_resized)
                                resize.stop()
                            }, modifier = Modifier.testTag("widget-resize-apply-$slot")) { Text(stringResource(R.string.apply), softWrap = false, maxLines = 1) }
                        }
                        if (!feasible && block != null) Text(stringResource(block.reason),
                            color = Color.White, modifier = Modifier.align(Alignment.Center).clip(RoundedCornerShape(FolioRadius.CARD.dp)).background(Color.Black.copy(alpha = .65f)).padding(horizontal = FolioSpace.COMFY.dp, vertical = FolioSpace.COMPACT.dp))
                    }
                }
            }
        }
        appsById[overlays.stackFan]?.let { anchor ->
            val stacked = state.iconStacks[anchor.id].orEmpty().mapNotNull(appsById::get)
            if (stacked.isEmpty()) LaunchedEffect(anchor.id) { overlays.stackFan = null }
            else IconStackFan(anchor, stacked, onDismiss = { overlays.stackFan = null }) { overlays.stackFan = null; onLaunchFrom(it, IconBounds.of(anchor.id)) }
        }
        overlays.addToFolder?.let { id ->
            val target = model.folder(id)
            if (target == null) LaunchedEffect(id) { overlays.addToFolder = null }
            else ModalBottomSheet(onDismissRequest = { overlays.addToFolder = null }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
                FolderAppsEditor(target, pickerApps(state), onDone = { picked ->
                    if (picked.isNotEmpty()) model.addAppsToFolder(id, picked)
                    overlays.addToFolder = null
                })
            }
        }
        appsById[overlays.stackEditor]?.let { anchor ->
            ModalBottomSheet(onDismissRequest = { overlays.stackEditor = null }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
                IconStackEditor(anchor, state.apps.filter { it.id !in state.hiddenApps }, state.iconStacks[anchor.id].orEmpty(),
                    onToggle = { model.toggleStackApp(anchor.id, it) }, onDone = { overlays.stackEditor = null })
            }
        }
        appsById[overlays.panel]?.let { app ->
            // Keyed by app, so another app's panel opens fresh rather than moving this one; the panel clears itself once it has closed.
            key(app.id) { AppPanel(app, onDismiss = { overlays.panel = null }, onOpen = { onLaunchFrom(app, IconBounds.of(app.id)) }, openRequests = panelOpens, options = state.tweakOptions) }
        }
        LaunchedEffect(overlays.menu) { if (overlays.menu == null) overlays.libraryMenu = null }
        appsById[overlays.menu]?.let { app ->
            val pinned = state.layout.indexOfShortcut(app.id) != null
            val packageName = app.packageName
            val hasWidgets = packageName.isNotEmpty() && runCatching {
                widgets.providersForPackage(packageName, app.user)
            }.getOrDefault(emptyList()).isNotEmpty()
            val openWidgetsFor: (() -> Unit)? = if (hasWidgets) {{
                val page = lastHomePage.coerceIn(0, homePages - 1)
                picker.targetIndex = homeCellIndex(page, 0); picker.exactTarget = false
                picker.slot = model.nextWidgetSlot(); picker.packageName = packageName
                picker.profileSerial = app.userSerial; overlays.menu = null; sheet = "widgets"
            }} else null
            // iPhone-style menu next to the icon; "Edit Home Screen" starts jiggle mode for moving.
            AppContextMenu(app, onHome = pinned, hidden = app.id in state.hiddenApps,
                lockedBy = focusLock?.let { lock -> lock.mode?.let { stringResource(R.string.home_editing_is_off_while_1_is_on, it.name) } ?: stringResource(R.string.home_editing_is_off_while_pages_are_hidden) },
                onDismiss = { overlays.menu = null }, onMove = { overlays.menu = null; haptic.perform(FolioHaptic.PickedUp); homeEdit.start() },
                onAddOrRemove = { if (app.isShortcut) model.deleteShortcut(app) else model.setPinned(app.id, !pinned); overlays.menu = null },
                onCreateFolder = { overlays.newFolder = app.id; overlays.menu = null }, hasFolders = state.folders.any { app.id !in it.appIds },
                onWidgets = openWidgetsFor,
                onToggleHidden = { model.setHidden(app.id, app.id !in state.hiddenApps); overlays.menu = null },
                onInfo = { onAppInfo(app); overlays.menu = null },
                onRename = { overlays.rename = app.id; overlays.menu = null },
                onEditIcon = if (app.isShortcut) null else {{ overlays.iconEditor = app.id; overlays.menu = null }},
                onStack = if (pinned) {{ overlays.stackEditor = app.id; overlays.menu = null }} else null,
                onRemoveApp = { overlays.removeApp = app.id; overlays.menu = null },
                onDeleteApp = if (!app.isShortcut && canDelete(cameWithPhone(launcherActivity, app), app.isWork)) {{
                    overlays.menu = null; deleteApp(app) }} else null,
                iconActions = if (!FeatureGate.ICON_ACTIONS.isOpen(launcherActivity) || SafeMode.active) emptyList()
                    else iconActionMenuRows(state.iconActions[app.id]) { ref -> ActionRunner.run(launcherActivity, ref, ActionSource.ICON) },
                categoryChoice = if (overlays.libraryMenu != app.id || app.isShortcut || !FeatureGate.LIBRARY_REVAMP.isOpen(launcherActivity)) null else {
                    val builtIn = LibraryCategory.of(launcherActivity.packageManager, (app.iconFrom ?: app).component.packageName)
                    val organization = state.libraryOrganization
                    CategoryChoice(LibraryOrganizer.resolve(app.packageName, organization) { builtIn },
                        LibraryOrganizer.choosable.map { it to (organization.prefs(it).name ?: stringResource(it.title)) }) { chosen ->
                        model.setLibraryCategory(app.packageName, chosen, builtIn); overlays.menu = null
                    }
                })
        }
        appsById[overlays.removeApp]?.let { app ->
            val onHome = state.layout.indexOfShortcut(app.id) != null
            val options = remember(app.id, app.iconFrom, onHome) { removeOptions(cameWithPhone(launcherActivity, app), app.isWork, onHome) }
            RemoveAppAlert(app, options, onDismiss = { overlays.removeApp = null }, onChoice = { choice ->
                overlays.removeApp = null
                when (choice) {
                    RemoveChoice.DELETE -> deleteApp(app)
                    RemoveChoice.HIDE -> model.setHidden(app.id, true)
                    RemoveChoice.REMOVE_FROM_HOME -> model.setPinned(app.id, false)
                    RemoveChoice.APP_INFO -> onAppInfo(app)
                }
            })
        }
        appsById[overlays.iconEditor]?.let { app ->
            ModalBottomSheet(onDismissRequest = { overlays.iconEditor = null }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
                AppIconEditor(app, state.appIconStyles[app.id] ?: AppIconOverride(), onChange = { model.setAppIconStyle(app.id, it) }, onDone = { overlays.iconEditor = null },
                    actions = if (FeatureGate.ICON_ACTIONS.isOpen(launcherActivity) && !SafeMode.active) state.iconActions[app.id] ?: IconActions() else null,
                    // The real apps: while Screenshot Mode swaps them, Home's state carries the stand-ins' names.
                    apps = model.state.collectAsStateWithLifecycle().value.apps, onActions = { model.setIconActions(app.id, it) })
            }
        }
        appsById[overlays.rename]?.let { app ->
            RenameAppAlert(app, onDismiss = { overlays.rename = null }, onRename = { model.renameApp(app.id, it); overlays.rename = null })
        }
        // A photo chosen for the wallpaper (picked on the Wallpaper page, shared to Folio, or from the Edit menu) opens full screen here to
        // frame and blur, so Set and Cancel both land on Home. With the gate closed the Wallpaper page's own preview rows do it.
        launcherActivity.backgrounds.previewBitmap?.takeIf { launcherActivity.backgrounds.previewPending && !state.systemWallpaper && wallpaperFraming }?.let { photo ->
            PhotoFrameDialog(photo, state, launcherActivity.backgrounds::cancelPreview) { crop, adjust -> launcherActivity.backgrounds.applyPreview(crop, adjust) }
        }
        if (customizeHome) CustomizeHomeSheet(sample = state.apps.firstOrNull(), style = state.iconStyle, tint = state.iconTint,
            tintFromWallpaper = state.iconTintFromWallpaper, onStyle = { model.setIconStyle(it, state.iconTint) },
            onTintFromWallpaper = { model.setIconTintFromWallpaper(true) },
            onTint = { model.setIconTintFromWallpaper(false); model.setIconStyle(IconStyle.TINTED, it) },
            onDone = { customizeHome = false })
        // Liquid Glass is edited on Home, like the icon looks above: Settings closes and this short sheet opens over Home.
        if (liquidGlassSheet) LiquidGlassSheet(savedGlass, model::setLiquidGlass, dark = palette.dark, inkDark = homeInk.dark, dim = dim,
            onDone = { liquidGlassSheet = false })
        overlays.emptyCell?.let { index ->
            HomeEditMenu(anchor = editPillBounds.takeIf { homeEdit.active }, onDismiss = { overlays.emptyCell = null }, openRequests = editMenuOpens,
                onWidgets = {
                    picker.targetIndex = index; picker.exactTarget = true; picker.slot = model.nextWidgetSlot(); picker.packageName = null; picker.profileSerial = null
                    sheet = "widgets"
                }, onWallpaper = { sheet = "settings:wallpaper" },
                onPhoto = { if (wallpaperFraming) launcherActivity.chooseWallpaperPhoto() else sheet = "settings:wallpaper" },
                onLook = { customizeHome = true },
                onCustomize = { sheet = "settings" },
                onPageOverview = openPageOverview,
                onAddPage = if (focusLock == null) {{ val page = model.addPage(); if (page >= 0) scope.launch { pager.animateScrollToPage(page) } }} else null,
                onRemovePage = if (focusLock == null && homeCellPage(index) == homePages - 1 && homePages > 1 && state.layout.contentPageCount < homePages) {{
                    if (model.removeLastEmptyPage()) scope.launch { pager.animateScrollToPage(homePages - 2) }
                }} else null)
        }
        if (pageOverview) {
            val real by model.state.collectAsStateWithLifecycle()
            // Moving or hiding pages renumbers them: the page each screen rested on, and the saved one, follow the page they were on.
            fun pagesChanged(oldShown: List<Int>, order: List<Int>?) {
                val newShown = FocusPages.shown(model.state.value)
                fun follow(index: Int) = if (index < 0) index else HomePages.followShownIndex(index, oldShown, order, newShown)
                savedPage = follow(savedPage); lastHomePage = follow(lastHomePage)
                homeMemory = HomePageMemory(follow(homeMemory.cover), follow(homeMemory.inner))
                if (order != null) overviewReal = HomePages.remapPage(overviewReal, order)
            }
            val finish: (Int?) -> Unit = { open ->
                pageOverview = false
                val shown = FocusPages.shown(model.state.value)
                val goTo = open ?: overviewReal
                val index = shown.indexOf(goTo).takeIf { it >= 0 } ?: shown.indices.minByOrNull { kotlin.math.abs(shown[it] - goTo) } ?: 0
                scope.launch { pager.scrollToPage(index.coerceIn(0, maxOf(0, shown.size - 1))) }
            }
            PageOverview(layout = real.layout, hidden = real.hiddenPages, appRows = real.homeAppRows, currentPage = overviewReal,
                canUndo = real.canUndoEdit,
                onMove = { from, to ->
                    val before = FocusPages.shown(model.state.value)
                    model.movePage(from, to)?.let { order -> pagesChanged(before, order) }
                },
                onSetHidden = { page, hide ->
                    val before = FocusPages.shown(model.state.value)
                    model.setPageHidden(page, hide).also { if (it) pagesChanged(before, null) }
                },
                // Adding and removing a page work on the real pages, so they are allowed while pages are hidden (not while a Focus limits them).
                onAddPage = { model.addPage() },
                onRemoveLast = { model.removeLastEmptyPage() },
                onUndo = {
                    val before = FocusPages.shown(model.state.value)
                    // An undone move sends the pages back, so the page Home is on goes with it.
                    val order = model.undoPageOrder()
                    if (model.undoEdit()) pagesChanged(before, order)
                },
                onOpen = { page -> finish(page) },
                onDone = { finish(null) })
        }
        revealFolderPage?.let { page ->
            LaunchedEffect(page, homePages) { if (page < homePages) { pager.animateScrollToPage(page); revealFolderPage = null } }
        }
        overlays.newFolder?.let { firstId ->
            val first = appsById[firstId]
            // Existing folders first (the only other way in is dragging onto one), then a new folder with another app.
            val folders = state.folders.filter { firstId !in it.appIds }
            AlertDialog(onDismissRequest = { overlays.newFolder = null },
                title = { Text(when {
                    first == null -> stringResource(if (folders.isEmpty()) R.string.create_folder else R.string.add_to_folder)
                    folders.isEmpty() -> stringResource(R.string.create_folder_with_1_s, first.label)
                    else -> stringResource(R.string.add_1_s_to_a_folder, first.label)
                }) },
                text = { LazyColumn(Modifier.heightIn(max = 420.dp).testTag("folder-app-picker")) {
                    items(folders, key = { it.id }) { folder ->
                        TextButton(onClick = { model.addAppToFolder(folder.id, firstId); overlays.newFolder = null },
                            modifier = Modifier.fillMaxWidth().testTag("folder-add-${folder.id}")) {
                            Icon(Icons.Rounded.Folder, null, Modifier.size(20.dp)); Spacer(Modifier.width(10.dp))
                            Text("${folder.title} (${folder.appIds.size})", Modifier.weight(1f))
                        }
                    }
                    if (folders.isNotEmpty()) item("new-folder-header") {
                        Text(stringResource(R.string.new_folder_with), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .6f),
                            modifier = Modifier.padding(start = FolioSpace.MEDIUM.dp, top = FolioSpace.COMFY.dp, bottom = FolioSpace.TINY.dp))
                    }
                    items(pickerApps(state).filter { it.id != firstId && it.available && canStartFolderWith(state.layout, it.id) }, key = { it.id }) { second ->
                        TextButton(onClick = {
                            val preferredPage = state.layout.indexOfShortcut(firstId)?.let(::homeCellPage)
                                ?.takeIf { it >= 0 || expandedWorkspace } ?: lastHomePage.coerceIn(0, homePages - 1)
                            val blocked = state.widgetPlacements.flatMapTo(mutableSetOf()) { it.coveredIndices() }
                            val pages = (if (expandedWorkspace) listOf(-1) else emptyList()) + (0 until homePages)
                            val targetIndex = newFolderCell(state.layout, firstId, second.id, preferredPage, pages, blocked) { homeCellShown(it, homeAppRows) }
                            // Another page, or a new one, would leave the folder out of sight, so Home turns to it.
                            val made = model.createFolder(firstId, second.id, targetIndex, newFolderTitle) != null
                            if (made) undoNote = UndoNote(model.state.value.editRevision, R.string.folder_created)
                            if (made && homeCellPage(targetIndex) != preferredPage) revealFolderPage = homeCellPage(targetIndex)
                            overlays.newFolder = null
                        }, modifier = Modifier.fillMaxWidth().testTag("folder-app-${second.id}")) {
                            Text(second.label, Modifier.fillMaxWidth())
                        }
                    }
                } }, confirmButton = { TextButton(onClick = { overlays.newFolder = null }) { Text(stringResource(R.string.cancel)) } })
        }
        overlays.folder?.let { id ->
            state.folders.firstOrNull { it.id == id }?.let { folder ->
                val blocked = state.widgetPlacements.flatMapTo(mutableSetOf()) { it.coveredIndices() }
                val destinationPages = (if (expandedWorkspace) listOf(-1) else emptyList()) + (0 until homePages)
                val homeDestinations = destinationPages.mapNotNull { destinationPage ->
                    (0 until HOME_CELLS).map { homeCellIndex(destinationPage, it) }
                        .firstOrNull { it !in blocked && homeCellShown(it, homeAppRows) && state.layout.slotAt(it) == null }
                }
                FolderPanel(folder, appsById, drag, pager.currentPage, homeDestinations,
                    dockVacancies = state.dock.indices.filter { state.dock[it] == null },
                    onDismiss = { overlays.folder = null }, closeRequests = overlays.folderCloseRequests, onRename = { model.renameFolder(id, it) },
                    color = state.folderColors[id], onColor = { model.setFolderColor(id, it) },
                    size = if (folderEditing) state.folderSizes[id] else null, onSize = { model.setFolderSize(id, it) }, editing = folderEditing, resizable = homeEdit.active,
                    onReorder = { appId, index -> model.moveFolderApp(id, appId, index) },
                    onSortAlphabetically = { model.sortFolderAlphabetically(id) },
                    onCarryStart = if (folderEditing) {{ app ->
                        // The same pick-up as holding an app on Home: Home's own drag now has the icon, and Home goes into jiggle mode.
                        focus.clearFocus(); keyboard?.hide(); haptic.perform(FolioHaptic.PickedUp)
                        homeEdit.start()
                    }} else null,
                    onCarryFinish = { cancelled -> finishDrag(cancelled); overlays.folder = null },
                    homeRootOnScreen = { val at = IntArray(2); homeView.getLocationOnScreen(at); androidx.compose.ui.geometry.Offset(at[0].toFloat(), at[1].toFloat()) },
                    // A Focus that hides Home pages locks editing, so there is nothing for Add Apps to do then.
                    onLaunch = onLaunchFrom, onAddApps = if (focusLock == null) {{ overlays.addToFolder = id }} else null,
                    onMoveOut = { appId, destination ->
                        if (model.removeAppFromFolder(id, appId, destination)) overlays.folder = model.folder(id)?.id
                    })
            } ?: LaunchedEffect(id) { overlays.folder = null }
        }
        launcherActivity.backups.preview?.let { preview ->
            LayoutRestorePreview(preview, onRestore = {
                launcherActivity.backups.applyImport(); sheet = ""
            }, onCancel = launcherActivity.backups::cancelImport)
        }
        if (launcherActivity.backups.pickerPending) AlertDialog(onDismissRequest = {}, dismissible = false,
            title = { Text(stringResource(R.string.layout_document)) },
            text = { Text(stringResource(R.string.the_system_document_picker_is_still_open)) },
            confirmButton = { TextButton(onClick = { launcherActivity.backups.resumePendingPicker() },
                modifier = Modifier.testTag("backup-picker-resume")) { Text(stringResource(R.string.resume)) } },
            dismissButton = { TextButton(onClick = launcherActivity.backups::cancelImport,
                modifier = Modifier.testTag("backup-picker-cancel")) { Text(stringResource(R.string.cancel)) } })
        if (launcherActivity.backgrounds.pickerPending && !launcherActivity.backgrounds.loading) AlertDialog(
            onDismissRequest = {}, dismissible = false, title = { Text(stringResource(R.string.background_photo)) },
            text = { Text(stringResource(R.string.the_photo_picker_was_interrupted_resume)) },
            confirmButton = { TextButton(onClick = launcherActivity.backgrounds::choosePhoto,
                modifier = Modifier.testTag("background-picker-resume")) { Text(stringResource(R.string.resume)) } },
            dismissButton = { TextButton(onClick = launcherActivity.backgrounds::cancelPendingSelection,
                modifier = Modifier.testTag("background-picker-cancel")) { Text(stringResource(R.string.cancel)) } })
        // A short confirmation ("Layout backup saved.") is a notice in Home's island, which nothing has to dismiss; a problem,
        // or a long message the person has to read (what a restore did, which widgets to reconnect), keeps its dialog.
        launcherActivity.backups.successMessage?.takeIf { launcherActivity.backups.errorMessage == null && it.length <= SHORT_CONFIRMATION &&
            !launcherActivity.backups.canUndoRestore }?.let { message ->
            LaunchedEffect(message) { IslandEvents.notice(launcherActivity, message); launcherActivity.backups.clearMessage() }
        }
        (launcherActivity.backups.errorMessage ?: launcherActivity.backups.successMessage)?.takeIf { it.length > SHORT_CONFIRMATION ||
            launcherActivity.backups.errorMessage != null || launcherActivity.backups.canUndoRestore }?.let { message ->
            // With Undo on it, the message waits for OK or Undo: a stray tap outside or Back would lose Undo with no warning.
            val undoOffered = launcherActivity.backups.canUndoRestore
            AlertDialog(onDismissRequest = if (undoOffered) ({}) else launcherActivity.backups::clearMessage, dismissible = !undoOffered,
                title = { Text(if (launcherActivity.backups.errorMessage != null) stringResource(R.string.layout_backup_problem) else stringResource(R.string.layout_backup)) },
                // A full restore's message runs to several sentences; on the cover screen with large text it scrolls.
                text = { Column(Modifier.verticalScroll(rememberScrollState())) { Text(message) } },
                confirmButton = { TextButton(onClick = launcherActivity.backups::clearMessage) { Text(stringResource(R.string.ok)) } },
                // A full restore changes settings, theme and wallpaper as well as Home: Undo puts all of it back in one tap.
                dismissButton = if (launcherActivity.backups.canUndoRestore) ({
                    TextButton(onClick = launcherActivity.backups::undoRestore, modifier = Modifier.testTag("layout-restore-undo")) { Text(stringResource(R.string.undo)) }
                }) else null)
        }
        widgets.failureMessage?.let { message ->
            AlertDialog(onDismissRequest = widgets::clearFailure, title = { Text(stringResource(R.string.widget_not_added)) },
                text = { Text(message, Modifier.testTag("widget-bind-error")) },
                confirmButton = { TextButton(onClick = widgets::clearFailure) { Text(stringResource(R.string.ok)) } })
        }
        if (widgets.pendingPlacement != null && widgets.setupStatus != null) {
            AlertDialog(onDismissRequest = {}, dismissible = false, title = { Text(stringResource(R.string.finish_widget_setup)) },
                text = { Text(stringResource(R.string.the_widget_is_waiting_at_its_chosen_spot)) },
                confirmButton = { TextButton(onClick = widgets::finishPendingSetup,
                    modifier = Modifier.description(R.string.continue_widget_setup)) { Text(stringResource(R.string.finish_setup)) } },
                dismissButton = { TextButton(onClick = { leaveTemporaryWidgetPage(); widgets.cancelPendingSetup() },
                    modifier = Modifier.description(R.string.cancel_widget_setup)) { Text(cancelLabel) } })
        }
        widgets.reconfigureWidgetId?.let {
            AlertDialog(onDismissRequest = {}, dismissible = false, title = { Text(stringResource(R.string.widget_settings)) },
                text = { Text(stringResource(R.string.widget_settings_were_interrupted_resume)) },
                confirmButton = { TextButton(onClick = widgets::finishPendingReconfigure,
                    modifier = Modifier.testTag("widget-reconfigure-resume")) { Text(stringResource(R.string.resume)) } },
                dismissButton = { TextButton(onClick = widgets::cancelPendingReconfigure,
                    modifier = Modifier.testTag("widget-reconfigure-cancel")) { Text(stringResource(R.string.cancel)) } })
        }
        }
    } } }
    }
}

// Keeps a block in its own compiled method. Home's content lambda outgrew 256 registers, and R8 then wrote a
// register into an 8-bit slot, so optimized builds failed ART verification at launch (24 and 27 Oct 2026). It was
// back at 253 of 256 before the pager, dock and page strip moved into their own methods; it is about 190 now.
// tools/check-dex-registers.py fails if any Folio method crosses 256 again.
@Composable
private fun BoxScope.OwnMethod(content: @Composable BoxScope.() -> Unit) = content()

/**
 * App Library side margins: Home's 16dp, plus room for the Side Bar's status capsule on whichever side it sits. When the
 * page spans the window (dock at the bottom, nothing beside it) the far side gets the same 16dp, so the library is centered.
 */
internal fun libraryEdges(statusInCorner: Boolean, dockWidth: Float, leftHanded: Boolean, spansWindow: Boolean = false): PaddingValues {
    val rail = if (statusInCorner) (dockWidth + 28f).dp else if (spansWindow) 16.dp else 0.dp
    return if (leftHanded) PaddingValues(start = rail.coerceAtLeast(16.dp), end = if (statusInCorner || spansWindow) 16.dp else 0.dp)
    else PaddingValues(start = 16.dp, end = rail)
}

/** Shown while Folio is open as an app, before it's the Home app: says so, and offers both ways forward. */
@Composable
internal fun PreviewBar(onUseAsHome: () -> Unit, onExit: () -> Unit) {
    val ink = LocalHomeInk.current
    Row(Modifier.padding(bottom = FolioSpace.SNUG.dp).heightIn(min = 48.dp).clip(RoundedCornerShape(FolioRadius.PANEL.dp))
        .background(Glass.copy(alpha = LocalGlassLook.current.widget)).border(1.dp, LocalGlassLook.current.outlineColor, RoundedCornerShape(FolioRadius.PANEL.dp))
        .padding(start = FolioSpace.LARGE.dp, end = FolioSpace.TINY.dp).testTag("home-setup"), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.preview), color = ink.secondary, fontSize = FolioType.SUBHEAD.sp, modifier = Modifier.semantics { heading() })
        Spacer(Modifier.width(12.dp))
        // The close button is measured first (the label takes the rest, over two lines if it must), so large text never pushes it off the bar.
        Text(stringResource(R.string.use_as_home), color = LocalAccent.current.ink, fontSize = FolioType.SUBHEAD.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false).clip(RoundedCornerShape(FolioRadius.ROW.dp)).clickable(onClick = onUseAsHome)
                .heightIn(min = 48.dp).wrapContentHeight().padding(horizontal = FolioSpace.SMALL.dp).testTag("preview-use-as-home"))
        IconButton(onClick = onExit, Modifier.size(48.dp).testTag("preview-exit")) {
            Icon(Icons.Rounded.Close, stringResource(R.string.exit_preview), tint = ink.secondary, modifier = Modifier.size(18.dp))
        }
    }
}

/** A backup message this short is shown as an island notice; longer ones stay a dialog, because they have to be read. */
private const val SHORT_CONFIRMATION = 48

/**
 * The notice for a saved Home layout Folio couldn't read. One saved by a newer Folio (a downgrade) isn't damaged:
 * updating Folio reads it again, so it says that and offers no Start Fresh.
 */
@Composable
internal fun DamagedLayoutDialog(newerFolio: Boolean, onRestore: () -> Unit, onNotNow: () -> Unit, onStartFresh: () -> Unit) {
    AlertDialog(onDismissRequest = onNotNow,
        title = { Text(stringResource(if (newerFolio) R.string.home_layout_saved_by_newer_folio else R.string.your_home_layout_couldn_t_be_loaded)) },
        text = { Text(stringResource(if (newerFolio) R.string.home_layout_saved_by_newer_folio_detail else R.string.folio_kept_your_saved_layout_untouched)) },
        confirmButton = { TextButton(onClick = onRestore) { Text(stringResource(R.string.restore_2)) } },
        dismissButton = { Row {
            TextButton(onClick = onNotNow) { Text(stringResource(R.string.not_now)) }
            if (!newerFolio) TextButton(onClick = onStartFresh) { Text(stringResource(R.string.start_fresh), color = FolioColors.Red) }
        } })
}

/**
 * The full dock's refusal: two slow swings, left then right, then rest. Slow on purpose (WCAG 2.3.1): the old five
 * steps of 55 ms turned about nine times a second, which is too close to a flicker for people prone to seizures.
 */
internal val DOCK_SHAKE_STEPS = listOf(-6f, 6f, 0f)
internal const val DOCK_SHAKE_STEP_MS = 120

/** How long Home's placement must hold still before the dev trail records it. */
internal const val LAYOUT_LINE_SETTLE_MS = 300L
