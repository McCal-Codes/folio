package com.mccal.folio

import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.graphics.Bitmap
import android.graphics.Rect
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Last on-screen bounds of each app icon, so a long-press menu can lift the icon in place. */
internal object IconBounds {
    private val bounds = HashMap<String, Rect>()
    private var held: String? = null
    fun update(id: String, rect: Rect) { if (id != held && !rect.isEmpty) bounds[id] = Rect(rect) }
    fun of(id: String): Rect? = bounds[id]
    /**
     * Keeps [id]'s bounds as they are until [hold] is called with another id or null. The App Library holds the icon its menu opened
     * from: the same app's icon in the dock or on Home reports its own place again whenever Home lays out, which it does as the menu
     * opens, and the menu then opened over the dock (seen on a Fold).
     */
    fun hold(id: String?) { held = id }
}

/**
 * Where the app's menu lifts this icon from: its bounds, taken the moment a finger goes down on [area] (the icon itself, or the row it
 * sits in), without consuming the touch. The App Library shows one app in several places at once (a tile, Suggestions or Recently Added,
 * the A to Z list), so bounds kept as the icons move would be whichever copy moved last; this is always the copy that was held.
 */
internal fun Modifier.iconBoundsOnPress(appId: String, inScreen: Boolean = false, icon: () -> androidx.compose.ui.layout.LayoutCoordinates?): Modifier =
    pointerInput(appId) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = androidx.compose.ui.input.pointer.PointerEventPass.Initial)
            icon()?.takeIf { it.isAttached }?.let {
                IconBounds.update(appId, if (inScreen) androidx.compose.ui.geometry.Rect(it.positionOnScreen(), androidx.compose.ui.geometry.Size(it.size.width.toFloat(), it.size.height.toFloat())).toAndroidBounds()
                else it.boundsInWindow().toAndroidBounds())
            }
        }
    }

internal data class QuickAction(val label: String, val icon: Bitmap?, val info: ShortcutInfo)

/** The app's own shortcuts (Folio can read them as the default Home app). Call off the main thread. */
internal fun loadQuickActions(context: android.content.Context, app: AppEntry, limit: Int = 4): List<QuickAction> = runCatching {
    // Screenshot Mode: a swapped app's own shortcuts would name the real app.
    if (app.iconFrom != null) return@runCatching emptyList()
    val apps = context.getSystemService(LauncherApps::class.java)
    if (!apps.hasShortcutHostPermission()) return@runCatching emptyList()
    val query = LauncherApps.ShortcutQuery().setPackage(app.component.packageName).setActivity(app.component)
        .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC)
    apps.getShortcuts(query, app.user).orEmpty().filter { it.isEnabled }.sortedBy { it.rank }.take(limit).map { info ->
        QuickAction((info.shortLabel ?: info.longLabel ?: "").toString(),
            runCatching { apps.getShortcutIconDrawable(info, context.resources.displayMetrics.densityDpi)?.toBitmap(96, 96) }.getOrNull(), info)
    }
}.getOrDefault(emptyList())

/**
 * Starts one of [app]'s quick actions. One that won't start (the app has removed or turned it off) says so, the way an
 * app that won't open does, instead of the menu closing on nothing.
 */
internal fun startQuickAction(context: android.content.Context, app: AppEntry, action: QuickAction) {
    runCatching { context.getSystemService(LauncherApps::class.java).startShortcut(action.info, null, null) }
        .onFailure { IslandEvents.notice(context, context.getString(R.string.app_is_unavailable, action.label.ifBlank { app.label }), app.icon) }
}

/**
 * iPhone-style long-press menu: the icon lifts where it is, Home blurs behind, and a compact menu
 * appears next to it with the app's own quick actions first, then Folio's actions.
 */
@Composable
internal fun AppContextMenu(
    app: AppEntry, onHome: Boolean, hidden: Boolean,
    /** Why Home editing is locked (a Focus limiting pages, or hidden pages), if it is: editing rows are replaced by this note. */
    lockedBy: String? = null,
    onDismiss: () -> Unit, onMove: () -> Unit, onAddOrRemove: () -> Unit, onCreateFolder: () -> Unit, hasFolders: Boolean = false,
    onWidgets: (() -> Unit)?, onToggleHidden: () -> Unit, onInfo: () -> Unit, onRename: () -> Unit,
    /** This app's own icon look; null where an icon has none to change. */
    onEditIcon: (() -> Unit)? = null,
    /** Choose the apps tucked behind this icon (Icon Stacks); null where stacks don't apply. */
    onStack: (() -> Unit)? = null,
    /** On Home: Remove App opens the choice to delete it or just take it off Home. Null keeps Remove from Home. */
    onRemoveApp: (() -> Unit)? = null,
    /** In the App Library: Delete App, straight to Android's confirmation. Null where the app can't be deleted here. */
    onDeleteApp: (() -> Unit)? = null,
    /** This icon's Icon Actions as menu rows ("Swipe up: Flashlight"), the path for a keyboard or Switch Access (INT-16). */
    iconActions: List<Pair<String, () -> Unit>> = emptyList(),
    /** Opened from the App Library: More offers Change Category ([FeatureGate.LIBRARY_REVAMP]). Null elsewhere. */
    categoryChoice: CategoryChoice? = null,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    // The app panel without the flick (A11Y-2); null where the panel is off.
    val openPanel = LocalAppPanel.current
    val appear = remember { Animatable(0f) }
    var more by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    val menuScroll = androidx.compose.foundation.rememberScrollState()
    // The 0.6.9 motion pass (MO5, the Lab's "Grow from the icon"): the menu opens on the Menu token instead of its own numbers,
    // closes back into the icon instead of vanishing, and under Reduce Motion only fades. Without the pass it is as before.
    val pass = FolioMotion.v2
    val still = pass && LocalReduceMotion.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var closing by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { appear.animateTo(1f, FolioMotion.spring(FolioMotion.pick(old = .72f to Spring.StiffnessMediumLow, new = FolioMotion.Menu))) }
    /** Tapping outside or going back: with the pass the menu goes back into the icon first. An action closes it at once. */
    val dismiss: () -> Unit = {
        if (!pass) onDismiss() else if (!closing) {
            closing = true
            scope.launch {
                appear.animateTo(0f, if (still) androidx.compose.animation.core.tween(MENU_FADE_MS) else FolioMotion.spring(FolioMotion.Firm))
                onDismiss()
            }
        }
    }
    // Home counts as covered while the menu is up, and its blur follows the menu's own opening and closing (MenuBlur). On the
    // overlay spring the blur stayed about 200 ms after the menu had gone and then switched off in one frame (a Fold at 120 Hz).
    RegisterOpenWindow(LauncherSheets, ownBlur = true)
    RegisterHomeBlur(MenuBlur) { FolderBackdrop.blurLevel(appear.value, solid = false) }
    // Opening Change Category scrolls its checked row into view, a row above it showing that the list goes on.
    LaunchedEffect(picking) {
        if (!picking) return@LaunchedEffect
        withFrameNanos { }; withFrameNanos { }
        val at = categoryChoice?.choices?.indexOfFirst { it.first == categoryChoice.current } ?: -1
        val row = with(density) { 49.dp.toPx() }
        menuScroll.scrollTo(((at - 1) * row).toInt().coerceIn(0, menuScroll.maxValue.coerceAtLeast(0)))
    }

    val actions by produceState(emptyList<QuickAction>(), app.id, app.iconFrom) { if (!app.isShortcut) value = withContext(Dispatchers.IO) { loadQuickActions(context, app) } }

    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val view = LocalView.current
        // No dim of Android's own, set before the window's first frame. Set a frame later (in the effect below) the system's dim had
        // already begun, so Home dimmed 4 to 8 frames before the menu, its own dim and the blur arrived (a Fold at 120 Hz).
        androidx.compose.runtime.DisposableEffect(view) {
            (view.parent as? DialogWindowProvider)?.window?.setDimAmount(0f)
            onDispose { }
        }
        LaunchedEffect(view) {
            (view.parent as? DialogWindowProvider)?.window?.let { w ->
                w.setDimAmount(0f)
                androidx.core.view.WindowCompat.getInsetsController(w, w.decorView).apply {
                    systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    hide(androidx.core.view.WindowInsetsCompat.Type.statusBars())
                }
            }
        }
        var origin by remember { mutableStateOf(Offset.Zero) }
        BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionOnScreen() }
            .graphicsLayer { alpha = appear.value.coerceIn(0f, 1f) }.background(Color.Black.copy(alpha = .28f))
            .clickable(remember { MutableInteractionSource() }, null, onClick = dismiss),
            // Top left, not top start: the icon and menu are offset in screen pixels from the left, also in right-to-left.
            contentAlignment = androidx.compose.ui.AbsoluteAlignment.TopLeft) {
            val screenW = with(density) { maxWidth.toPx() }
            val screenH = with(density) { maxHeight.toPx() }
            val icon = IconBounds.of(app.id) ?: Rect((screenW / 2 - 80).toInt(), (screenH / 3).toInt(), (screenW / 2 + 80).toInt(), (screenH / 3 + 160).toInt())
            val iconLeft = icon.left - origin.x
            val iconTop = icon.top - origin.y
            val iconSize = icon.width().toFloat()

            // Lifted icon, exactly where it was. absoluteOffset: these are screen pixels from the left, which a right-to-left layout must not mirror.
            AppIcon(app, null, Modifier.absoluteOffset { IntOffset(iconLeft.roundToInt(), iconTop.roundToInt()) }
                .size(with(density) { iconSize.toDp() })
                .graphicsLayer { if (!still) { val s = 1f + .1f * appear.value; scaleX = s; scaleY = s } }
                , shape = RoundedCornerShape(with(density) { (iconSize * .24f).toDp() }))

            // Menu below the icon, or above when there's no room; aligned to the icon, kept on screen.
            val gap = with(density) { 14.dp.toPx() }
            // As wide as its longest label needs (Edit Home Screen at large text), between 260 dp and the screen less its margins;
            // placed from the measured width, so a wider menu still opens over its icon and stays on screen.
            var measuredW by remember { mutableIntStateOf(0) }
            val menuW = if (measuredW > 0) measuredW.toFloat() else with(density) { MENU_WIDTH.toPx() }
            val safeTop = with(density) { 56.dp.toPx() }      // clear of the camera and island
            val safeBottom = with(density) { 32.dp.toPx() }
            val spaceBelow = screenH - (iconTop + iconSize * 1.1f + gap) - safeBottom
            val spaceAbove = iconTop - gap - safeTop
            // Folio's own rows: Edit Home Screen, Remove/Add, More, plus Clear Badge when the app has one.
            val folioRows = 3 + iconActions.size + (if (openPanel != null) 1 else 0) + if (badgeCountOf(BadgeKey.of(app)) > 0 && LocalIconLook.current.badges != BadgeStyle.OFF && lockedBy == null) 1 else 0
            // Change Category lists every category: it is placed for its own height, and scrolls within the room it gets.
            val pickRows = if (picking) categoryChoice?.choices?.size ?: 0 else 0
            val estimatedH = with(density) { (49.dp * (if (picking) pickRows else actions.size + folioRows) + 8.dp).toPx() }
            // Prefer below (like iOS) when it fits; otherwise whichever side has more room, scrolling if needed.
            val below = estimatedH <= spaceBelow || spaceBelow >= spaceAbove
            val maxMenuH = with(density) { (if (below) spaceBelow else spaceAbove).coerceAtLeast(120f).toDp() }
            // Keep Folio's own rows (Edit, Remove, More) visible without scrolling: drop app quick actions that don't fit.
            val rowPx = with(density) { 49.dp.toPx() }
            // Opening More swaps the app's quick actions for Folio's extra rows, so the menu doesn't need to scroll.
            val shownActions = if (more) emptyList() else actions.take((((if (below) spaceBelow else spaceAbove) - with(density) { 8.dp.toPx() }) / rowPx - folioRows).toInt().coerceAtLeast(0))
            val menuLeft = popupLeft(iconLeft + iconSize / 2, menuW, screenW, gap)
            val origX = ((iconLeft + iconSize / 2 - menuLeft) / menuW).coerceIn(0f, 1f)
            // Positioned from the measured menu height: the dialog can be shorter than the screen (navigation bar),
            // so aligning to its bottom edge made the menu overlap the lifted icon.
            var menuH by remember { mutableIntStateOf(0) }
            val lift = iconSize * .05f
            val appAccent = rememberAppTint(app.icon, app.packageName)
            val tintMenu = LocalTintOptions.current.appMenu && appAccent != null
            val menuBg = if (tintMenu) paletteTint(FolioColors.PopoverSurface.copy(alpha = .96f), appAccent, PALETTE_PANEL * LocalTintOptions.current.palette) else FolioColors.PopoverSurface.copy(alpha = .96f)
            val menuBorder: BorderStroke = if (tintMenu) BorderStroke(1.2.dp, appAccent.copy(alpha = 0.45f)) else FolioGlass.edge

            Column(Modifier.absoluteOffset {
                    IntOffset(menuLeft.roundToInt(),
                        if (below) (iconTop + iconSize + lift + gap).roundToInt() else (iconTop - lift - gap - menuH).roundToInt())
                }
                .onSizeChanged { menuH = it.height; measuredW = it.width }
                .menuWidth(MENU_WIDTH, maxWidth, 14.dp)
                .heightIn(max = maxMenuH)
                .graphicsLayer {
                    if (!still) { val s = .7f + .3f * appear.value; scaleX = s; scaleY = s }
                    transformOrigin = TransformOrigin(origX, if (below) 0f else 1f)
                    // With the pass the menu fades as it grows and shrinks, so closing reads as going back into the icon.
                    if (pass) alpha = (appear.value * 1.4f).coerceIn(0f, 1f)
                }
                .clip(RoundedCornerShape(FolioRadius.FLOATING.dp)).background(menuBg)
                .border(menuBorder, RoundedCornerShape(18.dp))
                .clickable(remember { MutableInteractionSource() }, null) {}
                .fadingVerticalScroll(menuScroll)) {
                // Change Category: the categories, the current one checked, in place of the menu's rows.
                if (picking && categoryChoice != null) categoryChoice.choices.forEachIndexed { i, (category, name) ->
                    if (i > 0) MenuDivider()
                    MenuRow(name, checked = category == categoryChoice.current, tag = "menu-category-${category.name.lowercase()}") { categoryChoice.onChoose(category) }
                } else {
                shownActions.forEachIndexed { i, action ->
                    MenuRow(action.label, bitmap = action.icon) {
                        onDismiss()
                        startQuickAction(context, app, action)
                    }
                    if (i == shownActions.lastIndex) Box(Modifier.fillMaxWidth().height(8.dp).background(Color.Black.copy(alpha = if (tintMenu) .35f else .25f)))
                    else MenuDivider()
                }
                openPanel?.let { open ->
                    MenuRow(stringResource(R.string.app_panel), Icons.Rounded.ViewAgenda, tag = "menu-app-panel") { onDismiss(); open(app) }
                    MenuDivider()
                }
                // The icon's own gestures, so each one can be run without the gesture itself.
                if (!more) iconActions.forEachIndexed { i, (label, run) ->
                    MenuRow(label, Icons.Rounded.TouchApp) { onDismiss(); run() }
                    if (i == iconActions.lastIndex) Box(Modifier.fillMaxWidth().height(8.dp).background(Color.Black.copy(alpha = .25f)))
                    else MenuDivider()
                }
                if (lockedBy != null) {
                    Text(lockedBy, color = Color.White.copy(alpha = .55f), fontSize = FolioType.FOOTNOTE.sp,
                        modifier = Modifier.ignoredByMenuWidth().padding(horizontal = FolioSpace.LARGE.dp, vertical = FolioSpace.MEDIUM.dp))
                    MenuDivider()
                } else {
                MenuRow(stringResource(R.string.edit_home_screen), Icons.Rounded.AppRegistration) { onMove() }
                MenuDivider()
                if (badgeCountOf(BadgeKey.of(app)) > 0 && LocalIconLook.current.badges != BadgeStyle.OFF) {
                    val activity = androidx.activity.compose.LocalActivity.current as? MainActivity
                    MenuRow(stringResource(R.string.clear_badge), Icons.Rounded.NotificationsOff) {
                        activity?.let { BadgeClears.clear(app.packageName, it.latestNotifications, app.user) }; onDismiss()
                    }
                    MenuDivider()
                }
                // A shortcut exists only as this icon, so removing it deletes it (like iOS's "Delete Bookmark").
                val removeApp = onRemoveApp.takeIf { onHome && !app.isShortcut }
                MenuRow(when { app.isShortcut -> stringResource(R.string.delete_shortcut); removeApp != null -> stringResource(R.string.remove_app)
                    onHome -> stringResource(R.string.remove_from_home); else -> stringResource(R.string.add_to_home) },
                    if (onHome || app.isShortcut) Icons.Rounded.RemoveCircleOutline else Icons.Rounded.AddCircleOutline,
                    destructive = onHome || app.isShortcut, tag = "menu-remove-or-add") { removeApp?.invoke() ?: onAddOrRemove() }
                MenuDivider()
                onDeleteApp?.takeIf { !onHome && !app.isShortcut }?.let {
                    MenuRow(stringResource(R.string.delete_app), Icons.Rounded.DeleteOutline, destructive = true, tag = "menu-delete-app") { it() }
                    MenuDivider()
                }
                }
                // iOS keeps context menus short: the less common actions sit behind "More".
                if (!more) MenuRow(stringResource(R.string.more), Icons.Rounded.MoreHoriz, tag = "menu-more") { more = true }
                else {
                    if (lockedBy == null) MenuRow(if (hasFolders) stringResource(R.string.add_to_folder) else stringResource(R.string.create_folder), Icons.Rounded.CreateNewFolder, tag = "menu-folder") { onCreateFolder() }
                    onWidgets?.let { MenuDivider(); MenuRow(stringResource(R.string.widgets), Icons.Rounded.Widgets) { it() } }
                    onStack?.let { MenuDivider(); MenuRow(stringResource(R.string.stack_apps), Icons.Rounded.Layers) { it() } }
                    // Screenshot Mode: Rename and Edit Icon would change the real app under the stand-in's name.
                    if (app.iconFrom == null) {
                        MenuDivider()
                        MenuRow(stringResource(R.string.rename), Icons.Rounded.DriveFileRenameOutline) { onRename() }
                        onEditIcon?.let { MenuDivider(); MenuRow(stringResource(R.string.edit_icon), Icons.Rounded.Palette) { it() } }
                    }
                    MenuDivider()
                    MenuRow(if (hidden) stringResource(R.string.show_in_app_library) else stringResource(R.string.hide_from_app_library), if (hidden) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff) { onToggleHidden() }
                    categoryChoice?.let {
                        MenuDivider()
                        MenuRow(stringResource(R.string.change_category), Icons.Rounded.Category, tag = "menu-change-category") { picking = true }
                    }
                    MenuDivider()
                    MenuRow(if (app.isShortcut) stringResource(R.string.info_for_app) else stringResource(R.string.app_info), Icons.Rounded.Info) { onInfo() }
                }
                }
            }
        }
    }
}

/** Change Category in the app menu: the app's category now, the ones it can move to with their shown names, and what choosing does. */
internal class CategoryChoice(val current: LibraryCategory, val choices: List<Pair<LibraryCategory, String>>, val onChoose: (LibraryCategory) -> Unit)

@Composable
internal fun MenuRow(label: String, icon: ImageVector? = null, bitmap: Bitmap? = null, destructive: Boolean = false,
    tag: String? = null,
    /** False dims the row and stops taps (a size this widget can't be). */
    enabled: Boolean = true,
    /** Non-null adds iOS's leading checkmark column to a choice: true shows the mark, false keeps the labels lined up. */
    checked: Boolean? = null,
    /** Lines a label may take. A label wraps between words rather than being cut (A11Y-12), so every menu leaves this as it is. */
    maxLines: Int = Int.MAX_VALUE,
    onClick: () -> Unit) {
    val tint = (if (destructive) FolioColors.RedOnDark else Color.White).let { if (enabled) it else it.copy(alpha = .35f) }
    // The first line's height, so the checkmark and the icon sit beside the first line of a wrapped label.
    var firstLine by remember { mutableIntStateOf(0) }
    val firstLineDp = with(LocalDensity.current) { firstLine.toDp() }
    Row(Modifier.fillMaxWidth().heightIn(min = FolioTouch.MIN.dp).clickable(enabled = enabled, onClick = onClick)
        .then(if (tag != null) Modifier.testTag(tag) else Modifier)
        .then(if (checked != null) Modifier.semantics { selected = checked } else Modifier)
        .padding(horizontal = FolioSpace.LARGE.dp, vertical = FolioSpace.MEDIUM.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.Top) {
            if (checked != null) {
                Box(Modifier.width(24.dp).heightIn(min = firstLineDp), contentAlignment = Alignment.CenterStart) {
                    if (checked) Icon(Icons.Rounded.Check, null, tint = tint, modifier = Modifier.size(18.dp))
                }
            }
            Text(label, color = tint, fontSize = FolioType.CALLOUT.sp, fontWeight = FontWeight.Normal, maxLines = maxLines, overflow = TextOverflow.Ellipsis,
                onTextLayout = { if (it.lineCount > 0) firstLine = it.getLineBottom(0).roundToInt() },
                modifier = Modifier.weight(1f))
            if (bitmap != null || icon != null) {
                Spacer(Modifier.width(10.dp))
                Box(Modifier.heightIn(min = firstLineDp), contentAlignment = Alignment.Center) {
                    when {
                        bitmap != null -> Image(bitmap.asImageBitmap(), null, Modifier.size(22.dp).clip(RoundedCornerShape(5.dp)))
                        icon != null -> Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
                    }
                }
            } else Spacer(Modifier.width(10.dp))
        }
    }
}

@Composable
internal fun MenuDivider() = HorizontalDivider(color = Color.White.copy(alpha = .1f), thickness = .5.dp)

/** Rename an app: the typed name replaces the label everywhere, and an empty field puts Android's name back. */
@Composable
internal fun RenameAppAlert(app: AppEntry, onDismiss: () -> Unit, onRename: (String) -> Unit) {
    var name by remember(app.id) { mutableStateOf(if (app.label == app.systemLabel) "" else app.label) }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(app.id) { runCatching { focus.requestFocus() } }
    // Folio's alert is always dark, like its sheets, so the field's ink is white rather than the system's.
    val ink = Color.White
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.rename_app)) },
        text = {
            Column {
                Text(stringResource(R.string.leave_it_empty_to_use_s_again, app.systemLabel), fontSize = FolioType.FOOTNOTE.sp)
                androidx.compose.foundation.text.BasicTextField(name, { name = it.takeAppName() },
                    Modifier.padding(top = FolioSpace.MEDIUM.dp).fillMaxWidth().clip(RoundedCornerShape(8.dp))
                        .background(ink.copy(alpha = .08f)).padding(horizontal = FolioSpace.COMPACT.dp, vertical = FolioSpace.COMPACT.dp)
                        .focusRequester(focus).testTag("app-name"),
                    singleLine = true, textStyle = androidx.compose.ui.text.TextStyle(color = ink, fontSize = FolioType.BODY.sp),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(ink),
                    decorationBox = { field ->
                        Box {
                            // The app's own name as a hint, so an empty field doesn't look like a blank row.
                            if (name.isEmpty()) Text(app.systemLabel, color = FolioColors.PlaceholderLabel, fontSize = FolioType.BODY.sp)
                            field()
                        }
                    },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { onRename(name) }))
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = { onRename(name) }) { Text(stringResource(R.string.done)) } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } })
// The buttons stay Material's TextButton: Folio's AlertDialog restyles them itself, the way its other alerts do.
}

/** Reduce Motion with the motion pass: the menu fades out over this long instead of going back into the icon. */
private const val MENU_FADE_MS = 150

/** The app menu's usual width: its narrowest, which short labels at normal text keep. */
private val MENU_WIDTH = 260.dp
