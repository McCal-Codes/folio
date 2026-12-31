package com.mccal.folio

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.togetherWith
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.withContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import com.mccal.folio.market.DepictionBlock
import com.mccal.folio.market.IndexPackage
import com.mccal.folio.market.InstallResult
import com.mccal.folio.market.stopsGet
import com.mccal.folio.market.InstalledPackage
import com.mccal.folio.market.FeaturedStyle
import com.mccal.folio.market.MarketLook
import com.mccal.folio.market.PackageManifest
import com.mccal.folio.market.PackagePermission
import com.mccal.folio.market.PackageSafety
import kotlinx.coroutines.launch
import com.mccal.folio.market.RefreshResult
import com.mccal.folio.market.RepoIndex
import com.mccal.folio.market.Source
import com.mccal.folio.market.Section

/** The Market's tabs. Adding a source over the network comes in Phase 6; Sources shows what Folio has today. */
internal enum class MarketTab(@androidx.annotation.StringRes val label: Int, val icon: ImageVector, val outline: ImageVector) {
    // Filled when selected, outlined when not, the way Sileo's tab bar reads.
    FEATURED(R.string.featured, Icons.Rounded.AutoAwesome, Icons.Outlined.AutoAwesome),
    SOURCES(R.string.sources, Icons.Rounded.Public, Icons.Outlined.Public),
    PACKAGES(R.string.packages, Icons.Rounded.Storefront, Icons.Outlined.Storefront),
    INSTALLED(R.string.installed, Icons.Rounded.Download, Icons.Outlined.Download),
    SETTINGS(R.string.settings, Icons.Rounded.Settings, Icons.Outlined.Settings),
}

/**
 * The Market: the packages Folio ships, what you have, and a page for each one.
 *
 * The layout follows the rest of Folio: one pane with a tab bar on a phone or a cover screen, and a list beside the
 * page when there's room ([fitsRegularHomeLayout]), so folding never loses your place.
 */
@Composable
internal fun MarketScreen(
    session: MarketSession,
    installedTweaks: Set<String>,
    onClose: () -> Unit,
    /** Folio's own Settings, shown in the Settings tab. Without it the tab shows the Market's settings on their own. */
    settingsContent: (@Composable () -> Unit)? = null,
) {
    // Coming back from Play or Obtainium is how an external app arrives, and there is no other signal that it did:
    // Folio isn't told, it has to look again. This counts the returns, and the lookup is keyed on it.
    var returns by remember { mutableIntStateOf(MarketExternalApp.appsChanged()) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycle) {
        val watcher = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) returns = MarketExternalApp.appsChanged()
        }
        lifecycle.lifecycle.addObserver(watcher)
        onDispose { lifecycle.lifecycle.removeObserver(watcher) }
    }

    // Saveable, so folding, rotating or leaving and coming back keeps the tab and the package that was open.
    var tab by rememberSaveable { mutableStateOf(MarketTab.FEATURED) }
    // The open package: a listing's key for a row that was tapped, or a plain id where only that is known ([listingFor]).
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    /** The source whose page is open, by address. Folio's own uses [BUILT_IN_SOURCE_URL]. */
    var openSourceUrl by rememberSaveable { mutableStateOf<String?>(null) }
    // The Packages search. Kept here, not in the list: the list is not drawn while a package covers it, so text kept there was
    // gone on the way back, and a search had to be typed again after every result opened.
    var packageQuery by rememberSaveable { mutableStateOf("") }
    // The guide: the whole welcome on a first open, the four cards once for someone who saw the older welcome, or nothing.
    var guide by rememberSaveable { mutableStateOf(MarketGuide.onOpen(session.prefs)) }
    var style by rememberSaveable { mutableStateOf(session.prefs.featuredStyle) }
    // The Look. Folio's Settings can change it while the Market is open (the Settings tab is Folio's own Settings), so it
    // is read again whenever the tab changes, before that frame is drawn, and after a pick in the Market's own settings.
    var lookPicked by remember { mutableIntStateOf(0) }
    val look = remember(tab, lookPicked) { MarketLookStyle.of(session.prefs.look) }
    // Read again with the look, for the same reason: Folio's own Settings can change it while the Market is open.
    val fullPages = remember(tab, lookPicked) { session.prefs.fullScreenPages }
    // The one question about keeping packages up to date, asked once after the welcome (see MarketPrefs.updatesQuestionSeen).
    var askingUpdates by rememberSaveable { mutableStateOf(!session.prefs.updatesQuestionSeen) }
    var confirming by rememberSaveable { mutableStateOf<String?>(null) }
    var addingSource by rememberSaveable { mutableStateOf(false) }
    var sourceUrl by rememberSaveable { mutableStateOf("") }
    // Shown in the add-source sheet, which stays open for an address Folio can't use (beta 9 QA).
    var sourceUrlRefused by rememberSaveable { mutableStateOf(false) }
    var trusting by remember { mutableStateOf<RefreshResult.NeedsTrust?>(null) }
    var statuses by remember { mutableStateOf(emptyList<SourceStatus>()) }
    val scope = rememberCoroutineScope()
    var undo by remember { mutableStateOf<InstallResult.Installed?>(null) }
    /** A batch that went on as one (a package with what it needs, or a confirmed queue): one Undo takes all of it back. */
    var batchUndo by remember { mutableStateOf<com.mccal.folio.market.PackageBatch.Outcome.Finished?>(null) }
    /** A single Remove: its Undo puts the package back as it was, until another message replaces it. */
    var removalUndo by remember { mutableStateOf<com.mccal.folio.market.PackageInstaller.Removed?>(null) }
    /** Whether the queue's Review sheet is open. The queue itself lives in [MarketQueueHolder], past this screen. */
    var reviewing by rememberSaveable { mutableStateOf(false) }
    // Packages whose updates the person ignores (the switch on a package's page), held here so the lists follow at once.
    var held by remember { mutableStateOf(session.prefs.heldUpdates) }
    SaveMarketQueue()
    val marketStill = LocalReduceMotion.current
    var message by remember { mutableStateOf<String?>(null) }
    /** An action the message offers other than Undo, such as getting the tweak an add-on needs. */
    var offer by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    // Counts every message said, so the same words said twice still get their full time on screen: keyed on the text
    // alone, a second "Keyd updated" inherited what was left of the first one's timer.
    var said by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    // Re-read after every change, so the list always shows what's really installed. Reading means parsing the
    // bundled index and every cached source list, which is far too much to do while a frame is being drawn - so it
    // happens off the main thread and the screen fills in when it's done.
    var revision by rememberSaveable { mutableIntStateOf(0) }
    val index by produceState<RepoIndex?>(null, revision) { value = withContext(session.io) { session.index() } }
    val entries by produceState(emptyList<MarketEntry>(), revision, statuses) {
        value = withContext(session.io) { session.entries() }.also { session.known = it }
    }
    val installed by produceState(emptyMap<String, InstalledPackage>(), revision) {
        value = withContext(session.io) { session.loadInstalled().associateBy { it.id } }
    }
    /**
     * The listing that adds tweak [id]: a tweak bundle needing that tweak's capability, such as Flipbook's. Folio's own
     * comes first, so a source's bundle that also needs the capability can't stand in for the tweak itself.
     */
    fun hostPackageFor(id: String): String? = entries.filter { e ->
        val manifest = e.entry.manifest ?: return@filter false
        com.mccal.folio.market.PackageKind.TWEAK_BUNDLE in manifest.kinds && manifest.requiredFeatures.any { it.id == "tweaks.$id" }
    }.minByOrNull { if (it.source.kind == Source.Kind.BUILT_IN) 0 else 1 }?.id
    LaunchedEffect(revision) { statuses = withContext(session.io) { session.sources.cached() } }
    // Installing outlives this screen: the work can't be stopped halfway, so it's kept where Back can't reach it.
    val busyId = MarketWork.busyId

    val context = androidx.compose.ui.platform.LocalContext.current

    fun refresh() { revision++ }
    // A tweak turned on or off in Settings, which can be open in this same window, changes what is installed here too.
    LaunchedEffect(session, installedTweaks) { if (withContext(session.io) { session.followTweaks() }) refresh() }

    /** A batch's Undo went away unused: the wallpaper pictures it kept for that can go. */
    fun releaseKeptArt() = MarketWork.background { session.releaseKeptArt() }
    // Leaving the Market loses a batch's Undo, as it does a single install's.
    DisposableEffect(Unit) { onDispose { if (batchUndo != null || removalUndo != null) releaseKeptArt() } }

    /**
     * Says something in the banner. Undo belongs to the install it came from, so any other message takes it away:
     * an Undo left over from an earlier install would remove a package the user is happy with.
     */
    fun say(text: String?) {
        if (batchUndo != null || removalUndo != null) releaseKeptArt()
        message = text; undo = null; batchUndo = null; removalUndo = null; offer = null; said++
    }

    /** The tweak [manifest]'s package is an add-on to, by the name Settings shows, and whether it's on the phone. */
    fun hostFor(manifest: com.mccal.folio.market.PackageManifest?): HostTweak? =
        manifest?.kinds?.firstNotNullOfOrNull { it.hostTweak }?.let { id ->
            HostTweak(id, TweakFeatures.firstOrNull { it.id == id }?.name ?: id, session.hasTweak(id))
        }

    /** Gets tweak [tweakId] for an add-on: its listing's page when that isn't installed, or the tweak itself back. */
    fun getHost(tweakId: String, hostName: String) {
        val hostId = hostPackageFor(tweakId)
        if (hostId != null && hostId !in installed) {
            // Its listing isn't installed: open it, on a tab that shows packages (Settings doesn't).
            tab = MarketTab.PACKAGES; openId = hostId; message = null; offer = null
        } else {
            // The listing is installed but its tweak was removed in Settings, so the listing only offers Remove: add
            // the tweak back here instead of sending the user to a dead end.
            if (session.addTweak(tweakId)) say(context.getString(R.string.text_1_s_is_on, hostName)) else { message = null; offer = null }
            refresh()
        }
    }

    /** What the banner says about a finished install, and whether it can still be undone. */
    fun announce(name: String, result: InstallResult) {
        when (result) {
            is InstallResult.Installed -> {
                // An update says it was updated, to which version; Undo puts the version before it back.
                val updated = result.replaced?.takeIf { it.version != result.installed.version }
                message = if (updated != null && result.installed.version < updated.version)
                    context.getString(R.string.market_went_back_to, result.installed.name, result.installed.version.text)
                else if (updated != null) context.getString(R.string.market_updated_to, result.installed.name, result.installed.version.text)
                    else context.getString(R.string.text_1_s_is_on, result.installed.name)
                undo = result; said++
            }
            is InstallResult.NeedsNewerFolio -> say(context.getString(
                if (com.mccal.folio.market.PackageKind.SCRIPT.id in result.missing) R.string.text_1_s_is_a_script else R.string.text_1_s_needs_a_newer_folio, name))
            is InstallResult.NeedsHost -> {
                // An add-on whose tweak isn't here: say which, and offer the tweak's own page to get it from.
                val tweak = TweakFeatures.firstOrNull { it.id == result.tweaks.first() }
                val hostName = tweak?.name ?: result.tweaks.first()
                say(context.getString(R.string.text_1_s_works_with_2_s_get_it_first, name, hostName))
                val tweakId = result.tweaks.first()
                offer = context.getString(R.string.get_tweak, hostName) to { getHost(tweakId, hostName) }
            }
            is InstallResult.Failed -> say(MarketText.standalone(failureReason(context, result)))
        }
        refresh()
    }

    /** An external app whose "where from" sheet is open. */
    var choosing by rememberSaveable { mutableStateOf<String?>(null) }
    // An install waiting on "Turn on Installing apps?": the setting is only ever turned on by someone saying yes to it.
    var turningOn by remember { mutableStateOf<(() -> Unit)?>(null) }

    /**
     * Puts a whole plan on as one change, in the same one-at-a-time slot as an install. [confirmed] is the queue that was
     * confirmed, taken out of the queue once it has all gone on; if anything fails nothing changes, and the queue stays
     * to be fixed and confirmed again. Null for a Get with Also installs.
     */
    fun runPlan(plan: com.mccal.folio.market.DependencyPlan.Ready, rowId: String, confirmed: com.mccal.folio.market.MarketQueue?) {
        val started = MarketWork.batch(rowId, context.getString(R.string.folio_couldn_t_finish_that_install)) { onConsole ->
            session.runPlan(plan, keepsQueue = confirmed != null, onConsole = onConsole).also {
                // Only what was confirmed comes out of the queue: a change added while the batch ran stays.
                if (confirmed != null && it is MarketSession.BatchEnd.Done) MarketQueueHolder.queue = MarketQueueHolder.queue.without(confirmed)
            }
        }
        // An automatic update or another install holds the one slot: say so rather than close the sheet on nothing.
        if (!started) say(context.getString(R.string.market_busy_try_again))
    }

    /**
     * Get. [shown] is the plan the sheet showed, so what goes on is what the person saw: Also installs as listed, or
     * the package alone when the sheet listed nothing. Callers without a sheet plan here and now.
     */
    fun apply(entry: MarketEntry, shown: com.mccal.folio.market.DependencyPlan? = session.plan(listOf(entry))) {
        confirming = null
        // What it needs comes with it, all checked before anything changes. A package that needs nothing goes on
        // exactly as it always has.
        if (shown is com.mccal.folio.market.DependencyPlan.Ready && shown.alsoInstalls.isNotEmpty()) {
            runPlan(shown, entry.id, confirmed = null)
            return
        }
        // One at a time. Two installs at once would each write the list of what's installed from a copy read before
        // the other started, so one package would be applied to Home and forgotten, with no way left to remove it.
        val started = MarketWork.install(entry.id, entry.name, context.getString(R.string.folio_couldn_t_finish_that_install),
            connects = entry.source.kind != Source.Kind.BUILT_IN) { session.get(entry) }
        if (!started) say(context.getString(R.string.market_busy_try_again))
    }

    /**
     * Go back to the older listing [entry] of an installed package, on the same one-at-a-time slot as an install. The
     * banner says it and offers Undo, which puts the newer version back.
     */
    fun goBack(entry: MarketEntry) {
        confirming = null
        val started = MarketWork.install(entry.id, entry.name, context.getString(R.string.folio_couldn_t_finish_that_install)) { session.goBack(entry) }
        if (!started) say(context.getString(R.string.market_busy_try_again))
    }

    /** Lines [entry] up instead of getting it now: an update if a version of it is installed, an install otherwise. */
    fun enqueue(entry: MarketEntry) {
        confirming = null
        val op = if (installed[entry.id] != null) com.mccal.folio.market.MarketQueue.Op.UPDATE else com.mccal.folio.market.MarketQueue.Op.INSTALL
        val before = MarketQueueHolder.queue
        val after = before.add(com.mccal.folio.market.MarketQueue.QueuedChange(op, entry.id, entry.name, entry.listingKey))
        MarketQueueHolder.queue = after
        say(context.getString(if (after === before) R.string.market_queue_full else R.string.market_1_s_queued, entry.name))
    }

    /**
     * Update All: every offered update into the Review queue at once, then Review, as Sileo's Upgrade All does. It is
     * the queue's own batch from there (checked first, one Undo for all), so there is no second way to install.
     */
    fun updateAll(changes: List<com.mccal.folio.market.MarketQueue.QueuedChange>) {
        confirming = null
        val before = MarketQueueHolder.queue
        val after = queueUpdateAll(before, changes)
        MarketQueueHolder.queue = after
        changes.firstOrNull { after.forId(it.id) != it }?.let { say(context.getString(R.string.market_queue_full, it.name)) }
        if (!after.isEmpty()) reviewing = true
    }

    /** The Ignore Updates switch: kept with the Market's settings, and read again so every list follows. */
    fun setHeld(id: String, on: Boolean) {
        session.prefs.setHeld(id, on)
        held = session.prefs.heldUpdates
    }

    /** Lines up removing [id], or takes it back out of the queue when it is already there. */
    fun toggleQueuedRemoval(id: String, name: String) {
        val queue = MarketQueueHolder.queue
        if (queue.forId(id) != null) {
            MarketQueueHolder.queue = queue.remove(id)
            say(context.getString(R.string.market_1_s_taken_out, name))
            return
        }
        val after = queue.add(com.mccal.folio.market.MarketQueue.QueuedChange(com.mccal.folio.market.MarketQueue.Op.REMOVE, id, name, ""))
        MarketQueueHolder.queue = after
        say(context.getString(if (after === queue) R.string.market_queue_full else R.string.market_removing_1_s_queued, name))
    }

    val appContext = context.applicationContext

    /** Takes a whole batch back, from the banner's Undo or the console's. Only a step that couldn't come back is said. */
    fun undoWholeBatch(done: com.mccal.folio.market.PackageBatch.Outcome.Finished) {
        batchUndo = null
        message = null
        scope.launch {
            session.undoBatch(done)?.let { say(it) }
            refresh()
        }
    }

    // What finished while nobody was looking. Closing the Market during a download used to lose the message and the
    // Undo that went with it; now the store picks them up when it opens.
    LaunchedEffect(MarketWork.finished) {
        MarketWork.taken()?.let { announce(it.name, it.result) }
    }
    LaunchedEffect(MarketWork.finishedBatch) {
        when (val end = MarketWork.takenBatch() ?: return@LaunchedEffect) {
            is MarketSession.BatchEnd.Done -> {
                message = context.resources.getQuantityString(R.plurals.market_n_changes_made, end.count, end.count)
                undo = null; offer = null; batchUndo = end.undo; said++
            }
            is MarketSession.BatchEnd.NotDone -> say(end.message)
        }
        refresh()
    }

    /**
     * Folio's own install of an app: download, check the checksum, hand it to Android. It runs where an install
     * runs, so leaving the store doesn't stop it, and the ring in the button follows it like any other.
     */
    fun installApp(entry: MarketEntry, update: MarketAppUpdate.OnPhone? = null) {
        if (MarketWork.busy) return
        MarketWork.run(entry.id) {
            MarketApkInstall.install(context, entry.name, entry.entry, update) { url, onProgress ->
                session.sources.fetch(entry.source, url, entry.entry.size ?: 0, onProgress)
            }
        }
    }

    /**
     * Get, for whichever kind of package this is: an app of its own goes to the sheet that says where it installs
     * from, or straight to the app when Android already has it. Everything else goes to the confirm sheet.
     */
    fun onExternalOrConfirm(entry: MarketEntry) {
        val manifest = entry.entry.manifest
        if (!MarketExternalApp.isExternal(manifest)) { confirming = entry.listingKey; return }
        // An app of its own is checked like any package before Folio installs or updates it: one that needs a newer
        // Folio (a capability, a `depends` on Folio) is not handed to Android. If it is already on the phone, it opens.
        if (manifest != null && com.mccal.folio.market.PackageCompatibility.verdict(session.listingCompatibility(manifest)).stopsGet) {
            MarketExternalApp.installedAppId(appContext, manifest)?.let { MarketExternalApp.open(context, it, returns) }
                ?: say(context.getString(R.string.text_1_s_needs_a_newer_folio, entry.name))
            return
        }
        // A newer version than the one on the phone: Folio installs it over the old one when it may, and otherwise
        // the sheet offers the places it installs from, the same as Get.
        MarketAppUpdate.offered(appContext, entry)?.let { onPhone ->
            when (MarketApkInstall.offer(entry.source, entry.entry, session.prefs.installApps, entry.unavailable, updating = true)) {
                MarketApkInstall.Offer.INSTALL -> installApp(entry, onPhone)
                MarketApkInstall.Offer.TURN_ON_FIRST -> turningOn = { installApp(entry, onPhone) }
                MarketApkInstall.Offer.NONE -> choosing = entry.listingKey
            }
            return
        }
        val already = MarketExternalApp.installedAppId(appContext, manifest)
        if (already != null) MarketExternalApp.open(context, already, returns) else choosing = entry.listingKey
    }

    /**
     * What became of an app Folio handed to Android. It arrives from a broadcast, not from [installApp], because
     * Android's install screen is a different app and the answer comes back after it - so the banner is driven
     * from here, and nothing is said while that screen is in front of everything anyway.
     */
    LaunchedEffect(Unit) {
        MarketApkInstall.status.collect { status ->
            when (status) {
                is MarketApkInstall.Status.Installed -> {
                    say(context.getString(if (status.updated) R.string.text_1_s_is_updated else R.string.text_1_s_is_installed, status.name))
                    // Ask Android again whether the app is there, so the row stops saying Get.
                    returns = MarketExternalApp.appsChanged()
                    MarketApkInstall.seen()
                }
                is MarketApkInstall.Status.Failed -> { say(status.message); MarketApkInstall.seen() }
                else -> Unit
            }
        }
    }

    // Opening the Market checks the sources, as Sileo does on launch, so an update shows up without a trip to Sources
    // and a list doesn't quietly age past its maxAge. Quietly: each source is still asked at most every six hours
    // (RepoClient), one that can't be reached keeps the list it had, nothing is said, and nothing waits on it. Not while
    // Battery Saver is on; Refresh on a source still works then.
    LaunchedEffect(Unit) {
        if (batterySaverOn(context)) return@LaunchedEffect
        val results = withContext(session.io) { runCatching { session.sources.refreshDue() }.getOrDefault(emptyMap()) }
        if (results.values.any { it is RefreshResult.Updated }) refresh()
    }

    /** Reads a source again now, whatever its refresh schedule says. A key change comes back as a sheet. */
    fun refreshSource(source: Source) {
        // Says Refreshing on the source's row and its page until the answer is in: a slow network made a tap look
        // ignored, with the old list and signing date still showing. A second tap while it runs does nothing.
        if (statuses.any { it.source.url == source.url && it.refreshing }) return
        statuses = statuses.map { if (it.source.url == source.url) it.copy(refreshing = true) else it }
        scope.launch {
            // Failures come back as a result, and the statuses read back below have refreshing off again.
            val result = session.sources.refresh(source.url, force = true)
            if (result is RefreshResult.NeedsTrust) trusting = result
            statuses = withContext(session.io) { session.sources.cached() }
            say(refreshMessage(context, source, result))
            // A list read by hand can pull something already on the phone; that goes off now, not at the next start.
            withContext(session.io) { session.turnOffPulled() }.forEach { say(context.getString(R.string.text_1_s_was_pulled_so_it_s_off, it.name)) }
            refresh()
        }
    }

    /** Reads every source again by hand, for the Retry shown when none could be reached. */
    fun retrySources() { statuses.forEach { refreshSource(it.source) } }

    /** Forgets a source: its list, its cache and its pinned key. What it installed stays. */
    fun forgetSource(source: Source) {
        scope.launch {
            // Deleting a source's cache and its pinned key is file work, not frame work.
            withContext(session.io) { session.sources.forget(source.url) }
            statuses = withContext(session.io) { session.sources.cached() }
            openSourceUrl = null
            say(context.getString(R.string.text_1_s_removed, source.label))
            refresh()
        }
    }

    /** Puts back a package Safe Mode turned off. Its changes go on again, so it runs off the main thread too. */
    fun tryAgain(id: String, name: String) {
        if (MarketWork.busy) return
        scope.launch {
            // An add-on whose tweak was removed since: say so and offer the tweak, as Get does, not "couldn't".
            val hosts = withContext(session.io) { session.missingHosts(id) }
            if (hosts.isNotEmpty()) {
                announce(name, InstallResult.NeedsHost(hosts))
                return@launch
            }
            val back = withContext(session.io) { session.enable(id) }
            // A version Folio refuses now (a slot) says so in the same words as everywhere else.
            val refused = if (back) null else withContext(session.io) { session.refusalText(id) }
            say(refused ?: context.getString(if (back) R.string.text_1_s_is_back_on else R.string.folio_couldn_t_put_1_s_back_on, name))
            refresh()
        }
    }

    fun remove(id: String, name: String) {
        if (MarketWork.busy) return
        scope.launch {
            // One tap takes it off, so one tap puts it back: the banner offers Undo, as it does after Get. An earlier
            // Undo ends here, and its kept pictures go first, in order, so they can't take this removal's with them.
            val hadUndo = batchUndo != null || removalUndo != null
            batchUndo = null; removalUndo = null
            val removed = withContext(session.io) {
                if (hadUndo) session.releaseKeptArt()
                session.removeKeeping(id)
            }
            val gone = removed != null || withContext(session.io) { session.installed(id) == null }
            if (gone) say(context.getString(R.string.text_1_s_removed, name))
            removalUndo = removed
            refresh()
        }
    }

    fun undoRemove(removed: com.mccal.folio.market.PackageInstaller.Removed) {
        removalUndo = null
        message = null
        scope.launch {
            val back = withContext(session.io) { session.undoRemove(removed) }
            val refused = if (back) null else withContext(session.io) { session.refusalText(removed.record.id) }
            say(refused ?: context.getString(if (back) R.string.text_1_s_is_back_on else R.string.folio_couldn_t_put_1_s_back_on, removed.record.name))
            refresh()
        }
    }

    // Back unwinds one step at a time, in the order things were opened: the package first, then the source it
    // was listed on, then the store itself (handled by the launcher).
    // With the motion pass (MO7), the open page follows the back swipe: it eases right and shrinks a little over the list it goes
    // back to, slides away when let go, and springs back if not (see pagePreview below). Otherwise the plain handler.
    val backOnePage = { if (openId != null) openId = null else openSourceUrl = null }
    // A look other than Classic carries the package's icon from its row to its page and back (a shared element), in place
    // of the back swipe's preview; Classic keeps the preview. Neither runs under Reduce Motion or Remove animations.
    val sharedNav = !look.classic && !LocalReduceMotion.current
    val pageBackPass = FolioMotion.v2 && !LocalReduceMotion.current && !sharedNav
    val pageSwipe = remember { androidx.compose.animation.core.Animatable(0f) }
    val pageGone = remember { androidx.compose.animation.core.Animatable(0f) }
    var listBeside by remember { mutableStateOf(false) }
    if (pageBackPass) PredictiveBack(enabled = openId != null || openSourceUrl != null,
        onProgress = { p -> if (!listBeside) scope.launch { pageSwipe.snapTo(p) } },
        onCancel = { scope.launch { pageSwipe.animateTo(0f, FolioMotion.spring(FolioMotion.Quick)) } },
        onBack = { scope.launch {
            if (!listBeside) pageGone.animateTo(1f, FolioMotion.spring(FolioMotion.Firm))
            backOnePage(); pageGone.snapTo(0f); pageSwipe.snapTo(0f)
        } })
    else BackHandler(enabled = openId != null || openSourceUrl != null) { backOnePage() }

    // A .foliopkg someone opened, then the same confirm sheet as anything else. The file stays in MarketImport.pending
    // until it's installed or cancelled, and the sheet is read from it, not held here: on the phone the Market sits in
    // a bottom sheet whose composition can be built twice while it opens, and the first one used to take the file and
    // lose it with its own state, so opening a package showed the Market and no sheet (found on the Fold8, 29 Sep 2026).
    // Reading is side-effect free, so a Market built again simply reads it again.
    val pendingImport = MarketImport.pending
    val importing by produceState<Pair<ByteArray, com.mccal.folio.market.FolioPackage>?>(null, pendingImport) {
        // produceState keeps its value across a new key, so the sheet for a file that's gone has to be put away here.
        value = null
        val bytes = pendingImport ?: return@produceState
        // Unzipped off the main thread, like every other read here: a big package froze Home before its sheet.
        when (val read = withContext(session.io) { session.read(bytes) }) {
            is com.mccal.folio.market.PackageInstaller.ReadResult.Ok -> value = bytes to read.pkg
            is com.mccal.folio.market.PackageInstaller.ReadResult.NeedsNewerFolio -> {
                MarketImport.pending = null
                say(context.getString(
                    if (com.mccal.folio.market.PackageKind.SCRIPT.id in read.missing) R.string.that_package_is_a_script else R.string.that_package_needs_a_newer_folio))
            }
            is com.mccal.folio.market.PackageInstaller.ReadResult.Failed -> {
                MarketImport.pending = null
                say(read.message)
            }
        }
    }

    // Back puts away the sheet on top, the way its Cancel does, before it goes up a page: without this it changed the
    // page behind the sheet and the sheet stayed (found on the Fold, 15 Dec 2026). Added after the page's own Back, so
    // it is asked first; the order is the order the sheets are drawn in, last on top.
    BackHandler(enabled = reviewing || confirming != null || choosing != null || trusting != null || addingSource || importing != null) {
        when {
            reviewing -> reviewing = false
            confirming != null -> confirming = null
            choosing != null -> choosing = null
            trusting != null -> trusting = null
            addingSource -> { addingSource = false; sourceUrlRefused = false }
            else -> MarketImport.pending = null
        }
    }

    // A shared folio:// link opens straight on that package, once.
    LaunchedEffect(MarketLink.pending) {
        // What the link opens would otherwise be behind whichever sheet is open.
        if (MarketLink.pending != null) { reviewing = false; confirming = null; choosing = null; trusting = null }
        when (val link = MarketLink.pending) {
            is MarketLink.Package -> { tab = MarketTab.PACKAGES; openId = link.id }
            MarketLink.Updates -> tab = MarketTab.INSTALLED
            MarketLink.Settings -> tab = MarketTab.SETTINGS
            is MarketLink.Source -> {
                tab = MarketTab.SOURCES
                // A source that is already added opens on its own page: asking to add it again would only lead to
                // "already added". Otherwise, what the format says a source link does: the Add Source sheet, filled in.
                // The fingerprint still has to be confirmed, so a link can't add a source by itself.
                val added = addedSourceFor(link.url, withContext(session.io) { session.sources.cached() }.map { it.source.url })
                if (added != null) {
                    openId = null
                    openSourceUrl = added
                } else {
                    sourceUrl = link.url
                    addingSource = true
                }
            }
            // A code is redeemed by the activity that received it; by the time the Market opens it's already done.
            null -> Unit
        }
        MarketLink.pending = null
    }

    guide?.let { mode ->
        MarketIntroduction(
            mode = mode,
            style = style,
            onStyle = { chosen -> style = chosen; session.prefs.featuredStyle = chosen },
            onDone = { MarketGuide.finish(session.prefs); guide = null },
        )
        return
    }
    // Outside the question: Turn On closes it before Android answers, and an asker that left with it never heard the answer.
    val notifyPermission = rememberPermissionAsker(android.Manifest.permission.POST_NOTIFICATIONS) { granted ->
        if (!granted) session.prefs.notifyUpdates = false
    }
    // Not over the Add Source sheet a shared link opened: the question waits until the sheet is closed.
    if (askingUpdates && !addingSource) {
        AlertDialog(onDismissRequest = { session.prefs.updatesQuestionSeen = true; askingUpdates = false },
            title = { Text(stringResource(R.string.updates_question_title)) },
            text = { Text(stringResource(R.string.updates_question_body)) },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { session.prefs.updatesQuestionSeen = true; askingUpdates = false }) { Text(stringResource(R.string.not_now)) } },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    session.prefs.backgroundRefresh = true
                    session.prefs.notifyUpdates = true
                    MarketRefreshJob.schedule(context)
                    session.prefs.updatesQuestionSeen = true
                    askingUpdates = false
                    if (!SoftwareUpdate.canPostNotifications(context)) notifyPermission()
                }) { Text(stringResource(R.string.turn_on)) }
            })
    }
    turningOn?.let { proceed ->
        AlertDialog(onDismissRequest = { turningOn = null },
            title = { Text(stringResource(R.string.turn_on_installing_apps)) },
            text = { Text(stringResource(R.string.turn_it_on_only_for_sources_you_would)) },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { turningOn = null }) { Text(stringResource(R.string.cancel)) } },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    session.prefs.installApps = true
                    turningOn = null
                    proceed()
                }) { Text(stringResource(R.string.turn_on)) }
            })
    }

    // Every row and page asks the same question about an external app, and re-asks it when Folio
    // comes back to the front.
    CompositionLocalProvider(LocalAppsChanged provides returns, LocalMarketLook provides look) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val classScale = LocalConfiguration.current.classScale
        // The keyboard covers the Market; it doesn't make the window smaller (ADP-18a). Measured out here, so
        // that typing a source's address, or searching the Settings tab, can't take the sidebar and the pane beside
        // the list away for as long as the keyboard is up and hand them back when it goes (#117).
        val keyboardDp = keyboardDpOverSheet()
        val split = marketSplits(maxWidth.value, maxHeight.value, classScale, keyboardDp)
        // Where the tabs go: a sidebar, a rail along the long edge, or the bar under the content. See [marketTabs].
        val tabs = marketTabs(maxWidth.value, maxHeight.value, classScale, keyboardDp)
        // The list stays beside what it opened only when both still get a readable width; otherwise the package or
        // source pushes over the list with Back, as the App Store does on an iPad. Nothing open, the list has it all.
        // Full-screen pages (a Market setting) always push, whatever the width.
        val beside = split && !fullPages && marketListBeside(maxWidth.value, sidebar = tabs == TabPlacement.SIDEBAR)
        // The sidebar is already one of the window's panes, so the Settings tab gets what's left of them.
        val settingsMost = if (tabs == TabPlacement.SIDEBAR) settingsColumnsBesideSidebar(maxWidth.value) else 3
        val packages = entries.map { it.entry }
        val open = openId?.let(entries::listingFor)
        val folioBeta = remember(returns) { SoftwareUpdate.betaSourceReady(context) }
        val betaOpen = folioBeta && tab == MarketTab.SOURCES && open == null && openSourceUrl == FOLIO_BETA_SOURCE_URL
        // A source's page, when one is open and no package is open in front of it. Only on the Sources tab: the
        // same source seen from a package's "Show source" row lands here too, by way of that tab.
        fun sourcePageFor(pkg: MarketEntry?) = openSourceUrl
            ?.takeIf { tab == MarketTab.SOURCES && pkg == null }
            ?.let { url ->
                if (url == BUILT_IN_SOURCE_URL) session.builtIn to null
                else statuses.firstOrNull { it.source.url == url }?.let { it.source to it }
            }
        val openSource = sourcePageFor(open)

        // Kept here rather than in the list, so coming Back from a package lands where the list was, per tab.
        val listState = rememberSaveable(tab, saver = LazyListState.Saver) { LazyListState() }
        androidx.compose.runtime.SideEffect { listBeside = beside }
        // Tapping the tab you are on takes you back to the top of its list, as it does in Sileo and the App Store.
        val selectTab: (MarketTab) -> Unit = { picked ->
            if (picked == tab && openId == null) scope.launch { listState.animateScrollToItem(0) }
            tab = picked; openId = null; openSourceUrl = null
        }
        val listPane: @Composable (Modifier, Boolean) -> Unit = { paneModifier, narrow ->
            BoxWithConstraints(paneModifier) {
                        MarketList(
                            session = session,
                            tab = tab,
                            state = listState,
                            columns = if (narrow) 1 else marketListColumns(maxWidth.value),
                            index = index,
                            statuses = statuses,
                            localDevAllowed = session.localDevAllowed,
                            openSourceUrl = openSourceUrl,
                            onOpenSource = { openSourceUrl = it; openId = null },
                            onAddSource = { addingSource = true },
                            folioBeta = folioBeta,
                            onAddLocalDev = {
                                scope.launch {
                                    val result = session.sources.addLocalDev(DEFAULT_LOCAL_SOURCE)
                                    statuses = withContext(session.io) { session.sources.cached() }
                                    say(refreshMessage(context, Source(DEFAULT_LOCAL_SOURCE, kind = Source.Kind.LOCAL_DEV), result))
                                    refresh()
                                }
                            },
                            entries = entries,
                            installed = installed,
                            openKey = open?.listingKey,
                            busyId = busyId,
                            style = style,
                            onStyle = { chosen -> style = chosen; session.prefs.featuredStyle = chosen },
                            onIntroduce = { session.prefs.introductionSeen = false; guide = MarketGuideMode.FULL },
                            onGuide = { guide = MarketGuideMode.REOPENED },
                            onRetrySources = ::retrySources,
                            onOpen = { openId = it },
                            onGet = { onExternalOrConfirm(it) },
                            onRemove = { id, name -> remove(id, name) },
                            onTryAgain = { id, name -> tryAgain(id, name) },
                            onChanged = { refresh() },
                            query = packageQuery,
                            onQuery = { packageQuery = it },
                            onTab = { tab = it },
                            held = held,
                            onUpdateAll = ::updateAll,
                            look = look.look,
                            onLook = { chosen -> session.prefs.look = chosen; lookPicked++ },
                            fullPages = fullPages,
                            onFullPages = { on -> session.prefs.fullScreenPages = on; lookPicked++ },
                        )
            }
        }
        // While a page previews going back (narrow windows only: beside, the list is already there), the list is drawn under it.
        val pageOpen = open != null || openSource != null || betaOpen
        val peeking = pageBackPass && !beside && pageOpen && (pageSwipe.value > 0f || pageGone.value > 0f)
        val pagePreview = if (pageBackPass && !beside) Modifier.graphicsLayer {
            val sw = pageSwipe.value.coerceIn(0f, 1f); val gone = pageGone.value
            translationX = size.width * (MarketBack.SHIFT * sw + gone * (1f - MarketBack.SHIFT * sw))
            val shrink = 1f - MarketBack.SHRINK * sw; scaleX = shrink; scaleY = shrink
            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, .5f)
        }.then(if (peeking) Modifier.background(FolioColors.SecondaryBackground) else Modifier) else Modifier
        Row(Modifier.fillMaxSize()) {
        if (tabs == TabPlacement.SIDEBAR) MarketSidebar(tab) { tab = it; openId = null; openSourceUrl = null }
        Column(Modifier.weight(1f)) {
            Box(Modifier.weight(1f)) {
            if (peeking) listPane(Modifier.fillMaxSize(), false)
            // The panes for one package (or none), so a look can animate from the list to a page and back: the outgoing
            // side has to keep drawing what it showed. Classic calls it straight, with what is open now.
            val panes: @Composable (String?) -> Unit = { shownId ->
                val shown = shownId?.let(entries::listingFor)
                val shownBeta = folioBeta && tab == MarketTab.SOURCES && shown == null && openSourceUrl == FOLIO_BETA_SOURCE_URL
                val shownSource = sourcePageFor(shown)
                Row(Modifier.fillMaxSize()) {
                    if (tab == MarketTab.SETTINGS && settingsContent != null) {
                        Box(Modifier.fillMaxSize()) {
                            CompositionLocalProvider(LocalSettingsMaxColumns provides settingsMost) { settingsContent() }
                        }
                    } else if (beside || (shown == null && shownSource == null && !shownBeta)) {
                        val narrow = beside && (shown != null || shownSource != null || shownBeta)
                        listPane(if (narrow) Modifier.width(360.dp).fillMaxHeight() else Modifier.weight(1f).fillMaxHeight(), narrow)
                    }
                    if (shownBeta) {
                        Box(Modifier.weight(1f).fillMaxHeight().then(pagePreview)) {
                            MarketFolioBetaPage(showBack = !beside, backTitle = stringResource(tab.label), onBack = { openSourceUrl = null })
                        }
                    }
                    if (shownSource != null) {
                        val (sourceOpen, statusOpen) = shownSource
                        val fromSource = entries.filter { it.source.url == sourceOpen.url }
                        // Folio's own source offers copies of the packages built into Folio; one that isn't newer is listed
                        // under Folio instead (see mergeEntries). The Sources row counts the whole list, so the page does too.
                        val shownIds = fromSource.map { it.id }.toSet()
                        val listedUnderFolio = statusOpen?.packages.orEmpty().count { it.id !in shownIds }
                        Box(Modifier.weight(1f).fillMaxHeight().then(pagePreview)) {
                            MarketSourcePage(
                                name = if (sourceOpen.kind == Source.Kind.BUILT_IN) {
                                    index?.name?.english ?: stringResource(R.string.folio)
                                } else {
                                    statusOpen?.source?.label ?: sourceOpen.label
                                },
                                source = sourceOpen,
                                status = statusOpen,
                                packageCount = fromSource.size,
                                listedUnderFolio = listedUnderFolio,
                                showBack = !beside,
                                backTitle = stringResource(tab.label),
                                onBack = { openSourceUrl = null },
                                onRefresh = { refreshSource(sourceOpen) },
                                onForget = { forgetSource(sourceOpen) },
                                // A look with a carousel shows the source's own banners at the top of its page, as Sileo does.
                                banners = run {
                                    val builtInPage = sourceOpen.kind == Source.Kind.BUILT_IN
                                    val sourceIndex = if (builtInPage) index else statusOpen?.snapshot?.index
                                    val sourceBanners = sourceIndex?.banners?.takeIf { look.bannerCarousel }
                                    if (sourceBanners == null) null else { ->
                                        MarketBanners(
                                            banners = sourceBanners,
                                            // What this source lists, and only that: a banner can't open another source's package.
                                            packages = if (builtInPage) sourceIndex.packages else statusOpen?.snapshot?.usablePackages.orEmpty(),
                                            style = look,
                                            onOpenPackage = { id -> openId = listingKey(sourceOpen.url, id) },
                                            onOpenLink = { openMarketLink(context, it) },
                                            picture = { path, modifier -> MarketImage(session, sourceOpen, path, modifier, framed = false) },
                                            modifier = Modifier.padding(top = FolioSpace.MEDIUM.dp),
                                        )
                                    }
                                },
                            ) {
                                if (!look.classic) MarketLookGroup(look, fromSource, 1) { entry, inset, divider ->
                                    MarketRow(
                                        session = session,
                                        entry = entry,
                                        installed = installed[entry.id],
                                        installedAll = installed,
                                        busy = entry.id == busyId,
                                        selected = false,
                                        onOpen = { openId = entry.listingKey },
                                        onGet = { onExternalOrConfirm(entry) },
                                        onRemove = { remove(entry.id, entry.name) },
                                        inset = inset,
                                        divider = divider,
                                    )
                                } else SheetGroup {
                                    fromSource.forEachIndexed { at, entry ->
                                        MarketRow(
                                            session = session,
                                            entry = entry,
                                            installed = installed[entry.id],
                                            installedAll = installed,
                                            busy = entry.id == busyId,
                                            selected = false,
                                            onOpen = { openId = entry.listingKey },
                                            onGet = { onExternalOrConfirm(entry) },
                                            onRemove = { remove(entry.id, entry.name) },
                                            inset = FolioSpace.COMFY.dp,
                                            divider = at < fromSource.lastIndex,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (shown != null) {
                        Box(Modifier.weight(1f).fillMaxHeight().then(pagePreview)) {
                            val openHost = hostFor(shown.entry.manifest)
                            MarketPackagePage(
                                entry = shown.entry,
                                installedCopy = shown.installedCopy,
                                session = session,
                                host = openHost,
                                onGetHost = { openHost?.let { getHost(it.id, it.name) } },
                                installed = installed[shown.id],
                                installedAll = installed,
                                appUpdate = appUpdateFor(shown),
                                revoked = shown.revokedReason,
                                incompatible = shown.incompatibleReason,
                                notApproved = shown.notApproved,
                                source = shown.source,
                                showBack = !beside,
                                // Back from a package opened on a source's page goes to that page, so it says its name.
                                backTitle = openSourceUrl?.takeIf { tab == MarketTab.SOURCES }?.let { url ->
                                    if (url == BUILT_IN_SOURCE_URL) index?.name?.english
                                    else statuses.firstOrNull { it.source.url == url }?.source?.label
                                } ?: stringResource(tab.label),
                                onBack = { openId = null },
                                onGet = { onExternalOrConfirm(shown) },
                                onRemove = { remove(shown.id, shown.name) },
                                onQueueRemove = { toggleQueuedRemoval(shown.id, installed[shown.id]?.name ?: shown.name) },
                                held = shown.id in held,
                                onHeld = { on -> setHeld(shown.id, on) },
                                betas = session.prefs.betasFor(shown.id),
                                onBetas = { on -> session.prefs.setBetasFor(shown.id, on); refresh() },
                                onGoBack = { goBack(it) },
                                onGetVersion = { onExternalOrConfirm(it) },
                                onTryAgain = { tryAgain(shown.id, shown.name) },
                                onShare = { share(context, it) },
                                onReport = { report(context, index?.issuesUrl, it) },
                                onShowSource = {
                                    openId = null
                                    openSourceUrl = if (shown.source.kind == Source.Kind.BUILT_IN) BUILT_IN_SOURCE_URL else shown.source.url
                                    tab = MarketTab.SOURCES
                                },
                                sharedKey = shown.listingKey,
                            )
                        }
                    }
                }
            }
            if (sharedNav && !beside && tab != MarketTab.SETTINGS) {
                MarketSharedPanes(openId, panes)
            } else {
                panes(openId)
            }
            }
            // A plain message goes away by itself, as an iOS banner does; it used to stay until tapped or replaced,
            // so "Keyd updated" could sit over the page for as long as the store was open. One with Undo stays until
            // it's dismissed or replaced, because dismissing it is what ends the chance to undo. The time is
            // Android's recommended one, which is longer for someone using TalkBack or a longer timeout setting.
            val a11y = remember { context.getSystemService(android.view.accessibility.AccessibilityManager::class.java) }
            // A batch log hidden before it finished keeps its banner, with Show, until it is dismissed.
            val hiddenLog = MarketWork.hiddenLog
            LaunchedEffect(message, undo, removalUndo, said, hiddenLog) {
                if (message != null && undo == null && batchUndo == null && removalUndo == null && offer == null && hiddenLog == null) {
                    val wait = a11y?.getRecommendedTimeoutMillis(
                        MESSAGE_MILLIS, android.view.accessibility.AccessibilityManager.FLAG_CONTENT_TEXT,
                    ) ?: MESSAGE_MILLIS
                    kotlinx.coroutines.delay(wait.toLong())
                    message = null
                }
            }
            // While a batch runs with its console hidden, what it is doing ("2 of 3: Blur Kit") stands in for the
            // message, read out politely, with Show to open the console again. While the console is open it says all
            // of this itself, so the banner stays away rather than announce every step twice.
            val batchWords = MarketWork.batchWords
            if (MarketWork.consoleShown && MarketWork.console != null) {
                // The console is speaking.
            } else if (batchWords != null) {
                MarketMessage(
                    text = batchWords,
                    action = stringResource(R.string.market_console_show) to { MarketWork.consoleShown = true },
                    onDismiss = {},
                    // A look shows how far the batch has got under its words; Classic keeps the words alone.
                    progress = MarketWork.console?.progress?.takeIf { !look.classic },
                )
            } else message?.let { text ->
                val undoAction: (() -> Unit)? = undo?.let { result ->
                    {
                        val undone = result
                        undo = null
                        message = null
                        scope.launch {
                            withContext(session.io) { session.undo(undone) }
                            refresh()
                        }
                    }
                }
                // A log hidden before it finished opens again from here, and carries the batch's Undo itself.
                val showLog: Pair<String, () -> Unit>? = hiddenLog?.let { stringResource(R.string.market_console_show) to { MarketWork.consoleShown = true } }
                val batchUndoAction: (() -> Unit)? = batchUndo?.let { done -> { undoWholeBatch(done) } }
                val removalUndoAction: (() -> Unit)? = removalUndo?.let { removed -> { undoRemove(removed) } }
                MarketMessage(
                    text = text,
                    action = undoAction?.let { stringResource(R.string.undo) to it }
                        ?: showLog
                        ?: batchUndoAction?.let { stringResource(R.string.undo) to it }
                        ?: removalUndoAction?.let { stringResource(R.string.undo) to it }
                        ?: offer,
                    onDismiss = {
                        // Dismissing a batch's message ends its Undo, and closes a log nobody closed.
                        if (batchUndo != null || removalUndo != null) { batchUndo = null; removalUndo = null; releaseKeptArt() }
                        message = null; offer = null
                        if (hiddenLog != null) MarketWork.closeConsole()
                    },
                )
            }
            MarketQueueBar(if (MarketWork.busy || reviewing) 0 else MarketQueueHolder.queue.size, onReview = { reviewing = true })
            if (tabs == TabPlacement.BOTTOM) {
                // The sheet lifts this column by the keyboard, which used to carry the bar up with it and leave a search two and
                // a half rows of results. The bar keeps its place at the bottom of the window instead and the keyboard covers
                // it, as on iOS: its slot gives back the height the keyboard has taken.
                val keyboardPx = with(LocalDensity.current) { keyboardDp.dp.roundToPx() }
                Box(Modifier.clipToBounds().layout { measurable, constraints ->
                    val bar = measurable.measure(constraints)
                    layout(bar.width, tabBarSlotPx(bar.height, keyboardPx)) { bar.place(0, 0) }
                }) { MarketTabs(tab, selectTab) }
            }
        }
        if (tabs == TabPlacement.RAIL) MarketRail(tab, selectTab)
        }
        importing?.let { (bytes, pkg) ->
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .6f)).clickable { MarketImport.pending = null }) {
                Box(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)).background(FolioColors.SecondaryBackground)
                        .clickable(enabled = false) {},
                ) {
                    // A file can carry its author's own signature now, so say which it is rather than assuming.
                    // Checking it hashes every file in the package and verifies a signature, so it happens once,
                    // off the main thread: in a composable it would run again on every redraw of the sheet, over
                    // as much as 20 MB.
                    val signing by produceState<com.mccal.folio.market.AuthorTrust.Result?>(null, pkg.id, pkg.version) {
                        value = withContext(session.io) { session.authorOf(pkg) }
                    }
                    // A release Folio takes a file only from an approved developer: said here, with Get off, rather
                    // than after Get. Read off the main thread for the same reason as the signature above.
                    val approvedFile by produceState<Boolean?>(null, pkg.id, pkg.version) {
                        value = withContext(session.io) { session.approvedFile(pkg) }
                    }
                    val importHost = hostFor(pkg.manifest)
                    MarketInstallSheet(
                        manifest = pkg.manifest,
                        origin = InstallOrigin(
                            line = when (signing) {
                                null -> stringResource(R.string.from_a_file_you_opened_checking_who_made)
                                is com.mccal.folio.market.AuthorTrust.Result.Signed,
                                is com.mccal.folio.market.AuthorTrust.Result.FirstTime,
                                -> stringResource(R.string.from_a_file_you_opened_signed_by_its)
                                else -> stringResource(R.string.from_a_file_you_opened)
                            },
                            checksum = null,
                            // Nothing is claimed while the check is still running: an empty warning for a moment
                            // is better than one that says the wrong thing and then corrects itself.
                            warning = when (signing) {
                                null, is com.mccal.folio.market.AuthorTrust.Result.Signed -> null
                                is com.mccal.folio.market.AuthorTrust.Result.FirstTime ->
                                    stringResource(R.string.folio_will_remember_this_developer_s_key)
                                else -> stringResource(R.string.text_1_s_only_open_packages_from_someone_you, signing!!.message)
                            },
                        ),
                        onGet = {
                            MarketImport.pending = null
                            MarketWork.install(pkg.manifest.id, pkg.manifest.name.english, context.getString(R.string.folio_couldn_t_finish_that_install)) { session.installFile(bytes) }
                        },
                        onCancel = { MarketImport.pending = null },
                        host = importHost,
                        onGetHost = { MarketImport.pending = null; importHost?.let { getHost(it.id, it.name) } },
                        checks = session.compatibility(pkg.manifest, pkg.changes),
                        blocked = if (approvedFile == false) {
                            listOf(stringResource(R.string.text_1_s_isn_t_from_an_approved_developer, pkg.manifest.name.english))
                        } else emptyList(),
                    )
                }
            }
        }
        if (addingSource) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .6f)).clickable { addingSource = false; sourceUrlRefused = false }) {
                Box(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)).background(FolioColors.SecondaryBackground)
                        .clickable(enabled = false) {},
                ) {
                    MarketAddSourceSheet(
                        url = sourceUrl,
                        onUrl = { sourceUrl = it; sourceUrlRefused = false },
                        error = stringResource(R.string.a_source_address_has_to_be_https).takeIf { sourceUrlRefused },
                        onNext = next@{
                            val typed = sourceUrl
                            if (!sourceAddressUsable(typed)) {
                                sourceUrlRefused = true
                                return@next
                            }
                            addingSource = false
                            scope.launch {
                                when (val result = session.sources.inspect(typed)) {
                                    is RefreshResult.NeedsTrust -> trusting = result
                                    is RefreshResult.Failed -> say(MarketText.standalone(result.message))
                                    else -> {
                                        statuses = withContext(session.io) { session.sources.cached() }
                                        say(context.getString(R.string.that_source_is_already_set_up))
                                    }
                                }
                            }
                        },
                        onCancel = { addingSource = false; sourceUrlRefused = false },
                    )
                }
            }
        }
        trusting?.let { request ->
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .6f))) {
                Box(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)).background(FolioColors.SecondaryBackground),
                ) {
                    MarketTrustSheet(
                        url = request.url,
                        key = request.key,
                        previous = request.previous,
                        onTrust = {
                            trusting = null
                            scope.launch {
                                val result = session.sources.trust(request.url, request.key)
                                statuses = withContext(session.io) { session.sources.cached() }
                                sourceUrl = ""
                                say(refreshMessage(context, Source(request.url), result))
                                refresh()
                            }
                        },
                        onCancel = { trusting = null },
                    )
                }
            }
        }
        choosing?.let { key ->
            entries.firstOrNull { it.listingKey == key }?.entry?.manifest?.let { manifest ->
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .6f)).clickable { choosing = null }) {
                    Box(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                            .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)).background(FolioColors.SecondaryBackground)
                            .clickable(enabled = false) {},
                    ) {
                        val listing = entries.first { it.listingKey == key }
                        val offer = MarketApkInstall.offer(listing.source, listing.entry, session.prefs.installApps, listing.unavailable)
                        MarketExternalSheet(
                            manifest = manifest,
                            signed = listing.source.kind != Source.Kind.LOCAL_DEV,
                            unverifiable = MarketApkInstall.cannotVerify(listing.source, listing.entry, session.prefs.installApps, listing.unavailable),
                            settingOff = offer == MarketApkInstall.Offer.TURN_ON_FIRST,
                            onInstallHere = when (offer) {
                                MarketApkInstall.Offer.INSTALL -> { { choosing = null; installApp(listing) } }
                                MarketApkInstall.Offer.TURN_ON_FIRST -> { { choosing = null; turningOn = { installApp(listing) } } }
                                MarketApkInstall.Offer.NONE -> null
                            },
                            onPick = { from ->
                                choosing = null
                                if (!MarketExternalApp.install(context, from)) {
                                    say(context.getString(R.string.folio_couldn_t_open_1_s_on_this_phone,
                                        context.getString(MarketExternalApp.label(from.store))))
                                }
                            },
                            onCancel = { choosing = null },
                        )
                    }
                }
            }
        }
        confirming?.let { key ->
            entries.firstOrNull { it.listingKey == key }?.let { entry ->
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .6f)).clickable { confirming = null }) {
                    Box(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                            .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)).background(FolioColors.SecondaryBackground)
                            .clickable(enabled = false) {},
                    ) {
                        val sheetHost = hostFor(entry.entry.manifest)
                        // What it needs, from sources the person has. Only planned when something is missing: most packages need nothing.
                        val sheetChecks = remember(entry, installed) { entry.entry.manifest?.let { session.compatibility(it) }.orEmpty() }
                        val needsMore = sheetChecks.any { it is com.mccal.folio.market.CompatCheck.Needs && it.missing.isNotEmpty() }
                        // Planned again when a source refresh changes the listings, so the sheet never shows an older plan than Get runs.
                        val sheetPlan = remember(entry, installed, needsMore, entries) { if (needsMore) session.plan(listOf(entry)) else null }
                        val nameOf = remember(entries, installed) { { id: String -> entries.firstOrNull { it.id == id }?.name ?: installed[id]?.name ?: id } }
                        MarketInstallSheet(
                            entry = entry.entry,
                            builtIn = entry.source.kind == Source.Kind.BUILT_IN,
                            onGet = { apply(entry, sheetPlan) },
                            onCancel = { confirming = null },
                            host = sheetHost,
                            onGetHost = { confirming = null; sheetHost?.let { getHost(it.id, it.name) } },
                            // The Needs line goes quiet when the plan fills it; "Also installs" says what with.
                            checks = if (sheetPlan is com.mccal.folio.market.DependencyPlan.Ready) entry.entry.manifest?.let { session.listingCompatibility(it) }.orEmpty() else sheetChecks,
                            alsoInstalls = (sheetPlan as? com.mccal.folio.market.DependencyPlan.Ready)?.alsoInstalls.orEmpty(),
                            blocked = planProblems(sheetPlan, nameOf),
                            onQueue = { enqueue(entry) },
                            updatingFrom = installed[entry.id]?.version?.takeIf { entry.entry.version > it }?.text,
                        )
                    }
                }
            }
        }
        androidx.compose.animation.AnimatedContent(reviewing, Modifier.fillMaxSize(), label = "market review",
            transitionSpec = {
                androidx.compose.animation.fadeIn(FolioMotion.fadeInSpec(marketStill)).togetherWith(androidx.compose.animation.fadeOut(FolioMotion.fadeOutSpec(marketStill)))
            }) { reviewShown ->
        if (reviewShown) {
            val queue = MarketQueueHolder.queue
            // Taking the last change out closes Review: there is nothing left to confirm.
            LaunchedEffect(queue.isEmpty()) { if (queue.isEmpty()) reviewing = false }
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .6f)).clickable { reviewing = false }) {
                Box(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)).background(FolioColors.SecondaryBackground)
                        .clickable(enabled = false) {},
                ) {
                    val byKey = remember(entries) { entries.associateBy { it.listingKey } }
                    val nameOf = remember(entries, installed) { { id: String -> entries.firstOrNull { it.id == id }?.name ?: installed[id]?.name ?: id } }
                    val reviewPlan = remember(queue, entries, installed) { session.planQueue(queue, byKey, installed.keys) }
                    MarketReviewSheet(
                        queue = queue,
                        plan = reviewPlan,
                        problems = planProblems(reviewPlan, nameOf),
                        installed = installed,
                        versionOf = { key -> byKey[key]?.entry?.version?.toString() },
                        onTakeOut = { id -> MarketQueueHolder.queue = MarketQueueHolder.queue.remove(id) },
                        onClear = { MarketQueueHolder.queue = MarketQueueHolder.queue.clear(); reviewing = false },
                        onConfirm = { ready ->
                            reviewing = false
                            runPlan(ready, ready.steps.lastOrNull()?.id ?: ready.removing.firstOrNull()?.id ?: "queue", confirmed = queue)
                        },
                    )
                }
            }
        }
        }
        val console = MarketWork.console
        if (MarketWork.consoleShown && console != null) {
            // Back and the scrim hide it; neither stops the batch, which goes on as an install does.
            BackHandler { MarketWork.consoleShown = false }
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .6f)).clickable { MarketWork.consoleShown = false }) {
                Box(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)).background(FolioColors.SecondaryBackground)
                        .clickable(enabled = false) {},
                ) {
                    MarketConsoleSheet(
                        console = console,
                        canUndo = batchUndo != null,
                        backToReview = !MarketQueueHolder.queue.isEmpty(),
                        onHide = { MarketWork.consoleShown = false },
                        onDone = { MarketWork.closeConsole() },
                        onCopy = {
                            // Android 13 and later confirm a copy themselves; before that, a short toast does.
                            context.getSystemService(android.content.ClipboardManager::class.java)
                                ?.setPrimaryClip(android.content.ClipData.newPlainText("Folio Market log", console.text())) // english-only
                            if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) {
                                android.widget.Toast.makeText(context, R.string.market_console_log_copied, android.widget.Toast.LENGTH_SHORT).show()
                            }
                        },
                        onUndo = {
                            batchUndo?.let { undoWholeBatch(it) }
                            MarketWork.closeConsole()
                        },
                        onBackToReview = {
                            MarketWork.closeConsole()
                            reviewing = true
                        },
                    )
                }
            }
        }
        if (index == null) {
            Text(
                stringResource(R.string.folio_couldn_t_read_its_own_packages),
                color = Color.White, modifier = Modifier.align(Alignment.Center).padding(FolioSpace.HUGE.dp),
            )
        }
    }
    }
}

@Composable
private fun MarketTabs(selected: MarketTab, onSelect: (MarketTab) -> Unit) {
    // A flat bar under a hairline, with no pill: the selected tab is its filled icon and the accent, as in Sileo.
    val line = Color.White.copy(alpha = .12f)
    Box(Modifier.fillMaxWidth().background(FolioColors.SecondaryBackground)
        .drawBehind { drawLine(line, Offset(0f, 0f), Offset(size.width, 0f), strokeWidth = 1.dp.toPx()) }
        .padding(vertical = FolioSpace.SNUG.dp)) {
        Row(Modifier.fillMaxWidth()) {
            for (tab in MarketTab.entries) {
                Column(
                    Modifier.weight(1f).marketTab(tab, onSelect).heightIn(min = FolioRow.ACTION.dp).padding(vertical = FolioSpace.TINY.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) { MarketTabIcon(tab, tab == selected); MarketTabLabel(tab, tab == selected) }
            }
        }
    }
}

/**
 * The tabs on the long edge, for a window too short for a bar underneath (the Fold8 cover screen rotated). The
 * content keeps the height it has, which is the scarce direction there.
 */
@Composable
internal fun MarketRail(selected: MarketTab, onSelect: (MarketTab) -> Unit) {
    val glide = rememberGlide(selected.ordinal)
    var itemHeight by remember { mutableIntStateOf(0) }
    BoxWithConstraints(Modifier.width(76.dp).fillMaxHeight().background(FolioColors.SecondaryBackground)) {
    // A short window (a flip's cover, a phone on its side) cannot hold five tabs at their usual height: the tabs share what the rail
    // has and tighten their padding, so the pill stays inside the rail and every label shows. A tall window is unchanged.
    // What is left of the rail after five icons, one line of label each (it grows with the font scale) and the rail's own padding,
    // shared by the ten paddings above and below the tabs, never more than the usual.
    val fontScale = LocalDensity.current.fontScale
    // Shorter still (the keyboard up on a cover lying on its side), the names don't fit even then and were cut in half: the tabs are
    // icons alone, each still named for TalkBack, and the names come back with the room.
    val label = 26f + 18f * fontScale
    val named = maxHeight.value >= 16f + 5f * label
    val itemPad = ((maxHeight.value - 16f - 5f * (if (named) label else 26f)) / 10f).coerceIn(0f, FolioSpace.COMPACT.toFloat()).dp
    // Shortest of all, five icons can't each keep a finger's 48 dp: they keep it anyway and the rail scrolls, following the tab that's open.
    // Each tab's tap is inside 2 dp of space above and below.
    val tabMin = FolioTouch.MIN + 4
    val crowded = !named && maxHeight.value < 16f + 5f * tabMin
    val scroll = rememberScrollState()
    val reduceMotion = LocalReduceMotion.current
    LaunchedEffect(selected, crowded, itemHeight) {
        if (!crowded || itemHeight == 0) return@LaunchedEffect
        val top = itemHeight * selected.ordinal
        val target = when {
            top < scroll.value -> top
            top + itemHeight > scroll.value + scroll.viewportSize -> top + itemHeight - scroll.viewportSize
            else -> return@LaunchedEffect
        }.coerceIn(0, scroll.maxValue)
        if (reduceMotion) scroll.scrollTo(target) else scroll.animateScrollTo(target, FolioMotion.spring(FolioMotion.Glide))
    }
    Column(
        Modifier.fillMaxSize().padding(vertical = FolioSpace.SMALL.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().weight(1f, fill = false).then(if (crowded) Modifier.verticalScroll(scroll) else Modifier)) {
            if (FolioMotion.v2 && itemHeight > 0) Box(
                Modifier.fillMaxWidth().height(with(LocalDensity.current) { itemHeight.toDp() })
                    .graphicsLayer { translationY = glide.value * itemHeight }
                    .padding(horizontal = 6.dp, vertical = 2.dp)
                    .background(LocalAccent.current.fill.copy(alpha = .22f), RoundedCornerShape(FolioRadius.CONTROL.dp)),
            )
            Column(Modifier.fillMaxWidth()) {
                for ((index, tab) in MarketTab.entries.withIndex()) {
                    Column(
                        Modifier.fillMaxWidth().then(if (crowded) Modifier.height(tabMin.dp) else Modifier.weight(1f, fill = false))
                            .then(if (named) Modifier else Modifier.heightIn(min = tabMin.dp))
                            .then(if (index == 0) Modifier.onSizeChanged { itemHeight = it.height } else Modifier)
                            .padding(horizontal = 6.dp, vertical = 2.dp).clip(RoundedCornerShape(FolioRadius.CONTROL.dp))
                            .marketTab(tab, onSelect).padding(vertical = itemPad),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        if (named) { MarketTabIcon(tab, tab == selected); MarketTabLabel(tab, tab == selected) }
                        else {
                            val name = stringResource(tab.label)
                            val on = tab == selected
                            Box(Modifier.semantics { contentDescription = name; this.selected = on }) { MarketTabIcon(tab, on) }
                        }
                    }
                }
            }
        }
    }
    }
}

/**
 * A labelled sidebar instead of a tab bar, the way iPad Settings and the App Store use the width they have. The
 * selected row is a rounded highlight, inset from the edges like the sidebar rows in Folio's own Settings.
 */
@Composable
private fun MarketSidebar(selected: MarketTab, onSelect: (MarketTab) -> Unit) {
    val glide = rememberGlide(selected.ordinal)
    var rowHeight by remember { mutableIntStateOf(0) }
    val gap = with(LocalDensity.current) { FolioSpace.HAIR.dp.toPx() }
    Column(
        Modifier.width(marketSidebarWidthDp(LocalDensity.current.fontScale).dp).fillMaxHeight().background(FolioColors.SecondaryBackground)
            .windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = FolioSpace.SMALL.dp, vertical = FolioSpace.MEDIUM.dp),
        verticalArrangement = Arrangement.spacedBy(FolioSpace.HAIR.dp),
    ) {
        Text(
            stringResource(R.string.market), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = FolioSpace.MEDIUM.dp, top = FolioSpace.TINY.dp, bottom = FolioSpace.COMPACT.dp),
        )
        // With the motion pass on, one highlight glides between rows; otherwise each row paints its own.
        Box(Modifier.fillMaxWidth()) {
        if (FolioMotion.v2 && rowHeight > 0) Box(
            Modifier.fillMaxWidth().height(with(LocalDensity.current) { rowHeight.toDp() })
                .graphicsLayer { translationY = glide.value * (rowHeight + gap) }
                .background(LocalAccent.current.fill, RoundedCornerShape(FolioRadius.CONTROL.dp)),
        )
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(FolioSpace.HAIR.dp)) {
        for ((index, tab) in MarketTab.entries.withIndex()) {
            val on = tab == selected
            Row(
                Modifier.fillMaxWidth().then(if (index == 0) Modifier.onSizeChanged { rowHeight = it.height } else Modifier)
                    .clip(RoundedCornerShape(FolioRadius.CONTROL.dp))
                    .background(if (on && !FolioMotion.v2) LocalAccent.current.fill else Color.Transparent)
                    .marketTab(tab, onSelect).heightIn(min = FolioRow.ACTION.dp).padding(horizontal = FolioSpace.MEDIUM.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    tab.icon, contentDescription = null, modifier = Modifier.size(20.dp),
                    tint = if (on) Color.White else Color.White.copy(alpha = .55f),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    stringResource(tab.label), color = if (on) Color.White else Color.White.copy(alpha = .85f),
                    // A tab's name is a short word: it follows the font to 1.3 times with the sidebar growing to hold it (A11Y-13),
                    // and it never breaks inside a word ("Feature" / "d" at 200%); one line, ending in an ellipsis if still too long.
                    fontSize = cappedSp(FolioType.SUBHEAD),
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
        }
        }
        }
    }
}

/** One tab is one control wherever it's drawn, so the tag and the spoken label don't depend on the layout. */
@Composable
private fun Modifier.marketTab(tab: MarketTab, onSelect: (MarketTab) -> Unit) =
    clickable(onClickLabel = stringResource(tab.label)) { onSelect(tab) }.testTag("market-tab-${tab.name.lowercase()}")

@Composable
private fun MarketTabIcon(tab: MarketTab, on: Boolean) = Icon(
    if (on) tab.icon else tab.outline, contentDescription = null, modifier = Modifier.size(22.dp),
    tint = if (on) LocalAccent.current.ink else Color.White.copy(alpha = .55f),
)

@Composable
private fun MarketTabLabel(tab: MarketTab, on: Boolean) = Text(
    stringResource(tab.label), color = if (on) LocalAccent.current.ink else Color.White.copy(alpha = .55f),
    // A tab's name is one word that cannot wrap, so it stops growing at 1.3 times (A11Y-13); at 200% it read "Featur...".
    fontSize = cappedSp(FolioType.CAPTION),
    maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
)

/**
 * A section's name over its rows: plain words in the muted ink, not the small capitals of an inset group. Sileo and the
 * App Store put rows straight on the page with a hairline between them.
 */
@Composable
private fun MarketSectionLabel(text: String) {
    val look = LocalMarketLook.current
    if (!look.classic) { MarketLookSectionLabel(text, look); return }
    Text(text, color = Color.White.copy(alpha = .55f), fontSize = FolioType.SUBHEAD.sp,
        modifier = Modifier.padding(top = FolioSpace.COMPACT.dp, bottom = FolioSpace.TINY.dp))
}

/** Rows on the page with no card behind them. Each row draws its own hairline ([marketRowDivider]). */
@Composable
private fun MarketFlatGroup(modifier: Modifier = Modifier, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth(), content = content)
}

/** One item of the Market's list: with [motion] it glides to its new place and fades in and out ([settle]); without, it stays put. */
private fun androidx.compose.foundation.lazy.LazyListScope.marketItem(key: String, motion: Boolean, content: @Composable () -> Unit) =
    item(key = key) { Box(if (motion) settle() else Modifier) { content() } }

/** The hairline under a row, starting where its text does ([inset]) so the icon column reads as one. */
private fun Modifier.marketRowDivider(inset: androidx.compose.ui.unit.Dp) = drawBehind {
    val y = size.height - .5.dp.toPx()
    drawLine(Color.White.copy(alpha = .10f), Offset(inset.toPx(), y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
}

/** A full-width hairline along the bottom edge: what separates the package page's top bar from the page. */
private fun Modifier.marketBottomHairline() = marketRowDivider(0.dp)

@Composable
private fun MarketList(
    session: MarketSession,
    tab: MarketTab,
    state: LazyListState,
    columns: Int,
    index: RepoIndex?,
    statuses: List<SourceStatus>,
    localDevAllowed: Boolean,
    openSourceUrl: String?,
    onOpenSource: (String) -> Unit,
    onAddSource: () -> Unit,
    onAddLocalDev: () -> Unit,
    folioBeta: Boolean,
    entries: List<MarketEntry>,
    installed: Map<String, InstalledPackage>,
    openKey: String?,
    busyId: String?,
    style: FeaturedStyle,
    onStyle: (FeaturedStyle) -> Unit,
    onIntroduce: () -> Unit,
    onGuide: () -> Unit,
    onOpen: (String) -> Unit,
    onGet: (MarketEntry) -> Unit,
    onRemove: (String, String) -> Unit,
    onTryAgain: (String, String) -> Unit,
    onChanged: () -> Unit = {},
    /** Reads every source again, for the Retry when none of them could be reached. */
    onRetrySources: () -> Unit = {},
    /** What is typed in the Packages search. Held by the screen: this list leaves the composition while a package is open. */
    query: String = "",
    onQuery: (String) -> Unit = {},
    /** Switches the Market's tab, for the Browse packages action when nothing is installed. */
    onTab: (MarketTab) -> Unit = {},
    /** Packages whose updates the person ignores: left out of Updates and Update All, and labeled on Installed. */
    held: Set<String> = emptySet(),
    /** Update All: the updates to put in the Review queue. */
    onUpdateAll: (List<com.mccal.folio.market.MarketQueue.QueuedChange>) -> Unit = {},
    /** The Look, for the Market's own settings when the launcher's aren't there. */
    look: MarketLook = MarketLook.CLASSIC,
    onLook: (MarketLook) -> Unit = {},
    /** Full-screen pages, for the same settings. */
    fullPages: Boolean = false,
    onFullPages: (Boolean) -> Unit = {},
) {
    // A package is an update when a source offers a higher version than the one installed. An app of its own is
    // never in [installed] - Android has it, not Folio - so its version is asked of Android, and only for the
    // listings that are apps.
    val context = androidx.compose.ui.platform.LocalContext.current
    val listScope = rememberCoroutineScope()
    // The last automatic updates, newest first; the newest of each package can be undone while it is still the installed version.
    var autoUpdated by remember { mutableStateOf(session.autoUpdates.recent().filter { !it.undone }) }
    val appsChanged = LocalAppsChanged.current
    val appUpdates = remember(entries, appsChanged) { entries.filter { MarketAppUpdate.offered(context, it) != null } }
    // Apps of their own that are on the phone are installed too, so Installed lists them, with Open.
    val appsOnPhone = remember(entries, appsChanged) {
        entries.filter { MarketExternalApp.isExternal(it.entry.manifest) && MarketExternalApp.installedAppId(context, it.entry.manifest, appsChanged) != null }.toSet()
    }
    // Only what this Folio can put on is an update. A newer version that needs a later Folio stays with the installed
    // rows, saying so, rather than offering Update and then refusing it.
    val offers = remember(entries, installed) { entries.associateWith { session.updateOffer(it, installed[it.id]) } }
    // The same list the update notice reads and Update All queues ([offeredUpdates]): a pulled or impostor listing is
    // never shown as an Update, and neither is one whose updates the person ignores.
    val builtInIds = remember(index) { index?.packages.orEmpty().map { it.id }.toSet() }
    val packageUpdates = offeredUpdates(entries, installed, held, builtInIds) { offers[it] }
    val updates = packageUpdates + appUpdates
    // An app of its own opens its store instead, so Update All counts and queues the packages.
    val updateAll = remember(packageUpdates) { updateAllChanges(packageUpdates) }
    val waiting = entries.filter { offers[it] == UpdateOffer.NEEDS_NEWER_FOLIO || offers[it] == UpdateOffer.CANNOT }.toSet()
    // Updates that need a newer Folio are listed apart, under "Waiting for Folio": no Update button, and Update All skips them.
    val waitingRows = waitingForFolio(entries, installed, held, builtInIds) { offers[it] }
    // What changed in each, from the package's own page. A page nobody opened is read here, once, so a row can say it
    // (nothing is shown when a package has no notes). [pagesRead] makes the rows read again when one arrives.
    var pagesRead by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    LaunchedEffect(packageUpdates, waitingRows) {
        var got = false
        for (e in packageUpdates + waitingRows) {
            if (MarketPagesRead.get(e.source.url, e.id, e.entry.version) != null) continue
            session.pageOf(e.source, e.entry)?.let { MarketPagesRead.put(e.source.url, e.id, e.entry.version, it); got = true }
        }
        if (got) pagesRead++
    }
    fun noteFor(e: MarketEntry): String? = pagesRead.let { MarketPagesRead.get(e.source.url, e.id, e.entry.version)?.let { page -> updateChangelogLine(page, e.entry.version) } }
    // What the chips under the search offer: only tools that something listed here uses.
    val accessNames = com.mccal.folio.market.AccessTool.entries.associateWith { stringResource(accessLabel(it)) }
    val accessUsed = remember(entries) { entries.flatMap { it.entry.manifest?.systemAccess?.all.orEmpty() }.toSortedSet().toList() }
    // Browse (Packages) can be searched; the other tabs show what they always did.
    val shown = when (tab) {
        MarketTab.FEATURED -> entries
        MarketTab.PACKAGES -> entries.filter { found ->
            val manifest = found.entry.manifest
            marketMatches(found.name, found.id, manifest?.author?.name?.english, manifest?.section?.id, query,
                access = manifest?.systemAccess?.all.orEmpty().flatMap { listOf(it.id, accessNames.getValue(it)) })
        }
        MarketTab.INSTALLED -> entries.filter { it.id in installed || it in appsOnPhone } - updates.toSet() - waitingRows.toSet()
        MarketTab.SOURCES, MarketTab.SETTINGS -> emptyList()
    }
    // Installed from a .foliopkg someone opened, and listed by no source: without these the package was on the phone
    // with no row to see or remove it by (found on the Fold8, 29 Sep 2026). No listing is made up for them.
    val fromFiles = if (tab != MarketTab.INSTALLED) emptyList()
        else installed.values.filter { pkg -> entries.none { it.id == pkg.id } }.sortedBy { it.name.lowercase() }
    val lookStyle = LocalMarketLook.current
    /** One package's row, for a look's groups and cards ([MarketLookGroup]); Classic draws its rows as it always has. */
    val lookRow: MarketLookRow<MarketEntry> = { entry, inset, divider ->
        MarketRow(
            session = session,
            entry = entry,
            installed = installed[entry.id],
            installedAll = installed,
            busy = entry.id == busyId,
            update = entry in waiting,
            held = tab == MarketTab.INSTALLED && entry.id in held && installed[entry.id] != null,
            selected = entry.listingKey == openKey,
            onOpen = { onOpen(entry.listingKey) },
            onGet = { onGet(entry) },
            onRemove = { onRemove(entry.id, entry.name) },
            inset = inset,
            divider = divider,
        )
    }
    // The Installed tab glides when a package is updated, removed or moves to another group, instead of jumping. Not in the
    // first frame of a tab, so changing tabs doesn't fade the whole list in.
    var tabShown by remember(tab) { mutableStateOf(false) }
    LaunchedEffect(tab) { androidx.compose.runtime.withFrameNanos { }; tabShown = true }
    val motion = tab == MarketTab.INSTALLED && tabShown
    val groupMotion = if (motion && !LocalReduceMotion.current) Modifier.animateContentSize(FolioMotion.spring(FolioMotion.Settle)) else Modifier
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = FolioSpace.LARGE.dp), state = state, verticalArrangement = Arrangement.spacedBy(FolioSpace.HAIR.dp)) {
        item {
            if (lookStyle.classic) Column(Modifier.padding(top = FolioSpace.MEDIUM.dp, bottom = FolioSpace.TINY.dp)) {
                if (tab == MarketTab.FEATURED) Text(stringResource(R.string.welcome_to_folio), color = Color.White.copy(alpha = .55f), fontSize = FolioType.FOOTNOTE.sp)
                Text(stringResource(tab.label), color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
            } else {
                MarketLookTitle(stringResource(tab.label), lookStyle, eyebrow = if (tab == MarketTab.FEATURED) stringResource(R.string.welcome_to_folio) else null)
            }
        }
        if (tab == MarketTab.PACKAGES) item(key = "search") {
            Column(Modifier.padding(bottom = FolioSpace.COMPACT.dp)) {
                MarketSearchField(query, onQuery)
                if (accessUsed.isNotEmpty()) MarketAccessChips(accessUsed.map(accessNames::getValue), query, onQuery)
            }
        }
        if (marketAllUnreachable(statuses) && tab != MarketTab.SOURCES && tab != MarketTab.SETTINGS) item(key = "all-unreachable") {
            FolioEmptyState(stringResource(R.string.market_sources_unreachable), Modifier.padding(vertical = FolioSpace.LARGE.dp), primary = Color.White, secondary = FolioGlass.secondary,
                action = { FolioButton(stringResource(R.string.retry), onRetrySources, tag = "market-retry") })
        }
        if (tab == MarketTab.PACKAGES && shown.isEmpty() && entries.isNotEmpty()) item(key = "no-match") {
            FolioEmptyState(stringResource(R.string.market_no_packages_match),
                Modifier.padding(vertical = FolioSpace.LARGE.dp).semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite },
                primary = Color.White, secondary = FolioGlass.secondary,
                action = if (query.isNotBlank()) ({ FolioButton(stringResource(R.string.clear_search), { onQuery("") }, tag = "market-search-clear") }) else null)
        }
        if (tab == MarketTab.FEATURED && index != null) {
            item(key = "featured") {
                // A look with a carousel shows the index's banners, when it has them and Featured isn't set to Calm.
                val banners = index.banners
                if (lookStyle.bannerCarousel && banners != null && style != FeaturedStyle.CALM) {
                    MarketBanners(
                        banners = banners,
                        // Folio's own packages only, for the same reason as below.
                        packages = index.packages,
                        style = lookStyle,
                        onOpenPackage = onOpen,
                        onOpenLink = { openMarketLink(context, it) },
                        picture = { path, modifier -> MarketImage(session, session.builtIn, path, modifier, framed = false) },
                        modifier = Modifier.padding(bottom = FolioSpace.SMALL.dp),
                    )
                } else MarketFeatured(
                    featured = index.featured,
                    // Folio's own packages only. The banners come from Folio's index, so what they point at has to
                    // come from there too, or a source could put itself in Folio's window by reusing an id.
                    packages = index.packages,
                    calm = style == FeaturedStyle.CALM,
                    onOpen = onOpen,
                    picture = { path, modifier -> MarketImage(session, session.builtIn, path, modifier, framed = false) },
                    hasPicture = { path -> MarketImages.bundled(session.source::asset, path) != null },
                )
            }
        }
        // Under the banners, so the guide is one tap away after it has been skipped.
        if (tab == MarketTab.FEATURED) item(key = "package-guide") { MarketGuideRow(onGuide) }
        if (tab == MarketTab.SOURCES) {
            item(key = "sources") {
                MarketSourcesTab(
                    builtInName = index?.name?.english ?: stringResource(R.string.folio),
                    builtInCount = entries.count { it.source.kind == Source.Kind.BUILT_IN },
                    statuses = statuses,
                    localDevAllowed = localDevAllowed,
                    openUrl = openSourceUrl,
                    onOpen = onOpenSource,
                    onAdd = onAddSource,
                    onAddLocalDev = onAddLocalDev,
                    folioBeta = folioBeta,
                )
            }
        }
        if (tab == MarketTab.SETTINGS) {
            item(key = "settings") { MarketOwnSettings(style = style, onStyle = onStyle, onIntroduce = onIntroduce, look = look, onLook = onLook, fullPages = fullPages, onFullPages = onFullPages) }
        }
        if (tab == MarketTab.INSTALLED && updates.isNotEmpty()) {
            marketItem("updates-label", motion) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { MarketSectionLabel(stringResource(R.string.updates)) }
                    if (updateAll.isNotEmpty()) {
                        val label = stringResource(R.string.update_all_n, updateAll.size)
                        val said = androidx.compose.ui.res.pluralStringResource(R.plurals.update_all_description, updateAll.size, updateAll.size)
                        androidx.compose.material3.TextButton(
                            onClick = { onUpdateAll(updateAll) },
                            modifier = Modifier.heightIn(min = FolioTouch.MIN.dp).testTag("update-all")
                                .semantics { contentDescription = said },
                        ) { ContentSwap(label, "update-all") { Text(it, fontSize = FolioType.SUBHEAD.sp) } }
                    }
                }
            }
            marketItem("updates", motion) {
                if (!lookStyle.classic) MarketLookGroup(lookStyle, updates, 1, groupMotion.padding(bottom = FolioSpace.COMPACT.dp)) { entry, inset, divider ->
                    MarketRow(
                        changelog = noteFor(entry),
                        session = session,
                        entry = entry,
                        installed = installed[entry.id],
                        installedAll = installed,
                        busy = entry.id == busyId,
                        update = true,
                        selected = entry.listingKey == openKey,
                        onOpen = { onOpen(entry.listingKey) },
                        onGet = { onGet(entry) },
                        onRemove = { onRemove(entry.id, entry.name) },
                        inset = inset,
                        divider = divider,
                    )
                } else MarketFlatGroup(groupMotion.padding(bottom = FolioSpace.COMPACT.dp)) {
                    for (entry in updates) {
                        MarketRow(
                            changelog = noteFor(entry),
                            session = session,
                            entry = entry,
                            installed = installed[entry.id],
                            installedAll = installed,
                            busy = entry.id == busyId,
                            update = true,
                            selected = entry.listingKey == openKey,
                            onOpen = { onOpen(entry.listingKey) },
                            onGet = { onGet(entry) },
                            onRemove = { onRemove(entry.id, entry.name) },
                        )
                    }
                }
            }
        }
        if (tab == MarketTab.INSTALLED && waitingRows.isNotEmpty()) {
            marketItem("waiting-label", motion) { MarketSectionLabel(stringResource(R.string.market_waiting_for_folio)) }
            marketItem("waiting", motion) {
                val waitingRow: MarketLookRow<MarketEntry> = { entry, inset, divider ->
                    val needs = folioNeeded(entry.entry.manifest?.let { session.listingCompatibility(it) }.orEmpty())
                    MarketRow(
                        changelog = noteFor(entry),
                        session = session,
                        entry = entry,
                        installed = installed[entry.id],
                        installedAll = installed,
                        busy = false,
                        update = true,
                        waitingForFolio = true,
                        needsLine = if (needs != null) stringResource(R.string.market_waiting_needs_folio, needs) else stringResource(R.string.market_waiting_needs_newer_folio),
                        selected = entry.listingKey == openKey,
                        onOpen = { onOpen(entry.listingKey) },
                        onGet = {},
                        onRemove = {},
                        inset = inset,
                        divider = divider,
                    )
                }
                if (!lookStyle.classic) MarketLookGroup(lookStyle, waitingRows, 1, groupMotion.padding(bottom = FolioSpace.COMPACT.dp), waitingRow)
                else MarketFlatGroup(groupMotion.padding(bottom = FolioSpace.COMPACT.dp)) {
                    for (entry in waitingRows) waitingRow(entry, 0.dp, true)
                }
            }
        }
        if (tab == MarketTab.INSTALLED && autoUpdated.isNotEmpty()) {
            marketItem("recent-label", motion) { MarketSectionLabel(stringResource(R.string.updated_recently)) }
            marketItem("recent", motion) {
                MarketFlatGroup(groupMotion.padding(bottom = FolioSpace.COMPACT.dp)) {
                    autoUpdated.forEach { u ->
                        // Undo only on a package's newest update, and only while the version it made is still the one installed.
                        val canUndo = autoUpdated.first { it.id == u.id } == u && installed[u.id]?.let { it.version == u.to && it.enabled } == true
                        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = FolioSpace.LARGE.dp, vertical = FolioSpace.SMALL.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(u.name, color = Color.White, fontSize = FolioType.BODY.sp)
                                Text(stringResource(R.string.version_from_to, u.from.text, u.to.text), color = Color.White.copy(alpha = .75f), fontSize = FolioType.FOOTNOTE.sp)
                            }
                            if (canUndo) androidx.compose.material3.TextButton(onClick = {
                                listScope.launch {
                                    // Through the same one-at-a-time slot as installs and automatic updates: both rewrite the whole list of installed packages.
                                    if (MarketWork.exclusive("undo:${u.id}") { session.undoAutoUpdate(u) } == true) {
                                        autoUpdated = session.autoUpdates.recent().filter { !it.undone }; onChanged()
                                    }
                                }
                            }, modifier = Modifier.testTag("undo-auto-update-${u.id}")) { Text(stringResource(R.string.undo)) }
                        }
                    }
                }
            }
        }
        if (shown.isEmpty() && tab == MarketTab.INSTALLED && updates.isEmpty() && waitingRows.isEmpty() && fromFiles.isEmpty()) {
            marketItem("installed-empty", motion) {
                FolioEmptyState(stringResource(R.string.nothing_yet_themes_and_tweaks_you_get), Modifier.padding(vertical = FolioSpace.XXL.dp),
                    primary = Color.White, secondary = FolioGlass.secondary,
                    action = { FolioButton(stringResource(R.string.market_browse_packages), { onTab(MarketTab.PACKAGES) }, tag = "market-installed-browse") })
            }
        }
        for (section in Section.entries) {
            val inSection = shown.filter { it.entry.manifest?.section == section }
            if (inSection.isEmpty()) continue
            marketItem("label-${section.id}", motion) { MarketSectionLabel(section.id.replaceFirstChar(Char::uppercase)) }
            marketItem("group-${section.id}", motion) {
                if (!lookStyle.classic) MarketLookGroup(lookStyle, inSection, columns, groupMotion.padding(bottom = FolioSpace.COMPACT.dp), lookRow)
                else MarketFlatGroup(groupMotion.padding(bottom = FolioSpace.COMPACT.dp)) {
                    // Row by row, left to right, so reading order and TalkBack's order stay the list's order.
                    for (pair in inSection.chunked(columns)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            for (entry in pair) {
                                Box(Modifier.weight(1f)) {
                                    MarketRow(
                                        session = session,
                                        entry = entry,
                                        installed = installed[entry.id],
                                        installedAll = installed,
                                        busy = entry.id == busyId,
                                        update = entry in waiting,
                                        held = tab == MarketTab.INSTALLED && entry.id in held && installed[entry.id] != null,
                                        selected = entry.listingKey == openKey,
                                        onOpen = { onOpen(entry.listingKey) },
                                        onGet = { onGet(entry) },
                                        onRemove = { onRemove(entry.id, entry.name) },
                                    )
                                }
                            }
                            // An odd last row keeps its half, so rows line up down both columns.
                            repeat(columns - pair.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
        if (fromFiles.isNotEmpty()) {
            marketItem("label-files", motion) { MarketSectionLabel(stringResource(R.string.opened_from_files)) }
            marketItem("group-files", motion) {
                MarketFlatGroup(groupMotion.padding(bottom = FolioSpace.COMPACT.dp)) {
                    for (pkg in fromFiles) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = FolioSpace.COMFY.dp, vertical = FolioSpace.COMPACT.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(pkg.name, color = Color.White, fontSize = FolioType.CALLOUT.sp)
                                // Taken by a beta before slots were refused: it stays, with its settings, and says why it's refused now.
                                val refused = remember(pkg) { compatSummary(compatLines(session.installedChecks(pkg))) }
                                if (!pkg.enabled) {
                                    // A listed package is put back on its page; one from a file has no page, so its
                                    // row says what happened and offers the same Try Again.
                                    if (refused != null) {
                                        // Off and refused: the line below says why, and Try Again would only be refused.
                                        Text(stringResource(R.string.off), color = FolioColors.Warning, fontSize = FolioType.FOOTNOTE.sp)
                                    } else if (pkg.offCause == com.mccal.folio.market.InstalledPackage.OffCause.PULLED) {
                                        Text(stringResource(R.string.pulled_by_its_source), color = FolioColors.Warning, fontSize = FolioType.FOOTNOTE.sp)
                                    } else if (pkg.offCause == com.mccal.folio.market.InstalledPackage.OffCause.UNAPPROVED) {
                                        // Try Again can't help: only a signed copy, got again, goes back on.
                                        Text(stringResource(R.string.not_from_an_approved_developer), color = FolioColors.Warning, fontSize = FolioType.FOOTNOTE.sp)
                                    } else if (pkg.offCause == com.mccal.folio.market.InstalledPackage.OffCause.UNCHECKED || session.needsCheck(pkg)) {
                                        Text(stringResource(R.string.market_needs_check), color = FolioColors.Warning, fontSize = FolioType.FOOTNOTE.sp)
                                        // A file names no source, so no list will have it: opening it again is what checks it.
                                        if (session.canTryAgain(pkg)) TryAgainButton(pkg.name, onClick = { onTryAgain(pkg.id, pkg.name) })
                                    } else {
                                        Text(stringResource(R.string.turned_off_after_a_crash), color = FolioColors.Warning, fontSize = FolioType.FOOTNOTE.sp)
                                        // Not until its check has been read: a row never offers to turn on what may be refused.
                                        if (session.canTryAgain(pkg)) TryAgainButton(pkg.name, onClick = { onTryAgain(pkg.id, pkg.name) })
                                    }
                                } else {
                                    Text("${pkg.version} · ${stringResource(R.string.from_a_file_you_opened).trimEnd('.', '。')}",
                                        color = Color.White.copy(alpha = .55f), fontSize = FolioType.FOOTNOTE.sp)
                                }
                                refused?.let { Text(it.rowText(), color = it.rowColor(), fontSize = FolioType.FOOTNOTE.sp) }
                            }
                            MarketActionButton(R.string.remove, pkg.name, onClick = { onRemove(pkg.id, pkg.name) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MarketRow(
    session: MarketSession,
    entry: MarketEntry,
    installed: InstalledPackage?,
    /** Everything installed, which a compatibility answer reads (a dependency, a conflict), so it is recomputed when it changes. */
    installedAll: Map<String, InstalledPackage> = emptyMap(),
    busy: Boolean,
    selected: Boolean,
    onOpen: () -> Unit,
    onGet: () -> Unit,
    onRemove: () -> Unit,
    update: Boolean = false,
    /** The space to keep at both ends when the row sits in a card; none on the flat lists, where the page pads it. */
    inset: androidx.compose.ui.unit.Dp = 0.dp,
    /** Off for a card's last row, whose hairline would run into the rounded corner. */
    divider: Boolean = true,
    /** The person ignores this package's updates: the row says so. */
    held: Boolean = false,
    /** On an Updates row: the first line of what changed in the offered version, from a page already read. */
    changelog: String? = null,
    /**
     * An update that needs a newer Folio ("Waiting for Folio"): no Update button, and the row says what it needs and that
     * the version on the phone keeps working. [needsLine] is those words.
     */
    waitingForFolio: Boolean = false,
    needsLine: String? = null,
) {
    val name = entry.name
    val author = entry.shown?.author?.name?.english.orEmpty()
    val openLabel = stringResource(R.string.open_1_s, name)
    val external = MarketExternalApp.isExternal(entry.entry.manifest)
    val appUpdate = if (external) appUpdateFor(entry) else null
    // Whether it can be had here, before the person taps. A package already on the phone has been through that, unless
    // this row offers a newer version of it: that version can need more than the one installed did. One a beta took
    // before slots were refused still says so, and keeps its Remove.
    val checks = remember(entry, installed, installedAll, update, MarketWork.busyId) {
        if (installed == null || update) entry.entry.manifest?.let { session.listingCompatibility(it) }.orEmpty() else session.installedChecks(installed)
    }
    val compat = remember(checks) { compatLines(checks) }
    // The same verdict the installer refuses on, and the install sheet and package page read.
    val verdict = remember(checks) { com.mccal.folio.market.PackageCompatibility.verdict(checks) }
    // 44 dp in Classic; a look may draw it larger. In a look the icon also travels to the package page ([marketSharedIcon]).
    val iconSize = LocalMarketLook.current.iconSize.dp
    Row(
        Modifier.fillMaxWidth()
            .background(if (selected) Color.White.copy(alpha = .06f) else Color.Transparent)
            .clickable(onClickLabel = openLabel, onClick = onOpen)
            // The icon lines up with the page title, and the hairline starts under the text (icon 44 dp plus its 12 dp gap).
            .then(if (divider) Modifier.marketRowDivider(inset + iconSize + 12.dp) else Modifier)
            .padding(horizontal = inset, vertical = FolioSpace.COMPACT.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(marketSharedIcon(entry.listingKey)) {
            PackageIcon(session, entry, iconSize)
            // Sileo's trick: what you have of this shows on its icon, so the row reads at a glance.
            val badge = when {
                (update && !verdict.stopsGet) || appUpdate != null -> MarketBadge.UPDATE
                installed != null && !entry.unavailable && !external -> MarketBadge.INSTALLED
                else -> null
            }
            if (badge != null) MarketStateBadge(badge, Modifier.align(Alignment.BottomEnd).offset(x = 4.dp, y = 4.dp))
        }
        Spacer(Modifier.width(12.dp))
        // An Updates row is read as one line: its name, from which version to which, and what changed.
        val offered = update && !verdict.stopsGet && appUpdate == null && installed != null
        val rowSaid = if (waitingForFolio && installed != null) listOfNotNull(
            stringResource(R.string.update_row_description, name, installed.version.text, entry.entry.version.text), changelog, needsLine,
        ).joinToString(". ")
        else if (!offered || installed == null) null else if (changelog != null)
            stringResource(R.string.update_row_description_changes, name, installed.version.text, entry.entry.version.text, changelog)
            else stringResource(R.string.update_row_description, name, installed.version.text, entry.entry.version.text)
        Column(Modifier.weight(1f)) {
            Column(if (rowSaid != null) Modifier.clearAndSetSemantics { contentDescription = rowSaid } else Modifier) {
                Text(name, color = Color.White, fontSize = FolioType.CALLOUT.sp)
                Text(
                    when {
                        // Off: pulled, needing a check, refused now (a slot, whose reason is the line below unless a
                        // newer version's is shown there), or after a crash.
                        installed?.enabled == false -> stringResource(offTitle(
                            installed, refused = session.installedChecks(installed).any { it is com.mccal.folio.market.CompatCheck.Slot }, explained = !update,
                            needsCheck = session.needsCheck(installed),
                        ))
                        entry.revokedReason != null -> entry.revokedReason
                        entry.incompatibleReason != null -> stringResource(R.string.doesn_t_work_with_this_folio_1_s, entry.incompatibleReason)
                        entry.notApproved -> stringResource(R.string.not_from_an_approved_developer)
                        appUpdate != null -> "${appUpdate.versionName} → ${entry.entry.version}"
                        // A newer version this Folio can't put on: what is on the phone, and the line below says what the newer one needs.
                        waitingForFolio -> "${installed?.version} → ${entry.entry.version}"
                        update && verdict.stopsGet -> stringResource(R.string.version_1, installed?.version?.text.orEmpty())
                        update -> "${installed?.version} → ${entry.entry.version}"
                        // A package from somewhere other than Folio says where it came from.
                        entry.source.kind != Source.Kind.BUILT_IN -> "$author · ${entry.source.label}"
                        // Who made it and what kind of thing it is, as Sileo's rows read ("Folio · Themes").
                        else -> listOfNotNull(author.takeIf { it.isNotEmpty() }, entry.shown?.section?.id?.replaceFirstChar(Char::uppercase)).joinToString(" · ")
                    },
                    color = when {
                        installed?.enabled == false || entry.unavailable -> FolioColors.Warning
                        else -> Color.White.copy(alpha = .55f)
                    },
                    fontSize = FolioType.FOOTNOTE.sp,
                )
                // What the author says changed, when that version's page has been read; two lines at most.
                if ((offered || waitingForFolio) && changelog != null) {
                    Text(changelog, color = Color.White.copy(alpha = .75f), fontSize = FolioType.FOOTNOTE.sp,
                        maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
            }
            if (held) {
                Text(stringResource(R.string.updates_ignored), color = Color.White.copy(alpha = .55f), fontSize = FolioType.GROUP_LABEL.sp)
            }
            if (waitingForFolio && needsLine != null) {
                Text(needsLine, color = Color.White.copy(alpha = .75f), fontSize = FolioType.FOOTNOTE.sp)
            } else compatSummary(compat)?.let { Text(it.rowText(), color = it.rowColor(), fontSize = FolioType.FOOTNOTE.sp) }
            if (entry.unsigned) {
                Text(stringResource(R.string.unsigned), color = FolioColors.Warning, fontSize = FolioType.GROUP_LABEL.sp)
            }
            when (entry.clash) {
                MarketEntry.Impostor.BUILT_IN ->
                    Text(stringResource(R.string.claims_a_folio_package_s_name), color = FolioColors.Red, fontSize = FolioType.GROUP_LABEL.sp)
                MarketEntry.Impostor.ANOTHER_SOURCE ->
                    Text(stringResource(R.string.another_source_offers_this_name_too), color = FolioColors.Warning, fontSize = FolioType.GROUP_LABEL.sp)
                null -> Unit
            }
        }
        val justInstalled = rememberJustInstalled(busy, installed?.version)
        when {
            busy -> InstallProgress(MarketWork.progress, words = false, name = name)
            // Waiting for a newer Folio: there is nothing to tap but the page, which says more.
            waitingForFolio -> MarketActionButton(R.string.market_details, name, onOpen)
            // The motion pass: the ring finishes with a check that pops in, then the row settles to its button.
            justInstalled -> InstallDonePop()
            // A revoked package can be removed but never installed again - including as an update, which is how a
            // pulled package used to slip back in.
            entry.unavailable && installed != null -> MarketActionButton(R.string.remove, name, onRemove)
            entry.unavailable -> Text(stringResource(R.string.unavailable), color = Color.White.copy(alpha = .55f), fontSize = FolioType.FOOTNOTE.sp)
            // Nothing can be installed under a name that belongs to a package inside Folio.
            entry.clash == MarketEntry.Impostor.BUILT_IN ->
                Text(stringResource(R.string.refused), color = FolioColors.Red, fontSize = FolioType.FOOTNOTE.sp)
            // Something installed keeps its Remove even when its newer listing can't be read.
            entry.entry.needs.isNotEmpty() && installed != null -> MarketActionButton(R.string.remove, name, onRemove)
            entry.entry.needs.isNotEmpty() -> Text(stringResource(R.string.needs_a_newer_folio), color = Color.White.copy(alpha = .55f), fontSize = FolioType.FOOTNOTE.sp)
            // The line under its name says why; there is nothing to install until that changes. What is already on the
            // phone can still be removed.
            verdict.stopsGet -> if (installed != null) MarketActionButton(R.string.remove, name, onRemove)
            // Waiting in the queue: said in words, so it isn't Get or Remove a second time.
            !external && MarketQueueHolder.queue.forId(entry.id) != null -> QueuedLabel(MarketQueueHolder.queue.forId(entry.id)!!.op)
            update || appUpdate != null -> MarketActionButton(R.string.update, name, onGet)
            // A restore held it off for want of an approved developer, and this listing is from one: getting it again
            // from here is what puts it back on (its page still has Remove).
            installed?.enabled == false && installed.offCause == com.mccal.folio.market.InstalledPackage.OffCause.UNAPPROVED && !external ->
                MarketActionButton(R.string.get_again, name, onGet)
            // An app of its own is Get until Android has it, then Open, and Update when its source lists a newer one.
            external ->
                MarketActionButton(
                    if (externalAppId(entry.entry.manifest) != null) R.string.open else R.string.get, name, onGet,
                )
            installed != null -> MarketActionButton(R.string.remove, name, onRemove)
            else -> MarketActionButton(R.string.get, name, onGet)
        }
    }
}

/** What a row says about a package you have: Sileo's round badge on the icon's corner. */
private enum class MarketBadge(val color: Color, val icon: androidx.compose.ui.graphics.vector.ImageVector) {
    INSTALLED(FolioColors.Green, Icons.Rounded.Check),
    UPDATE(FolioColors.Blue, Icons.Rounded.ArrowUpward),
}

/**
 * The badge only repeats what the row's button already says in words (Remove, Update), so it is hidden from
 * TalkBack. It is a still circle: nothing in it moves.
 */
@Composable
private fun MarketStateBadge(badge: MarketBadge, modifier: Modifier = Modifier) {
    Box(
        modifier.size(18.dp).border(2.dp, Color.Black, CircleShape).padding(2.dp).clip(CircleShape).background(badge.color),
        contentAlignment = Alignment.Center,
    ) {
        Icon(badge.icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(10.dp))
    }
}

/**
 * The package name of an external app that is on this phone, or null.
 *
 * Asked of Android rather than remembered, because the app can arrive or go while Folio is open - the person
 * leaves for Play and comes back - and a remembered answer would be wrong exactly then. It's a cheap lookup, and
 * it is only asked for a package that says it is an app.
 */
@Composable
private fun externalAppId(manifest: com.mccal.folio.market.PackageManifest?): String? {
    val context = androidx.compose.ui.platform.LocalContext.current
    val resumed = LocalAppsChanged.current
    return remember(manifest, resumed) { MarketExternalApp.installedAppId(context, manifest, resumed) }
}

/**
 * The installed app this listing would update, or null. Asked again when Folio comes back to the front or has just
 * installed something, like [externalAppId], because an update can land while the store is open.
 */
@Composable
private fun appUpdateFor(entry: MarketEntry): MarketAppUpdate.OnPhone? {
    val context = androidx.compose.ui.platform.LocalContext.current
    val resumed = LocalAppsChanged.current
    return remember(entry, resumed) { MarketAppUpdate.offered(context, entry) }
}

/** Bumped when Folio comes back to the front, so "is it installed yet" is asked again after a trip to Play. */
internal val LocalAppsChanged = androidx.compose.runtime.compositionLocalOf { 0 }

/** Featured's "What's a package?" row, which opens the guide's four cards again. */
@Composable
private fun MarketGuideRow(onClick: () -> Unit) {
    SheetGroup(Modifier.padding(top = FolioSpace.COMPACT.dp, bottom = FolioSpace.TINY.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = FolioRow.NAV.dp).clickable(role = Role.Button, onClick = onClick).testTag("market-package-guide")
            .padding(horizontal = FolioSpace.LARGE.dp, vertical = FolioSpace.COMPACT.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.AutoMirrored.Rounded.HelpOutline, null, tint = LocalAccent.current.ink, modifier = Modifier.size(24.dp))
            Column(Modifier.weight(1f).padding(horizontal = FolioSpace.COMPACT.dp)) {
                Text(stringResource(R.string.market_guide_what_title), color = Color.White, fontSize = FolioType.BODY.sp, fontWeight = FontWeight.Medium)
                Text(stringResource(R.string.market_guide_open_body), color = Color.White.copy(alpha = .55f), fontSize = FolioType.FOOTNOTE.sp)
            }
            Icon(Icons.Rounded.ChevronRight, null, tint = Color.White.copy(alpha = .3f), modifier = Modifier.mirroredForRtl())
        }
    }
}

/**
 * The Market's own settings, for when it's shown without the launcher's Settings behind it (the tests, and any future
 * place the store stands alone). Inside Folio, the Settings tab shows Folio's real Settings instead.
 */
@Composable
private fun MarketOwnSettings(
    style: FeaturedStyle, onStyle: (FeaturedStyle) -> Unit, onIntroduce: () -> Unit,
    look: MarketLook = MarketLook.CLASSIC, onLook: (MarketLook) -> Unit = {},
    fullPages: Boolean = false, onFullPages: (Boolean) -> Unit = {},
) {
    Column {
        MarketLookPicker(look, onLook, Modifier.padding(bottom = FolioSpace.SMALL.dp))
        SheetGroup(Modifier.padding(bottom = FolioSpace.SMALL.dp)) {
            SwitchRow(stringResource(R.string.market_full_screen_pages), stringResource(R.string.market_full_screen_pages_detail), fullPages, onFullPages)
        }
        SheetGroupLabel(stringResource(R.string.featured_style))
        IosSegmented(
            options = FeaturedStyle.entries.map { it to stringResource(it.label) },
            selected = style,
            onSelect = onStyle,
            modifier = Modifier.padding(vertical = FolioSpace.SMALL.dp),
            tag = "market-featured-style",
        )
        Text(
            stringResource(style.description), color = Color.White.copy(alpha = .55f), fontSize = FolioType.FOOTNOTE.sp,
            modifier = Modifier.padding(start = FolioSpace.LARGE.dp, end = FolioSpace.LARGE.dp, bottom = FolioSpace.MEDIUM.dp),
        )
        SheetGroup(Modifier.padding(bottom = FolioSpace.COMPACT.dp)) {
            IosActionRow(stringResource(R.string.show_the_introduction_again), onClick = onIntroduce)
        }
        val context = androidx.compose.ui.platform.LocalContext.current
        SheetGroup(Modifier.padding(bottom = FolioSpace.LARGE.dp)) {
            IosActionRow(stringResource(R.string.open_folio_settings)) {
                startOrExplain(context, android.content.Intent(android.content.Intent.ACTION_APPLICATION_PREFERENCES).setPackage(context.packageName))
            }
        }
    }
}

/** The Get / Remove pill. Its name says which package it belongs to, so a screen reader hears more than "Get". */
@Composable
private fun MarketActionButton(
    @androidx.annotation.StringRes label: Int, name: String, onClick: () -> Unit, enabled: Boolean = true,
    /** The version the button acts on, so TalkBack says which one ("Go back, Cabinet 1.0"). */
    version: String? = null,
) {
    // A semantics block isn't a composable scope, so the spoken name is read before the modifier chain.
    val described = if (version == null) stringResource(R.string.text_1_s_2_s, stringResource(label), name)
        else stringResource(R.string.market_button_description, stringResource(label), name, version)
    val look = LocalMarketLook.current
    if (!look.classic) { MarketLookAction(stringResource(label), described, look, enabled, onClick); return }
    Text(
        stringResource(label),
        color = LocalAccent.current.ink.copy(alpha = if (enabled) 1f else .4f),
        fontSize = FolioType.SUBHEAD.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .clip(RoundedCornerShape(FolioRadius.CARD.dp))
            .clickable(enabled = enabled, onClick = onClick)
            // Android's 48 dp target, with the word centered in it.
            .heightIn(min = FolioRow.ACTION.dp).wrapContentHeight()
            .padding(horizontal = FolioSpace.COMFY.dp, vertical = FolioSpace.MEDIUM.dp)
            .semantics { contentDescription = described },
    )
}

/** In place of Get, Update or Remove while that change waits in the queue. Words, not a button: Review is where it changes. */
@Composable
private fun QueuedLabel(op: com.mccal.folio.market.MarketQueue.Op) {
    Text(
        stringResource(when (op) {
            com.mccal.folio.market.MarketQueue.Op.INSTALL -> R.string.market_queued
            com.mccal.folio.market.MarketQueue.Op.UPDATE -> R.string.market_update_queued
            com.mccal.folio.market.MarketQueue.Op.REMOVE -> R.string.market_removal_queued
        }),
        color = LocalAccent.current.ink, fontSize = FolioType.FOOTNOTE.sp, fontWeight = FontWeight.SemiBold,
        // The same 48 dp as the button it stands in for, so the page under it doesn't jump when a change is queued.
        modifier = Modifier.heightIn(min = FolioRow.ACTION.dp).wrapContentHeight().padding(horizontal = FolioSpace.COMFY.dp).testTag("market-queued"),
    )
}

/** Gets a package a restore held off again from its listing, in the same place and look as [TryAgainButton]. */
@Composable
private fun GetAgainButton(name: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val described = stringResource(R.string.text_1_s_2_s, stringResource(R.string.get_again), name)
    Text(
        stringResource(R.string.get_again),
        color = LocalAccent.current.ink, fontSize = FolioType.SUBHEAD.sp, fontWeight = FontWeight.SemiBold,
        modifier = modifier.clip(RoundedCornerShape(FolioRadius.ROW.dp))
            .clickable(onClick = onClick).heightIn(min = FolioRow.ACTION.dp).wrapContentHeight()
            .padding(vertical = 11.dp).semantics { contentDescription = described },
    )
}

/** Puts back a package Safe Mode turned off. A word under what it's about, with its name for TalkBack as Remove has. */
@Composable
private fun TryAgainButton(name: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val described = stringResource(R.string.text_1_s_2_s, stringResource(R.string.try_again), name)
    Text(
        stringResource(R.string.try_again),
        color = LocalAccent.current.ink, fontSize = FolioType.SUBHEAD.sp, fontWeight = FontWeight.SemiBold,
        modifier = modifier.clip(RoundedCornerShape(FolioRadius.ROW.dp))
            .clickable(onClick = onClick).heightIn(min = FolioRow.ACTION.dp).wrapContentHeight()
            .padding(vertical = 11.dp).semantics { contentDescription = described },
    )
}

@Composable
private fun MarketPackagePage(
    entry: IndexPackage,
    session: MarketSession,
    /** The tweak this package is an add-on to, when it is one ([HostTweak]). */
    host: HostTweak? = null,
    onGetHost: () -> Unit = {},
    installed: InstalledPackage?,
    /** Everything installed, which a compatibility answer reads (a dependency, a conflict), so it is recomputed when it changes. */
    installedAll: Map<String, InstalledPackage> = emptyMap(),
    /** The app on the phone this listing would update, when it is an app of its own and newer. */
    appUpdate: MarketAppUpdate.OnPhone? = null,
    revoked: String?,
    /** Why its source says this version doesn't work with this Folio (ADR 0013), or null. */
    incompatible: String? = null,
    /** True when no approved developer signed this listing, so a release Folio won't install it. */
    notApproved: Boolean = false,
    source: Source,
    showBack: Boolean,
    backTitle: String? = null,
    onBack: () -> Unit,
    onGet: () -> Unit,
    onRemove: () -> Unit,
    /** Lines up removing it, or takes that back out of the queue. */
    onQueueRemove: () -> Unit = {},
    /** Whether the person ignores this package's updates (Ignore Updates), and the switch that sets it. */
    held: Boolean = false,
    onHeld: (Boolean) -> Unit = {},
    /** Whether the person asked for this package's `~beta` versions ("Get betas"), and the switch that sets it. */
    betas: Boolean = false,
    onBetas: (Boolean) -> Unit = {},
    /** Goes back to an older listing from the Versions list. */
    onGoBack: (MarketEntry) -> Unit = {},
    /** Gets a newer listing from the Versions list. */
    onGetVersion: (MarketEntry) -> Unit = {},
    onTryAgain: () -> Unit,
    onShare: (IndexPackage) -> Unit,
    onReport: (IndexPackage) -> Unit,
    onShowSource: () -> Unit,
    /** The installed version's manifest, when the listing's own couldn't be read ([MarketEntry.installedCopy]). */
    installedCopy: com.mccal.folio.market.PackageManifest? = null,
    /** The listing this page is for ([MarketEntry.listingKey]), so a look can carry its icon here from the row. */
    sharedKey: String? = null,
) {
    // Keyed on the version too: after an update the page has to read the new package's own text and images, not the
    // ones it read before. Reading them means parsing every bundled package, so it happens off the main thread.
    val pkg by produceState<com.mccal.folio.market.FolioPackage?>(null, entry.id, entry.version) {
        value = withContext(session.io) { session.read(entry.id) }
    }
    // A package from a source keeps its page on the source, named by the manifest's `depiction`. It used to be read
    // only from a package already on the phone, so nothing from a source ever showed a screenshot, and an app -
    // which is never a package on the phone - never could. It is only words and pictures, drawn from the same closed
    // set of blocks as Folio's own; what the safety sheet says still comes from the signed index alone.
    // A page already read for its Updates row is shown at once.
    val sourcePage by produceState(MarketPagesRead.get(source.url, entry.id, entry.version), source.url, entry.id, entry.version) {
        val path = entry.manifest?.depiction
        value = if (path == null) null else if (source.kind == Source.Kind.BUILT_IN) withContext(session.io) { session.depictionOf(entry.id) } else withContext(session.io) {
            session.sources.fetch(source, path, com.mccal.folio.market.Depiction.MAX_CHARS) { _, _ -> }
                ?.decodeToString()
                ?.let { (com.mccal.folio.market.Depiction.parse(it) as? com.mccal.folio.market.ParseResult.Ok)?.value }
        }
        // Kept for this run, so its Updates row can say what changed without downloading the page again.
        value?.let { MarketPagesRead.put(source.url, entry.id, entry.version, it) }
    }
    // What the page shows about the package: the listing's manifest, or, when this Folio can't read the version its
    // source lists now, the one installed (beta 9 QA: the bare id, no author and the "no data collected" label).
    val shown = entry.manifest ?: installedCopy
    val name = shown?.name?.english ?: installed?.name ?: entry.id
    val backLabel = stringResource(R.string.back)
    val external = MarketExternalApp.isExternal(entry.manifest)
    val onPhone = if (external) externalAppId(entry.manifest) else null
    // A newer listing of what is installed offers Update, and has to be checked like anything else being got.
    val newer = installed != null && entry.version > installed.version
    val checks = remember(entry, installed, installedAll, newer, MarketWork.busyId) {
        if (installed == null || newer) entry.manifest?.let { session.listingCompatibility(it) }.orEmpty() else session.installedChecks(installed)
    }
    val compat = remember(checks) { compatLines(checks) }
    // The same verdict the installer refuses on, and the install sheet and package row read.
    val verdict = remember(checks) { com.mccal.folio.market.PackageCompatibility.verdict(checks) }
    // "Update" only when this Folio can put the newer version on; otherwise the page says what it needs instead.
    val offer = if (newer && entry.manifest == null) UpdateOffer.NEEDS_NEWER_FOLIO else updateOffer(installed?.version, entry.version, checks)
    val updateAvailable = offer == UpdateOffer.UPDATE
    // The color the author gave the page (its `tint`) colors the band, as a Sileo page opens on its package's color; a page without one keeps its section's.
    // Whose page to draw: Folio's own for a built-in listing; for a listing from a source, that source's page for that
    // version. A newer copy of a built-in package (Cabinet 1.0.1 from Folio's tweaks source) was drawing the bundled
    // 1.0.0 page, so its What's New said 1.0.0. The bundled page is only the fallback while the source's can't be read.
    val page = if (source.kind == Source.Kind.BUILT_IN) pkg?.depiction ?: sourcePage else sourcePage ?: pkg?.depiction
    val pageTint = page?.tint?.let { Color(it) }
    // Get, Update, Remove or the ring: one answer, shown in the page's row and again in the top bar once that row scrolls away.
    val getAction: @Composable () -> Unit = {
        val justInstalled = rememberJustInstalled(MarketWork.busyId == entry.id, installed?.version)
        when {
            // Pulled by its source. Removing what's already on is still allowed; getting it is not.
            revoked != null && installed == null -> Column(Modifier.testTag("package-unavailable")) {
                Text(stringResource(R.string.unavailable), color = FolioColors.Warning, fontSize = FolioType.SUBHEAD.sp, fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.its_source_pulled_it_1_s, revoked), color = Color.White.copy(alpha = .55f), fontSize = FolioType.FOOTNOTE.sp)
            }
            // Known not to work with this Folio: the same place and weight as a pulled one, with its own words.
            incompatible != null && installed == null -> Column(Modifier.testTag("package-incompatible")) {
                Text(stringResource(R.string.unavailable), color = FolioColors.Warning, fontSize = FolioType.SUBHEAD.sp, fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.doesn_t_work_with_this_folio_1_s, incompatible), color = Color.White.copy(alpha = .55f), fontSize = FolioType.FOOTNOTE.sp)
            }
            // No approved developer signed it, so a release Folio won't install it: the same place and weight again.
            // An app already on the phone still opens.
            notApproved && installed == null && !(external && onPhone != null) -> Column(Modifier.testTag("package-not-approved")) {
                Text(stringResource(R.string.unavailable), color = FolioColors.Warning, fontSize = FolioType.SUBHEAD.sp, fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.text_1_s_isn_t_from_an_approved_developer, name), color = Color.White.copy(alpha = .55f), fontSize = FolioType.FOOTNOTE.sp)
            }
            MarketWork.busyId == entry.id -> InstallProgress(MarketWork.progress, words = true, name = name)
            justInstalled -> InstallDonePop()
            // An app needing a newer Folio offers neither Get nor Update; one already on the phone still opens.
            appUpdate != null && !verdict.stopsGet -> MarketActionButton(R.string.update, name, onGet)
            external && (onPhone != null || !verdict.stopsGet) -> MarketActionButton(if (onPhone != null) R.string.open else R.string.get, name, onGet)
            // A listing this Folio could not read has no page of its own to install from: it says so, as its row does.
            entry.needs.isNotEmpty() && installed == null ->
                Text(stringResource(R.string.needs_a_newer_folio), color = Color.White.copy(alpha = .55f), fontSize = FolioType.SUBHEAD.sp)
            !external && MarketQueueHolder.queue.forId(entry.id) != null -> QueuedLabel(MarketQueueHolder.queue.forId(entry.id)!!.op)
            updateAvailable && entry.needs.isEmpty() && !verdict.stopsGet && revoked == null && incompatible == null && !notApproved ->
                MarketActionButton(R.string.update, name, onGet)
            installed != null -> MarketActionButton(R.string.remove, name, onRemove)
            // Off while the tweak it adds to is missing; the note below says why and offers the tweak.
            else -> MarketActionButton(R.string.get, name, onGet, enabled = host?.onPhone != false && !verdict.stopsGet)
        }
    }
    val scroll = rememberScrollState()
    // Where the Get row ends, inside the scrolling column; past that the row is out of sight and the top bar takes over.
    var getBottom by remember { mutableIntStateOf(Int.MAX_VALUE) }
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = FolioSpace.LARGE.dp)) {
        if (showBack) {
            Row(Modifier.fillMaxWidth().clickable(onClickLabel = backLabel, onClick = onBack).heightIn(min = FolioTouch.MIN.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.ChevronLeft, contentDescription = null, tint = LocalAccent.current.ink, modifier = Modifier.mirroredForRtl().size(18.dp))
                // Where Back goes, as on iPhone ("‹ Packages"); TalkBack still hears "Back" as the action.
                Text(backTitle ?: backLabel, color = LocalAccent.current.ink, fontSize = FolioType.CALLOUT.sp)
            }
        }
        val lookStyle = LocalMarketLook.current
        // A look with a banner header shows the page's hero there, wide, so the body leaves it out rather than show it twice.
        val heroPath = page?.blocks?.firstNotNullOfOrNull { (it as? DepictionBlock.Hero)?.image }
        val heroInHeader = heroPath != null && (lookStyle.pageHeader == MarketLookStyle.PageHeader.BANNER ||
            lookStyle.pageHeader == MarketLookStyle.PageHeader.MATERIAL_CARD)
        val headerIcon: @Composable (androidx.compose.ui.unit.Dp) -> Unit = { size ->
            Box(marketSharedIcon(sharedKey)) { PackageIcon(session, MarketEntry(entry, source, installedCopy = installedCopy), size) }
        }
        val headerTags: @Composable () -> Unit = {
            if (shown?.aiAssisted != null) AiAssistedTag(Modifier.padding(top = FolioSpace.TINY.dp))
            host?.let { WorksWithChip(it, Modifier.padding(top = FolioSpace.TINY.dp)) }
        }
        val headerAuthor = shown?.author?.name?.english
        when (lookStyle.pageHeader) {
            MarketLookStyle.PageHeader.BANNER, MarketLookStyle.PageHeader.MATERIAL_CARD -> MarketBannerHeader(
                style = lookStyle,
                tint = pageTint ?: sectionColor(shown?.section),
                hero = heroPath?.let { path -> { modifier -> MarketImage(session, source, path, modifier, framed = false) } },
                icon = { headerIcon(64.dp) },
                name = name,
                author = headerAuthor,
                extra = headerTags,
            )
            MarketLookStyle.PageHeader.LARGE_ICON -> MarketLargeIconHeader(icon = { headerIcon(96.dp) }, name = name, author = headerAuthor, extra = headerTags)
            MarketLookStyle.PageHeader.BAND -> Unit
        }
        // A band in the section's color behind the icon and name, the way Sileo's page opens on the package's tint.
        if (lookStyle.pageHeader == MarketLookStyle.PageHeader.BAND) Row(
            Modifier.padding(top = FolioSpace.COMPACT.dp).fillMaxWidth().clip(RoundedCornerShape(FolioRadius.GROUP.dp))
                .background((pageTint ?: sectionColor(shown?.section)).copy(alpha = .16f)).padding(FolioSpace.MEDIUM.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PackageIcon(session, MarketEntry(entry, source, installedCopy = installedCopy), 64.dp)
            Spacer(Modifier.width(14.dp))
            Column {
                Text(name, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                shown?.author?.name?.english?.let { Text(it, color = Color.White.copy(alpha = .55f), fontSize = FolioType.COMPACT.sp) }
                // The author said AI helped make it (the manifest's aiAssisted). A plain tag, not a warning: it's
                // how the package was made, the way the author line says who made it.
                if (shown?.aiAssisted != null) AiAssistedTag(Modifier.padding(top = FolioSpace.TINY.dp))
                host?.let { WorksWithChip(it, Modifier.padding(top = FolioSpace.TINY.dp)) }
            }
        }

        if (installed?.enabled == false) {
            SheetGroup(Modifier.padding(top = FolioSpace.MEDIUM.dp)) {
                Row(Modifier.padding(horizontal = FolioSpace.LARGE.dp, vertical = FolioSpace.COMFY.dp), verticalAlignment = Alignment.Top) {
                    Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = FolioColors.Warning, modifier = Modifier.size(20.dp))
                    Column(Modifier.padding(start = FolioSpace.COMPACT.dp)) {
                        val pulled = installed.offCause == com.mccal.folio.market.InstalledPackage.OffCause.PULLED
                        // Off because Folio refuses it now (a slot): the Compatibility card says why, and Try Again would be refused.
                        // Read for the version on the phone, whatever listing the card below is about.
                        val refused = session.installedChecks(installed).any { it is com.mccal.folio.market.CompatCheck.Slot }
                        val unapproved = installed.offCause == com.mccal.folio.market.InstalledPackage.OffCause.UNAPPROVED
                        val unchecked = installed.offCause == com.mccal.folio.market.InstalledPackage.OffCause.UNCHECKED
                        Text(stringResource(offTitle(installed, refused, explained = !newer, needsCheck = session.needsCheck(installed))), color = Color.White, fontSize = FolioType.SUBHEAD.sp)
                        Text(
                            // The title already says it needs checking; the reason saved with it says the same.
                            installed.disabledReason?.takeIf { !unchecked } ?: stringResource(R.string.your_settings_are_kept),
                            color = Color.White.copy(alpha = .55f), fontSize = FolioType.FOOTNOTE.sp,
                        )
                        // Safe Mode took its changes off Home. This puts them back, for a crash that wasn't its
                        // fault; Remove, below, is the other way out.
                        // Only once its check has been read and nothing refuses it: never offered while that is pending.
                        if (!pulled && !refused && !unapproved && session.canTryAgain(installed)) TryAgainButton(name, onTryAgain, Modifier.padding(top = FolioSpace.SMALL.dp).testTag("package-try-again"))
                        // Held off by a restore, and this listing is from an approved developer: get it again here.
                        if (unapproved && !notApproved && revoked == null && incompatible == null && entry.needs.isEmpty() && !verdict.stopsGet) {
                            GetAgainButton(name, onGet, Modifier.padding(top = FolioSpace.SMALL.dp).testTag("package-get-again"))
                        }
                    }
                }
            }
        }

        Row(
            Modifier.padding(vertical = FolioSpace.MEDIUM.dp).onGloballyPositioned { getBottom = (it.positionInParent().y + it.size.height).toInt() },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            getAction()
            Spacer(Modifier.width(8.dp))
            // The version beside the button. "Built in" belongs to Folio's own packages; a listing from a source
            // that isn't installed yet was being called built in too, which is the one thing it certainly isn't.
            Text(
                when {
                    appUpdate != null -> "${appUpdate.versionName} → ${entry.version}"
                    updateAvailable -> "${installed?.version} → ${entry.version}"
                    // Not an arrow: nothing is offered. What is on stays, and the newer one says what it needs.
                    offer == UpdateOffer.NEEDS_NEWER_FOLIO -> stringResource(R.string.market_newer_needs_folio, installed?.version?.text.orEmpty(), entry.version.text)
                    installed != null -> stringResource(R.string.version_1, installed.version)
                    // An app of its own is not built into Folio; the strip below says where it comes from.
                    external -> ""
                    source.kind == Source.Kind.BUILT_IN -> stringResource(R.string.built_in)
                    else -> stringResource(R.string.version_1, entry.version.text)
                },
                color = Color.White.copy(alpha = .55f), fontSize = FolioType.FOOTNOTE.sp,
            )
        }
        // Remove can wait for the queue too, to go with other changes under one Confirm and one Undo.
        val queuedHere = MarketQueueHolder.queue.forId(entry.id)
        if (installed != null && !external && (queuedHere == null || queuedHere.op == com.mccal.folio.market.MarketQueue.Op.REMOVE)) {
            val queueWord = stringResource(if (queuedHere == null) R.string.add_removal_to_queue else R.string.take_out_of_queue)
            Text(
                queueWord,
                color = LocalAccent.current.ink, fontSize = FolioType.SUBHEAD.sp,
                modifier = Modifier.clip(RoundedCornerShape(FolioRadius.CARD.dp))
                    .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onQueueRemove)
                    .heightIn(min = FolioRow.ACTION.dp).wrapContentHeight().padding(end = FolioSpace.COMFY.dp)
                    .semantics { contentDescription = "$queueWord, $name" }
                    .testTag("package-queue-remove"),
            )
        }
        val context = androidx.compose.ui.platform.LocalContext.current
        val works = worksOn(shown?.devices)
        val size = entry.size?.let { android.text.format.Formatter.formatShortFileSize(context, it.toLong()) }
        val category = shown?.section?.let { stringResource(sectionLabel(it)) }
        // Where an app of its own comes from: Folio first when the listing names an APK Folio can install, then its stores.
        val folioInstalls = external && MarketApkInstall.offer(source, entry, session.prefs.installApps, revoked != null) != MarketApkInstall.Offer.NONE
        val stores = entry.manifest?.via.orEmpty().map { stringResource(MarketExternalApp.label(it.store)) }
        val getOn = (if (folioInstalls) listOf(stringResource(R.string.folio)) + stores else stores).joinToString()
        MarketFactStrip(
            listOfNotNull(
                if (external) PageFact(stringResource(R.string.market_stat_get_on), getOn)
                else PageFact(stringResource(R.string.market_stat_version), (installed?.version ?: entry.version).text),
                PageFact(stringResource(R.string.market_stat_works_on), works),
                *accessFacts(shown?.systemAccess).toTypedArray(),
                category?.let { PageFact(stringResource(R.string.market_fact_category), it) },
                size?.let { PageFact(stringResource(R.string.size), it) },
                PageFact(stringResource(R.string.market_stat_source), source.label),
            ),
            Modifier.padding(bottom = FolioSpace.MEDIUM.dp),
        )
        if (host != null && !host.onPhone) NeedsHostNote(host, name, onGetHost, Modifier.padding(bottom = FolioSpace.MEDIUM.dp))

        // The page the author wrote: Folio draws each block itself, and skips any it doesn't know. The pictures come
        // first, as on the App Store and in Sileo: what it looks like, then the words about it.
        val blocks = page?.blocks.orEmpty()
        // The newest line of the changelog. With an update waiting it is why someone opened the page, so it goes first.
        val newest = blocks.filterIsInstance<DepictionBlock.Changelog>().flatMap { it.entries }.maxByOrNull { it.version }
            // While the source's page is on its way the bundled one stands in, and its news is of an older version.
            ?.takeUnless { source.kind != Source.Kind.BUILT_IN && sourcePage == null && it.version < entry.version }
        val updating = updateAvailable || appUpdate != null
        if (newest != null && updating) WhatsNewLine(newest.version.text, newest.notes.english)
        for (picture in bodyHeroes(blocks, heroInHeader)) {
            // A real capture is shown whole, at its own shape, never cropped. How tall it may be follows the pane
            // it is in: about half the width, between a small and a large limit, so the cover, a phone, a
            // half-open screen and the inner screen each get a picture sized for them. A shape that does not
            // fill the pane sits centered with room either side.
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val tallest = (maxWidth * 0.5f).coerceIn(140.dp, 340.dp)
                MarketImage(session, source, picture, Modifier.fillMaxWidth().heightIn(min = 100.dp, max = tallest), fit = true)
            }
        }
        if (blocks.none { it is DepictionBlock.Hero || it is DepictionBlock.Screenshots }) NoScreenshots()
        blocks.filterIsInstance<DepictionBlock.Screenshots>().forEach { MarketGallery(session, source, MarketMedia.items(it), height = 260.dp) }
        if (newest != null && !updating) WhatsNewLine(newest.version.text, newest.notes.english)

        shown?.description?.english?.let {
            Text(it, color = Color.White, fontSize = FolioType.SUBHEAD.sp, modifier = Modifier.padding(bottom = FolioSpace.MEDIUM.dp))
        }

        blocks.forEach { block ->
            when (block) {
                is DepictionBlock.Markdown -> MarketPageText(block.text.english, Modifier.padding(bottom = FolioSpace.COMPACT.dp))
                is DepictionBlock.FeatureList -> Column(Modifier.padding(bottom = FolioSpace.COMPACT.dp)) {
                    block.items.forEach { item ->
                        Row {
                            Text("•", color = Color.White.copy(alpha = .55f), fontSize = FolioType.SUBHEAD.sp, modifier = Modifier.widthIn(min = FolioSpace.LARGE.dp))
                            Text(item.english, color = Color.White.copy(alpha = .85f), fontSize = FolioType.SUBHEAD.sp, modifier = Modifier.weight(1f))
                        }
                    }
                }
                is DepictionBlock.Changelog -> {
                    SheetGroupLabel(stringResource(R.string.what_s_new))
                    MarketVersionNotes(block.entries.map { it.version.text to it.notes.english }, Modifier.padding(bottom = FolioSpace.MEDIUM.dp))
                }
                else -> Unit
            }
        }

        // What a package can't reach is worked out from the Folio permissions it asks for. An app of its own asks
        // Folio for nothing and gets everything Android grants it - a keyboard sees what you type - so the list
        // would be a promise Folio has no way to keep. It says what is true instead.
        // Whether it works here comes before what it can't reach: the first thing to know about a package is whether
        // it can be had at all.
        if (compat.isNotEmpty()) {
            SheetGroupLabel(stringResource(R.string.compatibility))
            CompatibilityCard(compat, Modifier.padding(bottom = FolioSpace.MEDIUM.dp))
        }
        if (external) {
            SheetGroupLabel(stringResource(R.string.an_app_of_its_own))
            SheetGroup(Modifier.padding(bottom = FolioSpace.MEDIUM.dp)) {
                Text(
                    stringResource(R.string.folio_can_t_see_inside_an_app),
                    color = Color.White.copy(alpha = .7f), fontSize = FolioType.COMPACT.sp,
                    modifier = Modifier.padding(horizontal = FolioSpace.LARGE.dp, vertical = FolioSpace.COMFY.dp),
                )
            }
        }
        val safety = shown?.takeUnless { external }?.let { PackageSafety.of(it) }
        safety?.let {
            SheetGroupLabel(stringResource(R.string.what_it_can_t_reach))
            SheetGroup(Modifier.padding(bottom = FolioSpace.MEDIUM.dp)) {
                Column(Modifier.padding(horizontal = FolioSpace.LARGE.dp, vertical = FolioSpace.COMFY.dp)) {
                    it.cannotAccess.forEach { line -> Text(line, color = Color.White.copy(alpha = .7f), fontSize = FolioType.COMPACT.sp) }
                }
            }
        }

        // The privacy label comes from the manifest's permissions, never from anything the author wrote - which is
        // exactly why an app doesn't get one: its manifest asks Folio for nothing, and "No data collected" under a
        // keyboard would be Folio vouching for something it can't see.
        if (!external) {
            SheetGroupLabel(stringResource(if (shown?.permissions.isNullOrEmpty()) R.string.no_data_collected else R.string.what_this_package_changes))
            SheetGroup(Modifier.padding(bottom = FolioSpace.MEDIUM.dp)) {
                val lines = shown?.permissions.orEmpty().mapNotNull(PackagePermission::label)
                Column(Modifier.padding(horizontal = FolioSpace.LARGE.dp, vertical = FolioSpace.COMFY.dp)) {
                    lines.ifEmpty { listOf(stringResource(R.string.changes_appearance_only)) }
                        .forEach { Text(it, color = Color.White.copy(alpha = .7f), fontSize = FolioType.COMPACT.sp) }
                }
            }
        }

        // A package from a source can opt out of automatic updates on its own page; it follows the global switch until then.
        // A built-in package has no source address to be updated from, so there is nothing for the switch to do.
        val autoUpdates = installed != null && installed.origin == InstalledPackage.Origin.FOLIO_SOURCE && installed.sourceUrl != null &&
            source.kind != Source.Kind.BUILT_IN && FeatureGate.MARKET_AUTO_UPDATE.isOpen(context)
        // Ignore Updates, as apt-mark hold: its updates leave the Updates list, Update All, the notice and automatic
        // updates until this is off again. An app of its own is Android's to update, so it has no switch.
        if (installed != null && !external) {
            SheetGroupLabel(stringResource(R.string.updates))
            SheetGroup(Modifier.padding(bottom = FolioSpace.MEDIUM.dp)) {
                // Only said where it is true: what an update or Go back moves in place keeps the person's settings.
                if (installed.enabled && shown?.kinds?.let(com.mccal.folio.market.PackageVersions::settingsKept) == true) {
                    UpdateSwitchRow(stringResource(R.string.market_your_settings), stringResource(R.string.market_your_settings_detail)) {
                        Text(stringResource(R.string.market_settings_kept), color = FolioColors.Green, fontSize = FolioType.SUBHEAD.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.testTag("package-settings-kept"))
                    }
                    MenuDivider()
                }
                if (autoUpdates) {
                    var on by remember(installed.id) { mutableStateOf(!session.prefs.autoUpdateTurnedOff(installed.id)) }
                    val global = session.prefs.autoUpdatePackages
                    val autoLabel = stringResource(R.string.update_automatically)
                    UpdateSwitchRow(autoLabel, stringResource(if (global) R.string.update_automatically_follows else R.string.update_automatically_global_off)) {
                        IosSwitch(on, { on = it; session.prefs.setAutoUpdateFor(installed.id, it) }, Modifier.testTag("package-auto-update").semantics { contentDescription = autoLabel })
                    }
                    MenuDivider()
                }
                // Betas for this package only. Off offers no beta; it never moves a package to an older version.
                if (installed.origin == InstalledPackage.Origin.FOLIO_SOURCE && source.kind != Source.Kind.BUILT_IN) {
                    val betaLabel = stringResource(R.string.market_get_betas)
                    UpdateSwitchRow(betaLabel, stringResource(R.string.market_get_betas_detail)) {
                        IosSwitch(betas, onBetas, Modifier.testTag("package-get-betas").semantics { contentDescription = betaLabel })
                    }
                    MenuDivider()
                }
                val ignoreLabel = stringResource(R.string.ignore_updates)
                UpdateSwitchRow(ignoreLabel, stringResource(R.string.ignore_updates_detail)) {
                    IosSwitch(held, onHeld, Modifier.testTag("package-ignore-updates").semantics { contentDescription = ignoreLabel })
                }
            }
            // The versions the source really lists: nothing here is made up, and a source with one version shows no list.
            val versions by produceState(emptyList<Pair<com.mccal.folio.market.PackageVersions.Row, MarketEntry>>(), entry, installed.version, betas, MarketWork.busyId) {
                val here = MarketEntry(entry, source, revokedReason = revoked, incompatibleReason = incompatible, notApproved = notApproved)
                value = withContext(session.io) { session.versionRows(here, installed) }
            }
            if (versions.size > 1) {
                SheetGroupLabel(stringResource(R.string.market_versions))
                SheetGroup(Modifier.padding(bottom = FolioSpace.MEDIUM.dp).testTag("package-versions")) {
                    versions.forEachIndexed { i, (row, listing) ->
                        if (i > 0) MenuDivider()
                        VersionRow(row, name, onGoBack = { onGoBack(listing) }, onUpdate = { onGetVersion(listing) })
                    }
                }
            }
        }

        SheetGroupLabel(stringResource(R.string.information))
        val built = entry.provenance
        MarketFactList(
            listOfNotNull(
                headerAuthor?.let { PageFact(stringResource(R.string.developer), it) },
                PageFact(stringResource(R.string.market_stat_version), entry.version.text),
                // The copy on the phone, when it isn't the listed one; for an app of its own, whether Android has it.
                when {
                    external -> PageFact(stringResource(R.string.on_this_phone), stringResource(if (onPhone != null) R.string.installed else R.string.not_yet))
                    installed != null && installed.version != entry.version -> PageFact(stringResource(R.string.on_this_phone), installed.version.text)
                    else -> null
                },
                size?.let { PageFact(stringResource(R.string.size), it) },
                category?.let { PageFact(stringResource(R.string.market_fact_category), it) },
                PageFact(stringResource(R.string.market_stat_works_on), works, tag = "package-works-on"),
                *accessFacts(shown?.systemAccess).toTypedArray(),
                if (external) PageFact(stringResource(R.string.market_stat_get_on), getOn) else null,
                shown?.license?.let { PageFact(stringResource(R.string.market_fact_license), it) },
                // The source's name leads to the source, the way it does in Cydia and Sileo: a package is listed
                // somewhere, and that somewhere has the rest of what it offers.
                PageFact(stringResource(R.string.market_stat_source), source.label, tag = "package-show-source", onClick = onShowSource),
                // Provenance, or the honest absence of it. A package from a source with no provenance was being
                // called "Built into Folio", which said the opposite of where it actually came from.
                PageFact(
                    stringResource(R.string.market_fact_built_from),
                    when {
                        built != null -> "${built.repo} @ ${built.commit}"
                        source.kind == Source.Kind.BUILT_IN -> stringResource(R.string.built_into_folio)
                        else -> stringResource(R.string.its_source_didn_t_say_how_it_was_built)
                    },
                ),
                shown?.aiAssisted?.let { ai ->
                    PageFact(stringResource(R.string.market_fact_made_with_ai), listOfNotNull(ai.tools.joinToString(), ai.note?.english).joinToString("\n"))
                },
            ),
            Modifier.padding(bottom = FolioSpace.MEDIUM.dp),
        )
        SheetGroup(Modifier.padding(bottom = FolioSpace.XXL.dp)) {
            IosActionRow(stringResource(R.string.share)) { onShare(entry) }
            MenuDivider()
            IosActionRow(stringResource(R.string.report_a_package), destructive = true) { onReport(entry) }
        }

    }
    // The small Get, as Sileo's page does once the big one has scrolled away. A still bar: it appears, it does not slide.
    if (scroll.value > getBottom) {
        Row(
            Modifier.align(Alignment.TopCenter).fillMaxWidth().background(Color.Black)
                .marketBottomHairline().padding(horizontal = FolioSpace.LARGE.dp, vertical = FolioSpace.SNUG.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showBack) {
                Box(Modifier.size(FolioTouch.MIN.dp).clip(CircleShape).clickable(onClick = onBack), contentAlignment = Alignment.CenterStart) {
                    Icon(Icons.Rounded.ChevronLeft, contentDescription = backLabel, tint = LocalAccent.current.ink, modifier = Modifier.mirroredForRtl().size(28.dp))
                }
            }
            PackageIcon(session, MarketEntry(entry, source, installedCopy = installedCopy), 30.dp)
            Spacer(Modifier.width(10.dp))
            Text(name, color = Color.White, fontSize = FolioType.CALLOUT.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            getAction()
        }
    }
    }
}

/** "AI-assisted", beside the developer on a package page. */
@Composable
internal fun AiAssistedTag(modifier: Modifier = Modifier) {
    Text(
        stringResource(R.string.ai_assisted),
        color = Color.White.copy(alpha = .7f), fontSize = FolioType.CAPTION.sp,
        modifier = modifier.border(0.5.dp, Color.White.copy(alpha = .3f), RoundedCornerShape(50))
            .padding(horizontal = 7.dp, vertical = 1.dp).testTag("package-ai-assisted"),
    )
}

/** The "… is on · Undo" line, the same shape as Folio's other undo messages. */
@Composable
private fun MarketMessage(
    text: String, action: Pair<String, () -> Unit>?, onDismiss: () -> Unit,
    /** How far a running batch has got, 0 to 1, drawn as a thin bar along the banner's foot; null draws none. */
    progress: Float? = null,
) {
    // The bar moves on as each step finishes: a short glide normally, and straight to the new place under Reduce Motion.
    // It only ever fills in one direction and never blinks (WCAG 2.3.1).
    val still = LocalReduceMotion.current
    val shownProgress by androidx.compose.animation.core.animateFloatAsState(
        progress ?: 0f,
        if (still) androidx.compose.animation.core.snap() else androidx.compose.animation.core.tween(FolioMotion.fadeMs(400)),
        label = "batch progress",
    )
    val fill = LocalAccent.current.fill
    Row(
        Modifier.fillMaxWidth().padding(horizontal = FolioSpace.LARGE.dp, vertical = FolioSpace.SMALL.dp)
            .clip(RoundedCornerShape(FolioRadius.CARD.dp)).background(FolioColors.SheetSurface)
            .then(if (progress == null) Modifier else Modifier.drawBehind {
                val bar = 3.dp.toPx()
                drawRect(Color.White.copy(alpha = .12f), Offset(0f, size.height - bar), androidx.compose.ui.geometry.Size(size.width, bar))
                drawRect(fill, Offset(0f, size.height - bar), androidx.compose.ui.geometry.Size(size.width * shownProgress.coerceIn(0f, 1f), bar))
            }.semantics { progressBarRangeInfo = androidx.compose.ui.semantics.ProgressBarRangeInfo(progress.coerceIn(0f, 1f), 0f..1f) })
            .clickable(onClickLabel = stringResource(R.string.dismiss), onClick = onDismiss)
            // Said politely when it changes (A11Y-7): a finished install, a queued change, how far a batch has got.
            .semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite }
            .padding(horizontal = FolioSpace.COMFY.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, color = Color.White, fontSize = FolioType.SUBHEAD.sp, modifier = Modifier.weight(1f).padding(vertical = FolioSpace.MEDIUM.dp))
        if (action != null) {
            // Undo, or another step the message offers; a real button, so TalkBack and a keyboard can reach it. The
            // whole banner dismisses it, so this needs a full 48 dp of its own: Compose only widens a small target
            // where nothing else is under the finger, and here the banner always is.
            Text(action.first, color = LocalAccent.current.ink, fontSize = FolioType.SUBHEAD.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = action.second)
                    .heightIn(min = FolioRow.ACTION.dp).wrapContentHeight().padding(start = FolioSpace.SMALL.dp))
        }
    }
}

/** How long a plain message stays, before Android lengthens it for anyone who needs longer. */
private const val MESSAGE_MILLIS = 4_000

/**
 * What the Market opens on when something asks for "Folio's settings" by name: Android's gear (APPLICATION_PREFERENCES), which
 * the Home app settings, the Accessibility page and a tile's long press all use. Without it they landed on the Market's
 * Featured tab, one tab away from what they asked for. The Folio icon is not this: it opens the Market as it always did.
 */
internal fun linkForSettingsRequest(action: String?, marketEnabled: Boolean): MarketLink? =
    MarketLink.Settings.takeIf { action == android.content.Intent.ACTION_APPLICATION_PREFERENCES && marketEnabled }

/**
 * Where Back goes from the Market's top level: to the Settings page it was opened from ([fromSettings], the Market page under
 * Tweaks), or nowhere of its own (null) when the app icon or a link opened it, and the launcher closes the store. One Back used
 * to drop someone who came through Settings out on Home, three pages from where they were.
 */
internal fun marketBackTarget(fromSettings: Boolean): CustomizationPage? = CustomizationPage.MARKET.takeIf { fromSettings }

/**
 * Which sheet the Folio app icon opens. The Market holds Settings as a tab, so the icon opens the Market once it
 * exists — but anything that asked for a particular Settings page (a permission prompt, an update) still gets
 * Settings, because that's what it asked for.
 */
internal fun sheetForAppIcon(linkedPage: CustomizationPage?, currentPage: CustomizationPage, marketEnabled: Boolean): String =
    if (linkedPage == null && currentPage == CustomizationPage.OVERVIEW && marketEnabled) "market" else "settings"

/**
 * A picture a package shows. Folio's own packages are in the APK, so their bytes are decoded straight from assets; a
 * package from a source names a path on that source's host, which [MarketImages] fetches through Folio's own client.
 */
@Composable
private fun MarketImage(session: MarketSession, source: Source, path: String, modifier: Modifier, framed: Boolean = true, fit: Boolean = false) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val url = remember(source.url, path) { MarketImages.urlFor(source, path) }
    val bundled = remember(path, url) {
        if (url != null) null else MarketImages.bundled(session.source::asset, path)
    }
    // Framed on a package's page (rounded, with room below); a banner is clipped and colored by the card it fills.
    // [fit] shows the whole picture at its own shape, centered, and never crops it; the default fills the frame.
    val scale = if (fit) androidx.compose.ui.layout.ContentScale.Fit else androidx.compose.ui.layout.ContentScale.Crop
    val imageModifier = if (fit) Modifier.fillMaxWidth() else Modifier.fillMaxSize()
    Box(
        if (framed) modifier.padding(bottom = FolioSpace.COMPACT.dp).clip(RoundedCornerShape(FolioRadius.ROW.dp)).background(Color.White.copy(alpha = .06f)) else modifier,
        contentAlignment = androidx.compose.ui.Alignment.Center,
    ) {
        when {
            bundled != null -> androidx.compose.foundation.Image(
                bitmap = bundled,
                contentDescription = null, // the page's text says what it is; the picture repeats it
                contentScale = scale,
                modifier = imageModifier,
            )
            url != null -> coil3.compose.AsyncImage(
                model = url,
                imageLoader = MarketImages.loader(context),
                contentDescription = null,
                contentScale = scale,
                modifier = imageModifier,
            )
        }
    }
}

/**
 * A package's icon: the one it ships if it has one, and otherwise a tile in its section's color with its first
 * letter. Every row has one either way, so the list doesn't change shape depending on who published what.
 */
@Composable
private fun PackageIcon(session: MarketSession, entry: MarketEntry, size: androidx.compose.ui.unit.Dp) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val icon = entry.shown?.icon
    val url = remember(entry.source.url, icon) { icon?.let { MarketImages.urlFor(entry.source, it) } }
    // Folio's own icons are in the APK; a source's are on its host, and Coil fetches them.
    val bundled = remember(icon, url) {
        if (icon == null || url != null) null else MarketImages.bundled(session.source::asset, icon)
    }
    val tint = sectionColor(entry.shown?.section)
    val letter: @Composable () -> Unit = {
        Text(
            entry.name.take(1).uppercase(), color = Color.White,
            fontSize = (size.value * .42f).sp, fontWeight = FontWeight.SemiBold,
        )
    }
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size / 4.5f)).background(tint),
        contentAlignment = Alignment.Center,
    ) {
        when {
            bundled != null -> androidx.compose.foundation.Image(
                bitmap = bundled, contentDescription = null,
                contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize(),
            )
            // The letter while it loads and if it never does: an icon that failed used to leave a blank square.
            url != null -> coil3.compose.SubcomposeAsyncImage(
                model = url, imageLoader = MarketImages.loader(context), contentDescription = null,
                contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                loading = { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { letter() } },
                error = { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { letter() } },
            )
            else -> letter()
        }
    }
}

/**
 * The App Store's filling ring, where the Get button was.
 *
 * Determinate while bytes are arriving and the source said how big the file is; a turning ring otherwise, because
 * a bar that sits at an invented percentage is worse than one that admits it doesn't know. [words] adds roughly how
 * long is left, which only fits on a package's page - see [MarketProgress] for why "roughly".
 */
/** [MarketProgress.Wording] in the phone's language. */
@Composable
private fun marketProgressWords(wording: MarketProgress.Wording): String = when (wording) {
    MarketProgress.Wording.Applying -> stringResource(R.string.progress_applying)
    MarketProgress.Wording.NearlyDone -> stringResource(R.string.progress_nearly_done)
    MarketProgress.Wording.AFewSeconds -> stringResource(R.string.progress_a_few_seconds_left)
    is MarketProgress.Wording.Seconds ->
        pluralStringResource(R.plurals.progress_about_seconds_left, wording.seconds.toInt(), wording.seconds.toInt())
    is MarketProgress.Wording.Minutes ->
        pluralStringResource(R.plurals.progress_about_minutes_left, wording.minutes, wording.minutes)
    is MarketProgress.Wording.Megabytes -> stringResource(R.string.progress_megabytes, wording.soFar, wording.total)
    is MarketProgress.Wording.WaitingForSource -> stringResource(R.string.progress_waiting_source, wording.seconds)
    is MarketProgress.Wording.Downloading -> stringResource(R.string.progress_downloading_seconds, wording.seconds)
}

@Composable
private fun InstallProgress(progress: MarketProgress?, words: Boolean, name: String) {
    // The seconds in a waiting line tick once a second, only on the page that shows words, and only for a wait that counts seconds:
    // waiting for the source, or a download whose size is unknown. A known size keeps its own estimate, which a clock would only skew.
    val counting = words && progress != null && (progress.phase == MarketProgress.Phase.CONNECTING ||
        (progress.phase == MarketProgress.Phase.DOWNLOADING && progress.total <= 0))
    var clock by remember { mutableLongStateOf(System.currentTimeMillis()) }
    if (counting) androidx.compose.runtime.LaunchedEffect(Unit) {
        while (true) { clock = System.currentTimeMillis(); kotlinx.coroutines.delay(1_000L) }
    }
    val fraction = progress?.fraction
    val doing = stringResource(
        if (progress?.phase == MarketProgress.Phase.APPLYING) R.string.applying_1_s else R.string.installing_1_s, name,
    )
    Row(
        Modifier.padding(horizontal = FolioSpace.COMPACT.dp).semantics {
            // A list can have a ring in it with nothing else to read, so the ring says which package it belongs to.
            contentDescription = doing
        },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Only on the page. In a row the line squeezes the package's name, which the lab's checks caught on a
        // small phone; the App Store shows a bare ring in a list for the same reason.
        if (words) {
            progress?.let { if (counting) it.at(maxOf(clock, it.now)) else it }?.wording?.let { marketProgressWords(it) }?.let {
                // It wraps rather than being cut short: at 200% text "About 20 seconds left" is wider than the
                // column, and half a sentence about how long is left is worse than two lines of it.
                Text(
                    it, color = Color.White.copy(alpha = .55f), fontSize = FolioType.FOOTNOTE.sp,
                    style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(8.dp))
            }
        }
        Box(Modifier.size(26.dp), contentAlignment = Alignment.Center) {
            if (fraction != null) {
                androidx.compose.material3.CircularProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier.size(26.dp),
                    color = LocalAccent.current.ink,
                    trackColor = Color.White.copy(alpha = .16f),
                    strokeWidth = 3.dp,
                )
            } else {
                // No known length yet (queued, or the size is not known): the snap loader, not a ring that implies progress.
                SnapLoader(size = 26.dp)
            }
        }
    }
}

/** iOS system colors, one per section, so a package's tile says what kind of thing it is before you read it. */
private fun sectionColor(section: com.mccal.folio.market.Section?): Color = when (section) {
    com.mccal.folio.market.Section.THEMES -> FolioColors.Indigo
    com.mccal.folio.market.Section.TWEAKS -> FolioColors.Blue
    com.mccal.folio.market.Section.LAYOUTS -> FolioColors.Green
    com.mccal.folio.market.Section.WALLPAPERS -> FolioColors.Orange
    com.mccal.folio.market.Section.SCRIPTS -> FolioColors.Pink
    com.mccal.folio.market.Section.APPS -> FolioColors.Teal
    null -> FolioColors.Gray
}

/**
 * One line of the Versions list: the version, whether it is Installed or a beta, and at the end Newest, a check for the
 * installed one, or Go back on an older one. Go back says the package and the version to TalkBack.
 */
@Composable
private fun VersionRow(row: com.mccal.folio.market.PackageVersions.Row, name: String, onGoBack: () -> Unit, onUpdate: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = FolioTouch.MIN.dp).padding(horizontal = FolioSpace.LARGE.dp, vertical = FolioSpace.COMPACT.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = FolioSpace.MEDIUM.dp)) {
            Text(row.version.text, color = Color.White, fontSize = FolioType.BODY.sp)
            val note = when {
                row.installed -> stringResource(R.string.installed)
                row.beta -> stringResource(R.string.market_beta)
                row.newest && row.update -> stringResource(R.string.market_newest)
                else -> null
            }
            note?.let { Text(it, color = Color.White.copy(alpha = .75f), fontSize = FolioType.FOOTNOTE.sp) }
        }
        when {
            row.goBack -> MarketActionButton(R.string.market_go_back, name, onGoBack, version = row.version.text)
            row.update -> MarketActionButton(R.string.update, name, onUpdate, version = row.version.text)
            row.newest -> Text(stringResource(R.string.market_newest), color = Color.White.copy(alpha = .75f), fontSize = FolioType.SUBHEAD.sp)
            row.installed -> Icon(Icons.Rounded.Check, contentDescription = null, tint = Color.White.copy(alpha = .75f), modifier = Modifier.size(20.dp))
        }
    }
}

/**
 * What a package page shows where its pictures would be. A gap reads as something that failed to load, so Folio says
 * it plainly - and the line is aimed at whoever published the package as much as at the person reading it.
 */
/** A switch in the page's Updates card: what it is, what it does, and [switch] at the end. */
@Composable
private fun UpdateSwitchRow(title: String, detail: String, switch: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = FolioTouch.MIN.dp).padding(horizontal = FolioSpace.LARGE.dp, vertical = FolioSpace.COMPACT.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = FolioSpace.MEDIUM.dp)) {
            Text(title, color = Color.White, fontSize = FolioType.BODY.sp)
            Text(detail, color = Color.White.copy(alpha = .75f), fontSize = FolioType.FOOTNOTE.sp)
        }
        switch()
    }
}

/** "New in 1.0.0" and what changed, in the page's accent, under the picture. One look at it says whether the package moved. */
@Composable
private fun WhatsNewLine(version: String, notes: String) {
    Column(Modifier.fillMaxWidth().padding(top = FolioSpace.SMALL.dp, bottom = FolioSpace.MEDIUM.dp)) {
        Text(
            stringResource(R.string.whats_new_in_1_s, version),
            color = LocalAccent.current.ink, fontSize = FolioType.FOOTNOTE.sp, fontWeight = FontWeight.SemiBold,
        )
        Text(
            firstSentence(notes), color = Color.White.copy(alpha = .7f), fontSize = FolioType.FOOTNOTE.sp, maxLines = 5,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun NoScreenshots() {
    Row(
        Modifier.fillMaxWidth().padding(bottom = FolioSpace.MEDIUM.dp).clip(RoundedCornerShape(FolioRadius.CARD.dp))
            .background(Color.White.copy(alpha = .05f)).padding(FolioSpace.LARGE.dp).testTag("package-no-screenshots"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SadFolio(46.dp)
        Spacer(Modifier.width(14.dp))
        Column {
            Text(stringResource(R.string.no_screenshots), color = Color.White, fontSize = FolioType.SUBHEAD.sp, fontWeight = FontWeight.SemiBold)
            Text(
                stringResource(R.string.its_publisher_hasn_t_shown_what_it_looks),
                color = Color.White.copy(alpha = .55f), fontSize = FolioType.FOOTNOTE.sp,
            )
        }
    }
}

/** Folio's mark, a little sad: the same page with a folded corner, drawn with a small frown. */
@Composable
private fun SadFolio(size: androidx.compose.ui.unit.Dp) {
    val face = Color.White.copy(alpha = .5f)
    androidx.compose.foundation.Canvas(Modifier.size(size)) {
        val w = this.size.width
        val u = w / 54f
        drawRoundRect(
            color = Color.White.copy(alpha = .10f),
            topLeft = androidx.compose.ui.geometry.Offset(7 * u, 4 * u),
            size = androidx.compose.ui.geometry.Size(40 * u, 46 * u),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(9 * u),
        )
        drawCircle(face, radius = 2.6f * u, center = androidx.compose.ui.geometry.Offset(21 * u, 26 * u))
        drawCircle(face, radius = 2.6f * u, center = androidx.compose.ui.geometry.Offset(33 * u, 26 * u))
        // A frown: an arc opening upwards, which is the same curve as a smile turned over.
        drawArc(
            color = face,
            startAngle = 200f, sweepAngle = 140f, useCenter = false,
            topLeft = androidx.compose.ui.geometry.Offset(20 * u, 36 * u),
            size = androidx.compose.ui.geometry.Size(14 * u, 10 * u),
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.4f * u, cap = androidx.compose.ui.graphics.StrokeCap.Round),
        )
    }
}

/** Shares a `folio://package/<id>` link, which opens the package on another phone that has Folio. */
private fun share(context: android.content.Context, entry: IndexPackage) {
    val name = entry.manifest?.name?.english ?: entry.id
    startOrExplain(
        context,
        android.content.Intent.createChooser(
            android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                .putExtra(android.content.Intent.EXTRA_TEXT, context.getString(R.string.text_1_s_for_folio_folio_package_2_s, name, entry.id)),
            context.getString(R.string.share_1_s, name),
        ),
    )
}

/**
 * Opens the source's issue form with the package already filled in, so a report carries what a maintainer needs:
 * which package, which version, and the checksum of the file that was installed.
 */
private fun report(context: android.content.Context, issuesUrl: String?, entry: IndexPackage) {
    val url = issuesUrl ?: "https://github.com/McCal-Codes/folio/issues/new"
    val name = entry.manifest?.name?.english ?: entry.id
    val body = buildString {
        append("Package: ").append(entry.id).append('\n')
        append("Version: ").append(entry.version).append('\n')
        entry.sha256?.let { append("Checksum: ").append(it).append('\n') }
        entry.provenance?.let { append("Built from: ").append(it.repo).append(" @ ").append(it.commit).append('\n') }
        append("\nWhat's wrong:\n")
    }
    val full = url + (if ('?' in url) "&" else "?") +
        "title=" + android.net.Uri.encode("Report: $name") + "&body=" + android.net.Uri.encode(body)
    startOrExplain(context, android.content.Intent(android.content.Intent.ACTION_VIEW, full.toUri()))
}

/** A banner's web link. Only `https` reaches here (the index reader drops anything else), and it opens in the browser. */
internal fun openMarketLink(context: android.content.Context, url: String) {
    if (!url.startsWith("https://")) return
    startOrExplain(context, android.content.Intent(android.content.Intent.ACTION_VIEW, url.toUri()))
}

/** A `folio://` link someone shared. Anything else is ignored rather than guessed at. */
internal sealed interface MarketLink {
    data class Package(val id: String) : MarketLink
    data class Source(val url: String) : MarketLink
    /** The update notice: the store, on what is installed and has a newer version. */
    data object Updates : MarketLink
    /** Android's own gear for Folio's settings (Home app settings, a tile's long press): the Market's Settings tab. */
    data object Settings : MarketLink

    // A supporter's code is a link too, but it belongs to Settings rather than the store: see RedeemActivity.

    companion object {
        /** What the Market should open, or null when this isn't a link Folio knows. */
        fun parse(uri: String?): MarketLink? {
            val text = uri?.trim() ?: return null
            if (!text.startsWith("folio://")) return null
            val rest = text.removePrefix("folio://")
            val host = rest.substringBefore('/')
            val value = rest.substringAfter('/', "").substringBefore('?').substringBefore('#')
            if (value.isEmpty()) return null
            if (host == "market") return Updates.takeIf { value == "updates" }
            return when (host) {
                "package" -> Package(value).takeIf { PackageManifest.ID.containsMatchIn(it.id) }
                // The url is encoded, because it carries its own slashes.
                "source" -> android.net.Uri.decode(value).let { url -> Source(url).takeIf { url.startsWith("https://") } }
                else -> null
            }
        }

        /** Where the Market is asked to go before it opens, set by the activity that received the link. */
        var pending: MarketLink? by mutableStateOf(null)
    }
}

/**
 * The address, as Folio keeps it, of the added source a shared `folio://source/…` link points at, or null when it isn't
 * added. The same source however the link writes it: with or without its trailing slash, in any case.
 */
internal fun addedSourceFor(linkUrl: String, added: List<String>): String? {
    val wanted = com.mccal.folio.market.normalizeSourceUrl(linkUrl)
    return added.firstOrNull { com.mccal.folio.market.normalizeSourceUrl(it).equals(wanted, ignoreCase = true) }
}

/** A Market page previewing back (MO7): it eases right by [SHIFT] of its width and shrinks by [SHRINK], as Folio's sheet pages do. */
internal object MarketBack {
    const val SHIFT = .08f
    const val SHRINK = .1f
}

/** Whether a package belongs in Browse for [query]: every word typed appears in its name, id, author, section or the [access] it uses, ignoring case. A blank query matches all. */
internal fun marketMatches(name: String, id: String, author: String?, section: String?, query: String, access: List<String> = emptyList()): Boolean {
    val words = query.trim().lowercase().split(" ").filter { it.isNotEmpty() }
    if (words.isEmpty()) return true
    val haystack = (listOfNotNull(name, id, author, section) + access).joinToString(" ").lowercase()
    return words.all { it in haystack }
}

/** Under the search: All, and one chip for each of [tools] a listed package uses. A chip types its word in the search. */
@Composable
internal fun MarketAccessChips(tools: List<String>, query: String, onQuery: (String) -> Unit, modifier: Modifier = Modifier) {
    androidx.compose.foundation.layout.FlowRow(modifier.fillMaxWidth().padding(top = FolioSpace.TINY.dp), horizontalArrangement = Arrangement.spacedBy(FolioSpace.SMALL.dp)) {
        val all = stringResource(R.string.all)
        for (word in listOf("") + tools) {
            IosChip(query.trim().equals(word, ignoreCase = true), { onQuery(word) }, label = { Text(word.ifEmpty { all }) },
                modifier = Modifier.minimumInteractiveComponentSize().testTag("market-chip-${word.ifEmpty { "all" }}"))
        }
    }
}

/** The search box at the top of Browse, drawn like the Add a Control search so the two read as one kind of field. */
@Composable
private fun MarketSearchField(query: String, onQuery: (String) -> Unit, modifier: Modifier = Modifier) {
    val hint = stringResource(R.string.market_search_packages)
    Row(modifier.fillMaxWidth().heightIn(min = FolioTouch.MIN.dp).clip(RoundedCornerShape(FolioRadius.CARD.dp)).background(Color.White.copy(alpha = .1f))
        .padding(horizontal = FolioSpace.COMPACT.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FolioSpace.SNUG.dp)) {
        Icon(Icons.Rounded.Search, null, tint = FolioGlass.secondary, modifier = Modifier.size(20.dp))
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) Text(hint, color = FolioGlass.secondary, fontSize = FolioType.BODY.sp, modifier = Modifier.clearAndSetSemantics {})
            androidx.compose.foundation.text.BasicTextField(query, onQuery, singleLine = true, cursorBrush = androidx.compose.ui.graphics.SolidColor(Color.White),
                textStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = FolioType.BODY.sp),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                modifier = Modifier.fillMaxWidth().testTag("market-search").semantics { contentDescription = hint })
        }
    }
}
