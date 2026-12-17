package com.mccal.folio

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.res.stringResource
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

/** Opens an app's quick panel (provided by LauncherScreen; null when the gesture is off). */
internal val LocalAppPanel = staticCompositionLocalOf<((AppEntry) -> Unit)?> { null }

/**
 * Velox-style gesture (idea from Velox by Phillip Tennen): a quick upward flick on an app icon opens its panel.
 * Only claims clearly vertical upward flicks, so taps, long-presses and page swipes behave as before.
 */
internal fun Modifier.swipeUpForPanel(onSwipeUp: (() -> Unit)?): Modifier = if (onSwipeUp == null) this else pointerInput(onSwipeUp) {
    val threshold = 28.dp.toPx()
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Main)
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed || change.isConsumed) break
            val d = change.position - down.position
            if (-d.y > threshold && abs(d.x) < -d.y * .6f) { change.consume(); onSwipeUp(); break }
            if (d.y > threshold || abs(d.x) > threshold) break
        }
    }
}

/** The panel as a TalkBack action on its icon (A11Y-2), so reaching it never depends on the flick. Empty where the panel is off. */
@Composable
internal fun rememberPanelActions(app: AppEntry?, openPanel: ((AppEntry) -> Unit)?): List<CustomAccessibilityAction> {
    val label = stringResource(R.string.show_app_panel)
    return remember(app, openPanel, label) {
        if (app == null || openPanel == null) emptyList() else listOf(CustomAccessibilityAction(label) { openPanel(app); true })
    }
}

/** The newest three notifications of this very copy of [app]: a work or second copy has the same package name, but not the same messages. */
internal fun panelNotifications(items: List<NotificationItem>, app: AppEntry): List<NotificationItem> {
    val key = BadgeKey.of(app.component.packageName, app.user)
    return items.filter { it.appKey == key }.take(3)
}

/** What [app] is playing. Android tells Folio only about players in its own profile, so a copy in another one has none to show. */
internal fun panelMedia(playing: IslandActivity.Media?, app: AppEntry): IslandActivity.Media? =
    playing?.takeIf { it.packageName == BadgeKey.of(app.component.packageName, app.user) }

/** iOS-style app panel above the icon: shortcuts, the app's latest notifications and its music controls. */
@Composable
internal fun AppPanel(app: AppEntry, onDismiss: () -> Unit, onOpen: () -> Unit,
    /** Rises each time the panel is asked to open; a request while it is closing opens it again from where it is. */
    openRequests: Int = 0,
    /** The tweak's settings: which parts the panel has, in what order, and where it goes half folded. */
    options: Map<String, Map<String, String>> = emptyMap()) {
    val parts = cabinetParts(options)
    val context = LocalContext.current
    val density = LocalDensity.current
    val appear = remember { Animatable(0f) }
    // Reduce Motion (DYN-11): the panel only fades in, once and briefly, instead of growing out of the icon.
    val still = LocalReduceMotion.current
    val openSpec = if (still) tween(FolioMotion.FADE_MS) else FolioMotion.spring<Float>(FolioMotion.Appear)
    LaunchedEffect(Unit) { appear.animateTo(1f, openSpec) }
    // Closing is the opening reversed: the panel shrinks back toward the icon as it fades (only the fade with Reduce Motion).
    // [onDismiss] runs once it is gone; an action chosen in it runs first, at once.
    val scope = rememberCoroutineScope()
    val exit = remember { SurfaceExit() }
    val close: () -> Unit = { if (exit.leave()) scope.launch { appear.exit(exitSpec(still), onDismiss) } }
    val opensAtStart = remember { openRequests }
    LaunchedEffect(openRequests) { if (openRequests != opensAtStart && exit.reopen()) appear.animateTo(1f, openSpec) }
    RequestFastFrames(appear.isRunning)
    RegisterOpenWindow(LauncherSheets)
    val actions by produceState(emptyList<QuickAction>(), app.id, app.iconFrom) { value = withContext(Dispatchers.IO) { loadQuickActions(context, app, 4) } }
    val notifications = IslandListenerService.notifications.collectAsStateWithLifecycle().value.let { panelNotifications(it, app) }
    // The track itself, not what the island shows: a timer, a call or directions take the island while the music plays on.
    val media = panelMedia(IslandListenerService.media.collectAsStateWithLifecycle().value, app)
    val timed = CabinetPart.SCREEN_TIME in parts
    val screenTime by produceState<Long?>(null, app.id, timed) { value = if (timed) withContext(Dispatchers.IO) { screenTimeToday(context, app) } else null }
    // What there is to show now, in order: a part that is on but has nothing in it takes no room.
    val shown = parts.filter {
        when (it) {
            CabinetPart.MEDIA -> media != null
            CabinetPart.NOTIFICATIONS -> notifications.isNotEmpty()
            CabinetPart.SHORTCUTS -> actions.isNotEmpty()
            CabinetPart.SCREEN_TIME -> screenTime != null
        }
    }
    val hinge = LocalHinge.current

    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val view = LocalView.current
        RequestFastFrames(appear.isRunning)
        NoSystemDim()
        // While it closes the panel's window takes no touches, so taps reach Home beneath it (PNL-12).
        LaunchedEffect(view, exit.leaving) {
            (view.parent as? DialogWindowProvider)?.window?.let { w ->
                if (exit.leaving) w.addFlags(android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
                else w.clearFlags(android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
            }
        }
        LaunchedEffect(view) {
            (view.parent as? DialogWindowProvider)?.window?.let { w ->
                androidx.core.view.WindowCompat.getInsetsController(w, w.decorView).apply {
                    systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    hide(androidx.core.view.WindowInsetsCompat.Type.statusBars())
                }
            }
        }
        var origin by remember { mutableStateOf(Offset.Zero) }
        BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionOnScreen() }
            .graphicsLayer { alpha = appear.value.coerceIn(0f, 1f) }.background(Color.Black.copy(alpha = .3f))
            // A reply is typed above the keyboard: the panel moves up with it.
            .then(dismissScrim(close)).imePadding()) {
            val icon = IconBounds.of(app.id)
            val gap = with(density) { 12.dp.toPx() }
            var panelH by remember { mutableIntStateOf(0) }
            val iconCenterX = icon?.let { it.exactCenterX() - origin.x } ?: (constraints.maxWidth / 2f)
            val room = cabinetRoom(constraints.maxWidth, constraints.maxHeight, hinge, iconCenterX, TweakOptions.on(options, CABINET_ID, "flatHalf"))
            val panelW = minOf(with(density) { 320.dp.toPx() }, room.width - 2 * gap)
            val left = room.left + popupLeft(iconCenterX - room.left, panelW, room.width, gap)
            val iconTop = icon?.let { it.top - origin.y } ?: with(density) { maxHeight.toPx() } / 2
            // Above the icon (like Velox) unless there isn't room, then below it.
            val safeTop = if (room.top > 0f) room.top + gap else with(density) { 56.dp.toPx() }      // clear of the hinge, or of the camera and island
            val safeBottom = with(density) { 32.dp.toPx() }
            val above = iconTop - gap - panelH > safeTop
            val top = (if (above) iconTop - gap - panelH else (icon?.let { it.bottom - origin.y } ?: iconTop) + gap)
                .coerceIn(safeTop, (with(density) { maxHeight.toPx() } - panelH - safeBottom).coerceAtLeast(safeTop))
            val appAccent = rememberAppTint(app.icon, app.packageName)
            val tintPanel = LocalTintOptions.current.appMenu && appAccent != null
            val panelBg = if (tintPanel) paletteTint(FolioColors.PopoverSurface.copy(alpha = .97f), appAccent, PALETTE_PANEL * LocalTintOptions.current.palette) else FolioColors.PopoverSurface.copy(alpha = .97f)
            val panelBorder: BorderStroke = if (tintPanel) BorderStroke(1.2.dp, appAccent.copy(alpha = 0.45f)) else FolioGlass.edge
            // Taller than the screen allows (large text): the panel stops here and its list scrolls, with the header and Open pinned.
            Column(Modifier.offset { IntOffset(left.roundToInt(), top.roundToInt()) }.width(with(density) { panelW.toDp() })
                .heightIn(max = maxHeight - with(density) { (safeTop + safeBottom).toDp() })
                .onSizeChanged { panelH = it.height }
                .graphicsLayer {
                    if (!still) { val s = .85f + .15f * appear.value; scaleX = s; scaleY = s }
                    transformOrigin = TransformOrigin(((iconCenterX - left) / panelW).coerceIn(0f, 1f), if (above) 1f else 0f)
                }
                .clip(RoundedCornerShape(FolioRadius.PANEL.dp)).background(panelBg).border(panelBorder, RoundedCornerShape(FolioRadius.PANEL.dp))
                .clickable(remember { MutableInteractionSource() }, null) {}.padding(FolioSpace.COMFY.dp),
                verticalArrangement = Arrangement.spacedBy(FolioSpace.COMPACT.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(app, null, Modifier.size(36.dp), shape = RoundedCornerShape(9.dp), badge = false)
                    Spacer(Modifier.width(10.dp))
                    Text(app.label, color = Color.White, fontSize = FolioType.BODY.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    // The pill is drawn as before; its tap is FolioTouch.MIN tall (A11Y-1).
                    Box(Modifier.heightIn(min = FolioTouch.MIN.dp).clip(CircleShape).clickable(role = Role.Button) { if (!exit.leaving) { onOpen(); close() } }, contentAlignment = Alignment.Center) {
                        Text(stringResource(R.string.open), color = Color.Black, fontSize = FolioType.COMPACT.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clip(CircleShape).background(Color.White).padding(horizontal = FolioSpace.COMFY.dp, vertical = FolioSpace.SNUG.dp))
                    }
                }
                Column(Modifier.weight(1f, fill = false).fadingVerticalScroll(), verticalArrangement = Arrangement.spacedBy(FolioSpace.COMPACT.dp)) {
                    shown.forEach { part ->
                        when (part) {
                            CabinetPart.MEDIA -> media?.let { m ->
                                val album = if (LocalTintOptions.current.mediaCabinet) rememberAccent(m.art) else null
                                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(FolioRadius.GROUP.dp)).background(mediaCardColor(Color.White.copy(alpha = .08f), album, LocalTintOptions.current.album)).padding(FolioSpace.COMPACT.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    (m.art ?: m.icon)?.let { Image(it.asImageBitmap(), null, Modifier.size(40.dp).clip(RoundedCornerShape(8.dp))) }
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(m.title, color = Color.White, fontSize = FolioType.COMPACT.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        m.subtitle?.let { Text(it, color = Color.White.copy(alpha = .6f), fontSize = FolioType.GROUP_LABEL.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                    }
                                    val t = runCatching { m.controller.transportControls }.getOrNull()
                                    TransportButton(Icons.Rounded.FastRewind, stringResource(R.string.media_previous), 30.dp) { t?.skipToPrevious() }
                                    TransportButton(if (m.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        stringResource(if (m.playing) R.string.pause else R.string.play), 34.dp) {
                                        if (m.playing) t?.pause() else t?.play()
                                    }
                                    TransportButton(Icons.Rounded.FastForward, stringResource(R.string.media_next), 30.dp) { t?.skipToNext() }
                                }
                            }
                            CabinetPart.NOTIFICATIONS -> Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(FolioRadius.GROUP.dp)).background(Color.White.copy(alpha = .08f))) {
                                notifications.forEachIndexed { index, item ->
                                    if (index > 0) MenuDivider()
                                    Column(Modifier.fillMaxWidth().heightIn(min = FolioTouch.MIN.dp).clickable { if (!exit.leaving) { IslandListenerService.openNotification(context, item); close() } }
                                        .padding(horizontal = FolioSpace.MEDIUM.dp, vertical = FolioSpace.COMPACT.dp), verticalArrangement = Arrangement.Center) {
                                        Text(item.title ?: item.appLabel, color = Color.White, fontSize = FolioType.COMPACT.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        item.text?.let { Text(it, color = Color.White.copy(alpha = .7f), fontSize = FolioType.FOOTNOTE.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                                    }
                                    // What Notification Center offers too, where the app does.
                                    if (item.canReply || item.canMarkRead) {
                                        var replying by remember(item.key) { mutableStateOf(false) }
                                        val place = Modifier.padding(start = FolioSpace.MEDIUM.dp, end = FolioSpace.MEDIUM.dp, bottom = FolioSpace.SMALL.dp)
                                        // The buttons and the field crossfade, and the panel grows to hold the field instead of jumping.
                                        ContentSwap(replying, "cabinet reply", Modifier.fillMaxWidth()) { now -> // english-only
                                            if (now) QuickReplyField(item.title, place, onSend = { IslandListenerService.reply(context, item.key, it) }, onDone = { replying = false })
                                            else FlowRow(place, horizontalArrangement = Arrangement.spacedBy(FolioSpace.SMALL.dp)) {
                                                if (item.canReply) MessageActionPill(stringResource(R.string.reply)) { replying = true }
                                                if (item.canMarkRead) MessageActionPill(stringResource(R.string.mark_as_read)) { IslandListenerService.markRead(item.key) }
                                            }
                                        }
                                    }
                                }
                            }
                            CabinetPart.SHORTCUTS -> Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(FolioRadius.GROUP.dp)).background(Color.White.copy(alpha = .08f))) {
                                actions.forEachIndexed { index, action ->
                                    if (index > 0) MenuDivider()
                                    MenuRow(action.label, bitmap = action.icon) {
                                        if (!exit.leaving) { startQuickAction(context, app, action); close() }
                                    }
                                }
                            }
                            CabinetPart.SCREEN_TIME -> Row(Modifier.fillMaxWidth().heightIn(min = FolioTouch.MIN.dp).clip(RoundedCornerShape(FolioRadius.GROUP.dp))
                                .background(Color.White.copy(alpha = .08f)).padding(horizontal = FolioSpace.MEDIUM.dp, vertical = FolioSpace.COMPACT.dp)
                                .semantics(mergeDescendants = true) { }.testTag("cabinet-screen-time"), verticalAlignment = Alignment.CenterVertically) {
                                Text(stringResource(R.string.cabinet_screen_time_today), Modifier.weight(1f).padding(end = FolioSpace.SMALL.dp), color = Color.White, fontSize = FolioType.COMPACT.sp)
                                Text(screenTimeText(screenTime ?: 0L), color = Color.White.copy(alpha = .7f), fontSize = FolioType.COMPACT.sp)
                            }
                        }
                    }
                    if (shown.isEmpty())
                        Text(stringResource(R.string.no_shortcuts_or_notifications_for_1, app.label), color = Color.White.copy(alpha = .6f), fontSize = FolioType.FOOTNOTE.sp)
                }
            }
        }
    }
}

/** A media button: the glyph stays [size], the tap is [FolioTouch.MIN] (A11Y-1). */
@Composable
private fun TransportButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, size: androidx.compose.ui.unit.Dp, onClick: () -> Unit) {
    Box(Modifier.size(FolioTouch.MIN.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = Color.White, modifier = Modifier.size(size))
    }
}
