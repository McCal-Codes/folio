package com.mccal.folio

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import android.content.Intent
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Battery2Bar
import androidx.compose.material.icons.rounded.Battery4Bar
import androidx.compose.material.icons.rounded.Battery6Bar
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BatteryFull
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.format.DateTimeFormatter

/**
 * Simple Home in place of Folio's while Simple Mode is on: LauncherScreen's one branch point asks this first and draws
 * nothing else when it returns true. Shown whenever Simple is on, whatever [FeatureGate.SIMPLE_MODE] says, so a phone
 * already in Simple always keeps its way out; the gate is where Simple is turned on (SimpleSettings.kt).
 */
@Composable
internal fun simpleHomeShown(state: LauncherState, model: LauncherModel, homeRequests: Int, onLaunch: (AppEntry) -> Unit): Boolean {
    // Safe Mode draws Folio's own Home, so a fault in Simple Home can never loop: the way out is always there. Simple's
    // settings are untouched and it comes back as soon as Safe Mode is off.
    SimpleQuiet.active = state.simple != null && !SafeMode.active
    if (SafeMode.active) return false
    val setup = state.simple ?: return false
    if (SimpleQuiet.allSettings.value) { SimpleAllSettingsWatch(homeRequests); return false }
    SimpleWindow { SimpleHome(state, setup, model, homeRequests, onLaunch) }
    return true
}

/**
 * While a helper has Folio's full Settings open from Helper Settings, Folio's own Home is underneath it. Simple comes
 * back as soon as Settings closes, the Home button is pressed or Folio leaves the screen (or if Settings never opened).
 */
@Composable
private fun SimpleAllSettingsWatch(homeRequests: Int) {
    val back = { SimpleQuiet.allSettings.value = false }
    val startRequests = remember { homeRequests }
    LaunchedEffect(homeRequests) { if (homeRequests != startRequests) back() }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { back() }
    LaunchedEffect(Unit) {
        var opened = false
        val watch = launch {
            androidx.compose.runtime.snapshotFlow { LauncherSheets.anyOpen() }.collect { open ->
                if (open) opened = true else if (opened) back()
            }
        }
        kotlinx.coroutines.delay(SIMPLE_SETTINGS_WAIT_MS)
        if (!opened) { watch.cancel(); back() }
    }
}

private const val SIMPLE_SETTINGS_WAIT_MS = 5_000L

/** The Simple screens. Home and More Apps are the person's; the rest are the helper's, behind the screen lock. */
internal enum class SimpleScreen(val parent: SimpleScreen?) {
    HOME(null), MORE(HOME), SETTINGS(HOME), TEXT_SIZE(SETTINGS), PEOPLE(SETTINGS), EDIT(SETTINGS), ADD(EDIT), REORDER(EDIT), REMOVE(EDIT);

    /** A helper page, open only after the screen lock (or the hold). */
    val unlocked: Boolean get() = this != HOME && this != MORE
}

/** Helper Settings locks itself after this long untouched. */
internal const val SIMPLE_IDLE_RELOCK_MS = 5 * 60_000L

/**
 * The longest Helper Settings stays open for the contact picker. Folio cannot see the helper leave the picker for another
 * app (Folio is already stopped, so no second stop comes), so the pick has a limit instead of waiting forever.
 */
internal const val SIMPLE_PICK_GRACE_MS = 3 * 60_000L

/**
 * Folio stopping locks Helper Settings, unless it is only being recreated for a fold, a turn, a font size or dark mode,
 * or Helper Settings itself just opened the system contact picker: that stops Folio too, and locking then would drop the
 * helper back to Home before the picked person comes back.
 */
internal fun relocksOnStop(changingConfigurations: Boolean, helperPickStop: Boolean = false) = !changingConfigurations && !helperPickStop

/**
 * Helper Settings has the system contact picker open. [waiting] holds from launching it until its answer comes back or
 * Helper Settings closes, so the 5-minute idle lock does not fire while someone is still looking for a contact.
 * [consumeStop] is true once, for the one stop that launching the picker causes, then false again, so a later real
 * exit from Folio still locks.
 */
internal object SimpleHelperPick {
    // Snapshot state so Simple Home can start and stop its time limit and screen-off watch as the pick starts and ends.
    private val waitingState = androidx.compose.runtime.mutableStateOf(false)
    val waiting: Boolean get() = waitingState.value
    @Volatile private var stopExpected = false
    fun launched() { waitingState.value = true; stopExpected = true }
    fun consumeStop(): Boolean = stopExpected.also { stopExpected = false }
    fun finished() { waitingState.value = false; stopExpected = false }
}

/**
 * Only a new press of Home locks it. A recreated Folio counts its Home presses from zero again, so a count lower than
 * the one remembered is a new window, not a press.
 */
internal fun relocksOnHomeRequest(request: Int, seen: Int) = request > seen

/**
 * Simple's own full-screen window. On the Fold8 a full-screen surface drawn in Home's own window is cut short at the top
 * and bottom, which no insets setting fixes, so Simple sits in a window of its own, as Folio's other full-screen
 * surfaces do. No dim and no blur behind it: Simple is opaque. Android's status bar stays, so signal, Wi-Fi and battery
 * are always in sight (a call that fails has a visible reason), with Simple's content padded below it.
 */
@Composable
internal fun SimpleWindow(content: @Composable () -> Unit) {
    Dialog(onDismissRequest = {}, properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false,
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val view = LocalView.current
        val dark = LocalDuoPalette.current == DarkDuoPalette
        // Opaque, but still no dim of Android's own for its first frames, as every Folio window (NoSystemDim).
        NoSystemDim()
        LaunchedEffect(view, dark) {
            // After Simple's first frame: its opaque surface covers Folio before the status bar comes back and moves
            // anything under it.
            androidx.compose.runtime.withFrameNanos { }
            (view.parent as? DialogWindowProvider)?.window?.let { w ->
                w.setWindowAnimations(0)
                androidx.core.view.WindowCompat.getInsetsController(w, w.decorView).apply {
                    show(androidx.core.view.WindowInsetsCompat.Type.statusBars())
                    isAppearanceLightStatusBars = !dark
                }
            }
        }
        content()
    }
}

// ---------- look ----------

/** Simple's colors: solid surfaces only, light or dark with Folio's appearance. */
@Immutable
internal data class SimpleColors(
    val background: Color, val tile: Color, val raised: Color, val line: Color,
    val text: Color, val secondary: Color, val accent: Color, val onAccent: Color, val danger: Color,
)

@Composable
internal fun simpleColors(): SimpleColors {
    val accent = LocalAccent.current.fill
    return if (LocalDuoPalette.current == DarkDuoPalette)
        SimpleColors(Color.Black, FolioColors.SecondaryBackground, FolioColors.SheetSurface, FolioColors.Gray,
            Color.White, Color.White.copy(alpha = .62f), accent, Color.White, FolioColors.Red)
    else SimpleColors(FolioColors.LightBackground, Color.White, Color.White, FolioColors.Gray,
        Color.Black, Color.Black.copy(alpha = .62f), accent, Color.White, FolioColors.RedLight)
}

internal val LocalSimpleColors = staticCompositionLocalOf<SimpleColors?> { null }

/** Simple's Text Size, on top of Android's font size. It changes Folio only. */
private val LocalSimpleScale = staticCompositionLocalOf { 1f }

/** How fast a size grows with bigger text: labels and body grow most, the clock and titles least, so 200% still fits. */
internal object SimpleGrowth {
    const val LABEL = .75f
    const val TITLE = .25f
    const val SMALL = 1f
}

/**
 * A text size of [base] at 100%, grown like Android 14's nonlinear font scaling: big text grows less than small text.
 * Worked out from Android's font size and Simple's Text Size together and given in exact dp, so Android's own
 * nonlinear curve doesn't apply a second time.
 */
@Composable
internal fun simpleText(base: Float, growth: Float = SimpleGrowth.LABEL): TextUnit {
    val factor = simpleGrowth(growth)
    return with(LocalDensity.current) { (base * factor).dp.toSp() }
}

/** How much bigger than at 100% something that grows at [growth] is now, for sizing a control around its words. */
@Composable
internal fun simpleGrowth(growth: Float): Float = 1f + (LocalDensity.current.fontScale * LocalSimpleScale.current - 1f) * growth

/** A short fade as a screen appears, and nothing else moves. It snaps in place if frames stop, so nothing stays invisible. */
@Composable
private fun rememberSimpleFade(): State<Float> {
    val fade = remember { Animatable(0f) }
    LaunchedEffect(Unit) { fade.animateTo(1f, tween(FolioMotion.FADE_MS)) }
    DisposableEffect(Unit) {
        val scope = kotlinx.coroutines.CoroutineScope(Dispatchers.Main.immediate)
        scope.launch { kotlinx.coroutines.delay(SIMPLE_FADE_TIMEOUT_MS); if (fade.value != 1f) fade.snapTo(1f) }
        onDispose { scope.cancel() }
    }
    return fade.asState()
}

private const val SIMPLE_FADE_TIMEOUT_MS = 600L

/** Every Simple surface: Simple's colors and text size, opaque and filling its window. */
@Composable
internal fun SimpleSurface(textSize: SimpleTextSize, content: @Composable () -> Unit) {
    val colors = simpleColors()
    // Simple's text sizes are bigger than the default style's fixed 24 sp line height, so a label or date that wraps
    // drew its lines on top of each other. Each line takes its own font's height instead.
    val style = androidx.compose.material3.LocalTextStyle.current.copy(lineHeight = androidx.compose.ui.unit.TextUnit.Unspecified)
    CompositionLocalProvider(LocalSimpleColors provides colors, LocalSimpleScale provides textSize.scale,
        androidx.compose.material3.LocalTextStyle provides style, content = content)
}

internal val simpleTheme: SimpleColors @Composable get() = LocalSimpleColors.current ?: simpleColors()

// ---------- Simple Home ----------

@Composable
private fun SimpleHome(state: LauncherState, setup: SimpleSetup, model: LauncherModel, homeRequests: Int, onLaunch: (AppEntry) -> Unit) {
    val context = LocalContext.current
    var screen by rememberSaveable { mutableStateOf(SimpleScreen.HOME) }
    var hint by remember { mutableStateOf(false) }
    var holding by remember { mutableStateOf(false) }
    // Armed by setup's Simple branch: one line, once, saying where Helper Settings is. Placed over Home by where the
    // button is, so nothing on Home moves for it.
    var firstOpen by remember { mutableStateOf(SimpleFirstOpen.pending(context)) }
    var helperButton by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    // How many items Home had room for, so More Apps lists the rest. Written while Home lays out, read only by More Apps.
    val shownOnHome = remember { mutableIntStateOf(SIMPLE_MAX_APPS + SIMPLE_MAX_FAVORITES) }
    // Helper Settings locks again when Folio leaves the screen, the Home button is pressed, or after 5 idle minutes,
    // but not for a fold, a turn, a font size or dark mode: those recreate Folio and must not throw a helper out mid-edit.
    val activity = androidx.activity.compose.LocalActivity.current
    var homeSeen by rememberSaveable { mutableIntStateOf(homeRequests) }
    LaunchedEffect(homeRequests) {
        if (relocksOnHomeRequest(homeRequests, homeSeen)) { screen = SimpleScreen.HOME; hint = false }
        homeSeen = homeRequests
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        if (relocksOnStop(activity?.isChangingConfigurations == true, SimpleHelperPick.consumeStop())) { screen = SimpleScreen.HOME; hint = false; holding = false }
    }
    var touched by remember { mutableLongStateOf(0L) }
    LaunchedEffect(screen, touched) {
        if (screen.unlocked) {
            // Not while the contact picker is open: wait out another full period instead.
            do { kotlinx.coroutines.delay(SIMPLE_IDLE_RELOCK_MS) } while (SimpleHelperPick.waiting)
            screen = SimpleScreen.HOME
        }
    }
    // The contact picker may not hold Helper Settings open for ever: Folio sees no second stop when the helper leaves the
    // picker for another app, so the pick expires, and turning the screen off ends it at once.
    val picking = SimpleHelperPick.waiting
    LaunchedEffect(picking) {
        if (picking) {
            kotlinx.coroutines.delay(SIMPLE_PICK_GRACE_MS)
            SimpleHelperPick.finished(); screen = SimpleScreen.HOME; hint = false; holding = false
        }
    }
    DisposableEffect(picking) {
        val off = object : android.content.BroadcastReceiver() {
            override fun onReceive(c: android.content.Context?, i: Intent?) {
                SimpleHelperPick.finished(); screen = SimpleScreen.HOME; hint = false; holding = false
            }
        }
        if (picking) runCatching { context.registerReceiver(off, android.content.IntentFilter(Intent.ACTION_SCREEN_OFF)) }
        onDispose { if (picking) runCatching { context.unregisterReceiver(off) } }
    }
    // Back, like Home, just returns to Simple Home. On Home it does nothing, as on any Home.
    BackHandler { hint = false; screen = SimpleScreen.HOME }
    val byId = remember(state.apps) { state.apps.associateBy { it.id } }
    // The people to call come first, then the apps. Both are Home items, so one fit decides what is shown and what is More.
    val items: List<SimpleItem> = setup.people.map { SimpleItem.Person(it) } + setup.apps.mapNotNull { byId[it] }.map { SimpleItem.App(it) }
    val onCall: (SimpleFavorite) -> Unit = { person ->
        hint = false
        // ACTION_DIAL only opens the dialer with the number filled in; the person presses call themselves.
        if (runCatching { context.startActivity(dialIntent(person.phone).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isFailure)
            IslandEvents.notice(context, context.getString(R.string.app_is_unavailable, person.name.ifBlank { person.phone }))
    }
    val callId by produceState<String?>(null, state.apps) {
        value = withContext(Dispatchers.IO) { runCatching { simpleRoleApps(context, state.apps).call }.getOrNull() }
    }
    val callLabel = stringResource(R.string.simple_call)
    val label: (AppEntry) -> String = { if (it.id == callId) callLabel else it.label }
    val openHelper = { unlockHelper(context, onOpen = { screen = SimpleScreen.SETTINGS }, onNoLock = { holding = true }) }
    SimpleSurface(setup.textSize) {
        val colors = simpleTheme
        Box(Modifier.fillMaxSize().background(colors.background).pointerInput(screen.unlocked) {
            // Any touch on a helper page restarts the idle clock. It only watches; the touch goes on to what was touched.
            if (screen.unlocked) awaitPointerEventScope {
                while (true) { awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial); touched = System.currentTimeMillis() }
            }
        }) {
            key(screen) {
                val fade by rememberSimpleFade()
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = fade }) {
                    when (screen) {
                        SimpleScreen.HOME -> SimpleHomeScreen(items, setup.style, label, shownOnHome, onFootPlaced = { helperButton = it },
                            onLaunch = { hint = false; onLaunch(it) }, onCall = onCall, onHold = { hint = true },
                            onMore = { hint = false; screen = SimpleScreen.MORE }, onHelper = { hint = false; openHelper() })
                        SimpleScreen.MORE -> SimpleMoreApps(items.drop(shownOnHome.intValue), label, onLaunch = { hint = false; onLaunch(it) },
                            onCall = onCall, onHold = { hint = true }, onBack = { hint = false; screen = SimpleScreen.HOME })
                        else -> SimpleHelperPages(screen, state, setup, model, label, go = { screen = it })
                    }
                }
            }
            if (hint && (screen == SimpleScreen.HOME || screen == SimpleScreen.MORE)) SimpleHint(Modifier.align(Alignment.BottomCenter)) { hint = false }
            else if (firstOpen && screen == SimpleScreen.HOME) helperButton?.let { button ->
                SimpleFirstOpenLine(button) { firstOpen = false; SimpleFirstOpen.done(context) }
            }
        }
        if (holding) SimpleHoldDialog(onCancel = { holding = false }, onOpen = { holding = false; screen = SimpleScreen.SETTINGS })
    }
}

/**
 * Home: a big clock, the date and battery, the helper's apps and a quiet way into Helper Settings. It never scrolls:
 * full size when everything fits; else a one-line header and 76 dp list rows; else as many apps as fit and More Apps
 * for the rest. Only when even one app and More Apps don't fit (very big text in a split-screen window) does it scroll
 * rather than drop the clock or shrink a target. Unfolded or on its side, the clock and Helper Settings sit on the left
 * and the apps on the right, either side of the fold.
 */
@Composable
private fun SimpleHomeScreen(entries: List<SimpleItem>, style: SimpleStyle, label: (AppEntry) -> String, shownOnHome: androidx.compose.runtime.MutableIntState,
    onFootPlaced: (androidx.compose.ui.geometry.Rect) -> Unit, onLaunch: (AppEntry) -> Unit, onCall: (SimpleFavorite) -> Unit,
    onHold: () -> Unit, onMore: () -> Unit, onHelper: () -> Unit) {
    val hinge = LocalHinge.current
    val density = LocalDensity.current
    val context = LocalContext.current
    // A swipe down opens Android's own notification shade, as on any phone, through Folio's gestures service when it
    // is on (Android's status bar still comes down from the top edge when it isn't). A swipe up does nothing.
    val pull = with(density) { 64.dp.toPx() }
    BoxWithConstraints(Modifier.fillMaxSize().pointerInput(Unit) {
        var travel = 0f
        detectVerticalDragGestures(onDragStart = { travel = 0f }) { _, dy ->
            travel += dy
            if (travel > pull) { travel = Float.NEGATIVE_INFINITY; SystemShadeAccessibilityService.open(context, ShadePanel.NOTIFICATIONS) }
        }
    }.simpleInsets().padding(start = FolioSpace.LARGE.dp, end = FolioSpace.LARGE.dp,
        top = FolioSpace.MEDIUM.dp, bottom = FolioSpace.LARGE.dp)) {
        val wide = maxWidth >= 700.dp || maxWidth > maxHeight
        val hingeGap = hinge?.takeIf { it.vertical }?.let { with(density) { (it.endPx - it.startPx).toDp() } } ?: FolioSpace.XXL.dp
        val columnGap = hingeGap + FolioSpace.HUGE.dp
        val fitHeight = constraints.maxHeight
        val scroll = rememberScrollState()
        SubcomposeLayout(Modifier.fillMaxWidth().verticalScroll(scroll, enabled = scroll.maxValue > 0)) { c ->
            val width = c.maxWidth
            val gapPx = columnGap.roundToPx()
            val columnWidth = if (wide) ((width - gapPx) / 2).coerceAtLeast(0) else width
            // A slot can be subcomposed once per pass, and the compact header and foot are the same for every number of
            // apps tried, so each is measured once and reused.
            val heads = HashMap<Boolean, androidx.compose.ui.layout.Placeable>()
            val feet = HashMap<Boolean, androidx.compose.ui.layout.Placeable>()
            fun measureAll(style: SimpleStyle, compact: Boolean, shown: Int): List<androidx.compose.ui.layout.Placeable> {
                val items: List<SimpleItem?> = entries.take(shown) + if (shown < entries.size) listOf(null) else emptyList()
                val loose = Constraints(maxWidth = columnWidth)
                val head = heads.getOrPut(compact) { subcompose("head-$compact") { SimpleHeader(compact) }.single().measure(loose) }
                val block = subcompose("apps-$style-$compact-$shown") {
                    SimpleAppsBlock(items, style, compact, label, onLaunch, onCall, onHold, onMore)
                }.map { it.measure(Constraints(minWidth = columnWidth, maxWidth = columnWidth)) }
                val foot = feet.getOrPut(compact) {
                    subcompose("foot-$compact") { SimpleFoot(compact, onHelper, onFootPlaced) }.single().measure(Constraints(minWidth = columnWidth, maxWidth = columnWidth))
                }
                return listOf(head, block.single(), foot)
            }
            fun gap(compact: Boolean) = (if (compact) FolioSpace.MEDIUM else FolioSpace.XL).dp.roundToPx()
            fun height(parts: List<androidx.compose.ui.layout.Placeable>, compact: Boolean): Int {
                val (head, block, foot) = parts
                return if (wide) maxOf(head.height + gap(compact) + foot.height, block.height)
                else head.height + gap(compact) + block.height + gap(compact) + foot.height
            }
            val n = entries.size
            val tries = buildList {
                add(false to n); add(true to n)
                // One row becomes More Apps, so each step down shows one app fewer and More Apps in its place.
                for (shown in (n - 2) downTo 1) add(true to shown)
            }
            fun fit(style: SimpleStyle): Pair<Pair<Boolean, Int>, List<androidx.compose.ui.layout.Placeable>> {
                var chosen = tries.first()
                var parts = measureAll(style, chosen.first, chosen.second)
                for (attempt in tries.drop(1)) {
                    if (height(parts, chosen.first) <= fitHeight) break
                    chosen = attempt
                    parts = measureAll(style, attempt.first, attempt.second)
                }
                return chosen to parts
            }
            // Design note, Big Grid at very big text (Hick, no hidden content): a two-column tile is about twice as tall
            // as a list row, so at 200% text with Largest only one row of tiles fits, Call and More Apps, and a third of
            // the screen stays empty. Where fewer than four tiles would show, this Home is drawn as the List at that
            // size, which holds more apps in the same height. The saved style stays Big Grid, so it comes back as soon
            // as the text is smaller again.
            var (chosen, parts) = fit(style)
            if (simpleGridFallsBack(style, shown = chosen.second, total = n)) fit(SimpleStyle.LIST).let { chosen = it.first; parts = it.second }
            shownOnHome.intValue = chosen.second
            val compact = chosen.first
            val (head, block, foot) = parts
            val total = maxOf(height(parts, compact), fitHeight)
            layout(width, total) {
                head.placeRelative(0, 0)
                if (wide) {
                    block.placeRelative(columnWidth + gapPx, 0)
                    foot.placeRelative(0, (total - foot.height).coerceAtLeast(head.height + gap(compact)))
                } else {
                    block.placeRelative(0, head.height + gap(compact))
                    foot.placeRelative(0, head.height + gap(compact) + block.height + gap(compact))
                }
            }
        }
    }
}

/** Big Grid shows as the List when it would hold fewer than four tiles (counting More Apps) and some apps don't fit. */
internal fun simpleGridFallsBack(style: SimpleStyle, shown: Int, total: Int) =
    style == SimpleStyle.GRID && shown < total && shown + 1 < 4

/** Room for Android's status bar and the camera at the top, and the navigation bar at the bottom. */
@Composable
private fun Modifier.simpleInsets(): Modifier = windowInsetsPadding(WindowInsets.folioSafeTop.only(WindowInsetsSides.Top)
    .union(WindowInsets.navigationBars).union(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)))

/** The time, the date and the battery: the three things people check most. One line when Home is short of room. */
@Composable
private fun SimpleHeader(compact: Boolean) {
    val colors = simpleTheme
    val context = LocalContext.current
    val tick by rememberMinuteTick()
    val now = displayNow(tick)
    val status = LocalDeviceStatus.current
    val is24 = android.text.format.DateFormat.is24HourFormat(context)
    val timePattern = remember(is24) { android.text.format.DateFormat.getBestDateTimePattern(java.util.Locale.getDefault(), if (is24) "Hm" else "hma") }
    val time = now.format(DateTimeFormatter.ofPattern(timePattern))
    val date = now.format(DateTimeFormatter.ofPattern(stringResource(R.string.eeee_mmmm_d)))
    val small = simpleText(if (compact) 20f else 22f)
    val battery: @Composable () -> Unit = {
        status.battery?.let { level ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(batteryIcon(level, status.charging), if (status.charging) stringResource(R.string.simple_charging) else null,
                    tint = colors.text, modifier = Modifier.size(if (compact) 26.dp else 30.dp))
                Spacer(Modifier.size(FolioSpace.SNUG.dp))
                Text(stringResource(R.string.simple_battery_percent, level), color = colors.text, fontSize = small)
            }
        }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = FolioSpace.TINY.dp).semantics(mergeDescendants = true) { heading() }) {
        if (compact) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(time, color = colors.text, fontSize = simpleText(34f, SimpleGrowth.TITLE), fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                battery()
            }
            Text(date, color = colors.secondary, fontSize = small)
        } else {
            Text(time, color = colors.text, fontSize = simpleText(64f, SimpleGrowth.TITLE), fontWeight = FontWeight.SemiBold)
            Row(Modifier.fillMaxWidth().padding(top = FolioSpace.TINY.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(date, Modifier.weight(1f), color = colors.secondary, fontSize = small)
                Spacer(Modifier.size(FolioSpace.MEDIUM.dp))
                battery()
            }
        }
    }
}

private fun batteryIcon(level: Int, charging: Boolean): ImageVector = when {
    charging -> Icons.Rounded.BatteryChargingFull
    level >= 90 -> Icons.Rounded.BatteryFull
    level >= 60 -> Icons.Rounded.Battery6Bar
    level >= 35 -> Icons.Rounded.Battery4Bar
    level >= 15 -> Icons.Rounded.Battery2Bar
    else -> Icons.Rounded.BatteryAlert
}

/** Helper Settings, as a quiet outlined button under the apps, and the preview label. */
@Composable
private fun SimpleFoot(compact: Boolean, onHelper: () -> Unit, onPlaced: (androidx.compose.ui.geometry.Rect) -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(if (compact) FolioSpace.SNUG.dp else FolioSpace.SMALL.dp)) {
        SimpleButton(stringResource(R.string.simple_helper_settings), SimpleButtonKind.QUIET, Icons.Rounded.Lock, onClick = onHelper,
            modifier = Modifier.onGloballyPositioned { onPlaced(it.boundsInRoot()) }, textSize = if (compact) 20f else 22f)
        SimplePreviewLabel()
    }
}

/**
 * "Helper Settings is at the bottom", with OK, just above the button and as wide as it. It lies over Home rather than
 * in it, so no app moves, and is read out once.
 */
@Composable
private fun SimpleFirstOpenLine(button: androidx.compose.ui.geometry.Rect, onOk: () -> Unit) {
    val colors = simpleTheme
    val shape = RoundedCornerShape(FolioRadius.GROUPED_CARD.dp)
    val gap = with(LocalDensity.current) { FolioSpace.COMPACT.dp.roundToPx() }
    val okWidth = (96 * simpleGrowth(SimpleGrowth.LABEL)).dp
    Row(Modifier.layout { measurable, constraints ->
            val width = button.width.toInt().coerceIn(0, constraints.maxWidth)
            val line = measurable.measure(Constraints(minWidth = width, maxWidth = width))
            layout(constraints.maxWidth, constraints.maxHeight) { line.place(button.left.toInt(), (button.top.toInt() - line.height - gap).coerceAtLeast(0)) }
        }.clip(shape).background(colors.raised).border(2.dp, colors.line, shape)
        .padding(start = FolioSpace.LARGE.dp, end = FolioSpace.SNUG.dp, top = FolioSpace.SNUG.dp, bottom = FolioSpace.SNUG.dp)
        .semantics { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.simple_first_open), Modifier.weight(1f), color = colors.text, fontSize = simpleText(20f), fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.size(FolioSpace.MEDIUM.dp))
        SimpleButton(stringResource(R.string.ok), SimpleButtonKind.PRIMARY, modifier = Modifier.width(okWidth), onClick = onOk)
    }
}

/**
 * Text that breaks only between words. When the longest word doesn't fit the width, the text gets a step smaller,
 * down to [SIMPLE_MIN_TEXT_SP], rather than a word being split ("Mess-ages"). With [oneLineFirst] (buttons) it gets
 * smaller, down to the same floor, before it wraps at all.
 */
@Composable
internal fun SimpleFitText(text: String, size: TextUnit, modifier: Modifier = Modifier, color: Color, weight: FontWeight,
    align: TextAlign? = null, oneLineFirst: Boolean = false) {
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val style = androidx.compose.material3.LocalTextStyle.current.copy(fontWeight = weight)
    BoxWithConstraints(modifier) {
        val width = constraints.maxWidth
        val fitted = remember(text, size, width, weight, oneLineFirst) {
            if (width == Constraints.Infinity) size.value
            else simpleFitSize(text, size.value, width, oneLineFirst) { piece, sp ->
                measurer.measure(piece, style.copy(fontSize = sp.sp), maxLines = 1, softWrap = false).size.width
            }
        }
        Text(text, color = color, fontSize = fitted.sp, fontWeight = weight, textAlign = align)
    }
}

/** The smallest size Simple shrinks text to rather than split a word: Simple's labels stay at least this big. */
internal const val SIMPLE_MIN_TEXT_SP = 20f
private const val SIMPLE_TEXT_STEP_SP = 2f

/**
 * The size for [text] at [size] sp in [width] px, by [widthOf] (a piece's one-line width at a size): unchanged when
 * every word fits; else a step at a time down to [SIMPLE_MIN_TEXT_SP] (or [size], if that is smaller) until the longest
 * word fits. With [oneLineFirst], the whole text on one line at any of those sizes comes first. Chinese and
 * Japanese text has no spaces and breaks between characters, so each of those characters counts as a word.
 */
internal fun simpleFitSize(text: String, size: Float, width: Int, oneLineFirst: Boolean, widthOf: (String, Float) -> Int): Float {
    val floor = minOf(size, SIMPLE_MIN_TEXT_SP)
    val sizes = generateSequence(size) { (it - SIMPLE_TEXT_STEP_SP).takeIf { next -> next >= floor } }.toList().ifEmpty { listOf(size) }
    if (oneLineFirst) sizes.firstOrNull { widthOf(text, it) <= width }?.let { return it }
    val cjk = Regex("[\u3040-\u30FF\u3400-\u9FFF\uF900-\uFAFF]")
    val words = text.split(Regex("\\s+")).filter { it.isNotEmpty() }.flatMap { word -> if (cjk.containsMatchIn(word)) word.map(Char::toString) else listOf(word) }
    return sizes.firstOrNull { sp -> words.all { widthOf(it, sp) <= width } } ?: sizes.last()
}

/** Every Simple screen says it is a preview, until Simple ships in 0.7.2. */
@Composable
internal fun SimplePreviewLabel(modifier: Modifier = Modifier) {
    Text(stringResource(R.string.simple_preview_label), modifier.fillMaxWidth(), color = simpleTheme.secondary,
        fontSize = simpleText(13f, SimpleGrowth.SMALL), textAlign = TextAlign.Center)
}

/** One thing on Simple Home: a person to call or an app. People come first. */
internal sealed interface SimpleItem {
    data class Person(val person: SimpleFavorite) : SimpleItem
    data class App(val app: AppEntry) : SimpleItem
}

/** One item as a row or tile; the same for Home and for More Apps. */
@Composable
private fun SimpleItemView(item: SimpleItem, label: (AppEntry) -> String, tile: Boolean, compact: Boolean,
    onLaunch: (AppEntry) -> Unit, onCall: (SimpleFavorite) -> Unit, onHold: () -> Unit, modifier: Modifier) {
    when (item) {
        is SimpleItem.App -> SimpleAppItem(item.app, label(item.app), tile, compact, { onLaunch(item.app) }, onHold, modifier)
        is SimpleItem.Person -> SimplePersonItem(item.person, tile, compact, { onCall(item.person) }, onHold, modifier)
    }
}

/** The people and apps, as one list or two-column tiles, with More Apps in place of those Home has no room for (null). */
@Composable
private fun SimpleAppsBlock(items: List<SimpleItem?>, style: SimpleStyle, compact: Boolean, label: (AppEntry) -> String,
    onLaunch: (AppEntry) -> Unit, onCall: (SimpleFavorite) -> Unit, onHold: () -> Unit, onMore: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // Two tiles under 88 dp each won't do: a column too narrow for them gets one per row.
        val tiles = style == SimpleStyle.GRID && maxWidth >= 188.dp
        val gap = FolioSpace.MEDIUM.dp
        val item: @Composable (SimpleItem?, Modifier) -> Unit = { entry, modifier ->
            if (entry != null) SimpleItemView(entry, label, tiles, compact, onLaunch, onCall, onHold, modifier)
            else SimpleMoreItem(tiles, compact, onMore, onHold, modifier)
        }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(gap)) {
            if (!tiles) items.forEach { item(it, Modifier.fillMaxWidth()) }
            else items.chunked(2).forEach { pair -> SimpleTileRow(gap, pair.size) { index, modifier -> item(pair[index], modifier) } }
        }
    }
}

/**
 * Two tiles side by side, always the same height: the taller one's. Tiles hold app icons, and a live Clock or Calendar
 * icon can't be asked for its intrinsic size, so each tile is first measured in a copy that is never drawn and has no
 * semantics, then the real ones are laid out at the common height. A lone tile takes the left half.
 */
@Composable
private fun SimpleTileRow(gap: Dp, count: Int, tile: @Composable (Int, Modifier) -> Unit) {
    SubcomposeLayout(Modifier.fillMaxWidth()) { c ->
        val gapPx = gap.roundToPx()
        val width = ((c.maxWidth - gapPx) / 2).coerceAtLeast(0)
        val height = (0 until count).maxOfOrNull { index ->
            subcompose("size-$index") { tile(index, Modifier.clearAndSetSemantics {}) }.single()
                .measure(Constraints(minWidth = width, maxWidth = width)).height
        } ?: 0
        val tiles = (0 until count).map { index ->
            subcompose("tile-$index") { tile(index, Modifier) }.single().measure(Constraints.fixed(width, height))
        }
        layout(c.maxWidth, height) { tiles.forEachIndexed { index, placeable -> placeable.placeRelative(index * (width + gapPx), 0) } }
    }
}

/** One app on Home. The whole row or tile is the target. A long press moves nothing: it shows the calm Home-is-locked note. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SimpleAppItem(app: AppEntry, label: String, tile: Boolean, compact: Boolean, onClick: () -> Unit, onHold: () -> Unit, modifier: Modifier) {
    SimpleItemFrame(label, tile, compact, onClick, onHold, modifier) { size ->
        // No badge: nothing on Simple Home moves or changes on its own.
        AppIcon(app, null, Modifier.size(size), shape = RoundedCornerShape(FolioRadius.CARD.dp), badge = false)
    }
}

/**
 * A person to call: their initial in a circle and their name in large type. The whole row or tile is the target and
 * TalkBack reads "Call <name>" once (the initial is drawn for the eye only). Tapping opens the dialer with their number.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SimplePersonItem(person: SimpleFavorite, tile: Boolean, compact: Boolean, onClick: () -> Unit, onHold: () -> Unit, modifier: Modifier) {
    val name = person.name.ifBlank { person.phone }
    SimpleItemFrame(name, tile, compact, onClick, onHold, modifier, clickLabel = stringResource(R.string.simple_call_person, name)) { size ->
        Box(Modifier.size(size).clip(CircleShape).background(simpleTheme.accent).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
            Text(name.substring(0, name.offsetByCodePoints(0, 1)).uppercase(), color = simpleTheme.onAccent,
                fontSize = simpleText(24f, SimpleGrowth.TITLE), fontWeight = FontWeight.SemiBold)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SimpleMoreItem(tile: Boolean, compact: Boolean, onClick: () -> Unit, onHold: () -> Unit, modifier: Modifier) {
    SimpleItemFrame(stringResource(R.string.simple_more_apps), tile, compact, onClick, onHold, modifier) { size ->
        SimpleGlyph(Icons.Rounded.MoreHoriz, FolioColors.Gray, size)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SimpleItemFrame(label: String, tile: Boolean, compact: Boolean, onClick: () -> Unit, onHold: () -> Unit, modifier: Modifier,
    clickLabel: String = stringResource(R.string.open_named, label), icon: @Composable (Dp) -> Unit) {
    val colors = simpleTheme
    val shape = RoundedCornerShape(FolioRadius.GROUPED_CARD.dp)
    val clickable = modifier.clip(shape).background(colors.tile)
        .combinedClickable(onClickLabel = clickLabel, onLongClick = onHold, onClick = onClick)
        .semantics(mergeDescendants = true) {}
    if (tile) Column(clickable.heightIn(min = if (compact) 120.dp else 140.dp).padding(horizontal = FolioSpace.COMPACT.dp, vertical = FolioSpace.COMFY.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(FolioSpace.COMPACT.dp, Alignment.CenterVertically)) {
        icon(64.dp)
        SimpleFitText(label, simpleText(22f), color = colors.text, weight = FontWeight.SemiBold, align = TextAlign.Center)
    } else Row(clickable.heightIn(min = if (compact) 76.dp else 88.dp)
        .padding(horizontal = if (compact) FolioSpace.COMFY.dp else FolioSpace.LARGE.dp, vertical = if (compact) FolioSpace.SMALL.dp else FolioSpace.MEDIUM.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FolioSpace.LARGE.dp)) {
        icon(if (compact) 52.dp else 56.dp)
        SimpleFitText(label, simpleText(24f), Modifier.weight(1f), color = colors.text, weight = FontWeight.SemiBold)
    }
}

/** A plain symbol on a colored square, the size of an app icon, for Simple's own rows. */
@Composable
internal fun SimpleGlyph(icon: ImageVector, background: Color, size: Dp) {
    Box(Modifier.size(size).clip(RoundedCornerShape(FolioRadius.CARD.dp)).background(background), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(size * .58f))
    }
}

/** What Home had no room for, as a list, with the way back first. */
@Composable
private fun SimpleMoreApps(items: List<SimpleItem>, label: (AppEntry) -> String, onLaunch: (AppEntry) -> Unit, onCall: (SimpleFavorite) -> Unit,
    onHold: () -> Unit, onBack: () -> Unit) {
    SimplePage(primary = { SimpleButton(stringResource(R.string.simple_back_to_home), SimpleButtonKind.PRIMARY, onClick = onBack) },
        title = stringResource(R.string.simple_more_apps)) {
        items.forEach { SimpleItemView(it, label, tile = false, compact = false, onLaunch = onLaunch, onCall = onCall, onHold = onHold, modifier = Modifier.fillMaxWidth()) }
    }
}

/** What a long press on Home says: nothing moved, and where a helper changes it. Opaque, at the bottom, and read out once. */
@Composable
private fun SimpleHint(modifier: Modifier, onOk: () -> Unit) {
    val colors = simpleTheme
    val fade by rememberSimpleFade()
    Column(modifier.simpleInsets().padding(FolioSpace.MEDIUM.dp).widthIn(max = 440.dp).fillMaxWidth()
        .graphicsLayer { alpha = fade }
        .clip(RoundedCornerShape(FolioRadius.PANEL.dp)).background(colors.raised)
        .border(2.dp, colors.line, RoundedCornerShape(FolioRadius.PANEL.dp)).padding(FolioSpace.LARGE.dp)
        .semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(FolioSpace.COMPACT.dp)) {
        Text(stringResource(R.string.simple_home_stays_put), color = colors.text, fontSize = simpleText(22f), fontWeight = FontWeight.SemiBold)
        Text(stringResource(R.string.simple_home_stays_put_detail), color = colors.text, fontSize = simpleText(19f))
        SimpleButton(stringResource(R.string.ok), SimpleButtonKind.PRIMARY, onClick = onOk)
    }
}

// ---------- shared pieces for Simple pages ----------

internal enum class SimpleButtonKind { PRIMARY, PLAIN, QUIET, DANGER }

/** A Simple button: 72 dp tall at least, with its words always showing. One primary button per screen. */
@Composable
internal fun SimpleButton(text: String, kind: SimpleButtonKind, icon: ImageVector? = null, modifier: Modifier = Modifier,
    textSize: Float = 22f, onClick: () -> Unit) {
    val colors = simpleTheme
    val shape = RoundedCornerShape(FolioRadius.GROUPED_CARD.dp)
    val background = when (kind) { SimpleButtonKind.PRIMARY -> colors.accent; SimpleButtonKind.QUIET -> Color.Transparent; else -> colors.tile }
    val ink = when (kind) { SimpleButtonKind.PRIMARY -> colors.onAccent; SimpleButtonKind.DANGER -> colors.danger; else -> colors.text }
    Row(modifier.fillMaxWidth().heightIn(min = 72.dp).clip(shape).background(background)
        .then(if (kind == SimpleButtonKind.QUIET) Modifier.border(2.dp, colors.line, shape) else Modifier)
        .simpleClickable(Role.Button, onClick)
        .padding(horizontal = FolioSpace.LARGE.dp, vertical = FolioSpace.COMPACT.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        icon?.let { Icon(it, null, tint = ink, modifier = Modifier.size(28.dp)); Spacer(Modifier.size(FolioSpace.SMALL.dp)) }
        // On one line: a step smaller at a time rather than wrap.
        SimpleFitText(text, simpleText(textSize), color = ink, weight = if (kind == SimpleButtonKind.QUIET) FontWeight.Medium else FontWeight.SemiBold,
            align = TextAlign.Center, oneLineFirst = true)
    }
}

internal fun Modifier.simpleClickable(role: Role, onClick: () -> Unit): Modifier = clickable(role = role, onClick = onClick)

/** A Simple page: its main button first, then the title, then what's on it, scrolling when it doesn't fit. */
@Composable
internal fun SimplePage(primary: @Composable () -> Unit, title: String, content: @Composable () -> Unit) {
    val colors = simpleTheme
    Box(Modifier.fillMaxSize().simpleInsets(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 620.dp).fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(start = FolioSpace.LARGE.dp, end = FolioSpace.LARGE.dp, top = FolioSpace.MEDIUM.dp, bottom = FolioSpace.LARGE.dp),
            verticalArrangement = Arrangement.spacedBy(FolioSpace.MEDIUM.dp)) {
            primary()
            Text(title, Modifier.padding(start = FolioSpace.TINY.dp, end = FolioSpace.TINY.dp, top = FolioSpace.SMALL.dp).semantics { heading() },
                color = colors.text, fontSize = simpleText(34f, SimpleGrowth.TITLE), fontWeight = FontWeight.Bold)
            content()
            SimplePreviewLabel()
        }
    }
}
