@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.mccal.folio

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.shape.CircleShape
import kotlin.math.roundToInt

/** Incremented to focus the All apps search field (e.g. after a middle swipe-down on Home). */
internal val librarySearchFocusRequests = mutableIntStateOf(0)

@Composable
internal fun AppLibrary(
    state: LauncherState, query: String, onQuery: (String) -> Unit,
    onLaunch: (AppEntry) -> Unit, onPin: (String, Boolean) -> Unit, onActions: (AppEntry) -> Unit,
    modifier: Modifier = Modifier, editing: Boolean = false,
    drag: HomeDragState? = null, page: Int? = null,
    onLaunchFrom: (AppEntry, android.graphics.Rect?) -> Unit = { app, _ -> onLaunch(app) },
    onTurnOnWork: (Long) -> Unit = {},
    /** Lists the phone's apps again, for the Retry under "Apps could not be loaded". */
    onRetryApps: () -> Unit = {},
    /** Held by Home so a fold or an unfold, which builds this again for the other layout, keeps the place (LibraryPlace). */
    place: LibraryPlace? = null,
    /**
     * Where the panel's left edge stops in the window, in px, read as the library is placed. Home slides the library in and out,
     * stretches it past the last page and eases it back for Back, so where it is drawn is not where it stays: the panes are split
     * on the fold from here. Null: from where it is drawn.
     */
    restLeft: (() -> Float)? = null,
) {
    val ownPlace = remember { LibraryPlace() }
    val kept = place ?: ownPlace
    val appOptionsLabel = stringResource(R.string.app_options)
    val glass = !editing
    val solid = LocalSolidGlass.current
    // Liquid Glass makes the panel clear glass, so its text sits on the wallpaper and takes Home's text color, as Home's labels do.
    val liquid = if (glass) liquidGlassFill(LiquidSurface.LIBRARY) else null
    // Without it, a solid panel (Reduce Transparency) picks the ink that reads on its own color.
    val palette = LocalDuoPalette.current.let { if (glass && solid && liquid == null) libraryPanelPalette(it) else it }
    val homeInk = LocalHomeInk.current
    val ink = if (glass) (if (liquid != null) homeInk.primary else palette.ink) else MaterialTheme.colorScheme.onSurface
    val pinned = remember(state.homeSlots, state.leadingSlots) {
        (state.homeSlots.asSequence() + state.leadingSlots.asSequence()).filterNotNull().toSet()
    }
    // Only a work profile gets the Work switch; clones (Dual Messenger) stay in the main list beside their originals.
    val hasWork = state.profiles.any { it.isWork } || state.apps.any { it.kind == ProfileKind.WORK }
    // With Work turned off in Settings the switch goes away and only personal apps are listed.
    val workSwitch = hasWork && state.libraryWork
    var showWork by kept::work
    val context = androidx.compose.ui.platform.LocalContext.current
    val searchFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    // After a button under the search field, typing carries on where it was.
    val keepTyping: () -> Unit = { runCatching { searchFocus.requestFocus() }; keyboard?.show() }
    val focusRequest = librarySearchFocusRequests.intValue
    LaunchedEffect(focusRequest) {
        if (focusRequest > 0 && !editing) {
            kotlinx.coroutines.delay(280) // let the page settle first
            runCatching { searchFocus.requestFocus(); keyboard?.show() }
        }
    }
    val listState = rememberLazyListState()
    // The Downloading row is in the list only while something downloads. Empty, it had no height but was still the list's first row, so
    // the list counted as scrolled past it and the top edge blurred the first tiles (and the first letter) before anything had moved.
    val downloading = Installs.active.collectAsStateWithLifecycle().value.values.any { it.newApp }
    val selectedProfile = if (showWork) state.profiles.firstOrNull { it.isWork } else state.profiles.firstOrNull { it.isPersonal }
    // The list keeps its place by item, so typing replaced the tiles and left the results scrolled past the web search row.
    // A page resize can compose this during measurement; defer the reset to the next layout pass. The same list and words
    // after a fold (this built again) are not a change, so the place is kept.
    val scrollKey = listOf(showWork, selectedProfile?.available, selectedProfile?.quiet, query)
    LaunchedEffect(scrollKey) {
        if (kept.scrollKey != scrollKey) listState.requestScrollToItem(0)
        kept.scrollKey = scrollKey
    }
    // Leaving the library, for an app or the Home button, clears the search like iOS does; it used to wait there for the next visit.
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val latestQuery by rememberUpdatedState(query)
    DisposableEffect(lifecycle, editing) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP && !editing && latestQuery.isNotEmpty()) onQuery("")
            // The Hidden tile locks again whenever Folio leaves the screen.
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP && kept.category == LibraryCategory.HIDDEN) kept.category = null
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    // Hidden apps stay out of the App Library entirely, like iOS; they're listed (after unlocking) in Settings.
    val visibleApps = remember(state.apps, state.loading, query, showWork, workSwitch, hasWork, state.hiddenApps, editing) {
        val text = query.trim()
        // At a start Home's apps come first; the library waits for all of them rather than show a part as everything.
        // A renamed app answers to both names here, the same as in Spotlight.
        libraryApps(if (state.loading) emptyList() else state.apps, state.hiddenApps, editing) {
            (if (workSwitch) (it.kind == ProfileKind.WORK) == showWork else !(hasWork && it.kind == ProfileKind.WORK)) && appMatches(it, text)
        }
    }
    // The locked Hidden tile's apps ([FeatureGate.LIBRARY_REVAMP]): this profile's hidden apps, only after the phone's lock opens them.
    // None while Folio is being recorded or shared (Private While Recording), as in Settings.
    val recording by PrivateRecording.on.collectAsStateWithLifecycle()
    val hiddenList = remember(state.apps, state.loading, showWork, workSwitch, hasWork, state.hiddenApps, editing, recording) {
        if (editing || recording || state.loading) emptyList()
        else hiddenLibraryApps(state.apps, state.hiddenApps) { if (workSwitch) (it.kind == ProfileKind.WORK) == showWork else !(hasWork && it.kind == ProfileKind.WORK) }
    }
    // iOS-style App Library: category tiles while browsing; the A–Z list for search, hidden and editing.
    var openCategory by kept::category
    // The revamp ([FeatureGate.LIBRARY_REVAMP]): the person's arrangement, Recently Added, folded small categories, A to Z on a tap in
    // search with a letter index, and the two panes of a wide library. Shut, it is today's library.
    val revamp = rememberGateOpen(FeatureGate.LIBRARY_REVAMP)
    val organization = if (revamp) state.libraryOrganization else LibraryOrganization()
    var searchFocused by remember { mutableStateOf(false) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    // The space under the search field, measured, so "wide" follows the library's real width and the split follows the real fold.
    var libraryWidth by remember { mutableStateOf(360.dp) }
    // Where it starts in the window: from where the panel stops ([restLeft]) when Home says, so sliding in, the library is already laid
    // out as it will rest. Measured from where it was drawn, the fold crossed it at another place every frame: it came in as two even
    // halves and rearranged itself into its panes as it stopped.
    var libraryLeft by remember { mutableFloatStateOf(0f) }
    val panel = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
    val hinge = LocalHinge.current
    val split = if (!revamp || editing || !state.libraryCategories) null else with(density) {
        val left = libraryLeft
        val fold = hinge?.takeIf { it.vertical }
        librarySplit(libraryWidth.toPx(), minPane = LIBRARY_PANE_DP.dp.toPx(), gap = FolioSpace.LARGE.dp.toPx(),
            foldStart = fold?.let { it.startPx - left }, foldEnd = fold?.let { it.endPx - left }, foldGutter = LIBRARY_FOLD_GUTTER_DP.dp.toPx())
    }
    val folded = hinge?.vertical == true && split != null && with(density) { hinge.startPx - libraryLeft in 0f..libraryWidth.toPx() }
    // On one list (the cover), a tap in the empty search field shows A to Z in place of the tiles; Cancel or Back brings them back.
    val tappedAz = revamp && searchFocused && split == null && state.libraryCategories && !editing && query.isBlank()
    val browsing = state.libraryCategories && !editing && query.isBlank() && !tappedAz
    val showCancel = revamp && !editing && (searchFocused || query.isNotEmpty())
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val cancel: () -> Unit = { onQuery(""); focusManager.clearFocus(); keyboard?.hide() }
    androidx.activity.compose.BackHandler(enabled = showCancel) { cancel() }
    val cleared by SuggestionsHistory.generation.collectAsStateWithLifecycle()
    LaunchedEffect(recording, hiddenList.isEmpty()) { if ((recording || hiddenList.isEmpty()) && kept.category == LibraryCategory.HIDDEN) kept.category = null }
    val showHiddenTile = revamp && organization.hiddenTile && hiddenList.isNotEmpty()
    val categorized by produceState(emptyMap<LibraryCategory, List<AppEntry>>(), visibleApps, browsing, cleared, revamp, organization, showHiddenTile, hiddenList) {
        if (!browsing) return@produceState
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val pm = context.packageManager
            val byId = visibleApps.associateBy { it.id }
            val suggestions = RecentApps.load(context).mapNotNull(byId::get).take(8)
            val collator = java.text.Collator.getInstance()
            if (revamp) return@withContext organizedTiles(context, visibleApps, suggestions, organization, collator, if (showHiddenTile) hiddenList else emptyList())
            val grouped = visibleApps.groupBy { LibraryCategory.of(pm, (it.iconFrom ?: it).component.packageName) }
                .mapValues { (_, apps) -> apps.sortedWith(compareBy(collator) { it.label }) }
            buildMap {
                if (suggestions.isNotEmpty()) put(LibraryCategory.SUGGESTIONS, suggestions)
                grouped.entries.sortedWith(compareBy({ it.key == LibraryCategory.OTHER }, { -it.value.size })).forEach { put(it.key, it.value) }
            }
        }
    }
    // Search results name their category, the one the person chose if they moved the app.
    val resultLabels by produceState(emptyMap<String, String>(), visibleApps, revamp, query.isNotBlank(), organization) {
        if (!revamp || query.isBlank()) { value = emptyMap(); return@produceState }
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val pm = context.packageManager
            visibleApps.associate { app ->
                val category = LibraryOrganizer.resolve(app.packageName, organization) { LibraryCategory.of(pm, (app.iconFrom ?: app).component.packageName) }
                app.id to LibraryOrganizer.displayName(category, organization) { context.getString(it.title) }
            }
        }
    }
    val groups = remember(visibleApps) {
        visibleApps.groupBy {
            Pinyin.heading(it.label)
        }
    }
    // The index's letters, from the organizer: the same headings the list draws, in the same order.
    val sections = remember(visibleApps) { LibraryOrganizer.indexSections(visibleApps.map { it.label }).map { it.first } }
    // Keep where the list is scrolled, and put it back once there is a list to scroll (the category tiles load a moment
    // after the library is built, and a place past the end of an empty list would be lost).
    val listReady = !browsing || categorized.isNotEmpty()
    LaunchedEffect(listReady) {
        if (!listReady) return@LaunchedEffect
        if (kept.index > 0 || kept.offset > 0) listState.scrollToItem(kept.index, kept.offset)
        snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
            .collect { (index, offset) -> kept.index = index; kept.offset = offset }
    }
    // The A to Z pane of a wide library scrolls on its own and keeps its own place across a fold.
    val azState = rememberLazyListState(kept.azIndex, kept.azOffset)
    LaunchedEffect(azState) {
        snapshotFlow { azState.firstVisibleItemIndex to azState.firstVisibleItemScrollOffset }
            .collect { (index, offset) -> kept.azIndex = index; kept.azOffset = offset }
    }
    // Home clears the place when it leaves the library, but the library stays built beside the last Home page, so both lists
    // stayed where they were scrolled and the next visit opened part-way down. A visit ending sends them to the top. A fold
    // builds this again without a visit ending (the count as it is built is skipped), so the place is still kept then.
    LaunchedEffect(kept, listState, azState) {
        snapshotFlow { kept.visitsEnded }.drop(1).collect { listState.requestScrollToItem(0); azState.requestScrollToItem(0) }
    }
    // Where each tile is, so an open category grows from its own tile ([FeatureGate.LIBRARY_REVAMP]). Read when it opens, not drawn from.
    val tilePlaces = remember { HashMap<LibraryCategory, androidx.compose.ui.layout.LayoutCoordinates>() }
    // Like iOS, a category opens as an expanded folder over the library instead of replacing it.
    openCategory?.takeIf { browsing }?.let { category ->
        CategoryFolder(organization.prefs(category).name ?: stringResource(category.title), categorized[category].orEmpty(), onDismiss = { openCategory = null },
            onLaunch = { openCategory = null; onLaunchFrom(it, null) }, onActions = { openCategory = null; onActions(it) },
            tile = if (revamp) {{ tilePlaces[category] }} else null)
    }
    val row: @Composable (AppEntry, String?, Int) -> Unit = { app, label, lines ->
        LibraryAppRow(app, app.id in pinned, editing, drag, page, ink, appOptionsLabel, label, lines, onPin, onLaunchFrom, onActions)
    }
    val heading: @Composable (String) -> Unit = { letter ->
        Row(Modifier.fillMaxWidth().padding(top = FolioSpace.SMALL.dp, bottom = FolioSpace.SNUG.dp), verticalAlignment = Alignment.CenterVertically) {
            // An opaque small chip prevents text from showing through the sticky letter.
            Box(Modifier.defaultMinSize(minWidth = 32.dp, minHeight = 28.dp).background(
                // On clear Liquid Glass the chip follows the text color: dark under white letters, light under dark ones.
                if (glass) (if (liquid != null) (if (homeInk.dark) Color(0xFFB7CBD3) else Color(0xFF314852)) else if (palette.dark) Color(0xFF314852) else Color(0xFFB7CBD3))
                else MaterialTheme.colorScheme.surfaceContainer,
                RoundedCornerShape(FolioRadius.CONTROL.dp)).padding(horizontal = FolioSpace.HAIR.dp), contentAlignment = Alignment.Center) {
                Text(letter, color = ink, fontWeight = FontWeight.SemiBold, fontSize = FolioType.GROUP_LABEL.sp, maxLines = 1)
            }
            if (glass) HorizontalDivider(Modifier.weight(1f).padding(start = FolioSpace.COMPACT.dp), color = Color.White.copy(alpha = .24f))
        }
    }
    /** The A to Z rows. */
    fun androidx.compose.foundation.lazy.LazyListScope.azItems() {
        groups.forEach { (letter, entries) ->
            stickyHeader(key = "heading-$letter") { heading(letter) }
            items(entries, key = { it.id }) { app -> row(app, resultLabels[app.id], 2) }
        }
    }
    /** Where each section's heading lands in a list with [lead] other items first, for the index. */
    fun sectionStarts(lead: Int): List<Int> = groups.values.runningFold(lead) { at, entries -> at + 1 + entries.size }.dropLast(1)
    val panelModifier = modifier.onPlaced { panel[0] = it }
    Surface(if (liquid != null) panelModifier.liquidGlassRim(LiquidSurface.LIBRARY, FolioRadius.PANEL * androidx.compose.ui.platform.LocalDensity.current.density) else panelModifier,
        shape = RoundedCornerShape(FolioRadius.PANEL.dp),
        color = liquid ?: if (glass) libraryPanelColor(Glass, solid) else MaterialTheme.colorScheme.surface,
        contentColor = ink,
        border = if (glass && liquid == null) BorderStroke(1.dp, Color.White.copy(alpha = .38f)) else null) {
        Column(Modifier.background(Brush.verticalGradient(if (glass && liquid == null)
            listOf(LibraryPanelSheen, Color.Transparent) else listOf(Color.Transparent, Color.Transparent)))
            .padding(horizontal = FolioSpace.LARGE.dp).padding(top = 18.dp)) {
            // iOS App Library has no title bar, just its search field; choosing Home apps keeps a title and count.
            if (editing) Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.choose_home_apps_title), Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(pluralStringResource(R.plurals.pinned, pinned.size, pinned.size), color = ink, fontSize = FolioType.GROUP_LABEL.sp)
            }
            if (workSwitch) Row(Modifier.fillMaxWidth().padding(top = FolioSpace.COMPACT.dp), horizontalArrangement = Arrangement.spacedBy(FolioSpace.SMALL.dp)) {
                IosChip(selected = !showWork, onClick = { showWork = false }, label = { Text(stringResource(R.string.personal)) })
                IosChip(selected = showWork, onClick = { showWork = true }, label = { Text(stringResource(R.string.work)) })
            }
            Row(Modifier.fillMaxWidth().padding(vertical = FolioSpace.MEDIUM.dp), verticalAlignment = Alignment.CenterVertically) {
                IosSearchField(query, onQuery, if (editing) stringResource(R.string.search_apps) else stringResource(R.string.app_library), Modifier.weight(1f),
                    fieldModifier = Modifier.focusRequester(searchFocus).then(if (editing) Modifier else Modifier.onFocusChanged { searchFocused = it.isFocused })
                        .testTag(if (editing) "pin-search" else "library-search"),
                    ink = ink, onSearch = {
                        if (!editing && query.isNotBlank()) openEnterSearch(context, state, query)
                    })
                if (showCancel) TextButton(onClick = cancel, Modifier.heightIn(min = FolioTouch.MIN.dp).testTag("library-search-cancel")) {
                    Text(stringResource(R.string.cancel), color = ink, fontSize = FolioType.CALLOUT.sp, maxLines = 1)
                }
            }
            val workPaused = showWork && selectedProfile?.available == false
            val listTop: androidx.compose.foundation.lazy.LazyListScope.() -> Unit = {
                if (workPaused) item("work-paused") {
                    Column(Modifier.fillMaxWidth().padding(vertical = FolioSpace.XL.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(if (selectedProfile.quiet) stringResource(R.string.work_apps_are_paused) else stringResource(R.string.work_profile_is_unavailable))
                        if (selectedProfile.quiet) FolioButton(stringResource(R.string.turn_on_work_apps), { onTurnOnWork(selectedProfile.userSerial) },
                            Modifier.padding(top = FolioSpace.COMPACT.dp), tag = "turn-on-work")
                    }
                }
                if (!editing && query.isBlank() && downloading) item("downloading") { DownloadingApps(ink) }
                if (!editing && query.isNotBlank()) item("web-search") {
                    CompositionLocalProvider(LocalDuoPalette provides palette) { WebSearchRow(query, state.searchEngine, revamp, ink) { openWebSearch(context, it, query) } }
                }
            }
            // Items above the A to Z rows: the paused-work note, and Downloading or the web search row.
            val lead = libraryLeadRows(workPaused = workPaused, editing = editing, searching = query.isNotBlank(), downloading = downloading)
            val tiles: androidx.compose.foundation.lazy.LazyListScope.(Float) -> Unit = { widthDp ->
                // Tiles stay iPhone-sized: more columns on the wide inner screen instead of giant tiles.
                val columns = libraryColumns(widthDp)
                items(categorized.entries.toList().chunked(columns), key = { row -> "cat-" + row.first().key.name }) { row ->
                    val titles = row.map { (cat, _) -> if (cat == LibraryCategory.HIDDEN) stringResource(R.string.hidden_apps_title) else organization.prefs(cat).name ?: stringResource(cat.title) }
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                    // Every title in the row at one size, small enough that no word is split (revamp only; before it, the labels as they were).
                    val labelScale = if (revamp) with(density) { tileLabelScale(titles, ((maxWidth - FolioSpace.COMFY.dp * (columns - 1)) / columns).toPx()) } else 1f
                    Row(Modifier.fillMaxWidth().padding(bottom = FolioSpace.COMFY.dp), horizontalArrangement = Arrangement.spacedBy(FolioSpace.COMFY.dp)) {
                        row.forEachIndexed { i, (cat, apps) ->
                            if (cat == LibraryCategory.HIDDEN) HiddenTile(apps.size, Modifier.weight(1f), ink, onPlaced = { tilePlaces[cat] = it }, labelScale = labelScale) { unlockHiddenApps(context) { openCategory = LibraryCategory.HIDDEN } }
                            else CategoryCard(titles[i], apps, Modifier.weight(1f), labelColor = ink, onLaunch = { onLaunchFrom(it, null) },
                                onActions = if (revamp) onActions else null, drag = drag, page = page,
                                onPlaced = if (revamp) {{ tilePlaces[cat] = it }} else null, labelScale = labelScale) { openCategory = cat }
                        }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                    }
                }
            }
            // A search that found nothing here can be tried among the Work apps, when that profile is on.
            val offerWork = workSwitch && !showWork && state.profiles.firstOrNull { it.isWork }?.available == true
            // Every empty list says so the same way, centered in the library's ink: still loading, could not load, or nothing here. A
            // paused Work profile with nothing in it to browse says no more than its note above, which already says why.
            val empty: androidx.compose.foundation.lazy.LazyListScope.() -> Unit = {
                val kind = libraryEmptyKind(state.loading, state.error, state.apps.size)
                if (kind != LibraryEmpty.NONE || query.isNotBlank() || !workPaused) item {
                    val note = Modifier.padding(vertical = FolioSpace.XL.dp)
                    val dim = ink.copy(alpha = .75f)
                    when {
                        kind == LibraryEmpty.FAILED -> FolioEmptyState(stringResource(R.string.apps_could_not_be_loaded), note, primary = ink, secondary = dim,
                            action = { FolioButton(stringResource(R.string.retry), onRetryApps, tag = "library-retry") })
                        kind == LibraryEmpty.LOADING || query.isBlank() ->
                            FolioEmptyState(stringResource(if (kind == LibraryEmpty.LOADING) R.string.loading_apps else R.string.no_apps_found), note, primary = ink, secondary = dim)
                        else -> FolioEmptyState(stringResource(R.string.no_apps_found), note, primary = ink, secondary = dim) {
                            if (offerWork) FolioButton(stringResource(R.string.search_work_apps), { showWork = true; keepTyping() }, tag = "library-search-work")
                            FolioButton(stringResource(R.string.clear_search), { onQuery(""); keepTyping() }, tag = "library-search-clear")
                        }
                    }
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth().onGloballyPositioned {
                libraryWidth = with(density) { it.size.width.toDp() }
                val stop = panel[0]?.takeIf { p -> p.isAttached }
                libraryLeft = if (restLeft != null && stop != null) restLeft() + stop.localPositionOf(it, Offset.Zero).x else it.boundsInWindow().left
            }) {
                val paneWidth = { px: Float -> with(density) { px.toDp() } }
                when {
                    // Wide, browsing: the categories on one side and A to Z with its index on the other, split on the fold.
                    split != null && query.isBlank() -> Row(Modifier.fillMaxSize()) {
                        LazyColumn(Modifier.width(paneWidth(split.start)).fillMaxHeight().clearOfKeyboard().edgeFade(listState, LIBRARY_FADE_DP.dp, fadeTop = false).topEdgeBlur(listState, LIBRARY_FADE_DP.dp).testTag("all-apps-list"), state = listState,
                            contentPadding = PaddingValues(bottom = LIBRARY_BOTTOM_DP.dp)) {
                            listTop()
                            if (browsing && categorized.isNotEmpty()) tiles(paneWidth(split.start).value)
                        }
                        Spacer(Modifier.width(paneWidth(split.gap)))
                        IndexedList(azState, sections, sectionStarts(0), ink, Modifier.width(paneWidth(split.end)).fillMaxHeight().testTag("library-az-pane")) {
                            if (groups.isEmpty()) empty() else azItems()
                        }
                    }
                    // Wide, searching: results in two or three columns, two split on the fold so none sits on it.
                    split != null -> {
                        val columns = resultColumns(libraryWidth.value, LIBRARY_RESULT_DP, split, folded)
                        val ordered = remember(groups) { groups.values.flatten() }
                        LazyColumn(Modifier.fillMaxSize().clearOfKeyboard().edgeFade(listState, LIBRARY_FADE_DP.dp, fadeTop = false).topEdgeBlur(listState, LIBRARY_FADE_DP.dp).testTag("all-apps-list"), state = listState, contentPadding = PaddingValues(bottom = LIBRARY_BOTTOM_DP.dp)) {
                            listTop()
                            if (ordered.isEmpty()) empty()
                            items(ordered.chunked(columns), key = { "results-" + it.first().id }) { cells ->
                                Row(Modifier.fillMaxWidth()) {
                                    for (i in 0 until columns) {
                                        val cell = Modifier.then(if (columns == 2) Modifier.width(paneWidth(if (i == 0) split.start else split.end)) else Modifier.weight(1f))
                                        if (i == 1 && columns == 2) Spacer(Modifier.width(paneWidth(split.gap)))
                                        else if (i > 0) Spacer(Modifier.width(FolioSpace.LARGE.dp))
                                        Box(cell) { cells.getOrNull(i)?.let { row(it, resultLabels[it.id], 1) } }
                                    }
                                }
                            }
                        }
                    }
                    else -> {
                        // One list: the A to Z list gets its letter index whenever it shows (gate open), and keeps the index's width clear.
                        val indexed = revamp && !editing && !browsing
                        val content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit = {
                            listTop()
                            if (browsing && categorized.isNotEmpty()) tiles(libraryWidth.value)
                            else if (groups.isEmpty()) empty()
                            // While the tiles are still being worked out, show nothing rather than the whole A to Z list for a moment.
                            else if (!browsing) azItems()
                        }
                        // A to Z on a tap in the empty field is a list of its own, new each time it shows: it opens at its top however far
                        // the tiles were scrolled (sharing their place, it opened that far down), and the tiles keep theirs for Cancel.
                        if (indexed) IndexedList(if (tappedAz) rememberLazyListState() else listState, sections, sectionStarts(lead), ink, Modifier.fillMaxSize().testTag("all-apps-list"), content)
                        else LazyColumn(Modifier.fillMaxSize().clearOfKeyboard().edgeFade(listState, LIBRARY_FADE_DP.dp, fadeTop = false).topEdgeBlur(listState, LIBRARY_FADE_DP.dp).testTag("all-apps-list"), state = listState,
                            contentPadding = PaddingValues(bottom = LIBRARY_BOTTOM_DP.dp)) { content() }
                    }
                }
            }
        }
    }
}

/** Clear space each side of the fold in a split library, the same 12 dp the fold-avoiding overlays keep from the hinge. */
private const val LIBRARY_FOLD_GUTTER_DP = 12

/** Room under the last row, so it scrolls fully clear of the panel's rounded bottom corner. */
private const val LIBRARY_BOTTOM_DP = FolioRadius.PANEL + 16
/** The soft bottom (and top) edge while there is more to scroll: as deep as the corner, so no row is sliced by it. */
private const val LIBRARY_FADE_DP = FolioRadius.PANEL + 8

/** Below this, a library pane is too narrow for its tiles or rows; two of them (and a gap) make a library wide. */
private const val LIBRARY_PANE_DP = 300f
/** The narrowest a column of search results gets on a wide library. */
private const val LIBRARY_RESULT_DP = 260f

/** One app in the A to Z list or the search results: icon, name, a clone's profile and, gate open, its category. */
@Composable
private fun LibraryAppRow(app: AppEntry, isPinned: Boolean, editing: Boolean, drag: HomeDragState?, page: Int?, ink: Color, appOptionsLabel: String,
    categoryLabel: String?, nameLines: Int, onPin: (String, Boolean) -> Unit, onLaunchFrom: (AppEntry, android.graphics.Rect?) -> Unit, onActions: (AppEntry) -> Unit) {
    val launchBounds = remember { android.graphics.Rect() }
    val iconPlace = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
    val dragModifier = if (drag != null) Modifier.dropRegion(drag, DropTarget.Library(app.id), app.id, page) else Modifier
    val click = {
        if (editing) onPin(app.id, !isPinned)
        else {
            // Measured when the icon is tapped, not on every frame it moves while scrolling.
            iconPlace[0]?.takeIf { it.isAttached }?.let { launchBounds.set(it.boundsInWindow().toAndroidBounds()) }
            onLaunchFrom(app, launchBounds)
        }
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).then(dragModifier).iconBoundsOnPress(app.id) { iconPlace[0] }.clip(RoundedCornerShape(FolioRadius.CARD.dp)).testTag("library-app-${app.id}")
        .then(if (drag == null) Modifier.combinedClickable(onClick = click, onLongClick = { onActions(app) })
            else Modifier.clickable(onClick = click).semantics { onLongClick(appOptionsLabel) { onActions(app); true } })
        .padding(vertical = FolioSpace.SNUG.dp), verticalAlignment = Alignment.CenterVertically) {
        AppIcon(app, null, Modifier.size(40.dp)
            .onGloballyPositioned { iconPlace[0] = it }.clip(RoundedCornerShape(FolioRadius.CONTROL.dp)))
        Row(Modifier.weight(1f).padding(start = FolioSpace.MEDIUM.dp), verticalAlignment = Alignment.CenterVertically) {
            if (app.iconFrom == null) NewAppDot(app.packageName, 7.dp)
            // A clone sits right beside its original with the same name; the line under it tells them apart.
            // Not while Screenshot Mode swaps it: the profile's name would give the swap away.
            Column(Modifier.weight(1f)) {
                Text(app.label, maxLines = nameLines, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, fontSize = FolioType.COMPACT.sp)
                if (app.kind == ProfileKind.CLONE && app.iconFrom == null) Text(profileName(app), color = ink.copy(alpha = .6f),
                    fontSize = FolioType.FOOTNOTE.sp, maxLines = 1, modifier = Modifier.testTag("library-profile-${app.id}"))
                // .78 of the panel's ink keeps about 4.5:1 on the light panel (#E8EFF2 behind #243A46 needs .70) and the dark one (.59).
                categoryLabel?.let { WordFitLine(it, ink.copy(alpha = .78f), FolioType.FOOTNOTE.toFloat(), Modifier.testTag("library-category-${app.id}")) }
            }
        }
        if (editing) IconButton(onClick = { onPin(app.id, !isPinned) }, Modifier.testTag("pin-${app.id}")) {
            // iOS selection: filled blue check when on Home, empty ring when not.
            SelectMark(isPinned, ink.copy(alpha = .35f), Modifier.size(24.dp),
                if (isPinned) stringResource(R.string.remove_from_home_3, app.label) else stringResource(R.string.pin_to_home, app.label))
        }
    }
}

/**
 * A result's category under its name: the row's full width, two lines broken between words, an ellipsis only at the end of the
 * second. With large text its type shrinks (never below the normal size) until its widest word fits a line, so no word is split.
 */
@Composable
private fun WordFitLine(text: String, color: Color, size: Float, modifier: Modifier = Modifier) {
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val style = androidx.compose.material3.LocalTextStyle.current.merge(androidx.compose.ui.text.TextStyle(fontSize = size.sp))
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val room = with(density) { maxWidth.toPx() }
        val scale = remember(text, style, room) { wordFitScale(measurer.longestWordWidth(text, style), room * WORD_FIT_SLACK, 1f / density.fontScale) }
        Text(text, color = color, fontSize = (size * scale).sp, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

/**
 * Home does not resize for the keyboard, so each library list makes its own room: it ends where the keyboard will, and its last
 * rows can still be scrolled up clear of the keys. One change when the keyboard starts to move, not one a frame.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun Modifier.clearOfKeyboard(): Modifier {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val keyboard = WindowInsets.imeAnimationTarget.getBottom(density)
    val windowHeight = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height
    var bottom by remember { mutableFloatStateOf(0f) }
    // Where the list ends is read only while a keyboard is up: with none, a list that moves is not composed again each frame.
    val covered = if (keyboard <= 0) 0.dp else with(density) { keyboardCoverPx(bottom, windowHeight, keyboard).toDp() }
    return onGloballyPositioned { bottom = it.boundsInWindow().bottom }.padding(bottom = covered)
}

/**
 * An A to Z list with its letter index down its end edge (the right, or the left in right-to-left). The list keeps the
 * index's width clear, so no row runs under it. [content] adds the rows and says where each section's heading is.
 */
@Composable
private fun IndexedList(state: androidx.compose.foundation.lazy.LazyListState, sections: List<String>, starts: List<Int>, ink: Color, modifier: Modifier,
    content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    // Clear of the keyboard, the index fits its letters into what is left instead of running under the keys.
    // The end edge: the right, and the left in right-to-left, where the Row puts it by itself.
    Row(modifier.clearOfKeyboard()) {
        LazyColumn(Modifier.weight(1f).fillMaxHeight().edgeFade(state, LIBRARY_FADE_DP.dp, fadeTop = false).topEdgeBlur(state, LIBRARY_FADE_DP.dp), state = state, contentPadding = PaddingValues(bottom = LIBRARY_BOTTOM_DP.dp), content = content)
        LetterIndex(sections, starts, state, ink)
    }
}

/**
 * The letter index: tap or drag to jump to a section, a step haptic per letter. Every letter when they fit, otherwise a reduced
 * set from first to last with dots between ([indexMarks]); larger text fits fewer. The current section is always marked, on a dot
 * by its own letter, and while a finger scrubs the strip its letter also shows large beside it, clear of the thumb. A screen reader
 * hears one control that says the current letter and moves by letter.
 */
@Composable
private fun LetterIndex(sections: List<String>, starts: List<Int>, state: androidx.compose.foundation.lazy.LazyListState, ink: Color) {
    if (sections.size < 2 || starts.size != sections.size) { Spacer(Modifier.width(FolioTouch.MIN.dp)); return }
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val density = androidx.compose.ui.platform.LocalDensity.current
    var picked by remember(sections) { mutableIntStateOf(-1) }
    val current by remember(state, starts, sections) { derivedStateOf { currentIndexSection(starts, state.firstVisibleItemIndex, picked, state.canScrollForward) } }
    var touched by remember { mutableIntStateOf(-1) }
    // Where the scrubbing finger is down the strip, in pixels; below zero while nothing drags.
    var scrubY by remember { mutableFloatStateOf(-1f) }
    val jump = { section: Int ->
        val target = section.coerceIn(0, sections.lastIndex)
        if (target != touched) { touched = target; picked = target; haptic.perform(FolioHaptic.Step); scope.launch { state.scrollToItem(starts[target]) } }
    }
    val label = stringResource(R.string.letter_index)
    val previous = stringResource(R.string.previous_letter)
    val next = stringResource(R.string.next_letter)
    // The marker and the large letter are the panel's ink, with the panel's glass on it where that reads.
    val marker = indexMarkerColors(ink, LocalDuoPalette.current.glass)
    BoxWithConstraints(Modifier.width(FolioTouch.MIN.dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
        // One mark per line of the index's own text at the phone's text size, so 200% text gets fewer, still readable, letters.
        val measurer = androidx.compose.ui.text.rememberTextMeasurer()
        val baseStyle = androidx.compose.ui.text.TextStyle(fontSize = FolioType.FOOTNOTE.sp, fontWeight = FontWeight.SemiBold)
        // The widest letter must fit the column with a little room each side; at large text the type shrinks until it does.
        val widest = remember(sections, density) { sections.maxOfOrNull { measurer.measure(it, baseStyle, maxLines = 1, softWrap = false).size.width.toFloat() } ?: 0f }
        val scale = with(density) { wordFitScale(widest, (FolioTouch.MIN.dp - FolioSpace.SNUG.dp * 2).toPx(), 0f) }
        val indexSize = FolioType.FOOTNOTE * scale
        // Each line is exactly one slot tall (the text's own line height, not the theme's taller one), so nothing is cut.
        val indexStyle = baseStyle.copy(fontSize = indexSize.sp, lineHeight = (indexSize * 1.35f).sp,
            lineHeightStyle = androidx.compose.ui.text.style.LineHeightStyle(androidx.compose.ui.text.style.LineHeightStyle.Alignment.Center, androidx.compose.ui.text.style.LineHeightStyle.Trim.None))
        val slot = with(density) { (indexSize * 1.35f).sp.toDp() }
        val marks = indexMarks(sections, (maxHeight / slot).toInt())
        val marked = indexMarkFor(marks, current)
        // The gestures outlive a change of height (the keyboard coming up), so they read the marks as drawn now.
        val drawn by rememberUpdatedState(marks)
        var stripTop by remember { mutableFloatStateOf(0f) }
        Column(Modifier.fillMaxWidth()
            .onGloballyPositioned { stripTop = it.positionInParent().y }
            .pointerInput(state, sections, starts) { detectTapGestures { jump(indexSectionAt(it.y, size.height.toFloat(), sections.size, drawn)); touched = -1 } }
            .pointerInput(state, sections, starts) {
                val release = { touched = -1; scrubY = -1f }
                // A gesture cut short by the list changing under it says neither end nor cancel.
                try {
                    detectVerticalDragGestures(onDragEnd = release, onDragCancel = release) { change, _ ->
                        change.consume(); scrubY = change.position.y.coerceIn(0f, size.height.toFloat())
                        jump(indexSectionAt(change.position.y, size.height.toFloat(), sections.size, drawn))
                    }
                } finally { release() }
            }
            .clearAndSetSemantics {
                // Set here: a testTag modifier after this block is cleared with the rest.
                testTag = "library-letter-index"
                contentDescription = label
                stateDescription = sections[current]
                customActions = listOf(
                    androidx.compose.ui.semantics.CustomAccessibilityAction(previous) { touched = -1; jump(current - 1); true },
                    androidx.compose.ui.semantics.CustomAccessibilityAction(next) { touched = -1; jump(current + 1); true })
            }, horizontalAlignment = Alignment.CenterHorizontally) {
            marks.forEachIndexed { i, mark ->
                Box(Modifier.height(slot), contentAlignment = Alignment.Center) {
                    if (i == marked) Box(Modifier.height(slot).widthIn(min = slot).background(marker.fill, CircleShape), contentAlignment = Alignment.Center) {
                        Text(sections[current], color = marker.letter, style = indexStyle, maxLines = 1)
                    } else Text(if (mark is IndexMark.Letter) mark.text else "•", color = ink.copy(alpha = if (mark is IndexMark.Letter) .9f else .5f),
                        style = indexStyle, maxLines = 1)
                }
            }
        }
        // It comes and goes with the drag, with no animation: nothing to flash, and nothing for Reduce Motion to change.
        if (scrubY >= 0f) {
            val bubble = with(density) { maxOf(LIBRARY_BUBBLE_DP.dp, (FolioType.TITLE * 1.5f).sp.toDp()) }
            val room = with(density) { (maxHeight - bubble).toPx().coerceAtLeast(0f) }
            val top = with(density) { (stripTop + scrubY - bubble.toPx()).coerceIn(0f, room) }
            // Toward the list, past the strip and a gap, and above the finger where there is room.
            Box(Modifier.align(Alignment.TopStart).wrapContentSize(Alignment.TopStart, unbounded = true)
                .offset { IntOffset(-(bubble + LIBRARY_BUBBLE_GAP_DP.dp).roundToPx(), top.roundToInt()) }
                .size(bubble).background(marker.fill, CircleShape).clearAndSetSemantics { testTag = "library-letter-bubble"; text = AnnotatedString(sections[touched.coerceIn(0, sections.lastIndex)]) },
                contentAlignment = Alignment.Center) {
                Text(sections[touched.coerceIn(0, sections.lastIndex)], color = marker.letter, fontSize = FolioType.TITLE.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
    }
}

/** The large letter beside the index while a finger scrubs it, and how far it keeps from the strip. */
private const val LIBRARY_BUBBLE_DP = 56
private const val LIBRARY_BUBBLE_GAP_DP = 24

/**
 * The revamped tiles ([FeatureGate.LIBRARY_REVAMP]), in order: Suggestions, Recently Added, then the categories as [LibraryOrganizer.tiles]
 * arranges them. Reads install times and categories from the package manager, so call it off the main thread.
 */
private fun organizedTiles(context: android.content.Context, apps: List<AppEntry>, suggestions: List<AppEntry>, organization: LibraryOrganization,
    collator: java.text.Collator,
    /** The hidden apps for the locked Hidden tile, last; empty for no tile. They are never in [apps], so nowhere else in the library. */
    hidden: List<AppEntry> = emptyList()): Map<LibraryCategory, List<AppEntry>> {
    val pm = context.packageManager
    val builtIn = { pkg: String -> LibraryCategory.of(pm, pkg) }
    // A swapped app (Screenshot Mode) sits where its stand-in would; a choice the person made is kept by the real app's package.
    val categoryOf = { app: AppEntry -> LibraryOrganizer.resolve(app.packageName, organization) { builtIn((app.iconFrom ?: app).component.packageName) } }
    // The personal profile's package manager only: an app installed just in the work profile or as a clone has no time here and is
    // left out, which is accepted for now (coordinator, 29 Nov 2026).
    val installed = HashMap<String, Long?>()
    val recent = LibraryOrganizer.recentlyAdded(apps.filter { !it.isShortcut }, { app ->
        installed.getOrPut(app.packageName) { runCatching { pm.getPackageInfo(app.packageName, 0).firstInstallTime }.getOrNull() }
    }, System.currentTimeMillis())
    val tiles = LibraryOrganizer.tiles(apps, categoryOf, { it.label }, organization, { context.getString(it.title) }, collator)
    return buildMap {
        if (suggestions.isNotEmpty() && !organization.prefs(LibraryCategory.SUGGESTIONS).hidden) put(LibraryCategory.SUGGESTIONS, suggestions)
        if (recent.isNotEmpty() && !organization.prefs(LibraryCategory.RECENTLY_ADDED).hidden) put(LibraryCategory.RECENTLY_ADDED, recent)
        tiles.forEach { (category, list) -> put(category, list) }
        if (hidden.isNotEmpty()) put(LibraryCategory.HIDDEN, hidden.sortedWith(compareBy(collator) { it.label }))
    }
}

@Composable
private fun WebSearchRow(query: String, engine: String, folioChips: Boolean, ink: Color, onSearch: (WebSearchTarget) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom = FolioSpace.SMALL.dp)) {
        Text(stringResource(R.string.search_1_with, query.trim()), fontSize = FolioType.GROUP_LABEL.sp, color = ink.copy(alpha = .75f),
            modifier = Modifier.padding(bottom = FolioSpace.SNUG.dp))
        Row(Modifier.fillMaxWidth().horizontalScroll(androidx.compose.foundation.rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(FolioSpace.SMALL.dp)) {
            WebSearchTarget.chips(engine).forEach { target ->
                // The revamp ([FeatureGate.LIBRARY_REVAMP]) draws Folio's own chip, as the Personal and Work switch above does, at a 48 dp target.
                if (folioChips) Row(Modifier.heightIn(min = FolioTouch.MIN.dp).clip(RoundedCornerShape(FolioRadius.CONTROL.dp)).background(Color.White.copy(alpha = .1f))
                    .clickable(role = androidx.compose.ui.semantics.Role.Button) { onSearch(target) }.padding(horizontal = FolioSpace.COMFY.dp, vertical = FolioSpace.SMALL.dp)
                    .testTag("web-search-${target.name.lowercase()}"), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(FolioSpace.SNUG.dp)) {
                    Icon(if (target.ai) Icons.Rounded.AutoAwesome else Icons.Rounded.Public, null, Modifier.size(16.dp), tint = ink)
                    Text(target.label, color = ink, fontSize = FolioType.COMPACT.sp, maxLines = 1)
                } else AssistChip(onClick = { onSearch(target) }, label = { Text(target.label) },
                    leadingIcon = { Icon(if (target.ai) Icons.Rounded.AutoAwesome else Icons.Rounded.Public,
                        null, Modifier.size(16.dp)) },
                    modifier = Modifier.testTag("web-search-${target.name.lowercase()}"))
            }
        }
    }
}

/** The profile an app is from, as people read it: a clone says Dual, the rest keep the name their profile was given. */
@Composable
internal fun profileName(app: AppEntry): String =
    if (app.kind == ProfileKind.CLONE) stringResource(R.string.profile_dual) else app.profileLabel
