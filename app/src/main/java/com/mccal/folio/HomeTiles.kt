@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.mccal.folio

import androidx.compose.ui.res.pluralStringResource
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
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.layout.positionInWindow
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * How far along the dock a finger at [position] swells the icons, or null once it has left the dock ([width] by [height]): past either
 * end, or off its side onto Home. Half a place of room all round keeps the swell while a finger wanders a little.
 */
internal fun dockSwellAt(position: Offset, horizontal: Boolean, width: Float, height: Float, place: Float): Float? {
    val along = if (horizontal) position.x else position.y
    val across = if (horizontal) position.y else position.x
    val length = if (horizontal) width else height
    val room = place / 2
    if (along < -room || along > length + room || across < -room || across > (if (horizontal) height else width) + room) return null
    return along.coerceIn(0f, (length - 1f).coerceAtLeast(0f))
}

@Composable
internal fun DockAppColumn(
    savedDock: List<String?>,
    previewDock: List<String?>,
    appsById: Map<String, AppEntry>,
    rowHeight: Float,
    iconSize: Float,
    drag: HomeDragState,
    target: DropTarget?,
    onLaunch: (AppEntry, android.graphics.Rect?) -> Unit,
    onChoose: (Int) -> Unit,
    /** Harborline's swell (see [rememberDockSlide]), or null where it is off; and whether crossing apps ticks. */
    slide: DockSlide? = null,
    magnifyTick: Boolean = true,
    /** Letting go after a slide opens the app under the finger; off the dock, nothing. */
    letGoOpens: Boolean = false,
    /** Whether the slide takes the touch. A dock that scrolls takes it by scrolling instead. */
    slideTakesTouch: Boolean = true,
    leftHanded: Boolean = false,
    /** Lay the dock out left to right (the bottom bar) instead of top to bottom (the side rail). */
    horizontal: Boolean = false,
) {
    val chooseDockLabel = stringResource(R.string.choose_dock_app)
    val usedRecentlyLabel = stringResource(R.string.used_recently)
    val draggedId = drag.source?.appId
    // One slot along the dock's axis; rowHeight is the pitch either way.
    fun Modifier.slot(index: Int) = if (horizontal) fillMaxHeight().width(rowHeight.dp).offset(x = (rowHeight * index).dp)
        else fillMaxWidth().height(rowHeight.dp).offset(y = (rowHeight * index).dp)
    val edit = LocalHomeEdit.current
    val dockTarget = (target as? DropTarget.Dock)?.index
    val source = drag.source?.target as? DropTarget.Dock
    val draggedPreviewIndex = previewDock.indexOf(draggedId)
    val hiddenIndex = when {
        !drag.active || !drag.moved -> null
        dockTarget != null -> draggedPreviewIndex.takeIf { it >= 0 }
        source != null && target !is DropTarget.Home -> draggedPreviewIndex.takeIf { it >= 0 }
        else -> null
    }
    val dimDragged = drag.active && !drag.moved && source != null
    val launchBounds = remember(savedDock.size) { List(savedDock.size) { android.graphics.Rect() } }
    val interactions = remember(savedDock.size) { List(savedDock.size) { MutableInteractionSource() } }
    val reduceMotion = LocalReduceMotion.current
    // The icon stays dipped for a moment after a tap, until the app is up.
    var launchingSlot by remember { mutableIntStateOf(-1) }
    LaunchedEffect(launchingSlot) { if (launchingSlot >= 0) { delay(PressFeedback.HOLD_MS); launchingSlot = -1 } }
    val slotScales = savedDock.indices.map { index ->
        val pressed by interactions[index].collectIsPressedAsState()
        animateFloatAsState(PressFeedback.scale(pressed || launchingSlot == index, false, reduceMotion, PressFeedback.Kind.DOCK, FolioMotion.v2), FolioMotion.spring(PressFeedback.springFor(PressFeedback.Kind.DOCK, FolioMotion.v2)), label = "dock press $index")
    }
    val slotAlphas = savedDock.indices.map { index ->
        val pressed by interactions[index].collectIsPressedAsState()
        animateFloatAsState(PressFeedback.alpha(pressed || launchingSlot == index, false, PressFeedback.Kind.DOCK, FolioMotion.v2), FolioMotion.spring(PressFeedback.springFor(PressFeedback.Kind.DOCK, FolioMotion.v2)), label = "dock press alpha")
    }
    val density = LocalDensity.current
    val rowHeightPx = with(density) { rowHeight.dp.toPx() }
    val haptic = LocalHapticFeedback.current
    // An icon being carried, or Home being edited, is not a finger looking along the dock: no swell and no ticks.
    val busy by rememberUpdatedState(drag.active || edit.active)
    val letGo by rememberUpdatedState { place: Int ->
        if (letGoOpens && !busy) savedDock.getOrNull(place)?.let(appsById::get)?.let { if (FolioMotion.v2) launchingSlot = place; onLaunch(it, launchBounds[place]) }
    }
    Box((if (horizontal) Modifier.fillMaxHeight().width((rowHeight * savedDock.size).dp) else Modifier.fillMaxWidth().height((rowHeight * savedDock.size).dp))
        // The icons swell under a finger as it slides along the dock (the touches still reach them).
        .then(if (slide == null) Modifier else Modifier.pointerInput(slide, horizontal, magnifyTick, slideTakesTouch, rowHeightPx) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = androidx.compose.ui.input.pointer.PointerEventPass.Initial)
            fun at(position: Offset) = dockSwellAt(position, horizontal, size.width.toFloat(), size.height.toFloat(), rowHeightPx)
            // Off the dock, the swell settles where the finger last was.
            fun follow(position: Offset): Int? = at(position).also { slide.held = it != null }?.let { slide.at = it; slide.place }
            slide.slid = false
            var lastRow = follow(down.position) ?: -1
            try {
                while (true) {
                    val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    // Taken before it got here, the touch is a page being turned or an icon being carried.
                    if (change.isConsumed) break
                    if (!change.pressed) {
                        if (slide.slid && slideTakesTouch) follow(change.position)?.let { letGo(it) }
                        break
                    }
                    val row = follow(change.position)
                    val moved = change.position - down.position
                    val (along, across) = if (horizontal) moved.x to moved.y else moved.y to moved.x
                    if (kotlin.math.abs(along) > viewConfiguration.touchSlop && kotlin.math.abs(along) >= kotlin.math.abs(across)) slide.slid = true
                    if (row != null && row != lastRow) { lastRow = row; if (magnifyTick && !busy) haptic.perform(FolioHaptic.Scrub) }
                    // A finger that slides is not holding an icon down, however slowly it goes: without this its menu opened and the icon was
                    // picked up. The icons see the move first, so a flick up still opens Cabinet.
                    if (slide.slid && slideTakesTouch) {
                        val own = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Main).changes.firstOrNull { it.id == down.id } ?: break
                        if (own.isConsumed) break
                        own.consume()
                    }
                }
            } finally { slide.held = false }
        }
    })) {
        savedDock.indices.forEach { index ->
            val cell = DropTarget.Dock(index)
            val savedApp = appsById[savedDock[index]]
            val previewId = previewDock.getOrNull(index)
            val highlighted = drag.active && target == cell
            val gap = hiddenIndex == index
            Box(Modifier.slot(index)
                .background(if (highlighted) Color.White.copy(alpha = .3f) else Color.Transparent, RoundedCornerShape(FolioRadius.GROUP.dp)),
                contentAlignment = Alignment.Center) {
                when {
                    gap -> Box(Modifier.size(iconSize.dp).testTag("drag-gap-dock-$index")
                        .background(Glass.copy(alpha = .16f), RoundedCornerShape(FolioRadius.CARD.dp))
                        .border(2.dp, Color.White.copy(alpha = .55f), RoundedCornerShape(FolioRadius.CARD.dp)))
                    // An empty place shows its "+" only while Home is being edited or something is carried, where it says an app can go
                    // there; the rest of the time a dock of four with room to spare just looks shorter.
                    previewId == null && (edit.active || drag.active) ->
                        Icon(Icons.Rounded.Add, null, tint = Color.White, modifier = Modifier.size(24.dp).testTag("dock-empty-$index"))
                }
            }
            val dockClick = { if (savedApp != null) { if (!edit.active) { if (FolioMotion.v2) launchingSlot = index; onLaunch(savedApp, launchBounds[index]) } } else onChoose(index) }
            val indication = LocalIndication.current
            // A dock icon opens the app panel like a Home icon: a flick up, or the TalkBack action.
            val openPanel = LocalAppPanel.current
            val dockGestures = rememberIconGestures(savedApp, interactions[index], indication, openPanel, null, dockClick,
                plain = Modifier.iconSwipes(savedApp?.let { app -> openPanel?.let { { it(app) } } }, null)
                    .combinedClickable(interactionSource = interactions[index], indication = indication, role = Role.Button, onClick = dockClick, onLongClick = null))
            val dockActions = dockGestures.customActions + rememberPanelActions(savedApp, openPanel)
            Box(Modifier.slot(index)
                .testTag("dock-slot-$index").dropRegion(drag, cell, savedApp?.id)
                .semantics(mergeDescendants = true) { contentDescription = savedApp?.label ?: "Choose dock app ${index + 1}" }
                .then(dockGestures.modifier)
                .semantics {
                    onLongClick(chooseDockLabel) { onChoose(index); true }
                    if (dockActions.isNotEmpty()) customActions = dockActions
                })
        }

        val ids = (savedDock + previewDock).filterNotNull().distinct()
        ids.forEach { id ->
            val savedIndex = savedDock.indexOf(id)
            val previewIndex = previewDock.indexOf(id)
            val renderIndex = previewIndex.takeIf { it >= 0 } ?: savedIndex.takeIf { it >= 0 } ?: return@forEach
            val app = appsById[id] ?: return@forEach
            key(id) {
                // This app's own place in the dock, measured: the remove target stays inside it (see below).
                var place by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
                val animatedOffset by animateIntOffsetAsState(
                    if (horizontal) IntOffset((renderIndex * rowHeightPx).roundToInt(), 0) else IntOffset(0, (renderIndex * rowHeightPx).roundToInt()),
                    animationSpec = if (drag.active) FolioMotion.spring(FolioMotion.Snap, IntOffset(1, 1))
                        else androidx.compose.animation.core.snap(), label = "dock insertion $id") // english-only
                val visible = previewIndex >= 0 && renderIndex != hiddenIndex
                val opacity by animateFloatAsState(
                    if (!visible) 0f else if (dimDragged && id == draggedId) .28f else 1f,
                    label = "dock insertion visibility $id", // english-only
                )
                Box(Modifier.offset { animatedOffset }.then(if (horizontal) Modifier.fillMaxHeight().width(rowHeight.dp) else Modifier.fillMaxWidth().height(rowHeight.dp)).graphicsLayer { alpha = opacity * drag.landing.cellAlpha(id) }
                    .onSizeChanged { place = it }.testTag("dock-app-$id"), contentAlignment = Alignment.Center) {
                    // The free space beside and above the icon in its own place (each place holds one icon, centered), so the remove
                    // target never reaches the next app: a Side Bar with more than six places packs them 8 dp apart.
                    val along = ((rowHeight - iconSize) / 2f).dp
                    val across = with(density) { ((if (horizontal) place.height else place.width).toDp() - iconSize.dp) / 2 }
                    val removeRoom = if (horizontal) androidx.compose.ui.unit.DpSize(along, across) else androidx.compose.ui.unit.DpSize(across, along)
                    val removeInset = dockRemoveInset(removeRoom, horizontal, iconSize)
                    Box(Modifier.size(iconSize.dp).testTag("dock-icon-$id")
                        .onGloballyPositioned { if (savedIndex >= 0) { launchBounds[savedIndex].set(it.boundsInWindow().toAndroidBounds()); IconBounds.update(id, launchBounds[savedIndex]) } }
                        .jiggle(id).foldMotionIcon()) {
                        val removedIcons = LocalRemovedIcons.current
                        AppIcon(app, null, Modifier.fillMaxSize().graphicsLayer {
                            val swell = slide?.swollen
                            val s = slotScales[renderIndex].value * (swell?.scale?.getOrNull(renderIndex) ?: 1f); scaleX = s; scaleY = s
                            (swell?.shift?.getOrNull(renderIndex) ?: 0f).let { if (horizontal) translationX = it else translationY = it }
                            alpha = slotAlphas[renderIndex].value * (if (app.available) 1f else UNAVAILABLE_APP_ALPHA)
                            // Grow toward the screen, away from the edge the dock sits on.
                            transformOrigin = if (horizontal) androidx.compose.ui.graphics.TransformOrigin(.5f, 1f)
                                else androidx.compose.ui.graphics.TransformOrigin(if (leftHanded) 0f else 1f, .5f)
                        }, shape = RoundedCornerShape(11.dp))
                        if (edit.active && savedIndex >= 0) JiggleRemoveButton(stringResource(R.string.remove_from_dock, app.label), removeRoom,
                            inset = removeInset.height, insetX = removeInset.width) {
                            removedIcons?.launch(app, launchBounds[savedIndex], iconSize.dp, 11.dp, false)
                            edit.onRemove(DropTarget.Dock(savedIndex))
                        }
                    }
                    // Recent-app dot (Beta): below the icon in a horizontal dock, on the screen side of a side dock.
                    if (!edit.active && app.iconFrom == null && app.packageName in LocalRecentPackages.current) Box(Modifier
                        .align(if (horizontal) Alignment.BottomCenter else if (leftHanded) Alignment.CenterEnd else Alignment.CenterStart)
                        .graphicsLayer { (slide?.swollen?.shift?.getOrNull(renderIndex) ?: 0f).let { if (horizontal) translationX = it else translationY = it } }
                        .size(5.dp).background(Color.White.copy(alpha = .8f), CircleShape)
                        .semantics { contentDescription = usedRecentlyLabel })
                }
            }
        }
    }
}

internal fun <T> List<T>.slicePage(range: IntRange): List<T> =
    if (isEmpty() || range.first >= size) emptyList() else subList(range.first, minOf(range.last + 1, size))

@Composable
internal fun FolderTile(folder: FolderEntry, apps: Map<String, AppEntry>, size: Float, labels: Boolean,
    drag: HomeDragState, page: Int, modifier: Modifier = Modifier,
    onLaunchApp: ((AppEntry) -> Unit)? = null,
    /** The minus in the corner while icons wiggle; null outside edit mode. */
    onRemove: (() -> Unit)? = null,
    /** The free space left of and above the tile that the minus's target may take (see [JiggleRemoveButton]). */
    removeRoom: androidx.compose.ui.unit.DpSize = androidx.compose.ui.unit.DpSize.Zero,
    onClick: () -> Unit) {
    val counts0 = LocalBadgeCounts.current
    val unread = folder.appIds.mapNotNull { apps[it]?.let(BadgeKey::of) }.distinct().sumOf { counts0[it] ?: 0 }
    val folderApps = pluralStringResource(R.plurals.folder_apps, folder.appIds.size, folder.title, folder.appIds.size)
    val folderLabel = if (unread > 0) pluralStringResource(R.plurals.folder_unread, unread, folderApps, unread) else folderApps
    // The whole cell takes the drop, not just the icon, so an app held near a folder's label still goes in.
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    var opening by remember { mutableStateOf(false) }
    LaunchedEffect(opening) { if (opening) { delay(PressFeedback.HOLD_MS / 2); opening = false } }
    val lifted = LocalOpenMenuId.current == folder.id
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val editActive = LocalHomeEdit.current.active
    var swipeDistY by remember { mutableFloatStateOf(0f) }
    val swipeModifier = if (onLaunchApp != null && !editActive && !drag.active) {
        Modifier.pointerInput(folder.id) {
            detectVerticalDragGestures(
                onDragStart = { swipeDistY = 0f },
                onDragEnd = {
                    if (swipeDistY < -32f) {
                        val first = folder.appIds.firstOrNull()?.let { apps[it] }
                        if (first != null) {
                            haptic.perform(FolioHaptic.Open)
                            onLaunchApp(first)
                        }
                    }
                    swipeDistY = 0f
                },
                onDragCancel = { swipeDistY = 0f }
            ) { change, dragAmount ->
                if (dragAmount < 0) change.consume()
                swipeDistY += dragAmount
            }
        }
    } else Modifier

    Column(modifier.then(swipeModifier).clickable(interactionSource = interaction, indication = null, onClick = { if (FolioMotion.v2) opening = true; onClick() }).dropRegion(drag, DropTarget.Folder(folder.id), page = page, folderId = folder.id)
        .semantics(mergeDescendants = true) {
        contentDescription = folderLabel
    }, horizontalAlignment = Alignment.CenterHorizontally) {
        val tint = LocalFolderColors.current[folder.id]?.let { Color(it) }
        val bounds = remember { android.graphics.Rect() }
        // An app held over this folder says so before you let go: the folder lifts a little, and the drop is what adds it.
        // Derived, so every folder tile does not recompose on each finger move: only the one whose answer flips does.
        val hovered by remember(page, folder.id) {
            derivedStateOf {
                drag.moved && drag.source?.appId?.let { !isFolderId(it) } == true &&
                    drag.destination(drag.pointer, setOf(page))?.target == DropTarget.Folder(folder.id)
            }
        }
        val lift by animateFloatAsState(if (hovered) 1.12f else 1f, FolioMotion.spring(FolioMotion.Quick), label = "folder hover")
        // With the motion pass, the tile hands over to the open folder's panel (FolderOpening).
        Box(Modifier.size(size.dp).graphicsLayer { scaleX = lift; scaleY = lift
                if (FolioMotion.v2) alpha = FolderOpening.tileAlpha(folder.id, FolderOpening.id, FolderOpening.progress) }
            .onGloballyPositioned { bounds.set(it.boundsInWindow().toAndroidBounds()); IconBounds.update(folder.id, bounds) }
            .jiggle(folder.id).foldMotionIcon().pressFeedback(pressed || opening, lifted, size * .24f, kind = PressFeedback.Kind.FOLDER)) {
            // Like iOS: a folder's badge is the total of its apps' badges (each app counted once).
            val look = LocalIconLook.current
            val counts = LocalBadgeCounts.current
            val dots = LocalBadgeDots.current
            val keys = folder.appIds.mapNotNull { apps[it]?.let(BadgeKey::of) }.distinct()
            val total = if (look.badges == BadgeStyle.OFF) 0 else keys.sumOf { counts[it] ?: 0 }
            // One app with a count Folio cannot trust makes the folder's total just as unsure.
            val folderBadge = badgeShape(look.badges, keys.any { it in dots && (counts[it] ?: 0) > 0 })
            Box(Modifier.fillMaxSize().clip(RoundedCornerShape((size * .24f).dp))
                .background(tint?.copy(alpha = .78f) ?: Glass.copy(alpha = .72f)).border(1.dp, Color.White.copy(alpha = .55f), RoundedCornerShape((size * .24f).dp))
                .testTag("folder-drop-${folder.id}")) {
            // An app being carried out of this folder is under the finger, not in the tile: the tile shows the apps that stay, down to
            // an empty tile while the last one is carried (the drop then turns it into the app left, or takes it away). A cancel puts it back.
            val carried = drag.source?.takeIf { drag.moved && it.folderId == folder.id }?.appId
            folder.appIds.filterNot { it == carried }.take(4).forEachIndexed { index, id ->
                apps[id]?.let { app ->
                    AppIcon(app, null, Modifier.align(when (index) {
                        0 -> Alignment.TopStart; 1 -> Alignment.TopEnd; 2 -> Alignment.BottomStart; else -> Alignment.BottomEnd
                    }).padding(5.dp).size((size * .38f).dp).clip(RoundedCornerShape(6.dp)).testTag("folder-tile-app-$id"))
                }
            }
            }
            val pop = rememberBadgeAppeared(total)
            if (total > 0) IconBadge(total, folderBadge, look.badgeColor.fixed?.let { Color(it) } ?: BadgeRed, look.badgeLook, look.badgeSize.scale, pop = pop)
            // Removing leaves a copy of the tile behind to shrink away (RemovedIcons); the layout itself changes at once.
            val removedIcons = LocalRemovedIcons.current
            if (onRemove != null) JiggleRemoveButton(stringResource(R.string.remove_folder_from_home, folder.title), removeRoom, onRemove = {
                removedIcons?.launchFolder(RemovedFolder(folder.title, tint, folder.appIds.take(4).mapNotNull { apps[it] }), bounds, size.dp, labels)
                onRemove()
            })
        }
        // The same line height as an app's label (AppTile), cap and all (A11Y-13): left to the theme's, the folder's name sat lower in its
        // cell the larger the font, under the Search pill at 200%.
        val labelFactor = glanceFontFactor(LocalDensity.current.fontScale)
        if (labels) HomeLabel(folder.title, LocalLabelInk.current ?: LocalHomeInk.current, labelFactor,
            Modifier.padding(top = FolioSpace.TINY.dp), TextAlign.Unspecified)
    }
}

/**
 * The name under an app or folder on Home, in [ink]'s color and shadow. With Stronger label contrast ([HomeInk.strongLabels]) it is
 * Medium weight on a soft pill.
 */
@Composable
internal fun HomeLabel(text: String, ink: HomeInk, labelFactor: Float, modifier: Modifier = Modifier, align: TextAlign = TextAlign.Center) {
    val strong = ink.strongLabels
    Text(text, color = ink.primary, fontSize = (LocalLabelSize.current.sp * labelFactor).sp,
        lineHeight = (LocalLabelSize.current.lineSp * labelFactor).sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = align,
        fontWeight = if (strong) FontWeight.Medium else null,
        modifier = if (strong) modifier.background(ink.labelPill, CircleShape).padding(horizontal = FolioSpace.TINY.dp) else modifier,
        style = TextStyle(shadow = ink.labelShadow))
}

/** How faint the icon of an app that is turned off or unavailable is drawn, the same .4 as other disabled controls. */
private const val UNAVAILABLE_APP_ALPHA = .4f

@Composable
internal fun AppTile(app: AppEntry, size: Float, labels: Boolean, modifier: Modifier = Modifier, onClick: (android.graphics.Rect) -> Unit, onLongClick: () -> Unit,
    onRemove: (() -> Unit)? = null,
    /** The free space left of and above the icon that the minus's target may take (see [JiggleRemoveButton]). */
    removeRoom: androidx.compose.ui.unit.DpSize = androidx.compose.ui.unit.DpSize.Zero,
    /** How far a folder plate has grown behind this icon, 0 to 1, while another app is held over its middle (FolderOrRoom). */
    plate: (() -> Float)? = null) {
    val appOptionsLabel = stringResource(R.string.app_options)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    // After a tap the icon stays dipped for a moment while the app starts; the lift is while this icon's menu is open.
    var launching by remember { mutableStateOf(false) }
    LaunchedEffect(launching) { if (launching) { delay(PressFeedback.HOLD_MS); launching = false } }
    val lifted = LocalOpenMenuId.current == app.id
    // No size animation: after folding, the cover's icons must appear at their own size on the first frame.
    val iconSize = size.dp
    val bounds = remember { android.graphics.Rect() }
    // Removing leaves a copy of the icon behind to shrink away (RemovedIcons); the layout itself changes at once.
    val removedIcons = LocalRemovedIcons.current
    val removeIcon = onRemove?.let { remove -> { removedIcons?.launch(app, bounds, size.dp, (size * .24f).dp, labels); remove() } }
    val openPanel = LocalAppPanel.current
    // Icon Actions: an icon with saved actions gets swipes, a double tap and TalkBack actions for them; any other runs
    // exactly the code it always did (see rememberIconGestures).
    val stack = if (app.id in LocalStackedApps.current) LocalIconStack.current else null
    // A tap holds the icon dipped while the app starts (press feedback), whichever path the tap takes.
    val tap = { if (onRemove == null && FolioMotion.v2) launching = true; onClick(bounds) }
    val gestures = rememberIconGestures(app, interaction, null, openPanel, stack, tap,
        plain = Modifier.iconSwipes(openPanel?.let { { it(app) } }, stack?.let { { it(app) } })
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = tap))
    val a11yActions = gestures.customActions + rememberPanelActions(app, openPanel)
    // The drawn badge is not read on its own, so its count joins the icon's name: "Messages, 5 notifications" (or "has notifications" for a dot).
    val badgeLook = LocalIconLook.current
    val badgeKey = BadgeKey.of(app)
    val badgeCount = if (badgeLook.badges == BadgeStyle.OFF || app.iconFrom != null) 0 else LocalBadgeCounts.current[badgeKey] ?: 0
    val spokenLabel = when (badgeSpeech(badgeCount, badgeShape(badgeLook.badges, badgeKey in LocalBadgeDots.current))) {
        BadgeSpeech.COUNT -> pluralStringResource(R.plurals.folder_unread, badgeCount, app.label, badgeCount)
        BadgeSpeech.DOT -> stringResource(R.string.app_has_notifications, app.label)
        BadgeSpeech.NONE -> app.label
    }
    Column(modifier.fillMaxWidth().heightIn(min = 48.dp).semantics(mergeDescendants = true) { contentDescription = spokenLabel }
        .then(gestures.modifier)
        .semantics {
            onLongClick(appOptionsLabel) { onLongClick(); true }
            // Every action is also here, so nothing depends on a gesture (TalkBack's Actions list).
            if (a11yActions.isNotEmpty()) customActions = a11yActions
        }.padding(horizontal = FolioSpace.HAIR.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        // Bounds are read outside the wiggle layer so jiggling doesn't report a new position every frame.
        Box(Modifier.size(iconSize).onGloballyPositioned { bounds.set(it.boundsInWindow().toAndroidBounds()); IconBounds.update(app.id, bounds) }
            .jiggle(app.id).foldMotionIcon()) {
            // The folder plate grows behind the icon and the icon shrinks into it; under Reduce Motion the plate only fades in.
            val still = LocalReduceMotion.current
            if (plate != null) Box(Modifier.matchParentSize().graphicsLayer {
                val p = plate()
                alpha = if (still) p else if (p > .001f) 1f else 0f
                val grown = 1f + FolderOrRoom.PLATE_GROWTH * (if (still) 1f else p); scaleX = grown; scaleY = grown
            }.background(Glass.copy(alpha = .72f), RoundedCornerShape((size * .24f).dp)).border(1.dp, Color.White.copy(alpha = .55f), RoundedCornerShape((size * .24f).dp)))
            if (app.id in LocalStackedApps.current) StackPeek(iconSize)
            AppIcon(app, null, Modifier.fillMaxSize()
                .graphicsLayer {
                    if (plate != null && !still) { val inside = 1f - (1f - FolderOrRoom.ICON_INSIDE) * plate(); scaleX = inside; scaleY = inside }
                    // An app that is turned off keeps its place, dimmed, until it comes back (see keptWhileDisabled).
                    if (!app.available) alpha = UNAVAILABLE_APP_ALPHA
                }
                .pressFeedback(pressed || launching, lifted, size * .24f, kind = PressFeedback.Kind.APP), shape = RoundedCornerShape((size * .24f).dp))
            if (removeIcon != null) JiggleRemoveButton(stringResource(R.string.remove_from_home_2, app.label), removeRoom, onRemove = removeIcon)
        }
        val ink = LocalHomeInk.current
        if (labels) Row(Modifier.padding(top = FolioSpace.TINY.dp), verticalAlignment = Alignment.CenterVertically) {
            if (app.iconFrom == null) NewAppDot(app.packageName)
            // A11Y-13: an icon's label is glanceable chrome in a cell that cannot grow, as on iOS; it follows the font scale to 130%.
            val labelFactor = glanceFontFactor(LocalDensity.current.fontScale)
            HomeLabel(app.label, LocalLabelInk.current ?: ink, labelFactor)
        }
    }
}
