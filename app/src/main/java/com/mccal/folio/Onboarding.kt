package com.mccal.folio

import androidx.compose.ui.res.stringResource
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import kotlin.math.roundToInt
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle

/** One onboarding page. [done] is re-read whenever Folio comes back from a settings screen. */
private data class OnboardingPage(
    val key: String, val icon: ImageVector, val color: Long, val title: String, val body: String,
    val uses: List<String> = emptyList(), val action: String? = null, val done: () -> Boolean = { false },
    val onAction: (() -> Unit)? = null, val optional: Boolean = true,
    /** Show Folio's own icon instead of a symbol (the welcome page). */
    val appIcon: Boolean = false,
)

/**
 * iOS Setup Assistant-style onboarding: one clear page per thing Folio needs, each explaining why (and what it
 * doesn't do), every step skippable, progress saved so it resumes where you left off, and Home is usable the
 * whole time. Pages for things already allowed are left out.
 */
@Composable
internal fun Onboarding(isDefaultHome: Boolean, onMakeDefault: () -> Unit, onShadeSetup: () -> Unit,
    systemWallpaper: Boolean, onWallpaper: (Boolean) -> Unit, onFinish: () -> Unit,
    state: LauncherState? = null, model: LauncherModel? = null, onOpenBridge: () -> Unit = {},
    onImportNova: () -> Unit = {}, onRestoreBackup: () -> Unit = {}, onOpenSettings: (CustomizationPage) -> Unit = {}) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("setup_experience", Context.MODE_PRIVATE) }
    val tick = rememberSetupTick().intValue
    fun open(intent: Intent?) { intent?.let { runCatching { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } } }

    // Like iPhone's Setup Assistant: only what makes Folio work, one question per screen. Everything optional
    // (contacts, Bluetooth, Do Not Disturb, brightness, the side key) is asked where it's used, and all of it is
    // listed in Settings › Privacy & Permissions.
    // Onboarding C (McCal, 7 Oct 2026): welcome, starting point, a navigation page only when Android is chosen, Make Folio Your
    // Home, a quiet step only when Shizuku or a root manager is already on the phone, and the last page.
    val optionalAccess = remember { OptionalAccess.found { pkg -> runCatching { context.packageManager.getPackageInfo(pkg, 0) }.isSuccess } }
    // Simple Mode's branch (SimpleSetup.kt), only where its gate is open. A restart in the middle of it comes back into it.
    val simpleOpen = remember { FeatureGate.SIMPLE_MODE.isOpen(context) }
    var simpleBranch by rememberSaveable { mutableStateOf(simpleSetupBranch(simpleOpen,
        runCatching { prefs.getString(STEP_KEY, null) }.getOrNull() in SimpleSetupPages.all)) }
    val simpleChoices = remember { SimpleSetupChoices(prefs) }
    // First setup's Home apps page: this phone's own apps, ticked by what is on Home already or by the starter apps (StarterApps.kt).
    val homeApps = remember(state?.apps, state?.hiddenApps) { state?.let(::onboardingApps) ?: emptyList() }
    var pickedIds by rememberSaveable { mutableStateOf<List<String>?>(null) }
    // How many rows this screen fits, so the starting Home is full instead of a handful of apps (the window less roughly 48 dp of system bars).
    val window = androidx.compose.ui.platform.LocalConfiguration.current
    val fitRows = remember(window.screenWidthDp, window.screenHeightDp) { estimatedHomeRows(window.screenWidthDp.toFloat(), window.screenHeightDp - 48f) }
    val picked = remember(pickedIds, homeApps, fitRows) { (pickedIds ?: state?.let { initialHomePicks(it, homeApps, firstRun = !SetupReplay.active, rows = fitRows).toList() } ?: emptyList()).toSet() }
    // What Search opens is only asked where the Google app could answer it; without it, Search opens Spotlight either way.
    val searchChoice = remember { googleSearchAvailable(context) }
    val all = remember(simpleBranch, homeApps.isNotEmpty(), searchChoice) {
        listOf(
            OnboardingPage("welcome", Icons.Rounded.WavingHand, 0xFF2E5E66, context.getString(R.string.welcome_to_folio),
                context.getString(R.string.onboarding_welcome_detail),
                action = context.getString(R.string.continue_button), optional = false, appIcon = true),
            // Where you are coming from: how Folio starts. Skipping keeps today's defaults, which are the iPhone starting point.
            OnboardingPage("feel", Icons.Rounded.Tune, FolioColors.Value.Blue, context.getString(R.string.where_are_you_coming_from),
                context.getString(R.string.starting_point_detail), optional = false),
            OnboardingPage("apps", Icons.Rounded.Apps, FolioColors.Value.Blue, context.getString(R.string.home_apps_title),
                context.getString(R.string.home_apps_detail)),
            OnboardingPage("search", Icons.Rounded.Search, FolioColors.Value.Blue, context.getString(R.string.onboarding_search_title),
                context.getString(R.string.onboarding_search_lead, context.getString(R.string.search_app_library)), optional = false),
            OnboardingPage("home", Icons.Rounded.Home, FolioColors.Value.Blue, context.getString(R.string.make_folio_your_home),
                context.getString(R.string.onboarding_home_detail),
                action = context.getString(R.string.choose_home_app), done = { isDefaultHome }, onAction = onMakeDefault),
            OnboardingPage("done", Icons.Rounded.CheckCircle, FolioColors.Value.Green, context.getString(R.string.youre_all_set),
                context.getString(R.string.a_few_things_to_try), action = context.getString(R.string.get_started), optional = false),
            OnboardingPage(SimpleSetupPages.STYLE, Icons.Rounded.VolunteerActivism, FolioColors.Value.Blue, context.getString(R.string.simple_setup_style_title),
                context.getString(R.string.simple_setup_style_body), optional = false),
            OnboardingPage(SimpleSetupPages.APPS, Icons.Rounded.VolunteerActivism, FolioColors.Value.Blue, context.getString(R.string.simple_setup_apps_title),
                context.getString(R.string.simple_setup_apps_body), optional = false),
            OnboardingPage(SimpleSetupPages.READY, Icons.Rounded.VolunteerActivism, FolioColors.Value.Blue, context.getString(R.string.simple_setup_ready_title),
                "", optional = false),
        ).associateBy { it.key }.let { pages ->
            setupPageKeys(homeDone = pages.getValue("home").done(), simpleBranch = simpleBranch,
                homeApps = homeApps.isNotEmpty(), searchChoice = searchChoice).map(pages::getValue)
        }
    }
    // Resume by page key: the page list changes between versions (and skips what's already allowed), so an index
    // saved by an older Folio could land on the wrong page.
    var index by rememberSaveable { mutableIntStateOf(onboardingResumeIndex(runCatching { prefs.getString(STEP_KEY, null) }.getOrNull(), all.map { it.key })) }
    fun go(to: Int) { index = to.coerceIn(0, all.lastIndex); prefs.edit().remove(STEP).putString(STEP_KEY, all[index].key).apply() }
    fun finish() { prefs.edit().remove(STEP).remove(STEP_KEY).apply(); simpleChoices.clear(); FirstUseHints.arm(context); onFinish() }
    // The branch: into it from the starting point page, out of it by going back there, and its end turns Simple on
    // the same way Settings does, then arms Simple Home's one first-open line instead of Folio's hints.
    fun startSimple() { simpleBranch = true; index = all.indexOfFirst { it.key == "feel" } + 1; prefs.edit().remove(STEP).putString(STEP_KEY, SimpleSetupPages.STYLE).apply() }
    fun back() { if (all[index].key == SimpleSetupPages.STYLE) simpleBranch = false; go(index - 1) }
    fun finishSimple() {
        val style = simpleChoices.style
        val apps = state?.apps.orEmpty()
        val appContext = context.applicationContext
        val choices = simpleChoices
        prefs.edit().remove(STEP).remove(STEP_KEY).apply()
        model?.turnOnSimple(style) { choices.apps(simpleRoleApps(appContext, apps).inOrder()) }
        choices.clear()
        SimpleFirstOpen.arm(context)
        onFinish()
    }
    BackHandler(index > 0) { back() }
    // Use Folio now: the starting point stays at its default, Home gets the starter apps if it is empty, and setup goes straight to
    // the one step that cannot wait. Everything skipped waits in Finish setting up.
    fun useFolioNow() {
        if (state != null && model != null && homeApps.isNotEmpty() && (!SetupReplay.active || state.homeSlots.none { it != null })) applyHomePicks(model, homeApps, initialHomePicks(state, homeApps, firstRun = !SetupReplay.active, rows = fitRows), firstRun = !SetupReplay.active)
        go(all.indexOfFirst { it.key == "home" }.takeIf { it >= 0 } ?: all.lastIndex)
    }
    val page = all[index]
    val reduceMotion = LocalReduceMotion.current
    val done = remember(tick, page) { page.done() }
    // Granting something moves setup along by itself; a step that was already done when you got there waits for you.
    val doneOnArrival = remember(index) { all[index].done() }
    LaunchedEffect(done, index) {
        if (done && !doneOnArrival && page.onAction != null) { kotlinx.coroutines.delay(700); go(index + 1) }
    }

    BoxWithConstraints(Modifier.fillMaxSize().testTag("onboarding")) {
        // A sideways phone or a cover screen is short: a wide one gets two columns (below), and a short one doesn't keep an empty
        // row under the button just to line pages up.
        val wideScreen = maxWidth > maxHeight && maxWidth.value >= SETUP_SIDE_MIN_WIDTH_DP + FolioSpace.XXL * 2
        val shortScreen = maxHeight.value < SETUP_SHORT_SCREEN_DP
        androidx.compose.runtime.CompositionLocalProvider(LocalSetupCompact provides shortScreen) {
        Column(Modifier.align(Alignment.TopCenter).widthIn(max = if (wideScreen) SETUP_WIDE_MAX_DP.dp else SETUP_MAX_DP.dp).fillMaxSize()
            .padding(horizontal = FolioSpace.XXL.dp)) {
            // Top bar: back and skip
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                if (index > 0) Row(Modifier.clip(RoundedCornerShape(FolioRadius.CONTROL.dp)).clickable { back() }.padding(FolioSpace.SMALL.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.ChevronLeft, null, tint = LocalAccent.current.ink, modifier = Modifier.size(26.dp).mirroredForRtl())
                    Text(stringResource(R.string.back), color = LocalAccent.current.ink, fontSize = FolioType.BODY.sp)
                }
                Spacer(Modifier.weight(1f))
                // Setup is optional: Home works without it, and everything is in Settings.
                if (page.key != "done" && page.key !in SimpleSetupPages.all) Text(stringResource(R.string.skip), color = LocalAccent.current.ink, fontSize = FolioType.BODY.sp,
                    modifier = Modifier.clip(RoundedCornerShape(FolioRadius.CONTROL.dp)).clickable { finish() }.padding(FolioSpace.COMPACT.dp).testTag("onboarding-skip"))
            }
            AnimatedContent(index, Modifier.weight(1f), label = "onboarding page",
                transitionSpec = {
                    if (reduceMotion) return@AnimatedContent fadeIn() togetherWith fadeOut()
                    val forward = targetState > initialState
                    (slideInHorizontally { if (forward) it / 4 else -it / 4 } + fadeIn()) togetherWith
                        (slideOutHorizontally { if (forward) -it / 4 else it / 4 } + fadeOut())
                }) { i ->
                val p = all[i]
                // With big text the apps page keeps its picker in view: a smaller icon and tighter spacing above it.
                val compactHead = p.key == "apps" && LocalDensity.current.fontScale > 1.3f
                val appIcon = if (p.appIcon) remember { folioIconBitmap(context) } else null
                // The Simple branch's pages are one question each, with no symbol on top (the Lab's journey 0).
                val simplePage = p.key in SimpleSetupPages.all
                val hasRest = p.uses.isNotEmpty() || p.onAction != null || p.key in SETUP_PAGES_WITH_CONTENT || simplePage
                BoxWithConstraints(Modifier.fillMaxSize()) {
                val room = setupRoom(maxWidth.value, maxHeight.value, hasRest)
                // The first look to try: a wide, short screen goes sideways; otherwise the page measures (below) and takes the first look that fits.
                val start = if (compactHead) SetupRoom.SHORT else SetupRoom.TALL
                val head: @Composable ColumnScope.(SetupRoom) -> Unit = { look ->
                    val headSize = look.headDp.dp
                    val tight = look != SetupRoom.TALL
                    if (look == SetupRoom.TALL || look == SetupRoom.SHORT || look == SetupRoom.SIDE)
                        Spacer(Modifier.height(if (tight) FolioSpace.MEDIUM.dp else FolioSpace.HUGE.dp)) else Spacer(Modifier.height(FolioSpace.SMALL.dp))
                    if (headSize.value == 0f) Unit
                    else if (appIcon != null) androidx.compose.foundation.Image(appIcon, null, Modifier.size(headSize).clip(RoundedCornerShape(22.dp)))
                    else if (!simplePage) Box(Modifier.size(headSize).clip(RoundedCornerShape(FolioRadius.PANEL.dp)).background(Color(p.color)), contentAlignment = Alignment.Center) {
                        Icon(p.icon, null, tint = Color.White, modifier = Modifier.size(headSize * 7 / 12))
                    }
                    // 200% is the largest size Android's own Settings offers; past it (adb can set 300%) a word like "Welcome"
                    // is wider than the screen and broke in the middle, so the headline stops growing there (the body keeps scaling).
                    // The barest look also sets the title at the size of a sheet's title, so a short question takes one line.
                    val titleSp = when (look) { SetupRoom.BARE -> 22; SetupRoom.TINY -> 26; else -> 34 }
                    Text(p.title, color = Color.White, fontSize = cappedSp(titleSp, HEADLINE_TEXT_CAP), fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center, lineHeight = cappedSp(titleSp + 6, HEADLINE_TEXT_CAP),
                        modifier = Modifier.padding(top = if (simplePage || headSize.value == 0f) 0.dp else if (tight) FolioSpace.MEDIUM.dp else FolioSpace.XXL.dp))
                    if (look != SetupRoom.BARE && (!simplePage || p.body.isNotEmpty())) Text(p.body, color = Color.White.copy(alpha = .7f), fontSize = FolioType.BODY.sp, textAlign = TextAlign.Center, lineHeight = 23.sp,
                        modifier = Modifier.padding(top = FolioSpace.MEDIUM.dp))
                }
                val rest: @Composable ColumnScope.() -> Unit = {
                    if (p.uses.isNotEmpty()) SheetGroup(Modifier.padding(top = FolioSpace.XXL.dp)) {
                        p.uses.forEachIndexed { n, use ->
                            if (n > 0) MenuDivider()
                            Row(Modifier.fillMaxWidth().padding(horizontal = FolioSpace.LARGE.dp, vertical = FolioSpace.MEDIUM.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.Check, null, tint = Color(p.color), modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(10.dp))
                                Text(use, color = Color.White, fontSize = FolioType.SUBHEAD.sp)
                            }
                        }
                    }
                    if (p.key == "done") {
                        val tips = listOf(
                            Icons.Rounded.TouchApp to context.getString(R.string.onboarding_tip_hold_app),
                            Icons.Rounded.Search to context.getString(R.string.swipe_down_on_home_for_spotlight),
                            Icons.Rounded.Settings to context.getString(R.string.onboarding_tip_settings),
                            Icons.Rounded.SwipeUp to context.getString(
                                if (NavigationTip.of(remember(tick) { gestureNavigation(context) }) == NavigationTip.GESTURES) R.string.onboarding_tip_nav_gestures
                                else R.string.onboarding_tip_nav_buttons),
                        )
                        SheetGroup(Modifier.padding(top = FolioSpace.XL.dp)) {
                            tips.forEachIndexed { n, (icon, tip) ->
                                if (n > 0) MenuDivider()
                                Row(Modifier.fillMaxWidth().padding(horizontal = FolioSpace.LARGE.dp, vertical = FolioSpace.MEDIUM.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(icon, null, tint = LocalAccent.current.ink, modifier = Modifier.size(22.dp))
                                    Spacer(Modifier.width(12.dp))
                                    Text(tip, color = Color.White, fontSize = FolioType.SUBHEAD.sp)
                                }
                            }
                        }
                    }
                    if (p.key == "feel" && state != null && model != null) StartingPointPage(state, model, tick, onShadeSetup,
                        replay = SetupReplay.active, onKeep = { finish() }, onSimple = if (simpleOpen) ({ startSimple() }) else null)
                    if (p.key == SimpleSetupPages.STYLE && state != null) SimpleSetupStyle(state, simpleChoices)
                    if (p.key == SimpleSetupPages.APPS && state != null) SimpleSetupApps(state, simpleChoices)
                    if (p.key == SimpleSetupPages.READY && state != null) SimpleSetupReady(state, simpleChoices, tick)
                    if (p.key == "apps") HomeAppsPage(homeApps, picked, state?.dock.orEmpty().filterNotNull().toSet()) { id -> pickedIds = (if (id in picked) picked - id else picked + id).toList() }
                    // Already set up in Nova or another Folio: bring that layout instead of picking (Nova and Microsoft Launcher ask
                    // this first). Setup moves on without applying the picks, and the restore's own review opens above it.
                    if (p.key == "apps") BringLayout(onNova = { go(index + 1); onImportNova() }, onRestore = { go(index + 1); onRestoreBackup() })
                    if (p.key == "search" && state != null && model != null) SearchChoicePage(state.googleSearch, model::setGoogleSearch)
                    if (p.key == "done") FinishSettingUp(tick, systemWallpaper, onWallpaper, onShadeSetup, ::open)
                    if (p.key == "done") MoreYouCanDo(optionalAccess, ::open,
                        onOpenBridge = { finish(); onOpenBridge() }, onOpenSettings = { page -> finish(); onOpenSettings(page) })
                    if (done && p.onAction != null) Row(Modifier.padding(top = FolioSpace.XL.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.CheckCircle, null, tint = FolioColors.Green)
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.all_set), color = FolioColors.Green, fontSize = FolioType.CALLOUT.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                val sideViewport = constraints.maxHeight
                if (room == SetupRoom.SIDE) Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(FolioSpace.XXL.dp)) {
                    // Sideways: what the page asks on the left, its choices on the right, like Android's own setup in landscape.
                    // The left side gives way like a stacked page (symbol, then the note) rather than running off the bottom.
                    Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                        Column(Modifier.fadingVerticalScroll()) {
                            SetupPageFit(sideViewport, listOf(SetupRoom.SIDE, SetupRoom.TINY, SetupRoom.BARE),
                                head = { look -> Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) { head(look) } },
                                rest = {})
                        }
                    }
                    Column(Modifier.weight(1.2f).fillMaxHeight().fadingVerticalScroll().padding(bottom = FolioSpace.MEDIUM.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) { rest() }
                } else {
                    val viewport = constraints.maxHeight
                    Column(Modifier.fillMaxSize().fadingVerticalScroll()) {
                        SetupPageFit(viewport, SetupRoom.fitOrder.dropWhile { it != start }.ifEmpty { listOf(SetupRoom.BARE) },
                            head = { look -> Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) { head(look) } },
                            rest = { Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) { rest() } })
                    }
                }
                }
            }
            // Bottom: primary action (or Continue once done), Not Now, and progress dots.
            val primary = when {
                // A phone that is set up some other way (the person's own mix) keeps it: nothing is applied until a choice is tapped.
                page.key == "feel" && state != null -> state.startingPoint()?.let { context.getString(R.string.use_starting_point, context.getString(it.label)) }
                    ?: context.getString(R.string.onboarding_keep_things_as_they_are)
                page.onAction != null && !done -> page.action ?: context.getString(R.string.continue_button)
                page.key == "done" -> page.action ?: context.getString(R.string.get_started)
                page.key == SimpleSetupPages.READY -> context.getString(R.string.get_started)
                else -> context.getString(R.string.continue_button)
            }
            Box(Modifier.align(Alignment.CenterHorizontally).widthIn(max = SETUP_MAX_DP.dp).fillMaxWidth().heightIn(min = if (shortScreen) FolioTouch.MIN.dp else 52.dp).clip(RoundedCornerShape(FolioRadius.CARD.dp)).background(LocalAccent.current.fill)
                .clickable {
                    when {
                        page.key == "done" -> finish()
                        page.key == SimpleSetupPages.READY -> finishSimple()
                        page.key == "apps" -> { if (state != null && model != null) applyHomePicks(model, homeApps, picked, firstRun = !SetupReplay.active); go(index + 1) }
                        page.onAction != null && !done -> page.onAction.invoke()
                        else -> go(index + 1)
                    }
                }.semantics { contentDescription = primary }.testTag("onboarding-primary"), contentAlignment = Alignment.Center) {
                Text(primary, color = Color.White, fontSize = FolioType.BODY.sp, fontWeight = FontWeight.SemiBold)
            }
            val bottomLink = (page.optional && !done) || page.key == "welcome"
            if (bottomLink || !shortScreen) Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                if (page.optional && !done) Text(if (page.key == "home") context.getString(R.string.try_folio_first) else context.getString(R.string.set_up_later_in_settings), color = LocalAccent.current.ink, fontSize = FolioType.BODY.sp, textAlign = TextAlign.Center,
                    modifier = Modifier.clip(RoundedCornerShape(FolioRadius.CONTROL.dp)).clickable { go(index + 1) }.padding(FolioSpace.COMPACT.dp).testTag("onboarding-not-now"))
                else if (page.key == "welcome") Text(stringResource(R.string.use_folio_now), color = LocalAccent.current.ink, fontSize = FolioType.BODY.sp, textAlign = TextAlign.Center,
                    modifier = Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(FolioRadius.CONTROL.dp)).clickable(role = Role.Button) { useFolioNow() }.padding(FolioSpace.COMPACT.dp).wrapContentHeight(Alignment.CenterVertically).testTag("onboarding-use-now"))
            }
            // A short screen keeps its room for the page: Back at the top already says you are partway through.
            if (!shortScreen) Row(Modifier.fillMaxWidth().padding(bottom = FolioSpace.LARGE.dp), horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically) {
                all.indices.forEach { n ->
                    Box(Modifier.padding(3.dp).size(if (n == index) 8.dp else 6.dp).clip(CircleShape)
                        .background(Color.White.copy(alpha = if (n == index) 1f else .3f)))
                }
            }
            else Spacer(Modifier.height(FolioSpace.SMALL.dp))
        }
        }
    }
}

/**
 * How much of a setup page its top (symbol, title, line under it) can take, from the room the page has (McCal, 25 Dec 2026: on
 * a sideways phone and a Flip's cover screen the 96 dp symbol and Continue left the choices hidden behind the button). TALL is
 * the full look; SHORT a smaller symbol; TINY none; SIDE puts the top beside the choices on a wide, short screen.
 */
/** A short screen (a sideways phone, a cover screen): setup's choice cards and the space above them tighten. */
internal val LocalSetupCompact = androidx.compose.runtime.staticCompositionLocalOf { false }

internal enum class SetupRoom(val headDp: Int) {
    TALL(96), SHORT(56), TINY(0),
    /** No symbol and no note under the title: a cover screen, where the choices come first. */
    BARE(0),
    SIDE(56);
    companion object { /** Looks a one-column page tries, largest first, until one fits its screen. */ val fitOrder = listOf(TALL, SHORT, TINY, BARE) }
}

/**
 * A setup page in one column: measures its content once, then the top at each look in [looks] until the two fit [viewportPx], and
 * draws that one (if none fits, the page scrolls and keeps the fullest look whose top takes at most half the screen). Measured, so it follows the real text size and translation.
 */
@Composable
internal fun SetupPageFit(viewportPx: Int, looks: List<SetupRoom>, head: @Composable (SetupRoom) -> Unit, rest: @Composable () -> Unit) {
    androidx.compose.ui.layout.SubcomposeLayout(Modifier.fillMaxWidth()) { c ->
        val loose = androidx.compose.ui.unit.Constraints(maxWidth = c.maxWidth)
        val restPlaced = subcompose("rest", rest).map { it.measure(loose) }
        val restHeight = restPlaced.sumOf { it.height }
        // Each look is composed once a pass (a slot can't be composed twice), and measured from that.
        val measured = HashMap<SetupRoom, List<androidx.compose.ui.layout.Placeable>>()
        fun placed(look: SetupRoom) = measured.getOrPut(look) { subcompose(look, { head(look) }).map { it.measure(loose) } }
        fun headHeight(look: SetupRoom) = placed(look).sumOf { it.height }
        // The first look that fits. A page too long for any of them scrolls anyway, so it keeps the fullest look whose top
        // takes at most half the screen (its content still starts on screen), and the barest one past that.
        val chosen = looks.firstOrNull { headHeight(it) + restHeight <= viewportPx }
            ?: looks.firstOrNull { headHeight(it) * 2 <= viewportPx } ?: looks.last()
        val headPlaced = placed(chosen)
        val headHeight = headPlaced.sumOf { it.height }
        layout(c.maxWidth, headHeight + restHeight) {
            var y = 0
            headPlaced.forEach { it.place(0, y); y += it.height }
            restPlaced.forEach { it.place(0, y); y += it.height }
        }
    }
}

/** The top's height at each size: spacing above, symbol, gap, a two-line title and a two-line note. */
internal fun setupHeadDp(room: SetupRoom): Float {
    val icon = room.headDp.toFloat()
    val above = if (room == SetupRoom.TALL) FolioSpace.HUGE else FolioSpace.MEDIUM
    val gap = if (icon == 0f) 0 else if (room == SetupRoom.TALL) FolioSpace.XXL else FolioSpace.MEDIUM
    val note = if (room == SetupRoom.BARE) 0f else FolioSpace.MEDIUM + SETUP_NOTE_LINES_DP
    return above + icon + gap + SETUP_TITLE_LINES_DP + note
}

/** The biggest top that leaves the page's choices at least as much room as the top itself; two columns where it is wide enough. */
internal fun setupRoom(widthDp: Float, heightDp: Float, hasContent: Boolean): SetupRoom {
    fun fits(room: SetupRoom) = setupHeadDp(room) * 2 <= heightDp
    return when {
        fits(SetupRoom.TALL) -> SetupRoom.TALL
        hasContent && widthDp >= SETUP_SIDE_MIN_WIDTH_DP -> SetupRoom.SIDE
        fits(SetupRoom.SHORT) || (!hasContent && setupHeadDp(SetupRoom.SHORT) <= heightDp) -> SetupRoom.SHORT
        else -> SetupRoom.TINY
    }
}

/** Pages with choices or a list under the title. */
private val SETUP_PAGES_WITH_CONTENT = setOf("feel", "apps", "search", "done")
private const val SETUP_TITLE_LINES_DP = 80f
private const val SETUP_NOTE_LINES_DP = 46f
/** Two columns of at least 260 dp and the gap between them. */
internal const val SETUP_SIDE_MIN_WIDTH_DP = 260f * 2 + FolioSpace.XXL
internal const val SETUP_MAX_DP = 560
private const val SETUP_WIDE_MAX_DP = 880
/** Below this a screen is short (a sideways phone, a cover screen): no empty row under the button. */
private const val SETUP_SHORT_SCREEN_DP = 520f

private const val STEP = "onboardingStep"
private const val STEP_KEY = "onboardingPage"

/** The pages in the order setup shows them, so a saved page that is no longer in the list can be placed among the ones that are. */
// "nav" and "adv" were pages until 25 Dec 2026; they stay here so a setup saved on one of them resumes at the page after it.
private val RETIRED_SETUP_PAGES = setOf("nav", "adv")
internal val ONBOARDING_ORDER = listOf("welcome", "feel", "apps", "nav", "search", "home", "adv", "done")

/**
 * The page setup resumes on, from the page key saved the last time. Making Folio your Home takes the "home" page out of the list
 * (it is done) and Android restarts Folio as the Home app, so the saved "home" is no longer there: setup carries on at the page after
 * it, not back at Welcome. Any other page that is gone, or a key an older Folio saved, starts again at the first page as before.
 */
internal fun onboardingResumeIndex(savedKey: String?, keys: List<String>): Int {
    if (savedKey == null) return 0
    keys.indexOf(savedKey).takeIf { it >= 0 }?.let { return it }
    // Make Folio Your Home drops out once it is done; navigation and Advanced stopped being pages (25 Dec 2026).
    if (savedKey != "home" && savedKey !in RETIRED_SETUP_PAGES) return 0
    val after = ONBOARDING_ORDER.indexOf(savedKey)
    return keys.indexOfFirst { ONBOARDING_ORDER.indexOf(it) > after }.takeIf { it >= 0 } ?: keys.lastIndex.coerceAtLeast(0)
}

/**
 * Where are you coming from: iPhone or Android, each with a picture of what it sets, then how you get around. "Not sure?"
 * shows both pictures side by side. Nothing here is locked in: it is a first set of ordinary settings, changed later in Settings.
 */
@Composable
private fun StartingPointPage(state: LauncherState, model: LauncherModel, tick: Int, onShadeSetup: () -> Unit, replay: Boolean, onKeep: () -> Unit,
    onSimple: (() -> Unit)? = null) {
    val context = LocalContext.current
    // Null on a phone set up some other way: nothing is selected until the person taps one, so setup can't pretend it knows.
    val chosen = state.startingPoint()
    var both by remember { mutableStateOf(false) }
    // Navigation is a row here for both starting points (it was a page of its own for Android); Android opens it, since the
    // Android starting point is where people come from with their own way of moving around.
    var navOpen by remember(chosen == StartingPoint.ANDROID) { mutableStateOf(chosen == StartingPoint.ANDROID) }
    val gestures = remember(tick) { gestureNavigation(context) }
    if (both) {
        Row(Modifier.fillMaxWidth().padding(top = FolioSpace.XL.dp), horizontalArrangement = Arrangement.spacedBy(FolioSpace.LARGE.dp)) {
            StartingPoint.entries.forEach { point ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    StartingPointPreview(point, Modifier.fillMaxWidth(.8f))
                    Text(stringResource(point.label), color = Color.White, fontSize = FolioType.SUBHEAD.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = FolioSpace.SMALL.dp))
                    IosChip(selected = chosen == point, onClick = { model.setStartingPoint(point); both = false },
                        label = { Text(stringResource(R.string.use_starting_point, stringResource(point.label))) },
                        modifier = Modifier.padding(top = FolioSpace.SMALL.dp).testTag("starting-use-${point.name.lowercase()}"))
                }
            }
        }
    } else {
        Column(Modifier.fillMaxWidth().padding(top = FolioSpace.XL.dp), verticalArrangement = Arrangement.spacedBy(FolioSpace.COMPACT.dp)) {
            StartingPoint.entries.forEach { point ->
                val selected = chosen == point
                val fill by selectColor(selected, Color.White.copy(alpha = .14f), Color.White.copy(alpha = .07f))
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(FolioRadius.CARD.dp))
                    .background(fill)
                    .selectable(selected = selected, role = Role.RadioButton, onClick = { model.setStartingPoint(point) })
                    .padding(FolioSpace.MEDIUM.dp).testTag("starting-${point.name.lowercase()}"), verticalAlignment = Alignment.CenterVertically) {
                    StartingPointPreview(point, Modifier.width(44.dp))
                    Column(Modifier.weight(1f).padding(horizontal = FolioSpace.MEDIUM.dp)) {
                        Text(stringResource(point.label), color = Color.White, fontSize = FolioType.BODY.sp, fontWeight = FontWeight.SemiBold)
                        Text(stringResource(point.detail), color = Color.White.copy(alpha = .7f), fontSize = FolioType.SUBHEAD.sp)
                    }
                    SelectMark(selected, Color.White.copy(alpha = .4f))
                }
            }
        }
        run {
        // How you get around. Folio follows what Android is set to; these are only optional extras.
        Row(Modifier.fillMaxWidth().padding(top = FolioSpace.COMPACT.dp).clip(RoundedCornerShape(FolioRadius.CARD.dp)).background(Color.White.copy(alpha = .07f))
            .clickable { navOpen = !navOpen }.padding(FolioSpace.MEDIUM.dp).testTag("starting-navigation"), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.navigation_row), color = Color.White, fontSize = FolioType.BODY.sp)
                Text(stringResource(R.string.navigation_follows, stringResource(if (gestures) R.string.navigation_gestures else R.string.navigation_buttons)),
                    color = Color.White.copy(alpha = .7f), fontSize = FolioType.SUBHEAD.sp)
            }
            Icon(if (navOpen) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = Color.White.copy(alpha = .7f))
        }
        if (navOpen) {
            Row(Modifier.fillMaxWidth().padding(top = FolioSpace.SMALL.dp), horizontalArrangement = Arrangement.spacedBy(FolioSpace.SMALL.dp)) {
                IosChip(selected = true, onClick = { navOpen = false }, label = { Text(stringResource(R.string.navigation_keep)) }, modifier = Modifier.weight(1f))
                IosChip(selected = state.buttonBar, onClick = { model.setButtonBar(true); if (!SystemShadeAccessibilityService.isConnected()) onShadeSetup() },
                    label = { Text(stringResource(R.string.navigation_big_buttons)) }, modifier = Modifier.weight(1f))
                IosChip(selected = false, onClick = { runCatching { context.startActivity(Intent(android.provider.Settings.ACTION_DISPLAY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } },
                    label = { Text(stringResource(R.string.navigation_android_settings)) }, modifier = Modifier.weight(1f))
            }
            Text(stringResource(R.string.navigation_note), color = Color.White.copy(alpha = .7f), fontSize = FolioType.FOOTNOTE.sp, modifier = Modifier.padding(top = FolioSpace.SMALL.dp))
        }
        }
    }
    Text(stringResource(if (both) R.string.starting_back else R.string.starting_show_both), color = LocalAccent.current.ink, fontSize = FolioType.BODY.sp,
        modifier = Modifier.padding(top = FolioSpace.LARGE.dp).clip(RoundedCornerShape(FolioRadius.CONTROL.dp)).clickable { both = !both }.padding(FolioSpace.COMPACT.dp).testTag("starting-both"))
    // Simple Mode, quietly, for whoever is setting the phone up for someone else (only where its gate is open).
    onSimple?.let { SimpleSetupRow(it) }
    if (replay) Text(stringResource(R.string.onboarding_keep_things_as_they_are), color = LocalAccent.current.ink, fontSize = FolioType.BODY.sp,
        modifier = Modifier.padding(top = FolioSpace.SMALL.dp).clip(RoundedCornerShape(FolioRadius.CONTROL.dp)).clickable(onClick = onKeep).padding(FolioSpace.COMPACT.dp).testTag("starting-keep"))
}

/**
 * What setup used to ask on pages of its own, now offered when it is done and asked again where it is used: notification
 * access for the island and the accessibility service for the pull-down panels, only while they are still off, and the
 * wallpaper. Nothing is blocked on any of it.
 */
@Composable
private fun FinishSettingUp(tick: Int, systemWallpaper: Boolean, onWallpaper: (Boolean) -> Unit, onShadeSetup: () -> Unit, open: (Intent?) -> Unit) {
    val context = LocalContext.current
    val notifications = remember(tick) { IslandListenerService.hasAccess(context) }
    val panels = remember(tick) { SystemShadeAccessibilityService.isConnected() }
    val total = 2
    val done = listOf(notifications, panels).count { it }
    Row(Modifier.fillMaxWidth().padding(top = FolioSpace.XL.dp, bottom = FolioSpace.SMALL.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.finish_setting_up), Modifier.weight(1f), color = Color.White.copy(alpha = .7f), fontSize = FolioType.SUBHEAD.sp)
        // The same count the Home card and Settings show, so finishing a step moves one number everywhere.
        Text(stringResource(R.string.text_1_d_of_2_d_done, done, total), color = if (done == total) FolioColors.Green else Color.White.copy(alpha = .7f),
            fontSize = FolioType.SUBHEAD.sp, modifier = Modifier.testTag("finish-progress"))
    }
    SheetGroup {
        FinishRow(Icons.Rounded.Notifications, stringResource(R.string.notifications_title), stringResource(R.string.finish_notifications_detail), "finish-notifications", notifications) { open(IslandListenerService.accessSettingsIntent(context)) }
        MenuDivider()
        FinishRow(Icons.Rounded.SwipeDown, stringResource(R.string.pull_down_for_more), stringResource(R.string.finish_panels_detail), "finish-panels", panels) { onShadeSetup() }
        MenuDivider()
        Row(Modifier.fillMaxWidth().padding(horizontal = FolioSpace.LARGE.dp, vertical = FolioSpace.SMALL.dp), horizontalArrangement = Arrangement.spacedBy(FolioSpace.COMPACT.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Wallpaper, null, tint = LocalAccent.current.ink, modifier = Modifier.size(22.dp))
            IosChip(selected = systemWallpaper, onClick = { onWallpaper(true) }, label = { Text(stringResource(R.string.my_wallpaper)) }, modifier = Modifier.weight(1f))
            IosChip(selected = !systemWallpaper, onClick = { onWallpaper(false) }, label = { Text(stringResource(R.string.folio_dunes)) }, modifier = Modifier.weight(1f))
        }
    }
    // Android 13 and later may refuse notification access to a copy installed from a browser or a file until it's allowed
    // once in App Info. The panels row needs no note here: its own dialog already explains it.
    val restricted = remember { AndroidSettingsHelp.restrictedSettingsApply(context) }
    if (!notifications && restricted) {
        CardNote(stringResource(R.string.restricted_settings_help), Modifier.padding(top = FolioSpace.SMALL.dp).testTag("finish-restricted"))
        SheetGroup { IosActionRow(stringResource(R.string.app_info), "finish-app-info") { open(appDetailsIntent(context)) } }
    }
}

@Composable
private fun FinishRow(icon: ImageVector, title: String, detail: String, tag: String, done: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).then(if (done) Modifier else Modifier.clickable(onClick = onClick))
        .padding(horizontal = FolioSpace.LARGE.dp, vertical = FolioSpace.SMALL.dp).testTag(tag), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = LocalAccent.current.ink, modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f).padding(horizontal = FolioSpace.MEDIUM.dp)) {
            Text(title, color = Color.White, fontSize = FolioType.SUBHEAD.sp)
            Text(detail, color = Color.White.copy(alpha = .7f), fontSize = FolioType.FOOTNOTE.sp)
        }
        // A finished step keeps its place with a tick (so the list never reshuffles under a finger); the rest say Set Up.
        if (done) Icon(Icons.Rounded.CheckCircle, stringResource(R.string.all_set), tint = FolioColors.Green)
        else Text(stringResource(R.string.set_up), color = LocalAccent.current.ink, fontSize = FolioType.SUBHEAD.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** On the Home apps page: bring a layout from Nova or a Folio backup instead of picking apps. Both show a review before Home changes. */
@Composable
private fun BringLayout(onNova: () -> Unit, onRestore: () -> Unit) {
    Text(stringResource(R.string.setup_bring_layout_header), Modifier.fillMaxWidth().padding(top = FolioSpace.XL.dp, bottom = FolioSpace.SMALL.dp),
        color = Color.White.copy(alpha = .7f), fontSize = FolioType.SUBHEAD.sp)
    SheetGroup {
        MoreRow(Icons.Rounded.Restore, stringResource(R.string.restore_from_backup), stringResource(R.string.setup_bring_layout_detail), "setup-restore", onRestore)
        MenuDivider()
        MoreRow(Icons.Rounded.MoveDown, stringResource(R.string.import_from_nova_launcher), stringResource(R.string.setup_bring_layout_detail), "setup-nova", onNova)
    }
}

/**
 * Under Finish setting up on the last page: the optional rest, each opening where it lives (McCal, 25 Dec 2026). Not counted
 * in Finish setting up, since none of it is needed: System Bridge only where Shizuku or root is found (it was a setup page),
 * the Market where it is open (Folio stays bare and extras are added from there), the cover screen on a phone that folds, and
 * Android's text size, which Folio follows.
 */
@Composable
private fun MoreYouCanDo(found: List<OptionalAccess>, open: (Intent?) -> Unit, onOpenBridge: () -> Unit, onOpenSettings: (CustomizationPage) -> Unit) {
    val context = LocalContext.current
    val market = remember { MarketAccess.isOpen(context) }
    val folds = rememberPhoneFolds()
    val textPercent = (LocalDensity.current.fontScale * 100).roundToInt()
    Text(stringResource(R.string.setup_more_header), Modifier.fillMaxWidth().padding(top = FolioSpace.XL.dp, bottom = FolioSpace.SMALL.dp),
        color = Color.White.copy(alpha = .7f), fontSize = FolioType.SUBHEAD.sp)
    SheetGroup {
        if (market) {
            MoreRow(Icons.Rounded.Storefront, stringResource(R.string.market), stringResource(R.string.setup_more_market_detail), "more-market") { onOpenSettings(CustomizationPage.MARKET) }
            MenuDivider()
        }
        if (folds) {
            MoreRow(Icons.Rounded.Devices, stringResource(R.string.fold_displays), stringResource(R.string.setup_more_cover_detail), "more-cover") { onOpenSettings(CustomizationPage.FOLD) }
            MenuDivider()
        }
        if (found.isNotEmpty()) {
            val lead = stringResource(when {
                found.size > 1 -> R.string.onboarding_adv_found_both
                found.first() == OptionalAccess.SHIZUKU -> R.string.onboarding_adv_found_shizuku
                else -> R.string.onboarding_adv_found_root
            }) + " " + stringResource(R.string.onboarding_adv_lead_rest)
            MoreRow(Icons.Rounded.Tune, stringResource(R.string.system_bridge), lead, "onboarding-open-bridge", onOpenBridge)
            MenuDivider()
        }
        MoreRow(Icons.Rounded.TextFields, stringResource(R.string.setup_more_text_title), stringResource(R.string.setup_more_text_detail, textPercent), "more-text") {
            // Android 13's Display size and text page where there is one, the display settings otherwise. Tried rather than
            // looked up: Folio declares no package query for it, so a lookup could miss it on Android 11 and later.
            runCatching { context.startActivity(Intent("android.settings.TEXT_READING_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                .onFailure { open(Intent(android.provider.Settings.ACTION_DISPLAY_SETTINGS)) }
        }
    }
}

/** A row that opens something, with Open where Finish setting up's rows say Set Up. */
@Composable
private fun MoreRow(icon: ImageVector, title: String, detail: String, tag: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClick = onClick)
        .padding(horizontal = FolioSpace.LARGE.dp, vertical = FolioSpace.SMALL.dp).testTag(tag), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = LocalAccent.current.ink, modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f).padding(horizontal = FolioSpace.MEDIUM.dp)) {
            Text(title, color = Color.White, fontSize = FolioType.SUBHEAD.sp)
            Text(detail, color = Color.White.copy(alpha = .7f), fontSize = FolioType.FOOTNOTE.sp)
        }
        Text(stringResource(R.string.open), color = LocalAccent.current.ink, fontSize = FolioType.SUBHEAD.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** What setup was opened for: the first run, or a replay from Settings or What to Test on a phone that is already set up. */
internal object SetupReplay { var active by androidx.compose.runtime.mutableStateOf(false) }


/**
 * What the Search button on Home opens, asked only when the Google app is on the phone (McCal, 25 Dec 2026). The pill opened
 * Google for everyone who never found the switch in Search & App Library; now the choice is made at setup and applies at once.
 */
@Composable
private fun SearchChoicePage(google: Boolean, onGoogle: (Boolean) -> Unit) {
    val compact = LocalSetupCompact.current
    Column(Modifier.fillMaxWidth().padding(top = if (compact) FolioSpace.MEDIUM.dp else FolioSpace.XL.dp),
        verticalArrangement = Arrangement.spacedBy(if (compact) FolioSpace.SMALL.dp else FolioSpace.COMPACT.dp)) {
        SetupChoiceRow(stringResource(R.string.spotlight), stringResource(R.string.onboarding_search_spotlight_detail), !google, "search-choice-spotlight") { onGoogle(false) }
        SetupChoiceRow(stringResource(R.string.onboarding_search_google_title), stringResource(R.string.onboarding_search_google_detail), google, "search-choice-google") { onGoogle(true) }
    }
}

/** One choice on a setup page: a card that reads as a radio button, with its title, a line under it, and a check when picked. */
@Composable
private fun SetupChoiceRow(title: String, detail: String, selected: Boolean, tag: String, onClick: () -> Unit) {
    val fill by selectColor(selected, Color.White.copy(alpha = .14f), Color.White.copy(alpha = .07f))
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(FolioRadius.CARD.dp))
        .background(fill)
        .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
        .padding(horizontal = FolioSpace.MEDIUM.dp, vertical = if (LocalSetupCompact.current) FolioSpace.SMALL.dp else FolioSpace.MEDIUM.dp)
        .testTag(tag), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = FolioType.BODY.sp, fontWeight = FontWeight.SemiBold)
            Text(detail, color = Color.White.copy(alpha = .7f), fontSize = FolioType.SUBHEAD.sp)
        }
        SelectMark(selected, Color.White.copy(alpha = .4f))
    }
}

