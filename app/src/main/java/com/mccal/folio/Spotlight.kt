@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.mccal.folio

import androidx.compose.ui.res.stringResource
import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.layout.layout
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch

/** Spotlight sections that can be turned off in settings. */
internal enum class SpotlightSection(@androidx.annotation.StringRes val title: Int) { SUGGESTIONS(R.string.suggestions), CONTACTS(R.string.contacts), SETTINGS(R.string.phone_settings), CALCULATOR(R.string.calculator), WEB(R.string.search_the_web_ask_ai) }

/** How many of Folio's own settings Spotlight lists; the rest are counted, not listed. */
private const val FOLIO_SETTING_ROWS = 3

/** Below this much room above the keyboard Spotlight uses its compact chrome so the first result shows whole. */
private val SPOTLIGHT_TIGHT_ABOVE_KEYBOARD = 320.dp

/** Below this the field plus one compact result row no longer fits, so the top hit moves into the field. */
private val SPOTLIGHT_INLINE_HIT_ABOVE_KEYBOARD = 170.dp

/**
 * Below this the field plus one row of suggestion icons no longer fits above the keyboard (the 48 dp field, the gaps around it
 * and a 48 dp row), so the empty Spotlight shows the field alone rather than a card the keyboard cuts in half.
 */
internal const val SPOTLIGHT_STRIP_ABOVE_KEYBOARD_DP = 128f

/** How the suggestions are drawn while nothing is typed. */
internal enum class SuggestionsShape { FULL, STRIP, NONE }

/**
 * The suggestions card needs [SPOTLIGHT_TIGHT_ABOVE_KEYBOARD] of room to show whole (its heading, a card of app cells with labels).
 * A flip's cover screen or a phone on its side leaves far less above a keyboard, where that card was drawn half under the keys
 * (seen at 748x720: the field, the heading and the top of a card). With room for one row it becomes a single row of icons; with
 * less than that, nothing, and the field stands alone.
 */
internal fun suggestionsShape(aboveKeyboardDp: Float): SuggestionsShape = when {
    aboveKeyboardDp >= SPOTLIGHT_TIGHT_ABOVE_KEYBOARD.value -> SuggestionsShape.FULL
    aboveKeyboardDp >= SPOTLIGHT_STRIP_ABOVE_KEYBOARD_DP -> SuggestionsShape.STRIP
    else -> SuggestionsShape.NONE
}

/**
 * What fits above the keyboard, in the three steps Spotlight changes at: [tight] chrome, the top hit riding in the field
 * ([inlineHit], when there is a hit) and the suggestions' [suggestions] shape. Spotlight reads only this, through a derived state,
 * so the keyboard arriving recomposes it only when one of these steps changes, not for every new keyboard height.
 */
internal data class SpotlightRoom(val tight: Boolean, val inlineHit: Boolean, val suggestions: SuggestionsShape)

internal fun spotlightRoom(aboveKeyboardDp: Float): SpotlightRoom {
    val tight = aboveKeyboardDp < SPOTLIGHT_TIGHT_ABOVE_KEYBOARD.value
    return SpotlightRoom(tight, tight && aboveKeyboardDp < SPOTLIGHT_INLINE_HIT_ABOVE_KEYBOARD.value, suggestionsShape(aboveKeyboardDp))
}

/** Which clock hand-offs a clock app answered last time, so a later open starts with them and does not recompose when they come back the same. */
@Volatile private var lastClockAnswers: Map<String?, Boolean> = emptyMap()

/** Remembers the last apps launched from Folio, for Spotlight suggestions. Stays on the device. */
internal object RecentApps {
    private const val KEY = "recent_apps"
    private const val LAUNCHES = "launch_log"
    private const val MAX_LAUNCHES = 300
    private const val HALF_LIFE_MS = 7 * 24 * 60 * 60 * 1000.0

    fun record(context: Context, id: String) {
        val prefs = context.getSharedPreferences("folio", 0)
        val list = (listOf(id) + (prefs.getString(KEY, "") ?: "").split('\n').filter { it.isNotBlank() && it != id }).take(12)
        val log = (listOf("$id|${System.currentTimeMillis()}") + (prefs.getString(LAUNCHES, "") ?: "").split('\n').filter { it.isNotBlank() }).take(MAX_LAUNCHES)
        prefs.edit().putString(KEY, list.joinToString("\n")).putString(LAUNCHES, log.joinToString("\n")).apply()
    }

    /** Empties the recents list and the launch log (Clear Suggestions History). */
    fun clear(context: Context) {
        context.getSharedPreferences("folio", 0).edit().remove(KEY).remove(LAUNCHES).apply()
    }

    fun load(context: Context): List<String> =
        (context.getSharedPreferences("folio", 0).getString(KEY, "") ?: "").split('\n').filter { it.isNotBlank() }

    /** Frecency per app: each launch counts 1, halving every 7 days (idea credited to QuickLaunch). */
    fun frecency(context: Context, now: Long = System.currentTimeMillis()): Map<String, Double> =
        frecencyOf((context.getSharedPreferences("folio", 0).getString(LAUNCHES, "") ?: "").split('\n'), now)

    internal fun frecencyOf(lines: List<String>, now: Long): Map<String, Double> {
        val scores = HashMap<String, Double>()
        lines.forEach { line ->
            val cut = line.lastIndexOf('|'); if (cut <= 0) return@forEach
            val at = line.substring(cut + 1).toLongOrNull() ?: return@forEach
            val age = (now - at).coerceAtLeast(0)
            scores.merge(line.substring(0, cut), Math.pow(0.5, age / HALF_LIFE_MS), Double::plus)
        }
        return scores
    }
}

/** iOS-style Spotlight over Home: suggestions, apps, contacts, settings, calculator, web and AI. */
@Composable
internal fun SpotlightOverlay(visible: Boolean, progress: () -> Float, state: LauncherState, onClose: () -> Unit,
    onLaunch: (AppEntry) -> Unit, onAddToHome: (AppEntry) -> Unit, onOpenFolioSetting: (CustomizationPage, String?) -> Unit = { _, _ -> }) {
    OverlayBackHandler(visible, onClose)
    // Composed while visible or still animating out; every layer follows the one shared spring,
    // so scrim, content and the blurred Home behind always move together.
    // Composed while visible or animating out. (A pre-warmed hidden copy measured no faster and stole
    // keyboard focus from the visible one, so it was removed.)
    var composed by remember { mutableStateOf(false) }
    if (visible) composed = true
    LaunchedEffect(visible) {
        if (!visible) { snapshotFlow { progress() }.first { it <= .001f }; composed = false }
    }
    if (!composed) return
    val lift = with(androidx.compose.ui.platform.LocalDensity.current) { 24.dp.toPx() }
    // Reduce Motion: the card only fades (the Lab's "Spotlight summon"), no lift and no scale; the back swipe does not preview either.
    val still = LocalReduceMotion.current
    // Home's blurred picture (or the frosted stand-in until it arrives) sits under the scrim and fades with it, so Home is not blurred
    // again on every frame of the open and the close (PNL-8). With no picture, Home's live blur is behind and only the scrim is drawn.
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = progress() }
        .then(if (visible) Modifier.clickable(remember { MutableInteractionSource() }, null, onClick = onClose) else Modifier)) {
        ShadeBackdropPicture(LocalShadeBackdropImage.current, LocalShadeBackdropPending.current)
        Box(Modifier.fillMaxSize().background(FolioGlass.scrim))
    }
    Box(Modifier.fillMaxSize().graphicsLayer {
        val p = progress()
        // Moves with the back swipe's preview, fades only as it closes (OverlayBack).
        alpha = OverlayBack.unpreviewed(p)
        if (still) return@graphicsLayer
        translationY = -lift * (1f - p); scaleX = .96f + .04f * p; scaleY = scaleX
        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(.5f, 0f)
    }) { SpotlightContent(state, active = visible, onClose, onLaunch, onAddToHome, onOpenFolioSetting) }
}

/**
 * Spotlight's keyboard upkeep: it comes back when Spotlight does, and hiding it closes Spotlight. Its own composable, so the
 * keyboard's visibility and target height are read here and their changes recompose only this, not Spotlight's results.
 */
@Composable
private fun SpotlightKeyboardWatch(active: Boolean, fieldFocused: () -> Boolean, raiseKeyboard: suspend () -> Unit, onClose: () -> Unit) {
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val windowInfo = androidx.compose.ui.platform.LocalWindowInfo.current
    val imeVisible = WindowInsets.isImeVisible
    // Coming back to Spotlight (permission prompt, shade, app switch) brings the keyboard back.
    LaunchedEffect(active, windowInfo.isWindowFocused) {
        if (active && windowInfo.isWindowFocused && !imeVisible) {
            kotlinx.coroutines.delay(150)
            // If focus never landed (the window lost focus while Spotlight opened), try again from the start.
            if (fieldFocused()) keyboard?.show() else raiseKeyboard()
        }
    }
    // Hiding the keyboard (Back, or the keyboard's own hide button) dismisses Spotlight too, like iOS: the keyboard is
    // Spotlight's input, so once it's gone the search is over. Only while Folio has window focus, so a permission
    // prompt or the notification shade doesn't close it.
    // isImeVisible alone can lag on some keyboards; the keyboard's target height is updated as soon as it starts moving.
    val imeTarget = WindowInsets.imeAnimationTarget.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0
    val imeState = androidx.compose.runtime.rememberUpdatedState(imeVisible || imeTarget)
    val configState = androidx.compose.runtime.rememberUpdatedState(LocalConfiguration.current.let { Triple(it.orientation, it.screenWidthDp, it.screenHeightDp) })
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        var wasUp = false
        snapshotFlow { imeState.value }.collectLatest { up ->
            if (up) { wasUp = true; return@collectLatest }
            if (!wasUp) return@collectLatest
            // The keyboard also drops for a moment when folding, rotating or switching to voice typing; only a
            // keyboard that stays down (and a window that kept focus and size) means the user dismissed it.
            val config = configState.value
            kotlinx.coroutines.delay(450)
            if (!imeState.value && windowInfo.isWindowFocused && configState.value == config) {
                wasUp = false; focusManager.clearFocus(force = true); onClose()
            }
        }
    }
}

@Composable
private fun SpotlightContent(state: LauncherState, active: Boolean, onClose: () -> Unit, onLaunch: (AppEntry) -> Unit, onAddToHome: (AppEntry) -> Unit,
    onOpenFolioSetting: (CustomizationPage, String?) -> Unit) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val windowInfo = androidx.compose.ui.platform.LocalWindowInfo.current
    val view = androidx.compose.ui.platform.LocalView.current
    var fieldFocused by remember { mutableStateOf(false) }
    /** Focus the field and raise the keyboard, falling back to the window's IME controller. */
    suspend fun raiseKeyboard() {
        // Android ignores keyboard requests from a window without focus (e.g. right after the side-key
        // picker, a panel or a menu closes), so wait for it first.
        snapshotFlow { windowInfo.isWindowFocused }.first { it }
        withFrameNanos { }
        // Up to about 1.5 s: a busy first frame (just after Home starts) can leave the field unattached for a while.
        repeat(20) { attempt ->
            kotlinx.coroutines.delay(if (attempt == 0) 90 else 70)
            runCatching { focus.requestFocus() }
            if (fieldFocused) {
                keyboard?.show()
                kotlinx.coroutines.delay(260)
                if (!WindowInsetsHolderIme.visible(view)) runCatching {
                    context.asActivity()?.window?.let { w ->
                        androidx.core.view.WindowCompat.getInsetsController(w, view).show(androidx.core.view.WindowInsetsCompat.Type.ime())
                    }
                }
                return
            }
        }
    }
    LaunchedEffect(active) {
        // Keyboard only after Spotlight's first frames are on screen and the field is attached
        // (idea credited to QuickLaunch).
        if (active) raiseKeyboard() else { query = ""; focusManager.clearFocus(force = true) }
    }
    SpotlightKeyboardWatch(active, { fieldFocused }, { raiseKeyboard() }, onClose)
    var frecency by remember { mutableStateOf(emptyMap<String, Double>()) }
    LaunchedEffect(active) { if (active) frecency = withContext(Dispatchers.IO) { RecentApps.frecency(context) } }
    val wide = LocalConfiguration.current.fitsRegularHomeLayout()

    val apps = remember(state.apps, state.hiddenApps) { state.apps.filter { it.id !in state.hiddenApps } }
    // Suggestions for this time of day first, then recent and dock apps to fill the row.
    // On opening, a fresh shared ranking shows at once (reading it never waits); the full one follows from the IO thread.
    val timely by produceState(emptyList<AppEntry>(), apps, active) {
        if (!active) return@produceState
        Suggestions.cachedForNow(context, apps)?.let { value = it }
        value = withContext(Dispatchers.IO) { Suggestions.forNow(context, apps) }
    }
    // Built once per app list and read once per open, not again each time the frecency and the full ranking arrive.
    val byId = remember(apps) { apps.associateBy { it.id } }
    val recentIds = remember(active) { RecentApps.load(context) }
    val recent = remember(byId, frecency, timely, recentIds, state.dock) { suggestedApps(timely, frecency, recentIds, state.dock, byId) }
    val q = query.trim()
    fun shows(section: SpotlightSection) = section.name !in state.spotlightHidden
    val appHits = remember(q, apps, frecency) { if (q.isEmpty()) emptyList() else rankApps(apps, q, frecency) }
    val configuration = LocalConfiguration.current
    // The room above the keyboard. A flip's cover screen or a phone on its side leaves little more than the field and half a
    // result, so below this the chrome shrinks (less padding, no Top Hit heading, a smaller icon) and a hit shows whole.
    // Read through a derived state: the keyboard's arrival recomposes Spotlight only when it changes one of those steps.
    val density = androidx.compose.ui.platform.LocalDensity.current
    val imeTargetInsets = WindowInsets.imeAnimationTarget
    val screenHeightDp = configuration.screenHeightDp
    val room by remember(imeTargetInsets, density, screenHeightDp) {
        derivedStateOf(structuralEqualityPolicy()) {
            spotlightRoom((screenHeightDp.dp - with(density) { imeTargetInsets.getBottom(this).toDp() }).value)
        }
    }
    val tight = room.tight
    // Not even one compact row fits: the top hit rides in the field (below) and no row is drawn for the keyboard to cut in half.
    val inlineHit = room.inlineHit && appHits.isNotEmpty()
    // The phone's settings index (about 30 strings, each normalized) is only searched once something is typed, so it is built
    // off the main thread after Spotlight opens instead of in its first frame. Typing before that waits for the same build.
    val shortcuts = remember(context, configuration) { lazy { systemSettingShortcuts(context) } }
    LaunchedEffect(shortcuts) { withContext(Dispatchers.Default) { shortcuts.value } }
    val settingsLabel = stringResource(R.string.settings)
    val settingsVisible = shows(SpotlightSection.SETTINGS)
    val settingHits = remember(q, shortcuts, settingsLabel, settingsVisible) {
        // An empty query finds nothing (searchSystemSettings needs two letters), so it skips the index altogether.
        if (settingsVisible && q.isNotEmpty()) searchSystemSettings(shortcuts.value, q, settingsLabel) else emptyList()
    }
    // Folio's own settings and pages, found the way Settings search finds them (the same index and gates), under the same Settings switch as the phone's.
    val folioHits = remember(q, settingsVisible, configuration) { if (settingsVisible && q.isNotEmpty()) folioSettingHits(context, q) else emptyList() }
    val metricDefault = isMetricLocale(configuration.locales[0])
    val math = remember(q, metricDefault) { evaluateMath(q) ?: convertUnits(q, metricDefault) }
    // Read once per open and configuration, not on every keystroke.
    val is24Hour = remember(active, configuration) { android.text.format.DateFormat.is24HourFormat(context) }
    val clockWords = remember(configuration) { clockKeywords(context) }
    // A timer or alarm row, only when a duration or time is typed and a clock app answers the hand-off.
    // Which hand-offs a clock app answers, asked once per open and off the main thread, not on every keystroke.
    // Starts from the last open's answers: the same answers coming back change nothing, so they don't recompose Spotlight mid-spring.
    val clockAnswers by produceState(lastClockAnswers, context) {
        value = withContext(Dispatchers.IO) {
            listOf(ClockRequest.Timer(60), ClockRequest.Alarm(7, 0)).map { clockIntent(it) }.associate { it.action to clockAppAnswers(context, it) }
        }.also { lastClockAnswers = it }
    }
    val clock = remember(q, is24Hour, configuration, clockAnswers) {
        parseClockQuery(q, is24Hour, clockWords)?.let { request -> clockIntent(request).takeIf { clockAnswers[it.action] == true }?.let { request to it } }
    }
    var contactsGranted by remember { mutableStateOf(context.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) }
    val contactsPermission = rememberPermissionAsker(Manifest.permission.READ_CONTACTS) { contactsGranted = it }
    val contacts by produceState(emptyList<ContactHit>(), q, contactsGranted) {
        if (contactsGranted && q.length >= 2) kotlinx.coroutines.delay(150) // debounce typing
        value = if (contactsGranted && q.length >= 2) withContext(Dispatchers.IO) { queryContacts(context, q) } else emptyList()
    }
    val launch = { app: AppEntry -> onClose(); onLaunch(app) }
    val start = { intent: Intent -> onClose(); runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }; Unit }
    fun openSetting(setting: SystemSettingShortcut) {
        if (openSystemSetting(context, setting.action)) onClose()
        else android.widget.Toast.makeText(context, R.string.phone_settings_unavailable, android.widget.Toast.LENGTH_SHORT).show()
    }

    // imeAnimationTarget changes once per keyboard show/hide (not every animation frame), so results
    // re-layout a single time instead of on each frame of the keyboard sliding in.
    // Half folded, Spotlight moves off the hinge like iPhone Duo's system panels.
    FoldAvoidingBox(contentAlignment = Alignment.TopCenter) {
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.folioSafeTop).windowInsetsPadding(WindowInsets.imeAnimationTarget).padding(horizontal = FolioSpace.LARGE.dp).padding(top = if (tight) FolioSpace.SMALL.dp else 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        // A readable column on big screens (iPad Spotlight floats at about this width) rather than stretching edge to edge.
        Column(Modifier.widthIn(max = 680.dp).fillMaxWidth().testTag("spotlight"),
            verticalArrangement = Arrangement.spacedBy(if (tight) FolioSpace.SMALL.dp else FolioSpace.COMFY.dp)) {
            // Search field
            val fieldScope = rememberCoroutineScope()
            // iOS: the search capsule with Cancel beside it.
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).clip(RoundedCornerShape(18.dp)).background(SpotGlass)
                .border(FolioGlass.edge, RoundedCornerShape(18.dp))
                // The whole capsule is the tap target, not just the text line.
                .clickable(remember { MutableInteractionSource() }, null) { fieldScope.launch { raiseKeyboard() } }
                // Fixed height: the capsule doesn't grow or jump when the clear button appears.
                .heightIn(min = if (tight) FolioTouch.MIN.dp else 52.dp).padding(start = FolioSpace.COMFY.dp, end = FolioSpace.TINY.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Search, null, tint = Color.White.copy(alpha = .75f), modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) Text(stringResource(R.string.search), color = Color.White.copy(alpha = .55f), fontSize = 18.sp)
                    BasicTextField(query, { query = it }, Modifier.fillMaxWidth().focusRequester(focus)
                        .onFocusChanged { fieldFocused = it.isFocused }.testTag("spotlight-field"),
                        singleLine = true, textStyle = TextStyle(color = Color.White, fontSize = 18.sp), cursorBrush = SolidColor(Color.White),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = {
                            when {
                                appHits.isNotEmpty() -> launch(appHits.first())
                                // The order the results are drawn in: Folio's own settings, then the phone's.
                                folioHits.isNotEmpty() -> folioHits.first().let { hit -> onClose(); onOpenFolioSetting(hit.page, hit.focus) }
                                settingHits.isNotEmpty() -> openSetting(settingHits.first())
                                q.isNotEmpty() -> { onClose(); openEnterSearch(context, state, q) }
                            }
                        }))
                }
                // With almost no room above the keyboard (a cover screen with a tall keyboard) not even a compact result row fits,
                // so the top hit rides in the field: its icon opens it, the same thing the keyboard's search key does.
                if (inlineHit) appHits.firstOrNull()?.let { top ->
                    Box(Modifier.size(FolioTouch.MIN.dp).clip(CircleShape).clickable(onClickLabel = top.label) { launch(top) }.testTag("spotlight-inline-hit"),
                        contentAlignment = Alignment.Center) {
                        AppIcon(top, top.label, Modifier.size(32.dp).clip(RoundedCornerShape(9.dp)))
                    }
                }
                if (query.isNotEmpty()) Box(Modifier.minimumInteractiveComponentSize().size(44.dp).clip(CircleShape).clickable { query = "" }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Cancel, stringResource(R.string.clear_text), tint = Color.White.copy(alpha = .6f), modifier = Modifier.size(20.dp))
                }
            }
            Text(stringResource(R.string.cancel), color = Color.White, fontSize = FolioType.BODY.sp,
                modifier = Modifier.padding(start = FolioSpace.HAIR.dp).heightIn(min = 48.dp).clip(RoundedCornerShape(FolioRadius.CONTROL.dp))
                    .clickable { focusManager.clearFocus(force = true); keyboard?.hide(); onClose() }
                    .padding(horizontal = FolioSpace.MEDIUM.dp, vertical = FolioSpace.COMFY.dp).testTag("spotlight-cancel"))
            }

            val resultsState = androidx.compose.foundation.lazy.rememberLazyListState()
            // The keyboard leaves only the field in that state, so nothing below it is drawn to be cut in half.
            if (!inlineHit) LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false).edgeFade(resultsState), state = resultsState, verticalArrangement = Arrangement.spacedBy(FolioSpace.COMFY.dp),
                contentPadding = PaddingValues(bottom = 24.dp)) {
                if (q.isEmpty()) {
                    if (shows(SpotlightSection.SUGGESTIONS) && recent.isNotEmpty()) when (room.suggestions) {
                        SuggestionsShape.FULL -> item("suggestions") {
                            Section(stringResource(R.string.suggestions)) { AppGrid(recent, launch, fullRows = true) }
                        }
                        SuggestionsShape.STRIP -> item("suggestions-strip") { SuggestionStrip(recent, launch) }
                        SuggestionsShape.NONE -> Unit
                    }
                } else {
                    math?.takeIf { shows(SpotlightSection.CALCULATOR) }?.let { result -> item("math") {
                        Section(stringResource(R.string.calculator)) {
                            ResultRow(Icons.Rounded.Calculate, "= $result", q) {
                                val clip = context.getSystemService(android.content.ClipboardManager::class.java)
                                clip.setPrimaryClip(android.content.ClipData.newPlainText("Result", result))
                            }
                        }
                    } }
                    clock?.takeIf { shows(SpotlightSection.CALCULATOR) }?.let { (request, intent) -> item("clock") {
                        Section(stringResource(R.string.calculator)) {
                            val title = when (request) {
                                is ClockRequest.Timer -> stringResource(R.string.clock_set_timer, clockDurationText(context, request.seconds))
                                is ClockRequest.Alarm -> stringResource(R.string.clock_set_alarm, remember(request, is24Hour) {
                                    val at = java.util.Calendar.getInstance().apply { set(java.util.Calendar.HOUR_OF_DAY, request.hour); set(java.util.Calendar.MINUTE, request.minute) }
                                    android.text.format.DateFormat.getTimeFormat(context).format(at.time)
                                })
                            }
                            ResultRow(if (request is ClockRequest.Timer) Icons.Rounded.Timer else Icons.Rounded.Alarm, title, q) { start(intent) }
                        }
                    } }
                    appHits.firstOrNull()?.let { top -> item("top") {
                        Section(if (tight) null else stringResource(R.string.top_hit)) {
                            TopHit(top, homeOffer(state.layout, top.id), compact = tight, onAdd = { onAddToHome(top) }) { launch(top) }
                        }
                    } }
                    if (appHits.size > 1) item("apps") { Section(stringResource(R.string.apps)) { AppGrid(appHits.drop(1).take(8), launch) } }
                    if (folioHits.isNotEmpty()) item("folio-settings") {
                        Section(stringResource(R.string.folio_settings)) {
                            folioHits.take(FOLIO_SETTING_ROWS).forEach { hit ->
                                ResultRow(Icons.Rounded.Tune, hit.title, hit.where ?: stringResource(R.string.settings)) { onClose(); onOpenFolioSetting(hit.page, hit.focus) }
                            }
                            if (folioHits.size > FOLIO_SETTING_ROWS) Text(stringResource(R.string.more_in_settings, folioHits.size - FOLIO_SETTING_ROWS),
                                color = FolioGlass.secondary, fontSize = FolioType.FOOTNOTE.sp, modifier = Modifier.padding(horizontal = FolioSpace.SMALL.dp, vertical = FolioSpace.TINY.dp))
                        }
                    }
                    if (settingHits.isNotEmpty()) item("settings") {
                        Section(stringResource(R.string.phone_settings)) { settingHits.forEach { setting ->
                            ResultRow(Icons.Rounded.Settings, setting.title, stringResource(R.string.phone_settings)) { openSetting(setting) }
                        } }
                    }
                    if (shows(SpotlightSection.CONTACTS) && contacts.isNotEmpty()) item("contacts") {
                        Section(stringResource(R.string.contacts)) { contacts.forEach { c ->
                            ResultRow(Icons.Rounded.Person, c.name, c.address, trailing = c.address?.let { address -> {
                                // iPhone-style quick actions: message (default texting app or OpenBubbles) and call.
                                if (!address.contains('@')) SpotlightRoundAction(Icons.Rounded.Call, "Call ${c.name}") {
                                    start(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", address, null)))
                                }
                                SpotlightRoundAction(Icons.Rounded.ChatBubble, "Message ${c.name}") {
                                    Messaging.conversationIntent(context, state.messagesApp, address)?.let(start)
                                }
                            } }) { start(Intent(Intent.ACTION_VIEW, c.uri)) }
                        } }
                    } else if (shows(SpotlightSection.CONTACTS) && !contactsGranted && q.length >= 2) item("contacts-permission") {
                        Section(stringResource(R.string.contacts)) { ResultRow(Icons.Rounded.PersonSearch, stringResource(R.string.search_your_contacts), stringResource(R.string.allow_contacts_access)) {
                            contactsPermission()
                        } }
                    }
                    if (shows(SpotlightSection.WEB)) item("web") {
                        Section(stringResource(R.string.search_the_web_ask_ai)) {
                            WebSearchChips(WebSearchTarget.chips(state.searchEngine)) { target -> onClose(); openWebSearch(context, target, q) }
                        }
                    }
                    if (math == null && clock == null && appHits.isEmpty() && contacts.isEmpty() && settingHits.isEmpty()) item("none") {
                        // Two sentences, each whole in strings.xml, so each translates on its own.
                        Column(Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.no_results_on_this_phone), color = Color.White.copy(alpha = .6f), fontSize = FolioType.FOOTNOTE.sp,
                                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                            Text(stringResource(if (shows(SpotlightSection.WEB)) R.string.no_results_try_web else R.string.no_results_check_spelling),
                                color = Color.White.copy(alpha = .6f), fontSize = FolioType.FOOTNOTE.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun Section(title: String?, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(FolioSpace.SMALL.dp)) {
        if (title != null) Text(title, color = FolioGlass.secondary, fontSize = FolioType.FOOTNOTE.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = FolioSpace.TINY.dp))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(FolioRadius.GROUPED_CARD.dp)).background(SpotGlass)
            .border(FolioGlass.edge, RoundedCornerShape(FolioRadius.GROUPED_CARD.dp)).padding(FolioSpace.COMPACT.dp),
            verticalArrangement = Arrangement.spacedBy(FolioSpace.HAIR.dp), content = content)
    }
}

/**
 * The chips under a search, in as many lines as the window needs. A single scrolling line cut the last chip off at the edge with
 * nothing to say it scrolled ("Ask ChatGPT" read "Ask ChatGF", 27 Oct sweep F07), and a scrolling row hides the other chips behind a swipe.
 */
@Composable
internal fun WebSearchChips(targets: List<WebSearchTarget>, onPick: (WebSearchTarget) -> Unit) {
    FlowRow(Modifier.fillMaxWidth().testTag("web-search-chips"), horizontalArrangement = Arrangement.spacedBy(FolioSpace.SMALL.dp),
        verticalArrangement = Arrangement.spacedBy(FolioSpace.SMALL.dp)) {
        targets.forEach { target ->
            Row(Modifier.clip(RoundedCornerShape(50)).background(SpotGlass)
                .clickable { onPick(target) }
                .padding(horizontal = FolioSpace.COMFY.dp, vertical = 9.dp).testTag("web-chip-${target.name}"), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (target.ai) Icons.Rounded.AutoAwesome else Icons.Rounded.Public, null,
                    tint = Color.White, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(target.label, color = Color.White, fontSize = FolioType.COMPACT.sp)
            }
        }
    }
}

/** One row of suggested apps, icons only, for the room a short window leaves above the keyboard. Each icon says its name to TalkBack. */
@Composable
private fun SuggestionStrip(apps: List<AppEntry>, onLaunch: (AppEntry) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().testTag("spotlight-suggestion-strip")) {
        val fit = (maxWidth / (FolioTouch.MIN.dp + FolioSpace.SMALL.dp)).toInt().coerceAtLeast(1)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            apps.take(fit).forEach { app ->
                Box(Modifier.size(FolioTouch.MIN.dp).clip(RoundedCornerShape(FolioRadius.CARD.dp)).clickable(onClickLabel = app.label) { onLaunch(app) },
                    contentAlignment = Alignment.Center) {
                    AppIcon(app, app.label, Modifier.size(40.dp).clip(RoundedCornerShape(FolioRadius.CONTROL.dp)))
                }
            }
        }
    }
}

@Composable
private fun AppGrid(apps: List<AppEntry>, onLaunch: (AppEntry) -> Unit, fullRows: Boolean = false) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // As many ~84dp app cells as fit (four on a phone, up to eight on a wide column).
        val columns = evenColumnsOnHinge((maxWidth / 84.dp).toInt().coerceIn(4, 8), 4)
        // Suggestions show whole rows only, like iOS, so a wide column doesn't end in a lonely pair.
        val shown = if (fullRows && apps.size > columns) apps.take(apps.size / columns * columns) else apps
        Column(verticalArrangement = Arrangement.spacedBy(FolioSpace.SMALL.dp)) {
            shown.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth()) {
                    row.forEach { app ->
                        val view = androidx.compose.ui.platform.LocalView.current
                        val ctx = LocalContext.current
                        Column(Modifier.weight(1f).clip(RoundedCornerShape(FolioRadius.CARD.dp))
                            .combinedClickable(onClick = { onLaunch(app) }, onLongClick = {
                                // Long-press to drag into split screen beside the app that's open.
                                startSplitDrag(view, ctx, app.component, app.user, app.label, app.icon)
                            }).padding(vertical = FolioSpace.SNUG.dp),
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            AppIcon(app, app.label, Modifier.size(52.dp).clip(RoundedCornerShape(13.dp)))
                            Text(app.label, color = Color.White, fontSize = FolioType.CAPTION.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = FolioSpace.TINY.dp, start = FolioSpace.HAIR.dp, end = FolioSpace.HAIR.dp))
                        }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun TopHit(app: AppEntry, offer: HomeOffer, compact: Boolean = false, onAdd: () -> Unit, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(FolioRadius.CARD.dp)).clickable(onClick = onClick).padding(if (compact) FolioSpace.TINY.dp else FolioSpace.SMALL.dp),
        verticalAlignment = Alignment.CenterVertically) {
        AppIcon(app, null, Modifier.size(if (compact) 44.dp else 56.dp).clip(RoundedCornerShape(FolioRadius.CARD.dp)))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(app.label, color = Color.White, fontSize = FolioType.BODY.sp, fontWeight = FontWeight.SemiBold)
            val kind = if (app.profileLabel == stringResource(R.string.personal)) stringResource(R.string.application) else stringResource(R.string.profile_app, app.profileLabel)
            // Where the app already is, in words, instead of a button that could do nothing.
            val where = when (offer) {
                HomeOffer.Add -> null
                HomeOffer.OnHome -> stringResource(R.string.on_home)
                is HomeOffer.InFolder -> stringResource(R.string.in_folder_name, offer.title)
            }
            // The words fade into each other when the app lands on Home, and the + leaves with a fade and a shrink (a fade alone with
            // Reduce Motion), so the row settles instead of jumping when Open takes its place.
            androidx.compose.animation.AnimatedContent(if (where == null) kind else "$kind · $where", label = "top hit where",
                transitionSpec = { androidx.compose.animation.ContentTransform(
                    androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(FolioMotion.FADE_MS)),
                    androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(FolioMotion.FADE_MS))) }) { text ->
                Text(text, color = Color.White.copy(alpha = .6f), fontSize = FolioType.FOOTNOTE.sp)
            }
        }
        val reduce = LocalReduceMotion.current
        androidx.compose.animation.AnimatedVisibility(offer == HomeOffer.Add,
            enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(FolioMotion.FADE_MS)) +
                (if (reduce) androidx.compose.animation.EnterTransition.None else androidx.compose.animation.expandHorizontally(FolioMotion.spring(FolioMotion.Quick))),
            exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(FolioMotion.FADE_MS)) +
                (if (reduce) androidx.compose.animation.ExitTransition.None else androidx.compose.animation.shrinkHorizontally(FolioMotion.spring(FolioMotion.Quick)))) {
            SpotlightRoundAction(Icons.Rounded.Add, stringResource(R.string.add_to_home), onAdd)
        }
        Text(stringResource(R.string.open), color = Color.White, fontSize = FolioType.FOOTNOTE.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = .18f)).padding(horizontal = FolioSpace.COMFY.dp, vertical = FolioSpace.SNUG.dp))
    }
}

@Composable
private fun ResultRow(icon: ImageVector, title: String, subtitle: String?, trailing: (@Composable RowScope.() -> Unit)? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(FolioRadius.ROW.dp)).clickable(onClick = onClick).padding(horizontal = FolioSpace.SMALL.dp, vertical = FolioSpace.COMPACT.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(34.dp).clip(RoundedCornerShape(9.dp)).background(Color.White.copy(alpha = .14f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Color.White, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = FolioType.SUBHEAD.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            subtitle?.let { Text(it, color = Color.White.copy(alpha = .6f), fontSize = FolioType.GROUP_LABEL.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        trailing?.let { Row(horizontalArrangement = Arrangement.spacedBy(FolioSpace.SMALL.dp), content = it) }
    }
}

@Composable
private fun SpotlightRoundAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    // The circle is still 36 dp; the tap is 48 (A11Y-1). The target is the box around it, not the circle.
    Box(Modifier.size(FolioTouch.MIN.dp).clickable(onClickLabel = label, onClick = onClick), contentAlignment = Alignment.Center) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(Color.White.copy(alpha = .16f)), contentAlignment = Alignment.Center) {
            Icon(icon, label, tint = Color.White, modifier = Modifier.size(18.dp))
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Search logic

/**
 * Spotlight's suggestions while nothing is typed: the ranking for right now, then the most used apps, the recent ones and the
 * dock, each app once, at most [limit]. Ids that are not in [byId] (hidden or uninstalled apps) are left out.
 */
internal fun suggestedApps(timely: List<AppEntry>, frecency: Map<String, Double>, recentIds: List<String>, dock: List<String?>,
    byId: Map<String, AppEntry>, limit: Int = 8): List<AppEntry> =
    (timely + frecency.entries.sortedByDescending { it.value }.mapNotNull { byId[it.key] } +
        recentIds.mapNotNull(byId::get) + dock.mapNotNull { it?.let(byId::get) }).distinctBy { it.id }.take(limit)

/**
 * Whether an app answers to [query] in a plain A–Z list (the App Library, the dock's and an icon stack's choosers):
 * the name you gave it or the one Android gives it, as typed or in pinyin. Spotlight ranks its results, with [rankApps].
 */
internal fun appMatches(app: AppEntry, query: String): Boolean =
    app.label.contains(query, true) || app.systemLabel.contains(query, true) || Pinyin.matches(app.label, query) || Pinyin.matches(app.systemLabel, query)

/**
 * Prefix beats word-start beats substring beats initials ("gm" → Google Maps). An app you renamed is still
 * found by the name Android gives it, after everything matching the name you chose.
 */
internal fun rankApps(apps: List<AppEntry>, query: String, frecency: Map<String, Double> = emptyMap()): List<AppEntry> {
    val boost: (AppEntry) -> Double = { frecency[it.id] ?: 0.0 }
    val hits = rankByLabel(apps, query, boost) { it.label }
    val matched = hits.mapTo(mutableSetOf(), AppEntry::id)
    val renamed = apps.filter { it.label != it.systemLabel && it.id !in matched }
    return if (renamed.isEmpty()) hits else hits + rankByLabel(renamed, query, boost) { it.systemLabel }
}

/** Label ranking used by Spotlight; shorter labels win ties. Pure, so it's unit-tested. */
internal fun <T> rankByLabel(items: List<T>, query: String, boost: (T) -> Double = { 0.0 }, label: (T) -> String): List<T> {
    val q = query.lowercase()
    return items.mapNotNull { item ->
        val text = label(item).lowercase()
        // A Chinese name also answers to its pinyin, joined ("weixin") and by initials ("wx"), like iOS.
        val pinyin = Pinyin.syllables(text)
        val score = listOfNotNull(labelScore(text, text.split(' ', '-', '.', '_').filter { it.isNotEmpty() }, q),
            pinyin.takeIf { it.isNotEmpty() }?.let { labelScore(it.joinToString(""), it, q) }).minOrNull()
        score?.let { Triple(it, item, label(item).length) }
    }.sortedWith(compareBy<Triple<Int, T, Int>>({ it.first }, { -boost(it.second) }, { it.third })).map { it.second }
}

private fun labelScore(text: String, words: List<String>, q: String): Int? = when {
    text == q -> 0
    text.startsWith(q) -> 1
    words.any { it.startsWith(q) } -> 2
    text.contains(q) -> 3
    words.joinToString("") { it.take(1) }.startsWith(q) -> 4
    isSubsequence(q, text) -> 5 // fuzzy: letters in order ("spfy" → Spotify)
    else -> null
}

internal fun isSubsequence(needle: String, hay: String): Boolean {
    if (needle.length < 2) return false
    var i = 0
    for (c in hay) if (i < needle.length && c == needle[i]) i++
    return i == needle.length
}

/** Evaluates simple arithmetic like "12*(3+4)/2". Returns null when the query isn't math. */
internal fun evaluateMath(input: String): String? {
    val text = input.replace('×', '*').replace('÷', '/').replace(" ", "")
    if (text.length < 3 || !text.any { it in "+-*/^%" } || !text.all { it.isDigit() || it in "+-*/^%.()" }) return null
    // Phone numbers and dates ("555-1234", "2026-09-12") aren't sums.
    if (Regex("""^\d+(-\d+)+$""").matches(text)) return null
    return runCatching {
        val parser = MathParser(text)
        val value = parser.expression()
        if (!parser.done) null else formatCalcNumber(value)
    }.getOrNull()
}

private class MathParser(private val text: String) {
    private var i = 0
    val done get() = i == text.length
    private fun peek() = text.getOrNull(i)
    fun expression(): Double {
        var v = term()
        while (peek() == '+' || peek() == '-') { val op = text[i++]; val r = term(); v = if (op == '+') v + r else v - r }
        return v
    }
    private fun term(): Double {
        var v = power()
        while (peek() == '*' || peek() == '/' || peek() == '%') {
            val op = text[i++]; val r = power()
            v = when (op) { '*' -> v * r; '/' -> v / r; else -> v % r }
        }
        return v
    }
    private fun power(): Double { val b = unary(); return if (peek() == '^') { i++; Math.pow(b, power()) } else b }
    private fun unary(): Double {
        if (peek() == '-') { i++; return -unary() }
        if (peek() == '(') { i++; val v = expression(); require(peek() == ')'); i++; return v }
        val start = i
        while (peek()?.let { it.isDigit() || it == '.' } == true) i++
        return text.substring(start, i).toDouble()
    }
}

private data class ContactHit(val name: String, val address: String?, val uri: Uri)

private fun queryContacts(context: Context, query: String): List<ContactHit> = runCatching {
    val uri = Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_FILTER_URI, Uri.encode(query))
    context.contentResolver.query(uri, arrayOf(ContactsContract.Contacts._ID, ContactsContract.Contacts.LOOKUP_KEY,
        ContactsContract.Contacts.DISPLAY_NAME_PRIMARY), null, null, null)?.use { c ->
        buildList {
            while (c.moveToNext() && size < 5) {
                val id = c.getLong(0)
                add(ContactHit(c.getString(2) ?: continue, contactAddress(context, id),
                    ContactsContract.Contacts.getLookupUri(id, c.getString(1)) ?: ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, id)))
            }
        }
    } ?: emptyList()
}.getOrDefault(emptyList())

/** The contact's primary phone number, else their first email (for Message / Call buttons). */
private fun contactAddress(context: Context, contactId: Long): String? {
    fun first(uri: Uri, column: String, contactColumn: String, primary: String) = runCatching {
        context.contentResolver.query(uri, arrayOf(column), "$contactColumn = ?", arrayOf(contactId.toString()), "$primary DESC")
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull()
    return first(ContactsContract.CommonDataKinds.Phone.CONTENT_URI, ContactsContract.CommonDataKinds.Phone.NUMBER,
        ContactsContract.CommonDataKinds.Phone.CONTACT_ID, ContactsContract.CommonDataKinds.Phone.IS_PRIMARY)
        ?: first(ContactsContract.CommonDataKinds.Email.CONTENT_URI, ContactsContract.CommonDataKinds.Email.ADDRESS,
            ContactsContract.CommonDataKinds.Email.CONTACT_ID, ContactsContract.CommonDataKinds.Email.IS_PRIMARY)
}

private val SpotGlass = FolioGlass.card

/** Whether the IME is actually on screen for [view]'s window. */
private object WindowInsetsHolderIme {
    fun visible(view: android.view.View): Boolean =
        androidx.core.view.ViewCompat.getRootWindowInsets(view)?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime()) == true
}
