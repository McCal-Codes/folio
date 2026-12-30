package com.mccal.folio

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.zIndex
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.material.icons.rounded.AddCircle
import androidx.compose.material.icons.rounded.SortByAlpha
import kotlinx.coroutines.launch

@Composable
internal fun FolderPanel(
    folder: FolderEntry, apps: Map<String, AppEntry>, drag: HomeDragState, page: Int,
    homeDestinations: List<Int>, dockVacancies: List<Int>, onDismiss: () -> Unit,
    /** Rises when something outside the panel (a Home press) asks it to close; the panel then runs its own close, so it zooms back into its tile. */
    closeRequests: Int = 0,
    onRename: (String) -> Unit, onLaunch: (AppEntry, android.graphics.Rect?) -> Unit,
    onMoveOut: (String, DropTarget) -> Unit,
    color: Long? = null, onColor: (Long?) -> Unit = {}, onAddApps: (() -> Unit)? = null,
    size: FolderSize? = null, onSize: (FolderSize?) -> Unit = {},
    onReorder: (String, Int) -> Unit = { _, _ -> }, onSortAlphabetically: (() -> Unit)? = null,
    /** Resize, reorder by drag, drag out past the edge and Sort A to Z: [FeatureGate.FOLDER_EDITING]. */
    editing: Boolean = true,
    /** The resize mark shows only while Home is in edit mode (jiggle); a folder can be opened then, so that is where it is resized. */
    resizable: Boolean = true,
    /**
     * Carrying an app out of the folder, like iPhone: once it crosses the card's edge the folder steps aside and Home's own
     * drag takes over, so the icon can be put on any cell, page or dock slot, with the others making room. [homeRootOnScreen]
     * is where Home's coordinates start on the screen, since this panel is its own window. Null turns the hand-over off and
     * the app lands on the first free cell instead.
     */
    onCarryStart: ((AppEntry) -> Unit)? = null, onCarryFinish: (cancelled: Boolean) -> Unit = {},
    homeRootOnScreen: () -> androidx.compose.ui.geometry.Offset = { androidx.compose.ui.geometry.Offset.Zero },
) {
    // The Performance log counts the frames while the folder opens (its entrance runs well inside this).
    LaunchedEffect(Unit) {
        PerfLog.begin(PerfScenario.FOLDER)
        try { kotlinx.coroutines.delay(700) } finally { PerfLog.end(PerfScenario.FOLDER) }
    }
    var title by rememberSaveable(folder.id) { mutableStateOf(folder.title) }
    // Zoom in from the folder's tile on Home and back into it on close, like iPhone folders.
    val appear = remember(folder.id) { androidx.compose.animation.core.Animatable(0f) }
    val scope = rememberCoroutineScope()
    var closing by remember(folder.id) { mutableStateOf(false) }
    // True from the moment an app is carried past the card's edge: the panel is drawn at zero opacity but stays, because
    // it is the window that has the finger and has to keep receiving it until the app is let go.
    var carrying by remember(folder.id) { mutableStateOf(false) }
    // Home has been told the carried app was let go. A drag that ends can still be followed by its own cancel callback when the
    // panel is torn down, and Home must hear about the end once, not twice.
    val carryHandled = remember(folder.id) { booleanArrayOf(false) }
    val carryFade by androidx.compose.animation.core.animateFloatAsState(if (carrying) 0f else 1f,
        FolioMotion.spring(FolioMotion.Quick), label = "folder carry fade")
    // The 0.6.9 motion pass (MO5, the Lab's "Grow from the icon"): the apps settle in one after another and leave together.
    val pass = FolioMotion.v2
    val still = pass && LocalReduceMotion.current
    val entrance = remember(folder.id) { mutableStateMapOf<String, androidx.compose.animation.core.Animatable<Float, androidx.compose.animation.core.AnimationVector1D>>() }
    val close: () -> Unit = {
        if (!closing) { closing = true; scope.launch {
            if (pass) entrance.values.forEach { launch { it.animateTo(0f, FolioMotion.spring(FolioMotion.Firm)) } }
            appear.animateTo(0f, FolioMotion.spring(FolioMotion.Firm)); onDismiss()
        } }
    }
    val closeRequestsAtOpen = remember(folder.id) { closeRequests }
    LaunchedEffect(closeRequests) { if (closeRequests != closeRequestsAtOpen) close() }
    // Android 15+ runs a window that gives no motion hint at 60 Hz on a 120 Hz Fold. While the folder opens or closes, ask for the
    // display's top rate: here for Home's window (its tile, dim and blur move too), and again inside the Dialog for the panel's own window.
    val moving = appear.isRunning || closing || entrance.values.any { it.isRunning }
    RequestFastFrames(moving)
    val tile = remember(folder.id) { IconBounds.of(folder.id) }
    var panelBounds by remember { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
    DisposableEffect(folder.id) { onDispose { if (title.isNotBlank() && title != folder.title) onRename(title) } }
    DisposableEffect(drag, folder.id) {
        drag.activeSourceScope = folder.id
        onDispose { if (drag.activeSourceScope == folder.id) drag.activeSourceScope = null }
    }
    LaunchedEffect(folder.id) { appear.animateTo(1f, FolioMotion.spring(FolioMotion.Appear)) }
    // Home reads how far this folder has opened: its tile hands over to the panel, and Home steps back (FolderOpening).
    DisposableEffect(folder.id) {
        FolderOpening.id = folder.id
        onDispose { if (FolderOpening.id == folder.id) { FolderOpening.id = null; FolderOpening.progress = 0f } }
    }
    // An app carried out past the card's edge fades the panel away (carryFade), and Home comes forward with it: left stepped back,
    // Home drew the carried icon and the folder's own tile where they were not (beta 9: the icon sat about 86 by 76 px up and left
    // of the finger on the dev Fold, and the folder's tile stayed hidden, so a drop on it went back in with no cue).
    LaunchedEffect(folder.id) { snapshotFlow { FolderOpening.shown(appear.value, carryFade) }.collect { FolderOpening.progress = it } }
    LaunchedEffect(folder.id, pass) {
        if (!pass) return@LaunchedEffect
        folder.appIds.forEachIndexed { i, id ->
            val a = entrance.getOrPut(id) { androidx.compose.animation.core.Animatable(if (still) 1f else 0f) }
            if (!still) launch { kotlinx.coroutines.delay(FolderOpening.FIRST_APP_MS + i * FolderOpening.STAGGER_MS); a.animateTo(1f, FolioMotion.spring(FolioMotion.Quick)) }
        }
    }
    val folderLook = LocalFolderLook.current
    val solidGlass = LocalSolidGlass.current
    // Home's blur follows the folder's own opening, in the frame it draws (FolderBlur), so it arrives with the dim and the card rather than
    // after them, and it fades out with the folder or while an app is carried out onto Home. Reduce Transparency has no blur: the stronger dim and a solid card do the work.
    RegisterFolderBlur { FolderBackdrop.blurLevel(appear.value * carryFade, solidGlass) }
    // Mirrors Configuration.fitsRegularHomeLayout() (SizeClass.kt): the same signal every other screen already
    // uses to tell the cover screen apart from the unfolded inner screen, so a resized folder stays hinge-safe -
    // never past the inner screen's own ceiling, and never past the cover screen's narrower one.
    val config = LocalConfiguration.current
    val regular = remember(config) { config.fitsRegularHomeLayout() }
    val minFolderW = 280f; val minFolderH = 220f
    val maxFolderW = if (regular) 640f else 520f
    val maxFolderH = if (regular) 620f else 560f
    // folderW and folderH are the size made by hand (or saved from one); -1 means none yet, and the card then fits its apps
    // (FolderSizing.card). The room it may take depends on the title/swatches/Add Apps header's own measured height (it can wrap,
    // grow with text scale, etc.) plus the real inset-adjusted window below, not a flat fraction of the screen - a flat fraction
    // is what used to leave the card with almost no bottom margin, its rounded corners reading as hard edges because there was no
    // visible gap left to round into.
    var folderW by remember(folder.id) { mutableFloatStateOf(size?.width?.coerceIn(minFolderW, maxFolderW) ?: -1f) }
    var folderH by remember(folder.id) { mutableFloatStateOf(size?.height?.coerceIn(minFolderH, maxFolderH) ?: -1f) }
    val density = LocalDensity.current.density
    // A real Dialog (its own window), not an inline overlay in MainActivity's shared window: measured directly
    // (Compose onGloballyPositioned on this scrim), the shared window's content stopped 104 dp short of the true
    // top and 39 dp short of the bottom here specifically - a genuine measure constraint, immune to
    // enableEdgeToEdge, setDecorFitsSystemWindows, layoutInDisplayCutoutMode and even the legacy
    // FLAG_LAYOUT_NO_LIMITS, all tried and measured with zero effect. AppContextMenu.kt and WidgetContextMenu.kt
    // already sidestep this the same way, with their own window and their own decorFitsSystemWindows = false.
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnBackPress = false)) {
        // Predictive back: the folder shrinks toward its icon as you swipe, and closes (or springs back) when you let go.
        // Inside the Dialog, on its own window's dispatcher: Back goes to the folder's window while it is open.
        DialogPredictiveBack(enabled = !closing, onProgress = { p -> scope.launch { appear.snapTo(1f - .35f * p) } },
            onCancel = { scope.launch { appear.animateTo(1f, FolioMotion.spring(FolioMotion.Quick)) } }, onBack = close)
        RequestFastFrames(moving)
        val view = LocalView.current
        NoSystemDim()
        LaunchedEffect(view) {
            (view.parent as? DialogWindowProvider)?.window?.let { w ->
                androidx.core.view.WindowCompat.getInsetsController(w, w.decorView).apply {
                    systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    hide(androidx.core.view.WindowInsetsCompat.Type.statusBars())
                }
            }
        }
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = appear.value.coerceIn(0f, 1f) * carryFade }.background(FolderBackdrop.scrim(solidGlass))
        .clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClickLabel = stringResource(R.string.close_folder),
            onClick = close,
        )
        .testTag("folder-panel"),
        contentAlignment = Alignment.Center) {
        // The scrim above stays full-bleed under the island/camera; only the centered content needs to clear it -
        // same split TopPanels.kt uses. Without this, a short folder centers high enough to land under the island.
        // imePadding lives here too, not on the scrim above: it was shrinking the scrim's own painted bounds on
        // some OEM builds (Samsung's inset reporting folds the status bar into the ime-adjacent region while a
        // text field exists in the tree, even unfocused), leaving a lighter, un-scrimmed strip at the very top.
        BoxWithConstraints(Modifier.windowInsetsPadding(WindowInsets.folioSafeTop).navigationBarsPadding().imePadding(), contentAlignment = Alignment.Center) {
        var headerHeightPx by remember { mutableFloatStateOf(0f) }
        val marginDp = FolioSpace.XL.dp
        // The header (title, swatches, Add Apps) can wrap or grow with text scale, so its real measured height,
        // not a guess, is what the card's own height budgets around - the same margin above and below either side.
        val availableH = (maxHeight - with(LocalDensity.current) { headerHeightPx.toDp() } - marginDp * 2)
            .coerceAtLeast(minFolderH.dp)
        val effectiveMaxFolderH = minOf(maxFolderH.dp, availableH).value
        val handMade = folderW >= 0f && folderH >= 0f
        val card = FolderSizing.card(
            count = folder.appIds.count { apps[it] != null },
            handMade = if (handMade) FolderSize(folderW, folderH) else null,
            screenWidth = config.screenWidthDp.toFloat(), fontScale = LocalDensity.current.fontScale, regular = regular,
            maxHeight = effectiveMaxFolderH, columnSetting = folderLook.columns,
            profileLine = folder.appIds.any { id -> apps[id]?.let { it.isWork || !it.available } == true })
        val cardW = card.width; val cardH = card.height
        val latestCard by rememberUpdatedState(card)
        // A fold/unfold while open moves the ceiling live, and so does the header's own height (e.g. Reduce
        // Motion toggling text scale); follow both instead of leaving the card sitting where it no longer fits.
        LaunchedEffect(minFolderW, maxFolderW, minFolderH, effectiveMaxFolderH) {
            if (folderW >= 0f) folderW = folderW.coerceIn(minFolderW, maxFolderW)
            if (folderH >= 0f) folderH = folderH.coerceIn(minFolderH, effectiveMaxFolderH)
        }
        val hinge = LocalHinge.current?.takeIf { it.active && it.vertical }
        val targetDisplacementPx = remember(hinge, regular, tile, config.screenWidthDp, density) {
            val screenWidthPx = config.screenWidthDp * density
            if (hinge != null && hinge.vertical) {
                val leftHalfCenter = hinge.startPx / 2f
                val rightHalfCenter = (hinge.endPx + screenWidthPx) / 2f
                val isLeft = (tile?.exactCenterX() ?: (screenWidthPx / 2f)) < (hinge.startPx + hinge.endPx) / 2f
                val center = if (isLeft) leftHalfCenter else rightHalfCenter
                center - (screenWidthPx / 2f)
            } else if (regular && config.screenWidthDp >= 600 && tile != null) {
                val isLeft = tile.exactCenterX() < screenWidthPx / 2f
                val center = if (isLeft) screenWidthPx / 4f else screenWidthPx * 3f / 4f
                center - (screenWidthPx / 2f)
            } else {
                0f
            }
        }
        val animatedDisplacementDp by animateDpAsState(
            // Never so far that the card leaves the screen: a 640 dp card does not fit in a 375 dp half, so it sits as close to the half as fits.
            targetValue = folderDisplacementDp(targetDisplacementPx / density, config.screenWidthDp.toFloat(), cardW).dp,
            animationSpec = FolioMotion.spring(FolioMotion.Settle),
            label = "folder fold displacement" // english-only
        )
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier
            .offset(x = animatedDisplacementDp)
            .onGloballyPositioned { panelBounds = it.boundsInWindow() }
            .graphicsLayer {
                val p = appear.value
                if (still) {
                    // Reduce Motion with the pass: the folder fades in where it opens; nothing scales or moves.
                    alpha = p.coerceIn(0f, 1f)
                } else if (tile != null && panelBounds.width > 0f) {
                    val start = (tile.width() / panelBounds.width).coerceIn(.08f, 1f)
                    val s = start + (1f - start) * p; scaleX = s; scaleY = s
                    translationX = (tile.exactCenterX() - panelBounds.center.x) * (1f - p)
                    translationY = (tile.exactCenterY() - panelBounds.center.y) * (1f - p)
                    // With the pass the tile cross-fades into the panel over the first fifth, then only the contents fade.
                    alpha = if (pass) (p / FolderOpening.HANDOVER).coerceIn(0f, 1f) else (p * 1.8f).coerceIn(0f, 1f)
                } else { val s = .86f + .14f * p; scaleX = s; scaleY = s }
            }) {
        // Just the title and a small options button: color and Add Apps used to sit inline below it always
        // visible, which was a lot to look at before you'd even opened an app. Both now live in one popup off
        // the button, the same anchored-menu pattern FolderChild's own "..." button already uses below.
        var folderMenu by remember { mutableStateOf(false) }
        Row(verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(bottom = FolioSpace.COMFY.dp)
                .onGloballyPositioned { headerHeightPx = it.size.height.toFloat() }
                .graphicsLayer { if (pass) alpha = FolderOpening.contentAlpha(appear.value) }) {
            Spacer(Modifier.size(FolioTouch.MIN.dp))
            androidx.compose.foundation.text.BasicTextField(title, { title = it },
                Modifier.weight(1f, fill = false).widthIn(max = 320.dp).testTag("folder-name"), singleLine = true,
                textStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = 28.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(Color.White),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { if (title.isNotBlank()) onRename(title) }))
            Box {
                IconButton(onClick = { folderMenu = true }, Modifier.size(FolioTouch.MIN.dp).testTag("folder-options")) {
                    Icon(Icons.Rounded.MoreVert, stringResource(R.string.folder_options), tint = Color.White)
                }
                FolioMenuPopup(folderMenu, onDismiss = { folderMenu = false }, tag = "folder-options") {
                    // Folder tint: none + a few iOS-like colors. Scrolls rather than assuming eight swatches fit
                    // the menu's own 280 dp max width.
                    FolderColorRow(color, onColor)
                    if (editing && onSortAlphabetically != null) {
                        MenuDivider()
                        MenuRow(stringResource(R.string.sort_a_to_z), icon = Icons.Rounded.SortByAlpha, tag = "folder-sort") {
                            folderMenu = false; onSortAlphabetically()
                        }
                    }
                    if (onAddApps != null) {
                        MenuDivider()
                        MenuRow(stringResource(R.string.add_apps), icon = Icons.Rounded.AddCircle, tag = "folder-add-apps") {
                            folderMenu = false; onAddApps()
                        }
                    }
                }
            }
        }
        Box {
        // A small, self-contained drag system, separate from Home's own: a drag that starts here never has to
        // leave this window (this panel is its own Dialog, see the comment above), so it doesn't need
        // HomeDragState's cross-page, cross-window machinery - just a live local order, each child's and the
        // card's own last-measured window bounds, and one commit when the finger lifts. Dragging past the
        // card's own edge (not off into Home - that's a different window, see onReorder's call site comment)
        // pops the app out to the nearest free Home slot, the one-gesture equivalent of the "..." menu's Move
        // to page entries, the way carrying an icon out of an open iOS folder does.
        val order = remember(folder.id) { mutableStateListOf<String>().apply { addAll(folder.appIds) } }
        var draggingAppId by remember(folder.id) { mutableStateOf<String?>(null) }
        var dragOffset by remember(folder.id) { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
        // Where the dragged app's cell was centered when it was picked up. The finger is that plus how far it has moved; the
        // icon is drawn at the finger whatever cell it now belongs to, so a swap that moves its cell does not move the icon.
        var dragStart by remember(folder.id) { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
        var pulledOut by remember(folder.id) { mutableStateOf(false) }
        var cardBounds by remember(folder.id) { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
        val childBounds = remember(folder.id) { mutableStateMapOf<String, androidx.compose.ui.geometry.Rect>() }
        LaunchedEffect(folder.appIds) { if (draggingAppId == null) { order.clear(); order.addAll(folder.appIds) } }
        val haptic = LocalHapticFeedback.current
        // The drag gesture below is started once per app, so what it reads at the end of a drag has to be what is true
        // then, not what was true when it began: after one reorder commits, the same app dragged again must compare
        // against the new order, and a pull-out must pick a Home cell that is still free.
        val latestFolder by rememberUpdatedState(folder)
        val latestDestinations by rememberUpdatedState(homeDestinations)
        val latestOnReorder by rememberUpdatedState(onReorder)
        val latestOnMoveOut by rememberUpdatedState(onMoveOut)
        val latestCarryStart by rememberUpdatedState(onCarryStart)
        val latestCarryFinish by rememberUpdatedState(onCarryFinish)
        val latestHomeOrigin by rememberUpdatedState(homeRootOnScreen)
        // A point in this window, in Home's coordinates (both windows are full screen, but not necessarily at the same origin).
        fun toHome(windowPoint: androidx.compose.ui.geometry.Offset): androidx.compose.ui.geometry.Offset {
            val onScreen = IntArray(2); val inWindow = IntArray(2)
            view.getLocationOnScreen(onScreen); view.getLocationInWindow(inWindow)
            return androidx.compose.ui.geometry.Offset((onScreen[0] - inWindow[0]).toFloat(), (onScreen[1] - inWindow[1]).toFloat()) +
                windowPoint - latestHomeOrigin()
        }
        Surface(Modifier.width(cardW.dp).height(cardH.dp)
            .onGloballyPositioned { cardBounds = it.boundsInWindow() }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            )
            .testTag("folder-panel-content"),
            color = when (folderLook.background) {
                FolderBackground.GLASS -> FolderBackdrop.card(solidGlass)
                FolderBackground.SOLID -> FolioColors.SecondaryBackground
                FolderBackground.CLEAR -> Color.Transparent
            }, contentColor = Color.White, shape = RoundedCornerShape(38.dp),
            border = if (folderLook.background == FolderBackground.CLEAR) null else FolioGlass.edge) {
            Column(Modifier.padding(FolioSpace.XL.dp)) {
                val gridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
                LazyVerticalGrid(if (!handMade) FolderColumns(card.columns) else if (folderLook.columns > 0) FolderColumns(folderLook.columns) else GridCells.Adaptive(84.dp), Modifier.fillMaxWidth().weight(1f).edgeFade(gridState), state = gridState,
                    contentPadding = PaddingValues(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(FolioSpace.SMALL.dp),
                    verticalArrangement = Arrangement.spacedBy(FolioSpace.COMPACT.dp)) {
                    items(order, key = { it }) { appId ->
                        apps[appId]?.let { app ->
                          Box(Modifier.graphicsLayer {
                              if (!pass) return@graphicsLayer
                              // Each app settles in after the panel, a moment after the one before (scale only without Reduce Motion).
                              val q = if (still) FolderOpening.contentAlpha(appear.value) else entrance[appId]?.value ?: 1f
                              alpha = q.coerceIn(0f, 1f)
                              if (!still) { val s = .8f + .2f * q; scaleX = s; scaleY = s }
                          }) {
                            val isDragging = appId == draggingAppId
                            FolderChild(app, folder.id, drag, page, homeDestinations, dockVacancies,
                                onLaunch = onLaunch, onMoveOut = onMoveOut,
                                reorderModifier = Modifier
                                    .onGloballyPositioned { childBounds[appId] = it.boundsInWindow() }
                                    // The gesture is measured in the cell's own, untransformed space: if it came after the graphicsLayer below, the icon
                                    // moving to follow the finger would move the gesture's coordinates with it and swallow part of every move.
                                    .pointerInput(appId, editing) {
                                        if (!editing) return@pointerInput
                                        detectDragGesturesAfterLongPress(
                                            onDragStart = { draggingAppId = appId; dragOffset = androidx.compose.ui.geometry.Offset.Zero
                                                dragStart = childBounds[appId]?.center ?: androidx.compose.ui.geometry.Offset.Zero
                                                pulledOut = false; haptic.perform(FolioHaptic.PickedUp) },
                                            onDragEnd = {
                                                val wasCarrying = carrying
                                                if (wasCarrying) { carryHandled[0] = true; latestCarryFinish(false) }
                                                val wasOut = pulledOut
                                                val finalIndex = order.indexOf(appId)
                                                draggingAppId = null; dragOffset = androidx.compose.ui.geometry.Offset.Zero; pulledOut = false
                                                if (wasCarrying) { /* Home already took the drop */ } else if (wasOut) {
                                                    val destination = latestDestinations.firstOrNull()
                                                    if (destination != null) {
                                                        latestOnMoveOut(appId, DropTarget.Home(destination)); haptic.perform(FolioHaptic.Commit)
                                                    } else haptic.perform(FolioHaptic.Refuse)
                                                } else if (finalIndex >= 0 && finalIndex != latestFolder.appIds.indexOf(appId)) {
                                                    latestOnReorder(appId, finalIndex); haptic.perform(FolioHaptic.Commit)
                                                }
                                            },
                                            // A successful onDragEnd that removes this app from the folder (or any
                                            // other state change) can tear down this item's composable before its
                                            // own coroutine scope unwinds, which fires onDragCancel right after -
                                            // only clear state here if nothing newer has already claimed it.
                                            onDragCancel = { if (carrying) { if (!carryHandled[0]) { carryHandled[0] = true; latestCarryFinish(true) } } else if (draggingAppId == appId) {
                                                // A cancelled drag saves nothing, so the grid goes back to the saved order.
                                                order.clear(); order.addAll(latestFolder.appIds)
                                                draggingAppId = null; dragOffset = androidx.compose.ui.geometry.Offset.Zero; pulledOut = false } },
                                        ) { change, amount ->
                                            change.consume()
                                            dragOffset += amount
                                            val anchor = childBounds[appId] ?: return@detectDragGesturesAfterLongPress
                                            val point = dragStart + dragOffset
                                            val nowOut = cardBounds != androidx.compose.ui.geometry.Rect.Zero && !cardBounds.contains(point)
                                            if (carrying) { drag.pointer = toHome(point); return@detectDragGesturesAfterLongPress }
                                            if (nowOut != pulledOut) { pulledOut = nowOut; haptic.perform(FolioHaptic.Step) }
                                            val carry = latestCarryStart
                                            if (nowOut && carry != null) {
                                                // Over the edge: hand the drag to Home, which draws the icon under the finger.
                                                val root = toHome(point)
                                                val chip = toHome(anchor.topLeft)
                                                drag.source = DragRegion(DropTarget.Library(appId), androidx.compose.ui.geometry.Rect(chip, anchor.size),
                                                    appId, page, folderId = latestFolder.id, scope = latestFolder.id)
                                                drag.origin = root; drag.pointer = root; drag.originPage = page; drag.moved = true
                                                carrying = true
                                                apps[appId]?.let(carry)
                                                return@detectDragGesturesAfterLongPress
                                            }
                                            if (!nowOut) {
                                                val target = childBounds.entries.firstOrNull { (id, bounds) -> id != appId && bounds.contains(point) }?.key
                                                if (target != null) {
                                                    val from = order.indexOf(appId); val to = order.indexOf(target)
                                                    if (from >= 0 && to >= 0 && from != to) {
                                                        order.removeAt(from); order.add(to, appId); haptic.perform(FolioHaptic.Step)
                                                    }
                                                }
                                            }
                                        }
                                    }                                    .graphicsLayer {
                                        if (isDragging) {
                                            val cell = childBounds[appId]?.center ?: dragStart
                                            translationX = dragStart.x + dragOffset.x - cell.x; translationY = dragStart.y + dragOffset.y - cell.y
                                            val s = if (pulledOut) .78f else 1.06f
                                            scaleX = s; scaleY = s; alpha = if (pulledOut) .7f else 1f
                                            shadowElevation = 12f
                                        }
                                    }
                                    .zIndex(if (isDragging) 1f else 0f)
)
                          }
                        }
                    }
                }
            }
        }
        // Resize, the same corner-drag gesture as a Home widget (LauncherScreen.kt's resize handle) - free-form
        // in dp rather than snapped to grid cells, since a folder doesn't live on Home's app grid. Committed once
        // on release, like the widget gesture, not on every frame; the box itself already tracks live during drag.
        if (editing && resizable) Box(Modifier.align(Alignment.BottomEnd).size(FolioTouch.MIN.dp)
            .pointerInput(folder.id, minFolderW, maxFolderW, minFolderH, maxFolderH) {
                detectDragGestures(
                    // The first drag of a folder that fits its apps starts from the size it has now.
                    onDragStart = { if (folderW < 0f || folderH < 0f) { folderW = latestCard.width; folderH = latestCard.height } },
                    onDragEnd = { onSize(FolderSize(folderW, folderH)) },
                    onDragCancel = { onSize(FolderSize(folderW, folderH)) },
                ) { change, dragAmount ->
                    change.consume()
                    folderW = (folderW + dragAmount.x / density).coerceIn(minFolderW, maxFolderW)
                    folderH = (folderH + dragAmount.y / density).coerceIn(minFolderH, maxFolderH)
                }
            }
            .testTag("folder-resize-handle"), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.OpenInFull, stringResource(R.string.resize_folder),
                tint = Color.White.copy(alpha = .85f), modifier = Modifier.size(18.dp))
        }
        }
        }
        }
    }
    }
}

/** The chosen number of columns, but never cells too narrow for an icon and its name (small cover screens). */
private data class FolderColumns(val columns: Int) : GridCells {
    override fun androidx.compose.ui.unit.Density.calculateCrossAxisCellSizes(availableSize: Int, spacing: Int): List<Int> {
        val count = columns.coerceAtMost(((availableSize + spacing) / (76.dp.roundToPx() + spacing)).coerceAtLeast(1))
        val cells = availableSize - spacing * (count - 1)
        return List(count) { cells / count + if (it < cells % count) 1 else 0 }
    }
}

@Composable
private fun FolderChild(
    app: AppEntry, folderId: String, drag: HomeDragState, page: Int,
    homeDestinations: List<Int>, dockVacancies: List<Int>,
    onLaunch: (AppEntry, android.graphics.Rect?) -> Unit, onMoveOut: (String, DropTarget) -> Unit,
    reorderModifier: Modifier = Modifier,
) {
    var menu by remember { mutableStateOf(false) }
    Surface(reorderModifier.fillMaxWidth().testTag("folder-child-${app.id}"), color = Color.Transparent, contentColor = Color.White,
        shape = RoundedCornerShape(18.dp)) {
        androidx.compose.foundation.layout.BoxWithConstraints {
            val badgePlacement = FolderBadge.placement(maxWidth.value)
            Column(Modifier.fillMaxWidth().dropRegion(drag, DropTarget.Library(app.id), app.id, page,
                folderId = folderId, scope = folderId).clickable { onLaunch(app, null) }
                .padding(horizontal = FolioSpace.SNUG.dp, vertical = FolioSpace.COMPACT.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                // The badge goes where FolderBadge.CORNER says, kept clear of the "..." button below (#362).
                AppIcon(app, null, Modifier.size(FolderBadge.ICON.dp), shape = RoundedCornerShape(FolioRadius.CARD.dp),
                    badgePlacement = badgePlacement)
                Text(app.label, Modifier.padding(top = FolioSpace.SNUG.dp), maxLines = 2, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelMedium)
                if (app.isWork || !app.available) Text(if (app.available) profileName(app) else stringResource(R.string.text_1_s_unavailable, profileName(app)),
                    maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
            }
            IconButton(onClick = { menu = true }, Modifier.align(Alignment.TopEnd).size(FolderBadge.BUTTON.dp)
                .testTag("folder-options-${app.id}")) {
                // White dots on a white app icon (Drive, Contacts, Photos) vanished, so they sit on a dark round plate that works over any icon.
                Box(Modifier.size(24.dp).background(Color.Black.copy(alpha = .5f), androidx.compose.foundation.shape.CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.MoreVert, stringResource(R.string.move_1_s, app.label), Modifier.size(18.dp), tint = Color.White)
                }
            }
            // Folio's menu: anchored under this button, growing from the corner it was opened at, and scrolling
            // when a layout has more pages than the window can show.
            FolioMenuPopup(menu, onDismiss = { menu = false }, tag = "folder-options-${app.id}") {
                homeDestinations.distinctBy(::homeCellPage).forEachIndexed { index, destination ->
                    val destinationPage = homeCellPage(destination)
                    val label = if (destinationPage == -1) stringResource(R.string.move_to_the_unfolded_only_page)
                        else stringResource(R.string.move_to_page_1_d, destinationPage + 1)
                    if (index > 0) MenuDivider()
                    MenuRow(label, tag = "folder-move-${app.id}-page-$destinationPage") {
                        menu = false; onMoveOut(app.id, DropTarget.Home(destination))
                    }
                }
                dockVacancies.firstOrNull()?.let { dock ->
                    MenuDivider()
                    MenuRow(stringResource(R.string.move_to_dock), tag = "folder-move-${app.id}-dock") {
                        menu = false; onMoveOut(app.id, DropTarget.Dock(dock))
                    }
                }
                MenuDivider()
                MenuRow(stringResource(R.string.remove_shortcut), destructive = true, tag = "folder-remove-${app.id}") {
                    menu = false; onMoveOut(app.id, DropTarget.Remove)
                }
            }
        }
    }
}

/**
 * An app's badge inside an open folder (#362). The app's "..." button owns the cell's top-right [BUTTON] dp square,
 * so a badge on the icon's top-right corner has to stop short of it.
 */
internal object FolderBadge {
    /**
     * McCal's pick (12 Oct): the top start corner, which is top-left and mirrors to top-right in right-to-left languages
     * (Alignment and offset both follow the layout direction). TOP_END would pull the badge in clear of the button instead.
     */
    val CORNER = BadgeCorner.TOP_START
    const val ICON = 58f
    const val BUTTON = 36f

    /** How far right, in dp from the icon's left edge, a badge may reach in a cell [cellWidth] dp wide (icon centered). */
    fun endLimit(cellWidth: Float, icon: Float = ICON, button: Float = BUTTON) = (cellWidth - button) - (cellWidth - icon) / 2f

    /** The badge's placement for a cell [cellWidth] dp wide. */
    fun placement(cellWidth: Float, corner: BadgeCorner = CORNER) = BadgePlacement(corner, endLimit(cellWidth))
}

/** None and the folder colors, each a [FolioTouch.MIN] target around a 30 dp dot. */
@Composable
internal fun FolderColorRow(color: Long?, onColor: (Long?) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = FolioSpace.MEDIUM.dp, vertical = FolioSpace.SNUG.dp)) {
        (listOf<Long?>(null) + FolderSwatches).forEach { swatch ->
            val selected = swatch == color
            val name = stringResource(folderColorName(swatch))
            Box(Modifier.width(FolioTouch.MIN.dp).height(FolioTouch.MIN.dp)
                .selectable(selected, role = androidx.compose.ui.semantics.Role.RadioButton) { onColor(swatch) }
                .semantics { contentDescription = name },
                contentAlignment = Alignment.Center) {
                Box(Modifier.size(30.dp).clip(androidx.compose.foundation.shape.CircleShape)
                    .background(swatch?.let { Color(it) } ?: Color.White.copy(alpha = .18f))
                    .then(if (selected) Modifier.border(2.5.dp, Color.White, androidx.compose.foundation.shape.CircleShape) else Modifier))
            }
        }
    }
}

private val FolderSwatches = listOf(0xFFFF6B63, 0xFFFFA94D, 0xFFFFD84D, 0xFF63D98B, 0xFF4DB8FF, 0xFF8E7CFF, 0xFFFF7EB9)

/** The spoken name of a swatch, in the order of [FolderSwatches]; null is no color. */
private fun folderColorName(swatch: Long?): Int = when (FolderSwatches.indexOf(swatch)) {
    0 -> R.string.red
    1 -> R.string.orange
    2 -> R.string.folder_color_yellow
    3 -> R.string.green
    4 -> R.string.blue
    5 -> R.string.purple
    6 -> R.string.tint_pink
    else -> R.string.no_folder_color
}

/**
 * Which folder is open and how far its panel has grown, 0 to 1, for the 0.6.9 motion pass (MO5): Home's tile for that folder
 * fades out as the panel fades in over the first [HANDOVER] of the growth, and Home steps back by [STEP_BACK]. The apps inside
 * start [FIRST_APP_MS] after the panel and [STAGGER_MS] apart. Starting values from the Lab, to tune on the phone.
 */
internal object FolderOpening {
    var id by mutableStateOf<String?>(null)
    var progress by mutableFloatStateOf(0f)
    const val HANDOVER = .2f
    const val STEP_BACK = .06f
    const val FIRST_APP_MS = 80L
    const val STAGGER_MS = 30L

    /** How visible the folder's tile on Home is while [folderId] opens: it hands over to the panel. */
    fun tileAlpha(folderId: String, openId: String?, progress: Float) =
        if (folderId != openId) 1f else 1f - (progress / HANDOVER).coerceIn(0f, 1f)

    /** The panel's title and contents come in after the panel itself has mostly grown. */
    fun contentAlpha(progress: Float) = ((progress - .35f) / .5f).coerceIn(0f, 1f)

    /** How far Home has stepped back, as a scale, while a folder is open. */
    fun homeScale(progress: Float) = 1f - STEP_BACK * progress.coerceIn(0f, 1f)

    /** Home's scale this frame: [homeScale] while a folder is open with the motion pass on and Reduce Motion off, else 1. */
    fun homeScaleNow(pass: Boolean, reduceMotion: Boolean) = if (pass && !reduceMotion && id != null) homeScale(progress) else 1f

    /**
     * How open the folder is, as Home sees it ([progress]): its growth, times how much of the panel still shows. Carrying an app out
     * past the card's edge fades the panel out ([carryFade] to 0), so Home steps forward again and the folder's tile comes back.
     */
    fun shown(appear: Float, carryFade: Float) = appear * carryFade.coerceIn(0f, 1f)
}

/**
 * How far a folder card may be pushed toward its half of the screen: the room left on each side after a 16 dp margin, so the
 * card never leaves the screen (a 640 dp card does not fit in a 375 dp half). A card wider than the screen minus margins stays centered.
 */
internal fun folderDisplacementDp(wantedDp: Float, screenWidthDp: Float, folderWidthDp: Float, marginDp: Float = 16f): Float {
    val slack = ((screenWidthDp - folderWidthDp) / 2f - marginDp).coerceAtLeast(0f)
    return wantedDp.coerceIn(-slack, slack)
}
