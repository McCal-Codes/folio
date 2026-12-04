package com.mccal.folio

import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.combinedClickable
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionOnScreen
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * App Library categories, from the category apps declare plus simple package hints. Suggestions, Recently Added and Hidden (the locked
 * tile of hidden apps) are worked out from what was opened, installed and hidden, never looked up or chosen ([LibraryOrganizer.choosable]).
 */
enum class LibraryCategory(@androidx.annotation.StringRes val title: Int) {
    SUGGESTIONS(R.string.suggestions), RECENTLY_ADDED(R.string.recently_added), HIDDEN(R.string.hidden_apps_title), SOCIAL(R.string.social), PRODUCTIVITY(R.string.productivity_finance), CREATIVITY(R.string.photo_video),
    ENTERTAINMENT(R.string.entertainment), GAMES(R.string.games), INFO(R.string.information_reading), TRAVEL(R.string.travel_maps),
    SHOPPING(R.string.shopping_food), UTILITIES(R.string.utilities), OTHER(R.string.other);

    companion object {
        // One answer per package for the life of the process: the same apps are sorted again on every change to the list.
        private val known = java.util.concurrent.ConcurrentHashMap<String, LibraryCategory>()

        fun of(pm: PackageManager, packageName: String): LibraryCategory =
            known.getOrPut(packageName) { lookup(pm, packageName) }

        /** An installed, updated or removed package may declare another category now; the next list asks again. */
        fun forget(packageName: String) { known.remove(packageName) }

        private fun lookup(pm: PackageManager, packageName: String): LibraryCategory {
            val p0 = packageName.lowercase()
            // Browsers and system tools often declare odd categories; our hints win for them.
            if (hint(p0, "chrome", "firefox", "browser", "opera", "brave", "edge", "duckduckgo", "settings", "myfiles", "files",
                    "clock", "calculator", "contacts", "dialer", "vending", "authenticator", "callfilter", "call.filter", "vpn")) return UTILITIES
            val declared = runCatching { pm.getApplicationInfo(packageName, 0).category }.getOrDefault(ApplicationInfo.CATEGORY_UNDEFINED)
            when (declared) {
                ApplicationInfo.CATEGORY_SOCIAL -> return SOCIAL
                ApplicationInfo.CATEGORY_PRODUCTIVITY -> return PRODUCTIVITY
                ApplicationInfo.CATEGORY_IMAGE, ApplicationInfo.CATEGORY_VIDEO -> return if (hint(packageName, "youtube", "netflix", "tv", "hulu", "disney", "twitch")) ENTERTAINMENT else CREATIVITY
                ApplicationInfo.CATEGORY_AUDIO -> return ENTERTAINMENT
                ApplicationInfo.CATEGORY_GAME -> return GAMES
                ApplicationInfo.CATEGORY_NEWS -> return INFO
                ApplicationInfo.CATEGORY_MAPS -> return TRAVEL
                ApplicationInfo.CATEGORY_ACCESSIBILITY -> return UTILITIES
            }
            val p = packageName.lowercase()
            return when {
                hint(p, "discord", "twitter", "instagram", "facebook", "whatsapp", "telegram", "snapchat", "reddit", "linkedin", "tiktok", "threads", "messenger", "signal", "teams", "slack") -> SOCIAL
                hint(p, "mail", "gmail", "calendar", "office", "docs", "sheets", "notes", "drive", "bank", "pay", "wallet", "finance", "cash", "venmo", "chatgpt", "claude", "perplexity", "bard", "calendly") -> PRODUCTIVITY
                hint(p, "spotify", "music", "youtube", "netflix", "hulu", "disney", "twitch", "podcast", "audible", "tv") -> ENTERTAINMENT
                hint(p, "camera", "gallery", "photo", "lightroom", "snapseed", "video", "capcut") -> CREATIVITY
                hint(p, "game", "games", "roblox", "minecraft", "chess") -> GAMES
                hint(p, "news", "weather", "kindle", "books", "health", "fitness", "wiki") -> INFO
                hint(p, "maps", "uber", "lyft", "airline", "travel", "transit", "waze", "airbnb") -> TRAVEL
                hint(p, "shop", "amazon", "store", "ebay", "doordash", "ubereats", "grubhub", "food", "starbucks", "target", "walmart") -> SHOPPING
                hint(p, "settings", "files", "myfiles", "clock", "calculator", "contacts", "dialer", "phone", "messaging", "vending", "chrome", "browser", "firefox", "vpn", "authenticator", "security") -> UTILITIES
                else -> OTHER
            }
        }

        private fun hint(p: String, vararg words: String) = words.any { p.contains(it) }
    }
}

/** What a screen reader says for an icon with no label beside it: a clone adds Dual, so it isn't read as its original. */
@Composable
private fun spokenName(app: AppEntry): String = if (app.kind == ProfileKind.CLONE && app.iconFrom == null) "${app.label}, ${profileName(app)}" else app.label

/** iOS App Library tile: three big icons and a mini cluster that opens the whole category. */
@Composable
internal fun CategoryCard(title: String, apps: List<AppEntry>, modifier: Modifier, labelColor: Color = Color.White, onLaunch: (AppEntry) -> Unit,
    /** Holding a large icon opens the app menu, as the A to Z rows do ([FeatureGate.LIBRARY_REVAMP]); null keeps a tap only. */
    onActions: ((AppEntry) -> Unit)? = null,
    /** With [onActions]: Home's drag, so a large icon is picked up and carried to Home as an A to Z row is. */
    drag: HomeDragState? = null, page: Int? = null,
    /** With [onActions]: a glass tile (solid under Reduce Transparency), and where it is, so the open category can grow from it. */
    onPlaced: ((androidx.compose.ui.layout.LayoutCoordinates) -> Unit)? = null,
    /** With [onActions]: the row's label scale ([tileLabelScale]), so every title in the row is set the same. */
    labelScale: Float = 1f,
    onOpen: () -> Unit) {
    val showAllText = stringResource(R.string.show_all_apps_in, apps.size, title)
    val appOptionsLabel = stringResource(R.string.app_options)
    val revamp = onActions != null
    // The revamp's tiles are glass over the library's own panel; Reduce Transparency gets the solid card. Before it, today's fill.
    val surface = when {
        !revamp -> FolioGlass.card
        LocalSolidGlass.current -> FolioColors.SurfaceCard
        // Smoky glass with the hairline edge, so a tile reads on a pale wallpaper as well as a dark one.
        else -> FolioGlass.frostedTile
    }
    // Liquid Glass (on the glass tiles only): clear glass with a refracting rim, a touch lighter than the panel in light
    // appearance and darkened in dark appearance by the rim's own tint, instead of the smoky fill.
    val tileFill = if (LocalDuoPalette.current.dark) .04f else .20f
    val liquid = if (revamp && !LocalSolidGlass.current) liquidGlassFill(LiquidSurface.LIBRARY, tileFill) else null
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(1f).then(if (onPlaced != null) Modifier.onGloballyPositioned(onPlaced) else Modifier)
            .clip(RoundedCornerShape(FolioRadius.PANEL.dp)).background(liquid ?: surface)
            .then(if (liquid != null) Modifier.liquidGlassRim(LiquidSurface.LIBRARY, FolioRadius.PANEL * androidx.compose.ui.platform.LocalDensity.current.density, onGlass = true, clearAlpha = tileFill) else Modifier)
            .border(FolioGlass.edge, RoundedCornerShape(FolioRadius.PANEL.dp)).padding(FolioSpace.MEDIUM.dp)) {
            val gap = 10.dp
            val cell = ((maxWidth - gap) / 2).coerceAtLeast(0.dp)  // a card measured very narrow mid-resize must not give a negative corner (crash on a window-size change)
            val big = if (apps.size > 4) apps.take(3) else apps.take(4)
            val rest = if (apps.size > 4) apps.drop(3) else emptyList()
            Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                for (row in 0 until 2) Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    for (col in 0 until 2) {
                        val index = row * 2 + col
                        when {
                            index < big.size -> {
                                val app = big[index]
                                val place = androidx.compose.runtime.remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
                                AppIcon(app, spokenName(app), Modifier.size(cell)
                                    .then(when {
                                        onActions == null -> Modifier.clickable { onLaunch(app) }
                                        // Home's drag owns the hold, exactly as for an A to Z row: a hold opens the menu, a hold and move carries
                                        // the app to Home. The menu lifts the icon from where it is, so its place is kept as it moves.
                                        drag != null -> Modifier.onGloballyPositioned { place[0] = it }.iconBoundsOnPress(app.id) { place[0] }
                                            .dropRegion(drag, DropTarget.Library(app.id), app.id, page)
                                            .clickable { onLaunch(app) }.semantics { onLongClick(appOptionsLabel) { onActions(app); true } }
                                        else -> Modifier.onGloballyPositioned { place[0] = it }
                                            // Measured on the hold, not on every frame, so the menu lifts the icon from where it is.
                                            .combinedClickable(onLongClickLabel = appOptionsLabel, onLongClick = {
                                                place[0]?.takeIf { it.isAttached }?.let { IconBounds.update(app.id, it.boundsInWindow().toAndroidBounds()) }
                                                onActions(app)
                                            }) { onLaunch(app) }
                                    }), shape = RoundedCornerShape(cell * .24f))
                            }
                            index == 3 && rest.isNotEmpty() -> Box(Modifier.size(cell).clip(RoundedCornerShape(cell * .24f))
                                .clickable(onClick = onOpen).semantics { contentDescription = showAllText }) {
                                val mini = ((cell - 4.dp) / 2).coerceAtLeast(0.dp)
                                Column(verticalArrangement = Arrangement.spacedBy(FolioSpace.TINY.dp)) {
                                    rest.take(4).chunked(2).forEach { pair ->
                                        Row(horizontalArrangement = Arrangement.spacedBy(FolioSpace.TINY.dp)) {
                                            pair.forEach { AppIcon(it, null, Modifier.size(mini).clip(RoundedCornerShape(mini * .24f))) }
                                        }
                                    }
                                }
                            }
                            else -> Spacer(Modifier.size(cell))
                        }
                    }
                }
            }
        }
        // iOS sets a category's title on two lines ("Productivity & Finan..." was cut at one, 27 Oct sweep F08); two 12 sp lines still fit the 48 dp target.
        if (revamp) TileLabel(title, labelColor, labelScale, Modifier.clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onOpen))
        else Text(title, color = labelColor, fontSize = FolioType.GROUP_LABEL.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
            lineHeight = (FolioType.GROUP_LABEL * 1.25f).sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(top = FolioSpace.SNUG.dp).clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onOpen)
                .heightIn(min = FolioTouch.MIN.dp).wrapContentHeight(Alignment.CenterVertically))
    }
}

/** A tile label's style at [scale] (see [tileLabelScale]): 12 sp semibold on 1.25 lines, as the tiles have always used. */
internal fun tileLabelStyle(scale: Float = 1f) = androidx.compose.ui.text.TextStyle(fontSize = (FolioType.GROUP_LABEL * scale).sp,
    fontWeight = FontWeight.SemiBold, lineHeight = (FolioType.GROUP_LABEL * 1.25f * scale).sp)

/**
 * The scale for every label in one row of tiles [tileWidth] pixels wide, so each title's widest word fits on a line and no word is
 * split; the same for the whole row, so their lines match. Never smaller than the labels at the phone's normal text size.
 */
@Composable
internal fun tileLabelScale(titles: List<String>, tileWidth: Float): Float {
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale
    val style = androidx.compose.material3.LocalTextStyle.current.merge(tileLabelStyle())
    return androidx.compose.runtime.remember(titles, tileWidth, fontScale, style) {
        titles.minOfOrNull { wordFitScale(measurer.longestWordWidth(it, style), tileWidth * WORD_FIT_SLACK, 1f / fontScale) } ?: 1f
    }
}

/**
 * A tile's title under it ([FeatureGate.LIBRARY_REVAMP]): up to two lines broken between words, an ellipsis only at the end of the
 * second, and its first line at the same height in every tile of a row ([tileLabelSlot]) whether it takes one line or two.
 */
@Composable
private fun TileLabel(title: String, color: Color, scale: Float, modifier: Modifier = Modifier) {
    val style = tileLabelStyle(scale)
    val density = androidx.compose.ui.platform.LocalDensity.current
    val (top, height) = with(density) { tileLabelSlot(style.lineHeight.toDp().value, FolioTouch.MIN.toFloat()) }
    // heightIn, not height: a fixed height a hair short of two lines would make the text ellipsize after one.
    Box(Modifier.padding(top = FolioSpace.SNUG.dp).fillMaxWidth().heightIn(min = height.dp).then(modifier), contentAlignment = Alignment.TopCenter) {
        Text(title, color = color, style = style, maxLines = 2, overflow = TextOverflow.Ellipsis,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(top = top.dp))
    }
}

/**
 * The locked Hidden tile ([FeatureGate.LIBRARY_REVAMP]), drawn like a category tile but with a lock and the count, never the hidden
 * apps' icons. Tapping it asks for the phone's lock, as Settings' Hidden Apps row does; the caller opens the apps after that.
 */
@Composable
internal fun HiddenTile(count: Int, modifier: Modifier, labelColor: Color, onPlaced: ((androidx.compose.ui.layout.LayoutCoordinates) -> Unit)? = null,
    labelScale: Float = 1f, onUnlock: () -> Unit) {
    val title = stringResource(R.string.hidden_apps_title)
    val spoken = stringResource(R.string.library_hidden_tile, count)
    val surface = if (LocalSolidGlass.current) FolioColors.SurfaceCard else FolioGlass.frostedTile
    Column(modifier.clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onUnlock)
        // One control for a screen reader: "Hidden Apps, locked, 3", a button.
        .clearAndSetSemantics {
            contentDescription = spoken; role = androidx.compose.ui.semantics.Role.Button
            onClick { onUnlock(); true }
        }.testTag("library-hidden-tile"),
        horizontalAlignment = Alignment.CenterHorizontally) {
        BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(1f).then(if (onPlaced != null) Modifier.onGloballyPositioned(onPlaced) else Modifier)
            .clip(RoundedCornerShape(FolioRadius.PANEL.dp)).background(surface).border(FolioGlass.edge, RoundedCornerShape(FolioRadius.PANEL.dp)),
            contentAlignment = Alignment.Center) {
            // The lock follows the tile's size, so it reads the same on the cover and unfolded.
            val lock = maxWidth * .3f
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Rounded.Lock, null, tint = Color.White.copy(alpha = .9f),
                    modifier = Modifier.size(lock))
                Text(count.toString(), color = Color.White.copy(alpha = .9f), fontSize = FolioType.GROUP_LABEL.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = FolioSpace.SNUG.dp))
            }
        }
        TileLabel(title, labelColor, labelScale)
    }
}

/** A category opened full size: a simple icon grid with labels. */
/** An App Library category opened like an iOS folder: big title and a rounded glass card of every app, over a dimmed background. */
@Composable
internal fun CategoryFolder(title: String, apps: List<AppEntry>, onDismiss: () -> Unit, onLaunch: (AppEntry) -> Unit, onActions: (AppEntry) -> Unit,
    /** The tile it was opened from ([FeatureGate.LIBRARY_REVAMP]): the card grows from it and goes back to it. Null opens it centered, as before. */
    tile: (() -> androidx.compose.ui.layout.LayoutCoordinates?)? = null) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val solidGlass = LocalSolidGlass.current
        val appear = rememberEntrance(FolioMotion.pick(old = .82f to 600f, new = FolioMotion.Menu), scenario = PerfScenario.MENU)
        val fade = rememberReducedFade()
        val hinge = LocalHinge.current
        // A table-top fold that is bent keeps today's centered card, which the fold-avoiding box moves off the hinge.
        val grow = tile != null && !(hinge?.active == true && !hinge.vertical)
        val reduceMotion = LocalReduceMotion.current
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        val leave = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(1f) }
        var closing by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
        // Closing goes back into the tile (Reduce Motion: a short fade), then the window goes; a second tap while it does is ignored.
        val dismiss: () -> Unit = {
            if (!grow) onDismiss() else if (!closing) {
                closing = true
                scope.launch {
                    if (reduceMotion) leave.animateTo(0f, androidx.compose.animation.core.tween(FolioMotion.FADE_MS))
                    else appear.animateTo(0f, FolioMotion.spring(FolioMotion.Firm))
                    onDismiss()
                }
            }
        }
        androidx.activity.compose.BackHandler(enabled = grow, onBack = dismiss)
        RequestFastFrames(grow && (appear.isRunning || leave.isRunning))
        val shown = { appear.value.coerceIn(0f, 1f) * fade.value * leave.value }
        // FolioDialogWindow(dim = 0f, blurRadiusDp = 24) used to blur behind this window, which does nothing where Android has window blur off
        // (battery saver, some emulators). Home's own blur works everywhere and follows Settings, and fades in with this folder (FolderBlur);
        // Reduce Transparency gets the stronger dim and no blur.
        FolioDialogWindow(dim = 0f)
        RegisterFolderBlur { FolderBackdrop.blurLevel(shown(), solidGlass) }
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = shown() }.background(FolderBackdrop.scrim(solidGlass)).clickable(androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, onClick = dismiss)
            .testTag("category-folder-scrim"))
        if (grow) GrownCategory(title, apps, tile!!, hinge, appear, shown, onLaunch, onActions)
        else FoldAvoidingBox(Modifier.windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.safeDrawing).padding(FolioSpace.XXL.dp)) {
            BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val width = minOf(maxWidth, 560.dp)
                val availableHeight = maxHeight
                // ~84dp per app: three or four columns on the cover, up to six unfolded.
                val columns = evenColumnsOnHinge(categoryGridColumns(apps, width - 40.dp), 3)
                Column(Modifier.width(width).graphicsLayer {
                    alpha = appear.value * fade.value; scaleX = .9f + .1f * appear.value; scaleY = scaleX
                }) {
                    Text(title, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = FolioSpace.SMALL.dp, bottom = FolioSpace.MEDIUM.dp))
                    CategoryGrid(apps, columns, availableHeight - 64.dp, onLaunch, onActions)
                }
            }
        }
    }
}

/**
 * The open category placed over its own tile ([categoryCardPlacement]) and grown from it with the menu spring; under Reduce Motion
 * [appear] is already 1, so only the fade shows. Its title can be dragged to move the card, which stays on screen and off the fold;
 * the place is not remembered, and closing goes back to the tile.
 */
@Composable
private fun GrownCategory(title: String, apps: List<AppEntry>, tile: () -> androidx.compose.ui.layout.LayoutCoordinates?, hinge: Hinge?,
    appear: androidx.compose.animation.core.Animatable<Float, androidx.compose.animation.core.AnimationVector1D>, shown: () -> Float,
    onLaunch: (AppEntry) -> Unit, onActions: (AppEntry) -> Unit) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    // Read once, when the card opens: the library does not move under it.
    val from = androidx.compose.runtime.remember { tile()?.takeIf { it.isAttached }?.let { it.positionOnScreen() to it.size } }
    var area by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<Pair<androidx.compose.ui.geometry.Offset, androidx.compose.ui.unit.IntSize>?>(null) }
    var cardHeight by androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(0) }
    var moved by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    Box(Modifier.fillMaxSize().windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.safeDrawing)
        .onGloballyPositioned { area = it.positionOnScreen() to it.size },
        // Top left, not top start: the card is offset in screen pixels from the left, also in right-to-left.
        contentAlignment = androidx.compose.ui.AbsoluteAlignment.TopLeft) {
        val (origin, size) = area ?: return@Box
        // The tile in this area's pixels; without one (it scrolled away) the card opens in the middle.
        val tileRect = from?.let { (pos, s) -> androidx.compose.ui.geometry.Rect(pos - origin, androidx.compose.ui.geometry.Size(s.width.toFloat(), s.height.toFloat())) }
            ?: androidx.compose.ui.geometry.Rect(androidx.compose.ui.geometry.Offset(size.width / 2f, size.height / 2f), androidx.compose.ui.geometry.Size(1f, 1f))
        // The book fold in this area's pixels. This assumes Folio's window starts at the screen's corner, as it does on a Fold; the
        // hinge is in window pixels and the area in screen pixels.
        val fold = hinge?.takeIf { it.vertical }?.let { (it.startPx - origin.x)..(it.endPx - origin.x) }
        val px = { dp: androidx.compose.ui.unit.Dp -> with(density) { dp.toPx() } }
        val where = tileRect.translate(moved)
        val placement = categoryCardPlacement(where.left, where.top, where.right, where.bottom, size.width.toFloat(), size.height.toFloat(), cardHeight.toFloat(),
            maxWidth = px(560.dp), minWidth = px(40.dp + 84.dp * 3), margin = px(FolioSpace.XXL.dp), fold = fold)
        // The drag is kept to where the card can go, so after pushing past an edge it follows the finger as soon as it turns back.
        val slack = androidx.compose.ui.geometry.Offset(where.center.x - (placement.left + placement.width / 2), where.center.y - (placement.top + cardHeight / 2f))
        androidx.compose.runtime.SideEffect {
            if (moved != androidx.compose.ui.geometry.Offset.Zero && (kotlin.math.abs(slack.x) > .5f || kotlin.math.abs(slack.y) > .5f)) moved -= slack
        }
        val width = with(density) { placement.width.toDp() }
        // ~84dp per app; across the fold an even count, so the middle gutter is on the hinge.
        val columns = evenColumns(categoryGridColumns(apps, width - 40.dp), 3, placement.crossesFold)
        val maxHeight = with(density) { size.height.toDp() } - FolioSpace.XXL.dp * 2
        // absoluteOffset: the placement is in screen pixels from the left, so a right-to-left layout must not mirror it.
        Column(Modifier.absoluteOffset { androidx.compose.ui.unit.IntOffset(placement.left.toInt(), placement.top.toInt()) }.width(width)
            .onSizeChanged { cardHeight = it.height }
            .graphicsLayer {
                val p = appear.value
                val start = (tileRect.width / placement.width.coerceAtLeast(1f)).coerceIn(.05f, 1f)
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0f)
                scaleX = start + (1f - start) * p; scaleY = scaleX
                translationX = (tileRect.left - placement.left) * (1f - p)
                translationY = (tileRect.top - placement.top) * (1f - p)
                alpha = shown()
            }) {
            Text(title, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().heightIn(min = FolioTouch.MIN.dp).pointerInput(Unit) {
                    detectDragGestures { change, amount -> change.consume(); moved += amount }
                }.padding(start = FolioSpace.SMALL.dp, bottom = FolioSpace.MEDIUM.dp).testTag("category-folder-title"))
            CategoryGrid(apps, columns, maxHeight - 64.dp, onLaunch, onActions)
        }
    }
}

/**
 * How many columns an open category's grid of [room] gets: about 84 dp per app, three to six, and fewer (down to two) when large
 * text makes an app's widest label word wider than its cell, so every label breaks only between words and keeps a gap to the next.
 */
@Composable
private fun categoryGridColumns(apps: List<AppEntry>, room: androidx.compose.ui.unit.Dp): Int {
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val style = androidx.compose.material3.LocalTextStyle.current.merge(androidx.compose.ui.text.TextStyle(fontSize = FolioType.CAPTION.sp))
    val labels = apps.map { it.label }
    val need = androidx.compose.runtime.remember(labels, style, density) { labels.maxOfOrNull { measurer.longestWordWidth(it, style) } ?: 0f }
    return with(density) {
        // A clear gap between neighbors' labels (HAIR inside each cell would leave them nearly touching at large text).
        val fit = columnsForLabels(room.toPx(), 84.dp.toPx(), need, FolioSpace.COMFY.dp.toPx(), 2, 6)
        // At the phone's normal text size this is the 84 dp grid it has always been: never fewer than three.
        if (need + FolioSpace.COMFY.dp.toPx() <= 84.dp.toPx()) fit.coerceAtLeast(3) else fit
    }
}

/** Every app in an open category, lazily, so a category with dozens of apps only builds the rows on screen as it opens. */
@Composable
private fun CategoryGrid(apps: List<AppEntry>, columns: Int, maxHeight: androidx.compose.ui.unit.Dp, onLaunch: (AppEntry) -> Unit, onActions: (AppEntry) -> Unit) {
    val gridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
        androidx.compose.foundation.lazy.grid.GridCells.Fixed(columns),
        Modifier.fillMaxWidth().heightIn(max = maxHeight).clip(RoundedCornerShape(36.dp))
            .background(FolioColors.SheetSurface.copy(alpha = .96f)).border(FolioGlass.edge, RoundedCornerShape(36.dp))
            .pointerInput(Unit) { detectTapGestures() }
            .edgeFade(gridState).testTag("category-folder"),
        state = gridState, contentPadding = androidx.compose.foundation.layout.PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(FolioSpace.COMFY.dp)) {
        items(apps.size, key = { apps[it].id }) { index ->
            val app = apps[index]
            val place = androidx.compose.runtime.remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
            // This card is its own window, so the held icon's bounds are taken on screen (the menu sits in Home's window, which starts
            // at the screen's corner), and on the first finger-down so the menu opens at the copy that was held.
            Column(Modifier.clip(RoundedCornerShape(FolioRadius.CARD.dp)).iconBoundsOnPress(app.id, inScreen = true) { place[0] }
                .combinedClickable(onLongClick = { onActions(app) }) { onLaunch(app) }.padding(vertical = FolioSpace.TINY.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                AppIcon(app, null, Modifier.size(54.dp).onGloballyPositioned { place[0] = it }, shape = RoundedCornerShape(13.dp))
                // Two lines broken between words ([categoryGridColumns] keeps every widest word on one line), with a gap to the next column.
                Text(app.label, color = Color.White, fontSize = FolioType.CAPTION.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.padding(top = FolioSpace.TINY.dp, start = FolioSpace.HAIR.dp, end = FolioSpace.HAIR.dp))
                // A clone sits beside its original with the same name, as in the A to Z list.
                if (app.kind == ProfileKind.CLONE && app.iconFrom == null) Text(profileName(app), color = Color.White.copy(alpha = .6f), style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                    maxLines = 1, modifier = Modifier.testTag("category-profile-${app.id}"))
            }
        }
    }
}
